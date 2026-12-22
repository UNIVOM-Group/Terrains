package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.caves.CaveColumn;
import com.mrlacar.terrains.worldgen.caves.CaveParam;
import com.mrlacar.terrains.worldgen.caves.CaveRockConfiguration;
import com.mrlacar.terrains.worldgen.caves.CaveRockFeature;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.function.Function;

final class CaveShapeMetrics {
    private static final int PER_GROUP = 48;
    private static final int CANDIDATES = 60_000;
    private static final int CHUNK_RANGE = 1_500;
    private static final int BAND = 32;
    private static final double INSIDE = 0.999;
    private static final int[] LOW = {8, -32, -58};
    private static final int[] HIGH = {320, -8, -48};
    private static final int RUN_CAP = 64;
    private static final int HALL_OPEN = 40;
    private static final int SLOT_HEIGHT = 16;
    private static final int SLOT_WIDTH = 4;
    private static final int[][] RING = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {2, 2}, {2, -2}, {-2, 2}, {-2, -2}};
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final BlockState OUTSIDE = Blocks.STONE.defaultBlockState();
    private static final int GROUPS = 3 * 32;

    private CaveShapeMetrics() {
    }

    private record Pick(int chunkX, int chunkZ, int code) {
    }

    static final class Stats {
        long chunks;
        long blocks;
        long open;
        long water;
        long lava;
        final long[] heights = new long[RUN_CAP + 1];
        final long[] widths = new long[17];
        long flat;
        long step;
        long pillars;
        long solid;
        long hostRock;
        long carved;
        long halls;
        long slots;
        long hallChecked;
        final Map<Block, Long> rocks = new HashMap<>();

        synchronized void add(Stats other) {
            chunks += other.chunks;
            blocks += other.blocks;
            open += other.open;
            water += other.water;
            lava += other.lava;
            for (int i = 0; i < heights.length; i++) {
                heights[i] += other.heights[i];
            }
            for (int i = 0; i < widths.length; i++) {
                widths[i] += other.widths[i];
            }
            flat += other.flat;
            step += other.step;
            pillars += other.pillars;
            solid += other.solid;
            hostRock += other.hostRock;
            carved += other.carved;
            halls += other.halls;
            slots += other.slots;
            hallChecked += other.hallChecked;
            other.rocks.forEach((block, count) -> rocks.merge(block, count, Long::sum));
        }

        double openShare() {
            return blocks == 0 ? 0 : (double) open / blocks;
        }

        int height(double q) {
            return percentile(heights, q);
        }

        int width(double q) {
            return percentile(widths, q);
        }

        double flatShare() {
            return flat + step == 0 ? 0 : (double) flat / (flat + step);
        }

        double pillarsPer10k() {
            return open == 0 ? 0 : pillars * 10_000.0 / open;
        }

        double rock(Block block) {
            return solid == 0 ? 0 : rocks.getOrDefault(block, 0L) / (double) solid;
        }

        double hallShare() {
            return hallChecked == 0 ? 0 : (double) halls / hallChecked;
        }

        double slotShare() {
            return open == 0 ? 0 : (double) slots / open;
        }

        double hallVolume() {
            return blocks == 0 ? 0 : hallShare() * open / blocks;
        }

        double carvedShare() {
            return open == 0 ? 0 : (double) carved / open;
        }

        double hostShare() {
            return solid == 0 ? 0 : (double) hostRock / solid;
        }
    }

    static final class Timing {
        long nanos;
        long chunks;

        synchronized void add(long time) {
            nanos += time;
            chunks++;
        }
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        CaveTable table = CaveTable.get();
        CaveRockConfiguration rocks = (CaveRockConfiguration) access.registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, Terrains.id("cave_rock"))).config();
        DensityFunction columnFunction = access.registryOrThrow(Registries.DENSITY_FUNCTION).get(Terrains.id("overworld/caves/column"));
        Stats[] groups = new Stats[GROUPS];
        Stats[] without = new Stats[GROUPS];
        for (int g = 0; g < GROUPS; g++) {
            groups[g] = new Stats();
            without[g] = new Stats();
        }
        long[] identical = new long[2];
        Timing special = new Timing();
        Timing plain = new Timing();
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            String label = String.format(Locale.ROOT, "seed %d (%d/%d)", seed, s + 1, seeds.length);
            GeneratorProbe probe = GeneratorProbe.create("Terrains Default", generator, access, seed, heights);
            CarvedChunks chunks = new CarvedChunks(probe, access, seed, heights);
            NoiseGeneratorSettings settings = ((NoiseBasedChunkGenerator) generator).generatorSettings().value();
            NoiseRouter neutral = settings.noiseRouter().mapAll(function -> function instanceof CaveParam param ? DensityFunctions.constant(param.fallback()) : function);
            RandomState plainRandom = RandomState.create(Densities.withRouter(settings, neutral), access.lookupOrThrow(Registries.NOISE), seed);
            CarvedChunks plainChunks = new CarvedChunks(GeneratorProbe.withRandom("Terrains Default without zone shapes", generator, plainRandom, heights),
                    access, seed, heights);
            DensityFunction column = Densities.wired(access, settings, columnFunction, seed);
            DensityFunction depth = probe.random().router().depth();
            Function<ResourceKey<NormalNoise.NoiseParameters>, NormalNoise> noises = probe.random()::getOrCreateNoise;
            List<Pick> picks = pick(column, seed);
            progress.accept(label + ": " + picks.size() + " chunks");
            Parallel.forEachRow(picks.size(), i -> {
                Pick pick = picks.get(i);
                CarvedChunks.Chunk chunk = chunks.prepare(pick.chunkX(), pick.chunkZ());
                CarvedChunks.Chunk bare = plainChunks.prepare(pick.chunkX(), pick.chunkZ());
                if (pick.code() == 0) {
                    long differ = CarvedChunks.differences(chunk.chunk(), bare.chunk());
                    synchronized (identical) {
                        identical[0]++;
                        identical[1] += differ;
                    }
                }
                chunks.carve(chunk, chunks.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.NOT_CANYONS);
                plainChunks.carve(bare, plainChunks.starts(), CarvedChunks.Carving.VANILLA_SHAPES, CarvedChunks.NOT_CANYONS);
                double atZero = depth.compute(new DensityFunction.SinglePointContext(pick.chunkX() * 16 + 8, 0, pick.chunkZ() * 16 + 8));
                int top = Mth.floor((atZero - table.minDepth()) * 128.0);
                Stats[] local = new Stats[3];
                for (int layer = 0; layer < 3; layer++) {
                    int high = Math.min(HIGH[layer], top);
                    if (high - LOW[layer] + 1 >= 4) {
                        local[layer] = new Stats();
                        shape(chunk.chunk(), LOW[layer], high, local[layer]);
                        Stats other = new Stats();
                        shape(bare.chunk(), LOW[layer], high, other);
                        other.chunks = 1;
                        without[layer * 32 + CaveTable.unpack(pick.code(), layer)].add(other);
                    }
                }
                long begin = System.nanoTime();
                CaveRockFeature.apply(chunk.chunk(), (chunkX, chunkZ) -> null, noises, RandomSource.create(seed ^ pick.chunkX() * 341_873_128_712L
                        ^ pick.chunkZ() * 132_897_987_541L), rocks);
                long nanos = System.nanoTime() - begin;
                (pick.code() != 0 ? special : plain).add(nanos);
                for (int layer = 0; layer < 3; layer++) {
                    if (local[layer] != null) {
                        rocks(chunk.chunk(), LOW[layer], Math.min(HIGH[layer], top), local[layer]);
                        local[layer].chunks = 1;
                        groups[layer * 32 + CaveTable.unpack(pick.code(), layer)].add(local[layer]);
                    }
                }
            }, Parallel.Progress.NONE);
        }
        return report(seeds, table, groups, without, identical, special, plain);
    }

    private static List<Pick> pick(DensityFunction column, long seed) {
        SplittableRandom random = new SplittableRandom(seed ^ 0xCA7E_54A9EL);
        int[] chunkXs = new int[CANDIDATES];
        int[] chunkZs = new int[CANDIDATES];
        List<List<Integer>> bands = new ArrayList<>();
        for (int band = 0; band <= 2 * CHUNK_RANGE / BAND; band++) {
            bands.add(new ArrayList<>());
        }
        for (int i = 0; i < CANDIDATES; i++) {
            chunkXs[i] = random.nextInt(-CHUNK_RANGE, CHUNK_RANGE + 1);
            chunkZs[i] = random.nextInt(-CHUNK_RANGE, CHUNK_RANGE + 1);
            bands.get((chunkZs[i] + CHUNK_RANGE) / BAND).add(i);
        }
        double[] values = new double[CANDIDATES];
        Parallel.forEachRow(bands.size(), row -> {
            List<Integer> band = bands.get(row);
            band.sort(Comparator.comparingInt(i -> chunkXs[i]));
            for (int i : band) {
                values[i] = column.compute(new DensityFunction.SinglePointContext(chunkXs[i] * 16 + 8, 0, chunkZs[i] * 16 + 8));
            }
        }, Parallel.Progress.NONE);
        List<Pick> picks = new ArrayList<>();
        int[] seen = new int[GROUPS];
        for (int i = 0; i < CANDIDATES; i++) {
            int chunkX = chunkXs[i];
            int chunkZ = chunkZs[i];
            double value = values[i];
            int code = (int) value;
            if (CaveColumn.fade(value) < INSIDE) {
                continue;
            }
            boolean wanted = false;
            for (int layer = 0; layer < 3; layer++) {
                wanted |= seen[layer * 32 + CaveTable.unpack(code, layer)] < PER_GROUP;
            }
            if (!wanted || !inside(column, chunkX, chunkZ, code)) {
                continue;
            }
            for (int layer = 0; layer < 3; layer++) {
                seen[layer * 32 + CaveTable.unpack(code, layer)]++;
            }
            picks.add(new Pick(chunkX, chunkZ, code));
        }
        return picks;
    }

    private static boolean inside(DensityFunction column, int chunkX, int chunkZ, int code) {
        for (int corner = 0; corner < 4; corner++) {
            int x = chunkX * 16 + (corner & 1) * 15;
            int z = chunkZ * 16 + (corner >> 1) * 15;
            double value = column.compute(new DensityFunction.SinglePointContext(x, 0, z));
            if ((int) value != code || CaveColumn.fade(value) < INSIDE) {
                return false;
            }
        }
        return true;
    }

    private static BlockState state(ProtoChunk chunk, int x, int y, int z) {
        int index = chunk.getSectionIndex(y);
        if (index < 0 || index >= chunk.getSectionsCount()) {
            return Blocks.AIR.defaultBlockState();
        }
        LevelChunkSection section = chunk.getSection(index);
        return section.getBlockState(x, y & 15, z);
    }

    private static boolean open(BlockState state) {
        return state.isAir() || state.liquid();
    }

    private static void shape(ProtoChunk chunk, int low, int high, Stats stats) {
        int h = high - low + 1;
        int span = h + 2;
        boolean[] open = new boolean[256 * span];
        for (int y = 0; y < span; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = state(chunk, x, low - 1 + y, z);
                    boolean isOpen = open(state);
                    open[(y * 16 + z) * 16 + x] = isOpen;
                    if (isOpen && y >= 1 && y <= h) {
                        stats.open++;
                        if (state.is(Blocks.WATER)) {
                            stats.water++;
                        } else if (state.is(Blocks.LAVA)) {
                            stats.lava++;
                        }
                    }
                }
            }
        }
        stats.blocks += 256L * h;
        CarvingMask mask = chunk.getCarvingMask(GenerationStep.Carving.AIR);
        if (mask != null) {
            for (int y = 1; y <= h; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (open[(y * 16 + z) * 16 + x] && mask.get(x, low - 1 + y, z)) {
                            stats.carved++;
                        }
                    }
                }
            }
        }
        int[] fullRuns = new int[256 * span];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int run = 0;
                int from = 1;
                for (int y = 1; y <= h + 1; y++) {
                    if (y <= h && open[(y * 16 + z) * 16 + x]) {
                        if (run == 0) {
                            from = y;
                        }
                        run++;
                    } else if (run > 0) {
                        int full = run;
                        if (from == 1) {
                            for (int below = low - 1; below >= chunk.getMinBuildHeight() && open(state(chunk, x, below, z)); below--) {
                                full++;
                            }
                        }
                        if (y == h + 1) {
                            for (int above = high + 1; above < chunk.getMaxBuildHeight() && open(state(chunk, x, above, z)); above++) {
                                full++;
                            }
                        }
                        stats.heights[Math.min(full, RUN_CAP)] += run;
                        for (int k = from; k < from + run; k++) {
                            fullRuns[(k * 16 + z) * 16 + x] = full;
                        }
                        run = 0;
                    }
                }
            }
        }
        int[] xRuns = new int[256 * span];
        for (int y = 1; y <= h; y++) {
            for (int z = 0; z < 16; z++) {
                int start = 0;
                for (int x = 0; x <= 16; x++) {
                    boolean isOpen = x < 16 && open[(y * 16 + z) * 16 + x];
                    if (!isOpen) {
                        for (int k = start; k < x; k++) {
                            xRuns[(y * 16 + z) * 16 + k] = x - start;
                        }
                        start = x + 1;
                    }
                }
            }
            for (int x = 0; x < 16; x++) {
                int start = 0;
                for (int z = 0; z <= 16; z++) {
                    boolean isOpen = z < 16 && open[(y * 16 + z) * 16 + x];
                    if (!isOpen) {
                        for (int k = start; k < z; k++) {
                            int width = Math.min(xRuns[(y * 16 + k) * 16 + x], z - start);
                            stats.widths[width]++;
                            if (width <= SLOT_WIDTH && fullRuns[(y * 16 + k) * 16 + x] >= SLOT_HEIGHT) {
                                stats.slots++;
                            }
                        }
                        start = z + 1;
                    }
                }
            }
        }
        for (int y = 1; y <= h; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int here = (y * 16 + z) * 16 + x;
                    int above = ((y + 1) * 16 + z) * 16 + x;
                    if (open[here] && !open[above]) {
                        for (int[] side : SIDES) {
                            int nx = x + side[0];
                            int nz = z + side[1];
                            if (nx < 0 || nx > 15 || nz < 0 || nz > 15 || !open[(y * 16 + nz) * 16 + nx]) {
                                continue;
                            }
                            if (open[((y + 1) * 16 + nz) * 16 + nx]) {
                                stats.step++;
                            } else {
                                stats.flat++;
                            }
                        }
                    }
                    if (open[here] && x >= 3 && x <= 12 && z >= 3 && z <= 12) {
                        stats.hallChecked++;
                        int around = 0;
                        for (int dz = -3; dz <= 3; dz++) {
                            for (int dx = -3; dx <= 3; dx++) {
                                if (open[(y * 16 + z + dz) * 16 + x + dx]) {
                                    around++;
                                }
                            }
                        }
                        if (around >= HALL_OPEN) {
                            stats.halls++;
                        }
                    }
                    if (!open[here] && x >= 2 && x <= 13 && z >= 2 && z <= 13) {
                        boolean free = true;
                        for (int[] offset : RING) {
                            if (!open[(y * 16 + z + offset[1]) * 16 + x + offset[0]]) {
                                free = false;
                                break;
                            }
                        }
                        if (free) {
                            stats.pillars++;
                        }
                    }
                }
            }
        }
    }

    private static void rocks(ProtoChunk chunk, int low, int high, Stats stats) {
        for (int y = low; y <= high; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = state(chunk, x, y, z);
                    if (open(state)) {
                        continue;
                    }
                    stats.solid++;
                    stats.rocks.merge(state.getBlock(), 1L, Long::sum);
                    if (state.is(BlockTags.STONE_ORE_REPLACEABLES) || state.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)) {
                        stats.hostRock++;
                    }
                }
            }
        }
    }

    private static int percentile(long[] hist, double q) {
        long total = 0;
        for (long count : hist) {
            total += count;
        }
        if (total == 0) {
            return 0;
        }
        long target = (long) Math.ceil(q * total);
        long sum = 0;
        for (int i = 0; i < hist.length; i++) {
            sum += hist[i];
            if (sum >= target) {
                return i;
            }
        }
        return hist.length - 1;
    }

    private static String name(CaveTable table, int type) {
        return type == 0 ? "vanilla caves" : table.biome(type).location().getPath();
    }

    private static String report(long[] seeds, CaveTable table, Stats[] groups, Stats[] without, long[] identical, Timing special, Timing plain) {
        StringBuilder out = new StringBuilder();
        out.append("Cave shapes by zone (phase 5), seeds ").append(java.util.Arrays.toString(seeds)).append('\n');
        out.append("Chunks well inside a cave cell (every corner 24+ blocks from the cell border), up to ").append(PER_GROUP)
                .append(" per zone and seed, within ").append(CHUNK_RANGE * 16).append(" blocks of (0, 0), generated up to the carvers. Every chunk is\n")
                .append("made twice: with its zone's shapes (noise cave values and carver shapes) and, in brackets, without them; the rock\n")
                .append("feature then runs on the first. Each layer is measured from its own range up to where the cave biomes start (depth\n")
                .append("0.20, about 25 blocks under the ground): upper y 8 and up, deep y -32 to -8, bottom y -58 to -48.\n")
                .append("Canyons are left out of both: they are the same either way, and since phase 5 step 6 many are tall or deep and would blur the comparison.\n")
                .append("open: air, water or lava. carved: open blocks inside the carvers' shapes. height: the whole vertical run of open blocks\n")
                .append("an open block sits in, also past the layer's range (block-weighted p50/p90). width: the shorter horizontal run (x or z)\n")
                .append("through it, cut at the chunk's 16 blocks. halls: open blocks with 40+ of the 7 x 7 blocks around them open at their\n")
                .append("height. slots: open blocks in a vertical run 16+ tall and at most 4 wide (fissures).\n")
                .append("flat: neighbouring ceiling blocks at the same height. pillars: solid blocks with open space 2 blocks away on all 8 sides,\n")
                .append("per 10,000 open blocks. host: share of solid blocks in #stone_ore_replaceables or #deepslate_ore_replaceables (GT ores).\n")
                .append("water, lava: share of the open blocks.\n\n");
        out.append(String.format(Locale.ROOT, "  %-6s %-19s %6s %-14s %-12s %-15s %-15s %-12s %-12s %-12s %-13s %6s %7s %-11s%n", "layer", "zone", "chunks", "open %",
                "carved %", "height p50 p90", "width p50 p90", "halls %", "slots %", "flat", "pillars", "host %", "water %", "lava %"));
        for (int layer = 0; layer < 3; layer++) {
            for (int type = 0; type < 32; type++) {
                Stats a = groups[layer * 32 + type];
                Stats b = without[layer * 32 + type];
                if (a.chunks == 0) {
                    continue;
                }
                out.append(String.format(Locale.ROOT, "  %-6s %-19s %6d %-14s %-12s %-15s %-15s %-12s %-12s %-12s %-13s %6.1f %7.1f %-11s%n",
                        CaveTable.LAYER_NAMES[layer], name(table, type), a.chunks,
                        String.format(Locale.ROOT, "%.2f (%.2f)", 100 * a.openShare(), 100 * b.openShare()),
                        String.format(Locale.ROOT, "%.0f (%.0f)", 100 * a.carvedShare(), 100 * b.carvedShare()),
                        String.format(Locale.ROOT, "%d %d (%d %d)", a.height(0.5), a.height(0.9), b.height(0.5), b.height(0.9)),
                        String.format(Locale.ROOT, "%d %d (%d %d)", a.width(0.5), a.width(0.9), b.width(0.5), b.width(0.9)),
                        String.format(Locale.ROOT, "%.1f (%.1f)", 100 * a.hallShare(), 100 * b.hallShare()),
                        String.format(Locale.ROOT, "%.1f (%.1f)", 100 * a.slotShare(), 100 * b.slotShare()),
                        String.format(Locale.ROOT, "%.2f (%.2f)", a.flatShare(), b.flatShare()),
                        String.format(Locale.ROOT, "%.1f (%.1f)", a.pillarsPer10k(), b.pillarsPer10k()),
                        100 * a.hostShare(), a.open == 0 ? 0 : 100.0 * a.water / a.open,
                        String.format(Locale.ROOT, "%.1f (%.1f)", a.open == 0 ? 0 : 100.0 * a.lava / a.open, b.open == 0 ? 0 : 100.0 * b.lava / b.open)));
            }
        }
        out.append("\nSolid blocks by zone (share of solid blocks: the five most common and the rock rules' blocks)\n");
        List<Block> watched = List.of(Blocks.SANDSTONE, Blocks.SAND, Blocks.CALCITE, Blocks.TUFF, Blocks.BASALT, Blocks.BLACKSTONE, Blocks.MAGMA_BLOCK);
        for (int layer = 0; layer < 3; layer++) {
            for (int type = 0; type < 32; type++) {
                Stats stats = groups[layer * 32 + type];
                if (stats.chunks == 0) {
                    continue;
                }
                List<Map.Entry<Block, Long>> sorted = new ArrayList<>(stats.rocks.entrySet());
                sorted.sort(Map.Entry.<Block, Long>comparingByValue(Comparator.reverseOrder()));
                List<Block> shown = new ArrayList<>();
                for (int i = 0; i < Math.min(5, sorted.size()); i++) {
                    shown.add(sorted.get(i).getKey());
                }
                for (Block block : watched) {
                    if (!shown.contains(block) && stats.rocks.containsKey(block)) {
                        shown.add(block);
                    }
                }
                StringBuilder line = new StringBuilder();
                for (Block block : shown) {
                    line.append(String.format(Locale.ROOT, " %s %.2f", BuiltInRegistries.BLOCK.getKey(block).getPath(), 100 * stats.rock(block)));
                }
                out.append(String.format(Locale.ROOT, "  %-6s %-19s%s%n", CaveTable.LAYER_NAMES[layer], name(table, type), line));
            }
        }
        out.append(String.format(Locale.ROOT, "%nRock feature: %.2f ms per chunk with a special cell (%d chunks), %.2f ms per chunk without (%d chunks)%n",
                special.chunks == 0 ? 0 : special.nanos / 1.0e6 / special.chunks, special.chunks,
                plain.chunks == 0 ? 0 : plain.nanos / 1.0e6 / plain.chunks, plain.chunks));
        out.append("\nTargets (each zone with its shapes against the same chunks without them)\n");
        Lines lines = new Lines(out);
        lines.target("chunks without a special cell: the same noise terrain either way (block for block, before the carvers)", identical[0] > 0 && identical[1] == 0,
                identical[0] + " chunks, " + identical[1] + " blocks differ");
        Zone andesite = zone(groups, without, table, CaveTable.UPPER, "andesite_caves");
        Zone diorite = zone(groups, without, table, CaveTable.UPPER, "diorite_caves");
        Zone granite = zone(groups, without, table, CaveTable.UPPER, "granite_caves");
        Zone sandstone = zone(groups, without, table, CaveTable.UPPER, "sandstone_caves");
        Zone tuff = zone(groups, without, table, CaveTable.DEEP, "tuff_caves");
        Zone magma = zone(groups, without, table, CaveTable.BOTTOM, "magma_depths");
        if (andesite != null) {
            lines.target("andesite caves: long winding tunnels; 1.5x+ the carved space, open space 1.1-1.6x, halls at most 1.2x",
                    andesite.a().carved >= 1.5 * andesite.b().carved && andesite.open() >= 1.1 && andesite.open() <= 1.6
                            && andesite.a().hallShare() <= 1.2 * andesite.b().hallShare(),
                    String.format(Locale.ROOT, "carved %.2fx, open %.2fx, halls %.1f vs %.1f %%", ratio(andesite.a().carved, andesite.b().carved),
                            andesite.open(), 100 * andesite.a().hallShare(), 100 * andesite.b().hallShare()));
            lines.target("andesite caves: andesite is the main rock (50 %+ of solid blocks)", andesite.a().rock(Blocks.ANDESITE) >= 0.5,
                    String.format(Locale.ROOT, "%.1f %%", 100 * andesite.a().rock(Blocks.ANDESITE)));
        }
        if (diorite != null) {
            lines.target("diorite caves: halls with pillars; open space 1.2x+, hall space 1.3x+, pillars 1.5x+",
                    diorite.open() >= 1.2 && diorite.a().hallVolume() >= 1.3 * diorite.b().hallVolume()
                            && diorite.a().pillarsPer10k() >= 1.5 * diorite.b().pillarsPer10k(),
                    String.format(Locale.ROOT, "open %.2fx, hall space %.2fx, pillars %.1f vs %.1f", diorite.open(),
                            diorite.a().hallVolume() / diorite.b().hallVolume(), diorite.a().pillarsPer10k(), diorite.b().pillarsPer10k()));
            lines.target("diorite caves: diorite is the main rock (50 %+ of solid blocks)", diorite.a().rock(Blocks.DIORITE) >= 0.5,
                    String.format(Locale.ROOT, "%.1f %%", 100 * diorite.a().rock(Blocks.DIORITE)));
        }
        if (granite != null) {
            lines.target("granite caves: tall narrow fissures; slots 2x+ of the open space, width p50 at most the same",
                    granite.a().slotShare() >= 2 * granite.b().slotShare() && granite.a().width(0.5) <= granite.b().width(0.5),
                    String.format(Locale.ROOT, "slots %.1f vs %.1f %%, width p50 %d vs %d", 100 * granite.a().slotShare(), 100 * granite.b().slotShare(),
                            granite.a().width(0.5), granite.b().width(0.5)));
            lines.target("granite caves: granite is the main rock (50 %+ of solid blocks)", granite.a().rock(Blocks.GRANITE) >= 0.5,
                    String.format(Locale.ROOT, "%.1f %%", 100 * granite.a().rock(Blocks.GRANITE)));
        }
        if (sandstone != null) {
            lines.target("sandstone caves: wide, low and flat-roofed; flat ceilings 0.08+ higher, hall space 1.3x+, height p50 at most 0.85x",
                    sandstone.a().flatShare() >= sandstone.b().flatShare() + 0.08 && sandstone.a().hallVolume() >= 1.3 * sandstone.b().hallVolume()
                            && sandstone.a().height(0.5) <= 0.85 * sandstone.b().height(0.5),
                    String.format(Locale.ROOT, "flat %.2f vs %.2f, hall space %.2fx, height p50 %d vs %d", sandstone.a().flatShare(),
                            sandstone.b().flatShare(), sandstone.a().hallVolume() / sandstone.b().hallVolume(), sandstone.a().height(0.5),
                            sandstone.b().height(0.5)));
            lines.target("sandstone caves: sandstone walls and sand floors", sandstone.a().rock(Blocks.SANDSTONE) >= 0.02
                            && sandstone.a().rock(Blocks.SAND) >= 0.002,
                    String.format(Locale.ROOT, "sandstone %.2f %%, sand %.2f %%", 100 * sandstone.a().rock(Blocks.SANDSTONE),
                            100 * sandstone.a().rock(Blocks.SAND)));
        }
        if (tuff != null) {
            lines.target("tuff caves: wide flat galleries; hall space 1.3x+, height p50 at most 1.1x, open space 1.1-1.8x",
                    tuff.a().hallVolume() >= 1.3 * tuff.b().hallVolume() && tuff.a().height(0.5) <= 1.1 * tuff.b().height(0.5)
                            && tuff.open() >= 1.1 && tuff.open() <= 1.8,
                    String.format(Locale.ROOT, "hall space %.2fx, height p50 %d vs %d, open %.2fx", tuff.a().hallVolume() / tuff.b().hallVolume(),
                            tuff.a().height(0.5), tuff.b().height(0.5), tuff.open()));
            lines.target("tuff caves: tuff in blobs and whole tunnels (25 %+ of solid blocks)", tuff.a().rock(Blocks.TUFF) >= 0.25,
                    String.format(Locale.ROOT, "%.1f %%", 100 * tuff.a().rock(Blocks.TUFF)));
        }
        if (magma != null) {
            lines.target("magma depths: lava tubes and chambers with lava lakes; lava 1.3x+, carved space 1.3x+",
                    magma.a().lava >= 1.3 * magma.b().lava && magma.a().carved >= 1.3 * magma.b().carved,
                    String.format(Locale.ROOT, "lava %.2fx, carved %.2fx, open %.2fx", ratio(magma.a().lava, magma.b().lava),
                            ratio(magma.a().carved, magma.b().carved), magma.open()));
            double skin = magma.a().rock(Blocks.BASALT) + magma.a().rock(Blocks.BLACKSTONE);
            lines.target("magma depths: basalt and blackstone skin (2 %+ of solid blocks) and magma floors (0.1 %+)",
                    skin >= 0.02 && magma.a().rock(Blocks.MAGMA_BLOCK) >= 0.001,
                    String.format(Locale.ROOT, "basalt and blackstone %.2f %%, magma %.2f %%", 100 * skin, 100 * magma.a().rock(Blocks.MAGMA_BLOCK)));
        }
        double worstHost = 1;
        String worstName = "";
        for (int layer = 0; layer < 3; layer++) {
            for (int type = 0; type < 32; type++) {
                Stats stats = groups[layer * 32 + type];
                if (stats.chunks > 0 && stats.hostShare() < worstHost) {
                    worstHost = stats.hostShare();
                    worstName = CaveTable.LAYER_NAMES[layer] + " " + name(table, type);
                }
            }
        }
        lines.target("every zone: GT host rock 85 %+ of solid blocks (other rocks only as a thin skin)", worstHost >= 0.85,
                String.format(Locale.ROOT, "lowest %.1f %% (%s)", 100 * worstHost, worstName));
        return out.toString();
    }

    private static double ratio(long a, long b) {
        return b == 0 ? 0 : (double) a / b;
    }

    private record Zone(Stats a, Stats b) {
        double open() {
            return b.openShare() == 0 ? 0 : a.openShare() / b.openShare();
        }
    }

    private static Zone zone(Stats[] groups, Stats[] without, CaveTable table, int layer, String path) {
        for (int type = 1; type <= table.biomes().size(); type++) {
            if (table.biome(type).location().getPath().equals(path)) {
                Stats a = groups[layer * 32 + type];
                return a.chunks > 0 ? new Zone(a, without[layer * 32 + type]) : null;
            }
        }
        return null;
    }

    private record Lines(StringBuilder out) {
        void target(String what, boolean ok, String value) {
            out.append(String.format(Locale.ROOT, "  %-5s %s  [%s]%n", ok ? "PASS" : "MISS", what, value));
        }
    }
}

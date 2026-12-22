package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.wild.WildFeatures;
import com.mrlacar.terrains.worldgen.wild.WildPatches;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class WildMetrics {
    private static final int MEASURED_SEEDS = 2;
    private static final int SURVEY_RADIUS = 12_288;
    private static final int SURVEY_BATCH = 512;
    private static final int GRID = 192;
    private static final int WINDOWS = 3;
    private static final int WINDOW_CHUNKS = 8;
    private static final int MARGIN = 16;
    private static final int CHECK_SPREAD = 48;
    private static final int FLAT_SPREAD_MAX = 6;
    private static final int WINDOW_GAP = 320;
    private static final int POND_MIN_COLUMNS = 6;
    private static final int OUTCROP_HEIGHT = 4;
    private static final int NONE = Integer.MIN_VALUE;

    private enum Group {
        GRASSLAND("grassland"),
        SAVANNA("savanna"),
        SNOWY("snowy"),
        WOODLAND("woodland");

        final String label;
        final TagKey<Biome> tag;

        Group(String label) {
            this.label = label;
            this.tag = TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("terrains", "wild_" + label));
        }

        static Group of(Holder<Biome> biome) {
            for (Group group : values()) {
                if (biome.is(group.tag)) {
                    return group;
                }
            }
            return null;
        }
    }

    private static final class Tally {
        int windows;
        long chunks;
        long nanos;
        long farWrites;
        long columns;
        long open;
        long plants;
        long tall;
        long flowers;
        long coarse;
        long podzol;
        long rooted;
        long gravel;
        long moss;
        long trees;
        long bushes;
        long stumps;
        long fallenLogs;
        long boulders;
        long heathBoulders;
        long heathArea;
        long outcrops;
        int outcropTallest;
        long ponds;
        long pondColumns;
        long measuredChunkArea;
        final Map<String, long[]> perBiome = new java.util.TreeMap<>();

        double perChunk(long count) {
            return measuredChunkArea == 0 ? 0 : count * 256.0 / measuredChunkArea;
        }

        double share(long count, long of) {
            return of == 0 ? 0 : 100.0 * count / of;
        }

        long patches() {
            return coarse + podzol + rooted + gravel + moss;
        }
    }

    private record Site(int x, int z) {
    }

    private WildMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator terrainsDecorator = new Decorator(terrains, access);
        Decorator vanillaDecorator = new Decorator(vanilla, access);
        Tally[][] tallies = new Tally[2][Group.values().length];
        for (Tally[] row : tallies) {
            for (int g = 0; g < row.length; g++) {
                row[g] = new Tally();
            }
        }
        int used = Math.min(MEASURED_SEEDS, seeds.length);
        Map<String, Long>[][] costs = new Map[2][Group.values().length];
        Map<String, long[]> wildCosts = new java.util.TreeMap<>();
        long[] wildChunks = new long[Group.values().length];
        for (int s = 0; s < used; s++) {
            long seed = seeds[s];
            boolean timed = used == 1 || s > 0;
            for (int side = 0; side < 2; side++) {
                ChunkGenerator generator = side == 0 ? terrains : vanilla;
                Decorator decorator = side == 0 ? terrainsDecorator : vanillaDecorator;
                GeneratorProbe probe = GeneratorProbe.create(side == 0 ? "Terrains Default" : "vanilla Default", generator, access, seed, heights);
                List<List<Site>> sites = survey(probe);
                CarvedChunks chunks = new CarvedChunks(probe, access, seed, heights);
                for (Group group : Group.values()) {
                    decorator.timeFeatures(timed);
                    for (Site site : sites.get(group.ordinal())) {
                        measure(chunks, decorator, access, probe, seed, site, group, tallies[side][group.ordinal()], timed);
                    }
                    Map<String, Long> spent = decorator.timings();
                    decorator.timeFeatures(false);
                    if (timed) {
                        Map<String, Long> sum = costs[side][group.ordinal()];
                        if (sum == null) {
                            costs[side][group.ordinal()] = spent;
                        } else {
                            spent.forEach((name, nanos) -> sum.merge(name, nanos, Long::sum));
                        }
                    }
                    if (timed && side == 0 && !sites.get(group.ordinal()).isEmpty()) {
                        wildChunks[group.ordinal()] += wildFeatureCosts(chunks, access, probe, seed, sites.get(group.ordinal()).get(0), group, wildCosts);
                    }
                    progress.accept(String.format(Locale.ROOT, "seed %d, %s: %d %s windows", seed, probe.label(), sites.get(group.ordinal()).size(), group.label));
                }
            }
        }
        StringBuilder detail = new StringBuilder(String.format(Locale.ROOT,
                "%nSlowest placed features per group, ms per decorated chunk (Terrains | vanilla), timed on %s; minecraft:freeze_top_layer includes the wild layer%n",
                used == 1 ? "the only seed" : "all seeds but the first (JIT warm-up)"));
        for (Group group : Group.values()) {
            for (int side = 0; side < 2; side++) {
                Map<String, Long> spent = costs[side][group.ordinal()];
                Tally t = tallies[side][group.ordinal()];
                if (spent == null || t.chunks == 0) {
                    continue;
                }
                detail.append(String.format(Locale.ROOT, "  %-10s %-8s", group.label, side == 0 ? "Terrains" : "vanilla"));
                spent.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(6)
                        .forEach(e -> detail.append(String.format(Locale.ROOT, " %s %.2f;", e.getKey().replace("minecraft:", ""), e.getValue() / 1.0e6 / t.chunks)));
                detail.append('\n');
            }
        }
        detail.append("Wild layer alone on the first window of each group (undecorated ground), ms per chunk: total, then the slowest parts\n");
        for (Group group : Group.values()) {
            long chunkCount = wildChunks[group.ordinal()];
            if (chunkCount == 0) {
                continue;
            }
            String suffix = " (" + group.label + ")";
            long total = 0;
            List<Map.Entry<String, long[]>> parts = new ArrayList<>();
            for (Map.Entry<String, long[]> e : wildCosts.entrySet()) {
                if (e.getKey().endsWith(suffix)) {
                    total += e.getValue()[0];
                    parts.add(e);
                }
            }
            parts.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
            detail.append(String.format(Locale.ROOT, "  %-10s total %.3f:", group.label, total / 1.0e6 / chunkCount));
            for (int i = 0; i < Math.min(6, parts.size()); i++) {
                detail.append(String.format(Locale.ROOT, " %s %.3f;", parts.get(i).getKey().replace(suffix, ""), parts.get(i).getValue()[0] / 1.0e6 / chunkCount));
            }
            detail.append('\n');
        }
        detail.append("Decorator failures: Terrains ").append(terrainsDecorator.failures()).append(", vanilla ").append(vanillaDecorator.failures()).append('\n');
        return report(Arrays.copyOf(seeds, used), tallies) + detail;
    }

    private static long wildFeatureCosts(CarvedChunks chunks, RegistryAccess access, GeneratorProbe probe, long seed, Site site, Group group,
                                         Map<String, long[]> costs) {
        int fromX = Math.floorDiv(site.x, 16) - WINDOW_CHUNKS / 2;
        int fromZ = Math.floorDiv(site.z, 16) - WINDOW_CHUNKS / 2;
        int outer = WINDOW_CHUNKS + 2;
        Map<Long, ProtoChunk> region = new ConcurrentHashMap<>();
        Parallel.forEachRow(outer * outer, i -> {
            CarvedChunks.Chunk chunk = chunks.prepare(fromX - 1 + i % outer, fromZ - 1 + i / outer);
            chunks.carve(chunk, chunks.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
            region.put(chunk.chunk().getPos().toLong(), chunk.chunk());
        }, Parallel.Progress.NONE);
        for (ProtoChunk target : region.values()) {
            target.setStatus(ChunkStatus.CARVERS);
            Heightmap.primeHeightmaps(target, ChunkStatus.POST_FEATURES);
        }
        RegionLevel level = new RegionLevel(region, access, probe.generator(), probe.random(), seed);
        String suffix = " (" + group.label + ")";
        for (int chunkZ = fromZ; chunkZ < fromZ + WINDOW_CHUNKS; chunkZ++) {
            for (int chunkX = fromX; chunkX < fromX + WINDOW_CHUNKS; chunkX++) {
                ChunkPos pos = new ChunkPos(chunkX, chunkZ);
                level.center(pos);
                net.minecraft.core.BlockPos origin = net.minecraft.core.SectionPos.of(pos, level.getMinSection()).origin();
                com.mrlacar.terrains.worldgen.wild.WildDecoration.decorate(level, probe.generator(), origin, (name, nanos) -> {
                    long[] cost = costs.computeIfAbsent(name + suffix, k -> new long[1]);
                    cost[0] += nanos;
                });
            }
        }
        return (long) WINDOW_CHUNKS * WINDOW_CHUNKS;
    }

    private static List<List<Site>> survey(GeneratorProbe probe) {
        List<List<Site>> sites = new ArrayList<>();
        for (int g = 0; g < Group.values().length; g++) {
            sites.add(new ArrayList<>());
        }
        int cells = SURVEY_RADIUS / GRID;
        List<int[]> points = new ArrayList<>();
        for (int i = -cells; i <= cells; i++) {
            for (int j = -cells; j <= cells; j++) {
                points.add(new int[]{i * GRID, j * GRID});
            }
        }
        points.sort((a, b) -> Long.compare((long) a[0] * a[0] + (long) a[1] * a[1], (long) b[0] * b[0] + (long) b[1] * b[1]));
        Group[] groups = new Group[points.size()];
        for (int at = 0; at < points.size(); at++) {
            boolean full = true;
            for (List<Site> list : sites) {
                full &= list.size() >= WINDOWS;
            }
            if (full) {
                break;
            }
            if (at % SURVEY_BATCH == 0) {
                int from = at;
                Parallel.forEachRow(Math.min(SURVEY_BATCH, points.size() - from),
                        i -> groups[from + i] = flatGroup(probe, points.get(from + i)[0], points.get(from + i)[1]), Parallel.Progress.NONE);
            }
            int[] point = points.get(at);
            Group group = groups[at];
            if (group == null || sites.get(group.ordinal()).size() >= WINDOWS) {
                continue;
            }
            boolean apart = true;
            for (Site other : sites.get(group.ordinal())) {
                apart &= Math.abs(other.x - point[0]) >= WINDOW_GAP || Math.abs(other.z - point[1]) >= WINDOW_GAP;
            }
            if (apart) {
                sites.get(group.ordinal()).add(new Site(point[0], point[1]));
            }
        }
        return sites;
    }

    private static Group flatGroup(GeneratorProbe probe, int x, int z) {
        GeneratorProbe.Surface centre = probe.surface(x, z);
        if (centre.wet() || centre.ground() == GeneratorProbe.NONE || centre.ground() < probe.seaLevel()) {
            return null;
        }
        Group group = Group.of(probe.biome(x, centre.ground() + 1, z));
        if (group == null) {
            return null;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                int px = x + dx * CHECK_SPREAD;
                int pz = z + dz * CHECK_SPREAD;
                GeneratorProbe.Surface surface = probe.surface(px, pz);
                if (surface.wet() || surface.ground() == GeneratorProbe.NONE || Math.abs(surface.ground() - centre.ground()) > FLAT_SPREAD_MAX
                        || Group.of(probe.biome(px, surface.ground() + 1, pz)) != group) {
                    return null;
                }
            }
        }
        return group;
    }

    private static void measure(CarvedChunks chunks, Decorator decorator, RegistryAccess access, GeneratorProbe probe, long seed, Site site, Group group,
                                Tally tally, boolean timed) {
        int fromX = Math.floorDiv(site.x, 16) - WINDOW_CHUNKS / 2;
        int fromZ = Math.floorDiv(site.z, 16) - WINDOW_CHUNKS / 2;
        int toX = fromX + WINDOW_CHUNKS - 1;
        int toZ = fromZ + WINDOW_CHUNKS - 1;
        int outer = WINDOW_CHUNKS + 2;
        Map<Long, ProtoChunk> region = new ConcurrentHashMap<>();
        int width = WINDOW_CHUNKS * 16;
        int[] before = new int[width * width];
        Parallel.forEachRow(outer * outer, i -> {
            int chunkX = fromX - 1 + i % outer;
            int chunkZ = fromZ - 1 + i / outer;
            CarvedChunks.Chunk chunk = chunks.prepare(chunkX, chunkZ);
            ProtoChunk target = chunk.chunk();
            chunks.carve(chunk, chunks.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
            if (chunkX >= fromX && chunkX <= toX && chunkZ >= fromZ && chunkZ <= toZ) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        before[((chunkZ - fromZ) * 16 + z) * width + (chunkX - fromX) * 16 + x] = target.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                    }
                }
            }
            region.put(ChunkPos.asLong(chunkX, chunkZ), target);
        }, Parallel.Progress.NONE);
        for (ProtoChunk target : region.values()) {
            target.setStatus(ChunkStatus.CARVERS);
            Heightmap.primeHeightmaps(target, ChunkStatus.POST_FEATURES);
        }
        RegionLevel level = new RegionLevel(region, access, probe.generator(), probe.random(), seed);
        long begin = System.nanoTime();
        for (int chunkZ = fromZ; chunkZ <= toZ; chunkZ++) {
            for (int chunkX = fromX; chunkX <= toX; chunkX++) {
                decorator.decorate(level, region.get(ChunkPos.asLong(chunkX, chunkZ)));
            }
        }
        if (timed) {
            tally.nanos += System.nanoTime() - begin;
            tally.chunks += (long) WINDOW_CHUNKS * WINDOW_CHUNKS;
        }
        tally.farWrites += level.farWrites();
        tally.windows++;
        int minX = fromX * 16;
        int minZ = fromZ * 16;
        int inner = width - 2 * MARGIN;
        boolean[] horizontal = new boolean[inner * inner];
        boolean[] boulder = new boolean[inner * inner];
        boolean[] heathBoulder = new boolean[inner * inner];
        NormalNoise patches = probe.random().getOrCreateNoise(WildFeatures.NOISE);
        boolean[] outcrop = new boolean[inner * inner];
        int[] rise = new int[inner * inner];
        boolean[] pond = new boolean[inner * inner];
        int sea = probe.seaLevel();
        for (int dz = 0; dz < inner; dz++) {
            for (int dx = 0; dx < inner; dx++) {
                int x = minX + MARGIN + dx;
                int z = minZ + MARGIN + dz;
                boolean heath = WildPatches.kind(patches, x, z) == WildPatches.Kind.HEATH;
                if (heath) {
                    tally.heathArea++;
                }
                ProtoChunk chunk = region.get(ChunkPos.asLong(x >> 4, z >> 4));
                int ground = NONE;
                int waterTop = NONE;
                BlockState groundState = Blocks.AIR.defaultBlockState();
                for (int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15); y > sea - 16; y--) {
                    BlockState state = chunk.getBlockState(new net.minecraft.core.BlockPos(x, y, z));
                    if (state.isAir() || state.is(Blocks.SNOW) || plant(state) || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) {
                        continue;
                    }
                    if (state.is(Blocks.WATER) || state.is(Blocks.ICE)) {
                        if (waterTop == NONE) {
                            waterTop = y;
                        }
                        continue;
                    }
                    ground = y;
                    groundState = state;
                    break;
                }
                if (ground == NONE) {
                    continue;
                }
                Holder<Biome> biome = chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(ground + 1), QuartPos.fromBlock(z));
                if (Group.of(biome) != group) {
                    continue;
                }
                tally.columns++;
                long[] biomeSlot = tally.perBiome.computeIfAbsent(GeneratorProbe.biomeName(biome), key -> new long[2]);
                biomeSlot[0]++;
                int index = dz * inner + dx;
                int original = before[(z - minZ) * width + (x - minX)];
                if (waterTop != NONE) {
                    if (waterTop > sea) {
                        pond[index] = true;
                    }
                    continue;
                }
                BlockState above = chunk.getBlockState(new net.minecraft.core.BlockPos(x, ground + 1, z));
                if (rock(groundState) && ground > original) {
                    rise[index] = ground - original;
                    if (ground - original >= OUTCROP_HEIGHT) {
                        outcrop[index] = true;
                    } else {
                        (heath ? heathBoulder : boulder)[index] = true;
                    }
                    continue;
                }
                if (above.is(BlockTags.LOGS)) {
                    if (above.hasProperty(RotatedPillarBlock.AXIS) && above.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y) {
                        horizontal[index] = true;
                        continue;
                    }
                    BlockState second = chunk.getBlockState(new net.minecraft.core.BlockPos(x, ground + 2, z));
                    BlockState third = chunk.getBlockState(new net.minecraft.core.BlockPos(x, ground + 3, z));
                    if (second.is(BlockTags.LOGS) && third.is(BlockTags.LOGS)) {
                        tally.trees++;
                        biomeSlot[1]++;
                    } else if (second.is(BlockTags.LEAVES) || state(region, x + 1, ground + 1, z).is(BlockTags.LEAVES)) {
                        tally.bushes++;
                    } else {
                        tally.stumps++;
                    }
                    continue;
                }
                if (!soil(groundState)) {
                    continue;
                }
                tally.open++;
                if (groundState.is(Blocks.COARSE_DIRT)) {
                    tally.coarse++;
                } else if (groundState.is(Blocks.PODZOL)) {
                    tally.podzol++;
                } else if (groundState.is(Blocks.ROOTED_DIRT)) {
                    tally.rooted++;
                } else if (groundState.is(Blocks.GRAVEL)) {
                    tally.gravel++;
                } else if (groundState.is(Blocks.MOSS_BLOCK)) {
                    tally.moss++;
                }
                if (plant(above)) {
                    tally.plants++;
                    if (above.getBlock() instanceof DoublePlantBlock) {
                        tally.tall++;
                    }
                    if (above.is(BlockTags.FLOWERS)) {
                        tally.flowers++;
                    }
                }
            }
        }
        tally.measuredChunkArea += (long) inner * inner;
        tally.fallenLogs += components(horizontal, inner, 1, null);
        tally.boulders += components(boulder, inner, 1, null);
        tally.heathBoulders += components(heathBoulder, inner, 1, null);
        tally.outcrops += components(outcrop, inner, 1, null);
        for (int i = 0; i < rise.length; i++) {
            if (outcrop[i]) {
                tally.outcropTallest = Math.max(tally.outcropTallest, rise[i]);
            }
        }
        long[] pondArea = new long[1];
        tally.ponds += components(pond, inner, POND_MIN_COLUMNS, pondArea);
        tally.pondColumns += pondArea[0];
    }

    private static BlockState state(Map<Long, ProtoChunk> region, int x, int y, int z) {
        ProtoChunk chunk = region.get(ChunkPos.asLong(x >> 4, z >> 4));
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(new net.minecraft.core.BlockPos(x, y, z));
    }

    private static int components(boolean[] mask, int size, int minSize, long[] area) {
        boolean[] seen = new boolean[mask.length];
        int[] stack = new int[mask.length];
        int count = 0;
        for (int start = 0; start < mask.length; start++) {
            if (!mask[start] || seen[start]) {
                continue;
            }
            int top = 0;
            int cells = 0;
            stack[top++] = start;
            seen[start] = true;
            while (top > 0) {
                int i = stack[--top];
                cells++;
                int x = i % size;
                int z = i / size;
                int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] side : sides) {
                    int nx = x + side[0];
                    int nz = z + side[1];
                    if (nx < 0 || nz < 0 || nx >= size || nz >= size) {
                        continue;
                    }
                    int n = nz * size + nx;
                    if (mask[n] && !seen[n]) {
                        seen[n] = true;
                        stack[top++] = n;
                    }
                }
            }
            if (cells >= minSize) {
                count++;
                if (area != null) {
                    area[0] += cells;
                }
            }
        }
        return count;
    }

    private static boolean plant(BlockState state) {
        return state.getBlock() instanceof BushBlock || state.is(Blocks.SUGAR_CANE) || state.is(Blocks.MOSS_CARPET) || state.is(Blocks.LILY_PAD)
                || state.is(BlockTags.FLOWERS) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.BAMBOO);
    }

    private static boolean soil(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(Blocks.GRAVEL) || state.is(Blocks.SNOW_BLOCK) || state.is(GroundBlocks.LOOSE);
    }

    private static boolean rock(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.ANDESITE) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.MOSSY_COBBLESTONE)
                || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.GRANITE) || state.is(Blocks.DIORITE) || state.is(Blocks.TUFF)
                || state.is(GroundBlocks.ROCK);
    }

    private static String report(long[] seeds, Tally[][] tallies) {
        StringBuilder out = new StringBuilder();
        out.append("Wild flat land (phase 6 step 2), seeds ").append(Arrays.toString(seeds)).append('\n');
        out.append("Windows: up to ").append(WINDOWS).append(" per biome group and seed, ").append(WINDOW_CHUNKS).append(" x ").append(WINDOW_CHUNKS)
                .append(" chunks decorated, centred on grid points (every ").append(GRID).append(" blocks within ").append(SURVEY_RADIUS)
                .append(") where the group holds ").append(CHECK_SPREAD).append(" blocks around on dry ground within ").append(FLAT_SPREAD_MAX)
                .append(" blocks of the centre.\nMeasured inside a ").append(MARGIN).append("-block margin, only columns of the window's group. Vanilla windows are found the same way in vanilla's world.\n")
                .append("open: dry soil columns (dirt family, gravel) without a tree, log or rock on them; plants, tall and flowers are shares of open; ground patches:\n")
                .append("coarse dirt, podzol, rooted dirt, gravel, moss block tops (share of open). Per chunk counts use the measured area.\n\n");
        out.append(String.format(Locale.ROOT, "  %-10s %-8s %4s %7s %6s %5s %6s %6s  %-24s %6s %6s %6s %6s %6s %5s %6s %8s%n", "group", "world", "win", "columns",
                "plants", "tall", "flower", "patch", "coarse podzol root grav moss", "trees", "bushes", "stumps", "logs", "rocks", "crops", "ponds", "ms/chunk"));
        String[] worlds = {"Terrains", "vanilla"};
        for (Group group : Group.values()) {
            for (int side = 0; side < 2; side++) {
                Tally t = tallies[side][group.ordinal()];
                if (t.windows == 0) {
                    out.append(String.format(Locale.ROOT, "  %-10s %-8s %4d  (no window found)%n", group.label, worlds[side], 0));
                    continue;
                }
                out.append(String.format(Locale.ROOT, "  %-10s %-8s %4d %7d %5.1f%% %4.1f%% %5.1f%% %5.1f%%  %4.1f %4.1f %4.1f %4.1f %4.1f  %6.2f %6.2f %6.2f %6.2f %6.2f %5d %6d %8.2f%n",
                        group.label, worlds[side], t.windows, t.columns, t.share(t.plants, t.open), t.share(t.tall, t.open), t.share(t.flowers, t.open),
                        t.share(t.patches(), t.open), t.share(t.coarse, t.open), t.share(t.podzol, t.open), t.share(t.rooted, t.open), t.share(t.gravel, t.open),
                        t.share(t.moss, t.open), t.perChunk(t.trees), t.perChunk(t.bushes), t.perChunk(t.stumps), t.perChunk(t.fallenLogs), t.perChunk(t.boulders + t.heathBoulders),
                        t.outcrops, t.ponds, t.nanos / 1.0e6 / Math.max(1, t.chunks)));
            }
        }
        out.append("\nTrunk columns per chunk by biome (a 2x2 trunk counts 4), Terrains | vanilla, with measured columns:\n");
        for (Group group : Group.values()) {
            Map<String, long[]> both = new java.util.TreeMap<>(tallies[0][group.ordinal()].perBiome);
            tallies[1][group.ordinal()].perBiome.keySet().forEach(name -> both.putIfAbsent(name, new long[2]));
            for (String name : both.keySet()) {
                long[] a = tallies[0][group.ordinal()].perBiome.getOrDefault(name, new long[2]);
                long[] b = tallies[1][group.ordinal()].perBiome.getOrDefault(name, new long[2]);
                out.append(String.format(Locale.ROOT, "  %-10s %-36s %5.2f | %5.2f   (%,d | %,d columns)%n", group.label, name, a[0] == 0 ? 0 : a[1] * 256.0 / a[0],
                        b[0] == 0 ? 0 : b[1] * 256.0 / b[0], a[0], b[0]));
            }
        }
        out.append("\nOutcrops: tallest ").append(tallies[0][Group.GRASSLAND.ordinal()].outcropTallest).append(" blocks above the old ground (grassland). Ponds: ");
        for (Group group : Group.values()) {
            Tally t = tallies[0][group.ordinal()];
            out.append(group.label).append(' ').append(t.ponds).append(" (").append(t.pondColumns).append(" columns) ");
        }
        out.append("\nWrites beyond the 3 x 3 chunks around the decorated chunk: Terrains ");
        long far = 0;
        for (Tally t : tallies[0]) {
            far += t.farWrites;
        }
        long vanillaFar = 0;
        for (Tally t : tallies[1]) {
            vanillaFar += t.farWrites;
        }
        out.append(far).append(", vanilla ").append(vanillaFar).append("\n\nTargets (Terrains)\n");
        Tally grass = tallies[0][Group.GRASSLAND.ordinal()];
        Tally savanna = tallies[0][Group.SAVANNA.ordinal()];
        Tally vanillaSavanna = tallies[1][Group.SAVANNA.ordinal()];
        target(out, "grassland: plants on 35-55 % of open ground", grass.share(grass.plants, grass.open), 35, 55, "%.1f %%");
        target(out, "grassland: ground patches on 5-15 % of open ground", grass.share(grass.patches(), grass.open), 5, 15, "%.1f %%");
        target(out, "grassland: bushes 0.6-1.5 per chunk", grass.perChunk(grass.bushes), 0.6, 1.5, "%.2f");
        target(out, "grassland: trees 0.3-1.5 per chunk", grass.perChunk(grass.trees), 0.3, 1.5, "%.2f");
        target(out, "grassland: fallen logs 0.1-0.6 per chunk", grass.perChunk(grass.fallenLogs), 0.1, 0.6, "%.2f");
        long open = grass.measuredChunkArea - grass.heathArea;
        target(out, "grassland outside the rocky heath: boulders 0.05-0.5 per chunk", open == 0 ? 0 : grass.boulders * 256.0 / open, 0.05, 0.5, "%.2f");
        out.append(String.format(Locale.ROOT, "  info  grassland: rocky heath on %.0f %% of the measured area, %.2f boulders per chunk of it%n",
                100.0 * grass.heathArea / Math.max(1, grass.measuredChunkArea), grass.heathBoulders * 256.0 / Math.max(1, grass.heathArea)));
        target(out, "savanna: plants on 40-65 % of open ground", savanna.share(savanna.plants, savanna.open), 40, 65, "%.1f %%");
        target(out, "savanna: tall grass share at least vanilla's", savanna.share(savanna.tall, savanna.open) - vanillaSavanna.share(vanillaSavanna.tall, vanillaSavanna.open),
                0, 100, "%+.1f points");
        target(out, "no writes beyond the 3 x 3 chunks", far, 0, 0, "%.0f");
        out.append("  info  decoration ms per chunk on one thread, Terrains | vanilla: ");
        for (Group group : Group.values()) {
            Tally t = tallies[0][group.ordinal()];
            Tally v = tallies[1][group.ordinal()];
            out.append(String.format(Locale.ROOT, "%s %.2f | %.2f; ", group.label, t.nanos / 1.0e6 / Math.max(1, t.chunks), v.nanos / 1.0e6 / Math.max(1, v.chunks)));
        }
        out.append('\n');
        return out.toString();
    }

    private static void target(StringBuilder out, String what, double value, double min, double max, String format) {
        out.append(String.format(Locale.ROOT, "  %-5s %s: " + format + "%n", value >= min && value <= max ? "ok" : "MISS", what, value));
    }
}

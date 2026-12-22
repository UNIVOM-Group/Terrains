package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.block.TerrainsBlocks;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

final class DetailMetrics {
    private static final int HALF = 32;
    private static final int TILE = 8;
    private static final double SMOOTH = 1.5;
    private static final double SAME = 0.9;
    private static final double SEEN = 0.005;
    private static final int SEA = 62;
    private static final List<BlockPos> CENTRES = List.of(new BlockPos(0, 70, 0), new BlockPos(6000, 70, -6000));
    private static final List<BlockPos> MORE_CENTRES = List.of(new BlockPos(0, 70, 0), new BlockPos(6000, 70, -6000), new BlockPos(-6000, 70, 6000),
            new BlockPos(6000, 70, 6000), new BlockPos(-6000, 70, -6000), new BlockPos(14000, 70, 0), new BlockPos(-14000, 70, 0), new BlockPos(0, 70, 14000),
            new BlockPos(0, 70, -14000), new BlockPos(14000, 70, 14000));
    private static final int FEW = 4;
    private static final TagKey<Biome> CAVES = TagKey.create(Registries.BIOME, Terrains.id("caves"));
    private static final List<String> VANILLA = List.of("plains", "forest", "birch_forest", "dark_forest", "taiga", "old_growth_spruce_taiga", "jungle", "savanna", "savanna_plateau",
            "desert", "badlands", "wooded_badlands", "swamp", "windswept_hills", "windswept_gravelly_hills", "windswept_forest", "windswept_savanna", "stony_peaks", "cherry_grove", "mangrove_swamp", "sparse_jungle", "meadow", "grove", "snowy_slopes", "jagged_peaks", "frozen_peaks",
            "snowy_plains", "stony_shore", "beach", "river");

    private static final class Sum {
        private final Map<Block, Integer> tops = new HashMap<>();
        private final Map<Block, Integer> walls = new HashMap<>();
        private int faces;
        private int tiles;
        private int plain;
        private int columns;
        private int covered;
        private int wet;
        private int high;
        private int thin;
        private int falls;
        private int open;
        private double rough;
        private int windows;
        private final Map<String, Integer> plates = new HashMap<>();
        private final List<String> spots = new ArrayList<>();

        void add(Sum other) {
            other.tops.forEach((block, count) -> this.tops.merge(block, count, Integer::sum));
            other.walls.forEach((block, count) -> this.walls.merge(block, count, Integer::sum));
            this.faces += other.faces;
            this.tiles += other.tiles;
            this.plain += other.plain;
            this.columns += other.columns;
            this.covered += other.covered;
            this.wet += other.wet;
            this.high += other.high;
            this.thin += other.thin;
            this.falls += other.falls;
            this.open += other.open;
            this.rough += other.rough;
            this.windows += other.windows;
            other.plates.forEach((kind, count) -> this.plates.merge(kind, count, Integer::sum));
            this.spots.addAll(other.spots);
        }

        double plainShare() {
            return this.tiles == 0 ? Double.NaN : 100.0 * this.plain / this.tiles;
        }

        String line() {
            if (this.tiles == 0) {
                return "      -";
            }
            long kinds = this.tops.values().stream().filter(count -> count >= SEEN * this.columns).count();
            return String.format(Locale.ROOT, "%5.1f %%  ground blocks %2d  trees and bushes %5.1f %%  water %5.1f %% (above the sea %.1f)  roughness %.2f  tiles %d%s%s%s", plainShare(), kinds,
                    100.0 * this.covered / this.columns, 100.0 * this.wet / this.columns, 100.0 * this.high / this.columns, this.rough / this.tiles, this.tiles, this.falls == 0 ? "" : "  falling water " + this.falls,
                    this.thin == 0 ? "" : "  thin " + this.thin, this.open == 0 ? "" : "  open water " + this.open);
        }

        String thinKinds() {
            return String.join(", ", this.plates.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(8)
                    .map(entry -> entry.getKey() + " x" + entry.getValue()).toList());
        }

        String common() {
            return list(this.tops, this.columns, 7);
        }

        String walls() {
            return list(this.walls, this.faces, 7);
        }

        String own() {
            Set<Block> blocks = new HashSet<>(this.tops.keySet());
            blocks.addAll(this.walls.keySet());
            return String.join(", ", blocks.stream().filter(block -> block.builtInRegistryHolder().key().location().getNamespace().equals(Terrains.MOD_ID))
                    .sorted(Comparator.comparingInt(block -> -this.tops.getOrDefault(block, 0))).map(block -> String.format(Locale.ROOT, "%s %.1f/%.1f",
                            block.builtInRegistryHolder().key().location().getPath(), 100.0 * this.tops.getOrDefault(block, 0) / Math.max(1, this.columns),
                            100.0 * this.walls.getOrDefault(block, 0) / Math.max(1, this.faces))).toList());
        }

        private static String list(Map<Block, Integer> counts, int total, int most) {
            return String.join(", ", counts.entrySet().stream().sorted(Map.Entry.<Block, Integer>comparingByValue().reversed()).limit(most)
                    .map(entry -> entry.getKey().builtInRegistryHolder().key().location().getPath() + " " + Math.round(100.0 * entry.getValue() / Math.max(1, total))).toList());
        }
    }

    private record Top(int y, Block block, boolean covered, boolean wet, boolean thin, boolean fall, boolean open) {
    }

    private record Row(String name, Sum terrains, Sum vanilla) {
    }

    private DetailMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, String wanted, Consumer<String> progress) {
        long start = System.nanoTime();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        ChunkGenerator ours = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        List<Holder<Biome>> biomes = new ArrayList<>(ours.getBiomeSource().possibleBiomes().stream()
                .filter(biome -> name(biome).startsWith(Terrains.MOD_ID + ":") && !biome.is(CAVES)).sorted(Comparator.comparing(DetailMetrics::name)).toList());
        for (String id : VANILLA) {
            biomes.add(access.registryOrThrow(Registries.BIOME).getHolderOrThrow(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(id))));
        }
        List<String> words = wanted.isEmpty() ? List.of() : List.of(wanted.split("\\+"));
        if (!words.isEmpty()) {
            biomes.removeIf(biome -> words.stream().noneMatch(name(biome)::contains));
        }
        List<BlockPos> centres = words.isEmpty() || biomes.size() > FEW ? CENTRES : MORE_CENTRES;
        int own = (int) biomes.stream().filter(biome -> name(biome).startsWith(Terrains.MOD_ID + ":")).count();
        Sum[] terrainsSums = measure(access, ours, "Terrains", seeds, heights, biomes, centres, 0, progress);
        Sum[] vanillaSums = words.isEmpty() || words.contains("vanilla") ? measure(access, vanilla, "vanilla", seeds, heights, biomes, centres, own, progress) : new Sum[biomes.size()];
        List<Row> rows = new ArrayList<>();
        for (int b = 0; b < biomes.size(); b++) {
            rows.add(new Row(name(biomes.get(b)).replace("minecraft:", ""), terrainsSums[b], vanillaSums[b]));
        }
        rows.sort(Comparator.comparingDouble(row -> -row.terrains().plainShare()));
        LandformChecks checks = new LandformChecks();
        checks.info("a tile of %d x %d blocks is plain when it is one even slope (within %.1f blocks), at least %.0f %% one ground block, without water, trees or bushes;"
                + " windows of %d blocks", TILE, TILE, SMOOTH, 100 * SAME, 2 * HALF);
        for (Row row : rows) {
            checks.detail("%-26s plain %s", row.name(), row.terrains().line());
            if (row.vanilla() != null && row.vanilla().tiles > 0) {
                checks.detail("%-26s   van %s", "", row.vanilla().line());
            }
            checks.detail("%-26s       %s", "", row.terrains().common());
            checks.detail("%-26s       walls: %s", "", row.terrains().walls());
            if (!row.terrains().own().isEmpty()) {
                checks.detail("%-26s       own blocks (%% of ground/%% of walls): %s", "", row.terrains().own());
            }
            if (!words.isEmpty() && row.vanilla() != null && row.vanilla().tiles > 0) {
                checks.detail("%-26s   van thin: %s", "", row.vanilla().thinKinds());
            }
            if (!words.isEmpty()) {
                checks.detail("%-26s       at %s%s", "", String.join("; ", row.terrains().spots), row.terrains().plates.isEmpty() ? "" : "; thin: " + row.terrains().thinKinds());
            }
        }
        return checks.report("Terrains surface detail (how much of each landform is plain ground)", start);
    }

    private static Sum[] measure(RegistryAccess access, ChunkGenerator generator, String label, long[] seeds, LevelHeightAccessor heights, List<Holder<Biome>> biomes,
                                 List<BlockPos> centres, int from, Consumer<String> progress) {
        LevelReader level = LocateCheck.heightsOnly(heights);
        Decorator decorator = new Decorator(generator, access);
        Sum[] sums = new Sum[biomes.size()];
        for (int b = 0; b < sums.length; b++) {
            sums[b] = new Sum();
        }
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create(label, generator, access, seed, heights);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            FeatureCensus.Place[] places = new FeatureCensus.Place[biomes.size() * centres.size()];
            Parallel.forEachRow(places.length, i -> {
                if (i / centres.size() >= from) {
                    places[i] = FeatureCensus.find(probe, level, biomes.get(i / centres.size()), seed, heights, centres.get(i % centres.size()));
                }
            }, Parallel.Progress.NONE);
            for (int i = 0; i < places.length; i++) {
                FeatureCensus.Place place = places[i];
                if (place == null || i % centres.size() > 0 && places[i - 1] != null && near(place, places[i - 1])) {
                    continue;
                }
                int x = Math.floorDiv(place.at().getX(), 16) * 16;
                int z = Math.floorDiv(place.at().getZ(), 16) * 16;
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, x - HALF, z - HALF, x + HALF - 1, z + HALF - 1);
                sums[i / centres.size()].add(survey(area, biomes.get(i / centres.size())));
            }
            progress.accept(label + ", seed " + seed + ": " + java.util.Arrays.stream(places).filter(Objects::nonNull).count() + " windows");
        }
        return sums;
    }

    private static boolean near(FeatureCensus.Place a, FeatureCensus.Place b) {
        return Math.abs(a.at().getX() - b.at().getX()) < 2 * HALF && Math.abs(a.at().getZ() - b.at().getZ()) < 2 * HALF;
    }

    private static Sum survey(GeneratedArea area, Holder<Biome> biome) {
        Top[] tops = new Top[area.width * area.depth];
        Parallel.forEachRow(area.depth, z -> {
            for (int x = 0; x < area.width; x++) {
                tops[z * area.width + x] = top(area, area.minX + x, area.minZ + z);
            }
        }, Parallel.Progress.NONE);
        Sum sum = new Sum();
        sum.windows = 1;
        sum.spots.add((area.minX + area.width / 2) + " " + (area.minZ + area.depth / 2));
        for (int tz = 0; tz + TILE <= area.depth; tz += TILE) {
            for (int tx = 0; tx + TILE <= area.width; tx += TILE) {
                int middle = (tz + TILE / 2) * area.width + tx + TILE / 2;
                if (area.biome(area.minX + tx + TILE / 2, tops[middle].y(), area.minZ + tz + TILE / 2).equals(biome)) {
                    tile(sum, tops, area.width, tx, tz);
                    plates(sum, area, tops, tx, tz);
                    walls(sum, area, tops, tx, tz);
                }
            }
        }
        return sum;
    }

    private static void plates(Sum sum, GeneratedArea area, Top[] tops, int tx, int tz) {
        for (int j = 0; j < TILE; j++) {
            for (int i = 0; i < TILE; i++) {
                Top top = tops[(tz + j) * area.width + tx + i];
                if (!top.thin()) {
                    continue;
                }
                int x = area.minX + tx + i;
                int z = area.minZ + tz + j;
                int y = top.y() - 1;
                while (y > top.y() - 12 && area.state(x, y, z).isAir()) {
                    y--;
                }
                int gap = top.y() - 1 - y;
                sum.plates.merge(top.block().builtInRegistryHolder().key().location().getPath() + " over " + (gap < 3 ? "1-2" : gap < 6 ? "3-5" : "6+"), 1, Integer::sum);
            }
        }
    }

    private static void walls(Sum sum, GeneratedArea area, Top[] tops, int tx, int tz) {
        for (int j = tz; j < tz + TILE; j++) {
            for (int i = tx; i < tx + TILE; i++) {
                int top = tops[j * area.width + i].y();
                int low = top;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    int ni = i + side.getStepX();
                    int nj = j + side.getStepZ();
                    if (ni >= 0 && ni < area.width && nj >= 0 && nj < area.depth) {
                        low = Math.min(low, tops[nj * area.width + ni].y());
                    }
                }
                for (int y = top - 1; y > low; y--) {
                    BlockState state = area.state(area.minX + i, y, area.minZ + j);
                    if (!state.isAir() && state.getFluidState().isEmpty()) {
                        sum.walls.merge(state.getBlock(), 1, Integer::sum);
                        sum.faces++;
                    }
                }
            }
        }
    }

    private static void tile(Sum sum, Top[] tops, int width, int tx, int tz) {
        Map<Block, Integer> blocks = new HashMap<>();
        double mean = 0;
        double alongX = 0;
        double alongZ = 0;
        double square = 0;
        int covered = 0;
        int wet = 0;
        double middle = (TILE - 1) / 2.0;
        for (int j = 0; j < TILE; j++) {
            for (int i = 0; i < TILE; i++) {
                Top top = tops[(tz + j) * width + tx + i];
                blocks.merge(top.block(), 1, Integer::sum);
                mean += top.y();
                alongX += (i - middle) * top.y();
                alongZ += (j - middle) * top.y();
                square += (i - middle) * (i - middle);
                covered += top.covered() ? 1 : 0;
                wet += top.wet() ? 1 : 0;
                sum.high += top.wet() && top.y() > SEA ? 1 : 0;
                sum.thin += top.thin() ? 1 : 0;
                sum.falls += top.fall() ? 1 : 0;
                sum.open += top.open() ? 1 : 0;
            }
        }
        int count = TILE * TILE;
        mean /= count;
        alongX /= square;
        alongZ /= square;
        double worst = 0;
        double total = 0;
        for (int j = 0; j < TILE; j++) {
            for (int i = 0; i < TILE; i++) {
                double off = Math.abs(tops[(tz + j) * width + tx + i].y() - mean - alongX * (i - middle) - alongZ * (j - middle));
                worst = Math.max(worst, off);
                total += off;
            }
        }
        int most = blocks.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        blocks.forEach((block, seen) -> sum.tops.merge(block, seen, Integer::sum));
        sum.tiles++;
        sum.columns += count;
        sum.covered += covered;
        sum.wet += wet;
        sum.rough += total / count;
        sum.plain += worst <= SMOOTH && most >= SAME * count && covered == 0 && wet == 0 ? 1 : 0;
    }

    private static Top top(GeneratedArea area, int x, int z) {
        boolean covered = false;
        int y = area.chunk(x, z).getMaxBuildHeight() - 1;
        int bottom = area.chunk(x, z).getMinBuildHeight();
        for (; y > bottom; y--) {
            BlockState state = area.state(x, y, z);
            if (state.isAir()) {
                continue;
            }
            if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(TerrainsBlocks.CHARRED_LOG.get()) || state.is(Blocks.MUSHROOM_STEM) || state.is(Blocks.BROWN_MUSHROOM_BLOCK)
                    || state.is(Blocks.RED_MUSHROOM_BLOCK) || state.is(Blocks.BAMBOO)) {
                covered = true;
                continue;
            }
            if (state.is(Blocks.WATER) || state.is(Blocks.ICE) && area.state(x, y - 1, z).is(Blocks.WATER)) {
                boolean source = state.getFluidState().isSource();
                return new Top(y, Blocks.WATER, covered, true, false, state.is(Blocks.WATER) && !source, source && open(area, x, y, z));
            }
            if (state.is(Blocks.SNOW) || !state.blocksMotion()) {
                continue;
            }
            return new Top(y, state.getBlock(), covered, false, area.state(x, y - 1, z).isAir(), false, false);
        }
        return new Top(bottom, Blocks.AIR, covered, false, false, false, false);
    }

    private static boolean open(GeneratedArea area, int x, int y, int z) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            int nx = x + side.getStepX();
            int nz = z + side.getStepZ();
            if (nx >= area.minX && nx < area.minX + area.width && nz >= area.minZ && nz < area.minZ + area.depth && area.state(nx, y, nz).isAir()) {
                return true;
            }
        }
        return area.state(x, y - 1, z).isAir();
    }

    private static String name(Holder<Biome> biome) {
        return GeneratorProbe.biomeName(biome);
    }
}

package com.mrlacar.terrains.tools;

import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class CragMetrics {
    private static final int N = 320;
    private static final int STEP = 48;
    private static final int ORIGIN = -N * STEP / 2;
    private static final int WIDTH = 80;
    private static final int MARGIN = 16;
    private static final int SPREAD = 1200;
    private static final int SEA = 63;
    private static final int MAX_STACK = 200;
    private static final double WARM = 0.2;
    private static final double HOT = 0.55;
    private static final double VANILLA_STONY = 0.21;
    private static final int[][] FROM = {{368, 69, -201}, {1295, 80, -214}};
    private static final String CRAGS = "terrains:crags";
    private static final String CLIFFS = "terrains:sea_cliffs";
    private static final String FOREST = "minecraft:forest";
    private static final String PEAKS = "minecraft:jagged_peaks";
    private static final Set<String> ROCK = Set.of("stone", "andesite", "diorite", "granite", "tuff", "calcite", "cobblestone", "mossy_cobblestone",
            "deepslate", "gravel", "coal_ore", "iron_ore", "copper_ore", "gold_ore", "redstone_ore", "lapis_ore", "diamond_ore", "emerald_ore");
    private static final Set<String> SOIL = Set.of("grass_block", "dirt", "coarse_dirt", "podzol", "rooted_dirt", "moss_block", "mud");
    private static final Map<String, Set<String>> CLIMATE_LOGS = Map.of("temperate", Set.of("spruce_log", "oak_log"), "warm", Set.of("oak_log", "birch_log"),
            "hot", Set.of("jungle_log"));

    private CragMetrics() {
    }

    private static final class Site {
        final String biome;
        final String climate;
        int windows;
        int chunks;
        double millis;
        long far;
        long problems;
        long columns;
        long dry;
        long steep;
        long trunks;
        long archColumns;
        long footColumns;
        long footGravel;
        final Map<String, Long> ground = new TreeMap<>();
        final Map<String, Long> faces = new TreeMap<>();
        final Map<String, Long> logs = new TreeMap<>();
        final Map<String, Long> timings = new TreeMap<>();
        final Map<String, Map<Block, Integer>> placed = new TreeMap<>();
        final List<Integer> stacks = new ArrayList<>();
        final List<String> notes = new ArrayList<>();

        Site(String biome, String climate) {
            this.biome = biome;
            this.climate = climate;
        }

        String label() {
            return this.biome.substring(this.biome.indexOf(':') + 1).replace('_', ' ') + (this.climate.isEmpty() ? "" : " (" + this.climate + ")");
        }

        double perChunk() {
            return this.millis / Math.max(1, this.chunks);
        }

        double spent(Predicate<String> features) {
            long nanos = this.timings.entrySet().stream().filter(e -> features.test(e.getKey())).mapToLong(Map.Entry::getValue).sum();
            return nanos / 1e6 / Math.max(1, this.chunks);
        }

        long ownLogs() {
            return this.placed.entrySet().stream().filter(e -> e.getKey().startsWith("terrains:crags_trees_")).flatMap(e -> e.getValue().entrySet().stream())
                    .filter(e -> e.getKey().defaultBlockState().is(BlockTags.LOGS)).mapToLong(Map.Entry::getValue).sum();
        }

        double own() {
            String prefix = CRAGS.equals(this.biome) ? "terrains:crags_" : "terrains:sea_";
            return spent(name -> name.startsWith(prefix));
        }

        int rockTypes() {
            long total = this.faces.values().stream().mapToLong(Long::longValue).sum();
            return (int) this.faces.values().stream().filter(count -> count >= 0.05 * total).count();
        }

        double share(Map<String, Long> map, Set<String> names) {
            long total = map.values().stream().mapToLong(Long::longValue).sum();
            long part = map.entrySet().stream().filter(e -> names.contains(e.getKey())).mapToLong(Map.Entry::getValue).sum();
            return 100.0 * part / Math.max(1, total);
        }
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(terrains, access);
        Map<String, Site> sites = new LinkedHashMap<>();
        for (String[] key : new String[][]{{CRAGS, "temperate"}, {CRAGS, "warm"}, {CRAGS, "hot"}, {CLIFFS, "temperate"}, {CLIFFS, "warm"}, {FOREST, ""}, {PEAKS, ""}}) {
            sites.put(key[0] + " " + key[1], new Site(key[0], key[1]));
        }
        long land = 0;
        long crags = 0;
        long cliffs = 0;
        long stony = 0;
        StringBuilder locates = new StringBuilder();
        int unlocated = 0;
        double slowest = 0;
        boolean warmed = false;
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", terrains, access, seed, heights);
            if (!(probe.generator().getBiomeSource() instanceof MultiNoiseBiomeSource source)) {
                return "Terrains does not use a multi-noise biome source\n";
            }
            Climate.Sampler sampler = probe.random().sampler();
            String[] grid = new String[N * N];
            float[] warmth = new float[N * N];
            Parallel.forEachRow(N, row -> {
                for (int column = 0; column < N; column++) {
                    DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(ORIGIN + column * STEP + STEP / 2, CaveTable.SURFACE_SAMPLE_Y,
                            ORIGIN + row * STEP + STEP / 2);
                    float temperature = (float) sampler.temperature().compute(point);
                    Climate.TargetPoint target = Climate.target(temperature, (float) sampler.humidity().compute(point),
                            (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F,
                            (float) sampler.weirdness().compute(point));
                    grid[row * N + column] = GeneratorProbe.biomeName(source.getNoiseBiome(target));
                    warmth[row * N + column] = temperature;
                }
            }, Parallel.Progress.NONE);
            for (String name : grid) {
                if (name.contains("ocean") || name.contains("river")) {
                    continue;
                }
                land++;
                if (CRAGS.equals(name)) {
                    crags++;
                } else if (CLIFFS.equals(name)) {
                    cliffs++;
                } else if ("minecraft:stony_peaks".equals(name)) {
                    stony++;
                }
            }
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            for (Site site : sites.values()) {
                decorator.timeFeatures(true);
                int wanted = CLIFFS.equals(site.biome) ? 3 : 2;
                List<int[]> spots = spots(grid, warmth, site, wanted, seed);
                for (int[] spot : spots) {
                    if (!warmed) {
                        measure(new Site(site.biome, site.climate), carved, decorator, access, probe, seed, spot[0], spot[1], heights);
                        warmed = true;
                        decorator.timeFeatures(true);
                    }
                    String line = measure(site, carved, decorator, access, probe, seed, spot[0], spot[1], heights);
                    progress.accept(String.format(Locale.ROOT, "seed %d %s at %d %d: %s", seed, site.label(), spot[0], spot[1], line));
                }
                decorator.timings().forEach((name, nanos) -> site.timings.merge(name, nanos, Long::sum));
                decorator.timeFeatures(false);
                if (CRAGS.equals(site.biome) || CLIFFS.equals(site.biome)) {
                    for (int[] spot : spots) {
                        FeatureCensus.Tally tally = new FeatureCensus.Tally();
                        decorator.tally(tally);
                        int minX = (spot[0] >> 4) * 16 - 32;
                        int minZ = (spot[1] >> 4) * 16 - 32;
                        GeneratedArea.generate(carved, decorator, access, probe, seed, minX, minZ, minX + WIDTH - 1, minZ + WIDTH - 1);
                        decorator.tally(null);
                        tally.addTo(site.placed, new HashMap<>());
                    }
                }
            }
            LevelReader level = LocateCheck.heightsOnly(heights);
            for (String target : List.of(CRAGS, CLIFFS)) {
                ResourceKey<Biome> key = ResourceKey.create(Registries.BIOME, Objects.requireNonNull(ResourceLocation.tryParse(target)));
                for (int[] from : FROM) {
                    BlockPos origin = new BlockPos(from[0], from[1], from[2]);
                    long begin = System.nanoTime();
                    Pair<BlockPos, Holder<Biome>> found = source.findClosestBiome3d(origin, 6400, 32, 64, holder -> holder.is(key), sampler, level);
                    double seconds = (System.nanoTime() - begin) / 1e9;
                    slowest = Math.max(slowest, seconds);
                    if (found == null) {
                        unlocated++;
                    }
                    String line = String.format(Locale.ROOT, "seed %d: /locate biome %s from %s took %.2f s: %s", seed, target, origin.toShortString(), seconds,
                            found == null ? "not found" : found.getFirst().toShortString() + " (" + (int) Math.sqrt(found.getFirst().distSqr(origin)) + " blocks)");
                    locates.append("  ").append(line).append('\n');
                    progress.accept(line);
                }
            }
        }
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "Crags and sea cliffs, seeds %s: survey of %,d x %,d blocks every %d blocks; decorated %dx%d windows, the inner %dx%d measured%n",
                Arrays.toString(seeds), N * STEP, N * STEP, STEP, WIDTH, WIDTH, WIDTH - 2 * MARGIN, WIDTH - 2 * MARGIN));
        double stonyShare = 100.0 * stony / Math.max(1, land);
        out.append(String.format(Locale.ROOT, "Of the land: crags %.2f %%, sea cliffs %.2f %%, stony peaks %.2f %% (vanilla stony peaks %.2f %%)%n%n",
                100.0 * crags / Math.max(1, land), 100.0 * cliffs / Math.max(1, land), stonyShare, VANILLA_STONY));
        double forestMillis = sites.get(FOREST + " ").perChunk();
        double peakMillis = sites.get(PEAKS + " ").perChunk();
        for (Site s : sites.values()) {
            if (s.windows == 0) {
                out.append(s.label()).append(": no window found\n");
                continue;
            }
            out.append(String.format(Locale.ROOT, "%s: %d windows, %d chunks, %d columns of the biome (%.0f %% steep); decoration %.1f ms a chunk (%.2fx forest, %.2fx jagged peaks); far writes %d; unstable blocks %d%n",
                    s.label(), s.windows, s.chunks, s.columns, 100.0 * s.steep / Math.max(1, s.columns), s.perChunk(), s.perChunk() / Math.max(1e-9, forestMillis), s.perChunk() / Math.max(1e-9, peakMillis), s.far,
                    s.problems));
            out.append("  ground: ").append(shares(s.ground, 9)).append('\n');
            out.append(String.format(Locale.ROOT, "  exposed rock (%d types with 5 %%+): %s%n", s.rockTypes(), shares(s.faces, 9)));
            out.append(String.format(Locale.ROOT, "  trees: %.2f trunks a chunk; %s%n", s.trunks * 256.0 / Math.max(1, s.columns), shares(s.logs, 6)));
            StringBuilder costs = new StringBuilder();
            s.timings.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(10)
                    .forEach(e -> costs.append(String.format(Locale.ROOT, "%s %.2f; ", e.getKey(), e.getValue() / 1e6 / Math.max(1, s.chunks))));
            out.append("  dearest features (thread ms a chunk): ").append(costs).append('\n');
            if (!s.placed.isEmpty()) {
                StringBuilder own = new StringBuilder();
                s.placed.forEach((name, blocks) -> {
                    if (name.startsWith("terrains:crags_") || name.startsWith("terrains:sea_")) {
                        own.append(String.format(Locale.ROOT, "%s %d; ", name.substring(9), blocks.values().stream().mapToInt(Integer::intValue).sum()));
                    }
                });
                out.append(String.format(Locale.ROOT, "  %.0f %% of the columns dry; own trees %.2f logs a chunk; blocks by own feature: %s%n", 100.0 * s.dry / Math.max(1, s.columns),
                        s.ownLogs() / (double) Math.max(1, s.chunks), own));
            }
            out.append(String.format(Locale.ROOT, "  own features %.2f ms a chunk; the deep dark's sculk below %.2f ms%n", s.own(), s.spent(name -> name.contains("sculk"))));
            if (CLIFFS.equals(s.biome)) {
                List<Integer> sorted = new ArrayList<>(s.stacks);
                Collections.sort(sorted);
                out.append(String.format(Locale.ROOT, "  sea stacks: %d, heights above the water %s; rock-over-water columns %d; gravel on %.0f %% of the foot (ground at y %d-%d)%n",
                        sorted.size(), sorted, s.archColumns, 100.0 * s.footGravel / Math.max(1, s.footColumns), SEA - 5, SEA + 1));
            }
            for (String note : s.notes) {
                out.append("  ").append(note).append('\n');
            }
        }
        out.append('\n').append(locates).append('\n');
        List<Site> cragSites = sites.values().stream().filter(s -> CRAGS.equals(s.biome) && s.windows > 0).toList();
        List<Site> cliffSites = sites.values().stream().filter(s -> CLIFFS.equals(s.biome) && s.windows > 0).toList();
        check(out, stonyShare <= 1.5 * VANILLA_STONY, "stony peaks at most 1.5x vanilla's share of the land", String.format(Locale.ROOT, "%.2f %% vs %.2f %%", stonyShare, VANILLA_STONY));
        check(out, !cragSites.isEmpty() && cragSites.stream().allMatch(s -> s.rockTypes() >= 3), "crags: 3+ rock types (5 %+ each) on the exposed rock", types(cragSites));
        check(out, !cliffSites.isEmpty() && cliffSites.stream().allMatch(s -> s.rockTypes() >= 3), "sea cliffs: 3+ rock types (5 %+ each) on the exposed rock", types(cliffSites));
        Site temperate = sites.get(CRAGS + " temperate");
        Site warm = sites.get(CRAGS + " warm");
        double coolGranite = temperate.share(temperate.faces, Set.of("granite"));
        double warmGranite = warm.share(warm.faces, Set.of("granite"));
        check(out, temperate.windows > 0 && warm.windows > 0 && warmGranite >= coolGranite + 4, "granite bands mark the warm crags",
                String.format(Locale.ROOT, "warm %.1f %%, temperate %.1f %%", warmGranite, coolGranite));
        Map<String, Long> cragGround = new TreeMap<>();
        long cragColumns = 0;
        long cragTrunks = 0;
        for (Site s : cragSites) {
            s.ground.forEach((k, v) -> cragGround.merge(k, v, Long::sum));
            cragColumns += s.columns;
            cragTrunks += s.trunks;
        }
        double soil = temperate.share(cragGround, SOIL);
        check(out, soil >= 15 && soil <= 50, "crags: grass and coarse dirt ledges on 15-50 % of the dry ground", String.format(Locale.ROOT, "%.1f %%", soil));
        double trees = cragTrunks * 256.0 / Math.max(1, cragColumns);
        check(out, trees >= 0.3 && trees <= 3, "crags: 0.3-3 ledge trees a chunk", String.format(Locale.ROOT, "%.2f", trees));
        StringBuilder climates = new StringBuilder();
        boolean matched = true;
        for (Site s : cragSites) {
            if (s.trunks < 3) {
                continue;
            }
            double share = s.share(s.logs, CLIMATE_LOGS.get(s.climate));
            matched &= share >= 50;
            climates.append(String.format(Locale.ROOT, "%s %.0f %% ", s.climate, share));
        }
        check(out, matched && climates.length() > 0, "ledge trees follow the climate (spruce or oak where temperate, oak or birch where warm, jungle where hot)",
                climates.toString().trim());
        List<Integer> stacks = new ArrayList<>();
        int cliffWindows = 0;
        long archColumns = 0;
        long foot = 0;
        long footGravel = 0;
        for (Site s : cliffSites) {
            stacks.addAll(s.stacks);
            cliffWindows += s.windows;
            archColumns += s.archColumns;
            foot += s.footColumns;
            footGravel += s.footGravel;
        }
        Collections.sort(stacks);
        int median = stacks.isEmpty() ? 0 : stacks.get(stacks.size() / 2);
        int tallest = stacks.isEmpty() ? 0 : stacks.get(stacks.size() - 1);
        check(out, stacks.size() * 2 >= cliffWindows && median >= 8 && tallest <= 31, "sea stacks: one or more per two windows, 8-30 blocks above the water",
                String.format(Locale.ROOT, "%d in %d windows, median %d, tallest %d", stacks.size(), cliffWindows, median, tallest));
        check(out, archColumns >= 4, "rock spans over the water (arches) occur", archColumns + " columns");
        double gravel = 100.0 * footGravel / Math.max(1, foot);
        check(out, gravel >= 50, "a gravel foot along the sea cliffs", String.format(Locale.ROOT, "%.0f %% of %d columns", gravel, foot));
        double worstCrags = cragSites.stream().mapToDouble(Site::own).max().orElse(0);
        double worstCliffs = cliffSites.stream().mapToDouble(Site::own).max().orElse(0);
        check(out, worstCrags > 0 && worstCrags <= 0.25 * forestMillis, "the crags' own features cost at most a quarter of a forest chunk's decoration",
                String.format(Locale.ROOT, "worst %.2f ms vs %.1f ms", worstCrags, forestMillis));
        check(out, worstCliffs > 0 && worstCliffs <= 0.25 * forestMillis, "the sea cliffs' own features cost at most a quarter of a forest chunk's decoration",
                String.format(Locale.ROOT, "worst %.2f ms vs %.1f ms", worstCliffs, forestMillis));
        long far = sites.values().stream().mapToLong(s -> s.far).sum();
        check(out, far == 0, "no writes beyond the 3x3 chunks", Long.toString(far));
        check(out, unlocated == 0, "/locate finds both biomes from every start", String.format(Locale.ROOT, "%d missed, slowest %.2f s", unlocated, slowest));
        out.append(String.format(Locale.ROOT, "%nTook %.0f s%n", (System.nanoTime() - start) / 1e9));
        return out.toString();
    }

    private static String types(List<Site> sites) {
        StringBuilder out = new StringBuilder();
        for (Site s : sites) {
            out.append(s.climate).append(' ').append(s.rockTypes()).append(' ');
        }
        return out.toString().trim();
    }

    private static void check(StringBuilder out, boolean pass, String what, String value) {
        out.append(pass ? "PASS  " : "FAIL  ").append(what).append("  [").append(value).append("]\n");
    }

    private static String shares(Map<String, Long> map, int limit) {
        long total = map.values().stream().mapToLong(Long::longValue).sum();
        StringBuilder out = new StringBuilder();
        map.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(limit)
                .forEach(e -> out.append(String.format(Locale.ROOT, "%s %.1f %%; ", e.getKey(), 100.0 * e.getValue() / Math.max(1, total))));
        return out.toString().trim();
    }

    private static String climate(double temperature) {
        return temperature >= HOT ? "hot" : temperature >= WARM ? "warm" : "temperate";
    }

    private static List<int[]> spots(String[] grid, float[] warmth, Site site, int wanted, long seed) {
        List<Integer> candidates = new ArrayList<>();
        int least = CLIFFS.equals(site.biome) ? 3 : 5;
        for (int z = 2; z < N - 2; z++) {
            for (int x = 2; x < N - 2; x++) {
                int i = z * N + x;
                if (!site.biome.equals(grid[i]) || !site.climate.isEmpty() && !site.climate.equals(climate(warmth[i]))) {
                    continue;
                }
                int same = 0;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (site.biome.equals(grid[(z + dz) * N + x + dx])) {
                            same++;
                        }
                    }
                }
                if (same >= least) {
                    candidates.add(i);
                }
            }
        }
        Collections.shuffle(candidates, new Random(seed ^ site.label().hashCode()));
        List<int[]> chosen = new ArrayList<>();
        for (int cell : candidates) {
            int x = ORIGIN + (cell % N) * STEP + STEP / 2;
            int z = ORIGIN + (cell / N) * STEP + STEP / 2;
            boolean apart = chosen.stream().allMatch(p -> (long) (p[0] - x) * (p[0] - x) + (long) (p[1] - z) * (p[1] - z) >= (long) SPREAD * SPREAD);
            if (apart) {
                chosen.add(new int[]{x, z});
                if (chosen.size() == wanted) {
                    break;
                }
            }
        }
        return chosen;
    }

    private static boolean inner(int dx, int dz) {
        return dx >= MARGIN && dz >= MARGIN && dx < WIDTH - MARGIN && dz < WIDTH - MARGIN;
    }

    private static String path(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    private static String measure(Site site, CarvedChunks carved, Decorator decorator, RegistryAccess access, GeneratorProbe probe, long seed, int x, int z,
                                  LevelHeightAccessor heights) {
        int minX = (x >> 4) * 16 - 32;
        int minZ = (z >> 4) * 16 - 32;
        GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, minX, minZ, minX + WIDTH - 1, minZ + WIDTH - 1);
        site.windows++;
        site.chunks += area.chunks();
        site.millis += area.decorateMillis() * area.chunks();
        site.far += area.farWrites();
        for (Map.Entry<String, LongArrayList> problem : area.unstable().entrySet()) {
            site.problems += problem.getValue().size();
            if (site.notes.size() < 6) {
                site.notes.add(area.describe(problem.getKey(), problem.getValue()));
            }
        }
        int minY = heights.getMinBuildHeight();
        int[] ground = new int[WIDTH * WIDTH];
        String[] top = new String[WIDTH * WIDTH];
        boolean[] wet = new boolean[WIDTH * WIDTH];
        String[] trunk = new String[WIDTH * WIDTH];
        boolean[] arch = new boolean[WIDTH * WIDTH];
        for (int dz = 0; dz < WIDTH; dz++) {
            for (int dx = 0; dx < WIDTH; dx++) {
                int bx = minX + dx;
                int bz = minZ + dz;
                int i = dz * WIDTH + dx;
                ground[i] = Integer.MIN_VALUE;
                int from = area.chunk(bx, bz).getHeight(Heightmap.Types.WORLD_SURFACE, bx & 15, bz & 15);
                int lastLog = Integer.MIN_VALUE;
                String lastLogName = null;
                for (int y = from; y >= minY; y--) {
                    BlockState state = area.state(bx, y, bz);
                    if (state.isAir()) {
                        continue;
                    }
                    if (state.is(BlockTags.LOGS)) {
                        if (state.hasProperty(RotatedPillarBlock.AXIS) && state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y) {
                            lastLog = y;
                            lastLogName = path(state);
                        }
                        continue;
                    }
                    if (state.is(BlockTags.LEAVES) || GeneratedArea.plant(state) && state.getFluidState().isEmpty() || state.is(Blocks.SNOW)) {
                        continue;
                    }
                    if (!state.getFluidState().isEmpty() && !state.isSolid()) {
                        wet[i] = true;
                        continue;
                    }
                    ground[i] = y;
                    top[i] = path(state);
                    if (lastLog == y + 1) {
                        trunk[i] = lastLogName;
                    }
                    break;
                }
                if (ground[i] >= SEA) {
                    boolean solid = true;
                    for (int y = ground[i] - 1; y >= Math.max(minY, ground[i] - 48); y--) {
                        BlockState below = area.state(bx, y, bz);
                        if (!below.getFluidState().isEmpty()) {
                            arch[i] = y < SEA && y >= SEA - 4;
                            break;
                        }
                        if (below.isAir()) {
                            solid = false;
                        } else if (!solid) {
                            break;
                        }
                    }
                }
            }
        }
        long counted = 0;
        long arches = 0;
        for (int dz = MARGIN; dz < WIDTH - MARGIN; dz++) {
            for (int dx = MARGIN; dx < WIDTH - MARGIN; dx++) {
                int i = dz * WIDTH + dx;
                if (arch[i]) {
                    arches++;
                }
                if (ground[i] == Integer.MIN_VALUE) {
                    continue;
                }
                int bx = minX + dx;
                int bz = minZ + dz;
                if (!site.biome.equals(GeneratorProbe.biomeName(area.biome(bx, ground[i], bz)))) {
                    continue;
                }
                counted++;
                site.columns++;
                if (!wet[i]) {
                    site.dry++;
                    site.ground.merge(top[i], 1L, Long::sum);
                }
                int east = ground[i + 1];
                int west = ground[i - 1];
                int south = ground[i + WIDTH];
                int north = ground[i - WIDTH];
                if (Math.max(Math.abs(east - west), Math.abs(south - north)) >= 4) {
                    site.steep++;
                }
                int low = Math.min(Math.min(east, west), Math.min(south, north));
                int bottom = Math.max(Math.min(ground[i], low + 1), ground[i] - 64);
                int lowest = CLIFFS.equals(site.biome) ? Math.max(bottom, SEA + 1) : bottom;
                for (int y = ground[i]; y >= lowest; y--) {
                    String name = path(area.state(bx, y, bz));
                    if (ROCK.contains(name)) {
                        site.faces.merge(name, 1L, Long::sum);
                    }
                }
                if (trunk[i] != null) {
                    site.trunks++;
                    site.logs.merge(trunk[i], 1L, Long::sum);
                }
                if (CLIFFS.equals(site.biome) && ground[i] >= SEA - 5 && ground[i] <= SEA + 1) {
                    site.footColumns++;
                    if ("gravel".equals(top[i])) {
                        site.footGravel++;
                    }
                }
            }
        }
        site.archColumns += arches;
        int found = CLIFFS.equals(site.biome) ? stacks(site, ground, wet) : 0;
        return String.format(Locale.ROOT, "%d columns of the biome, %d sea stacks, %d rock-over-water columns, %.1f ms a chunk, %d far writes",
                counted, found, arches, area.decorateMillis(), area.farWrites());
    }

    private static int stacks(Site site, int[] ground, boolean[] wet) {
        boolean[] high = new boolean[WIDTH * WIDTH];
        for (int i = 0; i < high.length; i++) {
            high[i] = ground[i] != Integer.MIN_VALUE && ground[i] >= SEA + 1;
        }
        boolean[] seen = new boolean[high.length];
        int[] queue = new int[high.length];
        int found = 0;
        for (int i = 0; i < high.length; i++) {
            if (!high[i] || seen[i]) {
                continue;
            }
            int head = 0;
            int tail = 0;
            queue[tail++] = i;
            seen[i] = true;
            boolean isolated = true;
            int peak = Integer.MIN_VALUE;
            long sumX = 0;
            long sumZ = 0;
            while (head < tail) {
                int cell = queue[head++];
                int cx = cell % WIDTH;
                int cz = cell / WIDTH;
                sumX += cx;
                sumZ += cz;
                peak = Math.max(peak, ground[cell]);
                if (cx == 0 || cz == 0 || cx == WIDTH - 1 || cz == WIDTH - 1) {
                    isolated = false;
                    continue;
                }
                for (int next : new int[]{cell + 1, cell - 1, cell + WIDTH, cell - WIDTH}) {
                    if (high[next]) {
                        if (!seen[next]) {
                            seen[next] = true;
                            queue[tail++] = next;
                        }
                    } else if (!wet[next] || ground[next] == Integer.MIN_VALUE || ground[next] >= SEA) {
                        isolated = false;
                    }
                }
            }
            if (isolated && tail <= MAX_STACK && inner((int) (sumX / tail), (int) (sumZ / tail))) {
                site.stacks.add(peak - (SEA - 1));
                found++;
            }
        }
        return found;
    }
}

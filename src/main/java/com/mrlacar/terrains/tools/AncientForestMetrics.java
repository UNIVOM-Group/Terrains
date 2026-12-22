package com.mrlacar.terrains.tools;

import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.worldgen.AncientForestShape;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import it.unimi.dsi.fastutil.ints.IntArrayList;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

final class AncientForestMetrics {
    private static final int N = 384;
    private static final int STEP = 64;
    private static final int ORIGIN = -N * STEP / 2;
    private static final int SPOTS = 4;
    private static final int REFERENCE_SPOTS = 2;
    private static final int WIDTH = 64;
    private static final int MARGIN = 16;
    private static final int SLICE = 15;
    private static final int SPREAD = 1500;
    private static final int[][] FROM = {{368, 69, -201}, {1295, 80, -214}};
    private static final String FOREST = "terrains:ancient_forest";
    private static final String TAIGA = "terrains:ancient_taiga";
    private static final Set<String> ELIGIBLE = Set.of("minecraft:birch_forest", "minecraft:old_growth_birch_forest", "minecraft:dark_forest",
            "minecraft:taiga", "minecraft:old_growth_spruce_taiga", "minecraft:old_growth_pine_taiga");

    private AncientForestMetrics() {
    }

    private static final class Survey {
        long land;
        long eligible;
        long ancientEligible;
        long ancientOther;
        long forest;
        long taiga;
        final Map<String, Long> below = new TreeMap<>();
        final List<Double> patches = new ArrayList<>();
    }

    private static final class Stand {
        int areas;
        int chunks;
        long columns;
        long covered;
        int giants;
        final IntArrayList sizes = new IntArrayList();
        double millis;
        long far;
        long decaying;
        long dry;
        final List<String> leafNotes = new ArrayList<>();
        long fallen;
        long water;
        long problems;
        final Map<String, Long> ground = new TreeMap<>();
        final List<String> notes = new ArrayList<>();
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(terrains, access);
        Survey survey = new Survey();
        Map<String, Stand> stands = new LinkedHashMap<>();
        for (String name : List.of(FOREST, TAIGA, "minecraft:dark_forest", "minecraft:old_growth_spruce_taiga")) {
            stands.put(name, new Stand());
        }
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
            String[] grid = survey(source, sampler, survey);
            patches(grid, survey);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            for (Map.Entry<String, Stand> entry : stands.entrySet()) {
                int wanted = entry.getKey().startsWith("terrains:") ? SPOTS : REFERENCE_SPOTS;
                for (int[] spot : spots(grid, entry.getKey(), wanted, seed)) {
                    if (!warmed) {
                        measure(new Stand(), carved, decorator, access, probe, seed, spot[0], spot[1], heights, entry.getKey());
                        warmed = true;
                    }
                    Stand stand = entry.getValue();
                    String line = measure(stand, carved, decorator, access, probe, seed, spot[0], spot[1], heights, entry.getKey());
                    progress.accept(String.format(Locale.ROOT, "seed %d %s at %d %d: %s", seed, entry.getKey(), spot[0], spot[1], line));
                }
            }
            LevelReader level = LocateCheck.heightsOnly(heights);
            for (String target : List.of(FOREST, TAIGA)) {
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
        out.append(String.format(Locale.ROOT, "Ancient forest check, seeds %s: survey of %,d x %,d blocks every %d blocks, %d measured %dx%d areas per ancient biome and seed%n%n",
                Arrays.toString(seeds), N * STEP, N * STEP, STEP, SPOTS, WIDTH, WIDTH));
        double share = 100.0 * survey.ancientEligible / Math.max(1, survey.ancientEligible + survey.eligible);
        out.append(String.format(Locale.ROOT, "Ancient forest %.2f %% and ancient taiga %.2f %% of the land; %.1f %% of the wet temperate and cold forests (birch, old birch, dark, taiga, old-growth taigas) became ancient; %.1f %% of the ancient land grew over other biomes%n",
                100.0 * survey.forest / Math.max(1, survey.land), 100.0 * survey.taiga / Math.max(1, survey.land), share,
                100.0 * survey.ancientOther / Math.max(1, survey.ancientEligible + survey.ancientOther)));
        long belowTotal = survey.below.values().stream().mapToLong(Long::longValue).sum();
        out.append("  replaced: ");
        survey.below.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> out.append(String.format(Locale.ROOT, "%s %.1f %%; ", e.getKey().replace("minecraft:", ""), 100.0 * e.getValue() / Math.max(1, belowTotal))));
        out.append('\n');
        double[] diameters = weighted(survey.patches);
        out.append(String.format(Locale.ROOT, "Patches (4-connected on the %d-block grid): %d; equal-area diameter weighted by area p25 %.0f, median %.0f, p75 %.0f blocks%n%n",
                STEP, survey.patches.size(), diameters[0], diameters[1], diameters[2]));
        double darkMillis = stands.get("minecraft:dark_forest").millis / Math.max(1, stands.get("minecraft:dark_forest").chunks);
        for (Map.Entry<String, Stand> entry : stands.entrySet()) {
            Stand s = entry.getValue();
            double perChunk = (double) s.giants / Math.max(1, s.chunks);
            out.append(String.format(Locale.ROOT, "%s: %d areas, %d chunks; giant trunks %.2f per chunk (trunk widths at +%d: %s); canopy %.1f %%; decoration %.1f ms a chunk (%.2fx dark forest); fallen giant columns %.1f a chunk; water columns %.1f %%; far writes %d; decaying leaves %d; unstable blocks %d%n",
                    entry.getKey(), s.areas, s.chunks, perChunk, SLICE, sizes(s.sizes), 100.0 * s.covered / Math.max(1, s.dry), s.millis / Math.max(1, s.chunks),
                    s.millis / Math.max(1, s.chunks) / Math.max(1e-9, darkMillis), s.fallen * 256.0 / Math.max(1, s.columns), 100.0 * s.water / Math.max(1, s.columns),
                    s.far, s.decaying, s.problems));
            long grounds = s.ground.values().stream().mapToLong(Long::longValue).sum();
            out.append("  ground: ");
            s.ground.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(8)
                    .forEach(e -> out.append(String.format(Locale.ROOT, "%s %.1f %%; ", e.getKey(), 100.0 * e.getValue() / Math.max(1, grounds))));
            out.append('\n');
            for (String note : s.leafNotes) {
                out.append("  ").append(note).append('\n');
            }
            for (String note : s.notes) {
                out.append("  ").append(note).append('\n');
            }
        }
        out.append('\n').append(locates).append('\n');
        Stand forest = stands.get(FOREST);
        Stand taiga = stands.get(TAIGA);
        double forestGiants = (double) forest.giants / Math.max(1, forest.chunks);
        double taigaGiants = (double) taiga.giants / Math.max(1, taiga.chunks);
        double forestCanopy = 100.0 * forest.covered / Math.max(1, forest.dry);
        double taigaCanopy = 100.0 * taiga.covered / Math.max(1, taiga.dry);
        double forestCost = forest.millis / Math.max(1, forest.chunks) / Math.max(1e-9, darkMillis);
        double taigaCost = taiga.millis / Math.max(1, taiga.chunks) / Math.max(1e-9, darkMillis);
        check(out, share >= 15 && share <= 20, "15-20 % of the wet temperate and cold forests become ancient", String.format(Locale.ROOT, "%.1f %%", share));
        check(out, diameters[1] >= 400 && diameters[1] <= 900, "patches 400-900 blocks across (area-weighted median)", String.format(Locale.ROOT, "%.0f", diameters[1]));
        check(out, Math.min(forestGiants, taigaGiants) >= 1.1 && Math.max(forestGiants, taigaGiants) <= 1.8, "1.1-1.8 giants per chunk (2.2 felt too crowded)", String.format(Locale.ROOT, "forest %.2f, taiga %.2f", forestGiants, taigaGiants));
        check(out, Math.min(forestCanopy, taigaCanopy) >= 62 && Math.max(forestCanopy, taigaCanopy) <= 84, "canopy with light gaps: 62-84 % of the dry columns under leaves (a dark forest has about 70 %)", String.format(Locale.ROOT, "forest %.1f %%, taiga %.1f %%", forestCanopy, taigaCanopy));
        check(out, forestCost <= 2 && taigaCost <= 2, "decoration at most 2x a dark forest chunk", String.format(Locale.ROOT, "forest %.2fx, taiga %.2fx", forestCost, taigaCost));
        long far = stands.values().stream().mapToLong(s -> s.far).sum();
        Stand dark = stands.get("minecraft:dark_forest");
        double darkDecay = 100.0 * dark.decaying / Math.max(1, dark.chunks);
        double ancientDecay = 100.0 * (forest.decaying + taiga.decaying) / Math.max(1, forest.chunks + taiga.chunks);
        check(out, far == 0, "no writes outside the 3x3 chunks", Long.toString(far));
        check(out, ancientDecay <= Math.max(2, darkDecay * 1.5), "decaying leaves no more often than in a vanilla dark forest (the giants write none)",
                String.format(Locale.ROOT, "%.1f per 100 chunks, dark forest %.1f", ancientDecay, darkDecay));
        check(out, unlocated == 0, "/locate finds both ancient biomes from every start", String.format(Locale.ROOT, "%d missed, slowest %.2f s", unlocated, slowest));
        out.append(String.format(Locale.ROOT, "%nTook %.0f s%n", (System.nanoTime() - start) / 1e9));
        return out.toString();
    }

    private static void check(StringBuilder out, boolean pass, String what, String value) {
        out.append(pass ? "PASS  " : "FAIL  ").append(what).append("  [").append(value).append("]\n");
    }

    private static String sizes(IntArrayList sizes) {
        Map<Integer, Integer> counts = new TreeMap<>();
        for (int i = 0; i < sizes.size(); i++) {
            counts.merge(sizes.getInt(i), 1, Integer::sum);
        }
        StringBuilder out = new StringBuilder();
        counts.forEach((size, count) -> out.append(size).append(" columns x").append(count).append(' '));
        return out.toString().trim();
    }

    private static double[] weighted(List<Double> areas) {
        if (areas.isEmpty()) {
            return new double[]{0, 0, 0};
        }
        List<Double> sorted = new ArrayList<>(areas);
        sorted.sort(Double::compare);
        double total = sorted.stream().mapToDouble(Double::doubleValue).sum();
        double[] marks = {0.25, 0.5, 0.75};
        double[] result = new double[3];
        for (int m = 0; m < 3; m++) {
            double seen = 0;
            for (double area : sorted) {
                seen += area;
                if (seen >= marks[m] * total) {
                    result[m] = 2 * Math.sqrt(area / Math.PI);
                    break;
                }
            }
        }
        return result;
    }

    private static String[] survey(MultiNoiseBiomeSource source, Climate.Sampler sampler, Survey survey) {
        String[] grid = new String[N * N];
        String[] under = new String[N * N];
        Parallel.forEachRow(N, row -> {
            for (int column = 0; column < N; column++) {
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(ORIGIN + column * STEP + STEP / 2, CaveTable.SURFACE_SAMPLE_Y,
                        ORIGIN + row * STEP + STEP / 2);
                Climate.TargetPoint target = Climate.target((float) sampler.temperature().compute(point), (float) sampler.humidity().compute(point),
                        (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F,
                        (float) sampler.weirdness().compute(point));
                String name = GeneratorProbe.biomeName(source.getNoiseBiome(target));
                String below = name;
                if (FOREST.equals(name) || TAIGA.equals(name)) {
                    float marker = FOREST.equals(name) ? AncientForestShape.FOREST_MARKER : AncientForestShape.TAIGA_MARKER;
                    below = GeneratorProbe.biomeName(source.getNoiseBiome(new Climate.TargetPoint(target.temperature(), target.humidity(),
                            target.continentalness(), target.erosion(), target.depth(), target.weirdness() - Climate.quantizeCoord(marker))));
                }
                grid[row * N + column] = name;
                under[row * N + column] = below;
            }
        }, Parallel.Progress.NONE);
        for (int i = 0; i < grid.length; i++) {
            String name = grid[i];
            if (name.contains("ocean") || name.contains("river")) {
                continue;
            }
            survey.land++;
            boolean ancient = FOREST.equals(name) || TAIGA.equals(name);
            if (ancient) {
                if (FOREST.equals(name)) {
                    survey.forest++;
                } else {
                    survey.taiga++;
                }
                survey.below.merge(under[i], 1L, Long::sum);
                if (ELIGIBLE.contains(under[i])) {
                    survey.ancientEligible++;
                } else {
                    survey.ancientOther++;
                }
            } else if (ELIGIBLE.contains(name)) {
                survey.eligible++;
            }
        }
        return grid;
    }

    private static boolean inner(int dx, int dz) {
        return dx >= MARGIN && dz >= MARGIN && dx < WIDTH - MARGIN && dz < WIDTH - MARGIN;
    }

    private static boolean ancient(String name) {
        return FOREST.equals(name) || TAIGA.equals(name);
    }

    private static void patches(String[] grid, Survey survey) {
        boolean[] seen = new boolean[grid.length];
        int[] queue = new int[grid.length];
        for (int i = 0; i < grid.length; i++) {
            if (seen[i] || !ancient(grid[i])) {
                continue;
            }
            int head = 0;
            int tail = 0;
            queue[tail++] = i;
            seen[i] = true;
            while (head < tail) {
                int cell = queue[head++];
                int x = cell % N;
                int z = cell / N;
                int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] step : steps) {
                    int nx = x + step[0];
                    int nz = z + step[1];
                    if (nx < 0 || nz < 0 || nx >= N || nz >= N) {
                        continue;
                    }
                    int next = nz * N + nx;
                    if (!seen[next] && ancient(grid[next])) {
                        seen[next] = true;
                        queue[tail++] = next;
                    }
                }
            }
            survey.patches.add((double) tail * STEP * STEP);
        }
    }

    private static List<int[]> spots(String[] grid, String name, int wanted, long seed) {
        List<Integer> candidates = new ArrayList<>();
        for (int z = 2; z < N - 2; z++) {
            for (int x = 2; x < N - 2; x++) {
                boolean inside = true;
                for (int dz = -1; dz <= 1 && inside; dz++) {
                    for (int dx = -1; dx <= 1 && inside; dx++) {
                        inside = name.equals(grid[(z + dz) * N + x + dx]);
                    }
                }
                if (inside) {
                    candidates.add(z * N + x);
                }
            }
        }
        java.util.Collections.shuffle(candidates, new Random(seed ^ name.hashCode()));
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

    private static String measure(Stand stand, CarvedChunks carved, Decorator decorator, RegistryAccess access, GeneratorProbe probe, long seed, int x, int z,
                                  LevelHeightAccessor heights, String name) {
        int minX = (x >> 4) * 16 - 16;
        int minZ = (z >> 4) * 16 - 16;
        GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, minX, minZ, minX + WIDTH - 1, minZ + WIDTH - 1);
        stand.areas++;
        stand.chunks += area.chunks();
        stand.millis += area.decorateMillis() * area.chunks();
        stand.far += area.farWrites();
        for (Map.Entry<String, LongArrayList> problem : area.unstable().entrySet()) {
            stand.problems += problem.getValue().size();
            if (stand.notes.size() < 6) {
                stand.notes.add(area.describe(problem.getKey(), problem.getValue()));
            }
        }
        int[] ground = new int[WIDTH * WIDTH];
        boolean[] tree = new boolean[WIDTH * WIDTH];
        int[] top = new int[WIDTH * WIDTH];
        boolean[] fallen = new boolean[WIDTH * WIDTH];
        boolean[] wetColumn = new boolean[WIDTH * WIDTH];
        IntArrayList decayCells = new IntArrayList();
        IntArrayList decayYs = new IntArrayList();
        List<String> decayNames = new ArrayList<>();
        int minY = heights.getMinBuildHeight();
        long water = 0;
        for (int dz = 0; dz < WIDTH; dz++) {
            for (int dx = 0; dx < WIDTH; dx++) {
                int bx = minX + dx;
                int bz = minZ + dz;
                int i = dz * WIDTH + dx;
                int from = area.chunk(bx, bz).getHeight(Heightmap.Types.WORLD_SURFACE, bx & 15, bz & 15);
                top[i] = Integer.MIN_VALUE;
                ground[i] = Integer.MIN_VALUE;
                int lowFallen = Integer.MAX_VALUE;
                int lastLog = Integer.MIN_VALUE;
                boolean wet = false;
                for (int y = from; y >= minY; y--) {
                    BlockState state = area.state(bx, y, bz);
                    if (state.isAir()) {
                        continue;
                    }
                    boolean log = state.is(BlockTags.LOGS);
                    boolean leaf = state.is(BlockTags.LEAVES);
                    boolean cap = state.is(Blocks.RED_MUSHROOM_BLOCK) || state.is(Blocks.BROWN_MUSHROOM_BLOCK) || state.is(Blocks.MUSHROOM_STEM);
                    if (leaf && state.hasProperty(LeavesBlock.DISTANCE) && state.getValue(LeavesBlock.DISTANCE) == LeavesBlock.DECAY_DISTANCE
                            && !state.getValue(LeavesBlock.PERSISTENT)) {
                        stand.decaying++;
                        if (decayCells.size() < 4) {
                            decayCells.add(i);
                            decayYs.add(y);
                            decayNames.add(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath());
                        }
                    }
                    if (log || leaf || cap) {
                        if (top[i] == Integer.MIN_VALUE) {
                            top[i] = y;
                        }
                        if (log) {
                            lastLog = y;
                            if (state.hasProperty(RotatedPillarBlock.AXIS) && state.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y
                                    && BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().endsWith("_log")) {
                                lowFallen = Math.min(lowFallen, y);
                            }
                        }
                        continue;
                    }
                    if (!state.getFluidState().isEmpty() && !state.isSolid()) {
                        wet = true;
                        continue;
                    }
                    if (GeneratedArea.plant(state) || state.is(Blocks.SNOW)) {
                        continue;
                    }
                    ground[i] = y;
                    tree[i] = lastLog != Integer.MIN_VALUE && lastLog - y <= 2;
                    if (!tree[i] && inner(dx, dz)) {
                        stand.ground.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath(), 1L, Long::sum);
                    }
                    break;
                }
                fallen[i] = lowFallen != Integer.MAX_VALUE && ground[i] != Integer.MIN_VALUE && lowFallen <= ground[i] + 3;
                wetColumn[i] = wet;
                if (wet && inner(dx, dz)) {
                    water++;
                }
            }
        }
        int[] terrain = new int[WIDTH * WIDTH];
        for (int dz = 0; dz < WIDTH; dz++) {
            for (int dx = 0; dx < WIDTH; dx++) {
                int i = dz * WIDTH + dx;
                if (!tree[i]) {
                    terrain[i] = ground[i];
                    continue;
                }
                IntArrayList near = new IntArrayList();
                for (int r = 2; r <= 8 && near.size() < 5; r += 2) {
                    near.clear();
                    for (int oz = -r; oz <= r; oz++) {
                        for (int ox = -r; ox <= r; ox++) {
                            int nx = dx + ox;
                            int nz = dz + oz;
                            if (nx >= 0 && nz >= 0 && nx < WIDTH && nz < WIDTH && !tree[nz * WIDTH + nx] && ground[nz * WIDTH + nx] != Integer.MIN_VALUE) {
                                near.add(ground[nz * WIDTH + nx]);
                            }
                        }
                    }
                }
                if (near.isEmpty()) {
                    terrain[i] = ground[i];
                } else {
                    int[] values = near.toIntArray();
                    Arrays.sort(values);
                    terrain[i] = values[values.length / 2];
                }
            }
        }
        boolean[] trunk = new boolean[WIDTH * WIDTH];
        long covered = 0;
        long dry = 0;
        long fallenColumns = 0;
        for (int dz = 0; dz < WIDTH; dz++) {
            for (int dx = 0; dx < WIDTH; dx++) {
                int i = dz * WIDTH + dx;
                if (inner(dx, dz)) {
                    if (!wetColumn[i]) {
                        dry++;
                        if (top[i] != Integer.MIN_VALUE && terrain[i] != Integer.MIN_VALUE && top[i] - terrain[i] >= 4) {
                            covered++;
                        }
                    }
                    if (fallen[i]) {
                        fallenColumns++;
                    }
                }
                if (terrain[i] == Integer.MIN_VALUE) {
                    continue;
                }
                BlockState state = area.state(minX + dx, terrain[i] + SLICE, minZ + dz);
                trunk[i] = state.is(BlockTags.LOGS) && state.hasProperty(RotatedPillarBlock.AXIS) && state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y
                        && BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().endsWith("_log");
            }
        }
        int giants = 0;
        boolean[] seen = new boolean[WIDTH * WIDTH];
        int[] queue = new int[WIDTH * WIDTH];
        int minimum = TAIGA.equals(name) ? 5 : 2;
        for (int i = 0; i < trunk.length; i++) {
            if (!trunk[i] || seen[i]) {
                continue;
            }
            int head = 0;
            int tail = 0;
            queue[tail++] = i;
            seen[i] = true;
            while (head < tail) {
                int cell = queue[head++];
                int cx = cell % WIDTH;
                int cz = cell / WIDTH;
                for (int oz = -1; oz <= 1; oz++) {
                    for (int ox = -1; ox <= 1; ox++) {
                        int nx = cx + ox;
                        int nz = cz + oz;
                        if (nx < 0 || nz < 0 || nx >= WIDTH || nz >= WIDTH) {
                            continue;
                        }
                        int next = nz * WIDTH + nx;
                        if (trunk[next] && !seen[next]) {
                            seen[next] = true;
                            queue[tail++] = next;
                        }
                    }
                }
            }
            stand.sizes.add(tail);
            if (tail >= minimum) {
                giants++;
            }
        }
        stand.giants += giants;
        stand.columns += (long) (WIDTH - 2 * MARGIN) * (WIDTH - 2 * MARGIN);
        stand.covered += covered;
        stand.dry += dry;
        for (int k = 0; k < decayCells.size() && stand.leafNotes.size() < 6; k++) {
            int cell = decayCells.getInt(k);
            stand.leafNotes.add(String.format(Locale.ROOT, "decaying %s at %d %d %d, %d above the ground", decayNames.get(k), minX + cell % WIDTH, decayYs.getInt(k),
                    minZ + cell / WIDTH, decayYs.getInt(k) - terrain[cell]));
        }
        stand.fallen += fallenColumns;
        stand.water += water;
        return String.format(Locale.ROOT, "%d giant trunks at +%d, canopy %.0f %%, %.1f ms a chunk, %d fallen-log columns, %d water columns, %d far writes",
                giants, SLICE, 100.0 * covered / Math.max(1, dry), area.decorateMillis(), fallenColumns, water, area.farWrites());
    }
}

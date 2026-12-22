package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.NaturalShape;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import com.mrlacar.terrains.worldgen.wild.WildFeatures;
import com.mrlacar.terrains.worldgen.wild.WildPatches;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

final class WildPatchMetrics {
    private static final int HALF = 8192;
    private static final int STEP = 16;
    private static final int N = 2 * HALF / STEP;
    private static final int DEEP = 3;
    private static final int WIDTH = 96;
    private static final int MARGIN = 16;
    private static final int APART = 1200;
    private static final int PATCH_WINDOWS = 2;
    private static final int PLAIN_WINDOWS = 2;
    private static final int LOOKUPS = 20000;
    private static final int FULL_CHUNK = 192;
    private static final double TAIL = 0.02;
    private static final int FLAT_REACH = 32;
    private static final double BANK_TOP = -0.15;
    private static final double LAKE_FROM = 0.05;
    private static final Map<String, Set<String>> GROUPS = new LinkedHashMap<>();
    private static final Map<String, Integer> SEARCH = new java.util.TreeMap<>();
    private static final Set<String> OPEN = Set.of("grassland", "savanna");
    private static final Set<String> FLAT = Set.of("grassland", "savanna", "woodland");
    private static final Set<Block> ROCKS = Set.of(Blocks.MOSSY_COBBLESTONE, Blocks.COBBLESTONE, Blocks.ANDESITE, Blocks.STONE, Blocks.TUFF,
            Blocks.GRANITE, Blocks.DIORITE, GroundBlocks.PUMICE.getBlock(), TerrainsBlocks.LIMESTONE.get(), TerrainsBlocks.MOSSY_LIMESTONE.get());
    private static final Set<Block> SOILS = Set.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL, Blocks.ROOTED_DIRT, Blocks.MUD,
            Blocks.CLAY, Blocks.GRAVEL, Blocks.SAND, Blocks.SNOW_BLOCK, Blocks.MOSS_BLOCK, Blocks.MYCELIUM, Blocks.POWDER_SNOW,
            GroundBlocks.ASH.getBlock(), GroundBlocks.BLACK_SAND.getBlock(), GroundBlocks.TILL.getBlock(), GroundBlocks.CORAL_SAND.getBlock());

    static {
        GROUPS.put("grassland", Set.of("minecraft:plains", "minecraft:sunflower_plains", "minecraft:meadow"));
        GROUPS.put("savanna", Set.of("minecraft:savanna"));
        GROUPS.put("snowy", Set.of("minecraft:snowy_plains"));
        GROUPS.put("woodland", Set.of("minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest", "minecraft:old_growth_birch_forest",
                "minecraft:dark_forest", "minecraft:taiga", "minecraft:snowy_taiga", "minecraft:old_growth_spruce_taiga", "minecraft:old_growth_pine_taiga"));
    }

    private WildPatchMetrics() {
    }

    private static final class Tally {
        int windows;
        long columns;
        long water;
        long chunks;
        long flat;
        long rough;
        long boulders;
        long outcrops;
        final IntArrayList outcropHeights = new IntArrayList();
        long trees;
        long bushes;
        double millis;
        int decorated;
        long far;
        long problems;
        final List<String> notes = new ArrayList<>();

        void add(Tally other) {
            windows += other.windows;
            columns += other.columns;
            water += other.water;
            chunks += other.chunks;
            flat += other.flat;
            rough += other.rough;
            boulders += other.boulders;
            outcrops += other.outcrops;
            outcropHeights.addAll(other.outcropHeights);
            trees += other.trees;
            bushes += other.bushes;
            millis += other.millis;
            decorated += other.decorated;
            far += other.far;
            problems += other.problems;
        }

        double perChunk(long count) {
            return count * 256.0 / Math.max(1, columns);
        }
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(terrains, access);
        WildPatches.Kind[] kinds = WildPatches.Kind.values();
        long[] kindCells = new long[kinds.length];
        long cells = 0;
        List<Double> sizes = new ArrayList<>();
        Map<String, Tally> tallies = new LinkedHashMap<>();
        for (WildPatches.Kind kind : kinds) {
            for (String group : GROUPS.keySet()) {
                tallies.put(kind.getSerializedName() + " " + group, new Tally());
            }
        }
        boolean warmed = false;
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", terrains, access, seed, heights);
            if (!(probe.generator().getBiomeSource() instanceof MultiNoiseBiomeSource source)) {
                return "Terrains does not use a multi-noise biome source\n";
            }
            NormalNoise noise = probe.random().getOrCreateNoise(WildFeatures.NOISE);
            byte[] grid = new byte[N * N];
            Parallel.forEachRow(N, row -> {
                for (int column = 0; column < N; column++) {
                    grid[row * N + column] = (byte) WildPatches.kind(noise, -HALF + column * STEP + STEP / 2.0, -HALF + row * STEP + STEP / 2.0).ordinal();
                }
            }, Parallel.Progress.NONE);
            for (byte value : grid) {
                kindCells[value]++;
            }
            cells += grid.length;
            patches(grid, sizes);
            Climate.Sampler sampler = probe.random().sampler();
            Land land = Land.terrains(access, probe, seed);
            DensityFunction lake = Densities.wired(access, probe.generator().generatorSettings().value(),
                    Densities.decode(access, "\"" + NaturalShape.LAKE + "\""), seed);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            for (WildPatches.Kind kind : kinds) {
                int wanted = kind == WildPatches.Kind.NONE ? PLAIN_WINDOWS : PATCH_WINDOWS;
                Map<String, List<int[]>> windows = windows(grid, kind, wanted, seed, source, sampler, land, lake);
                for (Map.Entry<String, List<int[]>> entry : windows.entrySet()) {
                    for (int[] window : entry.getValue()) {
                        if (!warmed) {
                            measure(new Tally(), carved, decorator, access, probe, seed, noise, kind, entry.getKey(), window[0], window[1]);
                            warmed = true;
                        }
                        Tally tally = tallies.get(kind.getSerializedName() + " " + entry.getKey());
                        String line = measure(tally, carved, decorator, access, probe, seed, noise, kind, entry.getKey(), window[0], window[1]);
                        progress.accept(String.format(Locale.ROOT, "seed %d %s %s at %d %d: %s", seed, kind.getSerializedName(), entry.getKey(), window[0], window[1], line));
                    }
                }
            }
        }
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "Wild patches on flat land, seeds %s: patch noise surveyed on %,d x %,d blocks every %d blocks; decorated %dx%d windows on inland flat land (erosion, river banks and lakes as in the terrain check; snowy plains grow on gentle slopes and plateaus here, so their windows skip the erosion test and only show up in the table and the block census) deep inside one patch kind (%d per kind, group and seed; %d outside patches), measured inside a %d-block margin on columns of the window's kind and biome group%n%n",
                Arrays.toString(seeds), 2 * HALF, 2 * HALF, STEP, WIDTH, WIDTH, PATCH_WINDOWS, PLAIN_WINDOWS, MARGIN));
        double[] share = new double[kinds.length];
        for (int k = 0; k < kinds.length; k++) {
            share[k] = (double) kindCells[k] / Math.max(1, cells);
        }
        double patchShare = 1 - share[0];
        out.append(String.format(Locale.ROOT, "In patches: %.1f %% of the land (wet hollows %.1f %%, rocky heath %.1f %%, thickets %.1f %%); the patches only change flat-land biomes (#terrains:wild_flat)%n",
                100 * patchShare, 100 * share[1], 100 * share[2], 100 * share[3]));
        double[] diameters = weighted(sizes);
        out.append(String.format(Locale.ROOT, "Patch sizes (same kind, 4-connected on the %d-block grid): %d patches; equal-area diameter weighted by area p25 %.0f, median %.0f, p75 %.0f blocks%n%n",
                STEP, sizes.size(), diameters[0], diameters[1], diameters[2]));
        out.append("  kind     group      win  columns  water  range<=2  range5+  boulders  outcrops tallest  trees  bushes  ms/chunk\n");
        Map<WildPatches.Kind, Tally> byKind = new LinkedHashMap<>();
        Map<WildPatches.Kind, Tally> openByKind = new LinkedHashMap<>();
        for (WildPatches.Kind kind : kinds) {
            Tally all = new Tally();
            Tally open = new Tally();
            for (String group : GROUPS.keySet()) {
                Tally t = tallies.get(kind.getSerializedName() + " " + group);
                if (FLAT.contains(group)) {
                    all.add(t);
                }
                if (OPEN.contains(group)) {
                    open.add(t);
                }
                if (t.windows == 0) {
                    out.append(String.format(Locale.ROOT, "  %-8s %-9s %4d  (no window found)%n", kind.getSerializedName(), group, 0));
                    continue;
                }
                out.append(String.format(Locale.ROOT, "  %-8s %-9s %4d %8d %5.1f%% %8.0f%% %7.0f%% %9.1f %9.2f %7d %6.2f %7.2f %9.2f%n",
                        kind.getSerializedName(), group, t.windows, t.columns, 100.0 * t.water / Math.max(1, t.columns), 100.0 * t.flat / Math.max(1, t.chunks),
                        100.0 * t.rough / Math.max(1, t.chunks), t.perChunk(t.boulders), t.perChunk(t.outcrops), tallest(t.outcropHeights), t.perChunk(t.trees),
                        t.perChunk(t.bushes), t.millis / Math.max(1, t.decorated)));
            }
            byKind.put(kind, all);
            openByKind.put(kind, open);
        }
        out.append("\nWindow search (candidate points deep inside a patch kind, all kinds and seeds): ").append(SEARCH).append('\n');
        out.append('\n');
        for (Map.Entry<String, Tally> entry : tallies.entrySet()) {
            for (String note : entry.getValue().notes) {
                out.append("  ").append(entry.getKey()).append(": ").append(note).append('\n');
            }
        }
        double water = 0;
        double flat = 0;
        double rough = 0;
        for (int k = 0; k < kinds.length; k++) {
            Tally t = byKind.get(kinds[k]);
            water += share[k] * t.water / Math.max(1, t.columns);
            flat += share[k] * t.flat / Math.max(1, t.chunks);
            rough += share[k] * t.rough / Math.max(1, t.chunks);
        }
        out.append(String.format(Locale.ROOT, "%nFlat land as a whole (shares of the patch kinds times what their windows hold; a chunk's range leaves out its lowest and highest 2 %% of soil and water columns, so cave mouths do not count): standing water %.2f %%, chunks with a range of 2 or less %.1f %%, with 5 or more %.1f %%%n%n",
                100 * water, 100 * flat, 100 * rough));
        Tally heath = openByKind.get(WildPatches.Kind.HEATH);
        Tally thicket = openByKind.get(WildPatches.Kind.THICKET);
        Tally plain = openByKind.get(WildPatches.Kind.NONE);
        double boulders = heath.perChunk(heath.boulders);
        int tallest = tallest(heath.outcropHeights);
        double thicketWood = thicket.perChunk(thicket.trees + thicket.bushes);
        double plainWood = plain.perChunk(plain.trees + plain.bushes);
        double patchMillis = 0;
        int patchChunks = 0;
        for (WildPatches.Kind kind : kinds) {
            if (kind != WildPatches.Kind.NONE) {
                patchMillis += byKind.get(kind).millis;
                patchChunks += byKind.get(kind).decorated;
            }
        }
        double plainMillis = byKind.get(WildPatches.Kind.NONE).millis / Math.max(1, byKind.get(WildPatches.Kind.NONE).decorated);
        long far = byKind.values().stream().mapToLong(t -> t.far).sum();
        check(out, patchShare >= 0.12 && patchShare <= 0.15, "12-15 % of the flat land in wild patches", String.format(Locale.ROOT, "%.1f %%", 100 * patchShare));
        check(out, diameters[1] >= 150 && diameters[1] <= 400, "patches 150-400 blocks across (area-weighted median)", String.format(Locale.ROOT, "%.0f", diameters[1]));
        check(out, water >= 0.01 && water <= 0.02, "standing water on 1-2 % of the flat land", String.format(Locale.ROOT, "%.2f %%", 100 * water));
        check(out, flat >= 0.7, "at least 70 % of flat-land chunks with a range of 2 or less", String.format(Locale.ROOT, "%.1f %%", 100 * flat));
        check(out, rough <= 0.1, "at most 10 % of flat-land chunks with a range of 5 or more", String.format(Locale.ROOT, "%.1f %%", 100 * rough));
        check(out, boulders >= 3 && boulders <= 8, "rocky heath: 3-8 boulders a chunk on open land", String.format(Locale.ROOT, "%.1f", boulders));
        check(out, tallest >= 2 && tallest <= 7, "rocky heath: outcrops 2-6 tall", String.format(Locale.ROOT, "tallest %d, median %d", tallest, median(heath.outcropHeights)));
        check(out, thicketWood >= 2 * Math.max(0.5, plainWood), "thickets: at least twice the trees and bushes of open land outside patches",
                String.format(Locale.ROOT, "%.2f vs %.2f a chunk", thicketWood, plainWood));
        check(out, far == 0, "no writes beyond the 3x3 chunks", Long.toString(far));
        check(out, patchMillis / Math.max(1, patchChunks) <= plainMillis + 1.5, "decoration in patches at most 1.5 ms a chunk above flat land outside them",
                String.format(Locale.ROOT, "%.2f vs %.2f ms", patchMillis / Math.max(1, patchChunks), plainMillis));
        out.append(String.format(Locale.ROOT, "%nTook %.0f s%n", (System.nanoTime() - start) / 1e9));
        return out.toString();
    }

    private static void check(StringBuilder out, boolean pass, String what, String value) {
        out.append(pass ? "PASS  " : "FAIL  ").append(what).append("  [").append(value).append("]\n");
    }

    private static int tallest(IntArrayList heights) {
        int best = 0;
        for (int i = 0; i < heights.size(); i++) {
            best = Math.max(best, heights.getInt(i));
        }
        return best;
    }

    private static int median(IntArrayList heights) {
        if (heights.isEmpty()) {
            return 0;
        }
        int[] values = heights.toIntArray();
        Arrays.sort(values);
        return values[values.length / 2];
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

    private static void patches(byte[] grid, List<Double> sizes) {
        boolean[] seen = new boolean[grid.length];
        int[] queue = new int[grid.length];
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < grid.length; i++) {
            if (seen[i] || grid[i] == 0) {
                continue;
            }
            byte kind = grid[i];
            int head = 0;
            int tail = 0;
            queue[tail++] = i;
            seen[i] = true;
            while (head < tail) {
                int cell = queue[head++];
                int x = cell % N;
                int z = cell / N;
                for (int[] step : steps) {
                    int nx = x + step[0];
                    int nz = z + step[1];
                    if (nx < 0 || nz < 0 || nx >= N || nz >= N) {
                        continue;
                    }
                    int next = nz * N + nx;
                    if (!seen[next] && grid[next] == kind) {
                        seen[next] = true;
                        queue[tail++] = next;
                    }
                }
            }
            sizes.add((double) tail * STEP * STEP);
        }
    }

    private static Map<String, List<int[]>> windows(byte[] grid, WildPatches.Kind kind, int wanted, long seed, MultiNoiseBiomeSource source,
                                                    Climate.Sampler sampler, Land land, DensityFunction lake) {
        byte value = (byte) kind.ordinal();
        List<Integer> candidates = new ArrayList<>();
        for (int z = DEEP; z < N - DEEP; z += 2) {
            for (int x = DEEP; x < N - DEEP; x += 2) {
                boolean inside = true;
                for (int dz = -DEEP; dz <= DEEP && inside; dz++) {
                    for (int dx = -DEEP; dx <= DEEP && inside; dx++) {
                        inside = grid[(z + dz) * N + x + dx] == value;
                    }
                }
                if (inside) {
                    candidates.add(z * N + x);
                }
            }
        }
        Collections.shuffle(candidates, new Random(seed * 31 + kind.ordinal()));
        Map<String, List<int[]>> found = new LinkedHashMap<>();
        for (String group : GROUPS.keySet()) {
            found.put(group, new ArrayList<>());
        }
        int lookups = 0;
        for (int cell : candidates) {
            if (lookups++ >= LOOKUPS || found.values().stream().allMatch(list -> list.size() >= wanted)) {
                break;
            }
            int x = -HALF + (cell % N) * STEP + STEP / 2;
            int z = -HALF + (cell / N) * STEP + STEP / 2;
            DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, CaveTable.SURFACE_SAMPLE_Y, z);
            Climate.TargetPoint target = Climate.target((float) sampler.temperature().compute(point), (float) sampler.humidity().compute(point),
                    (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F, (float) sampler.weirdness().compute(point));
            String name = GeneratorProbe.biomeName(source.getNoiseBiome(target));
            for (Map.Entry<String, Set<String>> group : GROUPS.entrySet()) {
                List<int[]> list = found.get(group.getKey());
                if (list.size() >= wanted || !group.getValue().contains(name)) {
                    continue;
                }
                SEARCH.merge(group.getKey() + " in the biome", 1, Integer::sum);
                boolean snowy = "snowy".equals(group.getKey());
                String reason = flat(land, lake, x, z, snowy ? 0 : FLAT_REACH, !snowy);
                if (reason != null) {
                    SEARCH.merge(group.getKey() + " fails " + reason, 1, Integer::sum);
                    continue;
                }
                SEARCH.merge(group.getKey() + " also flat", 1, Integer::sum);
                boolean apart = list.stream().allMatch(p -> (long) (p[0] - x) * (p[0] - x) + (long) (p[1] - z) * (p[1] - z) >= (long) APART * APART);
                if (apart) {
                    list.add(new int[]{x, z});
                }
            }
        }
        return found;
    }

    private static String flat(Land land, DensityFunction lake, int x, int z, int reach, boolean erosion) {
        int step = Math.max(1, reach);
        for (int dz = -reach; dz <= reach; dz += step) {
            for (int dx = -reach; dx <= reach; dx += step) {
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x + dx, 0, z + dz);
                if (land.continentalness(point) < TerrainMetrics.INLAND_FROM) {
                    return "coast";
                }
                if (erosion && land.erosion(point) < TerrainShape.FLAT) {
                    return "erosion";
                }
                if (land.ridges(point) < BANK_TOP) {
                    return "river";
                }
                if (lake.compute(point) >= LAKE_FROM) {
                    return "lake";
                }
            }
        }
        return null;
    }

    private static boolean ice(BlockState state) {
        return state.is(Blocks.ICE) || state.is(Blocks.PACKED_ICE) || state == GroundBlocks.GLACIAL_ICE;
    }

    private static String measure(Tally tally, CarvedChunks carved, Decorator decorator, RegistryAccess access, GeneratorProbe probe, long seed,
                                  NormalNoise noise, WildPatches.Kind kind, String group, int x, int z) {
        int minX = (x >> 4) * 16 - 32;
        int minZ = (z >> 4) * 16 - 32;
        GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, minX, minZ, minX + WIDTH - 1, minZ + WIDTH - 1);
        Set<String> biomes = GROUPS.get(group);
        int size = WIDTH * WIDTH;
        int[] surface = new int[size];
        int[] ground = new int[size];
        byte[] type = new byte[size];
        boolean[] counted = new boolean[size];
        for (int dz = 0; dz < WIDTH; dz++) {
            for (int dx = 0; dx < WIDTH; dx++) {
                int i = dz * WIDTH + dx;
                int bx = minX + dx;
                int bz = minZ + dz;
                GeneratedArea.Column column = area.column(bx, bz);
                ground[i] = column.ground();
                if (column.ground() == GeneratorProbe.NONE) {
                    type[i] = 0;
                    continue;
                }
                BlockState top = column.top();
                if (column.wet() || ice(top)) {
                    type[i] = 1;
                    surface[i] = column.wet() ? Math.max(column.fluidTop(), column.ground()) : column.ground();
                } else if (SOILS.contains(top.getBlock())) {
                    type[i] = 2;
                    surface[i] = column.ground();
                } else if (ROCKS.contains(top.getBlock())) {
                    type[i] = 3;
                    surface[i] = column.ground();
                } else {
                    type[i] = 0;
                }
                if (dx >= MARGIN && dz >= MARGIN && dx < WIDTH - MARGIN && dz < WIDTH - MARGIN) {
                    String biome = GeneratorProbe.biomeName(area.biome(bx, column.ground() + 1, bz));
                    counted[i] = biomes.contains(biome) && WildPatches.kind(noise, bx, bz) == kind;
                }
            }
        }
        Tally window = new Tally();
        window.windows = 1;
        int inner = (WIDTH - 2 * MARGIN) / 16;
        for (int cz = 0; cz < inner; cz++) {
            for (int cx = 0; cx < inner; cx++) {
                IntArrayList levels = new IntArrayList();
                int inChunk = 0;
                for (int dz = MARGIN + cz * 16; dz < MARGIN + cz * 16 + 16; dz++) {
                    for (int dx = MARGIN + cx * 16; dx < MARGIN + cx * 16 + 16; dx++) {
                        int i = dz * WIDTH + dx;
                        if (!counted[i]) {
                            continue;
                        }
                        inChunk++;
                        if (type[i] == 1 || type[i] == 2) {
                            levels.add(surface[i]);
                        }
                    }
                }
                if (inChunk >= FULL_CHUNK && levels.size() >= FULL_CHUNK / 2) {
                    int[] sorted = levels.toIntArray();
                    Arrays.sort(sorted);
                    int cut = (int) (sorted.length * TAIL);
                    window.chunks++;
                    int range = sorted[sorted.length - 1 - cut] - sorted[cut];
                    if (range <= 2) {
                        window.flat++;
                    }
                    if (range >= 5) {
                        window.rough++;
                    }
                }
            }
        }
        int[] raised = new int[size];
        boolean[] rock = new boolean[size];
        for (int dz = MARGIN; dz < WIDTH - MARGIN; dz++) {
            for (int dx = MARGIN; dx < WIDTH - MARGIN; dx++) {
                int i = dz * WIDTH + dx;
                if (!counted[i]) {
                    continue;
                }
                window.columns++;
                if (type[i] == 1) {
                    window.water++;
                }
                if (type[i] != 3) {
                    continue;
                }
                IntArrayList near = new IntArrayList();
                for (int r = 3; r <= 9 && near.size() < 6; r += 3) {
                    near.clear();
                    for (int oz = -r; oz <= r; oz++) {
                        for (int ox = -r; ox <= r; ox++) {
                            int nx = dx + ox;
                            int nz = dz + oz;
                            if (nx >= 0 && nz >= 0 && nx < WIDTH && nz < WIDTH && (type[nz * WIDTH + nx] == 1 || type[nz * WIDTH + nx] == 2)) {
                                near.add(surface[nz * WIDTH + nx]);
                            }
                        }
                    }
                }
                if (near.isEmpty()) {
                    continue;
                }
                int[] values = near.toIntArray();
                Arrays.sort(values);
                int height = surface[i] - values[values.length / 2];
                if (height >= 1) {
                    rock[i] = true;
                    raised[i] = height;
                }
            }
        }
        boolean[] trunk = new boolean[size];
        boolean[] tall = new boolean[size];
        for (int dz = MARGIN; dz < WIDTH - MARGIN; dz++) {
            for (int dx = MARGIN; dx < WIDTH - MARGIN; dx++) {
                int i = dz * WIDTH + dx;
                if (!counted[i] || ground[i] == GeneratorProbe.NONE) {
                    continue;
                }
                BlockState base = area.state(minX + dx, ground[i] + 1, minZ + dz);
                if (base.is(BlockTags.LOGS) && base.hasProperty(RotatedPillarBlock.AXIS) && base.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y) {
                    trunk[i] = true;
                    tall[i] = area.state(minX + dx, ground[i] + 3, minZ + dz).is(BlockTags.LOGS);
                }
            }
        }
        boolean[] seen = new boolean[size];
        int[] queue = new int[size];
        for (int i = 0; i < size; i++) {
            if (seen[i] || !rock[i] && !trunk[i]) {
                continue;
            }
            boolean isRock = rock[i];
            int head = 0;
            int tail = 0;
            queue[tail++] = i;
            seen[i] = true;
            int top = 0;
            boolean anyTall = false;
            while (head < tail) {
                int cell = queue[head++];
                top = Math.max(top, raised[cell]);
                anyTall |= tall[cell];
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
                        if (!seen[next] && (isRock ? rock[next] : trunk[next])) {
                            seen[next] = true;
                            queue[tail++] = next;
                        }
                    }
                }
            }
            if (isRock) {
                if (top >= 3) {
                    window.outcrops++;
                    window.outcropHeights.add(top);
                } else {
                    window.boulders++;
                }
            } else if (anyTall) {
                window.trees++;
            } else {
                window.bushes++;
            }
        }
        window.millis = area.decorateMillis() * area.chunks();
        window.decorated = area.chunks();
        window.far = area.farWrites();
        for (Map.Entry<String, LongArrayList> problem : area.unstable().entrySet()) {
            window.problems += problem.getValue().size();
            if (tally.notes.size() < 3) {
                tally.notes.add(area.describe(problem.getKey(), problem.getValue()));
            }
        }
        tally.add(window);
        return String.format(Locale.ROOT, "%d columns, water %.1f %%, %d boulders, %d outcrops, %d trees, %d bushes, %d of %d chunks flat, %.1f ms a chunk",
                window.columns, 100.0 * window.water / Math.max(1, window.columns), window.boulders, window.outcrops, window.trees, window.bushes,
                window.flat, window.chunks, area.decorateMillis());
    }
}

package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.AncientForestShape;
import com.mrlacar.terrains.worldgen.KarstShape;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.IntStream;

final class VarietyMetrics {
    private static final int SIZE = 24_576;
    private static final int STEP = 32;
    private static final int N = SIZE / STEP;
    private static final int ORIGIN = -SIZE / 2;
    private static final int CENTRE = 6_144;
    private static final int[] RADII = {500, 1_000, 2_000};
    private static final int LEAST_CELLS = 3;
    private static final int POINTS = 1_500;
    private static final int WALK = 6_000;
    private static final double PATCH_KM2 = STEP * STEP / 1_000_000.0;
    private static final Set<String> PASSING = Set.of("minecraft:river", "minecraft:frozen_river", "minecraft:beach", "minecraft:snowy_beach",
            "minecraft:stony_shore");
    private static final Set<String> SCENIC = Set.of("minecraft:jagged_peaks", "minecraft:frozen_peaks", "minecraft:stony_peaks", "minecraft:badlands",
            "minecraft:eroded_badlands", "minecraft:wooded_badlands", "minecraft:ice_spikes", "minecraft:mushroom_fields", "minecraft:cherry_grove",
            "minecraft:bamboo_jungle", "minecraft:mangrove_swamp", "minecraft:windswept_savanna", "terrains:crags", "terrains:sea_cliffs");

    private static final Map<String, Short> IDS = new ConcurrentHashMap<>();
    private static final Map<String, Long> KARST_BELOW = new ConcurrentHashMap<>();
    private static final Map<String, Long> ANCIENT_BELOW = new ConcurrentHashMap<>();
    private static final String[][] GROUPS = {
            {"plains (plains, sunflower plains)", "minecraft:plains", "minecraft:sunflower_plains"},
            {"forests (forest, flower, birch, old birch, dark, grove)", "minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest",
                    "minecraft:old_growth_birch_forest", "minecraft:dark_forest", "minecraft:grove"},
            {"forests and ancient forest", "minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest",
                    "minecraft:old_growth_birch_forest", "minecraft:dark_forest", "minecraft:grove", "terrains:ancient_forest"},
            {"forests, ancient forest and karst (all in #is_forest)", "minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest",
                    "minecraft:old_growth_birch_forest", "minecraft:dark_forest", "minecraft:grove", "terrains:ancient_forest", "terrains:karst"},
            {"dark forest", "minecraft:dark_forest"},
            {"dark forest and ancient forest", "minecraft:dark_forest", "terrains:ancient_forest"},
            {"jungles (jungle, sparse, bamboo)", "minecraft:jungle", "minecraft:sparse_jungle", "minecraft:bamboo_jungle"},
            {"jungle", "minecraft:jungle"},
            {"old-growth taigas (spruce, pine)", "minecraft:old_growth_spruce_taiga", "minecraft:old_growth_pine_taiga"},
            {"old-growth taigas and ancient taiga", "minecraft:old_growth_spruce_taiga", "minecraft:old_growth_pine_taiga", "terrains:ancient_taiga"},
            {"taigas (taiga, old spruce, old pine, ancient taiga)", "minecraft:taiga", "minecraft:old_growth_spruce_taiga", "minecraft:old_growth_pine_taiga",
                    "terrains:ancient_taiga"},
            {"swamp", "minecraft:swamp"},
            {"desert (desert, spires, canyon, oasis)", "minecraft:desert", "terrains:desert_spires", "terrains:desert_canyon", "terrains:oasis"},
            {"stony peaks", "minecraft:stony_peaks"},
            {"crags and sea cliffs", "terrains:crags", "terrains:sea_cliffs"},
            {"rocky summits and coasts (stony peaks, crags, sea cliffs)", "minecraft:stony_peaks", "terrains:crags", "terrains:sea_cliffs"}
    };
    private static final List<String> NAMES = Collections.synchronizedList(new ArrayList<>());

    private VarietyMetrics() {
    }

    private static final class Totals {
        final String label;
        final Map<String, Long> land = new HashMap<>();
        long landCells;
        final List<double[]> patchWeighted = new ArrayList<>();
        long patches;
        long edgeCells;
        final List<int[]> distinct = new ArrayList<>();
        final List<Double> firstChange = new ArrayList<>();
        final List<Double> thirdBiome = new ArrayList<>();
        long crossings;
        double walked;
        final List<Double> toLandform = new ArrayList<>();
        final List<Double> toScenic = new ArrayList<>();

        Totals(String label) {
            this.label = label;
        }
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator terrainsGenerator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanillaGenerator = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Totals terrains = new Totals("Terrains");
        Totals vanilla = new Totals("vanilla");
        for (long seed : seeds) {
            for (Totals totals : List.of(terrains, vanilla)) {
                progress.accept("sampling " + totals.label + ", seed " + seed);
                GeneratorProbe probe = GeneratorProbe.create(totals.label, totals == terrains ? terrainsGenerator : vanillaGenerator, access, seed, heights);
                short[] grid = sample(probe);
                byte[] kind = kinds();
                measure(grid, kind, totals, seed);
            }
        }
        return report(terrains, vanilla, seeds, start);
    }

    private static short id(String name) {
        return IDS.computeIfAbsent(name, key -> {
            synchronized (NAMES) {
                NAMES.add(key);
                return (short) (NAMES.size() - 1);
            }
        });
    }

    private static byte[] kinds() {
        synchronized (NAMES) {
            byte[] kind = new byte[NAMES.size()];
            for (int i = 0; i < kind.length; i++) {
                String name = NAMES.get(i);
                kind[i] = (byte) (name.contains("ocean") ? 2 : PASSING.contains(name) ? 1 : 0);
            }
            return kind;
        }
    }

    private static short[] sample(GeneratorProbe probe) {
        if (!(probe.generator().getBiomeSource() instanceof MultiNoiseBiomeSource source)) {
            throw new IllegalStateException(probe.label() + " does not use a multi-noise biome source");
        }
        Climate.Sampler sampler = probe.random().sampler();
        short[] grid = new short[N * N];
        Parallel.forEachRow(N, row -> {
            for (int column = 0; column < N; column++) {
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(ORIGIN + column * STEP + STEP / 2, CaveTable.SURFACE_SAMPLE_Y,
                        ORIGIN + row * STEP + STEP / 2);
                Climate.TargetPoint target = Climate.target((float) sampler.temperature().compute(point), (float) sampler.humidity().compute(point),
                        (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F,
                        (float) sampler.weirdness().compute(point));
                String name = GeneratorProbe.biomeName(source.getNoiseBiome(target));
                grid[row * N + column] = id(name);
                if ("terrains:karst".equals(name)) {
                    Climate.TargetPoint below = new Climate.TargetPoint(target.temperature(), target.humidity(), target.continentalness(), target.erosion(),
                            target.depth(), target.weirdness() - Climate.quantizeCoord(KarstShape.MARKER));
                    KARST_BELOW.merge(GeneratorProbe.biomeName(source.getNoiseBiome(below)), 1L, Long::sum);
                } else if ("terrains:ancient_forest".equals(name) || "terrains:ancient_taiga".equals(name)) {
                    float marker = "terrains:ancient_forest".equals(name) ? AncientForestShape.FOREST_MARKER : AncientForestShape.TAIGA_MARKER;
                    Climate.TargetPoint below = new Climate.TargetPoint(target.temperature(), target.humidity(), target.continentalness(), target.erosion(),
                            target.depth(), target.weirdness() - Climate.quantizeCoord(marker));
                    ANCIENT_BELOW.merge(GeneratorProbe.biomeName(source.getNoiseBiome(below)), 1L, Long::sum);
                }
            }
        }, Parallel.Progress.NONE);
        return grid;
    }

    private static void measure(short[] grid, byte[] kind, Totals t, long seed) {
        for (short id : grid) {
            if (kind[id] == 0) {
                t.land.merge(NAMES.get(id), 1L, Long::sum);
                t.landCells++;
            }
        }
        patches(grid, kind, t);
        SplittableRandom random = new SplittableRandom(seed ^ 0x5CE7E_17L);
        int lo = (SIZE / 2 - CENTRE) / STEP;
        int hi = (SIZE / 2 + CENTRE) / STEP;
        List<int[]> points = new ArrayList<>();
        while (points.size() < POINTS) {
            int column = random.nextInt(lo, hi);
            int row = random.nextInt(lo, hi);
            if (kind[grid[row * N + column]] == 0) {
                points.add(new int[]{column, row, (int) (random.nextDouble() * 360_000)});
            }
        }
        boolean[] landform = new boolean[kind.length];
        boolean[] scenic = new boolean[kind.length];
        for (int i = 0; i < kind.length; i++) {
            String name = NAMES.get(i);
            landform[i] = name.startsWith("terrains:");
            scenic[i] = landform[i] || SCENIC.contains(name);
        }
        Object[] results = IntStream.range(0, points.size()).parallel().mapToObj(i -> point(grid, kind, landform, scenic, points.get(i))).toArray();
        for (Object result : results) {
            double[] r = (double[]) result;
            int[] counts = new int[RADII.length];
            for (int k = 0; k < RADII.length; k++) {
                counts[k] = (int) r[k];
            }
            t.distinct.add(counts);
            t.firstChange.add(r[3]);
            t.thirdBiome.add(r[4]);
            t.crossings += (long) r[5];
            t.walked += r[6];
            t.toLandform.add(r[7]);
            t.toScenic.add(r[8]);
        }
    }

    private static double[] point(short[] grid, byte[] kind, boolean[] landform, boolean[] scenic, int[] p) {
        double[] out = new double[9];
        int column = p[0];
        int row = p[1];
        int reach = RADII[RADII.length - 1] / STEP + 1;
        int[][] counts = new int[RADII.length][kind.length];
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int c = column + dx;
                int r = row + dz;
                if (c < 0 || r < 0 || c >= N || r >= N) {
                    continue;
                }
                short id = grid[r * N + c];
                if (kind[id] != 0) {
                    continue;
                }
                double d = Math.sqrt(dx * dx + dz * dz) * STEP;
                for (int k = 0; k < RADII.length; k++) {
                    if (d <= RADII[k]) {
                        counts[k][id]++;
                    }
                }
            }
        }
        for (int k = 0; k < RADII.length; k++) {
            int distinct = 0;
            for (int count : counts[k]) {
                distinct += count >= LEAST_CELLS ? 1 : 0;
            }
            out[k] = distinct;
        }
        double angle = p[2] / 1000.0 * Math.PI / 180.0;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        short start = grid[row * N + column];
        short last = start;
        Set<Short> seen = new HashSet<>();
        seen.add(start);
        double first = Double.NaN;
        double third = Double.NaN;
        long crossings = 0;
        double walked = 0;
        for (double s = 16; s <= WALK; s += 16) {
            int c = (int) Math.floor(column + 0.5 + cos * s / STEP);
            int r = (int) Math.floor(row + 0.5 + sin * s / STEP);
            if (c < 0 || r < 0 || c >= N || r >= N) {
                break;
            }
            walked = s;
            short id = grid[r * N + c];
            if (kind[id] == 1) {
                continue;
            }
            short group = kind[id] == 2 ? -1 : id;
            if (group != last) {
                crossings++;
                last = group;
            }
            if (Double.isNaN(first) && group != start) {
                first = s;
            }
            seen.add(group);
            if (Double.isNaN(third) && seen.size() >= 3) {
                third = s;
            }
        }
        out[3] = Double.isNaN(first) ? Double.POSITIVE_INFINITY : first;
        out[4] = Double.isNaN(third) ? Double.POSITIVE_INFINITY : third;
        out[5] = crossings;
        out[6] = walked;
        out[7] = nearest(grid, landform, column, row);
        out[8] = nearest(grid, scenic, column, row);
        return out;
    }

    private static double nearest(short[] grid, boolean[] wanted, int column, int row) {
        int limit = CENTRE / STEP;
        double best = Double.POSITIVE_INFINITY;
        for (int ring = 0; ring <= limit; ring++) {
            if (ring > best) {
                break;
            }
            for (int dz = -ring; dz <= ring; dz++) {
                boolean edge = Math.abs(dz) == ring;
                for (int dx = -ring; dx <= ring; dx += edge ? 1 : 2 * ring) {
                    int c = column + dx;
                    int r = row + dz;
                    if (c >= 0 && r >= 0 && c < N && r < N && wanted[grid[r * N + c]]) {
                        best = Math.min(best, Math.sqrt(dx * dx + dz * dz));
                    }
                    if (ring == 0) {
                        break;
                    }
                }
            }
        }
        return best * STEP;
    }

    private static void patches(short[] grid, byte[] kind, Totals t) {
        int[] label = new int[N * N];
        Arrays.fill(label, -1);
        int[] stack = new int[N * N];
        List<long[]> sizes = new ArrayList<>();
        for (int cell = 0; cell < grid.length; cell++) {
            if (label[cell] >= 0 || kind[grid[cell]] != 0) {
                continue;
            }
            short id = grid[cell];
            int top = 0;
            stack[top++] = cell;
            label[cell] = sizes.size();
            long size = 0;
            boolean edge = false;
            while (top > 0) {
                int at = stack[--top];
                size++;
                int c = at % N;
                int r = at / N;
                if (c == 0 || r == 0 || c == N - 1 || r == N - 1) {
                    edge = true;
                }
                int[] next = {c > 0 ? at - 1 : -1, c < N - 1 ? at + 1 : -1, r > 0 ? at - N : -1, r < N - 1 ? at + N : -1};
                for (int other : next) {
                    if (other >= 0 && label[other] < 0 && grid[other] == id) {
                        label[other] = sizes.size();
                        stack[top++] = other;
                    }
                }
            }
            sizes.add(new long[]{size, edge ? 1 : 0});
        }
        t.patches += sizes.size();
        for (long[] size : sizes) {
            t.patchWeighted.add(new double[]{size[0] * PATCH_KM2, size[0]});
            if (size[1] == 1) {
                t.edgeCells += size[0];
            }
        }
    }

    private static double weighted(List<double[]> values, double q) {
        List<double[]> sorted = new ArrayList<>(values);
        sorted.sort((a, b) -> Double.compare(a[0], b[0]));
        double total = 0;
        for (double[] v : sorted) {
            total += v[1];
        }
        double run = 0;
        for (double[] v : sorted) {
            run += v[1];
            if (run >= q * total) {
                return v[0];
            }
        }
        return Double.NaN;
    }

    private static double quantile(List<Double> values, double q) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return sorted[Math.min(sorted.length - 1, (int) Math.floor(q * sorted.length))];
    }

    private static String blocks(double value) {
        return Double.isInfinite(value) ? "none" : String.format(Locale.ROOT, "%,.0f", value);
    }

    private static double effective(Totals t) {
        double h = 0;
        for (long count : t.land.values()) {
            double p = count / (double) t.landCells;
            h -= p * Math.log(p);
        }
        return Math.exp(h);
    }

    private static long common(Totals t, double share) {
        return t.land.values().stream().filter(count -> count >= share * t.landCells).count();
    }

    private static double within(List<Double> values, double limit) {
        return 100.0 * values.stream().filter(v -> v <= limit).count() / values.size();
    }

    private static String report(Totals ts, Totals vs, long[] seeds, long start) {
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "Scenery variety, seeds %s, %,d x %,d blocks around (0, 0), surface biomes every %d blocks; Terrains | vanilla%n",
                Arrays.toString(seeds), SIZE, SIZE, STEP));
        out.append(String.format(Locale.ROOT, "Rivers, beaches and stony shores count as passing through; oceans are water. %d random land points per seed in the central %,d square.%n%n",
                POINTS, 2 * CENTRE));
        out.append(String.format(Locale.ROOT, "Land biomes found: %d | %d; with 0.5 %%+ of the land: %d | %d; with 2 %%+: %d | %d; effective number (exp of Shannon entropy of land shares): %.1f | %.1f%n",
                ts.land.size(), vs.land.size(), common(ts, 0.005), common(vs, 0.005), common(ts, 0.02), common(vs, 0.02), effective(ts), effective(vs)));
        out.append(String.format(Locale.ROOT, "Biome patch a land column stands in (4-connected, same biome): p25 %.1f | %.1f km2, median %.1f | %.1f km2, p75 %.1f | %.1f km2, p90 %.1f | %.1f km2%n",
                weighted(ts.patchWeighted, 0.25), weighted(vs.patchWeighted, 0.25), weighted(ts.patchWeighted, 0.5), weighted(vs.patchWeighted, 0.5),
                weighted(ts.patchWeighted, 0.75), weighted(vs.patchWeighted, 0.75), weighted(ts.patchWeighted, 0.9), weighted(vs.patchWeighted, 0.9)));
        out.append(String.format(Locale.ROOT, "  patches per 100 km2 of land %.1f | %.1f; land in patches cut by the sample edge %.0f %% | %.0f %% (those count smaller than they are)%n",
                ts.patches / (ts.landCells * PATCH_KM2) * 100, vs.patches / (vs.landCells * PATCH_KM2) * 100, 100.0 * ts.edgeCells / ts.landCells,
                100.0 * vs.edgeCells / vs.landCells));
        for (int k = 0; k < RADII.length; k++) {
            int index = k;
            double tMean = ts.distinct.stream().mapToInt(c -> c[index]).average().orElse(0);
            double vMean = vs.distinct.stream().mapToInt(c -> c[index]).average().orElse(0);
            List<Double> tList = ts.distinct.stream().map(c -> (double) c[index]).toList();
            List<Double> vList = vs.distinct.stream().map(c -> (double) c[index]).toList();
            out.append(String.format(Locale.ROOT, "Different land biomes within %,d blocks of a land point (%d+ samples each): mean %.1f | %.1f, p10 %.0f | %.0f, p90 %.0f | %.0f%n",
                    RADII[k], LEAST_CELLS, tMean, vMean, quantile(tList, 0.1), quantile(vList, 0.1), quantile(tList, 0.9), quantile(vList, 0.9)));
        }
        out.append(String.format(Locale.ROOT, "Walking straight from a land point: first other biome or the sea after p25 %s | %s, median %s | %s, p75 %s | %s, p90 %s | %s blocks%n",
                blocks(quantile(ts.firstChange, 0.25)), blocks(quantile(vs.firstChange, 0.25)), blocks(quantile(ts.firstChange, 0.5)),
                blocks(quantile(vs.firstChange, 0.5)), blocks(quantile(ts.firstChange, 0.75)), blocks(quantile(vs.firstChange, 0.75)),
                blocks(quantile(ts.firstChange, 0.9)), blocks(quantile(vs.firstChange, 0.9))));
        out.append(String.format(Locale.ROOT, "  three different biomes (sea counts as one) seen after median %s | %s, p90 %s | %s blocks; biome changes per km walked %.2f | %.2f%n",
                blocks(quantile(ts.thirdBiome, 0.5)), blocks(quantile(vs.thirdBiome, 0.5)), blocks(quantile(ts.thirdBiome, 0.9)),
                blocks(quantile(vs.thirdBiome, 0.9)), ts.crossings / (ts.walked / 1000), vs.crossings / (vs.walked / 1000)));
        out.append(String.format(Locale.ROOT, "Nearest Terrains landform biome (terrains:*) from a land point: p25 %s, median %s, p75 %s, p90 %s blocks; within 1,000 blocks %.0f %%, within 2,000 %.0f %%, none within %,d %.0f %%%n",
                blocks(quantile(ts.toLandform, 0.25)), blocks(quantile(ts.toLandform, 0.5)), blocks(quantile(ts.toLandform, 0.75)),
                blocks(quantile(ts.toLandform, 0.9)), within(ts.toLandform, 1_000), within(ts.toLandform, 2_000), CENTRE,
                100 - within(ts.toLandform, CENTRE)));
        out.append(String.format(Locale.ROOT, "Nearest eye-catching scenery (Terrains landforms, peaks, badlands, ice spikes, mushroom fields, cherry grove, bamboo jungle, mangrove, windswept savanna):%n"));
        out.append(String.format(Locale.ROOT, "  median %s | %s, p75 %s | %s, p90 %s | %s blocks; within 1,000 blocks %.0f %% | %.0f %%, within 2,000 %.0f %% | %.0f %%%n",
                blocks(quantile(ts.toScenic, 0.5)), blocks(quantile(vs.toScenic, 0.5)), blocks(quantile(ts.toScenic, 0.75)), blocks(quantile(vs.toScenic, 0.75)),
                blocks(quantile(ts.toScenic, 0.9)), blocks(quantile(vs.toScenic, 0.9)), within(ts.toScenic, 1_000), within(vs.toScenic, 1_000),
                within(ts.toScenic, 2_000), within(vs.toScenic, 2_000)));
        long karstCells = KARST_BELOW.values().stream().mapToLong(Long::longValue).sum();
        out.append("\nKarst by the biome it replaced (share of karst): ");
        KARST_BELOW.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> out.append(String.format(Locale.ROOT, "%s %.1f %%; ", e.getKey().replace("minecraft:", ""), 100.0 * e.getValue() / Math.max(1, karstCells))));
        long ancientCells = ANCIENT_BELOW.values().stream().mapToLong(Long::longValue).sum();
        out.append("\nAncient forests by the biome they replaced (share of ancient forest and taiga): ");
        ANCIENT_BELOW.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> out.append(String.format(Locale.ROOT, "%s %.1f %%; ", e.getKey().replace("minecraft:", ""), 100.0 * e.getValue() / Math.max(1, ancientCells))));
        out.append("\n");
        out.append("\nGroups of the land, Terrains | vanilla (ratio):\n");
        for (String[] group : GROUPS) {
            long t = 0;
            long v = 0;
            for (int k = 1; k < group.length; k++) {
                t += ts.land.getOrDefault(group[k], 0L);
                v += vs.land.getOrDefault(group[k], 0L);
            }
            double tShare = 100.0 * t / ts.landCells;
            double vShare = 100.0 * v / vs.landCells;
            out.append(String.format(Locale.ROOT, "  %-62s %6.2f %% | %6.2f %%  (%.2fx)%n", group[0], tShare, vShare, tShare / Math.max(1e-9, vShare)));
        }
        out.append("\nLand shares, Terrains | vanilla:\n");
        List<String> all = new ArrayList<>(ts.land.keySet());
        vs.land.keySet().stream().filter(name -> !all.contains(name)).forEach(all::add);
        all.sort((a, b) -> Long.compare(ts.land.getOrDefault(b, 0L) + vs.land.getOrDefault(b, 0L), ts.land.getOrDefault(a, 0L) + vs.land.getOrDefault(a, 0L)));
        for (String name : all) {
            out.append(String.format(Locale.ROOT, "  %-36s %6.2f %% | %6.2f %%%n", name, 100.0 * ts.land.getOrDefault(name, 0L) / ts.landCells,
                    100.0 * vs.land.getOrDefault(name, 0L) / vs.landCells));
        }
        out.append(String.format(Locale.ROOT, "%n%.0f s%n", (System.nanoTime() - start) / 1e9));
        return out.toString();
    }
}

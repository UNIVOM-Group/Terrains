package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.caves.CaveTable;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class EdgeMetrics {
    private static final int N = 200;
    private static final int STEP = 64;
    private static final int PER_KIND = Integer.getInteger("terrains.edges.count", 14);
    private static final int REACH = 96;
    private static final int SAMPLE = 2;
    private static final int POINTS = 2 * REACH / SAMPLE + 1;
    private static final int CELL = 4;
    private static final int NEAR = 24;
    private static final int APART = 320;
    private static final int LAND_CHUNKS = Integer.getInteger("terrains.edges.land", 1200);
    private static final int BINS = 12;

    private record Border(long seed, String kind, String other, double x, double z, double nx, double nz) {
    }

    private record Column(int[] tops, boolean[] wet, String[] names) {
    }

    private static final class Kind {
        private final DoubleArrayList edge = new DoubleArrayList();
        private final DoubleArrayList inside = new DoubleArrayList();
        private final DoubleArrayList outside = new DoubleArrayList();
        private final DoubleArrayList step = new DoubleArrayList();
        private final List<Map<String, Integer>> materials = new ArrayList<>();
        private final List<Object[]> worst = new ArrayList<>();
        private int abrupt;
        private int count;

        private Kind() {
            for (int i = 0; i < BINS; i++) {
                this.materials.add(new HashMap<>());
            }
        }
    }

    private EdgeMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        LandformChecks checks = new LandformChecks();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        String only = System.getProperty("terrains.edges.only", "");
        boolean plain = !Boolean.getBoolean("terrains.edges.plain");
        Map<String, Kind> kinds = new TreeMap<>();
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", terrains, access, seed, heights);
            borders(access, probe, seed, heights, true, only, kinds, progress);
        }
        if (plain && only.isEmpty()) {
            GeneratorProbe probe = GeneratorProbe.create("vanilla", GeneratorProbe.vanillaDefault(access), access, seeds[0], heights);
            borders(access, probe, seeds[0], heights, false, only, kinds, progress);
        }
        checks.detail("rise over 8 blocks: at the border (within %d), inside, outside; medians and p90; abrupt = 5 or more at the border and 1.4 times both sides", NEAR);
        for (Map.Entry<String, Kind> entry : kinds.entrySet()) {
            Kind kind = entry.getValue();
            if (kind.count == 0) {
                continue;
            }
            checks.detail("%-26s n %3d  border %4.1f / %4.1f  inside %4.1f / %4.1f  outside %4.1f / %4.1f  level change %5.1f / %5.1f / %5.1f  abrupt %3.0f %%", entry.getKey(), kind.count,
                    LandformChecks.quantile(kind.edge, 0.5), LandformChecks.quantile(kind.edge, 0.9), LandformChecks.quantile(kind.inside, 0.5), LandformChecks.quantile(kind.inside, 0.9),
                    LandformChecks.quantile(kind.outside, 0.5), LandformChecks.quantile(kind.outside, 0.9), LandformChecks.quantile(kind.step, 0.1), LandformChecks.quantile(kind.step, 0.5),
                    LandformChecks.quantile(kind.step, 0.9), 100.0 * kind.abrupt / kind.count);
        }
        checks.detail("%s", "");
        checks.detail("share of the blocks that belong to the inside, by distance from the border (blocks, inside to outside, 16 a step)");
        for (Map.Entry<String, Kind> entry : kinds.entrySet()) {
            if (entry.getValue().count > 0) {
                checks.detail("%-26s %s", entry.getKey(), materials(entry.getValue()));
            }
        }
        checks.detail("%s", "");
        for (Map.Entry<String, Kind> entry : kinds.entrySet()) {
            Kind kind = entry.getValue();
            kind.worst.sort(Comparator.comparingDouble(row -> -(double) row[0]));
            for (int i = 0; i < Math.min(entry.getKey().startsWith("terrains") ? 2 : 0, kind.worst.size()); i++) {
                checks.detail("%-26s %s", entry.getKey(), kind.worst.get(i)[1]);
            }
        }
        if (LAND_CHUNKS > 0) {
            checks.detail("%s", "");
            GeneratorProbe ours = GeneratorProbe.create("Terrains", terrains, access, seeds[0], heights);
            GeneratorProbe vanilla = GeneratorProbe.create("vanilla", GeneratorProbe.vanillaDefault(access), access, seeds[0], heights);
            for (GeneratorProbe probe : plain ? List.of(ours, vanilla) : List.of(ours)) {
                land(checks, access, probe, seeds[0]);
                progress.accept("land of " + probe.label() + " done");
            }
        }
        return checks.report("Terrains landform borders", start);
    }

    private static String biome(MultiNoiseBiomeSource source, Climate.Sampler sampler, int x, int z, boolean ours) {
        DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, ours ? CaveTable.SURFACE_SAMPLE_Y : 64, z);
        Climate.TargetPoint target = Climate.target((float) sampler.temperature().compute(point), (float) sampler.humidity().compute(point),
                (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F, (float) sampler.weirdness().compute(point));
        return GeneratorProbe.biomeName(source.getNoiseBiome(target));
    }

    private static boolean wetName(String name) {
        return name.contains("ocean") || name.contains("river");
    }

    private static void borders(RegistryAccess access, GeneratorProbe probe, long seed, LevelHeightAccessor heights, boolean ours, String only, Map<String, Kind> kinds,
                                Consumer<String> progress) {
        MultiNoiseBiomeSource source = (MultiNoiseBiomeSource) probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        String[] grid = new String[N * N];
        int origin = -N * STEP / 2;
        Parallel.forEachRow(N, row -> {
            for (int column = 0; column < N; column++) {
                grid[row * N + column] = biome(source, sampler, origin + column * STEP, origin + row * STEP, ours);
            }
        }, Parallel.Progress.NONE);
        Map<String, List<int[]>> found = new TreeMap<>();
        for (int row = 0; row < N; row++) {
            for (int column = 0; column < N; column++) {
                String here = grid[row * N + column];
                for (int k = 0; k < 4; k++) {
                    int nc = column + (k == 0 ? 1 : k == 1 ? -1 : 0);
                    int nr = row + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    if (nc < 0 || nr < 0 || nc >= N || nr >= N) {
                        continue;
                    }
                    String there = grid[nr * N + nc];
                    if (here.equals(there) || wetName(here) || wetName(there)) {
                        continue;
                    }
                    String key = here.startsWith("terrains:") ? here : there.startsWith("terrains:") ? null : ours ? "other in Terrains" : "vanilla";
                    if (key != null && (only.isEmpty() || key.contains(only))) {
                        found.computeIfAbsent(key, name -> new ArrayList<>()).add(new int[]{origin + column * STEP, origin + row * STEP, origin + nc * STEP, origin + nr * STEP});
                    }
                }
            }
        }
        List<Border> borders = new ArrayList<>();
        for (Map.Entry<String, List<int[]>> entry : found.entrySet()) {
            boolean own = entry.getKey().startsWith("terrains:");
            int wanted = own ? PER_KIND : 6 * PER_KIND;
            Collections.shuffle(entry.getValue(), new Random(seed ^ entry.getKey().hashCode()));
            List<Border> chosen = new ArrayList<>();
            for (int[] pair : entry.getValue()) {
                if (chosen.size() >= wanted) {
                    break;
                }
                if (chosen.stream().anyMatch(border -> Math.hypot(border.x - pair[0], border.z - pair[1]) < APART)) {
                    continue;
                }
                Border border = border(seed, source, sampler, ours, entry.getKey(), pair);
                if (border != null) {
                    chosen.add(border);
                }
            }
            borders.addAll(chosen);
        }
        progress.accept(probe.label() + " seed " + seed + ": " + borders.size() + " borders");
        Set<Long> wanted = ConcurrentHashMap.newKeySet();
        for (Border border : borders) {
            for (int i = 0; i < POINTS; i++) {
                double t = -REACH + i * SAMPLE;
                wanted.add(ChunkPos.asLong(floor(border.x + t * border.nx) >> 4, floor(border.z + t * border.nz) >> 4));
            }
        }
        List<Long> order = new ArrayList<>(wanted);
        Map<Long, Column> chunks = new ConcurrentHashMap<>();
        CarvedChunks maker = new CarvedChunks(probe, access, seed, heights);
        Parallel.forEachRow(order.size(), index -> {
            long key = order.get(index);
            CarvedChunks.Chunk chunk = maker.prepare(ChunkPos.getX(key), ChunkPos.getZ(key));
            ChunkSampler.Columns columns = chunk.columns();
            int[] tops = new int[256];
            boolean[] wet = new boolean[256];
            String[] names = new String[256];
            for (int i = 0; i < 256; i++) {
                wet[i] = columns.wet(i) && columns.fluidTop()[i] > columns.ground()[i];
                tops[i] = wet[i] ? columns.fluidTop()[i] : columns.ground()[i];
                if (tops[i] == GeneratorProbe.NONE) {
                    tops[i] = heights.getMinBuildHeight();
                }
                BlockState state = chunk.chunk().getBlockState(new net.minecraft.core.BlockPos(ChunkPos.getX(key) * 16 + (i & 15), tops[i], ChunkPos.getZ(key) * 16 + (i >> 4)));
                names[i] = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            }
            chunks.put(key, new Column(tops, wet, names));
        }, Parallel.Progress.NONE);
        for (Border border : borders) {
            measure(border, chunks, kinds.computeIfAbsent(border.kind, name -> new Kind()));
        }
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private static Border border(long seed, MultiNoiseBiomeSource source, Climate.Sampler sampler, boolean ours, String kind, int[] pair) {
        String inside = biome(source, sampler, pair[0], pair[1], ours);
        double ax = pair[0];
        double az = pair[1];
        double bx = pair[2];
        double bz = pair[3];
        String other = biome(source, sampler, pair[2], pair[3], ours);
        while (Math.hypot(ax - bx, az - bz) > 3) {
            double mx = (ax + bx) / 2;
            double mz = (az + bz) / 2;
            String middle = biome(source, sampler, floor(mx), floor(mz), ours);
            if (middle.equals(inside)) {
                ax = mx;
                az = mz;
            } else {
                bx = mx;
                bz = mz;
                other = middle;
            }
        }
        if (wetName(other)) {
            return null;
        }
        double x = (ax + bx) / 2;
        double z = (az + bz) / 2;
        double sumX = 0;
        double sumZ = 0;
        for (int k = 0; k < 24; k++) {
            double angle = k * Math.PI / 12;
            for (double radius : new double[]{12, 24, 36}) {
                double dx = Math.cos(angle);
                double dz = Math.sin(angle);
                boolean in = biome(source, sampler, floor(x + dx * radius), floor(z + dz * radius), ours).equals(inside);
                sumX += in ? -dx : dx;
                sumZ += in ? -dz : dz;
            }
        }
        double length = Math.hypot(sumX, sumZ);
        return length < 18 ? null : new Border(seed, kind, other, x, z, sumX / length, sumZ / length);
    }

    private static void measure(Border border, Map<Long, Column> chunks, Kind kind) {
        int[] tops = new int[POINTS];
        boolean[] wet = new boolean[POINTS];
        for (int i = 0; i < POINTS; i++) {
            double t = -REACH + i * SAMPLE;
            int x = floor(border.x + t * border.nx);
            int z = floor(border.z + t * border.nz);
            Column column = chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
            int index = (z & 15) << 4 | x & 15;
            tops[i] = column.tops[index];
            wet[i] = column.wet[index];
            int bin = Math.min(BINS - 1, i * BINS / POINTS);
            kind.materials.get(bin).merge(column.names[index], 1, Integer::sum);
        }
        double edge = 0;
        double inside = 0;
        double outside = 0;
        int half = CELL / SAMPLE;
        for (int i = half; i < POINTS - half; i++) {
            double t = -REACH + i * SAMPLE;
            double rise = Math.abs(tops[i + half] - tops[i - half]);
            if (Math.abs(t) <= NEAR) {
                edge = Math.max(edge, rise);
            } else if (t < -NEAR - 8) {
                inside = Math.max(inside, rise);
            } else if (t > NEAR + 8) {
                outside = Math.max(outside, rise);
            }
        }
        double step = mean(tops, 8, 40) - mean(tops, -40, -8);
        kind.count++;
        kind.edge.add(edge);
        kind.inside.add(inside);
        kind.outside.add(outside);
        kind.step.add(step);
        if (edge >= 5 && edge >= 1.4 * Math.max(inside, outside)) {
            kind.abrupt++;
        }
        StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "to %s at %.0f %.0f seed %d:", border.other.substring(border.other.indexOf(':') + 1), border.x, border.z, border.seed));
        for (int i = 0; i < POINTS; i += 8 / SAMPLE) {
            if (i == (POINTS - 1) / 2) {
                line.append(" |");
            }
            line.append(' ').append(tops[i]).append(wet[i] ? "~" : "");
        }
        kind.worst.add(new Object[]{edge - Math.max(inside, outside), line.toString()});
    }

    private static double mean(int[] tops, int from, int to) {
        double sum = 0;
        int count = 0;
        for (int i = 0; i < POINTS; i++) {
            int t = -REACH + i * SAMPLE;
            if (t >= from && t <= to) {
                sum += tops[i];
                count++;
            }
        }
        return sum / count;
    }

    private static String materials(Kind kind) {
        Map<String, double[]> shares = new HashMap<>();
        double[] totals = new double[2];
        for (int bin = 0; bin < BINS; bin++) {
            if (bin >= BINS / 2 - 2 && bin < BINS / 2 + 2) {
                continue;
            }
            int side = bin < BINS / 2 ? 0 : 1;
            for (Map.Entry<String, Integer> entry : kind.materials.get(bin).entrySet()) {
                shares.computeIfAbsent(entry.getKey(), name -> new double[2])[side] += entry.getValue();
                totals[side] += entry.getValue();
            }
        }
        Set<String> own = new HashSet<>();
        List<Map.Entry<String, double[]>> rows = new ArrayList<>(shares.entrySet());
        rows.sort(Comparator.comparingDouble(entry -> -entry.getValue()[0]));
        StringBuilder names = new StringBuilder();
        for (Map.Entry<String, double[]> row : rows) {
            double in = row.getValue()[0] / totals[0];
            double out = row.getValue()[1] / totals[1];
            if (in >= 0.02 && in >= 2.5 * out) {
                own.add(row.getKey());
                if (own.size() <= 5) {
                    names.append(' ').append(row.getKey());
                }
            }
        }
        StringBuilder line = new StringBuilder();
        for (int bin = 0; bin < BINS; bin++) {
            double all = 0;
            double mine = 0;
            for (Map.Entry<String, Integer> entry : kind.materials.get(bin).entrySet()) {
                all += entry.getValue();
                if (own.contains(entry.getKey())) {
                    mine += entry.getValue();
                }
            }
            line.append(bin == BINS / 2 ? " |" : "").append(String.format(Locale.ROOT, " %3.0f", 100 * mine / Math.max(1, all)));
        }
        return line.append("  ").append(names).toString();
    }

    private static void land(LandformChecks checks, RegistryAccess access, GeneratorProbe probe, long seed) {
        ChunkSampler sampler = probe.chunks(access);
        Random random = new Random(seed ^ 0x5DEECE66DL);
        long[] spots = new long[LAND_CHUNKS];
        for (int i = 0; i < LAND_CHUNKS; i++) {
            spots[i] = ChunkPos.asLong(random.nextInt(2400) - 1200, random.nextInt(2400) - 1200);
        }
        long[][] residues = new long[4][8];
        long[] footHeights = new long[64];
        Map<String, DoubleArrayList> feet = new TreeMap<>();
        List<Object[]> steepest = new ArrayList<>();
        MultiNoiseBiomeSource source = (MultiNoiseBiomeSource) probe.generator().getBiomeSource();
        Climate.Sampler climate = probe.random().sampler();
        boolean ours = probe.label().equals("Terrains");
        DoubleArrayList[] bends = {new DoubleArrayList(), new DoubleArrayList(), new DoubleArrayList(), new DoubleArrayList()};
        DoubleArrayList[] rises = {new DoubleArrayList(), new DoubleArrayList(), new DoubleArrayList(), new DoubleArrayList()};
        Parallel.forEachRow(LAND_CHUNKS, index -> {
            int cx = ChunkPos.getX(spots[index]);
            int cz = ChunkPos.getZ(spots[index]);
            int[] tops = new int[32 * 32];
            for (int k = 0; k < 4; k++) {
                ChunkSampler.Columns columns = sampler.fill(cx + (k & 1), cz + (k >> 1));
                for (int i = 0; i < 256; i++) {
                    if (columns.wet(i) || columns.ground()[i] < 60) {
                        return;
                    }
                    tops[((k >> 1) * 16 + (i >> 4)) * 32 + (k & 1) * 16 + (i & 15)] = columns.ground()[i];
                }
            }
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            for (int top : tops) {
                low = Math.min(low, top);
                high = Math.max(high, top);
            }
            int range = high - low;
            int plain = 0;
            for (int top : tops) {
                if (top >= 64 && top <= 70) {
                    plain++;
                }
            }
            boolean foot = range >= 10 && plain >= 0.3 * tops.length && low >= 63;
            int kind = range < 6 ? 0 : foot ? 3 : range < 28 ? 1 : 2;
            synchronized (residues) {
                if (foot) {
                    double most = 0;
                    int where = 0;
                    for (int z = 0; z < 32; z++) {
                        for (int x = 0; x < 32; x++) {
                            double rise = Math.max(x < 24 ? Math.abs(tops[z * 32 + x + 8] - tops[z * 32 + x]) : 0, z < 24 ? Math.abs(tops[(z + 8) * 32 + x] - tops[z * 32 + x]) : 0);
                            if (rise > most) {
                                most = rise;
                                where = z * 32 + x;
                            }
                        }
                    }
                    int wx = cx * 16 + (where & 31) + 2;
                    int wz = cz * 16 + (where >> 5) + 2;
                    String name = biome(source, climate, wx, wz, ours);
                    feet.computeIfAbsent(name, key -> new DoubleArrayList()).add(most);
                    steepest.add(new Object[]{most, String.format(Locale.ROOT, "%s %d %d rise %.0f range %d", name, wx, wz, most, range)});
                    for (int top : tops) {
                        if (top >= 64 && top < 128) {
                            footHeights[top - 64]++;
                        }
                    }
                }
                for (int z = 0; z < 32; z += 2) {
                    for (int x = 0; x < 32; x += 2) {
                        residues[kind][Math.floorMod(tops[z * 32 + x], 8)]++;
                    }
                }
                for (int z = 8; z < 24; z += 3) {
                    for (int x = 8; x < 24; x += 3) {
                        int here = tops[z * 32 + x];
                        bends[kind].add(Math.abs(tops[z * 32 + x + 8] - 2 * here + tops[z * 32 + x - 8]));
                        bends[kind].add(Math.abs(tops[(z + 8) * 32 + x] - 2 * here + tops[(z - 8) * 32 + x]));
                        rises[kind].add(Math.abs(tops[z * 32 + x + 4] - tops[z * 32 + x - 4]));
                        rises[kind].add(Math.abs(tops[(z + 4) * 32 + x] - tops[(z - 4) * 32 + x]));
                    }
                }
            }
        }, Parallel.Progress.NONE);
        String[] names = {"flat (range < 6 in 32 blocks)", "hills (6 to 28)", "steep (28 or more)", "foot of a slope"};
        StringBuilder histogram = new StringBuilder();
        long above = 0;
        for (int i = 6; i < 48; i++) {
            above += footHeights[i];
        }
        for (int i = 6; i < 48; i++) {
            histogram.append((i & 7) == 0 ? " |" : "").append(String.format(Locale.ROOT, " %3.1f", 100.0 * footHeights[i] / Math.max(1, above)));
        }
        List<Map.Entry<String, DoubleArrayList>> byCount = new ArrayList<>(feet.entrySet());
        byCount.sort(Comparator.comparingInt(entry -> -entry.getValue().size()));
        StringBuilder where = new StringBuilder();
        for (Map.Entry<String, DoubleArrayList> entry : byCount) {
            where.append(String.format(Locale.ROOT, "  %s %d: %.0f / %.0f;", entry.getKey(), entry.getValue().size(), LandformChecks.quantile(entry.getValue(), 0.5), LandformChecks.quantile(entry.getValue(), 0.9)));
        }
        checks.detail("%-9s steepest 8 blocks at the foot of slopes, median and p90 by biome:%s", probe.label(), where);
        steepest.sort(Comparator.comparingDouble(row -> -(double) row[0]));
        for (int i = 0; i < Math.min(ours ? 14 : 5, steepest.size()); i++) {
            checks.detail("    %s", steepest.get(i)[1]);
        }
        checks.detail("%-9s heights at the foot of slopes, 70 to 111, %% each: %s", probe.label(), histogram);
        for (int kind = 0; kind < 4; kind++) {
            long total = 0;
            for (long count : residues[kind]) {
                total += count;
            }
            StringBuilder line = new StringBuilder();
            for (long count : residues[kind]) {
                line.append(String.format(Locale.ROOT, " %4.1f", 100.0 * count / Math.max(1, total)));
            }
            checks.detail("%-9s %-30s spots %5d  height mod 8 %s  bend over 8 blocks p50 %.0f p90 %.0f p99 %.0f  rise over 8 blocks p50 %.0f p90 %.0f p99 %.0f", probe.label(), names[kind], total / 256,
                    line, LandformChecks.quantile(bends[kind], 0.5), LandformChecks.quantile(bends[kind], 0.9), LandformChecks.quantile(bends[kind], 0.99),
                    LandformChecks.quantile(rises[kind], 0.5), LandformChecks.quantile(rises[kind], 0.9), LandformChecks.quantile(rises[kind], 0.99));
        }
    }
}

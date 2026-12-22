package com.mrlacar.terrains.tools;

import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.function.Consumer;

final class OceanMetrics {
    static final double SEA_BELOW = -0.19;
    private static final int CHUNKS = 96;
    private static final int SIZE = CHUNKS * ChunkSampler.WIDTH;
    private static final int GRID = 4;
    private static final int SEARCH_RADIUS = 30_000;
    private static final double[] DISTANCES = {0, 4, 8, 16, 32, 64, 128, 256, 384};
    private static final double C_STEP = 0.04;
    private static final double C_FROM = -1.20;
    private static final int C_BUCKETS = 26;
    private static final int MAX_STEP = 64;

    private OceanMetrics() {
    }

    private record Region(int x0, int z0, int[] ground, boolean[] wet) {
    }

    private static final class Tally {
        final long[] byDistanceCount = new long[DISTANCES.length];
        final double[] byDistanceDepth = new double[DISTANCES.length];
        final long[][] byDistanceHistogram = new long[DISTANCES.length][130];
        final long[] byCCount = new long[C_BUCKETS];
        final double[] byCGround = new double[C_BUCKETS];
        final double[] byCDistance = new double[C_BUCKETS];
        final long[] byCDistanceCount = new long[C_BUCKETS];
        final long[] step1 = new long[MAX_STEP + 1];
        final long[] step16 = new long[MAX_STEP + 1];
        final long[] depthHistogram = new long[130];
        long seaColumns;
        long dryColumns;
        long allColumns;
        long dryInSeaBand;

        void add(Tally other) {
            for (int i = 0; i < DISTANCES.length; i++) {
                byDistanceCount[i] += other.byDistanceCount[i];
                byDistanceDepth[i] += other.byDistanceDepth[i];
                for (int d = 0; d < byDistanceHistogram[i].length; d++) {
                    byDistanceHistogram[i][d] += other.byDistanceHistogram[i][d];
                }
            }
            for (int i = 0; i < C_BUCKETS; i++) {
                byCCount[i] += other.byCCount[i];
                byCGround[i] += other.byCGround[i];
                byCDistance[i] += other.byCDistance[i];
                byCDistanceCount[i] += other.byCDistanceCount[i];
            }
            for (int i = 0; i <= MAX_STEP; i++) {
                step1[i] += other.step1[i];
                step16[i] += other.step16[i];
            }
            for (int i = 0; i < depthHistogram.length; i++) {
                depthHistogram[i] += other.depthHistogram[i];
            }
            seaColumns += other.seaColumns;
            dryColumns += other.dryColumns;
            allColumns += other.allColumns;
            dryInSeaBand += other.dryInSeaBand;
        }
    }

    static String run(RegistryAccess access, long[] seeds, int regionsPerSeed, Path images, Consumer<String> progress) throws IOException {
        long start = System.nanoTime();
        ChunkGenerator terrainsGenerator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanillaGenerator = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Tally terrains = new Tally();
        Tally vanilla = new Tally();
        long changedToDry = 0;
        long changedToWet = 0;
        long comparedColumns = 0;
        StringBuilder regions = new StringBuilder();
        for (long seed : seeds) {
            GeneratorProbe terrainsProbe = GeneratorProbe.create("Terrains Default", terrainsGenerator, access, seed, heights);
            GeneratorProbe vanillaProbe = GeneratorProbe.create("vanilla Default", vanillaGenerator, access, seed, heights);
            int[][] corners = pickRegions(terrainsProbe, seed, regionsPerSeed);
            for (int r = 0; r < corners.length; r++) {
                int x0 = corners[r][0];
                int z0 = corners[r][1];
                String name = "seed " + seed + " region " + (r + 1);
                progress.accept(name + " at " + (x0 + SIZE / 2) + ", " + (z0 + SIZE / 2));
                float[] climate = continentalness(terrainsProbe, x0, z0);
                Region t = fill(terrainsProbe.chunks(access), x0, z0);
                Region v = fill(vanillaProbe.chunks(access), x0, z0);
                int sea = terrainsProbe.seaLevel();
                terrains.add(measure(t, climate, sea));
                vanilla.add(measure(v, climate, sea));
                for (int i = 0; i < t.wet.length; i++) {
                    boolean tDry = dry(t, i, sea);
                    boolean vDry = dry(v, i, sea);
                    if (tDry && !vDry) {
                        changedToDry++;
                    } else if (!tDry && vDry) {
                        changedToWet++;
                    }
                }
                comparedColumns += t.wet.length;
                regions.append(String.format(Locale.ROOT, "  %s: blocks %d..%d, %d..%d%n", name, x0, x0 + SIZE - 1, z0, z0 + SIZE - 1));
                if (images != null) {
                    writeImage(images.resolve(String.format(Locale.ROOT, "sea-seed%d-region%d.png", seed, r + 1)), v, t, sea);
                }
            }
        }
        return report(terrains, vanilla, changedToDry, changedToWet, comparedColumns, seeds, regionsPerSeed, regions.toString(),
                (System.nanoTime() - start) / 1.0e9);
    }

    private static boolean dry(Region region, int index, int seaLevel) {
        return !region.wet[index] && region.ground[index] >= seaLevel - 1;
    }

    private static int[][] pickRegions(GeneratorProbe probe, long seed, int count) {
        SplittableRandom random = new SplittableRandom(seed ^ 0x5EA5EA5EA5L);
        int[][] corners = new int[count][];
        int found = 0;
        for (int attempt = 0; found < count && attempt < 4000; attempt++) {
            int cx = random.nextInt(-SEARCH_RADIUS, SEARCH_RADIUS);
            int cz = random.nextInt(-SEARCH_RADIUS, SEARCH_RADIUS);
            int x0 = Math.floorDiv(cx - SIZE / 2, 16) * 16;
            int z0 = Math.floorDiv(cz - SIZE / 2, 16) * 16;
            int land = 0;
            int deep = 0;
            int samples = 0;
            for (int z = 0; z < SIZE; z += 64) {
                for (int x = 0; x < SIZE; x += 64) {
                    double c = probe.continentalness(x0 + x, z0 + z);
                    samples++;
                    if (c > -0.11) {
                        land++;
                    } else if (c < -0.5) {
                        deep++;
                    }
                }
            }
            if (land >= samples * 0.2 && deep >= samples * 0.2) {
                corners[found++] = new int[]{x0, z0};
            }
        }
        return Arrays.copyOf(corners, found);
    }

    private static float[] continentalness(GeneratorProbe probe, int x0, int z0) {
        int cells = SIZE / GRID;
        float[] climate = new float[cells * cells];
        Parallel.forEachRow(cells, row -> {
            for (int column = 0; column < cells; column++) {
                climate[row * cells + column] = (float) probe.continentalness(x0 + column * GRID + GRID / 2, z0 + row * GRID + GRID / 2);
            }
        }, Parallel.Progress.NONE);
        return climate;
    }

    private static Region fill(ChunkSampler sampler, int x0, int z0) {
        int[] ground = new int[SIZE * SIZE];
        boolean[] wet = new boolean[SIZE * SIZE];
        int chunkX0 = Math.floorDiv(x0, 16);
        int chunkZ0 = Math.floorDiv(z0, 16);
        Parallel.forEachRow(CHUNKS * CHUNKS, index -> {
            int cx = index % CHUNKS;
            int cz = index / CHUNKS;
            ChunkSampler.Columns columns = sampler.fill(chunkX0 + cx, chunkZ0 + cz);
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int at = (cz * 16 + z) * SIZE + cx * 16 + x;
                    int i = z * 16 + x;
                    ground[at] = columns.ground()[i];
                    wet[at] = columns.wet(i) && !columns.lava()[i];
                }
            }
        }, Parallel.Progress.NONE);
        return new Region(x0, z0, ground, wet);
    }

    private static Tally measure(Region region, float[] climate, int seaLevel) {
        Tally tally = new Tally();
        int n = SIZE * SIZE;
        boolean[] land = new boolean[n];
        boolean[] sea = new boolean[n];
        int cells = SIZE / GRID;
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                int i = z * SIZE + x;
                land[i] = dry(region, i, seaLevel);
                float c = climate[(z / GRID) * cells + x / GRID];
                sea[i] = region.wet[i] && c < SEA_BELOW;
                tally.allColumns++;
                if (land[i]) {
                    tally.dryColumns++;
                    if (c < SEA_BELOW) {
                        tally.dryInSeaBand++;
                    }
                }
            }
        }
        double[] distance = distanceToLand(land, SIZE);
        int top = seaLevel - 1;
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                int i = z * SIZE + x;
                if (!sea[i]) {
                    continue;
                }
                int ground = region.ground[i];
                int depth = Math.max(0, Math.min(129, top - ground));
                tally.seaColumns++;
                tally.depthHistogram[depth]++;
                double d = distance[i];
                int edge = Math.min(Math.min(x, z), Math.min(SIZE - 1 - x, SIZE - 1 - z));
                boolean trusted = d <= edge;
                float c = climate[(z / GRID) * cells + x / GRID];
                int bucket = (int) Math.floor((c - C_FROM) / C_STEP);
                if (bucket >= 0 && bucket < C_BUCKETS) {
                    tally.byCCount[bucket]++;
                    tally.byCGround[bucket] += ground;
                    if (trusted) {
                        tally.byCDistance[bucket] += d;
                        tally.byCDistanceCount[bucket]++;
                    }
                }
                if (trusted) {
                    int k = DISTANCES.length - 1;
                    while (k > 0 && d < DISTANCES[k]) {
                        k--;
                    }
                    tally.byDistanceCount[k]++;
                    tally.byDistanceDepth[k] += depth;
                    tally.byDistanceHistogram[k][depth]++;
                }
                if (x + 1 < SIZE && sea[i + 1]) {
                    tally.step1[Math.min(MAX_STEP, Math.abs(ground - region.ground[i + 1]))]++;
                }
                if (z + 1 < SIZE && sea[i + SIZE]) {
                    tally.step1[Math.min(MAX_STEP, Math.abs(ground - region.ground[i + SIZE]))]++;
                }
                if (x + 16 < SIZE && sea[i + 16]) {
                    tally.step16[Math.min(MAX_STEP, Math.abs(ground - region.ground[i + 16]))]++;
                }
                if (z + 16 < SIZE && sea[i + 16 * SIZE]) {
                    tally.step16[Math.min(MAX_STEP, Math.abs(ground - region.ground[i + 16 * SIZE]))]++;
                }
            }
        }
        return tally;
    }

    static double[] distanceToLand(boolean[] land, int size) {
        double inf = 1.0e12;
        double[] grid = new double[size * size];
        for (int i = 0; i < grid.length; i++) {
            grid[i] = land[i] ? 0 : inf;
        }
        double[] line = new double[size];
        double[] out = new double[size];
        int[] v = new int[size];
        double[] zz = new double[size + 1];
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                line[z] = grid[z * size + x];
            }
            transform(line, out, v, zz);
            for (int z = 0; z < size; z++) {
                grid[z * size + x] = out[z];
            }
        }
        for (int z = 0; z < size; z++) {
            System.arraycopy(grid, z * size, line, 0, size);
            transform(line, out, v, zz);
            for (int x = 0; x < size; x++) {
                grid[z * size + x] = Math.sqrt(out[x]);
            }
        }
        return grid;
    }

    private static void transform(double[] f, double[] d, int[] v, double[] z) {
        int n = f.length;
        int k = 0;
        v[0] = 0;
        z[0] = Double.NEGATIVE_INFINITY;
        z[1] = Double.POSITIVE_INFINITY;
        for (int q = 1; q < n; q++) {
            double s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
            while (s <= z[k]) {
                k--;
                s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = Double.POSITIVE_INFINITY;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) {
                k++;
            }
            double dq = q - v[k];
            d[q] = dq * dq + f[v[k]];
        }
    }

    private static void writeImage(Path file, Region vanilla, Region terrains, int seaLevel) throws IOException {
        int scale = 2;
        int w = SIZE / scale;
        int gap = 8;
        int width = 2 * w + gap;
        int[] rgb = new int[width * w];
        Arrays.fill(rgb, MapColors.VOID);
        for (int side = 0; side < 2; side++) {
            Region region = side == 0 ? vanilla : terrains;
            int offset = side == 0 ? 0 : w + gap;
            for (int pz = 0; pz < w; pz++) {
                for (int px = 0; px < w; px++) {
                    int i = (pz * scale) * SIZE + px * scale;
                    int ground = region.ground[i];
                    int color;
                    if (region.wet[i]) {
                        int depth = seaLevel - 1 - ground;
                        color = MapColors.lerp(0x9AD6F0, 0x0B1A45, Math.max(0, Math.min(1, depth / 64.0)));
                        if (depth % 8 == 0) {
                            color = MapColors.shade(color, 0.8);
                        }
                    } else {
                        color = MapColors.land(ground);
                    }
                    rgb[pz * width + offset + px] = color;
                }
            }
        }
        Png.write(file, width, w, rgb, 1);
    }

    private static String report(Tally t, Tally v, long toDry, long toWet, long compared, long[] seeds, int regionsPerSeed,
                                 String regions, double seconds) {
        StringBuilder out = new StringBuilder();
        out.append("Sea floor of the Terrains Default against vanilla's Default (phase 4)\n");
        out.append(String.format(Locale.ROOT, "Seeds %s, up to %d regions of %d x %d blocks each, noise terrain only (%.0f s)%n",
                Arrays.toString(seeds), regionsPerSeed, SIZE, SIZE, seconds));
        out.append(regions);
        out.append("Water depth = (sea level - 1) - ground. Sea column: water with continentalness below ").append(SEA_BELOW).append(".\n\n");

        out.append("Depth by distance from the shore (blocks)          Terrains                    vanilla\n");
        out.append("  distance     columns   mean  p10  p50  p90     columns   mean  p10  p50  p90\n");
        for (int k = 0; k < DISTANCES.length; k++) {
            String range = k + 1 < DISTANCES.length ? String.format(Locale.ROOT, "%.0f-%.0f", DISTANCES[k], DISTANCES[k + 1])
                    : String.format(Locale.ROOT, "%.0f+", DISTANCES[k]);
            out.append(String.format(Locale.ROOT, "  %-9s %9d %6.1f %4d %4d %4d   %9d %6.1f %4d %4d %4d%n", range,
                    t.byDistanceCount[k], mean(t.byDistanceDepth[k], t.byDistanceCount[k]),
                    percentile(t.byDistanceHistogram[k], 0.1), percentile(t.byDistanceHistogram[k], 0.5), percentile(t.byDistanceHistogram[k], 0.9),
                    v.byDistanceCount[k], mean(v.byDistanceDepth[k], v.byDistanceCount[k]),
                    percentile(v.byDistanceHistogram[k], 0.1), percentile(v.byDistanceHistogram[k], 0.5), percentile(v.byDistanceHistogram[k], 0.9)));
        }

        out.append("\nFloor by continentalness            Terrains                  vanilla\n");
        out.append("  continentalness   share   ground  shore dist    share   ground  shore dist\n");
        for (int b = 0; b < C_BUCKETS; b++) {
            if (t.byCCount[b] == 0 && v.byCCount[b] == 0) {
                continue;
            }
            double from = C_FROM + b * C_STEP;
            out.append(String.format(Locale.ROOT, "  %5.2f to %5.2f   %5.1f%%  %6.1f  %9.0f    %5.1f%%  %6.1f  %9.0f%n", from, from + C_STEP,
                    100.0 * t.byCCount[b] / Math.max(1, t.seaColumns), mean(t.byCGround[b], t.byCCount[b]), mean(t.byCDistance[b], t.byCDistanceCount[b]),
                    100.0 * v.byCCount[b] / Math.max(1, v.seaColumns), mean(v.byCGround[b], v.byCCount[b]), mean(v.byCDistance[b], v.byCDistanceCount[b])));
        }

        out.append("\nSea columns by water depth           Terrains   vanilla\n");
        for (int limit : new int[]{5, 10, 20, 30, 40, 50, 60}) {
            out.append(String.format(Locale.ROOT, "  %2d blocks deep or more          %7.1f%%  %7.1f%%%n", limit,
                    100.0 * atLeast(t.depthHistogram, limit) / Math.max(1, t.seaColumns), 100.0 * atLeast(v.depthHistogram, limit) / Math.max(1, v.seaColumns)));
        }
        out.append(String.format(Locale.ROOT, "  mean depth                       %7.1f   %7.1f%n", meanOf(t.depthHistogram), meanOf(v.depthHistogram)));

        out.append("\nEvenness of the floor (height difference between sea columns)\n");
        out.append("                                   Terrains                        vanilla\n");
        out.append("  next column:   p50 p90 p99 p99.9  >=3 blocks          p50 p90 p99 p99.9  >=3 blocks\n");
        out.append(String.format(Locale.ROOT, "                 %3d %3d %3d %5d  %6.2f%%             %3d %3d %3d %5d  %6.2f%%%n",
                percentile(t.step1, 0.5), percentile(t.step1, 0.9), percentile(t.step1, 0.99), percentile(t.step1, 0.999), 100.0 * atLeast(t.step1, 3) / Math.max(1, sum(t.step1)),
                percentile(v.step1, 0.5), percentile(v.step1, 0.9), percentile(v.step1, 0.99), percentile(v.step1, 0.999), 100.0 * atLeast(v.step1, 3) / Math.max(1, sum(v.step1))));
        out.append("  16 blocks on:  p50 p90 p99 p99.9  >=8 blocks          p50 p90 p99 p99.9  >=8 blocks\n");
        out.append(String.format(Locale.ROOT, "                 %3d %3d %3d %5d  %6.2f%%             %3d %3d %3d %5d  %6.2f%%%n",
                percentile(t.step16, 0.5), percentile(t.step16, 0.9), percentile(t.step16, 0.99), percentile(t.step16, 0.999), 100.0 * atLeast(t.step16, 8) / Math.max(1, sum(t.step16)),
                percentile(v.step16, 0.5), percentile(v.step16, 0.9), percentile(v.step16, 0.99), percentile(v.step16, 0.999), 100.0 * atLeast(v.step16, 8) / Math.max(1, sum(v.step16))));

        out.append("\nCoastline\n");
        out.append(String.format(Locale.ROOT, "  dry land: Terrains %.2f%%, vanilla %.2f%% of the regions%n",
                100.0 * t.dryColumns / Math.max(1, t.allColumns), 100.0 * v.dryColumns / Math.max(1, v.allColumns)));
        out.append(String.format(Locale.ROOT, "  columns dry in Terrains only: %.3f%%, wet in Terrains only: %.3f%% of the regions%n",
                100.0 * toDry / Math.max(1, compared), 100.0 * toWet / Math.max(1, compared)));
        out.append(String.format(Locale.ROOT, "  dry columns with sea climate (islets, sandbars): Terrains %d, vanilla %d%n", t.dryInSeaBand, v.dryInSeaBand));
        return out.toString();
    }

    private static double mean(double total, long count) {
        return count == 0 ? Double.NaN : total / count;
    }

    private static long sum(long[] histogram) {
        long total = 0;
        for (long count : histogram) {
            total += count;
        }
        return total;
    }

    private static long atLeast(long[] histogram, int limit) {
        long total = 0;
        for (int i = limit; i < histogram.length; i++) {
            total += histogram[i];
        }
        return total;
    }

    private static double meanOf(long[] histogram) {
        double total = 0;
        long count = 0;
        for (int i = 0; i < histogram.length; i++) {
            total += (double) i * histogram[i];
            count += histogram[i];
        }
        return count == 0 ? Double.NaN : total / count;
    }

    private static int percentile(long[] histogram, double p) {
        long total = sum(histogram);
        if (total == 0) {
            return -1;
        }
        long target = (long) Math.ceil(p * total);
        long seen = 0;
        for (int i = 0; i < histogram.length; i++) {
            seen += histogram[i];
            if (seen >= target) {
                return i;
            }
        }
        return histogram.length - 1;
    }
}

package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.NaturalShape;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.function.Consumer;

final class ShapeMetrics {
    private static final int SEEDS = 2;
    private static final int WINDOWS = 5;
    private static final int CHUNKS = 32;
    private static final int SIZE = CHUNKS * ChunkSampler.WIDTH;
    private static final int COLUMNS = SIZE * SIZE;
    private static final int RADIUS = 24_000;
    private static final int APART = 1500;
    private static final int ATTEMPTS = 400_000;
    private static final int CELL = 4;
    private static final int CELLS = SIZE / CELL;
    private static final int[] DISTANCES = {1, 2, 4, 8, 16, 24, 32, 64};
    private static final int[] BOXES = {2, 4, 8, 16, 32, 64};
    private static final int WATER = 62;
    private static final int LOW = 72;
    private static final int HIGH = 90;
    private static final double OCEAN_BELOW = -0.19;
    private static final double[] BANDS = {-0.375, -0.1, 0.1};
    private static final int LAKE_SAMPLES = 400_000;

    enum Kind {
        RIVER("Rivers through flat inland"),
        COAST("Coasts"),
        FOOT("Feet of hills and mountains"),
        LAKE("Lakes on flat land");

        final String title;

        Kind(String title) {
            this.title = title;
        }
    }

    private static final class Histogram {
        private final long[] counts = new long[1024];
        private long total;

        void add(int value) {
            this.counts[Math.max(0, Math.min(this.counts.length - 1, value + 256))]++;
            this.total++;
        }

        void add(Histogram other) {
            for (int i = 0; i < this.counts.length; i++) {
                this.counts[i] += other.counts[i];
            }
            this.total += other.total;
        }

        int at(double share) {
            long want = (long) Math.ceil(share * this.total);
            long seen = 0;
            for (int i = 0; i < this.counts.length; i++) {
                seen += this.counts[i];
                if (seen >= want && seen > 0) {
                    return i - 256;
                }
            }
            return 0;
        }

        String text() {
            return this.total == 0 ? "-" : at(0.1) + " / " + at(0.5) + " / " + at(0.9);
        }
    }

    private static final class Tally {
        int windows;
        final Histogram[] heights = new Histogram[DISTANCES.length];
        final Histogram width = new Histogram();
        final Histogram depth = new Histogram();
        final Histogram rise = new Histogram();
        final Histogram angles = new Histogram();
        long shore;
        long steepShore;
        long bankShore;
        long islands;
        long knolls;
        long pits;
        long lakes;
        long lakeColumns;
        long lakeWater;
        final Histogram lakeArea = new Histogram();
        final Histogram[] bands = new Histogram[BANDS.length + 1];
        final double[] boxes = new double[BOXES.length];

        Tally() {
            for (int i = 0; i < this.heights.length; i++) {
                this.heights[i] = new Histogram();
            }
            for (int i = 0; i < this.bands.length; i++) {
                this.bands[i] = new Histogram();
            }
        }

        synchronized void add(Tally other) {
            this.windows += other.windows;
            for (int i = 0; i < this.heights.length; i++) {
                this.heights[i].add(other.heights[i]);
            }
            this.width.add(other.width);
            this.depth.add(other.depth);
            this.rise.add(other.rise);
            this.angles.add(other.angles);
            this.shore += other.shore;
            this.steepShore += other.steepShore;
            this.bankShore += other.bankShore;
            this.islands += other.islands;
            this.knolls += other.knolls;
            this.pits += other.pits;
            this.lakes += other.lakes;
            this.lakeColumns += other.lakeColumns;
            this.lakeWater += other.lakeWater;
            this.lakeArea.add(other.lakeArea);
            for (int i = 0; i < this.bands.length; i++) {
                this.bands[i].add(other.bands[i]);
            }
            for (int i = 0; i < this.boxes.length; i++) {
                this.boxes[i] += other.boxes[i];
            }
        }
    }

    private record Window(int x, int z, int[] ground, boolean[] water, double[] continentalness, double[] erosion, double[] lake) {
        double cell(double[] values, int column) {
            return values[(column / SIZE / CELL) * CELLS + column % SIZE / CELL];
        }
    }

    private ShapeMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Kind[] kinds = Kind.values();
        Tally[][] tallies = new Tally[kinds.length][2];
        for (Tally[] row : tallies) {
            row[0] = new Tally();
            row[1] = new Tally();
        }
        long flatPoints = 0;
        long lakePoints = 0;
        for (int s = 0; s < Math.min(SEEDS, seeds.length); s++) {
            NoiseGeneratorSettings settings = ((NoiseBasedChunkGenerator) terrains).generatorSettings().value();
            DensityFunction lakeAt = Densities.wired(access, settings, Densities.decode(access, "\"" + NaturalShape.LAKE + "\""), seeds[s]);
            DensityFunction flatAt = Densities.wired(access, settings, Densities.decode(access, "\"terrains:overworld/flatness\""), seeds[s]);
            SplittableRandom random = new SplittableRandom(seeds[s] ^ 0x1A4EL);
            for (int i = 0; i < LAKE_SAMPLES; i++) {
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(random.nextInt(-RADIUS, RADIUS), 0, random.nextInt(-RADIUS, RADIUS));
                if (flatAt.compute(point) >= 0.9) {
                    flatPoints++;
                    if (lakeAt.compute(point) >= NaturalShape.LAKE_WATER) {
                        lakePoints++;
                    }
                }
            }
            for (int g = 0; g < 2; g++) {
                String label = g == 0 ? "Terrains" : "vanilla";
                GeneratorProbe probe = GeneratorProbe.create(label, g == 0 ? terrains : vanilla, access, seeds[s], heights);
                NoiseBasedChunkGenerator filled = Densities.caveFree(access, probe.generator(), g == 0 ? "terrains" : "minecraft");
                ChunkSampler sampler = GeneratorProbe.create(label + " without caves", filled, access, seeds[s], heights).chunks(access);
                for (Kind kind : kinds) {
                    if (kind == Kind.LAKE && g == 1) {
                        continue;
                    }
                    List<int[]> sites = sites(probe, kind, seeds[s], lakeAt);
                    for (int[] site : sites) {
                        tallies[kind.ordinal()][g].add(measure(kind, window(sampler, probe, site[0], site[1], g == 0 ? lakeAt : null)));
                    }
                    progress.accept(String.format(Locale.ROOT, "seed %d, %s, %s: %d windows", seeds[s], label, kind.title, sites.size()));
                }
            }
        }
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT,
                "Natural shapes, %d x %d block windows of cave-free terrain; numbers are p10 / p50 / p90, Terrains | vanilla%n", SIZE, SIZE));
        for (Kind kind : kinds) {
            Tally a = tallies[kind.ordinal()][0];
            Tally b = tallies[kind.ordinal()][1];
            out.append(String.format(Locale.ROOT, "%n%s (%d | %d windows)%n", kind.title, a.windows, b.windows));
            if (kind == Kind.LAKE) {
                out.append(String.format(Locale.ROOT, "  lakes under %.2f %% of flat land; %d lakes, tens of columns each %s%n", share(lakePoints, flatPoints), a.lakes, a.lakeArea.text()));
                out.append(String.format(Locale.ROOT, "  lake columns that hold water %.2f %%%n", share(a.lakeWater, a.lakeColumns)));
            } else if (kind != Kind.FOOT) {
                for (int i = 0; i < DISTANCES.length; i++) {
                    out.append(String.format(Locale.ROOT, "  ground above the water, %2d blocks from it: %-18s | %s%n", DISTANCES[i], a.heights[i].text(), b.heights[i].text()));
                }
                out.append(String.format(Locale.ROOT, "  water width %s | %s; depth in the middle %s | %s%n", a.width.text(), b.width.text(), a.depth.text(), b.depth.text()));
                out.append(String.format(Locale.ROOT, "  shore that rises 4-7 within 8 blocks %.1f %% | %.1f %%; 8 and more %.1f %% | %.1f %%%n",
                        share(a.bankShore, a.shore), share(b.bankShore, b.shore), share(a.steepShore, a.shore), share(b.steepShore, b.shore)));
                out.append(String.format(Locale.ROOT, "  islets (4 to 400 columns) per window %.1f | %.1f%n", a.islands / (double) Math.max(1, a.windows), b.islands / (double) Math.max(1, b.windows)));
            } else {
                out.append(String.format(Locale.ROOT, "  blocks from the y %d line to the nearest ground at y %d: %s | %s%n", LOW, HIGH, a.rise.text(), b.rise.text()));
                out.append(String.format(Locale.ROOT, "  slope over 8 blocks between y %d and %d, degrees: %s | %s%n", LOW, HIGH + 10, a.angles.text(), b.angles.text()));
                String[] names = {"mountains", "hills", "feet", "flat land"};
                for (int i = 0; i < names.length; i++) {
                    out.append(String.format(Locale.ROOT, "    in the %s: %s | %s, %d | %d thousand columns%n", names[i], a.bands[i].text(), b.bands[i].text(),
                            a.bands[i].total / 1000, b.bands[i].total / 1000));
                }
                out.append(String.format(Locale.ROOT, "  outlying knolls (y %d, 50 to 6000 columns, not joined to y %d) per window %.1f | %.1f%n", LOW + 4, HIGH,
                        a.knolls / (double) Math.max(1, a.windows), b.knolls / (double) Math.max(1, b.windows)));
            }
            out.append(String.format(Locale.ROOT, "  dry columns below the sea level per window %.1f | %.1f%n", a.pits / (double) Math.max(1, a.windows),
                    b.pits / (double) Math.max(1, b.windows)));
            out.append(String.format(Locale.ROOT, "  roughness of the line (box dimension, 1 = smooth) %.3f | %.3f%n", dimension(a.boxes), dimension(b.boxes)));
        }
        Tally river = tallies[Kind.RIVER.ordinal()][0];
        Tally coast = tallies[Kind.COAST.ordinal()][0];
        Tally foot = tallies[Kind.FOOT.ordinal()][0];
        Tally lake = tallies[Kind.LAKE.ordinal()][0];
        out.append("\nTargets\n");
        target(out, "river shore that rises 4 or more within 8 blocks, percent", share(river.bankShore + river.steepShore, river.shore), 15, 30);
        target(out, "river islets per window", river.islands / (double) Math.max(1, river.windows), 2, 1000);
        target(out, "coast shore that rises 4-7 within 8 blocks, percent", share(coast.bankShore, coast.shore), 20, 30);
        target(out, "median slope at the feet of hills, degrees", foot.angles.at(0.5), 0, 28);
        target(out, "lakes, percent of flat land", share(lakePoints, flatPoints), 1.5, 2.5);
        target(out, "lake columns that hold water, percent", share(lake.lakeWater, lake.lakeColumns), 99, 100);
        return out.toString();
    }

    private static void target(StringBuilder out, String what, double value, double min, double max) {
        out.append(String.format(Locale.ROOT, "  %-5s %s: %.2f (%s to %s)%n", value >= min && value <= max ? "ok" : "MISS", what, value, min, max));
    }

    private static double share(long count, long of) {
        return of == 0 ? 0 : 100.0 * count / of;
    }

    private static List<int[]> sites(GeneratorProbe probe, Kind kind, long seed, DensityFunction lakeAt) {
        SplittableRandom random = new SplittableRandom(seed ^ 0x5AFEL + kind.ordinal() * 7919L);
        List<int[]> sites = new ArrayList<>();
        for (int attempt = 0; attempt < ATTEMPTS && sites.size() < WINDOWS; attempt++) {
            int x = Math.floorDiv(random.nextInt(-RADIUS, RADIUS), 16) * 16;
            int z = Math.floorDiv(random.nextInt(-RADIUS, RADIUS), 16) * 16;
            double c = probe.continentalness(x, z);
            boolean good = switch (kind) {
                case RIVER -> c > 0 && probe.erosion(x, z) >= 0.15 && Math.abs(probe.weirdness(x, z)) < 0.02;
                case COAST -> c > -0.18 && c < -0.15;
                case FOOT -> {
                    double e = probe.erosion(x, z);
                    double w = Math.abs(probe.weirdness(x, z));
                    yield c > 0.05 && e > -0.15 && e < -0.05 && w > 0.3 && w < 0.9;
                }
                case LAKE -> c > 0 && lakeAt.compute(new DensityFunction.SinglePointContext(x, 0, z)) > 0.5;
            };
            for (int[] site : sites) {
                good &= Math.hypot(site[0] - x, site[1] - z) >= APART;
            }
            if (good) {
                sites.add(new int[]{x, z});
            }
        }
        return sites;
    }

    private static Window window(ChunkSampler sampler, GeneratorProbe probe, int centreX, int centreZ, DensityFunction lakeAt) {
        int x0 = centreX - SIZE / 2;
        int z0 = centreZ - SIZE / 2;
        int[] ground = new int[COLUMNS];
        boolean[] water = new boolean[COLUMNS];
        double[] continentalness = new double[CELLS * CELLS];
        double[] erosion = new double[CELLS * CELLS];
        double[] lake = new double[CELLS * CELLS];
        Parallel.forEachRow(CHUNKS * CHUNKS, i -> {
            int cx = i % CHUNKS;
            int cz = i / CHUNKS;
            ChunkSampler.Columns columns = sampler.fill(Math.floorDiv(x0, 16) + cx, Math.floorDiv(z0, 16) + cz);
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int at = (cz * 16 + z) * SIZE + cx * 16 + x;
                    int from = z * 16 + x;
                    ground[at] = columns.ground()[from];
                    water[at] = columns.fluidTop()[from] == WATER && !columns.lava()[from];
                }
            }
            for (int z = 0; z < 16; z += CELL) {
                for (int x = 0; x < 16; x += CELL) {
                    int cell = ((cz * 16 + z) / CELL) * CELLS + (cx * 16 + x) / CELL;
                    continentalness[cell] = probe.continentalness(x0 + cx * 16 + x, z0 + cz * 16 + z);
                    erosion[cell] = probe.erosion(x0 + cx * 16 + x, z0 + cz * 16 + z);
                    lake[cell] = lakeAt == null ? 0 : lakeAt.compute(new DensityFunction.SinglePointContext(x0 + cx * 16 + x, 0, z0 + cz * 16 + z));
                }
            }
        }, Parallel.Progress.NONE);
        return new Window(x0, z0, ground, water, continentalness, erosion, lake);
    }

    private static Tally measure(Kind kind, Window w) {
        Tally tally = new Tally();
        tally.windows = 1;
        for (int i = 0; i < COLUMNS; i++) {
            if (w.ground[i] < WATER - 1 && !w.water[i]) {
                tally.pits++;
            }
        }
        if (kind == Kind.FOOT) {
            feet(w, tally);
        } else if (kind == Kind.LAKE) {
            lakes(w, tally);
        } else {
            shores(kind, w, tally);
        }
        return tally;
    }

    private static void shores(Kind kind, Window w, Tally tally) {
        boolean[] mask = new boolean[COLUMNS];
        for (int i = 0; i < COLUMNS; i++) {
            mask[i] = w.water[i] && (kind == Kind.COAST || w.cell(w.continentalness, i) > -0.12);
        }
        if (kind == Kind.COAST) {
            mask = joinedTo(mask, w);
        }
        double[] toWater = distances(mask);
        boolean[] dry = new boolean[COLUMNS];
        for (int i = 0; i < COLUMNS; i++) {
            dry[i] = !mask[i];
        }
        double[] toLand = distances(dry);
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                int i = z * SIZE + x;
                if (mask[i]) {
                    if (x > 40 && z > 40 && x < SIZE - 41 && z < SIZE - 41 && toLand[i] >= 3 && peak(toLand, i)) {
                        tally.width.add((int) Math.round(2 * toLand[i]));
                        tally.depth.add(WATER - w.ground[i]);
                    }
                    continue;
                }
                if (w.water[i] || kind == Kind.RIVER && w.cell(w.erosion, i) < 0.1) {
                    continue;
                }
                for (int k = 0; k < DISTANCES.length; k++) {
                    if (Math.abs(toWater[i] - DISTANCES[k]) <= 0.5) {
                        tally.heights[k].add(w.ground[i] - WATER);
                    }
                }
                if (toWater[i] <= 1.01) {
                    tally.shore++;
                    int highest = highest(w, x, z, 8) - WATER;
                    if (highest >= 8) {
                        tally.steepShore++;
                    } else if (highest >= 4) {
                        tally.bankShore++;
                    }
                }
            }
        }
        tally.islands += parts(dry, 4, 400, null);
        boxes(mask, tally.boxes);
    }

    private static void lakes(Window w, Tally tally) {
        boolean[] lake = new boolean[COLUMNS];
        for (int i = 0; i < COLUMNS; i++) {
            lake[i] = w.water[i] && w.cell(w.lake, i) > 0.2;
            if (w.cell(w.lake, i) > NaturalShape.LAKE_WATER + 0.1) {
                tally.lakeColumns++;
                if (w.water[i]) {
                    tally.lakeWater++;
                }
            }
        }
        boolean[] seen = new boolean[COLUMNS];
        int[] queue = new int[COLUMNS];
        for (int start = 0; start < COLUMNS; start++) {
            if (!lake[start] || seen[start]) {
                continue;
            }
            int size = region(lake, seen, queue, start);
            if (size >= 60) {
                tally.lakes++;
                tally.lakeArea.add(Math.min(700, size / 10));
            }
        }
        boxes(lake, tally.boxes);
    }

    private static int region(boolean[] mask, boolean[] seen, int[] queue, int start) {
        int end = 0;
        queue[end++] = start;
        seen[start] = true;
        for (int at = 0; at < end; at++) {
            int i = queue[at];
            int x = i % SIZE;
            int z = i / SIZE;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0);
                int nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx >= 0 && nz >= 0 && nx < SIZE && nz < SIZE) {
                    int n = nz * SIZE + nx;
                    if (mask[n] && !seen[n]) {
                        seen[n] = true;
                        queue[end++] = n;
                    }
                }
            }
        }
        return end;
    }

    private static void feet(Window w, Tally tally) {
        boolean[] high = new boolean[COLUMNS];
        boolean[] low = new boolean[COLUMNS];
        boolean[] knoll = new boolean[COLUMNS];
        for (int i = 0; i < COLUMNS; i++) {
            high[i] = w.ground[i] >= HIGH;
            low[i] = w.ground[i] >= LOW;
            knoll[i] = w.ground[i] >= LOW + 4;
        }
        double[] toHigh = distances(high);
        for (int z = 8; z < SIZE - 8; z++) {
            for (int x = 8; x < SIZE - 8; x++) {
                int i = z * SIZE + x;
                if (low[i] && (!low[i - 1] || !low[i + 1] || !low[i - SIZE] || !low[i + SIZE]) && toHigh[i] < 200) {
                    tally.rise.add((int) Math.round(toHigh[i]));
                }
                if (w.ground[i] >= LOW && w.ground[i] <= HIGH + 10) {
                    double dx = w.ground[i + 4] - w.ground[i - 4];
                    double dz = w.ground[i + 4 * SIZE] - w.ground[i - 4 * SIZE];
                    int angle = (int) Math.round(Math.toDegrees(Math.atan(Math.hypot(dx, dz) / 8)));
                    tally.angles.add(angle);
                    double e = w.cell(w.erosion, i);
                    int band = 0;
                    while (band < BANDS.length && e >= BANDS[band]) {
                        band++;
                    }
                    tally.bands[band].add(angle);
                }
            }
        }
        tally.knolls += parts(knoll, 50, 6000, high);
        boxes(knoll, tally.boxes);
    }

    private static int highest(Window w, int x, int z, int reach) {
        int highest = Integer.MIN_VALUE;
        for (int dz = -reach; dz <= reach; dz += 2) {
            for (int dx = -reach; dx <= reach; dx += 2) {
                int nx = x + dx;
                int nz = z + dz;
                if (nx >= 0 && nz >= 0 && nx < SIZE && nz < SIZE && dx * dx + dz * dz <= reach * reach) {
                    highest = Math.max(highest, w.ground[nz * SIZE + nx]);
                }
            }
        }
        return highest;
    }

    private static boolean peak(double[] distance, int i) {
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                if (distance[i + dz * SIZE + dx] > distance[i]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean[] joinedTo(boolean[] water, Window w) {
        boolean[] joined = new boolean[COLUMNS];
        int[] queue = new int[COLUMNS];
        int end = 0;
        for (int i = 0; i < COLUMNS; i++) {
            if (water[i] && w.cell(w.continentalness, i) < OCEAN_BELOW) {
                joined[i] = true;
                queue[end++] = i;
            }
        }
        for (int at = 0; at < end; at++) {
            int i = queue[at];
            int x = i % SIZE;
            int z = i / SIZE;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0);
                int nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx < 0 || nz < 0 || nx >= SIZE || nz >= SIZE) {
                    continue;
                }
                int n = nz * SIZE + nx;
                if (water[n] && !joined[n] && w.cell(w.continentalness, n) < -0.12) {
                    joined[n] = true;
                    queue[end++] = n;
                }
            }
        }
        return joined;
    }

    private static int parts(boolean[] mask, int least, int most, boolean[] avoid) {
        boolean[] seen = new boolean[COLUMNS];
        int[] queue = new int[COLUMNS];
        int found = 0;
        for (int start = 0; start < COLUMNS; start++) {
            if (!mask[start] || seen[start]) {
                continue;
            }
            int end = 0;
            queue[end++] = start;
            seen[start] = true;
            boolean edge = false;
            boolean avoided = false;
            for (int at = 0; at < end; at++) {
                int i = queue[at];
                int x = i % SIZE;
                int z = i / SIZE;
                avoided |= avoid != null && avoid[i];
                for (int k = 0; k < 4; k++) {
                    int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0);
                    int nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    if (nx < 0 || nz < 0 || nx >= SIZE || nz >= SIZE) {
                        edge = true;
                        continue;
                    }
                    int n = nz * SIZE + nx;
                    if (mask[n] && !seen[n]) {
                        seen[n] = true;
                        queue[end++] = n;
                    }
                }
            }
            if (!edge && !avoided && end >= least && end <= most) {
                found++;
            }
        }
        return found;
    }

    private static void boxes(boolean[] mask, double[] into) {
        for (int b = 0; b < BOXES.length; b++) {
            int box = BOXES[b];
            int count = 0;
            for (int z = 0; z + box <= SIZE; z += box) {
                for (int x = 0; x + box <= SIZE; x += box) {
                    boolean first = mask[z * SIZE + x];
                    boolean mixed = false;
                    for (int dz = 0; dz < box && !mixed; dz++) {
                        for (int dx = 0; dx < box; dx++) {
                            if (mask[(z + dz) * SIZE + x + dx] != first) {
                                mixed = true;
                                break;
                            }
                        }
                    }
                    if (mixed) {
                        count++;
                    }
                }
            }
            into[b] += count;
        }
    }

    private static double dimension(double[] counts) {
        double n = 0;
        double sx = 0;
        double sy = 0;
        double sxx = 0;
        double sxy = 0;
        for (int b = 1; b < BOXES.length - 1; b++) {
            if (counts[b] <= 0) {
                continue;
            }
            double x = -Math.log(BOXES[b]);
            double y = Math.log(counts[b]);
            n++;
            sx += x;
            sy += y;
            sxx += x * x;
            sxy += x * y;
        }
        double d = n * sxx - sx * sx;
        return d == 0 ? 0 : (n * sxy - sx * sy) / d;
    }

    private static double[] distances(boolean[] to) {
        double[] squared = new double[COLUMNS];
        for (int i = 0; i < COLUMNS; i++) {
            squared[i] = to[i] ? 0 : 1.0e12;
        }
        double[] line = new double[SIZE];
        double[] result = new double[SIZE];
        int[] vertex = new int[SIZE];
        double[] bound = new double[SIZE + 1];
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                line[z] = squared[z * SIZE + x];
            }
            transform(line, result, vertex, bound);
            for (int z = 0; z < SIZE; z++) {
                squared[z * SIZE + x] = result[z];
            }
        }
        for (int z = 0; z < SIZE; z++) {
            System.arraycopy(squared, z * SIZE, line, 0, SIZE);
            transform(line, result, vertex, bound);
            for (int x = 0; x < SIZE; x++) {
                squared[z * SIZE + x] = Math.sqrt(result[x]);
            }
        }
        return squared;
    }

    private static void transform(double[] f, double[] d, int[] v, double[] z) {
        int k = 0;
        v[0] = 0;
        z[0] = -1.0e20;
        z[1] = 1.0e20;
        Arrays.fill(d, 0);
        for (int q = 1; q < f.length; q++) {
            double s = (f[q] + (double) q * q - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
            while (s <= z[k]) {
                k--;
                s = (f[q] + (double) q * q - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = 1.0e20;
        }
        k = 0;
        for (int q = 0; q < f.length; q++) {
            while (z[k + 1] < q) {
                k++;
            }
            d[q] = (double) (q - v[k]) * (q - v[k]) + f[v[k]];
        }
    }
}

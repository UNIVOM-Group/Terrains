package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainLandforms;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.volcano.Volcano;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.function.Consumer;

final class VolcanoMetrics {
    private static final int COUNT_RADIUS = 40_000;
    private static final int LAND_POINTS = 100_000;
    private static final int MEASURED_PER_SEED = 3;
    private static final int WINDOW_CHUNKS = 30;
    private static final int RAYS = 72;
    private static final int VIEW_CHUNKS = 64;
    private static final int TIMED_CELLS = 16;

    private static final double SPACING_MIN = 2000;
    private static final double SPACING_MAX = 3200;
    private static final int HEIGHT_MIN = 55;
    private static final int HEIGHT_MAX = 125;
    private static final double DIAMETER_MIN = 56;
    private static final double DIAMETER_MAX = 112;
    private static final double DEPTH_MIN = 16;
    private static final double DEPTH_MAX = 42;
    private static final int LAVA_MIN = 3;
    private static final int LAVA_MAX = 7;
    private static final double RATIO_MIN = 1.2;
    private static final double RATIO_MAX = 2.0;
    private static final double LAKE_SHARE_MIN = 0.3;
    private static final double LAKE_SHARE_MAX = 0.75;
    private static final double FEATURES_SEEN_MIN = 0.8;

    private VolcanoMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, int viewSeeds, Path images, Consumer<String> progress) throws IOException {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        DensityFunction markerFunction = Densities.decode(access, "\"" + TerrainLandforms.VOLCANO_BIOME + "\"");
        StringBuilder census = new StringBuilder();
        StringBuilder shapes = new StringBuilder();
        Map<String, Integer> reasons = new TreeMap<>();
        List<Double> nearest = new ArrayList<>();
        List<VolcanoPlumbingMetrics.Result> pipes = new ArrayList<>();
        List<VolcanoLandMetrics.Result> lands = new ArrayList<>();
        List<Double> lowerSlopes = new ArrayList<>();
        VolcanoLandMetrics.Census mesas = new VolcanoLandMetrics.Census();
        long volcanoCount = 0;
        double landArea = 0;
        long candidates = 0;
        long cells = 0;
        int disagree = 0;
        int measured = 0;
        int heightOk = 0;
        int diameterOk = 0;
        int depthOk = 0;
        int lavaOk = 0;
        int containedOk = 0;
        int concaveOk = 0;
        int ratioOk = 0;
        int lakeShareOk = 0;
        int breachPlanned = 0;
        int breachSeen = 0;
        int innerCones = 0;
        int conesPlanned = 0;
        int conesSeen = 0;
        int lobesPlanned = 0;
        int lobesSeen = 0;
        long biomeMarked = 0;
        long biomeMismatch = 0;
        long waterOnCone = 0;
        long waterOnApron = 0;
        String timing = "";

        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            GeneratorProbe probe = GeneratorProbe.create("Terrains Default", generator, access, seed, heights);
            VolcanoField field = VolcanoField.find(probe.random().getOrCreateNoise(VolcanoField.NOISE));
            if (field == null) {
                census.append(String.format(Locale.ROOT, "  seed %d: no volcano field (the terrain does not use terrains:volcano)%n", seed));
                continue;
            }
            int c0 = Math.floorDiv(-COUNT_RADIUS, VolcanoField.CELL);
            int c1 = Math.floorDiv(COUNT_RADIUS - 1, VolcanoField.CELL);
            int n = c1 - c0 + 1;
            VolcanoField.Candidate[][] surveys = new VolcanoField.Candidate[n * n][];
            Parallel.forEachRow(n * n, i -> {
                List<VolcanoField.Candidate> tried = field.survey(c0 + i % n, c0 + i / n);
                surveys[i] = tried == null ? new VolcanoField.Candidate[0] : tried.toArray(VolcanoField.Candidate[]::new);
            }, Parallel.Progress.NONE);
            if (s == 0) {
                timing = surveyTiming(field, c0, seed);
            }
            List<Volcano> volcanoes = new ArrayList<>();
            for (int i = 0; i < surveys.length; i++) {
                Volcano found = null;
                for (VolcanoField.Candidate candidate : surveys[i]) {
                    candidates++;
                    if (candidate.rejection() == null) {
                        found = candidate.volcano();
                    } else {
                        reasons.merge(candidate.rejection(), 1, Integer::sum);
                    }
                }
                if (found != null) {
                    volcanoes.add(found);
                }
                Volcano own = field.volcanoInCell(c0 + i % n, c0 + i / n);
                if (own == null ? found != null : found == null || own.x() != found.x() || own.z() != found.z()) {
                    disagree++;
                }
            }
            cells += n * n;
            mesas.add(field, volcanoes);
            int minBlock = c0 * VolcanoField.CELL;
            int span = n * VolcanoField.CELL;
            SplittableRandom random = new SplittableRandom(seed ^ 0x701CA70L);
            int land = 0;
            for (int i = 0; i < LAND_POINTS; i++) {
                if (probe.continentalness(minBlock + random.nextInt(span), minBlock + random.nextInt(span)) >= OceanMetrics.SEA_BELOW) {
                    land++;
                }
            }
            double seedLand = (double) land / LAND_POINTS * span * (double) span;
            landArea += seedLand;
            volcanoCount += volcanoes.size();
            for (Volcano a : volcanoes) {
                double best = Double.MAX_VALUE;
                for (Volcano b : volcanoes) {
                    if (a != b) {
                        best = Math.min(best, Math.hypot(a.x() - b.x(), a.z() - b.z()));
                    }
                }
                if (best < Double.MAX_VALUE) {
                    nearest.add(best);
                }
            }
            census.append(String.format(Locale.ROOT, "  seed %d: %d volcanoes in %d cells (%,d blocks square), land %.1f %% of it: one volcano per %,.0f blocks square of land%n",
                    seed, volcanoes.size(), n * n, span, 100.0 * land / LAND_POINTS, Math.sqrt(seedLand / Math.max(1, volcanoes.size()))));
            progress.accept(String.format(Locale.ROOT, "seed %d: %d volcanoes", seed, volcanoes.size()));

            volcanoes.sort(Comparator.comparingDouble(v -> (double) v.x() * v.x() + (double) v.z() * v.z()));
            ChunkSampler sampler = probe.chunks(access);
            CarvedChunks maker = new CarvedChunks(probe, access, seed, heights);
            DensityFunction marker = Densities.wired(access, probe.generator().generatorSettings().value(), markerFunction, seed);
            for (int k = 0; k < Math.min(MEASURED_PER_SEED, volcanoes.size()); k++) {
                Volcano volcano = volcanoes.get(k);
                Shape shape = measure(volcano, probe, sampler, marker);
                VolcanoPlumbingMetrics.Result pipe = VolcanoPlumbingMetrics.measure(volcano, field, maker, heights);
                pipes.add(pipe);
                VolcanoLandMetrics.Result around = VolcanoLandMetrics.measure(volcano, field, probe, maker, access, seed);
                lands.add(around);
                lowerSlopes.add(shape.lowerSlope);
                progress.accept(String.format(Locale.ROOT, "seed %d: measured volcano %d", seed, k + 1));
                measured++;
                if (shape.rimMax - shape.foot >= HEIGHT_MIN && shape.rimMax - shape.foot <= HEIGHT_MAX) {
                    heightOk++;
                }
                if (2 * shape.rimRadius >= DIAMETER_MIN && 2 * shape.rimRadius <= DIAMETER_MAX) {
                    diameterOk++;
                }
                if (shape.rimMean - shape.floor >= DEPTH_MIN && shape.rimMean - shape.floor <= DEPTH_MAX) {
                    depthOk++;
                }
                if (shape.lakeDepth >= LAVA_MIN && shape.lakeDepth <= LAVA_MAX) {
                    lavaOk++;
                }
                if (shape.rimMin > volcano.lavaTop()) {
                    containedOk++;
                }
                if (shape.upperSlope > shape.lowerSlope) {
                    concaveOk++;
                }
                if (shape.ratio >= RATIO_MIN && shape.ratio <= RATIO_MAX) {
                    ratioOk++;
                }
                double lakeShare = (double) shape.floorLake / Math.max(1, shape.floorColumns);
                if (lakeShare >= LAKE_SHARE_MIN && lakeShare <= LAKE_SHARE_MAX) {
                    lakeShareOk++;
                }
                if (volcano.breach() != null) {
                    breachPlanned++;
                    if (shape.breachSeen) {
                        breachSeen++;
                    }
                }
                if (volcano.innerCone() != null) {
                    innerCones++;
                }
                conesPlanned += volcano.cones().size();
                conesSeen += shape.conesSeen;
                lobesPlanned += volcano.lobes().size();
                lobesSeen += shape.lobesSeen;
                biomeMarked += shape.marked;
                biomeMismatch += shape.markedOther + shape.biomeUnmarked;
                waterOnCone += shape.waterBands[0] + shape.waterBands[1] + shape.waterBands[2];
                waterOnApron += shape.waterBands[3];
                shapes.append(String.format(Locale.ROOT, "  seed %d, volcano at (%d, %d): foot radius %.0f (up to %.0f), rim %.0f above the land at its centre, crater radius %.1f (up to %.1f), depth %.1f, lava %d over the lowest floor%n",
                        seed, volcano.x(), volcano.z(), volcano.radius(), volcano.outerRadius(), volcano.height(), volcano.craterRadius(), volcano.maxCraterRadius(),
                        volcano.craterDepth(), volcano.lavaTop() - volcano.floorTop()));
                shapes.append(String.format(Locale.ROOT, "    crater outline: rim radius max / min %.2f, rim height p10-p90 %d-%d; breach %s; inner cone %s; tongues %d of %d raised, parasitic cones %d of %d stand out, benches %d, hummocks +-%.1f; lava on %.0f %% of the crater floor%n",
                        shape.ratio, shape.rimP10, shape.rimP90, volcano.breach() == null ? "none" : shape.breachSeen ? "planned and seen" : "planned, not seen",
                        volcano.innerCone() == null ? "no" : "yes", shape.lobesSeen, volcano.lobes().size(), shape.conesSeen, volcano.cones().size(), volcano.benches().size(),
                        volcano.hummocks(), 100 * lakeShare));
                shapes.append(String.format(Locale.ROOT, "    as generated: land around the foot y %d; rim y %d to %d (mean %.1f), so %d above the land; crater rim at radius %.1f (%.0f across), floor y %d (planned %d), %.1f below the rim%n",
                        shape.foot, shape.rimMin, shape.rimMax, shape.rimMean, shape.rimMax - shape.foot, shape.rimRadius, 2 * shape.rimRadius, shape.floor, volcano.floorTop(), shape.rimMean - shape.floor));
                shapes.append(String.format(Locale.ROOT, "    lava lake up to y %d: %d columns, %d deep at most (%d columns of holes below the planned floor filled first); lowest rim %d above the lava; flank slope upper half %.1f deg, lower half %.1f deg, p90 %d deg; water columns on the cone %d%s; biome: %d marked columns, %d marked but another biome, %d volcano biome but not marked%n",
                        volcano.lavaTop(), shape.lakeColumns, shape.lakeDepth, shape.plugged, shape.rimMin - volcano.lavaTop(), shape.upperSlope, shape.lowerSlope, shape.slopeP90, shape.water,
                        shape.water == 0 ? "" : String.format(Locale.ROOT, " (by share of the foot radius: below 0.5 %d, 0.5-0.7 %d, 0.7-0.8 %d, 0.8-0.9 %d; water surface y %d to %d)",
                                shape.waterBands[0], shape.waterBands[1], shape.waterBands[2], shape.waterBands[3], shape.waterLow, shape.waterHigh),
                        shape.marked, shape.markedOther, shape.biomeUnmarked));
                shapes.append(pipe.describe());
                shapes.append(around.describe());
            }

            if (images != null && s < viewSeeds && !volcanoes.isEmpty()) {
                Volcano volcano = volcanoes.get(0);
                progress.accept(String.format(Locale.ROOT, "views of the volcano at (%d, %d)", volcano.x(), volcano.z()));
                views(access, probe, GeneratorProbe.create("vanilla Default", vanilla, access, seed, heights), seed, volcano, images);
            }
        }

        StringBuilder out = new StringBuilder();
        out.append("Volcanoes\n");
        out.append(String.format(Locale.ROOT, "  %d cells of %d blocks, each trying up to %d candidate sites (%d tried in all); %d volcanoes, so %.1f %% of the cells have one; "
                        + "the field's own answer differs from the survey's for %d cells%n",
                cells, VolcanoField.CELL, VolcanoField.TRIES, candidates, volcanoCount, 100.0 * volcanoCount / Math.max(1, cells), disagree));
        out.append(census);
        double spacing = Math.sqrt(landArea / Math.max(1, volcanoCount));
        double[] gaps = nearest.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        out.append(String.format(Locale.ROOT, "  all seeds: one volcano per %,.0f blocks square of land; nearest other volcano p10 %.0f, p50 %.0f, p90 %.0f blocks%n",
                spacing, quantile(gaps, 0.1), quantile(gaps, 0.5), quantile(gaps, 0.9)));
        out.append(timing);
        out.append("  candidate sites tried that did not suit, by the first reason (centre, flank, foot or the ring beyond the foot):\n");
        long allCandidates = candidates;
        reasons.forEach((reason, count) -> out.append(String.format(Locale.ROOT, "    %-18s %5d  %5.1f %%%n", reason, count, 100.0 * count / Math.max(1, allCandidates))));
        out.append(shapes);
        out.append("\nVolcano targets\n");
        out.append(target(spacing >= SPACING_MIN && spacing <= SPACING_MAX, String.format(Locale.ROOT, "about one volcano per 2,500 blocks of land: mean spacing %.0f-%.0f blocks  [%.0f]", SPACING_MIN, SPACING_MAX, spacing)));
        out.append(target(disagree == 0, "the field finds the same volcanoes as its candidates  [" + disagree + " cells differ]"));
        out.append(target(heightOk == measured, String.format(Locale.ROOT, "rim %d-%d above the land around the foot  [%d of %d]", HEIGHT_MIN, HEIGHT_MAX, heightOk, measured)));
        out.append(target(diameterOk == measured, String.format(Locale.ROOT, "crater %.0f-%.0f across at the rim  [%d of %d]", DIAMETER_MIN, DIAMETER_MAX, diameterOk, measured)));
        out.append(target(depthOk == measured, String.format(Locale.ROOT, "crater floor %.0f-%.0f below the rim  [%d of %d]", DEPTH_MIN, DEPTH_MAX, depthOk, measured)));
        out.append(target(lavaOk == measured, String.format(Locale.ROOT, "lava lake %d-%d deep  [%d of %d]", LAVA_MIN, LAVA_MAX, lavaOk, measured)));
        out.append(target(lakeShareOk == measured, String.format(Locale.ROOT, "lava on %.0f-%.0f %% of the crater floor (planned 35-70 %%)  [%d of %d]",
                100 * LAKE_SHARE_MIN, 100 * LAKE_SHARE_MAX, lakeShareOk, measured)));
        out.append(target(ratioOk == measured, String.format(Locale.ROOT, "irregular craters: rim radius max / min %.1f-%.1f (planned 1.3-1.8)  [%d of %d]",
                RATIO_MIN, RATIO_MAX, ratioOk, measured)));
        out.append(target(breachSeen == breachPlanned, String.format(Locale.ROOT, "breaches cut down to the lava where planned  [%d of %d]", breachSeen,
                breachPlanned)));
        out.append(target(conesSeen >= FEATURES_SEEN_MIN * conesPlanned, String.format(Locale.ROOT, "parasitic cones stand out on the flanks, 80 %%+  [%d of %d]",
                conesSeen, conesPlanned)));
        out.append(target(lobesSeen >= FEATURES_SEEN_MIN * lobesPlanned, String.format(Locale.ROOT, "lava-flow tongues raised above the flank beside them, 80 %%+  [%d of %d]",
                lobesSeen, lobesPlanned)));
        out.append(String.format(Locale.ROOT, "  info  inner cones in %d of %d measured craters%n", innerCones, measured));
        out.append(VolcanoPlumbingMetrics.targets(pipes));
        out.append(VolcanoLandMetrics.targets(mesas, lands, lowerSlopes));
        out.append(target(containedOk == measured, String.format(Locale.ROOT, "the crater rim holds the lava everywhere  [%d of %d]", containedOk, measured)));
        out.append(target(concaveOk == measured, String.format(Locale.ROOT, "concave flanks: steeper in the upper half than in the lower  [%d of %d]", concaveOk, measured)));
        out.append(target(biomeMismatch <= 0.01 * biomeMarked, String.format(Locale.ROOT, "volcano biome where the function marks it: mismatches at most 1 %% of the marked columns  [%d of %d]", biomeMismatch, biomeMarked)));
        out.append(target(waterOnCone == 0, "no water on the cones, within 0.8 of the foot radius (no rivers, lakes or flooded cave mouths)  [" + waterOnCone + " columns]"));
        out.append("  info  water on the foot aprons, 0.8-0.9 of the foot radius, where a cone stands only 3-8 blocks above the land, so the land's own puddles show: "
                + waterOnApron + " columns\n");
        out.append(String.format(Locale.ROOT, "  (%.0f s)%n", (System.nanoTime() - start) / 1.0e9));
        return out.toString();
    }

    private static String surveyTiming(VolcanoField field, int c0, long seed) {
        long[] nanos = new long[TIMED_CELLS * TIMED_CELLS];
        for (int i = 0; i < nanos.length; i++) {
            long from = System.nanoTime();
            field.survey(c0 + i % TIMED_CELLS, c0 + i / TIMED_CELLS);
            nanos[i] = System.nanoTime() - from;
        }
        Arrays.sort(nanos);
        double mean = Arrays.stream(nanos).average().orElse(0);
        return String.format(Locale.ROOT, "  site survey on one thread, %d cells of seed %d: mean %.1f ms, median %.1f ms, p90 %.1f ms, max %.1f ms per cell%n",
                nanos.length, seed, mean / 1.0e6, nanos[nanos.length / 2] / 1.0e6, nanos[nanos.length * 9 / 10] / 1.0e6, nanos[nanos.length - 1] / 1.0e6);
    }

    private static final int DRY_BEYOND = 24;
    private static final int DRY_FROM = 63;

    private static String target(boolean pass, String text) {
        return "  " + (pass ? "PASS" : "FAIL") + "  " + text + "\n";
    }

    private static double quantile(double[] sorted, double p) {
        return sorted.length == 0 ? Double.NaN : sorted[Math.min(sorted.length - 1, (int) Math.floor(p * sorted.length))];
    }

    private static final class Shape {
        int foot;
        int rimMin = Integer.MAX_VALUE;
        int rimMax = Integer.MIN_VALUE;
        double rimMean;
        double rimRadius;
        int floor = Integer.MAX_VALUE;
        int lakeColumns;
        int lakeDepth;
        int plugged;
        double upperSlope;
        double lowerSlope;
        int slopeP90;
        int water;
        final int[] waterBands = new int[4];
        int waterLow = Integer.MAX_VALUE;
        int waterHigh = Integer.MIN_VALUE;
        long marked;
        long markedOther;
        long biomeUnmarked;
        double ratio;
        int rimP10;
        int rimP90;
        boolean breachSeen;
        int floorColumns;
        int floorLake;
        int conesSeen;
        int lobesSeen;
    }

    private static Shape measure(Volcano volcano, GeneratorProbe probe, ChunkSampler sampler, DensityFunction marker) {
        int size = WINDOW_CHUNKS * 16;
        int x0 = Math.floorDiv(volcano.x() - size / 2, 16) * 16;
        int z0 = Math.floorDiv(volcano.z() - size / 2, 16) * 16;
        int[] ground = new int[size * size];
        int[] fluidTop = new int[size * size];
        boolean[] wet = new boolean[size * size];
        boolean[] lava = new boolean[size * size];
        Parallel.forEachRow(WINDOW_CHUNKS * WINDOW_CHUNKS, index -> {
            int cx = index % WINDOW_CHUNKS;
            int cz = index / WINDOW_CHUNKS;
            ChunkSampler.Columns columns = sampler.fill(x0 / 16 + cx, z0 / 16 + cz);
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int at = (cz * 16 + z) * size + cx * 16 + x;
                    ground[at] = columns.ground()[z * 16 + x];
                    fluidTop[at] = columns.fluidTop()[z * 16 + x];
                    wet[at] = columns.wet(z * 16 + x);
                    lava[at] = columns.lava()[z * 16 + x];
                }
            }
        }, Parallel.Progress.NONE);
        Shape shape = new Shape();
        double outer = volcano.outerRadius();
        IntArrayList foot = new IntArrayList();
        int lavaTop = volcano.lavaTop();
        int floorTop = volcano.floorTop();
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int i = z * size + x;
                double dx = x0 + x - volcano.x();
                double dz = z0 + z - volcano.z();
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r >= outer + 8 && r <= outer + 40) {
                    foot.add(ground[i]);
                }
                if (r <= 0.5 * volcano.craterRadius()) {
                    shape.floor = Math.min(shape.floor, ground[i]);
                }
                if (volcano.flankPosition(dx, dz) < 0 && ground[i] < lavaTop) {
                    shape.lakeColumns++;
                    shape.lakeDepth = Math.max(shape.lakeDepth, lavaTop - Math.max(ground[i], floorTop - 1));
                    if (ground[i] < floorTop - 1) {
                        shape.plugged++;
                    }
                }
                if (r <= 0.75 * volcano.craterRadiusAt(Math.atan2(dz, dx))) {
                    shape.floorColumns++;
                    if (ground[i] < lavaTop) {
                        shape.floorLake++;
                    }
                }
                if (r < outer * 0.9 && wet[i] && !lava[i]) {
                    shape.water++;
                    shape.waterBands[r < 0.5 * outer ? 0 : r < 0.7 * outer ? 1 : r < 0.8 * outer ? 2 : 3]++;
                    shape.waterLow = Math.min(shape.waterLow, fluidTop[i]);
                    shape.waterHigh = Math.max(shape.waterHigh, fluidTop[i]);
                }
                if (x % 4 == 0 && z % 4 == 0) {
                    double mark = marker.compute(new DensityFunction.SinglePointContext(x0 + x, 0, z0 + z));
                    boolean marked = mark >= 0.5 && mark < 1.5;
                    boolean biome = probe.biome(x0 + x, ground[i], z0 + z).is(TerrainsBiomes.VOLCANO);
                    if (marked) {
                        shape.marked++;
                        if (!biome) {
                            shape.markedOther++;
                        }
                    } else if (biome) {
                        shape.biomeUnmarked++;
                    }
                }
            }
        }
        foot.sort(null);
        shape.foot = foot.isEmpty() ? 0 : foot.getInt(foot.size() / 2);

        double rimSum = 0;
        double radiusSum = 0;
        double upperSum = 0;
        int upperCount = 0;
        double lowerSum = 0;
        int lowerCount = 0;
        long[] slopes = new long[91];
        double nearest = Double.MAX_VALUE;
        double farthest = 0;
        IntArrayList rims = new IntArrayList();
        for (int k = 0; k < RAYS; k++) {
            double angle = k * 2 * Math.PI / RAYS;
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            int best = Integer.MIN_VALUE;
            double bestR = 0;
            double rc = volcano.craterRadiusAt(angle);
            for (double r = 0.7 * rc; r <= rc + 15; r += 0.5) {
                int g = groundAt(ground, size, x0, z0, volcano.x() + r * cos, volcano.z() + r * sin);
                if (g > best) {
                    best = g;
                    bestR = r;
                }
            }
            shape.rimMin = Math.min(shape.rimMin, best);
            shape.rimMax = Math.max(shape.rimMax, best);
            rimSum += best;
            radiusSum += bestR;
            if (best <= volcano.lavaTop() + 3) {
                shape.breachSeen = true;
            }
            if (!volcano.inBreach(bestR * cos, bestR * sin, 6)) {
                nearest = Math.min(nearest, bestR);
                farthest = Math.max(farthest, bestR);
                rims.add(best);
            }
            double footR = volcano.radiusAt(angle);
            boolean dry = true;
            for (double r = 0.7 * footR; r <= footR + DRY_BEYOND && dry; r += 1) {
                dry = groundAt(ground, size, x0, z0, volcano.x() + r * cos, volcano.z() + r * sin) >= DRY_FROM;
            }
            for (double r = bestR + 2; r + 4 <= footR - 2; r += 1) {
                int high = groundAt(ground, size, x0, z0, volcano.x() + r * cos, volcano.z() + r * sin);
                int low = groundAt(ground, size, x0, z0, volcano.x() + (r + 4) * cos, volcano.z() + (r + 4) * sin);
                double degrees = Math.toDegrees(Math.atan(Math.max(0, high - low) / 4.0));
                slopes[(int) Math.round(degrees)]++;
                double t = (r - volcano.craterRadius()) / (footR - volcano.craterRadius());
                if (t < 0.5) {
                    upperSum += degrees;
                    upperCount++;
                } else if (dry) {
                    lowerSum += degrees;
                    lowerCount++;
                }
            }
        }
        shape.rimMean = rimSum / RAYS;
        shape.rimRadius = radiusSum / RAYS;
        shape.upperSlope = upperSum / Math.max(1, upperCount);
        shape.lowerSlope = lowerSum / Math.max(1, lowerCount);
        long total = Arrays.stream(slopes).sum();
        long seen = 0;
        for (int d = 0; d < slopes.length; d++) {
            seen += slopes[d];
            if (seen >= 0.9 * total) {
                shape.slopeP90 = d;
                break;
            }
        }
        shape.ratio = farthest / Math.max(1, nearest);
        rims.sort(null);
        shape.rimP10 = rims.isEmpty() ? 0 : rims.getInt(rims.size() / 10);
        shape.rimP90 = rims.isEmpty() ? 0 : rims.getInt(rims.size() * 9 / 10);
        for (Volcano.Cone cone : volcano.cones()) {
            double sum = 0;
            double sumX = 0;
            double sumZ = 0;
            double ring = 1.6 * cone.radius();
            for (int k = 0; k < 16; k++) {
                double a = k * Math.PI / 8;
                double h = groundAt(ground, size, x0, z0, volcano.x() + cone.dx() + ring * Math.cos(a), volcano.z() + cone.dz() + ring * Math.sin(a));
                sum += h;
                sumX += h * Math.cos(a);
                sumZ += h * Math.sin(a);
            }
            double mean = sum / 16;
            double slopeX = sumX / (8 * ring);
            double slopeZ = sumZ / (8 * ring);
            double raise = -Double.MAX_VALUE;
            for (double ex = -cone.radius(); ex <= cone.radius(); ex += 1) {
                for (double ez = -cone.radius(); ez <= cone.radius(); ez += 1) {
                    if (ex * ex + ez * ez > cone.radius() * cone.radius()) {
                        continue;
                    }
                    double plane = mean + slopeX * ex + slopeZ * ez;
                    raise = Math.max(raise, groundAt(ground, size, x0, z0, volcano.x() + cone.dx() + ex, volcano.z() + cone.dz() + ez) - plane);
                }
            }
            if (raise >= 0.4 * cone.height()) {
                shape.conesSeen++;
            }
        }
        for (Volcano.Lobe lobe : volcano.lobes()) {
            double raised = 0;
            int samples = 0;
            for (double t = lobe.start() + 0.05; t <= lobe.end() - 0.05; t += 0.04) {
                double guess = lobe.angle();
                double rc = volcano.craterRadiusAt(guess);
                double r = rc + t * (volcano.radiusAt(guess) - rc);
                double centre = lobe.angle() + lobe.meander() * Math.sin(r / 23.0 + lobe.phase()) * t;
                double width = lobe.halfWidth() * (0.55 + 0.45 * Math.min(1, t / lobe.end())) + 4;
                double cx = volcano.x() + r * Math.cos(centre);
                double cz = volcano.z() + r * Math.sin(centre);
                double sideX = -Math.sin(centre) * width;
                double sideZ = Math.cos(centre) * width;
                double mid = groundAt(ground, size, x0, z0, cx, cz);
                double sides = 0.5 * (groundAt(ground, size, x0, z0, cx + sideX, cz + sideZ) + groundAt(ground, size, x0, z0, cx - sideX, cz - sideZ));
                raised += mid - sides;
                samples++;
            }
            if (samples > 0 && raised / samples >= 1) {
                shape.lobesSeen++;
            }
        }
        return shape;
    }

    private static int groundAt(int[] ground, int size, int x0, int z0, double x, double z) {
        int column = Math.max(0, Math.min(size - 1, (int) Math.floor(x + 0.5) - x0));
        int row = Math.max(0, Math.min(size - 1, (int) Math.floor(z + 0.5) - z0));
        return ground[row * size + column];
    }

    private static void views(RegistryAccess access, GeneratorProbe terrains, GeneratorProbe vanilla, long seed, Volcano volcano, Path images) throws IOException {
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        CarvedChunks after = new CarvedChunks(terrains, access, seed, heights);
        CarvedChunks before = new CarvedChunks(vanilla, access, seed, heights);
        LandformViews.Decorator features = LandformViews.terrainsFeatures(access, terrains, seed);
        String name = "volcano-seed" + seed;
        int originX = volcano.x() - VIEW_CHUNKS * 8;
        int originZ = volcano.z() - VIEW_CHUNKS * 8;
        LandformViews.Relief reliefAfter = LandformViews.relief(after, features, originX, originZ, VIEW_CHUNKS, 1);
        LandformViews.Relief reliefBefore = LandformViews.relief(before, LandformViews.NONE, originX, originZ, VIEW_CHUNKS, 1);
        int size = reliefAfter.size();
        int x0 = Math.floorDiv(originX, 16) * 16;
        int z0 = Math.floorDiv(originZ, 16) * 16;
        String area = String.format(Locale.ROOT, "Seed %d, %,d x %,d blocks from (%d, %d) to (%d, %d), volcano centre (%d, %d), 1 pixel = 1 block. North is up.",
                seed, size, size, x0, z0, x0 + size - 1, z0 + size - 1, volcano.x(), volcano.z());
        long minPixels = (long) (0.002 * size * size);
        LandformViews.writePair(images, name + "-relief", size, size, reliefBefore.relief(), reliefAfter.relief(),
                "Volcano, top blocks shaded by slope. " + area + " Surface rules and the Terrains rock features only: no trees, plants or structures.",
                LandformViews.blockLegend("Top block", reliefBefore.seen(), reliefAfter.seen(), minPixels));
        List<String> biomeLegend = new ArrayList<>();
        biomeLegend.add("#Vanilla");
        biomeLegend.addAll(reliefBefore.biomeLegend(0.005, 12));
        biomeLegend.add("#Terrains");
        biomeLegend.addAll(reliefAfter.biomeLegend(0.005, 12));
        LandformViews.writePair(images, name + "-biomes", size, size, reliefBefore.biomes(), reliefAfter.biomes(),
                "Volcano, biomes at the surface, shaded by the terrain. " + area, biomeLegend);

        int sea = terrains.seaLevel();
        LandformViews.Section sectionAfter = LandformViews.section(after, features, volcano.x(), volcano.z(), 0, LandformViews.SECTION_LENGTH,
                LandformViews.SECTION_MIN_Y, LandformViews.SECTION_MAX_Y, LandformViews.SECTION_SCALE, sea);
        LandformViews.Section sectionBefore = LandformViews.section(before, LandformViews.NONE, volcano.x(), volcano.z(), 0, LandformViews.SECTION_LENGTH,
                LandformViews.SECTION_MIN_Y, LandformViews.SECTION_MAX_Y, LandformViews.SECTION_SCALE, sea);
        int half = LandformViews.SECTION_LENGTH / 2;
        LandformViews.writePair(images, name + "-section", sectionAfter.width(), sectionAfter.height(), sectionBefore.rgb(), sectionAfter.rgb(),
                String.format(Locale.ROOT, "Volcano, west-east section through its centre: seed %d, z = %d, x %d to %d, y %d to %d, 1 block = %d pixels. "
                                + "Black: air and caves; dotted line: sea level. No carver caves, ores or trees.",
                        seed, volcano.z(), volcano.x() - half, volcano.x() + half - 1, LandformViews.SECTION_MIN_Y, LandformViews.SECTION_MAX_Y,
                        LandformViews.SECTION_SCALE),
                LandformViews.blockLegend("Blocks", sectionBefore.seen(), sectionAfter.seen(), 40));
    }
}

package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.worldgen.TerrainLandforms;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import com.mrlacar.terrains.worldgen.desert.Canyon;
import com.mrlacar.terrains.worldgen.desert.DesertField;
import com.mrlacar.terrains.worldgen.desert.Oasis;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class DesertMetrics {
    private static final int BLEND = 12;
    private static final int SURVEY_RADIUS = 24_576;
    private static final int GRID = 64;
    private static final int TILE = 32;
    private static final int OASIS_TILE = 8;
    private static final long LARGE_DESERT = 2_000_000L;
    private static final int MEASURED_SEEDS = 2;
    private static final int CANYON_WINDOW = 512;
    private static final int SPIRE_WINDOW = 256;
    private static final int MARGIN = 16;
    private static final int RIM_DROP = 3;
    private static final int INTERIOR = 16;
    private static final int DEEP_INSIDE = 60;
    private static final int MEDIAL_BORDER = 48;
    private static final int OUTSIDE_POINTS = 16;
    private static final int INTERIOR_SCAN = 48;
    private static final int ROCK_ROOTS = 8;
    private static final int SMALL_ROCK_HEIGHT = 8;
    private static final double SMALL_ROCK_WIDTH = 2.0;

    private static final double CANYON_SHARE_MIN = 0.4;
    private static final double CANYON_PER_DESERT_MAX = 1.5;
    private static final double CANYON_GAP_MIN = 1500;
    private static final int HEIGHT_MIN = 38;
    private static final int HEIGHT_MAX = 62;
    private static final int DEPTH_MIN = 35;
    private static final int DEPTH_MAX = 60;
    private static final double WIDTH_MIN = 22;
    private static final double WIDTH_MAX = 75;
    private static final double FLAT_FLOOR_MIN = 0.9;
    private static final double FLAT_TOP_MIN = 0.85;
    private static final double BAND_SHARE_MIN = 0.85;
    private static final double BIOME_SHARE_MIN = 0.95;
    private static final double WALL_BIOME_SHARE_MIN = 0.9;
    private static final double OASIS_SPACING_MIN = 550;
    private static final double OASIS_SPACING_MAX = 900;
    private static final double BIG_SHARE_MIN = 0.07;
    private static final double BIG_SHARE_MAX = 0.2;
    private static final double OUTER_OASIS_MAX = 0.05;
    private static final double SMALL_ACROSS_MIN = 78;
    private static final double SMALL_ACROSS_MAX = 105;
    private static final double BIG_ACROSS_MIN = 240;
    private static final double BIG_ACROSS_MAX = 330;
    private static final int RELIEF_MIN = 4;
    private static final int SPIRE_HEIGHT_MIN = 10;
    private static final int SPIRE_HEIGHT_MAX = 41;
    private static final double SPIRE_WIDTH_MIN = 2.5;
    private static final double SPIRE_WIDTH_MAX = 9.5;

    private static final byte OTHER = 0;
    private static final byte DESERT = 1;
    private static final byte SPIRES = 2;
    private static final byte CANYON = 3;
    private static final byte OASIS = 4;
    private static final byte BADLANDS = 5;
    private static final String[] KIND_NAMES = {"other", "desert", "desert spires", "desert canyon", "oasis", "badlands family"};
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}};
    private static final int EXAMPLES = 4;
    private static final int BADLANDS_NEAR = 8;

    private DesertMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(generator, access);
        Totals totals = new Totals();
        Checks checks = new Checks();
        StringBuilder census = new StringBuilder();
        StringBuilder canyonLines = new StringBuilder();
        StringBuilder oasisLines = new StringBuilder();
        StringBuilder spireLines = new StringBuilder();
        StringBuilder timing = new StringBuilder();
        boolean canyonOasisMeasured = false;
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            GeneratorProbe probe = GeneratorProbe.create("Terrains Default", generator, access, seed, heights);
            DesertField field = DesertField.find(probe.random().getOrCreateNoise(DesertField.NOISE));
            NormalNoise noise = field == null ? null : field.noise();
            if (field == null || noise == null) {
                census.append(String.format(Locale.ROOT, "  seed %d: no desert field (the terrain does not use terrains:desert)%n", seed));
                continue;
            }
            long surveyStart = System.nanoTime();
            Survey survey = survey(probe, field, totals);
            census.append(survey.line(seed));
            progress.accept(String.format(Locale.ROOT, "seed %d: %d canyons, %d oases (%.0f s)", seed, survey.canyons.size(), survey.oases.size(),
                    (System.nanoTime() - surveyStart) / 1.0e9));
            if (s >= MEASURED_SEEDS) {
                Oasis floorOasis = canyonOasisMeasured ? null : survey.oases.stream().filter(o -> o.canyon)
                        .min(Comparator.comparingDouble(o -> (double) o.x * o.x + (double) o.z * o.z)).orElse(null);
                if (floorOasis != null) {
                    measureOneOasis(new CarvedChunks(probe, access, seed, heights), decorator, access, probe, field, survey, floorOasis, seed, oasisLines, timing,
                            checks, progress);
                    canyonOasisMeasured = true;
                }
                continue;
            }
            CarvedChunks chunks = new CarvedChunks(probe, access, seed, heights);
            Canyon canyon = survey.canyons.stream().min(Comparator.comparingDouble(c -> (double) c.x * c.x + (double) c.z * c.z)).orElse(null);
            if (canyon != null) {
                int half = CANYON_WINDOW / 2;
                Window window = window(chunks, decorator, access, probe, seed, canyon.x - half, canyon.z - half, canyon.x + half - 1, canyon.z + half - 1);
                measureCanyon(window, noise, canyon, probe, seed, canyonLines, checks);
                timing.append(window.timing("canyon", seed));
                progress.accept(String.format(Locale.ROOT, "seed %d: measured the canyon at (%d, %d)", seed, canyon.x, canyon.z));
            }
            for (Oasis oasis : survey.measuredOases()) {
                measureOneOasis(chunks, decorator, access, probe, field, survey, oasis, seed, oasisLines, timing, checks, progress);
                canyonOasisMeasured |= oasis.canyon;
            }
            int[] spires = survey.spireCentre();
            if (spires != null) {
                int half = SPIRE_WINDOW / 2;
                Window window = window(chunks, decorator, access, probe, seed, spires[0] - half, spires[1] - half, spires[0] + half - 1, spires[1] + half - 1);
                measureSpires(window, seed, spireLines, checks);
                timing.append(window.timing("spires", seed));
                progress.accept(String.format(Locale.ROOT, "seed %d: measured the spires around (%d, %d)", seed, spires[0], spires[1]));
            } else {
                spireLines.append(String.format(Locale.ROOT, "  seed %d: no desert spires region of 192 x 192 blocks within %,d blocks%n", seed, SURVEY_RADIUS));
            }
        }
        return report(totals, checks, census, canyonLines, oasisLines, spireLines, timing, decorator, start);
    }

    private static void measureOneOasis(CarvedChunks chunks, Decorator decorator, RegistryAccess access, GeneratorProbe probe, DesertField field, Survey survey,
                                        Oasis oasis, long seed, StringBuilder oasisLines, StringBuilder timing, Checks checks, Consumer<String> progress) {
        int reach = (int) Math.ceil(oasis.reach()) + MARGIN;
        Window window = window(chunks, decorator, access, probe, seed, oasis.x - reach, oasis.z - reach, oasis.x + reach, oasis.z + reach);
        measureOasis(window, field, oasis, probe.seaLevel(), seed, survey.base(oasis), oasisLines, checks);
        timing.append(window.timing(oasis.big ? "big oasis" : oasis.canyon ? "canyon oasis" : "small oasis", seed));
        progress.accept(String.format(Locale.ROOT, "seed %d: measured the %s oasis at (%d, %d)", seed, oasis.big ? "big" : oasis.canyon ? "canyon floor" : "small",
                oasis.x, oasis.z));
    }

    private static String report(Totals totals, Checks checks, StringBuilder census, StringBuilder canyonLines, StringBuilder oasisLines,
                                 StringBuilder spireLines, StringBuilder timing, Decorator decorator, long start) {
        StringBuilder out = new StringBuilder();
        out.append("Desert landforms (phase 5 step 7): desert spires, desert canyons, oases\n");
        out.append(String.format(Locale.ROOT, "Survey: %,d x %,d blocks around (0, 0) per seed, surface biomes every %d blocks; canyon cells of %,d blocks, oasis cells of %d blocks.%n",
                2 * SURVEY_RADIUS, 2 * SURVEY_RADIUS, GRID, DesertField.CANYON_CELL, DesertField.OASIS_CELL));
        out.append(census);
        long cells = Math.max(1, totals.gridCells);
        out.append("  surface shares over all seeds:");
        for (int k = 1; k < KIND_NAMES.length; k++) {
            out.append(String.format(Locale.ROOT, " %s %.3f %%;", KIND_NAMES[k], 100.0 * totals.kindCells[k] / cells));
        }
        out.append('\n');

        out.append("\nCanyons\n");
        out.append(String.format(Locale.ROOT, "  %d cells, %d candidate sites tried; %d canyons sited, %d of them dropped for overlapping an earlier neighbour, %d kept (%d red); "
                        + "the field's own answer differs from the survey's for %d cells%n",
                totals.canyonCells, totals.canyonCandidates, totals.rawCanyons, totals.droppedCanyons, totals.canyons, totals.redCanyons, totals.disagree));
        out.append(String.format(Locale.ROOT, "  large deserts (desert, spires, canyon, oasis and badlands joined, at least %,d blocks square): %d, %d of them hold a canyon; "
                        + "%d canyons inside them, %d elsewhere; %,.0f blocks square of large desert per canyon%n",
                LARGE_DESERT, totals.largeDeserts, totals.largeWithCanyon, totals.canyonsInLarge, totals.canyons - totals.canyonsInLarge,
                totals.largeArea / Math.max(1, totals.canyonsInLarge)));
        StringBuilder histogram = new StringBuilder();
        totals.perDesert.forEach((k, v) -> histogram.append(histogram.isEmpty() ? "" : ", ").append(k >= 4 ? "4+" : String.valueOf(k)).append(": ").append(v));
        out.append(String.format(Locale.ROOT, "  canyons per large desert that holds any: %s; most in one: %d (%,.0f blocks square)%n", histogram, totals.mostInOne,
                totals.mostArea));
        double[] gaps = sorted(totals.canyonGaps);
        out.append(String.format(Locale.ROOT, "  canyon diameters %s; nearest other canyon p10 %.0f, p50 %.0f blocks%n", spread(sorted(totals.canyonDiameters), "%.0f"),
                quantile(gaps, 0.1), quantile(gaps, 0.5)));
        out.append("  candidate sites that did not suit, by reason:\n");
        out.append(String.format(Locale.ROOT, "  cells with desert but no disk of %.0f blocks radius that is at least 75 %% desert, badlands or river: best share %s %%%n",
                300 * 1.1, spread(sorted(totals.roomRadii), "%.0f")));
        totals.reasons.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(20)
                .forEach(e -> out.append(String.format(Locale.ROOT, "    %-28s %6d  %5.1f %%%n", e.getKey(), e.getValue(), 100.0 * e.getValue() / Math.max(1, totals.canyonCandidates))));
        out.append(canyonLines);

        out.append("\nOases\n");
        out.append(String.format(Locale.ROOT, "  %d oases: %d big, %d in canyon floors, %d red; %d centred in desert or spires, %d in badlands; %d overlapping pairs%n",
                totals.oases, totals.bigOases, totals.canyonOases, totals.redOases, totals.desertOases, totals.badlandsOases, totals.overlaps));
        double spacing = Math.sqrt(totals.desertArea / Math.max(1, totals.desertOases));
        double badlandsSpacing = Math.sqrt(totals.badlandsArea / Math.max(1, totals.badlandsOases));
        out.append(String.format(Locale.ROOT, "  one oasis per %.0f x %.0f blocks of desert (desert, spires, canyon, oasis biomes), one per %.0f x %.0f blocks of badlands%n",
                spacing, spacing, badlandsSpacing, badlandsSpacing));
        out.append(String.format(Locale.ROOT, "  across: small %s, big %s; pools: small %s, big %s; clay pools: small %s, big %s; rocks: small %s, big %s%n",
                spread(sorted(totals.smallDiameters), "%.0f"), spread(sorted(totals.bigDiameters), "%.0f"), spread(sorted(totals.smallPools), "%.0f"),
                spread(sorted(totals.bigPools), "%.0f"), spread(sorted(totals.smallClay), "%.0f"), spread(sorted(totals.bigClay), "%.0f"),
                spread(sorted(totals.smallRocks), "%.0f"), spread(sorted(totals.bigRocks), "%.0f")));
        out.append(oasisLines);

        out.append("\nDesert spires\n");
        out.append(spireLines);

        out.append("\nDecoration\n");
        out.append(timing);
        Map<String, Integer> failures = decorator.failures();
        out.append("  features that threw: ").append(failures.isEmpty() ? "none" : failures.toString()).append('\n');

        double bigShare = (double) totals.bigOases / Math.max(1, totals.oases - totals.canyonOases);
        out.append("\nTargets\n");
        out.append(target(totals.largeDeserts > 0 && (double) totals.largeWithCanyon / totals.largeDeserts >= CANYON_SHARE_MIN,
                String.format(Locale.ROOT, "about one canyon per large desert: at least %.0f %% of the large deserts hold one  [%d of %d]", 100 * CANYON_SHARE_MIN,
                        totals.largeWithCanyon, totals.largeDeserts)));
        out.append(target(totals.largeWithCanyon == 0 || (double) totals.canyonsInLarge / totals.largeWithCanyon <= CANYON_PER_DESERT_MAX,
                String.format(Locale.ROOT, "rare: at most %.1f canyons per large desert that has any  [%.2f]", CANYON_PER_DESERT_MAX,
                        (double) totals.canyonsInLarge / Math.max(1, totals.largeWithCanyon))));
        out.append(target(gaps.length == 0 || quantile(gaps, 0.1) >= CANYON_GAP_MIN, String.format(Locale.ROOT, "canyons at least %.0f blocks apart (p10)  [%.0f]",
                CANYON_GAP_MIN, quantile(gaps, 0.1))));
        out.append(target(totals.disagree == 0, "the field finds the same canyons as its candidates  [" + totals.disagree + " cells differ]"));
        out.append(target(spacing >= OASIS_SPACING_MIN && spacing <= OASIS_SPACING_MAX, String.format(Locale.ROOT,
                "about one oasis per 700 blocks of desert: spacing %.0f-%.0f  [%.0f]", OASIS_SPACING_MIN, OASIS_SPACING_MAX, spacing)));
        out.append(target(bigShare >= BIG_SHARE_MIN && bigShare <= BIG_SHARE_MAX, String.format(Locale.ROOT, "about 1 in 8 oases big: %.0f-%.0f %%  [%.1f %%]",
                100 * BIG_SHARE_MIN, 100 * BIG_SHARE_MAX, 100 * bigShare)));
        out.append(target(totals.overlaps == 0, "no oases overlap  [" + totals.overlaps + "]"));
        double smallAcross = quantile(sorted(totals.smallDiameters), 0.5);
        double bigAcross = quantile(sorted(totals.bigDiameters), 0.5);
        out.append(target(smallAcross >= SMALL_ACROSS_MIN && smallAcross <= SMALL_ACROSS_MAX && bigAcross >= BIG_ACROSS_MIN && bigAcross <= BIG_ACROSS_MAX,
                String.format(Locale.ROOT, "oases about 90 blocks across, big ones about 280: %.0f-%.0f and %.0f-%.0f (p50)  [%.0f and %.0f]", SMALL_ACROSS_MIN,
                        SMALL_ACROSS_MAX, BIG_ACROSS_MIN, BIG_ACROSS_MAX, smallAcross, bigAcross)));
        out.append(target(totals.fewPools == 0 && totals.fewRocks == 0, String.format(Locale.ROOT, "every oasis has at least %d pools and %d rocks  [%d with fewer pools, "
                + "%d with fewer rocks]", Oasis.POOLS_MIN, Oasis.ROCKS_MIN, totals.fewPools, totals.fewRocks)));
        checks.lines(out);
        out.append(String.format(Locale.ROOT, "  (%.0f s)%n", (System.nanoTime() - start) / 1.0e9));
        return out.toString();
    }

    private static final class Totals {
        final long[] kindCells = new long[KIND_NAMES.length];
        long gridCells;
        int canyonCells;
        int canyonCandidates;
        int canyons;
        int redCanyons;
        int disagree;
        int rawCanyons;
        int droppedCanyons;
        final List<Double> roomRadii = new ArrayList<>();
        final Map<String, Integer> reasons = new TreeMap<>();
        final List<Double> canyonGaps = new ArrayList<>();
        final List<Double> canyonDiameters = new ArrayList<>();
        int largeDeserts;
        int largeWithCanyon;
        int canyonsInLarge;
        double largeArea;
        final Map<Integer, Integer> perDesert = new TreeMap<>();
        int mostInOne;
        double mostArea;
        int oases;
        int bigOases;
        int canyonOases;
        int redOases;
        int desertOases;
        int badlandsOases;
        int overlaps;
        double desertArea;
        double badlandsArea;
        final List<Double> smallDiameters = new ArrayList<>();
        final List<Double> bigDiameters = new ArrayList<>();
        final List<Double> bigPools = new ArrayList<>();
        final List<Double> smallPools = new ArrayList<>();
        final List<Double> bigClay = new ArrayList<>();
        final List<Double> smallClay = new ArrayList<>();
        final List<Double> bigRocks = new ArrayList<>();
        final List<Double> smallRocks = new ArrayList<>();
        int fewPools;
        int fewRocks;
    }

    private static final class Survey {
        final int n;
        final byte[] kinds;
        final List<Canyon> canyons;
        final List<Oasis> oases;
        final Map<Oasis, ResourceKey<Biome>> bases;
        final String census;

        Survey(int n, byte[] kinds, List<Canyon> canyons, List<Oasis> oases, Map<Oasis, ResourceKey<Biome>> bases, String census) {
            this.n = n;
            this.kinds = kinds;
            this.canyons = canyons;
            this.oases = oases;
            this.bases = bases;
            this.census = census;
        }

        String line(long seed) {
            return String.format(Locale.ROOT, "  seed %d: %s", seed, census);
        }

        ResourceKey<Biome> base(Oasis oasis) {
            return bases.get(oasis);
        }

        List<Oasis> measuredOases() {
            List<Oasis> chosen = new ArrayList<>();
            Comparator<Oasis> near = Comparator.comparingDouble(o -> (double) o.x * o.x + (double) o.z * o.z);
            oases.stream().filter(o -> o.big).min(near).ifPresent(chosen::add);
            oases.stream().filter(o -> !o.big && !o.canyon).min(near).ifPresent(chosen::add);
            oases.stream().filter(o -> o.canyon).min(near).ifPresent(chosen::add);
            return chosen;
        }

        int[] spireCentre() {
            int best = -1;
            long bestDistance = Long.MAX_VALUE;
            for (int row = 1; row < n - 1; row++) {
                for (int column = 1; column < n - 1; column++) {
                    if (kinds[row * n + column] != SPIRES) {
                        continue;
                    }
                    boolean all = true;
                    for (int dz = -1; dz <= 1 && all; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            if (kinds[(row + dz) * n + column + dx] != SPIRES) {
                                all = false;
                                break;
                            }
                        }
                    }
                    long x = blockAt(column);
                    long z = blockAt(row);
                    if (all && x * x + z * z < bestDistance) {
                        bestDistance = x * x + z * z;
                        best = row * n + column;
                    }
                }
            }
            return best < 0 ? null : new int[]{blockAt(best % n), blockAt(best / n)};
        }
    }

    private static int blockAt(int index) {
        return -SURVEY_RADIUS + index * GRID + GRID / 2;
    }

    private static Survey survey(GeneratorProbe probe, DesertField field, Totals totals) {
        MultiNoiseBiomeSource source = (MultiNoiseBiomeSource) probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        int n = 2 * SURVEY_RADIUS / GRID;
        int tiles = n / TILE;
        byte[] kinds = new byte[n * n];
        Parallel.forEachRow(tiles * tiles, t -> {
            int tx = t % tiles;
            int tz = t / tiles;
            for (int j = 0; j < TILE; j++) {
                for (int i = 0; i < TILE; i++) {
                    int column = tx * TILE + i;
                    int row = tz * TILE + j;
                    kinds[row * n + column] = kind(source.getNoiseBiome(target(sampler, blockAt(column), blockAt(row), false)));
                }
            }
        }, Parallel.Progress.NONE);
        long[] kindCells = new long[KIND_NAMES.length];
        for (byte kind : kinds) {
            kindCells[kind]++;
        }
        for (int k = 0; k < kindCells.length; k++) {
            totals.kindCells[k] += kindCells[k];
        }
        totals.gridCells += kinds.length;
        double cellArea = (double) GRID * GRID;
        totals.desertArea += (kindCells[DESERT] + kindCells[SPIRES] + kindCells[CANYON] + kindCells[OASIS]) * cellArea;
        totals.badlandsArea += kindCells[BADLANDS] * cellArea;

        int[] component = new int[n * n];
        Arrays.fill(component, -1);
        List<Long> sizes = new ArrayList<>();
        IntArrayFIFOQueue queue = new IntArrayFIFOQueue();
        for (int i = 0; i < kinds.length; i++) {
            if (kinds[i] == OTHER || component[i] >= 0) {
                continue;
            }
            int id = sizes.size();
            long count = 0;
            component[i] = id;
            queue.enqueue(i);
            while (!queue.isEmpty()) {
                int cell = queue.dequeueInt();
                count++;
                int cx = cell % n;
                int cz = cell / n;
                int[] next = {cx > 0 ? cell - 1 : -1, cx < n - 1 ? cell + 1 : -1, cz > 0 ? cell - n : -1, cz < n - 1 ? cell + n : -1};
                for (int other : next) {
                    if (other >= 0 && kinds[other] != OTHER && component[other] < 0) {
                        component[other] = id;
                        queue.enqueue(other);
                    }
                }
            }
            sizes.add(count);
        }

        int c0 = Math.floorDiv(-SURVEY_RADIUS, DesertField.CANYON_CELL);
        int c1 = Math.floorDiv(SURVEY_RADIUS - 1, DesertField.CANYON_CELL);
        int cn = c1 - c0 + 1;
        DesertField.CanyonCandidate[][] surveys = new DesertField.CanyonCandidate[cn * cn][];
        Parallel.forEachRow(cn * cn, i -> {
            List<DesertField.CanyonCandidate> tried = field.surveyCanyon(c0 + i % cn, c0 + i / cn);
            surveys[i] = tried == null ? new DesertField.CanyonCandidate[0] : tried.toArray(DesertField.CanyonCandidate[]::new);
        }, Parallel.Progress.NONE);
        List<Canyon> canyons = new ArrayList<>();
        for (int i = 0; i < surveys.length; i++) {
            Canyon found = null;
            for (DesertField.CanyonCandidate candidate : surveys[i]) {
                totals.canyonCandidates++;
                if (candidate.rejection() == null) {
                    found = candidate.canyon();
                } else {
                    totals.reasons.merge(candidate.rejection(), 1, Integer::sum);
                    if (candidate.rejection().equals("cell has no desert disk")) {
                        totals.roomRadii.add((double) candidate.radius());
                    }
                }
            }
            int cellX = c0 + i % cn;
            int cellZ = c0 + i / cn;
            Canyon raw = field.rawCanyonInCell(cellX, cellZ);
            if (raw == null ? found != null : found == null || raw.x != found.x || raw.z != found.z) {
                totals.disagree++;
            }
            Canyon kept = field.canyonInCell(cellX, cellZ);
            if (found != null) {
                totals.rawCanyons++;
                if (kept == null) {
                    totals.droppedCanyons++;
                }
            }
            if (kept != null) {
                canyons.add(kept);
            }
        }
        totals.canyonCells += surveys.length;
        totals.canyons += canyons.size();
        long[] canyonsIn = new long[sizes.size()];
        for (Canyon canyon : canyons) {
            if (canyon.red) {
                totals.redCanyons++;
            }
            totals.canyonDiameters.add(2.0 * canyon.radius);
            double best = Double.MAX_VALUE;
            for (Canyon other : canyons) {
                if (other != canyon) {
                    best = Math.min(best, Math.hypot(other.x - canyon.x, other.z - canyon.z));
                }
            }
            if (best < Double.MAX_VALUE) {
                totals.canyonGaps.add(best);
            }
            int column = Math.floorDiv(canyon.x + SURVEY_RADIUS, GRID);
            int row = Math.floorDiv(canyon.z + SURVEY_RADIUS, GRID);
            if (column >= 0 && column < n && row >= 0 && row < n && component[row * n + column] >= 0) {
                canyonsIn[component[row * n + column]]++;
            }
        }
        int large = 0;
        int largeWithCanyon = 0;
        for (int id = 0; id < sizes.size(); id++) {
            if (sizes.get(id) * cellArea >= LARGE_DESERT) {
                large++;
                totals.largeArea += sizes.get(id) * cellArea;
                totals.canyonsInLarge += (int) canyonsIn[id];
                if (canyonsIn[id] > 0) {
                    largeWithCanyon++;
                    totals.perDesert.merge((int) Math.min(canyonsIn[id], 4), 1, Integer::sum);
                    if (canyonsIn[id] > totals.mostInOne) {
                        totals.mostInOne = (int) canyonsIn[id];
                        totals.mostArea = sizes.get(id) * cellArea;
                    }
                }
            }
        }
        totals.largeDeserts += large;
        totals.largeWithCanyon += largeWithCanyon;

        int o0 = Math.floorDiv(-SURVEY_RADIUS, DesertField.OASIS_CELL);
        int o1 = Math.floorDiv(SURVEY_RADIUS - 1, DesertField.OASIS_CELL);
        int on = o1 - o0 + 1;
        int otiles = (on + OASIS_TILE - 1) / OASIS_TILE;
        Oasis[] found = new Oasis[on * on];
        Parallel.forEachRow(otiles * otiles, t -> {
            int tx = t % otiles;
            int tz = t / otiles;
            for (int j = 0; j < OASIS_TILE; j++) {
                for (int i = 0; i < OASIS_TILE; i++) {
                    int cx = tx * OASIS_TILE + i;
                    int cz = tz * OASIS_TILE + j;
                    if (cx < on && cz < on) {
                        found[cz * on + cx] = field.oasisInCell(o0 + cx, o0 + cz);
                    }
                }
            }
        }, Parallel.Progress.NONE);
        List<Oasis> oases = new ArrayList<>();
        for (Oasis oasis : found) {
            if (oasis != null) {
                oases.add(oasis);
            }
        }
        Map<Oasis, ResourceKey<Biome>> bases = new ConcurrentHashMap<>();
        oases.parallelStream().forEach(oasis -> bases.put(oasis,
                source.getNoiseBiome(target(sampler, oasis.x, oasis.z, true)).unwrapKey().orElse(Biomes.THE_VOID)));
        int big = 0;
        for (Oasis oasis : oases) {
            totals.oases++;
            if (oasis.big) {
                big++;
                totals.bigOases++;
                totals.bigDiameters.add(oasis.across());
            } else {
                totals.smallDiameters.add(oasis.across());
            }
            int clay = oasis.ponds(true);
            int ponds = clay + oasis.ponds(false);
            (oasis.big ? totals.bigPools : totals.smallPools).add((double) ponds);
            (oasis.big ? totals.bigClay : totals.smallClay).add((double) clay);
            (oasis.big ? totals.bigRocks : totals.smallRocks).add((double) oasis.rocks.length);
            totals.fewPools += ponds < Oasis.POOLS_MIN ? 1 : 0;
            totals.fewRocks += oasis.rocks.length < Oasis.ROCKS_MIN ? 1 : 0;
            if (oasis.canyon) {
                totals.canyonOases++;
            }
            if (oasis.red) {
                totals.redOases++;
            }
            ResourceKey<Biome> base = bases.get(oasis);
            if (oasis.canyon || base.equals(Biomes.DESERT) || base.equals(TerrainsBiomes.DESERT_SPIRES)) {
                totals.desertOases++;
            } else if (base.equals(Biomes.BADLANDS) || base.equals(Biomes.WOODED_BADLANDS) || base.equals(Biomes.ERODED_BADLANDS)) {
                totals.badlandsOases++;
            }
        }
        oases.sort(Comparator.comparingInt(o -> o.x));
        for (int i = 0; i < oases.size(); i++) {
            Oasis a = oases.get(i);
            for (int j = i + 1; j < oases.size(); j++) {
                Oasis b = oases.get(j);
                if (b.x - a.x > 2 * 250) {
                    break;
                }
                if (Math.hypot(a.x - b.x, a.z - b.z) < 0.95 * (a.radius + b.radius)) {
                    totals.overlaps++;
                }
            }
        }
        String census = String.format(Locale.ROOT, "desert %.2f %%, spires %.2f %%, canyon %.3f %%, oasis %.3f %%, badlands %.2f %%; %d canyons, %d large deserts (%d with a canyon); "
                        + "%d oases (%d big)%n",
                100.0 * kindCells[DESERT] / kinds.length, 100.0 * kindCells[SPIRES] / kinds.length, 100.0 * kindCells[CANYON] / kinds.length,
                100.0 * kindCells[OASIS] / kinds.length, 100.0 * kindCells[BADLANDS] / kinds.length, canyons.size(), large, largeWithCanyon, oases.size(), big);
        return new Survey(n, kinds, canyons, oases, bases, census);
    }

    private static Climate.TargetPoint target(Climate.Sampler sampler, int x, int z, boolean unmarked) {
        DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, CaveTable.SURFACE_SAMPLE_Y, z);
        double weirdness = sampler.weirdness().compute(point);
        return Climate.target((float) sampler.temperature().compute(point), (float) sampler.humidity().compute(point),
                (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F,
                (float) (unmarked ? TerrainLandforms.unmarked(weirdness) : weirdness));
    }

    private static byte kind(Holder<Biome> biome) {
        if (biome.is(Biomes.DESERT)) {
            return DESERT;
        }
        if (biome.is(TerrainsBiomes.DESERT_SPIRES)) {
            return SPIRES;
        }
        if (biome.is(TerrainsBiomes.DESERT_CANYON)) {
            return CANYON;
        }
        if (biome.is(TerrainsBiomes.OASIS)) {
            return OASIS;
        }
        if (biome.is(Biomes.BADLANDS) || biome.is(Biomes.WOODED_BADLANDS) || biome.is(Biomes.ERODED_BADLANDS)) {
            return BADLANDS;
        }
        return OTHER;
    }

    private static final class Window {
        final int minX;
        final int minZ;
        final int width;
        final int depth;
        final Map<Long, ProtoChunk> region;
        final int[] before;
        final long decorateNanos;
        final int decorated;
        final long farWrites;

        Window(int minX, int minZ, int width, int depth, Map<Long, ProtoChunk> region, int[] before, long decorateNanos, int decorated, long farWrites) {
            this.minX = minX;
            this.minZ = minZ;
            this.width = width;
            this.depth = depth;
            this.region = region;
            this.before = before;
            this.decorateNanos = decorateNanos;
            this.decorated = decorated;
            this.farWrites = farWrites;
        }

        ProtoChunk chunk(int x, int z) {
            return region.get(ChunkPos.asLong(x >> 4, z >> 4));
        }

        BlockState state(int x, int y, int z) {
            ProtoChunk chunk = chunk(x, z);
            if (chunk == null) {
                return AIR;
            }
            int index = chunk.getSectionIndex(y);
            if (index < 0 || index >= chunk.getSectionsCount()) {
                return AIR;
            }
            return chunk.getSection(index).getBlockState(x & 15, y & 15, z & 15);
        }

        boolean inner(int x, int z) {
            return x >= minX + MARGIN && x < minX + width - MARGIN && z >= minZ + MARGIN && z < minZ + depth - MARGIN;
        }

        Holder<Biome> biome(int x, int y, int z) {
            return chunk(x, z).getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
        }

        int beforeAt(int x, int z) {
            return before[(z - minZ) * width + (x - minX)];
        }

        String timing(String what, long seed) {
            return String.format(Locale.ROOT, "  seed %d, %s: %d chunks decorated, %.1f ms per chunk on one thread; writes beyond the 3 x 3 chunks: %d%n", seed, what,
                    decorated, decorateNanos / 1.0e6 / Math.max(1, decorated), farWrites);
        }
    }

    private static Window window(CarvedChunks chunks, Decorator decorator, RegistryAccess access, GeneratorProbe probe, long seed, int minX, int minZ,
                                 int maxX, int maxZ) {
        int fromX = Math.floorDiv(minX, 16);
        int toX = Math.floorDiv(maxX, 16);
        int fromZ = Math.floorDiv(minZ, 16);
        int toZ = Math.floorDiv(maxZ, 16);
        int outerX = toX - fromX + 3;
        int outerZ = toZ - fromZ + 3;
        int width = (toX - fromX + 1) * 16;
        int depth = (toZ - fromZ + 1) * 16;
        Map<Long, ProtoChunk> region = new ConcurrentHashMap<>();
        int[] before = new int[width * depth];
        Parallel.forEachRow(outerX * outerZ, i -> {
            int chunkX = fromX - 1 + i % outerX;
            int chunkZ = fromZ - 1 + i / outerX;
            CarvedChunks.Chunk chunk = chunks.prepare(chunkX, chunkZ);
            ProtoChunk target = chunk.chunk();
            if (chunkX >= fromX && chunkX <= toX && chunkZ >= fromZ && chunkZ <= toZ) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        before[((chunkZ - fromZ) * 16 + z) * width + (chunkX - fromX) * 16 + x] = target.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                    }
                }
            }
            chunks.carve(chunk, chunks.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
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
        long nanos = System.nanoTime() - begin;
        return new Window(fromX * 16, fromZ * 16, width, depth, region, before, nanos, (toX - fromX + 1) * (toZ - fromZ + 1), level.farWrites());
    }

    private record Column(int ground, int fluidTop, BlockState top) {
        boolean wet() {
            return fluidTop != GeneratorProbe.NONE;
        }
    }

    private static Column column(Window window, int x, int z) {
        ProtoChunk chunk = window.chunk(x, z);
        LevelChunkSection[] sections = chunk.getSections();
        int minY = chunk.getMinBuildHeight();
        int fluidTop = GeneratorProbe.NONE;
        for (int s = sections.length - 1; s >= 0; s--) {
            LevelChunkSection section = sections[s];
            if (section.hasOnlyAir()) {
                continue;
            }
            for (int dy = 15; dy >= 0; dy--) {
                BlockState state = section.getBlockState(x & 15, dy, z & 15);
                if (state.isAir()) {
                    continue;
                }
                boolean plant = plant(state);
                if (state.liquid() || plant && !state.getFluidState().isEmpty()) {
                    if (fluidTop == GeneratorProbe.NONE) {
                        fluidTop = minY + s * 16 + dy;
                    }
                    continue;
                }
                if (plant) {
                    continue;
                }
                return new Column(minY + s * 16 + dy, fluidTop, state);
            }
        }
        return new Column(GeneratorProbe.NONE, fluidTop, AIR);
    }

    private static boolean plant(BlockState state) {
        return state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(Blocks.CACTUS) || state.is(Blocks.SUGAR_CANE) || state.is(Blocks.LILY_PAD)
                || state.is(Blocks.COCOA) || state.is(Blocks.BIG_DRIPLEAF) || state.is(Blocks.BIG_DRIPLEAF_STEM) || state.is(Blocks.SMALL_DRIPLEAF)
                || state.is(Blocks.AZALEA) || state.is(Blocks.FLOWERING_AZALEA) || state.is(Blocks.MOSS_CARPET) || state.is(Blocks.MELON)
                || state.is(BlockTags.FLOWERS) || state.canBeReplaced();
    }

    private static boolean stones(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.ANDESITE) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.MOSSY_COBBLESTONE);
    }

    private static boolean band(BlockState state) {
        return state.is(Blocks.SANDSTONE) || state.is(Blocks.SMOOTH_SANDSTONE) || state.is(Blocks.CUT_SANDSTONE) || state.is(Blocks.RED_SANDSTONE)
                || state.is(Blocks.SMOOTH_RED_SANDSTONE) || state.is(Blocks.CUT_RED_SANDSTONE) || state.is(BlockTags.TERRACOTTA);
    }

    private static String insidePlaces(Map<String, int[]> places) {
        if (places.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder("; inside bands by chunk and block (count, highest, lowest, ground):");
        places.entrySet().stream().limit(16).forEach(place -> out.append(String.format(Locale.ROOT, " [%s: %d, y %d-%d, %d]", place.getKey(), place.getValue()[0],
                place.getValue()[1], place.getValue()[2], place.getValue()[3])));
        return out.toString();
    }

    private static boolean bandOnly(BlockState state) {
        return state.is(BlockTags.TERRACOTTA) || state.is(Blocks.SMOOTH_SANDSTONE) || state.is(Blocks.SMOOTH_RED_SANDSTONE);
    }

    private static boolean sand(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.RED_SAND);
    }

    private static boolean stone(BlockState state) {
        return state.is(BlockTags.STONE_ORE_REPLACEABLES) || state.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES);
    }

    private static int[] chamfer(boolean[] inside, int width, int depth) {
        int far = 1 << 28;
        int[] d = new int[width * depth];
        for (int i = 0; i < d.length; i++) {
            d[i] = inside[i] ? far : 0;
        }
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                int i = z * width + x;
                if (d[i] == 0) {
                    continue;
                }
                int best = d[i];
                if (x > 0) {
                    best = Math.min(best, d[i - 1] + 3);
                }
                if (z > 0) {
                    best = Math.min(best, d[i - width] + 3);
                    if (x > 0) {
                        best = Math.min(best, d[i - width - 1] + 4);
                    }
                    if (x < width - 1) {
                        best = Math.min(best, d[i - width + 1] + 4);
                    }
                }
                d[i] = best;
            }
        }
        for (int z = depth - 1; z >= 0; z--) {
            for (int x = width - 1; x >= 0; x--) {
                int i = z * width + x;
                if (d[i] == 0) {
                    continue;
                }
                int best = d[i];
                if (x < width - 1) {
                    best = Math.min(best, d[i + 1] + 3);
                }
                if (z < depth - 1) {
                    best = Math.min(best, d[i + width] + 3);
                    if (x < width - 1) {
                        best = Math.min(best, d[i + width + 1] + 4);
                    }
                    if (x > 0) {
                        best = Math.min(best, d[i + width - 1] + 4);
                    }
                }
                d[i] = best;
            }
        }
        return d;
    }

    private static boolean badlandsNear(byte[] biome, int i, int width, int depth) {
        int x = i % width;
        int z = i / width;
        for (int dz = -BADLANDS_NEAR; dz <= BADLANDS_NEAR; dz += 4) {
            for (int dx = -BADLANDS_NEAR; dx <= BADLANDS_NEAR; dx += 4) {
                int nx = x + dx;
                int nz = z + dz;
                if (nx >= 0 && nx < width && nz >= 0 && nz < depth && biome[nz * width + nx] == 4) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void measureCanyon(Window w, NormalNoise noise, Canyon canyon, GeneratorProbe probe, long seed, StringBuilder out, Checks checks) {
        int width = w.width;
        int depth = w.depth;
        int count = width * depth;
        int[] ground = new int[count];
        boolean[] wet = new boolean[count];
        BlockState[] tops = new BlockState[count];
        Canyon.Sample[] samples = new Canyon.Sample[count];
        byte[] biome = new byte[count];
        Parallel.forEachRow(depth, row -> {
            for (int column = 0; column < width; column++) {
                int i = row * width + column;
                int x = w.minX + column;
                int z = w.minZ + row;
                Column c = column(w, x, z);
                ground[i] = c.ground();
                wet[i] = c.wet();
                tops[i] = c.top();
                samples[i] = canyon.sample(noise, x, z);
                Holder<Biome> holder = w.biome(x, c.ground() + 1, z);
                biome[i] = holder.is(TerrainsBiomes.DESERT_CANYON) ? (byte) 1 : holder.is(TerrainsBiomes.OASIS) ? (byte) 3 : holder.is(Biomes.BADLANDS) || holder.is(Biomes.WOODED_BADLANDS) || holder.is(Biomes.ERODED_BADLANDS) ? (byte) 4
                        : holder.is(Biomes.DESERT) || holder.is(TerrainsBiomes.DESERT_SPIRES) ? (byte) 2 : (byte) 0;
            }
        }, Parallel.Progress.NONE);

        IntArrayList topValues = new IntArrayList();
        for (int i = 0; i < count; i++) {
            Canyon.Sample sample = samples[i];
            if (w.inner(w.minX + i % width, w.minZ + i / width) && sample.mesa() >= 0.999 && sample.cut() <= 0 && sample.inside() >= DEEP_INSIDE && !wet[i]) {
                topValues.add(ground[i]);
            }
        }
        int mesaTop = median(topValues);
        boolean[] cut = new boolean[count];
        boolean[] notCut = new boolean[count];
        for (int i = 0; i < count; i++) {
            cut[i] = samples[i].inside() >= 0 && ground[i] <= mesaTop - RIM_DROP;
            notCut[i] = !cut[i];
        }
        int[] toRim = chamfer(cut, width, depth);
        int[] toCut = chamfer(notCut, width, depth);
        boolean[] dryFloor = new boolean[count];
        boolean[] interior = new boolean[count];
        for (int i = 0; i < count; i++) {
            Canyon.Sample sample = samples[i];
            dryFloor[i] = canyon.floor(sample) && !wet[i] && ground[i] != GeneratorProbe.NONE;
            interior[i] = sample.mesa() >= 0.999 && sample.cut() <= 0 && sample.inside() >= DEEP_INSIDE && toCut[i] >= 3 * INTERIOR && !wet[i];
        }

        IntArrayList floorValues = new IntArrayList();
        int floorColumns = 0;
        int floorBiome = 0;
        int puddles = 0;
        int cactus = 0;
        int bushes = 0;
        int redFloor = 0;
        int sandFloor = 0;
        int wallColumns = 0;
        int wallBiome = 0;
        int topColumns = 0;
        int topBiome = 0;
        int topSandy = 0;
        int topFlat = 0;
        int floorChecked = 0;
        int floorFlat = 0;
        long exposed = 0;
        long exposedBand = 0;
        long exposedSand = 0;
        long exposedStone = 0;
        long interiorBand = 0;
        Map<String, int[]> interiorPlaces = new TreeMap<>();
        Map<String, Integer> exposedOther = new TreeMap<>();
        long interiorDeep = 0;
        long interiorStone = 0;
        IntArrayList widths = new IntArrayList();
        for (int i = 0; i < count; i++) {
            int x = w.minX + i % width;
            int z = w.minZ + i / width;
            if (!w.inner(x, z)) {
                continue;
            }
            Canyon.Sample sample = samples[i];
            if (canyon.floor(sample)) {
                floorColumns++;
                floorBiome += biome[i] == 1 || biome[i] == 3 ? 1 : 0;
                if (wet[i]) {
                    puddles++;
                } else {
                    floorValues.add(ground[i]);
                    int level = level(ground, dryFloor, i, width, 2);
                    if (level >= 0) {
                        floorChecked++;
                        floorFlat += level <= 1 ? 1 : 0;
                    }
                }
                BlockState above = w.state(x, ground[i] + 1, z);
                if (above.is(Blocks.CACTUS)) {
                    cactus++;
                } else if (above.is(Blocks.DEAD_BUSH)) {
                    bushes++;
                }
                if (tops[i].is(Blocks.RED_SAND)) {
                    redFloor++;
                } else if (tops[i].is(Blocks.SAND)) {
                    sandFloor++;
                }
            } else if (sample.mesa() >= 0.999 && sample.cut() > 0.1 && sample.cut() < 0.9) {
                wallColumns++;
                wallBiome += biome[i] == 1 || biome[i] == 3 ? 1 : 0;
            } else if (interior[i]) {
                topColumns++;
                topBiome += biome[i] != 1 ? 1 : 0;
                topSandy += biome[i] == 2 || biome[i] == 4 ? 1 : 0;
                boolean ownBands = !canyon.red && badlandsNear(biome, i, width, depth);
                int level = level(ground, interior, i, width, 3);
                if (level >= 0 && level <= 1) {
                    topFlat++;
                }
                int from = w.before[i];
                for (int y = from - ROCK_ROOTS; ground[i] <= from && y >= from - INTERIOR_SCAN; y--) {
                    BlockState state = w.state(x, y, z);
                    if (canyon.red ? state.is(Blocks.SMOOTH_RED_SANDSTONE) : !ownBands && bandOnly(state)) {
                        interiorBand++;
                        int[] place = interiorPlaces.computeIfAbsent((x >> 4) + " " + (z >> 4) + " " + name(state), key -> new int[]{0, from - INTERIOR_SCAN, from, 0});
                        place[0]++;
                        place[1] = Math.max(place[1], y);
                        place[2] = Math.min(place[2], y);
                        place[3] = ground[i];
                    }
                    if (y <= from - 32) {
                        interiorDeep++;
                        if (stone(state)) {
                            interiorStone++;
                        }
                    }
                }
            }
            if (sample.inside() >= -8 && sample.mesa() > 0.05) {
                int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] side : sides) {
                    int nx = x + side[0];
                    int nz = z + side[1];
                    int j = (nz - w.minZ) * width + nx - w.minX;
                    if (nx < w.minX || nz < w.minZ || nx >= w.minX + width || nz >= w.minZ + depth || ground[i] == GeneratorProbe.NONE
                            || ground[j] == GeneratorProbe.NONE || ground[j] >= ground[i] - 1) {
                        continue;
                    }
                    for (int y = Math.max(ground[j] + 1, canyon.groundY() - 4); y <= ground[i]; y++) {
                        BlockState state = w.state(x, y, z);
                        if (state.isAir() || !state.getFluidState().isEmpty()) {
                            continue;
                        }
                        exposed++;
                        if (band(state)) {
                            exposedBand++;
                        } else if (sand(state)) {
                            exposedSand++;
                        } else {
                            if (stone(state)) {
                                exposedStone++;
                            }
                            exposedOther.merge(name(state), 1, Integer::sum);
                        }
                    }
                }
            }
            if (cut[i] && sample.inside() >= DEEP_INSIDE && x >= w.minX + MEDIAL_BORDER && x < w.minX + width - MEDIAL_BORDER && z >= w.minZ + MEDIAL_BORDER
                    && z < w.minZ + depth - MEDIAL_BORDER && toRim[i] >= 15) {
                boolean ridge = true;
                for (int dz = -1; dz <= 1 && ridge; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (toRim[i + dz * width + dx] > toRim[i]) {
                            ridge = false;
                            break;
                        }
                    }
                }
                if (ridge) {
                    widths.add((int) Math.round(2 * toRim[i] / 3.0 - 1));
                }
            }
        }
        int floor = median(floorValues);
        int nearMedian = 0;
        for (int k = 0; k < floorValues.size(); k++) {
            nearMedian += Math.abs(floorValues.getInt(k) - floor) <= 1 ? 1 : 0;
        }
        StringBuilder others = new StringBuilder();
        exposedOther.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(6)
                .forEach(e -> others.append(others.isEmpty() ? "" : ", ").append(e.getKey()).append(' ').append(e.getValue()));
        int[] floorSorted = floorValues.toIntArray();
        Arrays.sort(floorSorted);
        int[] topSorted = topValues.toIntArray();
        Arrays.sort(topSorted);
        IntArrayList outside = new IntArrayList();
        double reach = canyon.maxX() - canyon.x + 16;
        for (int k = 0; k < OUTSIDE_POINTS; k++) {
            double angle = k * Math.PI * 2 / OUTSIDE_POINTS;
            GeneratorProbe.Surface surface = probe.surface((int) Math.round(canyon.x + Math.cos(angle) * reach), (int) Math.round(canyon.z + Math.sin(angle) * reach));
            if (!surface.wet() && surface.ground() != GeneratorProbe.NONE) {
                outside.add(surface.ground());
            }
        }
        int land = median(outside);
        int height = mesaTop - land;
        int cutDepth = mesaTop - floor;
        int[] sortedWidths = widths.toIntArray();
        Arrays.sort(sortedWidths);
        int w10 = sortedWidths.length == 0 ? 0 : sortedWidths[(int) (0.1 * sortedWidths.length)];
        int w50 = sortedWidths.length == 0 ? 0 : sortedWidths[sortedWidths.length / 2];
        int w90 = sortedWidths.length == 0 ? 0 : sortedWidths[Math.min(sortedWidths.length - 1, (int) (0.9 * sortedWidths.length))];
        double flatShare = (double) floorFlat / Math.max(1, floorChecked);
        double topShare = (double) topFlat / Math.max(1, topColumns);
        double bandShare = (double) exposedBand / Math.max(1, exposed - exposedSand);
        double floorShare = (double) floorBiome / Math.max(1, floorColumns);
        double wallShare = (double) wallBiome / Math.max(1, wallColumns);
        double topBiomeShare = (double) topBiome / Math.max(1, topColumns);
        double topSandyShare = (double) topSandy / Math.max(1, topColumns);

        out.append(String.format(Locale.ROOT, "  seed %d, canyon at (%d, %d): radius %.0f, %s, planned mesa %d above the land (land y %d, floor %d above it)%n",
                seed, canyon.x, canyon.z, canyon.radius, canyon.red ? "red (badlands)" : "yellow (desert)", canyon.height, canyon.groundY(), canyon.floorLift));
        out.append(String.format(Locale.ROOT, "    as generated in %d x %d blocks around the centre: land around y %d, mesa top y %d (p10-p90 %d-%d), floor y %d (p10-p90 %d-%d), "
                        + "so %d above the land and %d deep; locally flat (within 1 block of the columns 2-3 blocks away): floor %.0f %% of %d, mesa top %.0f %% of %d%n",
                width, depth, land, mesaTop, quantile(topSorted, 0.1), quantile(topSorted, 0.9), floor, quantile(floorSorted, 0.1), quantile(floorSorted, 0.9),
                height, cutDepth, 100 * flatShare, floorChecked, 100 * topShare, topColumns));
        out.append(String.format(Locale.ROOT, "    widths at the rim (%d ridge columns): p10 %d, p50 %d, p90 %d; floor: %d columns, %d puddle columns, %d cacti, %d dead bushes, "
                        + "top sand %d red %d%n",
                sortedWidths.length, w10, w50, w90, floorColumns, puddles, cactus, bushes, sandFloor, redFloor));
        out.append(String.format(Locale.ROOT, "    exposed wall blocks %d: bands %.1f %%, sand %.1f %%, stone %.1f %%; mesa inside (16+ from the walls): %d band blocks in the top %d, "
                        + "stone %.0f %% at 32-%d deep%n",
                exposed, 100.0 * exposedBand / Math.max(1, exposed), 100.0 * exposedSand / Math.max(1, exposed), 100.0 * exposedStone / Math.max(1, exposed),
                interiorBand, INTERIOR_SCAN, 100.0 * interiorStone / Math.max(1, interiorDeep), INTERIOR_SCAN));
        out.append(String.format(Locale.ROOT, "    floor within 1 block of its median: %.0f %%; other exposed wall blocks: %s%s%n", 100.0 * nearMedian / Math.max(1, floorValues.size()),
                others.isEmpty() ? "none" : others, insidePlaces(interiorPlaces)));
        out.append(String.format(Locale.ROOT, "    canyon biome (or an oasis in it) on %.1f %% of the floor, %.1f %% of the walls (%d columns); the mesa top keeps its own biome on %.1f %%, "
                        + "desert or badlands on %.1f %%%n",
                100 * floorShare, 100 * wallShare, wallColumns, 100 * topBiomeShare, 100 * topSandyShare));
        checks.get(String.format(Locale.ROOT, "mesa top is desert or badlands on %.0f %%", 100 * BIOME_SHARE_MIN)).add(topSandyShare >= BIOME_SHARE_MIN,
                String.format(Locale.ROOT, "%.0f %%", 100 * topSandyShare));

        checks.get("canyon mesa 40-60 above the land around it (" + HEIGHT_MIN + "-" + HEIGHT_MAX + ")").add(height >= HEIGHT_MIN && height <= HEIGHT_MAX, String.valueOf(height));
        checks.get("canyon " + DEPTH_MIN + "-" + DEPTH_MAX + " deep").add(cutDepth >= DEPTH_MIN && cutDepth <= DEPTH_MAX, String.valueOf(cutDepth));
        checks.get(String.format(Locale.ROOT, "canyon widths at the rim %.0f-%.0f (p10, p90)", WIDTH_MIN, WIDTH_MAX)).add(sortedWidths.length > 0 && w10 >= WIDTH_MIN && w90 <= WIDTH_MAX,
                w10 + "-" + w90);
        checks.get(String.format(Locale.ROOT, "flat canyon floor: %.0f %% locally within 1 block", 100 * FLAT_FLOOR_MIN)).add(flatShare >= FLAT_FLOOR_MIN,
                String.format(Locale.ROOT, "%.0f %%", 100 * flatShare));
        checks.get(String.format(Locale.ROOT, "flat mesa top: %.0f %% locally within 1 block", 100 * FLAT_TOP_MIN)).add(topShare >= FLAT_TOP_MIN,
                String.format(Locale.ROOT, "%.0f %%", 100 * topShare));
        checks.get(String.format(Locale.ROOT, "banded cliffs: %.0f %% of the exposed wall blocks (sand aside)", 100 * BAND_SHARE_MIN)).add(bandShare >= BAND_SHARE_MIN,
                String.format(Locale.ROOT, "%.0f %%", 100 * bandShare));
        checks.get("bands only near the walls: none of the painted bands 16+ blocks inside the mesa").add(interiorBand == 0, String.valueOf(interiorBand));
        checks.get(String.format(Locale.ROOT, "canyon biome on %.0f %% of the floor and %.0f %% of the walls, not on the mesa top (%.0f %% keep theirs)",
                100 * BIOME_SHARE_MIN, 100 * WALL_BIOME_SHARE_MIN, 100 * BIOME_SHARE_MIN)).add(floorShare >= BIOME_SHARE_MIN && wallShare >= WALL_BIOME_SHARE_MIN
                && topBiomeShare >= BIOME_SHARE_MIN, String.format(Locale.ROOT, "%.0f/%.0f/%.0f %%", 100 * floorShare, 100 * wallShare, 100 * topBiomeShare));
    }

    private static void measureOasis(Window w, DesertField field, Oasis oasis, int sea, long seed, ResourceKey<Biome> base, StringBuilder out, Checks checks) {
        IntArrayList heightsInside = new IntArrayList();
        int stones = 0;
        int bushes = 0;
        int flowers = 0;
        int inner = 0;
        int innerOasis = 0;
        int outer = 0;
        int outerOasis = 0;
        int greenOutside = 0;
        int greenElsewhere = 0;
        String greenExample = null;
        List<String> leakExamples = new ArrayList<>();
        List<String> levelExamples = new ArrayList<>();
        int grass = 0;
        int moss = 0;
        int clay = 0;
        int sandTop = 0;
        int redTop = 0;
        int palms = 0;
        int cane = 0;
        int lilies = 0;
        int dripleaves = 0;
        int plants = 0;
        int cocoa = 0;
        long water = 0;
        long leaks = 0;
        int floating = 0;
        List<String> floatingExamples = new ArrayList<>();
        int[] poolColumns = new int[oasis.pools.length];
        int[] poolLevelled = new int[oasis.pools.length];
        for (int z = w.minZ; z < w.minZ + w.depth; z++) {
            for (int x = w.minX; x < w.minX + w.width; x++) {
                if (!w.inner(x, z)) {
                    continue;
                }
                double rho = oasis.rho(x, z);
                if (rho > 1.4) {
                    continue;
                }
                Column c = column(w, x, z);
                boolean isOasis = w.biome(x, c.ground() + 1, z).is(TerrainsBiomes.OASIS);
                int corners = oasis.biomeCorners(x, z);
                if (corners == 4) {
                    inner++;
                    innerOasis += isOasis ? 1 : 0;
                } else if (corners == 0) {
                    outer++;
                    outerOasis += isOasis ? 1 : 0;
                }
                BlockState top = c.top();
                boolean green = top.is(Blocks.GRASS_BLOCK) || top.is(Blocks.MOSS_BLOCK);
                if (rho > Oasis.PAINT_UNTIL && green && !c.wet()) {
                    Holder<Biome> here = w.biome(x, c.ground() + 1, z);
                    if (sandyAround(w, x, c.ground() + 1, z)) {
                        greenOutside++;
                        if (greenExample == null) {
                            greenExample = String.format(Locale.ROOT, "%s at (%d, %d, %d), %.2f of the radius, in %s, biome at the ground block %s, before carving %d, "
                                            + "below it %s", name(top), x, c.ground(), z, rho, here.unwrapKey().map(k -> k.location().getPath()).orElse("?"),
                                    w.biome(x, c.ground(), z).unwrapKey().map(k -> k.location().getPath()).orElse("?"), w.beforeAt(x, z),
                                    name(w.state(x, c.ground() - 1, z)));
                        }
                    } else {
                        greenElsewhere++;
                    }
                }
                for (int p = 0; p < oasis.pools.length; p++) {
                    Oasis.Pool pool = oasis.pools[p];
                    if (pool.rho(x, z) <= 0.9 && !(stones(top) && c.ground() >= pool.level())) {
                        poolColumns[p]++;
                        if (c.wet() && c.fluidTop() == pool.level()) {
                            poolLevelled[p]++;
                        } else if (levelExamples.size() < EXAMPLES) {
                            levelExamples.add(String.format(Locale.ROOT, "(%d, %d) pool y %d: fluid top %s, ground %d %s, before carving %d, predicted %d in %s", x, z,
                                    pool.level(), c.wet() ? String.valueOf(c.fluidTop()) : "none", c.ground(), name(c.top()), w.beforeAt(x, z),
                                    field.predictedGround(x, z), field.predictedBiome(x, z)));
                        }
                    }
                }
                if (rho > 1.15) {
                    continue;
                }
                stones += stones(top) ? 1 : 0;
                if (!c.wet()) {
                    heightsInside.add(c.ground());
                    grass += top.is(Blocks.GRASS_BLOCK) ? 1 : 0;
                    moss += top.is(Blocks.MOSS_BLOCK) ? 1 : 0;
                    clay += top.is(Blocks.CLAY) ? 1 : 0;
                    sandTop += top.is(Blocks.SAND) ? 1 : 0;
                    redTop += top.is(Blocks.RED_SAND) ? 1 : 0;
                }
                if (c.wet()) {
                    BlockState onWater = w.state(x, c.fluidTop() + 1, z);
                    if (rootedPlant(onWater)) {
                        floating++;
                        if (floatingExamples.size() < EXAMPLES) {
                            floatingExamples.add(String.format(Locale.ROOT, "%s at (%d, %d, %d)", name(onWater), x, c.fluidTop() + 1, z));
                        }
                    }
                    for (int y = c.fluidTop(); y > c.ground(); y--) {
                        if (!w.state(x, y, z).is(Blocks.WATER)) {
                            continue;
                        }
                        water++;
                        String side = leakSide(w, x, y, z);
                        if (side != null && y >= sea) {
                            leaks++;
                            if (leakExamples.size() < EXAMPLES) {
                                leakExamples.add(String.format(Locale.ROOT, "water (%d, %d, %d) with ground %d, before carving %d, next to %s", x, y, z, c.ground(),
                                        w.beforeAt(x, z), side));
                            }
                        }
                    }
                }
                for (int y = Math.max(c.ground(), c.fluidTop()) + 1; y <= c.ground() + 16; y++) {
                    BlockState state = w.state(x, y, z);
                    if (state.isAir()) {
                        if (y > c.ground() + 2) {
                            break;
                        }
                        continue;
                    }
                    BlockState below = w.state(x, y - 1, z);
                    if (state.is(TerrainsBlocks.PALM_LOG.get()) && !below.is(TerrainsBlocks.PALM_LOG.get())) {
                        palms++;
                    } else if (state.is(Blocks.SUGAR_CANE) && !below.is(Blocks.SUGAR_CANE)) {
                        cane++;
                    } else if (state.is(Blocks.LILY_PAD)) {
                        lilies++;
                    } else if (state.is(Blocks.BIG_DRIPLEAF) || state.is(Blocks.SMALL_DRIPLEAF)) {
                        dripleaves++;
                    } else if (state.is(Blocks.OAK_LOG) || state.is(Blocks.AZALEA) || state.is(Blocks.FLOWERING_AZALEA)) {
                        bushes++;
                    } else if (state.is(BlockTags.SMALL_FLOWERS)) {
                        flowers++;
                    } else if (state.is(Blocks.COCOA)) {
                        cocoa++;
                    } else if (state.is(Blocks.GRASS) || state.is(Blocks.FERN) || state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN)) {
                        plants++;
                    }
                }
            }
        }
        int poolsOk = 0;
        StringBuilder poolText = new StringBuilder();
        for (int p = 0; p < oasis.pools.length; p++) {
            Oasis.Pool pool = oasis.pools[p];
            boolean ok = pool.level() > sea && poolColumns[p] > 0 && poolLevelled[p] >= 0.95 * poolColumns[p];
            poolsOk += ok ? 1 : 0;
            poolText.append(String.format(Locale.ROOT, "%s r %.0f y %d %d/%d", p == 0 ? "" : "; ", pool.radius(), pool.level(), poolLevelled[p], poolColumns[p]));
        }
        double innerShare = (double) innerOasis / Math.max(1, inner);
        double outerShare = (double) outerOasis / Math.max(1, outer);
        String name = oasis.big ? "big" : oasis.canyon ? "canyon floor" : "small";
        int[] inside = heightsInside.toIntArray();
        Arrays.sort(inside);
        int relief = quantile(inside, 0.95) - quantile(inside, 0.05);
        out.append(String.format(Locale.ROOT, "  seed %d, %s oasis at (%d, %d) in %s: radius %.0f, %.0f across, %s, %d pools (%d of clay), %d rocks, ground y %d-%d (p5-p95) "
                        + "(pool radius, water y, columns at that level/pool columns: %s)%n",
                seed, name, oasis.x, oasis.z, base == null ? "?" : base.location().getPath(), oasis.radius, oasis.across(), oasis.red ? "red sand" : "sand",
                oasis.ponds(true) + oasis.ponds(false), oasis.ponds(true), oasis.rocks.length, quantile(inside, 0.05), quantile(inside, 0.95), poolText));
        out.append(String.format(Locale.ROOT, "    water blocks %d, leaking %d; tops: grass %d, moss %d, clay %d, stones %d, sand %d, red sand %d; palms %d (cocoa %d), bushes %d, "
                        + "flowers %d, sugar cane %d, lily pads %d, dripleaf %d, grass and ferns %d%n",
                water, leaks, grass, moss, clay, stones, sandTop, redTop, palms, cocoa, bushes, flowers, cane, lilies, dripleaves, plants));
        out.append(String.format(Locale.ROOT, "    oasis biome on %.1f %% of the columns inside, %.1f %% outside; grass or moss beyond %.2f: "
                        + "%d columns in sandy biomes%s, %d in other biomes%n",
                100 * innerShare, 100 * outerShare, Oasis.PAINT_UNTIL, greenOutside, greenExample == null ? "" : " (first " + greenExample + ")", greenElsewhere));
        checks.get("the ground in an oasis rises and falls at least " + RELIEF_MIN + " blocks (p5-p95)").add(relief >= RELIEF_MIN, name + " " + relief);
        if (!leakExamples.isEmpty()) {
            out.append("    leaks: ").append(String.join("; ", leakExamples)).append('\n');
        }
        if (!floatingExamples.isEmpty()) {
            out.append("    standing on water: ").append(String.join("; ", floatingExamples)).append('\n');
        }
        if (!levelExamples.isEmpty()) {
            out.append("    pool columns off their level: ").append(String.join("; ", levelExamples)).append('\n');
        }
        checks.get("every pool holds still water at its level, above sea level").add(poolsOk == oasis.pools.length, name + " " + poolsOk + "/" + oasis.pools.length);
        checks.get("no pool water next to air or plants (no leaks above sea level)").add(leaks == 0, name + " " + leaks);
        checks.get("no trees, sugar cane or other plants standing on pool water").add(floating == 0, name + " " + floating);
        checks.get(String.format(Locale.ROOT, "oasis biome on %.0f %% inside, at most %.0f %% outside", 100 * BIOME_SHARE_MIN, 100 * OUTER_OASIS_MAX))
                .add(innerShare >= BIOME_SHARE_MIN && outerShare <= OUTER_OASIS_MAX, String.format(Locale.ROOT, "%s %.0f/%.0f %%", name, 100 * innerShare, 100 * outerShare));
        checks.get("no green ground outside the oasis").add(greenOutside == 0, name + " " + greenOutside);
        checks.get("palms, sugar cane and lily pads in every oasis").add(palms > 0 && cane > 0 && lilies > 0, name + " " + palms + "/" + cane + "/" + lilies);
    }

    private static int level(int[] ground, boolean[] mask, int i, int width, int step) {
        int x = i % width;
        int z = i / width;
        int depth = ground.length / width;
        int worst = -1;
        for (int dz = -step; dz <= step; dz += step) {
            for (int dx = -step; dx <= step; dx += step) {
                int nx = x + dx;
                int nz = z + dz;
                if ((dx == 0 && dz == 0) || nx < 0 || nz < 0 || nx >= width || nz >= depth || !mask[nz * width + nx]) {
                    continue;
                }
                worst = Math.max(worst, Math.abs(ground[nz * width + nx] - ground[i]));
            }
        }
        return worst;
    }

    private static boolean sandyAround(Window w, int x, int y, int z) {
        for (int dz = -BLEND; dz <= BLEND; dz += 4) {
            for (int dx = -BLEND; dx <= BLEND; dx += 4) {
                if (w.chunk(x + dx, z + dz) == null) {
                    continue;
                }
                byte kind = kind(w.biome(x + dx, y, z + dz));
                if (kind != DESERT && kind != SPIRES && kind != CANYON && kind != OASIS) {
                    return false;
                }
            }
        }
        return true;
    }

    private static String leakSide(Window w, int x, int y, int z) {
        for (int[] d : SIDES) {
            BlockState state = w.state(x + d[0], y + d[1], z + d[2]);
            if (leaky(state)) {
                int nx = x + d[0];
                int nz = z + d[2];
                Column next = column(w, nx, nz);
                return String.format(Locale.ROOT, "%s (%d, %d, %d) whose column has ground %d %s, before carving %d", name(state), nx, y + d[1], nz, next.ground(),
                        name(next.top()), w.beforeAt(nx, nz));
            }
        }
        return null;
    }

    private static String name(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    private static boolean leaky(BlockState state) {
        return state.isAir() || state.getFluidState().isEmpty() && state.canBeReplaced();
    }

    private static void measureSpires(Window w, long seed, StringBuilder out, Checks checks) {
        int width = w.width;
        int depth = w.depth;
        int count = width * depth;
        int[] after = new int[count];
        boolean[] raised = new boolean[count];
        boolean[] base = new boolean[count];
        int spireBiome = 0;
        int columns = 0;
        for (int i = 0; i < count; i++) {
            int x = w.minX + i % width;
            int z = w.minZ + i / width;
            Column c = column(w, x, z);
            after[i] = c.ground();
            raised[i] = after[i] - w.before[i] >= 3 && (band(c.top()) || sand(c.top()));
            base[i] = raised[i] && band(w.state(x, w.before[i] + 1, z));
            if (w.inner(x, z)) {
                columns++;
                spireBiome += w.biome(x, w.before[i] + 1, z).is(TerrainsBiomes.DESERT_SPIRES) ? 1 : 0;
            }
        }
        int[] component = new int[count];
        Arrays.fill(component, -1);
        IntArrayFIFOQueue queue = new IntArrayFIFOQueue();
        IntArrayList heights = new IntArrayList();
        List<Double> widths = new ArrayList<>();
        int touching = 0;
        int small = 0;
        for (int i = 0; i < count; i++) {
            if (!raised[i] || component[i] >= 0) {
                continue;
            }
            component[i] = i;
            queue.enqueue(i);
            int top = Integer.MIN_VALUE;
            IntArrayList grounds = new IntArrayList();
            int baseColumns = 0;
            boolean edge = false;
            while (!queue.isEmpty()) {
                int cell = queue.dequeueInt();
                int cx = cell % width;
                int cz = cell / width;
                if (!w.inner(w.minX + cx, w.minZ + cz)) {
                    edge = true;
                }
                top = Math.max(top, after[cell]);
                if (base[cell]) {
                    baseColumns++;
                    grounds.add(w.before[cell]);
                }
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx;
                        int nz = cz + dz;
                        if (nx < 0 || nz < 0 || nx >= width || nz >= depth) {
                            continue;
                        }
                        int next = nz * width + nx;
                        if (raised[next] && component[next] < 0) {
                            component[next] = i;
                            queue.enqueue(next);
                        }
                    }
                }
            }
            if (edge) {
                touching++;
                continue;
            }
            if (baseColumns == 0) {
                continue;
            }
            int height = top - median(grounds);
            double wide = 2 * Math.sqrt(baseColumns / Math.PI);
            if (height < SMALL_ROCK_HEIGHT || wide < SMALL_ROCK_WIDTH) {
                small++;
                continue;
            }
            heights.add(height);
            widths.add(wide);
        }
        int[] sortedHeights = heights.toIntArray();
        Arrays.sort(sortedHeights);
        double[] sortedWidths = sorted(widths);
        double perChunk = sortedHeights.length / Math.max(1.0, spireBiome / 256.0);
        out.append(String.format(Locale.ROOT, "  seed %d, %d x %d blocks around (%d, %d): spires biome on %.0f %% of the columns; %d spires (%d more cut by the window edge, %d smaller rocks left out), "
                        + "%.2f per chunk of the biome%n",
                seed, width - 2 * MARGIN, depth - 2 * MARGIN, w.minX + width / 2, w.minZ + depth / 2, 100.0 * spireBiome / Math.max(1, columns), sortedHeights.length,
                touching, small, perChunk));
        int h10 = quantile(sortedHeights, 0.1);
        int h90 = quantile(sortedHeights, 0.9);
        double b10 = quantile(sortedWidths, 0.1);
        double b90 = quantile(sortedWidths, 0.9);
        out.append(String.format(Locale.ROOT, "    heights above their ground p10 %d, p50 %d, p90 %d, max %d; base widths p10 %.1f, p50 %.1f, p90 %.1f%n", h10,
                quantile(sortedHeights, 0.5), h90, sortedHeights.length == 0 ? 0 : sortedHeights[sortedHeights.length - 1], b10, quantile(sortedWidths, 0.5), b90));
        checks.get(String.format(Locale.ROOT, "spires %d-%d tall (p10, p90)", SPIRE_HEIGHT_MIN, SPIRE_HEIGHT_MAX)).add(sortedHeights.length > 0 && h10 >= SPIRE_HEIGHT_MIN
                && h90 <= SPIRE_HEIGHT_MAX, h10 + "-" + h90);
        checks.get(String.format(Locale.ROOT, "spire bases %.1f-%.1f wide (p10, p90)", SPIRE_WIDTH_MIN, SPIRE_WIDTH_MAX)).add(sortedWidths.length > 0
                && b10 >= SPIRE_WIDTH_MIN && b90 <= SPIRE_WIDTH_MAX, String.format(Locale.ROOT, "%.1f-%.1f", b10, b90));
    }

    private static final class Tally {
        int passed;
        int total;
        final StringBuilder values = new StringBuilder();

        void add(boolean pass, String value) {
            total++;
            if (pass) {
                passed++;
            }
            if (!values.isEmpty()) {
                values.append(", ");
            }
            values.append(value);
        }
    }

    private static final class Checks {
        private final Map<String, Tally> tallies = new LinkedHashMap<>();

        Tally get(String name) {
            return tallies.computeIfAbsent(name, key -> new Tally());
        }

        void lines(StringBuilder out) {
            tallies.forEach((name, tally) -> out.append(target(tally.total > 0 && tally.passed == tally.total,
                    name + "  [" + tally.passed + " of " + tally.total + ": " + tally.values + "]")));
        }
    }

    private static boolean rootedPlant(BlockState state) {
        return state.is(Blocks.SUGAR_CANE) || state.is(BlockTags.LOGS) || state.is(Blocks.CACTUS) || state.is(Blocks.DEAD_BUSH) || state.is(BlockTags.SMALL_FLOWERS)
                || state.is(Blocks.GRASS) || state.is(Blocks.FERN) || state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN) || state.is(Blocks.AZALEA)
                || state.is(Blocks.FLOWERING_AZALEA) || state.is(Blocks.MELON);
    }

    private static String target(boolean pass, String text) {
        return "  " + (pass ? "PASS" : "FAIL") + "  " + text + "\n";
    }

    private static int median(IntArrayList values) {
        if (values.isEmpty()) {
            return 0;
        }
        int[] sorted = values.toIntArray();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    private static double[] sorted(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
    }

    private static double quantile(double[] sorted, double p) {
        return sorted.length == 0 ? Double.NaN : sorted[Math.min(sorted.length - 1, (int) Math.floor(p * sorted.length))];
    }

    private static int quantile(int[] sorted, double p) {
        return sorted.length == 0 ? 0 : sorted[Math.min(sorted.length - 1, (int) Math.floor(p * sorted.length))];
    }

    private static String spread(double[] sorted, String format) {
        if (sorted.length == 0) {
            return "none";
        }
        return String.format(Locale.ROOT, "p10 " + format + ", p50 " + format + ", p90 " + format, quantile(sorted, 0.1), quantile(sorted, 0.5), quantile(sorted, 0.9));
    }
}

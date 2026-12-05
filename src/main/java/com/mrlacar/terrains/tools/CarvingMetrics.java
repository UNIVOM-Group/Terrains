package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * Measures phase 3 (old-style caves, canyons, surface lava lakes) offline, on whole chunks generated like world
 * generation up to the carvers ({@link CarvedChunks}). Three variants of the same places:
 * <ul>
 *   <li><b>Terrains</b>: the Terrains Default as it generates, phase 3 hooks included;</li>
 *   <li><b>T+vc</b>: the same terrain carved the vanilla way (shows what the hooks change);</li>
 *   <li><b>vanilla</b>: vanilla's Default.</li>
 * </ul>
 * A carver opens the surface of a dry column when the ground ends up 2 or more blocks lower, or under water or lava
 * (a flooded hole: the "puddles" of the plan). Old caves are carved first, then canyons, so each opening is put down to
 * one of them; the order does not change which blocks end up carved.
 */
final class CarvingMetrics {
    /** Ground this much lower after carving: the carvers opened the surface (as for noise caves in TerrainMetrics). */
    private static final int OPENING_DROP = 2;
    /** Open blocks at least this far below the ground count as deep underground. */
    private static final int DEEP = 12;
    private static final int PATCH_CHUNKS = 3;
    /** Climate is sampled once per 4 x 4 columns. */
    private static final int GRID = 4;
    private static final int NONE = GeneratorProbe.NONE;
    private static final float FULLY_FLAT_FROM = 0.99f;

    // Column groups: the erosion bands of TerrainMetrics (0 to 2), the coast, then flatness classes (Terrains only).
    private static final int MOUNTAINS = TerrainMetrics.MOUNTAINS;
    private static final int HILLS = TerrainMetrics.HILLS;
    private static final int FLAT = TerrainMetrics.FLAT;
    private static final int COAST = 3;
    private static final int FULLY_FLAT = 4;
    private static final int PARTLY_FLAT = 5;
    private static final int NOT_FLAT = 6;
    private static final int GROUPS = 7;
    private static final String[] GROUP_NAMES = {"mountains", "hills, plateaus", "flat land", "coast", "flatness 0.99+",
            "flatness 0-0.99", "flatness 0"};

    private static final int TERRAINS = 0;
    private static final int TERRAINS_VANILLA_CARVERS = 1;
    private static final int VANILLA = 2;
    private static final int VARIANTS = 3;

    /** Where a canyon cuts the ground: the erosion bands, then the sea floor. */
    private static final int SEA = 3;
    private static final String[] PLACE_NAMES = {"mountains", "hills, plateaus", "flat land", "sea floor"};
    private static final String[] FLATNESS_CLASSES = {"fully flat (0.99+)", "partly flat", "not flat (0)"};
    /** Kinds of sampled canyons: kept, moved, and left alone although they come within this many blocks of cutting. */
    private static final int KEPT = 0;
    private static final int MOVED = 1;
    private static final int NEAR = 2;
    private static final int NEAR_SURFACE = 8;

    /** Timing variants: the three above plus the hooks making vanilla's decisions (their fixed cost). */
    private static final String[] TIMING_NAMES = {"Terrains", "T, hooks with vanilla's decisions", "T+vc", "vanilla"};
    private static final String[] STEPS = {"biomes", "noise", "surface", "carvers"};

    private static final int LAVA_POINTS = 40_000;
    private static final int LAVA_RADIUS = 20_000;
    /** Ground test: differences up to this counted one by one, beyond in two overflow buckets. */
    private static final int GROUND_RANGE = 8;
    private static final int GROUND_SEARCH = 24;

    private CarvingMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, boolean quick, Consumer<String> progress) {
        ChunkGenerator terrainsGenerator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL)
                .createWorldDimensions().overworld();
        ChunkGenerator vanillaGenerator = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        int patches = quick ? 80 : 200;
        int censusRadius = quick ? 160 : 256;
        int samplesPerSeed = quick ? 12 : 15;
        int groundChunks = quick ? 32 : 64;

        Tally[] total = Tally.variants();
        Tally[][] perSeed = new Tally[seeds.length][];
        Census census = new Census();
        Validation validation = new Validation();
        Lava lava = new Lava();
        Ground ground = new Ground();
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            String label = String.format(Locale.ROOT, "seed %d (%d/%d)", seed, s + 1, seeds.length);
            CarvedChunks terrains = new CarvedChunks(GeneratorProbe.create("Terrains Default", terrainsGenerator, access, seed, heights),
                    access, seed, heights);
            CarvedChunks vanilla = new CarvedChunks(GeneratorProbe.create("vanilla Default", vanillaGenerator, access, seed, heights),
                    access, seed, heights);
            perSeed[s] = openings(terrains, vanilla, seed, patches, label, progress);
            for (int v = 0; v < VARIANTS; v++) {
                total[v].add(perSeed[s][v]);
            }
            Census seedCensus = census(terrains, censusRadius, label, progress);
            census.add(seedCensus);
            progress.accept(label + ": canyons with real blocks");
            validation.add(validate(terrains, seedCensus.samples(samplesPerSeed, 4 * samplesPerSeed)));
            progress.accept(label + ": lava lakes and ground test");
            lava.add(lava(terrains, seed));
            ground.add(ground(access, terrains, seed, groundChunks));
        }
        progress.accept("timing (one thread)");
        Timing timing = timing(access, terrainsGenerator, vanillaGenerator, heights, seeds[0], quick ? 8 : 12);
        return report(seeds, patches, censusRadius, total, perSeed, census, validation, lava, ground, timing);
    }

    // ------------------------------------------------------------------------------------------------------------
    // Surface openings

    /** Per group: dry columns, openings by carver, flooded holes and carved space deep down. */
    private static final class Tally {
        final long[] columns = new long[GROUPS];
        final long[] dry = new long[GROUPS];
        final long[] caveOpenings = new long[GROUPS];
        final long[] canyonOpenings = new long[GROUPS];
        final long[] openings = new long[GROUPS];
        final long[] flooded = new long[GROUPS];
        final long[] deepBefore = new long[GROUPS];
        final long[] deepAfter = new long[GROUPS];

        static Tally[] variants() {
            return new Tally[]{new Tally(), new Tally(), new Tally()};
        }

        void count(int group, ChunkSampler.Columns before, ChunkSampler.Columns afterCaves, ChunkSampler.Columns after,
                   int deepBefore, int deepAfter, int index) {
            columns[group]++;
            this.deepBefore[group] += deepBefore;
            this.deepAfter[group] += deepAfter;
            if (before.wet(index) || before.ground()[index] == NONE) {
                return;
            }
            dry[group]++;
            boolean byCaves = opened(before, afterCaves, index);
            boolean any = opened(before, after, index);
            if (byCaves) {
                caveOpenings[group]++;
            } else if (any) {
                canyonOpenings[group]++;
            }
            if (any) {
                openings[group]++;
            }
            if (after.wet(index)) {
                flooded[group]++;
            }
        }

        synchronized void add(Tally other) {
            for (int g = 0; g < GROUPS; g++) {
                columns[g] += other.columns[g];
                dry[g] += other.dry[g];
                caveOpenings[g] += other.caveOpenings[g];
                canyonOpenings[g] += other.canyonOpenings[g];
                openings[g] += other.openings[g];
                flooded[g] += other.flooded[g];
                deepBefore[g] += other.deepBefore[g];
                deepAfter[g] += other.deepAfter[g];
            }
        }

        double deepAdded(int group) {
            return columns[group] == 0 ? 0 : (double) (deepAfter[group] - deepBefore[group]) / columns[group];
        }
    }

    /** Whether a dry column was opened: its ground is 2+ blocks lower, gone, or under fluid. */
    private static boolean opened(ChunkSampler.Columns before, ChunkSampler.Columns after, int index) {
        int ground = after.ground()[index];
        return after.wet(index) || ground == NONE || ground <= before.ground()[index] - OPENING_DROP;
    }

    private static Tally[] openings(CarvedChunks terrains, CarvedChunks vanilla, long seed, int count, String label, Consumer<String> progress) {
        int[][] patches = TerrainMetrics.patchChunks(terrains.probe(), seed, count);
        TerrainOpenings.World world = terrains.openings();
        Tally[] result = Tally.variants();
        Parallel.forEachRow(patches.length, p -> {
            Tally[] local = Tally.variants();
            CarvedChunks.Starts terrainsStarts = terrains.starts();
            CarvedChunks.Starts vanillaStarts = vanilla.starts();
            for (int dz = 0; dz < PATCH_CHUNKS; dz++) {
                for (int dx = 0; dx < PATCH_CHUNKS; dx++) {
                    int chunkX = patches[p][0] + dx;
                    int chunkZ = patches[p][1] + dz;
                    int[] terrainsGroups = groups(terrains.probe(), world, chunkX, chunkZ);
                    measure(terrains, terrainsStarts, CarvedChunks.Carving.HOOKED, chunkX, chunkZ, terrainsGroups, local[TERRAINS]);
                    measure(terrains, terrainsStarts, CarvedChunks.Carving.DIRECT, chunkX, chunkZ, terrainsGroups,
                            local[TERRAINS_VANILLA_CARVERS]);
                    measure(vanilla, vanillaStarts, CarvedChunks.Carving.DIRECT, chunkX, chunkZ, groups(vanilla.probe(), null, chunkX, chunkZ),
                            local[VANILLA]);
                }
            }
            for (int v = 0; v < VARIANTS; v++) {
                result[v].add(local[v]);
            }
        }, percent -> progress.accept(label + ": surface openings " + percent + "%"));
        return result;
    }

    /** Group of each column: band in [0, 256), flatness class in [256, 512) (-1 without flatness). */
    private static int[] groups(GeneratorProbe probe, @Nullable TerrainOpenings.World world, int chunkX, int chunkZ) {
        int[] groups = new int[512];
        for (int cellZ = 0; cellZ < 16; cellZ += GRID) {
            for (int cellX = 0; cellX < 16; cellX += GRID) {
                int x = chunkX * 16 + cellX + GRID / 2;
                int z = chunkZ * 16 + cellZ + GRID / 2;
                int band = probe.continentalness(x, z) < TerrainMetrics.INLAND_FROM ? COAST : TerrainMetrics.band(probe.erosion(x, z));
                int flat = world == null ? -1 : flatnessGroup(world.flatness(x, z));
                for (int dz = 0; dz < GRID; dz++) {
                    for (int dx = 0; dx < GRID; dx++) {
                        int index = (cellZ + dz) * 16 + cellX + dx;
                        groups[index] = band;
                        groups[256 + index] = flat;
                    }
                }
            }
        }
        return groups;
    }

    private static int flatnessGroup(float flatness) {
        return flatness >= FULLY_FLAT_FROM ? FULLY_FLAT : flatness <= 0 ? NOT_FLAT : PARTLY_FLAT;
    }

    private static void measure(CarvedChunks chunks, CarvedChunks.Starts starts, CarvedChunks.Carving carving, int chunkX, int chunkZ,
                                int[] groups, Tally tally) {
        CarvedChunks.Chunk chunk = chunks.prepare(chunkX, chunkZ);
        ChunkSampler.Columns before = chunk.columns();
        int[] deepBefore = CarvedChunks.openBelow(chunk.chunk(), before.ground(), DEEP);
        chunks.carve(chunk, starts, carving, CarvedChunks.CAVES);
        ChunkSampler.Columns afterCaves = chunk.columns();
        chunks.carve(chunk, starts, carving, CarvedChunks.CANYONS);
        ChunkSampler.Columns after = chunk.columns();
        int[] deepAfter = CarvedChunks.openBelow(chunk.chunk(), before.ground(), DEEP);
        for (int i = 0; i < 256; i++) {
            tally.count(groups[i], before, afterCaves, after, deepBefore[i], deepAfter[i], i);
            if (groups[256 + i] >= 0) {
                tally.count(groups[256 + i], before, afterCaves, after, deepBefore[i], deepAfter[i], i);
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Canyon census

    private record Sample(long order, long start, TerrainOpenings.Outcome outcome, int place, long[] chunks) {
    }

    private static final class Census {
        long startChunks;
        long canyons;
        /** Canyons the plan calls cutting while the ground test finds no cut, or the other way round (must be 0). */
        long mismatches;
        final long[] cutting = new long[4];
        final long[] kept = new long[4];
        final long[] flatnessCutting = new long[3];
        final long[] flatnessKept = new long[3];
        double expectedKept;
        double keptVariance;
        long keptTotal;
        long moved;
        final long[] drops = new long[TerrainOpenings.CANYON_MAX_DROP + 1];
        long stillCutting;
        /** Canyons left alone that would cut the ground if they were {@value #NEAR_SURFACE} blocks higher (on land: not the sea floor). */
        long nearSurface;
        long nearSurfaceLand;
        long plans;
        long planNanos;
        final List<Sample> found = new ArrayList<>();

        synchronized void add(Census other) {
            startChunks += other.startChunks;
            canyons += other.canyons;
            mismatches += other.mismatches;
            nearSurface += other.nearSurface;
            nearSurfaceLand += other.nearSurfaceLand;
            for (int i = 0; i < 4; i++) {
                cutting[i] += other.cutting[i];
                kept[i] += other.kept[i];
            }
            for (int i = 0; i < 3; i++) {
                flatnessCutting[i] += other.flatnessCutting[i];
                flatnessKept[i] += other.flatnessKept[i];
            }
            expectedKept += other.expectedKept;
            keptVariance += other.keptVariance;
            keptTotal += other.keptTotal;
            moved += other.moved;
            for (int i = 0; i < drops.length; i++) {
                drops[i] += other.drops[i];
            }
            stillCutting += other.stillCutting;
            plans += other.plans;
            planNanos += other.planNanos;
            found.addAll(other.found);
        }

        /**
         * A fixed pseudo-random choice of canyons on land: up to {@code each} kept and moved, and up to {@code nearEach}
         * left alone near the surface.
         */
        List<Sample> samples(int each, int nearEach) {
            List<Sample> sorted = new ArrayList<>(found);
            sorted.sort(Comparator.comparingLong(Sample::order));
            List<Sample> chosen = new ArrayList<>();
            int[] counts = new int[3];
            int[] limits = {each, each, nearEach};
            for (Sample sample : sorted) {
                int kind = kind(sample.outcome());
                if (sample.place() != SEA && counts[kind] < limits[kind]) {
                    counts[kind]++;
                    chosen.add(sample);
                }
            }
            return chosen;
        }

        long dropPercentile(double fraction) {
            long target = (long) Math.ceil(moved * fraction);
            long seen = 0;
            for (int drop = 0; drop < drops.length; drop++) {
                seen += drops[drop];
                if (seen >= target && seen > 0) {
                    return drop;
                }
            }
            return 0;
        }
    }

    private static Census census(CarvedChunks chunks, int radius, String label, Consumer<String> progress) {
        TerrainOpenings.World world = chunks.openings();
        WorldGenerationContext context = chunks.context();
        int genDepth = context.getGenDepth();
        GeneratorProbe probe = chunks.probe();
        long plansBefore = world.plansMade();
        long nanosBefore = world.planNanos();
        Census census = new Census();
        Parallel.forEachRow(2 * radius + 1, row -> {
            Census local = new Census();
            int startX = row - radius;
            for (int startZ = -radius; startZ <= radius; startZ++) {
                ChunkPos start = new ChunkPos(startX, startZ);
                local.startChunks++;
                for (CarvedChunks.StartedCanyon started : chunks.canyonsAt(start)) {
                    TerrainOpenings.Canyon canyon = started.canyon();
                    int salt = world.salt(started.carver());
                    TerrainOpenings.CanyonPlan plan = world.plan(canyon, started.config(), context, start, salt);
                    List<BlockPos> cuts = world.cuts(canyon, started.config(), genDepth, 0);
                    local.canyons++;
                    boolean cutting = plan.outcome() != TerrainOpenings.Outcome.UNDERGROUND;
                    if (cutting == cuts.isEmpty()) {
                        local.mismatches++;
                    }
                    long order = HashCommon.mix(start.toLong() * 31 + salt);
                    if (!cutting) {
                        List<BlockPos> near = world.cuts(canyon, started.config(), genDepth, -NEAR_SURFACE);
                        if (!near.isEmpty()) {
                            int place = place(probe, near);
                            local.nearSurface++;
                            if (place != SEA) {
                                local.nearSurfaceLand++;
                            }
                            local.found.add(new Sample(order, start.toLong(), plan.outcome(), place, chunksOf(near)));
                        }
                        continue;
                    }
                    if (cuts.isEmpty()) {
                        continue;
                    }
                    boolean kept = plan.outcome() == TerrainOpenings.Outcome.KEPT;
                    int place = place(probe, cuts);
                    local.cutting[place]++;
                    int flatClass = plan.cutFlatness() >= FULLY_FLAT_FROM ? 0 : plan.cutFlatness() <= 0 ? 2 : 1;
                    local.flatnessCutting[flatClass]++;
                    double keep = Mth.lerp(plan.cutFlatness(), TerrainOpenings.CANYON_KEEP_ELSEWHERE, TerrainOpenings.CANYON_KEEP_FLAT);
                    local.expectedKept += keep;
                    local.keptVariance += keep * (1 - keep);
                    if (kept) {
                        local.kept[place]++;
                        local.flatnessKept[flatClass]++;
                        local.keptTotal++;
                    } else {
                        local.moved++;
                        local.drops[Mth.clamp(plan.drop(), 0, TerrainOpenings.CANYON_MAX_DROP)]++;
                        if (!world.cuts(canyon, started.config(), genDepth, plan.drop()).isEmpty()) {
                            local.stillCutting++;
                        }
                    }
                    local.found.add(new Sample(order, start.toLong(), plan.outcome(), place, chunksOf(cuts)));
                }
            }
            census.add(local);
        }, percent -> progress.accept(label + ": canyon census " + percent + "%"));
        census.plans = world.plansMade() - plansBefore;
        census.planNanos = world.planNanos() - nanosBefore;
        return census;
    }

    private static long[] chunksOf(List<BlockPos> positions) {
        return positions.stream().mapToLong(pos -> ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4)).distinct().toArray();
    }

    private static int kind(TerrainOpenings.Outcome outcome) {
        return switch (outcome) {
            case KEPT -> KEPT;
            case MOVED -> MOVED;
            case UNDERGROUND -> NEAR;
        };
    }

    /** Flattest place where a canyon cuts the ground: flat land, then hills, then mountains, then the sea floor. */
    private static int place(GeneratorProbe probe, List<BlockPos> cuts) {
        int best = SEA;
        int bestRank = 0;
        for (BlockPos cut : cuts) {
            int place = probe.continentalness(cut.getX(), cut.getZ()) < TerrainMetrics.OCEAN_BELOW ? SEA
                    : TerrainMetrics.band(probe.erosion(cut.getX(), cut.getZ()));
            int rank = place == SEA ? 0 : place + 1;
            if (rank > bestRank) {
                best = place;
                bestRank = rank;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Canyons with real blocks

    private static final class Validation {
        final long[] canyons = new long[3];
        final long[] chunks = new long[3];
        final long[] vanillaOpenings = new long[3];
        final long[] terrainsOpenings = new long[3];
        /** Canyons that open at least one column when carved the vanilla way. */
        final long[] opening = new long[3];

        synchronized void add(int kind, int chunkCount, long vanilla, long terrains) {
            canyons[kind]++;
            chunks[kind] += chunkCount;
            vanillaOpenings[kind] += vanilla;
            terrainsOpenings[kind] += terrains;
            if (vanilla > 0) {
                opening[kind]++;
            }
        }

        synchronized void add(Validation other) {
            for (int k = 0; k < 3; k++) {
                canyons[k] += other.canyons[k];
                chunks[k] += other.chunks[k];
                vanillaOpenings[k] += other.vanillaOpenings[k];
                terrainsOpenings[k] += other.terrainsOpenings[k];
                opening[k] += other.opening[k];
            }
        }
    }

    /**
     * Carves each sampled canyon alone (no other carver) in the chunks where it cuts the ground, or would cut it from
     * {@value #NEAR_SURFACE} blocks higher, the vanilla way and the Terrains way.
     */
    private static Validation validate(CarvedChunks chunks, List<Sample> samples) {
        Validation validation = new Validation();
        Parallel.forEachRow(samples.size(), i -> {
            Sample sample = samples.get(i);
            CarvedChunks.Starts starts = chunks.starts();
            long vanilla = 0;
            long terrains = 0;
            for (long packed : sample.chunks()) {
                int chunkX = ChunkPos.getX(packed);
                int chunkZ = ChunkPos.getZ(packed);
                vanilla += canyonOpenings(chunks, starts, CarvedChunks.Carving.DIRECT, sample.start(), chunkX, chunkZ);
                terrains += canyonOpenings(chunks, starts, CarvedChunks.Carving.HOOKED, sample.start(), chunkX, chunkZ);
            }
            validation.add(kind(sample.outcome()), sample.chunks().length, vanilla, terrains);
        }, Parallel.Progress.NONE);
        return validation;
    }

    private static int canyonOpenings(CarvedChunks chunks, CarvedChunks.Starts starts, CarvedChunks.Carving carving, long start, int chunkX,
                                      int chunkZ) {
        CarvedChunks.Chunk chunk = chunks.prepare(chunkX, chunkZ);
        ChunkSampler.Columns before = chunk.columns();
        chunks.carve(chunk, starts, carving, CarvedChunks.CANYONS, from -> from.toLong() == start);
        ChunkSampler.Columns after = chunk.columns();
        int opened = 0;
        for (int i = 0; i < 256; i++) {
            if (!before.wet(i) && before.ground()[i] != NONE && opened(before, after, i)) {
                opened++;
            }
        }
        return opened;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Surface lava lakes

    private static final class Lava {
        final long[] points = new long[GROUPS];
        final long[] kept = new long[GROUPS];

        synchronized void add(Lava other) {
            for (int g = 0; g < GROUPS; g++) {
                points[g] += other.points[g];
                kept[g] += other.kept[g];
            }
        }

        double share(int group) {
            return points[group] == 0 ? Double.NaN : (double) kept[group] / points[group];
        }
    }

    /** The lava-lake filter at random land points: what share of surface lava lakes each kind of land keeps. */
    private static Lava lava(CarvedChunks chunks, long seed) {
        TerrainOpenings.World world = chunks.openings();
        GeneratorProbe probe = chunks.probe();
        SplittableRandom random = new SplittableRandom(seed ^ 0x1A7A_1A7EL);
        int[] xs = new int[LAVA_POINTS];
        int[] zs = new int[LAVA_POINTS];
        for (int i = 0; i < LAVA_POINTS; i++) {
            xs[i] = random.nextInt(-LAVA_RADIUS, LAVA_RADIUS);
            zs[i] = random.nextInt(-LAVA_RADIUS, LAVA_RADIUS);
        }
        // Per point: band, flatness class and whether the lake is kept, packed; -1 for the sea.
        int[] results = IntStream.range(0, LAVA_POINTS).parallel().map(i -> {
            double continentalness = probe.continentalness(xs[i], zs[i]);
            if (continentalness < TerrainMetrics.OCEAN_BELOW) {
                return -1;
            }
            int band = continentalness < TerrainMetrics.INLAND_FROM ? COAST : TerrainMetrics.band(probe.erosion(xs[i], zs[i]));
            int flat = flatnessGroup(world.flatness(xs[i], zs[i]));
            boolean kept = world.keepSurfaceLavaLake(new BlockPos(xs[i], 64, zs[i]));
            return band | flat << 4 | (kept ? 1 << 8 : 0);
        }).toArray();
        Lava lava = new Lava();
        for (int result : results) {
            if (result < 0) {
                continue;
            }
            int kept = result >> 8 & 1;
            for (int group : new int[]{result & 15, result >> 4 & 15}) {
                lava.points[group]++;
                lava.kept[group] += kept;
            }
        }
        return lava;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Ground test of the canyon plans

    private static final class Ground {
        long columns;
        /** Index GROUND_RANGE + 1 + difference; 0 for lower than the range, last for higher. */
        final long[] byDifference = new long[2 * GROUND_RANGE + 3];
        long sum;

        void count(int difference) {
            columns++;
            sum += difference;
            byDifference[Mth.clamp(difference, -GROUND_RANGE - 1, GROUND_RANGE + 1) + GROUND_RANGE + 1]++;
        }

        synchronized void add(Ground other) {
            columns += other.columns;
            sum += other.sum;
            for (int i = 0; i < byDifference.length; i++) {
                byDifference[i] += other.byDifference[i];
            }
        }

        long within(int blocks) {
            long within = 0;
            for (int d = -blocks; d <= blocks; d++) {
                within += byDifference[d + GROUND_RANGE + 1];
            }
            return within;
        }
    }

    /**
     * The canyon plans find the ground from single samples of the terrain body; world generation interpolates the
     * terrain between samples 4 x 8 x 4 blocks apart. Compares the two tops of the cave-free ground.
     */
    private static Ground ground(RegistryAccess access, CarvedChunks chunks, long seed, int count) {
        TerrainOpenings.World world = chunks.openings();
        NoiseBasedChunkGenerator caveFree = Densities.caveFree(access, chunks.probe().generator(), Terrains.MOD_ID);
        ChunkSampler sampler = GeneratorProbe.create("Terrains Default without caves", caveFree, access, seed, chunks.heights()).chunks(access);
        int[][] patches = TerrainMetrics.patchChunks(chunks.probe(), seed ^ 0x6A0D_5EEDL, count);
        Ground ground = new Ground();
        Parallel.forEachRow(patches.length, p -> {
            Ground local = new Ground();
            int chunkX = patches[p][0] + 1;
            int chunkZ = patches[p][1] + 1;
            ChunkSampler.Columns columns = sampler.fill(chunkX, chunkZ);
            for (int z = 1; z < 16; z += 2) {
                for (int x = 1; x < 16; x += 2) {
                    int top = columns.ground()[z * 16 + x];
                    if (top == NONE) {
                        continue;
                    }
                    int single = world.groundTop(chunkX * 16 + x, chunkZ * 16 + z, top + GROUND_SEARCH, top - GROUND_SEARCH);
                    local.count(single - top);
                }
            }
            ground.add(local);
        }, Parallel.Progress.NONE);
        return ground;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Speed

    /** Milliseconds per chunk of each timing variant and step (biomes, noise, surface, carvers). */
    /**
     * {@code medians}: per variant the biome step's mean (it is timed per square), the medians over the chunks of the
     * other steps, and last the whole chunk (the biome mean plus the median of the chunks' noise + surface + carvers).
     */
    private record Timing(long seed, int size, int areas, double[][] millis, double[][] medians, long plans, double planMillis,
                          double flatnessMicros, double groundMicros) {
        double chunk(int variant) {
            double sum = 0;
            for (double step : millis[variant]) {
                sum += step;
            }
            return sum;
        }
    }

    /**
     * One thread. Squares of neighbouring chunks, the way a pre-generator walks them; each chunk is made by every
     * variant in turn (order rotating): first the biome step for the square and a ring around it, then noise, surface
     * (reading the neighbours' biomes like world generation's region) and carvers, chunk by chunk. Fresh random states,
     * so canyon plans are made as a new world makes them. The carver lists of start chunks are looked up beforehand.
     */
    private static Timing timing(RegistryAccess access, ChunkGenerator terrainsGenerator, ChunkGenerator vanillaGenerator,
                                 LevelHeightAccessor heights, long seed, int size) {
        CarvedChunks terrains = new CarvedChunks(GeneratorProbe.create("Terrains Default", terrainsGenerator, access, seed, heights),
                access, seed, heights);
        CarvedChunks vanilla = new CarvedChunks(GeneratorProbe.create("vanilla Default", vanillaGenerator, access, seed, heights),
                access, seed, heights);
        CarvedChunks[] generators = {terrains, terrains, terrains, vanilla};
        CarvedChunks.Carving[] carvings = {CarvedChunks.Carving.HOOKED, CarvedChunks.Carving.VANILLA_DECISIONS, CarvedChunks.Carving.DIRECT,
                CarvedChunks.Carving.DIRECT};
        int[][] spots = TerrainMetrics.patchChunks(terrains.probe(), seed ^ 0x71AE_5EEDL, 3);
        timeArea(generators, carvings, spots[2], 3, null, null, 0);
        TerrainOpenings.World world = terrains.openings();
        long plansBefore = world.plansMade();
        long nanosBefore = world.planNanos();
        long[][] nanos = new long[TIMING_NAMES.length][STEPS.length];
        int areas = 2;
        int chunks = areas * size * size;
        // Per variant, step and chunk; the biome step (0) is timed per square and stays empty here.
        long[][][] perChunk = new long[TIMING_NAMES.length][STEPS.length][chunks];
        for (int area = 0; area < areas; area++) {
            timeArea(generators, carvings, spots[area], size, nanos, perChunk, area * size * size);
        }
        double[][] millis = new double[TIMING_NAMES.length][STEPS.length];
        double[][] medians = new double[TIMING_NAMES.length][STEPS.length + 1];
        for (int v = 0; v < TIMING_NAMES.length; v++) {
            for (int step = 0; step < STEPS.length; step++) {
                millis[v][step] = nanos[v][step] / 1e6 / chunks;
                medians[v][step] = step == 0 ? millis[v][0] : median(perChunk[v][step]) / 1e6;
            }
            long[] totals = new long[chunks];
            for (int i = 0; i < chunks; i++) {
                totals[i] = perChunk[v][1][i] + perChunk[v][2][i] + perChunk[v][3][i];
            }
            medians[v][STEPS.length] = millis[v][0] + median(totals) / 1e6;
        }
        long plans = world.plansMade() - plansBefore;
        double planMillis = plans == 0 ? 0 : (world.planNanos() - nanosBefore) / 1e6 / plans;
        // The functions behind the decisions, one call at a time.
        SplittableRandom random = new SplittableRandom(seed);
        long begin = System.nanoTime();
        for (int i = 0; i < 20_000; i++) {
            world.flatness(random.nextInt(-20_000, 20_000), random.nextInt(-20_000, 20_000));
        }
        double flatnessMicros = (System.nanoTime() - begin) / 1e3 / 20_000;
        begin = System.nanoTime();
        for (int i = 0; i < 20_000; i++) {
            int y = random.nextInt(0, 120);
            world.groundTop(random.nextInt(-20_000, 20_000), random.nextInt(-20_000, 20_000), y, y);
        }
        double groundMicros = (System.nanoTime() - begin) / 1e3 / 20_000;
        return new Timing(seed, size, areas, millis, medians, plans, planMillis, flatnessMicros, groundMicros);
    }

    private static double median(long[] values) {
        long[] sorted = values.clone();
        Arrays.sort(sorted);
        int n = sorted.length;
        return n == 0 ? Double.NaN : n % 2 == 1 ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;
    }

    /**
     * Makes a square of chunks with every variant; adds each step's time per variant to {@code nanos} and stores each
     * chunk's step times in {@code perChunk} from {@code offset} on (both null: warm-up).
     */
    private static void timeArea(CarvedChunks[] generators, CarvedChunks.Carving[] carvings, int[] spot, int size, @Nullable long[][] nanos,
                                 @Nullable long[][][] perChunk, int offset) {
        int x0 = spot[0] - size / 2;
        int z0 = spot[1] - size / 2;
        int variants = generators.length;
        List<Map<Long, CarvedChunks.Chunk>> regions = new ArrayList<>();
        List<CarvedChunks.Starts> starts = new ArrayList<>();
        for (int v = 0; v < variants; v++) {
            CarvedChunks.Starts carvers = generators[v].starts();
            for (int dz = -8; dz < size + 8; dz++) {
                for (int dx = -8; dx < size + 8; dx++) {
                    carvers.carvers(new ChunkPos(x0 + dx, z0 + dz));
                }
            }
            starts.add(carvers);
            Map<Long, CarvedChunks.Chunk> region = new HashMap<>();
            long begin = System.nanoTime();
            for (int dz = -1; dz <= size; dz++) {
                for (int dx = -1; dx <= size; dx++) {
                    region.put(ChunkPos.asLong(x0 + dx, z0 + dz), generators[v].biomes(x0 + dx, z0 + dz));
                }
            }
            if (nanos != null) {
                // Per chunk of the square: the ring around it is only there for the neighbours' biomes.
                nanos[v][0] += (System.nanoTime() - begin) * size * size / ((size + 2L) * (size + 2L));
            }
            regions.add(region);
        }
        int index = 0;
        for (int dz = 0; dz < size; dz++) {
            for (int dx = 0; dx < size; dx++) {
                long key = ChunkPos.asLong(x0 + dx, z0 + dz);
                int first = index++ % variants;
                for (int k = 0; k < variants; k++) {
                    int v = (first + k) % variants;
                    CarvedChunks.Chunk chunk = regions.get(v).get(key);
                    long begin = System.nanoTime();
                    generators[v].fill(chunk);
                    long filled = System.nanoTime();
                    generators[v].surface(chunk, regions.get(v));
                    long surfaced = System.nanoTime();
                    generators[v].carve(chunk, starts.get(v), carvings[v], CarvedChunks.ALL);
                    long carved = System.nanoTime();
                    if (nanos != null && perChunk != null) {
                        nanos[v][1] += filled - begin;
                        nanos[v][2] += surfaced - filled;
                        nanos[v][3] += carved - surfaced;
                        int i = offset + dz * size + dx;
                        perChunk[v][1][i] = filled - begin;
                        perChunk[v][2][i] = surfaced - filled;
                        perChunk[v][3][i] = carved - surfaced;
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Report

    private static String report(long[] seeds, int patches, int censusRadius, Tally[] t, Tally[][] perSeed, Census census,
                                 Validation validation, Lava lava, Ground ground, Timing timing) {
        StringBuilder out = new StringBuilder();
        out.append("Carvers and surface lava lakes (phase 3), seeds ").append(Arrays.toString(seeds)).append('\n');
        out.append("Variants: Terrains = the Terrains Default with the phase 3 hooks; T+vc = the same terrain carved the vanilla way;\n");
        out.append("vanilla = vanilla's Default. Chunks are generated like world generation up to the carvers (biomes, noise terrain,\n");
        out.append("surface, carvers); structures and features are not included.\n");

        out.append(String.format(Locale.ROOT, "%nSurface openings made by the carvers, per 1000 dry columns (%d patches of 3 x 3 chunks per seed, on land)%n",
                patches));
        out.append("A dry column is opened when its ground ends up 2+ blocks lower, or under water or lava (flooded). Groups by\n");
        out.append("erosion band (the T+vc and Terrains columns use the Terrains climate, vanilla its own) and by Terrains flatness.\n");
        out.append(String.format(Locale.ROOT, "  %-16s %10s   %-22s   %-22s   %-22s%n", "", "dry", "old caves", "canyons", "flooded"));
        out.append(String.format(Locale.ROOT, "  %-16s %10s   %-22s   %-22s   %-22s%n", "group", "columns", "Terrains  T+vc vanilla",
                "Terrains  T+vc vanilla", "Terrains  T+vc vanilla"));
        for (int g = 0; g < GROUPS; g++) {
            boolean vanillaToo = g < FULLY_FLAT;
            out.append(String.format(Locale.ROOT, "  %-16s %10d   %-22s   %-22s   %-22s%n", GROUP_NAMES[g], t[TERRAINS].dry[g],
                    three(t, tally -> tally.caveOpenings, g, vanillaToo), three(t, tally -> tally.canyonOpenings, g, vanillaToo),
                    three(t, tally -> tally.flooded, g, vanillaToo)));
        }
        out.append("  old-cave openings, Terrains / T+vc:");
        for (int g = 0; g < GROUPS; g++) {
            out.append(String.format(Locale.ROOT, "  %s %.2f", GROUP_NAMES[g], caveRatio(t, g)));
        }
        out.append('\n');
        out.append("  per seed, old-cave openings Terrains / T+vc (flatness 0.99+, flat land, mountains):");
        for (int s = 0; s < seeds.length; s++) {
            out.append(String.format(Locale.ROOT, "  %d: %.2f %.2f %.2f", seeds[s], caveRatio(perSeed[s], FULLY_FLAT), caveRatio(perSeed[s], FLAT),
                    caveRatio(perSeed[s], MOUNTAINS)));
        }
        out.append('\n');

        out.append("\nCarved space deep underground (12+ blocks below the ground before carving), open blocks added per column\n");
        out.append(String.format(Locale.ROOT, "  %-16s %9s %9s %9s%n", "group", "Terrains", "T+vc", "vanilla"));
        for (int g = 0; g < GROUPS; g++) {
            out.append(String.format(Locale.ROOT, "  %-16s %9.2f %9.2f %9s%n", GROUP_NAMES[g], t[TERRAINS].deepAdded(g),
                    t[TERRAINS_VANILLA_CARVERS].deepAdded(g), g < FULLY_FLAT ? String.format(Locale.ROOT, "%.2f", t[VANILLA].deepAdded(g)) : "-"));
        }

        long cuttingTotal = census.cutting[0] + census.cutting[1] + census.cutting[2] + census.cutting[3];
        out.append(String.format(Locale.ROOT, "%nCanyons starting within %d chunks of (0, 0), Terrains Default (%d start chunks over all seeds)%n",
                censusRadius, census.startChunks));
        out.append(String.format(Locale.ROOT, "  canyons %d (%.1f per 1000 start chunks); cutting the ground %d (%.1f %%); plan and ground test disagree: %d%n",
                census.canyons, 1000.0 * census.canyons / Math.max(1, census.startChunks), cuttingTotal, percent(cuttingTotal, census.canyons),
                census.mismatches));
        out.append(String.format(Locale.ROOT, "  %-34s %8s %6s %8s%n", "where they cut (the flattest place)", "cutting", "kept", "kept %"));
        for (int place = 0; place < 4; place++) {
            out.append(String.format(Locale.ROOT, "  %-34s %8d %6d %8.1f%n", PLACE_NAMES[place], census.cutting[place], census.kept[place],
                    percent(census.kept[place], census.cutting[place])));
        }
        out.append(String.format(Locale.ROOT, "  %-34s %8s %6s %8s%n", "flatness where they cut", "", "", ""));
        for (int c = 0; c < 3; c++) {
            out.append(String.format(Locale.ROOT, "  %-34s %8d %6d %8.1f%n", FLATNESS_CLASSES[c], census.flatnessCutting[c], census.flatnessKept[c],
                    percent(census.flatnessKept[c], census.flatnessCutting[c])));
        }
        double sigma = Math.sqrt(census.keptVariance);
        out.append(String.format(Locale.ROOT, "  kept %d; the odds (1/4 fully flat to 1/2 not flat, by the flattest cut) give %.1f +- %.1f%n",
                census.keptTotal, census.expectedKept, sigma));
        out.append(String.format(Locale.ROOT, "  moved down %d: drop median %d, 90th percentile %d, largest %d blocks; still cutting after the move"
                        + " (ground test): %d%n", census.moved, census.dropPercentile(0.5), census.dropPercentile(0.9), census.dropPercentile(1.0),
                census.stillCutting));
        out.append(String.format(Locale.ROOT, "  left alone (no cut found) but cutting the ground if %d blocks higher: %d, %d of them on land%n",
                NEAR_SURFACE, census.nearSurface, census.nearSurfaceLand));
        out.append(String.format(Locale.ROOT, "  plans made %d, %.2f ms each%n", census.plans,
                census.plans == 0 ? 0 : census.planNanos / 1e6 / census.plans));

        out.append("\nCanyons checked with real blocks: sampled canyons on land, each carved alone the vanilla way and the Terrains way\n");
        out.append(String.format(Locale.ROOT, "in the chunks where it cuts the ground (left alone: where it would cut from %d blocks higher); dry columns opened%n",
                NEAR_SURFACE));
        String[] kinds = {"kept", "moved", "left alone"};
        for (int kind = 0; kind < 3; kind++) {
            out.append(String.format(Locale.ROOT, "  %-10s canyons %3d, chunks %4d: vanilla carving %6d, Terrains %6d (%.2f); canyons opening the ground"
                            + " with vanilla carving %d%n", kinds[kind], validation.canyons[kind], validation.chunks[kind], validation.vanillaOpenings[kind],
                    validation.terrainsOpenings[kind], ratio(validation.terrainsOpenings[kind], validation.vanillaOpenings[kind]), validation.opening[kind]));
        }
        long landCutting = census.cutting[MOUNTAINS] + census.cutting[HILLS] + census.cutting[FLAT];
        double missed = validation.canyons[NEAR] == 0 ? Double.NaN
                : (double) census.nearSurfaceLand * validation.opening[NEAR] / validation.canyons[NEAR];
        double missShare = missed / (landCutting + missed);
        out.append(String.format(Locale.ROOT, "  canyons on land the plans miss (left alone, yet opening the ground): about %.1f (%d of %d sampled, scaled to %d);%n",
                missed, validation.opening[NEAR], validation.canyons[NEAR], census.nearSurfaceLand));
        out.append(String.format(Locale.ROOT, "  the plans find %d cutting the ground on land, so they miss %.1f %% of the canyons that cut it%n", landCutting,
                100 * missShare));

        out.append(String.format(Locale.ROOT, "%nSurface lava lakes: share of candidate places kept (%d random points per seed within %d blocks; sea left out)%n",
                LAVA_POINTS, LAVA_RADIUS));
        for (int g = 0; g < GROUPS; g++) {
            out.append(String.format(Locale.ROOT, "  %-16s points %7d   kept %5.1f %%%n", GROUP_NAMES[g], lava.points[g], 100 * lava.share(g)));
        }

        out.append("\nGround test of the canyon plans: top of the cave-free ground from single density samples, against the\n");
        out.append("generated (interpolated) cave-free ground; positive = single samples find it higher\n");
        out.append(String.format(Locale.ROOT, "  %d columns: same %.1f %%, within 1 block %.1f %%, within 2 %.1f %%, within 3 %.1f %%; mean %+.2f;"
                        + " more than %d lower %d, more than %d higher %d%n", ground.columns, percent(ground.within(0), ground.columns),
                percent(ground.within(1), ground.columns), percent(ground.within(2), ground.columns), percent(ground.within(3), ground.columns),
                ground.columns == 0 ? 0 : (double) ground.sum / ground.columns, GROUND_RANGE, ground.byDifference[0], GROUND_RANGE,
                ground.byDifference[ground.byDifference.length - 1]));
        out.append("  by difference:");
        for (int d = -GROUND_RANGE; d <= GROUND_RANGE; d++) {
            long n = ground.byDifference[d + GROUND_RANGE + 1];
            if (n > 0) {
                out.append(String.format(Locale.ROOT, " %+d:%d", d, n));
            }
        }
        out.append('\n');

        out.append(String.format(Locale.ROOT, "%nSpeed: one thread, %d squares of %d x %d neighbouring chunks at land spots of seed %d (after a warm-up%n",
                timing.areas(), timing.size(), timing.size(), timing.seed()));
        out.append("square); milliseconds per chunk. Biomes: the square and a ring of chunks around it (the surface step reads the\n");
        out.append("neighbours' biomes), counted per chunk of the square. Structures and features are not included.\n");
        out.append(String.format(Locale.ROOT, "  %-34s", "variant"));
        for (String step : STEPS) {
            out.append(String.format(Locale.ROOT, " %8s", step));
        }
        out.append(String.format(Locale.ROOT, " %8s%n", "chunk"));
        double[][] ms = timing.millis();
        for (int v = 0; v < TIMING_NAMES.length; v++) {
            out.append(String.format(Locale.ROOT, "  %-34s", TIMING_NAMES[v]));
            for (int step = 0; step < STEPS.length; step++) {
                out.append(String.format(Locale.ROOT, " %8.2f", ms[v][step]));
            }
            out.append(String.format(Locale.ROOT, " %8.2f%n", timing.chunk(v)));
        }
        out.append("  the same as medians over the chunks (biomes: the mean above; chunk: that plus the median chunk's other steps),\n");
        out.append("  less moved by the odd slow chunk (garbage collection, the machine doing other work)\n");
        double[][] medians = timing.medians();
        for (int v = 0; v < TIMING_NAMES.length; v++) {
            out.append(String.format(Locale.ROOT, "  %-34s", TIMING_NAMES[v]));
            for (int column = 0; column <= STEPS.length; column++) {
                out.append(String.format(Locale.ROOT, " %8.2f", medians[v][column]));
            }
            out.append('\n');
        }
        double againstVanillaMedian = growth(medians[0][STEPS.length], medians[3][STEPS.length]);
        // Timing variants: 0 Terrains, 1 the hooks making vanilla's decisions, 2 T+vc, 3 vanilla. Step 3: carvers.
        int carvers = 3;
        double hooksMillis = ms[0][carvers] - ms[2][carvers];
        double fixedMillis = ms[1][carvers] - ms[2][carvers];
        double hooksChunk = growth(timing.chunk(0), timing.chunk(2));
        double againstVanilla = growth(timing.chunk(0), timing.chunk(3));
        out.append(String.format(Locale.ROOT, "  phase 3 hooks (Terrains against T+vc): carvers %+.2f ms (%+.1f %%), whole chunk %+.1f %%%n", hooksMillis,
                growth(ms[0][carvers], ms[2][carvers]), hooksChunk));
        out.append(String.format(Locale.ROOT, "    of that: going through the hooks %+.2f ms, the decisions (cave roofs, canyon plans) %+.2f ms%n", fixedMillis,
                hooksMillis - fixedMillis));
        out.append(String.format(Locale.ROOT, "  Terrains against vanilla: whole chunk %+.1f %% (by medians %+.1f %%); biomes %+.1f %%, noise %+.1f %%, surface %+.1f %%,"
                        + " carvers %+.1f %%%n", againstVanilla, againstVanillaMedian, growth(ms[0][0], ms[3][0]), growth(ms[0][1], ms[3][1]),
                growth(ms[0][2], ms[3][2]), growth(ms[0][3], ms[3][3])));
        out.append(String.format(Locale.ROOT, "  canyon plans made while timing: %d, %.2f ms each (in the Terrains carvers time)%n", timing.plans(),
                timing.planMillis()));
        out.append(String.format(Locale.ROOT, "  one call at a time: flatness %.2f microseconds, a ground test sample %.2f microseconds%n",
                timing.flatnessMicros(), timing.groundMicros()));

        out.append("\nTargets\n");
        double fullyFlat = caveRatio(t, FULLY_FLAT);
        target(out, "fully flat land (flatness 0.99+): old-cave openings 0.15-0.35 of vanilla carving's", fullyFlat >= 0.15 && fullyFlat <= 0.35,
                String.format(Locale.ROOT, "%.2f", fullyFlat));
        double notFlat = caveRatio(t, NOT_FLAT);
        target(out, "land that is not flat (flatness 0): old-cave openings at least 0.95 of vanilla carving's", notFlat >= 0.95,
                String.format(Locale.ROOT, "%.2f", notFlat));
        double mountains = caveRatio(t, MOUNTAINS);
        target(out, "mountains: old-cave openings at least 0.95 of vanilla carving's", mountains >= 0.95, String.format(Locale.ROOT, "%.2f", mountains));
        double flooded = perMille(t[TERRAINS].flooded[FLAT], t[TERRAINS].dry[FLAT]);
        double floodedVanilla = perMille(t[TERRAINS_VANILLA_CARVERS].flooded[FLAT], t[TERRAINS_VANILLA_CARVERS].dry[FLAT]);
        target(out, "flat land: flooded carver holes at most 0.4 of vanilla carving's, or under 0.2 per 1000 columns",
                flooded <= 0.4 * floodedVanilla || flooded < 0.2, String.format(Locale.ROOT, "%.3f vs %.3f per 1000", flooded, floodedVanilla));
        long deepTerrains = 0;
        long deepVanilla = 0;
        for (int g = 0; g < FULLY_FLAT; g++) {
            deepTerrains += t[TERRAINS].deepAfter[g] - t[TERRAINS].deepBefore[g];
            deepVanilla += t[TERRAINS_VANILLA_CARVERS].deepAfter[g] - t[TERRAINS_VANILLA_CARVERS].deepBefore[g];
        }
        target(out, "carved space 12+ blocks underground at least 0.95 of vanilla carving's", deepTerrains >= 0.95 * deepVanilla,
                String.format(Locale.ROOT, "%.3f", ratio(deepTerrains, deepVanilla)));
        target(out, "canyons kept as the odds say (within 4 standard deviations)", Math.abs(census.keptTotal - census.expectedKept) <= 4 * sigma + 1,
                String.format(Locale.ROOT, "%d kept, %.1f +- %.1f expected", census.keptTotal, census.expectedKept, sigma));
        target(out, "moved canyons no longer cut the ground (ground test): at least 99 %", census.stillCutting <= 0.01 * census.moved,
                census.stillCutting + " of " + census.moved);
        target(out, "moved canyons, real blocks: openings at most 5 % of vanilla carving's",
                validation.vanillaOpenings[MOVED] > 0 && validation.terrainsOpenings[MOVED] <= 0.05 * validation.vanillaOpenings[MOVED],
                validation.terrainsOpenings[MOVED] + " vs " + validation.vanillaOpenings[MOVED]);
        target(out, "kept and left-alone canyons, real blocks: the same openings as vanilla carving's",
                validation.canyons[KEPT] > 0 && validation.terrainsOpenings[KEPT] == validation.vanillaOpenings[KEPT]
                        && validation.terrainsOpenings[NEAR] == validation.vanillaOpenings[NEAR],
                validation.terrainsOpenings[KEPT] + " vs " + validation.vanillaOpenings[KEPT] + ", " + validation.terrainsOpenings[NEAR] + " vs "
                        + validation.vanillaOpenings[NEAR]);
        target(out, "canyons on land the plans miss: at most 5 % of the canyons that cut the ground on land", missShare <= 0.05,
                String.format(Locale.ROOT, "%.1f %%; %d of %d sampled near the surface open it", 100 * missShare, validation.opening[NEAR],
                        validation.canyons[NEAR]));
        target(out, "plan and ground test agree on which canyons cut the ground", census.mismatches == 0, census.mismatches + " disagree");
        target(out, "flat land (the flat erosion band): no surface lava lakes", lava.points[FLAT] > 0 && lava.kept[FLAT] == 0,
                lava.kept[FLAT] + " of " + lava.points[FLAT]);
        target(out, "fully flat land (flatness 0.99+): no surface lava lakes", lava.points[FULLY_FLAT] > 0 && lava.kept[FULLY_FLAT] == 0,
                lava.kept[FULLY_FLAT] + " of " + lava.points[FULLY_FLAT]);
        target(out, "mountains: 45-55 % of surface lava lakes kept", lava.share(MOUNTAINS) >= 0.45 && lava.share(MOUNTAINS) <= 0.55,
                String.format(Locale.ROOT, "%.1f %%", 100 * lava.share(MOUNTAINS)));
        target(out, "land that is not flat (flatness 0): 45-55 % of surface lava lakes kept", lava.share(NOT_FLAT) >= 0.45 && lava.share(NOT_FLAT) <= 0.55,
                String.format(Locale.ROOT, "%.1f %%", 100 * lava.share(NOT_FLAT)));
        target(out, "whole chunk (biomes, noise, surface, carvers) at most 10 % slower than vanilla's, by means and by medians",
                againstVanilla <= 10 && againstVanillaMedian <= 10,
                String.format(Locale.ROOT, "means %+.1f %%, medians %+.1f %%", againstVanilla, againstVanillaMedian));
        out.append(String.format(Locale.ROOT, "  info  phase 3 hooks alone: whole chunk %+.1f %% (carvers %+.2f ms per chunk)%n", hooksChunk, hooksMillis));
        return out.toString();
    }

    private interface Counts {
        long[] of(Tally tally);
    }

    private static String three(Tally[] t, Counts counts, int group, boolean vanillaToo) {
        return String.format(Locale.ROOT, "%8.2f %5.2f %7s", perMille(counts.of(t[TERRAINS])[group], t[TERRAINS].dry[group]),
                perMille(counts.of(t[TERRAINS_VANILLA_CARVERS])[group], t[TERRAINS_VANILLA_CARVERS].dry[group]),
                vanillaToo ? String.format(Locale.ROOT, "%.2f", perMille(counts.of(t[VANILLA])[group], t[VANILLA].dry[group])) : "-");
    }

    private static double caveRatio(Tally[] t, int group) {
        return ratio(perMille(t[TERRAINS].caveOpenings[group], t[TERRAINS].dry[group]),
                perMille(t[TERRAINS_VANILLA_CARVERS].caveOpenings[group], t[TERRAINS_VANILLA_CARVERS].dry[group]));
    }

    private static double perMille(long count, long total) {
        return total == 0 ? 0 : 1000.0 * count / total;
    }

    private static double percent(long count, long total) {
        return total == 0 ? 0 : 100.0 * count / total;
    }

    private static double ratio(double value, double reference) {
        return reference == 0 ? Double.NaN : value / reference;
    }

    private static double growth(double value, double reference) {
        return reference == 0 ? Double.NaN : 100 * (value / reference - 1);
    }

    private static void target(StringBuilder out, String what, boolean met, String detail) {
        out.append(met ? "  PASS  " : "  MISS  ").append(what).append("  [").append(detail).append("]\n");
    }
}

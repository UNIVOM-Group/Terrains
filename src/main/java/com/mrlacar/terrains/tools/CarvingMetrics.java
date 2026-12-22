package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.OpenSky;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.crater.CraterField;
import com.mrlacar.terrains.worldgen.desert.DesertField;
import com.mrlacar.terrains.worldgen.glacier.GlacierField;
import com.mrlacar.terrains.worldgen.island.IslandField;
import com.mrlacar.terrains.worldgen.karst.KarstField;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

final class CarvingMetrics {
    private static final int OPENING_DROP = 2;
    private static final int DEEP = 12;
    private static final int PATCH_CHUNKS = 3;
    private static final int GRID = 4;
    private static final int NONE = GeneratorProbe.NONE;
    private static final float FULLY_FLAT_FROM = 0.99f;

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

    private static final int SEA = 3;
    private static final String[] PLACE_NAMES = {"mountains", "hills, plateaus", "flat land", "sea floor"};
    private static final String[] FLATNESS_CLASSES = {"fully flat (0.99+)", "partly flat", "not flat (0)"};
    private static final int KEPT = 0;
    private static final int MOVED = 1;
    private static final int NEAR = 2;
    private static final int NEAR_SURFACE = 8;

    private static final String[] TIMING_NAMES = {"Terrains", "T, hooks with vanilla's decisions", "T+vc", "vanilla"};
    private static final String[] STEPS = {"biomes", "noise", "surface", "carvers", "features"};
    private static final int TIMED_AREAS = 4;
    private static final int COST_PLACES = 120;
    private static final int COST_WARM = 24;
    private static final int COST_THREADS = 8;
    private static final int COST_STARTS = 19;
    private static final int COST_RADIUS = 1200;
    private static final int FEATURE_LINES = 14;
    private static final int SKY_AREAS = 6;

    private static final int LAVA_POINTS = 40_000;
    private static final int LAVA_RADIUS = 20_000;
    private static final int GROUND_RANGE = 8;
    private static final int GROUND_SEARCH = 24;
    private static final int MEMO_COLUMNS = 10_000;
    private static final int MEMO_HEIGHTS = 4;

    private CarvingMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, boolean quick, Consumer<String> progress) {
        ChunkGenerator terrainsGenerator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL)
                .createWorldDimensions().overworld();
        ChunkGenerator vanillaGenerator = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        int patches = 720;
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
            Land land = Land.terrains(access, terrains.probe(), seed);
            perSeed[s] = openings(terrains, vanilla, land, seed, patches, label, progress);
            for (int v = 0; v < VARIANTS; v++) {
                total[v].add(perSeed[s][v]);
            }
            Census seedCensus = census(terrains, censusRadius, label, progress);
            census.add(seedCensus);
            progress.accept(label + ": canyons with real blocks");
            validation.add(validate(terrains, seedCensus.samples(samplesPerSeed, 4 * samplesPerSeed)));
            progress.accept(label + ": lava lakes and ground test");
            lava.add(lava(terrains, land, seed));
            ground.add(ground(access, terrains, seed, groundChunks));
            ground.memoPoints += (1L + MEMO_HEIGHTS) * MEMO_COLUMNS;
            ground.memoDiffers += memoDiffers(access, terrains, seed);
        }
        progress.accept("timing (one thread)");
        Timing timing = timing(access, terrainsGenerator, vanillaGenerator, heights, seeds[0], quick ? 8 : 12);
        return report(seeds, patches, censusRadius, total, perSeed, census, validation, lava, ground, timing);
    }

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

    private static boolean opened(ChunkSampler.Columns before, ChunkSampler.Columns after, int index) {
        int ground = after.ground()[index];
        return after.wet(index) || ground == NONE || ground <= before.ground()[index] - OPENING_DROP;
    }

    private static Tally[] openings(CarvedChunks terrains, CarvedChunks vanilla, Land land, long seed, int count, String label,
                                    Consumer<String> progress) {
        int[][] patches = TerrainMetrics.patchChunks(terrains.probe(), seed, count);
        TerrainOpenings.World world = terrains.openings();
        Land vanillaLand = Land.vanilla(vanilla.probe());
        Tally[] result = Tally.variants();
        Parallel.forEachRow(patches.length, p -> {
            Tally[] local = Tally.variants();
            CarvedChunks.Starts terrainsStarts = terrains.starts();
            CarvedChunks.Starts vanillaStarts = vanilla.starts();
            for (int dz = 0; dz < PATCH_CHUNKS; dz++) {
                for (int dx = 0; dx < PATCH_CHUNKS; dx++) {
                    int chunkX = patches[p][0] + dx;
                    int chunkZ = patches[p][1] + dz;
                    int[] terrainsGroups = groups(land, world, chunkX, chunkZ);
                    measure(terrains, terrainsStarts, CarvedChunks.Carving.HOOKED, chunkX, chunkZ, terrainsGroups, local[TERRAINS]);
                    measure(terrains, terrainsStarts, CarvedChunks.Carving.DIRECT, chunkX, chunkZ, terrainsGroups,
                            local[TERRAINS_VANILLA_CARVERS]);
                    measure(vanilla, vanillaStarts, CarvedChunks.Carving.DIRECT, chunkX, chunkZ, groups(vanillaLand, null, chunkX, chunkZ),
                            local[VANILLA]);
                }
            }
            for (int v = 0; v < VARIANTS; v++) {
                result[v].add(local[v]);
            }
        }, percent -> progress.accept(label + ": surface openings " + percent + "%"));
        return result;
    }

    private static int[] groups(Land land, @Nullable TerrainOpenings.World world, int chunkX, int chunkZ) {
        int[] groups = new int[512];
        for (int cellZ = 0; cellZ < 16; cellZ += GRID) {
            for (int cellX = 0; cellX < 16; cellX += GRID) {
                int x = chunkX * 16 + cellX + GRID / 2;
                int z = chunkZ * 16 + cellZ + GRID / 2;
                int band = group(land, x, z);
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

    private record Sample(long order, long start, TerrainOpenings.Outcome outcome, int place, long[] chunks) {
    }

    private static final class Census {
        long startChunks;
        long canyons;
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
        long nearSurface;
        long nearSurfaceLand;
        long plans;
        long planNanos;
        final long[] drawn = new long[3];
        final long[] demoted = new long[3];
        final long[] belowFloor = new long[3];
        final IntArrayList[] heights = {new IntArrayList(), new IntArrayList(), new IntArrayList()};
        final IntArrayList[] bottoms = {new IntArrayList(), new IntArrayList(), new IntArrayList()};
        final IntArrayList shrunkHeights = new IntArrayList();
        final IntArrayList shrunkBottoms = new IntArrayList();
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
            for (int i = 0; i < 3; i++) {
                drawn[i] += other.drawn[i];
                demoted[i] += other.demoted[i];
                belowFloor[i] += other.belowFloor[i];
                heights[i].addAll(other.heights[i]);
                bottoms[i].addAll(other.bottoms[i]);
            }
            shrunkHeights.addAll(other.shrunkHeights);
            shrunkBottoms.addAll(other.shrunkBottoms);
            plans += other.plans;
            planNanos += other.planNanos;
            found.addAll(other.found);
        }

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
                    List<BlockPos> cuts = world.cuts(plan.shaped(), started.config(), genDepth, 0);
                    local.canyons++;
                    local.drawn[plan.drawn().ordinal()]++;
                    TerrainOpenings.Extent extent = TerrainOpenings.extent(plan.carved(), started.config(), genDepth);
                    if (plan.size() != plan.drawn()) {
                        local.demoted[plan.drawn().ordinal()]++;
                    } else if (plan.size() == TerrainOpenings.Size.DEEP && plan.outcome() == TerrainOpenings.Outcome.MOVED) {
                        local.shrunkHeights.add(extent.height());
                        local.shrunkBottoms.add(extent.bottom());
                    } else {
                        local.heights[plan.size().ordinal()].add(extent.height());
                        local.bottoms[plan.size().ordinal()].add(extent.bottom());
                    }
                    if (extent.bottom() < TerrainOpenings.CANYON_FLOOR) {
                        local.belowFloor[plan.size().ordinal()]++;
                    }
                    boolean cutting = plan.outcome() != TerrainOpenings.Outcome.UNDERGROUND;
                    if (cutting == cuts.isEmpty()) {
                        local.mismatches++;
                    }
                    long order = HashCommon.mix(start.toLong() * 31 + salt);
                    if (!cutting) {
                        List<BlockPos> near = world.cuts(plan.shaped(), started.config(), genDepth, -NEAR_SURFACE);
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
                        if (!world.cuts(plan.carved(), started.config(), genDepth, 0).isEmpty()) {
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

    private static int group(Land land, int x, int z) {
        DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, 0, z);
        return land.continentalness(point) < land.inlandFrom() ? COAST : TerrainMetrics.band(land.erosion(point));
    }

    private static int kind(TerrainOpenings.Outcome outcome) {
        return switch (outcome) {
            case KEPT -> KEPT;
            case MOVED -> MOVED;
            case UNDERGROUND -> NEAR;
        };
    }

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

    private static final class Validation {
        final long[] canyons = new long[3];
        final long[] chunks = new long[3];
        final long[] unmovedOpenings = new long[3];
        final long[] terrainsOpenings = new long[3];
        final long[] opening = new long[3];

        synchronized void add(int kind, int chunkCount, long vanilla, long terrains) {
            canyons[kind]++;
            chunks[kind] += chunkCount;
            unmovedOpenings[kind] += vanilla;
            terrainsOpenings[kind] += terrains;
            if (vanilla > 0) {
                opening[kind]++;
            }
        }

        synchronized void add(Validation other) {
            for (int k = 0; k < 3; k++) {
                canyons[k] += other.canyons[k];
                chunks[k] += other.chunks[k];
                unmovedOpenings[k] += other.unmovedOpenings[k];
                terrainsOpenings[k] += other.terrainsOpenings[k];
                opening[k] += other.opening[k];
            }
        }
    }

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
                vanilla += canyonOpenings(chunks, starts, CarvedChunks.Carving.UNMOVED, sample.start(), chunkX, chunkZ);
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

    private static Lava lava(CarvedChunks chunks, Land land, long seed) {
        TerrainOpenings.World world = chunks.openings();
        GeneratorProbe probe = chunks.probe();
        SplittableRandom random = new SplittableRandom(seed ^ 0x1A7A_1A7EL);
        int[] xs = new int[LAVA_POINTS];
        int[] zs = new int[LAVA_POINTS];
        for (int i = 0; i < LAVA_POINTS; i++) {
            xs[i] = random.nextInt(-LAVA_RADIUS, LAVA_RADIUS);
            zs[i] = random.nextInt(-LAVA_RADIUS, LAVA_RADIUS);
        }
        int[] results = IntStream.range(0, LAVA_POINTS).parallel().map(i -> {
            if (probe.continentalness(xs[i], zs[i]) < TerrainMetrics.OCEAN_BELOW) {
                return -1;
            }
            int band = group(land, xs[i], zs[i]);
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

    private static final class Ground {
        long memoPoints;
        long memoDiffers;
        long columns;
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

    private static long memoDiffers(RegistryAccess access, CarvedChunks chunks, long seed) {
        TerrainOpenings.World world = chunks.openings();
        NoiseGeneratorSettings settings = chunks.probe().generator().generatorSettings().value();
        DensityFunction ground = Densities.wired(access, settings, Densities.decode(access, "\"terrains:overworld/sloped_cheese\""), seed);
        DensityFunction flatness = Densities.wired(access, settings, Densities.decode(access, "\"terrains:overworld/flatness\""), seed);
        return IntStream.range(0, MEMO_COLUMNS).parallel().mapToLong(i -> {
            SplittableRandom random = new SplittableRandom(seed ^ (i + 1) * 0x9E3779B97F4A7C15L);
            int x = random.nextInt(-20_000, 20_000);
            int z = random.nextInt(-20_000, 20_000);
            float plain = (float) Mth.clamp(flatness.compute(new DensityFunction.SinglePointContext(x, 0, z)), 0, 1);
            long differ = world.flatness(x, z) == plain ? 0 : 1;
            for (int k = 0; k < MEMO_HEIGHTS; k++) {
                int y = random.nextInt(30, 150);
                boolean solid = ground.compute(new DensityFunction.SinglePointContext(x, y, z)) > 0;
                differ += world.groundTop(x, z, y, y) == y == solid ? 0 : 1;
            }
            return differ;
        }).sum();
    }

    private record Timing(long seed, int size, int areas, double[][] millis, double[][] medians, long plans, double planMillis,
                          double flatnessMicros, double groundMicros, List<String> features, Sites sites, SkyCheck sky) {
        double chunk(int variant) {
            double sum = 0;
            for (double step : millis[variant]) {
                sum += step;
            }
            return sum;
        }
    }

    private static Timing timing(RegistryAccess access, ChunkGenerator terrainsGenerator, ChunkGenerator vanillaGenerator,
                                 LevelHeightAccessor heights, long seed, int size) {
        CarvedChunks terrains = new CarvedChunks(GeneratorProbe.create("Terrains Default", terrainsGenerator, access, seed, heights),
                access, seed, heights);
        CarvedChunks vanilla = new CarvedChunks(GeneratorProbe.create("vanilla Default", vanillaGenerator, access, seed, heights),
                access, seed, heights);
        CarvedChunks[] generators = {terrains, terrains, terrains, vanilla};
        CarvedChunks.Carving[] carvings = {CarvedChunks.Carving.HOOKED, CarvedChunks.Carving.VANILLA_DECISIONS, CarvedChunks.Carving.DIRECT,
                CarvedChunks.Carving.DIRECT};
        Decorator[] decorators = {new Decorator(terrainsGenerator, access), new Decorator(terrainsGenerator, access),
                new Decorator(terrainsGenerator, access), new Decorator(vanillaGenerator, access)};
        SkyCheck sky = skyCheck(terrains, seed, SKY_AREAS, size / 2);
        int[][] spots = TerrainMetrics.patchChunks(terrains.probe(), seed ^ 0x71AE_5EEDL, TIMED_AREAS + 1);
        timeArea(generators, carvings, decorators, access, seed, spots[TIMED_AREAS], size, null, null, 0);
        TerrainOpenings.World world = terrains.openings();
        long plansBefore = world.plansMade();
        long nanosBefore = world.planNanos();
        long[][] nanos = new long[TIMING_NAMES.length][STEPS.length];
        int areas = TIMED_AREAS;
        int chunks = areas * size * size;
        for (Decorator decorator : decorators) {
            decorator.timeFeatures(true);
        }
        long[][][] perChunk = new long[TIMING_NAMES.length][STEPS.length][chunks];
        Sites sites = new Sites(terrains.probe().random());
        for (int area = 0; area < areas; area++) {
            sites.warm(spots[area], size);
            timeArea(generators, carvings, decorators, access, seed, spots[area], size, nanos, perChunk, area * size * size);
        }
        double[][] millis = new double[TIMING_NAMES.length][STEPS.length];
        double[][] medians = new double[TIMING_NAMES.length][STEPS.length + 1];
        for (int v = 0; v < TIMING_NAMES.length; v++) {
            for (int step = 0; step < STEPS.length; step++) {
                millis[v][step] = nanos[v][step] / 1e6 / chunks;
                medians[v][step] = median(perChunk[v][step]) / 1e6;
            }
            long[] totals = new long[chunks];
            for (int i = 0; i < chunks; i++) {
                for (int step = 0; step < STEPS.length; step++) {
                    totals[i] += perChunk[v][step][i];
                }
            }
            medians[v][STEPS.length] = median(totals) / 1e6;
        }
        long plans = world.plansMade() - plansBefore;
        double planMillis = plans == 0 ? 0 : (world.planNanos() - nanosBefore) / 1e6 / plans;
        SplittableRandom random = new SplittableRandom(seed);
        long begin = System.nanoTime();
        for (int i = 0; i < 20_000; i++) {
            int[] spot = spots[i % areas];
            world.flatness(spot[0] * 16 + random.nextInt(-16 * size, 16 * size), spot[1] * 16 + random.nextInt(-16 * size, 16 * size));
        }
        double flatnessMicros = (System.nanoTime() - begin) / 1e3 / 20_000;
        begin = System.nanoTime();
        for (int i = 0; i < 20_000; i++) {
            int y = random.nextInt(0, 120);
            int[] spot = spots[i % areas];
            world.groundTop(spot[0] * 16 + random.nextInt(-16 * size, 16 * size), spot[1] * 16 + random.nextInt(-16 * size, 16 * size), y, y);
        }
        double groundMicros = (System.nanoTime() - begin) / 1e3 / 20_000;
        return new Timing(seed, size, areas, millis, medians, plans, planMillis, flatnessMicros, groundMicros,
                featureLines(decorators[0].timings(), decorators[3].timings(), chunks), sites, sky);
    }

    static String cost(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        LandformChecks checks = new LandformChecks();
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator[] decorators = {new Decorator(terrains, access), new Decorator(vanilla, access)};
        double[][][] times = new double[2][COST_PLACES * seeds.length][];
        double surveys = 0;
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            CarvedChunks[] chunks = {new CarvedChunks(GeneratorProbe.create("Terrains Default", terrains, access, seed, heights), access, seed, heights),
                    new CarvedChunks(GeneratorProbe.create("vanilla Default", vanilla, access, seed, heights), access, seed, heights)};
            int[][] places = costPlaces(chunks, seed, COST_WARM + COST_PLACES);
            Sites[] sites = new Sites[places.length];
            inWorkers(places.length, i -> {
                sites[i] = new Sites(chunks[0].probe().random());
                sites[i].warm(places[i], 1);
            });
            for (Sites site : sites) {
                surveys += site.perChunk() / sites.length / seeds.length;
            }
            progress.accept("seed " + seed + ": " + places.length + " places chosen");
            inWorkers(COST_WARM, i -> {
                for (int v = 0; v < 2; v++) {
                    costAt(chunks[v], decorators[v], access, seed, places[i]);
                }
            });
            if (s == 0) {
                for (Decorator decorator : decorators) {
                    decorator.timeFeatures(true);
                }
            }
            int from = s * COST_PLACES;
            inWorkers(COST_PLACES, i -> {
                for (int k = 0; k < 2; k++) {
                    int v = (i + k) % 2;
                    times[v][from + i] = costAt(chunks[v], decorators[v], access, seed, places[COST_WARM + i]);
                }
            });
            checks.info("seed %d: %s", seed, costLine(times, from, from + COST_PLACES, surveys));
            progress.accept("seed " + seed + " timed");
        }
        int places = COST_PLACES * seeds.length;
        double growth = growth(mean(times[0], 0, places, -1) + surveys, mean(times[1], 0, places, -1));
        checks.check(growth <= 5, "a whole chunk costs at most 5 %% more than in vanilla: %s", costLine(times, 0, places, surveys));
        for (int step = 0; step < STEPS.length; step++) {
            checks.detail("%-9s %7.2f ms against %7.2f", STEPS[step], mean(times[0], 0, places, step), mean(times[1], 0, places, step));
        }
        checks.detail("site surveys spread over their chunks %.4f ms", surveys);
        featureLines(decorators[0].timings(), decorators[1].timings(), places).forEach(line -> checks.detail("%s", line));
        return checks.report("Terrains chunk cost against vanilla (land places that both worlds share, 3 x 3 chunks each, " + COST_THREADS
                + " threads; canyon and cavern plans shared out over the chunks that use them)", start);
    }

    private static int[][] costPlaces(CarvedChunks[] chunks, long seed, int count) {
        SplittableRandom random = new SplittableRandom(seed ^ 0xC057_5EEDL);
        List<int[]> places = new ArrayList<>();
        while (places.size() < count) {
            int[] place = {random.nextInt(-COST_RADIUS, COST_RADIUS), random.nextInt(-COST_RADIUS, COST_RADIUS)};
            boolean land = true;
            for (CarvedChunks side : chunks) {
                land &= side.probe().continentalness(place[0] * 16 + 8, place[1] * 16 + 8) >= TerrainMetrics.OCEAN_BELOW;
            }
            if (land) {
                places.add(place);
            }
        }
        return places.toArray(new int[0][]);
    }

    private static void inWorkers(int count, IntConsumer job) {
        ForkJoinPool pool = new ForkJoinPool(COST_THREADS);
        try {
            pool.submit(() -> IntStream.range(0, count).parallel().forEach(job)).get();
        } catch (InterruptedException | ExecutionException e) {
            throw new IllegalStateException(e);
        } finally {
            pool.shutdown();
        }
    }

    private static double[] costAt(CarvedChunks chunks, Decorator decorator, RegistryAccess access, long seed, int[] place) {
        double[] millis = new double[STEPS.length];
        CarvedChunks.Starts starts = chunks.starts();
        for (int i = 0; i < COST_STARTS * COST_STARTS; i++) {
            starts.carvers(new ChunkPos(place[0] + i % COST_STARTS - COST_STARTS / 2, place[1] + i / COST_STARTS - COST_STARTS / 2));
        }
        Map<Long, CarvedChunks.Chunk> region = new HashMap<>();
        Map<Long, ProtoChunk> protos = new HashMap<>();
        for (int i = 0; i < 9; i++) {
            int x = place[0] + i % 3 - 1;
            int z = place[1] + i / 3 - 1;
            long begin = System.nanoTime();
            CarvedChunks.Chunk chunk = chunks.biomes(x, z);
            millis[0] += (System.nanoTime() - begin) / 9.0e6;
            region.put(ChunkPos.asLong(x, z), chunk);
            protos.put(ChunkPos.asLong(x, z), chunk.chunk());
        }
        Map<Long, CarvedChunks.Chunk> known = new HashMap<>(region);
        for (int i = 0; i < 25; i++) {
            int x = place[0] + i % 5 - 2;
            int z = place[1] + i / 5 - 2;
            known.computeIfAbsent(ChunkPos.asLong(x, z), key -> chunks.biomes(x, z));
        }
        for (CarvedChunks.Chunk chunk : region.values()) {
            long begin = System.nanoTime();
            chunks.fill(chunk);
            long filled = System.nanoTime();
            chunks.surface(chunk, known);
            millis[1] += (filled - begin) / 9.0e6;
            millis[2] += (System.nanoTime() - filled) / 9.0e6;
        }
        CarvedChunks.Carving carving = chunks.sessionAttached(region.values().iterator().next()) ? CarvedChunks.Carving.HOOKED : CarvedChunks.Carving.DIRECT;
        long plans = 0;
        for (CarvedChunks.Chunk chunk : region.values()) {
            ChunkPos at = chunk.chunk().getPos();
            for (int k = 1; k >= -1; k -= 2) {
                CarvedChunks.Chunk empty = chunks.biomes(at.x, at.z);
                long begin = System.nanoTime();
                chunks.carve(empty, starts, carving, CarvedChunks.ALL);
                plans += k * (System.nanoTime() - begin);
            }
        }
        millis[3] = Math.max(0, plans) / 1.0e6 / (COST_STARTS * COST_STARTS);
        for (CarvedChunks.Chunk chunk : region.values()) {
            long begin = System.nanoTime();
            chunks.carve(chunk, starts, carving, CarvedChunks.ALL);
            millis[3] += (System.nanoTime() - begin) / 9.0e6;
        }
        for (ProtoChunk chunk : protos.values()) {
            chunk.setStatus(ChunkStatus.CARVERS);
            Heightmap.primeHeightmaps(chunk, ChunkStatus.POST_FEATURES);
        }
        RegionLevel level = new RegionLevel(protos, access, chunks.probe().generator(), chunks.probe().random(), seed);
        long begin = System.nanoTime();
        decorator.decorate(level, protos.get(ChunkPos.asLong(place[0], place[1])));
        millis[4] = (System.nanoTime() - begin) / 1.0e6;
        return millis;
    }

    private static double mean(double[][] times, int from, int to, int step) {
        double sum = 0;
        for (int i = from; i < to; i++) {
            sum += step < 0 ? Arrays.stream(times[i]).sum() : times[i][step];
        }
        return sum / (to - from);
    }

    private static String costLine(double[][][] times, int from, int to, double surveys) {
        double own = mean(times[0], from, to, -1) + surveys;
        double other = mean(times[1], from, to, -1);
        double spread = 0;
        for (int i = from; i < to; i++) {
            double more = Arrays.stream(times[0][i]).sum() + surveys - Arrays.stream(times[1][i]).sum();
            spread += (more - own + other) * (more - own + other);
        }
        double error = Math.sqrt(spread / (to - from - 1) / (to - from));
        return String.format(Locale.ROOT, "%+.1f %% +- %.1f (%.2f ms against %.2f, %d places)", growth(own, other), 100 * error / other, own, other, to - from);
    }

    private record SkyCheck(int chunks, long blocks, long differing, long marks, long markDifferences) {
    }

    private static SkyCheck skyCheck(CarvedChunks terrains, long seed, int areas, int size) {
        int[][] spots = TerrainMetrics.patchChunks(terrains.probe(), seed ^ 0x05E7_5C1EL, areas);
        int chunks = 0;
        long differing = 0;
        long marks = 0;
        long markDifferences = 0;
        try {
            for (int[] spot : spots) {
                OpenSky.enable(false);
                Map<Long, CarvedChunks.Chunk> closed = skyArea(terrains, spot, size);
                OpenSky.enable(true);
                Map<Long, CarvedChunks.Chunk> open = skyArea(terrains, spot, size);
                for (Map.Entry<Long, CarvedChunks.Chunk> entry : closed.entrySet()) {
                    ProtoChunk before = entry.getValue().chunk();
                    ProtoChunk after = open.get(entry.getKey()).chunk();
                    differing += CarvedChunks.differences(before, after);
                    ShortList[] first = before.getPostProcessing();
                    ShortList[] second = after.getPostProcessing();
                    for (int s = 0; s < first.length; s++) {
                        marks += first[s] == null ? 0 : first[s].size();
                        if (!Objects.equals(first[s], second[s])) {
                            markDifferences++;
                        }
                    }
                    chunks++;
                }
            }
        } finally {
            OpenSky.enable(true);
        }
        return new SkyCheck(chunks, (long) chunks * 256 * terrains.heights().getHeight(), differing, marks, markDifferences);
    }

    private static Map<Long, CarvedChunks.Chunk> skyArea(CarvedChunks terrains, int[] spot, int size) {
        int x0 = spot[0] - size / 2;
        int z0 = spot[1] - size / 2;
        CarvedChunks.Starts starts = terrains.starts();
        Map<Long, CarvedChunks.Chunk> region = new HashMap<>();
        for (int dz = -1; dz <= size; dz++) {
            for (int dx = -1; dx <= size; dx++) {
                region.put(ChunkPos.asLong(x0 + dx, z0 + dz), terrains.biomes(x0 + dx, z0 + dz));
            }
        }
        Map<Long, CarvedChunks.Chunk> inner = new HashMap<>();
        for (int dz = 0; dz < size; dz++) {
            for (int dx = 0; dx < size; dx++) {
                long key = ChunkPos.asLong(x0 + dx, z0 + dz);
                CarvedChunks.Chunk chunk = region.get(key);
                terrains.fill(chunk);
                terrains.surface(chunk, region);
                terrains.carve(chunk, starts, CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
                inner.put(key, chunk);
            }
        }
        return inner;
    }

    private static final class Sites {
        private final List<Site> kinds = new ArrayList<>();
        private final long[] nanos;
        private final int[] cells;

        Sites(RandomState random) {
            VolcanoField volcanoes = VolcanoField.find(random.getOrCreateNoise(VolcanoField.NOISE));
            if (volcanoes != null) {
                kinds.add(new Site("volcano", VolcanoField.CELL, 1, volcanoes::volcanoInCell));
            }
            DesertField desert = DesertField.find(random.getOrCreateNoise(DesertField.NOISE));
            if (desert != null) {
                kinds.add(new Site("canyon", DesertField.CANYON_CELL, 1, desert::canyonInCell));
                kinds.add(new Site("oasis", DesertField.OASIS_CELL, 1, desert::oasisInCell));
            }
            KarstField karst = KarstField.find(random);
            if (karst != null) {
                kinds.add(new Site("karst sinkhole", KarstField.PIT_CELL, 1, karst::pitInCell));
            }
            GlacierField glaciers = GlacierField.find(random);
            if (glaciers != null) {
                kinds.add(new Site("glacier", GlacierField.CELL, 2, glaciers::glacierInCell));
            }
            IslandField islands = IslandField.find(random);
            if (islands != null) {
                kinds.add(new Site("islands", IslandField.CELL, 0, islands::groupInCell));
            }
            CraterField craters = CraterField.find(random);
            if (craters != null) {
                kinds.add(new Site("crater", CraterField.CELL, 0, craters::craterInCell));
            }
            this.nanos = new long[kinds.size()];
            this.cells = new int[kinds.size()];
        }

        void warm(int[] spot, int size) {
            int minX = (spot[0] - size / 2 - 1) * 16;
            int minZ = (spot[1] - size / 2 - 1) * 16;
            int maxX = minX + (size + 2) * 16 - 1;
            int maxZ = minZ + (size + 2) * 16 - 1;
            for (int kind = 0; kind < kinds.size(); kind++) {
                Site site = kinds.get(kind);
                int cell = site.cell();
                for (int cz = Math.floorDiv(minZ, cell) - site.reach(); cz <= Math.floorDiv(maxZ, cell) + site.reach(); cz++) {
                    for (int cx = Math.floorDiv(minX, cell) - site.reach(); cx <= Math.floorDiv(maxX, cell) + site.reach(); cx++) {
                        long begin = System.nanoTime();
                        site.survey().at(cx, cz);
                        nanos[kind] += System.nanoTime() - begin;
                        cells[kind]++;
                    }
                }
            }
        }

        double perCell(int kind) {
            return cells[kind] == 0 ? 0 : nanos[kind] / 1e6 / cells[kind];
        }

        double perChunk(int kind) {
            double chunks = kinds.get(kind).cell() / 16.0;
            return perCell(kind) / (chunks * chunks);
        }

        double perChunk() {
            double sum = 0;
            for (int kind = 0; kind < kinds.size(); kind++) {
                sum += perChunk(kind);
            }
            return sum;
        }

        String line() {
            StringBuilder line = new StringBuilder();
            for (int kind = 0; kind < kinds.size(); kind++) {
                line.append(line.isEmpty() ? "" : ", ").append(String.format(Locale.ROOT, "%s %.1f ms a cell", kinds.get(kind).name(), perCell(kind)));
            }
            return line.toString();
        }
    }

    private record Site(String name, int cell, int reach, CellSurvey survey) {
    }

    @FunctionalInterface
    private interface CellSurvey {
        void at(int cellX, int cellZ);
    }

    private static List<String> featureLines(Map<String, Long> terrains, Map<String, Long> vanilla, int chunks) {
        Map<String, Long> names = new HashMap<>();
        terrains.forEach((name, nanos) -> names.merge(name, nanos, Math::max));
        vanilla.forEach((name, nanos) -> names.merge(name, nanos, Math::max));
        List<String> order = new ArrayList<>(names.keySet());
        order.sort(Comparator.comparingLong((String name) -> Math.abs(terrains.getOrDefault(name, 0L) - vanilla.getOrDefault(name, 0L))).reversed());
        List<String> lines = new ArrayList<>();
        long terrainsTotal = terrains.values().stream().mapToLong(Long::longValue).sum();
        long vanillaTotal = vanilla.values().stream().mapToLong(Long::longValue).sum();
        lines.add(String.format(Locale.ROOT, "  %-44s %8.3f %8.3f %+8.3f", "all features", terrainsTotal / 1e6 / chunks, vanillaTotal / 1e6 / chunks,
                (terrainsTotal - vanillaTotal) / 1e6 / chunks));
        for (int i = 0; i < Math.min(FEATURE_LINES, order.size()); i++) {
            String name = order.get(i);
            long t = terrains.getOrDefault(name, 0L);
            long v = vanilla.getOrDefault(name, 0L);
            lines.add(String.format(Locale.ROOT, "  %-44s %8.3f %8.3f %+8.3f", name, t / 1e6 / chunks, v / 1e6 / chunks, (t - v) / 1e6 / chunks));
        }
        return lines;
    }

    private static int percentile(IntArrayList values, double fraction) {
        if (values.isEmpty()) {
            return 0;
        }
        int[] sorted = values.toIntArray();
        Arrays.sort(sorted);
        return sorted[Math.min(sorted.length - 1, (int) Math.floor(fraction * (sorted.length - 1) + 0.5))];
    }

    private static double median(long[] values) {
        long[] sorted = values.clone();
        Arrays.sort(sorted);
        int n = sorted.length;
        return n == 0 ? Double.NaN : n % 2 == 1 ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;
    }

    private static void timeArea(CarvedChunks[] generators, CarvedChunks.Carving[] carvings, Decorator[] decorators, RegistryAccess access,
                                 long seed, int[] spot, int size, @Nullable long[][] nanos, @Nullable long[][][] perChunk, int offset) {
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
            regions.add(new HashMap<>());
        }
        int index = 0;
        for (int dz = -1; dz <= size; dz++) {
            for (int dx = -1; dx <= size; dx++) {
                long key = ChunkPos.asLong(x0 + dx, z0 + dz);
                boolean timed = dx >= 0 && dz >= 0 && dx < size && dz < size;
                int first = index++ % variants;
                for (int k = 0; k < variants; k++) {
                    int v = (first + k) % variants;
                    long begin = System.nanoTime();
                    regions.get(v).put(key, generators[v].biomes(x0 + dx, z0 + dz));
                    long spent = System.nanoTime() - begin;
                    if (timed && nanos != null && perChunk != null) {
                        nanos[v][0] += spent;
                        perChunk[v][0][offset + dz * size + dx] = spent;
                    }
                }
            }
        }
        index = 0;
        for (int dz = -1; dz <= size; dz++) {
            for (int dx = -1; dx <= size; dx++) {
                long key = ChunkPos.asLong(x0 + dx, z0 + dz);
                boolean timed = dx >= 0 && dz >= 0 && dx < size && dz < size;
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
                    if (timed && nanos != null && perChunk != null) {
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
        List<RegionLevel> levels = new ArrayList<>();
        for (int v = 0; v < variants; v++) {
            Map<Long, ProtoChunk> protos = new HashMap<>();
            for (Map.Entry<Long, CarvedChunks.Chunk> entry : regions.get(v).entrySet()) {
                ProtoChunk target = entry.getValue().chunk();
                target.setStatus(ChunkStatus.CARVERS);
                Heightmap.primeHeightmaps(target, ChunkStatus.POST_FEATURES);
                protos.put(entry.getKey(), target);
            }
            levels.add(new RegionLevel(protos, access, generators[v].probe().generator(), generators[v].probe().random(), seed));
        }
        index = 0;
        for (int dz = 0; dz < size; dz++) {
            for (int dx = 0; dx < size; dx++) {
                long key = ChunkPos.asLong(x0 + dx, z0 + dz);
                int first = index++ % variants;
                for (int k = 0; k < variants; k++) {
                    int v = (first + k) % variants;
                    ProtoChunk target = regions.get(v).get(key).chunk();
                    long begin = System.nanoTime();
                    decorators[v].decorate(levels.get(v), target);
                    long spent = System.nanoTime() - begin;
                    if (nanos != null && perChunk != null) {
                        nanos[v][4] += spent;
                        perChunk[v][4][offset + dz * size + dx] = spent;
                    }
                }
            }
        }
    }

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
        out.append("erosion band (the T+vc and Terrains columns by the terrain's own erosion, vanilla by its climate) and by Terrains flatness.\n");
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
        long drawnTotal = census.drawn[0] + census.drawn[1] + census.drawn[2];
        out.append(String.format(Locale.ROOT, "  sizes drawn: normal %d (%.1f %%), tall %d (%.1f %%), deep %d (%.1f %%); made normal again because they could not"
                        + " hide above y %d: tall %d, deep %d%n", census.drawn[0], percent(census.drawn[0], drawnTotal), census.drawn[1],
                percent(census.drawn[1], drawnTotal), census.drawn[2], percent(census.drawn[2], drawnTotal), TerrainOpenings.CANYON_FLOOR,
                census.demoted[1], census.demoted[2]));
        out.append("  height (top to bottom at the tallest step) and lowest carved y, p10 p50 p90, as carved:\n");
        String[] sizeNames = {"normal", "tall", "deep"};
        for (int size = 0; size < 3; size++) {
            out.append(String.format(Locale.ROOT, "    %-6s %6d canyons: height %3d %3d %3d, bottom %4d %4d %4d%n", sizeNames[size],
                    census.heights[size].size(), percentile(census.heights[size], 0.1), percentile(census.heights[size], 0.5),
                    percentile(census.heights[size], 0.9), percentile(census.bottoms[size], 0.1), percentile(census.bottoms[size], 0.5),
                    percentile(census.bottoms[size], 0.9)));
        }
        out.append(String.format(Locale.ROOT, "    deep canyons shrunk from the top to hide under the ground (bottom kept): %d canyons: height %3d %3d %3d, bottom %4d %4d %4d%n",
                census.shrunkHeights.size(), percentile(census.shrunkHeights, 0.1), percentile(census.shrunkHeights, 0.5),
                percentile(census.shrunkHeights, 0.9), percentile(census.shrunkBottoms, 0.1), percentile(census.shrunkBottoms, 0.5),
                percentile(census.shrunkBottoms, 0.9)));
        out.append(String.format(Locale.ROOT, "  canyons reaching under y %d (lava fills carvers below y -56): normal %d, tall %d, deep %d%n",
                TerrainOpenings.CANYON_FLOOR, census.belowFloor[0], census.belowFloor[1], census.belowFloor[2]));

        out.append("\nCanyons checked with real blocks: sampled canyons on land, each carved alone unmoved (its drawn size, where it starts) and the Terrains way\n");
        out.append(String.format(Locale.ROOT, "in the chunks where it cuts the ground (left alone: where it would cut from %d blocks higher); dry columns opened%n",
                NEAR_SURFACE));
        String[] kinds = {"kept", "moved", "left alone"};
        for (int kind = 0; kind < 3; kind++) {
            out.append(String.format(Locale.ROOT, "  %-10s canyons %3d, chunks %4d: unmoved %6d, Terrains %6d (%.2f); canyons opening the ground"
                            + " unmoved %d%n", kinds[kind], validation.canyons[kind], validation.chunks[kind], validation.unmovedOpenings[kind],
                    validation.terrainsOpenings[kind], ratio(validation.terrainsOpenings[kind], validation.unmovedOpenings[kind]), validation.opening[kind]));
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
        out.append(String.format(Locale.ROOT, "  ground and flatness with each column's noise kept, against working it out every time: %d of %d differ%n",
                ground.memoDiffers, ground.memoPoints));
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
        out.append("square); milliseconds per chunk. Every step is timed chunk by chunk with the variants taking turns; the ring of chunks around the\n");
        out.append("square (generated so the surface reads its biomes and features can reach into it) is not timed. Features are included,\n");
        out.append("structures are not.\n");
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
        out.append("  the same as medians over the chunks (each step, and the whole chunk, by its median),\n");
        out.append("  less moved by the odd slow chunk (garbage collection, the machine doing other work)\n");
        double[][] medians = timing.medians();
        for (int v = 0; v < TIMING_NAMES.length; v++) {
            out.append(String.format(Locale.ROOT, "  %-34s", TIMING_NAMES[v]));
            for (int column = 0; column <= STEPS.length; column++) {
                out.append(String.format(Locale.ROOT, " %8.2f", medians[v][column]));
            }
            out.append('\n');
        }
        double surveys = timing.sites().perChunk();
        double againstVanillaMedian = growth(medians[0][STEPS.length] + surveys, medians[3][STEPS.length]);
        int carvers = 3;
        double hooksMillis = ms[0][carvers] - ms[2][carvers];
        double fixedMillis = ms[1][carvers] - ms[2][carvers];
        double hooksChunk = growth(timing.chunk(0), timing.chunk(2));
        double againstVanilla = growth(timing.chunk(0) + surveys, timing.chunk(3));
        out.append(String.format(Locale.ROOT, "  phase 3 hooks (Terrains against T+vc): carvers %+.2f ms (%+.1f %%), whole chunk %+.1f %%%n", hooksMillis,
                growth(ms[0][carvers], ms[2][carvers]), hooksChunk));
        out.append(String.format(Locale.ROOT, "    of that: going through the hooks %+.2f ms, the decisions (cave roofs, canyon plans) %+.2f ms%n", fixedMillis,
                hooksMillis - fixedMillis));
        out.append(String.format(Locale.ROOT, "  Terrains against vanilla: whole chunk %+.1f %% (by medians %+.1f %%); biomes %+.1f %%, noise %+.1f %%, surface %+.1f %%,"
                        + " carvers %+.1f %%, features %+.1f %%%n", againstVanilla, againstVanillaMedian, growth(ms[0][0], ms[3][0]),
                growth(ms[0][1], ms[3][1]), growth(ms[0][2], ms[3][2]), growth(ms[0][3], ms[3][3]), growth(ms[0][4], ms[3][4])));
        out.append(String.format(Locale.ROOT, "  canyon plans made while timing: %d, %.2f ms each (in the Terrains carvers time)%n", timing.plans(),
                timing.planMillis()));
        out.append(String.format(Locale.ROOT, "  one call at a time: flatness %.2f microseconds, a ground test sample %.2f microseconds%n",
                timing.flatnessMicros(), timing.groundMicros()));
        out.append(String.format(Locale.ROOT, "  site surveys, run once per cell before each area is timed (Terrains only): %s; spread over the chunks of a cell"
                        + " %.4f ms per chunk, added to Terrains in the whole-chunk comparison%n", timing.sites().line(), surveys));
        out.append(String.format(Locale.ROOT, "  features with the largest difference, ms per chunk:  %8s %8s %8s%n", "Terrains", "vanilla", "diff"));
        for (String line : timing.features()) {
            out.append(line).append('\n');
        }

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
        target(out, "moved canyons, real blocks: openings at most 5 % of the unmoved canyons'",
                validation.unmovedOpenings[MOVED] > 0 && validation.terrainsOpenings[MOVED] <= 0.05 * validation.unmovedOpenings[MOVED],
                validation.terrainsOpenings[MOVED] + " vs " + validation.unmovedOpenings[MOVED]);
        target(out, "kept and left-alone canyons, real blocks: the same openings as unmoved",
                validation.canyons[KEPT] > 0 && validation.terrainsOpenings[KEPT] == validation.unmovedOpenings[KEPT]
                        && validation.terrainsOpenings[NEAR] == validation.unmovedOpenings[NEAR],
                validation.terrainsOpenings[KEPT] + " vs " + validation.unmovedOpenings[KEPT] + ", " + validation.terrainsOpenings[NEAR] + " vs "
                        + validation.unmovedOpenings[NEAR]);
        target(out, "canyons on land the plans miss: at most 5 % of the canyons that cut the ground on land", missShare <= 0.05,
                String.format(Locale.ROOT, "%.1f %%; %d of %d sampled near the surface open it", 100 * missShare, validation.opening[NEAR],
                        validation.canyons[NEAR]));
        target(out, "plan and ground test agree on which canyons cut the ground", census.mismatches == 0, census.mismatches + " disagree");
        target(out, "keeping each column's noise changes no ground or flatness test", ground.memoPoints > 0 && ground.memoDiffers == 0,
                ground.memoDiffers + " of " + ground.memoPoints + " differ");
        double[] sizeShares = {1 - TerrainOpenings.CANYON_TALL_SHARE - TerrainOpenings.CANYON_DEEP_SHARE, TerrainOpenings.CANYON_TALL_SHARE,
                TerrainOpenings.CANYON_DEEP_SHARE};
        boolean sharesOk = drawnTotal > 0;
        for (int size = 0; size < 3; size++) {
            double expected = sizeShares[size] * drawnTotal;
            sharesOk &= Math.abs(census.drawn[size] - expected) <= 4 * Math.sqrt(drawnTotal * sizeShares[size] * (1 - sizeShares[size])) + 1;
        }
        target(out, "canyon sizes drawn 60 / 30 / 10 % (normal / tall / deep, within 4 standard deviations)", sharesOk,
                String.format(Locale.ROOT, "%.1f / %.1f / %.1f %%", percent(census.drawn[0], drawnTotal), percent(census.drawn[1], drawnTotal),
                        percent(census.drawn[2], drawnTotal)));
        int normalHeight = percentile(census.heights[0], 0.5);
        double tallStretch = normalHeight == 0 ? 0 : (double) percentile(census.heights[1], 0.5) / normalHeight;
        target(out, "tall canyons 1.5-2x as tall as normal ones (median heights 1.4-2.1x)", tallStretch >= 1.4 && tallStretch <= 2.1,
                String.format(Locale.ROOT, "%.2fx (%d vs %d)", tallStretch, percentile(census.heights[1], 0.5), normalHeight));
        int deepLow = percentile(census.bottoms[2], 0.1);
        int deepHigh = percentile(census.bottoms[2], 0.9);
        int deepShort = percentile(census.heights[2], 0.1);
        int deepTall = percentile(census.heights[2], 0.9);
        target(out, "deep canyons reach y -10 to -40 and are 80-110 tall (p10 to p90, the ones not shrunk)", census.heights[2].size() > 0
                        && deepLow >= TerrainOpenings.CANYON_DEEP_BOTTOM_LOW - 2 && deepHigh <= TerrainOpenings.CANYON_DEEP_BOTTOM_HIGH + 2
                        && deepShort >= TerrainOpenings.CANYON_DEEP_HEIGHT_MIN - 4 && deepTall <= TerrainOpenings.CANYON_DEEP_HEIGHT_MAX + 4,
                String.format(Locale.ROOT, "bottom %d to %d, height %d to %d", deepLow, deepHigh, deepShort, deepTall));
        target(out, "shrunk deep canyons keep their bottom at y -10 to -40 and stay at least 40 tall", census.shrunkHeights.size() > 0
                        && percentile(census.shrunkBottoms, 0.1) >= TerrainOpenings.CANYON_DEEP_BOTTOM_LOW - 2
                        && percentile(census.shrunkBottoms, 0.9) <= TerrainOpenings.CANYON_DEEP_BOTTOM_HIGH + 2
                        && percentile(census.shrunkHeights, 0.0) >= TerrainOpenings.CANYON_DEEP_SHRUNK_MIN - 2,
                String.format(Locale.ROOT, "%d shrunk, bottom %d to %d, lowest height %d", census.shrunkHeights.size(), percentile(census.shrunkBottoms, 0.1),
                        percentile(census.shrunkBottoms, 0.9), percentile(census.shrunkHeights, 0.0)));
        target(out, "tall and deep canyons stay above y " + TerrainOpenings.CANYON_FLOOR + " (lava fills carvers below y -56)",
                census.belowFloor[1] + census.belowFloor[2] == 0, census.belowFloor[1] + " tall, " + census.belowFloor[2] + " deep");
        target(out, "flat land (the flat erosion band): no surface lava lakes", lava.points[FLAT] > 0 && lava.kept[FLAT] == 0,
                lava.kept[FLAT] + " of " + lava.points[FLAT]);
        target(out, "fully flat land (flatness 0.99+): no surface lava lakes", lava.points[FULLY_FLAT] > 0 && lava.kept[FULLY_FLAT] == 0,
                lava.kept[FULLY_FLAT] + " of " + lava.points[FULLY_FLAT]);
        target(out, "mountains: 45-55 % of surface lava lakes kept", lava.share(MOUNTAINS) >= 0.45 && lava.share(MOUNTAINS) <= 0.55,
                String.format(Locale.ROOT, "%.1f %%", 100 * lava.share(MOUNTAINS)));
        target(out, "land that is not flat (flatness 0): 45-55 % of surface lava lakes kept", lava.share(NOT_FLAT) >= 0.45 && lava.share(NOT_FLAT) <= 0.55,
                String.format(Locale.ROOT, "%.1f %%", 100 * lava.share(NOT_FLAT)));
        SkyCheck sky = timing.sky();
        target(out, "open-sky aquifer shortcut (Terrains only) changes no block and no fluid-tick mark: noise, surface and carvers with it off and on",
                sky.chunks() > 0 && sky.differing() == 0 && sky.markDifferences() == 0,
                String.format(Locale.ROOT, "%d chunks, %d blocks, %d different; %d fluid-tick marks, %d sections different", sky.chunks(), sky.blocks(),
                        sky.differing(), sky.marks(), sky.markDifferences()));
        target(out, "whole chunk (biomes, noise, surface, carvers, features) at most 5 % slower than vanilla's, by means and by medians",
                againstVanilla <= 5 && againstVanillaMedian <= 5,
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

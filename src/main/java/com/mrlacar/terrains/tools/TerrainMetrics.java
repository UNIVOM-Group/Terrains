package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.stream.IntStream;

final class TerrainMetrics {
    private static final int PATCH_CHUNKS = 3;
    private static final int PATCH = PATCH_CHUNKS * ChunkSampler.WIDTH;
    private static final int GRID = 4;
    private static final int CELLS = PATCH / GRID;
    private static final int PATCH_RADIUS = 12_000;
    private static final int SHARE_POINTS = 40_000;
    private static final int SHARE_RADIUS = 100_000;
    private static final int FAR = 16;

    static final double OCEAN_BELOW = -0.19;
    static final double INLAND_FROM = -0.11;
    static final double RIVER_BELOW = -0.64;
    private static final String LAKE = "terrains:overworld/lake";
    private static final double LAKE_FROM = 0.05;
    private static final double BANK_TOP = -0.15;

    private static final int MIN_Y = -64;
    private static final int HEIGHTS = 384;
    private static final int NONE = GeneratorProbe.NONE;

    static final int MOUNTAINS = 0;
    static final int HILLS = 1;
    static final int FLAT = 2;
    private static final int PLAINS = 3;
    private static final String[] BAND_NAMES = {"mountains (erosion below -0.375)", "hills and plateaus (erosion -0.375 to 0.05)",
            "flat land (erosion 0.05 and up)"};

    private TerrainMetrics() {
    }

    static int band(double erosion) {
        return erosion < TerrainShape.MOUNTAINS_BELOW ? MOUNTAINS : erosion < TerrainShape.FLAT_FROM ? HILLS : FLAT;
    }

    static double folded(double weirdness) {
        return 1 - 3 * Math.abs(Math.abs(weirdness) - 2.0 / 3.0);
    }

    private record Generator(GeneratorProbe probe, ChunkSampler real, ChunkSampler caveFree, Land land, @Nullable DensityFunction lake) {
        static Generator of(String label, ChunkGenerator generator, String namespace, RegistryAccess access, long seed, LevelHeightAccessor heights) {
            GeneratorProbe probe = GeneratorProbe.create(label, generator, access, seed, heights);
            NoiseBasedChunkGenerator filled = Densities.caveFree(access, probe.generator(), namespace);
            GeneratorProbe filledProbe = GeneratorProbe.create(label + " without caves", filled, access, seed, heights);
            boolean ours = "terrains".equals(namespace);
            DensityFunction lake = ours ? Densities.wired(access, probe.generator().generatorSettings().value(), Densities.decode(access, "\"" + LAKE + "\""), seed) : null;
            return new Generator(probe, probe.chunks(access), filledProbe.chunks(access), ours ? Land.terrains(access, probe, seed) : Land.vanilla(probe), lake);
        }
    }

    private static final class Tally {
        long patches;
        final long[] shares = new long[3];
        final long[][] heights = new long[4][HEIGHTS];
        final long[][] near = new long[4][2];
        final long[][] far = new long[4][5];
        final long[] dry = new long[3];
        final long[] openings = new long[3];
        final long[] lavaOpenings = new long[3];
        final long[] columns = new long[3];
        final long[] seaLevelWater = new long[3];
        final long[] raisedWater = new long[3];
        final long[] surfaceLava = new long[3];
        final long[] riverColumns = new long[3];
        final long[] riverWet = new long[3];
        final long[] lakeColumns = new long[3];
        final long[] lakeWet = new long[3];
        final long[] volcanoDry = new long[3];
        final long[] volcanoOpenings = new long[3];
        long plainPatches;
        final long[] chunkRanges = new long[5];
        final long[] reliefs = new long[4];

        synchronized void add(Tally other) {
            patches += other.patches;
            plainPatches += other.plainPatches;
            add(shares, other.shares);
            for (int group = 0; group < 4; group++) {
                add(heights[group], other.heights[group]);
                add(near[group], other.near[group]);
                add(far[group], other.far[group]);
            }
            add(dry, other.dry);
            add(openings, other.openings);
            add(lavaOpenings, other.lavaOpenings);
            add(columns, other.columns);
            add(seaLevelWater, other.seaLevelWater);
            add(raisedWater, other.raisedWater);
            add(surfaceLava, other.surfaceLava);
            add(riverColumns, other.riverColumns);
            add(riverWet, other.riverWet);
            add(lakeColumns, other.lakeColumns);
            add(lakeWet, other.lakeWet);
            add(volcanoDry, other.volcanoDry);
            add(volcanoOpenings, other.volcanoOpenings);
            add(chunkRanges, other.chunkRanges);
            add(reliefs, other.reliefs);
        }

        private static void add(long[] into, long[] from) {
            for (int i = 0; i < into.length; i++) {
                into[i] += from[i];
            }
        }
    }

    static String run(RegistryAccess access, long[] seeds, int patchesPerSeed, Consumer<String> progress) {
        long start = System.nanoTime();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        Tally[] tallies = {new Tally(), new Tally()};
        Tally[][] perSeed = new Tally[seeds.length][2];
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            Generator[] generators = {
                    Generator.of("Terrains Default", terrains, "terrains", access, seed, heights),
                    Generator.of("vanilla Default", vanilla, "minecraft", access, seed, heights)};
            int[][] patches = patchChunks(generators[0].probe(), seed, patchesPerSeed);
            for (int g = 0; g < generators.length; g++) {
                Generator generator = generators[g];
                Tally seedTally = new Tally();
                progress.accept(String.format(Locale.ROOT, "seed %d (%d/%d): %s, %d patches", seed, s + 1, seeds.length,
                        generator.probe().label(), patches.length));
                countShares(generator.probe(), seed, seedTally.shares);
                Parallel.forEachRow(patches.length, i -> seedTally.add(measure(generator, patches[i][0], patches[i][1])), Parallel.Progress.NONE);
                perSeed[s][g] = seedTally;
                tallies[g].add(seedTally);
            }
        }
        String report = report(tallies[0], tallies[1], seeds, patchesPerSeed, (System.nanoTime() - start) / 1.0e9);
        return report + openingsPerSeed(perSeed, seeds);
    }

    private static String openingsPerSeed(Tally[][] perSeed, long[] seeds) {
        StringBuilder out = new StringBuilder("\nSurface cave openings per 1000 dry columns, seed by seed (Terrains | vanilla)\n");
        out.append(String.format(Locale.ROOT, "  %-22s %-22s %-22s %-22s%n", "seed", "mountains", "hills and plateaus", "flat land"));
        for (int s = 0; s < seeds.length; s++) {
            Tally terrains = perSeed[s][0];
            Tally vanilla = perSeed[s][1];
            out.append(String.format(Locale.ROOT, "  %-22d", seeds[s]));
            for (int band = 0; band < 3; band++) {
                out.append(String.format(Locale.ROOT, " %-22s", perMille(terrains.openings[band], terrains.dry[band]) + " | "
                        + perMille(vanilla.openings[band], vanilla.dry[band])));
            }
            out.append('\n');
        }
        return out.toString();
    }

    static int[][] patchChunks(GeneratorProbe probe, long seed, int count) {
        SplittableRandom random = new SplittableRandom(seed ^ 0x7E44A1_5L);
        int limit = PATCH_RADIUS / ChunkSampler.WIDTH;
        List<int[]> patches = new ArrayList<>();
        for (int attempt = 0; patches.size() < count && attempt < count * 50; attempt++) {
            int chunkX = random.nextInt(-limit, limit);
            int chunkZ = random.nextInt(-limit, limit);
            int centreX = chunkX * ChunkSampler.WIDTH + PATCH / 2;
            int centreZ = chunkZ * ChunkSampler.WIDTH + PATCH / 2;
            if (probe.continentalness(centreX, centreZ) >= OCEAN_BELOW) {
                patches.add(new int[]{chunkX, chunkZ});
            }
        }
        return patches.toArray(new int[0][]);
    }

    private static void countShares(GeneratorProbe probe, long seed, long[] shares) {
        SplittableRandom random = new SplittableRandom(seed ^ 0x5A4E_5L);
        int[] xs = new int[SHARE_POINTS];
        int[] zs = new int[SHARE_POINTS];
        for (int i = 0; i < SHARE_POINTS; i++) {
            xs[i] = random.nextInt(-SHARE_RADIUS, SHARE_RADIUS);
            zs[i] = random.nextInt(-SHARE_RADIUS, SHARE_RADIUS);
        }
        int[] bands = IntStream.range(0, SHARE_POINTS).parallel()
                .map(i -> probe.continentalness(xs[i], zs[i]) < INLAND_FROM ? -1 : band(probe.erosion(xs[i], zs[i])))
                .toArray();
        for (int band : bands) {
            if (band >= 0) {
                shares[band]++;
            }
        }
    }

    private static Tally measure(Generator generator, int chunkX0, int chunkZ0) {
        Tally tally = new Tally();
        tally.patches = 1;
        GeneratorProbe probe = generator.probe();
        Land land = generator.land();
        int x0 = chunkX0 * ChunkSampler.WIDTH;
        int z0 = chunkZ0 * ChunkSampler.WIDTH;

        int[] cellBand = new int[CELLS * CELLS];
        boolean[] cellInland = new boolean[CELLS * CELLS];
        boolean[] cellRiver = new boolean[CELLS * CELLS];
        boolean[] cellLake = new boolean[CELLS * CELLS];
        boolean[] cellVolcano = new boolean[CELLS * CELLS];
        VolcanoField volcanoes = VolcanoField.find(probe.random().getOrCreateNoise(VolcanoField.NOISE));
        boolean plain = true;
        for (int j = 0; j < CELLS; j++) {
            for (int i = 0; i < CELLS; i++) {
                int x = x0 + i * GRID + GRID / 2;
                int z = z0 + j * GRID + GRID / 2;
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, 0, z);
                double continentalness = land.continentalness(point);
                double erosion = land.erosion(point);
                double ridges = land.ridges(point);
                int cell = j * CELLS + i;
                cellBand[cell] = band(erosion);
                cellInland[cell] = continentalness >= INLAND_FROM;
                cellRiver[cell] = ridges < land.riverBelow();
                cellLake[cell] = generator.lake() != null && generator.lake().compute(point) >= LAKE_FROM;
                cellVolcano[cell] = volcanoes != null && volcanoes.reaches(x, z);
                plain &= continentalness >= INLAND_FROM && erosion >= TerrainShape.FLAT && ridges >= BANK_TOP && !cellVolcano[cell];
            }
        }

        int[] ground = new int[PATCH * PATCH];
        int[] fluid = new int[PATCH * PATCH];
        boolean[] lava = new boolean[PATCH * PATCH];
        int[] shape = new int[PATCH * PATCH];
        boolean[] shapeDry = new boolean[PATCH * PATCH];
        for (int chunkRow = 0; chunkRow < PATCH_CHUNKS; chunkRow++) {
            for (int chunkColumn = 0; chunkColumn < PATCH_CHUNKS; chunkColumn++) {
                ChunkSampler.Columns real = generator.real().fill(chunkX0 + chunkColumn, chunkZ0 + chunkRow);
                ChunkSampler.Columns filled = generator.caveFree().fill(chunkX0 + chunkColumn, chunkZ0 + chunkRow);
                for (int z = 0; z < ChunkSampler.WIDTH; z++) {
                    for (int x = 0; x < ChunkSampler.WIDTH; x++) {
                        int from = z * ChunkSampler.WIDTH + x;
                        int to = (chunkRow * ChunkSampler.WIDTH + z) * PATCH + chunkColumn * ChunkSampler.WIDTH + x;
                        ground[to] = real.ground()[from];
                        fluid[to] = real.fluidTop()[from];
                        lava[to] = real.lava()[from];
                        shape[to] = filled.ground()[from];
                        shapeDry[to] = filled.fluidTop()[from] == NONE && filled.ground()[from] != NONE;
                    }
                }
            }
        }

        int seaLevel = generator.real().seaLevel();
        for (int z = 0; z < PATCH; z++) {
            for (int x = 0; x < PATCH; x++) {
                int index = z * PATCH + x;
                int cell = (z / GRID) * CELLS + x / GRID;
                if (!cellInland[cell]) {
                    continue;
                }
                int band = cellBand[cell];
                if (cellRiver[cell]) {
                    tally.riverColumns[band]++;
                    if (fluid[index] != NONE) {
                        tally.riverWet[band]++;
                    }
                    continue;
                }
                if (cellLake[cell]) {
                    tally.lakeColumns[band]++;
                    if (fluid[index] != NONE) {
                        tally.lakeWet[band]++;
                    }
                    continue;
                }
                if (cellVolcano[cell]) {
                    if (shapeDry[index]) {
                        tally.volcanoDry[band]++;
                        if (fluid[index] != NONE || ground[index] < shape[index] - 1) {
                            tally.volcanoOpenings[band]++;
                        }
                    }
                    continue;
                }
                tally.columns[band]++;
                if (fluid[index] != NONE) {
                    if (lava[index]) {
                        tally.surfaceLava[band]++;
                    } else if (fluid[index] >= seaLevel) {
                        tally.raisedWater[band]++;
                    } else {
                        tally.seaLevelWater[band]++;
                    }
                }
                if (shapeDry[index]) {
                    tally.dry[band]++;
                    int height = Math.max(0, Math.min(HEIGHTS - 1, shape[index] - MIN_Y));
                    tally.heights[band][height]++;
                    if (plain) {
                        tally.heights[PLAINS][height]++;
                    }
                    if (fluid[index] != NONE || ground[index] < shape[index] - 1) {
                        tally.openings[band]++;
                        if (lava[index]) {
                            tally.lavaOpenings[band]++;
                        }
                    }
                }
                countPairs(tally, shape, shapeDry, x, z, band, plain, cellRiver, cellInland);
            }
        }

        if (plain) {
            tally.plainPatches = 1;
            boolean allDry = true;
            int patchMin = Integer.MAX_VALUE;
            int patchMax = Integer.MIN_VALUE;
            for (int chunkRow = 0; chunkRow < PATCH_CHUNKS; chunkRow++) {
                for (int chunkColumn = 0; chunkColumn < PATCH_CHUNKS; chunkColumn++) {
                    int min = Integer.MAX_VALUE;
                    int max = Integer.MIN_VALUE;
                    boolean chunkDry = true;
                    for (int z = 0; z < ChunkSampler.WIDTH; z++) {
                        for (int x = 0; x < ChunkSampler.WIDTH; x++) {
                            int index = (chunkRow * ChunkSampler.WIDTH + z) * PATCH + chunkColumn * ChunkSampler.WIDTH + x;
                            if (!shapeDry[index]) {
                                chunkDry = false;
                                continue;
                            }
                            min = Math.min(min, shape[index]);
                            max = Math.max(max, shape[index]);
                        }
                    }
                    allDry &= chunkDry;
                    if (chunkDry) {
                        int range = max - min;
                        tally.chunkRanges[range <= 2 ? range : range <= 4 ? 3 : 4]++;
                        patchMin = Math.min(patchMin, min);
                        patchMax = Math.max(patchMax, max);
                    }
                }
            }
            if (allDry) {
                int relief = patchMax - patchMin;
                tally.reliefs[relief <= 2 ? 0 : relief <= 4 ? 1 : relief <= 8 ? 2 : 3]++;
            }
        }
        return tally;
    }

    private static void countPairs(Tally tally, int[] shape, boolean[] dry, int x, int z, int band, boolean plain,
                                   boolean[] cellRiver, boolean[] cellInland) {
        int index = z * PATCH + x;
        if (!dry[index]) {
            return;
        }
        for (int distance : new int[]{1, FAR}) {
            for (int[] direction : new int[][]{{distance, 0}, {0, distance}}) {
                int nx = x + direction[0];
                int nz = z + direction[1];
                if (nx >= PATCH || nz >= PATCH) {
                    continue;
                }
                int neighbour = nz * PATCH + nx;
                int neighbourCell = (nz / GRID) * CELLS + nx / GRID;
                if (!dry[neighbour] || cellRiver[neighbourCell] || !cellInland[neighbourCell]) {
                    continue;
                }
                int difference = Math.abs(shape[neighbour] - shape[index]);
                if (distance == 1) {
                    tally.near[band][0]++;
                    if (difference >= 2) {
                        tally.near[band][1]++;
                    }
                    if (plain) {
                        tally.near[PLAINS][0]++;
                        if (difference >= 2) {
                            tally.near[PLAINS][1]++;
                        }
                    }
                } else {
                    int bucket = difference <= 1 ? 0 : difference <= 3 ? 1 : difference <= 7 ? 2 : difference <= 15 ? 3 : 4;
                    tally.far[band][bucket]++;
                    if (plain) {
                        tally.far[PLAINS][bucket]++;
                    }
                }
            }
        }
    }

    private static String report(Tally terrains, Tally vanilla, long[] seeds, int patchesPerSeed, double seconds) {
        StringBuilder out = new StringBuilder();
        out.append("Terrain metrics: Terrains Default against vanilla Default\n");
        out.append(String.format(Locale.ROOT, "seeds %s; per seed %d patches of 3 x 3 chunks (48 x 48 blocks) within %d blocks of (0, 0) with the centre on land; %.0f s%n",
                Arrays.toString(seeds), patchesPerSeed, PATCH_RADIUS, seconds));
        out.append("Shape: the terrain with every cave filled in. Openings and water: the terrain as the noise step generates it\n");
        out.append("(noise caves and aquifers; no carvers, lakes or other features). Only inland columns (continentalness -0.11 and up);\n");
        out.append("river corridors (ridges below -0.64, in Terrains the terrain's own river ridges below -0.5), the Terrains lakes and the land that\n");
        out.append("volcanoes raise are counted apart.\n");
        out.append("Columns are grouped by their own erosion band, in Terrains the terrain's own erosion and coast.\n");

        out.append(String.format(Locale.ROOT, "%nLand by erosion band (%d random points per seed within %d blocks, inland ones)%n", SHARE_POINTS, SHARE_RADIUS));
        out.append(String.format(Locale.ROOT, "  %-46s %10s %10s%n", "", "Terrains", "vanilla"));
        for (int band = 0; band < 3; band++) {
            out.append(String.format(Locale.ROOT, "  %-46s %8.1f %% %8.1f %%%n", BAND_NAMES[band],
                    percent(terrains.shares[band], sum(terrains.shares)), percent(vanilla.shares[band], sum(vanilla.shares))));
        }

        out.append("\nPlains: patches that are inland, at erosion 0.1 and up and past the river banks (ridges -0.15 and up) throughout\n");
        out.append(String.format(Locale.ROOT, "  %-46s %10d %10d%n", "patches", terrains.plainPatches, vanilla.plainPatches));
        out.append(String.format(Locale.ROOT, "  %-46s %21s   %21s%n", "", "Terrains", "vanilla"));
        out.append(String.format(Locale.ROOT, "  %-46s %21s   %21s%n", "top solid block p1 p10 p25 p50 p75 p90 p99",
                percentiles(terrains.heights[PLAINS]), percentiles(vanilla.heights[PLAINS])));
        out.append(String.format(Locale.ROOT, "  %-46s %21s   %21s%n", "height range in a chunk: 0 / 1 / 2 / 3-4 / 5+",
                shares(terrains.chunkRanges), shares(vanilla.chunkRanges)));
        out.append(String.format(Locale.ROOT, "  %-46s %21s   %21s%n", "  (fully dry chunks; % of them)", "", ""));
        out.append(String.format(Locale.ROOT, "  %-46s %21s   %21s%n", "relief of a 48 x 48 patch: 0-2 / 3-4 / 5-8 / 9+",
                shares(terrains.reliefs), shares(vanilla.reliefs)));
        out.append(String.format(Locale.ROOT, "  %-46s %20.2f%%   %20.2f%%%n", "neighbouring columns 2+ blocks apart",
                percent(terrains.near[PLAINS][1], terrains.near[PLAINS][0]), percent(vanilla.near[PLAINS][1], vanilla.near[PLAINS][0])));
        out.append(String.format(Locale.ROOT, "  %-46s %21s   %21s%n", "columns 16 apart: 0-1 / 2-3 / 4-7 / 8-15 / 16+",
                shares(terrains.far[PLAINS]), shares(vanilla.far[PLAINS])));

        out.append("\nBy erosion band (Terrains | vanilla)\n");
        for (int band = 0; band < 3; band++) {
            out.append("  ").append(BAND_NAMES[band]).append('\n');
            out.append(String.format(Locale.ROOT, "    %-44s %21s | %-21s%n", "top solid block p10 p50 p90",
                    percentiles(terrains.heights[band], 0.1, 0.5, 0.9), percentiles(vanilla.heights[band], 0.1, 0.5, 0.9)));
            out.append(String.format(Locale.ROOT, "    %-44s %20.2f%% | %.2f%%%n", "neighbouring columns 2+ blocks apart",
                    percent(terrains.near[band][1], terrains.near[band][0]), percent(vanilla.near[band][1], vanilla.near[band][0])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s | %-21s%n", "columns 16 apart: 0-1 / 2-3 / 4-7 / 8-15 / 16+",
                    shares(terrains.far[band]), shares(vanilla.far[band])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s | %-21s%n", "surface cave openings per 1000 dry columns",
                    perMille(terrains.openings[band], terrains.dry[band]), perMille(vanilla.openings[band], vanilla.dry[band])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s | %-21s%n", "  of them with lava",
                    perMille(terrains.lavaOpenings[band], terrains.dry[band]), perMille(vanilla.lavaOpenings[band], vanilla.dry[band])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s | %-21s%n", "water at/below sea level, % of columns",
                    percentText(terrains.seaLevelWater[band], terrains.columns[band]), percentText(vanilla.seaLevelWater[band], vanilla.columns[band])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s | %-21s%n", "water above sea level, % of columns",
                    percentText(terrains.raisedWater[band], terrains.columns[band]), percentText(vanilla.raisedWater[band], vanilla.columns[band])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s | %-21s%n", "lava at the surface, % of columns",
                    percentText(terrains.surfaceLava[band], terrains.columns[band]), percentText(vanilla.surfaceLava[band], vanilla.columns[band])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s | %-21s%n", "river corridors: wet, % of their columns",
                    percentText(terrains.riverWet[band], terrains.riverColumns[band]), percentText(vanilla.riverWet[band], vanilla.riverColumns[band])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s%n", "Terrains lakes: wet, % of their columns", percentText(terrains.lakeWet[band], terrains.lakeColumns[band])));
            out.append(String.format(Locale.ROOT, "    %-44s %21s%n", "land raised by volcanoes: cave openings", perMille(terrains.volcanoOpenings[band], terrains.volcanoDry[band])));
        }

        out.append("\nTargets (Terrains)\n");
        double flatShare = percent(terrains.shares[FLAT], sum(terrains.shares));
        double hillShare = percent(terrains.shares[HILLS], sum(terrains.shares));
        double mountainShare = percent(terrains.shares[MOUNTAINS], sum(terrains.shares));
        target(out, "flat land 47-53 % of inland land", Math.abs(flatShare - 50) <= 3, String.format(Locale.ROOT, "%.1f %%", flatShare));
        target(out, "hills and plateaus 27-33 %", Math.abs(hillShare - 30) <= 3, String.format(Locale.ROOT, "%.1f %%", hillShare));
        target(out, "mountains 17-23 %", Math.abs(mountainShare - 20) <= 3, String.format(Locale.ROOT, "%.1f %%", mountainShare));
        int p10 = percentile(terrains.heights[PLAINS], 0.1);
        int p90 = percentile(terrains.heights[PLAINS], 0.9);
        target(out, "plains: top solid block p10 to p90 within y 64-73", p10 >= 64 && p90 <= 73 && p10 != NONE, "p10 " + p10 + ", p90 " + p90);
        long total = sum(terrains.chunkRanges);
        double flatChunks = percent(terrains.chunkRanges[0], total);
        target(out, "plains: gently rolling, 20-40 % of chunks fully level", flatChunks >= 20 && flatChunks <= 40, String.format(Locale.ROOT, "%.1f %%", flatChunks));
        double buildable = percent(terrains.chunkRanges[0] + terrains.chunkRanges[1] + terrains.chunkRanges[2], total);
        target(out, "plains: buildable, 70 %+ of chunks within 2 blocks of height range", buildable >= 70, String.format(Locale.ROOT, "%.1f %%", buildable));
        double roughChunks = percent(terrains.chunkRanges[4], total);
        target(out, "plains: at most 10 % of chunks with 5+ blocks of height range", roughChunks <= 10, String.format(Locale.ROOT, "%.1f %%", roughChunks));
        double steps = percent(terrains.near[PLAINS][1], terrains.near[PLAINS][0]);
        target(out, "plains: no steps, at most 0.5 % of neighbouring columns 2+ blocks apart", steps <= 0.5, String.format(Locale.ROOT, "%.3f %%", steps));
        double rolling = percent(sum(terrains.reliefs) - terrains.reliefs[0], sum(terrains.reliefs));
        target(out, "plains: 40 %+ of 48 x 48 patches with 3+ blocks of relief", rolling >= 40, String.format(Locale.ROOT, "%.1f %%", rolling));
        double flatOpenings = ratio(terrains.openings[FLAT], terrains.dry[FLAT], vanilla.openings[FLAT], vanilla.dry[FLAT]);
        target(out, "flat land: cave openings 0.15-0.35 of vanilla's", flatOpenings >= 0.15 && flatOpenings <= 0.35, String.format(Locale.ROOT, "%.2f", flatOpenings));
        double puddles = percent(terrains.seaLevelWater[FLAT] + terrains.raisedWater[FLAT], terrains.columns[FLAT]);
        target(out, "flat land: at most 0.5 % standing water outside river corridors and lakes", puddles <= 0.5, String.format(Locale.ROOT, "%.2f %%", puddles));
        double mountainOpenings = ratio(terrains.openings[MOUNTAINS], terrains.dry[MOUNTAINS], vanilla.openings[MOUNTAINS], vanilla.dry[MOUNTAINS]);
        out.append(String.format(Locale.ROOT, "  info  mountains: cave openings %.2f of vanilla's (vanilla caves there, no cave shield;"
                + " varies a lot by seed, see below)%n", mountainOpenings));
        return out.toString();
    }

    private static void target(StringBuilder out, String what, boolean met, String value) {
        out.append(met ? "  ok    " : "  MISS  ").append(what).append(": ").append(value).append('\n');
    }

    private static long sum(long[] values) {
        long sum = 0;
        for (long value : values) {
            sum += value;
        }
        return sum;
    }

    private static double percent(long count, long total) {
        return total == 0 ? 0 : 100.0 * count / total;
    }

    private static String percentText(long count, long total) {
        return total == 0 ? "-" : String.format(Locale.ROOT, "%.2f %%", percent(count, total));
    }

    private static String perMille(long count, long total) {
        return total == 0 ? "-" : String.format(Locale.ROOT, "%.2f", 1000.0 * count / total);
    }

    private static double ratio(long count, long total, long baseCount, long baseTotal) {
        if (total == 0 || baseTotal == 0 || baseCount == 0) {
            return Double.NaN;
        }
        return (count / (double) total) / (baseCount / (double) baseTotal);
    }

    private static String shares(long[] counts) {
        long total = sum(counts);
        if (total == 0) {
            return "-";
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < counts.length; i++) {
            if (i > 0) {
                text.append(" / ");
            }
            text.append(Math.round(100.0 * counts[i] / total));
        }
        return text.toString();
    }

    private static String percentiles(long[] histogram) {
        return percentiles(histogram, 0.01, 0.1, 0.25, 0.5, 0.75, 0.9, 0.99);
    }

    private static String percentiles(long[] histogram, double... ps) {
        if (sum(histogram) == 0) {
            return "-";
        }
        StringBuilder text = new StringBuilder();
        for (double p : ps) {
            if (!text.isEmpty()) {
                text.append(' ');
            }
            text.append(percentile(histogram, p));
        }
        return text.toString();
    }

    private static int percentile(long[] histogram, double p) {
        long total = sum(histogram);
        if (total == 0) {
            return NONE;
        }
        long target = Math.max(1, (long) Math.ceil(p * total));
        long cumulative = 0;
        for (int i = 0; i < histogram.length; i++) {
            cumulative += histogram[i];
            if (cumulative >= target) {
                return i + MIN_Y;
            }
        }
        return histogram.length - 1 + MIN_Y;
    }
}

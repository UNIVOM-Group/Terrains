package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.Fjords;
import com.mrlacar.terrains.worldgen.TerrainLandforms;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.function.Consumer;

final class LandformMetrics {
    private static final int CHUNKS = 64;
    private static final int SIZE = CHUNKS * ChunkSampler.WIDTH;
    private static final int SHARE_POINTS = 200_000;
    private static final int SHARE_RADIUS = 40_000;
    private static final int SHARE_BAND = 512;
    private static final int SEARCH_RADIUS = 30_000;
    private static final double WATER_FROM = 0.5;
    private static final double ARM_FROM = 0.5;
    private static final double ARM_CUT = 15;
    private static final double ARM_JOINS = 90;
    private static final double ARM_LENGTH_MIN = 40;
    private static final int ARM_WET_MIN = 100;
    private static final double MIDDLE_WITHIN = 4;
    private static final int REACH_WINDOW = 4096;
    private static final int REACH_STEP = 4;
    private static final double OPEN_SEA_BELOW = -0.22;
    private static final int WALL_RADIUS = 64;
    private static final double REGION_CUT = 30;
    private static final int SLOPE_HALF = 2;
    private static final int VIEW_CHUNKS = 128;
    private static final int VIEW_STEP = 2;

    private LandformMetrics() {
    }

    private static boolean marked(double strength, double cut) {
        return strength >= TerrainLandforms.FJORD_BIOME_FROM && cut * 128 >= TerrainLandforms.FJORD_BIOME_CUT;
    }

    static String run(RegistryAccess access, long[] seeds, int regionsPerSeed, int viewSeeds, Path images, Consumer<String> progress) throws IOException {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        int seedIndex = -1;
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        DensityFunction fjordFunction = Densities.decode(access, "\"" + TerrainLandforms.FJORD + "\"");
        DensityFunction cutFunction = Densities.decode(access, "\"" + TerrainLandforms.FJORD_CUT + "\"");
        DensityFunction shoulderFunction = Densities.decode(access, "\"" + TerrainLandforms.FJORD_SHOULDER + "\"");
        DensityFunction distanceFunction = Densities.decode(access, "\"" + TerrainLandforms.FJORD_DISTANCE + "\"");
        DensityFunction armsFunction = Densities.decode(access, "\"" + Fjords.ARMS + "\"");
        DensityFunction channelFunction = Densities.decode(access, "\"" + Fjords.CHANNEL + "\"");
        DensityFunction wetFunction = Densities.decode(access, "\"" + Fjords.WET + "\"");
        long middleColumns = 0;
        int armCount = 0;
        int wetArmCount = 0;
        long[] armLength = new long[400];
        DensityFunction offsetFunction = Densities.decode(access, "\"terrains:overworld/offset\"");
        DensityFunction markerFunction = Densities.decode(access, "\"" + TerrainLandforms.BIOME_RIDGES + "\"");
        StringBuilder mismatches = new StringBuilder();
        double[] strengthRange = {Double.MAX_VALUE, -Double.MAX_VALUE};
        double[] shoulderRange = {Double.MAX_VALUE, -Double.MAX_VALUE};
        double[] baseRange = {Double.MAX_VALUE, -Double.MAX_VALUE};
        long shoulderLand10 = 0;
        long shoulderLand50 = 0;
        long[] depth = new long[130];
        long[] width = new long[400];
        long[] wallHeight = new long[300];
        long[] reach = new long[2000];
        long lowerWallColumns = 0;
        long lowerWall50 = 0;
        long lowerWall63 = 0;
        long markedColumns = 0;
        long fjordBiomeColumns = 0;
        long markedOutsideBiome = 0;
        long biomeOutsideMarked = 0;
        long caveBelowSurface = 0;
        long shareAll = 0;
        long shareLand = 0;
        long landPoints = 0;
        StringBuilder regions = new StringBuilder();
        for (long seed : seeds) {
            seedIndex++;
            GeneratorProbe probe = GeneratorProbe.create("Terrains Default", generator, access, seed, heights);
            NoiseGeneratorSettings settings = probe.generator().generatorSettings().value();
            DensityFunction fjord = Densities.wired(access, settings, fjordFunction, seed);
            DensityFunction cut = Densities.wired(access, settings, cutFunction, seed);
            DensityFunction shoulder = Densities.wired(access, settings, shoulderFunction, seed);
            DensityFunction distance = Densities.wired(access, settings, distanceFunction, seed);
            DensityFunction arms = Densities.wired(access, settings, armsFunction, seed);
            DensityFunction channel = Densities.wired(access, settings, channelFunction, seed);
            DensityFunction wetStrength = Densities.wired(access, settings, wetFunction, seed);
            DensityFunction offset = Densities.wired(access, settings, offsetFunction, seed);
            DensityFunction marker = Densities.wired(access, settings, markerFunction, seed);

            SplittableRandom random = new SplittableRandom(seed ^ 0xF10D5L);
            int[] xs = new int[SHARE_POINTS];
            int[] zs = new int[SHARE_POINTS];
            List<List<Integer>> bands = new ArrayList<>();
            for (int band = 0; band <= 2 * SHARE_RADIUS / SHARE_BAND; band++) {
                bands.add(new ArrayList<>());
            }
            for (int i = 0; i < SHARE_POINTS; i++) {
                xs[i] = random.nextInt(-SHARE_RADIUS, SHARE_RADIUS);
                zs[i] = random.nextInt(-SHARE_RADIUS, SHARE_RADIUS);
                bands.get((zs[i] + SHARE_RADIUS) / SHARE_BAND).add(i);
            }
            boolean[] lands = new boolean[SHARE_POINTS];
            double[] strengths = new double[SHARE_POINTS];
            double[] wets = new double[SHARE_POINTS];
            double[] shoulders = new double[SHARE_POINTS];
            double[] bases = new double[SHARE_POINTS];
            double[] cuts = new double[SHARE_POINTS];
            Parallel.forEachRow(bands.size(), row -> {
                List<Integer> band = bands.get(row);
                band.sort(Comparator.comparingInt(i -> xs[i]));
                for (int i : band) {
                    DensityFunction.SinglePointContext at = new DensityFunction.SinglePointContext(xs[i], 0, zs[i]);
                    lands[i] = probe.continentalness(xs[i], zs[i]) >= OceanMetrics.SEA_BELOW;
                    strengths[i] = fjord.compute(at);
                    shoulders[i] = shoulder.compute(at);
                    bases[i] = 128 * (1 + offset.compute(at));
                    cuts[i] = cut.compute(at);
                    wets[i] = wetStrength.compute(at);
                }
            }, Parallel.Progress.NONE);
            for (int i = 0; i < SHARE_POINTS; i++) {
                boolean land = lands[i];
                double strengthHere = strengths[i];
                double shoulderHere = shoulders[i];
                double baseHere = bases[i];
                strengthRange[0] = Math.min(strengthRange[0], strengthHere);
                strengthRange[1] = Math.max(strengthRange[1], strengthHere);
                shoulderRange[0] = Math.min(shoulderRange[0], shoulderHere);
                shoulderRange[1] = Math.max(shoulderRange[1], shoulderHere);
                baseRange[0] = Math.min(baseRange[0], baseHere);
                baseRange[1] = Math.max(baseRange[1], baseHere);
                if (marked(wets[i], cuts[i])) {
                    shareAll++;
                    if (land) {
                        shareLand++;
                    }
                }
                if (land) {
                    landPoints++;
                    double raised = shoulderHere;
                    if (raised >= 0.1) {
                        shoulderLand10++;
                    }
                    if (raised >= 0.5) {
                        shoulderLand50++;
                    }
                }
            }

            int found = 0;
            for (int attempt = 0; found < regionsPerSeed && attempt < 20_000; attempt++) {
                int cx = random.nextInt(-SEARCH_RADIUS, SEARCH_RADIUS);
                int cz = random.nextInt(-SEARCH_RADIUS, SEARCH_RADIUS);
                double c = probe.continentalness(cx, cz);
                DensityFunction.SinglePointContext centre = new DensityFunction.SinglePointContext(cx, 0, cz);
                if (c < -0.15 || c > 0.1 || fjord.compute(centre) < 0.9 || cut.compute(centre) * 128 < REGION_CUT) {
                    continue;
                }
                found++;
                int x0 = Math.floorDiv(cx - SIZE / 2, 16) * 16;
                int z0 = Math.floorDiv(cz - SIZE / 2, 16) * 16;
                String name = "seed " + seed + " region " + found;
                progress.accept(name + " at " + cx + ", " + cz);
                regions.append(String.format(Locale.ROOT, "  %s: centre %d, %d%n", name, cx, cz));

                int n = SIZE * SIZE;
                float[] strength = new float[n];
                boolean[] marked = new boolean[n];
                boolean[] middle = new boolean[n];
                boolean[] arm = new boolean[n];
                float[] fromMiddle = new float[n];
                Parallel.forEachRow(SIZE, row -> {
                    for (int column = 0; column < SIZE; column++) {
                        DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x0 + column, 0, z0 + row);
                        double s = fjord.compute(point);
                        strength[row * SIZE + column] = (float) s;
                        marked[row * SIZE + column] = marked(wetStrength.compute(point), cut.compute(point));
                        double fromLine = distance.compute(point);
                        double main = channel.compute(point);
                        middle[row * SIZE + column] = fromLine <= MIDDLE_WITHIN * MIDDLE_WITHIN && main >= WATER_FROM;
                        fromMiddle[row * SIZE + column] = (float) Math.sqrt(Math.min(1.0e6, fromLine));
                        arm[row * SIZE + column] = arms.compute(point) >= ARM_FROM && main < 0.2 && cut.compute(point) * 128 >= ARM_CUT;
                    }
                }, Parallel.Progress.NONE);
                int[] ground = new int[n];
                boolean[] wet = new boolean[n];
                ChunkSampler sampler = probe.chunks(access);
                Parallel.forEachRow(CHUNKS * CHUNKS, index -> {
                    int chunkX = index % CHUNKS;
                    int chunkZ = index / CHUNKS;
                    ChunkSampler.Columns columns = sampler.fill(Math.floorDiv(x0, 16) + chunkX, Math.floorDiv(z0, 16) + chunkZ);
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            int at = (chunkZ * 16 + z) * SIZE + chunkX * 16 + x;
                            ground[at] = columns.ground()[z * 16 + x];
                            wet[at] = columns.wet(z * 16 + x) && !columns.lava()[z * 16 + x];
                        }
                    }
                }, Parallel.Progress.NONE);
                int sea = probe.seaLevel();
                int[] queue = new int[n];
                boolean[] seen = new boolean[n];
                for (int startAt = 0; startAt < n; startAt++) {
                    if (middle[startAt] && marked[startAt]) {
                        middleColumns++;
                    }
                    if (!arm[startAt] || seen[startAt]) {
                        continue;
                    }
                    int end = 0;
                    queue[end++] = startAt;
                    seen[startAt] = true;
                    int wetColumns = 0;
                    float nearest = Float.MAX_VALUE;
                    float farthest = 0;
                    for (int at = 0; at < end; at++) {
                        int i = queue[at];
                        wetColumns += wet[i] ? 1 : 0;
                        nearest = Math.min(nearest, fromMiddle[i]);
                        farthest = Math.max(farthest, fromMiddle[i]);
                        int x = i % SIZE;
                        int z = i / SIZE;
                        for (int k = 0; k < 4; k++) {
                            int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0);
                            int nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                            if (nx >= 0 && nz >= 0 && nx < SIZE && nz < SIZE && arm[nz * SIZE + nx] && !seen[nz * SIZE + nx]) {
                                seen[nz * SIZE + nx] = true;
                                queue[end++] = nz * SIZE + nx;
                            }
                        }
                    }
                    if (nearest <= ARM_JOINS && farthest - nearest >= ARM_LENGTH_MIN) {
                        armCount++;
                        armLength[(int) Math.min(armLength.length - 1, farthest)]++;
                        if (wetColumns >= ARM_WET_MIN) {
                            wetArmCount++;
                        }
                    }
                }

                boolean[] dry = new boolean[n];
                for (int i = 0; i < n; i++) {
                    dry[i] = !wet[i] && ground[i] >= sea - 1;
                }
                double[] toDry = OceanMetrics.distanceToLand(dry, SIZE);
                for (int z = 1; z < SIZE - 1; z++) {
                    for (int x = 1; x < SIZE - 1; x++) {
                        int i = z * SIZE + x;
                        float s = strength[i];
                        if (wet[i] && s >= WATER_FROM && marked[i]) {
                            depth[Math.max(0, Math.min(129, sea - 1 - ground[i]))]++;
                        }
                        if (wet[i] && middle[i] && marked[i]) {
                            width[(int) Math.min(width.length - 1, 2 * toDry[i])]++;
                            if (x >= WALL_RADIUS && z >= WALL_RADIUS && x < SIZE - WALL_RADIUS && z < SIZE - WALL_RADIUS && (x + z) % 7 == 0) {
                                int highest = Integer.MIN_VALUE;
                                for (int dz = -WALL_RADIUS; dz <= WALL_RADIUS; dz += 2) {
                                    for (int dx = -WALL_RADIUS; dx <= WALL_RADIUS; dx += 2) {
                                        if (dx * dx + dz * dz <= WALL_RADIUS * WALL_RADIUS) {
                                            highest = Math.max(highest, ground[i + dz * SIZE + dx]);
                                        }
                                    }
                                }
                                wallHeight[Math.max(0, Math.min(wallHeight.length - 1, highest - (sea - 1)))]++;
                            }
                        }
                        if (s >= TerrainLandforms.FJORD_BIOME_FROM && s < 0.9 && marked[i] && !wet[i] && ground[i] >= sea - 1 && ground[i] < sea - 1 + 40
                                && x >= SLOPE_HALF && z >= SLOPE_HALF && x < SIZE - SLOPE_HALF && z < SIZE - SLOPE_HALF) {
                            int east = ground[i + SLOPE_HALF];
                            int west = ground[i - SLOPE_HALF];
                            int south = ground[i + SLOPE_HALF * SIZE];
                            int north = ground[i - SLOPE_HALF * SIZE];
                            if (east != GeneratorProbe.NONE && west != GeneratorProbe.NONE && south != GeneratorProbe.NONE && north != GeneratorProbe.NONE) {
                                double gx = (east - west) / (2.0 * SLOPE_HALF);
                                double gz = (south - north) / (2.0 * SLOPE_HALF);
                                double slope = Math.sqrt(gx * gx + gz * gz);
                                lowerWallColumns++;
                                if (slope >= Math.tan(Math.toRadians(63))) {
                                    lowerWall63++;
                                }
                                if (slope >= Math.tan(Math.toRadians(50))) {
                                    lowerWall50++;
                                }
                            }
                        }
                        if (x % 8 == 0 && z % 8 == 0) {
                            int surfaceY = Math.max(sea, ground[i] + 1);
                            boolean biome = probe.biome(x0 + x, surfaceY, z0 + z).is(TerrainsBiomes.FJORD);
                            if (marked[i] && surfaceY > sea && !probe.biome(x0 + x, sea, z0 + z).is(TerrainsBiomes.FJORD)) {
                                caveBelowSurface++;
                            }
                            if (marked[i]) {
                                markedColumns++;
                                if (!biome) {
                                    markedOutsideBiome++;
                                }
                            } else if (biome) {
                                biomeOutsideMarked++;
                                if (mismatches.length() < 4000) {
                                    DensityFunction.SinglePointContext p = new DensityFunction.SinglePointContext(x0 + x, 0, z0 + z);
                                    mismatches.append(String.format(Locale.ROOT, "    %d, %d: strength %.4f, cut %.4f, marker %.3f, climate %s%n", x0 + x, z0 + z, fjord.compute(p), cut.compute(p) * 128, marker.compute(p), probe.climateAt(x0 + x, sea, z0 + z)));
                                }
                            }
                            if (biome) {
                                fjordBiomeColumns++;
                            }
                        }
                    }
                }
                if (images != null) {
                    writeImage(images.resolve(String.format(Locale.ROOT, "fjord-seed%d-region%d.png", seed, found)), ground, wet, strength, marked, sea);
                }
                if (images != null && seedIndex < viewSeeds && found == 1) {
                    progress.accept("views of " + name);
                    views(access, probe, GeneratorProbe.create("vanilla Default", vanilla, access, seed, heights), seed, cx, cz, acrossChannel(fjord, cx, cz), images);
                }

                int m = REACH_WINDOW / REACH_STEP;
                int rx0 = cx - REACH_WINDOW / 2;
                int rz0 = cz - REACH_WINDOW / 2;
                boolean[] reachSea = new boolean[m * m];
                boolean[] reachFjord = new boolean[m * m];
                Parallel.forEachRow(m, row -> {
                    for (int column = 0; column < m; column++) {
                        int x = rx0 + column * REACH_STEP;
                        int z = rz0 + row * REACH_STEP;
                        DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, 0, z);
                        boolean wetHere = 128 * (1 + offset.compute(point)) < sea - 1;
                        double s = fjord.compute(point);
                        boolean fjordHere = marked(wetStrength.compute(point), cut.compute(point));
                        reachSea[row * m + column] = wetHere && !fjordHere && probe.continentalness(x, z) < OPEN_SEA_BELOW;
                        reachFjord[row * m + column] = wetHere && fjordHere && s >= WATER_FROM;
                    }
                }, Parallel.Progress.NONE);
                double[] toOpenSea = OceanMetrics.distanceToLand(reachSea, m);
                double regionReach = 0;
                for (int row = 0; row < m; row++) {
                    for (int column = 0; column < m; column++) {
                        int i = row * m + column;
                        if (reachFjord[i]) {
                            double r = toOpenSea[i] * REACH_STEP;
                            int edge = Math.min(Math.min(row, column), Math.min(m - 1 - row, m - 1 - column)) * REACH_STEP;
                            if (r <= edge) {
                                reach[(int) Math.min(reach.length - 1, r)]++;
                                regionReach = Math.max(regionReach, r);
                            }
                        }
                    }
                }
                regions.append(String.format(Locale.ROOT, "    fjord water up to %.0f blocks from the open sea%n", regionReach));
            }
        }

        StringBuilder out = new StringBuilder();
        out.append("Landforms of the Terrains Default (phase 4)\n");
        out.append(String.format(Locale.ROOT, "Seeds %s (%.0f s)%n%n", Arrays.toString(seeds), (System.nanoTime() - start) / 1.0e9));
        out.append("Fjords\n");
        out.append(String.format(Locale.ROOT, "  fjord biome area (strength %.2f and up, cut %.0f blocks and up): %.3f%% of all points, %.3f%% of land (%d random points per seed within %d blocks)%n",
                TerrainLandforms.FJORD_BIOME_FROM, TerrainLandforms.FJORD_BIOME_CUT, 100.0 * shareAll / (seeds.length * (double) SHARE_POINTS), 100.0 * shareLand / Math.max(1, landPoints),
                SHARE_POINTS, SHARE_RADIUS));
        out.append(String.format(Locale.ROOT, "  ranges over the random points: fjord strength %.3f to %.3f, shoulder %.3f to %.3f, offset base height %.1f to %.1f%n",
                strengthRange[0], strengthRange[1], shoulderRange[0], shoulderRange[1], baseRange[0], baseRange[1]));
        out.append(String.format(Locale.ROOT, "  land raised along the fjords (shoulder share 0.1 and up): %.2f%% of land, 0.5 and up %.2f%%%n",
                100.0 * shoulderLand10 / Math.max(1, landPoints), 100.0 * shoulderLand50 / Math.max(1, landPoints)));
        out.append(regions);
        out.append(String.format(Locale.ROOT, "  water depth in the channels (strength %.1f and up): p10 %d, p50 %d, p90 %d, mean %.1f%n", WATER_FROM,
                percentile(depth, 0.1), percentile(depth, 0.5), percentile(depth, 0.9), mean(depth)));
        out.append(String.format(Locale.ROOT, "  width at the water line (within %.0f blocks of the middle line): p10 %d, p50 %d, p90 %d%n", MIDDLE_WITHIN,
                percentile(width, 0.1), percentile(width, 0.5), percentile(width, 0.9)));
        out.append(String.format(Locale.ROOT, "  highest ground within %d blocks of the middle line, above the water: p10 %d, p50 %d, p90 %d%n", WALL_RADIUS,
                percentile(wallHeight, 0.1), percentile(wallHeight, 0.5), percentile(wallHeight, 0.9)));
        double lineLength = middleColumns / (2 * MIDDLE_WITHIN);
        double perThousand = 1000.0 * armCount / Math.max(1, lineLength);
        out.append(String.format(Locale.ROOT, "  side arms: %d (%d with water) along %.0f blocks of channel, %.1f per 1000 blocks; they reach p50 %d, p90 %d blocks from the middle line%n",
                armCount, wetArmCount, lineLength, perThousand, percentile(armLength, 0.5), percentile(armLength, 0.9)));
        out.append(String.format(Locale.ROOT, "  lower walls (strength %.2f to 0.9, dry, up to 40 above the water): %d columns; slope over %d blocks above 50 degrees %.1f%%, above 63 degrees %.1f%%%n",
                TerrainLandforms.FJORD_BIOME_FROM, lowerWallColumns, 2 * SLOPE_HALF, 100.0 * lowerWall50 / Math.max(1, lowerWallColumns), 100.0 * lowerWall63 / Math.max(1, lowerWallColumns)));
        out.append(String.format(Locale.ROOT, "  fjord water by distance from the open sea (%d-block window, %d-block steps): p50 %d, p90 %d, p99 %d, max %d blocks%n", REACH_WINDOW, REACH_STEP,
                percentile(reach, 0.5), percentile(reach, 0.9), percentile(reach, 0.99), percentile(reach, 1.0)));
        out.append(String.format(Locale.ROOT, "  biome at the surface (at sea level over water), every 8th column: marked %d, fjord biome %d, marked but another biome %d, fjord biome but not marked %d; marked columns whose ground is above sea level and that have another biome at sea level, inside the rock: %d%n",
                markedColumns, fjordBiomeColumns, markedOutsideBiome, biomeOutsideMarked, caveBelowSurface));
        out.append(mismatches);
        double ratio = percentile(width, 0.9) / (double) Math.max(1, percentile(width, 0.1));
        out.append("\nTargets\n");
        target(out, "water width, p90 over p10", ratio, 2, 100);
        target(out, "water width p50, blocks", percentile(width, 0.5), 30, 70);
        target(out, "side arms per 1000 blocks of channel", perThousand, 2, 100);
        target(out, "highest ground within " + WALL_RADIUS + " blocks of the middle line above the water, p50", percentile(wallHeight, 0.5), 110, 400);
        return out.toString();
    }

    private static void target(StringBuilder out, String what, double value, double min, double max) {
        out.append(String.format(Locale.ROOT, "  %-5s %s: %.2f (%s to %s)%n", value >= min && value <= max ? "ok" : "MISS", what, value, min, max));
    }

    private static double acrossChannel(DensityFunction fjord, int x, int z) {
        double bestAngle = 0;
        int bestWidth = Integer.MAX_VALUE;
        for (int k = 0; k < 36; k++) {
            double angle = k * Math.PI / 36;
            int width = 0;
            for (int direction = -1; direction <= 1; direction += 2) {
                for (int step = 1; step < 400; step++) {
                    double px = x + direction * step * Math.cos(angle);
                    double pz = z + direction * step * Math.sin(angle);
                    if (fjord.compute(new DensityFunction.SinglePointContext((int) Math.floor(px), 0, (int) Math.floor(pz))) < WATER_FROM) {
                        break;
                    }
                    width++;
                }
            }
            if (width < bestWidth) {
                bestWidth = width;
                bestAngle = angle;
            }
        }
        return bestAngle;
    }

    private static void views(RegistryAccess access, GeneratorProbe terrains, GeneratorProbe vanilla, long seed, int cx, int cz, double angle, Path images) throws IOException {
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        CarvedChunks after = new CarvedChunks(terrains, access, seed, heights);
        CarvedChunks before = new CarvedChunks(vanilla, access, seed, heights);
        LandformViews.Decorator features = LandformViews.terrainsFeatures(access, terrains, seed);
        String name = "fjord-seed" + seed;
        int chunks = VIEW_CHUNKS;
        int originX = cx - chunks * 8;
        int originZ = cz - chunks * 8;
        LandformViews.Relief reliefAfter = LandformViews.relief(after, features, originX, originZ, chunks, VIEW_STEP);
        LandformViews.Relief reliefBefore = LandformViews.relief(before, LandformViews.NONE, originX, originZ, chunks, VIEW_STEP);
        int size = reliefAfter.size();
        int x0 = Math.floorDiv(originX, 16) * 16;
        int z0 = Math.floorDiv(originZ, 16) * 16;
        int blocks = chunks * 16;
        String area = String.format(Locale.ROOT, "Seed %d, %,d x %,d blocks from (%d, %d) to (%d, %d), 1 pixel = %d x %d blocks. North is up.",
                seed, blocks, blocks, x0, z0, x0 + blocks - 1, z0 + blocks - 1, VIEW_STEP, VIEW_STEP);
        long minPixels = (long) (0.002 * size * size);
        LandformViews.writePair(images, name + "-relief", size, size, reliefBefore.relief(), reliefAfter.relief(),
                "Fjord coast, top blocks shaded by slope. " + area + " Surface rules and the Terrains rock features only: no trees, plants or structures.",
                LandformViews.blockLegend("Top block", reliefBefore.seen(), reliefAfter.seen(), minPixels));
        List<String> biomeLegend = new ArrayList<>();
        biomeLegend.add("#Vanilla");
        biomeLegend.addAll(reliefBefore.biomeLegend(0.005, 12));
        biomeLegend.add("#Terrains");
        biomeLegend.addAll(reliefAfter.biomeLegend(0.005, 12));
        LandformViews.writePair(images, name + "-biomes", size, size, reliefBefore.biomes(), reliefAfter.biomes(),
                "Fjord coast, biomes at the surface, shaded by the terrain. " + area, biomeLegend);

        int sea = terrains.seaLevel();
        LandformViews.Section sectionAfter = LandformViews.section(after, features, cx, cz, angle, LandformViews.SECTION_LENGTH,
                LandformViews.SECTION_MIN_Y, LandformViews.SECTION_MAX_Y, LandformViews.SECTION_SCALE, sea);
        LandformViews.Section sectionBefore = LandformViews.section(before, LandformViews.NONE, cx, cz, angle, LandformViews.SECTION_LENGTH,
                LandformViews.SECTION_MIN_Y, LandformViews.SECTION_MAX_Y, LandformViews.SECTION_SCALE, sea);
        double half = (LandformViews.SECTION_LENGTH - 1) / 2.0;
        LandformViews.writePair(images, name + "-section", sectionAfter.width(), sectionAfter.height(), sectionBefore.rgb(), sectionAfter.rgb(),
                String.format(Locale.ROOT, "Fjord, section across the channel: seed %d, from (%.0f, %.0f) to (%.0f, %.0f) through (%d, %d), y %d to %d, 1 block = %d pixels. "
                                + "Black: air and caves; dotted line: sea level. No carver caves, ores or trees.",
                        seed, cx - half * Math.cos(angle), cz - half * Math.sin(angle), cx + half * Math.cos(angle), cz + half * Math.sin(angle), cx, cz,
                        LandformViews.SECTION_MIN_Y, LandformViews.SECTION_MAX_Y, LandformViews.SECTION_SCALE),
                LandformViews.blockLegend("Blocks", sectionBefore.seen(), sectionAfter.seen(), 40));
    }

    private static void writeImage(Path file, int[] ground, boolean[] wet, float[] strength, boolean[] marked, int sea) throws IOException {
        int w = SIZE / 2;

        int width = 2 * w + 8;
        int[] rgb = new int[width * w];
        Arrays.fill(rgb, MapColors.VOID);
        for (int pz = 0; pz < w; pz++) {
            for (int px = 0; px < w; px++) {
                int i = (pz * 2) * SIZE + px * 2;
                int color = wet[i] ? MapColors.lerp(0x9AD6F0, 0x0B1A45, Math.max(0, Math.min(1, (sea - 1 - ground[i]) / 64.0)))
                        : MapColors.land(ground[i]);
                if (!wet[i]) {
                    int east = ground[Math.min(ground.length - 1, i + 2)];
                    color = MapColors.shade(color, Math.max(0.55, Math.min(1.3, 1 + (ground[i] - east) * 0.06)));
                }
                rgb[pz * width + px] = color;
                float s = strength[i];
                rgb[pz * width + w + 8 + px] = marked[i] ? MapColors.lerp(color, 0xE0402A, 0.25 + 0.45 * Math.min(1, s))
                        : s > 0 ? MapColors.lerp(MapColors.shade(color, 0.7), 0xE0A02A, Math.min(1, s) * 0.35) : MapColors.shade(color, 0.5);
            }
        }
        Png.write(file, width, w, rgb, 1);
    }

    private static int percentile(long[] histogram, double p) {
        long total = 0;
        for (long count : histogram) {
            total += count;
        }
        if (total == 0) {
            return -1;
        }
        long target = (long) Math.ceil(p * total);
        long seen = 0;
        for (int i = 0; i < histogram.length; i++) {
            seen += histogram[i];
            if (seen >= target && histogram[i] > 0 || seen >= target && p < 1) {
                return i;
            }
        }
        return histogram.length - 1;
    }

    private static double mean(long[] histogram) {
        double total = 0;
        long count = 0;
        for (int i = 0; i < histogram.length; i++) {
            total += (double) i * histogram[i];
            count += histogram[i];
        }
        return count == 0 ? Double.NaN : total / count;
    }
}

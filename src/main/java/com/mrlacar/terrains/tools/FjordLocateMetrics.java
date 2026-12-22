package com.mrlacar.terrains.tools;

import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.worldgen.Fjords;
import com.mrlacar.terrains.worldgen.TerrainLandforms;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.Locale;
import java.util.function.Consumer;

final class FjordLocateMetrics {
    private static final int RADIUS = 6400;
    private static final int STEP = 32;
    private static final int VERTICAL_STEP = 64;
    private static final int ORIGINS = 12;
    private static final int RING = 4000;
    private static final int LOOK = 160;
    private static final int LOOK_STEP = 4;
    private static final int NEAR = 64;
    private static final int WALL = 20;
    private static final int WALL_WITHIN = 128;
    private static final double WATER_FROM = 0.5;
    private static final double SEEN_SHARE = 0.95;

    private FjordLocateMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        LevelReader level = LocateCheck.heightsOnly(heights);
        DensityFunction fjordFunction = Densities.decode(access, "\"" + TerrainLandforms.FJORD + "\"");
        DensityFunction channelFunction = Densities.decode(access, "\"" + Fjords.CHANNEL + "\"");
        DensityFunction armsFunction = Densities.decode(access, "\"" + Fjords.ARMS + "\"");
        DensityFunction cutFunction = Densities.decode(access, "\"" + TerrainLandforms.FJORD_CUT + "\"");
        DensityFunction floorFunction = Densities.decode(access, "\"" + TerrainLandforms.FJORD_FLOOR + "\"");
        DensityFunction armFloorFunction = Densities.decode(access, "\"terrains:overworld/fjord_arm_floor\"");
        DensityFunction landFunction = Densities.decode(access, "\"" + TerrainLandforms.FJORD_LAND + "\"");
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "Fjord locate check: /locate biome terrains:fjord (radius %d, step %d, every %d blocks up and down) from %d places on a %d-block ring per seed,%n",
                RADIUS, STEP, VERTICAL_STEP, ORIGINS, RING));
        out.append(String.format(Locale.ROOT, "then the ground within %d blocks of each place it finds (every %d blocks); fjord water is water where the fjord strength is %.1f and up%n%n",
                LOOK, LOOK_STEP, WATER_FROM));
        int total = 0;
        int found = 0;
        int seen = 0;
        long biomeColumns = 0;
        long biomeNearWater = 0;
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", terrains, access, seed, heights);
            NoiseGeneratorSettings settings = probe.generator().generatorSettings().value();
            DensityFunction fjord = Densities.wired(access, settings, fjordFunction, seed);
            DensityFunction channel = Densities.wired(access, settings, channelFunction, seed);
            DensityFunction arms = Densities.wired(access, settings, armsFunction, seed);
            DensityFunction cut = Densities.wired(access, settings, cutFunction, seed);
            DensityFunction floor = Densities.wired(access, settings, floorFunction, seed);
            DensityFunction armFloor = Densities.wired(access, settings, armFloorFunction, seed);
            DensityFunction land = Densities.wired(access, settings, landFunction, seed);
            BiomeSource source = probe.generator().getBiomeSource();
            Climate.Sampler sampler = probe.random().sampler();
            int sea = probe.seaLevel();
            for (int o = 0; o < ORIGINS; o++) {
                double angle = 2 * Math.PI * o / ORIGINS;
                BlockPos origin = new BlockPos((int) Math.round(RING * Math.cos(angle)), 70, (int) Math.round(RING * Math.sin(angle)));
                total++;
                Pair<BlockPos, Holder<Biome>> hit = source.findClosestBiome3d(origin, RADIUS, STEP, VERTICAL_STEP, holder -> holder.is(TerrainsBiomes.FJORD), sampler, level);
                if (hit == null) {
                    String line = String.format(Locale.ROOT, "seed %d from %d, %d: not found", seed, origin.getX(), origin.getZ());
                    out.append(line).append('\n');
                    progress.accept(line);
                    continue;
                }
                found++;
                BlockPos p = hit.getFirst();
                int n = 2 * LOOK / LOOK_STEP + 1;
                boolean[] water = new boolean[n * n];
                boolean[] wetAny = new boolean[n * n];
                int[] ground = new int[n * n];
                boolean[] biome = new boolean[n * n];
                Parallel.forEachRow(n, row -> {
                    for (int column = 0; column < n; column++) {
                        int x = p.getX() - LOOK + column * LOOK_STEP;
                        int z = p.getZ() - LOOK + row * LOOK_STEP;
                        GeneratorProbe.Surface s = probe.surface(x, z);
                        boolean wet = s.wet() && !s.lava() && s.fluidTop() >= sea - 1;
                        wetAny[row * n + column] = wet;
                        ground[row * n + column] = s.ground();
                        water[row * n + column] = wet && fjord.compute(new DensityFunction.SinglePointContext(x, 0, z)) >= WATER_FROM;
                        biome[row * n + column] = probe.biome(x, Math.max(sea, s.ground() + 1), z).is(TerrainsBiomes.FJORD);
                    }
                }, Parallel.Progress.NONE);
                int middle = n / 2;
                double nearestWater = Double.MAX_VALUE;
                double nearestAny = Double.MAX_VALUE;
                int highest = Integer.MIN_VALUE;
                for (int row = 0; row < n; row++) {
                    for (int column = 0; column < n; column++) {
                        double d = LOOK_STEP * Math.hypot(row - middle, column - middle);
                        if (water[row * n + column]) {
                            nearestWater = Math.min(nearestWater, d);
                        }
                        if (wetAny[row * n + column]) {
                            nearestAny = Math.min(nearestAny, d);
                        }
                        if (d <= WALL_WITHIN) {
                            highest = Math.max(highest, ground[row * n + column]);
                        }
                    }
                }
                int inner = (LOOK - NEAR) / LOOK_STEP;
                int near = NEAR / LOOK_STEP;
                long localColumns = 0;
                long localNear = 0;
                for (int row = middle - inner; row <= middle + inner; row++) {
                    for (int column = middle - inner; column <= middle + inner; column++) {
                        if (!biome[row * n + column]) {
                            continue;
                        }
                        localColumns++;
                        boolean close = false;
                        for (int dz = -near; dz <= near && !close; dz++) {
                            for (int dx = -near; dx <= near; dx++) {
                                if (dx * dx + dz * dz <= near * near && water[(row + dz) * n + column + dx]) {
                                    close = true;
                                    break;
                                }
                            }
                        }
                        if (close) {
                            localNear++;
                        }
                    }
                }
                biomeColumns += localColumns;
                biomeNearWater += localNear;
                boolean ok = nearestWater <= NEAR && highest >= sea - 1 + WALL;
                if (ok) {
                    seen++;
                }
                GeneratorProbe.Surface here = probe.surface(p.getX(), p.getZ());
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(p.getX(), 0, p.getZ());
                String line = String.format(Locale.ROOT,
                        "%s seed %d from %d, %d: found %d %d %d (%d blocks); ground %d%s; strength %.2f (channel %.2f, arms %.2f), cut %.0f; land %.0f, channel floor %.0f, arm floor %.0f; fjord water %s, any water %s, highest ground within %d: %d; fjord biome columns with fjord water within %d: %d of %d",
                        ok ? "  " : "!!", seed, origin.getX(), origin.getZ(), p.getX(), p.getY(), p.getZ(), (int) Math.sqrt(p.distSqr(origin)),
                        here.ground(), here.wet() ? " (water to " + here.fluidTop() + ")" : "",
                        fjord.compute(point), channel.compute(point), arms.compute(point), 128 * cut.compute(point),
                        blocks(land.compute(point)), blocks(floor.compute(point)), blocks(armFloor.compute(point)),
                        nearestWater == Double.MAX_VALUE ? "none within " + LOOK : (int) nearestWater + " blocks away",
                        nearestAny == Double.MAX_VALUE ? "none within " + LOOK : (int) nearestAny + " blocks away",
                        WALL_WITHIN, highest,
                        NEAR, localNear, localColumns);
                out.append(line).append('\n');
                progress.accept(line);
            }
        }
        out.append('\n');
        out.append(String.format(Locale.ROOT, "%d of %d searches found the biome; %d of them have fjord water within %d blocks; %.1f%% of the fjord biome columns near them have fjord water within %d blocks (%.0f s)%n",
                found, total, seen, NEAR, 100.0 * biomeNearWater / Math.max(1, biomeColumns), NEAR, (System.nanoTime() - start) / 1e9));
        out.append("\nTargets\n");
        out.append(found == total ? "  PASS" : "  FAIL").append("  every search finds the fjord biome  [").append(found).append(" of ").append(total).append("]\n");
        out.append(seen == found ? "  PASS" : "  FAIL").append("  every place found has fjord water within " + NEAR + " blocks and ground at least ").append(WALL).append(" above the water within ").append(WALL_WITHIN).append(" blocks  [").append(seen).append(" of ").append(found).append("]\n");
        double share = biomeNearWater / (double) Math.max(1, biomeColumns);
        out.append(share >= SEEN_SHARE ? "  PASS" : "  FAIL").append(String.format(Locale.ROOT, "  at least %.0f%% of the fjord biome columns have fjord water within %d blocks  [%.1f%%]%n",
                100 * SEEN_SHARE, NEAR, 100 * share));
        return out.toString();
    }

    private static double blocks(double offset) {
        return 128 * (1 + offset);
    }
}

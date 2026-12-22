package com.mrlacar.terrains.worldgen.wild;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.List;

final class WildColumns {
    enum Cover { NONE, ALL, MIXED }

    static final int GRID = 4;
    private static final int GRID_POINTS = 16 / GRID + 1;
    private static final ThreadLocal<Survey> CURRENT = new ThreadLocal<>();

    private record Survey(WorldGenLevel level, int chunkX, int chunkZ, List<Holder<Biome>> biomes) {
    }

    private WildColumns() {
    }

    static void open(WorldGenLevel level, int chunkX, int chunkZ) {
        CURRENT.set(new Survey(level, chunkX, chunkZ, survey(level, chunkX, chunkZ)));
    }

    static void close() {
        CURRENT.remove();
    }

    static boolean any(HolderSet<Biome> set) {
        Survey current = CURRENT.get();
        if (current == null) {
            return true;
        }
        for (Holder<Biome> biome : current.biomes()) {
            if (set.contains(biome)) {
                return true;
            }
        }
        return false;
    }

    static Cover cover(WorldGenLevel level, int minX, int minZ, HolderSet<Biome> set) {
        Survey current = CURRENT.get();
        List<Holder<Biome>> biomes = current != null && current.level() == level && current.chunkX() == minX >> 4 && current.chunkZ() == minZ >> 4
                ? current.biomes() : survey(level, minX >> 4, minZ >> 4);
        boolean any = false;
        boolean all = true;
        for (Holder<Biome> biome : biomes) {
            if (set.contains(biome)) {
                any = true;
            } else {
                all = false;
            }
        }
        return !any ? Cover.NONE : all ? Cover.ALL : Cover.MIXED;
    }

    private static List<Holder<Biome>> survey(WorldGenLevel level, int chunkX, int chunkZ) {
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                low = Math.min(low, level.getHeight(Heightmap.Types.OCEAN_FLOOR, minX + dx, minZ + dz));
                high = Math.max(high, level.getHeight(Heightmap.Types.WORLD_SURFACE, minX + dx, minZ + dz));
            }
        }
        int qx0 = (minX - 2) >> 2;
        int qz0 = (minZ - 2) >> 2;
        int qx1 = ((minX + 13) >> 2) + 1;
        int qz1 = ((minZ + 13) >> 2) + 1;
        int qy0 = ((low - 2) >> 2) - 1;
        int qy1 = ((high - 2) >> 2) + 2;
        List<Holder<Biome>> found = new ArrayList<>(4);
        for (int qy = qy0; qy <= qy1; qy++) {
            for (int qz = qz0; qz <= qz1; qz++) {
                for (int qx = qx0; qx <= qx1; qx++) {
                    Holder<Biome> biome = level.getNoiseBiome(qx, qy, qz);
                    if (!found.contains(biome)) {
                        found.add(biome);
                    }
                }
            }
        }
        return found;
    }

    static float[] grid(NormalNoise noise, int minX, int minZ, double scale, int channel) {
        float[] values = new float[GRID_POINTS * GRID_POINTS];
        for (int j = 0; j < GRID_POINTS; j++) {
            for (int i = 0; i < GRID_POINTS; i++) {
                values[j * GRID_POINTS + i] = (float) WildFeatures.noise(noise, minX + i * GRID, minZ + j * GRID, scale, channel);
            }
        }
        return values;
    }

    static float at(float[] grid, int dx, int dz) {
        int i = dx / GRID;
        int j = dz / GRID;
        float fx = (dx - i * GRID) / (float) GRID;
        float fz = (dz - j * GRID) / (float) GRID;
        int k = j * GRID_POINTS + i;
        float top = grid[k] + fx * (grid[k + 1] - grid[k]);
        float bottom = grid[k + GRID_POINTS] + fx * (grid[k + GRID_POINTS + 1] - grid[k + GRID_POINTS]);
        return top + fz * (bottom - top);
    }

    static double slope(float[] grid, int dx, int dz) {
        int k = dz / GRID * GRID_POINTS + dx / GRID;
        double east = 0.5 * (grid[k + 1] - grid[k] + grid[k + GRID_POINTS + 1] - grid[k + GRID_POINTS]) / GRID;
        double south = 0.5 * (grid[k + GRID_POINTS] - grid[k] + grid[k + GRID_POINTS + 1] - grid[k + 1]) / GRID;
        return Math.sqrt(east * east + south * south);
    }

    static boolean near(float[] grid, double least, double reach) {
        boolean above = false;
        boolean below = false;
        double steepest = least;
        for (int dz = 0; dz < 16; dz += GRID) {
            for (int dx = 0; dx < 16; dx += GRID) {
                steepest = Math.max(steepest, slope(grid, dx, dz));
            }
        }
        for (float value : grid) {
            above |= value > -reach * steepest;
            below |= value < reach * steepest;
        }
        return above && below;
    }
}

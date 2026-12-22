package com.mrlacar.terrains.worldgen;

import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.Arrays;

public final class MonumentDepth {
    public static final int VANILLA_Y = 39;
    public static final int LOWEST_Y = 0;
    public static final int SIZE = 58;
    public static final int REACH = 29;
    static final int GRID = 5;
    private static final ThreadLocal<Integer> BASE = new ThreadLocal<>();

    private MonumentDepth() {
    }

    public static int baseY(ChunkGenerator generator, LevelHeightAccessor heights, RandomState random, ChunkPos chunk) {
        int minX = chunk.getMinBlockX() - REACH;
        int minZ = chunk.getMinBlockZ() - REACH;
        int[] floors = new int[GRID * GRID];
        int n = 0;
        for (int i = 0; i < GRID; i++) {
            for (int j = 0; j < GRID; j++) {
                int x = minX + i * (SIZE - 1) / (GRID - 1);
                int z = minZ + j * (SIZE - 1) / (GRID - 1);
                floors[n++] = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heights, random);
            }
        }
        Arrays.sort(floors);
        return Mth.clamp(floors[floors.length / 2], LOWEST_Y, VANILLA_Y);
    }

    public static void set(int y) {
        BASE.set(y);
    }

    public static void clear() {
        BASE.remove();
    }

    public static int apply(int vanilla) {
        Integer y = BASE.get();
        return y == null ? vanilla : y;
    }
}

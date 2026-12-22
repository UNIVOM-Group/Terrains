package com.mrlacar.terrains.worldgen;

import com.mrlacar.terrains.worldgen.landform.LandformField;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;


public final class ChunkGrid {
    private static final int STEP = 4;
    private static final int POINTS = 16 / STEP + 1;
    private static final double OCTAVE = 32;

    @FunctionalInterface
    public interface Value {
        double at(int x, int z);
    }

    private ChunkGrid() {
    }

    public static float[] of(ChunkAccess chunk, Value value) {
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        float[] grid = new float[POINTS * POINTS];
        for (int j = 0; j < POINTS; j++) {
            for (int i = 0; i < POINTS; i++) {
                grid[j * POINTS + i] = (float) value.at(minX + i * STEP, minZ + j * STEP);
            }
        }
        return grid;
    }

    public static float[] noise(ChunkAccess chunk, NormalNoise noise, double length, double channel) {
        double scale = OCTAVE / length;
        return of(chunk, (x, z) -> noise.getValue(x * scale, channel, z * scale));
    }

    public static float at(float[] grid, int x, int z) {
        int i = x / STEP;
        int j = z / STEP;
        float fx = (float) (x % STEP) / STEP;
        float fz = (float) (z % STEP) / STEP;
        int c = j * POINTS + i;
        return Mth.lerp(fz, Mth.lerp(fx, grid[c], grid[c + 1]), Mth.lerp(fx, grid[c + POINTS], grid[c + POINTS + 1]));
    }

    public static int[] tops(ChunkAccess chunk) {
        int[] tops = new int[256];
        for (int i = 0; i < 256; i++) {
            tops[i] = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, i & 15, i >> 4);
        }
        return tops;
    }

    public static int top(int[] tops, int x, int z) {
        return tops[Mth.clamp(z, 0, 15) << 4 | Mth.clamp(x, 0, 15)];
    }

    public static int lowest(int[] tops, int x, int z) {
        return Math.min(Math.min(top(tops, x - 1, z), top(tops, x + 1, z)), Math.min(top(tops, x, z - 1), top(tops, x, z + 1)));
    }

    public static int highest(int[] tops, int x, int z) {
        return Math.max(Math.max(top(tops, x - 1, z), top(tops, x + 1, z)), Math.max(top(tops, x, z - 1), top(tops, x, z + 1)));
    }

    public static boolean usable(@Nullable LandformField field) {
        return field != null && field.noise() != null;
    }
}

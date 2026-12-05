package com.mrlacar.terrains.tools;

import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Compares two generators block by block on a grid of terrain columns (full height, so caves, aquifers and
 * ore veins count too) and biome by biome at several heights.
 */
public final class GeneratorComparison {
    /** Biome sample heights: deep caves, caves, mid underground, sea level, hills, mountains. */
    private static final int[] BIOME_HEIGHTS = {-56, -16, 32, 63, 100, 160};
    private static final int MAX_EXAMPLES = 8;

    private GeneratorComparison() {
    }

    public record Result(int columns, int differentColumns, int biomeSamples, int differentBiomes, List<String> examples) {
        public boolean identical() {
            return differentColumns == 0 && differentBiomes == 0;
        }

        public String summary() {
            return String.format(Locale.ROOT, "%d/%d columns differ, %d/%d biome samples differ",
                    differentColumns, columns, differentBiomes, biomeSamples);
        }
    }

    public static Result compare(GeneratorProbe a, GeneratorProbe b, int centerX, int centerZ, int radius, int step, Parallel.Progress progress) {
        int size = TerrainMap.sizeFor(radius, step);
        int originX = centerX - size / 2 * step;
        int originZ = centerZ - size / 2 * step;
        int minY = Math.max(a.minY(), b.minY());
        int maxY = Math.min(a.maxY(), b.maxY());
        AtomicInteger differentColumns = new AtomicInteger();
        AtomicInteger differentBiomes = new AtomicInteger();
        List<String> examples = Collections.synchronizedList(new ArrayList<>());
        Parallel.forEachRow(size, row -> {
            int z = originZ + row * step;
            for (int column = 0; column < size; column++) {
                int x = originX + column * step;
                NoiseColumn first = a.column(x, z);
                NoiseColumn second = b.column(x, z);
                for (int y = maxY - 1; y >= minY; y--) {
                    BlockState stateA = first.getBlock(y);
                    BlockState stateB = second.getBlock(y);
                    if (stateA != stateB) {
                        differentColumns.incrementAndGet();
                        example(examples, String.format(Locale.ROOT, "block at (%d, %d, %d): %s vs %s", x, y, z, stateA, stateB));
                        break;
                    }
                }
                for (int y : BIOME_HEIGHTS) {
                    String biomeA = GeneratorProbe.biomeName(a.biome(x, y, z));
                    String biomeB = GeneratorProbe.biomeName(b.biome(x, y, z));
                    if (!biomeA.equals(biomeB)) {
                        differentBiomes.incrementAndGet();
                        example(examples, String.format(Locale.ROOT, "biome at (%d, %d, %d): %s vs %s", x, y, z, biomeA, biomeB));
                    }
                }
            }
        }, progress);
        int columns = size * size;
        return new Result(columns, differentColumns.get(), columns * BIOME_HEIGHTS.length, differentBiomes.get(), List.copyOf(examples));
    }

    private static void example(List<String> examples, String text) {
        synchronized (examples) {
            if (examples.size() < MAX_EXAMPLES) {
                examples.add(text);
            }
        }
    }
}

package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainShape;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * A block-by-block map of 512 x 512 blocks of noise terrain (caves included, no carvers or features), with a
 * contour line at every 1-block height change: flat ground shows as plain colour, bumps and pits as rings.
 */
final class DetailMap {
    static final int CHUNKS = 32;
    static final int SIZE = CHUNKS * ChunkSampler.WIDTH;

    private final String label;
    private final int originX;
    private final int originZ;
    private final int seaLevel;
    private final int[] ground;
    private final int[] fluidTop;
    private final boolean[] lava;
    private final long millis;

    private DetailMap(String label, int originX, int originZ, int seaLevel, int[] ground, int[] fluidTop, boolean[] lava, long millis) {
        this.label = label;
        this.originX = originX;
        this.originZ = originZ;
        this.seaLevel = seaLevel;
        this.ground = ground;
        this.fluidTop = fluidTop;
        this.lava = lava;
        this.millis = millis;
    }

    /** A place to look at: the centre of the map and what is there. */
    record Spot(int x, int z, String biome, double erosion) {
        String describe() {
            return String.format(Locale.ROOT, "centre (%d, %d), %s, erosion %.2f", x, z, biome, erosion);
        }
    }

    /**
     * The nearest plains to (0, 0), on a 128-block grid: inland, at flat-land erosion, away from rivers, with the
     * plains biome on the surface.
     */
    static Spot findPlains(GeneratorProbe probe) {
        int grid = 128;
        for (int ring = 0; ring <= 64; ring++) {
            for (int i = -ring; i <= ring; i++) {
                for (int j = -ring; j <= ring; j++) {
                    if (Math.max(Math.abs(i), Math.abs(j)) != ring) {
                        continue;
                    }
                    int x = i * grid;
                    int z = j * grid;
                    if (probe.continentalness(x, z) < -0.05) {
                        continue;
                    }
                    double erosion = probe.erosion(x, z);
                    if (erosion < TerrainShape.FLAT + 0.05 || Math.abs(probe.weirdness(x, z)) < 0.15) {
                        continue;
                    }
                    String biome = GeneratorProbe.biomeName(probe.biome(x, probe.seaLevel() + 4, z));
                    if (biome.equals("minecraft:plains")) {
                        return new Spot(x, z, biome, erosion);
                    }
                }
            }
        }
        return new Spot(0, 0, "no plains found near (0, 0)", probe.erosion(0, 0));
    }

    static DetailMap sample(String label, ChunkSampler sampler, int centerX, int centerZ, Parallel.Progress progress) {
        long start = System.nanoTime();
        int firstChunkX = Math.floorDiv(centerX, ChunkSampler.WIDTH) - CHUNKS / 2;
        int firstChunkZ = Math.floorDiv(centerZ, ChunkSampler.WIDTH) - CHUNKS / 2;
        int[] ground = new int[SIZE * SIZE];
        int[] fluidTop = new int[SIZE * SIZE];
        boolean[] lava = new boolean[SIZE * SIZE];
        Parallel.forEachRow(CHUNKS * CHUNKS, chunk -> {
            int chunkColumn = chunk % CHUNKS;
            int chunkRow = chunk / CHUNKS;
            ChunkSampler.Columns columns = sampler.fill(firstChunkX + chunkColumn, firstChunkZ + chunkRow);
            for (int z = 0; z < ChunkSampler.WIDTH; z++) {
                for (int x = 0; x < ChunkSampler.WIDTH; x++) {
                    int from = z * ChunkSampler.WIDTH + x;
                    int to = (chunkRow * ChunkSampler.WIDTH + z) * SIZE + chunkColumn * ChunkSampler.WIDTH + x;
                    ground[to] = columns.ground()[from];
                    fluidTop[to] = columns.fluidTop()[from];
                    lava[to] = columns.lava()[from];
                }
            }
        }, progress);
        long millis = (System.nanoTime() - start) / 1_000_000L;
        return new DetailMap(label, firstChunkX * ChunkSampler.WIDTH, firstChunkZ * ChunkSampler.WIDTH, sampler.seaLevel(), ground, fluidTop, lava, millis);
    }

    private boolean dry(int index) {
        return fluidTop[index] == GeneratorProbe.NONE && ground[index] != GeneratorProbe.NONE;
    }

    /** Writes {@code <name>.png}; returns a short description with the chunk height ranges. */
    String write(Path folder, String name, Spot spot) throws IOException {
        Files.createDirectories(folder);
        Png.write(folder.resolve(name + ".png"), SIZE, SIZE, render(), 1);

        int[] ranges = new int[5];
        String[] rangeNames = {"0", "1", "2", "3-4", "5+"};
        int dryChunks = 0;
        int dryColumns = 0;
        for (int chunkRow = 0; chunkRow < CHUNKS; chunkRow++) {
            for (int chunkColumn = 0; chunkColumn < CHUNKS; chunkColumn++) {
                int min = Integer.MAX_VALUE;
                int max = Integer.MIN_VALUE;
                int dry = 0;
                for (int z = 0; z < ChunkSampler.WIDTH; z++) {
                    for (int x = 0; x < ChunkSampler.WIDTH; x++) {
                        int index = (chunkRow * ChunkSampler.WIDTH + z) * SIZE + chunkColumn * ChunkSampler.WIDTH + x;
                        if (dry(index)) {
                            dry++;
                            min = Math.min(min, ground[index]);
                            max = Math.max(max, ground[index]);
                        }
                    }
                }
                dryColumns += dry;
                if (dry == ChunkSampler.WIDTH * ChunkSampler.WIDTH) {
                    dryChunks++;
                    int range = max - min;
                    ranges[range <= 2 ? range : range <= 4 ? 3 : 4]++;
                }
            }
        }
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "%s.png: %s, %s%n", name, label, spot.describe()));
        out.append(String.format(Locale.ROOT, "  blocks x %d to %d, z %d to %d; dry land %.1f %%; %.1f s%n",
                originX, originX + SIZE - 1, originZ, originZ + SIZE - 1, 100.0 * dryColumns / (SIZE * SIZE), millis / 1000.0));
        out.append(String.format(Locale.ROOT, "  height range inside fully dry chunks (%d chunks):", dryChunks));
        for (int i = 0; i < ranges.length; i++) {
            out.append(String.format(Locale.ROOT, "  %s: %.0f %%", rangeNames[i], dryChunks == 0 ? 0 : 100.0 * ranges[i] / dryChunks));
        }
        out.append('\n');
        return out.toString();
    }

    private int[] render() {
        int[] rgb = new int[SIZE * SIZE];
        for (int row = 0; row < SIZE; row++) {
            for (int column = 0; column < SIZE; column++) {
                int index = row * SIZE + column;
                int color;
                if (ground[index] == GeneratorProbe.NONE && fluidTop[index] == GeneratorProbe.NONE) {
                    color = MapColors.VOID;
                } else if (fluidTop[index] != GeneratorProbe.NONE) {
                    if (lava[index]) {
                        color = MapColors.LAVA;
                    } else if (fluidTop[index] >= seaLevel) {
                        color = MapColors.RAISED_WATER;
                    } else {
                        color = MapColors.water(ground[index] == GeneratorProbe.NONE ? 64 : fluidTop[index] - ground[index]);
                    }
                } else {
                    color = MapColors.shade(MapColors.land(ground[index]), hillshade(row, column));
                    if (isStep(row, column)) {
                        color = MapColors.shade(color, 0.7);
                    }
                }
                rgb[index] = color;
            }
        }
        return rgb;
    }

    private int top(int row, int column) {
        row = Math.max(0, Math.min(SIZE - 1, row));
        column = Math.max(0, Math.min(SIZE - 1, column));
        int index = row * SIZE + column;
        int top = fluidTop[index] != GeneratorProbe.NONE ? fluidTop[index] : ground[index];
        return top == GeneratorProbe.NONE ? seaLevel : top;
    }

    private double hillshade(int row, int column) {
        double slope = ((top(row, column - 1) - top(row, column + 1)) + (top(row - 1, column) - top(row + 1, column))) / 2.0;
        return Math.max(0.65, Math.min(1.25, 1.0 + 0.12 * slope));
    }

    /** True where the ground is higher than its right or lower neighbour: a 1-block contour line. */
    private boolean isStep(int row, int column) {
        int here = ground[row * SIZE + column];
        if (column + 1 < SIZE && dry(row * SIZE + column + 1) && ground[row * SIZE + column + 1] != here) {
            return true;
        }
        return row + 1 < SIZE && dry((row + 1) * SIZE + column) && ground[(row + 1) * SIZE + column] != here;
    }
}

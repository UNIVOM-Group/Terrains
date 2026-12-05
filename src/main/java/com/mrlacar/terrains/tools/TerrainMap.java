package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainShape;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A square grid of terrain samples around a centre: raw noise terrain height, water and lava, and the
 * surface biome. Renders a biome map and a height map and writes a text report with the statistics used to
 * tune the terrain (land cover, height distribution, slope, biome shares).
 */
public final class TerrainMap {
    /** Largest grid edge the in-game command accepts (1024 x 1024 samples is about a minute of work on a desktop CPU). */
    public static final int MAX_SIZE = 1024;
    /** Largest grid edge at all (the headless wide maps use 2048). */
    private static final int LARGEST_SIZE = 4096;
    private static final int TARGET_IMAGE_SIZE = 512;
    /** Continentalness from this up: inland, past the coast. */
    private static final double INLAND_FROM = -0.11;
    private static final String[] BAND_NAMES = {"mountains (erosion below -0.375)", "hills and plateaus (erosion -0.375 to 0.05)",
            "flat land (erosion 0.05 and up)"};

    private final String label;
    private final long seed;
    private final int centerX;
    private final int centerZ;
    private final int radius;
    private final int step;
    private final int size;
    private final int seaLevel;
    private final int[] ground;
    private final int[] fluidTop;
    private final boolean[] lava;
    private final String[] biomes;
    /** Erosion band of each sample: 0 mountains, 1 hills and plateaus, 2 flat land; -1 where not inland. */
    private final byte[] bands;
    private final long millis;

    private TerrainMap(String label, long seed, int centerX, int centerZ, int radius, int step, int size, int seaLevel,
                       int[] ground, int[] fluidTop, boolean[] lava, String[] biomes, byte[] bands, long millis) {
        this.label = label;
        this.seed = seed;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.radius = radius;
        this.step = step;
        this.size = size;
        this.seaLevel = seaLevel;
        this.ground = ground;
        this.fluidTop = fluidTop;
        this.lava = lava;
        this.biomes = biomes;
        this.bands = bands;
        this.millis = millis;
    }

    public static int sizeFor(int radius, int step) {
        return Math.max(1, 2 * radius / step);
    }

    /** The step that keeps the grid at about 512 x 512 samples. */
    public static int autoStep(int radius) {
        return Math.max(1, (2 * radius + TARGET_IMAGE_SIZE - 1) / TARGET_IMAGE_SIZE);
    }

    public static TerrainMap sample(GeneratorProbe probe, long seed, int centerX, int centerZ, int radius, int step, Parallel.Progress progress) {
        int size = sizeFor(radius, step);
        if (size > LARGEST_SIZE) {
            throw new IllegalArgumentException("Grid of " + size + " x " + size + " samples is larger than " + LARGEST_SIZE + " x " + LARGEST_SIZE);
        }
        long start = System.nanoTime();
        int originX = centerX - size / 2 * step;
        int originZ = centerZ - size / 2 * step;
        int[] ground = new int[size * size];
        int[] fluidTop = new int[size * size];
        boolean[] lava = new boolean[size * size];
        String[] biomes = new String[size * size];
        byte[] bands = new byte[size * size];
        Parallel.forEachRow(size, row -> {
            int z = originZ + row * step;
            for (int column = 0; column < size; column++) {
                int x = originX + column * step;
                int index = row * size + column;
                GeneratorProbe.Surface surface = probe.surface(x, z);
                ground[index] = surface.ground();
                fluidTop[index] = surface.fluidTop();
                lava[index] = surface.lava();
                int biomeY = surface.top() == GeneratorProbe.NONE ? probe.seaLevel() : surface.top();
                biomes[index] = GeneratorProbe.biomeName(probe.biome(x, biomeY, z));
                bands[index] = (byte) (probe.continentalness(x, z) < INLAND_FROM ? -1 : band(probe.erosion(x, z)));
            }
        }, progress);
        long millis = (System.nanoTime() - start) / 1_000_000L;
        return new TerrainMap(probe.label(), seed, centerX, centerZ, radius, step, size, probe.seaLevel(), ground, fluidTop, lava, biomes, bands, millis);
    }

    // ----------------------------------------------------------------------------------------------------------
    // Classification

    enum Cover {
        LAND("dry land"),
        OCEAN("ocean"),
        RIVER("river"),
        SEA_LEVEL_WATER("other water at or below sea level"),
        RAISED_WATER("water above sea level (lakes, puddles)"),
        LAVA("lava at the surface"),
        VOID("no blocks");

        final String description;

        Cover(String description) {
            this.description = description;
        }
    }

    private Cover cover(int index) {
        if (fluidTop[index] == GeneratorProbe.NONE) {
            return ground[index] == GeneratorProbe.NONE ? Cover.VOID : Cover.LAND;
        }
        if (lava[index]) {
            return Cover.LAVA;
        }
        String biome = biomes[index];
        if (biome.endsWith("ocean")) {
            return Cover.OCEAN;
        }
        if (biome.endsWith("river")) {
            return Cover.RIVER;
        }
        return fluidTop[index] >= seaLevel ? Cover.RAISED_WATER : Cover.SEA_LEVEL_WATER;
    }

    private int top(int index) {
        int top = fluidTop[index] != GeneratorProbe.NONE ? fluidTop[index] : ground[index];
        return top == GeneratorProbe.NONE ? seaLevel : top;
    }

    // ----------------------------------------------------------------------------------------------------------
    // Report

    /** Writes biomes.png, height.png, slope.png and report.txt into {@code folder}; returns the report text. */
    public String write(Path folder) throws IOException {
        Files.createDirectories(folder);
        int scale = Math.max(1, Math.min(8, TARGET_IMAGE_SIZE / size));
        Png.write(folder.resolve("biomes.png"), size, size, renderBiomes(), scale);
        Png.write(folder.resolve("height.png"), size, size, renderHeight(), scale);
        Png.write(folder.resolve("slope.png"), size, size, renderSlope(), scale);
        String report = report();
        Files.writeString(folder.resolve("report.txt"), report, StandardCharsets.UTF_8);
        return report;
    }

    public String report() {
        int total = size * size;
        int[] covers = new int[Cover.values().length];
        List<Integer> landHeights = new ArrayList<>();
        Map<String, int[]> biomeCounts = new HashMap<>();
        for (int i = 0; i < total; i++) {
            Cover cover = cover(i);
            covers[cover.ordinal()]++;
            int[] counts = biomeCounts.computeIfAbsent(biomes[i], key -> new int[2]);
            counts[0]++;
            if (cover == Cover.LAND) {
                landHeights.add(ground[i]);
                counts[1]++;
            }
        }
        int land = covers[Cover.LAND.ordinal()];

        StringBuilder out = new StringBuilder();
        out.append("Terrains map: ").append(label).append('\n');
        out.append(String.format(Locale.ROOT, "seed %d, centre (%d, %d), radius %d blocks, one sample every %d blocks (%d x %d = %d samples), %.1f s%n",
                seed, centerX, centerZ, radius, step, size, size, total, millis / 1000.0));
        out.append("Heights are the raw noise terrain: before surface rules, carvers (canyons, caves) and features.\n\n");

        out.append("Cover\n");
        for (Cover cover : Cover.values()) {
            int count = covers[cover.ordinal()];
            if (count > 0 || cover.ordinal() <= Cover.RAISED_WATER.ordinal()) {
                out.append(String.format(Locale.ROOT, "  %-42s %6.2f %%%n", cover.description, percent(count, total)));
            }
        }

        out.append("\nDry land surface height (y of the top solid block)\n");
        if (landHeights.isEmpty()) {
            out.append("  no dry land\n");
        } else {
            int[] heights = landHeights.stream().mapToInt(Integer::intValue).sorted().toArray();
            out.append("  ");
            for (int p : new int[]{1, 5, 10, 25, 50, 75, 90, 95, 99}) {
                out.append(String.format(Locale.ROOT, "p%d %d   ", p, heights[Math.min(heights.length - 1, heights.length * p / 100)]));
            }
            out.append(String.format(Locale.ROOT, "max %d%n", heights[heights.length - 1]));
            out.append("  share of dry land per 8-block band:\n");
            int lowBand = Math.floorDiv(heights[0], 8);
            int highBand = Math.floorDiv(heights[heights.length - 1], 8);
            int[] heightBands = new int[highBand - lowBand + 1];
            for (int height : heights) {
                heightBands[Math.floorDiv(height, 8) - lowBand]++;
            }
            for (int band = 0; band < heightBands.length; band++) {
                double share = percent(heightBands[band], heights.length);
                int from = (band + lowBand) * 8;
                out.append(String.format(Locale.ROOT, "    y %4d to %4d  %6.2f %%  %s%n", from, from + 7, share, "#".repeat((int) Math.round(share))));
            }
        }

        out.append("\nInland samples (continentalness -0.11 and up) by erosion band\n");
        int[] bandCounts = new int[BAND_NAMES.length];
        int inland = 0;
        for (byte band : bands) {
            if (band >= 0) {
                bandCounts[band]++;
                inland++;
            }
        }
        for (int band = 0; band < BAND_NAMES.length; band++) {
            out.append(String.format(Locale.ROOT, "  %-46s %6.2f %%%n", BAND_NAMES[band], percent(bandCounts[band], inland)));
        }

        out.append(String.format(Locale.ROOT, "%nDry land slope: largest height step to the 4 neighbouring samples (%d blocks apart)%n", step));
        int[] slopeLimits = {0, 1, 3, 7, 15, Integer.MAX_VALUE};
        String[] slopeNames = {"0", "1", "2-3", "4-7", "8-15", "16+"};
        int[] slopes = new int[slopeLimits.length];
        int slopeSamples = 0;
        for (int row = 0; row < size; row++) {
            for (int column = 0; column < size; column++) {
                int index = row * size + column;
                if (cover(index) != Cover.LAND) {
                    continue;
                }
                int largest = largestStep(row, column);
                if (largest < 0) {
                    continue;
                }
                slopeSamples++;
                for (int bucket = 0; bucket < slopeLimits.length; bucket++) {
                    if (largest <= slopeLimits[bucket]) {
                        slopes[bucket]++;
                        break;
                    }
                }
            }
        }
        for (int bucket = 0; bucket < slopes.length; bucket++) {
            out.append(String.format(Locale.ROOT, "  %-5s blocks  %6.2f %%%n", slopeNames[bucket], percent(slopes[bucket], slopeSamples)));
        }

        out.append("\nSurface biomes (share of all samples, share of dry land)\n");
        biomeCounts.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue()[0], a.getValue()[0]))
                .forEach(entry -> out.append(String.format(Locale.ROOT, "  %-40s %6.2f %%  %6.2f %%%n",
                        entry.getKey(), percent(entry.getValue()[0], total), percent(entry.getValue()[1], land))));
        return out.toString();
    }

    private static double percent(int count, int total) {
        return total == 0 ? 0 : 100.0 * count / total;
    }

    private static int band(double erosion) {
        return erosion < TerrainShape.MOUNTAINS_BELOW ? 0 : erosion < TerrainShape.FLAT_FROM ? 1 : 2;
    }

    // ----------------------------------------------------------------------------------------------------------
    // Images

    private int[] renderBiomes() {
        int[] rgb = new int[size * size];
        for (int index = 0; index < rgb.length; index++) {
            int color = BiomeColors.color(biomes[index]);
            rgb[index] = cover(index) == Cover.LAND ? shade(color, hillshade(index)) : color;
        }
        return rgb;
    }

    private int[] renderHeight() {
        int[] rgb = new int[size * size];
        for (int row = 0; row < size; row++) {
            for (int column = 0; column < size; column++) {
                int index = row * size + column;
                Cover cover = cover(index);
                int color = switch (cover) {
                    case LAND -> shade(landColor(ground[index]), hillshade(index));
                    case LAVA -> MapColors.LAVA;
                    case RAISED_WATER -> MapColors.RAISED_WATER;
                    case VOID -> MapColors.VOID;
                    default -> waterColor(ground[index] == GeneratorProbe.NONE ? 64 : fluidTop[index] - ground[index]);
                };
                if (cover == Cover.LAND && isContour(row, column)) {
                    color = shade(color, 0.72);
                }
                rgb[index] = color;
            }
        }
        return rgb;
    }

    /** Light from the north-west; flat ground is 1.0. */
    private double hillshade(int index) {
        int row = index / size;
        int column = index % size;
        int west = top(row * size + Math.max(0, column - 1));
        int east = top(row * size + Math.min(size - 1, column + 1));
        int north = top(Math.max(0, row - 1) * size + column);
        int south = top(Math.min(size - 1, row + 1) * size + column);
        double slope = ((west - east) + (north - south)) / (2.0 * step);
        return Math.max(0.6, Math.min(1.3, 1.0 + 0.5 * slope));
    }

    /** Thin lines every 16 blocks of height. */
    private boolean isContour(int row, int column) {
        int band = Math.floorDiv(ground[row * size + column], 16);
        if (column + 1 < size) {
            int right = row * size + column + 1;
            if (cover(right) == Cover.LAND && Math.floorDiv(ground[right], 16) != band) {
                return true;
            }
        }
        if (row + 1 < size) {
            int below = (row + 1) * size + column;
            return cover(below) == Cover.LAND && Math.floorDiv(ground[below], 16) != band;
        }
        return false;
    }

    /** Dry land by the largest step to its neighbouring samples; water and lava as in the height map. */
    private int[] renderSlope() {
        int[] rgb = new int[size * size];
        for (int row = 0; row < size; row++) {
            for (int column = 0; column < size; column++) {
                int index = row * size + column;
                Cover cover = cover(index);
                rgb[index] = switch (cover) {
                    case LAND -> {
                        int largest = largestStep(row, column);
                        int bucket = 0;
                        while (bucket < SLOPE_LIMITS.length - 1 && largest > SLOPE_LIMITS[bucket]) {
                            bucket++;
                        }
                        yield largest < 0 ? SLOPE_COLORS[0] : SLOPE_COLORS[bucket];
                    }
                    case LAVA -> MapColors.LAVA;
                    case VOID -> MapColors.VOID;
                    default -> 0xB9D3E6;
                };
            }
        }
        return rgb;
    }

    private static final int[] SLOPE_LIMITS = {1, 3, 7, 15, Integer.MAX_VALUE};
    private static final String[] SLOPE_NAMES = {"0-1", "2-3", "4-7", "8-15", "16+"};
    private static final int[] SLOPE_COLORS = {0x4F9A45, 0xB8CC4E, 0xE8B23C, 0xD9622B, 0x8A1F1F};

    /** Largest height difference to the 4 neighbouring samples that are dry land, or -1 if there are none. */
    private int largestStep(int row, int column) {
        int index = row * size + column;
        int largest = -1;
        for (int[] offset : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int r = row + offset[0];
            int c = column + offset[1];
            if (r < 0 || c < 0 || r >= size || c >= size) {
                continue;
            }
            int neighbour = r * size + c;
            if (cover(neighbour) == Cover.LAND) {
                largest = Math.max(largest, Math.abs(ground[neighbour] - ground[index]));
            }
        }
        return largest;
    }

    private static int landColor(int y) {
        return MapColors.land(y);
    }

    private static int waterColor(int depth) {
        return MapColors.water(depth);
    }

    private static int shade(int color, double factor) {
        return MapColors.shade(color, factor);
    }

    @Override
    public String toString() {
        return label + " " + Arrays.asList(centerX, centerZ, radius, step);
    }
}

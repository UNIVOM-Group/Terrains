package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.mrlacar.terrains.worldgen.TerrainShape.add;
import static com.mrlacar.terrains.worldgen.TerrainShape.cache2d;
import static com.mrlacar.terrains.worldgen.TerrainShape.flatCache;
import static com.mrlacar.terrains.worldgen.TerrainShape.monotoneDerivatives;
import static com.mrlacar.terrains.worldgen.TerrainShape.mul;
import static com.mrlacar.terrains.worldgen.TerrainShape.point;
import static com.mrlacar.terrains.worldgen.TerrainShape.round;
import static com.mrlacar.terrains.worldgen.TerrainShape.spline;
import static com.mrlacar.terrains.worldgen.TerrainShape.splineFunction;

public final class FlatRelief {
    private static final String NS = "terrains:overworld/";
    public static final String SWELL = NS + "flat_swell";
    public static final String KNOLLS = NS + "flat_knolls";
    public static final String BLOCKS = NS + "flat_relief_blocks";
    public static final String RELIEF = NS + "flat_relief";
    public static final String SWELL_NOISE = "terrains:flat_swell";
    public static final String KNOLLS_NOISE = "terrains:flat_knolls";

    public static final int SWELL_FIRST_OCTAVE = -8;
    public static final double[] SWELL_AMPLITUDES = {1.0, 0.5};
    public static final int KNOLLS_FIRST_OCTAVE = -7;
    public static final double[] KNOLLS_AMPLITUDES = {1.0, 0.5};

    public static final double[] SWELL_SHARES = {0.0, 0.05, 0.25, 0.5, 0.75, 0.95, 1.0};
    public static final float[] SWELL_BLOCKS = {-3.0f, -2.8f, -1.8f, 0f, 2.2f, 4.0f, 4.8f};
    public static final double[] KNOLL_SHARES = {0.0, 0.015, 0.05, 0.92, 0.96, 0.985, 0.997, 1.0};
    public static final float[] KNOLL_BLOCKS = {-2.6f, -2.0f, 0f, 0f, 3.0f, 6.5f, 9.5f, 11.0f};

    public static final double PLAIN_SURFACE = 67.55;
    public static final float RELIEF_MIN = -3.0f;
    public static final float RELIEF_MAX = 12.0f;
    static final float RELIEF_STEP = 0.5f;
    private static final float BOUNDARY_GAP = 0.02f;
    private static final int CELL_HEIGHT = 8;
    static final float[][] BY_RIDGES = {{-0.15f, 0}, {0.25f, 1}};
    static final float[][] BY_CONTINENTALNESS = {{-0.16f, 0}, {-0.06f, 1}};

    public record Quantiles(double[] swell, double[] knolls) {
    }

    private FlatRelief() {
    }

    static Map<String, JsonElement> files(Quantiles quantiles) {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/flat_swell.json", noiseParameters(SWELL_FIRST_OCTAVE, SWELL_AMPLITUDES));
        files.put("noise/flat_knolls.json", noiseParameters(KNOLLS_FIRST_OCTAVE, KNOLLS_AMPLITUDES));
        files.put("density_function/overworld/flat_swell.json", swellNoise());
        files.put("density_function/overworld/flat_knolls.json", knollsNoise());
        files.put("density_function/overworld/flat_relief_blocks.json", reliefBlocks(quantiles));
        files.put("density_function/overworld/flat_relief.json", relief());
        return files;
    }

    public static JsonObject noiseParameters(int firstOctave, double[] amplitudes) {
        JsonArray list = new JsonArray();
        for (double amplitude : amplitudes) {
            list.add(amplitude);
        }
        JsonObject noise = new JsonObject();
        noise.addProperty("firstOctave", firstOctave);
        noise.add("amplitudes", list);
        return noise;
    }

    public static JsonObject swellNoise() {
        return flatCache(noise(SWELL_NOISE));
    }

    public static JsonObject knollsNoise() {
        return flatCache(noise(KNOLLS_NOISE));
    }

    private static JsonObject noise(String name) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:noise");
        function.addProperty("noise", name);
        function.addProperty("xz_scale", 1.0);
        function.addProperty("y_scale", 0.0);
        return function;
    }

    static JsonObject reliefBlocks(Quantiles quantiles) {
        JsonObject swell = quantileMap(SWELL, quantiles.swell(), SWELL_BLOCKS);
        JsonObject knolls = quantileMap(KNOLLS, quantiles.knolls(), KNOLL_BLOCKS);
        JsonObject clamp = new JsonObject();
        clamp.addProperty("type", "minecraft:clamp");
        clamp.add("input", add(swell, knolls));
        clamp.addProperty("min", RELIEF_MIN);
        clamp.addProperty("max", RELIEF_MAX);
        return flatCache(cache2d(clamp));
    }

    private static JsonObject quantileMap(String coordinate, double[] locations, float[] blocks) {
        int n = locations.length;
        float[] x = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = round(locations[i]);
            if (i > 0 && x[i] <= x[i - 1]) {
                x[i] = x[i - 1] + 1.0e-5f;
            }
        }
        float[] derivatives = monotoneDerivatives(x, blocks);
        JsonArray points = new JsonArray();
        for (int i = 0; i < n; i++) {
            points.add(point(x[i], blocks[i], derivatives[i]));
        }
        return splineFunction(spline(coordinate, points));
    }

    static JsonObject relief() {
        JsonObject fade = mul(TerrainShape.FLATNESS, mul(mask(NaturalShape.TERRAIN_RIDGES, BY_RIDGES), mask(NaturalShape.TERRAIN_CONTINENTS, BY_CONTINENTALNESS)));
        return flatCache(cache2d(mul(fade, splineFunction(spline(BLOCKS, conversion())))));
    }

    static JsonArray conversion() {
        double boundary = Math.ceil(PLAIN_SURFACE / CELL_HEIGHT) * CELL_HEIGHT - PLAIN_SURFACE;
        JsonArray points = new JsonArray();
        double zero = baseFor(PLAIN_SURFACE);
        int steps = Math.round((RELIEF_MAX - RELIEF_MIN) / RELIEF_STEP);
        boolean boundaryAdded = false;
        for (int i = 0; i <= steps; i++) {
            double r = RELIEF_MIN + i * RELIEF_STEP;
            if (!boundaryAdded && r >= boundary - BOUNDARY_GAP / 2) {
                if (boundary > RELIEF_MIN && boundary < RELIEF_MAX) {
                    addConversionPoint(points, boundary - BOUNDARY_GAP, zero);
                    addConversionPoint(points, boundary, zero);
                }
                boundaryAdded = true;
                if (Math.abs(r - boundary) < BOUNDARY_GAP) {
                    continue;
                }
            }
            addConversionPoint(points, r, zero);
        }
        return points;
    }

    private static void addConversionPoint(JsonArray points, double relief, double zero) {
        double surface = PLAIN_SURFACE + relief;
        double value = (baseFor(surface) - zero) / 128.0;
        double derivative = baseSlope(surface) / 128.0;
        JsonObject point = new JsonObject();
        point.addProperty("location", round(relief));
        point.addProperty("value", round(value));
        point.addProperty("derivative", round(derivative));
        points.add(point);
    }

    static double baseFor(double surface) {
        return TerrainShape.baseFor(surface);
    }

    static double baseSlope(double surface) {
        double bottom = Math.floor(surface / CELL_HEIGHT) * CELL_HEIGHT;
        double v = surface - bottom;
        double d = 4.0 * CELL_HEIGHT - 3 * v;
        return 4.0 * CELL_HEIGHT * CELL_HEIGHT / (d * d);
    }

    public static double blocks(Quantiles quantiles, double swell, double knolls) {
        double r = mapped(quantiles.swell(), SWELL_BLOCKS, swell) + mapped(quantiles.knolls(), KNOLL_BLOCKS, knolls);
        return Math.max(RELIEF_MIN, Math.min(RELIEF_MAX, r));
    }

    private static double mapped(double[] locations, float[] blocks, double value) {
        int n = locations.length;
        float[] x = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = round(locations[i]);
            if (i > 0 && x[i] <= x[i - 1]) {
                x[i] = x[i - 1] + 1.0e-5f;
            }
        }
        float[] derivatives = monotoneDerivatives(x, blocks);
        if (value <= x[0]) {
            return blocks[0];
        }
        if (value >= x[n - 1]) {
            return blocks[n - 1];
        }
        return TerrainShape.hermite(x, blocks, derivatives, (float) value);
    }

    private static JsonObject mask(String coordinate, float[][] points) {
        JsonArray array = new JsonArray();
        for (float[] p : points) {
            array.add(point(p[0], p[1], 0));
        }
        return splineFunction(spline(coordinate, array));
    }
}

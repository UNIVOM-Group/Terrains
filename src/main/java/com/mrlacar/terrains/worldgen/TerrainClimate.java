package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TerrainClimate {
    public static final int TEMPERATURE_FIRST_OCTAVE = -10;
    public static final double[] TEMPERATURE_AMPLITUDES = {1.5, 0.0, 0.9};
    public static final double CLIMATE_XZ_SCALE = 0.1;

    public static final float[] VANILLA_TEMPERATURE_EDGES = {-0.45f, -0.15f, 0.2f, 0.55f};
    private static final double[] REMAP_QUANTILES = {0.001, 0.005, 0.02, 0.05, 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7,
            0.8, 0.9, 0.95, 0.98, 0.995, 0.999};
    private static final double MIN_QUANTILE_GAP = 0.015;

    static final String TEMPERATURE_NOISE = "terrains:overworld/temperature_noise";

    private TerrainClimate() {
    }

    public static Map<String, JsonElement> files(TemperatureRemap remap) {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/temperature.json", temperatureNoiseParameters());
        files.put("density_function/overworld/temperature_noise.json", temperatureNoise());
        files.put("density_function/overworld/temperature.json", temperature(remap));
        files.put("density_function/overworld/vegetation.json", vegetation());
        return files;
    }

    public static JsonObject temperatureNoiseParameters() {
        JsonArray amplitudes = new JsonArray();
        for (double amplitude : TEMPERATURE_AMPLITUDES) {
            amplitudes.add(amplitude);
        }
        JsonObject noise = new JsonObject();
        noise.addProperty("firstOctave", TEMPERATURE_FIRST_OCTAVE);
        noise.add("amplitudes", amplitudes);
        return noise;
    }

    public static JsonObject temperatureNoise() {
        return shiftedNoise("terrains:temperature");
    }

    static JsonObject temperature(TemperatureRemap remap) {
        JsonArray points = new JsonArray();
        for (int i = 0; i < remap.locations().length; i++) {
            points.add(TerrainShape.point(remap.locations()[i], remap.values()[i], remap.derivatives()[i]));
        }
        return TerrainShape.flatCache(TerrainShape.splineFunction(TerrainShape.spline(TEMPERATURE_NOISE, points)));
    }

    public static JsonObject vegetation() {
        return TerrainShape.flatCache(shiftedNoise("minecraft:vegetation"));
    }

    private static JsonObject shiftedNoise(String noise) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:shifted_noise");
        function.addProperty("noise", noise);
        function.addProperty("xz_scale", CLIMATE_XZ_SCALE);
        function.addProperty("y_scale", 0.0);
        function.addProperty("shift_x", "minecraft:shift_x");
        function.addProperty("shift_y", 0.0);
        function.addProperty("shift_z", "minecraft:shift_z");
        return function;
    }

    public static TemperatureRemap temperatureRemap(double[] vanillaSorted, double[] noiseSorted) {
        List<double[]> points = new ArrayList<>();
        double[] edgeShares = new double[VANILLA_TEMPERATURE_EDGES.length];
        for (int i = 0; i < edgeShares.length; i++) {
            edgeShares[i] = TerrainShape.fractionBelow(vanillaSorted, VANILLA_TEMPERATURE_EDGES[i]);
            points.add(new double[]{edgeShares[i], VANILLA_TEMPERATURE_EDGES[i]});
        }
        for (double q : REMAP_QUANTILES) {
            boolean clear = true;
            for (double edge : edgeShares) {
                clear &= Math.abs(q - edge) >= MIN_QUANTILE_GAP;
            }
            if (clear) {
                points.add(new double[]{q, Double.NaN});
            }
        }
        points.sort((a, b) -> Double.compare(a[0], b[0]));
        int n = points.size();
        float[] locations = new float[n];
        float[] values = new float[n];
        for (int i = 0; i < n; i++) {
            double q = points.get(i)[0];
            double value = points.get(i)[1];
            locations[i] = TerrainShape.round(TerrainShape.quantile(noiseSorted, q));
            values[i] = TerrainShape.round(Double.isNaN(value) ? TerrainShape.quantile(vanillaSorted, q) : value);
        }
        for (int i = 1; i < n; i++) {
            if (!(locations[i] > locations[i - 1]) || !(values[i] > values[i - 1])) {
                throw new IllegalStateException("Temperature remap is not increasing at point " + i);
            }
        }
        double[] shares = new double[n];
        for (int i = 0; i < n; i++) {
            shares[i] = points.get(i)[0];
        }
        return new TemperatureRemap(shares, locations, values, TerrainShape.monotoneDerivatives(locations, values));
    }

    public record TemperatureRemap(double[] shares, float[] locations, float[] values, float[] derivatives) {
        public float apply(double noise) {
            return TerrainShape.hermite(locations, values, derivatives, (float) noise);
        }
    }
}

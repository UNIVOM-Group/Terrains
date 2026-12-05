package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Climate of the Terrains Default overworld (phase 2): the temperature and humidity ("vegetation") the biome source
 * reads. Like {@link TerrainShape}, this class is where the JSON under {@code data/terrains/worldgen} comes from;
 * {@code runTerrainsGenerate} writes it.
 *
 * <ul>
 *   <li><b>Temperature</b> uses its own noise ({@code terrains:temperature}): vanilla's two octaves (1/1024 and
 *   1/256), drawn 2.5 times larger, the finer one at 90 % of vanilla's strength. The scale is what keeps deserts and
 *   snow apart; the fine octave bends the edges of the climate zones nearly as much as in vanilla, relative to their
 *   size (without it they are smooth ovals thousands of blocks across; phase 2 had it at 60 %, which left the
 *   outlines smoother than vanilla's; at full strength snow came too close to deserts). The values are remapped so
 *   that each temperature band covers as much of the world as in vanilla.</li>
 *   <li><b>Humidity</b> is vanilla's noise drawn 2.5 times larger; its values spread as in vanilla already.</li>
 * </ul>
 * Continentalness (coastlines) and weirdness (rivers, peaks) stay vanilla; erosion is phase 1's.
 */
public final class TerrainClimate {
    /**
     * Noise of the temperature: vanilla's octaves 1/1024 (amplitude 1.5) and 1/256 (vanilla 1.0, here 0.9: at 1.0 the
     * snowy mountains of the cold band came within 1,489 blocks of a desert, under the 1,500-block target).
     */
    public static final int TEMPERATURE_FIRST_OCTAVE = -10;
    public static final double[] TEMPERATURE_AMPLITUDES = {1.5, 0.0, 0.9};
    /** Vanilla draws temperature and humidity at 0.25: 2.5 times larger climate zones. */
    public static final double CLIMATE_XZ_SCALE = 0.1;

    /** Vanilla's temperature band edges; the remap gives each band exactly vanilla's share. */
    public static final float[] VANILLA_TEMPERATURE_EDGES = {-0.45f, -0.15f, 0.2f, 0.55f};
    /** Further points of the temperature remap, as shares of the noise's values. */
    private static final double[] REMAP_QUANTILES = {0.001, 0.005, 0.02, 0.05, 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7,
            0.8, 0.9, 0.95, 0.98, 0.995, 0.999};
    /** Remap points closer than this (in share) to a band edge's point are left out. */
    private static final double MIN_QUANTILE_GAP = 0.015;

    static final String TEMPERATURE_NOISE = "terrains:overworld/temperature_noise";

    private TerrainClimate() {
    }

    /** Every generated file, by path under {@code data/terrains/worldgen/}. */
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

    /** The temperature noise before the remap. */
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

    /** Humidity: vanilla's noise, larger. */
    public static JsonObject vegetation() {
        return shiftedNoise("minecraft:vegetation");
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

    /**
     * The temperature remap: maps the new noise's values onto vanilla's temperature so that every value spreads as
     * in vanilla, and the share below each of vanilla's band edges is exactly vanilla's.
     *
     * @param vanillaSorted sampled values of vanilla's temperature, sorted
     * @param noiseSorted   sampled values of the new temperature noise, sorted
     */
    public static TemperatureRemap temperatureRemap(double[] vanillaSorted, double[] noiseSorted) {
        List<double[]> points = new ArrayList<>(); // {share, value or NaN}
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

    /** @param shares share of the noise's values below each point */
    public record TemperatureRemap(double[] shares, float[] locations, float[] values, float[] derivatives) {
        public float apply(double noise) {
            return TerrainShape.hermite(locations, values, derivatives, (float) noise);
        }
    }
}

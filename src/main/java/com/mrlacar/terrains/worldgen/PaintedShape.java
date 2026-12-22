package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.mrlacar.terrains.worldgen.NaturalShape.mask;
import static com.mrlacar.terrains.worldgen.NaturalShape.noise;
import static com.mrlacar.terrains.worldgen.TerrainShape.add;
import static com.mrlacar.terrains.worldgen.TerrainShape.cache2d;
import static com.mrlacar.terrains.worldgen.TerrainShape.flatCache;
import static com.mrlacar.terrains.worldgen.TerrainShape.mul;
import static com.mrlacar.terrains.worldgen.TerrainShape.rangeChoice;

public final class PaintedShape {
    private static final String NS = "terrains:overworld/";
    public static final String STRENGTH = NS + "painted_hills";
    public static final String LIFT = NS + "painted_hills_lift";
    public static final String BIOME = NS + "painted_hills_biome";

    static final NaturalShape.Noise REGIONS = new NaturalShape.Noise("painted_hills_region", -9, 0.32, 1.0, 0.45, 0.2);
    public static final List<NaturalShape.Noise> NOISES = List.of(REGIONS);

    static final float REGION_FROM = 0.1f;
    static final float REGION_FULL = 0.22f;
    static final float[][] BY_EROSION = {{-0.5f, 0}, {-0.42f, 1}, {0.08f, 1}, {0.18f, 0}};
    static final float[][] BY_TEMPERATURE = {{0.12f, 0}, {0.2f, 1}};
    static final float[][] BY_HUMIDITY = {{-0.1f, 1}, {0.0f, 0}};
    static final float[][] BY_CONTINENTALNESS = {{-0.1f, 0}, {-0.02f, 1}};
    static final float[][] SHARPER = {{0.25f, 0}, {0.6f, 1}};
    static final float FACTOR = 5.0f;
    static final float NOISE_KEPT = 0.08f;
    public static final float MARKER = -170f;
    public static final float HOODOO_MARKER = -180f;

    private PaintedShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/painted_hills.json", FlatRelief.noiseParameters(-5, new double[]{1.0, 0.5, 0.25}));
        files.put("noise/" + REGIONS.name() + ".json", FlatRelief.noiseParameters(REGIONS.firstOctave(), REGIONS.amplitudes()));
        files.put("density_function/overworld/painted_hills.json", strength());
        files.put("density_function/overworld/painted_hills_lift.json", field("lift"));
        files.put("density_function/overworld/painted_hills_biome.json", biome());
        return files;
    }

    private static JsonObject strength() {
        JsonObject climate = mul(mask(TerrainLandforms.TEMPERATURE, BY_TEMPERATURE), mul(mask(TerrainLandforms.VEGETATION, BY_HUMIDITY),
                mul(mask(NaturalShape.TERRAIN_EROSION, BY_EROSION), mask(NaturalShape.TERRAIN_CONTINENTS, BY_CONTINENTALNESS))));
        JsonObject free = mul(add(1.0f, mul(-1.0f, TerrainLandforms.VOLCANO_REACH)), add(1.0f, mul(-1.0f, TerrainLandforms.DESERT)));
        JsonObject region = mask(noise(REGIONS), new float[][]{{REGION_FROM, 0}, {REGION_FULL, 1}});
        return flatCache(cache2d(mask(mul(climate, mul(region, free)), SHARPER)));
    }

    private static JsonObject field(String output) {
        JsonObject inputs = new JsonObject();
        inputs.addProperty("strength", STRENGTH);
        inputs.addProperty("land", TerrainLandforms.BASE_OFFSET);
        inputs.addProperty("rivers", NaturalShape.RIVER_RIDGES);
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:landform");
        function.addProperty("landform", "painted_hills");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:painted_hills");
        function.add("inputs", inputs);
        return flatCache(cache2d(rangeChoice(STRENGTH, 1.0e-4, 100.0, function, 0.0f)));
    }

    private static JsonObject biome() {
        return flatCache(cache2d(rangeChoice(STRENGTH, 0.5, 100.0, rangeChoice(TerrainLandforms.RIDGES, -0.05, 0.05, 0.0f, field("kind")), 0.0f)));
    }

    static JsonObject kept(float share) {
        return add(1.0f, mul(-(1 - share), STRENGTH));
    }

    static JsonObject ridges(JsonObject elsewhere) {
        JsonObject hoodoos = rangeChoice(BIOME, 1.5, 100.0, add(TerrainLandforms.RIDGES, HOODOO_MARKER), elsewhere);
        return rangeChoice(BIOME, 0.5, 1.5, add(TerrainLandforms.RIDGES, MARKER), hoodoos);
    }
}

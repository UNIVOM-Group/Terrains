package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mrlacar.terrains.worldgen.karst.KarstField;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.mrlacar.terrains.worldgen.Fjords.clamp;
import static com.mrlacar.terrains.worldgen.NaturalShape.mask;
import static com.mrlacar.terrains.worldgen.NaturalShape.noise;
import static com.mrlacar.terrains.worldgen.TerrainShape.add;
import static com.mrlacar.terrains.worldgen.TerrainShape.cache2d;
import static com.mrlacar.terrains.worldgen.TerrainShape.flatCache;
import static com.mrlacar.terrains.worldgen.TerrainShape.max;
import static com.mrlacar.terrains.worldgen.TerrainShape.mul;
import static com.mrlacar.terrains.worldgen.TerrainShape.rangeChoice;

public final class KarstShape {
    private static final String NS = "terrains:overworld/";
    public static final String STRENGTH = NS + "karst";
    public static final String REGION = NS + "karst_region";
    public static final String LIFT = NS + "karst_lift";
    public static final String NEAR = NS + "karst_near";
    public static final String TOWERS = NS + "karst_towers";
    public static final String PIT = NS + "karst_pit";
    public static final String WET = NS + "karst_wet";
    public static final String BIOME = NS + "karst_biome";

    static final NaturalShape.Noise REGIONS = new NaturalShape.Noise("karst_region", -9, 0.5, 1.0, 0.45, 0.2);
    static final NaturalShape.Noise STREAMS = new NaturalShape.Noise("karst_streams", -8, 1.0, 1.0, 0.45, 0.2);
    static final NaturalShape.Noise PONDS = new NaturalShape.Noise("karst_ponds", -7, 1.2, 1.0, 0.4);

    public static final List<NaturalShape.Noise> NOISES = List.of(REGIONS, STREAMS, PONDS);

    static final float REGION_FROM = -0.17f;
    static final float REGION_FULL = 0.11f;
    static final float REGION_NEAR = -0.38f;
    static final float FULL_AT = 0.44f;
    static final float[][] BY_TEMPERATURE = {{-0.2f, 0}, {-0.1f, 1}};
    static final float[][] HUMIDITY_FROM = {{-0.15f, -0.1f}, {0.2f, 0.05f}, {0.5f, 0.2f}, {0.55f, 0.3f}};
    static final float HUMIDITY_FADE = 0.1f;
    static final float[][] HUMIDITY_TOP = {{0.24f, 1}, {0.32f, 0}};
    static final float[][] BY_EROSION = {{-0.42f, 0}, {-0.34f, 1}, {0f, 1}, {0.08f, 0}};
    static final float[][] BY_CONTINENTALNESS = {{-0.26f, 0}, {-0.2f, 1}};
    static final float FJORD_FADE = 3f;

    static final float[][] STREAM = {{0, 1}, {0.03f, 1}, {0.12f, 0}};
    static final float[][] POND = {{0.5f, 0}, {0.64f, 1}};

    static final float FACTOR = 5.0f;
    static final float NOISE_KEPT = 0.1f;
    static final float SHIELD = 0.7f;
    static final float BIOME_FROM = 0.743f;
    public static final float MARKER = -60f;
    static final float LAND_FROM = -0.17f;

    private KarstShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/karst.json", FlatRelief.noiseParameters(-5, new double[]{1.0, 0.5, 0.25}));
        for (NaturalShape.Noise noise : NOISES) {
            files.put("noise/" + noise.name() + ".json", FlatRelief.noiseParameters(noise.firstOctave(), noise.amplitudes()));
        }
        files.put("density_function/overworld/karst_region.json", flatCache(noise(REGIONS)));
        files.put("density_function/overworld/karst.json", strength());
        files.put("density_function/overworld/karst_near.json", flatCache(cache2d(rangeChoice(REGION, REGION_NEAR, 100.0, field("near"), 0.0f))));
        files.put("density_function/overworld/karst_towers.json", field("towers"));
        files.put("density_function/overworld/karst_pit.json", flatCache(cache2d(rangeChoice(STRENGTH, 0.01, 100.0, field("pit"), 0.0f))));
        files.put("density_function/overworld/karst_wet.json", max(mask(absolute(noise(STREAMS)), STREAM), mask(noise(PONDS), POND)));
        files.put("density_function/overworld/karst_lift.json", flatCache(cache2d(rangeChoice(STRENGTH, 1.0e-4, 100.0, field("lift"), 0.0f))));
        files.put("density_function/overworld/karst_biome.json", biome());
        return files;
    }

    static JsonObject strength() {
        JsonObject humid = add(TerrainLandforms.VEGETATION, mul(-1.0f, mask(TerrainLandforms.TEMPERATURE, HUMIDITY_FROM)));
        JsonObject climate = mul(mul(mask(TerrainLandforms.TEMPERATURE, BY_TEMPERATURE), mask(humid, new float[][]{{0, 0}, {HUMIDITY_FADE, 1}})),
                mask(TerrainLandforms.VEGETATION, HUMIDITY_TOP));
        JsonObject land = mul(mask(NaturalShape.TERRAIN_EROSION, BY_EROSION), mask(NaturalShape.TERRAIN_CONTINENTS, BY_CONTINENTALNESS));
        JsonObject free = mul(add(1.0f, mul(-1.0f, TerrainLandforms.VOLCANO_REACH)), clamp(add(1.0f, mul(-FJORD_FADE, TerrainLandforms.FJORD_SHOULDER)), 0, 1));
        JsonObject all = mul(mask(REGION, new float[][]{{REGION_FROM, 0}, {REGION_FULL, 1}}), mul(mul(land, climate), free));
        return flatCache(cache2d(rangeChoice(REGION, REGION_FROM, 100.0, mask(all, new float[][]{{0, 0}, {FULL_AT, 1}}), 0.0f)));
    }

    static JsonObject field(String output) {
        JsonObject inputs = new JsonObject();
        inputs.addProperty("strength", STRENGTH);
        inputs.addProperty("base", TerrainLandforms.BASE_OFFSET);
        inputs.addProperty("rivers", NaturalShape.RIVER_RIDGES);
        inputs.addProperty("wet", WET);
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:landform");
        function.addProperty("landform", "karst");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:karst");
        function.add("inputs", inputs);
        return function;
    }

    private static JsonObject absolute(JsonObject argument) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:abs");
        function.add("argument", argument);
        return function;
    }

    static JsonObject biome() {
        JsonObject land = rangeChoice(TerrainLandforms.RIDGES, -0.05, 0.05, 0.0f, 1.0f);
        JsonObject sea = rangeChoice(NEAR, 1.5, 100.0, 1.0f, 0.0f);
        return flatCache(cache2d(rangeChoice(STRENGTH, BIOME_FROM, 100.0, rangeChoice(NaturalShape.TERRAIN_CONTINENTS, LAND_FROM, 100.0, land, sea), 0.0f)));
    }

    static JsonObject towers(JsonObject ground) {
        return max(ground, rangeChoice(NEAR, 0.5, 100.0, TOWERS, (float) KarstField.FAR));
    }

    static JsonObject kept(float share) {
        return add(1.0f, mul(-(1 - share), STRENGTH));
    }
}

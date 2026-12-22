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

public final class ShieldShape {
    private static final String NS = "terrains:overworld/";
    public static final String STRENGTH = NS + "lake_shield";
    public static final String LIFT = NS + "lake_shield_lift";
    public static final String BIOME = NS + "lake_shield_biome";

    static final NaturalShape.Noise REGIONS = new NaturalShape.Noise("lake_shield_region", -9, 0.28, 1.0, 0.45, 0.2);
    public static final List<NaturalShape.Noise> NOISES = List.of(REGIONS);

    static final float REGION_FROM = 0.04f;
    static final float REGION_FULL = 0.14f;
    static final float[][] BY_FLATNESS = {{0.35f, 0}, {0.85f, 1}};
    static final float[][] BY_TEMPERATURE = {{-0.5f, 0}, {-0.43f, 1}, {-0.21f, 1}, {-0.14f, 0}};
    static final float[][] BY_HUMIDITY = {{-0.2f, 0}, {-0.08f, 1}};
    static final float[][] BY_CONTINENTALNESS = {{-0.1f, 0}, {-0.04f, 1}};
    static final float FJORD_FADE = 3f;
    static final float KARST_FADE = 2f;
    public static final float MARKER = -160f;

    private ShieldShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/lake_shield.json", FlatRelief.noiseParameters(-5, new double[]{1.0, 0.5, 0.25}));
        files.put("noise/" + REGIONS.name() + ".json", FlatRelief.noiseParameters(REGIONS.firstOctave(), REGIONS.amplitudes()));
        files.put("density_function/overworld/lake_shield.json", strength());
        files.put("density_function/overworld/lake_shield_lift.json", field("lift"));
        files.put("density_function/overworld/lake_shield_biome.json", biome());
        return files;
    }

    private static JsonObject strength() {
        JsonObject climate = mul(mul(mask(TerrainLandforms.TEMPERATURE, BY_TEMPERATURE), mask(TerrainLandforms.VEGETATION, BY_HUMIDITY)),
                mul(mask(TerrainShape.FLATNESS, BY_FLATNESS), mask(NaturalShape.TERRAIN_CONTINENTS, BY_CONTINENTALNESS)));
        JsonObject free = mul(mul(add(1.0f, mul(-1.0f, TerrainLandforms.VOLCANO_REACH)), Fjords.clamp(add(1.0f, mul(-FJORD_FADE, TerrainLandforms.FJORD_SHOULDER)), 0, 1)),
                Fjords.clamp(add(1.0f, mul(-KARST_FADE, KarstShape.STRENGTH)), 0, 1));
        JsonObject region = mask(noise(REGIONS), new float[][]{{REGION_FROM, 0}, {REGION_FULL, 1}});
        return flatCache(cache2d(mul(climate, mul(region, free))));
    }

    private static JsonObject field(String output) {
        JsonObject inputs = new JsonObject();
        inputs.addProperty("strength", STRENGTH);
        inputs.addProperty("land", TerrainLandforms.BASE_OFFSET);
        inputs.addProperty("rivers", NaturalShape.RIVER_RIDGES);
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:landform");
        function.addProperty("landform", "lake_shield");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:lake_shield");
        function.add("inputs", inputs);
        return flatCache(cache2d(rangeChoice(STRENGTH, 1.0e-4, 100.0, function, 0.0f)));
    }

    private static JsonObject biome() {
        return flatCache(cache2d(rangeChoice(STRENGTH, 0.5, 100.0, rangeChoice(TerrainLandforms.RIDGES, -0.05, 0.05, 0.0f, 1.0f), 0.0f)));
    }

    static JsonObject ridges(JsonObject elsewhere) {
        return rangeChoice(BIOME, 0.5, 100.0, add(TerrainLandforms.RIDGES, MARKER), elsewhere);
    }
}

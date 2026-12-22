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

public final class ValleyShape {
    private static final String NS = "terrains:overworld/";
    public static final String WHERE = NS + "granite_valley_where";
    public static final String STRENGTH = NS + "granite_valley";
    public static final String LIFT = NS + "granite_valley_lift";
    public static final String BIOME = NS + "granite_valley_biome";

    static final NaturalShape.Noise REGIONS = new NaturalShape.Noise("granite_valley_region", -9, 0.24, 1.0, 0.4, 0.15);
    public static final List<NaturalShape.Noise> NOISES = List.of(REGIONS);

    static final float REGION_FROM = 0.2f;
    static final float REGION_FULL = 0.36f;
    static final float[][] BY_EROSION = {{-0.34f, 1}, {-0.2f, 0}};
    static final float[][] BY_TEMPERATURE = {{-0.42f, 0}, {-0.34f, 1}, {0.22f, 1}, {0.3f, 0}};
    static final float[][] BY_CONTINENTALNESS = {{-0.06f, 0}, {0.03f, 1}};
    static final float FJORD_FADE = 3f;
    static final float KARST_FADE = 2f;
    static final float FACTOR = 5.0f;
    static final float NOISE_KEPT = 0.06f;
    public static final float MARKER = -150f;

    private ValleyShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/granite_valley.json", FlatRelief.noiseParameters(-5, new double[]{1.0, 0.5, 0.25}));
        files.put("noise/" + REGIONS.name() + ".json", FlatRelief.noiseParameters(REGIONS.firstOctave(), REGIONS.amplitudes()));
        files.put("density_function/overworld/granite_valley_where.json", where());
        files.put("density_function/overworld/granite_valley.json", field("strength"));
        files.put("density_function/overworld/granite_valley_lift.json", field("lift"));
        files.put("density_function/overworld/granite_valley_biome.json", field("biome"));
        return files;
    }

    private static JsonObject where() {
        JsonObject climate = mul(mask(TerrainShape.EROSION, BY_EROSION), mul(mask(TerrainLandforms.TEMPERATURE, BY_TEMPERATURE), mask(TerrainShape.CONTINENTS, BY_CONTINENTALNESS)));
        JsonObject free = mul(mul(add(1.0f, mul(-1.0f, TerrainLandforms.VOLCANO_REACH)), Fjords.clamp(add(1.0f, mul(-FJORD_FADE, TerrainLandforms.FJORD_SHOULDER)), 0, 1)),
                Fjords.clamp(add(1.0f, mul(-KARST_FADE, KarstShape.STRENGTH)), 0, 1));
        JsonObject region = mask(noise(REGIONS), new float[][]{{REGION_FROM, 0}, {REGION_FULL, 1}});
        return flatCache(cache2d(mul(climate, mul(region, free))));
    }

    private static JsonObject field(String output) {
        JsonObject inputs = new JsonObject();
        inputs.addProperty("where", WHERE);
        inputs.add("land", add(TerrainLandforms.FJORD_LAND, mul(-1.0f, TerrainLandforms.FJORD_CUT)));
        inputs.addProperty("line", TerrainLandforms.RIDGES);
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:landform");
        function.addProperty("landform", "granite_valley");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:granite_valley");
        function.add("inputs", inputs);
        return flatCache(cache2d(rangeChoice(WHERE, 1.0e-4, 100.0, function, 0.0f)));
    }

    static JsonObject kept(float share) {
        return add(1.0f, mul(-(1 - share), STRENGTH));
    }

    static JsonObject ridges(JsonObject elsewhere) {
        return rangeChoice(BIOME, 0.5, 100.0, add(TerrainLandforms.RIDGES, MARKER), elsewhere);
    }
}

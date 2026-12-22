package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.mrlacar.terrains.worldgen.TerrainShape.add;
import static com.mrlacar.terrains.worldgen.TerrainShape.cache2d;
import static com.mrlacar.terrains.worldgen.TerrainShape.flatCache;
import static com.mrlacar.terrains.worldgen.TerrainShape.max;
import static com.mrlacar.terrains.worldgen.TerrainShape.mul;
import static com.mrlacar.terrains.worldgen.TerrainShape.rangeChoice;

public final class GlacierShape {
    private static final String NS = "terrains:overworld/";
    public static final String STRENGTH = NS + "glacier";
    public static final String LIFT = NS + "glacier_lift";
    public static final String BIOME = NS + "glacier_biome";

    static final float COLD = -0.05f;
    static final float FACTOR = 5.0f;
    static final float NOISE_KEPT = 0.12f;
    public static final float MARKER = -70f;

    private GlacierShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/glacier.json", FlatRelief.noiseParameters(-5, new double[]{1.0, 0.5, 0.25}));
        files.put("density_function/overworld/glacier.json", field("strength"));
        files.put("density_function/overworld/glacier_lift.json", field("lift"));
        files.put("density_function/overworld/glacier_biome.json", field("biome"));
        return files;
    }

    private static JsonObject field(String output) {
        JsonObject inputs = new JsonObject();
        inputs.add("land", add(TerrainLandforms.FJORD_LAND, mul(-1.0f, TerrainLandforms.FJORD_CUT)));
        inputs.addProperty("temperature", TerrainLandforms.TEMPERATURE);
        inputs.addProperty("erosion", TerrainShape.EROSION);
        inputs.add("avoid", max(TerrainLandforms.VOLCANO_REACH, max(ValleyShape.WHERE, ShieldShape.STRENGTH)));
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:landform");
        function.addProperty("landform", "glacier");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:glacier");
        function.add("inputs", inputs);
        return flatCache(cache2d(rangeChoice(TerrainLandforms.TEMPERATURE, -100.0, COLD, function, 0.0f)));
    }

    static JsonObject kept(float share) {
        return add(1.0f, mul(-(1 - share), STRENGTH));
    }

    static JsonObject ridges(JsonObject elsewhere) {
        JsonObject lake = rangeChoice(BIOME, 1.5, 100.0, 0.0f, elsewhere);
        return rangeChoice(BIOME, 0.5, 1.5, add(TerrainLandforms.RIDGES, MARKER), lake);
    }
}

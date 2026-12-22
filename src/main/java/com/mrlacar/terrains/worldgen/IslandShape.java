package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.mrlacar.terrains.worldgen.TerrainShape.add;
import static com.mrlacar.terrains.worldgen.TerrainShape.cache2d;
import static com.mrlacar.terrains.worldgen.TerrainShape.flatCache;
import static com.mrlacar.terrains.worldgen.TerrainShape.mul;
import static com.mrlacar.terrains.worldgen.TerrainShape.rangeChoice;

public final class IslandShape {
    private static final String NS = "terrains:overworld/";
    public static final String STRENGTH = NS + "islands";
    public static final String LIFT = NS + "islands_lift";
    public static final String BIOME = NS + "islands_biome";

    static final float GATE = -0.16f;
    static final float FACTOR = 5.0f;
    static final float NOISE_KEPT = 0.12f;
    public static final float ATOLL_MARKER = -80f;
    public static final float TROPICAL_MARKER = -90f;
    public static final float ROCKY_MARKER = -100f;

    private IslandShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/islands.json", FlatRelief.noiseParameters(-5, new double[]{1.0, 0.5, 0.25}));
        files.put("density_function/overworld/islands.json", field("strength"));
        files.put("density_function/overworld/islands_lift.json", field("lift"));
        files.put("density_function/overworld/islands_biome.json", field("biome"));
        return files;
    }

    private static JsonObject field(String output) {
        JsonObject inputs = new JsonObject();
        inputs.add("land", add(TerrainLandforms.FJORD_LAND, mul(-1.0f, TerrainLandforms.FJORD_CUT)));
        inputs.addProperty("continents", TerrainShape.CONTINENTS);
        inputs.addProperty("temperature", TerrainLandforms.TEMPERATURE);
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:landform");
        function.addProperty("landform", "islands");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:islands");
        function.add("inputs", inputs);
        return flatCache(cache2d(rangeChoice(TerrainShape.CONTINENTS, -100.0, GATE, function, 0.0f)));
    }

    static JsonObject kept(float share) {
        return add(1.0f, mul(-(1 - share), STRENGTH));
    }

    static JsonObject ridges(JsonObject elsewhere) {
        JsonObject rocky = rangeChoice(BIOME, 2.5, 100.0, add(TerrainLandforms.RIDGES, ROCKY_MARKER), elsewhere);
        JsonObject tropical = rangeChoice(BIOME, 1.5, 2.5, add(TerrainLandforms.RIDGES, TROPICAL_MARKER), rocky);
        return rangeChoice(BIOME, 0.5, 1.5, add(TerrainLandforms.RIDGES, ATOLL_MARKER), tropical);
    }
}

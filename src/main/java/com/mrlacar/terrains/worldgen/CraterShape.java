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

public final class CraterShape {
    private static final String NS = "terrains:overworld/";
    public static final String STRENGTH = NS + "crater";
    public static final String LIFT = NS + "crater_lift";
    public static final String BIOME = NS + "crater_biome";

    static final float GATE = -0.12f;
    static final float FACTOR = 5.0f;
    static final float NOISE_KEPT = 0.12f;
    public static final float MARKER = -110f;
    public static final float BLAST_MARKER = -120f;
    static final double BLAST_FROM = 0.125;
    static final double BLAST_COLD = -0.45;
    static final double BLAST_WARM = 0.35;
    static final double BLAST_HOT = 0.55;
    static final double BLAST_DRY_WARM = -0.35;
    static final double BLAST_WET_HOT = 0.3;

    private CraterShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/crater.json", FlatRelief.noiseParameters(-5, new double[]{1.0, 0.5, 0.25}));
        files.put("density_function/overworld/crater.json", field("strength"));
        files.put("density_function/overworld/crater_lift.json", field("lift"));
        files.put("density_function/overworld/crater_biome.json", field("biome"));
        return files;
    }

    private static JsonObject field(String output) {
        JsonObject inputs = new JsonObject();
        inputs.add("land", add(add(TerrainLandforms.FJORD_LAND, mul(-1.0f, TerrainLandforms.FJORD_CUT)), add(TerrainLandforms.VOLCANO_LIFT, TerrainLandforms.DESERT_LIFT)));
        inputs.addProperty("continents", TerrainShape.CONTINENTS);
        inputs.addProperty("erosion", NaturalShape.TERRAIN_EROSION);
        inputs.addProperty("flatness", TerrainShape.FLATNESS);
        inputs.addProperty("rivers", NaturalShape.RIVER_RIDGES);
        inputs.addProperty("lake", NaturalShape.LAKE);
        inputs.add("busy", max(max(TerrainLandforms.VOLCANO_REACH, TerrainLandforms.FJORD_SHOULDER),
                max(max(max(KarstShape.STRENGTH, GlacierShape.STRENGTH), max(ValleyShape.STRENGTH, max(ShieldShape.STRENGTH, PaintedShape.STRENGTH))),
                        max(TerrainLandforms.DESERT, TerrainLandforms.DESERT_OASIS_BIOME))));
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:landform");
        function.addProperty("landform", "crater");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:crater");
        function.add("inputs", inputs);
        return flatCache(cache2d(rangeChoice(TerrainShape.CONTINENTS, GATE, 100.0, function, 0.0f)));
    }

    static JsonObject kept(float share) {
        return add(1.0f, mul(-(1 - share), STRENGTH));
    }

    static JsonObject ridges(JsonObject elsewhere) {
        JsonObject blast = rangeChoice(mul(BIOME, green()), BLAST_FROM, 0.5, add(TerrainLandforms.RIDGES, BLAST_MARKER), elsewhere);
        return rangeChoice(BIOME, 0.5, 100.0, add(TerrainLandforms.RIDGES, MARKER), blast);
    }

    public static boolean green(double temperature, double vegetation) {
        if (temperature >= BLAST_COLD && temperature < BLAST_WARM) {
            return true;
        }
        if (temperature >= BLAST_WARM && temperature < BLAST_HOT) {
            return vegetation >= BLAST_DRY_WARM;
        }
        return temperature >= BLAST_HOT && vegetation >= BLAST_WET_HOT;
    }

    private static JsonObject green() {
        JsonObject hot = rangeChoice(TerrainLandforms.VEGETATION, BLAST_WET_HOT, 100.0, 1.0f, 0.0f);
        JsonObject warm = rangeChoice(TerrainLandforms.VEGETATION, BLAST_DRY_WARM, 100.0, 1.0f, 0.0f);
        JsonObject hotOrNot = rangeChoice(TerrainLandforms.TEMPERATURE, BLAST_HOT, 100.0, hot, 0.0f);
        return rangeChoice(TerrainLandforms.TEMPERATURE, BLAST_COLD, BLAST_WARM, 1.0f, rangeChoice(TerrainLandforms.TEMPERATURE, BLAST_WARM, BLAST_HOT, warm, hotOrNot));
    }
}

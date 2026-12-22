package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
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

public final class TerrainLandforms {
    private static final String NS = "terrains:overworld/";
    public static final String BASE_OFFSET = NS + "base_offset";
    public static final String BASE_FACTOR = NS + "base_factor";
    public static final String BASE_JAGGEDNESS = NS + "base_jaggedness";
    public static final String FJORD = NS + "fjord";
    public static final String FJORD_FLOOR = NS + "fjord_floor";
    public static final String FJORD_DISTANCE = NS + "fjord_distance";
    public static final String FJORD_SHOULDER = NS + "fjord_shoulder";
    public static final String FJORD_LAND = NS + "fjord_land";
    public static final String FJORD_CUT = NS + "fjord_cut";
    public static final String VOLCANO_LIFT = NS + "volcano_lift";
    public static final String VOLCANO = NS + "volcano";
    public static final String VOLCANO_BIOME = NS + "volcano_biome";
    public static final String VOLCANO_REACH = NS + "volcano_reach";
    public static final String DESERT_LIFT = NS + "desert_lift";
    public static final String DESERT = NS + "desert";
    public static final String DESERT_CANYON_BIOME = NS + "desert_canyon_biome";
    public static final String DESERT_OASIS_BIOME = NS + "desert_oasis_biome";
    public static final String BIOME_RIDGES = NS + "biome_ridges";
    static final String RIDGES = NS + "ridges";
    static final String TEMPERATURE = NS + "temperature";
    static final String VEGETATION = NS + "vegetation";

    static final float OFFSET_CONSTANT = -0.50375f;

    static final float FJORD_FACTOR = 4.6f;
    static final float FJORD_NOISE_KEPT = 0.7f;
    public static final float FJORD_BIOME_FROM = 0.15f;
    public static final float FJORD_BIOME_CUT = 8f;
    public static final float FJORD_MARKER = 10f;
    public static final float VOLCANO_MARKER = 20f;
    static final float VOLCANO_FACTOR = 5.0f;
    static final float VOLCANO_NOISE_KEPT = 0.15f;
    public static final float CANYON_MARKER = 30f;
    public static final float MESA_MARKER = -50f;
    public static final float OASIS_MARKER = -10f;
    public static final float DESERT_MARKER = -20f;
    public static final float BADLANDS_MARKER = -30f;
    static final float DESERT_NOISE_KEPT = 0.1f;

    private TerrainLandforms() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.putAll(Fjords.files());
        files.putAll(KarstShape.files());
        files.putAll(AncientForestShape.files());
        files.putAll(GlacierShape.files());
        files.putAll(IslandShape.files());
        files.putAll(CraterShape.files());
        files.putAll(ValleyShape.files());
        files.putAll(ShieldShape.files());
        files.putAll(PaintedShape.files());
        files.put("noise/volcano.json", volcanoNoiseParameters());
        files.put("density_function/overworld/volcano_lift.json", volcanoFunction("lift"));
        files.put("density_function/overworld/volcano.json", volcanoFunction("strength"));
        files.put("density_function/overworld/volcano_biome.json", volcanoFunction("biome"));
        files.put("density_function/overworld/volcano_reach.json", volcanoFunction("reach"));
        files.put("noise/desert.json", desertNoiseParameters());
        files.put("density_function/overworld/desert_lift.json", desertFunction("lift"));
        files.put("density_function/overworld/desert.json", desertFunction("strength"));
        files.put("density_function/overworld/desert_canyon_biome.json", desertFunction("canyon_biome"));
        files.put("density_function/overworld/desert_oasis_biome.json", desertFunction("oasis_biome"));
        files.put("density_function/overworld/offset.json", offset());
        files.put("density_function/overworld/factor.json", factor());
        files.put("density_function/overworld/jaggedness.json", jaggedness());
        files.put("density_function/overworld/biome_ridges.json", biomeRidges());
        return files;
    }

    static JsonObject offset() {
        JsonObject placed = add(add(KarstShape.LIFT, GlacierShape.LIFT), add(IslandShape.LIFT, CraterShape.LIFT));
        JsonObject wild = add(ValleyShape.LIFT, add(ShieldShape.LIFT, PaintedShape.LIFT));
        return flatCache(cache2d(add(add(add(add(FJORD_LAND, mul(-1.0f, FJORD_CUT)), VOLCANO_LIFT), DESERT_LIFT), add(placed, wild))));
    }

    static JsonObject factor() {
        JsonObject withFjords = add(BASE_FACTOR, mul(FJORD, add(FJORD_FACTOR, mul(-1.0f, BASE_FACTOR))));
        JsonObject withVolcanoes = add(withFjords, mul(VOLCANO, max(0.0f, add(VOLCANO_FACTOR, mul(-1.0f, withFjords)))));
        JsonObject withKarst = add(mul(KarstShape.kept(0), withVolcanoes), mul(KarstShape.FACTOR, KarstShape.STRENGTH));
        JsonObject withGlaciers = add(mul(GlacierShape.kept(0), withKarst), mul(GlacierShape.FACTOR, GlacierShape.STRENGTH));
        JsonObject withIslands = add(mul(IslandShape.kept(0), withGlaciers), mul(IslandShape.FACTOR, IslandShape.STRENGTH));
        JsonObject withValleys = add(mul(ValleyShape.kept(0), withIslands), mul(ValleyShape.FACTOR, ValleyShape.STRENGTH));
        JsonObject withHills = add(mul(PaintedShape.kept(0), withValleys), mul(PaintedShape.FACTOR, PaintedShape.STRENGTH));
        return flatCache(cache2d(add(mul(CraterShape.kept(0), withHills), mul(CraterShape.FACTOR, CraterShape.STRENGTH))));
    }

    static JsonObject jaggedness() {
        JsonObject landforms = mul(add(1.0f, mul(-1.0f, FJORD)), mul(add(1.0f, mul(-1.0f, VOLCANO)), add(1.0f, mul(-1.0f, DESERT))));
        return flatCache(cache2d(mul(BASE_JAGGEDNESS, mul(landforms, mul(mul(KarstShape.kept(0), GlacierShape.kept(0)), mul(mul(IslandShape.kept(0), CraterShape.kept(0)), mul(ValleyShape.kept(0), PaintedShape.kept(0))))))));
    }

    static JsonObject noiseWeight() {
        return mul(add(1.0f, mul(-(1 - FJORD_NOISE_KEPT), FJORD)), mul(add(1.0f, mul(-(1 - VOLCANO_NOISE_KEPT), VOLCANO)),
                mul(add(1.0f, mul(-(1 - DESERT_NOISE_KEPT), DESERT)), mul(mul(KarstShape.kept(KarstShape.NOISE_KEPT), GlacierShape.kept(GlacierShape.NOISE_KEPT)), mul(mul(IslandShape.kept(IslandShape.NOISE_KEPT), CraterShape.kept(CraterShape.NOISE_KEPT)),
                        mul(ValleyShape.kept(ValleyShape.NOISE_KEPT), PaintedShape.kept(PaintedShape.NOISE_KEPT)))))));
    }

    static JsonObject biomeRidges() {
        JsonObject rocks = add(RIDGES, NaturalShape.SHORE_MARKER);
        JsonObject notInDeserts = rangeChoice(TEMPERATURE, NaturalShape.SHORE_HOT, 100.0, rangeChoice(VEGETATION, -100.0, NaturalShape.SHORE_DRY, RIDGES, rocks), rocks);
        JsonObject low = rangeChoice(BASE_OFFSET, -100.0, TerrainShape.round(OFFSET_CONSTANT + TerrainShape.offsetFor(NaturalShape.SHORE_TOP)), notInDeserts, RIDGES);
        JsonObject headland = rangeChoice(NaturalShape.TERRAIN_CONTINENTS, NaturalShape.SHORE_FROM, NaturalShape.SHORE_TO,
                rangeChoice(RIDGES, -0.05, 0.05, RIDGES, low), RIDGES);
        JsonObject shore = rangeChoice(NaturalShape.COAST_TYPE, NaturalShape.ROCKY_FROM, 100.0, headland, RIDGES);
        JsonObject lake = rangeChoice(NaturalShape.LAKE, NaturalShape.LAKE_WATER, 100.0, 0.0f, AncientForestShape.ridges(shore));
        JsonObject karst = rangeChoice(KarstShape.BIOME, 0.5, 100.0, add(RIDGES, KarstShape.MARKER), lake);
        JsonObject fjord = rangeChoice(FJORD_CUT, FJORD_BIOME_CUT / 128.0, 100.0, add(RIDGES, FJORD_MARKER), karst);
        JsonObject fjordOrNot = rangeChoice(Fjords.WET, FJORD_BIOME_FROM, 100.0, fjord, karst);
        JsonObject mesa = rangeChoice(VOLCANO_BIOME, 1.5, 100.0, add(RIDGES, MESA_MARKER), GlacierShape.ridges(ValleyShape.ridges(PaintedShape.ridges(ShieldShape.ridges(fjordOrNot)))));
        JsonObject volcano = rangeChoice(VOLCANO_BIOME, 0.5, 1.5, add(RIDGES, VOLCANO_MARKER), mesa);
        JsonObject redTop = rangeChoice(DESERT_CANYON_BIOME, 2.5, 100.0, add(RIDGES, BADLANDS_MARKER), volcano);
        JsonObject top = rangeChoice(DESERT_CANYON_BIOME, 1.5, 2.5, add(RIDGES, DESERT_MARKER), redTop);
        JsonObject canyon = rangeChoice(DESERT_CANYON_BIOME, 0.5, 1.5, add(RIDGES, CANYON_MARKER), top);
        return flatCache(CraterShape.ridges(IslandShape.ridges(rangeChoice(DESERT_OASIS_BIOME, 0.5, 100.0, add(RIDGES, OASIS_MARKER), canyon))));
    }

    public static JsonObject volcanoNoiseParameters() {
        JsonArray amplitudes = new JsonArray();
        amplitudes.add(1.0);
        amplitudes.add(0.5);
        JsonObject noise = new JsonObject();
        noise.addProperty("firstOctave", -5);
        noise.add("amplitudes", amplitudes);
        return noise;
    }

    static JsonObject volcanoFunction(String output) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:volcano");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:volcano");
        function.addProperty("continents", TerrainShape.CONTINENTS);
        function.addProperty("erosion", TerrainShape.EROSION);
        function.addProperty("ridges", TerrainShape.RIDGES_FOLDED);
        function.addProperty("fjord", FJORD_SHOULDER);
        function.addProperty("base", BASE_OFFSET);
        function.addProperty("rivers", NaturalShape.RIVER_RIDGES);
        function.addProperty("lake", NaturalShape.LAKE);
        return flatCache(cache2d(function));
    }

    public static JsonObject desertNoiseParameters() {
        JsonArray amplitudes = new JsonArray();
        amplitudes.add(1.0);
        amplitudes.add(0.5);
        amplitudes.add(0.25);
        JsonObject noise = new JsonObject();
        noise.addProperty("firstOctave", -5);
        noise.add("amplitudes", amplitudes);
        return noise;
    }

    static JsonObject desertFunction(String output) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "terrains:desert");
        function.addProperty("output", output);
        function.addProperty("noise", "terrains:desert");
        function.addProperty("temperature", TEMPERATURE);
        function.addProperty("vegetation", VEGETATION);
        function.addProperty("continents", TerrainShape.CONTINENTS);
        function.addProperty("erosion", TerrainShape.EROSION);
        function.addProperty("ridges", RIDGES);
        function.addProperty("flatness", TerrainShape.FLATNESS);
        function.addProperty("base", BASE_OFFSET);
        function.addProperty("volcano", VOLCANO_REACH);
        return flatCache(cache2d(function));
    }

    public static double unmarked(double weirdness) {
        double value = weirdness;
        while (value > FJORD_MARKER / 2 + 0.5) {
            value -= FJORD_MARKER;
        }
        while (value < -(FJORD_MARKER / 2 + 0.5)) {
            value += FJORD_MARKER;
        }
        return value;
    }
}

package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.mrlacar.terrains.worldgen.Fjords.clamp;
import static com.mrlacar.terrains.worldgen.NaturalShape.mask;
import static com.mrlacar.terrains.worldgen.NaturalShape.noise;
import static com.mrlacar.terrains.worldgen.TerrainShape.add;
import static com.mrlacar.terrains.worldgen.TerrainShape.cache2d;
import static com.mrlacar.terrains.worldgen.TerrainShape.flatCache;
import static com.mrlacar.terrains.worldgen.TerrainShape.mul;
import static com.mrlacar.terrains.worldgen.TerrainShape.rangeChoice;

public final class AncientForestShape {
    private static final String NS = "terrains:overworld/";
    public static final String STRENGTH = NS + "ancient_forest";
    public static final String BIOME = NS + "ancient_forest_biome";
    static final NaturalShape.Noise REGIONS = new NaturalShape.Noise("ancient_forest_region", -9, 0.5, 1.0, 0.45, 0.2);
    public static final float FOREST_MARKER = -130f;
    public static final float TAIGA_MARKER = -140f;
    static final float REGION_FROM = 0.135f;
    static final float REGION_FULL = 0.185f;
    static final float[][] BY_TEMPERATURE = {{-0.5f, 0}, {-0.43f, 1}, {0.17f, 1}, {0.23f, 0}};
    static final float[][] BY_HUMIDITY = {{0.08f, 0}, {0.14f, 1}};
    static final float[][] BY_EROSION = {{-0.42f, 0}, {-0.34f, 1}};
    static final float[][] BY_CONTINENTALNESS = {{-0.11f, 0}, {-0.03f, 1}};
    static final float COLD_BELOW = -0.15f;
    static final float FJORD_FADE = 3f;
    static final double BIOME_FROM = 0.5;
    static final double BANK_RIDGES = 0.2667;
    static final double BANK_EROSION = 0.05;
    static final double SWAMP_WET = 0.3;
    static final double COLD_SWAMP_WET = 0.1;

    private AncientForestShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/" + REGIONS.name() + ".json", FlatRelief.noiseParameters(REGIONS.firstOctave(), REGIONS.amplitudes()));
        files.put("density_function/overworld/ancient_forest.json", strength());
        files.put("density_function/overworld/ancient_forest_biome.json", biome());
        return files;
    }

    static JsonObject strength() {
        JsonObject climate = mul(mask(TerrainLandforms.TEMPERATURE, BY_TEMPERATURE), mask(TerrainLandforms.VEGETATION, BY_HUMIDITY));
        JsonObject land = mul(mask(NaturalShape.TERRAIN_EROSION, BY_EROSION), mask(NaturalShape.TERRAIN_CONTINENTS, BY_CONTINENTALNESS));
        JsonObject free = mul(add(1.0f, mul(-1.0f, TerrainLandforms.VOLCANO_REACH)),
                clamp(add(1.0f, mul(-FJORD_FADE, TerrainLandforms.FJORD_SHOULDER)), 0, 1));
        JsonObject region = mask(noise(REGIONS), new float[][]{{REGION_FROM, 0}, {REGION_FULL, 1}});
        return flatCache(cache2d(mul(region, mul(mul(climate, land), free))));
    }

    static JsonObject biome() {
        JsonObject kind = rangeChoice(TerrainLandforms.TEMPERATURE, -100.0, COLD_BELOW, 2.0f, 1.0f);
        JsonObject temperateBank = rangeChoice(TerrainLandforms.VEGETATION, SWAMP_WET, 100.0, 0.0f, kind);
        JsonObject coldBank = rangeChoice(TerrainLandforms.RIDGES, 0.0, 100.0, rangeChoice(TerrainLandforms.VEGETATION, COLD_SWAMP_WET, 100.0, 0.0f, kind), kind);
        JsonObject bank = rangeChoice(TerrainLandforms.TEMPERATURE, -100.0, COLD_BELOW, coldBank, temperateBank);
        JsonObject low = rangeChoice(TerrainLandforms.RIDGES, -BANK_RIDGES, BANK_RIDGES, rangeChoice(NaturalShape.TERRAIN_EROSION, BANK_EROSION, 100.0, bank, kind), kind);
        JsonObject land = rangeChoice(TerrainLandforms.RIDGES, -0.05, 0.05, 0.0f, low);
        return flatCache(cache2d(rangeChoice(STRENGTH, BIOME_FROM, 100.0, land, 0.0f)));
    }

    static JsonObject ridges(JsonObject next) {
        JsonObject forest = rangeChoice(BIOME, 0.5, 1.5, add(TerrainLandforms.RIDGES, FOREST_MARKER), next);
        return rangeChoice(BIOME, 1.5, 100.0, add(TerrainLandforms.RIDGES, TAIGA_MARKER), forest);
    }
}

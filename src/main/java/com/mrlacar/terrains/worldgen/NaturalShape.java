package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;

import static com.mrlacar.terrains.worldgen.TerrainShape.add;
import static com.mrlacar.terrains.worldgen.TerrainShape.cache2d;
import static com.mrlacar.terrains.worldgen.TerrainShape.flatCache;
import static com.mrlacar.terrains.worldgen.TerrainShape.max;
import static com.mrlacar.terrains.worldgen.TerrainShape.min;
import static com.mrlacar.terrains.worldgen.TerrainShape.monotoneDerivatives;
import static com.mrlacar.terrains.worldgen.TerrainShape.mul;
import static com.mrlacar.terrains.worldgen.TerrainShape.offsetFor;
import static com.mrlacar.terrains.worldgen.TerrainShape.point;
import static com.mrlacar.terrains.worldgen.TerrainShape.rangeChoice;
import static com.mrlacar.terrains.worldgen.TerrainShape.round;
import static com.mrlacar.terrains.worldgen.TerrainShape.spline;

public final class NaturalShape {
    private static final String NS = "terrains:overworld/";
    public static final String RIVER_RIDGES = NS + "river_ridges";
    public static final String TERRAIN_RIDGES = NS + "terrain_ridges";
    public static final String TERRAIN_EROSION = NS + "terrain_erosion";
    public static final String TERRAIN_CONTINENTS = NS + "terrain_continents";
    public static final String BANK_TYPE = NS + "bank_type";
    public static final String COAST_TYPE = NS + "coast_type";
    public static final String LAKE = NS + "lake";
    public static final String LAND_OFFSET = NS + "land_offset";

    public record Noise(String name, int firstOctave, double scale, double... amplitudes) {
    }

    static final Noise RIVER_BANKS = new Noise("river_banks", -5, 0.9, 1.0, 0.6);
    static final Noise RIVER_WIDTH = new Noise("river_width", -9, 1.2, 1.0, 0.6);
    static final Noise RIVER_ISLETS = new Noise("river_islets", -6, 1.3, 1.0, 0.7);
    static final Noise BANKS = new Noise("bank_type", -8, 1.3, 1.0, 0.7);
    static final Noise COASTS = new Noise("coast_type", -9, 1.1, 1.0, 0.6);
    static final Noise COAST_DETAIL = new Noise("coast_detail", -7, 1.1, 1.0, 0.7, 0.4);
    static final Noise SEA_STACKS = new Noise("sea_stacks", -5, 1.1, 1.0);
    static final Noise LAKES = new Noise("lakes", -8, 1.25, 1.0, 0.5, 0.35, 0.25);
    static final Noise HILL_FEET = new Noise("hill_feet", -8, 1.0, 1.0, 0.4);
    static final Noise HILL_FEET_FINE = new Noise("hill_feet_fine", -6, 0.75, 1.0);
    static final Noise HILL_FOLDS = new Noise("hill_folds", -7, 1.0, 1.0, 0.45, 0.2);

    public static final List<Noise> NOISES = List.of(RIVER_BANKS, RIVER_WIDTH, RIVER_ISLETS, BANKS, COASTS, COAST_DETAIL, SEA_STACKS, LAKES,
            HILL_FEET, HILL_FEET_FINE, HILL_FOLDS);

    static final float RIVER_BANK_WIGGLE = 0.22f;
    static final float RIVER_WIDENING = 0.26f;
    static final float RIVER_DETAIL_BELOW = -0.02f;
    static final float ISLET_RIDGES = -0.5f;
    static final float[][] ISLET_BY_NOISE = {{0.24f, 0}, {0.46f, 1}};
    static final float[][] ISLET_BY_CHANNEL = {{-0.9f, 1}, {-0.8f, 0}};
    static final float[][] ISLET_BY_WIDTH = {{-0.25f, 0.2f}, {0.1f, 1}};

    static final float[] BANK_AT = {-0.3f, -0.02f, 0.37f, 0.66f};
    static final float[][] GENTLE_BANK = {{0, 61.0f}, {0.09f, 61.8f}, {0.19f, 62.6f}, {0.30f, 63.4f}, {0.42f, 64.5f}, {0.55f, 65.7f}, {0.70f, 66.8f}};
    static final float[][] STEEP_BANK = {{0, 60.6f}, {0.05f, 62.0f}, {0.10f, 64.4f}, {0.16f, 66.6f}, {0.24f, 67.8f}, {0.36f, 68.2f}, {0.67f, 68.0f}};
    static final float[][] BLUFF_BANK = {{0, 60.0f}, {0.05f, 62.4f}, {0.10f, 66.2f}, {0.16f, 69.6f}, {0.24f, 71.4f}, {0.36f, 71.8f}, {0.67f, 70.4f}};
    static final float BANK_PLAIN_FROM = 0.2f;
    private static final float PROFILE_STEP = 0.05f;

    static final float COAST_WIGGLE = 0.06f;
    static final float HEADLAND_REACH = 0.022f;
    static final float[] COAST_AT = {-0.14f, 0.04f, 0.2f};
    static final float[][] COAST_SURFACES = {
            {-0.165f, 62.4f, 61.2f, 64.5f},
            {-0.145f, 63.9f, 66.6f, 72.0f},
            {-0.120f, 65.6f, 67.3f, 72.6f},
    };
    static final float ROCKY_FROM = 0.2f;
    static final float[][] ROCKY = {{0.1f, 0}, {0.2f, 1}};
    static final float[][] STACKS_BY_NOISE = {{0.28f, 0}, {0.42f, 0.75f}, {0.75f, 1}};
    static final float STACKS_FROM = -0.226f;
    static final float STACKS_TO = -0.166f;
    static final float[][] STACK_BASE = {{0, 40f}, {0.35f, 57f}, {0.65f, 66f}, {1, 75f}};
    public static final float SHORE_MARKER = -40f;
    static final float SHORE_FROM = -0.214f;
    static final float SHORE_TO = -0.112f;
    static final float SHORE_TOP = 100f;
    static final float SHORE_HOT = 0.35f;
    static final float SHORE_DRY = -0.1f;

    static final float LAKE_FROM = 0.44f;
    static final float LAKE_FULL = 0.76f;
    public static final float LAKE_WATER = 0.36f;
    static final float[][] LAKE_SURFACE = {{0, 84f}, {0.08f, 71f}, {0.18f, 67f}, {0.28f, 64.6f}, {0.36f, 62.6f}, {0.5f, 60.4f}, {0.75f, 56.5f}, {1, 53f}};
    static final float LAKE_HOT = 0.3f;
    static final float LAKE_DRY = 0.1f;

    static final float FEET_WARP = 0.30f;
    static final float FEET_WARP_FINE = 0.10f;
    static final float[][] FEET_BY_EROSION = {{-0.55f, 0}, {-0.38f, 1}, {0.2f, 1}, {0.4f, 0}};
    static final float[][] HILL_TOPS = {{-0.1f, 71f}, {0.25f, 94f}, {1.0f, 106f}};
    static final float[][] HILL_RISE = {{0.05f, 0.08f}, {0.3f, 0.36f}, {0.55f, 0.68f}, {0.8f, 0.92f}, {1.0f, 1.0f}};
    static final float[][] FOLDS_BY_HEIGHT = {{69f, 0}, {82f, 1}, {112f, 1}, {150f, 0.4f}};
    static final float[][] FOLD_BLOCKS = {{0, -7f}, {0.07f, -4f}, {0.16f, 0f}, {0.32f, 3f}, {0.6f, 5f}};

    private NaturalShape() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        for (Noise noise : NOISES) {
            files.put("noise/" + noise.name() + ".json", FlatRelief.noiseParameters(noise.firstOctave(), noise.amplitudes()));
        }
        files.put("density_function/overworld/river_ridges.json", riverRidges());
        files.put("density_function/overworld/terrain_ridges.json", terrainRidges());
        files.put("density_function/overworld/terrain_erosion.json", terrainErosion());
        files.put("density_function/overworld/terrain_continents.json", terrainContinents());
        files.put("density_function/overworld/bank_type.json", flatCache(noise(BANKS)));
        files.put("density_function/overworld/coast_type.json", flatCache(noise(COASTS)));
        files.put("density_function/overworld/lake.json", lake());
        files.put("density_function/overworld/base_offset.json", baseOffset());
        return files;
    }

    public static JsonObject noise(Noise noise) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:noise");
        function.addProperty("noise", "terrains:" + noise.name());
        function.addProperty("xz_scale", noise.scale());
        function.addProperty("y_scale", 0.0);
        return function;
    }

    static JsonObject riverRidges() {
        JsonObject banks = mul(RIVER_BANK_WIGGLE, mul(noise(RIVER_BANKS),
                mask(TerrainShape.RIDGES_FOLDED, new float[][]{{-1, 0.6f}, {-0.85f, 1}, {-0.45f, 1}, {-0.1f, 0}})));
        JsonObject wider = mul(mask(noise(RIVER_WIDTH), new float[][]{{-0.02f, 0}, {0.36f, -RIVER_WIDENING}}),
                mask(TerrainShape.RIDGES_FOLDED, new float[][]{{-0.6f, 1}, {0, 0}}));
        JsonObject detailed = max(-1.0f, add(TerrainShape.RIDGES_FOLDED, add(banks, wider)));
        return flatCache(cache2d(rangeChoice(TerrainShape.RIDGES_FOLDED, -100.0, RIVER_DETAIL_BELOW, detailed, TerrainShape.RIDGES_FOLDED)));
    }

    static JsonObject terrainRidges() {
        JsonObject islet = mul(mask(noise(RIVER_ISLETS), ISLET_BY_NOISE), mul(mask(RIVER_RIDGES, ISLET_BY_CHANNEL), mask(noise(RIVER_WIDTH), ISLET_BY_WIDTH)));
        JsonObject risen = add(RIVER_RIDGES, mul(islet, add(ISLET_RIDGES, mul(-1.0f, RIVER_RIDGES))));
        return flatCache(cache2d(rangeChoice(RIVER_RIDGES, -100.0, ISLET_BY_CHANNEL[1][0], risen, RIVER_RIDGES)));
    }

    static JsonObject terrainErosion() {
        JsonObject warp = mul(mask(TerrainShape.EROSION, FEET_BY_EROSION), add(mul(FEET_WARP, noise(HILL_FEET)), mul(FEET_WARP_FINE, noise(HILL_FEET_FINE))));
        return flatCache(cache2d(rangeChoice(TerrainShape.EROSION, FEET_BY_EROSION[0][0], FEET_BY_EROSION[3][0],
                add(TerrainShape.EROSION, warp), TerrainShape.EROSION)));
    }

    static JsonObject terrainContinents() {
        JsonObject warp = mul(mask(TerrainShape.CONTINENTS, new float[][]{{-0.27f, 0}, {-0.21f, 1}, {-0.12f, 1}, {-0.06f, 0}}),
                add(mul(COAST_WIGGLE, noise(COAST_DETAIL)), mul(HEADLAND_REACH, mask(COAST_TYPE, ROCKY))));
        return flatCache(cache2d(rangeChoice(TerrainShape.CONTINENTS, -0.27, -0.06, add(TerrainShape.CONTINENTS, warp), TerrainShape.CONTINENTS)));
    }

    static JsonObject rockyCoast() {
        return mul(mask(COAST_TYPE, ROCKY), mask(TERRAIN_CONTINENTS, new float[][]{{-0.12f, 1}, {-0.08f, 0}}));
    }

    static JsonObject lake() {
        float slope = 1 / (LAKE_FULL - LAKE_FROM);
        JsonArray points = new JsonArray();
        points.add(point(LAKE_FROM - 0.05f, 0, 0));
        points.add(point(LAKE_FROM + 0.05f, 0.05f * slope, slope));
        points.add(point(LAKE_FULL, 1, slope));
        JsonObject hollow = function(noise(LAKES), points);
        JsonObject where = mul(mask(TerrainShape.FLATNESS, new float[][]{{0.5f, 0}, {0.95f, 1}}), mask(TERRAIN_CONTINENTS, new float[][]{{-0.08f, 0}, {-0.03f, 1}}));
        JsonObject lake = mul(hollow, where);
        JsonObject notInDeserts = rangeChoice(TerrainLandforms.TEMPERATURE, LAKE_HOT, 100.0,
                rangeChoice(TerrainLandforms.VEGETATION, -100.0, LAKE_DRY, 0.0f, lake), lake);
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD_SHOULDER, 0.001, 100.0, 0.0f, notInDeserts)));
    }

    static JsonObject baseOffset() {
        JsonObject folds = mul(mask(LAND_OFFSET, offsets(FOLDS_BY_HEIGHT)), absolute(HILL_FOLDS, FOLD_BLOCKS, 128f));
        JsonObject land = add(add(LAND_OFFSET, FlatRelief.RELIEF),
                rangeChoice(LAND_OFFSET, TerrainLandforms.OFFSET_CONSTANT + offsetFor(FOLDS_BY_HEIGHT[0][0]), 100.0, folds, 0.0f));
        JsonObject withLakes = rangeChoice(LAKE, 0.002, 100.0, min(land, lakeFloor()), land);
        return flatCache(cache2d(rangeChoice(TERRAIN_CONTINENTS, STACKS_FROM, STACKS_TO, max(land, stacks()), withLakes)));
    }

    private static float[][] offsets(float[][] byHeight) {
        float[][] offsets = new float[byHeight.length][];
        for (int i = 0; i < byHeight.length; i++) {
            offsets[i] = new float[]{TerrainLandforms.OFFSET_CONSTANT + offsetFor(byHeight[i][0]), byHeight[i][1]};
        }
        return offsets;
    }

    static JsonObject absolute(Noise noise, float[][] values, float unit) {
        JsonObject absolute = new JsonObject();
        absolute.addProperty("type", "minecraft:abs");
        absolute.add("argument", noise(noise));
        int n = values.length;
        float[] x = new float[n];
        float[] y = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = values[i][0];
            y[i] = values[i][1] / unit;
        }
        float[] slopes = monotoneDerivatives(x, y);
        slopes[0] = (y[1] - y[0]) / (x[1] - x[0]);
        JsonArray points = new JsonArray();
        for (int i = 0; i < n; i++) {
            points.add(point(x[i], y[i], slopes[i]));
        }
        return function(absolute, points);
    }

    private static JsonObject lakeFloor() {
        TerrainShape.Profile profile = surfaceProfile(LAKE_SURFACE, 0.06f);
        JsonObject spline = profile.json(LAKE);
        return add(TerrainLandforms.OFFSET_CONSTANT, TerrainShape.splineFunction(spline));
    }

    private static JsonObject stacks() {
        JsonObject strength = mul(mask(COAST_TYPE, ROCKY), mul(mask(TERRAIN_CONTINENTS, new float[][]{{STACKS_FROM, 0}, {STACKS_FROM + 0.012f, 1},
                {STACKS_TO - 0.01f, 1}, {STACKS_TO, 0}}), mask(noise(SEA_STACKS), STACKS_BY_NOISE)));
        int n = STACK_BASE.length;
        float[] x = new float[n];
        float[] y = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = STACK_BASE[i][0];
            y[i] = offsetFor(STACK_BASE[i][1]);
        }
        float[] slopes = monotoneDerivatives(x, y);
        JsonArray points = new JsonArray();
        for (int i = 0; i < n; i++) {
            points.add(point(x[i], y[i], slopes[i]));
        }
        return add(TerrainLandforms.OFFSET_CONSTANT, function(strength, points));
    }

    static JsonObject bankTypes(Function<TerrainShape.Profile, JsonObject> profile, TerrainShape.Profile gentle, TerrainShape.Profile normal,
                                TerrainShape.Profile steep, TerrainShape.Profile bluff) {
        JsonArray points = new JsonArray();
        points.add(point(BANK_AT[0], profile.apply(gentle), 0));
        points.add(point(BANK_AT[1], profile.apply(normal), 0));
        points.add(point(BANK_AT[2], profile.apply(steep), 0));
        points.add(point(BANK_AT[3], profile.apply(bluff), 0));
        return spline(BANK_TYPE, points);
    }

    static TerrainShape.Profile bank(float[][] shape, TerrainShape.Profile normal, float edge, float[] plain) {
        List<float[]> surfaces = new ArrayList<>();
        for (float[] part : shape) {
            surfaces.add(new float[]{edge + part[0], part[1]});
        }
        for (float ridges = BANK_PLAIN_FROM; ridges < 1.01f; ridges += 0.4f) {
            float t = Math.min(1, (ridges - TerrainShape.BANK_TOP_RIDGES) / (1 - TerrainShape.BANK_TOP_RIDGES));
            surfaces.add(new float[]{ridges, plain[0] + (plain[1] - plain[0]) * t});
        }
        TerrainShape.Profile dry = surfaceProfile(surfaces.toArray(new float[0][]), PROFILE_STEP);
        TerrainShape.Profile whole = new TerrainShape.Profile();
        float bed = normal.values.get(0);
        float bedSlope = (dry.values.get(0) - bed) / (dry.locations.get(0) + 1);
        whole.add(-1, bed, round(Math.min(0.5f, 2.2f * bedSlope)));
        for (int i = 0; i < dry.size(); i++) {
            float derivative = dry.derivatives.get(i);
            if (i == 0) {
                float next = (dry.values.get(1) - dry.values.get(0)) / (dry.locations.get(1) - dry.locations.get(0));
                derivative = round(2 * bedSlope * next / (bedSlope + next));
            }
            whole.add(dry.locations.get(i), dry.values.get(i), derivative);
        }
        return whole;
    }

    static TerrainShape.Profile surfaceProfile(float[][] surfaces, float step) {
        int n = surfaces.length;
        float[] x = new float[n];
        float[] y = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = surfaces[i][0];
            y[i] = surfaces[i][1];
        }
        float[] slopes = monotoneDerivatives(x, y);
        TreeSet<Float> locations = new TreeSet<>();
        for (int i = 0; i + 1 < n; i++) {
            locations.add(round(x[i]));
            int parts = Math.max(1, Math.round((x[i + 1] - x[i]) / step));
            for (int k = 1; k < parts; k++) {
                locations.add(round(x[i] + (x[i + 1] - x[i]) * k / parts));
            }
            for (int corner = 48; corner <= 88; corner += 8) {
                float low = Math.min(y[i], y[i + 1]);
                float high = Math.max(y[i], y[i + 1]);
                if (corner > low && corner < high) {
                    float from = x[i];
                    float to = x[i + 1];
                    boolean rising = y[i + 1] > y[i];
                    for (int k = 0; k < 30; k++) {
                        float middle = (from + to) / 2;
                        if (TerrainShape.hermite(x, y, slopes, middle) < corner == rising) {
                            from = middle;
                        } else {
                            to = middle;
                        }
                    }
                    locations.add(round((from + to) / 2));
                }
            }
        }
        locations.add(round(x[n - 1]));
        List<Float> kept = new ArrayList<>();
        for (float location : locations) {
            if (kept.isEmpty() || location - kept.get(kept.size() - 1) > 0.004f) {
                kept.add(location);
            }
        }
        float[] at = new float[kept.size()];
        float[] offsets = new float[kept.size()];
        for (int i = 0; i < at.length; i++) {
            at[i] = kept.get(i);
            offsets[i] = round(offsetFor(TerrainShape.baseFor(TerrainShape.hermite(x, y, slopes, at[i]))));
        }
        float[] derivatives = monotoneDerivatives(at, offsets);
        TerrainShape.Profile profile = new TerrainShape.Profile();
        for (int i = 0; i < at.length; i++) {
            profile.add(at[i], offsets[i], derivatives[i]);
        }
        return profile;
    }

    static JsonObject coastTypes(int row) {
        JsonArray points = new JsonArray();
        for (int type = 0; type < COAST_AT.length; type++) {
            float shore = round(offsetFor(TerrainShape.baseFor(COAST_SURFACES[row][type + 1])));
            TerrainShape.Profile profile = new TerrainShape.Profile();
            float bed = round(offsetFor(TerrainShape.COAST_RIVER_BASE));
            profile.add(-1, bed, round(Math.min(0.5f, 2 * (shore - bed) / 0.6f)));
            profile.add(-0.4f, shore, 0);
            points.add(point(COAST_AT[type], profile.json(TerrainShape.RIDGES_FOLDED), 0));
        }
        return spline(COAST_TYPE, points);
    }

    static TerrainShape.Profile gentleHills(TerrainShape.Profile flat, float continentalness) {
        float top = HILL_TOPS[HILL_TOPS.length - 1][1];
        for (float[] known : HILL_TOPS) {
            if (Math.abs(known[0] - continentalness) < 1.0e-3f) {
                top = known[1];
            }
        }
        List<float[]> points = new ArrayList<>();
        for (int i = 0; i < flat.size(); i++) {
            if (flat.locations.get(i) <= TerrainShape.BANK_TOP_RIDGES + 1.0e-3f) {
                points.add(new float[]{flat.locations.get(i), flat.values.get(i), flat.derivatives.get(i)});
            }
        }
        int banks = points.size();
        float peak = offsetFor(top);
        for (float[] rise : HILL_RISE) {
            float plain = flat.valueAt(rise[0]);
            points.add(new float[]{rise[0], Math.max(plain, plain + (peak - plain) * rise[1]), 0});
        }
        float[] x = new float[points.size()];
        float[] y = new float[points.size()];
        for (int i = 0; i < x.length; i++) {
            x[i] = points.get(i)[0];
            y[i] = points.get(i)[1];
        }
        float[] slopes = monotoneDerivatives(x, y);
        TerrainShape.Profile profile = new TerrainShape.Profile();
        for (int i = 0; i < x.length; i++) {
            profile.add(x[i], round(y[i]), i < banks - 1 ? points.get(i)[2] : slopes[i]);
        }
        return profile;
    }

    static JsonObject mask(Object coordinate, float[][] points) {
        JsonArray array = new JsonArray();
        for (float[] point : points) {
            array.add(point(round(point[0]), round(point[1]), 0));
        }
        return function(coordinate, array);
    }

    private static JsonObject function(Object coordinate, JsonArray points) {
        JsonObject spline = new JsonObject();
        spline.add("coordinate", coordinate instanceof JsonElement element ? element : new JsonPrimitive((String) coordinate));
        spline.add("points", points);
        return TerrainShape.splineFunction(spline);
    }
}

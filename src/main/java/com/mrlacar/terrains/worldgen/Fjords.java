package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.mrlacar.terrains.worldgen.NaturalShape.mask;
import static com.mrlacar.terrains.worldgen.NaturalShape.noise;
import static com.mrlacar.terrains.worldgen.TerrainShape.add;
import static com.mrlacar.terrains.worldgen.TerrainShape.cache2d;
import static com.mrlacar.terrains.worldgen.TerrainShape.flatCache;
import static com.mrlacar.terrains.worldgen.TerrainShape.max;
import static com.mrlacar.terrains.worldgen.TerrainShape.monotoneDerivatives;
import static com.mrlacar.terrains.worldgen.TerrainShape.mul;
import static com.mrlacar.terrains.worldgen.TerrainShape.offsetFor;
import static com.mrlacar.terrains.worldgen.TerrainShape.point;
import static com.mrlacar.terrains.worldgen.TerrainShape.rangeChoice;
import static com.mrlacar.terrains.worldgen.TerrainShape.round;
import static com.mrlacar.terrains.worldgen.TerrainShape.spline;
import static com.mrlacar.terrains.worldgen.TerrainShape.splineFunction;

public final class Fjords {
    private static final String NS = "terrains:overworld/";
    static final String WHERE = NS + "fjord_where";
    static final String NOISE = NS + "fjord_noise";
    static final String ROUGHNESS = NS + "fjord_roughness";
    static final String SCALE = NS + "fjord_scale";
    public static final String CHANNEL = NS + "fjord_channel";
    public static final String ARMS = NS + "fjord_arms";
    static final String ARM_NOISE = NS + "fjord_arm_noise";
    static final String ARM_FLOOR = NS + "fjord_arm_floor";
    static final String ARM_PEAK = NS + "fjord_arm_peak";
    public static final String WET = NS + "fjord_wet";

    public static final int FIRST_OCTAVE = -10;
    public static final double[] AMPLITUDES = {1.0, 0.0, 0.3};
    public static final double XZ_SCALE = 0.5;

    static final NaturalShape.Noise BENDS_X = new NaturalShape.Noise("fjord_bends_x", -8, 1.2, 1.0, 0.4);
    static final NaturalShape.Noise BENDS_Z = new NaturalShape.Noise("fjord_bends_z", -8, 1.2, 1.0, 0.4);
    static final NaturalShape.Noise WIDTH = new NaturalShape.Noise("fjord_width", -9, 1.1, 1.0, 0.6);
    static final NaturalShape.Noise WALLS = new NaturalShape.Noise("fjord_walls", -6, 1.15, 1.0, 0.6);
    static final NaturalShape.Noise HILLS = new NaturalShape.Noise("fjord_hills", -8, 1.15, 1.0, 0.5, 0.3);
    static final NaturalShape.Noise ARM_LINES = new NaturalShape.Noise("fjord_arms", -9, 1.2, 1.0, 0.35);
    static final NaturalShape.Noise SIDES = new NaturalShape.Noise("fjord_sides", -8, 0.7, 1.0, 0.5);
    static final NaturalShape.Noise SKERRIES = new NaturalShape.Noise("fjord_skerries", -5, 0.8, 1.0, 0.5);

    public static final List<NaturalShape.Noise> NOISES = List.of(BENDS_X, BENDS_Z, WIDTH, WALLS, HILLS, ARM_LINES, SIDES, SKERRIES);

    static final float BEND_BLOCKS = 26f;
    static final float ARM_BEND_BLOCKS = 12f;
    static final float FAR = 1.0e6f;
    static final float REACH = 440f;
    static final float SLOPE_STEP = 4f;
    private static final double SLOPE_SQUARED_MIN = 1.0e-9;
    private static final double SLOPE_SQUARED_MAX = 1.0e-2;
    private static final double SLOPE_SQUARED_RATIO = 1.5;

    static final float[][] BY_CONTINENTALNESS = {{-0.36f, 0}, {-0.27f, 1}, {0.5f, 1}, {0.7f, 0}};
    static final float[][] BY_EROSION = {{-0.22f, 1}, {-0.08f, 0}};
    static final float[][] BY_TEMPERATURE = {{-0.58f, 0}, {-0.42f, 1}, {0.15f, 1}, {0.28f, 0}};

    static final float[][] NARROWING = {{-0.5f, -0.46f}, {-0.12f, -0.12f}, {0.12f, 0.08f}, {0.5f, 0.5f}};
    static final float WALL_ROUGHNESS = 0.24f;
    static final float SIDE_LEAN = 0.3f;
    static final float SCALE_MIN = 0.5f;
    static final float SCALE_MAX = 1.8f;

    static final float[][] CHANNEL_PROFILE = {{0, 1}, {13, 1}, {19, 0.91f}, {24, 0.76f}, {29, 0.52f}, {34, 0.41f}, {40, 0.35f}, {45, 0.2f}, {53, 0.06f}, {62, 0}};
    static final float[][] ARM_PROFILE = {{0, 1}, {6, 1}, {10, 0.92f}, {14, 0.72f}, {19, 0.5f}, {25, 0.31f}, {32, 0.12f}, {40, 0}};
    static final float[][] ARM_TAPER = {{0, 1}, {120, 1.2f}, {250, 2.8f}};
    static final float[][] ARM_REACH = {{185, 1}, {262, 0}};
    static final float[][] ARM_SIDE = {{-0.1f, 0}, {0.08f, 1}};
    static final float[][] ARM_FLOOR_BASE = {{0, 38f}, {45, 46f}, {85, 55f}, {115, 61f}, {140, 67f}, {175, 86f}, {215, 112f}, {262, 146f}};
    static final float ARM_FLOOR_VARIATION = 0.16f;
    static final float BIOME_BOTTOM = 54f;
    static final float BIOME_LAND = 80f;

    static final float[][] FLOOR_BASE = {
            {-0.36f, 36f},
            {-0.29f, 42f},
            {-0.23f, 46f},
            {-0.18f, 42f},
            {-0.12f, 34f},
            {-0.04f, 28f},
            {0.06f, 26f},
            {0.2f, 27f},
            {0.32f, 32f},
            {0.42f, 44f},
            {0.5f, 56f},
            {0.58f, 66f},
            {0.66f, 74f},
    };
    static final float SKERRY_BASE = 74f;
    static final float[][] SKERRY_BY_NOISE = {{0.34f, 0}, {0.6f, 1}};
    static final float[][] SKERRY_BY_CONTINENTALNESS = {{-0.24f, 0}, {-0.2f, 1}, {-0.1f, 1}, {-0.04f, 0}};

    static final float SHOULDER_FULL = 72f;
    static final float SHOULDER_END = 300f;
    private static final float SHOULDER_STEP = 20f;
    static final float SHOULDER_VARIATION = -0.5f;
    static final float[][] SHOULDER_BY_CONTINENTALNESS = {{-0.18f, 0}, {-0.08f, 1}};
    static final float[][] SHOULDER_BY_RIVERS = {{-0.85f, 0}, {0.2f, 1}};
    static final float UPLIFT = 124f;
    static final float UPLIFT_FULL_BELOW = 90f;
    static final float UPLIFT_NONE_ABOVE = 225f;
    static final float HEIGHT_MEAN = 0.86f;
    static final float HEIGHT_VARIATION = 0.6f;
    static final float[][] HEIGHT_FOLDS = {{0, -0.12f}, {0.07f, -0.06f}, {0.18f, 0f}, {0.5f, 0.08f}};
    static final float HEIGHT_MIN = 0.4f;
    static final float HEIGHT_MAX = 1.35f;

    private Fjords() {
    }

    static Map<String, JsonElement> files() {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/fjord.json", FlatRelief.noiseParameters(FIRST_OCTAVE, AMPLITUDES));
        for (NaturalShape.Noise noise : NOISES) {
            files.put("noise/" + noise.name() + ".json", FlatRelief.noiseParameters(noise.firstOctave(), noise.amplitudes()));
        }
        files.put("density_function/overworld/fjord_where.json", where());
        files.put("density_function/overworld/fjord_noise.json", flatCache(rangeChoice(WHERE, 1.0e-4, 100.0, mainNoiseAt(0, 0), 1.0f)));
        files.put("density_function/overworld/fjord_distance.json", distance());
        files.put("density_function/overworld/fjord_roughness.json", flatCache(rangeChoice(TerrainLandforms.FJORD_DISTANCE, 0.0, REACH * REACH, noise(WALLS), 0.0f)));
        files.put("density_function/overworld/fjord_scale.json", scale());
        files.put("density_function/overworld/fjord_channel.json", channel());
        files.put("density_function/overworld/fjord_arm_noise.json", flatCache(rangeChoice(TerrainLandforms.FJORD_DISTANCE, 0.0, armEnd(), armNoiseAt(0, 0), 1.0f)));
        files.put("density_function/overworld/fjord_arms.json", arms());
        files.put("density_function/overworld/fjord.json", flatCache(cache2d(max(CHANNEL, ARMS))));
        files.put("density_function/overworld/fjord_floor.json", floor());
        files.put("density_function/overworld/fjord_arm_floor.json", armFloor());
        files.put("density_function/overworld/fjord_shoulder.json", shoulder());
        files.put("density_function/overworld/fjord_land.json", land());
        files.put("density_function/overworld/fjord_cut.json", cut());
        files.put("density_function/overworld/fjord_arm_peak.json", armPeak());
        files.put("density_function/overworld/fjord_wet.json", wet());
        return files;
    }

    static JsonObject where() {
        return flatCache(cache2d(mul(mask(TerrainShape.CONTINENTS, BY_CONTINENTALNESS), mul(mask(TerrainShape.EROSION, BY_EROSION),
                mask(TerrainLandforms.TEMPERATURE, BY_TEMPERATURE)))));
    }

    private static JsonObject shiftedNoise(String name, double scale, float bend, NaturalShape.Noise bendX, NaturalShape.Noise bendZ, float dx, float dz) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:shifted_noise");
        function.addProperty("noise", name);
        function.addProperty("xz_scale", scale);
        function.addProperty("y_scale", 0.0);
        function.add("shift_x", add(round(dx * scale), mul(round(bend * scale), noise(bendX))));
        function.addProperty("shift_y", 0.0);
        function.add("shift_z", add(round(dz * scale), mul(round(bend * scale), noise(bendZ))));
        return function;
    }

    private static JsonObject mainNoiseAt(float dx, float dz) {
        return shiftedNoise("terrains:fjord", XZ_SCALE, BEND_BLOCKS, BENDS_X, BENDS_Z, dx, dz);
    }

    private static JsonObject armNoiseAt(float dx, float dz) {
        return shiftedNoise("terrains:" + ARM_LINES.name(), ARM_LINES.scale(), ARM_BEND_BLOCKS, BENDS_Z, BENDS_X, dx, dz);
    }

    private static JsonObject distanceSquared(Object centre, JsonObject east, JsonObject south) {
        JsonObject slopeSquared = add(square(add(east, mul(-1.0f, centre))), square(add(south, mul(-1.0f, centre))));
        JsonArray reciprocal = new JsonArray();
        double steps = SLOPE_STEP * SLOPE_STEP;
        int count = (int) Math.ceil(Math.log(SLOPE_SQUARED_MAX / SLOPE_SQUARED_MIN) / Math.log(SLOPE_SQUARED_RATIO));
        for (int i = 0; i <= count; i++) {
            double x = SLOPE_SQUARED_MIN * Math.pow(SLOPE_SQUARED_RATIO, i);
            double derivative = i == 0 || i == count ? 0 : -steps / (x * x);
            reciprocal.add(pointExact(x, steps / x, derivative));
        }
        return mul(square(centre), over(slopeSquared, reciprocal));
    }

    static JsonObject distance() {
        return flatCache(cache2d(rangeChoice(WHERE, 1.0e-4, 100.0, distanceSquared(NOISE, mainNoiseAt(SLOPE_STEP, 0), mainNoiseAt(0, SLOPE_STEP)), FAR)));
    }

    private static JsonObject side() {
        return mask(NOISE, new float[][]{{-0.004f, -1}, {0.004f, 1}});
    }

    static JsonObject scale() {
        JsonObject narrowing = add(mask(noise(WIDTH), NARROWING), add(mul(WALL_ROUGHNESS, ROUGHNESS), mul(side(), mul(SIDE_LEAN, noise(SIDES)))));
        JsonObject squared = square(clamp(add(1.0f, narrowing), SCALE_MIN, SCALE_MAX));
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD_DISTANCE, 0.0, REACH * REACH, squared, 1.0f)));
    }

    static JsonObject channel() {
        double end = CHANNEL_PROFILE[CHANNEL_PROFILE.length - 1][0] / SCALE_MIN;
        JsonObject strength = clamp(over(mul(TerrainLandforms.FJORD_DISTANCE, SCALE), squaredProfile(CHANNEL_PROFILE)), 0, 1);
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD_DISTANCE, 0.0, end * end, mul(strength, WHERE), 0.0f)));
    }

    private static double armEnd() {
        double end = ARM_REACH[ARM_REACH.length - 1][0];
        return end * end;
    }

    static JsonObject arms() {
        JsonObject squared = mul(distanceSquared(ARM_NOISE, armNoiseAt(SLOPE_STEP, 0), armNoiseAt(0, SLOPE_STEP)), mul(SCALE, squareOfTaper()));
        JsonObject strength = clamp(over(squared, squaredProfile(ARM_PROFILE)), 0, 1);
        JsonObject reach = squaredMask(TerrainLandforms.FJORD_DISTANCE, ARM_REACH);
        JsonObject sides = mask(mul(side(), noise(SIDES)), ARM_SIDE);
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD_DISTANCE, 0.0, armEnd(), mul(mul(reach, sides), mul(strength, WHERE)), 0.0f)));
    }

    private static JsonObject squareOfTaper() {
        float[][] taper = new float[ARM_TAPER.length][];
        for (int i = 0; i < taper.length; i++) {
            taper[i] = new float[]{ARM_TAPER[i][0] * ARM_TAPER[i][0], ARM_TAPER[i][1] * ARM_TAPER[i][1]};
        }
        return over(TerrainLandforms.FJORD_DISTANCE, monotone(taper));
    }

    private static JsonObject squaredMask(String coordinate, float[][] points) {
        JsonArray array = new JsonArray();
        for (float[] point : points) {
            array.add(point(round(point[0] * point[0]), point[1], 0));
        }
        return over(coordinate, array);
    }

    static JsonObject floor() {
        JsonObject base = heights(TerrainShape.CONTINENTS, FLOOR_BASE, false);
        JsonObject skerry = mul(mask(TerrainShape.CONTINENTS, SKERRY_BY_CONTINENTALNESS), mask(noise(SKERRIES), SKERRY_BY_NOISE));
        JsonObject raised = add(base, mul(skerry, add(offsetFor(SKERRY_BASE), mul(-1.0f, base))));
        return flatCache(cache2d(add(TerrainLandforms.OFFSET_CONSTANT,
                rangeChoice(TerrainShape.CONTINENTS, SKERRY_BY_CONTINENTALNESS[0][0], SKERRY_BY_CONTINENTALNESS[3][0], raised, base))));
    }

    static JsonObject armFloor() {
        return flatCache(cache2d(add(TerrainLandforms.OFFSET_CONSTANT, add(heights(TerrainLandforms.FJORD_DISTANCE, ARM_FLOOR_BASE, true),
                mul(ARM_FLOOR_VARIATION, noise(WIDTH))))));
    }

    static JsonObject shoulder() {
        double end = SHOULDER_END * 1.6;
        JsonObject spread = mul(TerrainLandforms.FJORD_DISTANCE, square(clamp(add(1.0f, mul(SHOULDER_VARIATION, noise(HILLS))), 0.65f, 1.5f)));
        JsonObject strength = clamp(over(spread, fallingProfile(SHOULDER_FULL, SHOULDER_END, SHOULDER_STEP)), 0, 1);
        JsonObject where = mul(WHERE, mul(mask(TerrainShape.CONTINENTS, SHOULDER_BY_CONTINENTALNESS), mask(TerrainShape.RIDGES_FOLDED, SHOULDER_BY_RIVERS)));
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD_DISTANCE, 0.0, end * end, mul(strength, where), 0.0f)));
    }

    static JsonObject land() {
        JsonArray lift = new JsonArray();
        lift.add(point(TerrainLandforms.OFFSET_CONSTANT + offsetFor(UPLIFT_FULL_BELOW), UPLIFT / 128f, 0));
        lift.add(point(TerrainLandforms.OFFSET_CONSTANT + offsetFor(UPLIFT_NONE_ABOVE), 0, 0));
        JsonObject uplift = splineFunction(spline(TerrainLandforms.BASE_OFFSET, lift));
        JsonObject heights = clamp(add(HEIGHT_MEAN, add(mul(HEIGHT_VARIATION, noise(HILLS)), NaturalShape.absolute(NaturalShape.HILL_FOLDS, HEIGHT_FOLDS, 1))),
                HEIGHT_MIN, HEIGHT_MAX);
        JsonObject raised = add(TerrainLandforms.BASE_OFFSET, mul(TerrainLandforms.FJORD_SHOULDER, mul(uplift, heights)));
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD_SHOULDER, 1.0e-4, 100.0, raised, TerrainLandforms.BASE_OFFSET)));
    }

    static JsonObject cut() {
        JsonObject channel = mul(CHANNEL, max(0.0f, add(TerrainLandforms.FJORD_LAND, mul(-1.0f, TerrainLandforms.FJORD_FLOOR))));
        JsonObject arms = mul(ARMS, max(0.0f, add(TerrainLandforms.FJORD_LAND, mul(-1.0f, ARM_FLOOR))));
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD, 1.0e-4, 100.0, max(channel, arms), 0.0f)));
    }

    static JsonObject armPeak() {
        JsonObject reach = squaredMask(TerrainLandforms.FJORD_DISTANCE, ARM_REACH);
        JsonObject sides = mask(mul(side(), noise(SIDES)), ARM_SIDE);
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD_DISTANCE, 0.0, armEnd(), mul(mul(reach, sides), WHERE), 0.0f)));
    }

    static JsonObject wet() {
        double deepest = round(TerrainLandforms.OFFSET_CONSTANT + offsetFor(BIOME_BOTTOM));
        JsonObject channelBottom = add(TerrainLandforms.FJORD_LAND, mul(-1.0f, mul(WHERE, max(0.0f, add(TerrainLandforms.FJORD_LAND, mul(-1.0f, TerrainLandforms.FJORD_FLOOR))))));
        JsonObject armBottom = add(TerrainLandforms.FJORD_LAND, mul(-1.0f, mul(ARM_PEAK, max(0.0f, add(TerrainLandforms.FJORD_LAND, mul(-1.0f, ARM_FLOOR))))));
        JsonObject channel = rangeChoice(channelBottom, -100.0, deepest, CHANNEL, 0.0f);
        JsonObject arms = rangeChoice(armBottom, -100.0, deepest, ARMS, 0.0f);
        double lowest = round(TerrainLandforms.OFFSET_CONSTANT + offsetFor(BIOME_LAND));
        return flatCache(cache2d(rangeChoice(TerrainLandforms.FJORD, TerrainLandforms.FJORD_BIOME_FROM, 100.0,
                rangeChoice(TerrainLandforms.FJORD_LAND, lowest, 100.0, max(channel, arms), 0.0f), 0.0f)));
    }

    private static JsonObject heights(String coordinate, float[][] base, boolean squared) {
        float[][] points = new float[base.length][];
        for (int i = 0; i < base.length; i++) {
            points[i] = new float[]{squared ? base[i][0] * base[i][0] : base[i][0], round(offsetFor(base[i][1]))};
        }
        return over(coordinate, monotone(points));
    }

    private static JsonArray squaredProfile(float[][] profile) {
        float[][] points = new float[profile.length][];
        for (int i = 0; i < profile.length; i++) {
            points[i] = new float[]{profile[i][0] * profile[i][0], profile[i][1]};
        }
        return monotone(points);
    }

    private static JsonArray monotone(float[][] points) {
        float[] x = new float[points.length];
        float[] y = new float[points.length];
        for (int i = 0; i < x.length; i++) {
            x[i] = points[i][0];
            y[i] = points[i][1];
        }
        float[] slopes = monotoneDerivatives(x, y);
        JsonArray array = new JsonArray();
        for (int i = 0; i < x.length; i++) {
            array.add(pointExact(x[i], y[i], slopes[i]));
        }
        return array;
    }

    private static JsonArray fallingProfile(float full, float end, float step) {
        JsonArray points = new JsonArray();
        points.add(point(0, 1, 0));
        int count = Math.max(1, Math.round((end - full) / step));
        for (int i = 0; i <= count; i++) {
            double t = (double) i / count;
            double d = full + t * (end - full);
            double value = i == count ? 0 : 1 - t * t * (3 - 2 * t);
            double slope = i == count ? 0 : -6 * t * (1 - t) / (end - full);
            points.add(pointExact(d * d, value, slope / (2 * d)));
        }
        return points;
    }

    static JsonObject clamp(JsonObject argument, float min, float max) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:clamp");
        function.add("input", argument);
        function.addProperty("min", min);
        function.addProperty("max", max);
        return function;
    }

    private static JsonObject square(Object argument) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:square");
        function.add("argument", argument instanceof JsonElement element ? element : new JsonPrimitive((String) argument));
        return function;
    }

    private static JsonObject over(Object coordinate, JsonArray points) {
        JsonObject spline = new JsonObject();
        spline.add("coordinate", coordinate instanceof JsonElement element ? element : new JsonPrimitive((String) coordinate));
        spline.add("points", points);
        return splineFunction(spline);
    }

    private static JsonObject pointExact(double location, double value, double derivative) {
        JsonObject point = new JsonObject();
        point.addProperty("location", (float) location);
        point.addProperty("value", (float) value);
        point.addProperty("derivative", (float) derivative);
        return point;
    }
}

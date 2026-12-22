package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TerrainShape {
    private static final String NS = "terrains:overworld/";
    static final String CONTINENTS = NS + "continents";
    static final String EROSION = NS + "erosion";
    static final String EROSION_NOISE = NS + "erosion_noise";
    static final String RIDGES_FOLDED = NS + "ridges_folded";
    static final String DEPTH = NS + "depth";
    static final String FLATNESS = NS + "flatness";
    static final String NOISE_WEIGHT = NS + "noise_weight";
    static final String BASE_3D_NOISE = NS + "base_3d_noise";
    static final String SURFACE_SHIELD = NS + "caves/surface_shield";
    private static final float EPSILON = 1.0e-4f;

    public static final int EROSION_FIRST_OCTAVE = -9;
    public static final double[] EROSION_AMPLITUDES = {1.0, 1.0, 0.0, 0.0, 0.0};
    public static final double EROSION_XZ_SCALE = 0.1;

    public static final double MOUNTAIN_SHARE = 0.20;
    public static final double HILL_SHARE = 0.30;
    public static final float MOUNTAINS_BELOW = -0.375f;
    public static final float FLAT_FROM = 0.05f;
    static final double[] REMAP_QUANTILES = {0.001, 0.005, 0.02, 0.05, 0.1, 0.15, 0.2, 0.25, 0.3, 0.35, 0.4,
            0.45, 0.5, 0.6, 0.7, 0.8, 0.9, 0.95, 0.98, 0.995, 0.999};

    static final float COAST_UNTIL = -0.15f;
    static final float HILLS = -0.1f;
    public static final float FLAT = 0.1f;
    static final float VANILLA_PLAINS = 0.2f;

    static final double BEACH_BASE = 63.85;

    static final double WATER_EDGE_SURFACE = 62.0;
    static final float BANK_TOP_RIDGES = -0.15f;
    private static final int BANK_POINTS = 8;
    private static final int PLAIN_POINTS = 4;

    static final float[][] PLAIN_SURFACES = {
            {-0.1f, 67.35f, 67.6f},
            {0.25f, 67.45f, 67.7f},
            {1.0f, 67.5f, 67.75f},
    };

    static final float[][] SEA_FLOOR = {
            {-1.10f, 71.03f},
            {-1.06f, 54f},
            {-1.02f, 32f},
            {-0.98f, 15f},
            {-0.94f, 6f},
            {-0.89f, 1.5f},
            {-0.82f, 0.5f},
            {-0.73f, 1.5f},
            {-0.65f, 3.5f},
            {-0.58f, 8.5f},
            {-0.52f, 14.5f},
            {-0.46f, 22.5f},
            {-0.41f, 29.5f},
            {-0.36f, 37f},
            {-0.31f, 44.5f},
            {-0.27f, 50f},
            {-0.24f, 53.5f},
            {-0.21f, 56.5f},
            {-0.18f, 59f},
    };
    static final float ISLAND_OFFSET = 0.044f;
    static final float SEA_POINT_STEP = 0.02f;
    static final float SEA_CHANNEL_BASE = 43f;
    static final float COAST_RIVER_BASE = 44.3f;
    static final float SEA_CHANNEL_EDGE = -0.4f;

    static final float[][] SEA_NOISE = {
            {-0.42f, 1f},
            {-0.30f, 0.55f},
            {-0.19f, 0.35f},
            {-0.16f, 1f},
    };

    private static final double BASE_AT_ZERO_OFFSET = 63.52;
    private static final int CELL_HEIGHT = 8;

    static final float FACTOR_KEPT_UNTIL = 0.03f;
    public static final float FLAT_NOISE_WEIGHT = 0.07f;
    static final float HILL_FACTOR_MIN = 4.6f;
    static final float ROCKY_ROUGHNESS = 0.8f;

    static final float SHIELD_FULL_DEPTH = 10 / 128f;
    static final float SHIELD_ZERO_DEPTH = 22 / 128f;
    public static final float ENTRANCE_SHIELD = 0.05f;
    public static final float NOODLE_SHIELD = 0.025f;
    static final float VOLCANO_SHIELD = 7.5f;
    static final float ISLAND_SHIELD = 20f;

    private TerrainShape() {
    }

    public record Vanilla(JsonObject offset, JsonObject factor, JsonObject jaggedness, JsonObject slopedCheese, JsonObject entrances, JsonObject noodle) {
    }

    public static Map<String, JsonElement> files(Vanilla vanilla, ErosionRemap remap, FlatRelief.Quantiles relief) {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/erosion.json", erosionNoiseParameters());
        files.put("density_function/overworld/erosion_noise.json", erosionNoise());
        files.put("density_function/overworld/erosion.json", erosion(remap));
        files.put("density_function/overworld/land_offset.json", terrainCoordinates(offset(vanilla.offset())));
        files.put("density_function/overworld/base_factor.json", factor(vanilla.factor()));
        files.put("density_function/overworld/base_jaggedness.json", renamed(vanilla.jaggedness()));
        files.put("density_function/overworld/flatness.json", flatness());
        files.put("density_function/overworld/noise_weight.json", noiseWeight());
        files.put("density_function/overworld/sloped_cheese.json", slopedCheese(vanilla.slopedCheese()));
        files.put("density_function/overworld/caves/surface_shield.json", surfaceShield());
        files.put("density_function/overworld/caves/entrances.json", entrances(vanilla.entrances()));
        files.put("density_function/overworld/caves/noodle.json", noodle(vanilla.noodle()));
        files.putAll(NaturalShape.files());
        files.putAll(FlatRelief.files(relief));
        files.putAll(TerrainLandforms.files());
        return files;
    }

    public static JsonObject erosionNoiseParameters() {
        JsonArray amplitudes = new JsonArray();
        for (double amplitude : EROSION_AMPLITUDES) {
            amplitudes.add(amplitude);
        }
        JsonObject noise = new JsonObject();
        noise.addProperty("firstOctave", EROSION_FIRST_OCTAVE);
        noise.add("amplitudes", amplitudes);
        return noise;
    }

    public static JsonObject erosionNoise() {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:shifted_noise");
        function.addProperty("noise", "terrains:erosion");
        function.addProperty("xz_scale", EROSION_XZ_SCALE);
        function.addProperty("y_scale", 0.0);
        function.addProperty("shift_x", "minecraft:shift_x");
        function.addProperty("shift_y", 0.0);
        function.addProperty("shift_z", "minecraft:shift_z");
        return function;
    }

    static JsonObject erosion(ErosionRemap remap) {
        JsonArray points = new JsonArray();
        for (int i = 0; i < remap.locations().length; i++) {
            points.add(point(remap.locations()[i], remap.values()[i], remap.derivatives()[i]));
        }
        return flatCache(splineFunction(spline(EROSION_NOISE, points)));
    }

    public static ErosionRemap erosionRemap(double[] vanillaSorted, double[] noiseSorted) {
        double mountains = fractionBelow(vanillaSorted, MOUNTAINS_BELOW);
        double belowFlat = fractionBelow(vanillaSorted, FLAT_FROM);
        int n = REMAP_QUANTILES.length;
        float[] locations = new float[n];
        float[] values = new float[n];
        for (int i = 0; i < n; i++) {
            double q = REMAP_QUANTILES[i];
            double vanillaQ;
            if (q < MOUNTAIN_SHARE) {
                vanillaQ = q / MOUNTAIN_SHARE * mountains;
            } else if (q < MOUNTAIN_SHARE + HILL_SHARE) {
                vanillaQ = mountains + (q - MOUNTAIN_SHARE) / HILL_SHARE * (belowFlat - mountains);
            } else {
                vanillaQ = belowFlat + (q - MOUNTAIN_SHARE - HILL_SHARE) / (1 - MOUNTAIN_SHARE - HILL_SHARE) * (1 - belowFlat);
            }
            locations[i] = round(quantile(noiseSorted, q));
            values[i] = round(quantile(vanillaSorted, vanillaQ));
            if (Math.abs(q - MOUNTAIN_SHARE) < 1.0e-9) {
                values[i] = MOUNTAINS_BELOW;
            } else if (Math.abs(q - (MOUNTAIN_SHARE + HILL_SHARE)) < 1.0e-9) {
                values[i] = FLAT_FROM;
            }
        }
        for (int i = 1; i < n; i++) {
            if (!(locations[i] > locations[i - 1]) || values[i] < values[i - 1]) {
                throw new IllegalStateException("Erosion remap is not increasing at point " + i);
            }
        }
        return new ErosionRemap(locations, values, monotoneDerivatives(locations, values), mountains, belowFlat - mountains, 1 - belowFlat);
    }

    public static double[] remapQuantiles() {
        return REMAP_QUANTILES.clone();
    }

    public record ErosionRemap(float[] locations, float[] values, float[] derivatives,
                               double vanillaMountains, double vanillaHills, double vanillaFlat) {
        public float apply(double noise) {
            return hermite(locations, values, derivatives, (float) noise);
        }
    }

    static JsonObject offset(JsonObject vanilla) {
        JsonObject root = renamed(vanilla);
        JsonObject continents = splineOf(root);
        JsonArray points = new JsonArray();
        for (JsonObject point : seaFloor().points()) {
            points.add(point);
        }
        for (int row = 0; row < NaturalShape.COAST_SURFACES.length; row++) {
            JsonObject coast = valueAt(points(continents), COAST_UNTIL).getAsJsonObject().deepCopy();
            points.add(point(NaturalShape.COAST_SURFACES[row][0], coastOffset(coast, row), 0));
        }
        for (JsonElement element : continents.getAsJsonArray("points")) {
            JsonObject point = element.getAsJsonObject();
            float continentalness = point.get("location").getAsFloat();
            if (!point.get("value").isJsonObject() || continentalness <= COAST_UNTIL + EPSILON) {
                continue;
            }
            point.add("value", inlandOffset(point.getAsJsonObject("value"), continentalness));
            points.add(point);
        }
        continents.add("points", points);
        return root;
    }

    private static JsonObject terrainCoordinates(JsonObject function) {
        JsonElement named = replaceReference(function, CONTINENTS, new JsonPrimitive(NaturalShape.TERRAIN_CONTINENTS));
        named = replaceReference(named, EROSION, new JsonPrimitive(NaturalShape.TERRAIN_EROSION));
        return replaceReference(named, RIDGES_FOLDED, new JsonPrimitive(NaturalShape.TERRAIN_RIDGES)).getAsJsonObject();
    }

    record SeaFloor(List<JsonObject> points, float[] locations, float[] values, float[] derivatives) {
    }

    static SeaFloor seaFloor() {
        Profile planned = new Profile();
        float[] plannedX = new float[SEA_FLOOR.length];
        float[] plannedY = new float[SEA_FLOOR.length];
        for (int i = 0; i < SEA_FLOOR.length; i++) {
            plannedX[i] = SEA_FLOOR[i][0];
            plannedY[i] = SEA_FLOOR[i][1];
        }
        float[] plannedSlopes = monotoneDerivatives(plannedX, plannedY);
        for (int i = 0; i < SEA_FLOOR.length; i++) {
            planned.add(plannedX[i], plannedY[i], plannedSlopes[i]);
        }

        List<Float> xs = new ArrayList<>();
        float first = plannedX[0];
        float last = plannedX[plannedX.length - 1];
        for (int i = 0; first + i * SEA_POINT_STEP < last - SEA_POINT_STEP / 2; i++) {
            xs.add(round(first + i * SEA_POINT_STEP));
        }
        xs.add(last);
        for (int i = 0; i + 1 < plannedX.length; i++) {
            float from = Math.min(plannedY[i], plannedY[i + 1]);
            float to = Math.max(plannedY[i], plannedY[i + 1]);
            for (int corner = (int) Math.ceil(from / CELL_HEIGHT) * CELL_HEIGHT; corner < to; corner += CELL_HEIGHT) {
                if (corner <= from) {
                    continue;
                }
                float low = plannedX[i];
                float high = plannedX[i + 1];
                boolean rising = plannedY[i + 1] > plannedY[i];
                for (int k = 0; k < 40; k++) {
                    float middle = (low + high) / 2;
                    if ((planned.valueAt(middle) < corner) == rising) {
                        low = middle;
                    } else {
                        high = middle;
                    }
                }
                float x = round((low + high) / 2);
                xs.removeIf(other -> other != first && other != last && Math.abs(other - x) < SEA_POINT_STEP / 4);
                xs.add(x);
            }
        }
        xs.sort(Float::compare);

        int n = xs.size();
        float[] locations = new float[n];
        float[] values = new float[n];
        float[] bases = new float[n];
        for (int i = 0; i < n; i++) {
            locations[i] = xs.get(i);
            bases[i] = (float) baseFor(planned.valueAt(locations[i]));
            values[i] = i == 0 ? ISLAND_OFFSET : round(offsetFor(bases[i]));
        }
        float[] derivatives = monotoneDerivatives(locations, values);
        derivatives[0] = 0;
        float toCoast = (offsetFor(BEACH_BASE) - values[n - 1]) / (COAST_UNTIL - 0.01f - locations[n - 1]);
        float before = (values[n - 1] - values[n - 2]) / (locations[n - 1] - locations[n - 2]);
        derivatives[n - 1] = round(2 * before * toCoast / (before + toCoast));

        List<JsonObject> points = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            float channel = COAST_RIVER_BASE + (SEA_CHANNEL_BASE - COAST_RIVER_BASE) * channelShare(locations[i]);
            if (bases[i] > channel + 1) {
                points.add(point(locations[i], channelProfile(channel, bases[i]).json(RIDGES_FOLDED), derivatives[i]));
            } else {
                points.add(point(locations[i], values[i], derivatives[i]));
            }
        }
        return new SeaFloor(points, locations, values, derivatives);
    }

    public static String seaFloorReport() {
        SeaFloor floor = seaFloor();
        StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "  %d spline points%n", floor.points().size()));
        out.append("  contin.   offset   base y  surface  top block  water depth\n");
        for (int i = 0; i <= 47; i++) {
            float continentalness = round(-1.12f + i * 0.02f);
            float offset = hermite(floor.locations(), floor.values(), floor.derivatives(), continentalness);
            double base = BASE_AT_ZERO_OFFSET + 128 * offset;
            double surface = surfaceFor(base);
            int top = (int) Math.ceil(surface) - 1;
            out.append(String.format(java.util.Locale.ROOT, "  %6.2f  %8.4f  %7.2f  %7.2f  %9d  %11d%n", continentalness, offset, base, surface,
                    top, 62 - top));
        }
        return out.toString();
    }

    private static float channelShare(float continentalness) {
        float coast = COAST_UNTIL - 0.01f;
        float deepest = SEA_FLOOR[SEA_FLOOR.length - 1][0] - 0.12f;
        return Math.max(0, Math.min(1, (coast - continentalness) / (coast - deepest)));
    }

    private static Profile channelProfile(float channelBase, float shelfBase) {
        float bed = round(offsetFor(channelBase));
        float shelf = round(offsetFor(shelfBase));
        float mean = (shelf - bed) / (SEA_CHANNEL_EDGE + 1);
        Profile profile = new Profile();
        profile.add(-1, bed, round(Math.min(0.5f, 2 * mean)));
        profile.add(SEA_CHANNEL_EDGE, shelf, 0);
        return profile;
    }

    private static JsonObject coastOffset(JsonObject erosion, int row) {
        List<JsonObject> points = points(erosion);
        JsonArray kept = new JsonArray();
        for (JsonObject point : points) {
            if (location(point) <= HILLS + EPSILON) {
                kept.add(point);
            }
        }
        kept.add(point(FLAT, NaturalShape.coastTypes(row), 0));
        return spline(EROSION, kept);
    }

    private static JsonObject inlandOffset(JsonObject erosion, float continentalness) {
        List<JsonObject> points = points(erosion);
        Profile plains = Profile.of(valueAt(points, VANILLA_PLAINS).getAsJsonObject());
        Profile flat = flatProfile(plains, continentalness);
        float[] plain = plainSurfaces(continentalness);
        float edge = waterEdge(plains);
        Profile gentle = NaturalShape.bank(NaturalShape.GENTLE_BANK, flat, edge, plain);
        Profile steep = NaturalShape.bank(NaturalShape.STEEP_BANK, flat, edge, plain);
        Profile bluff = NaturalShape.bank(NaturalShape.BLUFF_BANK, flat, edge, plain);
        JsonArray kept = new JsonArray();
        for (JsonObject point : points) {
            if (location(point) < HILLS - EPSILON) {
                kept.add(point);
            }
        }
        kept.add(point(HILLS, NaturalShape.bankTypes(profile -> NaturalShape.gentleHills(profile, continentalness).json(RIDGES_FOLDED), gentle, flat, steep, bluff), 0));
        kept.add(point(FLAT, NaturalShape.bankTypes(profile -> profile.json(RIDGES_FOLDED), gentle, flat, steep, bluff), 0));
        return spline(EROSION, kept);
    }

    private static float waterEdge(Profile vanillaPlains) {
        return vanillaPlains.locationOf(offsetFor(baseFor(WATER_EDGE_SURFACE)), -1, BANK_TOP_RIDGES);
    }

    static Profile flatProfile(Profile vanillaPlains, float continentalness) {
        float[] plain = plainSurfaces(continentalness);
        float edge = waterEdge(vanillaPlains);
        double rise = plain[0] - WATER_EDGE_SURFACE;

        List<Double> bank = new ArrayList<>();
        for (int i = 0; i <= BANK_POINTS; i++) {
            bank.add(i / (double) BANK_POINTS);
        }
        double corner = (64 - WATER_EDGE_SURFACE) / rise;
        if (corner > 0 && corner < 1) {
            double tau = inverseBankEase(corner);
            bank.removeIf(other -> other > 0 && other < 1 && Math.abs(other - tau) < 0.03);
            bank.add(tau);
            bank.sort(Double::compare);
        }

        List<double[]> surfaces = new ArrayList<>();
        for (double tau : bank) {
            surfaces.add(new double[]{edge + tau * (BANK_TOP_RIDGES - edge), WATER_EDGE_SURFACE + rise * bankEase(tau)});
        }
        for (int i = 1; i <= PLAIN_POINTS; i++) {
            double tau = i / (double) PLAIN_POINTS;
            surfaces.add(new double[]{BANK_TOP_RIDGES + tau * (1 - BANK_TOP_RIDGES), plain[0] + (plain[1] - plain[0]) * (1 - (1 - tau) * (1 - tau))});
        }

        int n = surfaces.size() + 1;
        float[] locations = new float[n];
        float[] values = new float[n];
        locations[0] = -1;
        values[0] = vanillaPlains.values.get(0);
        for (int i = 1; i < n; i++) {
            locations[i] = round(surfaces.get(i - 1)[0]);
            values[i] = round(offsetFor(baseFor(surfaces.get(i - 1)[1])));
        }
        float[] derivatives = monotoneDerivatives(locations, values);
        float bedSlope = (values[1] - values[0]) / (locations[1] - locations[0]);
        derivatives[0] = round(Math.min(vanillaPlains.derivatives.get(0), 3 * bedSlope));

        Profile profile = new Profile();
        for (int i = 0; i < n; i++) {
            profile.add(locations[i], values[i], derivatives[i]);
        }
        return profile;
    }

    private static double bankEase(double tau) {
        return 1.2 * tau - 0.2 * tau * tau;
    }

    private static double inverseBankEase(double share) {
        return (1.2 - Math.sqrt(1.44 - 0.8 * share)) / 0.4;
    }

    public static String flatProfileReport(JsonObject vanillaOffset) {
        StringBuilder out = new StringBuilder();
        for (JsonElement element : splineOf(renamed(vanillaOffset)).getAsJsonArray("points")) {
            JsonObject point = element.getAsJsonObject();
            float continentalness = point.get("location").getAsFloat();
            if (!point.get("value").isJsonObject() || continentalness <= COAST_UNTIL + EPSILON) {
                continue;
            }
            Profile flat = flatProfile(Profile.of(valueAt(points(point.getAsJsonObject("value")), VANILLA_PLAINS).getAsJsonObject()), continentalness);
            out.append(String.format(java.util.Locale.ROOT, "  continentalness %.2f (%d points)%n", continentalness, flat.size()));
            out.append("    ridges   offset    base y  surface  top block\n");
            for (int i = 0; i <= 40; i++) {
                float ridges = -1 + i * 0.05f;
                float offset = flat.valueAt(ridges);
                double base = BASE_AT_ZERO_OFFSET + 128 * offset;
                double surface = surfaceFor(base);
                out.append(String.format(java.util.Locale.ROOT, "    %6.2f  %8.5f  %7.2f  %7.2f  %5d%n", ridges, offset, base, surface,
                        (int) Math.ceil(surface) - 1));
            }
        }
        return out.toString();
    }

    static float[] plainSurfaces(float continentalness) {
        if (continentalness <= PLAIN_SURFACES[0][0]) {
            return new float[]{PLAIN_SURFACES[0][1], PLAIN_SURFACES[0][2]};
        }
        for (int i = 1; i < PLAIN_SURFACES.length; i++) {
            if (continentalness <= PLAIN_SURFACES[i][0] + EPSILON) {
                float t = (continentalness - PLAIN_SURFACES[i - 1][0]) / (PLAIN_SURFACES[i][0] - PLAIN_SURFACES[i - 1][0]);
                t = Math.max(0, Math.min(1, t));
                return new float[]{lerp(t, PLAIN_SURFACES[i - 1][1], PLAIN_SURFACES[i][1]), lerp(t, PLAIN_SURFACES[i - 1][2], PLAIN_SURFACES[i][2])};
            }
        }
        float[] last = PLAIN_SURFACES[PLAIN_SURFACES.length - 1];
        return new float[]{last[1], last[2]};
    }

    static float offsetFor(double base) {
        return (float) ((base - BASE_AT_ZERO_OFFSET) / 128);
    }

    public static double surfaceFor(double base) {
        double bottom = Math.floor(base / CELL_HEIGHT) * CELL_HEIGHT;
        double u = base - bottom;
        return bottom + 4.0 * CELL_HEIGHT * u / (3 * u + CELL_HEIGHT);
    }

    public static double baseFor(double surface) {
        double bottom = Math.floor(surface / CELL_HEIGHT) * CELL_HEIGHT;
        double v = surface - bottom;
        return bottom + CELL_HEIGHT * v / (4.0 * CELL_HEIGHT - 3 * v);
    }

    public static double liftTowards(double base, double target, double strength) {
        double surface = surfaceFor(base);
        return (baseFor(surface + strength * (target - surface)) - base) / 128;
    }

    static JsonObject factor(JsonObject vanilla) {
        JsonObject root = renamed(vanilla);
        JsonObject continents = splineOf(root);
        for (JsonElement element : continents.getAsJsonArray("points")) {
            JsonObject point = element.getAsJsonObject();
            if (!point.get("value").isJsonObject()) {
                continue;
            }
            JsonObject erosion = point.getAsJsonObject("value");
            List<JsonObject> points = points(erosion);
            JsonElement last = points.get(points.size() - 1).get("value");
            if (!last.isJsonPrimitive()) {
                throw new IllegalStateException("Expected vanilla's factor to end in a plain number");
            }
            JsonArray kept = new JsonArray();
            for (JsonObject erosionPoint : points) {
                if (location(erosionPoint) <= FACTOR_KEPT_UNTIL + EPSILON) {
                    if (Math.abs(location(erosionPoint) - HILLS) < EPSILON) {
                        raise(erosionPoint.get("value"), HILL_FACTOR_MIN);
                    }
                    kept.add(erosionPoint);
                }
            }
            kept.add(point(FLAT, last.getAsFloat(), 0));
            point.add("value", spline(EROSION, kept));
        }
        return replaceReference(root, EROSION, new JsonPrimitive(NaturalShape.TERRAIN_EROSION)).getAsJsonObject();
    }

    private static void raise(JsonElement spline, float least) {
        for (JsonObject point : points(spline.getAsJsonObject())) {
            if (point.get("value").isJsonPrimitive() && point.get("value").getAsFloat() < least) {
                point.addProperty("value", least);
            }
        }
    }

    static JsonObject flatness() {
        JsonArray byErosion = new JsonArray();
        byErosion.add(point(HILLS, 0, 0));
        byErosion.add(point(FLAT, 1, 0));
        JsonArray byContinentalness = new JsonArray();
        byContinentalness.add(point(-0.19f, 0, 0));
        byContinentalness.add(point(-0.16f, spline(NaturalShape.TERRAIN_EROSION, byErosion), 0));
        JsonObject flat = splineFunction(spline(NaturalShape.TERRAIN_CONTINENTS, byContinentalness));
        return flatCache(cache2d(mul(flat, add(1.0f, mul(-ROCKY_ROUGHNESS, NaturalShape.rockyCoast())))));
    }

    static JsonObject noiseWeight() {
        JsonArray bySea = new JsonArray();
        for (float[] point : SEA_NOISE) {
            bySea.add(point(point[0], point[1], 0));
        }
        JsonObject land = add(1.0f, mul(-(1 - FLAT_NOISE_WEIGHT), FLATNESS));
        return flatCache(cache2d(mul(mul(land, splineFunction(spline(NaturalShape.TERRAIN_CONTINENTS, bySea))), TerrainLandforms.noiseWeight())));
    }

    static JsonObject slopedCheese(JsonObject vanilla) {
        return KarstShape.towers(replaceReference(renamed(vanilla), BASE_3D_NOISE, mul(BASE_3D_NOISE, NOISE_WEIGHT)).getAsJsonObject());
    }

    static JsonObject surfaceShield() {
        JsonArray byDepth = new JsonArray();
        byDepth.add(point(SHIELD_FULL_DEPTH, 1, 0));
        byDepth.add(point(SHIELD_ZERO_DEPTH, 0, 0));
        JsonObject shielded = max(max(max(FLATNESS, mul(VOLCANO_SHIELD, TerrainLandforms.VOLCANO)), mul(KarstShape.SHIELD, max(KarstShape.STRENGTH, max(ValleyShape.STRENGTH, PaintedShape.STRENGTH)))),
                mul(ISLAND_SHIELD, IslandShape.STRENGTH));
        return mul(shielded, splineFunction(spline(DEPTH, byDepth)));
    }

    static JsonObject entrances(JsonObject vanilla) {
        JsonObject root = renamed(vanilla);
        if (!"minecraft:cache_once".equals(root.get("type").getAsString())) {
            throw new IllegalStateException("Expected vanilla's cave entrances to be cached once");
        }
        root.add("argument", add(root.get("argument"), mul(ENTRANCE_SHIELD, SURFACE_SHIELD)));
        return root;
    }

    static JsonObject noodle(JsonObject vanilla) {
        return add(renamed(vanilla), mul(NOODLE_SHIELD, interpolated(SURFACE_SHIELD)));
    }

    static final class Profile {
        final List<Float> locations = new ArrayList<>();
        final List<Float> values = new ArrayList<>();
        final List<Float> derivatives = new ArrayList<>();

        void add(float location, float value, float derivative) {
            if (!locations.isEmpty() && location <= locations.get(locations.size() - 1)) {
                throw new IllegalStateException("Profile points must be in increasing order");
            }
            locations.add(location);
            values.add(value);
            derivatives.add(derivative);
        }

        static Profile of(JsonObject spline) {
            Profile profile = new Profile();
            for (JsonObject point : points(spline)) {
                if (!point.get("value").isJsonPrimitive()) {
                    throw new IllegalStateException("Expected plain numbers in vanilla's profile at ridges " + location(point));
                }
                profile.add(location(point), point.get("value").getAsFloat(), point.get("derivative").getAsFloat());
            }
            return profile;
        }

        int size() {
            return locations.size();
        }

        float locationOf(float value, float from, float to) {
            float low = from;
            float high = to;
            for (int i = 0; i < 40; i++) {
                float middle = (low + high) / 2;
                if (valueAt(middle) < value) {
                    low = middle;
                } else {
                    high = middle;
                }
            }
            return round((low + high) / 2);
        }

        float valueAt(float x) {
            return hermite(array(locations), array(values), array(derivatives), x);
        }

        float derivativeAt(float x) {
            float h = 1.0e-3f;
            return (valueAt(x + h) - valueAt(x - h)) / (2 * h);
        }

        JsonObject json(String coordinate) {
            JsonArray points = new JsonArray();
            for (int i = 0; i < size(); i++) {
                points.add(point(locations.get(i), round(values.get(i)), round(derivatives.get(i))));
            }
            return spline(coordinate, points);
        }

        private static float[] array(List<Float> list) {
            float[] array = new float[list.size()];
            for (int i = 0; i < array.length; i++) {
                array[i] = list.get(i);
            }
            return array;
        }
    }

    public static float hermite(float[] locations, float[] values, float[] derivatives, float x) {
        int last = locations.length - 1;
        if (x <= locations[0]) {
            return values[0] + derivatives[0] * (x - locations[0]);
        }
        if (x >= locations[last]) {
            return values[last] + derivatives[last] * (x - locations[last]);
        }
        int i = 0;
        while (locations[i + 1] <= x) {
            i++;
        }
        float x0 = locations[i];
        float x1 = locations[i + 1];
        float t = (x - x0) / (x1 - x0);
        float y0 = values[i];
        float y1 = values[i + 1];
        float a = derivatives[i] * (x1 - x0) - (y1 - y0);
        float b = -derivatives[i + 1] * (x1 - x0) + (y1 - y0);
        return lerp(t, y0, y1) + t * (1 - t) * lerp(t, a, b);
    }

    static float[] monotoneDerivatives(float[] x, float[] y) {
        int n = x.length;
        double[] slopes = new double[n - 1];
        for (int i = 0; i < n - 1; i++) {
            slopes[i] = (y[i + 1] - y[i]) / (double) (x[i + 1] - x[i]);
        }
        float[] derivatives = new float[n];
        for (int i = 1; i < n - 1; i++) {
            double before = slopes[i - 1];
            double after = slopes[i];
            derivatives[i] = before * after <= 0 ? 0 : round(2 * before * after / (before + after));
        }
        return derivatives;
    }

    static JsonObject renamed(JsonObject vanilla) {
        return rename(vanilla.deepCopy()).getAsJsonObject();
    }

    private static JsonElement rename(JsonElement element) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String text = element.getAsString();
            return text.startsWith("minecraft:overworld/") ? new JsonPrimitive("terrains:overworld/" + text.substring("minecraft:overworld/".length())) : element;
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            for (String key : List.copyOf(object.keySet())) {
                object.add(key, rename(object.get(key)));
            }
        } else if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                array.set(i, rename(array.get(i)));
            }
        }
        return element;
    }

    private static JsonElement replaceReference(JsonElement element, String reference, JsonElement replacement) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString() && element.getAsString().equals(reference)) {
            return replacement.deepCopy();
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            for (String key : List.copyOf(object.keySet())) {
                object.add(key, replaceReference(object.get(key), reference, replacement));
            }
        } else if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                array.set(i, replaceReference(array.get(i), reference, replacement));
            }
        }
        return element;
    }

    private static JsonObject splineOf(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("type") && "minecraft:spline".equals(object.get("type").getAsString())) {
                return object.getAsJsonObject("spline");
            }
            for (String key : object.keySet()) {
                JsonObject found = splineOf(object.get(key));
                if (found != null) {
                    return found;
                }
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                JsonObject found = splineOf(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static List<JsonObject> points(JsonObject spline) {
        List<JsonObject> points = new ArrayList<>();
        for (JsonElement element : spline.getAsJsonArray("points")) {
            points.add(element.getAsJsonObject());
        }
        return points;
    }

    private static float location(JsonObject point) {
        return point.get("location").getAsFloat();
    }

    private static JsonElement valueAt(List<JsonObject> points, float location) {
        for (JsonObject point : points) {
            if (Math.abs(location(point) - location) < EPSILON) {
                return point.get("value");
            }
        }
        throw new IllegalStateException("No point at " + location + " in vanilla's spline");
    }

    static JsonObject spline(String coordinate, JsonArray points) {
        JsonObject spline = new JsonObject();
        spline.addProperty("coordinate", coordinate);
        spline.add("points", points);
        return spline;
    }

    static JsonObject point(float location, Object value, float derivative) {
        JsonObject point = new JsonObject();
        point.addProperty("location", location);
        point.add("value", json(value));
        point.addProperty("derivative", derivative);
        return point;
    }

    static JsonObject splineFunction(JsonObject spline) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:spline");
        function.add("spline", spline);
        return function;
    }

    static JsonObject add(Object first, Object second) {
        return binary("minecraft:add", first, second);
    }

    static JsonObject mul(Object first, Object second) {
        return binary("minecraft:mul", first, second);
    }

    static JsonObject min(Object first, Object second) {
        return binary("minecraft:min", first, second);
    }

    static JsonObject max(Object first, Object second) {
        return binary("minecraft:max", first, second);
    }

    static JsonObject rangeChoice(Object input, double min, double max, Object inRange, Object outOfRange) {
        JsonObject function = new JsonObject();
        function.addProperty("type", "minecraft:range_choice");
        function.add("input", json(input));
        function.addProperty("min_inclusive", min);
        function.addProperty("max_exclusive", max);
        function.add("when_in_range", json(inRange));
        function.add("when_out_of_range", json(outOfRange));
        return function;
    }

    private static JsonObject binary(String type, Object first, Object second) {
        JsonObject function = new JsonObject();
        function.addProperty("type", type);
        function.add("argument1", json(first));
        function.add("argument2", json(second));
        return function;
    }

    static JsonObject flatCache(Object argument) {
        return unary("minecraft:flat_cache", argument);
    }

    static JsonObject cache2d(Object argument) {
        return unary("minecraft:cache_2d", argument);
    }

    static JsonObject interpolated(Object argument) {
        return unary("minecraft:interpolated", argument);
    }

    private static JsonObject unary(String type, Object argument) {
        JsonObject function = new JsonObject();
        function.addProperty("type", type);
        function.add("argument", json(argument));
        return function;
    }

    private static JsonElement json(Object value) {
        if (value instanceof JsonElement element) {
            return element;
        }
        if (value instanceof Float number) {
            return new JsonPrimitive(round(number));
        }
        if (value instanceof Number number) {
            return new JsonPrimitive(number);
        }
        if (value instanceof String text) {
            return new JsonPrimitive(text);
        }
        throw new IllegalArgumentException("Not a JSON value: " + value);
    }

    static float round(double value) {
        return (float) (Math.round(value * 1.0e6) / 1.0e6);
    }

    private static float lerp(float t, float from, float to) {
        return from + t * (to - from);
    }

    public static double fractionBelow(double[] sorted, double limit) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (sorted[middle] < limit) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low / (double) sorted.length;
    }

    public static double quantile(double[] sorted, double q) {
        double position = Math.max(0, Math.min(1, q)) * (sorted.length - 1);
        int index = (int) Math.floor(position);
        if (index >= sorted.length - 1) {
            return sorted[sorted.length - 1];
        }
        double t = position - index;
        return sorted[index] + t * (sorted[index + 1] - sorted[index]);
    }
}

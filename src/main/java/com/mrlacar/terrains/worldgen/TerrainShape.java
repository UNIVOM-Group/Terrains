package com.mrlacar.terrains.worldgen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Terrain shape of the Terrains Default overworld (phase 1).
 *
 * <p>The game reads the terrain from density-function JSON under {@code data/terrains/worldgen}. This class is
 * where that JSON comes from: {@code TerrainShapeGenerator} (Gradle task {@code runTerrainsGenerate}) reads
 * vanilla 1.20.1's functions, applies the changes below and writes the files. To change the terrain, change the
 * numbers here and run the task again; do not edit the generated files by hand.
 *
 * <p>What differs from vanilla. Everything else stays vanilla: oceans, coastlines, where rivers run, river beds,
 * the shape of mountains and plateaus, caves below the surface.
 * <ul>
 *   <li><b>Erosion</b> decides whether land is mountains, hills or flat. It uses a smoother noise
 *   ({@code terrains:erosion}: the two finest octaves removed) drawn 2.5 times larger, remapped so that land is
 *   20 % mountains, 20 % hills and plateaus and 60 % flat, while each band keeps vanilla's spread of values. The
 *   biome source reads the same erosion, so biomes follow the terrain.</li>
 *   <li><b>Flat land</b> (erosion above {@value #FLAT}) gets its own height profile in place of vanilla's swamp
 *   hollows, shattered patches and bumps: 3 to 6 blocks above sea level, rising about one block from the rivers
 *   to the middle ground between them, with river banks about 20 to 40 blocks wide. The profile is planned in
 *   ground heights and converted with {@link #baseFor}, which undoes the way the game's 8-block cells bend
 *   heights.</li>
 *   <li><b>Hills</b> keep vanilla's shapes, but their low ground starts at the plain's height instead of dipping
 *   to sea level, so hills rise out of the plain.</li>
 *   <li><b>Small bumps</b>: the 3D noise behind vanilla's bumps and overhangs is scaled down on flat land.</li>
 *   <li><b>Cave openings</b>: noise cave entrances and noodle caves are held back in the top blocks of flat
 *   land, so far fewer of them break through. Deeper down they are unchanged.</li>
 * </ul>
 *
 * <p>How vanilla's terrain functions work, in short: {@code offset} sets the height of the land, in units of
 * 128 blocks above y 63.5 (0.0 is sea level, 0.03 is about y 67); {@code factor} sets how strongly the 3D noise
 * deforms the land (smaller is rougher); both are splines over continentalness, erosion and ridges
 * ({@code ridges_folded}: -1 at rivers, rising towards 1 halfway between rivers).
 */
public final class TerrainShape {
    private static final String NS = "terrains:overworld/";
    static final String CONTINENTS = NS + "continents";
    static final String EROSION = NS + "erosion";
    static final String EROSION_NOISE = NS + "erosion_noise";
    static final String RIDGES_FOLDED = NS + "ridges_folded";
    static final String DEPTH = NS + "depth";
    static final String FLATNESS = NS + "flatness";
    static final String BASE_3D_NOISE = NS + "base_3d_noise";
    static final String SURFACE_SHIELD = NS + "caves/surface_shield";
    private static final float EPSILON = 1.0e-4f;

    // ----------------------------------------------------------------------------------------------------------
    // Erosion

    /** Noise of the erosion: vanilla's octaves 1/512 and 1/256, without its finer 1/64 and 1/32 octaves. */
    public static final int EROSION_FIRST_OCTAVE = -9;
    public static final double[] EROSION_AMPLITUDES = {1.0, 1.0, 0.0, 0.0, 0.0};
    /** Vanilla draws erosion at 0.25: 2.5 times larger features. */
    public static final double EROSION_XZ_SCALE = 0.1;

    /** Share of land in each erosion band; flat land is the rest. */
    public static final double MOUNTAIN_SHARE = 0.20;
    public static final double HILL_SHARE = 0.20;
    /** Vanilla's erosion bands: below this, mountains (vanilla bands E0 and E1). */
    public static final float MOUNTAINS_BELOW = -0.375f;
    /** From this erosion up, flat land (vanilla bands E4 to E6); in between, hills and plateaus (E2 and E3). */
    public static final float FLAT_FROM = 0.05f;
    /** Points of the erosion remap, as shares of the noise's values. */
    static final double[] REMAP_QUANTILES = {0.001, 0.005, 0.02, 0.05, 0.1, 0.15, 0.2, 0.25, 0.3, 0.35, 0.4,
            0.45, 0.5, 0.6, 0.7, 0.8, 0.9, 0.95, 0.98, 0.995, 0.999};

    // ----------------------------------------------------------------------------------------------------------
    // Height of the land (offset)

    /** Vanilla's offset spline has its coast points at continentalness -0.16 and -0.15; inland points follow. */
    static final float COAST_UNTIL = -0.15f;
    /** Erosion of vanilla's hill shapes, which are kept (with raised low ground). */
    static final float HILLS = -0.1f;
    /** Erosion from which land is fully flat; between {@link #HILLS} and this, hills fade into the plain. */
    public static final float FLAT = 0.1f;
    /** Vanilla's flattest land shape before its swamp hollows: source of the coast, the river beds and river widths. */
    static final float VANILLA_PLAINS = 0.2f;

    /**
     * Base height of flat beaches. Vanilla's (offset 0, base y 63.52) and this one both give top block y 63, but
     * this one lies just below the cell corner at y 64: the rise from the beach to the plain then starts right away
     * and stays even, instead of a shelf at y 63 followed by a short steep bluff.
     */
    static final double BEACH_BASE = 63.85;

    /**
     * Ground surface at a river's water edge. The top solid block is the surface rounded up, minus one: here y 61,
     * so the river's water (up to y 62) starts. Flat land reaches it where vanilla's flattest land does, so rivers
     * keep vanilla's width.
     */
    static final double WATER_EDGE_SURFACE = 62.0;
    /** Ridges value where the river bank reaches the plain: about 20 to 40 blocks from the water. */
    static final float BANK_TOP_RIDGES = -0.15f;
    /** Profile points on the bank (one more is added where the bank passes y 64, a cell corner). */
    private static final int BANK_POINTS = 8;
    /** Profile points on the plain. */
    private static final int PLAIN_POINTS = 4;

    /**
     * Ground surface of flat land, per continentalness point of vanilla's offset spline (near, mid and far inland):
     * {continentalness, surface at the bank top, surface halfway between rivers}. 66.4 means top block y 66. The
     * land rises a little towards the middle of continents.
     */
    static final float[][] PLAIN_SURFACES = {
            {-0.1f, 66.4f, 67.5f},
            {0.25f, 67.6f, 68.7f},
            {1.0f, 68.4f, 69.6f},
    };

    // ----------------------------------------------------------------------------------------------------------
    // From density to ground

    /** Offset 0 puts the base height at y 63.52: depth = 1.5 - (y + 64) / 128 + offset - 0.50375 is 0 there. */
    private static final double BASE_AT_ZERO_OFFSET = 63.52;
    /** Height of the noise cells; their corners lie at multiples of 8 (the world starts at y -64). */
    private static final int CELL_HEIGHT = 8;

    // ----------------------------------------------------------------------------------------------------------
    // Roughness (factor) and small bumps

    /** Vanilla's factor points up to this erosion are kept; flat land uses vanilla's plain value without patches. */
    static final float FACTOR_KEPT_UNTIL = 0.03f;
    /** Weight of the 3D noise on fully flat land (vanilla: 1). */
    public static final float FLAT_NOISE_WEIGHT = 0.15f;

    // ----------------------------------------------------------------------------------------------------------
    // Cave openings on flat land

    /** Depth (in units of 128 blocks below the terrain's base surface) down to which the shield is full. */
    static final float SHIELD_FULL_DEPTH = 10 / 128f;
    /** Depth from which the shield is gone and caves are vanilla. */
    static final float SHIELD_ZERO_DEPTH = 22 / 128f;
    /** Added to the cave-entrance function (carves where it is below 0) at full shield. */
    public static final float ENTRANCE_SHIELD = 0.05f;
    /** Added to the noodle-cave function (carves where it is below 0) at full shield. */
    public static final float NOODLE_SHIELD = 0.025f;

    private TerrainShape() {
    }

    /** Vanilla functions the generated ones are built from, as read from vanilla's data. */
    public record Vanilla(JsonObject offset, JsonObject factor, JsonObject slopedCheese, JsonObject entrances, JsonObject noodle) {
    }

    /**
     * Every generated file, by path under {@code data/terrains/worldgen/}.
     */
    public static Map<String, JsonElement> files(Vanilla vanilla, ErosionRemap remap) {
        Map<String, JsonElement> files = new LinkedHashMap<>();
        files.put("noise/erosion.json", erosionNoiseParameters());
        files.put("density_function/overworld/erosion_noise.json", erosionNoise());
        files.put("density_function/overworld/erosion.json", erosion(remap));
        files.put("density_function/overworld/offset.json", offset(vanilla.offset()));
        files.put("density_function/overworld/factor.json", factor(vanilla.factor()));
        files.put("density_function/overworld/flatness.json", flatness());
        files.put("density_function/overworld/sloped_cheese.json", slopedCheese(vanilla.slopedCheese()));
        files.put("density_function/overworld/caves/surface_shield.json", surfaceShield());
        files.put("density_function/overworld/caves/entrances.json", entrances(vanilla.entrances()));
        files.put("density_function/overworld/caves/noodle.json", noodle(vanilla.noodle()));
        return files;
    }

    // ----------------------------------------------------------------------------------------------------------
    // Erosion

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

    /** The erosion noise before the remap. */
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

    /**
     * The erosion remap: maps the new noise's values onto vanilla's erosion scale so that the shares of the three
     * bands are {@link #MOUNTAIN_SHARE}, {@link #HILL_SHARE} and the rest, and inside each band the values spread
     * like vanilla's.
     *
     * @param vanillaSorted sampled values of vanilla's erosion, sorted
     * @param noiseSorted   sampled values of the new erosion noise, sorted
     */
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

    /** Shares of the noise's values at the points of the erosion remap. */
    public static double[] remapQuantiles() {
        return REMAP_QUANTILES.clone();
    }

    /**
     * @param vanillaMountains share of vanilla's erosion values in the mountain band, for the report
     * @param vanillaHills     the same for hills and plateaus
     * @param vanillaFlat      the same for flat land
     */
    public record ErosionRemap(float[] locations, float[] values, float[] derivatives,
                               double vanillaMountains, double vanillaHills, double vanillaFlat) {
        public float apply(double noise) {
            return hermite(locations, values, derivatives, (float) noise);
        }
    }

    // ----------------------------------------------------------------------------------------------------------
    // Height of the land

    static JsonObject offset(JsonObject vanilla) {
        JsonObject root = renamed(vanilla);
        JsonObject continents = splineOf(root);
        for (JsonElement element : continents.getAsJsonArray("points")) {
            JsonObject point = element.getAsJsonObject();
            if (!point.get("value").isJsonObject()) {
                continue; // ocean depths: vanilla
            }
            float continentalness = point.get("location").getAsFloat();
            JsonObject erosion = point.getAsJsonObject("value");
            point.add("value", continentalness <= COAST_UNTIL + EPSILON ? coastOffset(erosion) : inlandOffset(erosion, continentalness));
        }
        return root;
    }

    /**
     * Coast: vanilla, except on flat land. There the coast no longer sinks into swampy hollows at high erosion, and
     * its beaches sit at {@link #BEACH_BASE}.
     */
    private static JsonObject coastOffset(JsonObject erosion) {
        List<JsonObject> points = points(erosion);
        JsonArray kept = new JsonArray();
        for (JsonObject point : points) {
            if (location(point) <= HILLS + EPSILON) {
                kept.add(point);
            }
        }
        JsonObject beach = valueAt(points, VANILLA_PLAINS).getAsJsonObject().deepCopy();
        for (JsonElement element : beach.getAsJsonArray("points")) {
            JsonObject point = element.getAsJsonObject();
            if (point.get("value").isJsonPrimitive() && point.get("value").getAsFloat() == 0) {
                point.addProperty("value", round(offsetFor(BEACH_BASE)));
            }
        }
        kept.add(point(FLAT, beach, 0));
        return spline(EROSION, kept);
    }

    /** Inland: vanilla mountains and plateaus, hills with raised low ground, then the flat profile. */
    private static JsonObject inlandOffset(JsonObject erosion, float continentalness) {
        List<JsonObject> points = points(erosion);
        Profile flat = flatProfile(Profile.of(valueAt(points, VANILLA_PLAINS).getAsJsonObject()), continentalness);
        JsonArray kept = new JsonArray();
        for (JsonObject point : points) {
            if (location(point) < HILLS - EPSILON) {
                kept.add(point);
            }
        }
        kept.add(point(HILLS, raisedHills(valueAt(points, HILLS).getAsJsonObject(), flat).json(RIDGES_FOLDED), 0));
        kept.add(point(FLAT, flat.json(RIDGES_FOLDED), 0));
        return spline(EROSION, kept);
    }

    /**
     * Height of flat land across the ridges value: vanilla's river bed and water edge, then a bank of nearly even
     * slope up to the plain, then the plain rising gently to the middle ground between rivers. The points are set by
     * ground surface and converted to base heights ({@link #baseFor}), so the slope comes out as planned.
     *
     * @param vanillaPlains vanilla's flattest land profile at this continentalness
     */
    static Profile flatProfile(Profile vanillaPlains, float continentalness) {
        float[] plain = plainSurfaces(continentalness);
        float edge = vanillaPlains.locationOf(offsetFor(baseFor(WATER_EDGE_SURFACE)), -1, BANK_TOP_RIDGES);
        double rise = plain[0] - WATER_EDGE_SURFACE;

        List<Double> bank = new ArrayList<>();
        for (int i = 0; i <= BANK_POINTS; i++) {
            bank.add(i / (double) BANK_POINTS);
        }
        // Below y 64 a cell corner raises the base height 4 times faster than the surface, above it 4 times
        // slower: that kink needs a point of its own.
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
        // vanilla's slope at the river's middle, limited so that the bed rises steadily to the water edge
        float bedSlope = (values[1] - values[0]) / (locations[1] - locations[0]);
        derivatives[0] = round(Math.min(vanillaPlains.derivatives.get(0), 3 * bedSlope));

        Profile profile = new Profile();
        for (int i = 0; i < n; i++) {
            profile.add(locations[i], values[i], derivatives[i]);
        }
        return profile;
    }

    /** Share of the bank's rise reached at {@code tau} (0 at the water, 1 at the bank top): a little steeper near the water. */
    private static double bankEase(double tau) {
        return 1.2 * tau - 0.2 * tau * tau;
    }

    private static double inverseBankEase(double share) {
        return (1.2 - Math.sqrt(1.44 - 0.8 * share)) / 0.4;
    }

    /**
     * The flat-land profile of each inland continentalness point, sampled across the ridges value, for the
     * generator's report: offset, base height, the ground surface it gives and the top solid block.
     */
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

    /** Vanilla's hill profile, but never below the plain: rivers and banks as on flat land, hills above. */
    static Profile raisedHills(JsonObject vanillaHills, Profile flat) {
        Profile profile = new Profile();
        for (int i = 0; i < flat.size(); i++) {
            if (flat.locations.get(i) <= BANK_TOP_RIDGES + EPSILON) {
                profile.add(flat.locations.get(i), flat.values.get(i), flat.derivatives.get(i));
            }
        }
        for (JsonObject point : points(vanillaHills)) {
            float ridges = location(point);
            if (ridges < -EPSILON) {
                continue;
            }
            if (!point.get("value").isJsonPrimitive()) {
                throw new IllegalStateException("Expected a plain number in vanilla's hill profile at ridges " + ridges);
            }
            float vanilla = point.get("value").getAsFloat();
            float plain = flat.valueAt(ridges);
            if (vanilla >= plain) {
                profile.add(ridges, vanilla, point.get("derivative").getAsFloat());
            } else {
                profile.add(ridges, plain, flat.derivativeAt(ridges));
            }
        }
        return profile;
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

    /** Offset that puts the base height (where the density without 3D noise crosses 0) at {@code base}. */
    static float offsetFor(double base) {
        return (float) ((base - BASE_AT_ZERO_OFFSET) / 128);
    }

    /**
     * Ground surface for a base height. The game computes the density at the corners of 8-block-tall cells and
     * interpolates linearly in between. Below the base height the density rises 4 times faster than it falls above
     * it ({@code quarter_negative} in {@code sloped_cheese}), so the surface ends up above the base height, by up to
     * 2.7 blocks, and slopes come out up to 4 times steeper just above a cell corner and 4 times gentler just below.
     */
    public static double surfaceFor(double base) {
        double bottom = Math.floor(base / CELL_HEIGHT) * CELL_HEIGHT;
        double u = base - bottom;
        return bottom + 4.0 * CELL_HEIGHT * u / (3 * u + CELL_HEIGHT);
    }

    /** Base height that puts the ground surface at {@code surface}: the inverse of {@link #surfaceFor}. */
    public static double baseFor(double surface) {
        double bottom = Math.floor(surface / CELL_HEIGHT) * CELL_HEIGHT;
        double v = surface - bottom;
        return bottom + CELL_HEIGHT * v / (4.0 * CELL_HEIGHT - 3 * v);
    }

    // ----------------------------------------------------------------------------------------------------------
    // Roughness and bumps

    /** Vanilla's factor for mountains and hills; on flat land vanilla's plain value without shattered patches. */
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
                    kept.add(erosionPoint);
                }
            }
            kept.add(point(FLAT, last.getAsFloat(), 0));
            point.add("value", spline(EROSION, kept));
        }
        return root;
    }

    /** 0 on mountains, hills and the sea, 1 on fully flat land; smooth in between. */
    static JsonObject flatness() {
        JsonArray byErosion = new JsonArray();
        byErosion.add(point(HILLS, 0, 0));
        byErosion.add(point(FLAT, 1, 0));
        JsonArray byContinentalness = new JsonArray();
        byContinentalness.add(point(-0.19f, 0, 0));
        byContinentalness.add(point(-0.16f, spline(EROSION, byErosion), 0));
        return flatCache(cache2d(splineFunction(spline(CONTINENTS, byContinentalness))));
    }

    /** Vanilla's terrain density, with the 3D noise scaled down on flat land. */
    static JsonObject slopedCheese(JsonObject vanilla) {
        JsonObject weight = add(1.0f, mul(-(1 - FLAT_NOISE_WEIGHT), FLATNESS));
        return replaceReference(renamed(vanilla), BASE_3D_NOISE, mul(BASE_3D_NOISE, weight)).getAsJsonObject();
    }

    // ----------------------------------------------------------------------------------------------------------
    // Cave openings

    /** 1 near the surface of flat land, fading to 0 between {@link #SHIELD_FULL_DEPTH} and {@link #SHIELD_ZERO_DEPTH}. */
    static JsonObject surfaceShield() {
        JsonArray byDepth = new JsonArray();
        byDepth.add(point(SHIELD_FULL_DEPTH, 1, 0));
        byDepth.add(point(SHIELD_ZERO_DEPTH, 0, 0));
        return mul(FLATNESS, splineFunction(spline(DEPTH, byDepth)));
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

    // ----------------------------------------------------------------------------------------------------------
    // Spline profiles

    /** A one-dimensional spline with plain-number points, evaluated exactly like Minecraft's CubicSpline. */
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

        /** A spline of plain-number points read from JSON. */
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

        /** Where this profile, increasing between {@code from} and {@code to}, reaches {@code value}. */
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

    /** Minecraft's CubicSpline evaluation for plain-number points. */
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

    /** Derivatives that keep a Hermite spline through increasing points increasing (harmonic mean of slopes). */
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

    // ----------------------------------------------------------------------------------------------------------
    // JSON helpers

    /** Copy of a vanilla function with its references to vanilla's overworld functions pointed at Terrains' copies. */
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

    /** The spline (coordinate and points) inside the first {@code minecraft:spline} function. */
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

    // ----------------------------------------------------------------------------------------------------------
    // Numbers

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

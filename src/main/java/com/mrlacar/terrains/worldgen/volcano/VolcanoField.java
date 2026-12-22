package com.mrlacar.terrains.worldgen.volcano;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.ColumnMemo;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.landform.LandformField;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

public final class VolcanoField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("volcano"));
    public static final int CELL = 1280;
    static final int MARGIN = 224;
    public static final int TRIES = 64;
    static final int MAX_CELLS = 4096;

    static final float RADIUS_MIN = 130f;
    static final float RADIUS_MAX = 175f;
    static final float HEIGHT_MIN = 85f;
    static final float HEIGHT_MAX = 128f;
    static final float HEIGHT_OF_RADIUS = 0.72f;
    static final float CRATER_RADIUS_MIN = 30f;
    static final float CRATER_RADIUS_MAX = 48f;
    static final float CRATER_DEPTH_MIN = 22f;
    static final float CRATER_DEPTH_MAX = 36f;
    static final float CRATER_RATIO_MIN = 1.3f;
    static final float CRATER_RATIO_MAX = 1.8f;
    static final float RIM_VARIATION = 0.1f;
    static final float BREACH_CHANCE = 0.35f;
    static final float INNER_CONE_CRATER_MIN = 40f;
    static final float INNER_CONE_CHANCE = 0.25f;
    static final float LAKE_SHARE_MIN = 0.35f;
    static final float LAKE_SHARE_MAX = 0.65f;
    static final int OUTLINE_SAMPLES = 72;

    static final double CENTRE_CONTINENTALNESS_MIN = -0.11;
    static final double FLANK_CONTINENTALNESS_MIN = -0.11;
    static final double FOOT_CONTINENTALNESS_MIN = -0.12;
    static final double RING_CONTINENTALNESS_MIN = -0.17;
    static final double EROSION_MIN = TerrainShape.MOUNTAINS_BELOW;
    static final double RING_EROSION_MIN = -0.45;
    static final double CENTRE_RIDGES_MIN = -0.6;
    static final double FLANK_RIDGES_MIN = -0.8;
    static final double FOOT_RIDGES_MIN = -0.85;
    static final double NO_RIDGES_MIN = -2;
    static final int INNER_FLANK_POINTS = 12;
    static final int OUTER_FLANK_POINTS = 32;
    static final int FOOT_POINTS = 32;
    static final int RING_POINTS = 24;
    static final double SURFACE_MIN = 66;
    static final double BASE_MAX = 110;
    static final double UNEVEN_MAX = 14.5;
    static final int RING_BEYOND = 32;

    static final int REACH = 660;
    private static final int NEIGHBOUR = REACH - MARGIN;
    static final double OPEN_RIVER_FROM = -0.7;
    static final double OPEN_RIVER_TO = 0.5;
    static final double OPEN_COAST_FROM = -0.19;
    static final double OPEN_COAST_TO = -0.08;
    static final double OPEN_FJORD = 0.25;
    static final double OPEN_LAKE = 0.3;

    private static final long MESA_SALT = 0x4D455341L;
    static final int MESA_TRIES = 120;
    static final float MESA_TURN = 2.39996f;
    static final double MESAS_APART = 70;
    static final double MESA_FAN_CLEAR = 0.9;
    static final float MESA_GAP_MIN = 40f;
    static final float MESA_GAP_NEAR = 90f;
    static final float MESA_GAP_FAR = 210f;
    static final double[][] MESA_RINGS = {{0, 1}, {0.28, 8}, {0.46, 12}, {0.6, 16}};
    static final double MESA_TOP_SPARE = 10;
    static final int MESA_SKIRT_POINTS = 20;
    static final double MESA_SKIRT = 30;
    static final double MESA_CONTINENTALNESS_MIN = -0.11;
    static final double MESA_EROSION_MIN = -0.55;
    static final double MESA_RIVERS_MIN = -0.62;
    static final double MESA_LAKE_MAX = 0.1;
    static final double MESA_RIVER_FROM = -0.86;
    static final double MESA_RIVER_TO = -0.64;
    static final double MESA_COAST_FROM = -0.19;
    static final double MESA_COAST_TO = -0.13;
    static final double[] MESA_FAN_STEPS = {10, 28, 46, 64, 80};
    static final double MESA_STANDS_OUT = 24;
    static final double MESA_UNEVEN_MAX = 34;
    static final double MESA_TOP_MAX = 232;
    static final double MESA_APART = 240;

    private static final Map<NormalNoise, VolcanoField> FIELDS = new WeakHashMap<>();

    private final WeakReference<NormalNoise> noise;
    private final DensityFunction continents;
    private final DensityFunction erosion;
    private final DensityFunction ridges;
    private final DensityFunction fjord;
    private final DensityFunction base;
    private final DensityFunction rivers;
    private final DensityFunction lake;
    private final Map<Long, Optional<Volcano>> cells = new ConcurrentHashMap<>();
    @Nullable
    private volatile PointFunctions pointFunctions;

    private VolcanoField(NormalNoise noise, DensityFunction continents, DensityFunction erosion, DensityFunction ridges,
                         DensityFunction fjord, DensityFunction base, DensityFunction rivers, DensityFunction lake) {
        this.noise = new WeakReference<>(noise);
        this.continents = continents;
        this.erosion = erosion;
        this.ridges = ridges;
        this.fjord = fjord;
        this.base = base;
        this.rivers = rivers;
        this.lake = lake;
    }

    static synchronized VolcanoField of(NormalNoise noise, DensityFunction continents, DensityFunction erosion, DensityFunction ridges,
                                        DensityFunction fjord, DensityFunction base, DensityFunction rivers, DensityFunction lake) {
        return FIELDS.computeIfAbsent(noise, key -> new VolcanoField(key, continents, erosion, ridges, fjord, base, rivers, lake));
    }

    @Nullable
    public static synchronized VolcanoField find(NormalNoise noise) {
        return FIELDS.get(noise);
    }

    @Nullable
    public NormalNoise noise() {
        return this.noise.get();
    }

    public double surface(double x, double z) {
        int blockX = Mth.floor(x);
        int blockZ = Mth.floor(z);
        PointFunctions functions = pointFunctions();
        return TerrainShape.surfaceFor(functions.baseY(functions.point(blockX, blockZ)) + 128 * value(VolcanoDensity.Output.LIFT, blockX, blockZ));
    }

    public double surfaceAt(Volcano volcano, double dx, double dz) {
        int x = volcano.x() + (int) Math.round(dx);
        int z = volcano.z() + (int) Math.round(dz);
        PointFunctions functions = pointFunctions();
        ColumnMemo.Column point = functions.point(x, z);
        NormalNoise noise = noise();
        return TerrainShape.surfaceFor(noise == null ? functions.baseY(point) : landY(functions, point, volcano, noise, x, z));
    }

    private static double landY(PointFunctions functions, ColumnMemo.Column point, Volcano volcano, NormalNoise noise, int x, int z) {
        return functions.baseY(point) + volcanoLift(functions, point, volcano, noise, x, z);
    }

    private static double volcanoLift(PointFunctions functions, ColumnMemo.Column point, Volcano volcano, NormalNoise noise, int x, int z) {
        double dx = x - volcano.x();
        double dz = z - volcano.z();
        double lift = volcano.lift(dx, dz, noise, x, z, () -> functions.open(point));
        if (lift > 0) {
            double levelling = volcano.levelling(dx, dz);
            if (levelling > 0) {
                lift += levelling * (volcano.baseY() - functions.baseY(point));
            }
        }
        return Math.max(0, lift);
    }

    @Nullable
    public Volcano volcanoInCell(int cellX, int cellZ) {
        Long key = LandformField.cell(cellX, cellZ);
        Optional<Volcano> known = this.cells.get(key);
        if (known == null) {
            if (this.cells.size() >= MAX_CELLS) {
                this.cells.clear();
            }
            known = this.cells.computeIfAbsent(key, k -> Optional.ofNullable(site(cellX, cellZ)));
        }
        return known.orElse(null);
    }

    private static int firstCell(int block) {
        return Math.floorDiv(block - NEIGHBOUR, CELL);
    }

    private static int lastCell(int block) {
        return Math.floorDiv(block + NEIGHBOUR, CELL);
    }

    List<Volcano> near(ChunkPos chunk) {
        List<Volcano> near = new ArrayList<>(2);
        for (int cellZ = firstCell(chunk.getMinBlockZ()); cellZ <= lastCell(chunk.getMaxBlockZ()); cellZ++) {
            for (int cellX = firstCell(chunk.getMinBlockX()); cellX <= lastCell(chunk.getMaxBlockX()); cellX++) {
                Volcano volcano = volcanoInCell(cellX, cellZ);
                if (volcano != null && volcano.reaches(Mth.clamp(volcano.x(), chunk.getMinBlockX(), chunk.getMaxBlockX()) - volcano.x(),
                        Mth.clamp(volcano.z(), chunk.getMinBlockZ(), chunk.getMaxBlockZ()) - volcano.z())) {
                    near.add(volcano);
                }
            }
        }
        return near;
    }

    public List<VolcanoMesa> mesasTouching(ChunkPos chunk) {
        List<VolcanoMesa> found = new ArrayList<>(2);
        for (int cellZ = firstCell(chunk.getMinBlockZ()); cellZ <= lastCell(chunk.getMaxBlockZ()); cellZ++) {
            for (int cellX = firstCell(chunk.getMinBlockX()); cellX <= lastCell(chunk.getMaxBlockX()); cellX++) {
                Volcano volcano = volcanoInCell(cellX, cellZ);
                if (volcano != null) {
                    for (VolcanoMesa mesa : volcano.mesas(this)) {
                        if (mesa.touches(chunk)) {
                            found.add(mesa);
                        }
                    }
                }
            }
        }
        return found;
    }

    public boolean reaches(int x, int z) {
        return value(VolcanoDensity.Output.REACH, x, z) > 0;
    }

    double value(VolcanoDensity.Output output, int x, int z) {
        NormalNoise noise = noise();
        if (noise == null) {
            return 0;
        }
        double most = 0;
        for (int cellZ = firstCell(z); cellZ <= lastCell(z); cellZ++) {
            for (int cellX = firstCell(x); cellX <= lastCell(x); cellX++) {
                Volcano volcano = volcanoInCell(cellX, cellZ);
                if (volcano == null) {
                    continue;
                }
                double dx = x - volcano.x();
                double dz = z - volcano.z();
                if (dx * dx + dz * dz < (double) REACH * REACH) {
                    most = Math.max(most, value(volcano, noise, output, x, z, dx, dz));
                }
            }
        }
        return most;
    }

    private double value(Volcano volcano, NormalNoise noise, VolcanoDensity.Output output, int x, int z, double dx, double dz) {
        return switch (output) {
            case LIFT -> {
                PointFunctions functions = pointFunctions();
                ColumnMemo.Column point = functions.point(x, z);
                double lift = volcanoLift(functions, point, volcano, noise, x, z);
                for (VolcanoMesa mesa : volcano.mesas(this)) {
                    if (mesa.reaches(x, z)) {
                        lift += mesa.raise(noise, x, z, functions.baseY(point) + lift, () -> functions.openForMesa(point));
                    }
                }
                yield lift / 128.0;
            }
            case STRENGTH -> {
                double strength = volcano.strength(dx, dz);
                for (VolcanoMesa mesa : volcano.mesas(this)) {
                    if (strength < 1) {
                        strength = Math.max(strength, mesa.strength(noise, x, z));
                    }
                }
                yield strength;
            }
            case BIOME -> {
                if (volcano.inBiome(dx, dz, noise, x, z)) {
                    yield 1;
                }
                for (VolcanoMesa mesa : volcano.mesas(this)) {
                    if (mesa.inBiome(noise, x, z)) {
                        yield 2;
                    }
                }
                yield 0;
            }
            case REACH -> {
                if (volcano.reaches(dx, dz)) {
                    yield 1;
                }
                for (VolcanoMesa mesa : volcano.mesas(this)) {
                    if (mesa.reaches(x, z)) {
                        yield 1;
                    }
                }
                yield 0;
            }
        };
    }

    List<VolcanoMesa> planMesas(Volcano volcano) {
        NormalNoise noise = noise();
        if (noise == null) {
            return List.of();
        }
        PointFunctions functions = pointFunctions();
        RandomSource random = new XoroshiroRandomSource(volcano.seed() ^ MESA_SALT, volcano.seed() * 0x9E3779B97F4A7C15L + MESA_SALT);
        int wanted = 2 + random.nextInt(2);
        float first = random.nextFloat() * Mth.TWO_PI;
        List<VolcanoMesa> mesas = new ArrayList<>(wanted);
        List<VolcanoMesa> plain = new ArrayList<>();
        for (int i = 0; i < MESA_TRIES && mesas.size() < wanted; i++) {
            float progress = (float) i / MESA_TRIES;
            float angle = first + i * MESA_TURN;
            float width = Mth.lerp(random.nextFloat(), VolcanoMesa.WIDTH_MIN, Mth.lerp(progress, VolcanoMesa.WIDTH_MAX, VolcanoMesa.WIDTH_MIN + 12));
            float gap = Mth.lerp(random.nextFloat(), MESA_GAP_MIN, Mth.lerp(progress, MESA_GAP_NEAR, MESA_GAP_FAR));
            long seed = random.nextLong();
            double distance = volcano.radiusAt(angle) + 0.55 * width + gap;
            double x = volcano.x() + Math.cos(angle) * distance;
            double z = volcano.z() + Math.sin(angle) * distance;
            boolean apart = true;
            for (VolcanoMesa other : mesas) {
                apart &= other.clearOf(x, z, width);
            }
            if (apart) {
                VolcanoMesa mesa = mesaAt(functions, noise, volcano, new VolcanoMesa.Plan(x, z, width, angle, seed), mesas);
                if (mesa != null && distance + mesa.reach() <= REACH) {
                    (mesa.fans().length > 0 ? mesas : plain).add(mesa);
                }
            }
        }
        for (VolcanoMesa mesa : plain) {
            boolean apart = mesas.size() < wanted;
            for (VolcanoMesa other : mesas) {
                apart &= other.clearOf(mesa.x(), mesa.z(), mesa.width());
            }
            if (apart) {
                mesas.add(mesa);
            }
        }
        List<VolcanoMesa> all = List.copyOf(mesas);
        all.forEach(mesa -> mesa.among(all));
        return all;
    }

    @Nullable
    private VolcanoMesa mesaAt(PointFunctions functions, NormalNoise noise, Volcano volcano, VolcanoMesa.Plan plan, List<VolcanoMesa> mesas) {
        double x = plan.x();
        double z = plan.z();
        double width = plan.width();
        double lowest = Double.MAX_VALUE;
        double highest = -Double.MAX_VALUE;
        double sum = 0;
        int count = 0;
        for (double[] ring : MESA_RINGS) {
            for (int i = 0; i < ring[1]; i++) {
                double angle = (i + 0.5) * Mth.TWO_PI / ring[1];
                double px = x + Math.cos(angle) * ring[0] * width;
                double pz = z + Math.sin(angle) * ring[0] * width;
                if (plan.edge(px, pz) > MESA_TOP_SPARE) {
                    continue;
                }
                double land = mesaLand(functions, noise, volcano, px, pz);
                if (Double.isNaN(land)) {
                    return null;
                }
                lowest = Math.min(lowest, land);
                highest = Math.max(highest, land);
                sum += land;
                count++;
            }
        }
        if (highest - lowest > MESA_UNEVEN_MAX) {
            return null;
        }
        double skirt = 0.6 * width + MESA_SKIRT;
        for (int i = 0; i < MESA_SKIRT_POINTS; i++) {
            double angle = i * Mth.TWO_PI / MESA_SKIRT_POINTS;
            int px = Mth.floor(x + Math.cos(angle) * skirt);
            int pz = Mth.floor(z + Math.sin(angle) * skirt);
            highest = Math.max(highest, landY(functions, functions.point(px, pz), volcano, noise, px, pz));
        }
        float[] fans = plan.fans(angle -> {
            for (int side = -1; side <= 1; side++) {
                double cos = Math.cos(angle + side * VolcanoMesa.FAN_HALF);
                double sin = Math.sin(angle + side * VolcanoMesa.FAN_HALF);
                for (double step : MESA_FAN_STEPS) {
                    double px = x + cos * (VolcanoMesa.MAIN_LOBE * width + step);
                    double pz = z + sin * (VolcanoMesa.MAIN_LOBE * width + step);
                    for (VolcanoMesa other : mesas) {
                        if (Math.hypot(px - other.x(), pz - other.z()) < 0.6 * other.width() + MESA_SKIRT) {
                            return false;
                        }
                    }
                    if (Double.isNaN(mesaLand(functions, noise, volcano, px, pz))) {
                        return false;
                    }
                }
            }
            return true;
        });
        VolcanoMesa mesa = plan.build(sum / count, highest, fans);
        if (highest > mesa.top() - MESA_STANDS_OUT || mesa.top() > MESA_TOP_MAX) {
            return null;
        }
        double limit = Math.hypot(x - volcano.x(), z - volcano.z()) + MESA_APART;
        int cellX = Math.floorDiv(Mth.floor(x), CELL);
        int cellZ = Math.floorDiv(Mth.floor(z), CELL);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                Volcano other = volcanoInCell(cellX + dx, cellZ + dz);
                if (other != null && (other.x() != volcano.x() || other.z() != volcano.z()) && Math.hypot(x - other.x(), z - other.z()) < limit) {
                    return null;
                }
            }
        }
        return mesa;
    }

    private static double mesaLand(PointFunctions functions, NormalNoise noise, Volcano volcano, double x, double z) {
        int blockX = Mth.floor(x);
        int blockZ = Mth.floor(z);
        ColumnMemo.Column point = functions.point(blockX, blockZ);
        if (functions.rivers.compute(point) < MESA_RIVERS_MIN || functions.lake.compute(point) > MESA_LAKE_MAX
                || functions.unsuitable(point, MESA_CONTINENTALNESS_MIN, MESA_EROSION_MIN, NO_RIDGES_MIN) != null) {
            return Double.NaN;
        }
        return landY(functions, point, volcano, noise, blockX, blockZ);
    }

    @Nullable
    private Volcano site(int cellX, int cellZ) {
        List<Candidate> tried = survey(cellX, cellZ);
        if (tried == null || tried.isEmpty()) {
            return null;
        }
        Candidate last = tried.get(tried.size() - 1);
        return last.rejection() == null ? last.volcano() : null;
    }

    public record Candidate(Volcano volcano, @Nullable String rejection) {
    }

    @Nullable
    public List<Candidate> survey(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        PointFunctions functions = pointFunctions();
        RandomSource random = randomFor(noise, cellX, cellZ);
        List<Candidate> tried = new ArrayList<>();
        for (int i = 0; i < TRIES; i++) {
            Candidate candidate = candidate(functions, noise, random, cellX, cellZ);
            tried.add(candidate);
            if (candidate.rejection() == null) {
                break;
            }
        }
        return tried;
    }

    private static Candidate candidate(PointFunctions functions, NormalNoise noise, RandomSource random, int cellX, int cellZ) {
        int x = cellX * CELL + MARGIN + random.nextInt(CELL - 2 * MARGIN);
        int z = cellZ * CELL + MARGIN + random.nextInt(CELL - 2 * MARGIN);
        float radius = Mth.lerp(random.nextFloat(), RADIUS_MIN, RADIUS_MAX);
        float height = Math.min(Mth.lerp(random.nextFloat(), HEIGHT_MIN, HEIGHT_MAX), HEIGHT_OF_RADIUS * radius);
        float craterRadius = Mth.lerp(random.nextFloat(), CRATER_RADIUS_MIN, CRATER_RADIUS_MAX);
        float craterDepth = Mth.lerp(random.nextFloat(), CRATER_DEPTH_MIN, CRATER_DEPTH_MAX);
        int gullies = 9 + random.nextInt(6);
        float phase = random.nextFloat() * Mth.TWO_PI;
        float gullyStart = Mth.lerp(random.nextFloat(), 0.05f, 0.2f);
        float hummocks = Mth.lerp(random.nextFloat(), 4f, 8f);
        float[] shape = {0.08f * random.nextFloat(), random.nextFloat() * Mth.TWO_PI, 0.06f * random.nextFloat(), random.nextFloat() * Mth.TWO_PI};
        float[] crater = craterOutline(random);
        float[] rim = rimHeights(random);
        float[] streams = new float[1 + random.nextInt(2)];
        for (int i = 0; i < streams.length; i++) {
            streams[i] = random.nextFloat() * Mth.TWO_PI;
        }
        List<Volcano.Lobe> lobes = new ArrayList<>();
        int lobeCount = 3 + random.nextInt(4);
        for (int i = 0; i < lobeCount; i++) {
            lobes.add(new Volcano.Lobe(random.nextFloat() * Mth.TWO_PI, Mth.lerp(random.nextFloat(), 0.04f, 0.15f), Mth.lerp(random.nextFloat(), 0.5f, 0.95f),
                    Mth.lerp(random.nextFloat(), 5f, 12f), Mth.lerp(random.nextFloat(), 2f, 5f), Mth.lerp(random.nextFloat(), 0.08f, 0.22f),
                    random.nextFloat() * Mth.TWO_PI));
        }
        List<Volcano.Cone> cones = new ArrayList<>();
        int coneCount = 2 + random.nextInt(4);
        for (int i = 0; i < coneCount; i++) {
            float angle = random.nextFloat() * Mth.TWO_PI;
            float t = Mth.lerp(random.nextFloat(), 0.35f, 0.8f);
            float coneRadius = Mth.lerp(random.nextFloat(), 10f, 20f);
            float coneHeight = Mth.lerp(random.nextFloat(), 6f, 15f);
            float r = craterRadius + t * (radius - craterRadius);
            cones.add(new Volcano.Cone(Mth.cos(angle) * r, Mth.sin(angle) * r, coneRadius, coneHeight, Math.max(4f, 0.3f * coneRadius), 0.4f * coneHeight));
        }
        List<Volcano.Bench> benches = new ArrayList<>();
        float benchAt = Mth.lerp(random.nextFloat(), 0.3f, 0.5f);
        benches.add(new Volcano.Bench(benchAt, Mth.lerp(random.nextFloat(), 0.05f, 0.09f)));
        if (random.nextBoolean()) {
            benches.add(new Volcano.Bench(benchAt + Mth.lerp(random.nextFloat(), 0.15f, 0.25f), Mth.lerp(random.nextFloat(), 0.05f, 0.08f)));
        }
        Volcano.Breach breach = null;
        if (random.nextFloat() < BREACH_CHANCE) {
            float angle = random.nextFloat() * Mth.TWO_PI;
            float end = Mth.lerp(random.nextFloat(), 0.45f, 0.8f);
            breach = new Volcano.Breach(angle, end);
            lobes.add(new Volcano.Lobe(angle, Math.max(0.05f, end - 0.12f), Math.min(0.97f, end + 0.12f), Mth.lerp(random.nextFloat(), 7f, 11f),
                    Mth.lerp(random.nextFloat(), 2.5f, 4.5f), 0.04f, random.nextFloat() * Mth.TWO_PI));
        }
        Volcano.Cone innerCone = null;
        if (craterRadius >= INNER_CONE_CRATER_MIN && random.nextFloat() < INNER_CONE_CHANCE) {
            float angle = random.nextFloat() * Mth.TWO_PI;
            float off = random.nextFloat() * 0.3f * craterRadius;
            innerCone = new Volcano.Cone(Mth.cos(angle) * off, Mth.sin(angle) * off, Mth.lerp(random.nextFloat(), 8f, 13f),
                    Mth.lerp(random.nextFloat(), 0.35f, 0.55f) * craterDepth, Mth.lerp(random.nextFloat(), 2.5f, 4f), Mth.lerp(random.nextFloat(), 3f, 5f));
        }
        float lakeShare = Mth.lerp(random.nextFloat(), LAKE_SHARE_MIN, LAKE_SHARE_MAX);
        long seed = random.nextLong();
        Volcano.Plumbing plumbing = VolcanoPlumbing.draw(random);
        double outer = radius * (1 + shape[0] + shape[2]);
        ColumnMemo.Column centre = functions.point(x, z);
        String rejection = functions.unsuitable(centre, CENTRE_CONTINENTALNESS_MIN, EROSION_MIN, CENTRE_RIDGES_MIN);
        double baseY = 0;
        if (rejection != null) {
            rejection = "centre " + rejection;
        } else {
            baseY = functions.baseY(centre);
            rejection = TerrainShape.surfaceFor(baseY) < SURFACE_MIN ? "low" : baseY > BASE_MAX ? "high" : surroundings(functions, x, z, outer, baseY);
        }
        return new Candidate(new Volcano(x, z, radius, height, craterRadius, craterDepth, shape, crater, rim, gullies, phase, gullyStart, hummocks, lobes,
                cones, benches, breach, innerCone, (float) baseY, streams, seed, lakeShare, plumbing, rejection == null ? noise : null), rejection);
    }

    private static float[] craterOutline(RandomSource random) {
        float[] terms = {Mth.lerp(random.nextFloat(), 0f, 0.1f), random.nextFloat() * Mth.TWO_PI, Mth.lerp(random.nextFloat(), 0.05f, 0.2f),
                random.nextFloat() * Mth.TWO_PI, Mth.lerp(random.nextFloat(), 0.03f, 0.12f), random.nextFloat() * Mth.TWO_PI};
        double most = -Double.MAX_VALUE;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < OUTLINE_SAMPLES; i++) {
            double sum = Volcano.harmonics(terms, i * Mth.TWO_PI / OUTLINE_SAMPLES);
            most = Math.max(most, sum);
            least = Math.min(least, sum);
        }
        double ratio = Mth.lerp(random.nextFloat(), CRATER_RATIO_MIN, CRATER_RATIO_MAX);
        double scale = (ratio - 1) / (most - ratio * least);
        for (int k = 0; k < terms.length; k += 2) {
            terms[k] *= (float) scale;
        }
        return terms;
    }

    private static float[] rimHeights(RandomSource random) {
        float[] terms = {random.nextFloat(), random.nextFloat() * Mth.TWO_PI, random.nextFloat(), random.nextFloat() * Mth.TWO_PI, random.nextFloat(),
                random.nextFloat() * Mth.TWO_PI};
        double most = 0;
        for (int i = 0; i < OUTLINE_SAMPLES; i++) {
            most = Math.max(most, Math.abs(Volcano.harmonics(terms, i * Mth.TWO_PI / OUTLINE_SAMPLES)));
        }
        double scale = RIM_VARIATION * Mth.lerp(random.nextFloat(), 0.6f, 1f) / Math.max(1e-6, most);
        for (int k = 0; k < terms.length; k += 2) {
            terms[k] *= (float) scale;
        }
        return terms;
    }

    @Nullable
    private static String surroundings(PointFunctions functions, int x, int z, double outer, double baseY) {
        String flank = ring(functions, x, z, 0.5 * outer, INNER_FLANK_POINTS, FLANK_CONTINENTALNESS_MIN, RING_EROSION_MIN, FLANK_RIDGES_MIN, Double.NaN);
        if (flank == null) {
            flank = ring(functions, x, z, 0.8 * outer, OUTER_FLANK_POINTS, FLANK_CONTINENTALNESS_MIN, RING_EROSION_MIN, FLANK_RIDGES_MIN, baseY);
        }
        if (flank != null) {
            return "flank " + flank;
        }
        String foot = ring(functions, x, z, outer, FOOT_POINTS, FOOT_CONTINENTALNESS_MIN, RING_EROSION_MIN, FOOT_RIDGES_MIN, baseY);
        if (foot != null) {
            return "foot " + foot;
        }
        String around = ring(functions, x, z, outer + RING_BEYOND, RING_POINTS, RING_CONTINENTALNESS_MIN, RING_EROSION_MIN, NO_RIDGES_MIN, Double.NaN);
        return around == null ? null : "ring " + around;
    }

    @Nullable
    private static String ring(PointFunctions functions, int x, int z, double radius, int points, double continentalnessMin, double erosionMin,
                               double ridgesMin, double baseY) {
        for (int i = 0; i < points; i++) {
            double angle = i * Mth.TWO_PI / points;
            ColumnMemo.Column point = functions.point(x + (int) Math.round(Math.cos(angle) * radius), z + (int) Math.round(Math.sin(angle) * radius));
            String why = functions.unsuitable(point, continentalnessMin, erosionMin, ridgesMin);
            if (why == null && !Double.isNaN(baseY) && Math.abs(functions.baseY(point) - baseY) > UNEVEN_MAX) {
                why = "uneven";
            }
            if (why != null) {
                return why;
            }
        }
        return null;
    }

    private PointFunctions pointFunctions() {
        PointFunctions functions = this.pointFunctions;
        if (functions == null) {
            synchronized (this) {
                functions = this.pointFunctions;
                if (functions == null) {
                    ColumnMemo wiring = new ColumnMemo();
                    functions = new PointFunctions(this.continents.mapAll(wiring), this.erosion.mapAll(wiring), this.ridges.mapAll(wiring),
                            this.fjord.mapAll(wiring), this.base.mapAll(wiring), this.rivers.mapAll(wiring), this.lake.mapAll(wiring), wiring.slots());
                    this.pointFunctions = functions;
                }
            }
        }
        return functions;
    }

    private static RandomSource randomFor(NormalNoise noise, int cellX, int cellZ) {
        double value = noise.getValue(cellX * 4099.0 + 0.37, -777.0, cellZ * 4111.0 + 0.61);
        long bits = Double.doubleToLongBits(value) * 0x9E3779B97F4A7C15L;
        bits ^= cellX * 0x632BE59BD9B4E019L;
        bits ^= (long) cellZ * 0x85157AF5L + 0x5DEECE66DL;
        return new XoroshiroRandomSource(bits, bits ^ 0xD1B54A32D192ED03L);
    }

    private record PointFunctions(DensityFunction continents, DensityFunction erosion, DensityFunction ridges, DensityFunction fjord,
                                  DensityFunction base, DensityFunction rivers, DensityFunction lake, int slots) {
        ColumnMemo.Column point(int x, int z) {
            return new ColumnMemo.Column(x, z, this.slots);
        }

        @Nullable
        String unsuitable(ColumnMemo.Column point, double continentalnessMin, double erosionMin, double ridgesMin) {
            if (this.continents.compute(point) < continentalnessMin) {
                return "sea";
            }
            if (this.erosion.compute(point) < erosionMin) {
                return "mountains";
            }
            if (this.ridges.compute(point) < ridgesMin) {
                return "river";
            }
            return this.fjord.compute(point) > 0.0 ? "fjord" : null;
        }

        double baseY(ColumnMemo.Column point) {
            return 128 * (1 + this.base.compute(point));
        }

        double open(ColumnMemo.Column point) {
            double river = Volcano.smoothstep((this.rivers.compute(point) - OPEN_RIVER_FROM) / (OPEN_RIVER_TO - OPEN_RIVER_FROM));
            if (river <= 0) {
                return 0;
            }
            double coast = Volcano.smoothstep((this.continents.compute(point) - OPEN_COAST_FROM) / (OPEN_COAST_TO - OPEN_COAST_FROM));
            if (coast <= 0) {
                return 0;
            }
            return river * coast * (1 - Volcano.smoothstep(this.fjord.compute(point) / OPEN_FJORD)) * (1 - Volcano.smoothstep(this.lake.compute(point) / OPEN_LAKE));
        }

        double openForMesa(ColumnMemo.Column point) {
            double river = Volcano.smoothstep((this.rivers.compute(point) - MESA_RIVER_FROM) / (MESA_RIVER_TO - MESA_RIVER_FROM));
            if (river <= 0) {
                return 0;
            }
            double coast = Volcano.smoothstep((this.continents.compute(point) - MESA_COAST_FROM) / (MESA_COAST_TO - MESA_COAST_FROM));
            if (coast <= 0) {
                return 0;
            }
            return river * coast * (1 - Volcano.smoothstep(this.fjord.compute(point) / OPEN_FJORD))
                    * (1 - Volcano.smoothstep((this.lake.compute(point) - MESA_LAKE_MAX) / OPEN_LAKE));
        }
    }
}

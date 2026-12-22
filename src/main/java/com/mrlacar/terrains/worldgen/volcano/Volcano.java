package com.mrlacar.terrains.worldgen.volcano;

import com.mrlacar.terrains.worldgen.TerrainShape;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleSupplier;

public final class Volcano {
    static final double FLANK_POWER = 2.9;
    static final double LINEAR_MAX = 0.6;
    static final double GULLY_OF_FOOT = 0.6;
    static final double GULLY_SHARE = 0.32;
    static final double CRATER_FLOOR = 0.6;
    static final double LAKE_FLOOR = 0.75;
    static final double BIOME_SHARE = 0.97;
    static final double BIOME_WARP = 0.2;
    static final double BIOME_WARP_MAX = 0.13;
    static final double SMOOTH_SHARE = 0.85;
    static final double FLOOR_RELIEF = 1.5;
    static final double FLOOR_DIP = 4.5;
    static final double FLOOR_SHELF = 3.0;
    static final double NOTCH_HALF_WIDTH = 6.0;
    static final double NOTCH_SOFT = 5.0;
    static final double NOTCH_SLOPE = 0.12;
    static final double CHANNEL_DEPTH = 2.5;
    static final double CHANNEL_HALF_WIDTH = 4.5;
    static final int LAKE_SAMPLES = 24;
    static final int LAKE_DEPTH_MIN = 4;
    static final int LAKE_DEPTH_MAX = 6;
    static final double NOTCH_FROM = 0.5;

    public record Lobe(float angle, float start, float end, float halfWidth, float height, float meander, float phase) {
    }

    public record Cone(float dx, float dz, float radius, float height, float craterRadius, float craterDepth) {
        double lift(double x, double z) {
            double ex = x - this.dx;
            double ez = z - this.dz;
            double d = Math.sqrt(ex * ex + ez * ez);
            if (d >= this.radius) {
                return 0;
            }
            double c = this.height * Math.pow(1 - d / this.radius, 1.2);
            if (d < this.craterRadius) {
                double rim = this.height * Math.pow(1 - this.craterRadius / this.radius, 1.2);
                double u = d / this.craterRadius;
                c = rim - this.craterDepth * (1 - u * u);
            }
            return Math.max(0, c);
        }

        boolean reaches(double x, double z, double margin) {
            double ex = x - this.dx;
            double ez = z - this.dz;
            double r = this.radius + margin;
            return ex * ex + ez * ez < r * r;
        }
    }

    public record Bench(float at, float width) {
    }

    public record Breach(float angle, float end) {
    }

    public record Dike(float angle, float tilt, float length, float thickness, float bottom, float top) {
    }

    public record Sill(float dx, float y, float dz, float radius, float thickness) {
    }

    public record Plumbing(float chamberX, float chamberY, float chamberZ, float chamberRadius, float chamberHeight, float conduitRadius,
                           float wander, float[] bends, List<Dike> dikes, List<Sill> sills) {
    }

    private final int x;
    private final int z;
    private final float radius;
    private final float height;
    private final float craterRadius;
    private final float craterDepth;
    private final float[] shape;
    private final float[] crater;
    private final float[] rim;
    private final int gullies;
    private final float phase;
    private final float gullyStart;
    private final float hummocks;
    private final List<Lobe> lobes;
    private final List<Cone> cones;
    private final List<Bench> benches;
    @Nullable
    private final Breach breach;
    @Nullable
    private final Cone innerCone;
    private final float baseY;
    private final float[] streams;
    private final long seed;
    private final Plumbing plumbing;
    private volatile List<VolcanoTerraces.Pool> pools;
    private volatile VolcanoHighland highland;
    private volatile List<VolcanoMesa> mesas;
    private final float lakeShare;
    @Nullable
    private final NormalNoise lakeNoise;
    private volatile Lake lake;
    private final float benchTotal;

    private record Lake(int floorTop, int lavaTop, double notchLift, double lakeBottomLift) {
    }

    Volcano(int x, int z, float radius, float height, float craterRadius, float craterDepth, float[] shape, float[] crater, float[] rim, int gullies,
            float phase, float gullyStart, float hummocks, List<Lobe> lobes, List<Cone> cones, List<Bench> benches, @Nullable Breach breach,
            @Nullable Cone innerCone, float baseY, float[] streams, long seed, float lakeShare, Plumbing plumbing, @Nullable NormalNoise noise) {
        this.x = x;
        this.z = z;
        this.radius = radius;
        this.height = height;
        this.craterRadius = craterRadius;
        this.craterDepth = craterDepth;
        this.shape = shape;
        this.crater = crater;
        this.rim = rim;
        this.gullies = gullies;
        this.phase = phase;
        this.gullyStart = gullyStart;
        this.hummocks = hummocks;
        this.lobes = List.copyOf(lobes);
        this.cones = List.copyOf(cones);
        this.benches = List.copyOf(benches);
        this.breach = breach;
        this.innerCone = innerCone;
        this.baseY = baseY;
        this.streams = streams;
        this.seed = seed;
        this.plumbing = plumbing;
        float total = 0;
        for (Bench bench : benches) {
            total += bench.width();
        }
        this.benchTotal = total;
        this.lakeShare = lakeShare;
        this.lakeNoise = noise;
    }

    private Lake lake() {
        Lake known = this.lake;
        if (known == null) {
            known = measureLake();
            this.lake = known;
        }
        return known;
    }

    private Lake measureLake() {
        double[] floor = new double[LAKE_SAMPLES * LAKE_SAMPLES];
        int count = 0;
        for (int i = 0; i < LAKE_SAMPLES; i++) {
            for (int j = 0; j < LAKE_SAMPLES; j++) {
                double dx = ((i + 0.5) / LAKE_SAMPLES * 2 - 1) * this.craterRadius * 1.4;
                double dz = ((j + 0.5) / LAKE_SAMPLES * 2 - 1) * this.craterRadius * 1.4;
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r > LAKE_FLOOR * craterRadiusAt(Math.atan2(dz, dx))) {
                    continue;
                }
                floor[count++] = TerrainShape.surfaceFor(this.baseY + craterLift(dx, dz, r, Math.atan2(dz, dx), -Double.MAX_VALUE, this.lakeNoise,
                        this.x + (int) Math.round(dx), this.z + (int) Math.round(dz)));
            }
        }
        double[] sorted = Arrays.copyOf(floor, Math.max(1, count));
        Arrays.sort(sorted);
        int lowest = Mth.floor(sorted[0]);
        int share = Mth.clamp((int) Math.floor(this.lakeShare * sorted.length), 0, sorted.length - 1);
        int lavaTop = Math.max((int) Math.round(sorted[share]), lowest + LAKE_DEPTH_MIN);
        int floorTop = Math.max(lowest, lavaTop - LAKE_DEPTH_MAX);
        return new Lake(floorTop, lavaTop, TerrainShape.baseFor(lavaTop + 1.6) - this.baseY, TerrainShape.baseFor(floorTop + 0.01) - this.baseY);
    }

    public int x() {
        return this.x;
    }

    public int z() {
        return this.z;
    }

    public float radius() {
        return this.radius;
    }

    public float height() {
        return this.height;
    }

    public float craterRadius() {
        return this.craterRadius;
    }

    public float craterDepth() {
        return this.craterDepth;
    }

    public float baseY() {
        return this.baseY;
    }

    public float[] streams() {
        return this.streams;
    }

    public long seed() {
        return this.seed;
    }

    public List<Lobe> lobes() {
        return this.lobes;
    }

    public List<Cone> cones() {
        return this.cones;
    }

    public List<Bench> benches() {
        return this.benches;
    }

    @Nullable
    public Breach breach() {
        return this.breach;
    }

    @Nullable
    public Cone innerCone() {
        return this.innerCone;
    }

    public Plumbing plumbing() {
        return this.plumbing;
    }

    public List<VolcanoTerraces.Pool> pools(VolcanoField field) {
        List<VolcanoTerraces.Pool> pools = this.pools;
        if (pools == null) {
            pools = VolcanoTerraces.plan(this, field);
            this.pools = pools;
        }
        return pools;
    }

    public VolcanoHighland highland() {
        VolcanoHighland highland = this.highland;
        if (highland == null) {
            highland = VolcanoHighland.draw(this);
            this.highland = highland;
        }
        return highland;
    }

    public List<VolcanoMesa> mesas(VolcanoField field) {
        List<VolcanoMesa> mesas = this.mesas;
        if (mesas == null) {
            mesas = field.planMesas(this);
            this.mesas = mesas;
        }
        return mesas;
    }

    public double farthest() {
        return outerRadius() + highland().farthest();
    }

    public float hummocks() {
        return this.hummocks;
    }

    public double radiusAt(double angle) {
        return this.radius * (1 + this.shape[0] * Math.cos(angle - this.shape[1]) + this.shape[2] * Math.cos(2 * angle - this.shape[3]));
    }

    public double outerRadius() {
        return this.radius * (1 + Math.abs(this.shape[0]) + Math.abs(this.shape[2]));
    }

    public double craterRadiusAt(double angle) {
        return this.craterRadius * (1 + harmonics(this.crater, angle));
    }

    public double maxCraterRadius() {
        double most = 0;
        for (int i = 0; i < 72; i++) {
            most = Math.max(most, craterRadiusAt(i * Mth.TWO_PI / 72));
        }
        return most;
    }

    public double rimLiftAt(double angle) {
        return this.height * (1 + harmonics(this.rim, angle));
    }

    static double harmonics(float[] terms, double angle) {
        double sum = 0;
        for (int k = 0; k < terms.length; k += 2) {
            sum += terms[k] * Math.cos((k / 2 + 1) * angle - terms[k + 1]);
        }
        return sum;
    }

    double lift(double dx, double dz, NormalNoise noise, int blockX, int blockZ, DoubleSupplier open) {
        double r = Math.sqrt(dx * dx + dz * dz);
        VolcanoHighland highland = highland();
        if (r >= farthest()) {
            return 0;
        }
        double angle = Math.atan2(dz, dx);
        double outer = radiusAt(angle);
        if (r >= outer) {
            double raised = highland.outside(r - outer, r, angle, dx, dz, noise, blockX, blockZ);
            return raised <= 0 ? 0 : raised * open.getAsDouble();
        }
        double rc = craterRadiusAt(angle);
        double lift;
        if (r <= rc) {
            lift = craterLift(dx, dz, r, angle, lake().lakeBottomLift(), noise, blockX, blockZ);
        } else {
            double t = (r - rc) / (outer - rc);
            double around = highland.inside(t, r - outer, r, angle, dx, dz, noise, blockX, blockZ) * (1 - (1 - open.getAsDouble()) * t);
            lift = flankLift(t, outer - rc, r, angle, dx, dz, noise, blockX, blockZ, around);
        }
        if (this.breach != null) {
            lift = breachCut(lift, r, rc, outer, angle);
        }
        return lift;
    }

    private double craterLift(double dx, double dz, double r, double angle, double bottom, @Nullable NormalNoise noise, int blockX, int blockZ) {
        double rc = craterRadiusAt(angle);
        double u = r / rc;
        double relief = noise == null ? 0 : FLOOR_RELIEF * noise.getValue(blockX * 2.5, 700.0, blockZ * 2.5);
        double dip = FLOOR_DIP * Math.max(0, 1 - u * u / (CRATER_FLOOR * CRATER_FLOOR));
        double floor = Math.max(this.height - this.craterDepth + FLOOR_SHELF + relief - dip, bottom);
        double lift = u <= CRATER_FLOOR ? floor : floor + (rimLiftAt(angle) - floor) * smoothstep((u - CRATER_FLOOR) / (1 - CRATER_FLOOR));
        if (this.innerCone != null) {
            lift = Math.max(lift, this.height - this.craterDepth + this.innerCone.lift(dx, dz));
        }
        return lift;
    }

    private double flankLift(double t, double span, double r, double angle, double dx, double dz, NormalNoise noise, int blockX, int blockZ, double around) {
        double left = Math.max(0, 1 - benched(t));
        double top = Math.max(1, rimLiftAt(angle) - highland().foot());
        double straight = Math.min(LINEAR_MAX, highland().slope() * span / top);
        double h = top * ((1 - straight) * Math.pow(left, FLANK_POWER) + straight * left);
        double wiggle = noise.getValue(blockX, 300.0, blockZ);
        double strength = 0.35 + 0.65 * (0.5 + 0.5 * noise.getValue(Math.cos(angle) * 96.0, 900.0, Math.sin(angle) * 96.0));
        double gully = Math.pow(Math.max(0, Math.cos(this.gullies * angle + this.phase + 1.6 * wiggle)), 3);
        double start = smoothstep((t - this.gullyStart) / 0.12);
        h -= (h + GULLY_OF_FOOT * around) * GULLY_SHARE * strength * start * Math.sin(Math.PI * t) * gully;
        h += around;
        h += this.hummocks * noise.getValue(blockX * 1.3, 1100.0, blockZ * 1.3) * Math.pow(Math.sin(Math.PI * t), 0.8);
        for (Lobe lobe : this.lobes) {
            h += lobeLift(lobe, t, span, r, angle);
        }
        for (Cone cone : this.cones) {
            h += cone.lift(dx, dz);
        }
        return Math.max(0, h);
    }

    double benched(double t) {
        if (this.benchTotal <= 0) {
            return t;
        }
        double passed = 0;
        for (Bench bench : this.benches) {
            passed += bench.width() * Mth.clamp((t - bench.at()) / bench.width(), 0, 1);
        }
        return (t - passed) / (1 - this.benchTotal);
    }

    static double lobeLift(Lobe lobe, double t, double span, double r, double angle) {
        if (t < lobe.start() - 0.02) {
            return 0;
        }
        double centre = lobe.angle() + lobe.meander() * Math.sin(r / 23.0 + lobe.phase()) * t;
        double off = Mth.wrapDegrees(Math.toDegrees(angle - centre)) * Mth.DEG_TO_RAD * r;
        double width = lobe.halfWidth() * (0.55 + 0.45 * Math.min(1, t / lobe.end()));
        double past = (t - lobe.end()) * span;
        double q = (off / width) * (off / width);
        if (past > 0) {
            q += (past / (0.8 * width)) * (past / (0.8 * width));
        }
        if (q >= 1) {
            return 0;
        }
        return lobe.height() * smoothstep((t - lobe.start()) / 0.08) * Math.sqrt(1 - q);
    }

    public int lobeAt(double dx, double dz, double t) {
        double r = Math.sqrt(dx * dx + dz * dz);
        double angle = Math.atan2(dz, dx);
        double span = radiusAt(angle) - craterRadiusAt(angle);
        for (int i = 0; i < this.lobes.size(); i++) {
            if (lobeLift(this.lobes.get(i), t, span, r, angle) > 0.3) {
                return i;
            }
        }
        return -1;
    }

    public int coneAt(double dx, double dz) {
        for (int i = 0; i < this.cones.size(); i++) {
            if (this.cones.get(i).reaches(dx, dz, 0)) {
                return i;
            }
        }
        return -1;
    }

    private double breachCut(double lift, double r, double rc, double outer, double angle) {
        Breach breach = this.breach;
        double off = Math.abs(Mth.wrapDegrees(Math.toDegrees(angle - breach.angle())) * Mth.DEG_TO_RAD * r);
        if (r < NOTCH_FROM * rc || off > NOTCH_HALF_WIDTH + NOTCH_SOFT + CHANNEL_HALF_WIDTH) {
            return lift;
        }
        double side = 1 - smoothstep((off - NOTCH_HALF_WIDTH) / NOTCH_SOFT);
        double cut = lake().notchLift() - NOTCH_SLOPE * Math.max(0, r - rc);
        double result = lift;
        if (side > 0 && lift > cut) {
            result = lift - (lift - cut) * side;
        }
        double t = (r - rc) / (outer - rc);
        if (t > 0 && t < breach.end()) {
            double across = 1 - smoothstep(off / CHANNEL_HALF_WIDTH);
            double along = smoothstep(t / 0.05) * (1 - smoothstep((t - breach.end() + 0.1) / 0.1));
            result -= CHANNEL_DEPTH * across * along;
        }
        return result;
    }

    public boolean inBreach(double dx, double dz, double extra) {
        if (this.breach == null) {
            return false;
        }
        double r = Math.sqrt(dx * dx + dz * dz);
        double angle = Math.atan2(dz, dx);
        double off = Math.abs(Mth.wrapDegrees(Math.toDegrees(angle - this.breach.angle())) * Mth.DEG_TO_RAD * r);
        double rc = craterRadiusAt(angle);
        double t = (r - rc) / (radiusAt(angle) - rc);
        return r >= NOTCH_FROM * rc && t <= this.breach.end() && off <= NOTCH_HALF_WIDTH + extra;
    }

    double levelling(double dx, double dz) {
        double r = Math.sqrt(dx * dx + dz * dz);
        double angle = Math.atan2(dz, dx);
        double rc = craterRadiusAt(angle);
        if (r <= rc) {
            return 1;
        }
        double t = Mth.clamp((r - rc) / (radiusAt(angle) - rc), 0, 1);
        return (1 - t) * (1 - t);
    }

    double strength(double dx, double dz) {
        double r = Math.sqrt(dx * dx + dz * dz);
        double outer = radiusAt(Math.atan2(dz, dx));
        double from = SMOOTH_SHARE * outer;
        return r <= from ? 1 : r >= outer ? 0 : 1 - smoothstep((r - from) / (outer - from));
    }

    boolean inBiome(double dx, double dz, NormalNoise noise, int blockX, int blockZ) {
        double r2 = dx * dx + dz * dz;
        double most = outerRadius() * (BIOME_SHARE + BIOME_WARP_MAX);
        if (r2 > most * most) {
            return false;
        }
        double warp = Mth.clamp(BIOME_WARP * noise.getValue(blockX * 0.45, 3100.0, blockZ * 0.45), -BIOME_WARP_MAX, BIOME_WARP_MAX);
        return Math.sqrt(r2) <= (BIOME_SHARE + warp) * radiusAt(Math.atan2(dz, dx));
    }

    boolean reaches(double dx, double dz) {
        double far = farthest();
        return dx * dx + dz * dz < far * far;
    }

    public int floorTop() {
        return lake().floorTop();
    }

    public int lavaTop() {
        return lake().lavaTop();
    }

    public double flankPosition(double dx, double dz) {
        double r = Math.sqrt(dx * dx + dz * dz);
        double angle = Math.atan2(dz, dx);
        double rc = craterRadiusAt(angle);
        if (r < rc) {
            return -1;
        }
        return (r - rc) / (radiusAt(angle) - rc);
    }

    static double smoothstep(double t) {
        double c = Mth.clamp(t, 0, 1);
        return c * c * (3 - 2 * c);
    }
}

package com.mrlacar.terrains.worldgen.glacier;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public final class Glacier {
    public static final double SEA = 62;
    static final double CAVE_FROM = 0.4;
    static final double CAVE_ROOF = 13;
    static final double CAVE_SHELL = 1.8;
    static final double HEADWALL_REACH = 118;

    public record Lake(double x, double z, double radius, double cos, double sin, double moraine, double level) {
        static final double STRETCH = 1.28;

        public double rho(double x, double z) {
            double dx = x - this.x;
            double dz = z - this.z;
            double along = (dx * this.cos + dz * this.sin) / STRETCH;
            double across = -dx * this.sin + dz * this.cos;
            return Math.sqrt(along * along + across * across) / this.radius;
        }

        public double outlet(double x, double z) {
            double dx = x - this.x;
            double dz = z - this.z;
            double d = Math.hypot(dx, dz);
            return d < 1 ? 1 : (dx * this.cos + dz * this.sin) / d;
        }
    }

    public record Berg(double x, double z, double radius, double height, double cos, double sin, double stretch, long seed) {
    }

    record Crevasse(double along, double across, double half, double width, double depth, double skew, double wiggle, double bridge) {
    }

    public static final class Place {
        public double distance;
        public double along;
        public double across;
        public double width;
        public double height;
        public double slope;
        public boolean before;
        public double upstream;
    }

    private final double[] xs;
    private final double[] zs;
    private final double[] widths;
    private final double[] heights;
    private final double[] lengths;
    private final int count;
    private final double length;
    private final boolean calving;
    @Nullable
    private final Lake lake;
    private final List<Crevasse> crevasses;
    private final List<Berg> bergs;
    private final double cavePhase;
    private final double caveWave;
    private final double headwall;
    private final double minX;
    private final double minZ;
    private final double maxX;
    private final double maxZ;
    private final long seed;
    private volatile List<MeltPool> pools;

    Glacier(double[] xs, double[] zs, double[] widths, double[] heights, int count, boolean calving, @Nullable Lake lake, double headwall, double reach, RandomSource random) {
        this.xs = xs;
        this.zs = zs;
        this.widths = widths;
        this.heights = heights;
        this.count = count;
        this.calving = calving;
        this.lake = lake;
        this.headwall = headwall;
        this.lengths = new double[count];
        double x0 = xs[0];
        double z0 = zs[0];
        double x1 = x0;
        double z1 = z0;
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                this.lengths[i] = this.lengths[i - 1] + Math.hypot(xs[i] - xs[i - 1], zs[i] - zs[i - 1]);
            }
            x0 = Math.min(x0, xs[i]);
            z0 = Math.min(z0, zs[i]);
            x1 = Math.max(x1, xs[i]);
            z1 = Math.max(z1, zs[i]);
        }
        this.length = this.lengths[count - 1];
        if (lake != null) {
            double far = lake.radius() * Lake.STRETCH;
            x0 = Math.min(x0, lake.x() - far);
            z0 = Math.min(z0, lake.z() - far);
            x1 = Math.max(x1, lake.x() + far);
            z1 = Math.max(z1, lake.z() + far);
        }
        this.seed = random.nextLong();
        this.cavePhase = random.nextDouble() * Mth.TWO_PI;
        this.caveWave = random.nextDouble() * Mth.TWO_PI;
        this.crevasses = crevasses(random);
        this.bergs = bergs(random);
        for (Berg berg : this.bergs) {
            double far = berg.radius() * berg.stretch();
            x0 = Math.min(x0, berg.x() - far);
            z0 = Math.min(z0, berg.z() - far);
            x1 = Math.max(x1, berg.x() + far);
            z1 = Math.max(z1, berg.z() + far);
        }
        this.minX = x0 - reach;
        this.minZ = z0 - reach;
        this.maxX = x1 + reach;
        this.maxZ = z1 + reach;
    }

    public List<MeltPool> pools(GlacierField field) {
        List<MeltPool> known = this.pools;
        if (known == null) {
            known = MeltPool.plan(this, field);
            this.pools = known;
        }
        return known;
    }

    double[] at(double along, double side) {
        int segment = 0;
        while (segment < this.count - 2 && this.lengths[segment + 1] < along) {
            segment++;
        }
        double span = this.lengths[segment + 1] - this.lengths[segment];
        double t = (along - this.lengths[segment]) / span;
        double bx = (this.xs[segment + 1] - this.xs[segment]) / span;
        double bz = (this.zs[segment + 1] - this.zs[segment]) / span;
        double across = side * Mth.lerp(t, this.widths[segment], this.widths[segment + 1]);
        return new double[]{this.xs[segment] + bx * t * span - bz * across, this.zs[segment] + bz * t * span + bx * across};
    }

    public double length() {
        return this.length;
    }

    public int nodes() {
        return this.count;
    }

    public double nodeX(int i) {
        return this.xs[i];
    }

    public double nodeZ(int i) {
        return this.zs[i];
    }

    public double nodeWidth(int i) {
        return this.widths[i];
    }

    public double nodeHeight(int i) {
        return this.heights[i];
    }

    public double endX() {
        return this.xs[this.count - 1];
    }

    public double endZ() {
        return this.zs[this.count - 1];
    }

    public double headingX() {
        return (this.xs[this.count - 1] - this.xs[this.count - 2]) / (this.lengths[this.count - 1] - this.lengths[this.count - 2]);
    }

    public double headingZ() {
        return (this.zs[this.count - 1] - this.zs[this.count - 2]) / (this.lengths[this.count - 1] - this.lengths[this.count - 2]);
    }

    public boolean calving() {
        return this.calving;
    }

    @Nullable
    public Lake lake() {
        return this.lake;
    }

    public List<Berg> bergs() {
        return this.bergs;
    }

    public double headwall() {
        return this.headwall;
    }

    public long seed() {
        return this.seed;
    }

    public boolean touches(double minX, double minZ, double maxX, double maxZ) {
        return maxX >= this.minX && minX <= this.maxX && maxZ >= this.minZ && minZ <= this.maxZ;
    }

    public void locate(double x, double z, Place place) {
        double best = Double.MAX_VALUE;
        int segment = 0;
        double at = 0;
        for (int i = 0; i + 1 < this.count; i++) {
            double ax = this.xs[i];
            double az = this.zs[i];
            double bx = this.xs[i + 1] - ax;
            double bz = this.zs[i + 1] - az;
            double t = ((x - ax) * bx + (z - az) * bz) / (bx * bx + bz * bz);
            double kept = t < 0 ? 0 : t > 1 ? 1 : t;
            double dx = x - ax - bx * kept;
            double dz = z - az - bz * kept;
            double d = dx * dx + dz * dz;
            if (d < best) {
                best = d;
                segment = i;
                at = t;
            }
        }
        double ax = this.xs[segment];
        double az = this.zs[segment];
        double span = this.lengths[segment + 1] - this.lengths[segment];
        double bx = (this.xs[segment + 1] - ax) / span;
        double bz = (this.zs[segment + 1] - az) / span;
        boolean before = segment == 0 && at < 0;
        boolean after = segment == this.count - 2 && at > 1;
        double kept = before || after ? at : Mth.clamp(at, 0, 1);
        double part = Mth.clamp(at, 0, 1);
        place.distance = Math.sqrt(best);
        place.along = this.lengths[segment] + kept * span;
        double side = (x - ax) * -bz + (z - az) * bx;
        place.across = before || after ? side : side < 0 ? -place.distance : place.distance;
        place.width = Mth.lerp(part, this.widths[segment], this.widths[segment + 1]);
        place.height = Mth.lerp(part, this.heights[segment], this.heights[segment + 1]);
        place.slope = (this.heights[segment] - this.heights[segment + 1]) / span;
        place.before = before;
        place.upstream = before && place.distance > 1.0e-6 ? -((x - ax) * bx + (z - az) * bz) / place.distance : 0;
    }

    private List<Crevasse> crevasses(RandomSource random) {
        List<Crevasse> made = new ArrayList<>();
        double along = 26 + 10 * random.nextDouble();
        int segment = 0;
        while (along < this.length + 4) {
            while (segment + 2 < this.count && this.lengths[segment + 1] < along) {
                segment++;
            }
            double width = this.widths[segment];
            double slope = (this.heights[segment] - this.heights[segment + 1]) / (this.lengths[segment + 1] - this.lengths[segment]);
            boolean front = along > this.length - 46;
            double half = width * (0.28 + 0.36 * random.nextDouble());
            double across = width * 0.9 * (random.nextDouble() - 0.5);
            double skew = -0.4 * across / width + 0.3 * (random.nextDouble() - 0.5);
            made.add(new Crevasse(along, across, half, 0.9 + 1.1 * random.nextDouble() + (front ? 0.4 : 0), 8 + 9 * random.nextDouble() + (front ? 3 : 0), skew,
                    random.nextDouble() * Mth.TWO_PI, across + half * 1.2 * (random.nextDouble() - 0.5)));
            along += (front || slope > 0.35 ? 7 : 12) + 11 * random.nextDouble();
        }
        return made;
    }

    private List<Berg> bergs(RandomSource random) {
        List<Berg> made = new ArrayList<>();
        double dirX = headingX();
        double dirZ = headingZ();
        double width = this.widths[this.count - 1];
        int number = this.calving ? 8 + random.nextInt(6) : this.lake == null ? 0 : 2 + random.nextInt(3);
        for (int i = 0; i < number; i++) {
            double x;
            double z;
            double radius;
            if (this.calving) {
                double far = width + 9 + 105 * random.nextDouble() * random.nextDouble() + 12 * random.nextDouble();
                double side = (width + 0.45 * far) * 1.5 * (random.nextDouble() - 0.5);
                x = endX() + dirX * far - dirZ * side;
                z = endZ() + dirZ * far + dirX * side;
                radius = 2.6 + 5.4 * random.nextDouble() * random.nextDouble() + 1.4 * random.nextDouble();
            } else {
                double angle = random.nextDouble() * Mth.TWO_PI;
                double far = this.lake.radius() * 0.75 * Math.sqrt(random.nextDouble());
                x = this.lake.x() + Math.cos(angle) * far;
                z = this.lake.z() + Math.sin(angle) * far;
                radius = 1.8 + 1.8 * random.nextDouble();
            }
            double angle = random.nextDouble() * Mth.TWO_PI;
            made.add(new Berg(x, z, radius, radius * (0.55 + 0.75 * random.nextDouble()), Math.cos(angle), Math.sin(angle), 1 + 0.6 * random.nextDouble(), random.nextLong()));
        }
        return made;
    }

    public double crevasse(double along, double across, double below) {
        double most = -1;
        for (Crevasse crevasse : this.crevasses) {
            if (Math.abs(crevasse.along - along) > 24) {
                if (crevasse.along > along) {
                    break;
                }
                continue;
            }
            double off = across - crevasse.across;
            double q = off / crevasse.half;
            if (q <= -1 || q >= 1) {
                continue;
            }
            double deep = crevasse.depth * (1 - q * q);
            if (below > deep) {
                continue;
            }
            double line = crevasse.along + crevasse.skew * Math.abs(off) + 1.1 * Math.sin(off * 0.21 + crevasse.wiggle);
            double open = crevasse.width * (1 - 0.65 * below / deep) * (1 - 0.6 * q * q);
            boolean bridged = below < 2 && Math.abs(across - crevasse.bridge) < 1.6;
            if (!bridged) {
                most = Math.max(most, open - Math.abs(along - line));
            }
        }
        return most;
    }

    public boolean hasCave() {
        return this.length >= 150;
    }

    public double caveFloor(double height) {
        return Math.max((this.lake == null ? SEA : this.lake.level()) + 2, height - CAVE_ROOF - 7);
    }

    public double caveAcross(double along, double width) {
        return 0.3 * width * Math.sin(along / 47 + this.cavePhase);
    }

    public double caveRadius(double along) {
        double chamber = Math.sin(along / 61 + this.caveWave);
        return 3.6 + 1.1 * Math.sin(along / 23 + this.cavePhase * 2) + (chamber > 0.55 ? 8 * (chamber - 0.55) : 0);
    }

    public boolean inCaveSpan(double along) {
        return hasCave() && along > this.length * CAVE_FROM;
    }
}

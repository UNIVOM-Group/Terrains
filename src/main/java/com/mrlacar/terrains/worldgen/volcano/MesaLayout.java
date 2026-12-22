package com.mrlacar.terrains.worldgen.volcano;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class MesaLayout {
    static final double GRAND_NARROW = 13;
    static final double GRAND_WIDE = 17.5;
    static final double GRAND_RINGS = 1.5;
    static final double BROOK_END = 42;
    static final double BROOK_BIOME = 8;
    static final double BROOK_WATER = 2.2;
    private static final long SALT = 0x5350524E47L;
    private static final double[] GRAND_SCALES = {1, 0.94, 0.88, 0.82, 0.76};
    private static final double[] GRAND_ROOM = {1.4, 1.15};
    private static final int GRAND_TRIES = 30;
    private static final int GRAND_POINTS = 24;
    private static final double GRAND_OFF_EDGE = 4;
    private static final int BROOK_TRIES = 36;
    private static final int BROOK_STEPS = 220;
    private static final double BROOK_APART = 15;
    private static final double BROOK_TURN = 0.3;
    private static final double GOLDEN = 2.39996;

    public record Grand(double x, double z, double radius, double turn, double skew) {
        double share(NormalNoise noise, double px, double pz) {
            double dx = px - this.x;
            double dz = pz - this.z;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > 2.4 * this.radius) {
                return d / this.radius;
            }
            double angle = Math.atan2(dz, dx);
            double radius = this.radius * (1 + 0.07 * Math.cos(2 * angle + this.turn) + 0.05 * Math.cos(3 * angle + this.skew));
            return (d + 0.8 * noise.getValue(px * 2.6, 6100.0, pz * 2.6)) / radius;
        }
    }

    public static final class Brook {
        final double[] x;
        final double[] z;
        final double[] edge;
        final int count;
        private final double minX;
        private final double maxX;
        private final double minZ;
        private final double maxZ;

        private Brook(double[] x, double[] z, double[] edge, int count) {
            this.x = Arrays.copyOf(x, count);
            this.z = Arrays.copyOf(z, count);
            this.edge = Arrays.copyOf(edge, count);
            this.count = count;
            this.minX = Arrays.stream(this.x).min().orElse(0);
            this.maxX = Arrays.stream(this.x).max().orElse(0);
            this.minZ = Arrays.stream(this.z).min().orElse(0);
            this.maxZ = Arrays.stream(this.z).max().orElse(0);
        }

        public int count() {
            return this.count;
        }

        public double x(int i) {
            return this.x[i];
        }

        public double z(int i) {
            return this.z[i];
        }

        public double edge(int i) {
            return this.edge[i];
        }

        boolean within(double fromX, double fromZ, double toX, double toZ, double margin) {
            return toX >= this.minX - margin && fromX <= this.maxX + margin && toZ >= this.minZ - margin && fromZ <= this.maxZ + margin;
        }

        double distance(double px, double pz, double limit) {
            double nearest = limit;
            for (int i = 0; i < this.count; ) {
                double dx = px - this.x[i];
                double dz = pz - this.z[i];
                double d = Math.sqrt(dx * dx + dz * dz);
                nearest = Math.min(nearest, d);
                i += Math.max(1, (int) (d - nearest));
            }
            return nearest;
        }
    }

    @Nullable
    private final Grand grand;
    private final List<Brook> brooks;

    private MesaLayout(@Nullable Grand grand, List<Brook> brooks) {
        this.grand = grand;
        this.brooks = List.copyOf(brooks);
    }

    @Nullable
    public Grand grand() {
        return this.grand;
    }

    public List<Brook> brooks() {
        return this.brooks;
    }

    boolean byBrook(double x, double z) {
        for (Brook brook : this.brooks) {
            if (brook.within(x, z, x, z, BROOK_BIOME) && brook.distance(x, z, BROOK_BIOME + 1) <= BROOK_BIOME) {
                return true;
            }
        }
        return false;
    }

    static MesaLayout plan(VolcanoMesa mesa, NormalNoise noise) {
        RandomSource random = new XoroshiroRandomSource(mesa.seed() ^ SALT, mesa.seed() * 0x9E3779B97F4A7C15L + SALT);
        Grand grand = grand(mesa, noise, random);
        return new MesaLayout(grand, grand == null ? List.of() : brooks(mesa, noise, grand, random));
    }

    @Nullable
    private static Grand grand(VolcanoMesa mesa, NormalNoise noise, RandomSource random) {
        double wide = Mth.clamp((mesa.width() - VolcanoMesa.WIDTH_MIN) / (VolcanoMesa.WIDTH_MAX - VolcanoMesa.WIDTH_MIN) + 0.3 * (random.nextDouble() - 0.5), 0, 1);
        double wished = Mth.lerp(wide, GRAND_NARROW, GRAND_WIDE);
        double turn = random.nextDouble() * Mth.TWO_PI;
        double skew = random.nextDouble() * Mth.TWO_PI;
        for (double room : GRAND_ROOM) {
            for (double scale : GRAND_SCALES) {
                double radius = wished * scale;
                for (int i = 0; i < GRAND_TRIES; i++) {
                    double angle = random.nextDouble() * Mth.TWO_PI;
                    double off = 0.5 * VolcanoMesa.MAIN_LOBE * mesa.width() * Math.sqrt(random.nextDouble());
                    double x = mesa.x() + Math.cos(angle) * off;
                    double z = mesa.z() + Math.sin(angle) * off;
                    if (roomy(mesa, noise, x, z, room * radius + 2)) {
                        return new Grand(x, z, radius, turn, skew);
                    }
                }
            }
        }
        return null;
    }

    private static boolean roomy(VolcanoMesa mesa, NormalNoise noise, double x, double z, double radius) {
        for (int i = 0; i < GRAND_POINTS; i++) {
            double angle = i * Mth.TWO_PI / GRAND_POINTS;
            double px = x + Math.cos(angle) * radius;
            double pz = z + Math.sin(angle) * radius;
            if (mesa.mainEdge(noise, px, pz) > -1 || mesa.edge(noise, px, pz) > -GRAND_OFF_EDGE) {
                return false;
            }
        }
        return true;
    }

    private static List<Brook> brooks(VolcanoMesa mesa, NormalNoise noise, Grand grand, RandomSource random) {
        int wanted = 2 + random.nextInt(2);
        double first = random.nextDouble() * Mth.TWO_PI;
        List<Brook> brooks = new ArrayList<>(wanted);
        for (int i = 0; i < BROOK_TRIES && brooks.size() < wanted; i++) {
            Brook brook = brook(mesa, noise, grand, first + i * GOLDEN, i);
            if (brook != null && apart(brook, brooks, grand)) {
                brooks.add(brook);
            }
        }
        return brooks;
    }

    private static boolean apart(Brook brook, List<Brook> others, Grand grand) {
        double from = 1.5 * grand.radius();
        for (int i = 0; i < brook.count; i += 2) {
            if (Math.hypot(brook.x[i] - grand.x(), brook.z[i] - grand.z()) < from) {
                continue;
            }
            for (Brook other : others) {
                if (other.distance(brook.x[i], brook.z[i], BROOK_APART) < BROOK_APART) {
                    return false;
                }
            }
        }
        return true;
    }

    @Nullable
    private static Brook brook(VolcanoMesa mesa, NormalNoise noise, Grand grand, double angle, int channel) {
        double[] xs = new double[BROOK_STEPS];
        double[] zs = new double[BROOK_STEPS];
        double[] edges = new double[BROOK_STEPS];
        double x = grand.x() + Math.cos(angle) * 0.82 * grand.radius();
        double z = grand.z() + Math.sin(angle) * 0.82 * grand.radius();
        double heading = angle;
        for (int i = 0; i < BROOK_STEPS; i++) {
            double edge = mesa.edge(noise, x, z);
            xs[i] = x;
            zs[i] = z;
            edges[i] = edge;
            if (edge > -8 && mesa.fan(x, z) > 0 || mesa.bySibling(noise, x, z)) {
                return null;
            }
            if (edge >= BROOK_END) {
                return i < 40 ? null : new Brook(xs, zs, edges, i + 1);
            }
            double gx = mesa.edge(noise, x + 2, z) - mesa.edge(noise, x - 2, z);
            double gz = mesa.edge(noise, x, z + 2) - mesa.edge(noise, x, z - 2);
            double wander = 1.5 * noise.getValue(i * 1.6, 6300.0 + 40 * channel, mesa.x());
            double outward = Math.atan2(gz, gx);
            double cliff = Volcano.smoothstep((edge + 16) / 14);
            double aim = angle + wander;
            double target = Math.atan2(Mth.lerp(cliff, Math.sin(aim), Math.sin(outward + 0.35 * wander)), Mth.lerp(cliff, Math.cos(aim), Math.cos(outward + 0.35 * wander)));
            heading += Mth.clamp(Mth.wrapDegrees(Math.toDegrees(target - heading)) * Mth.DEG_TO_RAD, -BROOK_TURN, BROOK_TURN);
            x += Math.cos(heading);
            z += Math.sin(heading);
        }
        return null;
    }
}

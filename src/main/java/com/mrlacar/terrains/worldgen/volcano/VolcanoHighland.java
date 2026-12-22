package com.mrlacar.terrains.worldgen.volcano;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public final class VolcanoHighland {
    public static final float REACH_MIN = 250f;
    public static final float REACH_MAX = 300f;
    static final float REACH_WOBBLE = 0.1f;
    public static final float FOOT_MIN = 25f;
    public static final float FOOT_MAX = 40f;
    static final float FOOT_OF_HEIGHT = 0.36f;
    static final double FALL = 1.8;
    static final double SWELL = 0.44;
    static final double RIDGES = 0.42;
    static final double CREST = 2.4;
    static final double CREST_MEAN = 0.35;
    static final double HILL_BLOCKS = 15;
    static final double HILLS_FROM = 0.12;
    static final double HILLS_FULL = 0.55;
    static final double HILLS_FALL = 1.6;
    static final double HILLS_INSIDE = 0.75;
    static final double FLOW_START = 18;
    static final double SWAY_LENGTH = 47;
    static final int CINDER_TRIES = 5;
    static final float CINDER_GAP = 12f;
    private static final long SALT = 0x48494748L;

    public record Flow(float angle, float start, float end, float halfWidth, float height, float sway, float phase) {
        double lift(double beyond, double r, double angle) {
            if (beyond <= this.start || beyond >= this.end + this.halfWidth * 1.1) {
                return 0;
            }
            double off = Mth.wrapDegrees(Math.toDegrees(angle - this.angle)) * Mth.DEG_TO_RAD * r - this.sway * Math.sin(beyond / SWAY_LENGTH + this.phase);
            double along = Math.min(1, (beyond - this.start) / (this.end - this.start));
            double width = this.halfWidth * (0.75 + 0.35 * along);
            double past = Math.max(0, beyond - this.end) / width;
            double q = off / width * (off / width) + past * past;
            return q >= 1 ? 0 : this.height * Volcano.smoothstep((beyond - this.start) / FLOW_START) * Math.sqrt(1 - q * q);
        }
    }

    private final float reach;
    private final float foot;
    private final float phase;
    private final List<Flow> flows;
    private final List<Volcano.Cone> cinders;

    private VolcanoHighland(float reach, float foot, float phase, List<Flow> flows, List<Volcano.Cone> cinders) {
        this.reach = reach;
        this.foot = foot;
        this.phase = phase;
        this.flows = List.copyOf(flows);
        this.cinders = List.copyOf(cinders);
    }

    static VolcanoHighland draw(Volcano volcano) {
        RandomSource random = new XoroshiroRandomSource(volcano.seed() ^ SALT, volcano.seed() * 0x9E3779B97F4A7C15L + SALT);
        float reach = Mth.lerp(random.nextFloat(), REACH_MIN, REACH_MAX);
        float foot = Math.min(Mth.lerp(random.nextFloat(), FOOT_MIN, FOOT_MAX), FOOT_OF_HEIGHT * volcano.height());
        float phase = random.nextFloat() * Mth.TWO_PI;
        List<Flow> flows = new ArrayList<>();
        int flowCount = 3 + random.nextInt(3);
        float first = random.nextFloat() * Mth.TWO_PI;
        for (int i = 0; i < flowCount; i++) {
            flows.add(new Flow(first + (i + 0.6f * (random.nextFloat() - 0.5f)) * Mth.TWO_PI / flowCount, Mth.lerp(random.nextFloat(), -32f, 6f),
                    Mth.lerp(random.nextFloat(), 0.35f, 0.8f) * reach, Mth.lerp(random.nextFloat(), 9f, 17f), Mth.lerp(random.nextFloat(), 3f, 5.5f),
                    Mth.lerp(random.nextFloat(), 6f, 16f), random.nextFloat() * Mth.TWO_PI));
        }
        List<Volcano.Cone> cinders = new ArrayList<>();
        int cinderCount = 4 + random.nextInt(4);
        for (int i = 0; i < cinderCount; i++) {
            for (int k = 0; k < CINDER_TRIES; k++) {
                float angle = random.nextFloat() * Mth.TWO_PI;
                float t = random.nextFloat();
                float u = 0.07f + 0.63f * t * Mth.sqrt(t);
                float radius = Mth.lerp(u, 25f, 13f) * Mth.lerp(random.nextFloat(), 0.8f, 1.15f);
                float height = radius * Mth.lerp(random.nextFloat(), 0.48f, 0.62f);
                double r = volcano.radiusAt(angle) + u * reach;
                Volcano.Cone cone = new Volcano.Cone((float) (Math.cos(angle) * r), (float) (Math.sin(angle) * r), radius, height, 0.3f * radius, 0.4f * height);
                if (clear(cinders, cone)) {
                    cinders.add(cone);
                    break;
                }
            }
        }
        return new VolcanoHighland(reach, foot, phase, flows, cinders);
    }

    private static boolean clear(List<Volcano.Cone> cinders, Volcano.Cone cone) {
        for (Volcano.Cone other : cinders) {
            double dx = other.dx() - cone.dx();
            double dz = other.dz() - cone.dz();
            double gap = other.radius() + cone.radius() + CINDER_GAP;
            if (dx * dx + dz * dz < gap * gap) {
                return false;
            }
        }
        return true;
    }

    public float reach() {
        return this.reach;
    }

    public float foot() {
        return this.foot;
    }

    public List<Flow> flows() {
        return this.flows;
    }

    public List<Volcano.Cone> cinders() {
        return this.cinders;
    }

    public double reachAt(double angle) {
        return this.reach * (1 + REACH_WOBBLE * Math.cos(2 * angle - this.phase));
    }

    public double farthest() {
        return this.reach * (1 + REACH_WOBBLE);
    }

    double slope() {
        return FALL * this.foot / this.reach;
    }

    double outside(double beyond, double r, double angle, double dx, double dz, NormalNoise noise, int x, int z) {
        double u = beyond / reachAt(angle);
        if (u >= 1) {
            return 0;
        }
        double h = this.foot * Math.pow(1 - u, FALL) * (1 + relief(dx / r, dz / r, noise, x, z));
        h += hills(noise, x, z) * Math.pow(1 - u, HILLS_FALL);
        return Math.max(0, h + features(beyond, r, angle, dx, dz));
    }

    double inside(double t, double beyond, double r, double angle, double dx, double dz, NormalNoise noise, int x, int z) {
        double h = this.foot * (1 + relief(dx / r, dz / r, noise, x, z) * t * t);
        if (t > HILLS_INSIDE) {
            h += hills(noise, x, z) * Volcano.smoothstep((t - HILLS_INSIDE) / (1 - HILLS_INSIDE));
        }
        return h + features(beyond, r, angle, dx, dz);
    }

    private double features(double beyond, double r, double angle, double dx, double dz) {
        double h = 0;
        for (Flow flow : this.flows) {
            h += flow.lift(beyond, r, angle);
        }
        for (Volcano.Cone cinder : this.cinders) {
            h += cinder.lift(dx, dz);
        }
        return h;
    }

    private static double relief(double cos, double sin, NormalNoise noise, int x, int z) {
        double swell = noise.getValue(cos * 30 + x * 0.05, 2100.0, sin * 30 + z * 0.05);
        double crest = 1 - CREST * Math.abs(noise.getValue(cos * 55 + x * 0.09, 2300.0, sin * 55 + z * 0.09));
        return SWELL * swell + RIDGES * (crest - CREST_MEAN);
    }

    private static double hills(NormalNoise noise, int x, int z) {
        double n = (noise.getValue(x * 0.42, 2500.0, z * 0.42) - HILLS_FROM) / (HILLS_FULL - HILLS_FROM);
        if (n <= 0) {
            return 0;
        }
        return HILL_BLOCKS * (n < 1 ? n * n * (2 - n) : n);
    }

    @Nullable
    public Flow flowAt(double beyond, double r, double angle) {
        for (Flow flow : this.flows) {
            if (flow.lift(beyond, r, angle) > 0.5) {
                return flow;
            }
        }
        return null;
    }

    @Nullable
    public Volcano.Cone cinderAt(double dx, double dz) {
        for (Volcano.Cone cinder : this.cinders) {
            if (cinder.reaches(dx, dz, 0)) {
                return cinder;
            }
        }
        return null;
    }
}

package com.mrlacar.terrains.worldgen.glacier;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

import java.util.ArrayList;
import java.util.List;

public record MeltPool(double x, double z, double along, double across, double radius, double cos, double sin, double stretch, int level, int depth, double run, double phase) {
    static final double BROOK_HALF = 1.0;
    private static final long SALT = 0x4D454C54L;
    private static final double SPACING = 46;
    private static final double FROM = 0.48;
    private static final int TRIES = 6;
    private static final int RIM_POINTS = 8;
    private static final double STEEPEST = 3.5;

    double share(double px, double pz) {
        double dx = px - this.x;
        double dz = pz - this.z;
        double a = (dx * this.cos + dz * this.sin) / this.stretch;
        double b = dz * this.cos - dx * this.sin;
        return Math.sqrt(a * a + b * b) / this.radius;
    }

    double reach() {
        return this.radius * this.stretch * 1.6 + 2;
    }

    boolean brook(double placeAlong, double placeAcross) {
        double s = placeAlong - this.along;
        if (s < 0.5 * this.radius || s > this.run) {
            return false;
        }
        double line = this.across * (1 - 0.25 * s / this.run) + 4.5 * Math.min(1, s / 14) * Math.sin(s / 12 + this.phase) - 4.5 * Math.min(1, s / 14) * Math.sin(this.phase) * Math.exp(-s / 20);
        return Math.abs(placeAcross - line) < BROOK_HALF;
    }

    static List<MeltPool> plan(Glacier glacier, GlacierField field) {
        RandomSource random = new XoroshiroRandomSource(glacier.seed() ^ SALT, glacier.seed() * 0x9E3779B97F4A7C15L + SALT);
        double from = glacier.length() * FROM;
        double to = glacier.length() - GlacierIce.FRONT - 12;
        List<MeltPool> pools = new ArrayList<>();
        int slots = Mth.floor((to - from) / SPACING);
        Glacier.Place place = new Glacier.Place();
        for (int slot = 0; slot < slots; slot++) {
            for (int i = 0; i < TRIES; i++) {
                double along = from + (slot + random.nextDouble()) * SPACING;
                double radius = 2.2 + 3.6 * random.nextDouble() * random.nextDouble() + 0.8 * random.nextDouble();
                double side = 1.2 * (random.nextDouble() - 0.5);
                double turn = random.nextDouble() * Math.PI;
                double stretch = 1 + 0.5 * random.nextDouble();
                double run = 25 + 60 * random.nextDouble();
                double phase = random.nextDouble() * Mth.TWO_PI;
                double[] at = glacier.at(along, side);
                glacier.locate(at[0], at[1], place);
                MeltPool pool = settle(glacier, field, place, at[0], at[1], radius, turn, stretch, run, phase);
                if (pool != null) {
                    pools.add(pool);
                    break;
                }
            }
        }
        return List.copyOf(pools);
    }

    private static MeltPool settle(Glacier glacier, GlacierField field, Glacier.Place place, double x, double z, double radius, double turn, double stretch, double run, double phase) {
        double along = place.along;
        double across = place.across;
        double reach = radius * stretch + 1.5;
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        for (int i = 0; i < RIM_POINTS; i++) {
            double angle = i * Mth.TWO_PI / RIM_POINTS;
            double px = x + Math.cos(angle) * reach;
            double pz = z + Math.sin(angle) * reach;
            glacier.locate(px, pz, place);
            double width = field.width(place, Mth.floor(px), Mth.floor(pz));
            if (place.distance > 0.8 * width || glacier.crevasse(place.along, place.across, 1) > -1) {
                return null;
            }
            double top = field.iceTop(place, width);
            low = Math.min(low, top);
            high = Math.max(high, top);
        }
        if (high - low > STEEPEST || low < Glacier.SEA + 3 || glacier.crevasse(along, across, 1) > -1) {
            return null;
        }
        return new MeltPool(x, z, along, across, radius, Math.cos(turn), Math.sin(turn), stretch, (int) Math.round(low), radius > 4 ? 4 : 3, run, phase);
    }
}

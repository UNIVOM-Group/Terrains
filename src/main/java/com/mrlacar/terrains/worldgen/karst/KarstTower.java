package com.mrlacar.terrains.worldgen.karst;

import net.minecraft.util.Mth;

public final class KarstTower {
    static final double LOBES = 0.15;
    static final double FINE_LOBES = 0.09;
    static final double TAPER = 0.2;
    static final double FLARE_HEIGHT = 17;
    static final double WALL_SLOPE = 0.12;
    static final double CAP_SLOPE = 0.09;
    static final double ROUGH_FROM = -0.75;
    static final double ROUGH_TO = 0.65;
    static final double ROUGHNESS = 3.4;
    static final double STRATA = 1.0;
    static final double MARGIN = 5;

    public record Pillar(double x, double z, double radius, double foot, double top, double leanX, double leanZ, double stretch, double cos, double sin,
                         float p1, float p2, double flare, double drop) {
        public double lobe(double dx, double dz) {
            double a = dx * this.cos + dz * this.sin;
            double b = dz * this.cos - dx * this.sin;
            double angle = Math.atan2(b, a);
            return 1 + LOBES * Math.sin(3 * angle + this.p1) + FINE_LOBES * Math.sin(5 * angle + this.p2);
        }

        public double distance(double dx, double dz, double y) {
            double up = y - this.foot;
            double lx = dx - this.leanX * up;
            double lz = dz - this.leanZ * up;
            double a = lx * this.cos + lz * this.sin;
            double b = lz * this.cos - lx * this.sin;
            return Math.sqrt(a * a / this.stretch + b * b * this.stretch);
        }

        public double wall(double lobe, double y) {
            double up = y - this.foot;
            double t = Mth.clamp(up / (this.top - this.foot), 0, 1);
            double low = Mth.clamp(1 - up / FLARE_HEIGHT, 0, 1);
            return this.radius * lobe * (1 - TAPER * t) + this.flare * low * low + STRATA * Math.sin(y * 0.34 + this.p1);
        }

        Pillar steeper(double share) {
            return new Pillar(this.x, this.z, this.radius, this.foot, this.top, this.leanX, this.leanZ, this.stretch, this.cos, this.sin, this.p1, this.p2, this.flare * share, this.drop);
        }

        double reach() {
            return this.radius * (1 + LOBES + FINE_LOBES) * Math.sqrt(this.stretch) + this.flare + STRATA + ROUGHNESS
                    + Math.max(Math.abs(this.leanX), Math.abs(this.leanZ)) * (this.top - this.foot) * 1.42;
        }
    }

    public final double x;
    public final double z;
    public final double foot;
    public final double strength;
    public final Pillar[] pillars;
    public final double reach;

    KarstTower(double x, double z, double foot, double strength, Pillar[] pillars) {
        this.x = x;
        this.z = z;
        this.foot = foot;
        this.strength = strength;
        this.pillars = pillars;
        double reach = 0;
        for (Pillar pillar : pillars) {
            reach = Math.max(reach, Math.hypot(pillar.x - x, pillar.z - z) + pillar.reach());
        }
        this.reach = reach + MARGIN;
    }

    KarstTower steeper(double share) {
        Pillar[] steeper = new Pillar[this.pillars.length];
        for (int i = 0; i < steeper.length; i++) {
            steeper[i] = this.pillars[i].steeper(share);
        }
        return new KarstTower(this.x, this.z, this.foot, this.strength, steeper);
    }

    public double top() {
        double top = 0;
        for (Pillar pillar : this.pillars) {
            top = Math.max(top, pillar.top);
        }
        return top;
    }

    boolean reaches(double px, double pz, double beyond) {
        double dx = px - this.x;
        double dz = pz - this.z;
        double far = this.reach + beyond;
        return dx * dx + dz * dz < far * far;
    }

    public boolean touches(int minX, int minZ, int maxX, int maxZ) {
        double dx = Math.max(0, Math.max(minX - this.x, this.x - maxX));
        double dz = Math.max(0, Math.max(minZ - this.z, this.z - maxZ));
        return dx * dx + dz * dz < this.reach * this.reach;
    }
}

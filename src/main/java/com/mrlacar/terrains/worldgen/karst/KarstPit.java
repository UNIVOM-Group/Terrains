package com.mrlacar.terrains.worldgen.karst;

import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public record KarstPit(double x, double z, double radius, int floor, float p1, float p2, float p3, double pondX, double pondZ, double pondRadius, long seed) {
    static final double WOBBLE = 0.13;
    static final double WALL = 0.15;
    static final double ROUGH = 0.035;
    static final double TERRACE = 9;
    static final double TALUS_FROM = 0.5;
    static final double TALUS_TO = 0.88;
    static final double TALUS = 9;
    static final double RELIEF = 2.2;
    public static final int NONE = Integer.MAX_VALUE;

    public double outline(double angle) {
        double wave = (0.6 * Math.sin(2 * angle + this.p1) + 0.3 * Math.sin(3 * angle + this.p2) + 0.25 * Math.sin(5 * angle + this.p3)) / 1.15;
        return this.radius * (1 + WOBBLE * wave);
    }

    public double reach() {
        return this.radius * (1 + WOBBLE + ROUGH) + 2;
    }

    public double rho(double px, double pz) {
        double dx = px - this.x;
        double dz = pz - this.z;
        double distance = Math.sqrt(dx * dx + dz * dz);
        return distance / outline(Math.atan2(dz, dx));
    }

    private double rough(NormalNoise noise, int px, int pz) {
        return ROUGH * noise.getValue(px * 2.4, 900.5, pz * 2.4);
    }

    private double pond(int px, int pz) {
        return Math.hypot(px + 0.5 - this.pondX, pz + 0.5 - this.pondZ) / this.pondRadius;
    }

    public boolean inPond(int px, int pz, int top) {
        return top < this.floor && pond(px, pz) < 1;
    }

    public int water() {
        return this.floor - 1;
    }

    public int floorTop(NormalNoise noise, int px, int pz, double rho, boolean ponds) {
        double t = Mth.clamp((rho - TALUS_FROM) / (TALUS_TO - TALUS_FROM), 0, 1);
        double up = TALUS * t * t + RELIEF * Math.max(0, 0.4 + noise.getValue(px * 1.4, 1200.5, pz * 1.4));
        if (ponds) {
            double q = pond(px, pz);
            if (q < 1) {
                return this.floor - 2 - (int) Math.round(2.4 * (1 - q * q));
            }
            up *= Mth.clamp((q - 1) / 0.7, 0, 1);
        }
        return this.floor + (int) Math.round(up);
    }

    public int top(NormalNoise noise, int px, int pz, int ground, boolean ponds) {
        double rho = rho(px + 0.5, pz + 0.5);
        if (rho > 1 + ROUGH * 1.2) {
            return NONE;
        }
        rho += rough(noise, px, pz);
        if (rho >= 1) {
            return NONE;
        }
        int floorTop = floorTop(noise, px, pz, rho, ponds);
        double slope = (1 - rho) / WALL;
        if (slope >= 1) {
            return Math.min(floorTop, ground);
        }
        double down = slope * (ground - floorTop);
        double k = down / TERRACE + 0.3 * noise.getValue(px * 0.9, 1500.5, pz * 0.9);
        down += TERRACE * 0.14 * Math.sin(Mth.TWO_PI * k);
        int top = (int) Math.round(ground - down);
        return Mth.clamp(top, Math.min(floorTop, ground), ground);
    }
}

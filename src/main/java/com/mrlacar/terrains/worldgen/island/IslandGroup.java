package com.mrlacar.terrains.worldgen.island;

public final class IslandGroup {
    public enum Kind {
        ATOLL, TROPICAL, ROCKY
    }

    public record Isle(double x, double z, double radius, double top, double salt) {
    }

    private final Kind kind;
    private final double x;
    private final double z;
    private final double reach;
    private final long seed;
    final double ring;
    final double half;
    final double ellipse;
    final double cos;
    final double sin;
    final double lagoon;
    final double[] passes;
    final double passHalf;
    final Isle[] isles;
    final double shelf;
    final double shelfReach;
    final double motu;

    private IslandGroup(Kind kind, double x, double z, double reach, long seed, double ring, double half, double ellipse, double angle, double lagoon,
                        double[] passes, double passHalf, Isle[] isles, double shelf, double shelfReach, double motu) {
        this.kind = kind;
        this.x = x;
        this.z = z;
        this.reach = reach;
        this.seed = seed;
        this.ring = ring;
        this.half = half;
        this.ellipse = ellipse;
        this.cos = Math.cos(angle);
        this.sin = Math.sin(angle);
        this.lagoon = lagoon;
        this.passes = passes;
        this.passHalf = passHalf;
        this.isles = isles;
        this.shelf = shelf;
        this.shelfReach = shelfReach;
        this.motu = motu;
    }

    IslandGroup withMotu(double motu) {
        return new IslandGroup(this.kind, this.x, this.z, this.reach, this.seed, this.ring, this.half, this.ellipse, Math.atan2(this.sin, this.cos), this.lagoon, this.passes,
                this.passHalf, this.isles, this.shelf, this.shelfReach, motu);
    }

    static IslandGroup atoll(double x, double z, long seed, double ring, double half, double ellipse, double angle, double lagoon, double[] passes, double passHalf) {
        double reach = ring / ellipse * (1 + IslandField.RING_WOBBLE) + half * 1.25 + IslandField.REEF_REACH;
        return new IslandGroup(Kind.ATOLL, x, z, reach, seed, ring, half, ellipse, angle, lagoon, passes, passHalf, new Isle[0], 0, 0, 0);
    }

    static IslandGroup isles(Kind kind, double x, double z, long seed, Isle[] isles, double shelf, double shelfReach) {
        double reach = 0;
        for (Isle isle : isles) {
            reach = Math.max(reach, Math.hypot(isle.x() - x, isle.z() - z) + isle.radius() * (1 + IslandField.ISLE_WOBBLE) + shelfReach + IslandField.REEF_REACH);
        }
        return new IslandGroup(kind, x, z, reach, seed, 0, 0, 1, 0, 0, new double[0], 0, isles, shelf, shelfReach, 0);
    }

    public Kind kind() {
        return this.kind;
    }

    public double x() {
        return this.x;
    }

    public double z() {
        return this.z;
    }

    public double reach() {
        return this.reach;
    }

    public long seed() {
        return this.seed;
    }

    public double ring() {
        return this.ring;
    }

    public double half() {
        return this.half;
    }

    public double ellipse() {
        return this.ellipse;
    }

    public double lagoon() {
        return this.lagoon;
    }

    public int passCount() {
        return this.passes.length;
    }

    public Isle[] isles() {
        return this.isles.clone();
    }

    public boolean touches(double minX, double minZ, double maxX, double maxZ) {
        double dx = Math.max(Math.max(minX - this.x, 0), this.x - maxX);
        double dz = Math.max(Math.max(minZ - this.z, 0), this.z - maxZ);
        return dx * dx + dz * dz <= this.reach * this.reach;
    }
}

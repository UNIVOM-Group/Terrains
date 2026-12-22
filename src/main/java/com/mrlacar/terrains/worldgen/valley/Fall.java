package com.mrlacar.terrains.worldgen.valley;

public record Fall(int x, int z, int dx, int dz, int lip, int pool, int length, double phase, long seed) {
    static final double NOTCH_REACH = 84;
    static final double NOTCH_SLOPE = 0.2;
    static final double BROOK_RISE = 1.0 / 6;

    int along(int blockX, int blockZ) {
        return (blockX - this.x) * this.dz - (blockZ - this.z) * this.dx;
    }

    int behind(int blockX, int blockZ) {
        return -((blockX - this.x) * this.dx + (blockZ - this.z) * this.dz);
    }

    int bend(int behind) {
        if (behind <= 0) {
            return 0;
        }
        return (int) Math.round(2.6 * Math.min(1, behind / 10.0) * (Math.sin(behind / 8.0 + this.phase) - 0.6 * Math.sin(this.phase)));
    }

    int level(int behind) {
        return this.lip + (int) Math.floor(Math.max(0, Math.min(behind, this.length)) * BROOK_RISE);
    }
}

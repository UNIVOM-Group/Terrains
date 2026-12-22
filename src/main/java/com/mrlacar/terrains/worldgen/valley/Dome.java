package com.mrlacar.terrains.worldgen.valley;

record Dome(double x, double z, double radius, double base, double height) {
    double top(double px, double pz, double wobble) {
        double dx = px - this.x;
        double dz = pz - this.z;
        double q = Math.sqrt(dx * dx + dz * dz) / this.radius * (1 + wobble);
        return q >= 1 ? Double.NEGATIVE_INFINITY : this.base + this.height * Math.sqrt(1 - q * q);
    }
}

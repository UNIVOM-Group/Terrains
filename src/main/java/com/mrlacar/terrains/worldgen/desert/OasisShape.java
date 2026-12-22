package com.mrlacar.terrains.worldgen.desert;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

final class OasisShape {
    static final int OUTLINE = 48;
    static final double RELIEF_UNTIL = 1.45;
    static final double FAR = 9;
    static final double FLOOR = 64.7;
    static final double SHORE = 61.5;
    static final double SHORE_RUN = 2;
    static final float HOLLOW_MIN = 3.5f;
    static final float HOLLOW_MAX = 5f;
    static final float BIG_HOLLOW = 1.5f;
    static final double HUMMOCK = 8;
    static final double HUMMOCK_FROM = 0.04;
    static final double LEDGE = 2.6;
    static final double LEDGE_AT = 0.7;
    static final double LEDGE_WANDER = 0.16;
    static final double LEDGE_RUN = 2.2;
    static final double LEDGE_WIDTH = 4.5;
    static final double LEDGE_ACTIVE = 0.4;
    static final double DUNE = 2.8;
    private static final double[][] CANYON_LOBES = {{0.75, 0.58}, {-0.75, 0.58}, {1.3, 0.42}, {-1.3, 0.42}};
    private static final double OUTER = 2.2;
    private static final int OUTER_STEPS = 40;
    private static final int HALVINGS = 5;
    private static final double LIMIT_SPARE = 0.4;

    private record Lobe(double x, double z, double radius) {
    }

    private final double x;
    private final double z;
    private final float radius;
    private final Lobe[] lobes;
    private final boolean canyon;
    private final double[] phases = new double[4];
    private final double warp;
    private final double hollow;
    private final double raise;
    private final double[] outline = new double[OUTLINE];
    private final double reach;
    private final double limit;

    private OasisShape(double x, double z, float radius, List<Lobe> lobes, boolean canyon, RandomSource random, float hollow, double natural) {
        this.x = x;
        this.z = z;
        this.radius = radius;
        this.lobes = lobes.toArray(Lobe[]::new);
        this.canyon = canyon;
        for (int i = 0; i < this.phases.length; i++) {
            this.phases[i] = random.nextDouble() * Math.PI * 2;
        }
        this.warp = Mth.clamp(0.1 * radius, 2.5, 11);
        this.hollow = hollow;
        this.raise = hollow - Mth.clamp(natural - FLOOR, 0, hollow);
        double painted = 0;
        for (int i = 0; i < OUTLINE; i++) {
            this.outline[i] = outermost(angle(i), Oasis.BIOME_UNTIL);
            painted = Math.max(painted, outermost(angle(i), Oasis.PAINT_UNTIL));
        }
        this.reach = painted + 8;
        this.limit = this.reach + LIMIT_SPARE * radius;
    }

    static OasisShape draw(long seed, double x, double z, float radius, boolean big, @Nullable Canyon canyon, double natural) {
        RandomSource random = new XoroshiroRandomSource(seed ^ 0x6A09E667F3BCC909L, seed * 0x9E3779B97F4A7C15L + 0x3C6EF372L);
        List<Lobe> lobes = new ArrayList<>();
        lobes.add(new Lobe(x, z, (canyon != null ? 0.85 : 0.64) * radius));
        int count = canyon != null ? 0 : big ? 5 + random.nextInt(3) : 3 + random.nextInt(2);
        double first = random.nextDouble() * Math.PI * 2;
        for (int i = 0; i < count; i++) {
            double angle = first + (i + 0.7 * (random.nextDouble() - 0.5)) * Math.PI * 2 / count;
            double off = Mth.lerp(random.nextDouble(), 0.5, 0.82) * radius;
            double size = Mth.lerp(random.nextDouble(), 0.26, 0.42) * radius;
            lobes.add(new Lobe(x + Math.cos(angle) * off, z + Math.sin(angle) * off, size));
        }
        if (canyon != null) {
            for (double[] lobe : CANYON_LOBES) {
                double[] at = canyon.along(x, z, lobe[0] * radius);
                lobes.add(new Lobe(at[0], at[1], lobe[1] * radius));
            }
        }
        int islands = canyon != null ? 0 : big ? 2 + random.nextInt(2) : random.nextInt(2);
        for (int i = 0; i < islands; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double off = Mth.lerp(random.nextDouble(), 0.98, 1.12) * radius;
            lobes.add(new Lobe(x + Math.cos(angle) * off, z + Math.sin(angle) * off, Mth.lerp(random.nextDouble(), 0.13, 0.2) * radius));
        }
        float hollow = Mth.lerp(random.nextFloat(), HOLLOW_MIN, HOLLOW_MAX) + (big ? BIG_HOLLOW : 0);
        return new OasisShape(x, z, radius, lobes, canyon != null, random, hollow, natural);
    }

    static double angle(int index) {
        return index * Math.PI * 2 / OUTLINE;
    }

    private double outermost(double angle, double until) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double step = OUTER * this.radius / OUTER_STEPS;
        double inside = 0;
        double outside = OUTER * this.radius;
        for (int i = OUTER_STEPS - 1; i > 0; i--) {
            double r = i * step;
            if (lobed(this.x + cos * r, this.z + sin * r) <= until) {
                inside = r;
                outside = r + step;
                break;
            }
            outside = r;
        }
        for (int i = 0; i < HALVINGS; i++) {
            double r = 0.5 * (inside + outside);
            if (lobed(this.x + cos * r, this.z + sin * r) <= until) {
                inside = r;
            } else {
                outside = r;
            }
        }
        return inside;
    }

    double outline(int index) {
        return this.outline[index];
    }

    double across() {
        double sum = 0;
        for (double r : this.outline) {
            sum += r;
        }
        return 2 * sum / OUTLINE;
    }

    double reach() {
        return this.reach;
    }

    double limit() {
        return this.limit;
    }

    double rho(double px, double pz) {
        double dx = px - this.x;
        double dz = pz - this.z;
        return dx * dx + dz * dz > this.limit * this.limit ? FAR : lobed(px, pz);
    }

    private double lobed(double px, double pz) {
        double long1 = 0.95 * this.radius;
        double long2 = 0.37 * this.radius;
        double qx = px + this.warp * (Math.sin(pz / long1 * Math.PI + this.phases[0]) + 0.5 * Math.sin((px + pz) / long2 * Math.PI + this.phases[1]));
        double qz = pz + this.warp * (Math.sin(px / long1 * Math.PI + this.phases[2]) + 0.5 * Math.sin((px - pz) / long2 * Math.PI + this.phases[3]));
        double sum = 0;
        for (Lobe lobe : this.lobes) {
            double dx = qx - lobe.x();
            double dz = qz - lobe.z();
            double share = Math.max(1.0e-4, (dx * dx + dz * dz) / (lobe.radius() * lobe.radius()));
            sum += 1 / (share * share);
        }
        return 1 / Math.sqrt(Math.sqrt(sum));
    }

    private static double smooth(double t) {
        double c = Mth.clamp(t, 0, 1);
        return c * c * (3 - 2 * c);
    }

    private static double ledgeLine(NormalNoise noise, double px, double pz) {
        return LEDGE_AT + LEDGE_WANDER * DesertField.noise(noise, px, pz, 46, 63);
    }

    private static double ledgeActive(NormalNoise noise, double px, double pz) {
        return smooth((DesertField.noise(noise, px, pz, 38, 65) + 0.03) / 0.15);
    }

    double ledge(NormalNoise noise, double px, double pz, double rho) {
        if (this.canyon) {
            return 0;
        }
        double past = (rho - ledgeLine(noise, px, pz)) * this.radius;
        if (past < 0 || past > LEDGE_WIDTH) {
            return 0;
        }
        double active = ledgeActive(noise, px, pz);
        return active < LEDGE_ACTIVE ? 0 : active * (1 - past / LEDGE_WIDTH);
    }

    double surface(NormalNoise noise, double px, double pz, double natural) {
        double rho = rho(px, pz);
        if (rho >= RELIEF_UNTIL) {
            return natural;
        }
        double edge = 1 - smooth((rho - 1) / (RELIEF_UNTIL - 1));
        double relief = this.raise * edge - this.hollow * (1 - smooth((rho - 0.15) / 0.75));
        relief += HUMMOCK * Math.max(0, DesertField.noise(noise, px, pz, 26, 61) - HUMMOCK_FROM) * edge;
        if (!this.canyon) {
            double line = ledgeLine(noise, px, pz);
            if (rho > line - 0.1 && rho < line + 0.42) {
                relief += LEDGE * ledgeActive(noise, px, pz) * smooth((rho - line) * this.radius / LEDGE_RUN + 0.5) * (1 - smooth((rho - line - 0.12) / 0.3));
            }
            if (rho > 0.9) {
                relief += DUNE * smooth((rho - 0.9) / 0.16) * (1 - smooth((rho - 1.1) / (RELIEF_UNTIL - 1.1)))
                        * Mth.clamp(0.5 + 1.4 * DesertField.noise(noise, px, pz, 52, 67), 0, 1.2);
            }
        }
        relief *= smooth((natural - SHORE) / SHORE_RUN);
        return Math.max(natural + relief, Math.min(natural, FLOOR));
    }
}

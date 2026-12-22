package com.mrlacar.terrains.worldgen.volcano;

import com.mrlacar.terrains.worldgen.TerrainShape;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoublePredicate;
import java.util.function.DoubleSupplier;

public final class VolcanoMesa {
    public static final float WIDTH_MIN = 96f;
    public static final float WIDTH_MAX = 154f;
    public static final float HEIGHT_MIN = 43f;
    public static final float HEIGHT_MAX = 62f;
    public static final int STEP = 8;
    public static final double SPRING_SHARE_MIN = 0.175;
    public static final double SPRING_SHARE_MAX = 0.225;
    public static final int TERRACE_HEIGHT = 4;
    public static final int NONE = Integer.MIN_VALUE;
    public static final int BOTTOM = Integer.MAX_VALUE;
    static final double MAIN_LOBE = 0.42;
    static final double SKIRT = 62;
    static final double RAMP = 0.625;
    static final double FAN_HALF = 0.42;
    static final double FAN_EDGE = 0.16;
    static final double FAN_SOLID = 0.85;
    static final double TIER_EDGE = 5;
    static final double RELIEF = 1.6;
    static final double BLEND = 16;
    static final double WOBBLE = 14;
    static final double[] CLIFF_AT = {0, 5.5, 11, 16.5, 20};
    static final double[] CLIFF = {1, 0.75, 0.68, 0.42, 0.37};
    static final double TALUS_END = 60;
    static final double TALUS_POWER = 1.8;
    static final double BIOME_EDGE = 18;
    static final double BIOME_FAN = 66;
    static final double SPRINGS_OFF_EDGE = 6;
    static final double SPRINGS_OFF_STEP = 5;
    static final double SPRINGS_FADE = 9;
    static final int TERRACES_ABOVE_LAND = 6;
    private static final double SIBLING_APART = 36;
    private static final double BROOK_CLEAR = 4.5;
    private static final double LEAST_SPRINGS = 0.05;
    private static final int SAMPLE = 2;
    private static final double CELL_LOW = 4;
    private static final double CELL_HIGH = 6.5;

    record Lobe(double x, double z, double radius) {
        double edge(double px, double pz) {
            double dx = px - this.x;
            double dz = pz - this.z;
            return Math.sqrt(dx * dx + dz * dz) - this.radius;
        }
    }

    public record Springs(double threshold, int area, int water) {
    }

    private final Lobe main;
    private final List<Lobe> sides;
    private final float width;
    private final double top;
    private final double land;
    private final float[] fans;
    private final double springShare;
    private final long seed;
    private final double reach;
    private volatile Springs springs;
    private List<VolcanoMesa> siblings = List.of();
    private volatile MesaLayout layout;
    private volatile MesaDetails details;

    private VolcanoMesa(Lobe main, List<Lobe> sides, float width, double top, double land, float[] fans, double springShare, long seed) {
        this.main = main;
        this.sides = List.copyOf(sides);
        this.width = width;
        this.top = top;
        this.land = land;
        this.fans = fans;
        this.springShare = springShare;
        this.seed = seed;
        double far = main.radius();
        for (Lobe lobe : sides) {
            far = Math.max(far, Math.hypot(lobe.x() - main.x(), lobe.z() - main.z()) + lobe.radius());
        }
        this.reach = far + WOBBLE + (fans.length > 0 ? HEIGHT_MAX * 1.35 / RAMP : SKIRT);
    }

    static final class Plan {
        private static final int FAN_TRIES = 12;
        private final Lobe main;
        private final List<Lobe> sides;
        private final float width;
        private final float height;
        private final List<Float> fanAngles;
        private final int fansWanted;
        private final double springShare;
        private final long seed;

        Plan(double x, double z, float width, double away, long seed) {
            RandomSource random = new XoroshiroRandomSource(seed, seed * 0x9E3779B97F4A7C15L + 0x3E5A5EEDL);
            this.seed = seed;
            this.width = width;
            this.main = new Lobe(x, z, MAIN_LOBE * width);
            this.sides = new ArrayList<>(2);
            float first = random.nextFloat() * Mth.TWO_PI;
            this.sides.add(lobe(x, z, first, 0.29 * width, 0.3 * width));
            boolean second = random.nextFloat() < 0.6f;
            float turn = first + Mth.PI + (random.nextFloat() - 0.5f) * 1.8f;
            if (second) {
                this.sides.add(lobe(x, z, turn, 0.26 * width, Mth.lerp(random.nextFloat(), 0.22, 0.28) * width));
            }
            this.height = Mth.lerp(random.nextFloat(), HEIGHT_MIN, HEIGHT_MAX);
            this.springShare = Mth.lerp(random.nextFloat(), SPRING_SHARE_MIN, SPRING_SHARE_MAX);
            this.fansWanted = 1 + random.nextInt(2);
            this.fanAngles = new ArrayList<>(FAN_TRIES);
            for (int i = 0; i < 4 * FAN_TRIES && this.fanAngles.size() < FAN_TRIES; i++) {
                float fan = (float) (away + (random.nextFloat() - 0.5f) * 5f);
                if (apart(fan, first) > 1.15 && (!second || apart(fan, turn) > 1.1)) {
                    this.fanAngles.add(fan);
                }
            }
        }

        double x() {
            return this.main.x();
        }

        double z() {
            return this.main.z();
        }

        float width() {
            return this.width;
        }

        double edge(double x, double z) {
            return join(this.main.edge(x, z), nearest(this.sides, x, z));
        }

        float[] fans(DoublePredicate clear) {
            float[] fans = new float[this.fansWanted];
            int count = 0;
            for (int i = 0; i < this.fanAngles.size() && count < fans.length; i++) {
                float fan = this.fanAngles.get(i);
                if ((count == 0 || apart(fan, fans[0]) > 1.5) && clear.test(fan)) {
                    fans[count++] = fan;
                }
            }
            return Arrays.copyOf(fans, count);
        }

        VolcanoMesa build(double land, double highest, float[] fans) {
            double wished = land + this.height;
            double cell = Math.floor(wished / 8) * 8;
            return new VolcanoMesa(this.main, this.sides, this.width, cell + Mth.clamp(wished - cell, CELL_LOW, CELL_HIGH), highest, fans, this.springShare, this.seed);
        }

        private static Lobe lobe(double x, double z, double angle, double offset, double radius) {
            return new Lobe(x + Math.cos(angle) * offset, z + Math.sin(angle) * offset, radius);
        }
    }

    private static double apart(double a, double b) {
        return Math.abs(Mth.wrapDegrees(Math.toDegrees(a - b))) * Mth.DEG_TO_RAD;
    }

    public double x() {
        return this.main.x();
    }

    public double z() {
        return this.main.z();
    }

    public float width() {
        return this.width;
    }

    public double top() {
        return this.top;
    }

    public double land() {
        return this.land;
    }

    public double reach() {
        return this.reach;
    }

    public float[] fans() {
        return this.fans;
    }

    long seed() {
        return this.seed;
    }

    void among(List<VolcanoMesa> all) {
        this.siblings = all.stream().filter(other -> other != this).toList();
    }

    boolean bySibling(NormalNoise noise, double x, double z) {
        for (VolcanoMesa other : this.siblings) {
            double reach = 0.8 * other.width + SIBLING_APART;
            double dx = x - other.x();
            double dz = z - other.z();
            if (dx * dx + dz * dz < reach * reach && (other.fan(x, z) > 0 || other.edge(noise, x, z) < SIBLING_APART)) {
                return true;
            }
        }
        return false;
    }

    public MesaLayout layout(NormalNoise noise) {
        MesaLayout known = this.layout;
        if (known == null) {
            known = MesaLayout.plan(this, noise);
            this.layout = known;
        }
        return known;
    }

    public MesaDetails details(VolcanoField field, NormalNoise noise) {
        MesaDetails known = this.details;
        if (known == null) {
            known = MesaDetails.plan(this, field, noise);
            this.details = known;
        }
        return known;
    }

    public int level() {
        return Mth.ceil(TerrainShape.surfaceFor(this.top)) - 1;
    }

    public int lowerLevel() {
        return Mth.ceil(TerrainShape.surfaceFor(this.top - STEP)) - 1;
    }

    public int terraceLevel(int index) {
        return level() - TERRACE_HEIGHT * Math.max(0, index) - TERRACE_HEIGHT / 2;
    }

    public boolean touches(ChunkPos chunk) {
        double nearestX = Mth.clamp(this.main.x(), chunk.getMinBlockX(), chunk.getMaxBlockX());
        double nearestZ = Mth.clamp(this.main.z(), chunk.getMinBlockZ(), chunk.getMaxBlockZ());
        double dx = nearestX - this.main.x();
        double dz = nearestZ - this.main.z();
        return dx * dx + dz * dz < this.reach * this.reach;
    }

    public boolean reaches(double x, double z) {
        double dx = x - this.main.x();
        double dz = z - this.main.z();
        return dx * dx + dz * dz < this.reach * this.reach;
    }

    private static double wobble(NormalNoise noise, double x, double z) {
        return 10 * noise.getValue(x * 0.72, 4100.0, z * 0.72) + 4 * noise.getValue(x * 2.1, 4250.0, z * 2.1);
    }

    private static double nearest(List<Lobe> lobes, double x, double z) {
        double nearest = Double.MAX_VALUE;
        for (Lobe lobe : lobes) {
            nearest = Math.min(nearest, lobe.edge(x, z));
        }
        return nearest;
    }

    private double side(double x, double z) {
        return nearest(this.sides, x, z);
    }

    boolean clearOf(double x, double z, float width) {
        double dx = x - this.main.x();
        double dz = z - this.main.z();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance < 0.55 * (this.width + width) + VolcanoField.MESAS_APART) {
            return false;
        }
        if (distance < this.reach + 0.6 * width) {
            double angle = Math.atan2(dz, dx);
            for (float fan : this.fans) {
                if (apart(angle, fan) < VolcanoField.MESA_FAN_CLEAR) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double join(double a, double b) {
        double h = Math.max(BLEND - Math.abs(a - b), 0) / BLEND;
        return Math.min(a, b) - h * h * BLEND / 4;
    }

    public double edge(NormalNoise noise, double x, double z) {
        return join(this.main.edge(x, z), side(x, z)) + wobble(noise, x, z);
    }

    double mainEdge(NormalNoise noise, double x, double z) {
        return this.main.edge(x, z) + wobble(noise, x, z);
    }

    double fan(double x, double z) {
        double angle = Math.atan2(z - this.main.z(), x - this.main.x());
        double most = 0;
        for (float fan : this.fans) {
            most = Math.max(most, 1 - Volcano.smoothstep((apart(angle, fan) - FAN_HALF) / FAN_EDGE));
        }
        return most;
    }

    double raise(NormalNoise noise, double x, double z, double natural, DoubleSupplier open) {
        if (!reaches(x, z)) {
            return 0;
        }
        double wobble = wobble(noise, x, z);
        double m = this.main.edge(x, z) + wobble;
        double s = side(x, z) + wobble;
        double edge = join(m, s);
        double relief = RELIEF * noise.getValue(x * 1.3, 4400.0, z * 1.3);
        double level = natural;
        if (edge < SKIRT) {
            double tier = this.top - STEP * Volcano.smoothstep(Math.min(m, m - s) / TIER_EDGE) + relief;
            double jagged = edge <= 0 ? edge : edge + 5 * noise.getValue(x * 1.45, 4550.0, z * 1.45) * Math.min(1, edge / 4);
            double ground = TerrainShape.surfaceFor(natural);
            level = TerrainShape.baseFor(ground + cliff(jagged) * (TerrainShape.surfaceFor(tier) - ground));
        }
        double fan = fan(x, z);
        if (fan > 0) {
            double ramp = m <= 0 ? this.top + relief : TerrainShape.baseFor(TerrainShape.surfaceFor(this.top) - RAMP * m);
            level = Math.max(level, Mth.lerp(fan, level, Math.max(natural, ramp)));
        }
        return level <= natural ? 0 : (level - natural) * open.getAsDouble();
    }

    private static double cliff(double d) {
        if (d <= 0) {
            return 1;
        }
        for (int i = 1; i < CLIFF_AT.length; i++) {
            if (d < CLIFF_AT[i]) {
                return Mth.lerp((d - CLIFF_AT[i - 1]) / (CLIFF_AT[i] - CLIFF_AT[i - 1]), CLIFF[i - 1], CLIFF[i]);
            }
        }
        int last = CLIFF_AT.length - 1;
        double t = (d - CLIFF_AT[last]) / (TALUS_END - CLIFF_AT[last]);
        return t >= 1 ? 0 : CLIFF[last] * Math.pow(1 - t, TALUS_POWER);
    }

    double strength(NormalNoise noise, double x, double z) {
        if (!reaches(x, z)) {
            return 0;
        }
        double wobble = wobble(noise, x, z);
        double m = this.main.edge(x, z) + wobble;
        double edge = join(m, side(x, z) + wobble);
        double strength = 1 - Volcano.smoothstep((edge - 24) / 22);
        double fan = fan(x, z);
        return fan <= 0 ? strength : Math.max(strength, fan * (1 - Volcano.smoothstep((m - 74) / 24)));
    }

    public boolean inBiome(NormalNoise noise, double x, double z) {
        if (!reaches(x, z)) {
            return false;
        }
        double wobble = wobble(noise, x, z);
        double m = this.main.edge(x, z) + wobble;
        return join(m, side(x, z) + wobble) <= BIOME_EDGE || m <= BIOME_FAN && fan(x, z) >= 0.5 || layout(noise).byBrook(x, z);
    }

    public double spring(NormalNoise noise, double x, double z) {
        double wobble = wobble(noise, x, z);
        double m = this.main.edge(x, z) + wobble;
        double s = side(x, z) + wobble;
        double edge = join(m, s);
        if (edge > -SPRINGS_OFF_EDGE) {
            return -Double.MAX_VALUE;
        }
        double room = -edge - SPRINGS_OFF_EDGE;
        if (m > -SPRINGS_OFF_STEP) {
            if (m < TIER_EDGE + SPRINGS_OFF_STEP) {
                return -Double.MAX_VALUE;
            }
            room = Math.min(room, m - TIER_EDGE - SPRINGS_OFF_STEP);
        } else {
            room = Math.min(room, -m - SPRINGS_OFF_STEP);
        }
        MesaLayout.Grand grand = layout(noise).grand();
        if (grand != null) {
            double beyond = Math.hypot(x - grand.x(), z - grand.z()) - MesaLayout.GRAND_RINGS * grand.radius();
            if (beyond < 0) {
                return -Double.MAX_VALUE;
            }
            room = Math.min(room, beyond);
        }
        for (MesaLayout.Brook brook : layout(noise).brooks()) {
            if (brook.within(x, z, x, z, BROOK_CLEAR + SPRINGS_FADE)) {
                double beyond = brook.distance(x, z, BROOK_CLEAR + SPRINGS_FADE) - BROOK_CLEAR;
                if (beyond < 0) {
                    return -Double.MAX_VALUE;
                }
                room = Math.min(room, beyond);
            }
        }
        double value = noise.getValue(x * 1.15, 4700.0, z * 1.15) + 0.3 * noise.getValue(x * 3.3, 4850.0, z * 3.3);
        return value - 0.8 * (1 - Volcano.smoothstep(room / SPRINGS_FADE));
    }

    double warmth(NormalNoise noise, double x, double z) {
        double value = spring(noise, x, z) - springs(noise).threshold();
        MesaLayout layout = layout(noise);
        MesaLayout.Grand grand = layout.grand();
        if (grand != null) {
            value = Math.max(value, 0.5 * (1 - grand.share(noise, x, z)));
        }
        for (MesaLayout.Brook brook : layout.brooks()) {
            if (brook.within(x, z, x, z, 8)) {
                value = Math.max(value, 0.06 * (1.6 - brook.distance(x, z, 20)));
            }
        }
        return value;
    }

    public boolean onUpperTier(NormalNoise noise, double x, double z) {
        return this.main.edge(x, z) + wobble(noise, x, z) < TIER_EDGE;
    }

    public Springs springs(NormalNoise noise) {
        Springs known = this.springs;
        if (known == null) {
            known = measureSprings(noise);
            this.springs = known;
        }
        return known;
    }

    private Springs measureSprings(NormalNoise noise) {
        int span = Mth.ceil(this.width) + 8;
        int count = 2 * span / SAMPLE + 1;
        double[] values = new double[count * count];
        int found = 0;
        int area = 0;
        for (int j = 0; j < count; j++) {
            for (int i = 0; i < count; i++) {
                double x = this.main.x() - span + i * SAMPLE;
                double z = this.main.z() - span + j * SAMPLE;
                if (edge(noise, x, z) >= 0) {
                    continue;
                }
                area++;
                double value = spring(noise, x, z);
                if (value > -10) {
                    values[found++] = value;
                }
            }
        }
        double[] sorted = Arrays.copyOf(values, found);
        Arrays.sort(sorted);
        MesaLayout.Grand grand = layout(noise).grand();
        double taken = grand == null ? 0 : 0.95 * Math.PI * grand.radius() * grand.radius() / (SAMPLE * SAMPLE);
        for (MesaLayout.Brook brook : layout(noise).brooks()) {
            for (int i = 0; i < brook.count && brook.edge[i] < 0; i++) {
                taken += MesaLayout.BROOK_WATER / (SAMPLE * SAMPLE);
            }
        }
        int wanted = Math.min(found, (int) Math.round(Math.max(LEAST_SPRINGS * area, this.springShare * area - taken)));
        double threshold = wanted == 0 ? Double.MAX_VALUE : sorted[found - wanted];
        return new Springs(threshold, area * SAMPLE * SAMPLE, wanted * SAMPLE * SAMPLE);
    }

    public int terrace(NormalNoise noise, double x, double z) {
        if (this.fans.length == 0 || fan(x, z) < FAN_SOLID) {
            return NONE;
        }
        double m = this.main.edge(x, z) + wobble(noise, x, z);
        if (m < -2) {
            return NONE;
        }
        if (m < 0) {
            return -1;
        }
        double drop = RAMP * m + 1.1 * noise.getValue(x * 3.1, 5000.0, z * 3.1);
        if (level() - drop < TerrainShape.surfaceFor(this.land) + TERRACES_ABOVE_LAND) {
            return BOTTOM;
        }
        return Math.max(0, Mth.floor(drop / TERRACE_HEIGHT));
    }

    public boolean dryTerrace(NormalNoise noise, double x, double z) {
        return noise.getValue(x * 2.6, 5150.0, z * 2.6) > 0.4;
    }
}

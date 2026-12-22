package com.mrlacar.terrains.worldgen.painted;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.ColumnMemo;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.landform.CellCache;
import com.mrlacar.terrains.worldgen.landform.Landform;
import com.mrlacar.terrains.worldgen.landform.LandformField;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

public final class PaintedField extends LandformField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("painted_hills"));
    public static final List<String> INPUTS = List.of("strength", "land", "rivers");
    public static final List<Landform.Output> OUTPUTS = List.of(new Landform.Output("lift", -2, 2), new Landform.Output("kind", 0, 2));
    private static final int STRENGTH = 0;
    private static final int LAND = 1;
    private static final int RIVERS = 2;
    private static final int LIFT = 0;

    private static final double OCTAVE = 32;
    private static final double PAN = 67.6;
    private static final double PAN_MORE = 5;
    private static final double HILL = 37;
    private static final double HILL_MORE = 14;
    private static final double DOME_LENGTH = 104;
    private static final double GULLY = 0.42;
    private static final double RILL_LENGTH = 30;
    private static final double RILL = 4.5;
    private static final double ZONE_LENGTH = 420;
    private static final double ZONE_FROM = 0.06;
    private static final double ZONE_FULL = 0.17;
    public static final double HOODOOS = 0.55;
    private static final double CAP = 19;
    private static final double CAP_MORE = 18;

    public static final int CELL = 10;
    static final double TALLEST = 34;
    private static final double SHORTEST = 5;
    private static final double SKIPPED = 0.18;
    private static final double CLEARINGS = 80;
    private static final double CLEARED = 0.62;
    private static final double BROKEN = 0.3;
    private static final double STRENGTH_MIN = 0.85;
    private static final long SALT = 0x686F6F646F6FL;

    public record Hoodoo(double x, double z, double radius, double top, double foot, double cos, double sin, double stretch, int kind) {
        double share(double px, double pz) {
            double dx = px - this.x;
            double dz = pz - this.z;
            double a = (dx * this.cos + dz * this.sin) / this.stretch;
            double b = dz * this.cos - dx * this.sin;
            return Math.sqrt(a * a + b * b);
        }
    }

    private final CellCache<Optional<Hoodoo>> hoodoos = new CellCache<>(MAX_CELLS);

    public PaintedField(NormalNoise noise, DensityFunction[] inputs) {
        super(noise, inputs);
    }

    @Nullable
    public static PaintedField find(RandomState random) {
        return (PaintedField) Landform.PAINTED_HILLS.find(random);
    }

    private double noise(double x, double z, double length, double channel) {
        NormalNoise noise = noise();
        return noise == null ? 0 : noise.getValue(x * OCTAVE / length, channel, z * OCTAVE / length);
    }

    public double zone(double x, double z) {
        return smooth(ZONE_FROM, ZONE_FULL, noise(x, z, ZONE_LENGTH, 10) + 0.12 * noise(x, z, 70, 20));
    }

    double pan(double x, double z) {
        return PAN + PAN_MORE * noise(x, z, 300, 30);
    }

    private double hills(double x, double z, double pan) {
        double big = smooth(-0.2, 0.2, noise(x, z, 250, 40));
        double gully = Math.abs(noise(x, z, DOME_LENGTH, 50)) / GULLY;
        double dome = gully / Math.sqrt(1 + gully * gully);
        double rill = 1 - Math.min(1, Math.abs(noise(x, z, RILL_LENGTH, 60)) / 0.22);
        double hill = (HILL + HILL_MORE * noise(x, z, 170, 130)) * big * dome;
        return pan + hill - RILL * rill * smooth(3, 14, hill);
    }

    private double floor(double x, double z, double pan) {
        return pan + 1.5 + 2.5 * noise(x, z, 64, 70);
    }

    double ground(double x, double z) {
        double pan = pan(x, z);
        double zone = zone(x, z);
        return zone <= 0 ? hills(x, z, pan) : zone >= 1 ? floor(x, z, pan) : Mth.lerp(zone, hills(x, z, pan), floor(x, z, pan));
    }

    double cap(double x, double z) {
        return pan(x, z) + CAP + CAP_MORE * noise(x, z, 130, 80);
    }

    public double dip(double x, double z) {
        return 20 * noise(x, z, 330, 90) + 1.6 * noise(x, z, 24, 100);
    }

    @Override
    public double value(int output, int x, int y, int z) {
        if (output != LIFT) {
            return zone(x, z) > HOODOOS ? 2 : 1;
        }
        Points points = points();
        ColumnMemo.Column point = points.point(x, z);
        double strength = points.value(STRENGTH, point);
        if (strength <= 0) {
            return 0;
        }
        strength *= smooth(-0.8, -0.45, points.value(RIVERS, point));
        if (strength <= 0) {
            return 0;
        }
        double base = 128 * (1 + points.value(LAND, point));
        return TerrainShape.liftTowards(base, ground(x, z), strength);
    }

    @Nullable
    public Hoodoo hoodoo(int cellX, int cellZ) {
        return this.hoodoos.get(cell(cellX, cellZ), () -> Optional.ofNullable(plan(cellX, cellZ))).orElse(null);
    }

    @Nullable
    private Hoodoo plan(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        double middleX = (cellX + 0.5) * CELL;
        double middleZ = (cellZ + 0.5) * CELL;
        double zone = zone(middleX, middleZ);
        if (zone < HOODOOS) {
            return null;
        }
        RandomSource random = random(noise, cellX, cellZ, SALT);
        if (random.nextDouble() < SKIPPED + CLEARED * smooth(0.02, 0.3, noise(middleX, middleZ, CLEARINGS, 110))) {
            return null;
        }
        double x = middleX + CELL * 0.62 * (random.nextDouble() - 0.5);
        double z = middleZ + CELL * 0.62 * (random.nextDouble() - 0.5);
        Points points = points();
        ColumnMemo.Column point = points.point(x, z);
        if (points.value(STRENGTH, point) < STRENGTH_MIN || points.value(RIVERS, point) < -0.5) {
            return null;
        }
        double foot = ground(x, z);
        double high = (cap(x, z) - foot) * smooth(HOODOOS - 0.2, 0.95, zone);
        high *= random.nextDouble() < BROKEN ? 0.3 + 0.4 * random.nextDouble() : 0.82 + 0.26 * random.nextDouble();
        if (high < SHORTEST) {
            return null;
        }
        high = Math.min(high, TALLEST);
        double angle = 5 * noise(x, z, 360, 120);
        double radius = 1.35 + 0.9 * random.nextDouble() + 0.022 * high;
        return new Hoodoo(x, z, radius, foot + high, foot, Math.cos(angle), Math.sin(angle), 1 + 1.1 * random.nextDouble() * random.nextDouble(), random.nextInt(8));
    }
}

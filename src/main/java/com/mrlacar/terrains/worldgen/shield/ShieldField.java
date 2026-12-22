package com.mrlacar.terrains.worldgen.shield;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.ColumnMemo;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.landform.Landform;
import com.mrlacar.terrains.worldgen.landform.LandformField;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.List;

public final class ShieldField extends LandformField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("lake_shield"));
    public static final List<String> INPUTS = List.of("strength", "land", "rivers");
    public static final List<Landform.Output> OUTPUTS = List.of(new Landform.Output("lift", -2, 2));
    private static final int STRENGTH = 0;
    private static final int LAND = 1;
    private static final int RIVERS = 2;

    private static final double OCTAVE = 32;
    private static final double LAKE_LONG = 200;
    private static final double LAKE_WIDE = 84;
    private static final double LAKE_FROM = 0.31;
    private static final double LAKE_SPAN = 0.36;
    private static final double[][] LAKE_BED = {{0, 65.2}, {0.06, 63.3}, {0.11, 61.2}, {0.28, 59}, {0.6, 55.5}, {1, 52}};
    private static final double ROCK_LONG = 112;
    private static final double ROCK_WIDE = 46;
    public static final double ROCK_FROM = 0.27;
    private static final double[][] ROCK_RISE = {{0, 0}, {0.08, 1.5}, {0.2, 5}, {0.4, 10}, {0.75, 14}};
    private static final double ISLET = 1.5;
    private static final double PLAIN = 65.5;
    private static final double RELIEF = 0.9;

    @Nullable
    private volatile double[] heading;

    public ShieldField(NormalNoise noise, DensityFunction[] inputs) {
        super(noise, inputs);
    }

    @Nullable
    public static ShieldField find(RandomState random) {
        return (ShieldField) Landform.LAKE_SHIELD.find(random);
    }

    private double[] heading(NormalNoise noise) {
        double[] known = this.heading;
        if (known == null) {
            double angle = 4.5 * noise.getValue(0.37, 5000.5, 0.61);
            known = new double[]{Math.cos(angle), Math.sin(angle)};
            this.heading = known;
        }
        return known;
    }

    private double stretched(int x, int z, double length, double width, double channel) {
        NormalNoise noise = noise();
        if (noise == null) {
            return 0;
        }
        double[] heading = heading(noise);
        double u = x * heading[0] + z * heading[1];
        double v = z * heading[0] - x * heading[1];
        return noise.getValue(u * OCTAVE / length, channel, v * OCTAVE / width);
    }

    public double lake(int x, int z) {
        return (stretched(x, z, LAKE_LONG, LAKE_WIDE, 10) - LAKE_FROM) / LAKE_SPAN;
    }

    public double rock(int x, int z) {
        return stretched(x, z, ROCK_LONG, ROCK_WIDE, 40) + 0.25 * stretched(x, z, 40, 18, 60) - ROCK_FROM;
    }

    public double stripes(int x, int z) {
        return stretched(x, z, 60, 7, 80);
    }

    static double along(double[][] curve, double at) {
        if (at <= curve[0][0]) {
            return curve[0][1];
        }
        for (int i = 1; i < curve.length; i++) {
            if (at < curve[i][0]) {
                return Mth.lerp((at - curve[i - 1][0]) / (curve[i][0] - curve[i - 1][0]), curve[i - 1][1], curve[i][1]);
            }
        }
        return curve[curve.length - 1][1];
    }

    @Override
    public double value(int output, int x, int y, int z) {
        Points points = points();
        ColumnMemo.Column point = points.point(x, z);
        double strength = points.value(STRENGTH, point);
        if (strength <= 0) {
            return 0;
        }
        strength *= smooth(-0.78, -0.4, points.value(RIVERS, point));
        NormalNoise noise = noise();
        if (strength <= 0 || noise == null) {
            return 0;
        }
        double base = 128 * (1 + points.value(LAND, point));
        double lake = lake(x, z);
        double rise = along(ROCK_RISE, rock(x, z));
        double plain = PLAIN + RELIEF * noise.getValue(x * 0.36, 100, z * 0.36);
        double target = lake > 0 ? Math.min(plain, along(LAKE_BED, lake)) + ISLET * rise : plain + rise;
        return TerrainShape.liftTowards(base, target, strength);
    }
}

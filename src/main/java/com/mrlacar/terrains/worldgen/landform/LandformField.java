package com.mrlacar.terrains.worldgen.landform;

import com.mrlacar.terrains.worldgen.ColumnMemo;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;

public abstract class LandformField {
    public static final int MAX_CELLS = 4096;

    private final WeakReference<NormalNoise> noise;
    private final DensityFunction[] inputs;
    @Nullable
    private volatile Points points;

    protected LandformField(NormalNoise noise, DensityFunction[] inputs) {
        this.noise = new WeakReference<>(noise);
        this.inputs = inputs;
    }

    @Nullable
    public final NormalNoise noise() {
        return this.noise.get();
    }

    public abstract double value(int output, int x, int y, int z);

    public final Points points() {
        Points wired = this.points;
        if (wired == null) {
            synchronized (this) {
                wired = this.points;
                if (wired == null) {
                    wired = Points.wire(this.inputs);
                    this.points = wired;
                }
            }
        }
        return wired;
    }

    public static Long cell(int cellX, int cellZ) {
        return HashCommon.mix(((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL));
    }

    public static RandomSource random(NormalNoise noise, int cellX, int cellZ, long salt) {
        double value = noise.getValue(cellX * 4099.0 + 0.37, -777.0 + (salt & 63), cellZ * 4111.0 + 0.61);
        long bits = Double.doubleToLongBits(value) * 0x9E3779B97F4A7C15L;
        bits ^= cellX * 0x632BE59BD9B4E019L;
        bits ^= (long) cellZ * 0x85157AF5L + 0x5DEECE66DL;
        bits ^= salt;
        return new XoroshiroRandomSource(bits, bits ^ 0xD1B54A32D192ED03L);
    }

    public static double smooth(double from, double to, double value) {
        double t = Mth.clamp((value - from) / (to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }

    public static final class Points {
        private final DensityFunction[] functions;
        private final int slots;

        private Points(DensityFunction[] functions, int slots) {
            this.functions = functions;
            this.slots = slots;
        }

        private static Points wire(DensityFunction[] inputs) {
            ColumnMemo memo = new ColumnMemo();
            DensityFunction[] wired = new DensityFunction[inputs.length];
            for (int i = 0; i < wired.length; i++) {
                wired[i] = inputs[i].mapAll(memo);
            }
            return new Points(wired, memo.slots());
        }

        public ColumnMemo.Column point(double x, double z) {
            return new ColumnMemo.Column(Mth.floor(x), Mth.floor(z), this.slots);
        }

        public double value(int input, ColumnMemo.Column point) {
            return this.functions[input].compute(point);
        }
    }
}

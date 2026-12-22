package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

public final class CaveParam implements DensityFunction {
    public static final int LAYER_BLEND = 8;
    public static final double DEPTH_RAMP = 0.1;

    private static final MapCodec<CaveParam> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("column").forGetter(f -> f.column),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("depth").forGetter(f -> f.depth),
            Codec.DOUBLE.fieldOf("default").forGetter(f -> f.fallback),
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.DOUBLE).optionalFieldOf("values", Map.of()).forGetter(f -> f.values)
    ).apply(instance, CaveParam::new));
    public static final KeyDispatchDataCodec<CaveParam> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    private final DensityFunction column;
    private final DensityFunction depth;
    private final double fallback;
    private final Map<ResourceLocation, Double> values;
    private final CaveTable table;
    private final double[] byIndex;
    private final boolean neutral;
    private final double min;
    private final double max;
    private int hash;

    public CaveParam(DensityFunction column, DensityFunction depth, double fallback, Map<ResourceLocation, Double> values) {
        this.column = column;
        this.depth = depth;
        this.fallback = fallback;
        this.values = Map.copyOf(values);
        this.table = CaveTable.get();
        this.byIndex = new double[table.biomes().size() + 1];
        Arrays.fill(byIndex, fallback);
        double low = fallback;
        double high = fallback;
        boolean same = true;
        for (Map.Entry<ResourceLocation, Double> entry : this.values.entrySet()) {
            int index = table.index(ResourceKey.create(Registries.BIOME, entry.getKey()));
            if (index == 0) {
                throw new IllegalStateException("terrains:cave_param: " + entry.getKey() + " is not a cave biome of the cave table");
            }
            double value = entry.getValue();
            byIndex[index] = value;
            low = Math.min(low, value);
            high = Math.max(high, value);
            same &= value == fallback;
        }
        this.neutral = same;
        this.min = low;
        this.max = high;
    }

    public double fallback() {
        return fallback;
    }

    @Override
    public double compute(FunctionContext context) {
        if (neutral) {
            return fallback;
        }
        double ramp = (depth.compute(context) - table.minDepth()) / DEPTH_RAMP;
        if (ramp <= 0.0) {
            return fallback;
        }
        double code = column.compute(context);
        int packed = (int) code;
        if (packed == 0) {
            return fallback;
        }
        double weight = CaveColumn.fade(code) * Math.min(ramp, 1.0);
        if (weight <= 0.0) {
            return fallback;
        }
        double value = layered(packed, context.blockY());
        return fallback + (value - fallback) * weight;
    }

    private double layered(int packed, int y) {
        int upper = table.deepBelowY();
        int bottom = table.bottomBelowY();
        if (y >= upper + LAYER_BLEND) {
            return byIndex[CaveTable.unpack(packed, CaveTable.UPPER)];
        }
        if (y >= upper - LAYER_BLEND) {
            return blend(y - (upper - LAYER_BLEND), byIndex[CaveTable.unpack(packed, CaveTable.DEEP)], byIndex[CaveTable.unpack(packed, CaveTable.UPPER)]);
        }
        if (y >= bottom + LAYER_BLEND) {
            return byIndex[CaveTable.unpack(packed, CaveTable.DEEP)];
        }
        if (y >= bottom - LAYER_BLEND) {
            return blend(y - (bottom - LAYER_BLEND), byIndex[CaveTable.unpack(packed, CaveTable.BOTTOM)], byIndex[CaveTable.unpack(packed, CaveTable.DEEP)]);
        }
        return byIndex[CaveTable.unpack(packed, CaveTable.BOTTOM)];
    }

    private static double blend(int offset, double below, double above) {
        double t = offset / (2.0 * LAYER_BLEND);
        return Mth.lerp(t * t * (3.0 - 2.0 * t), below, above);
    }

    @Override
    public void fillArray(double[] array, ContextProvider provider) {
        if (neutral) {
            Arrays.fill(array, fallback);
            return;
        }
        provider.fillAllDirectly(array, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new CaveParam(column.mapAll(visitor), depth.mapAll(visitor), fallback, values));
    }

    @Override
    public double minValue() {
        return min;
    }

    @Override
    public double maxValue() {
        return max;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof CaveParam param && hashCode() == param.hashCode() && Double.compare(fallback, param.fallback) == 0
                && column.equals(param.column) && depth.equals(param.depth) && values.equals(param.values);
    }

    @Override
    public int hashCode() {
        int h = hash;
        if (h == 0) {
            h = Objects.hash(column, depth, fallback, values) | 1;
            hash = h;
        }
        return h;
    }
}

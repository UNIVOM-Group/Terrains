package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Optional;

public final class CaveMarker implements DensityFunction {
    private static final double OPEN = 0.999;
    private static final MapCodec<CaveMarker> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("column").forGetter(f -> f.column),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("depth").forGetter(f -> f.depth),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("surface").forGetter(f -> f.surface),
            DensityFunction.HOLDER_HELPER_CODEC.optionalFieldOf("open").forGetter(f -> Optional.ofNullable(f.open))
    ).apply(instance, CaveMarker::new));
    public static final KeyDispatchDataCodec<CaveMarker> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    private final DensityFunction column;
    private final DensityFunction depth;
    private final DensityFunction surface;
    @Nullable
    private final DensityFunction open;
    private final CaveTable table;
    private int hash;

    private CaveMarker(DensityFunction column, DensityFunction depth, DensityFunction surface, Optional<DensityFunction> open) {
        this.column = column;
        this.depth = depth;
        this.surface = surface;
        this.open = open.orElse(null);
        this.table = CaveTable.get();
    }

    @Override
    public double compute(FunctionContext context) {
        if (depth.compute(context) < table.minDepth()) {
            return surface.compute(context);
        }
        int index = CaveTable.unpack((int) column.compute(context), table.layerAt(context.blockY()));
        return index == 0 || opened(index, context) ? surface.compute(context) : table.marker(index);
    }

    private boolean opened(int index, FunctionContext context) {
        if (open == null || context.blockY() < 0) {
            return false;
        }
        CaveTable.Cavern cavern = table.caverns().get(index);
        return (cavern == null || !cavern.dry()) && open.compute(context) >= OPEN;
    }

    @Override
    public void fillArray(double[] values, ContextProvider provider) {
        provider.fillAllDirectly(values, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new CaveMarker(column.mapAll(visitor), depth.mapAll(visitor), surface.mapAll(visitor), Optional.ofNullable(open).map(function -> function.mapAll(visitor))));
    }

    @Override
    public double minValue() {
        return surface.minValue();
    }

    @Override
    public double maxValue() {
        return Math.max(surface.maxValue(), table.marker(Math.max(1, table.biomes().size())) + 1.0);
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
        return other instanceof CaveMarker marker && hashCode() == marker.hashCode() && column.equals(marker.column) && depth.equals(marker.depth)
                && surface.equals(marker.surface) && Objects.equals(open, marker.open);
    }

    @Override
    public int hashCode() {
        int h = hash;
        if (h == 0) {
            h = Objects.hash(column, depth, surface, open) | 1;
            hash = h;
        }
        return h;
    }
}

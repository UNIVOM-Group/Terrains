package com.mrlacar.terrains.worldgen;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;

import java.util.HashMap;
import java.util.Map;

public final class ColumnMemo implements DensityFunction.Visitor {
    private static final KeyDispatchDataCodec<? extends DensityFunction> FLAT_CACHE = DensityFunctions.flatCache(DensityFunctions.zero()).codec();
    private static final KeyDispatchDataCodec<? extends DensityFunction> CACHE_2D = DensityFunctions.cache2d(DensityFunctions.zero()).codec();

    private final Map<DensityFunction, PerColumn> made = new HashMap<>();

    @Override
    public DensityFunction apply(DensityFunction function) {
        if (function instanceof DensityFunctions.HolderHolder holder) {
            return holder.function().value();
        }
        if (function instanceof SharedDensity shared) {
            return shared.argument();
        }
        if (!(function instanceof DensityFunctions.MarkerOrMarked marker) || marker.codec() != FLAT_CACHE && marker.codec() != CACHE_2D) {
            return function;
        }
        DensityFunction inner = marker.wrapped();
        if (inner instanceof PerColumn) {
            return inner;
        }
        PerColumn known = this.made.get(inner);
        if (known != null) {
            return known;
        }
        if (this.made.size() >= Long.SIZE) {
            return inner;
        }
        PerColumn created = new PerColumn(this.made.size(), inner);
        this.made.put(inner, created);
        return created;
    }

    public int slots() {
        return this.made.size();
    }

    public static final class Column implements DensityFunction.FunctionContext {
        private final int x;
        private final int z;
        private final double[] values;
        private int y;
        private long known;

        public Column(int x, int z, int slots) {
            this.x = x;
            this.z = z;
            this.values = new double[slots];
        }

        public Column at(int y) {
            this.y = y;
            return this;
        }

        @Override
        public int blockX() {
            return this.x;
        }

        @Override
        public int blockY() {
            return this.y;
        }

        @Override
        public int blockZ() {
            return this.z;
        }

        private double value(int slot, DensityFunction function) {
            long bit = 1L << slot;
            if ((this.known & bit) != 0) {
                return this.values[slot];
            }
            int y = this.y;
            this.y = 0;
            double value = function.compute(this);
            this.y = y;
            this.values[slot] = value;
            this.known |= bit;
            return value;
        }
    }

    private static final class PerColumn implements DensityFunction {
        private final int slot;
        private final DensityFunction function;

        private PerColumn(int slot, DensityFunction function) {
            this.slot = slot;
            this.function = function;
        }

        @Override
        public double compute(FunctionContext context) {
            return context instanceof Column column ? column.value(this.slot, this.function) : this.function.compute(context);
        }

        @Override
        public void fillArray(double[] values, ContextProvider provider) {
            provider.fillAllDirectly(values, this);
        }

        @Override
        public DensityFunction mapAll(Visitor visitor) {
            return visitor.apply(new PerColumn(this.slot, this.function.mapAll(visitor)));
        }

        @Override
        public double minValue() {
            return this.function.minValue();
        }

        @Override
        public double maxValue() {
            return this.function.maxValue();
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException("Column memos are not serialised");
        }
    }
}

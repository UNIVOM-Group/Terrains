package com.mrlacar.terrains.worldgen;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseRouter;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ColumnCachedSampler {
    private static final KeyDispatchDataCodec<? extends DensityFunction> FLAT_CACHE = DensityFunctions.flatCache(DensityFunctions.zero()).codec();
    private static final KeyDispatchDataCodec<? extends DensityFunction> CACHE_2D = DensityFunctions.cache2d(DensityFunctions.zero()).codec();

    private ColumnCachedSampler() {
    }

    @Nullable
    public static Climate.Sampler create(NoiseRouter router, List<Climate.ParameterPoint> spawnTarget) {
        Wiring wiring = new Wiring(true);
        Climate.Sampler sampler = wire(router, spawnTarget, wiring);
        return wiring.terrains ? sampler : null;
    }

    public static Climate.Sampler uncached(NoiseRouter router, List<Climate.ParameterPoint> spawnTarget) {
        return wire(router, spawnTarget, new Wiring(false));
    }

    private static Climate.Sampler wire(NoiseRouter router, List<Climate.ParameterPoint> spawnTarget, Wiring wiring) {
        return new Climate.Sampler(router.temperature().mapAll(wiring), router.vegetation().mapAll(wiring), router.continents().mapAll(wiring),
                router.erosion().mapAll(wiring), router.depth().mapAll(wiring), router.ridges().mapAll(wiring), spawnTarget);
    }

    private static final class Wiring implements DensityFunction.Visitor {
        private final Map<DensityFunction, DensityFunction> made = new HashMap<>();
        private final boolean cache;
        private boolean terrains;

        private Wiring(boolean cache) {
            this.cache = cache;
        }

        @Override
        public DensityFunction apply(DensityFunction function) {
            DensityFunction known = this.made.get(function);
            if (known != null) {
                return known;
            }
            DensityFunction wired = wrap(function);
            this.made.put(function, wired);
            return wired;
        }

        private DensityFunction wrap(DensityFunction function) {
            if (function instanceof DensityFunctions.HolderHolder holder) {
                return holder.function().value();
            }
            if (function instanceof SharedDensity shared) {
                this.terrains = true;
                return shared.argument();
            }
            if (function instanceof DensityFunctions.MarkerOrMarked marker) {
                DensityFunction inner = marker.wrapped();
                if (this.cache && (marker.codec() == FLAT_CACHE || marker.codec() == CACHE_2D)) {
                    return inner instanceof ColumnCache ? inner : new ColumnCache(inner);
                }
                return inner;
            }
            if (function.getClass().getName().startsWith("com.mrlacar.terrains.")) {
                this.terrains = true;
            }
            return function;
        }
    }

    private static final class ColumnCache implements DensityFunction {
        private final DensityFunction wrapped;
        private final ThreadLocal<Last> last = ThreadLocal.withInitial(Last::new);

        private ColumnCache(DensityFunction wrapped) {
            this.wrapped = wrapped;
        }

        @Override
        public double compute(FunctionContext context) {
            Last entry = this.last.get();
            int x = context.blockX();
            int z = context.blockZ();
            if (entry.filled && entry.x == x && entry.z == z) {
                return entry.value;
            }
            double value = this.wrapped.compute(context);
            entry.x = x;
            entry.z = z;
            entry.value = value;
            entry.filled = true;
            return value;
        }

        @Override
        public void fillArray(double[] values, ContextProvider provider) {
            provider.fillAllDirectly(values, this);
        }

        @Override
        public DensityFunction mapAll(Visitor visitor) {
            return visitor.apply(new ColumnCache(this.wrapped.mapAll(visitor)));
        }

        @Override
        public double minValue() {
            return this.wrapped.minValue();
        }

        @Override
        public double maxValue() {
            return this.wrapped.maxValue();
        }

        @Override
        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException("Column-cached climate functions are not serialised");
        }
    }

    private static final class Last {
        private int x;
        private int z;
        private double value;
        private boolean filled;
    }
}

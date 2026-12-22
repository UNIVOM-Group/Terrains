package com.mrlacar.terrains.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicInteger;

public final class SharedDensity implements DensityFunction {
    private static final MapCodec<SharedDensity> MAP_CODEC = DensityFunction.HOLDER_HELPER_CODEC.fieldOf("argument")
            .xmap(SharedDensity::new, SharedDensity::argument);
    public static final KeyDispatchDataCodec<SharedDensity> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);
    private static final int SLOTS = Math.max(32, Integer.highestOneBit(2 * Runtime.getRuntime().availableProcessors() - 1) << 1);
    private static final AtomicInteger THREADS = new AtomicInteger();
    private static final ThreadLocal<Traversal> TRAVERSAL = ThreadLocal.withInitial(() -> new Traversal(THREADS.getAndIncrement() & (SLOTS - 1)));

    private final DensityFunction argument;
    @Nullable
    private Mapped[] mapped;
    private int hash;

    public SharedDensity(DensityFunction argument) {
        this.argument = argument;
    }

    public DensityFunction argument() {
        return this.argument;
    }

    @Override
    public double compute(FunctionContext context) {
        return this.argument.compute(context);
    }

    @Override
    public void fillArray(double[] values, ContextProvider provider) {
        this.argument.fillArray(values, provider);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        Traversal traversal = TRAVERSAL.get();
        WeakReference<Visitor> token = traversal.token(visitor);
        Mapped[] table = this.mapped;
        if (table != null) {
            Mapped known = table[traversal.slot];
            if (known != null && known.token == token) {
                DensityFunction result = known.get();
                if (result != null) {
                    return result;
                }
            }
        }
        DensityFunction result = visitor.apply(new SharedDensity(this.argument.mapAll(visitor)));
        if (table == null) {
            table = new Mapped[SLOTS];
            this.mapped = table;
        }
        table[traversal.slot] = new Mapped(token, result);
        return result;
    }

    @Override
    public double minValue() {
        return this.argument.minValue();
    }

    @Override
    public double maxValue() {
        return this.argument.maxValue();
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
        return other instanceof SharedDensity shared && hashCode() == shared.hashCode() && this.argument.equals(shared.argument);
    }

    @Override
    public int hashCode() {
        int h = this.hash;
        if (h == 0) {
            h = this.argument.hashCode() * 31 + 17;
            this.hash = h;
        }
        return h;
    }

    private static final class Traversal {
        private final int slot;
        private WeakReference<Visitor> token = new WeakReference<>(null);

        private Traversal(int slot) {
            this.slot = slot;
        }

        private WeakReference<Visitor> token(Visitor visitor) {
            if (this.token.get() != visitor) {
                this.token = new WeakReference<>(visitor);
            }
            return this.token;
        }
    }

    private static final class Mapped extends WeakReference<DensityFunction> {
        private final WeakReference<Visitor> token;

        private Mapped(WeakReference<Visitor> token, DensityFunction result) {
            super(result);
            this.token = token;
        }
    }
}

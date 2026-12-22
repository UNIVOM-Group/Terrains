package com.mrlacar.terrains.worldgen.volcano;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.levelgen.DensityFunction;

import javax.annotation.Nullable;

public final class VolcanoDensity implements DensityFunction {
    public enum Output implements StringRepresentable {
        LIFT("lift"),
        STRENGTH("strength"),
        BIOME("biome"),
        REACH("reach");

        public static final Codec<Output> CODEC = StringRepresentable.fromEnum(Output::values);
        private final String name;

        Output(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }

    private static final MapCodec<VolcanoDensity> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Output.CODEC.fieldOf("output").forGetter(function -> function.output),
            NoiseHolder.CODEC.fieldOf("noise").forGetter(function -> function.noise),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("continents").forGetter(function -> function.continents),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("erosion").forGetter(function -> function.erosion),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("ridges").forGetter(function -> function.ridges),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("fjord").forGetter(function -> function.fjord),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("base").forGetter(function -> function.base),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("rivers").forGetter(function -> function.rivers),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("lake").forGetter(function -> function.lake)
    ).apply(instance, (output, noise, continents, erosion, ridges, fjord, base, rivers, lake) ->
            new VolcanoDensity(output, noise, continents, erosion, ridges, fjord, base, rivers, lake, null)));
    public static final KeyDispatchDataCodec<VolcanoDensity> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    private final Output output;
    private final NoiseHolder noise;
    private final DensityFunction continents;
    private final DensityFunction erosion;
    private final DensityFunction ridges;
    private final DensityFunction fjord;
    private final DensityFunction base;
    private final DensityFunction rivers;
    private final DensityFunction lake;
    @Nullable
    private final VolcanoField field;

    private VolcanoDensity(Output output, NoiseHolder noise, DensityFunction continents, DensityFunction erosion, DensityFunction ridges,
                           DensityFunction fjord, DensityFunction base, DensityFunction rivers, DensityFunction lake, @Nullable VolcanoField field) {
        this.output = output;
        this.noise = noise;
        this.continents = continents;
        this.erosion = erosion;
        this.ridges = ridges;
        this.fjord = fjord;
        this.base = base;
        this.rivers = rivers;
        this.lake = lake;
        this.field = field;
    }

    @Override
    public double compute(FunctionContext context) {
        return this.field == null ? 0.0 : this.field.value(this.output, context.blockX(), context.blockZ());
    }

    @Override
    public void fillArray(double[] values, ContextProvider provider) {
        provider.fillAllDirectly(values, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        if (this.field != null) {
            return visitor.apply(this);
        }
        NoiseHolder wiredNoise = visitor.visitNoise(this.noise);
        DensityFunction wiredContinents = this.continents.mapAll(visitor);
        DensityFunction wiredErosion = this.erosion.mapAll(visitor);
        DensityFunction wiredRidges = this.ridges.mapAll(visitor);
        DensityFunction wiredFjord = this.fjord.mapAll(visitor);
        DensityFunction wiredBase = this.base.mapAll(visitor);
        DensityFunction wiredRivers = this.rivers.mapAll(visitor);
        DensityFunction wiredLake = this.lake.mapAll(visitor);
        VolcanoField wiredField = wiredNoise.noise() == null ? null
                : VolcanoField.of(wiredNoise.noise(), wiredContinents, wiredErosion, wiredRidges, wiredFjord, wiredBase, wiredRivers, wiredLake);
        return visitor.apply(new VolcanoDensity(this.output, wiredNoise, wiredContinents, wiredErosion, wiredRidges, wiredFjord, wiredBase, wiredRivers,
                wiredLake, wiredField));
    }

    @Override
    public double minValue() {
        return 0.0;
    }

    @Override
    public double maxValue() {
        return this.output == Output.LIFT || this.output == Output.BIOME ? 2.0 : 1.0;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}

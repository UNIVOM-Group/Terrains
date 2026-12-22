package com.mrlacar.terrains.worldgen.desert;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.levelgen.DensityFunction;

import javax.annotation.Nullable;

public final class DesertDensity implements DensityFunction {
    public enum Output implements StringRepresentable {
        LIFT("lift"),
        STRENGTH("strength"),
        CANYON_BIOME("canyon_biome"),
        OASIS_BIOME("oasis_biome");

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

    private static final MapCodec<DesertDensity> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Output.CODEC.fieldOf("output").forGetter(function -> function.output),
            NoiseHolder.CODEC.fieldOf("noise").forGetter(function -> function.noise),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("temperature").forGetter(function -> function.inputs.temperature()),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("vegetation").forGetter(function -> function.inputs.vegetation()),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("continents").forGetter(function -> function.inputs.continents()),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("erosion").forGetter(function -> function.inputs.erosion()),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("ridges").forGetter(function -> function.inputs.ridges()),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("flatness").forGetter(function -> function.inputs.flatness()),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("base").forGetter(function -> function.inputs.base()),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("volcano").forGetter(function -> function.inputs.volcano())
    ).apply(instance, (output, noise, temperature, vegetation, continents, erosion, ridges, flatness, base, volcano) ->
            new DesertDensity(output, noise, new SitePoints.Inputs(temperature, vegetation, continents, erosion, ridges, flatness, base, volcano), null)));
    public static final KeyDispatchDataCodec<DesertDensity> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    private final Output output;
    private final NoiseHolder noise;
    private final SitePoints.Inputs inputs;
    @Nullable
    private final DesertField field;

    private DesertDensity(Output output, NoiseHolder noise, SitePoints.Inputs inputs, @Nullable DesertField field) {
        this.output = output;
        this.noise = noise;
        this.inputs = inputs;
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
        SitePoints.Inputs wired = this.inputs.mapAll(visitor);
        DesertField wiredField = wiredNoise.noise() == null ? null : DesertField.of(wiredNoise.noise(), wired);
        return visitor.apply(new DesertDensity(this.output, wiredNoise, wired, wiredField));
    }

    @Override
    public double minValue() {
        return this.output == Output.LIFT ? -0.25 : 0.0;
    }

    @Override
    public double maxValue() {
        return 1.0;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}

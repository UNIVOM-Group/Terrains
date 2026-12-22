package com.mrlacar.terrains.worldgen.landform;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

public final class LandformDensity implements DensityFunction {
    private static final MapCodec<LandformDensity> MAP_CODEC = RecordCodecBuilder.<LandformDensity>mapCodec(instance -> instance.group(
            Landform.CODEC.fieldOf("landform").forGetter(function -> function.landform),
            Codec.STRING.fieldOf("output").forGetter(function -> function.output),
            NoiseHolder.CODEC.fieldOf("noise").forGetter(function -> function.noise),
            Codec.unboundedMap(Codec.STRING, DensityFunction.HOLDER_HELPER_CODEC).optionalFieldOf("inputs", Map.of()).forGetter(function -> function.inputs)
    ).apply(instance, (landform, output, noise, inputs) -> new LandformDensity(landform, output, noise, inputs, null)))
            .flatXmap(LandformDensity::checked, DataResult::success);
    public static final KeyDispatchDataCodec<LandformDensity> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    private final Landform landform;
    private final String output;
    private final int channel;
    private final NoiseHolder noise;
    private final Map<String, DensityFunction> inputs;
    @Nullable
    private final LandformField field;

    private LandformDensity(Landform landform, String output, NoiseHolder noise, Map<String, DensityFunction> inputs, @Nullable LandformField field) {
        this.landform = landform;
        this.output = output;
        this.channel = landform.output(output);
        this.noise = noise;
        this.inputs = inputs;
        this.field = field;
    }

    private static DataResult<LandformDensity> checked(LandformDensity function) {
        if (function.channel < 0) {
            return DataResult.error(() -> "terrains:landform " + function.landform.getSerializedName() + " has no output " + function.output);
        }
        for (String input : function.landform.inputs()) {
            if (!function.inputs.containsKey(input)) {
                return DataResult.error(() -> "terrains:landform " + function.landform.getSerializedName() + " needs the input " + input);
            }
        }
        return DataResult.success(function);
    }

    @Override
    public double compute(FunctionContext context) {
        return this.field == null ? 0.0 : this.field.value(this.channel, context.blockX(), context.blockY(), context.blockZ());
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
        Map<String, DensityFunction> wired = new HashMap<>();
        this.inputs.forEach((name, function) -> wired.put(name, function.mapAll(visitor)));
        LandformField wiredField = wiredNoise.noise() == null ? null : this.landform.field(wiredNoise.noise(), wired);
        return visitor.apply(new LandformDensity(this.landform, this.output, wiredNoise, wired, wiredField));
    }

    @Override
    public double minValue() {
        return Math.min(0, this.landform.outputs().get(this.channel).min());
    }

    @Override
    public double maxValue() {
        return Math.max(0, this.landform.outputs().get(this.channel).max());
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}

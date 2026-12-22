package com.mrlacar.terrains.worldgen.landform;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.crater.CraterField;
import com.mrlacar.terrains.worldgen.glacier.GlacierField;
import com.mrlacar.terrains.worldgen.island.IslandField;
import com.mrlacar.terrains.worldgen.karst.KarstField;
import com.mrlacar.terrains.worldgen.painted.PaintedField;
import com.mrlacar.terrains.worldgen.shield.ShieldField;
import com.mrlacar.terrains.worldgen.valley.ValleyField;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public enum Landform implements StringRepresentable {
    KARST("karst", KarstField.NOISE, KarstField.OUTPUTS, KarstField.INPUTS, KarstField::new),
    GLACIER("glacier", GlacierField.NOISE, GlacierField.OUTPUTS, GlacierField.INPUTS, GlacierField::new),
    ISLANDS("islands", IslandField.NOISE, IslandField.OUTPUTS, IslandField.INPUTS, IslandField::new),
    CRATER("crater", CraterField.NOISE, CraterField.OUTPUTS, CraterField.INPUTS, CraterField::new),
    GRANITE_VALLEY("granite_valley", ValleyField.NOISE, ValleyField.OUTPUTS, ValleyField.INPUTS, ValleyField::new),
    LAKE_SHIELD("lake_shield", ShieldField.NOISE, ShieldField.OUTPUTS, ShieldField.INPUTS, ShieldField::new),
    PAINTED_HILLS("painted_hills", PaintedField.NOISE, PaintedField.OUTPUTS, PaintedField.INPUTS, PaintedField::new);

    public record Output(String name, double min, double max) {
    }

    @FunctionalInterface
    public interface Factory {
        LandformField create(NormalNoise noise, DensityFunction[] inputs);
    }

    public static final Codec<Landform> CODEC = StringRepresentable.fromEnum(Landform::values);

    private final String name;
    private final ResourceKey<NormalNoise.NoiseParameters> noise;
    private final List<Output> outputs;
    private final List<String> inputs;
    private final Factory factory;
    private final Map<NormalNoise, LandformField> fields = new WeakHashMap<>();

    Landform(String name, ResourceKey<NormalNoise.NoiseParameters> noise, List<Output> outputs, List<String> inputs, Factory factory) {
        this.name = name;
        this.noise = noise;
        this.outputs = outputs;
        this.inputs = inputs;
        this.factory = factory;
    }

    @Override
    public String getSerializedName() {
        return this.name;
    }

    public List<Output> outputs() {
        return this.outputs;
    }

    public List<String> inputs() {
        return this.inputs;
    }

    public int output(String output) {
        for (int i = 0; i < this.outputs.size(); i++) {
            if (this.outputs.get(i).name().equals(output)) {
                return i;
            }
        }
        return -1;
    }

    LandformField field(NormalNoise noise, Map<String, DensityFunction> wired) {
        synchronized (this.fields) {
            return this.fields.computeIfAbsent(noise, key -> {
                DensityFunction[] functions = new DensityFunction[this.inputs.size()];
                for (int i = 0; i < functions.length; i++) {
                    functions[i] = wired.get(this.inputs.get(i));
                }
                return this.factory.create(key, functions);
            });
        }
    }

    @Nullable
    public LandformField find(RandomState random) {
        NormalNoise known = random.getOrCreateNoise(this.noise);
        synchronized (this.fields) {
            return this.fields.get(known);
        }
    }
}

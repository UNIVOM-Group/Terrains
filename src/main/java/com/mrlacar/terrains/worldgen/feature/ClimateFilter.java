package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

public final class ClimateFilter extends PlacementFilter {
    public static final Codec<ClimateFilter> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.FLOAT.optionalFieldOf("min_temperature", -10.0f).forGetter(filter -> filter.min),
            Codec.FLOAT.optionalFieldOf("max_temperature", 10.0f).forGetter(filter -> filter.max)
    ).apply(instance, ClimateFilter::new));

    private final float min;
    private final float max;

    public ClimateFilter(float min, float max) {
        this.min = min;
        this.max = max;
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        double temperature = RandomStateSource.of(context.getLevel()).sampler().temperature()
                .compute(new DensityFunction.SinglePointContext(pos.getX(), pos.getY(), pos.getZ()));
        return allows(temperature);
    }

    public boolean allows(double temperature) {
        return temperature >= this.min && temperature < this.max;
    }

    @Override
    public PlacementModifierType<?> type() {
        return TerrainsFeatures.CLIMATE_FILTER.get();
    }
}

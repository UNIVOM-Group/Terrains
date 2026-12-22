package com.mrlacar.terrains.worldgen.landform;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.feature.TerrainsFeatures;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

public final class LandformFilter extends PlacementFilter {
    public static final Codec<LandformFilter> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Landform.CODEC.fieldOf("landform").forGetter(filter -> filter.landform),
            Codec.STRING.fieldOf("output").forGetter(filter -> filter.output),
            Codec.DOUBLE.optionalFieldOf("min", Double.NEGATIVE_INFINITY).forGetter(filter -> filter.min),
            Codec.DOUBLE.optionalFieldOf("max", Double.POSITIVE_INFINITY).forGetter(filter -> filter.max)
    ).apply(instance, LandformFilter::new));

    private final Landform landform;
    private final String output;
    private final double min;
    private final double max;
    private final int channel;

    public LandformFilter(Landform landform, String output, double min, double max) {
        this.landform = landform;
        this.output = output;
        this.min = min;
        this.max = max;
        this.channel = landform.output(output);
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        LandformField field = this.landform.find(RandomStateSource.of(context.getLevel()));
        if (field == null || this.channel < 0) {
            return false;
        }
        double value = field.value(this.channel, pos.getX(), pos.getY(), pos.getZ());
        return value >= this.min && value <= this.max;
    }

    @Override
    public PlacementModifierType<?> type() {
        return TerrainsFeatures.LANDFORM_FILTER.get();
    }
}

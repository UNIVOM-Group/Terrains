package com.mrlacar.terrains.worldgen.volcano;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.feature.TerrainsFeatures;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

public final class HighlandFilter extends PlacementFilter {
    private static final HighlandFilter INSTANCE = new HighlandFilter();
    public static final Codec<HighlandFilter> CODEC = Codec.unit(() -> INSTANCE);

    private HighlandFilter() {
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        VolcanoField field = VolcanoField.find(RandomStateSource.of(context.getLevel()).getOrCreateNoise(VolcanoField.NOISE));
        return field != null && VolcanicGround.covers(field, pos.getX(), pos.getZ());
    }

    @Override
    public PlacementModifierType<?> type() {
        return TerrainsFeatures.HIGHLAND_FILTER.get();
    }
}

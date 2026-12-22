package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

public final class WildPatchFilter extends PlacementFilter {
    public static final Codec<WildPatchFilter> CODEC = WildPatches.Kind.CODEC.fieldOf("kind")
            .xmap(WildPatchFilter::new, WildPatchFilter::kind).codec();

    private final WildPatches.Kind kind;

    public WildPatchFilter(WildPatches.Kind kind) {
        this.kind = kind;
    }

    public WildPatches.Kind kind() {
        return this.kind;
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        return WildPatches.kind(RandomStateSource.of(context.getLevel()).getOrCreateNoise(WildFeatures.NOISE), pos.getX(), pos.getZ()) == this.kind;
    }

    @Override
    public PlacementModifierType<?> type() {
        return WildFeatures.WILD_PATCH.get();
    }
}

package com.mrlacar.terrains.worldgen.crater;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public final class AlienFungusFeature extends Feature<NoneFeatureConfiguration> {
    static final float MEDIUM_SHARE = 0.65f;
    static final int MEDIUM_MIN = 8;
    static final int MEDIUM_MORE = 6;
    static final int SMALL_MIN = 4;
    static final int SMALL_MORE = 3;
    static final int CAP_MEDIUM = 3;
    static final int CAP_SMALL = 2;
    static final double HIGH = 12;
    static final float SPOTS = 0.14f;
    static final float GILLS = 0.2f;

    public AlienFungusFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        for (int k = 0; k < 3 && CraterBlocks.loose(level.getBlockState(origin.below())); k++) {
            origin = origin.below();
        }
        BlockState ground = level.getBlockState(origin.below());
        if (ground != CraterBlocks.TURF && !ground.is(BlockTags.DIRT) && !ground.is(Blocks.MOSS_BLOCK)) {
            return false;
        }
        boolean medium = random.nextFloat() < MEDIUM_SHARE;
        CraterField field = CraterField.find(RandomStateSource.of(level));
        Crater crater = field == null ? null : field.craterAt(origin.getX(), origin.getZ());
        if (crater != null) {
            medium &= origin.getY() <= crater.floor() + HIGH;
        }
        int height = medium ? MEDIUM_MIN + random.nextInt(MEDIUM_MORE) : SMALL_MIN + random.nextInt(SMALL_MORE);
        int cap = medium ? CAP_MEDIUM + random.nextInt(2) : CAP_SMALL;
        int dome = medium ? 2 : 1;
        if (crater != null && crater.crowded(origin.getX() + 0.5, origin.getZ() + 0.5, origin.getY() + height + dome + 1, cap + 3)) {
            return false;
        }
        if (origin.getY() + height + dome + 2 >= level.getMaxBuildHeight()) {
            return false;
        }
        for (int y = 0; y <= height + dome; y++) {
            if (!free(level.getBlockState(origin.above(y)))) {
                return false;
            }
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < height + dome - 1; y++) {
            setBlock(level, at.setWithOffset(origin, 0, y, 0), CraterBlocks.STEM);
        }
        if (medium) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                int rise = 1 + random.nextInt(2);
                for (int y = 0; y < rise; y++) {
                    at.setWithOffset(origin, side.getStepX(), y, side.getStepZ());
                    if (free(level.getBlockState(at))) {
                        setBlock(level, at, CraterBlocks.STEM);
                    }
                }
                Direction next = side.getClockWise();
                at.setWithOffset(origin, side.getStepX() * 2 + next.getStepX(), 0, side.getStepZ() * 2 + next.getStepZ());
                if (random.nextBoolean() && free(level.getBlockState(at)) && level.getBlockState(at.below()).isSolid()) {
                    setBlock(level, at, side.getAxis() == Direction.Axis.X ? CraterBlocks.TENDRIL_X : CraterBlocks.TENDRIL_Z);
                }
            }
        }
        BlockPos top = origin.above(height);
        int skirt = medium ? 1 + random.nextInt(2) : 1;
        for (int dx = -cap; dx <= cap; dx++) {
            for (int dz = -cap; dz <= cap; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > cap + 0.45) {
                    continue;
                }
                double q = d / (cap + 0.45);
                int upper = (int) Math.round(dome * (1 - q * q));
                int lower = upper - (q > 0.78 ? skirt : q < 0.45 ? 1 : 0);
                for (int y = lower; y <= upper; y++) {
                    at.setWithOffset(top, dx, y, dz);
                    if (free(level.getBlockState(at))) {
                        setBlock(level, at, y == upper && random.nextFloat() < SPOTS ? CraterBlocks.POD : CraterBlocks.CAP);
                    }
                }
                if (medium && q > 0.7 && random.nextFloat() < GILLS) {
                    at.setWithOffset(top, dx, lower - 1, dz);
                    if (level.getBlockState(at).isAir()) {
                        setBlock(level, at, CraterBlocks.POD);
                    }
                }
            }
        }
        return true;
    }

    private static boolean free(BlockState state) {
        return state.isAir() || CraterBlocks.loose(state) || state.canBeReplaced() && state.getFluidState().isEmpty();
    }
}

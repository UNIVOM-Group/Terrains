package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.SpringConfiguration;

public final class CliffSpringFeature extends Feature<SpringConfiguration> {
    private static final int MIN_DROP = 10;
    private static final int DROP_SPAN = 4;
    private static final int MIN_ABOVE_SEA = 8;
    private static final int MAX_BELOW_TOP = 6;

    public CliffSpringFeature(Codec<SpringConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<SpringConfiguration> context) {
        WorldGenLevel level = context.level();
        SpringConfiguration config = context.config();
        RandomSource random = context.random();
        int x = context.origin().getX();
        int z = context.origin().getZ();
        int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) - 1;
        if (top < context.chunkGenerator().getSeaLevel() + MIN_ABOVE_SEA) {
            return false;
        }
        int first = random.nextInt(4);
        for (int k = 0; k < 4; k++) {
            Direction side = Direction.from2DDataValue((first + k) & 3);
            int below = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x + side.getStepX() * DROP_SPAN, z + side.getStepZ() * DROP_SPAN) - 1;
            if (top - below < MIN_DROP) {
                continue;
            }
            int next = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x + side.getStepX(), z + side.getStepZ()) - 1;
            for (int y = top - 1; y > Math.max(next, top - MAX_BELOW_TOP); y--) {
                BlockPos pos = new BlockPos(x, y, z);
                if (fits(level, pos, side, config)) {
                    level.setBlock(pos, config.state.createLegacyBlock(), 2);
                    level.scheduleTick(pos, config.state.getType(), 0);
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean fits(WorldGenLevel level, BlockPos pos, Direction side, SpringConfiguration config) {
        if (!level.getBlockState(pos).is(config.validBlocks) || !level.getBlockState(pos.above()).is(config.validBlocks)) {
            return false;
        }
        if (config.requiresBlockBelow && !level.getBlockState(pos.below()).is(config.validBlocks)) {
            return false;
        }
        if (!level.isEmptyBlock(pos.relative(side))) {
            return false;
        }
        for (Direction other : Direction.Plane.HORIZONTAL) {
            if (other != side && !level.getBlockState(pos.relative(other)).is(config.validBlocks)) {
                return false;
            }
        }
        return true;
    }
}

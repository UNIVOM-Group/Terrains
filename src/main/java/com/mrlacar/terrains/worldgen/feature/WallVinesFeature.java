package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;

public final class WallVinesFeature extends Feature<WallVinesConfiguration> {
    public WallVinesFeature(Codec<WallVinesConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<WallVinesConfiguration> context) {
        WorldGenLevel level = context.level();
        WallVinesConfiguration config = context.config();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        if (!level.isEmptyBlock(origin)) {
            return false;
        }
        Direction face = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        BlockPos.MutableBlockPos at = origin.mutable();
        for (int step = 0; !VineBlock.isAcceptableNeighbour(level, at.relative(face), face); step++) {
            if (step >= config.search()) {
                return false;
            }
            at.move(face);
            if (!level.isEmptyBlock(at)) {
                return false;
            }
        }
        Direction along = face.getClockWise();
        BlockState vine = Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(face), true);
        int width = config.width().sample(random);
        boolean placed = false;
        BlockPos.MutableBlockPos column = new BlockPos.MutableBlockPos();
        for (int offset = -(width - 1) / 2; offset <= width / 2; offset++) {
            column.setWithOffset(at, along.getStepX() * offset, 0, along.getStepZ() * offset);
            if (!level.isEmptyBlock(column) || !VineBlock.isAcceptableNeighbour(level, column.relative(face), face)) {
                continue;
            }
            int length = config.length().sample(random);
            for (int k = 0; k < length && level.isEmptyBlock(column); k++) {
                level.setBlock(column, vine, 2);
                placed = true;
                column.move(Direction.DOWN);
            }
        }
        return placed;
    }
}

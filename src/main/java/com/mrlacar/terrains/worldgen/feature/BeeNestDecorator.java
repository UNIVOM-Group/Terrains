package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class BeeNestDecorator extends TreeDecorator {
    public static final Codec<BeeNestDecorator> CODEC = Codec.floatRange(0.0F, 1.0F).fieldOf("probability")
            .xmap(BeeNestDecorator::new, decorator -> decorator.probability).codec();
    private static final Direction FACING = Direction.SOUTH;
    private static final Direction[] SPAWN_DIRECTIONS = Direction.Plane.HORIZONTAL.stream()
            .filter(direction -> direction != FACING.getOpposite()).toArray(Direction[]::new);

    private final float probability;

    public BeeNestDecorator(float probability) {
        this.probability = probability;
    }

    @Override
    protected TreeDecoratorType<?> type() {
        return TerrainsFeatures.BEE_NEST.get();
    }

    @Override
    public void place(Context context) {
        RandomSource random = context.random();
        if (random.nextFloat() >= this.probability) {
            return;
        }
        List<BlockPos> leaves = context.leaves();
        List<BlockPos> logs = context.logs();
        int y = !leaves.isEmpty()
                ? Math.max(leaves.get(0).getY() - 1, logs.get(0).getY() + 1)
                : Math.min(logs.get(0).getY() + 1 + random.nextInt(3), logs.get(logs.size() - 1).getY());
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos log : logs) {
            if (log.getY() == y) {
                for (Direction direction : SPAWN_DIRECTIONS) {
                    spots.add(log.relative(direction));
                }
            }
        }
        for (int i = spots.size() - 1; i > 0; i--) {
            Collections.swap(spots, i, random.nextInt(i + 1));
        }
        for (BlockPos spot : spots) {
            if (context.isAir(spot) && context.isAir(spot.relative(FACING))) {
                context.setBlock(spot, Blocks.BEE_NEST.defaultBlockState().setValue(BeehiveBlock.FACING, FACING));
                context.level().getBlockEntity(spot, BlockEntityType.BEEHIVE).ifPresent(nest -> {
                    int bees = 2 + random.nextInt(2);
                    for (int i = 0; i < bees; i++) {
                        CompoundTag bee = new CompoundTag();
                        bee.putString("id", EntityType.getKey(EntityType.BEE).toString());
                        nest.storeBee(bee, random.nextInt(599), false);
                    }
                });
                return;
            }
        }
    }
}

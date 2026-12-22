package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;

public final class RockBlobFeature extends Feature<BlockStateConfiguration> {
    public RockBlobFeature(Codec<BlockStateConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<BlockStateConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockState rock = context.config().state;
        BlockPos pos = context.origin();
        BlockState ground = level.getBlockState(pos.below());
        while (pos.getY() > level.getMinBuildHeight() + 3 && (WildBlocks.free(ground) || ground.is(BlockTags.LEAVES))) {
            pos = pos.below();
            ground = level.getBlockState(pos.below());
        }
        if (!WildBlocks.rock(ground) || !level.getFluidState(pos).isEmpty() && !isDirt(ground) && !isStone(ground)) {
            return false;
        }
        LongOpenHashSet placed = new LongOpenHashSet();
        for (int blob = 0; blob < 3; blob++) {
            int i = random.nextInt(2);
            int j = random.nextInt(2);
            int k = random.nextInt(2);
            float radius = (i + j + k) * 0.333F + 0.5F;
            for (BlockPos at : BlockPos.betweenClosed(pos.offset(-i, -j, -k), pos.offset(i, j, k))) {
                if (at.distSqr(pos) <= radius * radius) {
                    level.setBlock(at, rock, 2);
                    placed.add(at.asLong());
                }
            }
            pos = pos.offset(-1 + random.nextInt(2), -random.nextInt(2), -1 + random.nextInt(2));
        }
        BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
        LongIterator keys = placed.iterator();
        while (keys.hasNext()) {
            above.set(keys.nextLong()).move(0, 1, 0);
            if (!placed.contains(above.asLong())) {
                WildBlocks.clearLoose(level, above);
            }
        }
        return true;
    }
}

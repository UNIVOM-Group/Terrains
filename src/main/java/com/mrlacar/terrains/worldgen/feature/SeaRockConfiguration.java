package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

public record SeaRockConfiguration(Holder<ConfiguredFeature<?, ?>> strata, IntProvider size, IntProvider thickness, int minDepth, int maxDepth)
        implements FeatureConfiguration {
    public static final Codec<SeaRockConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ConfiguredFeature.CODEC.fieldOf("strata").forGetter(SeaRockConfiguration::strata),
            IntProvider.codec(1, 40).fieldOf("size").forGetter(SeaRockConfiguration::size),
            IntProvider.codec(1, 8).fieldOf("thickness").forGetter(SeaRockConfiguration::thickness),
            Codec.intRange(1, 32).fieldOf("min_depth").forGetter(SeaRockConfiguration::minDepth),
            Codec.intRange(1, 32).fieldOf("max_depth").forGetter(SeaRockConfiguration::maxDepth)
    ).apply(instance, SeaRockConfiguration::new));

    static boolean open(BlockState state) {
        return state.isAir() || state.is(Blocks.WATER) || state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.KELP)
                || state.is(Blocks.KELP_PLANT) || state.canBeReplaced() && !state.is(Blocks.LAVA);
    }

    static void put(WorldGenLevel level, BlockPos.MutableBlockPos at, BlockState old, BlockState rock) {
        if (old.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            BlockPos other = old.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? at.above() : at.below();
            BlockState partner = level.getBlockState(other);
            if (partner.is(old.getBlock())) {
                level.setBlock(other, partner.getFluidState().isEmpty() ? Blocks.AIR.defaultBlockState() : Blocks.WATER.defaultBlockState(), 2);
            }
        }
        level.setBlock(at, rock, 2);
    }
}

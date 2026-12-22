package com.mrlacar.terrains.worldgen.crater;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public final class ImpactShardFeature extends Feature<NoneFeatureConfiguration> {
    static final double FAR_SHARE = 0.25;
    static final double PAIR = 0.65;
    static final double CLUSTER = 0.95;
    static final int SCORCH_MIN = 3;
    static final int SCORCH_MORE = 5;
    private static final BlockState CRYING_OBSIDIAN = Blocks.CRYING_OBSIDIAN.defaultBlockState();
    private static final BlockState OBSIDIAN = Blocks.OBSIDIAN.defaultBlockState();

    public ImpactShardFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    private static BlockState shard(double dice) {
        return dice < 0.6 ? CraterBlocks.IMPACTITE : dice < 0.88 ? CraterBlocks.GLOWING : dice < 0.96 ? CRYING_OBSIDIAN : OBSIDIAN;
    }

    private static boolean soil(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(GroundBlocks.LOOSE);
    }

    private void put(WorldGenLevel level, BlockPos pos, BlockState state) {
        BlockState above = level.getBlockState(pos.above());
        if (above.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && above.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            setBlock(level, pos.above(), Blocks.AIR.defaultBlockState());
        } else if (!above.isAir() && !above.isSolid() && above.getFluidState().isEmpty() && !state.is(BlockTags.DIRT)) {
            setBlock(level, pos.above(), Blocks.AIR.defaultBlockState());
        }
        setBlock(level, pos, state);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        CraterField field = CraterField.find(RandomStateSource.of(level));
        if (field == null || field.noise() == null) {
            return false;
        }
        Crater crater = field.craterAt(origin.getX(), origin.getZ());
        if (crater == null) {
            return false;
        }
        double r = Math.hypot(origin.getX() + 0.5 - crater.x(), origin.getZ() + 0.5 - crater.z());
        double u = Mth.clamp((r - crater.radius()) / (crater.radius() * (CraterField.BLAST_SHARE - 1)), 0, 1);
        if (random.nextDouble() > 1 - (1 - FAR_SHARE) * u) {
            return false;
        }
        BlockPos below = origin.below();
        if (!soil(level.getBlockState(below)) || !ImpactLogFeature.free(level.getBlockState(origin)) || !level.getFluidState(origin).isEmpty()) {
            return false;
        }
        double size = random.nextDouble();
        BlockState main = shard(random.nextDouble());
        put(level, below, main);
        if (size >= PAIR) {
            put(level, origin, shard(random.nextDouble()));
        }
        if (size >= CLUSTER) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = below.relative(side);
                if (random.nextBoolean() && soil(level.getBlockState(next)) && ImpactLogFeature.free(level.getBlockState(next.above()))) {
                    put(level, next, shard(random.nextDouble()));
                }
            }
        }
        int scorch = SCORCH_MIN + random.nextInt(SCORCH_MORE);
        for (int i = 0; i < scorch; i++) {
            BlockPos spot = below.offset(random.nextInt(5) - 2, 0, random.nextInt(5) - 2);
            BlockState state = level.getBlockState(spot);
            if ((state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.PODZOL)) && ImpactLogFeature.free(level.getBlockState(spot.above()))) {
                double dice = random.nextDouble();
                put(level, spot, dice < 0.6 ? Blocks.COARSE_DIRT.defaultBlockState() : dice < 0.85 ? Blocks.GRAVEL.defaultBlockState() : Blocks.TUFF.defaultBlockState());
            }
        }
        return true;
    }
}

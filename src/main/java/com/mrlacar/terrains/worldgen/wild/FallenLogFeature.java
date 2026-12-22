package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

public final class FallenLogFeature extends Feature<FallenLogFeature.Config> {
    public record Config(BlockStateProvider log, IntProvider length, float stumpChance, float mossChance, float mushroomChance)
            implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockStateProvider.CODEC.fieldOf("log").forGetter(Config::log),
                IntProvider.codec(2, 12).fieldOf("length").forGetter(Config::length),
                Codec.floatRange(0, 1).fieldOf("stump_chance").forGetter(Config::stumpChance),
                Codec.floatRange(0, 1).fieldOf("moss_chance").forGetter(Config::mossChance),
                Codec.floatRange(0, 1).optionalFieldOf("mushroom_chance", 0f).forGetter(Config::mushroomChance)
        ).apply(instance, Config::new));
    }

    public FallenLogFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        BlockPos start = WildBlocks.groundAbove(level, context.origin());
        if (start == null) {
            return false;
        }
        Direction direction = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        Direction.Axis axis = direction.getAxis();
        int length = config.length().sample(random);
        if (!fits(level, start, direction, length)) {
            return false;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < length; i++) {
            at.set(start).move(direction, i);
            WildBlocks.clearPlant(level, at);
            BlockState log = config.log().getState(random, at);
            if (log.hasProperty(RotatedPillarBlock.AXIS)) {
                log = log.setValue(RotatedPillarBlock.AXIS, axis);
            }
            level.setBlock(at, log, 2);
            BlockPos above = at.above();
            if (random.nextFloat() < config.mossChance() && WildBlocks.free(level.getBlockState(above))) {
                WildBlocks.clearPlant(level, above);
                level.setBlock(above, Blocks.MOSS_CARPET.defaultBlockState(), 2);
            }
            if (random.nextFloat() < config.mushroomChance()) {
                BlockPos side = at.relative(random.nextBoolean() ? direction.getClockWise() : direction.getCounterClockWise());
                BlockState ground = level.getBlockState(side.below());
                if (WildBlocks.free(level.getBlockState(side)) && (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT))) {
                    WildBlocks.clearPlant(level, side);
                    level.setBlock(side.below(), Blocks.PODZOL.defaultBlockState(), 2);
                    level.setBlock(side, (random.nextInt(3) == 0 ? Blocks.RED_MUSHROOM : Blocks.BROWN_MUSHROOM).defaultBlockState(), 2);
                }
            }
        }
        if (random.nextFloat() < config.stumpChance()) {
            BlockPos stump = start.relative(direction.getOpposite(), 1 + random.nextInt(2));
            BlockState ground = level.getBlockState(stump.below());
            if (ground.isFaceSturdy(level, stump.below(), Direction.UP) && WildBlocks.free(level.getBlockState(stump))) {
                int height = 1 + random.nextInt(2);
                for (int k = 0; k < height; k++) {
                    BlockPos part = stump.above(k);
                    if (!WildBlocks.free(level.getBlockState(part))) {
                        break;
                    }
                    WildBlocks.clearPlant(level, part);
                    BlockState log = config.log().getState(random, part);
                    if (log.hasProperty(RotatedPillarBlock.AXIS)) {
                        log = log.setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
                    }
                    level.setBlock(part, log, 2);
                }
            }
        }
        return true;
    }

    static boolean fits(WorldGenLevel level, BlockPos start, Direction direction, int length) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int gaps = 0;
        for (int i = 0; i < length; i++) {
            at.set(start).move(direction, i);
            if (!WildBlocks.free(level.getBlockState(at))) {
                return false;
            }
            BlockState below = level.getBlockState(at.below());
            if (!below.isFaceSturdy(level, at.below(), Direction.UP)) {
                if (i == 0 || i == length - 1 || ++gaps > 1 || !level.getBlockState(at.below(2)).isFaceSturdy(level, at.below(2), Direction.UP)
                        || !below.getFluidState().isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }
}

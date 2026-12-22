package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.material.Fluids;

public final class CascadeFeature extends Feature<CascadeFeature.Config> {
    public record Config(int least, int most, PondFeature.Config pool) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.intRange(2, 40).fieldOf("least").forGetter(Config::least),
                Codec.intRange(2, 40).fieldOf("most").forGetter(Config::most),
                PondFeature.Config.CODEC.fieldOf("pool").forGetter(Config::pool)
        ).apply(instance, Config::new));
    }

    private static final int TRIES = 5;
    private static final int BEYOND = 4;
    private static final int UNEVEN = 3;
    private static final int BROOK = 4;
    private static final int WALL = 2;
    private static final int DIG = 4;
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState LIP = WATER.setValue(LiquidBlock.LEVEL, 1);
    private static final BlockState FALLING = WATER.setValue(LiquidBlock.LEVEL, 8);

    public CascadeFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        int minX = context.origin().getX() & ~15;
        int minZ = context.origin().getZ() & ~15;
        int start = random.nextInt(256);
        int step = 1 + 2 * random.nextInt(128);
        int tries = 0;
        for (int i = 0; i < 256 && tries < TRIES; i++) {
            int column = start + i * step & 255;
            int x = minX + (column & 15);
            int z = minZ + (column >> 4);
            int top = top(level, x, z);
            if (top < level.getSeaLevel() + config.least() + 1) {
                continue;
            }
            int first = random.nextInt(4);
            for (int k = 0; k < 4; k++) {
                Direction side = Direction.from2DDataValue(first + k & 3);
                int foot = top(level, x + side.getStepX(), z + side.getStepZ());
                if (top - foot < config.least() || top - foot > config.most()
                        || Math.abs(top(level, x + BEYOND * side.getStepX(), z + BEYOND * side.getStepZ()) - foot) > UNEVEN
                        || !held(level, x, top, z, side)) {
                    continue;
                }
                BlockPos lip = new BlockPos(x, top, z);
                if (level.getBiome(lip).value().coldEnoughToSnow(lip)) {
                    return false;
                }
                if (pour(level, random, config, lip, side)) {
                    return true;
                }
                tries++;
                break;
            }
        }
        return false;
    }

    private static boolean pour(WorldGenLevel level, RandomSource random, Config config, BlockPos lip, Direction side) {
        int water = PondFeature.NONE;
        for (int radius = config.pool().radius().sample(random); radius > 0 && water == PondFeature.NONE; radius--) {
            int away = radius == 1 ? 1 : 1 + Math.round(0.7f * radius);
            int x = lip.getX() + away * side.getStepX();
            int z = lip.getZ() + away * side.getStepZ();
            int foot = top(level, x, z);
            if (lip.getY() - foot >= config.least()) {
                water = PondFeature.dig(level, random, config.pool(), new BlockPos(x, foot + 1, z), radius, foot + WALL, DIG);
            }
        }
        if (water == PondFeature.NONE || water > lip.getY() - 2 || top(level, lip.getX(), lip.getZ()) != lip.getY() || !held(level, lip.getX(), lip.getY(), lip.getZ(), side)) {
            return water != PondFeature.NONE;
        }
        for (int k = 0; k < BROOK; k++) {
            BlockPos at = lip.relative(side, -k);
            if (k > 0 && (top(level, at.getX(), at.getZ()) != lip.getY() || !held(level, at.getX(), at.getY(), at.getZ(), side))) {
                break;
            }
            WildBlocks.clearPlant(level, at.above());
            level.setBlock(at, WATER, 2);
            level.setBlock(at.below(), config.pool().bottom().getState(random, at), 2);
            if (random.nextInt(BROOK) == 0) {
                break;
            }
        }
        BlockPos front = lip.relative(side);
        for (int y = lip.getY(); y > water; y--) {
            BlockPos at = front.atY(y);
            if (!WildBlocks.free(level.getBlockState(at))) {
                break;
            }
            WildBlocks.clearPlant(level, at);
            level.setBlock(at, y == lip.getY() ? LIP : FALLING, 2);
        }
        level.scheduleTick(lip, Fluids.WATER, 0);
        return true;
    }

    private static boolean held(WorldGenLevel level, int x, int top, int z, Direction side) {
        BlockPos at = new BlockPos(x, top, z);
        BlockState ground = level.getBlockState(at);
        if (!WildBlocks.soil(ground) && !ground.is(Blocks.COBBLESTONE) && !ground.is(Blocks.MOSSY_COBBLESTONE) || !WildBlocks.free(level.getBlockState(at.above()))
                || !solid(level, at.below())) {
            return false;
        }
        for (Direction other : Direction.Plane.HORIZONTAL) {
            if (other != side && !solid(level, at.relative(other))) {
                return false;
            }
        }
        return true;
    }

    private static boolean solid(WorldGenLevel level, BlockPos pos) {
        return level.getBlockState(pos).isSolidRender(level, pos) || level.getBlockState(pos).is(Blocks.WATER);
    }

    private static int top(WorldGenLevel level, int x, int z) {
        return level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) - 1;
    }
}

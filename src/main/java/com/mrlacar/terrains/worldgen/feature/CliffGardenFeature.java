package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;

public final class CliffGardenFeature extends Feature<CliffGardenConfiguration> {
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState CARPET = Blocks.MOSS_CARPET.defaultBlockState();
    private static final BlockState FERN = Blocks.FERN.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS.defaultBlockState();

    public CliffGardenFeature(Codec<CliffGardenConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<CliffGardenConfiguration> context) {
        WorldGenLevel level = context.level();
        CliffGardenConfiguration config = context.config();
        RandomSource random = context.random();
        ChunkPos chunk = new ChunkPos(context.origin());
        BlockPos.MutableBlockPos wall = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos air = new BlockPos.MutableBlockPos();
        boolean placed = false;
        for (int i = 0; i < config.tries(); i++) {
            int x = chunk.getMinBlockX() + random.nextInt(16);
            int z = chunk.getMinBlockZ() + random.nextInt(16);
            Direction out = Direction.Plane.HORIZONTAL.getRandomDirection(random);
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            int low = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + out.getStepX(), z + out.getStepZ());
            if (top - low < config.drop()) {
                continue;
            }
            wall.set(x, top - 1, z);
            if (!config.biomes().contains(level.getBiome(wall))) {
                continue;
            }
            float dice = random.nextFloat();
            if (dice < config.moss()) {
                if (random.nextInt(3) == 0) {
                    placed |= moss(level, wall, random);
                } else {
                    wall.set(x, low + random.nextInt(top - low), z);
                    placed |= mossyWall(level, wall, air, out, random);
                }
                continue;
            }
            dice = random.nextFloat();
            boolean bush = dice < config.bushes();
            if (!bush && dice >= config.bushes() + config.vines()) {
                continue;
            }
            wall.set(x, low + 1 + random.nextInt(top - low - 1), z);
            air.setWithOffset(wall, out);
            if (!level.isEmptyBlock(air) || !rock(level.getBlockState(wall))) {
                continue;
            }
            placed |= bush ? bush(level, air, out, config, random) : vines(level, air, out.getOpposite(), config, random);
        }
        return placed;
    }

    private static boolean rock(BlockState state) {
        return state.getFluidState().isEmpty() && state.is(BlockTags.OVERWORLD_CARVER_REPLACEABLES) || state.is(Blocks.MOSSY_COBBLESTONE)
                || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.DRIPSTONE_BLOCK);
    }

    private static boolean stone(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(GroundBlocks.ROCK) || state.is(Blocks.CALCITE) || state.is(Blocks.MOSSY_COBBLESTONE);
    }

    private static boolean moss(WorldGenLevel level, BlockPos.MutableBlockPos at, RandomSource random) {
        BlockState state = level.getBlockState(at);
        if (!stone(state)) {
            return false;
        }
        level.setBlock(at, MOSS, 2);
        at.move(Direction.UP);
        if (level.isEmptyBlock(at)) {
            int kind = random.nextInt(10);
            if (kind < 4) {
                level.setBlock(at, CARPET, 2);
            } else if (kind < 8) {
                level.setBlock(at, kind < 6 ? FERN : GRASS, 2);
            }
        }
        return true;
    }

    private static boolean mossyWall(WorldGenLevel level, BlockPos.MutableBlockPos wall, BlockPos.MutableBlockPos air, Direction out, RandomSource random) {
        Direction along = out.getClockWise();
        int startX = wall.getX();
        int startY = wall.getY();
        int startZ = wall.getZ();
        boolean placed = false;
        for (int dy = -2; dy <= 2; dy++) {
            for (int side = -2; side <= 2; side++) {
                if (Math.abs(dy) + Math.abs(side) > 2 || dy != 0 && side != 0 && random.nextInt(3) == 0) {
                    continue;
                }
                wall.set(startX + along.getStepX() * side, startY + dy, startZ + along.getStepZ() * side);
                air.setWithOffset(wall, out);
                BlockState state = level.getBlockState(wall);
                if ((stone(state) || state.is(Blocks.DRIPSTONE_BLOCK)) && level.isEmptyBlock(air)) {
                    level.setBlock(wall, MOSS, 2);
                    placed = true;
                }
            }
        }
        return placed;
    }

    private static boolean vines(WorldGenLevel level, BlockPos.MutableBlockPos at, Direction face, CliffGardenConfiguration config, RandomSource random) {
        BlockState vine = Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(face), true);
        Direction along = face.getClockWise();
        int width = 1 + random.nextInt(3);
        int startX = at.getX();
        int startY = at.getY();
        int startZ = at.getZ();
        boolean placed = false;
        for (int offset = 0; offset < width; offset++) {
            at.set(startX + along.getStepX() * offset, startY - random.nextInt(3), startZ + along.getStepZ() * offset);
            if (!level.isEmptyBlock(at) || !VineBlock.isAcceptableNeighbour(level, at.relative(face), face)) {
                continue;
            }
            int length = config.vineLength().sample(random);
            for (int k = 0; k < length && level.isEmptyBlock(at); k++) {
                level.setBlock(at, vine, 2);
                placed = true;
                at.move(Direction.DOWN);
            }
        }
        return placed;
    }

    private static boolean bush(WorldGenLevel level, BlockPos.MutableBlockPos at, Direction out, CliffGardenConfiguration config, RandomSource random) {
        BlockState log = config.log();
        if (log.hasProperty(RotatedPillarBlock.AXIS)) {
            log = log.setValue(RotatedPillarBlock.AXIS, out.getAxis());
        }
        BlockPos centre = at.immutable();
        level.setBlock(centre, log, 2);
        int radius = random.nextInt(3) == 0 ? 2 : 1;
        for (int dy = -1; dy <= radius; dy++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    int steps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (steps == 0 || steps > radius + 1 || steps == radius + 1 && random.nextInt(3) == 0) {
                        continue;
                    }
                    at.setWithOffset(centre, dx, dy, dz);
                    if (level.isEmptyBlock(at)) {
                        BlockState leaves = config.leaves().getState(random, at);
                        if (leaves.hasProperty(LeavesBlock.DISTANCE)) {
                            leaves = leaves.setValue(LeavesBlock.DISTANCE, steps);
                        }
                        level.setBlock(at, leaves, 2);
                    }
                }
            }
        }
        return true;
    }
}

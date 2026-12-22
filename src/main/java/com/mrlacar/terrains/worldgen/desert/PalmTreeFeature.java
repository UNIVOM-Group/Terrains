package com.mrlacar.terrains.worldgen.desert;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.block.TerrainsBlocks;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

import java.util.ArrayList;
import java.util.List;

public final class PalmTreeFeature extends Feature<PalmTreeFeature.Config> {
    public static final Config NATURAL = new Config(0.35f);
    static final int HEIGHT_MIN = 6;
    static final int HEIGHT_MAX = 10;
    static final int WATER_SEARCH = 6;
    static final int LEAF_REACH = 6;
    private static final BlockState LOG = TerrainsBlocks.PALM_LOG.get().defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
    private static final BlockState LEAVES = TerrainsBlocks.PALM_LEAVES.get().defaultBlockState();
    private static final int[][] FROND = {{1, 1}, {2, 1}, {3, 1}, {3, 0}, {4, 0}};
    private static final int[][] DIAGONAL = {{1, 1, 1}, {2, 1, 1}, {1, 2, 1}, {2, 2, 1}, {2, 2, 0}};

    public record Config(float dryChance) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.floatRange(0, 1).fieldOf("dry_chance").forGetter(Config::dryChance)).apply(instance, Config::new));
    }

    public PalmTreeFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        BlockState ground = level.getBlockState(origin.below());
        if (!ground.is(BlockTags.DIRT) && !ground.is(BlockTags.SAND) && !ground.is(Blocks.FARMLAND)) {
            return false;
        }
        if (!free(level.getBlockState(origin)) || !nearWater(level, origin) && random.nextFloat() >= context.config().dryChance()) {
            return false;
        }
        int height = HEIGHT_MIN + random.nextInt(HEIGHT_MAX - HEIGHT_MIN + 1);
        Direction lean = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        int firstBend = 2 + random.nextInt(2);
        int bends = random.nextInt(3);
        List<BlockPos> trunk = new ArrayList<>();
        BlockPos.MutableBlockPos cursor = origin.mutable();
        for (int i = 0; i < height; i++) {
            if (bends > 0 && i >= firstBend && (i - firstBend) % 3 == 0 && i < height - 1) {
                cursor.move(lean);
                bends--;
            }
            trunk.add(cursor.immutable());
            cursor.move(Direction.UP);
        }
        BlockPos crown = trunk.get(trunk.size() - 1);
        LongOpenHashSet leaves = new LongOpenHashSet();
        leaves.add(crown.above().asLong());
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int[] step : FROND) {
                leaves.add(crown.relative(side, step[0]).above(step[1]).asLong());
            }
        }
        int[][] diagonals = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] diagonal : diagonals) {
            if (random.nextFloat() < 0.6f) {
                for (int[] step : DIAGONAL) {
                    leaves.add(crown.offset(diagonal[0] * step[0], step[2], diagonal[1] * step[1]).asLong());
                }
            }
        }
        for (BlockPos log : trunk) {
            if (!free(level.getBlockState(log))) {
                return false;
            }
        }
        LongOpenHashSet logs = new LongOpenHashSet();
        for (BlockPos log : trunk) {
            logs.add(log.asLong());
        }
        Long2IntOpenHashMap distance = distances(logs, leaves);
        for (BlockPos log : trunk) {
            setBlock(level, log, LOG);
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (long packed : leaves) {
            int d = distance.getOrDefault(packed, LEAF_REACH + 1);
            if (d > LEAF_REACH || logs.contains(packed)) {
                continue;
            }
            at.set(packed);
            if (level.getBlockState(at).isAir()) {
                setBlock(level, at, LEAVES.setValue(LeavesBlock.DISTANCE, d));
            }
        }
        return true;
    }

    private static Long2IntOpenHashMap distances(LongOpenHashSet logs, LongOpenHashSet leaves) {
        Long2IntOpenHashMap distance = new Long2IntOpenHashMap();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        for (long log : logs) {
            distance.put(log, 0);
            queue.enqueue(log);
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        while (!queue.isEmpty()) {
            long packed = queue.dequeueLong();
            int d = distance.get(packed);
            if (d >= LEAF_REACH) {
                continue;
            }
            for (Direction direction : Direction.values()) {
                at.set(packed).move(direction);
                long next = at.asLong();
                if (leaves.contains(next) && !distance.containsKey(next)) {
                    distance.put(next, d + 1);
                    queue.enqueue(next);
                }
            }
        }
        return distance;
    }

    private static boolean nearWater(WorldGenLevel level, BlockPos origin) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dz = -WATER_SEARCH; dz <= WATER_SEARCH; dz++) {
            for (int dx = -WATER_SEARCH; dx <= WATER_SEARCH; dx++) {
                for (int dy = -3; dy <= 0; dy++) {
                    if (level.getFluidState(at.setWithOffset(origin, dx, dy, dz)).is(FluidTags.WATER)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean free(BlockState state) {
        return state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty();
    }
}

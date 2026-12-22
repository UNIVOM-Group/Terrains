package com.mrlacar.terrains.worldgen.forest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

public final class GiantLogFeature extends Feature<GiantLogFeature.Config> {
    public record Config(BlockStateProvider log, BlockStateProvider wood, IntProvider length) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockStateProvider.CODEC.fieldOf("log").forGetter(Config::log),
                BlockStateProvider.CODEC.fieldOf("wood").forGetter(Config::wood),
                IntProvider.codec(4, 32).fieldOf("length").forGetter(Config::length)).apply(instance, Config::new));
    }

    private static final int SHORTEST = 6;
    private static final float MOSS = 0.3f;

    public GiantLogFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        BlockPos origin = context.origin();
        if (!level.getBlockState(origin.below()).is(BlockTags.DIRT) || !AncientTreeFeature.open(level.getBlockState(origin))) {
            return false;
        }
        Direction direction = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        Direction side = direction.getClockWise();
        int size = random.nextInt(5) < 3 ? 2 : 3;
        int wanted = config.length().sample(random);
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        int minX = (chunkX - 1) << 4;
        int maxX = ((chunkX + 2) << 4) - 1;
        int minZ = (chunkZ - 1) << 4;
        int maxZ = ((chunkZ + 2) << 4) - 1;
        int y = origin.getY();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int length = 0;
        int touching = 0;
        scan:
        for (int i = 0; i < wanted; i++) {
            for (int s = 0; s < size; s++) {
                int x = origin.getX() + direction.getStepX() * i + side.getStepX() * s;
                int z = origin.getZ() + direction.getStepZ() * i + side.getStepZ() * s;
                if (x < minX || x > maxX || z < minZ || z > maxZ) {
                    break scan;
                }
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (top < y - 2) {
                    break scan;
                }
                for (int h = 0; h < size; h++) {
                    if (!free(level.getBlockState(at.set(x, y + h, z)))) {
                        break scan;
                    }
                }
                if (top >= y) {
                    touching++;
                }
            }
            length = i + 1;
        }
        if (length < SHORTEST || touching < length * size * 0.6) {
            return false;
        }
        BlockState log = config.log().getState(random, origin);
        if (log.hasProperty(RotatedPillarBlock.AXIS)) {
            log = log.setValue(RotatedPillarBlock.AXIS, direction.getAxis());
        }
        BlockState moss = Blocks.MOSS_BLOCK.defaultBlockState();
        boolean mossy = random.nextBoolean();
        for (int i = 0; i < length; i++) {
            if (random.nextFloat() < 0.25f) {
                mossy = !mossy;
            }
            for (int s = 0; s < size; s++) {
                for (int h = 0; h < size; h++) {
                    if (size == 3 && (s != 1 && h != 1) && (h == 2 || random.nextFloat() < 0.5f)) {
                        continue;
                    }
                    int x = origin.getX() + direction.getStepX() * i + side.getStepX() * s;
                    int z = origin.getZ() + direction.getStepZ() * i + side.getStepZ() * s;
                    boolean top = h == size - 1 || size == 3 && h == 1 && s != 1;
                    put(level, at.set(x, y + h, z), top && mossy && random.nextFloat() < MOSS / 0.5f ? moss : log);
                }
            }
        }
        BlockState wood = config.wood().getState(random, origin);
        double centre = (size - 1) / 2.0;
        int plateX = origin.getX() - direction.getStepX() + side.getStepX() * (size / 2);
        int plateZ = origin.getZ() - direction.getStepZ() + side.getStepZ() * (size / 2);
        if (plateX < minX || plateX > maxX || plateZ < minZ || plateZ > maxZ || level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, plateX, plateZ) < y) {
            return true;
        }
        double plate = size / 2.0 + 1.2 + random.nextDouble();
        int reach = (int) Math.ceil(plate);
        for (int s = -reach; s <= size - 1 + reach; s++) {
            for (int h = 0; h <= size - 1 + reach; h++) {
                double ds = s - centre;
                double dh = h - centre;
                if (ds * ds + dh * dh > plate * plate) {
                    continue;
                }
                int x = origin.getX() - direction.getStepX() + side.getStepX() * s;
                int z = origin.getZ() - direction.getStepZ() + side.getStepZ() * s;
                if (x < minX || x > maxX || z < minZ || z > maxZ) {
                    continue;
                }
                at.set(x, y + h, z);
                if (!free(level.getBlockState(at))) {
                    continue;
                }
                double edge = Math.sqrt(ds * ds + dh * dh) / plate;
                float pick = random.nextFloat();
                BlockState state = edge < 0.45 ? wood : pick < 0.45 ? Blocks.ROOTED_DIRT.defaultBlockState()
                        : pick < 0.75 ? Blocks.COARSE_DIRT.defaultBlockState() : pick < 0.9 ? wood : Blocks.DIRT.defaultBlockState();
                put(level, at, state);
            }
        }
        return true;
    }

    private static boolean free(BlockState state) {
        return AncientTreeFeature.open(state) && !state.is(BlockTags.LEAVES) || state.is(Blocks.SNOW);
    }

    private static void put(WorldGenLevel level, BlockPos.MutableBlockPos at, BlockState state) {
        BlockState old = level.getBlockState(at);
        if (old.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            BlockPos other = old.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? at.above() : at.below();
            if (level.getBlockState(other).is(old.getBlock())) {
                level.setBlock(other, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        level.setBlock(at, state, 2);
    }
}

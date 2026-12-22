package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

public final class PondFeature extends Feature<PondFeature.Config> {
    public record Config(IntProvider radius, IntProvider depth, BlockStateProvider bottom, float caneChance, float lilyChance)
            implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                IntProvider.codec(2, 7).fieldOf("radius").forGetter(Config::radius),
                IntProvider.codec(1, 4).fieldOf("depth").forGetter(Config::depth),
                BlockStateProvider.CODEC.fieldOf("bottom").forGetter(Config::bottom),
                Codec.floatRange(0, 1).fieldOf("cane_chance").forGetter(Config::caneChance),
                Codec.floatRange(0, 1).fieldOf("lily_chance").forGetter(Config::lilyChance)
        ).apply(instance, Config::new));
    }

    private static final double RIM = 1.6;
    private static final double WOBBLE = 0.12;
    private static final int MAX_DIG = 2;
    static final int NONE = Integer.MIN_VALUE;
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();

    public PondFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        Config config = context.config();
        RandomSource random = context.random();
        return dig(context.level(), random, config, context.origin(), config.radius().sample(random), Integer.MAX_VALUE, MAX_DIG) != NONE;
    }

    static int dig(WorldGenLevel level, RandomSource random, Config config, BlockPos centre, int radius, int wall, int most) {
        int maxDepth = config.depth().sample(random);
        double[] wobble = new double[6];
        for (int k = 0; k < 3; k++) {
            wobble[2 * k] = WOBBLE * random.nextDouble();
            wobble[2 * k + 1] = random.nextDouble() * Math.PI * 2;
        }
        boolean cold = level.getBiome(centre).value().coldEnoughToSnow(centre);
        int reach = Mth.ceil(radius * (1 + 3 * WOBBLE) + RIM) + 1;
        int size = 2 * reach + 1;
        int[] tops = new int[size * size];
        double[] shares = new double[size * size];
        boolean[] keep = new boolean[size * size];
        int water = Integer.MAX_VALUE;
        int centreTop = NONE;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int i = (dz + reach) * size + dx + reach;
                double distance = Math.sqrt(dx * dx + dz * dz);
                double angle = Math.atan2(dz, dx);
                double edge = radius;
                for (int k = 0; k < 3; k++) {
                    edge += radius * wobble[2 * k] * Math.cos((k + 1) * angle - wobble[2 * k + 1]);
                }
                shares[i] = distance / edge;
                if (distance > edge + RIM) {
                    tops[i] = NONE;
                    continue;
                }
                int x = centre.getX() + dx;
                int z = centre.getZ() + dz;
                int top = groundTop(level, at, x, z);
                if (top > wall) {
                    keep[i] = true;
                    tops[i] = top;
                    continue;
                }
                BlockState ground = level.getBlockState(at.set(x, top, z));
                BlockState above = level.getBlockState(at.set(x, top + 1, z));
                boolean trunk = above.is(BlockTags.LOGS);
                boolean open = trunk || wall != Integer.MAX_VALUE && above.is(BlockTags.LEAVES)
                        || WildBlocks.free(above) && WildBlocks.free(level.getBlockState(at.set(x, top + 2, z)));
                if (!WildBlocks.soil(ground) && !ground.is(Blocks.COBBLESTONE) && !ground.is(Blocks.MOSSY_COBBLESTONE) || !above.getFluidState().isEmpty() || !open) {
                    return NONE;
                }
                keep[i] = trunk;
                tops[i] = top;
                if (dx == 0 && dz == 0) {
                    centreTop = top;
                }
                if (distance > edge) {
                    water = Math.min(water, top);
                }
            }
        }
        if (water == Integer.MAX_VALUE || centreTop == NONE || centreTop - water > most || water <= level.getSeaLevel()) {
            return NONE;
        }
        for (int i = 0; i < tops.length; i++) {
            if (tops[i] != NONE && shares[i] <= 1 && tops[i] < water - maxDepth - 1) {
                return NONE;
            }
        }
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int i = (dz + reach) * size + dx + reach;
                if (tops[i] == NONE || shares[i] > 1 || keep[i]) {
                    continue;
                }
                int x = centre.getX() + dx;
                int z = centre.getZ() + dz;
                int depth = Math.max(1, (int) Math.round(maxDepth * Math.pow(Math.max(0, 1 - shares[i] * shares[i]), 0.6)));
                int bottom = water - depth + 1;
                WildBlocks.clearPlant(level, at.set(x, tops[i] + 1, z));
                for (int y = Math.max(tops[i], water) + 1; y > water; y--) {
                    level.setBlock(at.set(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
                for (int y = bottom; y <= water; y++) {
                    level.setBlock(at.set(x, y, z), WATER, 2);
                }
                level.setBlock(at.set(x, bottom - 1, z), config.bottom().getState(random, at), 2);
                for (int y = bottom; y <= water; y++) {
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        int nx = dx + side.getStepX();
                        int nz = dz + side.getStepZ();
                        int n = (nz + reach) * size + nx + reach;
                        boolean pond = Math.abs(nx) <= reach && Math.abs(nz) <= reach && tops[n] != NONE && shares[n] <= 1 && !keep[n];
                        if (pond) {
                            continue;
                        }
                        at.set(x + side.getStepX(), y, z + side.getStepZ());
                        BlockState state = level.getBlockState(at);
                        if (WildBlocks.free(state) || !state.getFluidState().isEmpty()) {
                            WildBlocks.clearPlant(level, at);
                            level.setBlock(at, DIRT, 2);
                        }
                    }
                }
                BlockState under = level.getBlockState(at.set(x, bottom - 2, z));
                if (under.isAir() || !under.getFluidState().isEmpty()) {
                    level.setBlock(at, DIRT, 2);
                }
                if (random.nextFloat() < config.lilyChance() && level.getBlockState(at.set(x, water + 1, z)).isAir()) {
                    level.setBlock(at, Blocks.LILY_PAD.defaultBlockState(), 2);
                }
            }
        }
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int i = (dz + reach) * size + dx + reach;
                if (tops[i] == NONE || shares[i] <= 1 || keep[i]) {
                    continue;
                }
                int x = centre.getX() + dx;
                int z = centre.getZ() + dz;
                BlockState ground = level.getBlockState(at.set(x, tops[i], z));
                if (ground.is(Blocks.DIRT)) {
                    level.setBlock(at, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    ground = Blocks.GRASS_BLOCK.defaultBlockState();
                }
                if (cold || tops[i] != water || !nextToWater(level, at.set(x, water, z)) || random.nextFloat() >= config.caneChance()
                        || level.getBiome(at).value().coldEnoughToSnow(at)
                        || !(ground.is(BlockTags.DIRT) || ground.is(BlockTags.SAND) || ground.is(Blocks.GRASS_BLOCK))) {
                    continue;
                }
                int height = 1 + random.nextInt(3);
                for (int k = 1; k <= height; k++) {
                    at.set(x, water + k, z);
                    if (!WildBlocks.free(level.getBlockState(at))) {
                        break;
                    }
                    WildBlocks.clearPlant(level, at);
                    level.setBlock(at, Blocks.SUGAR_CANE.defaultBlockState(), 2);
                }
            }
        }
        return water;
    }

    private static int groundTop(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        int floor = Math.max(level.getMinBuildHeight(), y - 48);
        while (y > floor) {
            BlockState state = level.getBlockState(at.set(x, y, z));
            if (!state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES)) {
                return y;
            }
            y--;
        }
        return y;
    }

    private static boolean nextToWater(WorldGenLevel level, BlockPos pos) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos next = pos.relative(side);
            if (level.getBlockState(next).is(Blocks.WATER) && !level.getBiome(next).value().coldEnoughToSnow(next)) {
                return true;
            }
        }
        return false;
    }
}

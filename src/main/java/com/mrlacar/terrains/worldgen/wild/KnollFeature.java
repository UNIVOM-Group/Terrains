package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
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
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

public final class KnollFeature extends Feature<KnollFeature.Config> {
    public record Config(IntProvider radius, IntProvider height, HolderSet<PlacedFeature> cover) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                IntProvider.codec(2, 10).fieldOf("radius").forGetter(Config::radius),
                IntProvider.codec(0, 3).fieldOf("height").forGetter(Config::height),
                PlacedFeature.LIST_CODEC.fieldOf("cover").forGetter(Config::cover)
        ).apply(instance, Config::new));
    }

    private static final double WOBBLE = 0.15;
    private static final double JITTER = 0.35;
    private static final double SHAPE = 0.7;
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();

    public KnollFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        BlockPos origin = context.origin();
        int radius = config.radius().sample(random);
        int height = config.height().sample(random);
        int raised = height > 0 ? raise(level, random, origin, radius, height) : 0;
        boolean placed = raised > 0;
        BlockPos top = origin.above(raised);
        for (Holder<PlacedFeature> feature : config.cover()) {
            placed |= feature.value().place(level, context.chunkGenerator(), random, top);
        }
        return placed;
    }

    private static int raise(WorldGenLevel level, RandomSource random, BlockPos origin, int radius, int height) {
        double[] wobble = new double[6];
        for (int k = 0; k < 3; k++) {
            wobble[2 * k] = WOBBLE * random.nextDouble();
            wobble[2 * k + 1] = random.nextDouble() * Math.PI * 2;
        }
        int reach = Mth.ceil(radius * (1 + 3 * WOBBLE)) + 1;
        int size = 2 * reach + 1;
        int[] tops = new int[size * size];
        int[] lifts = new int[size * size];
        int base = origin.getY() - 1;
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
                double share = distance / edge;
                if (share >= 1) {
                    continue;
                }
                int lift = (int) Math.round(height * Math.pow(1 - share * share, SHAPE) + (random.nextDouble() - 0.5) * JITTER);
                if (lift <= 0) {
                    continue;
                }
                int x = origin.getX() + dx;
                int z = origin.getZ() + dz;
                int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
                if (Math.abs(top - base) > 1 || !grassy(level.getBlockState(at.set(x, top, z)))) {
                    return 0;
                }
                for (int k = 1; k <= lift + 1; k++) {
                    BlockState over = level.getBlockState(at.set(x, top + k, z));
                    if (!over.getFluidState().isEmpty() || !WildBlocks.free(over)) {
                        return 0;
                    }
                }
                tops[i] = top;
                lifts[i] = lift;
            }
        }
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int i = (dz + reach) * size + dx + reach;
                int lift = lifts[i];
                if (lift <= 0) {
                    continue;
                }
                int x = origin.getX() + dx;
                int z = origin.getZ() + dz;
                int top = tops[i];
                BlockState surface = level.getBlockState(at.set(x, top, z));
                WildBlocks.clearPlant(level, at.set(x, top + 1, z));
                level.setBlock(at.set(x, top, z), DIRT, 2);
                for (int k = 1; k < lift; k++) {
                    level.setBlock(at.set(x, top + k, z), DIRT, 2);
                }
                level.setBlock(at.set(x, top + lift, z), surface, 2);
            }
        }
        return lifts[reach * size + reach];
    }

    private static boolean grassy(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.PODZOL);
    }
}

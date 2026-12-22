package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.worldgen.feature.StrataConfiguration;
import com.mrlacar.terrains.worldgen.feature.StrataFeature;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

import java.util.Optional;

public final class RockOutcropFeature extends Feature<RockOutcropFeature.Config> {
    public record Config(BlockStateProvider rock, IntProvider height, IntProvider radius, float mossChance, float carpetChance,
                         Optional<Holder<ConfiguredFeature<?, ?>>> strata) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockStateProvider.CODEC.fieldOf("rock").forGetter(Config::rock),
                IntProvider.codec(2, 16).fieldOf("height").forGetter(Config::height),
                IntProvider.codec(1, 5).fieldOf("radius").forGetter(Config::radius),
                Codec.floatRange(0, 1).fieldOf("moss_chance").forGetter(Config::mossChance),
                Codec.floatRange(0, 1).optionalFieldOf("carpet_chance", 0.4f).forGetter(Config::carpetChance),
                ConfiguredFeature.CODEC.optionalFieldOf("strata").forGetter(Config::strata)
        ).apply(instance, Config::new));
    }

    private static final int MAX_BLOBS = 5;
    private static final int REACH = 8;
    private static final double ROUGHNESS = 0.18;

    public RockOutcropFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        BlockPos base = WildBlocks.groundAbove(level, context.origin());
        if (base == null) {
            return false;
        }
        int height = config.height().sample(random);
        StrataConfiguration strata = config.strata().map(StrataFeature::strata).orElse(null);
        boolean warm = strata != null && StrataFeature.warm(level, strata, base.getX(), base.getZ());
        int radius = config.radius().sample(random);
        int count = 2 + random.nextInt(MAX_BLOBS - 1);
        double[][] blobs = new double[count][6];
        for (int i = 0; i < count; i++) {
            double share = i == 0 ? 0 : random.nextDouble();
            double r = i == 0 ? radius : radius * Mth.lerp(random.nextDouble(), 0.5, 0.9);
            double angle = random.nextDouble() * Math.PI * 2;
            double off = i == 0 ? 0 : Mth.lerp(random.nextDouble(), 0.4, 1.0) * radius;
            blobs[i][0] = base.getX() + 0.5 + Math.cos(angle) * off;
            blobs[i][1] = base.getY() - 1 + share * height * 0.55 + (i == 0 ? height * 0.35 : r * 0.6);
            blobs[i][2] = base.getZ() + 0.5 + Math.sin(angle) * off;
            blobs[i][3] = r;
            blobs[i][4] = i == 0 ? height * 0.6 : Math.max(r, height * (0.25 + 0.3 * random.nextDouble()));
            blobs[i][5] = r * Mth.lerp(random.nextDouble(), 0.75, 1.15);
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean placed = false;
        int top = base.getY() + height + 1;
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dz = -REACH; dz <= REACH; dz++) {
                int highest = Integer.MIN_VALUE;
                for (int y = base.getY() - 2; y <= top; y++) {
                    at.set(base.getX() + dx, y, base.getZ() + dz);
                    if (!inside(blobs, at, random)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(at);
                    if (!state.getFluidState().isEmpty() || state.is(Blocks.BEDROCK)) {
                        continue;
                    }
                    if (WildBlocks.free(state) || WildBlocks.soil(state)) {
                        WildBlocks.clearPlant(level, at);
                        level.setBlock(at, strata == null ? config.rock().getState(random, at)
                                : StrataFeature.rockAt(level.getSeed(), strata, at.getX(), y, at.getZ(), warm), 2);
                        highest = Math.max(highest, y);
                        placed = true;
                    }
                }
                if (highest != Integer.MIN_VALUE && highest >= base.getY() && random.nextFloat() < config.mossChance()) {
                    at.set(base.getX() + dx, highest, base.getZ() + dz);
                    level.setBlock(at, Blocks.MOSS_BLOCK.defaultBlockState(), 2);
                    BlockPos above = at.above();
                    if (WildBlocks.free(level.getBlockState(above))) {
                        WildBlocks.clearPlant(level, above);
                        if (random.nextFloat() < config.carpetChance()) {
                            level.setBlock(above, Blocks.MOSS_CARPET.defaultBlockState(), 2);
                        }
                    }
                }
                if (highest != Integer.MIN_VALUE) {
                    WildBlocks.clearLoose(level, at.set(base.getX() + dx, highest + 1, base.getZ() + dz));
                }
            }
        }
        return placed;
    }

    private static boolean inside(double[][] blobs, BlockPos at, RandomSource random) {
        double x = at.getX() + 0.5;
        double y = at.getY() + 0.5;
        double z = at.getZ() + 0.5;
        for (double[] blob : blobs) {
            double ex = (x - blob[0]) / blob[3];
            double ey = (y - blob[1]) / blob[4];
            double ez = (z - blob[2]) / blob[5];
            double d = ex * ex + ey * ey + ez * ez;
            if (d <= 1 - ROUGHNESS * random.nextDouble()) {
                return true;
            }
        }
        return false;
    }
}

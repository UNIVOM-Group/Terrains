package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class FumaroleFeature extends Feature<FumaroleFeature.Config> {
    public record Config(IntProvider radius, IntProvider vents, HolderSet<Block> ground) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                IntProvider.codec(2, 12).fieldOf("radius").forGetter(Config::radius),
                IntProvider.codec(0, 6).fieldOf("vents").forGetter(Config::vents),
                RegistryCodecs.homogeneousList(Registries.BLOCK).fieldOf("ground").forGetter(Config::ground)
        ).apply(instance, Config::new));
    }

    private static final int EDGE_CHANNEL = 150;
    private static final int KIND_CHANNEL = 151;
    private static final BlockState YELLOW = Blocks.YELLOW_TERRACOTTA.defaultBlockState();
    private static final BlockState PALE = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private static final BlockState CALCITE = Blocks.CALCITE.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();

    public FumaroleFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        BlockPos origin = context.origin();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        if (!cover(level, config, at, origin.getX(), origin.getZ(), YELLOW)) {
            return false;
        }
        NormalNoise noise = RandomStateSource.of(level).getOrCreateNoise(WildFeatures.NOISE);
        int radius = config.radius().sample(random);
        for (int dz = -radius - 1; dz <= radius + 1; dz++) {
            for (int dx = -radius - 1; dx <= radius + 1; dx++) {
                int x = origin.getX() + dx;
                int z = origin.getZ() + dz;
                double q = Math.sqrt(dx * dx + dz * dz) / radius + 0.25 * WildFeatures.noise(noise, x, z, 9, EDGE_CHANNEL);
                double speckle = WildFeatures.noise(noise, x, z, 5, KIND_CHANNEL);
                if (q >= 1.1 || q > 0.72 && speckle > 2.4 * (1.1 - q)) {
                    continue;
                }
                cover(level, config, at, x, z, speckle > 0.3 ? PALE : speckle > -0.14 ? YELLOW : speckle > -0.3 ? CALCITE : TUFF);
            }
        }
        int vents = config.vents().sample(random);
        for (int k = 0; k < vents; k++) {
            double angle = random.nextDouble() * Mth.TWO_PI;
            double off = 0.7 * radius * Math.sqrt(random.nextDouble());
            int x = origin.getX() + Mth.floor(Math.cos(angle) * off + 0.5);
            int z = origin.getZ() + Mth.floor(Math.sin(angle) * off + 0.5);
            cover(level, config, at, x, z, TerrainsBlocks.SMOKE_VENT.get().defaultBlockState());
        }
        return true;
    }

    private static boolean cover(WorldGenLevel level, Config config, BlockPos.MutableBlockPos at, int x, int z, BlockState state) {
        int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
        BlockState ground = level.getBlockState(at.set(x, top, z));
        if (!ground.is(config.ground()) && !ground.is(Blocks.YELLOW_TERRACOTTA) && !ground.is(Blocks.SMOOTH_SANDSTONE) && !ground.is(Blocks.CALCITE)
                || !level.getFluidState(at.set(x, top + 1, z)).isEmpty()) {
            return false;
        }
        level.setBlock(at.set(x, top, z), state, 2);
        WildBlocks.clearLoose(level, at.set(x, top + 1, z));
        return true;
    }
}

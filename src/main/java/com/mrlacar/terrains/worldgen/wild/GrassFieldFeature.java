package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class GrassFieldFeature extends Feature<GrassFieldFeature.Config> {
    public record Config(HolderSet<Biome> biomes, float coverage, float patchiness, int patchSize, int channel, BlockStateProvider plants,
                         BlockStateProvider tallPlants, float tallShare) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                RegistryCodecs.homogeneousList(Registries.BIOME).fieldOf("biomes").forGetter(Config::biomes),
                Codec.floatRange(0, 1).fieldOf("coverage").forGetter(Config::coverage),
                Codec.floatRange(0, 2).fieldOf("patchiness").forGetter(Config::patchiness),
                Codec.intRange(4, 512).fieldOf("patch_size").forGetter(Config::patchSize),
                Codec.intRange(0, 255).fieldOf("channel").forGetter(Config::channel),
                BlockStateProvider.CODEC.fieldOf("plants").forGetter(Config::plants),
                BlockStateProvider.CODEC.fieldOf("tall_plants").forGetter(Config::tallPlants),
                Codec.floatRange(0, 1).fieldOf("tall_share").forGetter(Config::tallShare)
        ).apply(instance, Config::new));
    }

    private static final float MAX_DENSITY = 0.95f;

    public GrassFieldFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        NormalNoise noise = RandomStateSource.of(level).getOrCreateNoise(WildFeatures.NOISE);
        int minX = context.origin().getX() & ~15;
        int minZ = context.origin().getZ() & ~15;
        WildColumns.Cover cover = WildColumns.cover(level, minX, minZ, config.biomes());
        if (cover == WildColumns.Cover.NONE) {
            return false;
        }
        float[] grid = WildColumns.grid(noise, minX, minZ, config.patchSize(), config.channel());
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean placed = false;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int x = minX + dx;
                int z = minZ + dz;
                float roll = random.nextFloat();
                float shape = random.nextFloat();
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                if (!level.getBlockState(at.set(x, y - 1, z)).is(BlockTags.DIRT) || !level.getBlockState(at.set(x, y, z)).isAir()) {
                    continue;
                }
                float density = config.coverage() + config.patchiness() * WildColumns.at(grid, dx, dz);
                if (roll >= Math.min(MAX_DENSITY, density) || cover == WildColumns.Cover.MIXED && !config.biomes().contains(level.getBiome(at))) {
                    continue;
                }
                if (shape < config.tallShare() && level.getBlockState(at.set(x, y + 1, z)).isAir()) {
                    BlockState tall = config.tallPlants().getState(random, at.set(x, y, z));
                    if (tall.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && tall.canSurvive(level, at)) {
                        DoublePlantBlock.placeAt(level, tall, at, 2);
                        placed = true;
                        continue;
                    }
                }
                BlockState plant = config.plants().getState(random, at.set(x, y, z));
                if (plant.canSurvive(level, at)) {
                    level.setBlock(at, plant, 2);
                    placed = true;
                }
            }
        }
        return placed;
    }
}

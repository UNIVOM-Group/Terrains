package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.List;
import java.util.Optional;

public final class GroundPatchFeature extends Feature<GroundPatchFeature.Config> {
    public record Patch(BlockStateProvider state, float threshold, int depth) {
        public static final Codec<Patch> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockStateProvider.CODEC.fieldOf("state").forGetter(Patch::state),
                Codec.floatRange(-1, 1).fieldOf("threshold").forGetter(Patch::threshold),
                Codec.intRange(1, 3).optionalFieldOf("depth", 1).forGetter(Patch::depth)
        ).apply(instance, Patch::new));
    }

    public record Config(HolderSet<Biome> biomes, int patchSize, int channel, float ragged, List<Patch> patches, Optional<WildPatches.Kind> patch,
                         Optional<HolderSet<Block>> replace, float slope)
            implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                RegistryCodecs.homogeneousList(Registries.BIOME).fieldOf("biomes").forGetter(Config::biomes),
                Codec.intRange(4, 512).fieldOf("patch_size").forGetter(Config::patchSize),
                Codec.intRange(0, 255).fieldOf("channel").forGetter(Config::channel),
                Codec.floatRange(0, 1).fieldOf("ragged").forGetter(Config::ragged),
                Patch.CODEC.listOf().fieldOf("patches").forGetter(Config::patches),
                WildPatches.Kind.CODEC.optionalFieldOf("patch").forGetter(Config::patch),
                RegistryCodecs.homogeneousList(Registries.BLOCK).optionalFieldOf("replace").forGetter(Config::replace),
                Codec.floatRange(0, 4).optionalFieldOf("slope", 0f).forGetter(Config::slope)
        ).apply(instance, Config::new));

        boolean replaces(BlockState state) {
            return this.replace.isPresent() ? state.is(this.replace.get()) : state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT);
        }
    }

    public GroundPatchFeature(Codec<Config> codec) {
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
        float[] presence = null;
        float[] kinds = null;
        if (config.patch().isPresent()) {
            presence = WildColumns.grid(noise, minX, minZ, WildPatches.SCALE, WildPatches.CHANNEL);
            boolean any = false;
            for (float value : presence) {
                any |= value >= WildPatches.FROM;
            }
            if (!any) {
                return false;
            }
            kinds = WildColumns.grid(noise, minX, minZ, WildPatches.KIND_SCALE, WildPatches.KIND_CHANNEL);
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        List<Patch> patches = config.patches();
        float[][] grids = new float[patches.size()][];
        boolean placed = false;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                int x = minX + dx;
                int z = minZ + dz;
                float jitter = (random.nextFloat() - 0.5f) * config.ragged();
                if (presence != null && WildPatches.kind(WildColumns.at(presence, dx, dz), WildColumns.at(kinds, dx, dz)) != config.patch().get()) {
                    continue;
                }
                Patch chosen = null;
                for (int k = 0; k < patches.size(); k++) {
                    Patch patch = patches.get(k);
                    if (grids[k] == null) {
                        grids[k] = WildColumns.grid(noise, minX, minZ, config.patchSize(), config.channel() + k);
                    }
                    if (WildColumns.at(grids[k], dx, dz) > patch.threshold() + jitter) {
                        chosen = patch;
                        break;
                    }
                }
                if (chosen == null) {
                    continue;
                }
                if (config.slope() > 0 && steepness(level, x, z) < config.slope()) {
                    continue;
                }
                int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
                BlockState ground = level.getBlockState(at.set(x, top, z));
                if (!config.replaces(ground)) {
                    continue;
                }
                BlockPos above = at.above();
                BlockState over = level.getBlockState(above);
                if (!over.isAir() && !WildBlocks.free(over) || !over.getFluidState().isEmpty()
                        || cover == WildColumns.Cover.MIXED && !config.biomes().contains(level.getBiome(above))) {
                    continue;
                }
                BlockState state = chosen.state().getState(random, at);
                level.setBlock(at, state, 2);
                for (int d = 1; d < chosen.depth(); d++) {
                    BlockState below = level.getBlockState(at.set(x, top - d, z));
                    if (!config.replaces(below)) {
                        break;
                    }
                    level.setBlock(at, state, 2);
                }
                WildBlocks.clearLoose(level, above);
                placed = true;
            }
        }
        return placed;
    }

    private static double steepness(WorldGenLevel level, int x, int z) {
        double dx = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x + 2, z) - level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x - 2, z);
        double dz = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z + 2) - level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z - 2);
        return 0.25 * Math.sqrt(dx * dx + dz * dz);
    }
}

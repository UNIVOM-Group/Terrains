package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

public record CliffGardenConfiguration(HolderSet<Biome> biomes, int tries, int drop, float vines, IntProvider vineLength, float bushes, BlockState log,
                                       BlockStateProvider leaves, float moss)
        implements FeatureConfiguration {
    public static final Codec<CliffGardenConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            RegistryCodecs.homogeneousList(Registries.BIOME).fieldOf("biomes").forGetter(CliffGardenConfiguration::biomes),
            Codec.intRange(1, 4096).fieldOf("tries").forGetter(CliffGardenConfiguration::tries),
            Codec.intRange(2, 64).fieldOf("drop").forGetter(CliffGardenConfiguration::drop),
            Codec.floatRange(0, 1).fieldOf("vines").forGetter(CliffGardenConfiguration::vines),
            IntProvider.codec(1, 64).fieldOf("vine_length").forGetter(CliffGardenConfiguration::vineLength),
            Codec.floatRange(0, 1).fieldOf("bushes").forGetter(CliffGardenConfiguration::bushes),
            BlockState.CODEC.fieldOf("log").forGetter(CliffGardenConfiguration::log),
            BlockStateProvider.CODEC.fieldOf("leaves").forGetter(CliffGardenConfiguration::leaves),
            Codec.floatRange(0, 1).fieldOf("moss").forGetter(CliffGardenConfiguration::moss)
    ).apply(instance, CliffGardenConfiguration::new));
}

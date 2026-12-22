package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.random.SimpleWeightedRandomList;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;

import java.util.List;

public record StrataConfiguration(HolderSet<Biome> biomes, RuleTest target, SimpleWeightedRandomList<BlockState> rocks,
                                  IntProvider thickness, int reach, int fade, int minY, float tilt, long salt,
                                  boolean surface, int skin, float warmAbove, List<Swap> warmSwaps, boolean repeat)
        implements FeatureConfiguration {
    public static final Codec<StrataConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            RegistryCodecs.homogeneousList(Registries.BIOME).fieldOf("biomes").forGetter(StrataConfiguration::biomes),
            RuleTest.CODEC.fieldOf("target").forGetter(StrataConfiguration::target),
            SimpleWeightedRandomList.wrappedCodec(BlockState.CODEC).fieldOf("rocks").forGetter(StrataConfiguration::rocks),
            IntProvider.codec(1, 64).fieldOf("thickness").forGetter(StrataConfiguration::thickness),
            Codec.intRange(0, 16).fieldOf("reach").forGetter(StrataConfiguration::reach),
            Codec.intRange(0, 16).fieldOf("fade").forGetter(StrataConfiguration::fade),
            Codec.INT.fieldOf("min_y").forGetter(StrataConfiguration::minY),
            Codec.floatRange(0, 64).fieldOf("tilt").forGetter(StrataConfiguration::tilt),
            Codec.LONG.fieldOf("salt").forGetter(StrataConfiguration::salt),
            Codec.BOOL.optionalFieldOf("surface", false).forGetter(StrataConfiguration::surface),
            Codec.intRange(0, 64).optionalFieldOf("skin", 0).forGetter(StrataConfiguration::skin),
            Codec.FLOAT.optionalFieldOf("warm_above", Float.POSITIVE_INFINITY).forGetter(StrataConfiguration::warmAbove),
            Swap.CODEC.listOf().optionalFieldOf("warm_swaps", List.of()).forGetter(StrataConfiguration::warmSwaps),
            Codec.BOOL.optionalFieldOf("repeat", false).forGetter(StrataConfiguration::repeat)
    ).apply(instance, StrataConfiguration::new));

    public record Swap(BlockState rock, BlockState with) {
        public static final Codec<Swap> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockState.CODEC.fieldOf("rock").forGetter(Swap::rock),
                BlockState.CODEC.fieldOf("with").forGetter(Swap::with)
        ).apply(instance, Swap::new));
    }
}

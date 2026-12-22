package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

public record WallVinesConfiguration(int search, IntProvider width, IntProvider length) implements FeatureConfiguration {
    public static final Codec<WallVinesConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.intRange(0, 14).fieldOf("search").forGetter(WallVinesConfiguration::search),
            IntProvider.codec(1, 5).fieldOf("width").forGetter(WallVinesConfiguration::width),
            IntProvider.codec(1, 64).fieldOf("length").forGetter(WallVinesConfiguration::length)
    ).apply(instance, WallVinesConfiguration::new));
}

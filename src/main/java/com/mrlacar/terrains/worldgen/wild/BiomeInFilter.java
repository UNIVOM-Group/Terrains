package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

public final class BiomeInFilter extends PlacementFilter {
    public static final Codec<BiomeInFilter> CODEC = RegistryCodecs.homogeneousList(Registries.BIOME).fieldOf("biomes")
            .xmap(BiomeInFilter::new, BiomeInFilter::biomes).codec();

    private final HolderSet<Biome> biomes;

    public BiomeInFilter(HolderSet<Biome> biomes) {
        this.biomes = biomes;
    }

    public HolderSet<Biome> biomes() {
        return biomes;
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        return biomes.contains(context.getLevel().getBiome(pos));
    }

    @Override
    public PlacementModifierType<?> type() {
        return WildFeatures.BIOME_IN.get();
    }
}

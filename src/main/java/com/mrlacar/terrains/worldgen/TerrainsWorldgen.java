package com.mrlacar.terrains.worldgen;

import com.mrlacar.terrains.Terrains;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

public final class TerrainsWorldgen {
    public static final ResourceKey<NoiseGeneratorSettings> NOISE_SETTINGS =
            ResourceKey.create(Registries.NOISE_SETTINGS, Terrains.id("overworld"));

    public static final ResourceKey<MultiNoiseBiomeSourceParameterList> BIOME_PARAMETERS =
            ResourceKey.create(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST, Terrains.id("overworld"));

    private TerrainsWorldgen() {
    }

    public static boolean isTerrainsGenerator(ChunkGenerator generator) {
        return generator instanceof NoiseBasedChunkGenerator noise && noise.stable(NOISE_SETTINGS);
    }

    public static boolean usesTerrainsBiomes(ChunkGenerator generator) {
        return generator.getBiomeSource() instanceof MultiNoiseBiomeSource biomes && biomes.stable(BIOME_PARAMETERS);
    }

    public static boolean isStableTerrainsOverworld(LevelStem stem) {
        Holder<DimensionType> type = stem.type();
        boolean overworldType = type.is(BuiltinDimensionTypes.OVERWORLD) || type.is(BuiltinDimensionTypes.OVERWORLD_CAVES);
        return overworldType && usesTerrainsBiomes(stem.generator());
    }
}

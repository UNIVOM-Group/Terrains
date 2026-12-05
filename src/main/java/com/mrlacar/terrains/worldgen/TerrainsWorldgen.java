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

/**
 * Keys of the Terrains "Default" overworld and helpers to recognise it.
 *
 * <p>Only the {@code minecraft:normal} world preset points at these entries
 * (data/minecraft/worldgen/world_preset/normal.json). Every other preset keeps using vanilla's
 * {@code minecraft:*} settings, so anything that must only affect the Default checks for these keys.
 */
public final class TerrainsWorldgen {
    /** data/terrains/worldgen/noise_settings/overworld.json */
    public static final ResourceKey<NoiseGeneratorSettings> NOISE_SETTINGS =
            ResourceKey.create(Registries.NOISE_SETTINGS, Terrains.id("overworld"));

    /** data/terrains/worldgen/multi_noise_biome_source_parameter_list/overworld.json */
    public static final ResourceKey<MultiNoiseBiomeSourceParameterList> BIOME_PARAMETERS =
            ResourceKey.create(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST, Terrains.id("overworld"));

    private TerrainsWorldgen() {
    }

    /** True for a chunk generator that runs on the Terrains noise settings. */
    public static boolean isTerrainsGenerator(ChunkGenerator generator) {
        return generator instanceof NoiseBasedChunkGenerator noise && noise.stable(NOISE_SETTINGS);
    }

    /** True for a chunk generator whose biomes come from the Terrains biome parameter list. */
    public static boolean usesTerrainsBiomes(ChunkGenerator generator) {
        return generator.getBiomeSource() instanceof MultiNoiseBiomeSource biomes && biomes.stable(BIOME_PARAMETERS);
    }

    /**
     * Mirrors vanilla's stable-overworld rule (overworld dimension type and a known biome parameter list)
     * for the Terrains parameter list.
     */
    public static boolean isStableTerrainsOverworld(LevelStem stem) {
        Holder<DimensionType> type = stem.type();
        boolean overworldType = type.is(BuiltinDimensionTypes.OVERWORLD) || type.is(BuiltinDimensionTypes.OVERWORLD_CAVES);
        return overworldType && usesTerrainsBiomes(stem.generator());
    }
}

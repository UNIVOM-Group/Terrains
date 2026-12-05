package com.mrlacar.terrains.worldgen;

import com.google.common.collect.ImmutableList;
import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.mixin.BiomeParameterPresetAccessor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The climate-to-biome table of the Terrains Default overworld.
 *
 * <p>It is registered as the hardcoded biome parameter preset {@code terrains:overworld}, which
 * data/terrains/worldgen/multi_noise_biome_source_parameter_list/overworld.json refers to. Keeping the
 * biome source type {@code minecraft:multi_noise} means mods that look for multi-noise overworlds still
 * recognise the Default.
 *
 * <p>The table itself is data: {@value TerrainsBiomeTable#RESOURCE} in the mod jar, built into parameters by
 * {@link TerrainsBiomeBuilder}.
 */
public final class TerrainsBiomeParameters {
    public static final ResourceLocation PRESET_ID = Terrains.id("overworld");

    public static final MultiNoiseBiomeSourceParameterList.Preset PRESET = new MultiNoiseBiomeSourceParameterList.Preset(
            PRESET_ID,
            new MultiNoiseBiomeSourceParameterList.Preset.SourceProvider() {
                @Override
                public <T> Climate.ParameterList<T> apply(Function<ResourceKey<Biome>, T> biomes) {
                    return overworld(biomes);
                }
            });

    private static List<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> entries;

    private TerrainsBiomeParameters() {
    }

    static <T> Climate.ParameterList<T> overworld(Function<ResourceKey<Biome>, T> biomes) {
        ImmutableList.Builder<Pair<Climate.ParameterPoint, T>> list = ImmutableList.builder();
        for (Pair<Climate.ParameterPoint, ResourceKey<Biome>> entry : entries()) {
            T biome;
            try {
                biome = biomes.apply(entry.getSecond());
            } catch (RuntimeException e) {
                throw new IllegalStateException("The Terrains biome table names a biome that does not exist: " + entry.getSecond().location(), e);
            }
            list.add(Pair.of(entry.getFirst(), biome));
        }
        return new Climate.ParameterList<>(list.build());
    }

    /** The table's parameters by biome key, built once. */
    public static synchronized List<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> entries() {
        if (entries == null) {
            entries = TerrainsBiomeBuilder.build(TerrainsBiomeTable.get());
        }
        return entries;
    }

    /** Adds {@code terrains:overworld} to the preset table. Must run before any world or datapack loads. */
    public static void register() {
        Map<ResourceLocation, MultiNoiseBiomeSourceParameterList.Preset> presets = BiomeParameterPresetAccessor.terrains$byName();
        MultiNoiseBiomeSourceParameterList.Preset previous = presets.putIfAbsent(PRESET_ID, PRESET);
        if (previous != null && previous != PRESET) {
            throw new IllegalStateException("Biome parameter preset " + PRESET_ID + " is already taken by " + previous);
        }
    }
}

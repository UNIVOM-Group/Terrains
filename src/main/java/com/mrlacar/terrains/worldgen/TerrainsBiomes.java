package com.mrlacar.terrains.worldgen;

import com.mrlacar.terrains.Terrains;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;

public final class TerrainsBiomes {
    public static final ResourceKey<Biome> FJORD = ResourceKey.create(Registries.BIOME, Terrains.id("fjord"));
    public static final ResourceKey<Biome> VOLCANO = ResourceKey.create(Registries.BIOME, Terrains.id("volcano"));
    public static final ResourceKey<Biome> HOT_SPRING_MESA = ResourceKey.create(Registries.BIOME, Terrains.id("hot_spring_mesa"));
    public static final ResourceKey<Biome> DESERT_SPIRES = ResourceKey.create(Registries.BIOME, Terrains.id("desert_spires"));
    public static final ResourceKey<Biome> DESERT_CANYON = ResourceKey.create(Registries.BIOME, Terrains.id("desert_canyon"));
    public static final ResourceKey<Biome> OASIS = ResourceKey.create(Registries.BIOME, Terrains.id("oasis"));

    public static final ResourceKey<Biome> KARST = ResourceKey.create(Registries.BIOME, Terrains.id("karst"));
    public static final ResourceKey<Biome> GLACIER = ResourceKey.create(Registries.BIOME, Terrains.id("glacier"));
    public static final ResourceKey<Biome> ATOLL = ResourceKey.create(Registries.BIOME, Terrains.id("atoll"));
    public static final ResourceKey<Biome> TROPICAL_ISLES = ResourceKey.create(Registries.BIOME, Terrains.id("tropical_isles"));
    public static final ResourceKey<Biome> ROCKY_ISLES = ResourceKey.create(Registries.BIOME, Terrains.id("rocky_isles"));
    public static final ResourceKey<Biome> ALIEN_CRATER = ResourceKey.create(Registries.BIOME, Terrains.id("alien_crater"));
    public static final ResourceKey<Biome> IMPACT_ZONE = ResourceKey.create(Registries.BIOME, Terrains.id("impact_zone"));
    public static final ResourceKey<Biome> ANCIENT_FOREST = ResourceKey.create(Registries.BIOME, Terrains.id("ancient_forest"));
    public static final ResourceKey<Biome> ANCIENT_TAIGA = ResourceKey.create(Registries.BIOME, Terrains.id("ancient_taiga"));
    public static final ResourceKey<Biome> CRAGS = ResourceKey.create(Registries.BIOME, Terrains.id("crags"));
    public static final ResourceKey<Biome> SEA_CLIFFS = ResourceKey.create(Registries.BIOME, Terrains.id("sea_cliffs"));
    public static final ResourceKey<Biome> GRANITE_VALLEY = ResourceKey.create(Registries.BIOME, Terrains.id("granite_valley"));
    public static final ResourceKey<Biome> LAKE_SHIELD = ResourceKey.create(Registries.BIOME, Terrains.id("lake_shield"));
    public static final ResourceKey<Biome> PAINTED_HILLS = ResourceKey.create(Registries.BIOME, Terrains.id("painted_hills"));
    public static final ResourceKey<Biome> HOODOOS = ResourceKey.create(Registries.BIOME, Terrains.id("hoodoos"));

    private TerrainsBiomes() {
    }
}

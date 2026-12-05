package com.mrlacar.terrains.worldgen;

import net.minecraft.world.level.levelgen.carver.CarvingContext;

import javax.annotation.Nullable;

/**
 * Added to every {@link CarvingContext} (one per chunk being carved) by {@code CarvingContextMixin}.
 */
public interface TerrainsCarvingContext {
    /** The Terrains carving session of this chunk, or null when the chunk is not on the Terrains Default. */
    @Nullable
    TerrainOpenings.Session terrains$openings();
}

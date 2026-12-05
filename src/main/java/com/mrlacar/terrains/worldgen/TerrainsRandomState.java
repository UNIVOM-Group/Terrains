package com.mrlacar.terrains.worldgen;

import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;

import javax.annotation.Nullable;

/**
 * Added to every {@link RandomState} (one per world and dimension) by {@code RandomStateMixin}: lets
 * {@link TerrainOpenings} keep its per-world state on the world's own random state, so it lives exactly as long as
 * the world.
 */
public interface TerrainsRandomState {
    /** The world's positional random, from which the random state derives every noise. */
    PositionalRandomFactory terrains$random();

    @Nullable
    Object terrains$openings();

    void terrains$setOpenings(Object openings);
}

package com.mrlacar.terrains.worldgen;

import javax.annotation.Nullable;

public interface TerrainsCarvingContext {
    @Nullable
    TerrainOpenings.Session terrains$openings();
}

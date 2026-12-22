package com.mrlacar.terrains.worldgen;

import net.minecraft.world.level.levelgen.PositionalRandomFactory;

import javax.annotation.Nullable;

public interface TerrainsRandomState {
    PositionalRandomFactory terrains$random();

    boolean terrains$ours();

    @Nullable
    Object terrains$openings();

    void terrains$setOpenings(Object openings);
}

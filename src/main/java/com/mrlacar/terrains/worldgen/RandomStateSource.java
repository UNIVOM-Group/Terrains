package com.mrlacar.terrains.worldgen;

import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.RandomState;

public interface RandomStateSource {
    RandomState terrains$randomState();

    static RandomState of(WorldGenLevel level) {
        return level instanceof RandomStateSource source ? source.terrains$randomState() : level.getLevel().getChunkSource().randomState();
    }
}

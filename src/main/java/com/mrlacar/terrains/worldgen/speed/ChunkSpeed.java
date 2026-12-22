package com.mrlacar.terrains.worldgen.speed;

import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.function.Consumer;

public final class ChunkSpeed {
    public static volatile boolean fastOldChunkCheck = true;
    public static volatile boolean parallelSurface = true;
    public static volatile Consumer<ChunkAccess> carvedProbe;

    private ChunkSpeed() {
    }
}

package com.mrlacar.terrains.worldgen.speed;

import net.minecraft.util.thread.BlockableEventLoop;

public interface TerrainsChunkMap {
    BlockableEventLoop<Runnable> terrains$mainThread();
}

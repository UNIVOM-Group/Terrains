package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import com.mrlacar.terrains.worldgen.speed.FastOldChunks;
import com.mrlacar.terrains.worldgen.speed.TerrainsChunkMap;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin implements TerrainsChunkMap {
    @Shadow
    @Final
    private BlockableEventLoop<Runnable> mainThreadExecutor;

    @Shadow
    private ChunkGenerator generator;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void terrains$fastOldChunks(CallbackInfo ci) {
        if (TerrainsWorldgen.isTerrainsGenerator(this.generator)) {
            ((FastOldChunks) ((ChunkStorageAccessor) this).terrains$worker()).terrains$useFastOldChunkCheck();
        }
    }

    @Override
    public BlockableEventLoop<Runnable> terrains$mainThread() {
        return this.mainThreadExecutor;
    }
}

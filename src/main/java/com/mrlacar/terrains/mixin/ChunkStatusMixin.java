package com.mrlacar.terrains.mixin;

import com.mojang.datafixers.util.Either;
import com.mrlacar.terrains.worldgen.speed.ChunkSpeed;
import com.mrlacar.terrains.worldgen.speed.ParallelStages;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

@Mixin(ChunkStatus.class)
public abstract class ChunkStatusMixin {
    @Inject(method = "generate", at = @At("HEAD"), cancellable = true)
    private void terrains$parallel(Executor executor, ServerLevel level, ChunkGenerator generator, StructureTemplateManager templates, ThreadedLevelLightEngine light,
                                   Function<ChunkAccess, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> full, List<ChunkAccess> chunks,
                                   CallbackInfoReturnable<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> cir) {
        ChunkStatus status = (ChunkStatus) (Object) this;
        if (ParallelStages.wanted(status, generator)) {
            cir.setReturnValue(ParallelStages.run(level, generator, chunks.get(chunks.size() / 2).getPos(),
                    () -> status.generate(executor, level, generator, templates, light, full, chunks)));
        }
    }

    @Inject(method = "generate", at = @At("RETURN"))
    private void terrains$carved(Executor executor, ServerLevel level, ChunkGenerator generator, StructureTemplateManager templates, ThreadedLevelLightEngine light,
                                 Function<ChunkAccess, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> full, List<ChunkAccess> chunks,
                                 CallbackInfoReturnable<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> cir) {
        Consumer<ChunkAccess> probe = ChunkSpeed.carvedProbe;
        if (probe != null && (Object) this == ChunkStatus.CARVERS) {
            probe.accept(chunks.get(chunks.size() / 2));
        }
    }
}

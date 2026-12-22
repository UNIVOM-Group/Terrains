package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.MonumentDepth;
import com.mrlacar.terrains.worldgen.TerrainsRandomState;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(OceanMonumentStructure.class)
public abstract class OceanMonumentStructureMixin {
    @Inject(method = "generatePieces", at = @At("HEAD"))
    private static void terrains$findSeabed(StructurePiecesBuilder builder, Structure.GenerationContext context, CallbackInfo ci) {
        if (((TerrainsRandomState) (Object) context.randomState()).terrains$ours()) {
            MonumentDepth.set(MonumentDepth.baseY(context.chunkGenerator(), context.heightAccessor(), context.randomState(), context.chunkPos()));
        } else {
            MonumentDepth.clear();
        }
    }

    @Inject(method = "generatePieces", at = @At("RETURN"))
    private static void terrains$forgetSeabed(StructurePiecesBuilder builder, Structure.GenerationContext context, CallbackInfo ci) {
        MonumentDepth.clear();
    }

    @Inject(method = "regeneratePiecesAfterLoad", at = @At("HEAD"))
    private static void terrains$keepDepth(ChunkPos chunk, long seed, PiecesContainer pieces, CallbackInfoReturnable<PiecesContainer> cir) {
        if (pieces.isEmpty()) {
            MonumentDepth.clear();
        } else {
            MonumentDepth.set(pieces.pieces().get(0).getBoundingBox().minY());
        }
    }

    @Inject(method = "regeneratePiecesAfterLoad", at = @At("RETURN"))
    private static void terrains$keptDepth(ChunkPos chunk, long seed, PiecesContainer pieces, CallbackInfoReturnable<PiecesContainer> cir) {
        MonumentDepth.clear();
    }
}

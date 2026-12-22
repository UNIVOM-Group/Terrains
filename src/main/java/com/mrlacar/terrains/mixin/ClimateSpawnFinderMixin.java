package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.caves.CaveTable;
import net.minecraft.core.QuartPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(targets = "net.minecraft.world.level.biome.Climate$SpawnFinder")
public abstract class ClimateSpawnFinderMixin {
    @ModifyArg(method = "getSpawnPositionAndFitness", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Climate$Sampler;sample(III)Lnet/minecraft/world/level/biome/Climate$TargetPoint;"), index = 1)
    private static int terrains$sampleAboveCaves(int quartY) {
        return QuartPos.fromBlock(CaveTable.SURFACE_SAMPLE_Y);
    }
}

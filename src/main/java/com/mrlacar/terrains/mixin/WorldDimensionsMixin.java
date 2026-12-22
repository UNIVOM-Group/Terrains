package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldDimensions.class)
public abstract class WorldDimensionsMixin {
    @Inject(method = "isStableOverworld", at = @At("HEAD"), cancellable = true)
    private static void terrains$acceptTerrainsOverworld(LevelStem stem, CallbackInfoReturnable<Boolean> cir) {
        if (TerrainsWorldgen.isStableTerrainsOverworld(stem)) {
            cir.setReturnValue(true);
        }
    }
}

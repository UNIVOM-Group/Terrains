package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.OpenSky;
import com.mrlacar.terrains.worldgen.TerrainsRandomState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NoiseChunk.class)
public abstract class NoiseChunkMixin {
    @Shadow
    @Final
    private Aquifer aquifer;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void terrains$openSky(int cellCountXZ, RandomState random, int firstNoiseX, int firstNoiseZ, NoiseSettings noiseSettings,
                                  DensityFunctions.BeardifierOrMarker beardifier, NoiseGeneratorSettings settings, Aquifer.FluidPicker fluidPicker,
                                  Blender blender, CallbackInfo ci) {
        if (OpenSky.enabled() && ((TerrainsRandomState) (Object) random).terrains$ours() && this.aquifer instanceof OpenSky.Aquifer sky) {
            sky.terrains$openSky();
        }
    }
}

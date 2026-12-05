package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Filters vanilla's surface lava lake ({@code minecraft:lake_lava_surface}) on the Terrains Default: none on flat land,
 * half of them elsewhere. Every other feature, and every other preset and dimension, is placed as in vanilla.
 */
@Mixin(PlacedFeature.class)
public abstract class PlacedFeatureMixin {
    @Inject(method = "placeWithBiomeCheck", at = @At("HEAD"), cancellable = true)
    private void terrains$placeWithBiomeCheck(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (TerrainsWorldgen.isTerrainsGenerator(generator)) {
            Boolean placed = TerrainOpenings.placeSurfaceLavaLake((PlacedFeature) (Object) this, level, (NoiseBasedChunkGenerator) generator, random, origin);
            if (placed != null) {
                cir.setReturnValue(placed);
            }
        }
    }
}

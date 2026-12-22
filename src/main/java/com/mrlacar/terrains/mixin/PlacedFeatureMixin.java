package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import com.mrlacar.terrains.worldgen.crater.CraterSky;
import com.mrlacar.terrains.worldgen.wild.WildDecoration;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlacedFeature.class)
public abstract class PlacedFeatureMixin {
    @Inject(method = "placeWithBiomeCheck", at = @At("HEAD"), cancellable = true)
    private void terrains$placeWithBiomeCheck(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (TerrainsWorldgen.isTerrainsGenerator(generator)) {
            PlacedFeature self = (PlacedFeature) (Object) this;
            if (self.feature().value().feature() == Feature.FREEZE_TOP_LAYER) {
                WildDecoration.decorate(level, generator, origin);
                CraterSky.place(level, origin);
                return;
            }
            Boolean placed = TerrainOpenings.placeSurfaceLavaLake(self, level, (NoiseBasedChunkGenerator) generator, random, origin);
            if (placed != null) {
                cir.setReturnValue(placed);
            }
        }
    }
}

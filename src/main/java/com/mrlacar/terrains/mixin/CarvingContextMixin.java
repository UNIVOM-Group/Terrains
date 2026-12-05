package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsCarvingContext;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * World generation makes one carving context per chunk it carves. When the chunk generator runs on the Terrains
 * noise settings, the context gets a Terrains carving session; for every other generator (other presets, other
 * dimensions) it gets none and carving stays vanilla.
 */
@Mixin(CarvingContext.class)
public abstract class CarvingContextMixin implements TerrainsCarvingContext {
    @Unique
    private TerrainOpenings.Session terrains$openings;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void terrains$attachSession(NoiseBasedChunkGenerator generator, RegistryAccess access, LevelHeightAccessor heights,
                                        NoiseChunk noiseChunk, RandomState random, SurfaceRules.RuleSource surfaceRule, CallbackInfo ci) {
        this.terrains$openings = TerrainOpenings.session(generator, access, random);
    }

    @Override
    public TerrainOpenings.Session terrains$openings() {
        return this.terrains$openings;
    }
}

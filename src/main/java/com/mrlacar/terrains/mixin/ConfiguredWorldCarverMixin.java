package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsCarvingContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Function;

/**
 * Hands vanilla's cave and canyon carvers to the Terrains carving session of the chunk, if it has one (Terrains
 * Default only). Every other carver, and every chunk of other presets and dimensions, carves as in vanilla.
 */
@Mixin(ConfiguredWorldCarver.class)
public abstract class ConfiguredWorldCarverMixin {
    @Inject(method = "carve", at = @At("HEAD"), cancellable = true)
    private void terrains$carve(CarvingContext context, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes, RandomSource random,
                                Aquifer aquifer, ChunkPos start, CarvingMask mask, CallbackInfoReturnable<Boolean> cir) {
        TerrainOpenings.Session session = ((TerrainsCarvingContext) context).terrains$openings();
        if (session != null && session.carve((ConfiguredWorldCarver<?>) (Object) this, context, chunk, biomes, random, aquifer, start, mask)) {
            cir.setReturnValue(true);
        }
    }
}

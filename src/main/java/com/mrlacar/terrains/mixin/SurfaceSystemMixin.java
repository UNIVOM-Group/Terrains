package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.GroundBlend;
import com.mrlacar.terrains.worldgen.TerrainsRandomState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.Function;

@Mixin(SurfaceSystem.class)
public abstract class SurfaceSystemMixin {
    @ModifyArg(method = "buildSurface", index = 4, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/SurfaceRules$Context;<init>(Lnet/minecraft/world/level/levelgen/SurfaceSystem;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/NoiseChunk;Ljava/util/function/Function;Lnet/minecraft/core/Registry;Lnet/minecraft/world/level/levelgen/WorldGenerationContext;)V"))
    private Function<BlockPos, Holder<Biome>> terrains$blendGround(SurfaceSystem system, RandomState random, ChunkAccess chunk, NoiseChunk noise,
                                                                   Function<BlockPos, Holder<Biome>> biomes, Registry<Biome> registry, WorldGenerationContext context) {
        return ((TerrainsRandomState) (Object) random).terrains$ours() ? GroundBlend.of(chunk, biomes) : biomes;
    }
}

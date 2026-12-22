package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.GroundBlend;
import com.mrlacar.terrains.worldgen.RockFaces;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsCarvingContext;
import com.mrlacar.terrains.worldgen.TerrainsRandomState;
import com.mrlacar.terrains.worldgen.glacier.GlacierIce;
import com.mrlacar.terrains.worldgen.crater.CraterGround;
import com.mrlacar.terrains.worldgen.desert.OasisGround;
import com.mrlacar.terrains.worldgen.island.IslandGround;
import com.mrlacar.terrains.worldgen.painted.PaintedGround;
import com.mrlacar.terrains.worldgen.shield.ShieldGround;
import com.mrlacar.terrains.worldgen.valley.ValleyGround;
import com.mrlacar.terrains.worldgen.volcano.VolcanicGround;
import com.mrlacar.terrains.worldgen.wild.RockSteps;
import net.minecraft.core.Registry;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin {
    @Unique
    private static final ThreadLocal<CarvingContext> terrains$carving = new ThreadLocal<>();

    @ModifyVariable(method = "applyCarvers", at = @At("STORE"), ordinal = 0)
    private CarvingContext terrains$keepCarving(CarvingContext context) {
        terrains$carving.set(context);
        return context;
    }

    @Inject(method = "buildSurface(Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/WorldGenerationContext;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/biome/BiomeManager;Lnet/minecraft/core/Registry;Lnet/minecraft/world/level/levelgen/blending/Blender;)V", at = @At("RETURN"))
    private void terrains$finishSurface(ChunkAccess chunk, WorldGenerationContext context, RandomState random, StructureManager structures,
                                        BiomeManager biomes, Registry<Biome> registry, Blender blender, CallbackInfo ci) {
        if (((TerrainsRandomState) (Object) random).terrains$ours()) {
            GroundBlend blend = new GroundBlend(chunk, biomes::getBiome);
            RockFaces.expose(chunk);
            ValleyGround.paint(chunk, random, blend);
            ShieldGround.paint(chunk, random, blend);
            PaintedGround.paint(chunk, random, blend);
            RockSteps.cut(chunk, random, biomes, structures);
            VolcanicGround.paint(chunk, random);
            GlacierIce.lay(chunk, random);
            IslandGround.paint(chunk, random);
            CraterGround.paint(chunk, random);
        }
    }

    @Inject(method = "applyCarvers", at = @At("RETURN"))
    private void terrains$finishCarving(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes, StructureManager structures,
                                        ChunkAccess chunk, GenerationStep.Carving step, CallbackInfo ci) {
        CarvingContext context = terrains$carving.get();
        terrains$carving.remove();
        if (context != null) {
            TerrainOpenings.Session session = ((TerrainsCarvingContext) context).terrains$openings();
            if (session != null) {
                session.finish(chunk);
            }
        }
        if (((TerrainsRandomState) (Object) random).terrains$ours()) {
            OasisGround.carve(chunk, random);
        }
    }
}

package com.mrlacar.terrains.mixin;

import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.function.Supplier;

/**
 * Lets the measuring tools fill whole chunks with noise terrain the way world generation does, on the calling
 * thread. Only used by the tools; world generation itself is untouched.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public interface NoiseBasedChunkGeneratorAccessor {
    @Accessor("globalFluidPicker")
    Supplier<Aquifer.FluidPicker> terrains$globalFluidPicker();

    @Invoker("doFill")
    ChunkAccess terrains$doFill(Blender blender, StructureManager structureManager, RandomState random, ChunkAccess chunk, int minCellY, int cellCountY);

    /** The biome step on the calling thread (vanilla's {@code createBiomes} always hands it to a background executor). */
    @Invoker("doCreateBiomes")
    void terrains$doCreateBiomes(Blender blender, RandomState random, StructureManager structureManager, ChunkAccess chunk);
}

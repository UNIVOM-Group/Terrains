package com.mrlacar.terrains.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.carver.CanyonCarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CanyonWorldCarver;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.function.Function;

/** Lets the Terrains canyon code carve a canyon with vanilla's own carving, at a height of its choosing. */
@Mixin(CanyonWorldCarver.class)
public interface CanyonWorldCarverInvoker {
    @Invoker("doCarve")
    void terrains$doCarve(CarvingContext context, CanyonCarverConfiguration config, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
                          long seed, Aquifer aquifer, double x, double y, double z, float thickness, float yaw, float pitch, int firstStep,
                          int length, double yScale, CarvingMask mask);
}

package com.mrlacar.terrains.worldgen.feature;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

public final class LoosePlants {
    private static final int TALLEST = 4;

    private final ChunkAccess chunk;
    private final LongArrayList spots = new LongArrayList();

    private LoosePlants(ChunkAccess chunk) {
        this.chunk = chunk;
    }

    public static LoosePlants on(ChunkAccess chunk) {
        LoosePlants plants = new LoosePlants(chunk);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                at.set(chunk.getPos().getBlockX(x), chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) + 1, chunk.getPos().getBlockZ(z));
                BlockState state = chunk.getBlockState(at);
                if (!state.isAir() && !(state.getBlock() instanceof LiquidBlock)) {
                    plants.spots.add(at.asLong());
                }
            }
        }
        return plants;
    }

    public void clear(WorldGenLevel level) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < this.spots.size(); i++) {
            at.set(this.spots.getLong(i));
            for (int up = 0; up < TALLEST; up++) {
                BlockState state = this.chunk.getBlockState(at);
                if (!state.isAir() && !state.canSurvive(level, at)) {
                    this.chunk.setBlockState(at, state.getFluidState().createLegacyBlock(), false);
                }
                at.move(0, 1, 0);
            }
        }
    }
}

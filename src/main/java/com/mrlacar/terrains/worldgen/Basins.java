package com.mrlacar.terrains.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

public final class Basins {
    private static final int SEAL = 3;
    private static final int FILL_MAX = 24;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private Basins() {
    }

    public static void pool(ChunkAccess access, BlockPos.MutableBlockPos pos, int x, int z, int level, int depth, BlockState bed, BlockState fluid, BlockState fill) {
        int floor = level - depth;
        int ground = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
        for (int y = Math.max(ground + 1, floor - FILL_MAX); y < floor; y++) {
            access.setBlockState(pos.set(x, y, z), fill, false);
        }
        for (int y = floor - 1; y >= floor - SEAL; y--) {
            patch(access, pos.set(x, y, z), fill);
        }
        access.setBlockState(pos.set(x, floor, z), bed, false);
        for (int y = floor + 1; y <= level; y++) {
            access.setBlockState(pos.set(x, y, z), fluid, false);
        }
        for (int y = level + 1; y <= ground; y++) {
            access.setBlockState(pos.set(x, y, z), AIR, false);
        }
    }

    public static void rim(ChunkAccess access, BlockPos.MutableBlockPos pos, int x, int z, int level, int depth, BlockState fill) {
        int ground = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
        for (int y = Math.max(ground + 1, level - FILL_MAX); y <= level; y++) {
            access.setBlockState(pos.set(x, y, z), fill, false);
        }
        for (int y = level; y >= level - depth - SEAL; y--) {
            patch(access, pos.set(x, y, z), fill);
        }
    }

    private static void patch(ChunkAccess access, BlockPos.MutableBlockPos pos, BlockState fill) {
        BlockState old = access.getBlockState(pos);
        if (old.isAir() || !old.getFluidState().isEmpty() || old.canBeReplaced()) {
            access.setBlockState(pos, fill, false);
        }
    }
}

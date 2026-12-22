package com.mrlacar.terrains.worldgen.crater;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

public final class CraterPools {
    static final int CLEAR_ABOVE = 3;
    static final int SEAL = 3;
    static final int BANK_DEPTH = 3;
    static final double GLOW = 0.34;
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState TURF = CraterBlocks.TURF;
    private static final BlockState SOIL = CraterBlocks.SOIL;
    private static final BlockState POD = CraterBlocks.POD;
    private static final BlockState TEAL = CraterBlocks.TEAL;
    private static final BlockState GLOWING = CraterBlocks.GLOWING;
    private static final BlockState VIOLET = CraterBlocks.VIOLET;

    private CraterPools() {
    }

    public static void fill(CraterField field, ChunkAccess chunk) {
        if (field.noise() == null) {
            return;
        }
        ChunkPos at = chunk.getPos();
        Crater crater = field.touching(at);
        if (crater == null) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Crater.Pool pool : crater.pools) {
            double far = pool.radius() * (1 + CraterField.POOL_WOBBLE) * CraterField.POOL_BANK + 1;
            if (pool.x() + far < at.getMinBlockX() || pool.x() - far > at.getMaxBlockX() + 1 || pool.z() + far < at.getMinBlockZ()
                    || pool.z() - far > at.getMaxBlockZ() + 1) {
                continue;
            }
            int level = pool.level();
            for (int z = at.getMinBlockZ(); z <= at.getMaxBlockZ(); z++) {
                for (int x = at.getMinBlockX(); x <= at.getMaxBlockX(); x++) {
                    double rho = field.poolRho(pool, x + 0.5, z + 0.5);
                    if (rho >= CraterField.POOL_BANK) {
                        continue;
                    }
                    if (rho < 1) {
                        fillColumn(chunk, crater, pool, pos, x, z, rho, level);
                    } else {
                        for (int y = level; y > level - BANK_DEPTH; y--) {
                            BlockState state = chunk.getBlockState(pos.set(x, y, z));
                            if (state.isAir() || !state.getFluidState().isEmpty() || state.canBeReplaced()) {
                                chunk.setBlockState(pos, y == level ? TURF : SOIL, false);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void fillColumn(ChunkAccess chunk, Crater crater, Crater.Pool pool, BlockPos.MutableBlockPos pos, int x, int z, double rho, int level) {
        int bed = level - (int) Math.round(pool.depth() * (1 - rho * rho));
        if (bed >= level) {
            bed = level - 1;
        }
        for (int y = level + 1; y <= level + CLEAR_ABOVE; y++) {
            if (!chunk.getBlockState(pos.set(x, y, z)).isAir()) {
                chunk.setBlockState(pos, AIR, false);
            }
        }
        for (int y = level; y > bed; y--) {
            chunk.setBlockState(pos.set(x, y, z), WATER, false);
        }
        long hash = CraterField.hash(crater.seed + 31, x, bed, z);
        double dice = CraterField.unit(hash);
        BlockState floor;
        if (dice < GLOW) {
            double pick = dice / GLOW;
            floor = pick < 0.5 ? POD : pick < 0.7 ? GLOWING : pick < 0.85 ? TEAL : VIOLET;
        } else {
            floor = dice < 0.62 ? SOIL : dice < 0.85 ? CLAY : GRAVEL;
        }
        chunk.setBlockState(pos.set(x, bed, z), floor, false);
        for (int y = bed - 1; y >= bed - SEAL; y--) {
            BlockState state = chunk.getBlockState(pos.set(x, y, z));
            if (state.isAir() || !state.getFluidState().isEmpty() || state.canBeReplaced()) {
                chunk.setBlockState(pos, STONE, false);
            }
        }
    }
}

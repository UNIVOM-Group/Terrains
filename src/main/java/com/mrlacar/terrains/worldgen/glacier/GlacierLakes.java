package com.mrlacar.terrains.worldgen.glacier;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.List;

public final class GlacierLakes {
    static final double BANK = 1.3;
    static final int FLOOR = 5;
    static final int BANK_DEPTH = 13;
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState ICE = Blocks.ICE.defaultBlockState();
    static final int FREEZE_DEPTH = 48;
    private static final double POOL_EDGE = 1.25;

    private GlacierLakes() {
    }

    public static void fill(GlacierField field, ChunkAccess chunk) {
        for (Glacier glacier : field.touching(chunk.getPos())) {
            Glacier.Lake lake = glacier.lake();
            freeze(field, chunk, glacier, (int) (lake == null ? Glacier.SEA : lake.level()));
            if (lake != null && lake.level() > Glacier.SEA) {
                fill(field, chunk, glacier, lake);
            }
        }
    }

    private static void freeze(GlacierField field, ChunkAccess chunk, Glacier glacier, int level) {
        ChunkPos at = chunk.getPos();
        Glacier.Place place = new Glacier.Place();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        List<MeltPool> pools = glacier.pools(field).stream().filter(pool -> touches(pool, at)).toList();
        for (int z = at.getMinBlockZ(); z <= at.getMaxBlockZ(); z++) {
            for (int x = at.getMinBlockX(); x <= at.getMaxBlockX(); x++) {
                glacier.locate(x + 0.5, z + 0.5, place);
                if (place.distance > field.width(place, x, z) + 1) {
                    continue;
                }
                int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x & 15, z & 15);
                MeltPool pool = over(pools, x, z);
                for (int y = top; y > level && y > top - FREEZE_DEPTH; y--) {
                    if ((pool == null || y > pool.level() || y < pool.level() - pool.depth()) && chunk.getBlockState(pos.set(x, y, z)).is(Blocks.WATER)) {
                        chunk.setBlockState(pos, ICE, false);
                    }
                }
            }
        }
    }

    private static boolean touches(MeltPool pool, ChunkPos at) {
        double reach = pool.reach();
        return pool.x() + reach >= at.getMinBlockX() && pool.x() - reach <= at.getMaxBlockX() + 1 && pool.z() + reach >= at.getMinBlockZ() && pool.z() - reach <= at.getMaxBlockZ() + 1;
    }

    @Nullable
    private static MeltPool over(List<MeltPool> pools, int x, int z) {
        for (MeltPool pool : pools) {
            if (pool.share(x + 0.5, z + 0.5) < POOL_EDGE) {
                return pool;
            }
        }
        return null;
    }

    private static void fill(GlacierField field, ChunkAccess chunk, Glacier glacier, Glacier.Lake lake) {
        ChunkPos at = chunk.getPos();
        double far = lake.radius() * Glacier.Lake.STRETCH * BANK + 1;
        if (lake.x() + far < at.getMinBlockX() || lake.x() - far > at.getMaxBlockX() || lake.z() + far < at.getMinBlockZ() || lake.z() - far > at.getMaxBlockZ()) {
            return;
        }
        int level = (int) lake.level();
        Glacier.Place place = new Glacier.Place();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = at.getMinBlockZ(); z <= at.getMaxBlockZ(); z++) {
            for (int x = at.getMinBlockX(); x <= at.getMaxBlockX(); x++) {
                double rho = lake.rho(x + 0.5, z + 0.5);
                if (rho >= BANK) {
                    continue;
                }
                glacier.locate(x + 0.5, z + 0.5, place);
                if (place.distance < field.width(place, x, z) - GlacierIce.FRONT_JAGGED) {
                    continue;
                }
                int floor = rho < 1 ? (int) Math.floor(field.shore(lake, rho, x, z, 0)) : level;
                for (int y = level; y > floor; y--) {
                    if (open(chunk, pos.set(x, y, z))) {
                        chunk.setBlockState(pos, WATER, false);
                    }
                }
                int deep = rho < 1 ? floor - FLOOR : level - BANK_DEPTH;
                for (int y = floor; y >= deep; y--) {
                    if (open(chunk, pos.set(x, y, z))) {
                        chunk.setBlockState(pos, y > floor - 2 ? GRAVEL : STONE, false);
                    }
                }
            }
        }
    }

    private static boolean open(ChunkAccess chunk, BlockPos pos) {
        BlockState state = chunk.getBlockState(pos);
        return state.isAir() || !state.getFluidState().isEmpty();
    }
}

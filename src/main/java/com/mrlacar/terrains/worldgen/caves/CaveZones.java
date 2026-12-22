package com.mrlacar.terrains.worldgen.caves;

import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.concurrent.atomic.AtomicLongArray;

public final class CaveZones {
    public static final double DEPTH_PER_BLOCK = 1.0 / 128.0;

    private static final int CACHE = 1 << 13;
    private static final int VALUE_BITS = 15;
    private static final long VALUE_MASK = (1L << VALUE_BITS) - 1;
    private static final long KEY_MASK = (1L << 44) - 1;
    private static final int TOP_OFFSET = 1 << 14;

    private final DensityFunction column;
    private final DensityFunction depth;
    private final CaveTable table;
    private final AtomicLongArray codes = new AtomicLongArray(CACHE);
    private final AtomicLongArray tops = new AtomicLongArray(CACHE);

    public CaveZones(DensityFunction column, DensityFunction depth) {
        this.column = column;
        this.depth = depth;
        this.table = CaveTable.get();
    }

    private static long key(int chunkX, int chunkZ) {
        return (long) (chunkX & 0x3FFFFF) << 22 | chunkZ & 0x3FFFFF;
    }

    private static int slot(long key) {
        return (int) (HashCommon.mix(key) & CACHE - 1);
    }

    public int code(int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        int slot = slot(key);
        long entry = codes.get(slot);
        if (entry < 0 && (entry >>> VALUE_BITS & KEY_MASK) == key) {
            return (int) (entry & VALUE_MASK);
        }
        int code = (int) column.compute(new DensityFunction.SinglePointContext(SectionPos.sectionToBlockCoord(chunkX, 8), 0,
                SectionPos.sectionToBlockCoord(chunkZ, 8)));
        codes.set(slot, Long.MIN_VALUE | key << VALUE_BITS | code & VALUE_MASK);
        return code;
    }

    public int deepTop(int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        int slot = slot(key);
        long entry = tops.get(slot);
        if (entry < 0 && (entry >>> VALUE_BITS & KEY_MASK) == key) {
            return (int) (entry & VALUE_MASK) - TOP_OFFSET;
        }
        double atZero = depth.compute(new DensityFunction.SinglePointContext(SectionPos.sectionToBlockCoord(chunkX, 8), 0,
                SectionPos.sectionToBlockCoord(chunkZ, 8)));
        int top = Mth.clamp(Mth.floor((atZero - table.minDepth()) / DEPTH_PER_BLOCK), 1 - TOP_OFFSET, TOP_OFFSET - 1);
        tops.set(slot, Long.MIN_VALUE | key << VALUE_BITS | (top + TOP_OFFSET) & VALUE_MASK);
        return top;
    }

    public CaveShape shape(int code, int y) {
        return table.shape(CaveTable.unpack(code, table.layerAt(y)));
    }

    public CaveTable table() {
        return table;
    }
}

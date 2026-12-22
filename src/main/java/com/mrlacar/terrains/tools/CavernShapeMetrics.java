package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.caves.CavernWaterFeature;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;

import java.util.Map;

final class CavernShapeMetrics {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private CavernShapeMetrics() {
    }

    record Shell(long air, long seepage, int roofMin, int pillars, int standing, int walled, int broken) {
    }

    record Water(int falls, int flowing, int pools, int wet, int streams, int streamPoints, int streamWet) {
    }

    static Shell shell(CaveCaverns caverns, CaveCaverns.Plan plan, Map<Long, ProtoChunk> region, Map<Long, int[]> grounds, int fromX, int toX,
                       int fromZ, int toZ) {
        int[] own = new int[4];
        int[][] next = new int[4][4];
        int[] counts = new int[4];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        long air = 0;
        long seepage = 0;
        int roofMin = Integer.MAX_VALUE;
        for (int chunkZ = fromZ; chunkZ <= toZ; chunkZ++) {
            for (int chunkX = fromX; chunkX <= toX; chunkX++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int wx = chunkX * 16 + x;
                        int wz = chunkZ * 16 + z;
                        int ground = ground(grounds, wx, wz);
                        int n = caverns.spans(plan, wx, wz, ground, own);
                        if (n == 0) {
                            continue;
                        }
                        int top = own[2 * (n - 1)];
                        if (n == 1 && ground != CaveCaverns.NO_GROUND && top < ground) {
                            roofMin = Math.min(roofMin, ground - top);
                        }
                        for (int side = 0; side < 4; side++) {
                            int nx = wx + SIDES[side][0];
                            int nz = wz + SIDES[side][1];
                            counts[side] = caverns.spans(plan, nx, nz, ground(grounds, nx, nz), next[side]);
                        }
                        for (int k = 0; k < n; k++) {
                            for (int y = own[2 * k + 1]; y <= own[2 * k]; y++) {
                                if (!block(region, at, wx, y, wz).isAir()) {
                                    continue;
                                }
                                air++;
                                for (int side = 0; side < 4; side++) {
                                    if (!within(next[side], counts[side], y)
                                            && !block(region, at, wx + SIDES[side][0], y, wz + SIDES[side][1]).getFluidState().isEmpty()) {
                                        seepage++;
                                    }
                                }
                                if (!within(own, n, y + 1) && !block(region, at, wx, y + 1, wz).getFluidState().isEmpty()) {
                                    seepage++;
                                }
                            }
                        }
                    }
                }
            }
        }
        int standing = 0;
        int walled = 0;
        int broken = 0;
        int[] span = new int[4];
        for (CaveCaverns.Pillar pillar : plan.pillars()) {
            double reach = pillar.reach() + 2;
            int[] xs = new int[8];
            int[] zs = new int[8];
            boolean[] planned = new boolean[8];
            int inside = 0;
            long middles = 0;
            for (int k = 0; k < 8; k++) {
                double angle = Math.PI * 2 * k / 8;
                xs[k] = (int) Math.floor(pillar.x() + Math.cos(angle) * reach);
                zs[k] = (int) Math.floor(pillar.z() + Math.sin(angle) * reach);
                int n = caverns.spans(plan, xs[k], zs[k], ground(grounds, xs[k], zs[k]), span);
                if (n > 0) {
                    planned[k] = true;
                    inside++;
                    middles += (span[2 * (n - 1)] + span[2 * (n - 1) + 1]) / 2;
                }
            }
            if (inside < 6) {
                walled++;
                continue;
            }
            int y = (int) (middles / inside);
            if (block(region, at, (int) Math.floor(pillar.x()), y, (int) Math.floor(pillar.z())).isAir()) {
                broken++;
                continue;
            }
            int open = 0;
            for (int k = 0; k < 8; k++) {
                if (planned[k] && block(region, at, xs[k], y, zs[k]).isAir()) {
                    open++;
                }
            }
            if (open >= 6) {
                standing++;
            }
        }
        return new Shell(air, seepage, roofMin == Integer.MAX_VALUE ? 0 : roofMin, plan.pillars().size(), standing, walled, broken);
    }

    static Water water(CaveCaverns caverns, CaveCaverns.Plan plan, Map<Long, ProtoChunk> region) {
        CavernWaterFeature.Layout layout = CavernWaterFeature.layout(caverns, plan);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int[] spans = new int[4];
        int falls = 0;
        int flowing = 0;
        int pools = 0;
        int wet = 0;
        for (int i = 0; i < layout.pools().size(); i++) {
            CaveCaverns.Pool pool = layout.pools().get(i);
            int level = layout.levels()[i];
            int cx = (int) Math.floor(pool.x());
            int cz = (int) Math.floor(pool.z());
            pools++;
            if (block(region, at, cx, level, cz).is(Blocks.WATER)) {
                wet++;
            }
            if (pool.fall()) {
                falls++;
                int n = caverns.spans(plan, cx, cz, CaveCaverns.NO_GROUND, spans);
                if (n > 0 && block(region, at, cx, (level + spans[0]) / 2, cz).is(Blocks.WATER) && block(region, at, cx, spans[0] + 1, cz).is(Blocks.WATER)) {
                    flowing++;
                }
            }
        }
        int streams = layout.streams().size();
        int points = 0;
        int streamWet = 0;
        for (int s = 0; s < streams; s++) {
            CavernWaterFeature.Stream stream = layout.streams().get(s);
            int level = layout.streamLevels()[s];
            for (int k = 0; k < stream.xs().length; k++) {
                if (layout.poolAt(stream.xs()[k], stream.zs()[k]) >= 0) {
                    continue;
                }
                points++;
                if (block(region, at, (int) Math.floor(stream.xs()[k]), level, (int) Math.floor(stream.zs()[k])).is(Blocks.WATER)) {
                    streamWet++;
                }
            }
        }
        return new Water(falls, flowing, pools, wet, streams, points, streamWet);
    }

    private static boolean within(int[] spans, int count, int y) {
        for (int k = 0; k < count; k++) {
            if (y <= spans[2 * k] && y >= spans[2 * k + 1]) {
                return true;
            }
        }
        return false;
    }

    private static int ground(Map<Long, int[]> grounds, int x, int z) {
        int[] tops = grounds.get(ChunkPos.asLong(x >> 4, z >> 4));
        return tops == null ? CaveCaverns.NO_GROUND : tops[(z & 15) << 4 | x & 15];
    }

    private static BlockState block(Map<Long, ProtoChunk> region, BlockPos.MutableBlockPos at, int x, int y, int z) {
        ProtoChunk chunk = region.get(ChunkPos.asLong(x >> 4, z >> 4));
        return chunk == null ? Blocks.STONE.defaultBlockState() : chunk.getBlockState(at.set(x, y, z));
    }
}

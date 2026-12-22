package com.mrlacar.terrains.worldgen.karst;

import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.caves.ZoneCaveCarver;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public final class KarstPits {
    public static final int CONNECT = 9;
    static final int FLOOR = 4;
    static final int SOIL = 3;
    static final int STEEP = 3;
    private static final int SIDE = 18;
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();

    private KarstPits() {
    }

    public static boolean ponds(KarstPit pit, @Nullable CaveCaverns caverns) {
        return caverns == null || dry(caverns, Mth.floor(pit.pondX() - pit.pondRadius()), Mth.floor(pit.pondZ() - pit.pondRadius()),
                Mth.ceil(pit.pondX() + pit.pondRadius()), Mth.ceil(pit.pondZ() + pit.pondRadius())).isEmpty();
    }

    public static List<CaveCaverns.Plan> dry(@Nullable CaveCaverns caverns, int minX, int minZ, int maxX, int maxZ) {
        if (caverns == null) {
            return List.of();
        }
        List<CaveCaverns.Plan> found = new ArrayList<>(1);
        for (CaveCaverns.Plan plan : caverns.near(minX, minZ, maxX, maxZ)) {
            if (plan.dry()) {
                found.add(plan);
            }
        }
        return found;
    }

    public static int cavernTop(@Nullable CaveCaverns caverns, List<CaveCaverns.Plan> plans, int x, int z, int ground, int[] spans) {
        int top = Integer.MIN_VALUE;
        for (CaveCaverns.Plan plan : plans) {
            int count = caverns.spans(plan, x, z, ground, spans);
            for (int i = 0; i < count; i++) {
                top = Math.max(top, spans[2 * i]);
            }
        }
        return top;
    }

    public static boolean carve(KarstField field, ChunkPos pos, int[] ground, @Nullable CaveCaverns caverns, CaveCaverns.ColumnCarver columns) {
        List<KarstPit> pits = field.pitsTouching(pos);
        NormalNoise noise = pits.isEmpty() ? null : field.noise();
        if (noise == null) {
            return false;
        }
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        List<CaveCaverns.Plan> below = dry(caverns, minX, minZ, minX + 15, minZ + 15);
        int[] spans = new int[4];
        for (KarstPit pit : pits) {
            boolean ponds = ponds(pit, caverns);
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int top = ground[z << 4 | x];
                    if (top == ZoneCaveCarver.NO_GROUND) {
                        continue;
                    }
                    int floor = pit.top(noise, minX + x, minZ + z, top, ponds);
                    if (floor == KarstPit.NONE || floor >= top) {
                        continue;
                    }
                    int cavern = cavernTop(caverns, below, minX + x, minZ + z, top, spans);
                    columns.carve(x, z, top, cavern >= floor - CONNECT ? Math.min(floor, cavern) + 1 : floor + 1, true);
                }
            }
        }
        return true;
    }

    public static void finish(KarstField field, ChunkAccess chunk, int[] ground, @Nullable CaveCaverns caverns) {
        ChunkPos pos = chunk.getPos();
        List<KarstPit> pits = field.pitsTouching(pos);
        NormalNoise noise = pits.isEmpty() ? null : field.noise();
        if (noise == null) {
            return;
        }
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        List<CaveCaverns.Plan> below = dry(caverns, minX, minZ, minX + 15, minZ + 15);
        int[] spans = new int[4];
        int[] tops = new int[SIDE * SIDE];
        for (KarstPit pit : pits) {
            boolean ponds = ponds(pit, caverns);
            for (int z = -1; z <= 16; z++) {
                for (int x = -1; x <= 16; x++) {
                    int top = ground[Mth.clamp(z, 0, 15) << 4 | Mth.clamp(x, 0, 15)];
                    int floor = top == ZoneCaveCarver.NO_GROUND ? KarstPit.NONE : pit.top(noise, minX + x, minZ + z, top, ponds);
                    tops[(z + 1) * SIDE + x + 1] = floor >= top ? KarstPit.NONE : floor;
                }
            }
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int surface = ground[z << 4 | x];
                    if (surface == ZoneCaveCarver.NO_GROUND) {
                        continue;
                    }
                    int index = (z + 1) * SIDE + x + 1;
                    int own = tops[index];
                    int solid = own == KarstPit.NONE ? surface : own;
                    int steepest = 0;
                    for (int side = 0; side < 4; side++) {
                        int next = tops[index + (side == 0 ? 1 : side == 1 ? -1 : side == 2 ? SIDE : -SIDE)];
                        if (next == KarstPit.NONE) {
                            steepest = Math.max(steepest, own == KarstPit.NONE ? 0 : surface - own);
                            continue;
                        }
                        steepest = Math.max(steepest, Math.abs(next - solid));
                        for (int y = next; y <= solid; y++) {
                            ZoneCaveCarver.seal(chunk, x, y, z, false);
                        }
                    }
                    if (own == KarstPit.NONE) {
                        continue;
                    }
                    int cavern = cavernTop(caverns, below, minX + x, minZ + z, surface, spans);
                    if (cavern < own - CONNECT) {
                        floor(chunk, pit, noise, x, z, own, ponds, steepest);
                    }
                }
            }
        }
    }

    private static void floor(ChunkAccess chunk, KarstPit pit, NormalNoise noise, int x, int z, int top, boolean ponds, int steepest) {
        for (int y = top; y > top - FLOOR; y--) {
            ZoneCaveCarver.seal(chunk, x, y, z, true);
        }
        int blockX = chunk.getPos().getMinBlockX() + x;
        int blockZ = chunk.getPos().getMinBlockZ() + z;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(blockX, top, blockZ);
        if (ponds && pit.inPond(blockX, blockZ, top)) {
            chunk.setBlockState(at, noise.getValue(blockX * 2.5, 1800.5, blockZ * 2.5) > 0.1 ? GRAVEL : CLAY, false);
            for (int y = top + 1; y <= pit.water(); y++) {
                chunk.setBlockState(at.setY(y), WATER, false);
            }
            return;
        }
        if (steepest >= STEEP) {
            return;
        }
        double kind = noise.getValue(blockX * 1.7, 2100.5, blockZ * 1.7);
        chunk.setBlockState(at, kind > 0.4 ? MOSS : kind < -0.5 ? PODZOL : GRASS, false);
        for (int y = top - 1; y > top - SOIL; y--) {
            chunk.setBlockState(at.setY(y), DIRT, false);
        }
    }
}

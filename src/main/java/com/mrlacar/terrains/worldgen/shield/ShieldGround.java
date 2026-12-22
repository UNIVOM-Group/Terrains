package com.mrlacar.terrains.worldgen.shield;

import com.mrlacar.terrains.worldgen.ChunkGrid;
import com.mrlacar.terrains.worldgen.GroundBlend;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class ShieldGround {
    private static final int SEA = 62;
    private static final int SKIN = 5;
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState GRANITE = Blocks.GRANITE.defaultBlockState();
    private static final BlockState DIORITE = Blocks.DIORITE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState MOSSY = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final BlockState[] BED = {GRAVEL, STONE, GRAVEL, CLAY, SAND, GRANITE, GRAVEL, MUD};
    private static final BlockState[] SHORE = {GRANITE, GRAVEL, STONE, SAND, COBBLESTONE, GRANITE, GRAVEL, MOSSY};
    private static final BlockState[] CRACK = {MOSS, GRAVEL, COARSE_DIRT, MOSS, PODZOL, GRAVEL, MOSSY, COARSE_DIRT};

    private ShieldGround() {
    }

    public static void paint(ChunkAccess chunk, RandomState state, GroundBlend blend) {
        byte[] shield = blend.kinds(TerrainsBiomes.LAKE_SHIELD);
        ShieldField field = shield == null ? null : ShieldField.find(state);
        if (!ChunkGrid.usable(field)) {
            return;
        }
        NormalNoise noise = field.noise();
        float[] rocks = ChunkGrid.of(chunk, field::rock);
        float[] blotches = ChunkGrid.noise(chunk, noise, 48, 120);
        float[] groves = ChunkGrid.noise(chunk, noise, 66, 140);
        float[] bogs = ChunkGrid.noise(chunk, noise, 38, 160);
        int[] tops = ChunkGrid.tops(chunk);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        for (int i = 0; i < 256; i++) {
            int x = i & 15;
            int z = i >> 4;
            if (shield[i] == 0) {
                continue;
            }
            int blockX = minX + x;
            int blockZ = minZ + z;
            int top = tops[i];
            int low = ChunkGrid.lowest(tops, x, z);
            int hash = HashCommon.mix(blockX * 0x1F1F1F1F ^ blockZ * 0x2545F491);
            int patch = HashCommon.mix(((blockX + (hash >> 3 & 1)) >> 1) * 0x2C1B3C6D ^ ((blockZ + (hash >> 4 & 1)) >> 1) * 0x297A2D39) >>> 5;
            double rock = ChunkGrid.at(rocks, x, z) + 0.02 * ((patch & 7) - 3.5);
            if (top < SEA) {
                cover(chunk, pos, blockX, top, blockZ, rock > 0 ? rock(blotches, x, z, patch) : BED[patch & 7]);
            } else if (rock > 0.02 || top - low >= 3) {
                double stripe = field.stripes(blockX, blockZ);
                boolean crack = rock < 0.32 && top - low < 2 && stripe > 0.34;
                for (int y = top; y > Math.min(top - SKIN, low - 2); y--) {
                    BlockState kind = y == top && crack ? CRACK[patch >> 4 & 7] : stripe < -0.36 ? DIORITE : rock(blotches, x, z, patch + (y >> 1));
                    if (!cover(chunk, pos, blockX, y, blockZ, kind)) {
                        break;
                    }
                }
            } else if (top <= SEA + 1) {
                if ((patch & 15) < 11) {
                    cover(chunk, pos, blockX, top, blockZ, SHORE[patch >> 4 & 7]);
                }
            } else if (rock > -0.07) {
                if ((patch & 7) < 6) {
                    cover(chunk, pos, blockX, top, blockZ, (patch & 8) == 0 ? CRACK[patch >> 4 & 7] : PODZOL);
                }
            } else {
                double bog = ChunkGrid.at(bogs, x, z);
                double grove = ChunkGrid.at(groves, x, z);
                if (bog > 0.3 && top <= SEA + 3) {
                    cover(chunk, pos, blockX, top, blockZ, (patch & 7) < 5 ? MOSS : (patch & 7) < 7 ? MUD : COARSE_DIRT);
                } else if (grove > 0.16 && (patch & 7) < 6) {
                    cover(chunk, pos, blockX, top, blockZ, (patch & 7) < 4 ? PODZOL : (patch & 7) < 5 ? COARSE_DIRT : MOSS);
                }
            }
        }
    }

    private static BlockState rock(float[] blotches, int x, int z, int salt) {
        double value = ChunkGrid.at(blotches, x, z) + 0.05 * ((HashCommon.mix(salt) >>> 9 & 7) - 3.5);
        return value > -0.08 ? GRANITE : value > -0.26 ? STONE : value > -0.36 ? DIORITE : ANDESITE;
    }

    private static boolean cover(ChunkAccess chunk, BlockPos.MutableBlockPos pos, int x, int y, int z, BlockState state) {
        BlockState old = chunk.getBlockState(pos.set(x, y, z));
        if (old.is(BlockTags.DIRT) || old.is(BlockTags.SAND) || old.is(Blocks.GRAVEL) || old.is(Blocks.CLAY) || old.is(Blocks.STONE)) {
            chunk.setBlockState(pos, state, false);
            return true;
        }
        return false;
    }
}

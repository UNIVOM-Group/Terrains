package com.mrlacar.terrains.worldgen.valley;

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

public final class ValleyGround {
    private static final int SEA = 62;
    private static final int SKIN = 5;
    private static final int DEEPEST = 70;
    private static final double TALUS = 18;
    private static final double SHOULDER = 40;
    private static final float FAR = 300;
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState GRANITE = Blocks.GRANITE.defaultBlockState();
    private static final BlockState DIORITE = Blocks.DIORITE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState MOSSY = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState[] BED = {GRAVEL, GRAVEL, STONE, GRAVEL, SAND, COBBLESTONE, GRAVEL, CLAY};
    private static final BlockState[] TALUS_BLOCKS = {PODZOL, GRAVEL, PODZOL, COARSE_DIRT, COBBLESTONE, PODZOL, MOSSY, GRAVEL};

    private ValleyGround() {
    }

    public static void paint(ChunkAccess chunk, RandomState state, GroundBlend blend) {
        byte[] valley = blend.kinds(TerrainsBiomes.GRANITE_VALLEY);
        ValleyField field = valley == null ? null : ValleyField.find(state);
        if (ChunkGrid.usable(field)) {
            new Painter(chunk, field, valley).paint();
        }
    }

    private static final class Painter {
        private final ChunkAccess chunk;
        private final byte[] valley;
        private final int minX;
        private final int minZ;
        private final float[] outs;
        private final float[] rivers;
        private final float[] groves;
        private final float[] blotches;
        private final float[] swings;
        private final float[] dykes;
        private final int[] tops;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        private Painter(ChunkAccess chunk, ValleyField field, byte[] valley) {
            this.chunk = chunk;
            this.valley = valley;
            this.minX = chunk.getPos().getMinBlockX();
            this.minZ = chunk.getPos().getMinBlockZ();
            this.rivers = new float[25];
            this.outs = ChunkGrid.of(chunk, (x, z) -> {
                ValleyField.Spot spot = field.spot(x, z);
                this.rivers[((z - this.minZ) >> 2) * 5 + ((x - this.minX) >> 2)] = spot.where > 0 ? (float) Math.min(spot.river, FAR) : FAR;
                return spot.where > 0 ? Math.min(spot.out, FAR) : FAR;
            });
            this.groves = ChunkGrid.noise(chunk, field.noise(), 44, 300);
            this.blotches = ChunkGrid.noise(chunk, field.noise(), 36, 320);
            this.swings = ChunkGrid.noise(chunk, field.noise(), 70, 340);
            this.dykes = ChunkGrid.noise(chunk, field.noise(), 58, 360);
            this.tops = ChunkGrid.tops(chunk);
        }

        private void paint() {
            for (int i = 0; i < 256; i++) {
                int x = i & 15;
                int z = i >> 4;
                if (this.valley[i] > 0) {
                    column(x, z, this.tops[i]);
                }
            }
        }

        private void column(int x, int z, int top) {
            double out = ChunkGrid.at(this.outs, x, z);
            double river = ChunkGrid.at(this.rivers, x, z);
            double grove = ChunkGrid.at(this.groves, x, z);
            int low = ChunkGrid.lowest(this.tops, x, z);
            int high = ChunkGrid.highest(this.tops, x, z);
            int hash = HashCommon.mix((this.minX + x) * 0x1F1F1F1F ^ (this.minZ + z) * 0x2545F491);
            int patch = HashCommon.mix(((this.minX + x + (hash >> 3 & 1)) >> 1) * 0x2C1B3C6D ^ ((this.minZ + z + (hash >> 4 & 1)) >> 1) * 0x297A2D39) >>> 5;
            boolean steep = high - top >= 3 || top - low >= 3 || high - low >= 4;
            if (top < SEA) {
                if (river < 11) {
                    cover(x, z, top, BED[patch & 7]);
                }
                return;
            }
            if (steep && top > SEA + 3 || out > TALUS && out < SHOULDER) {
                rock(x, z, top, Math.min(DEEPEST, top - low + SKIN), top - low >= 6);
            } else if (out >= SHOULDER) {
                double bare = grove + 0.07 * ((patch & 7) - 3.5);
                if (bare > -0.12) {
                    rock(x, z, top, SKIN, false);
                } else if (bare < -0.3) {
                    cover(x, z, top, (patch & 3) == 0 ? COARSE_DIRT : PODZOL);
                }
            } else if (top <= SEA + 1 && river < 10) {
                if ((patch & 7) < 4) {
                    cover(x, z, top, (patch & 8) == 0 ? GRAVEL : SAND);
                }
            } else if (out > -3 + 5 * grove) {
                if ((patch & 15) < 13) {
                    cover(x, z, top, TALUS_BLOCKS[patch >> 4 & 7]);
                }
            } else if (out > -20 + 46 * grove) {
                int kind = patch & 15;
                if (kind < 11) {
                    cover(x, z, top, kind < 7 ? PODZOL : kind < 9 ? COARSE_DIRT : MOSS);
                }
            }
        }

        private void cover(int x, int z, int top, BlockState state) {
            BlockState old = this.chunk.getBlockState(this.pos.set(this.minX + x, top, this.minZ + z));
            if (earth(old) || old.is(Blocks.STONE)) {
                this.chunk.setBlockState(this.pos, state, false);
            }
        }

        private void rock(int x, int z, int top, int depth, boolean streaked) {
            double blotch = ChunkGrid.at(this.blotches, x, z);
            double swing = 5 * ChunkGrid.at(this.swings, x, z);
            double dyke = ChunkGrid.at(this.dykes, x, z);
            int blockX = this.minX + x;
            int blockZ = this.minZ + z;
            boolean dark = streaked && (HashCommon.mix(blockX * 0x3C6EF35F ^ blockZ * 0x19660D) >>> 7 & 7) == 0;
            for (int y = top; y > top - depth; y--) {
                BlockState old = this.chunk.getBlockState(this.pos.set(blockX, y, blockZ));
                if (!earth(old) && !old.is(Blocks.STONE) && !old.is(Blocks.GRAVEL)) {
                    if (old.isAir()) {
                        continue;
                    }
                    return;
                }
                this.chunk.setBlockState(this.pos, kind(blotch, swing, dyke, y, dark && y > top - 0.55 * depth), false);
            }
        }

        private static BlockState kind(double blotch, double swing, double dyke, int y, boolean dark) {
            if (Math.abs(dyke + 0.006 * (y - 100)) < 0.022) {
                return DIORITE;
            }
            if (dark) {
                return TUFF;
            }
            double value = blotch + 0.2 * Math.sin(0.12 * y + swing);
            return value > 0.02 ? GRANITE : value < -0.28 ? ANDESITE : value < -0.2 ? DIORITE : STONE;
        }

        private static boolean earth(BlockState state) {
            return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY);
        }
    }
}

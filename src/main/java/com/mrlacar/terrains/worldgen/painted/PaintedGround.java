package com.mrlacar.terrains.worldgen.painted;

import com.mrlacar.terrains.worldgen.ChunkGrid;
import com.mrlacar.terrains.worldgen.GroundBlend;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

public final class PaintedGround {
    private static final int SEA = 62;
    private static final int SKIN = 9;
    private static final int REACH = 6;
    private static final BlockState YELLOW = Blocks.YELLOW_TERRACOTTA.defaultBlockState();
    private static final BlockState WHITE = Blocks.WHITE_TERRACOTTA.defaultBlockState();
    private static final BlockState PALE = Blocks.LIGHT_GRAY_TERRACOTTA.defaultBlockState();
    private static final BlockState RED = Blocks.RED_TERRACOTTA.defaultBlockState();
    private static final BlockState ORANGE = Blocks.ORANGE_TERRACOTTA.defaultBlockState();
    private static final BlockState PLAIN = Blocks.TERRACOTTA.defaultBlockState();
    private static final BlockState BROWN = Blocks.BROWN_TERRACOTTA.defaultBlockState();
    private static final BlockState GRAY = Blocks.GRAY_TERRACOTTA.defaultBlockState();
    private static final BlockState PINK = Blocks.PINK_TERRACOTTA.defaultBlockState();
    private static final BlockState CREAM = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private static final BlockState TAN = Blocks.PACKED_MUD.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState[] HILL_BANDS = {
            YELLOW, YELLOW, YELLOW, WHITE, YELLOW, YELLOW, ORANGE, ORANGE, RED, RED, RED, PALE, RED, BROWN, YELLOW, YELLOW,
            CREAM, YELLOW, GRAY, YELLOW, YELLOW, ORANGE, RED, RED, WHITE, RED, RED, PLAIN, YELLOW, YELLOW, PALE, PALE,
            WHITE, YELLOW, YELLOW, BROWN, RED, RED, ORANGE, YELLOW, YELLOW, CREAM, CREAM, YELLOW, GRAY, PALE, YELLOW, RED};
    private static final BlockState[] PILLAR_BANDS = {
            ORANGE, ORANGE, PLAIN, ORANGE, ORANGE, PINK, ORANGE, ORANGE, WHITE, ORANGE, PLAIN, PLAIN, RED, ORANGE, ORANGE, YELLOW,
            ORANGE, ORANGE, PINK, PINK, ORANGE, WHITE, WHITE, ORANGE, PLAIN, ORANGE, ORANGE, RED, RED, ORANGE, CREAM, ORANGE};
    private static final BlockState[] CAP_BANDS = {WHITE, WHITE, CREAM, WHITE, PINK, WHITE, CREAM, WHITE};
    private static final BlockState[] PAN = {TAN, COARSE_DIRT, PALE, TAN, YELLOW, GRAVEL, TAN, SAND};
    private static final BlockState[] STREET = {ORANGE, SAND, PLAIN, COARSE_DIRT, TAN, ORANGE, GRAVEL, PINK};

    private PaintedGround() {
    }

    public static void paint(ChunkAccess chunk, RandomState state, GroundBlend blend) {
        byte[] kinds = blend.kinds(TerrainsBiomes.PAINTED_HILLS, TerrainsBiomes.HOODOOS);
        PaintedField field = kinds == null ? null : PaintedField.find(state);
        if (ChunkGrid.usable(field)) {
            new Painter(chunk, field, kinds).paint();
        }
    }

    private static BlockState band(BlockState[] bands, int layer) {
        return bands[Math.floorMod(layer, bands.length)];
    }

    private static final class Painter {
        private final ChunkAccess chunk;
        private final PaintedField field;
        private final byte[] kinds;
        private final int minX;
        private final int minZ;
        private final int[] tops;
        private final float[] dips;
        private final float[] pans;
        private final float[] greens;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        private Painter(ChunkAccess chunk, PaintedField field, byte[] kinds) {
            this.chunk = chunk;
            this.field = field;
            this.kinds = kinds;
            this.minX = chunk.getPos().getMinBlockX();
            this.minZ = chunk.getPos().getMinBlockZ();
            this.tops = ChunkGrid.tops(chunk);
            this.dips = ChunkGrid.of(chunk, field::dip);
            this.pans = ChunkGrid.of(chunk, field::pan);
            this.greens = ChunkGrid.noise(chunk, field.noise(), 40, 130);
        }

        private void paint() {
            boolean pillars = false;
            for (int i = 0; i < 256; i++) {
                int x = i & 15;
                int z = i >> 4;
                int kind = this.kinds[i];
                pillars |= kind == 2;
                if (kind > 0) {
                    column(x, z, this.tops[i], kind == 2);
                }
            }
            if (pillars || near()) {
                hoodoos();
            }
        }

        private boolean near() {
            for (int k = 0; k < 4; k++) {
                int x = this.minX + (k & 1) * 23 - 4;
                int z = this.minZ + (k >> 1) * 23 - 4;
                if (this.field.zone(x, z) > PaintedField.HOODOOS) {
                    return true;
                }
            }
            return false;
        }

        private void column(int x, int z, int top, boolean hoodoo) {
            if (top < SEA) {
                return;
            }
            int blockX = this.minX + x;
            int blockZ = this.minZ + z;
            int low = ChunkGrid.lowest(this.tops, x, z);
            int high = ChunkGrid.highest(this.tops, x, z);
            int hash = HashCommon.mix(blockX * 0x1F1F1F1F ^ blockZ * 0x2545F491);
            int patch = HashCommon.mix(((blockX + (hash >> 3 & 1)) >> 1) * 0x2C1B3C6D ^ ((blockZ + (hash >> 4 & 1)) >> 1) * 0x297A2D39) >>> 5;
            int dip = Mth.floor(ChunkGrid.at(this.dips, x, z) + 0.5);
            double above = top - ChunkGrid.at(this.pans, x, z);
            boolean level = high - low <= 1 && above < (hoodoo ? 6 : 4.5);
            BlockState[] bands = hoodoo ? PILLAR_BANDS : HILL_BANDS;
            for (int y = top; y > Math.min(top - SKIN, low - 3); y--) {
                BlockState old = this.chunk.getBlockState(this.pos.set(blockX, y, blockZ));
                if (old.isAir()) {
                    continue;
                }
                if (!old.is(BlockTags.BASE_STONE_OVERWORLD) && !old.is(BlockTags.DIRT) && !old.is(BlockTags.SAND) && !old.is(Blocks.GRAVEL)
                        && !old.is(Blocks.SANDSTONE) && !old.is(Blocks.RED_SANDSTONE) && !old.is(BlockTags.TERRACOTTA)) {
                    break;
                }
                BlockState made = band(bands, y + dip);
                if (y == top && level) {
                    float green = ChunkGrid.at(this.greens, x, z);
                    double turf = green + 0.05 * ((patch & 7) - 3.5);
                    if (turf > 0.04 && old.is(Blocks.GRASS_BLOCK)) {
                        continue;
                    }
                    made = turf > -0.1 ? COARSE_DIRT : (hoodoo ? STREET : PAN)[patch >> 4 & 7];
                }
                this.chunk.setBlockState(this.pos, made, false);
            }
        }

        private void hoodoos() {
            int fromX = Math.floorDiv(this.minX - REACH, PaintedField.CELL);
            int toX = Math.floorDiv(this.minX + 15 + REACH, PaintedField.CELL);
            int fromZ = Math.floorDiv(this.minZ - REACH, PaintedField.CELL);
            int toZ = Math.floorDiv(this.minZ + 15 + REACH, PaintedField.CELL);
            for (int cellZ = fromZ; cellZ <= toZ; cellZ++) {
                for (int cellX = fromX; cellX <= toX; cellX++) {
                    PaintedField.Hoodoo hoodoo = this.field.hoodoo(cellX, cellZ);
                    if (hoodoo != null) {
                        raise(hoodoo);
                    }
                }
            }
        }

        private static double layer(int layer) {
            int hash = HashCommon.mix(layer >> 1) >>> 8 & 15;
            return hash < 4 ? 0.74 : hash < 9 ? 0.92 : hash < 14 ? 1.08 : 1.24;
        }

        private void raise(PaintedField.Hoodoo hoodoo) {
            int top = Mth.floor(hoodoo.top());
            double high = hoodoo.top() - hoodoo.foot();
            double reach = Math.min(REACH, hoodoo.radius() * hoodoo.stretch() * 1.9 + 1);
            int dip = Mth.floor(this.field.dip(hoodoo.x(), hoodoo.z()) + 0.5);
            int fromX = Math.max(this.minX, Mth.floor(hoodoo.x() - reach));
            int toX = Math.min(this.minX + 15, Mth.ceil(hoodoo.x() + reach));
            int fromZ = Math.max(this.minZ, Mth.floor(hoodoo.z() - reach));
            int toZ = Math.min(this.minZ + 15, Mth.ceil(hoodoo.z() + reach));
            for (int z = fromZ; z <= toZ; z++) {
                for (int x = fromX; x <= toX; x++) {
                    double share = hoodoo.share(x + 0.5, z + 0.5);
                    int ground = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
                    if (ground < SEA) {
                        continue;
                    }
                    boolean middle = Math.abs(x + 0.5 - hoodoo.x()) <= 0.5 && Math.abs(z + 0.5 - hoodoo.z()) <= 0.5;
                    for (int y = ground + 1; y <= top; y++) {
                        double t = Mth.clamp((y - hoodoo.foot()) / high, 0, 1);
                        double wide = hoodoo.radius() * (1 + 0.75 * (1 - t) * (1 - t) * (1 - t)) * layer(y + dip);
                        if (y >= top - 1) {
                            wide = hoodoo.kind() < 3 ? hoodoo.radius() * 1.2 : y == top ? 0.55 * hoodoo.radius() : 0.8 * hoodoo.radius();
                        }
                        if (share > wide && !middle) {
                            continue;
                        }
                        BlockState made = t > 0.8 && hoodoo.kind() != 5 ? band(CAP_BANDS, y + dip) : band(PILLAR_BANDS, y + dip);
                        this.chunk.setBlockState(this.pos.set(x, y, z), made, false);
                    }
                }
            }
        }
    }
}

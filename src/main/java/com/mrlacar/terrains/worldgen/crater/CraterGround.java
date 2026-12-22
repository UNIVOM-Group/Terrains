package com.mrlacar.terrains.worldgen.crater;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

public final class CraterGround {
    static final double STEEP = 0.55;
    static final double MIXED = 0.42;
    static final double GENTLE = 0.3;
    static final int SOIL_DEPTH = 3;
    static final int ROCK_DEPTH = 4;
    static final int DEBRIS_DEPTH = 2;
    static final int BAND = 4;
    static final double SCORCH = 0.55;
    static final double FRAGMENT_ROUGH = 0.25;
    static final double VEIN = 0.045;
    static final double LIP = 1.6;
    static final double MOUND = 0.26;
    static final double MOUND_TALL = 0.62;
    static final double POD_CLUSTER = 0.5;
    static final double ROOT_LINE = 0.025;
    static final double WALL_MOSS = 0.12;
    static final double RIM_GROWTH = 0.45;
    static final double SPILL = 0.7;
    static final double BANK_TUFTS = 0.45;
    static final double NEAR_GROWTH = 0.4;
    static final double NEAR_FROM = 3;
    static final double NEAR_SPAN = 14;
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState COBBLED_DEEPSLATE = Blocks.COBBLED_DEEPSLATE.defaultBlockState();
    private static final BlockState CALCITE = Blocks.CALCITE.defaultBlockState();
    private static final BlockState SMOOTH_BASALT = Blocks.SMOOTH_BASALT.defaultBlockState();
    private static final BlockState MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState TURF = CraterBlocks.TURF;
    private static final BlockState SOIL = CraterBlocks.SOIL;
    private static final BlockState FOLIAGE = CraterBlocks.FOLIAGE;
    private static final BlockState POD = CraterBlocks.POD;
    private static final BlockState IMPACTITE = CraterBlocks.IMPACTITE;
    private static final BlockState GLOWING = CraterBlocks.GLOWING;
    private static final BlockState STAR_CORE = CraterBlocks.STAR_CORE;
    private static final BlockState VIOLET = CraterBlocks.VIOLET;
    private static final BlockState TEAL = CraterBlocks.TEAL;
    private static final BlockState VENT = CraterBlocks.VENT;
    private static final BlockState[] BANDS = {IMPACTITE, CALCITE, IMPACTITE, SMOOTH_BASALT, IMPACTITE};

    private CraterGround() {
    }

    public static void paint(ChunkAccess chunk, RandomState randomState) {
        CraterField field = CraterField.find(randomState);
        if (field == null || field.noise() == null) {
            return;
        }
        ChunkPos at = chunk.getPos();
        Crater crater = field.touching(at);
        if (crater == null) {
            return;
        }
        CraterField.Shape shape = new CraterField.Shape();
        int minY = chunk.getMinBuildHeight() + 4;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = at.getMinBlockX() + x;
                int blockZ = at.getMinBlockZ() + z;
                field.shape(crater, blockX, blockZ, shape);
                if (shape.zone == CraterField.NONE) {
                    continue;
                }
                int top = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                if (top < minY || wet(chunk, x, top + 1, z)) {
                    continue;
                }
                long hash = CraterField.hash(crater.seed, blockX, 0, blockZ);
                double dice = CraterField.unit(hash);
                switch (shape.zone) {
                    case CraterField.FLOOR -> {
                        soil(chunk, x, top, z, TURF);
                        if (shape.pool != null && shape.poolRho < CraterField.POOL_BANK + 0.25) {
                            if (dice < BANK_TUFTS) {
                                raise(chunk, x, top + 1, z, dice < BANK_TUFTS * 0.12 ? POD : FOLIAGE);
                            }
                        } else {
                            undergrowth(chunk, field, x, top, z, blockX, blockZ, dice, 1 + NEAR_GROWTH * near(crater, blockX, blockZ));
                        }
                    }
                    case CraterField.POOL -> soil(chunk, x, top, z, SOIL);
                    case CraterField.WALL -> {
                        if (shape.slope > STEEP || shape.slope > MIXED && dice < (shape.slope - MIXED) / (STEEP - MIXED)) {
                            rock(chunk, field, crater, x, top, z, blockX, blockZ);
                            if (field.noise(blockX * 1.3, 1070, blockZ * 1.3) > WALL_MOSS) {
                                swap(chunk, x, top, z, FOLIAGE);
                            }
                        } else {
                            soil(chunk, x, top, z, TURF);
                            undergrowth(chunk, field, x, top, z, blockX, blockZ, dice, shape.slope < GENTLE ? 1 : 0.5);
                        }
                    }
                    case CraterField.RIM -> {
                        double beyond = (shape.rel - 1) * crater.radius;
                        double growth = 1 - (1 - RIM_GROWTH) * Mth.clamp((beyond + CraterField.RIM_BAND_IN) / (CraterField.RIM_BAND_IN + CraterField.RIM_BAND_OUT), 0, 1);
                        if (overgrown(field, blockX, blockZ, growth)) {
                            soil(chunk, x, top, z, TURF);
                            undergrowth(chunk, field, x, top, z, blockX, blockZ, dice, growth * 0.6);
                        } else {
                            cover(chunk, x, top, z, debris(dice), DEBRIS_DEPTH);
                        }
                    }
                    case CraterField.EJECTA -> {
                        double u = Mth.clamp((shape.rel - 1) * crater.radius / crater.ejecta, 0, 1);
                        double growth = RIM_GROWTH * Math.max(0, 1 - u / SPILL);
                        if (overgrown(field, blockX, blockZ, growth * growth / RIM_GROWTH)) {
                            soil(chunk, x, top, z, TURF);
                            if (dice < 0.2 * growth) {
                                raise(chunk, x, top + 1, z, dice < 0.02 * growth ? POD : FOLIAGE);
                            }
                        } else {
                            double share = SCORCH * (1 - u) * (1 - u);
                            if (field.noise(blockX * 0.11, 970, blockZ * 0.11) > 1 - 2 * share) {
                                cover(chunk, x, top, z, scorched(dice), 1);
                            }
                        }
                    }
                    case CraterField.PIT_FLOOR -> {
                        if (dice < 0.7) {
                            soil(chunk, x, top, z, TURF);
                            if (dice < 0.16) {
                                raise(chunk, x, top + 1, z, FOLIAGE);
                            }
                        } else {
                            cover(chunk, x, top, z, dice < 0.85 ? COARSE_DIRT : IMPACTITE, DEBRIS_DEPTH);
                        }
                    }
                    case CraterField.PIT_WALL -> cover(chunk, x, top, z, dice < 0.3 ? TURF : dice < 0.55 ? COARSE_DIRT : dice < 0.8 ? GRAVEL : IMPACTITE, DEBRIS_DEPTH);
                    case CraterField.PIT_RIM -> {
                        if (dice < 0.8) {
                            cover(chunk, x, top, z, dice < 0.4 ? GRAVEL : COARSE_DIRT, 1);
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        for (Crater.Pit pit : crater.pits) {
            fragment(chunk, field, crater, pit);
        }
        for (Crater.Fissure fissure : crater.fissures) {
            fissure(chunk, crater, fissure);
        }
    }

    private static double near(Crater crater, int blockX, int blockZ) {
        return Mth.clamp(1 - (crater.meteor.gap(blockX + 0.5, blockZ + 0.5) - NEAR_FROM) / NEAR_SPAN, 0, 1);
    }

    private static boolean overgrown(CraterField field, int blockX, int blockZ, double share) {
        if (share <= 0) {
            return false;
        }
        double patch = field.noise(blockX * 1.2, 1080, blockZ * 1.2) + 0.4 * field.noise(blockX * 4.0, 1085, blockZ * 4.0);
        return patch > 0.9 - 1.8 * share;
    }

    private static void undergrowth(ChunkAccess chunk, CraterField field, int x, int top, int z, int blockX, int blockZ, double dice, double amount) {
        double root = field.noise(blockX * 0.8, 1050, blockZ * 0.8);
        if (Math.abs(root) < ROOT_LINE * amount) {
            double gx = field.noise((blockX + 1) * 0.8, 1050, blockZ * 0.8) - field.noise((blockX - 1) * 0.8, 1050, blockZ * 0.8);
            double gz = field.noise(blockX * 0.8, 1050, (blockZ + 1) * 0.8) - field.noise(blockX * 0.8, 1050, (blockZ - 1) * 0.8);
            BlockState fibre = Math.abs(gx) > Math.abs(gz) ? CraterBlocks.TENDRIL_Z : CraterBlocks.TENDRIL_X;
            if (field.noise(blockX * 2.5, 1060, blockZ * 2.5) > -0.1) {
                raise(chunk, x, top + 1, z, fibre);
            } else {
                swap(chunk, x, top, z, fibre);
            }
            return;
        }
        double mound = field.noise(blockX * 2.0, 1010, blockZ * 2.0) + 0.35 * field.noise(blockX * 6.0, 1015, blockZ * 6.0);
        double threshold = MOUND + (1 - amount) * 0.4;
        if (mound > threshold) {
            int height = mound > threshold + MOUND_TALL - MOUND && dice < 0.6 ? 2 : 1;
            for (int k = 1; k <= height; k++) {
                raise(chunk, x, top + k, z, FOLIAGE);
            }
            if (dice < 0.035 * amount) {
                raise(chunk, x, top + height + 1, z, POD);
            }
            return;
        }
        if (field.noise(blockX * 4.5, 1030, blockZ * 4.5) > POD_CLUSTER + (1 - amount) * 0.2 && dice < 0.6) {
            raise(chunk, x, top + 1, z, POD);
        }
    }

    private static void raise(ChunkAccess chunk, int x, int y, int z, BlockState state) {
        if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight() - 1) {
            return;
        }
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        if (section.getBlockState(x, y & 15, z).isAir()) {
            section.setBlockState(x, y & 15, z, state, false);
        }
    }

    public static boolean vein(CraterField field, int x, int y, int z) {
        return Math.abs(field.noise(x * 1.4, y * 2.2 + 980, z * 1.4)) < VEIN;
    }

    private static BlockState veinBlock(double dice) {
        return dice < 0.75 ? GLOWING : dice < 0.9 ? VIOLET : TEAL;
    }

    private static void fissure(ChunkAccess chunk, Crater crater, Crater.Fissure fissure) {
        ChunkPos at = chunk.getPos();
        double reach = fissure.width() + LIP + 1;
        double[] xs = fissure.xs();
        double[] zs = fissure.zs();
        int fromX = Math.max(at.getMinBlockX(), Mth.floor(Crater.minOf(xs) - reach));
        int toX = Math.min(at.getMaxBlockX(), Mth.ceil(Crater.maxOf(xs) + reach));
        int fromZ = Math.max(at.getMinBlockZ(), Mth.floor(Crater.minOf(zs) - reach));
        int toZ = Math.min(at.getMaxBlockZ(), Mth.ceil(Crater.maxOf(zs) + reach));
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double[] along = new double[1];
        for (int blockX = fromX; blockX <= toX; blockX++) {
            for (int blockZ = fromZ; blockZ <= toZ; blockZ++) {
                int x = blockX & 15;
                int z = blockZ & 15;
                double d = fissure.gap(blockX + 0.5, blockZ + 0.5, along);
                double half = 0.5 * fissure.width() * Math.pow(1 - along[0], 0.6);
                boolean vent = isVent(fissure, blockX, blockZ);
                if (d > half + LIP && !vent) {
                    continue;
                }
                int top = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                while (top > chunk.getMinBuildHeight() + 1 && CraterBlocks.loose(chunk.getBlockState(pos.set(blockX, top, blockZ)))) {
                    chunk.setBlockState(pos, AIR, false);
                    top--;
                }
                if (wet(chunk, x, top + 1, z)) {
                    continue;
                }
                int depth = (int) Math.round(fissure.depth() * (1 - 0.5 * along[0]));
                double dice = CraterField.unit(CraterField.hash(crater.seed + 31, blockX, 0, blockZ));
                if (d <= half + 0.35 || vent) {
                    int bottom = top - depth;
                    for (int y = top + 2; y > bottom; y--) {
                        chunk.setBlockState(pos.set(blockX, y, blockZ), AIR, false);
                    }
                    chunk.setBlockState(pos.set(blockX, bottom, blockZ), vent ? VENT : dice < 0.6 ? MAGMA : IMPACTITE, false);
                    chunk.setBlockState(pos.set(blockX, bottom - 1, blockZ), IMPACTITE, false);
                } else {
                    for (int i = 0; i <= depth; i++) {
                        if (!swap(chunk, x, top - i, z, i == 0 && dice < 0.3 ? GLOWING : IMPACTITE)) {
                            break;
                        }
                    }
                }
            }
        }
    }

    private static boolean isVent(Crater.Fissure fissure, int x, int z) {
        for (int i = 0; i < fissure.ventX().length; i++) {
            if (fissure.ventX()[i] == x && fissure.ventZ()[i] == z) {
                return true;
            }
        }
        return false;
    }

    private static BlockState debris(double dice) {
        if (dice < 0.3) {
            return GRAVEL;
        }
        if (dice < 0.67) {
            return IMPACTITE;
        }
        if (dice < 0.89) {
            return COARSE_DIRT;
        }
        return dice < 0.97 ? SMOOTH_BASALT : GLOWING;
    }

    private static BlockState scorched(double dice) {
        if (dice < 0.45) {
            return COARSE_DIRT;
        }
        if (dice < 0.75) {
            return GRAVEL;
        }
        return dice < 0.9 ? TUFF : COBBLED_DEEPSLATE;
    }

    private static boolean wet(ChunkAccess chunk, int x, int y, int z) {
        if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) {
            return false;
        }
        return !chunk.getSection(chunk.getSectionIndex(y)).getBlockState(x, y & 15, z).getFluidState().isEmpty();
    }

    private static void soil(ChunkAccess chunk, int x, int top, int z, BlockState surface) {
        for (int i = 0; i <= SOIL_DEPTH; i++) {
            if (!swap(chunk, x, top - i, z, i == 0 ? surface : SOIL)) {
                return;
            }
        }
    }

    private static void rock(ChunkAccess chunk, CraterField field, Crater crater, int x, int top, int z, int blockX, int blockZ) {
        int shift = (int) Math.floor(3 * field.noise(blockX * 0.08, 960, blockZ * 0.08));
        for (int i = 0; i < ROCK_DEPTH; i++) {
            int y = top - i;
            BlockState state = vein(field, blockX, y, blockZ) ? veinBlock(CraterField.unit(CraterField.hash(crater.seed + 41, blockX, y, blockZ)))
                    : BANDS[Math.floorMod(Math.floorDiv(y + shift, BAND), BANDS.length)];
            if (!swap(chunk, x, y, z, state)) {
                return;
            }
        }
    }

    private static void cover(ChunkAccess chunk, int x, int top, int z, BlockState surface, int depth) {
        for (int i = 0; i < depth; i++) {
            if (!swap(chunk, x, top - i, z, surface)) {
                return;
            }
        }
    }

    private static boolean swap(ChunkAccess chunk, int x, int y, int z, BlockState placed) {
        if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) {
            return false;
        }
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        BlockState state = section.getBlockState(x, y & 15, z);
        if (!replaceable(state)) {
            return false;
        }
        section.setBlockState(x, y & 15, z, placed, false);
        return true;
    }

    private static boolean replaceable(BlockState state) {
        return state == TURF || state == SOIL || state == IMPACTITE || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL)
                || state.is(Blocks.CLAY) || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.PACKED_ICE) || state.is(BlockTags.TERRACOTTA)
                || state.is(GroundBlocks.LOOSE) || state == GroundBlocks.GLACIAL_ICE;
    }

    private static void fragment(ChunkAccess chunk, CraterField field, Crater crater, Crater.Pit pit) {
        ChunkPos at = chunk.getPos();
        double size = pit.fragment();
        double cy = pit.floor() - 0.1 * size;
        int reach = (int) Math.ceil(size * (1 + FRAGMENT_ROUGH)) + 1;
        int fromX = Math.max(at.getMinBlockX(), Mth.floor(pit.x()) - reach);
        int toX = Math.min(at.getMaxBlockX(), Mth.floor(pit.x()) + reach);
        int fromZ = Math.max(at.getMinBlockZ(), Mth.floor(pit.z()) - reach);
        int toZ = Math.min(at.getMaxBlockZ(), Mth.floor(pit.z()) + reach);
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int bx = fromX; bx <= toX; bx++) {
            for (int bz = fromZ; bz <= toZ; bz++) {
                int top = Integer.MIN_VALUE;
                for (int by = Mth.floor(cy - reach); by <= Mth.ceil(cy + reach); by++) {
                    double dx = bx + 0.5 - pit.x();
                    double dy = (by + 0.5 - cy) / 0.8;
                    double dz = bz + 0.5 - pit.z();
                    double edge = size * (1 + FRAGMENT_ROUGH * field.noise(bx * 0.4, by * 0.4 + 500, bz * 0.4));
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d > edge) {
                        continue;
                    }
                    double dice = CraterField.unit(CraterField.hash(crater.seed + 17, bx, by, bz));
                    BlockState state = d < 0.45 * edge && dice < 0.35 ? STAR_CORE : dice < 0.32 ? GLOWING : IMPACTITE;
                    chunk.setBlockState(pos.set(bx, by, bz), state, false);
                    top = by;
                }
                if (top == Integer.MIN_VALUE || field.noise(bx * 4.0, 1090, bz * 4.0) < -0.15) {
                    continue;
                }
                chunk.setBlockState(pos.set(bx, top, bz), TURF, false);
                double dice = CraterField.unit(CraterField.hash(crater.seed + 19, bx, top, bz));
                if (dice < 0.3 && chunk.getBlockState(pos.set(bx, top + 1, bz)).isAir()) {
                    chunk.setBlockState(pos, dice < 0.05 ? POD : FOLIAGE, false);
                }
            }
        }
    }
}

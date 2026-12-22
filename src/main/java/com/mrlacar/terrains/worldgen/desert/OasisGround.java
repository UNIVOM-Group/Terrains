package com.mrlacar.terrains.worldgen.desert;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BigDripleafBlock;
import net.minecraft.world.level.block.BigDripleafStemBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SmallDripleafBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.Arrays;
import java.util.List;

public final class OasisGround {
    static final double RIM = 3.0;
    static final double WATERLINE = 2.0;
    static final double NEAR_WATER = 5.0;
    static final double EDGE_NOISE = 0.09;
    static final double MOSS_FROM = 0.34;
    static final double MOSS_NEAR_FROM = 0.08;
    static final double CLAY_FROM = 0.3;
    static final double CLAY_POOL_CLAY_FROM = -0.12;
    static final double COARSE_FROM = 0.4;
    static final double LEDGE_FROM = 0.2;
    static final double LIP_FROM = 0.62;
    static final float DRIPLEAF_CHANCE = 0.06f;
    static final float WATER_DRIPLEAF_CHANCE = 0.11f;
    static final float CARPET_CHANCE = 0.14f;
    static final float PEBBLE_CHANCE = 0.006f;
    private static final int NOT_OURS = Integer.MIN_VALUE;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState CARPET = Blocks.MOSS_CARPET.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState RED_SAND = Blocks.RED_SAND.defaultBlockState();
    private static final BlockState SANDSTONE = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState RED_SANDSTONE = Blocks.RED_SANDSTONE.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState MOSSY_COBBLESTONE = Blocks.MOSSY_COBBLESTONE.defaultBlockState();

    private OasisGround() {
    }

    public static void carve(ChunkAccess chunk, RandomState random) {
        DesertField field = DesertField.find(random.getOrCreateNoise(DesertField.NOISE));
        if (field == null) {
            return;
        }
        NormalNoise noise = field.noise();
        if (noise == null) {
            return;
        }
        ChunkPos pos = chunk.getPos();
        for (Oasis oasis : field.oasesTouching(pos)) {
            apply(chunk, oasis, noise, pos);
        }
    }

    public static boolean apply(ChunkAccess access, Oasis oasis, NormalNoise noise, ChunkPos chunk) {
        RandomSource random = RandomSource.create(oasis.seed ^ chunk.toLong());
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        List<Oasis.Pool> pools = oasis.poolsTouching(chunk, NEAR_WATER);
        int[] tops = new int[256];
        int[] waters = new int[256];
        Arrays.fill(tops, NOT_OURS);
        Arrays.fill(waters, NOT_OURS);
        boolean placed = false;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int wx = chunk.getMinBlockX() + x;
                int wz = chunk.getMinBlockZ() + z;
                double rho = oasis.rho(wx, wz);
                if (rho > Oasis.PAINT_UNTIL) {
                    if (oasis.red && oasis.biomeCorners(wx, wz) > 0) {
                        placed |= redden(access, at, wx, wz, access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z));
                    }
                    continue;
                }
                Oasis.Pool pool = null;
                double s = Double.MAX_VALUE;
                double past = Double.MAX_VALUE;
                int rimLevel = NOT_OURS;
                for (Oasis.Pool candidate : pools) {
                    double r = candidate.rho(wx, wz);
                    double out = (r - 1) * candidate.radius();
                    if (out < past) {
                        past = out;
                        s = r;
                        pool = candidate;
                    }
                    if (out <= RIM) {
                        rimLevel = Math.max(rimLevel, candidate.level());
                    }
                }
                boolean basin = rimLevel != NOT_OURS;
                int top = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                if (!basin && !access.getBlockState(at.set(wx, top + 1, wz)).getFluidState().isEmpty()) {
                    continue;
                }
                BlockState ground = access.getBlockState(at.set(wx, top, wz));
                if (basin && ground.isAir()) {
                    int floor = rimLevel - DesertField.POOL_DEPTH_MAX - 1;
                    while (top > floor && access.getBlockState(at.set(wx, top, wz)).isAir()) {
                        top--;
                    }
                    ground = access.getBlockState(at.set(wx, top, wz));
                }
                if (!basin && !natural(ground)) {
                    continue;
                }
                int index = z << 4 | x;
                if (pool != null && s <= 1) {
                    tops[index] = dig(access, oasis, pool, s, noise, random, at, wx, wz, top);
                    waters[index] = pool.level();
                    placed = true;
                    continue;
                }
                if (basin) {
                    seal(access, liner(oasis), at, wx, wz, rimLevel - DesertField.POOL_DEPTH_MAX - 1, Math.min(top, rimLevel));
                    if (top < rimLevel) {
                        BlockState fill = green(oasis, noise, wx, wz, rho) ? DIRT : sand(oasis);
                        for (int y = top + 1; y <= rimLevel; y++) {
                            access.setBlockState(at.set(wx, y, wz), fill, false);
                        }
                        top = rimLevel;
                    }
                }
                tops[index] = cover(access, oasis, pool, past, rho, noise, random, at, wx, wz, top);
                placed = true;
            }
        }
        for (Oasis.Rock rock : oasis.rocksTouching(chunk)) {
            stack(access, oasis, rock, noise, at, chunk, tops, waters);
        }
        return placed;
    }

    private static boolean green(Oasis oasis, NormalNoise noise, int wx, int wz, double rho) {
        double ragged = EDGE_NOISE * (DesertField.noise(noise, wx, wz, 15, 51) + 0.7 * DesertField.noise(noise, wx, wz, 6, 75));
        return rho + ragged < Oasis.GREEN_UNTIL;
    }

    private static boolean redden(ChunkAccess access, BlockPos.MutableBlockPos at, int wx, int wz, int top) {
        boolean changed = false;
        for (int y = top; y > top - 8; y--) {
            BlockState state = access.getBlockState(at.set(wx, y, wz));
            if (state.is(Blocks.SAND)) {
                access.setBlockState(at, RED_SAND, false);
                changed = true;
            } else if (state.is(Blocks.SANDSTONE)) {
                access.setBlockState(at, RED_SANDSTONE, false);
                changed = true;
            }
        }
        return changed;
    }

    private static int dig(ChunkAccess access, Oasis oasis, Oasis.Pool pool, double s, NormalNoise noise, RandomSource random, BlockPos.MutableBlockPos at,
                           int wx, int wz, int top) {
        int depth = Math.max(1, (int) Math.round(pool.depth() * Math.pow(Math.max(0, 1 - s * s), pool.clay() ? 0.35 : 0.6)));
        int level = pool.level();
        int bottom = level - depth + 1;
        for (int y = level + 1; y <= top; y++) {
            access.setBlockState(at.set(wx, y, wz), AIR, false);
        }
        for (int y = top + 1; y < bottom - 1; y++) {
            access.setBlockState(at.set(wx, y, wz), DIRT, false);
        }
        for (int y = bottom; y <= level; y++) {
            access.setBlockState(at.set(wx, y, wz), WATER, false);
        }
        boolean clay = pool.clay() || s > 0.45 || DesertField.noise(noise, wx, wz, 7, 55) > 0;
        access.setBlockState(at.set(wx, bottom - 1, wz), clay ? CLAY : sand(oasis), false);
        int sealed = bottom - 2;
        if (pool.clay()) {
            access.setBlockState(at.set(wx, sealed--, wz), CLAY, false);
        }
        seal(access, liner(oasis), at, wx, wz, level - DesertField.POOL_DEPTH_MAX - 1, sealed);
        if (pool.clay() && random.nextFloat() < WATER_DRIPLEAF_CHANCE) {
            waterDripleaf(access, random, at, wx, wz, bottom, level);
        }
        return bottom - 1;
    }

    private static void seal(ChunkAccess access, BlockState fill, BlockPos.MutableBlockPos at, int wx, int wz, int from, int to) {
        for (int y = from; y <= to; y++) {
            BlockState state = access.getBlockState(at.set(wx, y, wz));
            if (state.isAir() || state.canBeReplaced() || !state.getFluidState().isEmpty()) {
                access.setBlockState(at, fill, false);
            }
        }
    }

    private static BlockState liner(Oasis oasis) {
        return oasis.red ? RED_SANDSTONE : SANDSTONE;
    }

    private static int cover(ChunkAccess access, Oasis oasis, Oasis.Pool pool, double past, double rho, NormalNoise noise, RandomSource random,
                             BlockPos.MutableBlockPos at, int wx, int wz, int top) {
        float pebble = random.nextFloat();
        float plant = random.nextFloat();
        if (!green(oasis, noise, wx, wz, rho)) {
            for (int y = top; y >= top - 2; y--) {
                BlockState ground = access.getBlockState(at.set(wx, y, wz));
                if (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT) || ground.is(Blocks.MOSS_BLOCK)) {
                    access.setBlockState(at, sand(oasis), false);
                }
            }
            if (oasis.red) {
                redden(access, at, wx, wz, top);
            }
            return pebble < PEBBLE_CHANCE ? stones(access, at, wx, wz, top, top + 1, false, oasis) : top;
        }
        double ledge = past > RIM ? oasis.ledge(noise, wx, wz, rho) : 0;
        if (ledge > LEDGE_FROM) {
            return stones(access, at, wx, wz, top - 2, ledge > LIP_FROM ? top + 1 : top, plant < 0.4f, oasis);
        }
        boolean waterline = pool != null && top == pool.level() && past <= WATERLINE;
        BlockState cover = GRASS;
        if (waterline && DesertField.noise(noise, wx, wz, 5, 57) > (pool.clay() ? CLAY_POOL_CLAY_FROM : CLAY_FROM)) {
            cover = CLAY;
        } else if (DesertField.noise(noise, wx, wz, 7, 53) > (past < NEAR_WATER ? MOSS_NEAR_FROM : MOSS_FROM)) {
            cover = MOSS;
        } else if (past > NEAR_WATER && rho > 0.5 && DesertField.noise(noise, wx, wz, 11, 69) > COARSE_FROM) {
            cover = rho > 0.75 ? sand(oasis) : COARSE_DIRT;
        }
        access.setBlockState(at.set(wx, top, wz), cover, false);
        for (int y = top - 1; y >= top - 2; y--) {
            BlockState below = access.getBlockState(at.set(wx, y, wz));
            if (below.is(BlockTags.SAND) || below.is(Blocks.SANDSTONE) || below.is(Blocks.RED_SANDSTONE)) {
                access.setBlockState(at, cover == CLAY ? CLAY : DIRT, false);
            }
        }
        if (waterline && cover != CLAY && plant < DRIPLEAF_CHANCE) {
            dripleaf(access, random, at, wx, wz, top);
        } else if (cover == MOSS && plant < CARPET_CHANCE) {
            if (access.getBlockState(at.set(wx, top + 1, wz)).isAir()) {
                access.setBlockState(at, CARPET, false);
            }
        } else if (!waterline && pebble < (rho > 0.65 ? PEBBLE_CHANCE : 0.4f * PEBBLE_CHANCE)) {
            return stones(access, at, wx, wz, top, top + 1, true, oasis);
        }
        return top;
    }

    private static int stones(ChunkAccess access, BlockPos.MutableBlockPos at, int wx, int wz, int from, int to, boolean mossy, Oasis oasis) {
        int top = from;
        for (int y = from; y <= to; y++) {
            access.setBlockState(at.set(wx, y, wz), stone(mossy, oasis, wx, y, wz), false);
            top = y;
        }
        return top;
    }

    private static BlockState stone(boolean mossy, Oasis oasis, int wx, int y, int wz) {
        int pick = (int) Math.floorMod(Mth.getSeed(wx, y, wz), 100L);
        if (mossy) {
            return pick < 40 ? MOSSY_COBBLESTONE : pick < 58 ? COBBLESTONE : pick < 84 ? STONE : ANDESITE;
        }
        return pick < 40 ? STONE : pick < 62 ? ANDESITE : pick < 82 ? COBBLESTONE : liner(oasis);
    }

    private static void stack(ChunkAccess access, Oasis oasis, Oasis.Rock rock, NormalNoise noise, BlockPos.MutableBlockPos at, ChunkPos chunk, int[] tops,
                              int[] waters) {
        double reach = rock.reach();
        int fromX = Math.max(chunk.getMinBlockX(), Mth.floor(rock.x() - reach));
        int toX = Math.min(chunk.getMaxBlockX(), Mth.ceil(rock.x() + reach));
        int fromZ = Math.max(chunk.getMinBlockZ(), Mth.floor(rock.z() - reach));
        int toZ = Math.min(chunk.getMaxBlockZ(), Mth.ceil(rock.z() + reach));
        double cos = Math.cos(rock.turn());
        double sin = Math.sin(rock.turn());
        for (int wz = fromZ; wz <= toZ; wz++) {
            for (int wx = fromX; wx <= toX; wx++) {
                int index = (wz & 15) << 4 | wx & 15;
                int top = tops[index];
                if (top == NOT_OURS) {
                    continue;
                }
                double dx = wx + 0.5 - rock.x();
                double dz = wz + 0.5 - rock.z();
                double along = (dx * cos + dz * sin) / (1.2 * rock.radius());
                double across = (dz * cos - dx * sin) / (0.85 * rock.radius());
                double inside = 1 - along * along - across * across + 0.5 * DesertField.noise(noise, wx, wz, 4, 71);
                if (inside <= 0) {
                    continue;
                }
                int rise = (int) Math.round(rock.height() * Math.sqrt(Math.min(1, inside)) + 0.4 * DesertField.noise(noise, wx, wz, 3, 73));
                int to = waters[index] == NOT_OURS ? top + Math.max(1, rise) : waters[index] + Math.max(0, rise - 1);
                for (int y = top; y <= to; y++) {
                    access.setBlockState(at.set(wx, y, wz), stone(rock.mossy(), oasis, wx, y, wz), false);
                }
                BlockState above = access.getBlockState(at.set(wx, to + 1, wz));
                if (!above.isAir() && above.canBeReplaced() && above.getFluidState().isEmpty()) {
                    access.setBlockState(at, AIR, false);
                    above = AIR;
                }
                if (rock.mossy() && above.isAir() && Math.floorMod(Mth.getSeed(wx, to + 1, wz), 100L) < 30) {
                    access.setBlockState(at, CARPET, false);
                }
                tops[index] = to;
                waters[index] = NOT_OURS;
            }
        }
    }

    private static void waterDripleaf(ChunkAccess access, RandomSource random, BlockPos.MutableBlockPos at, int wx, int wz, int bottom, int level) {
        Direction facing = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        if (!access.getBlockState(at.set(wx, level + 1, wz)).isAir() || !access.getBlockState(at.set(wx, level + 2, wz)).isAir()) {
            return;
        }
        if (bottom == level && random.nextInt(3) == 0) {
            BlockState small = Blocks.SMALL_DRIPLEAF.defaultBlockState().setValue(SmallDripleafBlock.FACING, facing);
            access.setBlockState(at.set(wx, level, wz), small.setValue(SmallDripleafBlock.HALF, DoubleBlockHalf.LOWER)
                    .setValue(BlockStateProperties.WATERLOGGED, true), false);
            access.setBlockState(at.set(wx, level + 1, wz), small.setValue(SmallDripleafBlock.HALF, DoubleBlockHalf.UPPER)
                    .setValue(BlockStateProperties.WATERLOGGED, false), false);
            return;
        }
        int leaf = level + 1 + random.nextInt(2);
        for (int y = bottom; y < leaf; y++) {
            access.setBlockState(at.set(wx, y, wz), Blocks.BIG_DRIPLEAF_STEM.defaultBlockState().setValue(BigDripleafStemBlock.FACING, facing)
                    .setValue(BlockStateProperties.WATERLOGGED, y <= level), false);
        }
        access.setBlockState(at.set(wx, leaf, wz), Blocks.BIG_DRIPLEAF.defaultBlockState().setValue(BigDripleafBlock.FACING, facing), false);
    }

    private static void dripleaf(ChunkAccess access, RandomSource random, BlockPos.MutableBlockPos at, int wx, int wz, int top) {
        int height = 1 + random.nextInt(3);
        for (int k = 1; k <= height; k++) {
            if (!access.getBlockState(at.set(wx, top + k, wz)).isAir()) {
                return;
            }
        }
        Direction facing = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        for (int k = 1; k < height; k++) {
            access.setBlockState(at.set(wx, top + k, wz), Blocks.BIG_DRIPLEAF_STEM.defaultBlockState().setValue(BigDripleafStemBlock.FACING, facing), false);
        }
        access.setBlockState(at.set(wx, top + height, wz), Blocks.BIG_DRIPLEAF.defaultBlockState().setValue(BigDripleafBlock.FACING, facing), false);
    }

    private static BlockState sand(Oasis oasis) {
        return oasis.red ? RED_SAND : SAND;
    }

    static boolean natural(BlockState state) {
        return state.is(BlockTags.SAND) || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT)
                || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE) || state.is(BlockTags.TERRACOTTA) || state.is(Blocks.GRAVEL) || state.is(GroundBlocks.LOOSE)
                || state.is(Blocks.CLAY) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PODZOL) || state.is(Blocks.ROOTED_DIRT);
    }
}

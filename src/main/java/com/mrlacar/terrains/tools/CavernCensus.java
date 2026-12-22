package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;

import java.util.Map;

final class CavernCensus {
    enum Count {
        FLOOR,
        MUD,
        MOSS,
        DIRT,
        CLAY,
        SAND,
        WATER,
        ROOTED_DIRT,
        COARSE_DIRT,
        BARE,
        CHERRY,
        MANGROVE,
        AZALEA,
        RED_MUSHROOM,
        BROWN_MUSHROOM,
        NESTS,
        BEES,
        MANGROVE_NESTS,
        CHERRY_NESTS,
        VINES,
        CAVE_VINES,
        BERRIES,
        HANGING_ROOTS,
        SMALL_MUSHROOMS,
        SAND_SPOTS,
        LIT_SAND_SPOTS,
        FROG_SPOTS,
        LIT_FROG_SPOTS,
        GRASS,
        PODZOL,
        UNDERGROWTH,
        JUNGLE,
        MEGA_JUNGLE,
        BUSHES,
        BAMBOO,
        MELONS,
        COCOA,
        SPORE_BLOSSOMS,
        VINE_TIPS,
        LONG_VINES,
        SHORT_VINES,
        OVERLONG_VINES,
        STEMS,
        SHROOMLIGHTS,
        LIT_FLOOR,
        PARROTS,
        PANDAS,
        FROGS,
        FISH
    }

    static final int BERRY_LIGHT = 14;
    static final int SHROOM_LIGHT = 15;
    static final int SPAWN_LIGHT = 9;
    static final int LONG_VINE_MIN = 8;
    static final int LONG_VINE_MAX = 25;

    private CavernCensus() {
    }

    static long[] count(CaveCaverns caverns, CaveCaverns.Plan plan, Map<Long, ? extends ChunkAccess> chunks, Map<Long, int[]> grounds,
                        int fromX, int toX, int fromZ, int toZ, int seaLevel) {
        long[] counts = new long[Count.values().length];
        LongOpenHashSet berries = new LongOpenHashSet();
        LongArrayList lights = new LongArrayList();
        LongArrayList sandSpots = new LongArrayList();
        LongArrayList frogSpots = new LongArrayList();
        LongArrayList drySpots = new LongArrayList();
        int[] spans = new int[4];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int chunkX = fromX; chunkX <= toX; chunkX++) {
            for (int chunkZ = fromZ; chunkZ <= toZ; chunkZ++) {
                ChunkAccess chunk = chunks.get(ChunkPos.asLong(chunkX, chunkZ));
                int[] ground = grounds.get(ChunkPos.asLong(chunkX, chunkZ));
                if (chunk instanceof ProtoChunk proto) {
                    for (CompoundTag entity : proto.getEntities()) {
                        switch (entity.getString("id")) {
                            case "minecraft:parrot" -> counts[Count.PARROTS.ordinal()]++;
                            case "minecraft:panda" -> counts[Count.PANDAS.ordinal()]++;
                            case "minecraft:frog" -> counts[Count.FROGS.ordinal()]++;
                            case "minecraft:tropical_fish" -> counts[Count.FISH.ordinal()]++;
                            default -> {
                            }
                        }
                    }
                }
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int wx = chunkX * 16 + x;
                        int wz = chunkZ * 16 + z;
                        int n = caverns.spans(plan, wx, wz, ground[z << 4 | x], spans);
                        if (n == 0) {
                            continue;
                        }
                        int top = spans[0];
                        int bottom = spans[2 * n - 1];
                        int floorY = floorAt(chunk, at, wx, wz, bottom, top);
                        BlockState floor = chunk.getBlockState(at.set(wx, floorY, wz));
                        BlockState above = chunk.getBlockState(at.set(wx, floorY + 1, wz));
                        counts[Count.FLOOR.ordinal()]++;
                        Count cover = cover(floor, above);
                        counts[cover.ordinal()]++;
                        if (cover != Count.WATER) {
                            drySpots.add(BlockPos.asLong(wx, floorY + 1, wz));
                            if (!above.isAir() && above.getFluidState().isEmpty()) {
                                counts[Count.UNDERGROWTH.ordinal()]++;
                            }
                        }
                        if (above.getFluidState().isEmpty() && !above.isSolidRender(chunk, at)) {
                            if (cover == Count.SAND && floorY + 1 < seaLevel + 4) {
                                sandSpots.add(BlockPos.asLong(wx, floorY + 1, wz));
                            } else if (floor.is(BlockTags.FROGS_SPAWNABLE_ON)) {
                                frogSpots.add(BlockPos.asLong(wx, floorY + 1, wz));
                            }
                        }
                        for (int y = Math.min(bottom, floorY) - 1; y <= top + 1; y++) {
                            BlockState state = chunk.getBlockState(at.set(wx, y, wz));
                            if (state.isAir()) {
                                continue;
                            }
                            Block block = state.getBlock();
                            if (state.is(BlockTags.LOGS) && state.hasProperty(RotatedPillarBlock.AXIS)
                                    && state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y) {
                                BlockState below = chunk.getBlockState(at.set(wx, y - 1, wz));
                                if (!below.isAir() && !below.is(BlockTags.LOGS) && !below.is(BlockTags.LEAVES) && !below.is(Blocks.VINE)) {
                                    Count tree = tree(chunks, block, wx, y, wz);
                                    if (tree != null) {
                                        counts[tree.ordinal()]++;
                                    }
                                }
                            } else if (block == Blocks.MUSHROOM_STEM) {
                                if (!chunk.getBlockState(at.set(wx, y - 1, wz)).is(Blocks.MUSHROOM_STEM)) {
                                    counts[Count.STEMS.ordinal()]++;
                                    int k = y;
                                    while (chunk.getBlockState(at.set(wx, k, wz)).is(Blocks.MUSHROOM_STEM)) {
                                        k++;
                                    }
                                    BlockState cap = chunk.getBlockState(at.set(wx, k, wz));
                                    if (cap.is(Blocks.RED_MUSHROOM_BLOCK)) {
                                        counts[Count.RED_MUSHROOM.ordinal()]++;
                                    } else if (cap.is(Blocks.BROWN_MUSHROOM_BLOCK)) {
                                        counts[Count.BROWN_MUSHROOM.ordinal()]++;
                                    }
                                }
                            } else if (block == Blocks.SHROOMLIGHT) {
                                counts[Count.SHROOMLIGHTS.ordinal()]++;
                                lights.add(BlockPos.asLong(wx, y, wz));
                            } else if (block == Blocks.BEE_NEST) {
                                counts[Count.NESTS.ordinal()]++;
                                Block log = nestLog(chunks, wx, y, wz);
                                if (log == Blocks.MANGROVE_LOG) {
                                    counts[Count.MANGROVE_NESTS.ordinal()]++;
                                } else if (log == Blocks.CHERRY_LOG) {
                                    counts[Count.CHERRY_NESTS.ordinal()]++;
                                }
                                if (chunk.getBlockEntity(at.set(wx, y, wz)) instanceof BeehiveBlockEntity hive) {
                                    counts[Count.BEES.ordinal()] += hive.getOccupantCount();
                                }
                            } else if (block == Blocks.VINE) {
                                counts[Count.VINES.ordinal()]++;
                            } else if (block == Blocks.CAVE_VINES || block == Blocks.CAVE_VINES_PLANT) {
                                counts[Count.CAVE_VINES.ordinal()]++;
                                if (CaveVines.hasGlowBerries(state)) {
                                    counts[Count.BERRIES.ordinal()]++;
                                    berries.add(BlockPos.asLong(wx, y, wz));
                                }
                                if (block == Blocks.CAVE_VINES) {
                                    counts[Count.VINE_TIPS.ordinal()]++;
                                    int length = 1;
                                    while (chunk.getBlockState(at.set(wx, y + length, wz)).is(Blocks.CAVE_VINES_PLANT)) {
                                        length++;
                                    }
                                    if (length >= LONG_VINE_MIN && length <= LONG_VINE_MAX) {
                                        counts[Count.LONG_VINES.ordinal()]++;
                                    } else if (length < LONG_VINE_MIN) {
                                        counts[Count.SHORT_VINES.ordinal()]++;
                                    } else {
                                        counts[Count.OVERLONG_VINES.ordinal()]++;
                                    }
                                }
                            } else if (block == Blocks.HANGING_ROOTS) {
                                counts[Count.HANGING_ROOTS.ordinal()]++;
                            } else if (block == Blocks.BROWN_MUSHROOM || block == Blocks.RED_MUSHROOM) {
                                counts[Count.SMALL_MUSHROOMS.ordinal()]++;
                            } else if (block == Blocks.BAMBOO) {
                                if (!chunk.getBlockState(at.set(wx, y - 1, wz)).is(Blocks.BAMBOO)) {
                                    counts[Count.BAMBOO.ordinal()]++;
                                }
                            } else if (block == Blocks.MELON) {
                                counts[Count.MELONS.ordinal()]++;
                            } else if (block == Blocks.COCOA) {
                                counts[Count.COCOA.ordinal()]++;
                            } else if (block == Blocks.SPORE_BLOSSOM) {
                                counts[Count.SPORE_BLOSSOMS.ordinal()]++;
                            }
                        }
                    }
                }
            }
        }
        LongOpenHashSet lit = new LongOpenHashSet();
        berries.forEach(packed -> light(lit, packed, BERRY_LIGHT - SPAWN_LIGHT));
        lights.forEach(packed -> light(lit, packed, SHROOM_LIGHT - SPAWN_LIGHT));
        counts[Count.SAND_SPOTS.ordinal()] = sandSpots.size();
        counts[Count.FROG_SPOTS.ordinal()] = frogSpots.size();
        sandSpots.forEach(packed -> {
            if (lit.contains(packed)) {
                counts[Count.LIT_SAND_SPOTS.ordinal()]++;
            }
        });
        frogSpots.forEach(packed -> {
            if (lit.contains(packed)) {
                counts[Count.LIT_FROG_SPOTS.ordinal()]++;
            }
        });
        drySpots.forEach(packed -> {
            if (lit.contains(packed)) {
                counts[Count.LIT_FLOOR.ordinal()]++;
            }
        });
        return counts;
    }

    private static void light(LongOpenHashSet lit, long packed, int reach) {
        int bx = BlockPos.getX(packed);
        int by = BlockPos.getY(packed);
        int bz = BlockPos.getZ(packed);
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dy = -reach + Math.abs(dx); dy <= reach - Math.abs(dx); dy++) {
                int rest = reach - Math.abs(dx) - Math.abs(dy);
                for (int dz = -rest; dz <= rest; dz++) {
                    lit.add(BlockPos.asLong(bx + dx, by + dy, bz + dz));
                }
            }
        }
    }

    private static int floorAt(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int z, int bottom, int top) {
        int y = bottom - 1;
        BlockState state = chunk.getBlockState(at.set(x, y, z));
        if (state.isAir()) {
            for (int k = 0; k < 4 && state.isAir(); k++) {
                y--;
                state = chunk.getBlockState(at.set(x, y, z));
            }
            return state.isAir() ? bottom - 1 : y;
        }
        if (!state.getFluidState().isEmpty()) {
            return y;
        }
        for (int k = 0; k < 4 && y + 1 < top; k++) {
            BlockState up = chunk.getBlockState(at.set(x, y + 1, z));
            if (up.isAir() || !up.getFluidState().isEmpty() || up.canBeReplaced() || !up.isSolidRender(chunk, at)) {
                break;
            }
            y++;
        }
        return y;
    }

    private static Count tree(Map<Long, ? extends ChunkAccess> chunks, Block block, int x, int y, int z) {
        if (block == Blocks.CHERRY_LOG) {
            return Count.CHERRY;
        }
        if (block == Blocks.MANGROVE_LOG) {
            return Count.MANGROVE;
        }
        if (block == Blocks.OAK_LOG) {
            return Count.AZALEA;
        }
        if (block != Blocks.JUNGLE_LOG) {
            return null;
        }
        if (stateAt(chunks, x - 1, y, z).is(Blocks.JUNGLE_LOG) || stateAt(chunks, x, y, z - 1).is(Blocks.JUNGLE_LOG)) {
            return null;
        }
        if (stateAt(chunks, x + 1, y, z).is(Blocks.JUNGLE_LOG) && stateAt(chunks, x, y, z + 1).is(Blocks.JUNGLE_LOG)) {
            return Count.MEGA_JUNGLE;
        }
        return stateAt(chunks, x, y + 1, z).is(Blocks.JUNGLE_LOG) ? Count.JUNGLE : Count.BUSHES;
    }

    private static BlockState stateAt(Map<Long, ? extends ChunkAccess> chunks, int x, int y, int z) {
        ChunkAccess chunk = chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
        return chunk == null ? Blocks.STONE.defaultBlockState() : chunk.getBlockState(new BlockPos(x, y, z));
    }

    private static Block nestLog(Map<Long, ? extends ChunkAccess> chunks, int x, int y, int z) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            at.set(x + side.getStepX(), y, z + side.getStepZ());
            ChunkAccess chunk = chunks.get(ChunkPos.asLong(at.getX() >> 4, at.getZ() >> 4));
            if (chunk == null) {
                continue;
            }
            BlockState state = chunk.getBlockState(at);
            if (state.is(Blocks.MANGROVE_LOG) || state.is(Blocks.CHERRY_LOG)) {
                return state.getBlock();
            }
        }
        return Blocks.AIR;
    }

    private static Count cover(BlockState floor, BlockState above) {
        if (floor.getFluidState().is(FluidTags.WATER) || above.getFluidState().is(FluidTags.WATER)) {
            return Count.WATER;
        }
        if (floor.is(Blocks.MUD) || floor.is(Blocks.MUDDY_MANGROVE_ROOTS) || floor.is(Blocks.MANGROVE_ROOTS)) {
            return Count.MUD;
        }
        if (floor.is(Blocks.MOSS_BLOCK)) {
            return Count.MOSS;
        }
        if (floor.is(Blocks.GRASS_BLOCK)) {
            return Count.GRASS;
        }
        if (floor.is(Blocks.PODZOL)) {
            return Count.PODZOL;
        }
        if (floor.is(Blocks.DIRT)) {
            return Count.DIRT;
        }
        if (floor.is(Blocks.CLAY)) {
            return Count.CLAY;
        }
        if (floor.is(BlockTags.SAND)) {
            return Count.SAND;
        }
        if (floor.is(Blocks.ROOTED_DIRT)) {
            return Count.ROOTED_DIRT;
        }
        if (floor.is(Blocks.COARSE_DIRT)) {
            return Count.COARSE_DIRT;
        }
        return Count.BARE;
    }
}

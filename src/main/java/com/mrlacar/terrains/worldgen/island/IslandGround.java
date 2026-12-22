package com.mrlacar.terrains.worldgen.island;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

public final class IslandGround {
    static final int LOWEST = 36;
    static final int SAND_DEPTH = 4;
    static final int ROCK_DEPTH = 3;
    static final int REEF_TOP = 59;
    static final double REEF_IN_SAND = 0.28;
    static final double REEF_ON_SLOPE = -0.2;
    static final int GRAVEL_DEPTH = 2;
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();

    private IslandGround() {
    }

    public static void paint(ChunkAccess chunk, RandomState randomState) {
        IslandField field = IslandField.find(randomState);
        if (field == null || field.noise() == null) {
            return;
        }
        ChunkPos at = chunk.getPos();
        IslandGroup group = field.touching(at);
        if (group == null) {
            return;
        }
        IslandField.Shape shape = new IslandField.Shape();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = at.getMinBlockX() + x;
                int blockZ = at.getMinBlockZ() + z;
                if (!group.touches(blockX, blockZ, blockX, blockZ)) {
                    continue;
                }
                field.shape(group, blockX, blockZ, shape);
                if (!shape.sand && !shape.gravel && !shape.reef) {
                    continue;
                }
                int top = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                if (top < LOWEST) {
                    continue;
                }
                if (!shape.gravel) {
                    boolean rock = top <= REEF_TOP && field.noise(blockX * 2.4, 905, blockZ * 2.4) > (shape.sand ? REEF_IN_SAND : REEF_ON_SLOPE);
                    cover(chunk, x, top, z, GroundBlocks.CORAL_SAND, rock ? 0 : SAND_DEPTH, GroundBlocks.REEF_ROCK, ROCK_DEPTH, blockX, blockZ);
                } else {
                    cover(chunk, x, top, z, GRAVEL, GRAVEL_DEPTH, null, 0, blockX, blockZ);
                }
            }
        }
    }

    private static void cover(ChunkAccess chunk, int x, int top, int z, BlockState surface, int depth, BlockState under, int underDepth, int blockX, int blockZ) {
        long hash = (blockX * 0x9E3779B97F4A7C15L) ^ (blockZ * 0xC2B2AE3D27D4EB4FL);
        hash ^= hash >>> 31;
        boolean rough = surface == GRAVEL && top >= IslandField.SHORE;
        for (int i = 0; i < depth + underDepth; i++) {
            int y = top - i;
            if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) {
                return;
            }
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
            BlockState state = section.getBlockState(x, y & 15, z);
            if (!replaceable(state)) {
                return;
            }
            BlockState placed = i < depth ? surface : under;
            if (rough && i == 0) {
                int pick = (int) ((hash >>> 8) & 7);
                placed = pick == 0 ? COBBLESTONE : pick == 1 ? STONE : pick == 2 ? ANDESITE : GRAVEL;
            }
            section.setBlockState(x, y & 15, z, placed, false);
        }
    }

    private static boolean replaceable(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY) || state.is(Blocks.STONE)
                || state.is(GroundBlocks.LOOSE) || state.is(GroundBlocks.ROCK) || state.is(Blocks.SANDSTONE) || state.is(BlockTags.BASE_STONE_OVERWORLD);
    }
}

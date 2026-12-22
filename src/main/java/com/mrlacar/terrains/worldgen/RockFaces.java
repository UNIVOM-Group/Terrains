package com.mrlacar.terrains.worldgen;

import com.mrlacar.terrains.worldgen.wild.RockSteps;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

public final class RockFaces {
    static final int RISE = 4;
    static final int SOIL_DEPTH = 5;
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();

    private RockFaces() {
    }

    public static void expose(ChunkAccess chunk) {
        boolean[] rocky = new boolean[16];
        boolean any = false;
        for (int q = 0; q < 16; q++) {
            int x = QuartPos.toBlock(q & 3) + 2;
            int z = QuartPos.toBlock(q >> 2) + 2;
            int top = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
            rocky[q] = rocky(chunk.getNoiseBiome(QuartPos.fromBlock(chunk.getPos().getMinBlockX() + x), QuartPos.fromBlock(top),
                    QuartPos.fromBlock(chunk.getPos().getMinBlockZ() + z)));
            any |= rocky[q];
        }
        if (!any) {
            return;
        }
        int[] tops = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                tops[z * 16 + x] = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
            }
        }
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                if (rocky[(z >> 2) * 4 + (x >> 2)]) {
                    int rise = Math.max(Math.abs(tops[z * 16 + Math.min(x + 1, 15)] - tops[z * 16 + Math.max(x - 1, 0)]),
                            Math.abs(tops[Math.min(z + 1, 15) * 16 + x] - tops[Math.max(z - 1, 0) * 16 + x]));
                    if (rise >= RISE) {
                        strip(chunk, x, z, tops[z * 16 + x]);
                    }
                }
            }
        }
    }

    private static boolean rocky(Holder<Biome> biome) {
        return biome.is(TerrainsBiomes.FJORD) || biome.is(TerrainsBiomes.HOT_SPRING_MESA) || biome.is(TerrainsBiomes.KARST) || biome.is(TerrainsBiomes.ROCKY_ISLES)
                || biome.is(TerrainsBiomes.CRAGS) || biome.is(TerrainsBiomes.SEA_CLIFFS) || RockSteps.rocky(biome);
    }

    private static void strip(ChunkAccess chunk, int x, int z, int top) {
        for (int y = top; y > top - SOIL_DEPTH && y >= chunk.getMinBuildHeight(); y--) {
            if (y >= chunk.getMaxBuildHeight()) {
                continue;
            }
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
            if (!soil(section.getBlockState(x, y & 15, z))) {
                return;
            }
            section.setBlockState(x, y & 15, z, STONE);
        }
    }

    private static boolean soil(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY) || state.is(GroundBlocks.LOOSE);
    }
}

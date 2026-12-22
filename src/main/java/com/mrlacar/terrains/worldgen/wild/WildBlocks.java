package com.mrlacar.terrains.worldgen.wild;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.Structure;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class WildBlocks {
    private static final int SEARCH_DOWN = 12;
    private static final int TALLEST_PLANT = 4;
    private static final Map<Block, Block> BARK = new ConcurrentHashMap<>();

    private WildBlocks() {
    }

    static boolean free(BlockState state) {
        if (state.isAir()) {
            return true;
        }
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || !state.getFluidState().isEmpty()) {
            return false;
        }
        return state.canBeReplaced() || state.is(BlockTags.SMALL_FLOWERS) || state.is(BlockTags.TALL_FLOWERS);
    }

    static boolean soil(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(Blocks.GRASS_BLOCK) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL)
                || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.CLAY) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.TERRACOTTA) || state.is(Blocks.CALCITE) || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE)
                || state.is(GroundBlocks.LOOSE) || state.is(GroundBlocks.ROCK);
    }

    static boolean rock(BlockState state) {
        return soil(state) || state.is(Blocks.PACKED_ICE) || state.is(Blocks.BLUE_ICE) || state.is(Blocks.BASALT) || state.is(Blocks.SMOOTH_BASALT)
                || state.is(Blocks.BLACKSTONE) || state == GroundBlocks.GLACIAL_ICE;
    }

    static BlockState bark(BlockState log) {
        Block bark = BARK.computeIfAbsent(log.getBlock(), block -> {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
            ResourceLocation wood = id.withPath(path -> path.endsWith("_log") ? path.substring(0, path.length() - 3) + "wood" : path);
            return BuiltInRegistries.BLOCK.containsKey(wood) ? BuiltInRegistries.BLOCK.get(wood) : block;
        });
        return bark == log.getBlock() ? log : bark.defaultBlockState();
    }

    static void put(WorldGenLevel level, BlockPos at, BlockState log, Direction.Axis axis) {
        clearPlant(level, at);
        level.setBlock(at, log.hasProperty(RotatedPillarBlock.AXIS) ? log.setValue(RotatedPillarBlock.AXIS, axis) : log, 2);
    }

    @Nullable
    static BlockPos groundAbove(WorldGenLevel level, BlockPos origin) {
        BlockPos.MutableBlockPos at = origin.mutable();
        for (int i = 0; i < SEARCH_DOWN; i++) {
            BlockState below = level.getBlockState(at.below());
            if (!free(below)) {
                return soil(below) ? at.immutable() : null;
            }
            at.move(0, -1, 0);
        }
        return null;
    }

    static boolean surfaceStructure(WorldGenLevel level, int x, int z, int reach) {
        for (int cz = z - reach >> 4; cz <= z + reach >> 4; cz++) {
            for (int cx = x - reach >> 4; cx <= x + reach >> 4; cx++) {
                for (Map.Entry<Structure, LongSet> entry : level.getChunk(cx, cz).getAllReferences().entrySet()) {
                    if (!entry.getValue().isEmpty() && entry.getKey().step() == GenerationStep.Decoration.SURFACE_STRUCTURES) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static void clearLoose(WorldGenLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos at = pos.mutable();
        for (int up = 0; up < TALLEST_PLANT; up++) {
            BlockState state = level.getBlockState(at);
            if (state.isAir() || state.canSurvive(level, at)) {
                return;
            }
            clearPlant(level, at);
            at.move(0, 1, 0);
        }
    }

    static void clearPlant(WorldGenLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return;
        }
        if (state.getBlock() instanceof DoublePlantBlock && state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            BlockPos other = state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
            if (level.getBlockState(other).is(state.getBlock())) {
                level.setBlock(other, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
    }
}

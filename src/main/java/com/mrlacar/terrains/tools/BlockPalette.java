package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.block.TerrainsBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class BlockPalette {
    private static final Map<Block, Integer> COLORS = new LinkedHashMap<>();

    static {
        put(Blocks.WATER, 0x2B5FD9);
        put(Blocks.LAVA, 0xFF7A12);
        put(Blocks.MAGMA_BLOCK, 0xB8431A);
        put(Blocks.STONE, 0x7E7E7E);
        put(Blocks.ANDESITE, 0xA4A9AE);
        put(Blocks.DIORITE, 0xDCDAD2);
        put(Blocks.GRANITE, 0xA86F5C);
        put(Blocks.DEEPSLATE, 0x4E4E57);
        put(Blocks.TUFF, 0x6F7266);
        put(Blocks.BASALT, 0x50505A);
        put(Blocks.SMOOTH_BASALT, 0x3C3C44);
        put(Blocks.BLACKSTONE, 0x2C2529);
        put(Blocks.CALCITE, 0xEDEDE6);
        put(Blocks.GRASS_BLOCK, 0x5E9F3B);
        put(Blocks.DIRT, 0x8B6340);
        put(Blocks.COARSE_DIRT, 0x6C4F35);
        put(Blocks.PODZOL, 0x6B4A22);
        put(Blocks.MUD, 0x3F3A3F);
        put(Blocks.MOSS_BLOCK, 0x56772B);
        put(Blocks.GRAVEL, 0x9C928D);
        put(Blocks.SAND, 0xDDD09A);
        put(Blocks.SANDSTONE, 0xCDBF86);
        put(Blocks.RED_SAND, 0xBE6A2C);
        put(Blocks.CLAY, 0x9DA5B8);
        put(Blocks.SNOW_BLOCK, 0xF2F6FA);
        put(Blocks.POWDER_SNOW, 0xE6EEF6);
        put(Blocks.ICE, 0x9EC2F6);
        put(Blocks.PACKED_ICE, 0x86A9E6);
        put(Blocks.BEDROCK, 0x202020);
        put(TerrainsBlocks.TRAVERTINE.get(), 0xE4D8BE);
        put(TerrainsBlocks.ORANGE_MICROBIAL_MAT.get(), 0xC8682A);
        put(TerrainsBlocks.YELLOW_MICROBIAL_MAT.get(), 0xD2A634);
        put(TerrainsBlocks.GREEN_MICROBIAL_MAT.get(), 0x6E7F3A);
        put(TerrainsBlocks.BROWN_MICROBIAL_MAT.get(), 0x7C5030);
        put(TerrainsBlocks.VOLCANIC_ASH.get(), 0x55524F);
        put(TerrainsBlocks.PUMICE.get(), 0xB9B3A8);
        put(TerrainsBlocks.BLACK_SAND.get(), 0x2F2D31);
        put(TerrainsBlocks.LAVA_CRUST.get(), 0x3A2A26);
        put(TerrainsBlocks.GLACIAL_ICE.get(), 0x9DC6E8);
        put(TerrainsBlocks.GLACIAL_TILL.get(), 0x847B70);
        put(TerrainsBlocks.LIMESTONE.get(), 0xC9C3B2);
        put(TerrainsBlocks.MOSSY_LIMESTONE.get(), 0x8F9C6B);
        put(TerrainsBlocks.CORAL_SAND.get(), 0xF1E6D2);
        put(TerrainsBlocks.REEF_ROCK.get(), 0xD6C6AA);
        put(TerrainsBlocks.CHARRED_LOG.get(), 0x25211F);
        put(TerrainsBlocks.PALM_LOG.get(), 0x9A7B55);
        put(TerrainsBlocks.PALM_LEAVES.get(), 0x6FA13B);
    }

    private BlockPalette() {
    }

    private static void put(Block block, int color) {
        COLORS.put(block, color);
    }

    static int color(BlockState state) {
        Integer color = COLORS.get(state.getBlock());
        if (color != null) {
            return color;
        }
        if (state.isAir()) {
            return MapColors.VOID;
        }
        return state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
    }

    static String name(Block block) {
        String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
        StringBuilder name = new StringBuilder();
        for (String word : path.split("_")) {
            if (!word.isEmpty()) {
                name.append(name.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return name.toString();
    }

    static final class Seen {
        private final Map<Block, Long> counts = new IdentityHashMap<>();

        void add(BlockState state) {
            if (!state.isAir()) {
                this.counts.merge(state.getBlock(), 1L, Long::sum);
            }
        }

        void addAll(Seen other) {
            other.counts.forEach((block, count) -> this.counts.merge(block, count, Long::sum));
        }

        List<String> legend(long minCount, int max) {
            List<String> lines = new ArrayList<>();
            for (Block block : COLORS.keySet()) {
                if (this.counts.getOrDefault(block, 0L) >= minCount && lines.size() < max) {
                    lines.add(line(block));
                }
            }
            List<Map.Entry<Block, Long>> others = new ArrayList<>();
            for (Map.Entry<Block, Long> entry : this.counts.entrySet()) {
                if (!COLORS.containsKey(entry.getKey()) && entry.getValue() >= minCount) {
                    others.add(entry);
                }
            }
            others.sort(Map.Entry.<Block, Long>comparingByValue(Comparator.reverseOrder()));
            for (Map.Entry<Block, Long> entry : others) {
                if (lines.size() < max) {
                    lines.add(line(entry.getKey()));
                }
            }
            return lines;
        }

        private static String line(Block block) {
            return String.format(Locale.ROOT, "%06X|%s", color(block.defaultBlockState()) & 0xFFFFFF, name(block));
        }
    }
}

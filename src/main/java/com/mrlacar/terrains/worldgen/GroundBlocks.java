package com.mrlacar.terrains.worldgen;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.block.TerrainsBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class GroundBlocks {
    public static final TagKey<Block> LOOSE = TagKey.create(Registries.BLOCK, Terrains.id("loose_ground"));
    public static final TagKey<Block> ROCK = TagKey.create(Registries.BLOCK, Terrains.id("natural_rock"));

    public static final BlockState TRAVERTINE = TerrainsBlocks.TRAVERTINE.get().defaultBlockState();
    public static final BlockState ORANGE_MAT = TerrainsBlocks.ORANGE_MICROBIAL_MAT.get().defaultBlockState();
    public static final BlockState YELLOW_MAT = TerrainsBlocks.YELLOW_MICROBIAL_MAT.get().defaultBlockState();
    public static final BlockState GREEN_MAT = TerrainsBlocks.GREEN_MICROBIAL_MAT.get().defaultBlockState();
    public static final BlockState BROWN_MAT = TerrainsBlocks.BROWN_MICROBIAL_MAT.get().defaultBlockState();
    public static final BlockState ASH = TerrainsBlocks.VOLCANIC_ASH.get().defaultBlockState();
    public static final BlockState PUMICE = TerrainsBlocks.PUMICE.get().defaultBlockState();
    public static final BlockState BLACK_SAND = TerrainsBlocks.BLACK_SAND.get().defaultBlockState();
    public static final BlockState LAVA_CRUST = TerrainsBlocks.LAVA_CRUST.get().defaultBlockState();
    public static final BlockState GLACIAL_ICE = TerrainsBlocks.GLACIAL_ICE.get().defaultBlockState();
    public static final BlockState TILL = TerrainsBlocks.GLACIAL_TILL.get().defaultBlockState();
    public static final BlockState CORAL_SAND = TerrainsBlocks.CORAL_SAND.get().defaultBlockState();
    public static final BlockState REEF_ROCK = TerrainsBlocks.REEF_ROCK.get().defaultBlockState();
    public static final BlockState CHARRED_LOG = TerrainsBlocks.CHARRED_LOG.get().defaultBlockState();

    private GroundBlocks() {
    }
}

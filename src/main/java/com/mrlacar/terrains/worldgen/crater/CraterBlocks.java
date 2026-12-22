package com.mrlacar.terrains.worldgen.crater;

import com.mrlacar.terrains.block.TerrainsBlocks;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

final class CraterBlocks {
    static final BlockState TURF = TerrainsBlocks.ALIEN_TURF.get().defaultBlockState();
    static final BlockState SOIL = TerrainsBlocks.ALIEN_SOIL.get().defaultBlockState();
    static final BlockState FOLIAGE = TerrainsBlocks.ALIEN_FOLIAGE.get().defaultBlockState();
    static final BlockState POD = TerrainsBlocks.GLOW_POD.get().defaultBlockState();
    static final BlockState TENDRIL = TerrainsBlocks.ALIEN_TENDRIL.get().defaultBlockState();
    static final BlockState TENDRIL_X = TENDRIL.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
    static final BlockState TENDRIL_Z = TENDRIL.setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
    static final BlockState IMPACTITE = TerrainsBlocks.IMPACTITE.get().defaultBlockState();
    static final BlockState GLOWING = TerrainsBlocks.GLOWING_IMPACTITE.get().defaultBlockState();
    static final BlockState STAR_CORE = TerrainsBlocks.STAR_CORE.get().defaultBlockState();
    static final BlockState VIOLET = TerrainsBlocks.VIOLET_CRYSTAL.get().defaultBlockState();
    static final BlockState TEAL = TerrainsBlocks.TEAL_CRYSTAL.get().defaultBlockState();
    static final BlockState STEM = TerrainsBlocks.ALIEN_STEM.get().defaultBlockState();
    static final BlockState CAP = TerrainsBlocks.ALIEN_CAP.get().defaultBlockState();
    static final BlockState VENT = TerrainsBlocks.SMOKE_VENT.get().defaultBlockState();

    private CraterBlocks() {
    }

    static BlockState tendril(double sx, double sy, double sz) {
        double ax = Math.abs(sx);
        double ay = Math.abs(sy);
        double az = Math.abs(sz);
        return ay >= ax && ay >= az ? TENDRIL : ax >= az ? TENDRIL_X : TENDRIL_Z;
    }

    static boolean loose(BlockState state) {
        return state == FOLIAGE || state == POD || state.getBlock() == TENDRIL.getBlock();
    }
}

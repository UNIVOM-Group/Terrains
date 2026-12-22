package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.MonumentDepth;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(OceanMonumentPieces.MonumentBuilding.class)
public abstract class MonumentBuildingMixin {
    @ModifyConstant(method = "<init>(Lnet/minecraft/util/RandomSource;IILnet/minecraft/core/Direction;)V", constant = @Constant(intValue = MonumentDepth.VANILLA_Y))
    private static int terrains$baseY(int y) {
        return MonumentDepth.apply(y);
    }
}

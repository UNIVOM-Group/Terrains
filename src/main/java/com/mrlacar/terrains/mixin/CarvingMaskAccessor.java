package com.mrlacar.terrains.mixin;

import net.minecraft.world.level.chunk.CarvingMask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Reads the mask's extra filter (vanilla sets one next to old chunks), so a roofed cave can add its roof to it and
 * put it back afterwards.
 */
@Mixin(CarvingMask.class)
public interface CarvingMaskAccessor {
    @Accessor("additionalMask")
    CarvingMask.Mask terrains$additionalMask();
}

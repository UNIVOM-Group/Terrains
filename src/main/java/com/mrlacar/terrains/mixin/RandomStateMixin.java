package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.TerrainsRandomState;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Gives every world's random state a slot for the Terrains carving state ({@code TerrainOpenings.World}), so it
 * lives exactly as long as the world, and exposes the positional random the noises are made from. Adds a field;
 * changes no behaviour.
 */
@Mixin(RandomState.class)
public abstract class RandomStateMixin implements TerrainsRandomState {
    @Shadow
    @Final
    private PositionalRandomFactory random;

    @Unique
    private volatile Object terrains$openings;

    @Override
    public PositionalRandomFactory terrains$random() {
        return this.random;
    }

    @Override
    public Object terrains$openings() {
        return this.terrains$openings;
    }

    @Override
    public void terrains$setOpenings(Object openings) {
        this.terrains$openings = openings;
    }
}

package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.BiomeLookup;
import com.mrlacar.terrains.worldgen.ColumnBiomeSource;
import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

@Mixin(MultiNoiseBiomeSource.class)
public abstract class MultiNoiseBiomeSourceMixin implements ColumnBiomeSource {
    @Unique
    private volatile boolean terrains$asked;
    @Unique
    @Nullable
    private volatile BiomeLookup terrains$lookup;

    @Shadow
    public abstract boolean stable(ResourceKey<MultiNoiseBiomeSourceParameterList> key);

    @Shadow
    protected abstract Climate.ParameterList<Holder<Biome>> parameters();

    @Inject(method = "getNoiseBiome(Lnet/minecraft/world/level/biome/Climate$TargetPoint;)Lnet/minecraft/core/Holder;", at = @At("HEAD"), cancellable = true)
    private void terrains$findByColumn(Climate.TargetPoint target, CallbackInfoReturnable<Holder<Biome>> cir) {
        BiomeLookup lookup = terrains$lookup();
        if (lookup != null) {
            cir.setReturnValue(lookup.find(target));
        }
    }

    @Override
    public boolean terrains$usesLookup() {
        return terrains$lookup() != null;
    }

    @Unique
    @Nullable
    private BiomeLookup terrains$lookup() {
        if (!terrains$asked) {
            synchronized (this) {
                if (!terrains$asked) {
                    terrains$lookup = stable(TerrainsWorldgen.BIOME_PARAMETERS) ? new BiomeLookup(parameters()) : null;
                    terrains$asked = true;
                }
            }
        }
        return terrains$lookup;
    }
}

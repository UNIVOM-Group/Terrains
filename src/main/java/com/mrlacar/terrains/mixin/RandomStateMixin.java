package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.ColumnCachedSampler;
import com.mrlacar.terrains.worldgen.TerrainsRandomState;
import com.mrlacar.terrains.worldgen.island.IslandField;
import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RandomState.class)
public abstract class RandomStateMixin implements TerrainsRandomState {
    @Shadow
    @Final
    private PositionalRandomFactory random;

    @Shadow
    @Final
    private NoiseRouter router;

    @Shadow
    @Final
    @Mutable
    private Climate.Sampler sampler;

    @Unique
    private volatile Object terrains$openings;

    @Unique
    private boolean terrains$ours;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void terrains$cacheClimateColumns(CallbackInfo ci) {
        Climate.Sampler cached = ColumnCachedSampler.create(this.router, this.sampler.spawnTarget());
        if (cached != null) {
            this.sampler = cached;
            this.terrains$ours = true;
        }
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void terrains$rememberSeed(NoiseGeneratorSettings settings, HolderGetter<NormalNoise.NoiseParameters> noises, long seed, CallbackInfo ci) {
        IslandField islands = IslandField.find((RandomState) (Object) this);
        if (islands != null) {
            islands.seed(seed);
        }
    }

    @Override
    public PositionalRandomFactory terrains$random() {
        return this.random;
    }

    @Override
    public boolean terrains$ours() {
        return this.terrains$ours;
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

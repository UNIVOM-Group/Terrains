package com.mrlacar.terrains.mixin;

import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.worldgen.caves.CaveLocate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;

@Mixin(BiomeSource.class)
public abstract class BiomeSourceMixin {
    @Shadow
    public abstract Set<Holder<Biome>> possibleBiomes();

    @Inject(method = "findClosestBiome3d", at = @At("HEAD"), cancellable = true)
    private void terrains$locateCaverns(BlockPos pos, int radius, int horizontalStep, int verticalStep, Predicate<Holder<Biome>> predicate,
                                        Climate.Sampler sampler, LevelReader level, CallbackInfoReturnable<Pair<BlockPos, Holder<Biome>>> cir) {
        Optional<Pair<BlockPos, Holder<Biome>>> found = CaveLocate.caverns(possibleBiomes(), pos, radius, predicate, level);
        if (found != null) {
            cir.setReturnValue(found.orElse(null));
        }
    }

    @Redirect(method = "findClosestBiome3d", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;outFromOrigin(IIII)Ljava/util/stream/IntStream;"))
    private IntStream terrains$sampleCaveLayers(int origin, int lowest, int highest, int step, BlockPos pos, int radius, int horizontalStep,
                                                int verticalStep, Predicate<Holder<Biome>> predicate, Climate.Sampler sampler, LevelReader level) {
        return CaveLocate.levels(Mth.outFromOrigin(origin, lowest, highest, step), possibleBiomes(), predicate, lowest, highest);
    }
}

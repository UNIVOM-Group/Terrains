package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.NaturalShape;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;

import java.util.function.Function;

record Land(DensityFunction continents, DensityFunction erosion, DensityFunction ridges, boolean terrains) {
    static final double TERRAINS_RIVER_BELOW = -0.5;
    static final double TERRAINS_INLAND_FROM = -0.08;

    static Land terrains(RegistryAccess access, GeneratorProbe probe, long seed) {
        NoiseGeneratorSettings settings = probe.generator().generatorSettings().value();
        Function<String, DensityFunction> read = name -> Densities.wired(access, settings, Densities.decode(access, "\"" + name + "\""), seed);
        return new Land(read.apply(NaturalShape.TERRAIN_CONTINENTS), read.apply(NaturalShape.TERRAIN_EROSION), read.apply(NaturalShape.RIVER_RIDGES), true);
    }

    static Land vanilla(GeneratorProbe probe) {
        NoiseRouter router = probe.random().router();
        return new Land(router.continents(), router.erosion(), router.ridges(), false);
    }

    double continentalness(DensityFunction.FunctionContext point) {
        return this.continents.compute(point);
    }

    double erosion(DensityFunction.FunctionContext point) {
        return this.erosion.compute(point);
    }

    double ridges(DensityFunction.FunctionContext point) {
        double value = this.ridges.compute(point);
        return this.terrains ? value : TerrainMetrics.folded(value);
    }

    double inlandFrom() {
        return this.terrains ? TERRAINS_INLAND_FROM : TerrainMetrics.INLAND_FROM;
    }

    double riverBelow() {
        return this.terrains ? TERRAINS_RIVER_BELOW : TerrainMetrics.RIVER_BELOW;
    }
}

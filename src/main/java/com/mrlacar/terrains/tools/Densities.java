package com.mrlacar.terrains.tools;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;

/** Density functions from JSON, and variants of noise settings for measuring (never used for real worlds). */
final class Densities {
    /**
     * Final density without any caves: the terrain body with vanilla's top and bottom slides. The placeholder is
     * replaced by the terrain density ({@code <namespace>:overworld/sloped_cheese}).
     */
    private static final String CAVE_FREE_FINAL_DENSITY = """
            {"type": "minecraft:squeeze", "argument": {"type": "minecraft:mul", "argument1": 0.64, "argument2":
              {"type": "minecraft:interpolated", "argument": {"type": "minecraft:blend_density", "argument":
                {"type": "minecraft:add", "argument1": 0.1171875, "argument2": {"type": "minecraft:mul",
                  "argument1": {"type": "minecraft:y_clamped_gradient", "from_y": -64, "to_y": -40, "from_value": 0.0, "to_value": 1.0},
                  "argument2": {"type": "minecraft:add", "argument1": -0.1171875, "argument2": {"type": "minecraft:add", "argument1": -0.078125,
                    "argument2": {"type": "minecraft:mul",
                      "argument1": {"type": "minecraft:y_clamped_gradient", "from_y": 240, "to_y": 256, "from_value": 1.0, "to_value": 0.0},
                      "argument2": {"type": "minecraft:add", "argument1": 0.078125, "argument2": "SLOPED_CHEESE"}}}}}}}}}}
            """;

    private Densities() {
    }

    /** A density function written as JSON; references to other functions and noises resolve against {@code access}. */
    static DensityFunction decode(RegistryAccess access, String json) {
        return DensityFunction.HOLDER_HELPER_CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, access), JsonParser.parseString(json))
                .getOrThrow(false, error -> {
                });
    }

    static NoiseGeneratorSettings withRouter(NoiseGeneratorSettings settings, NoiseRouter router) {
        return new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultBlock(), settings.defaultFluid(), router,
                settings.surfaceRule(), settings.spawnTarget(), settings.seaLevel(), settings.disableMobGeneration(),
                settings.aquifersEnabled(), settings.oreVeinsEnabled(), settings.useLegacyRandomSource());
    }

    static NoiseRouter withErosion(NoiseRouter r, DensityFunction erosion) {
        return new NoiseRouter(r.barrierNoise(), r.fluidLevelFloodednessNoise(), r.fluidLevelSpreadNoise(), r.lavaNoise(),
                r.temperature(), r.vegetation(), r.continents(), erosion, r.depth(), r.ridges(),
                r.initialDensityWithoutJaggedness(), r.finalDensity(), r.veinToggle(), r.veinRidged(), r.veinGap());
    }

    static NoiseRouter withFinalDensity(NoiseRouter r, DensityFunction finalDensity) {
        return new NoiseRouter(r.barrierNoise(), r.fluidLevelFloodednessNoise(), r.fluidLevelSpreadNoise(), r.lavaNoise(),
                r.temperature(), r.vegetation(), r.continents(), r.erosion(), r.depth(), r.ridges(),
                r.initialDensityWithoutJaggedness(), finalDensity, r.veinToggle(), r.veinRidged(), r.veinGap());
    }

    /**
     * A density function wired to the noises of a seed, by putting it in the erosion slot of a copy of
     * {@code settings}. Only for sampling; the copy is never used to generate a world.
     */
    static DensityFunction wired(RegistryAccess access, NoiseGeneratorSettings settings, DensityFunction function, long seed) {
        NoiseGeneratorSettings probe = withRouter(settings, withErosion(settings.noiseRouter(), function));
        return RandomState.create(probe, access.lookupOrThrow(Registries.NOISE), seed).router().erosion();
    }

    /**
     * The same generator with every cave filled in: its terrain body only. {@code namespace} is the one of the
     * generator's overworld functions ({@code minecraft} or {@code terrains}).
     */
    static NoiseBasedChunkGenerator caveFree(RegistryAccess access, NoiseBasedChunkGenerator generator, String namespace) {
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        DensityFunction finalDensity = decode(access, CAVE_FREE_FINAL_DENSITY.replace("SLOPED_CHEESE", namespace + ":overworld/sloped_cheese"));
        NoiseGeneratorSettings caveFree = withRouter(settings, withFinalDensity(settings.noiseRouter(), finalDensity));
        BiomeSource biomes = generator.getBiomeSource();
        return new NoiseBasedChunkGenerator(biomes, Holder.direct(caveFree));
    }
}

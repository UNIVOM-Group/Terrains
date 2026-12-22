package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainLandforms;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

public final class GeneratorProbe {
    public static final int NONE = Integer.MIN_VALUE;

    private final String label;
    private final NoiseBasedChunkGenerator generator;
    private final RandomState random;
    private final LevelHeightAccessor heights;

    private GeneratorProbe(String label, NoiseBasedChunkGenerator generator, RandomState random, LevelHeightAccessor heights) {
        this.label = label;
        this.generator = generator;
        this.random = random;
        this.heights = heights;
    }

    public static GeneratorProbe forLevel(ServerLevel level) {
        NoiseBasedChunkGenerator noise = requireNoise(level.getChunkSource().getGenerator(), level.dimension().location().toString());
        return new GeneratorProbe(describe(noise), noise, level.getChunkSource().randomState(), level);
    }

    public static GeneratorProbe create(String label, ChunkGenerator generator, RegistryAccess access, long seed, LevelHeightAccessor heights) {
        NoiseBasedChunkGenerator noise = requireNoise(generator, label);
        RandomState random = RandomState.create(noise.generatorSettings().value(), access.lookupOrThrow(Registries.NOISE), seed);
        return new GeneratorProbe(label, noise, random, heights);
    }

    public static GeneratorProbe withRandom(String label, ChunkGenerator generator, RandomState random, LevelHeightAccessor heights) {
        return new GeneratorProbe(label, requireNoise(generator, label), random, heights);
    }

    public static ChunkGenerator vanillaDefault(RegistryAccess access) {
        Holder<MultiNoiseBiomeSourceParameterList> parameters = access.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
        Holder<NoiseGeneratorSettings> settings = access.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        return new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(parameters), settings);
    }

    public static LevelHeightAccessor overworldHeights(RegistryAccess access) {
        DimensionType type = access.registryOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD);
        return LevelHeightAccessor.create(type.minY(), type.height());
    }

    public static String describe(NoiseBasedChunkGenerator generator) {
        String settings = generator.generatorSettings().unwrapKey().map(key -> key.location().toString()).orElse("inline settings");
        return "noise settings " + settings;
    }

    private static NoiseBasedChunkGenerator requireNoise(ChunkGenerator generator, String what) {
        if (generator instanceof NoiseBasedChunkGenerator noise) {
            return noise;
        }
        throw new IllegalArgumentException(what + " does not use a noise-based generator (" + generator.getClass().getSimpleName() + ")");
    }

    public String label() {
        return label;
    }

    public int seaLevel() {
        return generator.getSeaLevel();
    }

    public int minY() {
        return heights.getMinBuildHeight();
    }

    public int maxY() {
        return heights.getMaxBuildHeight();
    }

    public NoiseBasedChunkGenerator generator() {
        return generator;
    }

    public RandomState random() {
        return random;
    }

    ChunkSampler chunks(RegistryAccess access) {
        return new ChunkSampler(generator, random, heights, access.registryOrThrow(Registries.BIOME));
    }

    public double continentalness(int x, int z) {
        return random.router().continents().compute(new DensityFunction.SinglePointContext(x, 0, z));
    }

    public double temperature(int x, int z) {
        return random.router().temperature().compute(new DensityFunction.SinglePointContext(x, 0, z));
    }

    public double vegetation(int x, int z) {
        return random.router().vegetation().compute(new DensityFunction.SinglePointContext(x, 0, z));
    }

    public double erosion(int x, int z) {
        return random.router().erosion().compute(new DensityFunction.SinglePointContext(x, 0, z));
    }

    public double weirdness(int x, int z) {
        return TerrainLandforms.unmarked(random.router().ridges().compute(new DensityFunction.SinglePointContext(x, CaveTable.SURFACE_SAMPLE_Y, z)));
    }

    public NoiseColumn column(int x, int z) {
        return generator.getBaseColumn(x, z, heights, random);
    }

    public Surface surface(int x, int z) {
        return Surface.of(column(x, z), minY(), maxY());
    }

    public Holder<Biome> biome(int x, int y, int z) {
        return generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), random.sampler());
    }

    public String climateAt(int x, int y, int z) {
        net.minecraft.world.level.biome.Climate.TargetPoint t = random.sampler().sample(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
        return String.format(java.util.Locale.ROOT, "T %.3f H %.3f C %.3f E %.3f D %.3f W %.3f",
                net.minecraft.world.level.biome.Climate.unquantizeCoord(t.temperature()), net.minecraft.world.level.biome.Climate.unquantizeCoord(t.humidity()),
                net.minecraft.world.level.biome.Climate.unquantizeCoord(t.continentalness()), net.minecraft.world.level.biome.Climate.unquantizeCoord(t.erosion()),
                net.minecraft.world.level.biome.Climate.unquantizeCoord(t.depth()), net.minecraft.world.level.biome.Climate.unquantizeCoord(t.weirdness()));
    }

    public static String biomeName(Holder<Biome> biome) {
        return biome.unwrapKey().map(ResourceKey::location).map(Object::toString).orElse("inline biome");
    }

    public record Surface(int ground, int fluidTop, boolean lava) {
        static Surface of(NoiseColumn column, int minY, int maxY) {
            int fluidTop = NONE;
            boolean lava = false;
            for (int y = maxY - 1; y >= minY; y--) {
                BlockState state = column.getBlock(y);
                if (state.isAir()) {
                    continue;
                }
                if (state.liquid()) {
                    if (fluidTop == NONE) {
                        fluidTop = y;
                        lava = state.is(Blocks.LAVA);
                    }
                    continue;
                }
                return new Surface(y, fluidTop, lava);
            }
            return new Surface(NONE, fluidTop, lava);
        }

        public boolean wet() {
            return fluidTop != NONE;
        }

        public int top() {
            return wet() ? fluidTop : ground;
        }
    }
}

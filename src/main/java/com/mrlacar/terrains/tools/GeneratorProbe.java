package com.mrlacar.terrains.tools;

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

/**
 * Read-only view of a noise-based chunk generator for one seed: raw terrain columns (before surface rules,
 * carvers and features) and noise biomes. Safe to call from several threads.
 */
public final class GeneratorProbe {
    /** Marker for "no such block in this column". */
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

    /** The generator a loaded level actually uses, with the level's own seed. */
    public static GeneratorProbe forLevel(ServerLevel level) {
        NoiseBasedChunkGenerator noise = requireNoise(level.getChunkSource().getGenerator(), level.dimension().location().toString());
        return new GeneratorProbe(describe(noise), noise, level.getChunkSource().randomState(), level);
    }

    /** Any generator with the given seed, as a new world would get it. */
    public static GeneratorProbe create(String label, ChunkGenerator generator, RegistryAccess access, long seed, LevelHeightAccessor heights) {
        NoiseBasedChunkGenerator noise = requireNoise(generator, label);
        RandomState random = RandomState.create(noise.generatorSettings().value(), access.lookupOrThrow(Registries.NOISE), seed);
        return new GeneratorProbe(label, noise, random, heights);
    }

    /** Vanilla's Default overworld: {@code minecraft:overworld} noise settings and biome parameters. */
    public static ChunkGenerator vanillaDefault(RegistryAccess access) {
        Holder<MultiNoiseBiomeSourceParameterList> parameters = access.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
        Holder<NoiseGeneratorSettings> settings = access.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        return new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(parameters), settings);
    }

    /** Build limits of the overworld dimension type (y -64 to 319 in vanilla). */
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

    /** Whole-chunk sampling of the same generator and seed. */
    ChunkSampler chunks(RegistryAccess access) {
        return new ChunkSampler(generator, random, heights, access.registryOrThrow(Registries.BIOME));
    }

    /** Continentalness at a column: below -0.19 sea, -0.19 to -0.11 coast, above inland. */
    public double continentalness(int x, int z) {
        return random.router().continents().compute(new DensityFunction.SinglePointContext(x, 0, z));
    }

    /** Erosion at a column: low for mountains, high for flat land. */
    public double erosion(int x, int z) {
        return random.router().erosion().compute(new DensityFunction.SinglePointContext(x, 0, z));
    }

    /** Weirdness (ridges) at a column: rivers run where it is near 0. */
    public double weirdness(int x, int z) {
        return random.router().ridges().compute(new DensityFunction.SinglePointContext(x, 0, z));
    }

    /** Terrain blocks of one column straight from the noise: stone, water, lava, air, ore-vein blocks. */
    public NoiseColumn column(int x, int z) {
        return generator.getBaseColumn(x, z, heights, random);
    }

    public Surface surface(int x, int z) {
        return Surface.of(column(x, z), minY(), maxY());
    }

    /** Noise biome at a block position (the 4x4x4 biome cell containing it). */
    public Holder<Biome> biome(int x, int y, int z) {
        return generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), random.sampler());
    }

    public static String biomeName(Holder<Biome> biome) {
        return biome.unwrapKey().map(ResourceKey::location).map(Object::toString).orElse("inline biome");
    }

    /**
     * Top of one terrain column.
     *
     * @param ground   y of the highest solid block, or {@link #NONE}
     * @param fluidTop y of the highest fluid block above that ground, or {@link #NONE}
     * @param lava     whether that top fluid is lava
     */
    public record Surface(int ground, int fluidTop, boolean lava) {
        static Surface of(NoiseColumn column, int minY, int maxY) {
            int fluidTop = NONE;
            boolean lava = false;
            for (int y = maxY - 1; y >= minY; y--) {
                BlockState state = column.getBlock(y);
                if (state.isAir()) {
                    continue;
                }
                // liquid() is fixed when the block is created. getFluidState() is not usable here: it is only
                // filled in once Forge builds the block-state caches, which the data generator launch never does.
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

        /** Highest non-air block: the water (or lava) surface where there is fluid, otherwise the ground. */
        public int top() {
            return wet() ? fluidTop : ground;
        }
    }
}

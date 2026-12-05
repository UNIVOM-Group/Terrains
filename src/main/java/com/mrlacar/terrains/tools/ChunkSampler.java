package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.mixin.NoiseBasedChunkGeneratorAccessor;
import net.minecraft.core.Registry;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.Arrays;

/**
 * Fills whole chunks with noise terrain exactly like world generation's noise step (no structures, carvers or
 * features), about twenty times faster per column than sampling single columns. Safe to use from several threads.
 */
final class ChunkSampler {
    static final int WIDTH = 16;

    private final NoiseBasedChunkGenerator generator;
    private final NoiseGeneratorSettings settings;
    private final RandomState random;
    private final LevelHeightAccessor heights;
    private final Registry<Biome> biomes;
    private final Aquifer.FluidPicker fluids;
    private final int minCellY;
    private final int cellCountY;

    ChunkSampler(NoiseBasedChunkGenerator generator, RandomState random, LevelHeightAccessor heights, Registry<Biome> biomes) {
        this.generator = generator;
        this.settings = generator.generatorSettings().value();
        this.random = random;
        this.heights = heights;
        this.biomes = biomes;
        this.fluids = ((NoiseBasedChunkGeneratorAccessor) generator).terrains$globalFluidPicker().get();
        NoiseSettings noise = settings.noiseSettings().clampToHeightAccessor(heights);
        this.minCellY = Mth.floorDiv(noise.minY(), noise.getCellHeight());
        this.cellCountY = Mth.floorDiv(noise.height(), noise.getCellHeight());
    }

    RandomState random() {
        return random;
    }

    int seaLevel() {
        return generator.getSeaLevel();
    }

    /** Top of each of the 16 x 16 columns of a chunk. */
    Columns fill(int chunkX, int chunkZ) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, heights, biomes, null);
        // Made here so that world generation's own factory, which needs a structure manager, is never asked.
        chunk.getOrCreateNoiseChunk(target -> NoiseChunk.forChunk(target, random, NoStructures.INSTANCE,
                settings, fluids, Blender.empty()));
        ((NoiseBasedChunkGeneratorAccessor) generator).terrains$doFill(Blender.empty(), null, random, chunk, minCellY, cellCountY);
        return columns(chunk.getSections(), heights.getMinBuildHeight());
    }

    /** Top of each of the 16 x 16 columns of a chunk's blocks as they are now. */
    static Columns columns(LevelChunkSection[] sections, int minY) {
        int[] ground = new int[WIDTH * WIDTH];
        int[] fluidTop = new int[WIDTH * WIDTH];
        boolean[] lava = new boolean[WIDTH * WIDTH];
        for (int z = 0; z < WIDTH; z++) {
            for (int x = 0; x < WIDTH; x++) {
                int index = z * WIDTH + x;
                ground[index] = GeneratorProbe.NONE;
                fluidTop[index] = GeneratorProbe.NONE;
                scan:
                for (int s = sections.length - 1; s >= 0; s--) {
                    LevelChunkSection section = sections[s];
                    if (section.hasOnlyAir()) {
                        continue;
                    }
                    int baseY = minY + s * 16;
                    for (int dy = 15; dy >= 0; dy--) {
                        BlockState state = section.getBlockState(x, dy, z);
                        if (state.isAir()) {
                            continue;
                        }
                        // liquid() rather than getFluidState(): see GeneratorProbe.Surface
                        if (state.liquid()) {
                            if (fluidTop[index] == GeneratorProbe.NONE) {
                                fluidTop[index] = baseY + dy;
                                lava[index] = state.is(Blocks.LAVA);
                            }
                            continue;
                        }
                        ground[index] = baseY + dy;
                        break scan;
                    }
                }
            }
        }
        return new Columns(ground, fluidTop, lava);
    }

    /**
     * Adds nothing to the terrain, like world generation's own marker (which is not accessible) where no structure
     * is near: the noise step then generates bare terrain.
     */
    enum NoStructures implements DensityFunctions.BeardifierOrMarker {
        INSTANCE;

        @Override
        public double compute(DensityFunction.FunctionContext context) {
            return 0;
        }

        @Override
        public void fillArray(double[] array, DensityFunction.ContextProvider provider) {
            Arrays.fill(array, 0);
        }

        @Override
        public double minValue() {
            return 0;
        }

        @Override
        public double maxValue() {
            return 0;
        }
    }

    /**
     * Tops of the columns of one chunk, index {@code z * 16 + x}. Same meaning as {@link GeneratorProbe.Surface}.
     */
    record Columns(int[] ground, int[] fluidTop, boolean[] lava) {
        boolean wet(int index) {
            return fluidTop[index] != GeneratorProbe.NONE;
        }

        GeneratorProbe.Surface surface(int index) {
            return new GeneratorProbe.Surface(ground[index], fluidTop[index], lava[index]);
        }
    }
}

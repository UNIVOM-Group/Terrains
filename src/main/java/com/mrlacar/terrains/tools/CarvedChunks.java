package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.mixin.NoiseBasedChunkGeneratorAccessor;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsCarvingContext;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.carver.CanyonCarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CanyonWorldCarver;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.carver.WorldCarver;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Generates chunks the way world generation does up to and including the carvers: biomes, noise, surface, then the
 * carvers of the air step with start chunks in vanilla's order. No structures, features or light. Used to measure
 * phase 3 and to check that the Terrains hooks leave vanilla's carving alone. One instance per generator and seed;
 * safe to use from several threads.
 */
final class CarvedChunks {
    /** How the carvers are run. */
    enum Carving {
        /** Through {@code ConfiguredWorldCarver.carve}, as world generation calls them: the Terrains hooks take part. */
        HOOKED,
        /** Straight to each carver's own code: vanilla's carving, even on the Terrains Default. */
        DIRECT,
        /** Through the hooks, but with vanilla's decisions: must give exactly {@link #DIRECT}'s blocks. */
        VANILLA_DECISIONS
    }

    static final Predicate<WorldCarver<?>> ALL = carver -> true;
    static final Predicate<WorldCarver<?>> CAVES = carver -> carver == WorldCarver.CAVE;
    static final Predicate<WorldCarver<?>> CANYONS = carver -> carver == WorldCarver.CANYON;

    private final GeneratorProbe probe;
    private final NoiseBasedChunkGenerator generator;
    private final NoiseGeneratorSettings settings;
    private final RandomState random;
    private final RegistryAccess access;
    private final LevelHeightAccessor heights;
    private final Registry<Biome> biomes;
    private final Aquifer.FluidPicker fluids;
    private final BiomeManager biomeManager;
    private final int minCellY;
    private final int cellCountY;
    private final long seed;

    CarvedChunks(GeneratorProbe probe, RegistryAccess access, long seed, LevelHeightAccessor heights) {
        this.probe = probe;
        this.generator = probe.generator();
        this.settings = generator.generatorSettings().value();
        this.random = probe.random();
        this.access = access;
        this.heights = heights;
        this.biomes = access.registryOrThrow(Registries.BIOME);
        this.fluids = ((NoiseBasedChunkGeneratorAccessor) generator).terrains$globalFluidPicker().get();
        // Vanilla's applyCarvers gives the carvers the level's biome manager switched to the noise biome source.
        this.biomeManager = new BiomeManager((x, y, z) -> generator.getBiomeSource().getNoiseBiome(x, y, z, random.sampler()),
                BiomeManager.obfuscateSeed(seed));
        NoiseSettings noise = settings.noiseSettings().clampToHeightAccessor(heights);
        this.minCellY = Mth.floorDiv(noise.minY(), noise.getCellHeight());
        this.cellCountY = Mth.floorDiv(noise.height(), noise.getCellHeight());
        this.seed = seed;
    }

    GeneratorProbe probe() {
        return probe;
    }

    /** Height context of the carvers' height providers, as world generation gives them. */
    WorldGenerationContext context() {
        return new WorldGenerationContext(generator, heights);
    }

    /** Whether the Terrains hooks attach a carving session to this generator's carving (Terrains Default only). */
    boolean sessionAttached(Chunk chunk) {
        CarvingContext context = new CarvingContext(generator, access, chunk.chunk().getHeightAccessorForGeneration(), chunk.noise(), random,
                settings.surfaceRule());
        return ((TerrainsCarvingContext) context).terrains$openings() != null;
    }

    long seed() {
        return seed;
    }

    /** A chunk and the noise chunk it was filled with (the carvers use its aquifer, like world generation). */
    record Chunk(ProtoChunk chunk, NoiseChunk noise) {
        ChunkSampler.Columns columns() {
            return ChunkSampler.columns(chunk.getSections(), chunk.getMinBuildHeight());
        }
    }

    /** The biome step, like world generation: noise biomes through the noise chunk's cached climate sampler. */
    Chunk biomes(int chunkX, int chunkZ) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, heights, biomes, null);
        // Made here so that world generation's own factory, which needs a structure manager, is never asked.
        NoiseChunk noise = chunk.getOrCreateNoiseChunk(target -> NoiseChunk.forChunk(target, random, ChunkSampler.NoStructures.INSTANCE,
                settings, fluids, Blender.empty()));
        ((NoiseBasedChunkGeneratorAccessor) generator).terrains$doCreateBiomes(Blender.empty(), random, null, chunk);
        // As world generation does after each step; a proto chunk hands out its biomes only from this status on.
        chunk.setStatus(ChunkStatus.BIOMES);
        return new Chunk(chunk, noise);
    }

    /** The noise step: terrain, noise caves, aquifers and ore veins. */
    void fill(Chunk chunk) {
        ((NoiseBasedChunkGeneratorAccessor) generator).terrains$doFill(Blender.empty(), null, random, chunk.chunk(), minCellY, cellCountY);
        chunk.chunk().setStatus(ChunkStatus.NOISE);
    }

    /** Biomes and noise terrain. */
    Chunk noise(int chunkX, int chunkZ) {
        Chunk chunk = biomes(chunkX, chunkZ);
        fill(chunk);
        return chunk;
    }

    /** Surface rules (grass, dirt, sand, ...); biomes outside the chunk come straight from the noise. */
    void surface(Chunk chunk) {
        surface(chunk, null);
    }

    /**
     * Surface rules, reading biomes the way world generation's region does: from the chunk itself and from the
     * neighbouring chunks in {@code region} (may be null), which hold their biomes already; elsewhere from the noise.
     */
    void surface(Chunk chunk, @Nullable Map<Long, Chunk> region) {
        ChunkPos pos = chunk.chunk().getPos();
        BiomeManager stored = new BiomeManager((x, y, z) -> {
            int chunkX = QuartPos.toSection(x);
            int chunkZ = QuartPos.toSection(z);
            Chunk holder = chunkX == pos.x && chunkZ == pos.z ? chunk : region == null ? null : region.get(ChunkPos.asLong(chunkX, chunkZ));
            return holder != null ? holder.chunk().getNoiseBiome(x, y, z) : generator.getBiomeSource().getNoiseBiome(x, y, z, random.sampler());
        }, BiomeManager.obfuscateSeed(seed));
        generator.buildSurface(chunk.chunk(), new WorldGenerationContext(generator, heights), random, null, stored, biomes, Blender.empty());
        chunk.chunk().setStatus(ChunkStatus.SURFACE);
    }

    /** Biomes, noise and surface. */
    Chunk prepare(int chunkX, int chunkZ) {
        Chunk chunk = noise(chunkX, chunkZ);
        surface(chunk);
        return chunk;
    }

    /** The phase 3 state of this generator and seed (canyon plans, flatness, lava-lake filter). */
    TerrainOpenings.World openings() {
        return TerrainOpenings.world(generator, access, random);
    }

    LevelHeightAccessor heights() {
        return heights;
    }

    /** Carvers of a start chunk: those of the noise biome at its corner at y 0, like world generation. */
    List<Holder<ConfiguredWorldCarver<?>>> carversAt(ChunkPos start) {
        Holder<Biome> biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(start.getMinBlockX()), 0,
                QuartPos.fromBlock(start.getMinBlockZ()), random.sampler());
        List<Holder<ConfiguredWorldCarver<?>>> list = new ArrayList<>();
        generator.getBiomeGenerationSettings(biome).getCarvers(GenerationStep.Carving.AIR).forEach(list::add);
        return list;
    }

    /** Carver lists of start chunks, cached; one per thread. */
    final class Starts {
        private final Map<Long, List<Holder<ConfiguredWorldCarver<?>>>> carvers = new HashMap<>();

        List<Holder<ConfiguredWorldCarver<?>>> carvers(ChunkPos start) {
            return carvers.computeIfAbsent(start.toLong(), key -> carversAt(start));
        }
    }

    Starts starts() {
        return new Starts();
    }

    /** A canyon of vanilla's canyon carver that starts in a chunk, with the draws of its carving. */
    record StartedCanyon(ConfiguredWorldCarver<?> carver, CanyonCarverConfiguration config, TerrainOpenings.Canyon canyon) {
    }

    /** The canyons that start in a chunk, drawn exactly as world generation draws them. */
    List<StartedCanyon> canyonsAt(ChunkPos start) {
        List<StartedCanyon> canyons = new ArrayList<>(1);
        WorldgenRandom worldgenRandom = null;
        int index = 0;
        for (Holder<ConfiguredWorldCarver<?>> holder : carversAt(start)) {
            ConfiguredWorldCarver<?> carver = holder.value();
            if (carver.worldCarver() == WorldCarver.CANYON && carver.worldCarver() instanceof CanyonWorldCarver type
                    && carver.config() instanceof CanyonCarverConfiguration config) {
                if (worldgenRandom == null) {
                    worldgenRandom = new WorldgenRandom(new LegacyRandomSource(0L));
                }
                worldgenRandom.setLargeFeatureSeed(seed + index, start.x, start.z);
                if (carver.isStartChunk(worldgenRandom)) {
                    canyons.add(new StartedCanyon(carver, config, TerrainOpenings.Canyon.draw(type, config, context(), worldgenRandom, start)));
                }
            }
            index++;
        }
        return canyons;
    }

    /** Start chunks of canyons within {@code radius} chunks of (0, 0), nearest first, at most {@code limit}. */
    List<ChunkPos> canyonStarts(int radius, int limit) {
        List<ChunkPos> starts = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                ChunkPos start = new ChunkPos(x, z);
                if (!canyonsAt(start).isEmpty()) {
                    starts.add(start);
                }
            }
        }
        starts.sort(Comparator.comparingInt(start -> start.x * start.x + start.z * start.z));
        return starts.subList(0, Math.min(limit, starts.size()));
    }

    /** Runs the carvers whose type passes {@code which}, like vanilla's {@code NoiseBasedChunkGenerator.applyCarvers}. */
    void carve(Chunk chunk, Starts starts, Carving carving, Predicate<WorldCarver<?>> which) {
        carve(chunk, starts, carving, which, start -> true);
    }

    /** The same, only with the carvers of the start chunks that pass {@code from}. */
    void carve(Chunk chunk, Starts starts, Carving carving, Predicate<WorldCarver<?>> which, Predicate<ChunkPos> from) {
        ProtoChunk target = chunk.chunk();
        CarvingContext context = new CarvingContext(generator, access, target.getHeightAccessorForGeneration(), chunk.noise(), random,
                settings.surfaceRule());
        if (carving == Carving.VANILLA_DECISIONS) {
            TerrainOpenings.Session session = ((TerrainsCarvingContext) context).terrains$openings();
            if (session != null) {
                session.useVanillaDecisions();
            }
        }
        Aquifer aquifer = chunk.noise().aquifer();
        CarvingMask mask = target.getOrCreateCarvingMask(GenerationStep.Carving.AIR);
        WorldgenRandom worldgenRandom = new WorldgenRandom(new LegacyRandomSource(0L));
        ChunkPos pos = target.getPos();
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                ChunkPos start = new ChunkPos(pos.x + dx, pos.z + dz);
                if (!from.test(start)) {
                    continue;
                }
                int index = 0;
                for (Holder<ConfiguredWorldCarver<?>> holder : starts.carvers(start)) {
                    ConfiguredWorldCarver<?> carver = holder.value();
                    worldgenRandom.setLargeFeatureSeed(seed + index, start.x, start.z);
                    if (carver.isStartChunk(worldgenRandom) && which.test(carver.worldCarver())) {
                        if (carving == Carving.DIRECT) {
                            TerrainOpenings.carveAsVanilla(carver, context, target, biomeManager::getBiome, worldgenRandom, aquifer, start, mask);
                        } else {
                            carver.carve(context, target, biomeManager::getBiome, worldgenRandom, aquifer, start, mask);
                        }
                    }
                    index++;
                }
            }
        }
    }

    /** Number of blocks that differ between two chunks of the same position. */
    static int differences(ProtoChunk a, ProtoChunk b) {
        LevelChunkSection[] first = a.getSections();
        LevelChunkSection[] second = b.getSections();
        int differences = 0;
        for (int s = 0; s < first.length; s++) {
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState one = first[s].getBlockState(x, y, z);
                        BlockState other = second[s].getBlockState(x, y, z);
                        if (one != other) {
                            differences++;
                        }
                    }
                }
            }
        }
        return differences;
    }

    /**
     * Open blocks (air or fluid) of each column from the bottom of the world up to {@code depth} blocks below the
     * given ground ({@link GeneratorProbe#NONE} columns count nothing), index {@code z * 16 + x}.
     */
    static int[] openBelow(ProtoChunk chunk, int[] ground, int depth) {
        LevelChunkSection[] sections = chunk.getSections();
        int minY = chunk.getMinBuildHeight();
        int[] open = new int[256];
        for (int s = 0; s < sections.length; s++) {
            LevelChunkSection section = sections[s];
            int baseY = minY + s * 16;
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int index = z * 16 + x;
                    if (ground[index] == GeneratorProbe.NONE) {
                        continue;
                    }
                    int top = Math.min(15, ground[index] - depth - baseY);
                    for (int dy = 0; dy <= top; dy++) {
                        BlockState state = section.getBlockState(x, dy, z);
                        if (state.isAir() || state.liquid()) {
                            open[index]++;
                        }
                    }
                }
            }
        }
        return open;
    }
}

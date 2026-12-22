package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.mixin.NoiseBasedChunkGeneratorAccessor;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsRandomState;
import com.mrlacar.terrains.worldgen.desert.OasisGround;
import com.mrlacar.terrains.worldgen.caves.CaveShape;
import com.mrlacar.terrains.worldgen.caves.ZoneCaveCarver;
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
import net.minecraft.world.level.levelgen.carver.CaveCarverConfiguration;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.carver.WorldCarver;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

final class CarvedChunks {
    enum Carving {
        HOOKED,
        DIRECT,
        VANILLA_DECISIONS,
        VANILLA_SHAPES,
        ZONE_REPLICA,
        UNMOVED
    }

    static final Predicate<WorldCarver<?>> ALL = carver -> true;
    static final Predicate<WorldCarver<?>> CAVES = carver -> carver == WorldCarver.CAVE;
    static final Predicate<WorldCarver<?>> CANYONS = carver -> carver == WorldCarver.CANYON;
    static final Predicate<WorldCarver<?>> NOT_CANYONS = carver -> carver != WorldCarver.CANYON;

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

    WorldGenerationContext context() {
        return new WorldGenerationContext(generator, heights);
    }

    boolean sessionAttached(Chunk chunk) {
        CarvingContext context = new CarvingContext(generator, access, chunk.chunk().getHeightAccessorForGeneration(), chunk.noise(), random,
                settings.surfaceRule());
        return ((TerrainsCarvingContext) context).terrains$openings() != null;
    }

    long seed() {
        return seed;
    }

    record Chunk(ProtoChunk chunk, NoiseChunk noise) {
        ChunkSampler.Columns columns() {
            return ChunkSampler.columns(chunk.getSections(), chunk.getMinBuildHeight());
        }
    }

    Chunk biomes(int chunkX, int chunkZ) {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, heights, biomes, null);
        NoiseChunk noise = chunk.getOrCreateNoiseChunk(target -> NoiseChunk.forChunk(target, random, ChunkSampler.NoStructures.INSTANCE,
                settings, fluids, Blender.empty()));
        ((NoiseBasedChunkGeneratorAccessor) generator).terrains$doCreateBiomes(Blender.empty(), random, null, chunk);
        chunk.setStatus(ChunkStatus.BIOMES);
        return new Chunk(chunk, noise);
    }

    void fill(Chunk chunk) {
        ((NoiseBasedChunkGeneratorAccessor) generator).terrains$doFill(Blender.empty(), null, random, chunk.chunk(), minCellY, cellCountY);
        chunk.chunk().setStatus(ChunkStatus.NOISE);
    }

    Chunk noise(int chunkX, int chunkZ) {
        Chunk chunk = biomes(chunkX, chunkZ);
        fill(chunk);
        return chunk;
    }

    void surface(Chunk chunk) {
        surface(chunk, null);
    }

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

    Chunk prepare(int chunkX, int chunkZ) {
        Chunk chunk = noise(chunkX, chunkZ);
        surface(chunk);
        return chunk;
    }

    TerrainOpenings.World openings() {
        return TerrainOpenings.world(generator, access, random);
    }

    LevelHeightAccessor heights() {
        return heights;
    }

    List<Holder<ConfiguredWorldCarver<?>>> carversAt(ChunkPos start) {
        Holder<Biome> biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(start.getMinBlockX()), 0,
                QuartPos.fromBlock(start.getMinBlockZ()), random.sampler());
        List<Holder<ConfiguredWorldCarver<?>>> list = new ArrayList<>();
        generator.getBiomeGenerationSettings(biome).getCarvers(GenerationStep.Carving.AIR).forEach(list::add);
        return list;
    }

    final class Starts {
        private final Map<Long, List<Holder<ConfiguredWorldCarver<?>>>> carvers = new HashMap<>();

        List<Holder<ConfiguredWorldCarver<?>>> carvers(ChunkPos start) {
            return carvers.computeIfAbsent(start.toLong(), key -> carversAt(start));
        }
    }

    Starts starts() {
        return new Starts();
    }

    record StartedCanyon(ConfiguredWorldCarver<?> carver, CanyonCarverConfiguration config, TerrainOpenings.Canyon canyon) {
    }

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

    void carve(Chunk chunk, Starts starts, Carving carving, Predicate<WorldCarver<?>> which) {
        carve(chunk, starts, carving, which, start -> true);
    }

    void carve(Chunk chunk, Starts starts, Carving carving, Predicate<WorldCarver<?>> which, Predicate<ChunkPos> from) {
        ProtoChunk target = chunk.chunk();
        CarvingContext context = new CarvingContext(generator, access, target.getHeightAccessorForGeneration(), chunk.noise(), random,
                settings.surfaceRule());
        TerrainOpenings.Session session = ((TerrainsCarvingContext) context).terrains$openings();
        if (session != null) {
            if (carving == Carving.VANILLA_DECISIONS) {
                session.useVanillaDecisions();
            } else if (carving == Carving.VANILLA_SHAPES) {
                session.useVanillaShapes();
            } else if (carving == Carving.UNMOVED) {
                session.useUnmovedCanyons();
            }
            if (which == CANYONS) {
                session.skipCaverns();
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
                        if (carving == Carving.ZONE_REPLICA && carver.worldCarver() == WorldCarver.CAVE
                                && carver.config() instanceof CaveCarverConfiguration caveConfig) {
                            ZoneCaveCarver.INSTANCE.carveZones(context, caveConfig, target, biomeManager::getBiome, worldgenRandom, aquifer, start, mask,
                                    y -> CaveShape.VANILLA, null, null);
                        } else if (carving == Carving.DIRECT || carving == Carving.ZONE_REPLICA) {
                            TerrainOpenings.carveAsVanilla(carver, context, target, biomeManager::getBiome, worldgenRandom, aquifer, start, mask);
                        } else {
                            carver.carve(context, target, biomeManager::getBiome, worldgenRandom, aquifer, start, mask);
                        }
                    }
                    index++;
                }
            }
        }
        if (session != null) {
            session.finish(target);
        }
        if (carving == Carving.HOOKED && which == ALL && ((TerrainsRandomState) (Object) random).terrains$ours()) {
            OasisGround.carve(target, random);
        }
    }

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

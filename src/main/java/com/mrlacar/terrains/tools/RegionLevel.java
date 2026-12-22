package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelTickAccess;
import net.minecraft.world.ticks.WorldGenTickAccess;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

final class RegionLevel implements WorldGenLevel, RandomStateSource {
    private static final WorldBorder BORDER = new WorldBorder();
    private static final LevelData LEVEL_DATA = new LevelData() {
        private final GameRules rules = new GameRules();

        @Override
        public int getXSpawn() {
            return 0;
        }

        @Override
        public int getYSpawn() {
            return 64;
        }

        @Override
        public int getZSpawn() {
            return 0;
        }

        @Override
        public float getSpawnAngle() {
            return 0.0F;
        }

        @Override
        public long getGameTime() {
            return 0L;
        }

        @Override
        public long getDayTime() {
            return 0L;
        }

        @Override
        public boolean isThundering() {
            return false;
        }

        @Override
        public boolean isRaining() {
            return false;
        }

        @Override
        public void setRaining(boolean raining) {
        }

        @Override
        public boolean isHardcore() {
            return false;
        }

        @Override
        public GameRules getGameRules() {
            return rules;
        }

        @Override
        public Difficulty getDifficulty() {
            return Difficulty.NORMAL;
        }

        @Override
        public boolean isDifficultyLocked() {
            return false;
        }
    };

    private static final int RANGE = 8;

    private final Map<Long, ? extends ChunkAccess> chunks;
    private final Map<Long, ChunkAccess> outer = new ConcurrentHashMap<>();
    private final RegistryAccess access;
    private final ChunkGenerator generator;
    private final RandomState random;
    private long seed;
    private final DimensionType dimension;
    private final BiomeManager biomeManager;
    private final RandomSource randomSource;
    private final WorldGenTickAccess<Block> blockTicks = new WorldGenTickAccess<>(pos -> getChunk(pos).getBlockTicks());
    private final WorldGenTickAccess<Fluid> fluidTicks = new WorldGenTickAccess<>(pos -> getChunk(pos).getFluidTicks());
    private final AtomicLong subTicks = new AtomicLong();
    private ChunkPos center = new ChunkPos(0, 0);
    private long farWrites;
    private volatile Hit last;
    @Nullable
    private Writes writes;

    @FunctionalInterface
    interface Writes {
        void wrote(BlockPos pos, BlockState old, BlockState state);
    }

    private record Hit(long key, ChunkAccess chunk) {
    }

    RegionLevel(Map<Long, ? extends ChunkAccess> chunks, RegistryAccess access, ChunkGenerator generator, RandomState random, long seed) {
        this.chunks = chunks;
        this.access = access;
        this.generator = generator;
        this.random = random;
        this.seed = seed;
        this.dimension = access.registryOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD);
        this.biomeManager = new BiomeManager(this, BiomeManager.obfuscateSeed(seed));
        this.randomSource = RandomSource.create(seed);
    }

    @Override
    public RandomState terrains$randomState() {
        return random;
    }

    void center(ChunkPos center) {
        this.center = center;
    }

    void reseed(long seed) {
        this.seed = seed;
    }

    void listen(@Nullable Writes writes) {
        this.writes = writes;
    }

    long farWrites() {
        return farWrites;
    }

    @Override
    public ChunkAccess getChunk(int x, int z) {
        return getChunk(x, z, ChunkStatus.EMPTY, true);
    }

    @Nullable
    @Override
    public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean required) {
        long key = ChunkPos.asLong(x, z);
        Hit hit = last;
        ChunkAccess chunk;
        if (hit != null && hit.key() == key) {
            chunk = hit.chunk();
        } else {
            chunk = chunks.get(key);
            if (chunk != null) {
                last = new Hit(key, chunk);
            }
        }
        if (chunk == null && hasChunk(x, z) && !status.isOrAfter(ChunkStatus.BIOMES)) {
            return outer.computeIfAbsent(key, k -> new ProtoChunk(new ChunkPos(x, z), UpgradeData.EMPTY, chunks.values().iterator().next(), access.registryOrThrow(Registries.BIOME), null));
        }
        if (chunk == null && required) {
            throw new IllegalStateException("chunk " + x + " " + z + " is out of reach of " + center);
        }
        return chunk;
    }

    @Override
    public boolean hasChunk(int x, int z) {
        return Math.max(Math.abs(x - center.x), Math.abs(z - center.z)) <= RANGE;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return getChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ())).getBlockState(pos);
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return getChunk(pos).getFluidState(pos);
    }

    @Override
    public int getSkyDarken() {
        return 0;
    }

    @Override
    public BiomeManager getBiomeManager() {
        return biomeManager;
    }

    @Override
    public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
        return generator.getBiomeSource().getNoiseBiome(x, y, z, random.sampler());
    }

    @Override
    public float getShade(Direction direction, boolean shade) {
        return 1.0F;
    }

    @Override
    public LevelLightEngine getLightEngine() {
        throw new UnsupportedOperationException("no light engine in the headless check");
    }

    @Override
    public int getBrightness(LightLayer layer, BlockPos pos) {
        return layer == LightLayer.SKY ? 15 : 0;
    }

    @Override
    public int getRawBrightness(BlockPos pos, int darkening) {
        return 15 - darkening;
    }

    @Override
    public boolean destroyBlock(BlockPos pos, boolean drop, @Nullable Entity entity, int recursion) {
        return !getBlockState(pos).isAir() && setBlock(pos, Blocks.AIR.defaultBlockState(), 3, recursion);
    }

    @Nullable
    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        return getChunk(pos).getBlockEntity(pos);
    }

    @Override
    public boolean ensureCanWrite(BlockPos pos) {
        if (Math.abs(SectionPos.blockToSectionCoord(pos.getX()) - center.x) <= 1 && Math.abs(SectionPos.blockToSectionCoord(pos.getZ()) - center.z) <= 1) {
            return true;
        }
        farWrites++;
        return false;
    }

    @Override
    public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursion) {
        if (!ensureCanWrite(pos)) {
            return false;
        }
        ChunkAccess chunk = getChunk(pos);
        BlockState old = chunk.setBlockState(pos, state, false);
        if (writes != null && old != state) {
            writes.wrote(pos, old, state);
        }
        if (state.hasBlockEntity()) {
            BlockEntity entity = ((EntityBlock) state.getBlock()).newBlockEntity(pos.immutable(), state);
            if (entity != null) {
                chunk.setBlockEntity(entity);
            } else {
                chunk.removeBlockEntity(pos);
            }
        } else if (old != null && old.hasBlockEntity()) {
            chunk.removeBlockEntity(pos);
        }
        if (state.hasPostProcess(this, pos)) {
            chunk.markPosForPostprocessing(pos);
        }
        return true;
    }

    @Override
    public boolean removeBlock(BlockPos pos, boolean moving) {
        return setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
    }

    @Override
    public WorldBorder getWorldBorder() {
        return BORDER;
    }

    @Override
    public boolean isClientSide() {
        return false;
    }

    @Override
    public ServerLevel getLevel() {
        throw new UnsupportedOperationException("no server level in the headless check");
    }

    @Override
    public RegistryAccess registryAccess() {
        return access;
    }

    @Override
    public FeatureFlagSet enabledFeatures() {
        return FeatureFlags.DEFAULT_FLAGS;
    }

    @Override
    public LevelData getLevelData() {
        return LEVEL_DATA;
    }

    @Override
    public DifficultyInstance getCurrentDifficultyAt(BlockPos pos) {
        return new DifficultyInstance(Difficulty.NORMAL, 0L, 0L, 0.0F);
    }

    @Nullable
    @Override
    public MinecraftServer getServer() {
        return null;
    }

    @Override
    public ChunkSource getChunkSource() {
        throw new UnsupportedOperationException("no chunk source in the headless check");
    }

    @Override
    public long getSeed() {
        return seed;
    }

    @Override
    public LevelTickAccess<Block> getBlockTicks() {
        return blockTicks;
    }

    @Override
    public LevelTickAccess<Fluid> getFluidTicks() {
        return fluidTicks;
    }

    @Override
    public int getSeaLevel() {
        return generator.getSeaLevel();
    }

    @Override
    public RandomSource getRandom() {
        return randomSource;
    }

    @Override
    public int getHeight(Heightmap.Types type, int x, int z) {
        return getChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z)).getHeight(type, x & 15, z & 15) + 1;
    }

    @Override
    public void playSound(@Nullable Player player, BlockPos pos, SoundEvent sound, SoundSource source, float volume, float pitch) {
    }

    @Override
    public void addParticle(ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz) {
    }

    @Override
    public void levelEvent(@Nullable Player player, int type, BlockPos pos, int data) {
    }

    @Override
    public void gameEvent(GameEvent event, Vec3 position, GameEvent.Context context) {
    }

    @Override
    public DimensionType dimensionType() {
        return dimension;
    }

    @Override
    public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> predicate) {
        return predicate.test(getBlockState(pos));
    }

    @Override
    public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> predicate) {
        return predicate.test(getFluidState(pos));
    }

    @Override
    public <T extends Entity> List<T> getEntities(EntityTypeTest<Entity, T> test, AABB box, Predicate<? super T> predicate) {
        return Collections.emptyList();
    }

    @Override
    public List<Entity> getEntities(@Nullable Entity except, AABB box, @Nullable Predicate<? super Entity> predicate) {
        return Collections.emptyList();
    }

    @Override
    public List<Player> players() {
        return Collections.emptyList();
    }

    @Override
    public int getMinBuildHeight() {
        return dimension.minY();
    }

    @Override
    public int getHeight() {
        return dimension.height();
    }

    @Override
    public long nextSubTickCount() {
        return subTicks.getAndIncrement();
    }
}

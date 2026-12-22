package com.mrlacar.terrains.worldgen.feature;

import com.google.common.collect.MapMaker;
import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.SimpleWeightedRandomList;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class StrataFeature extends Feature<StrataConfiguration> {
    private static final int MAX_SEEDS = 8;
    private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}};
    private static final Map<StrataConfiguration, Map<Long, Bands>> BANDS = new MapMaker().weakKeys().makeMap();

    public StrataFeature(Codec<StrataConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<StrataConfiguration> context) {
        WorldGenLevel level = context.level();
        ChunkPos chunk = new ChunkPos(context.origin());
        StrataConfiguration config = context.config();
        boolean[] warm = config.warmSwaps().isEmpty() ? null : warmth(RandomStateSource.of(level).sampler().temperature(), chunk, config.warmAbove());
        return apply(level.getChunk(chunk.x, chunk.z), level::getNoiseBiome, (x, z) -> level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1, warm,
                level.getSeed(), config, context.chunkGenerator().getSeaLevel(), context.random());
    }

    @FunctionalInterface
    public interface NoiseBiomes {
        Holder<Biome> at(int quartX, int quartY, int quartZ);
    }

    @FunctionalInterface
    public interface Heights {
        int at(int x, int z);
    }

    public static boolean apply(ChunkAccess access, NoiseBiomes biomes, long seed, StrataConfiguration config, int seaLevel, RandomSource random) {
        int minX = access.getPos().getMinBlockX();
        int minZ = access.getPos().getMinBlockZ();
        Heights own = (x, z) -> access.getHeight(Heightmap.Types.WORLD_SURFACE_WG, Mth.clamp(x - minX, 0, 15), Mth.clamp(z - minZ, 0, 15));
        return apply(access, biomes, own, null, seed, config, seaLevel, random);
    }

    public static boolean apply(ChunkAccess access, NoiseBiomes biomes, Heights heights, boolean[] warm, long seed, StrataConfiguration config, int seaLevel,
                                RandomSource random) {
        ChunkPos chunk = access.getPos();
        int minX = chunk.getMinBlockX();
        int minZ = chunk.getMinBlockZ();
        int range = config.reach() + config.fade();
        float[] distance = distances(biomes, heights, config, minX, minZ, range, seaLevel);
        if (distance == null) {
            return false;
        }
        Bands bands = bands(seed, config);
        int bottom = Math.max(config.minY(), access.getMinBuildHeight());
        boolean placed = false;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                float d = distance[z * 16 + x];
                if (d > range) {
                    continue;
                }
                int top = Math.min(access.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z), access.getMaxBuildHeight() - 1);
                int from = bottom;
                if (config.skin() > 0) {
                    int low = top;
                    for (int[] step : AROUND) {
                        int nx = x + step[0];
                        int nz = z + step[1];
                        int height = nx >= 0 && nx < 16 && nz >= 0 && nz < 16 ? access.getHeight(Heightmap.Types.WORLD_SURFACE_WG, nx, nz)
                                : heights.at(minX + nx, minZ + nz);
                        low = Math.min(low, height);
                    }
                    from = Math.max(bottom, low - config.skin());
                }
                double tilt = bands.tilt(minX + x, minZ + z);
                placed |= column(access, bands, config, random, x, z, d, from, top, tilt, warm != null && warm[z * 16 + x]);
            }
        }
        return placed;
    }

    public static BlockState rockAt(long seed, StrataConfiguration config, int x, int y, int z, boolean warm) {
        Bands bands = bands(seed, config);
        int band = bands.band(y + bands.tilt(x, z));
        return warm ? bands.warm(band) : bands.rock(band);
    }

    public static boolean warm(WorldGenLevel level, StrataConfiguration config, int x, int z) {
        return !config.warmSwaps().isEmpty() && RandomStateSource.of(level).sampler().temperature()
                .compute(new DensityFunction.SinglePointContext(x, 0, z)) >= config.warmAbove();
    }

    @Nullable
    public static StrataConfiguration strata(Holder<ConfiguredFeature<?, ?>> feature) {
        return feature.value().config() instanceof StrataConfiguration strata ? strata : null;
    }

    private static boolean[] warmth(DensityFunction temperature, ChunkPos chunk, float above) {
        double[] grid = new double[25];
        for (int gz = 0; gz < 5; gz++) {
            for (int gx = 0; gx < 5; gx++) {
                grid[gz * 5 + gx] = temperature.compute(new DensityFunction.SinglePointContext(chunk.getMinBlockX() + gx * 4, 0, chunk.getMinBlockZ() + gz * 4));
            }
        }
        boolean[] warm = new boolean[256];
        boolean any = false;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int gx = x >> 2;
                int gz = z >> 2;
                double t = Mth.lerp2((x & 3) / 4.0, (z & 3) / 4.0, grid[gz * 5 + gx], grid[gz * 5 + gx + 1], grid[gz * 5 + 5 + gx], grid[gz * 5 + 6 + gx]);
                warm[z * 16 + x] = t >= above;
                any |= warm[z * 16 + x];
            }
        }
        return any ? warm : null;
    }

    private static boolean column(ChunkAccess access, Bands bands, StrataConfiguration config, RandomSource random, int x, int z, float d,
                                  int bottom, int top, double tilt, boolean warm) {
        boolean placed = false;
        LevelChunkSection section = null;
        LevelChunkSection locked = null;
        int sectionIndex = Integer.MIN_VALUE;
        try {
            for (int y = bottom; y <= top; y++) {
                int band = bands.band(y + tilt);
                if (d > config.reach() + bands.fade(band)) {
                    continue;
                }
                int index = access.getSectionIndex(y);
                if (index != sectionIndex) {
                    if (locked != null) {
                        locked.release();
                        locked = null;
                    }
                    sectionIndex = index;
                    section = access.getSection(index);
                }
                if (section.hasOnlyAir()) {
                    continue;
                }
                BlockState rock = warm ? bands.warm(band) : bands.rock(band);
                BlockState state = section.getBlockState(x, y & 15, z);
                if (state != rock && config.target().test(state, random)) {
                    if (locked == null) {
                        section.acquire();
                        locked = section;
                    }
                    section.setBlockState(x, y & 15, z, rock, false);
                    placed = true;
                }
            }
        } finally {
            if (locked != null) {
                locked.release();
            }
        }
        return placed;
    }

    private static Bands bands(long seed, StrataConfiguration config) {
        Map<Long, Bands> bySeed = BANDS.computeIfAbsent(config, key -> new ConcurrentHashMap<>());
        Long key = seed;
        Bands bands = bySeed.get(key);
        if (bands == null) {
            if (bySeed.size() >= MAX_SEEDS) {
                bySeed.clear();
            }
            bands = bySeed.computeIfAbsent(key, ignored -> new Bands(seed, config));
        }
        return bands;
    }

    private static float[] distances(NoiseBiomes biomes, Heights heights, StrataConfiguration config, int minX, int minZ, int range, int seaLevel) {
        int qx0 = QuartPos.fromBlock(minX - range);
        int qx1 = QuartPos.fromBlock(minX + 15 + range) + 1;
        int qz0 = QuartPos.fromBlock(minZ - range);
        int qz1 = QuartPos.fromBlock(minZ + 15 + range) + 1;
        int qy = QuartPos.fromBlock(seaLevel);
        IntArrayList points = new IntArrayList();
        for (int qz = qz0; qz <= qz1; qz++) {
            for (int qx = qx0; qx <= qx1; qx++) {
                int y = config.surface() ? QuartPos.fromBlock(heights.at(QuartPos.toBlock(qx) + 2, QuartPos.toBlock(qz) + 2)) : qy;
                if (config.biomes().contains(biomes.at(qx, y, qz))) {
                    points.add(QuartPos.toBlock(qx));
                    points.add(QuartPos.toBlock(qz));
                }
            }
        }
        if (points.isEmpty()) {
            return null;
        }
        float[] distance = new float[256];
        boolean near = false;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                long best = Long.MAX_VALUE;
                for (int i = 0; i < points.size(); i += 2) {
                    long dx = points.getInt(i) - (minX + x);
                    long dz = points.getInt(i + 1) - (minZ + z);
                    best = Math.min(best, dx * dx + dz * dz);
                }
                distance[z * 16 + x] = (float) Math.sqrt(best);
                near |= distance[z * 16 + x] <= range;
            }
        }
        return near ? distance : null;
    }

    private static final class Bands {
        private static final int LOWEST = -128;
        private static final int HIGHEST = 512;
        private final int[] bandAt = new int[HIGHEST - LOWEST];
        private final BlockState[] rocks;
        private final BlockState[] warmRocks;
        private final int[] fades;
        private final SimplexNoise broad;
        private final SimplexNoise fine;
        private final float tilt;

        Bands(long seed, StrataConfiguration config) {
            RandomSource random = new XoroshiroRandomSource(seed ^ config.salt());
            this.broad = new SimplexNoise(random);
            this.fine = new SimplexNoise(random);
            this.tilt = config.tilt();
            List<BlockState> rockList = new ArrayList<>();
            IntArrayList fadeList = new IntArrayList();
            BlockState previous = null;
            int at = 0;
            while (at < this.bandAt.length) {
                BlockState rock = pick(config.rocks(), random, config.repeat() ? null : previous);
                int thickness = config.thickness().sample(random);
                int band = rockList.size();
                rockList.add(rock);
                fadeList.add(config.fade() == 0 ? 0 : random.nextInt(config.fade() + 1));
                for (int k = 0; k < thickness && at < this.bandAt.length; k++) {
                    this.bandAt[at++] = band;
                }
                previous = rock;
            }
            this.rocks = rockList.toArray(BlockState[]::new);
            this.fades = fadeList.toIntArray();
            this.warmRocks = new BlockState[this.rocks.length];
            for (int i = 0; i < this.rocks.length; i++) {
                BlockState rock = this.rocks[i];
                for (StrataConfiguration.Swap swap : config.warmSwaps()) {
                    if (swap.rock() == rock) {
                        rock = swap.with();
                        break;
                    }
                }
                this.warmRocks[i] = rock;
            }
        }

        private static BlockState pick(SimpleWeightedRandomList<BlockState> rocks, RandomSource random, BlockState previous) {
            BlockState rock = previous;
            for (int attempt = 0; attempt < 16 && (rock == previous || rock == null); attempt++) {
                rock = rocks.getRandomValue(random).orElseThrow();
            }
            return rock;
        }

        double tilt(int x, int z) {
            return this.tilt * (this.broad.getValue(x / 400.0, z / 400.0) + 0.25 * this.fine.getValue(x / 60.0, z / 60.0));
        }

        int band(double height) {
            return this.bandAt[Mth.clamp(Mth.floor(height) - LOWEST, 0, this.bandAt.length - 1)];
        }

        BlockState rock(int band) {
            return this.rocks[band];
        }

        BlockState warm(int band) {
            return this.warmRocks[band];
        }

        int fade(int band) {
            return this.fades[band];
        }
    }
}

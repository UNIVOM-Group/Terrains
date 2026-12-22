package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public final class CaveRockFeature extends Feature<CaveRockConfiguration> {
    private static final byte FAR = 127;
    private static final byte UNKNOWN = 0;
    private static final byte ALL_OPEN = 1;
    private static final byte ALL_SOLID = 2;
    private static final byte MIXED = 3;
    private static final BlockState DAM = Blocks.STONE.defaultBlockState();
    private static final BlockState DEEP_DAM = Blocks.DEEPSLATE.defaultBlockState();

    public CaveRockFeature(Codec<CaveRockConfiguration> codec) {
        super(codec);
    }

    @FunctionalInterface
    public interface Neighbours {
        @Nullable
        ChunkAccess chunk(int chunkX, int chunkZ);
    }

    @Override
    public boolean place(FeaturePlaceContext<CaveRockConfiguration> context) {
        WorldGenLevel level = context.level();
        ChunkPos chunkPos = new ChunkPos(context.origin());
        RandomState randomState = RandomStateSource.of(level);
        return apply(level.getChunk(chunkPos.x, chunkPos.z), level::getChunk, randomState::getOrCreateNoise, context.random(), context.config());
    }

    public static boolean apply(ChunkAccess chunk, Neighbours neighbours,
                                Function<ResourceKey<NormalNoise.NoiseParameters>, NormalNoise> noiseSource, RandomSource random,
                                CaveRockConfiguration config) {
        Map<ResourceKey<Biome>, List<CaveRockConfiguration.Rule>> rules = config.byBiome();
        ChunkPos chunkPos = chunk.getPos();
        int sections = chunk.getSectionsCount();
        Map<Holder<Biome>, List<CaveRockConfiguration.Rule>> byHolder = new IdentityHashMap<>();
        @SuppressWarnings("unchecked")
        List<CaveRockConfiguration.Rule>[][] quarts = new List[sections][];
        int skinFrom = Integer.MAX_VALUE;
        int skinTo = Integer.MIN_VALUE;
        int maxReach = 0;
        int longest = 0;
        boolean any = false;
        for (int s = 0; s < sections; s++) {
            LevelChunkSection section = chunk.getSection(s);
            if (section.hasOnlyAir()) {
                continue;
            }
            PalettedContainerRO<Holder<Biome>> biomes = section.getBiomes();
            if (!biomes.maybeHas(holder -> rulesFor(holder, rules, byHolder) != null)) {
                continue;
            }
            List<CaveRockConfiguration.Rule>[] perQuart = null;
            for (int q = 0; q < 64; q++) {
                List<CaveRockConfiguration.Rule> list = rulesFor(biomes.get(q & 3, q >> 4, q >> 2 & 3), rules, byHolder);
                if (list == null) {
                    continue;
                }
                if (perQuart == null) {
                    @SuppressWarnings("unchecked")
                    List<CaveRockConfiguration.Rule>[] created = new List[64];
                    perQuart = created;
                }
                perQuart[q] = list;
                longest = Math.max(longest, list.size());
                for (CaveRockConfiguration.Rule rule : list) {
                    if (rule.reach() > 0) {
                        maxReach = Math.max(maxReach, rule.reach());
                        int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(s)) + (q >> 4) * 4;
                        skinFrom = Math.min(skinFrom, y0);
                        skinTo = Math.max(skinTo, y0 + 4);
                    }
                }
            }
            quarts[s] = perQuart;
            any |= perQuart != null;
        }
        if (!any) {
            return false;
        }
        Skin skin = skinFrom < skinTo ? Skin.measure(neighbours, chunk, chunkPos, skinFrom, skinTo, maxReach) : null;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Map<ResourceKey<NormalNoise.NoiseParameters>, NormalNoise> noises = new IdentityHashMap<>();
        Map<CaveRockConfiguration.Rule, double[]> patchGrids = new IdentityHashMap<>();
        double[][] grids = new double[longest][];
        boolean changed = false;
        for (int s = 0; s < sections; s++) {
            List<CaveRockConfiguration.Rule>[] perQuart = quarts[s];
            if (perQuart == null) {
                continue;
            }
            LevelChunkSection section = chunk.getSection(s);
            int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(s));
            patchGrids.clear();
            section.acquire();
            try {
                for (int q = 0; q < 64; q++) {
                    List<CaveRockConfiguration.Rule> list = perQuart[q];
                    if (list == null) {
                        continue;
                    }
                    int size = list.size();
                    for (int r = 0; r < size; r++) {
                        CaveRockConfiguration.Rule rule = list.get(r);
                        grids[r] = null;
                        if (rule.patch().isPresent()) {
                            double[] grid = patchGrids.get(rule);
                            if (grid == null) {
                                grid = patchGrid(noiseSource, rule.patch().get(), noises, chunkPos, baseY);
                                patchGrids.put(rule, grid);
                            }
                            grids[r] = grid;
                        }
                    }
                    int qx = q & 3;
                    int qz = q >> 2 & 3;
                    int qy = q >> 4;
                    for (int dy = 0; dy < 4; dy++) {
                        int y = qy * 4 + dy;
                        int blockY = baseY + y;
                        for (int dz = 0; dz < 4; dz++) {
                            int z = qz * 4 + dz;
                            for (int dx = 0; dx < 4; dx++) {
                                int x = qx * 4 + dx;
                                BlockState state = section.getBlockState(x, y, z);
                                BlockState current = state.is(Blocks.LAVA) && exposed(chunk, neighbours, x, blockY, z) ? blockY < 0 ? DEEP_DAM : DAM : state;
                                for (int r = 0; r < size; r++) {
                                    CaveRockConfiguration.Rule rule = list.get(r);
                                    if (!rule.target().test(current, random)) {
                                        continue;
                                    }
                                    int reach = rule.reach();
                                    if (reach > 0) {
                                        if (skin == null || skin.distance(x, blockY, z) > reach) {
                                            continue;
                                        }
                                        if (rule.face() == CaveRockConfiguration.Face.FLOOR
                                                && (skin.distance(x, blockY + 1, z) != 0 || skin.distance(x, blockY - 1, z) == 0)) {
                                            continue;
                                        }
                                        if (rule.face() == CaveRockConfiguration.Face.CEILING
                                                && (skin.distance(x, blockY - 1, z) != 0 || skin.distance(x, blockY + 1, z) == 0)) {
                                            continue;
                                        }
                                    }
                                    double[] grid = grids[r];
                                    if (grid != null && interpolate(grid, x, y, z) <= rule.patch().get().above()) {
                                        continue;
                                    }
                                    pos.set(chunkPos.getMinBlockX() + x, blockY, chunkPos.getMinBlockZ() + z);
                                    current = rule.state().getState(random, pos);
                                }
                                if (current != state) {
                                    section.setBlockState(x, y, z, current, false);
                                    changed = true;
                                }
                            }
                        }
                    }
                }
            } finally {
                section.release();
            }
        }
        return changed;
    }

    private static boolean exposed(ChunkAccess chunk, Neighbours neighbours, int x, int y, int z) {
        return air(chunk, neighbours, x, y - 1, z) || air(chunk, neighbours, x + 1, y, z) || air(chunk, neighbours, x - 1, y, z)
                || air(chunk, neighbours, x, y, z + 1) || air(chunk, neighbours, x, y, z - 1);
    }

    private static boolean air(ChunkAccess chunk, Neighbours neighbours, int x, int y, int z) {
        ChunkAccess source = (x | z) >> 4 == 0 ? chunk : neighbours.chunk(chunk.getPos().x + (x >> 4), chunk.getPos().z + (z >> 4));
        return source != null && y >= source.getMinBuildHeight() && source.getSection(source.getSectionIndex(y)).getBlockState(x & 15, y & 15, z & 15).isAir();
    }

    private static List<CaveRockConfiguration.Rule> rulesFor(Holder<Biome> holder, Map<ResourceKey<Biome>, List<CaveRockConfiguration.Rule>> rules,
                                                           Map<Holder<Biome>, List<CaveRockConfiguration.Rule>> byHolder) {
        if (byHolder.containsKey(holder)) {
            return byHolder.get(holder);
        }
        List<CaveRockConfiguration.Rule> list = holder.unwrapKey().map(rules::get).orElse(null);
        byHolder.put(holder, list);
        return list;
    }

    private static double[] patchGrid(Function<ResourceKey<NormalNoise.NoiseParameters>, NormalNoise> noiseSource, CaveRockConfiguration.Patch patch, Map<ResourceKey<NormalNoise.NoiseParameters>, NormalNoise> noises,
                                      ChunkPos chunkPos, int baseY) {
        NormalNoise noise = noises.computeIfAbsent(patch.noise(), noiseSource);
        double[] grid = new double[125];
        for (int iy = 0; iy < 5; iy++) {
            for (int iz = 0; iz < 5; iz++) {
                for (int ix = 0; ix < 5; ix++) {
                    double x = (chunkPos.getMinBlockX() + ix * 4) * patch.xzScale();
                    double y = (baseY + iy * 4) * patch.yScale();
                    double z = (chunkPos.getMinBlockZ() + iz * 4) * patch.xzScale();
                    grid[(iy * 5 + iz) * 5 + ix] = noise.getValue(x, y, z);
                }
            }
        }
        return grid;
    }

    private static double interpolate(double[] grid, int x, int y, int z) {
        int ix = x >> 2;
        int iy = y >> 2;
        int iz = z >> 2;
        double fx = (x & 3) / 4.0;
        double fy = (y & 3) / 4.0;
        double fz = (z & 3) / 4.0;
        int i000 = (iy * 5 + iz) * 5 + ix;
        return Mth.lerp3(fx, fz, fy, grid[i000], grid[i000 + 1], grid[i000 + 5], grid[i000 + 6],
                grid[i000 + 25], grid[i000 + 26], grid[i000 + 30], grid[i000 + 31]);
    }

    private static boolean open(BlockState state) {
        return state.isAir() || !state.getFluidState().isEmpty();
    }

    private static final class Skin {
        private final int margin;
        private final int fromY;
        private final int height;
        private final int width;
        private final byte[] distance;

        private Skin(int margin, int fromY, int height) {
            this.margin = margin;
            this.fromY = fromY;
            this.height = height;
            this.width = 16 + 2 * margin;
            this.distance = new byte[width * width * height];
        }

        static Skin measure(Neighbours neighbours, ChunkAccess chunk, ChunkPos chunkPos, int from, int to, int depth) {
            int minY = Math.max(chunk.getMinBuildHeight(), from - depth);
            int maxY = Math.min(chunk.getMaxBuildHeight(), to + depth);
            Skin skin = new Skin(depth, minY, maxY - minY);
            int x0 = chunkPos.getMinBlockX() - depth;
            int z0 = chunkPos.getMinBlockZ() - depth;
            int area = skin.width * skin.width;
            int[] queue = new int[skin.distance.length];
            int tail = 0;
            ChunkAccess[] near = new ChunkAccess[9];
            boolean[] looked = new boolean[9];
            byte[][] kinds = new byte[9][];
            near[4] = chunk;
            looked[4] = true;
            for (int z = 0; z < skin.width; z++) {
                int bz = z0 + z;
                int cz = SectionPos.blockToSectionCoord(bz);
                for (int x = 0; x < skin.width; x++) {
                    int bx = x0 + x;
                    int cx = SectionPos.blockToSectionCoord(bx);
                    int slot = (cz - chunkPos.z + 1) * 3 + cx - chunkPos.x + 1;
                    if (!looked[slot]) {
                        near[slot] = neighbours.chunk(cx, cz);
                        looked[slot] = true;
                    }
                    ChunkAccess source = near[slot];
                    if (source != null && kinds[slot] == null) {
                        kinds[slot] = new byte[source.getSectionsCount()];
                    }
                    int lx = bx & 15;
                    int lz = bz & 15;
                    LevelChunkSection section = null;
                    int sectionIndex = Integer.MIN_VALUE;
                    byte kind = UNKNOWN;
                    for (int y = 0; y < skin.height; y++) {
                        int blockY = minY + y;
                        boolean open = false;
                        if (source != null) {
                            int index = source.getSectionIndex(blockY);
                            if (index != sectionIndex) {
                                sectionIndex = index;
                                section = source.getSection(index);
                                kind = kinds[slot][index];
                                if (kind == UNKNOWN) {
                                    kind = section.hasOnlyAir() ? ALL_OPEN : section.getStates().maybeHas(CaveRockFeature::open) ? MIXED : ALL_SOLID;
                                    kinds[slot][index] = kind;
                                }
                            }
                            open = kind == ALL_OPEN || kind == MIXED && open(section.getBlockState(lx, blockY & 15, lz));
                        }
                        int index = (y * skin.width + z) * skin.width + x;
                        if (open) {
                            skin.distance[index] = 0;
                            queue[tail++] = index;
                        } else {
                            skin.distance[index] = FAR;
                        }
                    }
                }
            }
            int head = 0;
            while (head < tail) {
                int index = queue[head++];
                int reached = skin.distance[index];
                if (reached >= depth) {
                    continue;
                }
                byte next = (byte) (reached + 1);
                int x = index % skin.width;
                int z = index / skin.width % skin.width;
                int y = index / area;
                if (x > 0) {
                    tail = skin.lower(index - 1, next, queue, tail);
                }
                if (x < skin.width - 1) {
                    tail = skin.lower(index + 1, next, queue, tail);
                }
                if (z > 0) {
                    tail = skin.lower(index - skin.width, next, queue, tail);
                }
                if (z < skin.width - 1) {
                    tail = skin.lower(index + skin.width, next, queue, tail);
                }
                if (y > 0) {
                    tail = skin.lower(index - area, next, queue, tail);
                }
                if (y < skin.height - 1) {
                    tail = skin.lower(index + area, next, queue, tail);
                }
            }
            return skin;
        }

        private int index(int x, int y, int z) {
            return (y * width + z) * width + x;
        }

        private int lower(int index, byte value, int[] queue, int tail) {
            if (distance[index] > value) {
                distance[index] = value;
                queue[tail++] = index;
            }
            return tail;
        }

        int distance(int x, int y, int z) {
            int ly = y - fromY;
            if (ly < 0 || ly >= height) {
                return FAR;
            }
            return distance[index(x + margin, ly, z + margin)];
        }
    }
}

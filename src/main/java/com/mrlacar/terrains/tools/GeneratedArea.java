package com.mrlacar.terrains.tools;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class GeneratedArea {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    record Column(int ground, int fluidTop, BlockState top) {
        boolean wet() {
            return fluidTop != GeneratorProbe.NONE;
        }
    }

    @FunctionalInterface
    interface Matches {
        boolean at(int y, BlockState state);
    }

    @FunctionalInterface
    interface Decoration {
        void decorate(RegionLevel level, ChunkAccess chunk);
    }

    final int minX;
    final int minZ;
    final int width;
    final int depth;
    private final Map<Long, ProtoChunk> region;
    private final double decorateMillis;
    private final long farWrites;
    @Nullable
    private final RegionLevel level;

    private GeneratedArea(int minX, int minZ, int width, int depth, Map<Long, ProtoChunk> region, double decorateMillis, long farWrites, @Nullable RegionLevel level) {
        this.minX = minX;
        this.minZ = minZ;
        this.width = width;
        this.depth = depth;
        this.region = region;
        this.decorateMillis = decorateMillis;
        this.farWrites = farWrites;
        this.level = level;
    }

    static GeneratedArea generate(CarvedChunks chunks, @Nullable Decoration decorator, RegistryAccess access, GeneratorProbe probe, long seed,
                                  int minX, int minZ, int maxX, int maxZ) {
        int fromX = Math.floorDiv(minX, 16);
        int toX = Math.floorDiv(maxX, 16);
        int fromZ = Math.floorDiv(minZ, 16);
        int toZ = Math.floorDiv(maxZ, 16);
        int outerX = toX - fromX + 3;
        int outerZ = toZ - fromZ + 3;
        Map<Long, ProtoChunk> region = new ConcurrentHashMap<>();
        Parallel.forEachRow(outerX * outerZ, i -> {
            int chunkX = fromX - 1 + i % outerX;
            int chunkZ = fromZ - 1 + i / outerX;
            CarvedChunks.Chunk chunk = chunks.prepare(chunkX, chunkZ);
            chunks.carve(chunk, chunks.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
            region.put(ChunkPos.asLong(chunkX, chunkZ), chunk.chunk());
        }, Parallel.Progress.NONE);
        for (ProtoChunk target : region.values()) {
            target.setStatus(ChunkStatus.CARVERS);
            Heightmap.primeHeightmaps(target, ChunkStatus.POST_FEATURES);
        }
        int count = (toX - fromX + 1) * (toZ - fromZ + 1);
        double millis = 0;
        long far = 0;
        RegionLevel level = null;
        if (decorator != null) {
            level = new RegionLevel(region, access, probe.generator(), probe.random(), seed);
            long begin = System.nanoTime();
            for (int chunkZ = fromZ; chunkZ <= toZ; chunkZ++) {
                for (int chunkX = fromX; chunkX <= toX; chunkX++) {
                    decorator.decorate(level, region.get(ChunkPos.asLong(chunkX, chunkZ)));
                }
            }
            millis = (System.nanoTime() - begin) / 1.0e6 / Math.max(1, count);
            far = level.farWrites();
        }
        return new GeneratedArea(fromX * 16, fromZ * 16, (toX - fromX + 1) * 16, (toZ - fromZ + 1) * 16, region, millis, far, level);
    }

    double decorateMillis() {
        return this.decorateMillis;
    }

    long farWrites() {
        return this.farWrites;
    }

    int chunks() {
        return this.width * this.depth / 256;
    }

    boolean contains(int x, int z) {
        return x >= this.minX && x < this.minX + this.width && z >= this.minZ && z < this.minZ + this.depth;
    }

    @Nullable
    ProtoChunk chunk(int x, int z) {
        return this.region.get(ChunkPos.asLong(x >> 4, z >> 4));
    }

    BlockState state(int x, int y, int z) {
        ProtoChunk chunk = chunk(x, z);
        if (chunk == null) {
            return AIR;
        }
        int index = chunk.getSectionIndex(y);
        if (index < 0 || index >= chunk.getSectionsCount()) {
            return AIR;
        }
        return chunk.getSection(index).getBlockState(x & 15, y & 15, z & 15);
    }

    Holder<Biome> biome(int x, int y, int z) {
        return chunk(x, z).getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
    }

    Column column(int x, int z) {
        ProtoChunk chunk = chunk(x, z);
        LevelChunkSection[] sections = chunk.getSections();
        int minY = chunk.getMinBuildHeight();
        int fluidTop = GeneratorProbe.NONE;
        for (int s = sections.length - 1; s >= 0; s--) {
            LevelChunkSection section = sections[s];
            if (section.hasOnlyAir()) {
                continue;
            }
            for (int dy = 15; dy >= 0; dy--) {
                BlockState state = section.getBlockState(x & 15, dy, z & 15);
                if (state.isAir()) {
                    continue;
                }
                boolean plant = plant(state);
                if (state.liquid() || plant && !state.getFluidState().isEmpty()) {
                    if (fluidTop == GeneratorProbe.NONE) {
                        fluidTop = minY + s * 16 + dy;
                    }
                    continue;
                }
                if (plant) {
                    continue;
                }
                return new Column(minY + s * 16 + dy, fluidTop, state);
            }
        }
        return new Column(GeneratorProbe.NONE, fluidTop, AIR);
    }

    Column[] columns() {
        Column[] columns = new Column[this.width * this.depth];
        Parallel.forEachRow(this.depth, z -> {
            for (int x = 0; x < this.width; x++) {
                columns[z * this.width + x] = column(this.minX + x, this.minZ + z);
            }
        }, Parallel.Progress.NONE);
        return columns;
    }

    int count(Matches matches) {
        int[] rows = new int[this.depth];
        Parallel.forEachRow(this.depth, z -> {
            int found = 0;
            for (int x = 0; x < this.width; x++) {
                ProtoChunk chunk = chunk(this.minX + x, this.minZ + z);
                LevelChunkSection[] sections = chunk.getSections();
                for (int s = 0; s < sections.length; s++) {
                    if (sections[s].hasOnlyAir()) {
                        continue;
                    }
                    for (int dy = 0; dy < 16; dy++) {
                        BlockState state = sections[s].getBlockState(x & 15, dy, z & 15);
                        if (!state.isAir() && matches.at(chunk.getMinBuildHeight() + s * 16 + dy, state)) {
                            found++;
                        }
                    }
                }
            }
            rows[z] = found;
        }, Parallel.Progress.NONE);
        int sum = 0;
        for (int row : rows) {
            sum += row;
        }
        return sum;
    }

    Map<String, LongArrayList> unstable() {
        Map<String, LongArrayList> found = new ConcurrentHashMap<>();
        if (this.level == null) {
            return found;
        }
        Parallel.forEachRow(this.depth, z -> {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int x = 0; x < this.width; x++) {
                int blockX = this.minX + x;
                int blockZ = this.minZ + z;
                ProtoChunk chunk = chunk(blockX, blockZ);
                LevelChunkSection[] sections = chunk.getSections();
                for (int s = 0; s < sections.length; s++) {
                    if (sections[s].hasOnlyAir()) {
                        continue;
                    }
                    for (int dy = 0; dy < 16; dy++) {
                        BlockState state = sections[s].getBlockState(x & 15, dy, z & 15);
                        if (state.isAir()) {
                            continue;
                        }
                        int y = chunk.getMinBuildHeight() + s * 16 + dy;
                        String problem = problem(state, pos, blockX, y, blockZ);
                        if (problem != null) {
                            LongArrayList spots = found.computeIfAbsent(problem, key -> new LongArrayList());
                            synchronized (spots) {
                                spots.add(BlockPos.asLong(blockX, y, blockZ));
                            }
                        }
                    }
                }
            }
        }, Parallel.Progress.NONE);
        return found;
    }

    String describe(String problem, LongArrayList spots) {
        int[] heights = spots.longStream().mapToInt(BlockPos::getY).sorted().toArray();
        StringBuilder out = new StringBuilder(problem).append(' ').append(heights.length).append(" (y ").append(heights[0]).append(" / ")
                .append(heights[heights.length / 2]).append(" / ").append(heights[heights.length - 1]);
        long[] sorted = spots.toLongArray();
        Arrays.sort(sorted);
        for (int i = 0; i < Math.min(3, sorted.length); i++) {
            BlockPos at = BlockPos.of(sorted[(2 * i + 1) * sorted.length / 6]);
            out.append("; ").append(at.getX()).append(' ').append(at.getY()).append(' ').append(at.getZ()).append(" on ").append(id(at.below()));
            if (problem.startsWith("flowing")) {
                out.append(" beside");
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    out.append(' ').append(id(at.relative(side)));
                }
            }
        }
        return out.append(')').toString();
    }

    private String id(BlockPos at) {
        return BuiltInRegistries.BLOCK.getKey(state(at.getX(), at.getY(), at.getZ()).getBlock()).getPath();
    }

    @Nullable
    private String problem(BlockState state, BlockPos.MutableBlockPos pos, int x, int y, int z) {
        if (!state.canSurvive(this.level, pos.set(x, y, z))) {
            return "unsupported " + BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        }
        if (state.getBlock() instanceof FallingBlock && y > this.level.getMinBuildHeight() && FallingBlock.isFree(state(x, y - 1, z))) {
            return "falling " + BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        }
        if (state.getBlock() instanceof LiquidBlock && state.getFluidState().isSource()
                && (state(x, y - 1, z).isAir() || state(x + 1, y, z).isAir() || state(x - 1, y, z).isAir() || state(x, y, z + 1).isAir() || state(x, y, z - 1).isAir())) {
            return "flowing " + BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        }
        return null;
    }

    static boolean plant(BlockState state) {
        return state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(Blocks.CACTUS) || state.is(Blocks.SUGAR_CANE) || state.is(Blocks.LILY_PAD)
                || state.is(Blocks.COCOA) || state.is(Blocks.BIG_DRIPLEAF) || state.is(Blocks.BIG_DRIPLEAF_STEM) || state.is(Blocks.SMALL_DRIPLEAF)
                || state.is(Blocks.AZALEA) || state.is(Blocks.FLOWERING_AZALEA) || state.is(Blocks.MOSS_CARPET) || state.is(Blocks.MELON)
                || state.is(Blocks.PUMPKIN) || state.is(Blocks.BAMBOO) || state.is(Blocks.BAMBOO_SAPLING) || state.is(BlockTags.FLOWERS)
                || state.is(Blocks.BEE_NEST) || state.is(BlockTags.WART_BLOCKS) || state.is(Blocks.SHROOMLIGHT) || state.canBeReplaced();
    }
}

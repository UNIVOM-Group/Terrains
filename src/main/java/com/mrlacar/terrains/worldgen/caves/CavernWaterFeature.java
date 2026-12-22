package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CavernWaterFeature extends Feature<NoneFeatureConfiguration> {
    public static final int POOL_DEPTH = 3;
    public static final double FALL_WIDTH = 1.2;
    private static final int ROOF_SEARCH = 32;
    public static final double STREAM_WIDTH = 1.3;
    public static final double BANK = 1.6;
    public static final int STREAM_DEPTH = 2;
    public static final int TRENCH_MAX = 6;
    public static final int RAISE_MAX = 2;
    public static final int NO_FLOOR = Integer.MIN_VALUE;
    private static final int RIM_SAMPLES = 16;
    private static final double STREAM_STEP = 3.0;
    private static final double TAU = Math.PI * 2;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState FALLING = Fluids.FLOWING_WATER.getFlowing(8, true).createLegacyBlock();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final Map<CaveCaverns.Plan, Layout> LAYOUTS = new ConcurrentHashMap<>();
    private static final int LAYOUTS_KEPT = 256;

    public record Stream(int from, int to, double[] xs, double[] zs) {
        public double distance(double px, double pz) {
            double best = Double.MAX_VALUE;
            for (int i = 0; i + 1 < xs.length; i++) {
                double ax = xs[i];
                double az = zs[i];
                double bx = xs[i + 1] - ax;
                double bz = zs[i + 1] - az;
                double length = bx * bx + bz * bz;
                double t = length <= 0 ? 0 : Mth.clamp(((px - ax) * bx + (pz - az) * bz) / length, 0, 1);
                double dx = px - (ax + t * bx);
                double dz = pz - (az + t * bz);
                best = Math.min(best, dx * dx + dz * dz);
            }
            return Math.sqrt(best);
        }
    }

    public record Layout(List<CaveCaverns.Pool> pools, int[] levels, List<Stream> streams, int[] streamLevels) {
        public int poolAt(double px, double pz) {
            for (int i = 0; i < pools.size(); i++) {
                if (pools.get(i).edge(px, pz) < 0) {
                    return i;
                }
            }
            return -1;
        }
    }

    public CavernWaterFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        if (!(context.chunkGenerator() instanceof NoiseBasedChunkGenerator generator)) {
            return false;
        }
        CaveCaverns caverns = TerrainOpenings.world(generator, level.registryAccess(), RandomStateSource.of(level)).caverns();
        if (caverns == null) {
            return false;
        }
        ChunkPos pos = new ChunkPos(context.origin());
        ChunkAccess chunk = level.getChunk(pos.x, pos.z);
        boolean placed = false;
        for (CaveCaverns.Plan plan : caverns.near(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ())) {
            if (plan.dry() && plan.lake() == null && !plan.pools().isEmpty()) {
                placed |= apply(chunk, caverns, plan, layoutFor(caverns, plan));
            }
        }
        return placed;
    }

    public static int floorAt(CaveCaverns caverns, CaveCaverns.Plan plan, double x, double z, int[] buffer) {
        int count = caverns.spans(plan, Mth.floor(x), Mth.floor(z), CaveCaverns.NO_GROUND, buffer);
        return count == 0 ? NO_FLOOR : buffer[1] - 1;
    }

    public static Layout layoutFor(CaveCaverns caverns, CaveCaverns.Plan plan) {
        Layout layout = LAYOUTS.get(plan);
        if (layout == null) {
            layout = layout(caverns, plan);
            if (LAYOUTS.size() >= LAYOUTS_KEPT) {
                LAYOUTS.clear();
            }
            LAYOUTS.put(plan, layout);
        }
        return layout;
    }

    public static Layout layout(CaveCaverns caverns, CaveCaverns.Plan plan) {
        List<CaveCaverns.Pool> pools = plan.pools();
        int n = pools.size();
        int[] levels = new int[n];
        int[] buffer = new int[4];
        for (int i = 0; i < n; i++) {
            CaveCaverns.Pool pool = pools.get(i);
            int lowest = Integer.MAX_VALUE;
            for (int k = 0; k < RIM_SAMPLES; k++) {
                double angle = TAU * k / RIM_SAMPLES;
                double reach = pool.outline(angle) + 1;
                int floor = floorAt(caverns, plan, pool.x() + Math.cos(angle) * reach, pool.z() + Math.sin(angle) * reach, buffer);
                if (floor != NO_FLOOR) {
                    lowest = Math.min(lowest, floor);
                }
            }
            if (lowest == Integer.MAX_VALUE) {
                lowest = floorAt(caverns, plan, pool.x(), pool.z(), buffer);
            }
            levels[i] = lowest;
        }
        int[] group = new int[n];
        for (int i = 0; i < n; i++) {
            group[i] = i;
        }
        List<Stream> streams = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            CaveCaverns.Pool from = pools.get(i);
            if (!from.fall() || levels[i] == NO_FLOOR) {
                continue;
            }
            int nearest = -1;
            double best = Double.MAX_VALUE;
            for (int j = 0; j < n; j++) {
                if (j == i || levels[j] == NO_FLOOR || root(group, j) == root(group, i)) {
                    continue;
                }
                double d = Math.hypot(pools.get(j).x() - from.x(), pools.get(j).z() - from.z());
                if (d < best) {
                    best = d;
                    nearest = j;
                }
            }
            if (nearest < 0) {
                continue;
            }
            CaveCaverns.Pool to = pools.get(nearest);
            Stream stream = path(from, to, i, nearest);
            int level = Math.min(levels[root(group, i)], levels[root(group, nearest)]);
            boolean fits = true;
            for (int k = 0; k < stream.xs().length && fits; k++) {
                int floor = floorAt(caverns, plan, stream.xs()[k], stream.zs()[k], buffer);
                fits = floor != NO_FLOOR && floor - level <= TRENCH_MAX && level - floor <= RAISE_MAX;
            }
            if (!fits) {
                continue;
            }
            int a = root(group, i);
            int b = root(group, nearest);
            group[a] = b;
            levels[b] = level;
            streams.add(stream);
        }
        for (int i = 0; i < n; i++) {
            levels[i] = levels[root(group, i)];
        }
        int[] streamLevels = new int[streams.size()];
        for (int s = 0; s < streams.size(); s++) {
            streamLevels[s] = levels[streams.get(s).from()];
        }
        return new Layout(pools, levels, List.copyOf(streams), streamLevels);
    }

    private static int root(int[] group, int i) {
        while (group[i] != i) {
            i = group[i];
        }
        return i;
    }

    private static Stream path(CaveCaverns.Pool from, CaveCaverns.Pool to, int a, int b) {
        double dx = to.x() - from.x();
        double dz = to.z() - from.z();
        double length = Math.hypot(dx, dz);
        int steps = Math.max(2, Mth.ceil(length / STREAM_STEP));
        double nx = -dz / Math.max(1.0e-6, length);
        double nz = dx / Math.max(1.0e-6, length);
        double amplitude = Math.min(6.0, 0.12 * length) * (Math.sin(from.phase() * 3.1) >= 0 ? 1 : -1);
        double waves = 1 + Math.floor(length / 45.0);
        double[] xs = new double[steps + 1];
        double[] zs = new double[steps + 1];
        for (int k = 0; k <= steps; k++) {
            double t = (double) k / steps;
            double side = amplitude * Math.sin(Math.PI * t) * Math.sin(Math.PI * waves * t + from.phase());
            xs[k] = from.x() + dx * t + nx * side;
            zs[k] = from.z() + dz * t + nz * side;
        }
        return new Stream(a, b, xs, zs);
    }

    static boolean apply(ChunkAccess chunk, CaveCaverns caverns, CaveCaverns.Plan plan, Layout layout) {
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        double reach = 0;
        for (CaveCaverns.Pool pool : layout.pools()) {
            if (Math.abs(pool.x() - (minX + 8)) < pool.reach() + BANK + 9 && Math.abs(pool.z() - (minZ + 8)) < pool.reach() + BANK + 9) {
                reach = 1;
            }
        }
        for (Stream stream : layout.streams()) {
            for (int k = 0; k < stream.xs().length && reach == 0; k++) {
                if (Math.abs(stream.xs()[k] - (minX + 8)) < STREAM_WIDTH + BANK + 9 && Math.abs(stream.zs()[k] - (minZ + 8)) < STREAM_WIDTH + BANK + 9) {
                    reach = 1;
                }
            }
        }
        if (reach == 0) {
            return false;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int[] buffer = new int[4];
        boolean placed = false;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = minX + x;
                int blockZ = minZ + z;
                int count = caverns.spans(plan, blockX, blockZ, CaveCaverns.NO_GROUND, buffer);
                if (count == 0) {
                    continue;
                }
                int top = buffer[0];
                int floor = buffer[1] - 1;
                double px = blockX + 0.5;
                double pz = blockZ + 0.5;
                int inside = layout.poolAt(px, pz);
                if (inside >= 0) {
                    CaveCaverns.Pool pool = layout.pools().get(inside);
                    int level = layout.levels()[inside];
                    double depthShare = Mth.clamp(-pool.edge(px, pz) / Math.max(1.0, 0.5 * pool.radius()), 0, 1);
                    int depth = 1 + (int) Math.round((POOL_DEPTH - 1) * depthShare);
                    water(chunk, at, blockX, blockZ, level, depth, floor, depthShare > 0.4 ? CLAY : SAND);
                    if (pool.fall() && Math.hypot(px - pool.x(), pz - pool.z()) <= FALL_WIDTH) {
                        int source = roof(chunk, at, blockX, top + 1, blockZ);
                        if (source > top) {
                            set(chunk, at, blockX, source, blockZ, WATER);
                            for (int y = source - 1; y > level; y--) {
                                set(chunk, at, blockX, y, blockZ, FALLING);
                            }
                        }
                    }
                    placed = true;
                    continue;
                }
                int stream = -1;
                double nearest = Double.MAX_VALUE;
                for (int s = 0; s < layout.streams().size(); s++) {
                    double d = layout.streams().get(s).distance(px, pz);
                    if (d < nearest) {
                        nearest = d;
                        stream = s;
                    }
                }
                if (stream >= 0 && nearest < STREAM_WIDTH) {
                    water(chunk, at, blockX, blockZ, layout.streamLevels()[stream], STREAM_DEPTH, floor, GRAVEL);
                    placed = true;
                    continue;
                }
                int bankLevel = Integer.MIN_VALUE;
                for (int i = 0; i < layout.pools().size(); i++) {
                    if (layout.pools().get(i).edge(px, pz) < BANK) {
                        bankLevel = Math.max(bankLevel, layout.levels()[i]);
                    }
                }
                if (stream >= 0 && nearest < STREAM_WIDTH + BANK) {
                    bankLevel = Math.max(bankLevel, layout.streamLevels()[stream]);
                }
                if (bankLevel != Integer.MIN_VALUE) {
                    for (int y = bankLevel - POOL_DEPTH - 1; y <= bankLevel; y++) {
                        if (y > floor) {
                            set(chunk, at, blockX, y, blockZ, MUD);
                        } else {
                            patch(chunk, at, blockX, y, blockZ, MUD);
                        }
                    }
                    placed = true;
                }
            }
        }
        return placed;
    }

    private static void water(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int z, int level, int depth, int floor, BlockState bed) {
        int bottom = Math.min(level - depth + 1, floor + 1);
        for (int y = bottom - 3; y < bottom - 1; y++) {
            patch(chunk, at, x, y, z, MUD);
        }
        set(chunk, at, x, bottom - 1, z, bed);
        for (int y = bottom; y <= level; y++) {
            set(chunk, at, x, y, z, WATER);
        }
        for (int y = level + 1; y <= floor; y++) {
            set(chunk, at, x, y, z, AIR);
        }
    }

    private static void set(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int y, int z, BlockState state) {
        if (y >= chunk.getMinBuildHeight() && y < chunk.getMaxBuildHeight()) {
            chunk.setBlockState(at.set(x, y, z), state, false);
        }
    }

    private static int roof(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int from, int z) {
        int to = Math.min(from + ROOF_SEARCH, chunk.getMaxBuildHeight() - 1);
        for (int y = from; y <= to; y++) {
            BlockState state = chunk.getBlockState(at.set(x, y, z));
            if (state.isSolid()) {
                return y;
            }
            if (!state.isAir()) {
                return Integer.MIN_VALUE;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static void patch(ChunkAccess chunk, BlockPos.MutableBlockPos at, int x, int y, int z, BlockState state) {
        if (y >= chunk.getMinBuildHeight() && y < chunk.getMaxBuildHeight()) {
            BlockState old = chunk.getBlockState(at.set(x, y, z));
            if (old.isAir() || !old.getFluidState().isEmpty() || old.canBeReplaced()) {
                chunk.setBlockState(at, state, false);
            }
        }
    }
}

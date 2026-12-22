package com.mrlacar.terrains.worldgen.volcano;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.feature.LoosePlants;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.material.Fluids;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class VolcanoFeature extends Feature<NoneFeatureConfiguration> {
    private static final BlockState MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState BASALT = Blocks.BASALT.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState ASH = GroundBlocks.ASH;
    private static final BlockState PUMICE = GroundBlocks.PUMICE;
    private static final BlockState CRUST = GroundBlocks.LAVA_CRUST;
    private static final BlockState LAVA = Blocks.LAVA.defaultBlockState();

    private static final double ASH_UNTIL = 0.45;
    private static final double ASH_THINNING = 0.12;
    private static final int COVER_DEPTH = 3;
    private static final int UNDER_LAKE = 6;
    private static final double CRUST_FROM = 0.28;
    private static final double CRUST_CRACKS = 0.34;
    private static final double GLOW_FROM = 0.22;
    private static final double VENT_CLEAR = 2;
    private static final double BREACH_COVER = 2.5;
    public static final double TROUGH_HALF = 1.5;
    public static final double BANK_OUT = 3.5;
    public static final int BANK_RISE = 2;
    public static final int DIG_LIMIT = 8;
    public static final int SEAL = 2;
    public static final int SOURCE_STEP = 4;
    public static final double LAVA_STOP_BEFORE_END = 0.08;
    public static final double LAVA_STOP_PAST_ASH = 0.1;
    public static final double TOE_LENGTH = 3.5;
    public static final double TOE_HALF_WIDTH = 7.0;
    public static final double TOE_CORE = 4.5;
    public static final int TOE_HEIGHT = 3;
    public static final int LAKE_EDGE = 4;
    public static final int LAKE_EDGE_DEPTH = 3;
    private static final double STREAM_BEYOND_RIM = 4;
    private static final int TROUGHS_KEPT = 64;
    private static final Map<TroughKey, Trough> TROUGHS = new ConcurrentHashMap<>();

    private record TroughKey(VolcanoField field, int x, int z) {
    }

    public record Trough(int first, int lastLava, int[] floors) {
        public int floorAt(int r) {
            return floors[Mth.clamp(r - first, 0, floors.length - 1)];
        }
    }

    public VolcanoFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomState randomState = RandomStateSource.of(level);
        VolcanoField field = VolcanoField.find(randomState.getOrCreateNoise(VolcanoField.NOISE));
        if (field == null) {
            return false;
        }
        ChunkPos chunk = new ChunkPos(context.origin());
        ChunkAccess access = level.getChunk(chunk.x, chunk.z);
        LoosePlants plants = LoosePlants.on(access);
        Volcano volcano = apply(access, field);
        if (volcano == null) {
            return false;
        }
        plants.clear(level);
        streams(level, volcano, chunk);
        return true;
    }

    @Nullable
    public static Volcano apply(ChunkAccess access, VolcanoField field) {
        ChunkPos chunk = access.getPos();
        NormalNoise noise = field.noise();
        Volcano volcano = field.volcanoInCell(Math.floorDiv(chunk.getMinBlockX(), VolcanoField.CELL), Math.floorDiv(chunk.getMinBlockZ(), VolcanoField.CELL));
        if (noise == null || volcano == null || !reaches(volcano, chunk)) {
            return null;
        }
        RandomSource random = RandomSource.create(volcano.seed() ^ chunk.toLong());
        cover(access, volcano, noise, chunk, random);
        lavaLake(access, volcano, noise, chunk);
        VolcanoPlumbing.fill(access, volcano, noise);
        innerConeLava(access, volcano, chunk);
        breachLava(access, volcano, field, noise, chunk);
        VolcanoTerraces.build(access, volcano, volcano.pools(field), noise);
        return volcano;
    }

    private static boolean reaches(Volcano volcano, ChunkPos chunk) {
        double nearestX = Mth.clamp(volcano.x(), chunk.getMinBlockX(), chunk.getMaxBlockX());
        double nearestZ = Mth.clamp(volcano.z(), chunk.getMinBlockZ(), chunk.getMaxBlockZ());
        double dx = nearestX - volcano.x();
        double dz = nearestZ - volcano.z();
        double outer = volcano.outerRadius();
        return dx * dx + dz * dz < outer * outer;
    }

    private static void cover(ChunkAccess access, Volcano volcano, NormalNoise noise, ChunkPos chunk, RandomSource random) {
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = chunk.getMinBlockX() + x;
                int blockZ = chunk.getMinBlockZ() + z;
                double dx = blockX - volcano.x();
                double dz = blockZ - volcano.z();
                double t = volcano.flankPosition(dx, dz);
                BlockState cover;
                if (t < 0) {
                    double n = noise.getValue(blockX * 3.0, 40.0, blockZ * 3.0);
                    if (access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) < volcano.lavaTop()) {
                        cover = n > 0.1 ? MAGMA : BASALT;
                    } else {
                        cover = n > 0.3 ? MAGMA : n > 0.12 ? CRUST : n < -0.25 ? BASALT : BLACKSTONE;
                    }
                } else if (volcano.inBreach(dx, dz, BREACH_COVER)) {
                    cover = noise.getValue(blockX * 3.0, 60.0, blockZ * 3.0) > 0.2 ? BLACKSTONE : BASALT;
                } else {
                    int lobe = volcano.lobeAt(dx, dz, t);
                    int cone = lobe >= 0 ? -1 : volcano.coneAt(dx, dz);
                    if (lobe >= 0) {
                        cover = lobe % 2 == 0 ? BLACKSTONE : BASALT;
                    } else if (cone >= 0) {
                        Volcano.Cone c = volcano.cones().get(cone);
                        double ex = dx - c.dx();
                        double ez = dz - c.dz();
                        double n = noise.getValue(blockX * 3.0, 160.0, blockZ * 3.0);
                        if (ex * ex + ez * ez < (c.craterRadius() + 1) * (c.craterRadius() + 1)) {
                            cover = n > 0.2 ? MAGMA : n > -0.12 ? CRUST : BLACKSTONE;
                        } else {
                            cover = n > 0.15 ? BASALT : n < -0.3 ? ASH : BLACKSTONE;
                        }
                    } else if (t <= ASH_UNTIL) {
                        double thinning = (ASH_UNTIL - t) / ASH_THINNING;
                        if (thinning < 1 && random.nextDouble() > thinning) {
                            continue;
                        }
                        double n = noise.getValue(blockX * 2.0, 80.0, blockZ * 2.0);
                        cover = n > 0.5 ? PUMICE : n > -0.16 ? ASH : TUFF;
                    } else {
                        continue;
                    }
                }
                int top = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                for (int y = top; y > top - COVER_DEPTH && y >= access.getMinBuildHeight(); y--) {
                    LevelChunkSection section = access.getSection(access.getSectionIndex(y));
                    BlockState state = section.getBlockState(x, y & 15, z);
                    if (!state.isAir() && state.getFluidState().isEmpty()) {
                        section.setBlockState(x, y & 15, z, cover == CRUST && y < top ? BLACKSTONE : cover);
                    }
                }
            }
        }
    }

    private static void lavaLake(ChunkAccess access, Volcano volcano, NormalNoise noise, ChunkPos chunk) {
        int lavaTop = Math.min(volcano.lavaTop(), access.getMaxBuildHeight() - 1);
        int floorTop = volcano.floorTop();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double reach = volcano.maxCraterRadius();
        double[] vent = VolcanoPlumbing.centre(volcano, lavaTop);
        double clear = volcano.plumbing().conduitRadius() * VolcanoPlumbing.WIDEST + VENT_CLEAR;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = chunk.getMinBlockX() + x;
                int blockZ = chunk.getMinBlockZ() + z;
                double dx = blockX - volcano.x();
                double dz = blockZ - volcano.z();
                if (dx * dx + dz * dz > reach * reach || volcano.flankPosition(dx, dz) >= 0) {
                    continue;
                }
                int top = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                if (top >= lavaTop) {
                    continue;
                }
                for (int y = top + 1; y <= lavaTop; y++) {
                    pos.set(blockX, y, blockZ);
                    BlockState state = access.getBlockState(pos);
                    if (state.isAir() || !state.getFluidState().isEmpty()) {
                        access.setBlockState(pos, y > floorTop ? LAVA : BASALT, false);
                    }
                }
                double vx = dx - vent[0];
                double vz = dz - vent[1];
                if (lavaTop - top >= 2 && vx * vx + vz * vz > clear * clear) {
                    double n = noise.getValue(blockX * 4.0, 520.0, blockZ * 4.0);
                    if (n > CRUST_FROM) {
                        access.setBlockState(pos.set(blockX, lavaTop, blockZ), n < CRUST_CRACKS ? MAGMA : CRUST, false);
                    }
                }
                if (volcano.breach() != null && volcano.inBreach(dx, dz, 0)
                        && Math.sqrt(dx * dx + dz * dz) > volcano.craterRadiusAt(Math.atan2(dz, dx)) - LAKE_EDGE) {
                    for (int y = Math.max(top + 1, lavaTop - LAKE_EDGE_DEPTH); y <= lavaTop; y++) {
                        pos.set(blockX, y, blockZ);
                        if (access.getBlockState(pos).is(Blocks.LAVA)) {
                            access.markPosForPostprocessing(pos);
                        }
                    }
                }
                for (int y = top; y > top - UNDER_LAKE && y > access.getMinBuildHeight(); y--) {
                    pos.set(blockX, y, blockZ);
                    BlockState state = access.getBlockState(pos);
                    if (state.isAir() || !state.getFluidState().isEmpty() && !state.is(Blocks.LAVA)) {
                        access.setBlockState(pos, BASALT, false);
                    }
                }
            }
        }
    }

    private static void innerConeLava(ChunkAccess access, Volcano volcano, ChunkPos chunk) {
        Volcano.Cone cone = volcano.innerCone();
        if (cone == null) {
            return;
        }
        double rim = cone.height() * Math.pow(1 - cone.craterRadius() / cone.radius(), 1.2);
        int level = Mth.floor(TerrainShape.surfaceFor(volcano.baseY() + volcano.height() - volcano.craterDepth()
                + rim - cone.craterDepth() + 1.2));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = chunk.getMinBlockX() + x;
                int blockZ = chunk.getMinBlockZ() + z;
                double ex = blockX - volcano.x() - cone.dx();
                double ez = blockZ - volcano.z() - cone.dz();
                if (ex * ex + ez * ez > cone.craterRadius() * cone.craterRadius()) {
                    continue;
                }
                int top = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                for (int y = top + 1; y <= level; y++) {
                    pos.set(blockX, y, blockZ);
                    if (access.getBlockState(pos).isAir()) {
                        access.setBlockState(pos, LAVA, false);
                    }
                }
            }
        }
    }

    public static double lavaStop(Volcano.Breach breach) {
        return Math.min(breach.end() - LAVA_STOP_BEFORE_END, ASH_UNTIL + LAVA_STOP_PAST_ASH);
    }

    public static double breachOffset(Volcano volcano, double dx, double dz) {
        double r = Math.sqrt(dx * dx + dz * dz);
        return Math.abs(Mth.wrapDegrees(Math.toDegrees(Math.atan2(dz, dx) - volcano.breach().angle())) * Mth.DEG_TO_RAD * r);
    }

    public static double pastStop(Volcano volcano, double dx, double dz) {
        double angle = Math.atan2(dz, dx);
        double flank = volcano.radiusAt(angle) - volcano.craterRadiusAt(angle);
        return (volcano.flankPosition(dx, dz) - lavaStop(volcano.breach())) * flank;
    }

    public static Trough trough(VolcanoField field, Volcano volcano) {
        TroughKey key = new TroughKey(field, volcano.x(), volcano.z());
        Trough trough = TROUGHS.get(key);
        if (trough == null) {
            Volcano.Breach breach = volcano.breach();
            double angle = breach.angle();
            double rc = volcano.craterRadiusAt(angle);
            double flank = volcano.radiusAt(angle) - rc;
            int first = Mth.ceil(rc + 0.01 * flank);
            int lastLava = Mth.floor(rc + lavaStop(breach) * flank) - 1;
            int[] floors = new int[Math.max(1, lastLava + Mth.ceil(TOE_LENGTH) + 3 - first)];
            int lowest = Integer.MAX_VALUE;
            for (int i = 0; i < floors.length; i++) {
                double r = first + i + 0.5;
                lowest = Math.min(lowest, Mth.floor(field.surfaceAt(volcano, r * Math.cos(angle), r * Math.sin(angle))) - 1);
                floors[i] = lowest;
            }
            trough = new Trough(first, lastLava, floors);
            if (TROUGHS.size() >= TROUGHS_KEPT) {
                TROUGHS.clear();
            }
            TROUGHS.put(key, trough);
        }
        return trough;
    }

    private static void breachLava(ChunkAccess access, Volcano volcano, VolcanoField field, NormalNoise noise, ChunkPos chunk) {
        if (volcano.breach() == null) {
            return;
        }
        Trough trough = null;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = chunk.getMinBlockX() + x;
                int blockZ = chunk.getMinBlockZ() + z;
                double dx = blockX + 0.5 - volcano.x();
                double dz = blockZ + 0.5 - volcano.z();
                if (volcano.flankPosition(dx, dz) <= 0.01 || !volcano.inBreach(dx, dz, TOE_HALF_WIDTH - Volcano.NOTCH_HALF_WIDTH)) {
                    continue;
                }
                double off = breachOffset(volcano, dx, dz);
                double past = pastStop(volcano, dx, dz);
                if (past < 0 && off > BANK_OUT || past >= TOE_LENGTH || off > TOE_HALF_WIDTH) {
                    continue;
                }
                if (trough == null) {
                    trough = trough(field, volcano);
                }
                int top = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                int r = Mth.floor(Math.sqrt(dx * dx + dz * dz));
                if (past >= 0) {
                    int height = trough.floorAt(trough.lastLava()) + TOE_HEIGHT - (off <= TOE_CORE ? 0 : 1) + (noise.getValue(blockX * 3.0, 700.0, blockZ * 3.0) > 0.4 ? 1 : 0);
                    raise(access, noise, pos, blockX, blockZ, top, height, true);
                    continue;
                }
                int floor = trough.floorAt(r);
                if (off > TROUGH_HALF) {
                    raise(access, noise, pos, blockX, blockZ, top, trough.floorAt(r - 1) + BANK_RISE, false);
                    continue;
                }
                if (top > floor && top - floor <= DIG_LIMIT) {
                    for (int y = top; y > floor; y--) {
                        access.setBlockState(pos.set(blockX, y, blockZ), Blocks.AIR.defaultBlockState(), false);
                    }
                } else if (top < floor) {
                    raise(access, noise, pos, blockX, blockZ, top, floor, false);
                }
                if (top - floor > DIG_LIMIT) {
                    continue;
                }
                access.setBlockState(pos.set(blockX, floor, blockZ), BASALT, false);
                for (int y = floor - 1; y >= floor - SEAL; y--) {
                    BlockState state = access.getBlockState(pos.set(blockX, y, blockZ));
                    if (state.isAir() || !state.getFluidState().isEmpty()) {
                        access.setBlockState(pos, BASALT, false);
                    }
                }
                if (Math.floorMod(r, SOURCE_STEP) == 0) {
                    pos.set(blockX, floor + 1, blockZ);
                    access.setBlockState(pos, LAVA, false);
                    access.markPosForPostprocessing(pos);
                }
            }
        }
    }

    private static void raise(ChunkAccess access, NormalNoise noise, BlockPos.MutableBlockPos pos, int blockX, int blockZ, int top, int height, boolean glowing) {
        for (int y = top + 1; y <= height; y++) {
            pos.set(blockX, y, blockZ);
            BlockState state = access.getBlockState(pos);
            if (!state.isAir() && !(state.canBeReplaced() && state.getFluidState().isEmpty())) {
                continue;
            }
            double m = noise.getValue(blockX * 5.0, 740.0 + y * 3.0, blockZ * 5.0);
            access.setBlockState(pos, y == height && m > GLOW_FROM ? glowing && m > 0.4 ? MAGMA : CRUST : m < -0.35 ? BLACKSTONE : BASALT, false);
        }
    }

    private static void streams(WorldGenLevel level, Volcano volcano, ChunkPos chunk) {
        double r = volcano.craterRadius() + STREAM_BEYOND_RIM;
        for (float angle : volcano.streams()) {
            int x = Mth.floor(volcano.x() + 0.5 + r * Math.cos(angle));
            int z = Mth.floor(volcano.z() + 0.5 + r * Math.sin(angle));
            if (x < chunk.getMinBlockX() || x > chunk.getMaxBlockX() || z < chunk.getMinBlockZ() || z > chunk.getMaxBlockZ()) {
                continue;
            }
            BlockPos source = new BlockPos(x, level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z), z);
            if (level.isEmptyBlock(source)) {
                level.setBlock(source.below(), MAGMA, 2);
                level.setBlock(source, LAVA, 2);
                level.scheduleTick(source, Fluids.LAVA, 0);
            }
        }
    }
}

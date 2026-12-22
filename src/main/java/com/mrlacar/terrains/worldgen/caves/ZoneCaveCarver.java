package com.mrlacar.terrains.worldgen.caves;

import com.mrlacar.terrains.mixin.CanyonWorldCarverInvoker;
import com.mrlacar.terrains.mixin.CarvingMaskAccessor;
import com.mrlacar.terrains.mixin.CaveCarverConfigurationAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.util.valueproviders.FloatProvider;
import net.minecraft.util.valueproviders.UniformFloat;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.carver.CanyonCarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.CaveCarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CaveWorldCarver;
import net.minecraft.world.level.levelgen.carver.WorldCarver;

import org.apache.commons.lang3.mutable.MutableBoolean;

import javax.annotation.Nullable;
import java.util.function.Function;
import java.util.function.IntFunction;

public final class ZoneCaveCarver extends CaveWorldCarver {
    public static final ZoneCaveCarver INSTANCE = new ZoneCaveCarver();
    private static final BlockState SEAL = Blocks.STONE.defaultBlockState();
    private static final BlockState SEAL_DEEP = Blocks.DEEPSLATE.defaultBlockState();
    public static final int NO_GROUND = Integer.MIN_VALUE;
    public static final int FISSURE_ROOF = 10;

    private static final float FISSURE_THICKNESS_MIN = 0.2f;
    private static final float FISSURE_THICKNESS_MAX = 1.0f;
    private static final float FISSURE_Y_SCALE_MIN = 3.5f;
    private static final float FISSURE_Y_SCALE_MAX = 5.5f;
    private static final float FISSURE_PITCH = 0.1f;
    private static final CanyonCarverConfiguration.CanyonShapeConfiguration FISSURE_SHAPE = new CanyonCarverConfiguration.CanyonShapeConfiguration(
            ConstantFloat.of(1.0f), ConstantFloat.of(0.0f), 2, UniformFloat.of(0.6f, 1.0f), 1.0f, 0.0f);

    private ZoneCaveCarver() {
        super(CaveCarverConfiguration.CODEC);
    }

    public void carveZones(CarvingContext context, CaveCarverConfiguration config, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
                           RandomSource random, Aquifer aquifer, ChunkPos start, CarvingMask mask, IntFunction<CaveShape> shapeAtY,
                           @Nullable int[] ground, @Nullable int[] shapedCeilings) {
        int range = SectionPos.sectionToBlockCoord(getRange() * 2 - 1);
        int systems = random.nextInt(random.nextInt(random.nextInt(getCaveBound()) + 1) + 1);
        FloatProvider floorLevel = ((CaveCarverConfigurationAccessor) config).terrains$floorLevel();
        for (int k = 0; k < systems; k++) {
            double x = start.getBlockX(random.nextInt(16));
            double y = config.y.sample(random, context);
            double z = start.getBlockZ(random.nextInt(16));
            double horizontal = config.horizontalRadiusMultiplier.sample(random);
            double vertical = config.verticalRadiusMultiplier.sample(random);
            double sampledFloor = floorLevel.sample(random);
            CaveShape shape = shapeAtY.apply(Mth.floor(y));
            CarvingMask.Mask previous = ((CarvingMaskAccessor) mask).terrains$additionalMask();
            boolean roofed = shapedCeilings != null && shape != CaveShape.VANILLA;
            if (roofed) {
                mask.setAdditionalMask((mx, my, mz) -> my > shapedCeilings[(mz & 15) << 4 | (mx & 15)] || previous.test(mx, my, mz));
            }
            try {
                carveSystem(context, config, chunk, biomes, random, aquifer, mask, ground, range, x, y, z, horizontal, vertical,
                        sampledFloor, shape);
            } finally {
                if (roofed) {
                    mask.setAdditionalMask(previous);
                }
            }
        }
    }

    private void carveSystem(CarvingContext context, CaveCarverConfiguration config, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
                             RandomSource random, Aquifer aquifer, CarvingMask mask, @Nullable int[] ground, int range,
                             double x, double y, double z, double horizontal, double vertical, double sampledFloor, CaveShape shape) {
        double floor = shape.ownFloor() ? shape.floor() : sampledFloor;
        double roof = shape.roof();
        WorldCarver.CarveSkipChecker skip = (c, rx, ry, rz, by) -> ry <= floor || ry >= roof || rx * rx + ry * ry + rz * rz >= 1.0;
        CaveCarverConfiguration carveConfig = shape.lava()
                ? new RaisedLava(config, Math.max(Mth.floor(y) - shape.lavaDepth(), config.lavaLevel.resolveY(context))) : config;
        int tunnels = 1;
        boolean room = shape.vanillaRooms() ? random.nextInt(4) == 0 : random.nextFloat() < shape.roomChance();
        if (room) {
            double yScale = config.yScale.sample(random);
            float radius = 1.0F + random.nextFloat() * 6.0F;
            createRoom(context, carveConfig, chunk, biomes, aquifer, x, y, z, radius * shape.roomSize(), yScale * shape.roomHeight(), mask, skip);
            tunnels += random.nextInt(4);
        }
        if (shape.tunnels() != 1) {
            tunnels = Math.max(0, Math.round(tunnels * shape.tunnels()));
        }
        for (int p = 0; p < tunnels; p++) {
            float yaw = random.nextFloat() * (float) (Math.PI * 2);
            float pitch = (random.nextFloat() - 0.5F) / 4.0F * shape.pitch();
            float thickness = getThickness(random);
            int length = range - random.nextInt(range / 4);
            if (shape.length() != 1) {
                length = Math.min(range, Math.max(4, Math.round(length * shape.length())));
            }
            tunnel(context, carveConfig, chunk, biomes, random.nextLong(), aquifer, x, y, z, horizontal * shape.width(), vertical * shape.height(),
                    thickness, yaw, pitch, 0, length, getYScale(), mask, skip, shape.wiggle());
        }
        if (shape.fissures() > 0) {
            int fissures = (int) shape.fissures();
            if (random.nextFloat() < shape.fissures() - fissures) {
                fissures++;
            }
            for (int f = 0; f < fissures; f++) {
                fissure(context, carveConfig, chunk, biomes, random, aquifer, x, y, z, range, mask, ground);
            }
        }
    }

    private void fissure(CarvingContext context, CaveCarverConfiguration config, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
                         RandomSource random, Aquifer aquifer, double x, double y, double z, int range, CarvingMask mask, @Nullable int[] ground) {
        float yaw = random.nextFloat() * (float) (Math.PI * 2);
        float pitch = (random.nextFloat() - 0.5F) * FISSURE_PITCH;
        float thickness = Mth.randomBetween(random, FISSURE_THICKNESS_MIN, FISSURE_THICKNESS_MAX);
        double yScale = Mth.randomBetween(random, FISSURE_Y_SCALE_MIN, FISSURE_Y_SCALE_MAX);
        int length = range / 2 + random.nextInt(range / 2);
        long seed = random.nextLong();
        CanyonCarverConfiguration fissureConfig = new CanyonCarverConfiguration(config, ConstantFloat.of(0.0f), FISSURE_SHAPE);
        CarvingMask.Mask previous = ((CarvingMaskAccessor) mask).terrains$additionalMask();
        if (ground != null) {
            mask.setAdditionalMask((mx, my, mz) -> {
                int top = ground[(mz & 15) << 4 | (mx & 15)];
                return top == NO_GROUND || my > top - FISSURE_ROOF || previous.test(mx, my, mz);
            });
        }
        try {
            ((CanyonWorldCarverInvoker) WorldCarver.CANYON).terrains$doCarve(context, fissureConfig, chunk, biomes, seed, aquifer, x, y, z,
                    thickness, yaw, pitch, 0, length, yScale, mask);
        } finally {
            if (ground != null) {
                mask.setAdditionalMask(previous);
            }
        }
    }

    public static CaveCarverConfiguration cavernConfig(CarverConfiguration config) {
        return config instanceof CaveCarverConfiguration cave ? cave : new CaveCarverConfiguration(config.probability, config.y, config.yScale,
                config.lavaLevel, config.debugSettings, config.replaceable, ConstantFloat.of(1.0f), ConstantFloat.of(1.0f), ConstantFloat.of(-1.0f));
    }

    public void carveColumn(CarvingContext context, CaveCarverConfiguration config, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
                            Aquifer aquifer, CarvingMask mask, int x, int z, int top, int bottom, boolean dry) {
        int from = Math.min(top, context.getMinGenY() + context.getGenDepth() - 1 - (chunk.isUpgrading() ? 0 : 7));
        int to = Math.max(bottom, context.getMinGenY() + 2);
        if (from < to) {
            return;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
        MutableBoolean surface = new MutableBoolean(false);
        int blockX = chunk.getPos().getBlockX(x);
        int blockZ = chunk.getPos().getBlockZ(z);
        if (dry) {
            for (int y = from; y >= to; y--) {
                if (!mask.get(x, y, z)) {
                    mask.set(x, y, z);
                    at.set(blockX, y, blockZ);
                    if (canReplaceBlock(config, chunk.getBlockState(at))) {
                        chunk.setBlockState(at, AIR, false);
                    }
                }
            }
            return;
        }
        for (int y = from; y >= to; y--) {
            if (!mask.get(x, y, z)) {
                mask.set(x, y, z);
                at.set(blockX, y, blockZ);
                carveBlock(context, config, chunk, biomes, mask, at, below, aquifer, surface);
            }
        }
    }

    public static void seal(ChunkAccess chunk, int x, int y, int z, boolean solid) {
        if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) {
            return;
        }
        BlockState state = chunk.getSection(chunk.getSectionIndex(y)).getBlockState(x, y & 15, z);
        if (!state.getFluidState().isEmpty() || solid && state.isAir()) {
            chunk.setBlockState(new BlockPos(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z)), y < 0 ? SEAL_DEEP : SEAL, false);
        }
    }

    @Override
    protected boolean carveBlock(CarvingContext context, CaveCarverConfiguration config, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
                                 CarvingMask mask, BlockPos.MutableBlockPos at, BlockPos.MutableBlockPos below, Aquifer aquifer, MutableBoolean surface) {
        boolean outside = config instanceof RaisedLava raised && at.getY() <= raised.level && !raised.covers(chunk, at);
        return super.carveBlock(context, outside ? ((RaisedLava) config).base : config, chunk, biomes, mask, at, below, aquifer, surface);
    }

    private static final class RaisedLava extends CaveCarverConfiguration {
        private final CaveCarverConfiguration base;
        private final int level;
        private long quart = Long.MIN_VALUE;
        private boolean covered;

        private RaisedLava(CaveCarverConfiguration base, int level) {
            super(base.probability, base.y, base.yScale, VerticalAnchor.absolute(level), base.debugSettings, base.replaceable, base.horizontalRadiusMultiplier,
                    base.verticalRadiusMultiplier, ((CaveCarverConfigurationAccessor) base).terrains$floorLevel());
            this.base = base;
            this.level = level;
        }

        private boolean covers(ChunkAccess chunk, BlockPos at) {
            int x = QuartPos.fromBlock(at.getX());
            int y = QuartPos.fromBlock(at.getY());
            int z = QuartPos.fromBlock(at.getZ());
            long here = BlockPos.asLong(x, y, z);
            if (here != this.quart) {
                CaveTable table = CaveTable.get();
                this.quart = here;
                this.covered = chunk.getNoiseBiome(x, y, z).unwrapKey().map(biome -> table.shape(table.index(biome)).lava()).orElse(false);
            }
            return this.covered;
        }
    }

    private void tunnel(CarvingContext context, CaveCarverConfiguration config, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes, long seed,
                        Aquifer aquifer, double x, double y, double z, double horizontal, double vertical, float thickness, float yaw, float pitch,
                        int first, int length, double yScale, CarvingMask mask, WorldCarver.CarveSkipChecker skip, float wiggle) {
        RandomSource random = RandomSource.create(seed);
        int branchAt = random.nextInt(length / 2) + length / 4;
        boolean steep = random.nextInt(6) == 0;
        float yawChange = 0.0F;
        float pitchChange = 0.0F;
        for (int step = first; step < length; step++) {
            double radius = 1.5 + Mth.sin((float) Math.PI * step / length) * thickness;
            double height = radius * yScale;
            float cosPitch = Mth.cos(pitch);
            x += Mth.cos(yaw) * cosPitch;
            y += Mth.sin(pitch);
            z += Mth.sin(yaw) * cosPitch;
            pitch *= steep ? 0.92F : 0.7F;
            pitch += pitchChange * 0.1F;
            yaw += yawChange * 0.1F * wiggle;
            pitchChange *= 0.9F;
            yawChange *= 0.75F;
            pitchChange += (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 2.0F;
            yawChange += (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 4.0F;
            if (step == branchAt && thickness > 1.0F) {
                tunnel(context, config, chunk, biomes, random.nextLong(), aquifer, x, y, z, horizontal, vertical, random.nextFloat() * 0.5F + 0.5F,
                        yaw - (float) (Math.PI / 2), pitch / 3.0F, step, length, 1.0, mask, skip, wiggle);
                tunnel(context, config, chunk, biomes, random.nextLong(), aquifer, x, y, z, horizontal, vertical, random.nextFloat() * 0.5F + 0.5F,
                        yaw + (float) (Math.PI / 2), pitch / 3.0F, step, length, 1.0, mask, skip, wiggle);
                return;
            }
            if (random.nextInt(4) != 0) {
                if (!canReach(chunk.getPos(), x, z, step, length, thickness)) {
                    return;
                }
                carveEllipsoid(context, config, chunk, biomes, aquifer, x, y, z, radius * horizontal, height * vertical, mask, skip);
            }
        }
    }
}

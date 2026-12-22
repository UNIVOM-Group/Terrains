package com.mrlacar.terrains.worldgen.wild;

import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.Arrays;

final class RockMass {
    static final int REACH = 16;
    private static final int SIZE = 2 * REACH + 1;
    private static final int UNKNOWN = Integer.MIN_VALUE;
    private static final int ROUGH_CHANNEL = 140;

    final BlockPos origin;
    final int base;
    private final WorldGenLevel level;
    private final RockBands.Rocks rocks;
    private final NormalNoise noise;
    private final int[] ground = new int[SIZE * SIZE];
    private final int[] lows = new int[SIZE * SIZE];
    private final int[] tops = new int[SIZE * SIZE];
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private final int water;
    private boolean placed;

    private RockMass(WorldGenLevel level, RockBands bands, BlockPos origin, int base, int water) {
        this.water = water;
        this.level = level;
        this.rocks = bands.open(level, origin);
        this.noise = RandomStateSource.of(level).getOrCreateNoise(WildFeatures.NOISE);
        this.origin = origin;
        this.base = base;
        Arrays.fill(this.ground, UNKNOWN);
        Arrays.fill(this.lows, Integer.MAX_VALUE);
        Arrays.fill(this.tops, UNKNOWN);
    }

    @Nullable
    static RockMass on(WorldGenLevel level, RockBands bands, BlockPos origin, double core, int steepest, int water) {
        int base = top(level, origin.getX(), origin.getZ());
        if (!firm(level, origin.getX(), base, origin.getZ(), water)) {
            return null;
        }
        if (WildBlocks.surfaceStructure(level, origin.getX(), origin.getZ(), Math.min(REACH, Mth.ceil(core) + 3))) {
            return null;
        }
        int lowest = base;
        int highest = base;
        for (int ring = 1; ring <= 2; ring++) {
            for (int i = 0; i < 8; i++) {
                double angle = (i + 0.5 * ring) * Mth.TWO_PI / 8;
                double off = core * ring / 2;
                int x = origin.getX() + Mth.floor(Math.cos(angle) * off + 0.5);
                int z = origin.getZ() + Mth.floor(Math.sin(angle) * off + 0.5);
                int top = top(level, x, z);
                if (!firm(level, x, top, z, water)) {
                    return null;
                }
                lowest = Math.min(lowest, top);
                highest = Math.max(highest, top);
            }
        }
        return highest - lowest > steepest ? null : new RockMass(level, bands, origin, (lowest + base) / 2, water);
    }

    private static boolean firm(WorldGenLevel level, int x, int top, int z, int water) {
        BlockState above = level.getBlockState(new BlockPos(x, top + 1, z));
        int deep = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1 - top;
        return WildBlocks.rock(level.getBlockState(new BlockPos(x, top, z))) && deep <= water && (deep > 0 ? above.getFluidState().is(FluidTags.WATER) : above.getFluidState().isEmpty())
                && !above.is(BlockTags.LOGS);
    }

    private boolean submerged(BlockState state) {
        return this.water > 0 && (state.is(Blocks.WATER) || state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT));
    }

    private static int top(WorldGenLevel level, int x, int z) {
        return level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) - 1;
    }

    int ground(int dx, int dz) {
        int i = index(dx, dz);
        if (this.ground[i] == UNKNOWN) {
            this.ground[i] = top(this.level, this.origin.getX() + dx, this.origin.getZ() + dz);
        }
        return this.ground[i];
    }

    double rough(int dx, int dz, double scale, int channel) {
        return WildFeatures.noise(this.noise, this.origin.getX() + dx, this.origin.getZ() + dz, scale, ROUGH_CHANNEL + channel);
    }

    void column(int dx, int dz, int top) {
        for (int y = ground(dx, dz); y <= top; y++) {
            put(dx, y, dz, null);
        }
    }

    void column(int dx, int dz, int top, RandomSource random, BlockStateProvider rock) {
        for (int y = ground(dx, dz); y <= top; y++) {
            put(dx, y, dz, rock.getState(random, this.at.set(this.origin.getX() + dx, y, this.origin.getZ() + dz)));
        }
    }

    void ball(double cx, double cy, double cz, double across, double up) {
        for (int dz = Math.max(-REACH, Mth.ceil(cz - across)); dz <= Math.min(REACH, Mth.floor(cz + across)); dz++) {
            for (int dx = Math.max(-REACH, Mth.ceil(cx - across)); dx <= Math.min(REACH, Mth.floor(cx + across)); dx++) {
                double flat = ((dx - cx) * (dx - cx) + (dz - cz) * (dz - cz)) / (across * across);
                if (flat > 1) {
                    continue;
                }
                double half = up * Math.sqrt(1 - flat);
                for (int y = Mth.ceil(cy - half); y <= Mth.floor(cy + half); y++) {
                    put(dx, y, dz, null);
                }
            }
        }
    }

    void put(int dx, int y, int dz, @Nullable BlockState rock) {
        if (Math.abs(dx) > REACH || Math.abs(dz) > REACH || y < ground(dx, dz) - 1) {
            return;
        }
        int x = this.origin.getX() + dx;
        int z = this.origin.getZ() + dz;
        BlockState old = this.level.getBlockState(this.at.set(x, y, z));
        boolean wet = submerged(old);
        boolean open = WildBlocks.free(old) || old.is(Blocks.CACTUS) || old.is(Blocks.DEAD_BUSH) || wet;
        if (!open && !WildBlocks.rock(old)) {
            return;
        }
        if (open && !wet && !old.isAir()) {
            WildBlocks.clearPlant(this.level, this.at);
        }
        this.level.setBlock(this.at.set(x, y, z), rock == null ? this.rocks.at(x, y, z) : rock, 2);
        int i = index(dx, dz);
        this.lows[i] = Math.min(this.lows[i], y);
        this.tops[i] = Math.max(this.tops[i], y);
        this.placed = true;
    }

    boolean finish(RandomSource random, @Nullable BlockStateProvider cover, double coverShare) {
        for (int dz = -REACH; dz <= REACH; dz++) {
            for (int dx = -REACH; dx <= REACH; dx++) {
                int i = index(dx, dz);
                int x = this.origin.getX() + dx;
                int z = this.origin.getZ() + dz;
                if (this.tops[i] == UNKNOWN) {
                    if (touching(dx, dz)) {
                        WildBlocks.clearLoose(this.level, this.at.set(x, ground(dx, dz) + 1, z));
                    }
                    continue;
                }
                int ground = ground(dx, dz);
                if (this.lows[i] <= this.base + 2) {
                    for (int y = Math.min(this.lows[i] - 1, this.base + 1); y > ground; y--) {
                        put(dx, y, dz, null);
                    }
                }
                int top = this.tops[i];
                if (cover != null && top > ground && random.nextDouble() < coverShare) {
                    this.level.setBlock(this.at.set(x, top, z), cover.getState(random, this.at), 2);
                }
                for (int y = top + 1; submerged(this.level.getBlockState(this.at.set(x, y, z))) && !this.level.getBlockState(this.at).is(Blocks.WATER); y++) {
                    this.level.setBlock(this.at, Blocks.WATER.defaultBlockState(), 2);
                }
                WildBlocks.clearLoose(this.level, this.at.set(x, top + 1, z));
            }
        }
        return this.placed;
    }

    private boolean touching(int dx, int dz) {
        return dx > -REACH && this.tops[index(dx - 1, dz)] != UNKNOWN || dx < REACH && this.tops[index(dx + 1, dz)] != UNKNOWN
                || dz > -REACH && this.tops[index(dx, dz - 1)] != UNKNOWN || dz < REACH && this.tops[index(dx, dz + 1)] != UNKNOWN;
    }

    private static int index(int dx, int dz) {
        return (dz + REACH) * SIZE + dx + REACH;
    }
}

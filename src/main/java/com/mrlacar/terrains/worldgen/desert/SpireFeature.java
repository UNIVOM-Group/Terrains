package com.mrlacar.terrains.worldgen.desert;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

import java.util.Arrays;

public final class SpireFeature extends Feature<NoneFeatureConfiguration> {
    public static final int HEIGHT_MIN = 10;
    public static final int HEIGHT_MAX = 40;
    public static final float RADIUS_MIN = 1.5f;
    public static final float RADIUS_MAX = 4.5f;
    static final int STEEP_MAX = 6;
    static final int STRIPE_PERIOD = 7;
    static final int REACH = 12;
    private static final BlockState SANDSTONE = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState SMOOTH = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private static final BlockState CUT = Blocks.CUT_SANDSTONE.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();

    public SpireFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        int groundY = origin.getY() - 1;
        BlockState ground = level.getBlockState(origin.below());
        if (!ground.is(BlockTags.SAND) && !ground.is(Blocks.SANDSTONE) && !ground.is(Blocks.RED_SANDSTONE) && !ground.is(BlockTags.TERRACOTTA)) {
            return false;
        }
        float u = random.nextFloat();
        int height = HEIGHT_MIN + Math.round((HEIGHT_MAX - HEIGHT_MIN) * u * (float) Math.sqrt(u));
        float baseRadius = Mth.clamp(RADIUS_MIN + (RADIUS_MAX - RADIUS_MIN) * (height - HEIGHT_MIN) / (float) (HEIGHT_MAX - HEIGHT_MIN)
                + (random.nextFloat() - 0.5f), RADIUS_MIN, RADIUS_MAX);
        float topRadius = Math.max(0.6f, baseRadius * (0.15f + 0.2f * random.nextFloat()));
        double lean = height * 0.12 * random.nextFloat();
        double leanAngle = random.nextDouble() * Math.PI * 2;
        boolean cap = random.nextFloat() < 0.3f;
        double waist = random.nextDouble() * Math.PI * 2;
        int stripes = Math.floorMod((origin.getX() >> 6) * 31 + (origin.getZ() >> 6) * 17, STRIPE_PERIOD);
        int footprint = Mth.ceil(baseRadius) + 1;
        int lowest = groundY;
        for (int dz = -footprint; dz <= footprint; dz++) {
            for (int dx = -footprint; dx <= footprint; dx++) {
                if (dx * dx + dz * dz > footprint * footprint) {
                    continue;
                }
                int x = origin.getX() + dx;
                int z = origin.getZ() + dz;
                int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) - 1;
                if (level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1 != top) {
                    return false;
                }
                lowest = Math.min(lowest, top);
            }
        }
        if (groundY - lowest > STEEP_MAX) {
            return false;
        }
        int size = 2 * REACH + 1;
        int[] tops = new int[size * size];
        Arrays.fill(tops, Integer.MIN_VALUE);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = lowest; y <= groundY + height; y++) {
            double t = Mth.clamp((y - groundY) / (double) height, 0, 1);
            double radius = Mth.lerp(Math.pow(t, 0.8), baseRadius, topRadius) * (1 + 0.1 * Math.sin(t * 9 + waist));
            if (cap && t > 0.85) {
                radius = Math.max(radius, topRadius + 1.0);
            }
            double cx = origin.getX() + 0.5 + Math.cos(leanAngle) * lean * t * t;
            double cz = origin.getZ() + 0.5 + Math.sin(leanAngle) * lean * t * t;
            int r = Mth.ceil(radius);
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    int bx = Mth.floor(cx) + dx;
                    int bz = Mth.floor(cz) + dz;
                    double ox = bx + 0.5 - cx;
                    double oz = bz + 0.5 - cz;
                    if (ox * ox + oz * oz > radius * radius) {
                        continue;
                    }
                    int ix = bx - origin.getX() + REACH;
                    int iz = bz - origin.getZ() + REACH;
                    if (ix < 0 || iz < 0 || ix >= size || iz >= size) {
                        continue;
                    }
                    BlockState existing = level.getBlockState(at.set(bx, y, bz));
                    if (!existing.isAir() && !existing.canBeReplaced()) {
                        if (y > groundY) {
                            continue;
                        }
                        tops[iz * size + ix] = Math.max(tops[iz * size + ix], y);
                        continue;
                    }
                    setBlock(level, at, stripe(y, stripes));
                    tops[iz * size + ix] = Math.max(tops[iz * size + ix], y);
                }
            }
        }
        for (int iz = 0; iz < size; iz++) {
            for (int ix = 0; ix < size; ix++) {
                int top = tops[iz * size + ix];
                if (top <= groundY || random.nextFloat() >= 0.6f) {
                    continue;
                }
                int bx = origin.getX() + ix - REACH;
                int bz = origin.getZ() + iz - REACH;
                if (level.getBlockState(at.set(bx, top - 1, bz)).isAir() || !level.getBlockState(at.set(bx, top + 1, bz)).isAir()) {
                    continue;
                }
                setBlock(level, at.set(bx, top, bz), SAND);
            }
        }
        return true;
    }

    private static BlockState stripe(int y, int phase) {
        int k = Math.floorMod(y + phase, STRIPE_PERIOD);
        return k == 0 ? SMOOTH : k == 4 ? CUT : SANDSTONE;
    }
}

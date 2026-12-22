package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public final class CaveMushroomTreeFeature extends Feature<NoneFeatureConfiguration> {
    private static final ResourceKey<Biome> MUSHROOM_CAVES = ResourceKey.create(Registries.BIOME, Terrains.id("mushroom_caves"));
    private static final int MIN_ROOM = 8;
    private static final int LOOK_UP = 16;
    private static final int CAVERN_MARGIN = 8;
    private static final double OPEN_SHARE = 0.86;
    private static final int STRIDE = 2;
    private static final int COLUMNS = 8;
    private static final int SHRINKS = 4;
    private static final double SHRINK = 0.15;
    private static final int TOP = 128;
    private static final int BOTTOM = 1;
    private static final double TAU = Math.PI * 2;

    public CaveMushroomTreeFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        ChunkPos chunk = new ChunkPos(context.origin());
        CaveCaverns caverns = null;
        if (context.chunkGenerator() instanceof NoiseBasedChunkGenerator generator) {
            caverns = TerrainOpenings.world(generator, level.registryAccess(), RandomStateSource.of(level)).caverns();
        }
        int[] order = new int[COLUMNS * COLUMNS];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        for (int i = order.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int swap = order[i];
            order[i] = order[j];
            order[j] = swap;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int index : order) {
            int x = chunk.getMinBlockX() + (index % COLUMNS) * STRIDE;
            int z = chunk.getMinBlockZ() + (index / COLUMNS) * STRIDE;
            int run = 0;
            for (int y = TOP; y >= BOTTOM; y--) {
                BlockState state = level.getBlockState(at.set(x, y, z));
                if (state.isAir()) {
                    run++;
                    continue;
                }
                if (run >= MIN_ROOM && ground(state) && grow(level, random, caverns, x, y + 1, z, Math.min(run, LOOK_UP), at)) {
                    return true;
                }
                run = 0;
            }
        }
        return false;
    }

    private static boolean grow(WorldGenLevel level, RandomSource random, CaveCaverns caverns, int x, int y, int z, int room, BlockPos.MutableBlockPos at) {
        if (!level.getBiome(at.set(x, y, z)).is(MUSHROOM_CAVES) || caverns != null && nearCavern(caverns, x, z)) {
            return false;
        }
        boolean red = random.nextFloat() < 0.45f;
        int dome = red ? 2 : 1;
        int height = Math.min(room - dome - 1, 6 + random.nextInt(5));
        if (height < 6) {
            return false;
        }
        double cap = red ? 2.2 + 0.15 * height + 0.5 * random.nextDouble() : 2.6 + 0.2 * height + 0.6 * random.nextDouble();
        double leanAngle = random.nextDouble() * TAU;
        double lean = 0.08 * random.nextDouble() * height;
        GiantMushroom tree = new GiantMushroom(x + 0.5, z + 0.5, y - 1, height, Math.cos(leanAngle) * lean, Math.sin(leanAngle) * lean,
                height >= 9 ? 1.05 : 0.55, cap, dome, red, 2 + random.nextInt(2), random.nextLong());
        double smallest = red ? 2.2 : 2.4;
        GiantMushroom fitted = null;
        for (int shrink = 0; shrink < SHRINKS && fitted == null; shrink++) {
            GiantMushroom sized = tree.withCap(Math.max(smallest, cap * (1 - SHRINK * shrink)));
            if (open(level, sized, at)) {
                fitted = sized;
            }
        }
        if (fitted == null) {
            return false;
        }
        fitted.draw(new GiantMushroom.Canvas() {
            @Override
            public BlockState get(int bx, int by, int bz) {
                return level.getBlockState(at.set(bx, by, bz));
            }

            @Override
            public void set(int bx, int by, int bz, BlockState state) {
                level.setBlock(at.set(bx, by, bz), state, 2);
            }
        }, Integer.MIN_VALUE / 2, Integer.MIN_VALUE / 2, Integer.MAX_VALUE / 2, Integer.MAX_VALUE / 2);
        return true;
    }

    private static boolean ground(BlockState state) {
        return state.isSolid() && (state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.DIRT) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY));
    }

    private static boolean nearCavern(CaveCaverns caverns, int x, int z) {
        for (CaveCaverns.Plan plan : caverns.near(x - CAVERN_MARGIN, z - CAVERN_MARGIN, x + CAVERN_MARGIN, z + CAVERN_MARGIN)) {
            if (Math.hypot(x + 0.5 - plan.x(), z + 0.5 - plan.z()) < plan.reach() + CAVERN_MARGIN) {
                return true;
            }
        }
        return false;
    }

    private static boolean open(WorldGenLevel level, GiantMushroom tree, BlockPos.MutableBlockPos at) {
        double cx = tree.centreX(tree.height());
        double cz = tree.centreZ(tree.height());
        int reach = Mth.ceil(tree.cap() * 1.13);
        int total = 0;
        int air = 0;
        for (int x = Mth.floor(cx - reach); x <= Mth.ceil(cx + reach); x++) {
            for (int z = Mth.floor(cz - reach); z <= Mth.ceil(cz + reach); z++) {
                double dx = x + 0.5 - cx;
                double dz = z + 0.5 - cz;
                double q = Math.sqrt(dx * dx + dz * dz) / tree.capRadius(Math.atan2(dz, dx));
                if (q > 1) {
                    continue;
                }
                for (int y = tree.capY() + tree.lowestOffset(q); y <= tree.capY() + tree.surfaceOffset(q) + 1; y++) {
                    total++;
                    if (level.getBlockState(at.set(x, y, z)).isAir()) {
                        air++;
                    }
                }
            }
        }
        return air >= OPEN_SHARE * total;
    }
}

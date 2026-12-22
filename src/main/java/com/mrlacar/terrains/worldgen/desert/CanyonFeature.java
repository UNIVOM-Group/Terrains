package com.mrlacar.terrains.worldgen.desert;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class CanyonFeature extends Feature<NoneFeatureConfiguration> {
    public static final int SKIN = 8;
    static final int RECOLOUR_DEPTH = 6;
    static final int TOP_DROP = 8;
    static final int BELOW_GROUND = 4;
    static final double PUDDLE_FINE = 0.6;
    static final double PUDDLE_BROAD = 0.2;
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState RED_SAND = Blocks.RED_SAND.defaultBlockState();
    private static final BlockState RED_SANDSTONE = Blocks.RED_SANDSTONE.defaultBlockState();

    public CanyonFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        DesertField field = DesertField.find(RandomStateSource.of(level).getOrCreateNoise(DesertField.NOISE));
        if (field == null) {
            return false;
        }
        NormalNoise noise = field.noise();
        ChunkPos chunk = new ChunkPos(context.origin());
        if (noise == null) {
            return false;
        }
        boolean placed = false;
        for (Canyon canyon : field.canyonsTouching(chunk)) {
            placed |= apply(level, field, canyon, noise, chunk);
        }
        return placed;
    }

    public static boolean apply(WorldGenLevel level, DesertField field, Canyon canyon, NormalNoise noise, ChunkPos chunk) {
        int minX = chunk.getMinBlockX();
        int minZ = chunk.getMinBlockZ();
        int size = 16 + 2 * SKIN;
        int[] tops = new int[size * size];
        for (int dz = 0; dz < size; dz++) {
            for (int dx = 0; dx < size; dx++) {
                tops[dz * size + dx] = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, minX - SKIN + dx, minZ - SKIN + dz) - 1;
            }
        }
        ChunkAccess access = level.getChunk(chunk.x, chunk.z);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int bottom = canyon.groundY() - BELOW_GROUND;
        boolean placed = false;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int wx = minX + x;
                int wz = minZ + z;
                Canyon.Sample sample = field.sample(canyon, noise, wx, wz);
                if (sample.inside() < -DesertField.CANYON_FOOT) {
                    continue;
                }
                int centre = (z + SKIN) * size + x + SKIN;
                int top = tops[centre];
                int low = top;
                for (int dz = -SKIN; dz <= SKIN; dz++) {
                    int span = (int) Math.sqrt(SKIN * SKIN - dz * dz);
                    int row = centre + dz * size;
                    for (int dx = -span; dx <= span; dx++) {
                        low = Math.min(low, tops[row + dx]);
                    }
                }
                boolean flatTop = sample.mesa() >= 0.999 && sample.cut() <= 0;
                if (low < top - (flatTop ? TOP_DROP : 1) && sample.inside() > 0) {
                    boolean steep = tops[centre - 1] < top - 1 || tops[centre + 1] < top - 1 || tops[centre - size] < top - 1 || tops[centre + size] < top - 1;
                    placed |= paint(access, canyon, noise, at, wx, wz, Math.max(low - 2, bottom), top, steep);
                }
                if (canyon.red && (sample.cut() > 0 || canyon.biome(sample))) {
                    placed |= recolour(access, at, wx, wz, top);
                }
                if (canyon.floor(sample) && puddle(noise, wx, wz) && tops[centre - 1] >= top && tops[centre + 1] >= top
                        && tops[centre - size] >= top && tops[centre + size] >= top) {
                    placed |= fillPuddle(access, at, wx, wz, top);
                }
            }
        }
        return placed;
    }

    private static boolean paint(ChunkAccess access, Canyon canyon, NormalNoise noise, BlockPos.MutableBlockPos at, int wx, int wz, int from, int top,
                                 boolean steep) {
        boolean placed = false;
        for (int y = from; y <= top; y++) {
            at.set(wx, y, wz);
            BlockState state = access.getBlockState(at);
            if (rock(state) || steep && (state.is(Blocks.SAND) || state.is(Blocks.RED_SAND))) {
                access.setBlockState(at, canyon.band(noise, wx, y, wz), false);
                placed = true;
            }
        }
        return placed;
    }

    private static boolean recolour(ChunkAccess access, BlockPos.MutableBlockPos at, int wx, int wz, int top) {
        boolean placed = false;
        for (int y = top - RECOLOUR_DEPTH; y <= top; y++) {
            at.set(wx, y, wz);
            BlockState state = access.getBlockState(at);
            if (state.is(Blocks.SAND)) {
                access.setBlockState(at, RED_SAND, false);
                placed = true;
            } else if (state.is(Blocks.SANDSTONE)) {
                access.setBlockState(at, RED_SANDSTONE, false);
                placed = true;
            }
        }
        return placed;
    }

    private static boolean puddle(NormalNoise noise, int wx, int wz) {
        return DesertField.noise(noise, wx, wz, 40, 43) > PUDDLE_BROAD && DesertField.noise(noise, wx, wz, 6, 41) > PUDDLE_FINE;
    }

    private static boolean fillPuddle(ChunkAccess access, BlockPos.MutableBlockPos at, int wx, int wz, int top) {
        BlockState ground = access.getBlockState(at.set(wx, top, wz));
        if (!ground.is(BlockTags.SAND) || !access.getBlockState(at.set(wx, top + 1, wz)).isAir()) {
            return false;
        }
        access.setBlockState(at.set(wx, top, wz), WATER, false);
        access.setBlockState(at.set(wx, top - 1, wz), CLAY, false);
        return true;
    }

    static boolean rock(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.GRANITE) || state.is(Blocks.DIORITE) || state.is(Blocks.ANDESITE) || state.is(Blocks.TUFF)
                || state.is(Blocks.CALCITE) || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.DIRT)
                || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.GRAVEL) || state.is(BlockTags.TERRACOTTA) || state.is(GroundBlocks.LOOSE);
    }
}

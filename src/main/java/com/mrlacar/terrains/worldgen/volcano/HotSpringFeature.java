package com.mrlacar.terrains.worldgen.volcano;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.feature.LoosePlants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class HotSpringFeature extends Feature<NoneFeatureConfiguration> {
    static final double RINGS = 0.36;
    static final double DEPTH_STEP = 0.1;
    static final int DEPTH_MAX = 4;
    static final int SEAL = 3;
    static final int FILL_MAX = 24;
    private static final int MARGIN = 2;
    private static final int SIDE = 16 + 2 * MARGIN;
    private static final int[] STEPS = {1, -1, SIDE, -SIDE};
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState BUBBLES = Blocks.BUBBLE_COLUMN.defaultBlockState().setValue(BubbleColumnBlock.DRAG_DOWN, true);
    private static final BlockState MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState TRAVERTINE = GroundBlocks.TRAVERTINE;
    private static final BlockState CALCITE = Blocks.CALCITE.defaultBlockState();
    private static final BlockState DRIPSTONE = Blocks.DRIPSTONE_BLOCK.defaultBlockState();
    private static final BlockState YELLOW = GroundBlocks.YELLOW_MAT;
    private static final BlockState ORANGE = GroundBlocks.ORANGE_MAT;
    private static final BlockState BROWN = GroundBlocks.BROWN_MAT;

    public HotSpringFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        VolcanoField field = VolcanoField.find(RandomStateSource.of(level).getOrCreateNoise(VolcanoField.NOISE));
        if (field == null) {
            return false;
        }
        ChunkPos chunk = new ChunkPos(context.origin());
        ChunkAccess access = level.getChunk(chunk.x, chunk.z);
        LoosePlants plants = LoosePlants.on(access);
        if (!apply(access, field)) {
            return false;
        }
        plants.clear(level);
        return true;
    }

    public static boolean apply(ChunkAccess access, VolcanoField field) {
        NormalNoise noise = field.noise();
        if (noise == null) {
            return false;
        }
        boolean placed = false;
        for (VolcanoMesa mesa : field.mesasTouching(access.getPos())) {
            placed |= build(access, mesa, noise);
            placed |= MesaPainter.paint(access, mesa, field, noise);
        }
        return placed;
    }

    private static boolean build(ChunkAccess access, VolcanoMesa mesa, NormalNoise noise) {
        ChunkPos chunk = access.getPos();
        int x0 = chunk.getMinBlockX() - MARGIN;
        int z0 = chunk.getMinBlockZ() - MARGIN;
        double threshold = mesa.springs(noise).threshold();
        double[] spring = new double[SIDE * SIDE];
        int[] terrace = new int[SIDE * SIDE];
        boolean any = false;
        for (int j = 0; j < SIDE; j++) {
            for (int i = 0; i < SIDE; i++) {
                int c = j * SIDE + i;
                spring[c] = mesa.spring(noise, x0 + i, z0 + j) - threshold;
                terrace[c] = mesa.terrace(noise, x0 + i, z0 + j);
                any |= spring[c] > -RINGS || terrace[c] != VolcanoMesa.NONE && terrace[c] != VolcanoMesa.BOTTOM;
            }
        }
        if (!any) {
            return false;
        }
        boolean[] open = new boolean[SIDE * SIDE];
        for (int j = 1; j < SIDE - 1; j++) {
            for (int i = 1; i < SIDE - 1; i++) {
                int c = j * SIDE + i;
                open[c] = pool(terrace, c) && !mesa.dryTerrace(noise, x0 + i, z0 + j);
            }
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int j = MARGIN; j < SIDE - MARGIN; j++) {
            for (int i = MARGIN; i < SIDE - MARGIN; i++) {
                int c = j * SIDE + i;
                int x = x0 + i;
                int z = z0 + j;
                if (spring[c] > -RINGS || bySpring(spring, c)) {
                    top(access, mesa, noise, pos, spring, c, x, z);
                } else if (terrace[c] != VolcanoMesa.NONE && terrace[c] != VolcanoMesa.BOTTOM) {
                    terrace(access, mesa, noise, pos, terrace, open, c, x, z);
                }
            }
        }
        return true;
    }

    private static boolean pool(int[] terrace, int c) {
        int k = terrace[c];
        if (k < 0 || k == VolcanoMesa.BOTTOM) {
            return false;
        }
        for (int step : STEPS) {
            int next = terrace[c + step];
            if (next == VolcanoMesa.NONE || next > k) {
                return false;
            }
        }
        return true;
    }

    private static void top(ChunkAccess access, VolcanoMesa mesa, NormalNoise noise, BlockPos.MutableBlockPos pos, double[] spring, int c, int x, int z) {
        double e = spring[c];
        if (e > 0) {
            int depth = 1 + Math.min(DEPTH_MAX - 1, (int) (e / DEPTH_STEP));
            boolean vent = depth > 2 && noise.getValue(x * 5.3, 5300.0, z * 5.3) > 0.4;
            double speckle = noise.getValue(x * 4.0, 5400.0, z * 4.0);
            BlockState bed = vent ? MAGMA : depth == 1 && speckle > 0.25 ? YELLOW : speckle < -0.4 ? CALCITE : TRAVERTINE;
            basin(access, pos, x, z, springLevel(mesa, noise, x, z), depth, bed, vent ? BUBBLES : WATER);
            return;
        }
        if (bySpring(spring, c)) {
            rim(access, pos, x, z, springLevel(mesa, noise, x, z), 1, TRAVERTINE);
            return;
        }
        double speckle = noise.getValue(x * 4.0, 5500.0, z * 4.0);
        if (e < -0.2 && speckle > 0.38) {
            return;
        }
        BlockState mineral;
        if (e > -0.06) {
            mineral = speckle > 0.3 ? CALCITE : TRAVERTINE;
        } else if (e > -0.15) {
            mineral = speckle > 0.4 ? CALCITE : YELLOW;
        } else if (e > -0.25) {
            mineral = speckle < -0.45 ? YELLOW : ORANGE;
        } else {
            mineral = speckle < -0.2 ? ORANGE : BROWN;
        }
        int ground = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
        BlockState old = access.getBlockState(pos.set(x, ground, z));
        if (!old.isAir() && old.getFluidState().isEmpty()) {
            access.setBlockState(pos, mineral, false);
        }
    }

    private static boolean bySpring(double[] spring, int c) {
        for (int step : STEPS) {
            if (spring[c + step] > 0) {
                return true;
            }
        }
        return false;
    }

    private static int springLevel(VolcanoMesa mesa, NormalNoise noise, int x, int z) {
        return mesa.onUpperTier(noise, x, z) ? mesa.level() : mesa.lowerLevel();
    }

    private static void terrace(ChunkAccess access, VolcanoMesa mesa, NormalNoise noise, BlockPos.MutableBlockPos pos, int[] terrace, boolean[] open, int c,
                                int x, int z) {
        int k = terrace[c];
        int level = mesa.terraceLevel(k);
        if (open[c]) {
            basin(access, pos, x, z, level, 1, noise.getValue(x * 4.0, 5400.0, z * 4.0) > 0.3 ? CALCITE : TRAVERTINE, WATER);
            return;
        }
        BlockState wall = noise.getValue(x * 3.4, 5600.0, z * 3.4) > 0.42 ? DRIPSTONE : TRAVERTINE;
        rim(access, pos, x, z, level, VolcanoMesa.TERRACE_HEIGHT + 1, wall);
        if (k >= 0 && spills(terrace, open, c) && noise.getValue(x * 7.3, 5700.0, z * 7.3) > 0.45) {
            access.setBlockState(pos.set(x, level, z), WATER, false);
            access.markPosForPostprocessing(pos);
        }
    }

    private static boolean spills(int[] terrace, boolean[] open, int c) {
        int k = terrace[c];
        boolean below = false;
        for (int step : STEPS) {
            int next = terrace[c + step];
            if (next == VolcanoMesa.NONE) {
                return false;
            }
            if (next > k) {
                if (next != k + 1 || !open[c + step]) {
                    return false;
                }
                below = true;
            }
        }
        return below;
    }

    static void basin(ChunkAccess access, BlockPos.MutableBlockPos pos, int x, int z, int level, int depth, BlockState bed, BlockState fluid) {
        int floor = level - depth;
        int ground = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
        for (int y = Math.max(ground + 1, floor - FILL_MAX); y < floor; y++) {
            access.setBlockState(pos.set(x, y, z), TRAVERTINE, false);
        }
        for (int y = floor - 1; y >= floor - SEAL; y--) {
            patch(access, pos.set(x, y, z));
        }
        access.setBlockState(pos.set(x, floor, z), bed, false);
        for (int y = floor + 1; y <= level; y++) {
            access.setBlockState(pos.set(x, y, z), fluid, false);
        }
        for (int y = level + 1; y <= ground; y++) {
            access.setBlockState(pos.set(x, y, z), AIR, false);
        }
    }

    static void rim(ChunkAccess access, BlockPos.MutableBlockPos pos, int x, int z, int level, int skin, BlockState wall) {
        int ground = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
        for (int y = Math.max(ground + 1, level - FILL_MAX); y <= level; y++) {
            access.setBlockState(pos.set(x, y, z), wall, false);
        }
        int top = Math.max(ground, level);
        for (int y = top; y > top - skin; y--) {
            BlockState old = access.getBlockState(pos.set(x, y, z));
            if (!old.isAir() && old.getFluidState().isEmpty()) {
                access.setBlockState(pos, wall, false);
            }
        }
        for (int y = level; y >= level - DEPTH_MAX - SEAL; y--) {
            patch(access, pos.set(x, y, z));
        }
    }

    private static void patch(ChunkAccess access, BlockPos.MutableBlockPos pos) {
        BlockState old = access.getBlockState(pos);
        if (old.isAir() || !old.getFluidState().isEmpty() || old.canBeReplaced()) {
            access.setBlockState(pos, TRAVERTINE, false);
        }
    }
}

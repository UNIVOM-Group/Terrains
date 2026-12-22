package com.mrlacar.terrains.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.material.FluidState;
import it.unimi.dsi.fastutil.shorts.ShortList;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class FaceMetrics {
    private static final int AREAS = 10;
    private static final int SIZE = 4;
    private static final int SURFACE_DEPTH = 12;
    private static final String[] NAMES = {"solid faces near the surface", "solid faces deeper", "leaf faces", "  of them leaf against leaf", "fluid faces",
            "other non-full blocks", "non-air blocks", "blocks with client effects", "block entities", "fluid updates waiting", "post-processing marks"};
    private static final Map<Block, Boolean> EFFECTS = new ConcurrentHashMap<>();

    private FaceMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        StringBuilder out = new StringBuilder("What a chunk gives the renderer and the server after generation, per chunk, in " + AREAS + " land areas of "
                + SIZE + " x " + SIZE + " chunks per seed (features included).\n\n");
        double[][] totals = new double[2][NAMES.length];
        Map<String, double[]> effectBlocks = new TreeMap<>();
        int chunks = 0;
        for (long seed : seeds) {
            for (int g = 0; g < 2; g++) {
                ChunkGenerator generator = g == 0 ? terrains : vanilla;
                GeneratorProbe probe = GeneratorProbe.create(g == 0 ? "Terrains" : "vanilla", generator, access, seed, heights);
                CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
                Decorator decorator = new Decorator(generator, access);
                int[][] patches = TerrainMetrics.patchChunks(probe, seed ^ 0xFACEL, AREAS);
                for (int[] patch : patches) {
                    int minX = patch[0] * 16;
                    int minZ = patch[1] * 16;
                    GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, minX, minZ, minX + SIZE * 16 - 1, minZ + SIZE * 16 - 1);
                    count(area, minX, minZ, totals[g], effectBlocks, g);
                    if (g == 0) {
                        chunks += SIZE * SIZE;
                    }
                }
                progress.accept(String.format(Locale.ROOT, "seed %d %s done", seed, probe.label()));
            }
        }
        out.append(String.format(Locale.ROOT, "%-34s %12s %12s %8s%n", "per chunk", "Terrains", "vanilla", "ratio"));
        for (int i = 0; i < NAMES.length; i++) {
            double t = totals[0][i] / chunks;
            double v = totals[1][i] / chunks;
            out.append(String.format(Locale.ROOT, "%-34s %12.1f %12.1f %8s%n", NAMES[i], t, v, v == 0 ? "-" : String.format(Locale.ROOT, "%.2f", t / v)));
        }
        int perChunk = chunks;
        out.append("\nblocks with client effects (Terrains | vanilla, per chunk)\n");
        effectBlocks.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue()[0] + b.getValue()[1], a.getValue()[0] + a.getValue()[1])).limit(14)
                .forEach(e -> out.append(String.format(Locale.ROOT, "  %-40s %8.2f %8.2f%n", e.getKey(), e.getValue()[0] / perChunk, e.getValue()[1] / perChunk)));
        return out.toString();
    }

    private static boolean effects(Block block) {
        return EFFECTS.computeIfAbsent(block, b -> {
            try {
                return b.getClass().getMethod("animateTick", BlockState.class, Level.class, BlockPos.class, RandomSource.class).getDeclaringClass() != Block.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        });
    }

    private static void count(GeneratedArea area, int minX, int minZ, double[] totals, Map<String, double[]> effectBlocks, int column) {
        BlockGetter getter = new BlockGetter() {
            @Nullable
            @Override
            public BlockEntity getBlockEntity(BlockPos pos) {
                return null;
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                return area.state(pos.getX(), pos.getY(), pos.getZ());
            }

            @Override
            public FluidState getFluidState(BlockPos pos) {
                return getBlockState(pos).getFluidState();
            }

            @Override
            public int getHeight() {
                return 384;
            }

            @Override
            public int getMinBuildHeight() {
                return -64;
            }
        };
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (int cz = 0; cz < SIZE; cz++) {
            for (int cx = 0; cx < SIZE; cx++) {
                ProtoChunk chunk = area.chunk(minX + cx * 16, minZ + cz * 16);
                totals[8] += chunk.getBlockEntitiesPos().size();
                totals[9] += chunk.getFluidTicks().count();
                for (ShortList list : chunk.getPostProcessing()) {
                    if (list != null) {
                        totals[10] += list.size();
                    }
                }
                Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE);
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int top = surface.getFirstAvailable(x, z);
                        int wx = minX + cx * 16 + x;
                        int wz = minZ + cz * 16 + z;
                        for (int y = -64; y < top; y++) {
                            BlockState state = area.state(wx, y, wz);
                            if (state.isAir()) {
                                continue;
                            }
                            totals[6]++;
                            if (effects(state.getBlock())) {
                                totals[7]++;
                                effectBlocks.computeIfAbsent(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), k -> new double[2])[column]++;
                            }
                            pos.set(wx, y, wz);
                            boolean leaves = state.getBlock() instanceof LeavesBlock;
                            boolean fluid = state.getBlock() instanceof LiquidBlock;
                            if (fluid) {
                                FluidState own = state.getFluidState();
                                for (Direction direction : Direction.values()) {
                                    next.setWithOffset(pos, direction);
                                    BlockState other = area.state(next.getX(), next.getY(), next.getZ());
                                    if (!other.getFluidState().getType().isSame(own.getType()) && !(other.canOcclude() && other.isFaceSturdy(getter, next, direction.getOpposite()))) {
                                        totals[4]++;
                                    }
                                }
                                continue;
                            }
                            if (state.getRenderShape() != RenderShape.MODEL) {
                                continue;
                            }
                            if (!state.canOcclude() && !leaves) {
                                totals[5]++;
                                continue;
                            }
                            for (Direction direction : Direction.values()) {
                                next.setWithOffset(pos, direction);
                                BlockState other = area.state(next.getX(), next.getY(), next.getZ());
                                if (!state.skipRendering(other, direction) && !(other.canOcclude() && other.isSolidRender(getter, next))) {
                                    if (leaves) {
                                        totals[2]++;
                                        if (area.state(next.getX(), next.getY(), next.getZ()).getBlock() instanceof LeavesBlock) {
                                            totals[3]++;
                                        }
                                    } else {
                                        totals[y >= top - SURFACE_DEPTH ? 0 : 1]++;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

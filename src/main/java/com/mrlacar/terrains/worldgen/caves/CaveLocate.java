package com.mrlacar.terrains.worldgen.caves;

import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.IntStream;

public final class CaveLocate {
    private static final double SHORE = 1.8;
    private static final int SHORE_TRIES = 12;
    private static final int HEADROOM = 4;
    private static final double STAND_OFF = 3.5;
    private static final int CELL_SLACK = 64;
    private static final double TAU = Math.PI * 2;
    private static final int BATCH = 4;
    private static final double APART = 50;
    private static final int SPREAD = 8;
    public static final int FARTHEST = 2;
    public static final int LANDINGS = 4;
    public static final int SETTLE = 8;
    private static final int SETTLE_DOWN = 1;
    private static final int SETTLE_UP = 6;

    public interface Ground {
        BlockState at(int x, int y, int z);
    }

    public record Spot(List<BlockPos> spots, int type) {
        public BlockPos pos() {
            return spots.get(0);
        }
    }

    private CaveLocate() {
    }

    public static IntStream levels(IntStream vanilla, Set<Holder<Biome>> possible, Predicate<Holder<Biome>> predicate, int lowest, int highest) {
        if (!targetsCaveBiome(possible, predicate)) {
            return vanilla;
        }
        CaveTable table = CaveTable.get();
        IntStream bands = IntStream.of(table.deepBelowY() + 16, (table.deepBelowY() + table.bottomBelowY()) / 2, (table.bottomBelowY() + lowest) / 2)
                .filter(y -> y >= lowest && y <= highest);
        return IntStream.concat(vanilla, bands).distinct();
    }

    @Nullable
    public static Optional<Pair<BlockPos, Holder<Biome>>> caverns(Set<Holder<Biome>> possible, BlockPos origin, int radius, Predicate<Holder<Biome>> predicate,
                                                                 LevelReader level) {
        if (!(level instanceof ServerLevel server) || !(server.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator)
                || !TerrainsWorldgen.isTerrainsGenerator(generator)) {
            return null;
        }
        CaveTable table = CaveTable.get();
        Map<Integer, Holder<Biome>> wanted = new HashMap<>();
        for (Holder<Biome> holder : possible) {
            if (!predicate.test(holder)) {
                continue;
            }
            Optional<ResourceKey<Biome>> key = holder.unwrapKey();
            int index = key.isPresent() ? table.index(key.get()) : 0;
            CaveTable.Cavern kind = table.caverns().get(index);
            if (kind == null || !kind.locate()) {
                return null;
            }
            wanted.put(index, holder);
        }
        if (wanted.isEmpty()) {
            return null;
        }
        CaveCaverns caverns = TerrainOpenings.world(generator, server.registryAccess(), server.getChunkSource().randomState()).caverns();
        if (caverns == null) {
            return null;
        }
        Spot spot = nearest(caverns, origin, radius * FARTHEST, wanted.keySet(), server.getSeed());
        if (spot == null) {
            return Optional.empty();
        }
        BlockPos pos = spot.pos();
        if (server.getServer().isSameThread()) {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            BlockPos landed = land((x, y, z) -> server.getBlockState(at.set(x, y, z)), spot.spots());
            if (landed != null) {
                pos = landed;
            }
        }
        return Optional.of(Pair.of(pos, wanted.get(spot.type())));
    }

    @Nullable
    public static Spot nearest(CaveCaverns caverns, BlockPos origin, int radius, Set<Integer> types, long seed) {
        CaveTable.Caverns table = caverns.table();
        Set<Integer> grids = new TreeSet<>();
        for (int type : types) {
            CaveTable.Cavern kind = table.get(type);
            if (kind != null) {
                grids.add(kind.spacing());
            }
        }
        Spot best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int grid : grids) {
            int gx0 = Math.floorDiv(origin.getX(), grid);
            int gz0 = Math.floorDiv(origin.getZ(), grid);
            int rings = Mth.ceil(radius / (double) grid) + 1;
            double slack = table.widest(grid) * 0.6 + CELL_SLACK;
            for (int from = 0; from <= rings; from += BATCH) {
                if ((from - 1) * (double) grid - slack > bestDistance) {
                    break;
                }
                LongArrayList cells = new LongArrayList();
                for (int ring = from; ring <= Math.min(rings, from + BATCH - 1); ring++) {
                    for (int gx = gx0 - ring; gx <= gx0 + ring; gx++) {
                        for (int gz = gz0 - ring; gz <= gz0 + ring; gz++) {
                            if (Math.max(Math.abs(gx - gx0), Math.abs(gz - gz0)) == ring) {
                                cells.add(ChunkPos.asLong(gx, gz));
                            }
                        }
                    }
                }
                List<CaveCaverns.Plan> plans = Arrays.stream(cells.toLongArray()).parallel()
                        .mapToObj(cell -> caverns.plan(grid, ChunkPos.getX(cell), ChunkPos.getZ(cell)))
                        .filter(plan -> plan.placed() && types.contains(plan.type()))
                        .toList();
                for (CaveCaverns.Plan plan : plans) {
                    List<BlockPos> spots = spots(caverns, plan, table.get(plan.type()), origin, seed);
                    if (spots.isEmpty()) {
                        continue;
                    }
                    BlockPos pos = spots.get(0);
                    double d = Math.hypot(pos.getX() - origin.getX(), pos.getZ() - origin.getZ());
                    if (Math.max(Math.abs(pos.getX() - origin.getX()), Math.abs(pos.getZ() - origin.getZ())) <= radius && d < bestDistance) {
                        bestDistance = d;
                        best = new Spot(spots, plan.type());
                    }
                }
            }
        }
        return best;
    }

    public static List<BlockPos> spots(CaveCaverns caverns, CaveCaverns.Plan plan, CaveTable.Cavern kind, BlockPos origin, long seed) {
        List<BlockPos> spots = new ArrayList<>();
        int[] spans = new int[4];
        if (plan.lake() != null) {
            shore(caverns, plan, origin, spans, spots);
            return spots;
        }
        if (MushroomCavernFeature.grows(kind)) {
            List<GiantMushroom> trees = new ArrayList<>(MushroomCavernFeature.trees(caverns, plan, kind, seed));
            trees.sort(Comparator.comparingDouble(tree -> Math.hypot(tree.x() - origin.getX(), tree.z() - origin.getZ())));
            for (GiantMushroom tree : trees) {
                if (spots.size() >= LANDINGS - 2) {
                    break;
                }
                BlockPos pos = beside(caverns, plan, tree, trees, origin, spans);
                if (pos != null) {
                    spots.add(pos);
                }
            }
            for (GiantMushroom tree : trees) {
                if (tree.height() >= MushroomCavernFeature.GIANT_LEAST) {
                    spots.add(new BlockPos(Mth.floor(tree.centreX(tree.height())), tree.capY() + tree.surfaceOffset(0) + 1, Mth.floor(tree.centreZ(tree.height()))));
                    break;
                }
            }
        }
        double toward = Math.atan2(origin.getZ() + 0.5 - plan.z(), origin.getX() + 0.5 - plan.x());
        for (int k = 0; k < 24 && spots.size() < LANDINGS; k++) {
            double angle = toward + (k % 2 == 0 ? 1 : -1) * ((k + 1) / 2) * TAU / 24;
            double rh = 0.2 + 0.1 * (k % 4);
            int x = Mth.floor(plan.x() + Math.cos(angle) * rh * plan.radius());
            int z = Mth.floor(plan.z() + Math.sin(angle) * rh * plan.radius());
            int count = caverns.spans(plan, x, z, CaveCaverns.NO_GROUND, spans);
            if (count > 0 && spans[2 * count - 2] - spans[2 * count - 1] >= HEADROOM && apart(spots, x, z)) {
                spots.add(new BlockPos(x, spans[2 * count - 1], z));
            }
        }
        return spots;
    }

    private static boolean apart(List<BlockPos> spots, int x, int z) {
        for (BlockPos spot : spots) {
            if (Math.abs(spot.getX() - x) + Math.abs(spot.getZ() - z) < SPREAD) {
                return false;
            }
        }
        return true;
    }

    private static void shore(CaveCaverns caverns, CaveCaverns.Plan plan, BlockPos origin, int[] spans, List<BlockPos> spots) {
        CaveCaverns.Lake lake = plan.lake();
        int level = OasisCavernFeature.lakeLevel(caverns, plan);
        if (level == OasisCavernFeature.NONE) {
            return;
        }
        double from = Math.atan2(origin.getZ() + 0.5 - lake.z(), origin.getX() + 0.5 - lake.x());
        List<Double> taken = new ArrayList<>();
        for (int k = 0; k < SHORE_TRIES && spots.size() < LANDINGS; k++) {
            double angle = from + (k % 2 == 0 ? 1 : -1) * ((k + 1) / 2) * Math.PI / 6;
            boolean close = false;
            for (double other : taken) {
                close |= Math.abs(Mth.wrapDegrees((angle - other) * Mth.RAD_TO_DEG)) < APART;
            }
            if (close) {
                continue;
            }
            double reach = lake.outline(angle) + SHORE;
            int x = Mth.floor(lake.x() + Math.cos(angle) * reach);
            int z = Mth.floor(lake.z() + Math.sin(angle) * reach);
            double edge = lake.edge(x + 0.5, z + 0.5);
            if (edge < 0.3 || edge >= OasisCavernFeature.BEACH) {
                continue;
            }
            int count = caverns.spans(plan, x, z, CaveCaverns.NO_GROUND, spans);
            if (count == 0) {
                continue;
            }
            int feet = level + (edge < 1.2 ? 1 : 2);
            if (spans[2 * count - 2] - feet >= HEADROOM) {
                spots.add(new BlockPos(x, feet, z));
                taken.add(angle);
            }
        }
    }

    @Nullable
    private static BlockPos beside(CaveCaverns caverns, CaveCaverns.Plan plan, GiantMushroom tree, List<GiantMushroom> trees, BlockPos origin, int[] spans) {
        if (tree.height() < 13) {
            return null;
        }
        double toward = Math.atan2(origin.getZ() + 0.5 - tree.z(), origin.getX() + 0.5 - tree.x());
        double[] gaps = new double[tree.roots()];
        for (int i = 0; i < tree.roots(); i++) {
            double a = tree.rootAngle(i);
            double b = tree.rootAngle((i + 1) % tree.roots()) + (i + 1 == tree.roots() ? TAU : 0);
            gaps[i] = (a + b) / 2;
        }
        Integer[] order = new Integer[gaps.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> Math.abs(Mth.wrapDegrees((gaps[i] - toward) * Mth.RAD_TO_DEG))));
        for (int i : order) {
            double angle = gaps[i];
            double reach = tree.stem() + STAND_OFF;
            int x = Mth.floor(tree.x() + Math.cos(angle) * reach);
            int z = Mth.floor(tree.z() + Math.sin(angle) * reach);
            boolean clear = true;
            for (GiantMushroom other : trees) {
                if (other != tree && Math.hypot(x + 0.5 - other.x(), z + 0.5 - other.z()) < other.stem() + 2.5) {
                    clear = false;
                    break;
                }
            }
            int count = clear ? caverns.spans(plan, x, z, CaveCaverns.NO_GROUND, spans) : 0;
            if (count > 0 && spans[2 * count - 2] - spans[2 * count - 1] >= HEADROOM) {
                return new BlockPos(x, spans[2 * count - 1], z);
            }
        }
        return null;
    }

    @Nullable
    public static BlockPos land(Ground ground, List<BlockPos> spots) {
        for (BlockPos spot : spots) {
            BlockPos settled = settle(ground, spot);
            if (settled != null) {
                return settled;
            }
        }
        return null;
    }

    @Nullable
    public static BlockPos settle(Ground ground, BlockPos planned) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -SETTLE; dx <= SETTLE; dx++) {
            for (int dz = -SETTLE; dz <= SETTLE; dz++) {
                int flat = dx * dx + dz * dz;
                if (flat > SETTLE * SETTLE || flat >= bestScore) {
                    continue;
                }
                for (int k = 0; k <= 2 * Math.max(SETTLE_DOWN, SETTLE_UP); k++) {
                    int dy = k % 2 == 0 ? k / 2 : -(k + 1) / 2;
                    if (dy > SETTLE_UP || dy < -SETTLE_DOWN) {
                        continue;
                    }
                    double score = flat + (dy > 0 ? 0.5 : 2.0) * Math.abs(dy);
                    if (score < bestScore && stands(ground, planned.getX() + dx, planned.getY() + dy, planned.getZ() + dz)) {
                        bestScore = score;
                        best = new BlockPos(planned.getX() + dx, planned.getY() + dy, planned.getZ() + dz);
                    }
                }
            }
        }
        return best;
    }

    public static boolean stands(Ground ground, int x, int y, int z) {
        int floors = 0;
        for (int cx = x - 1; cx <= x; cx++) {
            for (int cz = z - 1; cz <= z; cz++) {
                if (!clear(ground.at(cx, y, cz)) || !clear(ground.at(cx, y + 1, cz))) {
                    return false;
                }
                BlockState below = ground.at(cx, y - 1, cz);
                if (!below.getFluidState().isEmpty()) {
                    return false;
                }
                if (below.blocksMotion()) {
                    floors++;
                }
            }
        }
        return floors >= 2;
    }

    private static boolean clear(BlockState state) {
        return !state.blocksMotion() && state.getFluidState().isEmpty() && !state.is(Blocks.POWDER_SNOW);
    }

    private static boolean targetsCaveBiome(Set<Holder<Biome>> possible, Predicate<Holder<Biome>> predicate) {
        CaveTable table = CaveTable.get();
        for (Holder<Biome> holder : possible) {
            Optional<ResourceKey<Biome>> key = holder.unwrapKey();
            if (key.isPresent() && table.index(key.get()) > 0 && predicate.test(holder)) {
                return true;
            }
        }
        return false;
    }
}

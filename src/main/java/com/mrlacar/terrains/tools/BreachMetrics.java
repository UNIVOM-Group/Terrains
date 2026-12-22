package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.volcano.Volcano;
import com.mrlacar.terrains.worldgen.volcano.VolcanoFeature;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class BreachMetrics {
    private static final int PER_SEED = 3;
    private static final int RING_LIMIT = 40;
    private static final int MARGIN = 20;
    private static final int CELL_LIMIT = 400_000;
    private static final double CHANNEL = 2.5;
    private static final double SPILL = 1.5;
    private static final double CONTINUOUS_MIN = 0.9;
    private static final double REACH_TOE = -2.5;
    private static final int EXAMPLES = 3;
    static final int COVER_LOOK = 48;

    private BreachMetrics() {
    }

    private static final class Result {
        long seed;
        int x;
        int z;
        double flank;
        int firstRow;
        int lastRow;
        int rowSources;
        int lakeSources;
        int reached;
        double covered;
        double widest;
        double nearestToe = Double.NEGATIVE_INFINITY;
        int escaped;
        int below;
        int unbuilt;
        int toeBlocks;
        final List<String> examples = new ArrayList<>();
        final List<String> profile = new ArrayList<>();

        String line() {
            String text = String.format(Locale.ROOT, "  seed %d, volcano at (%d, %d): flank %.0f blocks, lava rows r %d-%d (%d blocks), %d sources in the channel and %d at the lake edge "
                            + "marked to flow; the flow reaches %d cells, covers %.0f %% of the channel rows, widest %.1f off the axis, ends %.1f blocks before the toe "
                            + "(%d toe blocks); %d cells outside the channel, %d under the ground, %d at unbuilt chunks%n",
                    seed, x, z, flank, firstRow, lastRow, Math.max(0, lastRow - firstRow + 1), rowSources, lakeSources, reached, 100 * covered, widest,
                    -nearestToe, toeBlocks, escaped, below, unbuilt);
            if (!examples.isEmpty()) {
                text += "    first: " + String.join("; ", examples) + "\n";
            }
            for (String row : profile) {
                text += "    " + row + "\n";
            }
            return text;
        }
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        StringBuilder out = new StringBuilder("Volcano breach lava: sources marked to flow when the chunk loads, the reach of the flow (every cell it could fill), "
                + "and whether the toe holds it\n");
        List<Result> results = new ArrayList<>();
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains Default", generator, access, seed, heights);
            VolcanoField field = VolcanoField.find(probe.random().getOrCreateNoise(VolcanoField.NOISE));
            if (field == null) {
                out.append(String.format(Locale.ROOT, "  seed %d: no volcano field%n", seed));
                continue;
            }
            CarvedChunks maker = new CarvedChunks(probe, access, seed, heights);
            for (Volcano volcano : find(field)) {
                Result result = measure(volcano, field, maker, heights, seed);
                results.add(result);
                out.append(result.line());
                progress.accept(String.format(Locale.ROOT, "seed %d: breach at (%d, %d)", seed, result.x, result.z));
            }
        }
        out.append("Targets\n");
        out.append(target(!results.isEmpty() && results.stream().allMatch(r -> r.rowSources > 0),
                "every breach has lava sources marked to flow  [" + results.stream().map(r -> r.rowSources + "+" + r.lakeSources).toList() + "]"));
        out.append(target(!results.isEmpty() && results.stream().allMatch(r -> r.escaped == 0 && r.unbuilt == 0),
                "the flow stays in its channel and stops at the toe  [" + results.stream().map(r -> r.escaped + r.unbuilt).toList() + "]"));
        out.append(target(!results.isEmpty() && results.stream().allMatch(r -> r.below == 0),
                "no lava runs into caves or under overhangs  [" + results.stream().map(r -> r.below).toList() + "]"));
        out.append(target(!results.isEmpty() && results.stream().allMatch(r -> r.covered >= CONTINUOUS_MIN),
                String.format(Locale.ROOT, "one unbroken stream: at least %.0f %% of the channel rows  %s", 100 * CONTINUOUS_MIN,
                        results.stream().map(r -> String.format(Locale.ROOT, "%.0f", 100 * r.covered)).toList())));
        out.append(target(!results.isEmpty() && results.stream().allMatch(r -> r.nearestToe >= REACH_TOE && r.toeBlocks > 0),
                String.format(Locale.ROOT, "the stream runs down to its toe (within %.1f blocks)  %s", -REACH_TOE,
                        results.stream().map(r -> String.format(Locale.ROOT, "%.1f", -r.nearestToe)).toList())));
        out.append(String.format(Locale.ROOT, "  (%d breaches, %.0f s)%n", results.size(), (System.nanoTime() - start) / 1.0e9));
        return out.toString();
    }

    private static String target(boolean pass, String text) {
        return "  " + (pass ? "PASS" : "FAIL") + "  " + text + "\n";
    }

    private static List<Volcano> find(VolcanoField field) {
        List<Volcano> found = new ArrayList<>();
        for (int ring = 0; ring <= RING_LIMIT && found.size() < PER_SEED; ring++) {
            for (int cz = -ring; cz <= ring && found.size() < PER_SEED; cz++) {
                for (int cx = -ring; cx <= ring && found.size() < PER_SEED; cx++) {
                    if (Math.max(Math.abs(cx), Math.abs(cz)) != ring) {
                        continue;
                    }
                    Volcano volcano = field.volcanoInCell(cx, cz);
                    if (volcano != null && volcano.breach() != null) {
                        found.add(volcano);
                    }
                }
            }
        }
        return found;
    }

    private static Result measure(Volcano volcano, VolcanoField field, CarvedChunks maker, LevelHeightAccessor heights, long seed) {
        Result result = new Result();
        result.seed = seed;
        result.x = Mth.floor(volcano.x());
        result.z = Mth.floor(volcano.z());
        Volcano.Breach breach = volcano.breach();
        double angle = breach.angle();
        double rc = volcano.craterRadiusAt(angle);
        result.flank = volcano.radiusAt(angle) - rc;
        double stop = VolcanoFeature.lavaStop(breach);
        double from = 0.5 * rc - 8;
        double reach = rc + Math.max(0, stop) * result.flank + VolcanoFeature.TOE_LENGTH + MARGIN;
        double half = VolcanoFeature.TOE_HALF_WIDTH + MARGIN;
        double ca = Math.cos(angle);
        double sa = Math.sin(angle);
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (double r : new double[]{from, reach}) {
            for (double off : new double[]{-half, half}) {
                double px = volcano.x() + r * ca - off * sa;
                double pz = volcano.z() + r * sa + off * ca;
                minX = Math.min(minX, px);
                maxX = Math.max(maxX, px);
                minZ = Math.min(minZ, pz);
                maxZ = Math.max(maxZ, pz);
            }
        }
        int c0x = Math.floorDiv(Mth.floor(minX), 16);
        int c0z = Math.floorDiv(Mth.floor(minZ), 16);
        int nx = Math.floorDiv(Mth.ceil(maxX), 16) - c0x + 1;
        int nz = Math.floorDiv(Mth.ceil(maxZ), 16) - c0z + 1;
        boolean[] wanted = new boolean[nx * nz];
        for (int i = 0; i < wanted.length; i++) {
            double px = (c0x + i % nx) * 16 + 8 - volcano.x();
            double pz = (c0z + i / nx) * 16 + 8 - volcano.z();
            double along = px * ca + pz * sa;
            double across = -px * sa + pz * ca;
            wanted[i] = along >= from - 12 && along <= reach + 12 && Math.abs(across) <= half + 12;
        }
        ProtoChunk[] chunks = new ProtoChunk[nx * nz];
        Parallel.forEachRow(nx * nz, i -> {
            if (!wanted[i]) {
                return;
            }
            CarvedChunks.Chunk chunk = maker.prepare(c0x + i % nx, c0z + i / nx);
            maker.carve(chunk, maker.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
            VolcanoFeature.apply(chunk.chunk(), field);
            chunks[i] = chunk.chunk();
        }, Parallel.Progress.NONE);
        VolcanoPlumbingMetrics.World world = new VolcanoPlumbingMetrics.World(chunks, c0x, c0z, nx, nz, heights.getMinBuildHeight(), heights.getMaxBuildHeight());

        Long2IntOpenHashMap best = new Long2IntOpenHashMap();
        best.defaultReturnValue(0);
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        result.firstRow = Integer.MAX_VALUE;
        for (ProtoChunk chunk : chunks) {
            if (chunk == null) {
                continue;
            }
            ShortList[] lists = chunk.getPostProcessing();
            for (int s = 0; s < lists.length; s++) {
                if (lists[s] == null) {
                    continue;
                }
                for (int k = 0; k < lists[s].size(); k++) {
                    BlockPos pos = ProtoChunk.unpackOffsetCoordinates(lists[s].getShort(k), chunk.getSectionYFromSectionIndex(s), chunk.getPos());
                    if (!world.get(pos.getX(), pos.getY(), pos.getZ()).is(Blocks.LAVA) || pos.getY() < world.ground(pos.getX(), pos.getZ()) - 8) {
                        continue;
                    }
                    double dx = pos.getX() + 0.5 - volcano.x();
                    double dz = pos.getZ() + 0.5 - volcano.z();
                    double t = volcano.flankPosition(dx, dz);
                    if (t < 0 && volcano.inBreach(dx, dz, 0)) {
                        result.lakeSources++;
                        push(best, queue, pos.asLong(), 8);
                    } else if (t >= 0 && VolcanoFeature.breachOffset(volcano, dx, dz) <= VolcanoFeature.TROUGH_HALF + 0.5 && VolcanoFeature.pastStop(volcano, dx, dz) < 0) {
                        result.rowSources++;
                        result.firstRow = Math.min(result.firstRow, Mth.floor(Math.sqrt(dx * dx + dz * dz)));
                        push(best, queue, pos.asLong(), 8);
                    }
                }
            }
        }
        result.lastRow = Mth.floor(rc + stop * result.flank) - 1;
        spread(world, best, queue);
        IntOpenHashSet rows = new IntOpenHashSet();
        for (Long2IntMap.Entry entry : best.long2IntEntrySet()) {
            long key = entry.getLongKey();
            int x = BlockPos.getX(key);
            int y = BlockPos.getY(key);
            int z = BlockPos.getZ(key);
            result.reached++;
            if (unbuilt(world, x, z)) {
                result.unbuilt++;
                example(result, "unbuilt", x, y, z);
                continue;
            }
            double dx = x + 0.5 - volcano.x();
            double dz = z + 0.5 - volcano.z();
            if (volcano.flankPosition(dx, dz) < 0) {
                continue;
            }
            double off = VolcanoFeature.breachOffset(volcano, dx, dz);
            double past = VolcanoFeature.pastStop(volcano, dx, dz);
            result.widest = Math.max(result.widest, off);
            if (off <= VolcanoFeature.TOE_HALF_WIDTH) {
                result.nearestToe = Math.max(result.nearestToe, past);
            }
            if (off > VolcanoFeature.TOE_HALF_WIDTH + SPILL || past >= VolcanoFeature.TOE_LENGTH) {
                result.escaped++;
                example(result, String.format(Locale.ROOT, "outside (%.1f off, %.1f past the stop)", off, past), x, y, z);
            }
            if (covered(world, x, y, z)) {
                result.below++;
                example(result, "under cover", x, y, z);
            }
            if (off <= CHANNEL && past < 0) {
                rows.add(Mth.floor(Math.sqrt(dx * dx + dz * dz)));
            }
        }
        if (result.escaped > 0) {
            VolcanoFeature.Trough trough = VolcanoFeature.trough(field, volcano);
            IntOpenHashSet leaking = new IntOpenHashSet();
            for (Long2IntMap.Entry entry : best.long2IntEntrySet()) {
                long key = entry.getLongKey();
                double dx = BlockPos.getX(key) + 0.5 - volcano.x();
                double dz = BlockPos.getZ(key) + 0.5 - volcano.z();
                if (volcano.flankPosition(dx, dz) >= 0 && VolcanoFeature.breachOffset(volcano, dx, dz) > VolcanoFeature.BANK_OUT + 0.5) {
                    leaking.add(Mth.floor(Math.sqrt(dx * dx + dz * dz)));
                }
            }
            for (int r = trough.first(); r <= trough.lastLava() + 4; r++) {
                StringBuilder row = new StringBuilder(String.format(Locale.ROOT, "r %d floor %d:", r, trough.floorAt(r)));
                for (double off = -4; off <= 4; off += 1) {
                    double a = angle + off / (r + 0.5);
                    int x = Mth.floor(volcano.x() + (r + 0.5) * Math.cos(a));
                    int z = Mth.floor(volcano.z() + (r + 0.5) * Math.sin(a));
                    int ground = world.ground(x, z);
                    char mark = best.containsKey(BlockPos.asLong(x, ground + 1, z)) || world.get(x, ground + 1, z).is(Blocks.LAVA) ? '~' : ' ';
                    row.append(String.format(Locale.ROOT, " %+d%c", ground - trough.floorAt(r), mark));
                }
                row.append(leaking.contains(r) ? "  << flow beyond the banks" : "");
                result.profile.add(row.toString());
            }
        }
        int needed = 0;
        int seen = 0;
        for (int r = result.firstRow; r <= result.lastRow; r++) {
            needed++;
            seen += rows.contains(r) ? 1 : 0;
        }
        result.covered = needed == 0 ? 0 : (double) seen / needed;
        for (int x = Mth.floor(minX); x <= maxX; x++) {
            for (int z = Mth.floor(minZ); z <= maxZ; z++) {
                double dx = x + 0.5 - volcano.x();
                double dz = z + 0.5 - volcano.z();
                if (unbuilt(world, x, z) || volcano.flankPosition(dx, dz) < 0 || !volcano.inBreach(dx, dz, VolcanoFeature.TOE_HALF_WIDTH - 6.0)) {
                    continue;
                }
                double past = VolcanoFeature.pastStop(volcano, dx, dz);
                if (past >= 0 && past < VolcanoFeature.TOE_LENGTH && VolcanoFeature.breachOffset(volcano, dx, dz) <= VolcanoFeature.TOE_CORE) {
                    int ground = world.ground(x, z);
                    for (int y = ground; y > ground - 5; y--) {
                        BlockState state = world.get(x, y, z);
                        if (state == GroundBlocks.LAVA_CRUST || state.is(Blocks.BASALT) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.BLACKSTONE)) {
                            result.toeBlocks++;
                        }
                    }
                }
            }
        }
        return result;
    }

    static void spread(VolcanoPlumbingMetrics.World world, Long2IntOpenHashMap best, LongArrayFIFOQueue queue) {
        while (!queue.isEmpty() && best.size() < CELL_LIMIT) {
            long key = queue.dequeueLong();
            int amount = best.get(key);
            int x = BlockPos.getX(key);
            int y = BlockPos.getY(key);
            int z = BlockPos.getZ(key);
            if (unbuilt(world, x, z)) {
                continue;
            }
            for (Direction side : Direction.values()) {
                if (side == Direction.UP) {
                    continue;
                }
                BlockState next = world.get(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ());
                if (next.is(Blocks.LAVA) && next.getFluidState().isSource()) {
                    push(best, queue, BlockPos.asLong(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ()), 8);
                }
            }
            boolean source = world.get(x, y, z).getFluidState().isSource();
            BlockState under = world.get(x, y - 1, z);
            if (passable(under)) {
                push(best, queue, BlockPos.asLong(x, y - 1, z), 8);
                if (sourcesAround(world, x, y, z) < 3) {
                    continue;
                }
            } else if (!source && under.is(Blocks.LAVA)) {
                continue;
            }
            int spread = amount - 2;
            if (spread <= 0) {
                continue;
            }
            int nearest = 1000;
            List<Direction> ways = new ArrayList<>(4);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                int sx = x + side.getStepX();
                int sz = z + side.getStepZ();
                if (!passable(world.get(sx, y, sz))) {
                    continue;
                }
                int distance = hole(world, sx, y, sz) ? 0 : slope(world, sx, y, sz, 1, side.getOpposite());
                if (distance < nearest) {
                    ways.clear();
                    nearest = distance;
                }
                if (distance <= nearest) {
                    ways.add(side);
                }
            }
            for (Direction side : ways) {
                push(best, queue, BlockPos.asLong(x + side.getStepX(), y, z + side.getStepZ()), spread);
            }
        }
    }

    static void push(Long2IntOpenHashMap best, LongArrayFIFOQueue queue, long key, int amount) {
        if (amount > best.get(key)) {
            best.put(key, amount);
            queue.enqueue(key);
        }
    }

    private static boolean passable(BlockState state) {
        return state.isAir() || state.getFluidState().isEmpty() && !state.blocksMotion() || state.is(Blocks.LAVA) && !state.getFluidState().isSource();
    }

    private static boolean hole(VolcanoPlumbingMetrics.World world, int x, int y, int z) {
        BlockState below = world.get(x, y - 1, z);
        return below.is(Blocks.LAVA) || passable(below);
    }

    private static int slope(VolcanoPlumbingMetrics.World world, int x, int y, int z, int distance, Direction from) {
        int nearest = 1000;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (side == from) {
                continue;
            }
            int nx = x + side.getStepX();
            int nz = z + side.getStepZ();
            if (!passable(world.get(nx, y, nz))) {
                continue;
            }
            if (hole(world, nx, y, nz)) {
                return distance;
            }
            if (distance < 2) {
                nearest = Math.min(nearest, slope(world, nx, y, nz, distance + 1, side.getOpposite()));
            }
        }
        return nearest;
    }

    private static int sourcesAround(VolcanoPlumbingMetrics.World world, int x, int y, int z) {
        int count = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockState state = world.get(x + side.getStepX(), y, z + side.getStepZ());
            count += state.is(Blocks.LAVA) && state.getFluidState().isSource() ? 1 : 0;
        }
        return count;
    }

    private static boolean open(BlockState state) {
        return state.getFluidState().isEmpty() && !state.blocksMotion();
    }

    static boolean covered(VolcanoPlumbingMetrics.World world, int x, int y, int z) {
        for (int up = y + 1; up <= y + COVER_LOOK; up++) {
            if (world.get(x, up, z).blocksMotion()) {
                return true;
            }
        }
        return false;
    }

    static boolean unbuilt(VolcanoPlumbingMetrics.World world, int x, int z) {
        int cx = (x >> 4) - world.c0x();
        int cz = (z >> 4) - world.c0z();
        return cx < 0 || cz < 0 || cx >= world.nx() || cz >= world.nz() || world.chunks()[cz * world.nx() + cx] == null;
    }

    private static void example(Result result, String what, int x, int y, int z) {
        if (result.examples.size() < EXAMPLES) {
            result.examples.add(String.format(Locale.ROOT, "%s at (%d, %d, %d)", what, x, y, z));
        }
    }
}

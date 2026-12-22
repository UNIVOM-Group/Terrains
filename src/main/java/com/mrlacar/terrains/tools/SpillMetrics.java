package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.volcano.Volcano;
import com.mrlacar.terrains.worldgen.volcano.VolcanoFeature;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import com.mrlacar.terrains.worldgen.volcano.VolcanoTerraces;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.BlockPos;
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

final class SpillMetrics {
    private static final int PER_SEED = 4;
    private static final int RING_LIMIT = 40;
    private static final int MARGIN = 24;
    private static final int EXAMPLES = 4;

    private SpillMetrics() {
    }

    private static final class Result {
        long seed;
        int x;
        int z;
        int lavaPools;
        int sources;
        int flowing;
        int inPools;
        int covered;
        int open;
        int unbuilt;
        final List<String> examples = new ArrayList<>();

        String line() {
            String text = String.format(Locale.ROOT, "  seed %d, volcano at (%d, %d): %d lava pools, %d spill sources marked to flow; new flowing lava %d cells: %d in the pools, %d on the open ground outside them, %d under cover (cave or overhang), %d at unbuilt chunks%n",
                    seed, x, z, lavaPools, sources, flowing, inPools, open, covered, unbuilt);
            if (!examples.isEmpty()) {
                text += "    " + String.join("; ", examples) + "\n";
            }
            return text;
        }
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        StringBuilder out = new StringBuilder("Volcano terrace spills: lava marked to flow at the edges of the terrace lava pools, and where its flow can go\n");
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
                progress.accept(String.format(Locale.ROOT, "seed %d: volcano at (%d, %d)", seed, result.x, result.z));
            }
        }
        out.append("Targets\n");
        out.append(target(!results.isEmpty() && results.stream().allMatch(r -> r.covered == 0),
                "no spill lava flows under cover (into caves or under overhangs)  " + results.stream().map(r -> r.covered).toList()));
        out.append(target(!results.isEmpty() && results.stream().allMatch(r -> r.open == 0 && r.unbuilt == 0),
                "spill lava stays in its pools  " + results.stream().map(r -> r.open + r.unbuilt).toList()));
        out.append(String.format(Locale.ROOT, "  (%d volcanoes, %.0f s)%n", results.size(), (System.nanoTime() - start) / 1.0e9));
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
                    if (volcano != null && volcano.pools(field).stream().filter(VolcanoTerraces.Pool::lava).count() >= 2) {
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
        List<VolcanoTerraces.Pool> pools = volcano.pools(field);
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (VolcanoTerraces.Pool pool : pools) {
            if (!pool.lava()) {
                continue;
            }
            result.lavaPools++;
            double reach = pool.reach() + MARGIN;
            minX = Math.min(minX, volcano.x() + pool.x() - reach);
            maxX = Math.max(maxX, volcano.x() + pool.x() + reach);
            minZ = Math.min(minZ, volcano.z() + pool.z() - reach);
            maxZ = Math.max(maxZ, volcano.z() + pool.z() + reach);
        }
        int c0x = Math.floorDiv(Mth.floor(minX), 16);
        int c0z = Math.floorDiv(Mth.floor(minZ), 16);
        int nx = Math.floorDiv(Mth.ceil(maxX), 16) - c0x + 1;
        int nz = Math.floorDiv(Mth.ceil(maxZ), 16) - c0z + 1;
        ProtoChunk[] chunks = new ProtoChunk[nx * nz];
        Parallel.forEachRow(nx * nz, i -> {
            CarvedChunks.Chunk chunk = maker.prepare(c0x + i % nx, c0z + i / nx);
            maker.carve(chunk, maker.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
            VolcanoFeature.apply(chunk.chunk(), field);
            chunks[i] = chunk.chunk();
        }, Parallel.Progress.NONE);
        VolcanoPlumbingMetrics.World world = new VolcanoPlumbingMetrics.World(chunks, c0x, c0z, nx, nz, heights.getMinBuildHeight(), heights.getMaxBuildHeight());
        Long2IntOpenHashMap best = new Long2IntOpenHashMap();
        best.defaultReturnValue(0);
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        for (ProtoChunk chunk : chunks) {
            ShortList[] lists = chunk.getPostProcessing();
            for (int s = 0; s < lists.length; s++) {
                if (lists[s] == null) {
                    continue;
                }
                for (int k = 0; k < lists[s].size(); k++) {
                    BlockPos pos = ProtoChunk.unpackOffsetCoordinates(lists[s].getShort(k), chunk.getSectionYFromSectionIndex(s), chunk.getPos());
                    if (!world.get(pos.getX(), pos.getY(), pos.getZ()).is(Blocks.LAVA)) {
                        continue;
                    }
                    VolcanoTerraces.Pool pool = VolcanoTerraces.inside(pools, pos.getX() - volcano.x(), pos.getZ() - volcano.z());
                    if (pool != null && pool.lava() && pos.getY() > pool.floor() && pos.getY() <= pool.level()) {
                        result.sources++;
                        BreachMetrics.push(best, queue, pos.asLong(), 8);
                    }
                }
            }
        }
        BreachMetrics.spread(world, best, queue);
        for (Long2IntMap.Entry entry : best.long2IntEntrySet()) {
            long key = entry.getLongKey();
            int x = BlockPos.getX(key);
            int y = BlockPos.getY(key);
            int z = BlockPos.getZ(key);
            BlockState here = world.get(x, y, z);
            if (here.is(Blocks.LAVA) && here.getFluidState().isSource()) {
                continue;
            }
            result.flowing++;
            if (BreachMetrics.unbuilt(world, x, z)) {
                result.unbuilt++;
                example(result, "unbuilt", x, y, z);
                continue;
            }
            if (BreachMetrics.covered(world, x, y, z)) {
                result.covered++;
                example(result, "under cover", x, y, z);
            } else if (VolcanoTerraces.inside(pools, x - volcano.x(), z - volcano.z()) != null) {
                result.inPools++;
            } else {
                result.open++;
                example(result, "outside the pools", x, y, z);
            }
        }
        return result;
    }

    private static void example(Result result, String what, int x, int y, int z) {
        if (result.examples.size() < EXAMPLES) {
            result.examples.add(String.format(Locale.ROOT, "%s at (%d, %d, %d)", what, x, y, z));
        }
    }
}

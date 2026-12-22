package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.TerrainLandforms;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.volcano.HotSpringFeature;
import com.mrlacar.terrains.worldgen.volcano.Volcano;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import com.mrlacar.terrains.worldgen.volcano.VolcanoHighland;
import com.mrlacar.terrains.worldgen.volcano.VolcanoMesa;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

final class VolcanoLandMetrics {
    private static final int BINS = 10;
    private static final int GRID = 4;
    private static final int MARGIN = 24;
    private static final int MASK = 64;
    private static final int POOL_MIN = 6;
    private static final int STEP_MIN = 4;
    private static final double RIVERS_CLEAR = 0.0;
    private static final double CONTINENTS_CLEAR = -0.08;
    private static final double MESAS_SHARE = 0.8;
    private static final double FOOT_RISE_MIN = 14;
    private static final double FOOT_RISE_MAX = 48;
    private static final double EDGE_RISE_MAX = 2;
    private static final double LOWER_SLOPE_MIN = 14;
    private static final double LOWER_SLOPE_MAX = 25;
    private static final double GROUND_FOOT = 0.65;
    private static final double GROUND_EDGE = 0.05;
    private static final double FILLED_MAX = 0.03;
    private static final double LIFTED = 1.0;
    private static final int LEAK_EXAMPLES = 3;
    private static final double WIDTH_MIN = 90;
    private static final double WIDTH_MAX = 160;
    private static final int HEIGHT_MIN = 36;
    private static final int HEIGHT_MAX = 70;
    private static final double SPRINGS_MIN = 0.15;
    private static final double SPRINGS_MAX = 0.25;
    private static final List<Block> KINDS = List.of(GroundBlocks.ASH.getBlock(), GroundBlocks.PUMICE.getBlock(), Blocks.TUFF, Blocks.COARSE_DIRT, Blocks.BASALT, Blocks.BLACKSTONE,
            GroundBlocks.BLACK_SAND.getBlock(), Blocks.SAND, Blocks.GRAVEL);
    private static final Set<Block> VOLCANIC = Set.of(Blocks.TUFF, Blocks.GRAVEL, Blocks.COARSE_DIRT, Blocks.BASALT, Blocks.BLACKSTONE,
            GroundBlocks.ASH.getBlock(), GroundBlocks.PUMICE.getBlock(), GroundBlocks.BLACK_SAND.getBlock());

    private VolcanoLandMetrics() {
    }

    record Mesa(double width, int height, int p10, int p90, int level, double springs, int pools, int steps, int fans, int leaks, int cascades, String leak) {
        String describe() {
            return String.format(Locale.ROOT, "top %.0f across, %d above the land around, level p10 %+d p90 %+d; springs on %.1f %% of the top in %d pools; %d terraced flanks with %d water steps, "
                    + "%d cascades; leaks %d%s", this.width, this.height, this.p10 - this.level, this.p90 - this.level, 100 * this.springs, this.pools, this.fans, this.steps, this.cascades,
                    this.leaks, this.leak);
        }
    }

    record Result(double foot, double reach, double[] rise, double[] ground, long naturalWet, long filled, List<Mesa> mesas, double featureMs, long[][] kinds) {
        String describe() {
            StringBuilder out = new StringBuilder();
            out.append(String.format(Locale.ROOT, "    highland: planned %.0f blocks at the foot, reaching %.0f blocks out; rise above the natural land from the foot to the edge, by tenths:", this.foot, this.reach));
            for (double value : this.rise) {
                out.append(String.format(Locale.ROOT, " %.0f", value));
            }
            out.append("; volcanic ground %:");
            for (double value : this.ground) {
                out.append(String.format(Locale.ROOT, " %.0f", 100 * value));
            }
            out.append(String.format(Locale.ROOT, "; natural water filled in %d of %d columns%n", this.filled, this.naturalWet));
            for (int wet = 0; wet < 2; wet++) {
                out.append(wet == 0 ? "    dry ground of the highland %:" : "    beds of its water %:");
                for (int k = 0; k < KINDS.size(); k++) {
                    out.append(String.format(Locale.ROOT, " %s %.1f", KINDS.get(k).builtInRegistryHolder().key().location().getPath(), 100.0 * this.kinds[wet][k] / Math.max(1, this.kinds[wet][KINDS.size()])));
                }
                out.append(String.format(Locale.ROOT, " (%d columns)%n", this.kinds[wet][KINDS.size()]));
            }
            for (Mesa mesa : this.mesas) {
                out.append("    mesa: ").append(mesa.describe()).append('\n');
            }
            return out.toString();
        }
    }

    static Result measure(Volcano volcano, VolcanoField field, GeneratorProbe probe, CarvedChunks maker, RegistryAccess access, long seed) {
        NormalNoise noise = field.noise();
        VolcanoHighland highland = volcano.highland();
        List<VolcanoMesa> mesas = volcano.mesas(field);
        NoiseGeneratorSettings settings = probe.generator().generatorSettings().value();
        DensityFunction base = wired(access, settings, TerrainLandforms.BASE_OFFSET, seed);
        DensityFunction rivers = wired(access, settings, "terrains:overworld/river_ridges", seed);
        DensityFunction biomes = wired(access, settings, TerrainLandforms.VOLCANO_BIOME, seed);
        DensityFunction lift = wired(access, settings, TerrainLandforms.VOLCANO_LIFT, seed);
        double span = volcano.farthest() + MARGIN;
        int c0x = Math.floorDiv(Mth.floor(volcano.x() - span), 16);
        int c0z = Math.floorDiv(Mth.floor(volcano.z() - span), 16);
        int chunks = Math.floorDiv(Mth.ceil(volcano.x() + span), 16) - c0x + 1;
        int size = chunks * 16;
        int x0 = c0x * 16;
        int z0 = c0z * 16;
        int cells = size / GRID;
        float[] natural = new float[cells * cells];
        float[] river = new float[cells * cells];
        byte[] special = new byte[cells * cells];
        boolean[] lifted = new boolean[cells * cells];
        Parallel.forEachRow(cells, j -> {
            for (int i = 0; i < cells; i++) {
                DensityFunction.FunctionContext at = new DensityFunction.SinglePointContext(x0 + i * GRID, 0, z0 + j * GRID);
                natural[j * cells + i] = (float) TerrainShape.surfaceFor(128 * (1 + base.compute(at)));
                river[j * cells + i] = (float) (probe.continentalness(x0 + i * GRID, z0 + j * GRID) < CONTINENTS_CLEAR ? -2 : rivers.compute(at));
                special[j * cells + i] = (byte) Math.round(biomes.compute(at));
                lifted[j * cells + i] = 128 * lift.compute(at) >= LIFTED;
            }
        }, Parallel.Progress.NONE);

        short[] ground = new short[size * size];
        byte[] cover = new byte[size * size];
        byte[] kind = new byte[size * size];
        AtomicLong spent = new AtomicLong();
        Parallel.forEachRow(chunks * chunks, index -> {
            int cx = index % chunks;
            int cz = index / chunks;
            ProtoChunk chunk = maker.prepare(c0x + cx, c0z + cz).chunk();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int at = (cz * 16 + z) * size + cx * 16 + x;
                    int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
                    BlockState state = chunk.getSection(chunk.getSectionIndex(top)).getBlockState(x, top & 15, z);
                    ground[at] = (short) top;
                    cover[at] = (byte) (!state.getFluidState().isEmpty() ? 2 : VOLCANIC.contains(state.getBlock()) ? 1 : 0);
                    int floor = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                    kind[at] = (byte) KINDS.indexOf(chunk.getSection(chunk.getSectionIndex(floor)).getBlockState(x, floor & 15, z).getBlock());
                }
            }
        }, Parallel.Progress.NONE);

        List<IntArrayList> rises = new ArrayList<>();
        for (int k = 0; k < BINS; k++) {
            rises.add(new IntArrayList());
        }
        long[] dry = new long[BINS];
        long[] volcanic = new long[BINS];
        long naturalWet = 0;
        long filled = 0;
        long[][] kinds = new long[2][KINDS.size() + 1];
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                double dx = x0 + x - volcano.x();
                double dz = z0 + z - volcano.z();
                double angle = Math.atan2(dz, dx);
                double beyond = Math.sqrt(dx * dx + dz * dz) - volcano.radiusAt(angle);
                double u = beyond / highland.reachAt(angle);
                if (u < 0 || u >= 1) {
                    continue;
                }
                int cell = (z / GRID) * cells + x / GRID;
                int at = z * size + x;
                int wet = cover[at] == 2 ? 1 : 0;
                kinds[wet][KINDS.size()]++;
                if (kind[at] >= 0) {
                    kinds[wet][kind[at]]++;
                }
                int bin = (int) (u * BINS);
                if (natural[cell] < 61) {
                    naturalWet++;
                    if (cover[at] != 2 && lifted[cell]) {
                        filled++;
                    }
                    continue;
                }
                if (special[cell] != 0 || cover[at] == 2) {
                    continue;
                }
                dry[bin]++;
                if (cover[at] == 1) {
                    volcanic[bin]++;
                }
                if (river[cell] >= RIVERS_CLEAR && x % GRID == 2 && z % GRID == 2) {
                    rises.get(bin).add(Math.round(10 * (ground[at] + 1 - natural[cell])));
                }
            }
        }
        double[] rise = new double[BINS];
        double[] shares = new double[BINS];
        for (int k = 0; k < BINS; k++) {
            IntArrayList list = rises.get(k);
            list.sort(null);
            rise[k] = list.isEmpty() ? Double.NaN : list.getInt(list.size() / 2) / 10.0;
            shares[k] = (double) volcanic[k] / Math.max(1, dry[k]);
        }

        List<Mesa> measured = new ArrayList<>();
        int built = 0;
        for (VolcanoMesa mesa : mesas) {
            int m0x = Math.floorDiv(Mth.floor(mesa.x() - mesa.reach()), 16);
            int m0z = Math.floorDiv(Mth.floor(mesa.z() - mesa.reach()), 16);
            int m1x = Math.floorDiv(Mth.ceil(mesa.x() + mesa.reach()), 16);
            int m1z = Math.floorDiv(Mth.ceil(mesa.z() + mesa.reach()), 16);
            built += (m1x - m0x + 1) * (m1z - m0z + 1);
            measured.add(mesa(mesa, noise, field, maker, m0x, m0z, m1x - m0x + 1, m1z - m0z + 1, spent));
        }
        return new Result(highland.foot(), highland.reach(), rise, shares, naturalWet, filled, measured, built == 0 ? 0 : spent.get() / 1.0e6 / built, kinds);
    }

    private static DensityFunction wired(RegistryAccess access, NoiseGeneratorSettings settings, String name, long seed) {
        return Densities.wired(access, settings, Densities.decode(access, "\"" + name + "\""), seed);
    }

    private static Mesa mesa(VolcanoMesa mesa, NormalNoise noise, VolcanoField field, CarvedChunks maker, int c0x, int c0z, int nx, int nz, AtomicLong spent) {
        int sx = nx * 16;
        int sz = nz * 16;
        int x0 = c0x * 16;
        int z0 = c0z * 16;
        int bottom = mesa.level() - MASK + 4;
        short[] ground = new short[sx * sz];
        long[] holds = new long[sx * sz];
        long[] water = new long[sx * sz];
        long[] falling = new long[sx * sz];
        Parallel.forEachRow(nx * nz, index -> {
            int cx = index % nx;
            int cz = index / nx;
            if (!mesa.touches(new ChunkPos(c0x + cx, c0z + cz))) {
                return;
            }
            CarvedChunks.Chunk made = maker.prepare(c0x + cx, c0z + cz);
            maker.carve(made, maker.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
            ProtoChunk chunk = made.chunk();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    ground[(cz * 16 + z) * sx + cx * 16 + x] = (short) chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                }
            }
            long[] before = new long[256];
            for (int y = 0; y < MASK; y++) {
                LevelChunkSection blocks = chunk.getSection(chunk.getSectionIndex(bottom + y));
                for (int i = 0; i < 256; i++) {
                    if (!blocks.getFluidState(i & 15, (bottom + y) & 15, i >> 4).isEmpty()) {
                        before[i] |= 1L << y;
                    }
                }
            }
            long begin = System.nanoTime();
            HotSpringFeature.apply(chunk, field);
            spent.addAndGet(System.nanoTime() - begin);
            ShortList[] marked = chunk.getPostProcessing();
            for (int y = 0; y < MASK; y++) {
                int section = chunk.getSectionIndex(bottom + y);
                LevelChunkSection blocks = chunk.getSection(section);
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = blocks.getBlockState(x, (bottom + y) & 15, z);
                        int at = (cz * 16 + z) * sx + cx * 16 + x;
                        boolean wet = state.is(Blocks.WATER) || state.is(Blocks.BUBBLE_COLUMN);
                        if (wet && state.getFluidState().isSource() && (before[z << 4 | x] & 1L << y) == 0) {
                            water[at] |= 1L << y;
                            if (marked[section] != null && marked[section].contains((short) (x | ((bottom + y) & 15) << 4 | z << 8))) {
                                falling[at] |= 1L << y;
                            }
                        }
                        if (wet || !state.isAir()) {
                            holds[at] |= 1L << y;
                        }
                    }
                }
            }
        }, Parallel.Progress.NONE);

        IntArrayList tops = new IntArrayList();
        IntArrayList around = new IntArrayList();
        int area = 0;
        int springs = 0;
        int leaks = 0;
        int cascades = 0;
        StringBuilder leak = new StringBuilder();
        boolean[] pool = new boolean[sx * sz];
        int[] steps = new int[MASK];
        for (int z = 1; z < sz - 1; z++) {
            for (int x = 1; x < sx - 1; x++) {
                int at = z * sx + x;
                double edge = mesa.edge(noise, x0 + x, z0 + z);
                if (edge < 0) {
                    area++;
                    if (edge < -6 && mesa.onUpperTier(noise, x0 + x, z0 + z)) {
                        tops.add(ground[at]);
                    }
                    if (water[at] != 0) {
                        springs++;
                        pool[at] = true;
                    }
                } else if (edge >= 55 && edge < 75) {
                    around.add(ground[at]);
                }
                int terrace = mesa.terrace(noise, x0 + x, z0 + z);
                if (edge >= 0 && (terrace == VolcanoMesa.NONE || edge > 75)) {
                    continue;
                }
                if (terrace >= 0 && terrace < MASK && (water[at] & ~falling[at]) != 0) {
                    steps[terrace]++;
                }
                if (falling[at] != 0) {
                    cascades++;
                }
                for (int y = 1; y < MASK; y++) {
                    long bit = 1L << y;
                    if ((water[at] & bit) == 0 || (falling[at] & bit) != 0) {
                        continue;
                    }
                    if ((holds[at] & bit >>> 1) == 0 || (holds[at - 1] & bit) == 0 || (holds[at + 1] & bit) == 0
                            || (holds[at - sx] & bit) == 0 || (holds[at + sx] & bit) == 0) {
                        leaks++;
                        if (leaks <= LEAK_EXAMPLES) {
                            leak.append(String.format(Locale.ROOT, " (%d, %d, %d) edge %.1f terrace %d ground %d below %b sides %b %b %b %b;", x0 + x, bottom + y, z0 + z, edge, terrace,
                                    ground[at], (holds[at] & bit >>> 1) != 0, (holds[at - 1] & bit) != 0, (holds[at + 1] & bit) != 0, (holds[at - sx] & bit) != 0,
                                    (holds[at + sx] & bit) != 0));
                        }
                    }
                }
            }
        }
        tops.sort(null);
        around.sort(null);
        int stepCount = 0;
        for (int count : steps) {
            stepCount += count >= STEP_MIN ? 1 : 0;
        }
        int p10 = tops.isEmpty() ? 0 : tops.getInt(tops.size() / 10);
        int p50 = tops.isEmpty() ? 0 : tops.getInt(tops.size() / 2);
        int p90 = tops.isEmpty() ? 0 : tops.getInt(tops.size() * 9 / 10);
        return new Mesa(2 * Math.sqrt(area / Math.PI), around.isEmpty() ? 0 : p50 - around.getInt(around.size() / 2), p10, p90, mesa.level(),
                (double) springs / Math.max(1, area), pools(pool, sx, sz), stepCount, mesa.fans().length, leaks, cascades, leak.toString());
    }

    private static int pools(boolean[] wet, int sx, int sz) {
        int count = 0;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int i = 0; i < wet.length; i++) {
            if (!wet[i]) {
                continue;
            }
            int found = 0;
            wet[i] = false;
            queue.add(i);
            while (!queue.isEmpty()) {
                int at = queue.poll();
                found++;
                int x = at % sx;
                int z = at / sx;
                int[] next = {x > 0 ? at - 1 : -1, x < sx - 1 ? at + 1 : -1, z > 0 ? at - sx : -1, z < sz - 1 ? at + sx : -1};
                for (int other : next) {
                    if (other >= 0 && wet[other]) {
                        wet[other] = false;
                        queue.add(other);
                    }
                }
            }
            count += found >= POOL_MIN ? 1 : 0;
        }
        return count;
    }

    static final class Census {
        int volcanoes;
        int[] byCount = new int[4];
        final List<Double> widths = new ArrayList<>();
        int fans;
        double planMs;
        double planMsMax;

        void add(VolcanoField field, List<Volcano> found) {
            for (Volcano volcano : found) {
                long begin = System.nanoTime();
                List<VolcanoMesa> mesas = volcano.mesas(field);
                double ms = (System.nanoTime() - begin) / 1.0e6;
                this.planMs += ms;
                this.planMsMax = Math.max(this.planMsMax, ms);
                this.volcanoes++;
                this.byCount[Math.min(3, mesas.size())]++;
                for (VolcanoMesa mesa : mesas) {
                    this.widths.add((double) mesa.width());
                    this.fans += mesa.fans().length;
                }
            }
        }
    }

    static String targets(Census census, List<Result> results, List<Double> lowerSlopes) {
        StringBuilder out = new StringBuilder();
        double[] widths = census.widths.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        double several = (double) (census.byCount[2] + census.byCount[3]) / Math.max(1, census.volcanoes);
        out.append(String.format(Locale.ROOT, "  info  mesas of all %d volcanoes: none %d, one %d, two %d, three %d; planned widths p10 %.0f p50 %.0f p90 %.0f; terraced flanks %.1f per mesa; planning %.1f ms per volcano (max %.0f)%n",
                census.volcanoes, census.byCount[0], census.byCount[1], census.byCount[2], census.byCount[3], quantile(widths, 0.1), quantile(widths, 0.5), quantile(widths, 0.9),
                (double) census.fans / Math.max(1, widths.length), census.planMs / Math.max(1, census.volcanoes), census.planMsMax));
        out.append(line(several >= MESAS_SHARE, String.format(Locale.ROOT, "volcanoes with two or three mesas, %.0f %%+  [%.0f %%]", 100 * MESAS_SHARE, 100 * several)));
        int slopes = 0;
        for (double slope : lowerSlopes) {
            slopes += slope >= LOWER_SLOPE_MIN && slope <= LOWER_SLOPE_MAX ? 1 : 0;
        }
        out.append(line(slopes == lowerSlopes.size(), String.format(Locale.ROOT, "lower half of the cone eased to %.0f-%.0f deg where its foot is dry land  [%d of %d]", LOWER_SLOPE_MIN, LOWER_SLOPE_MAX, slopes, lowerSlopes.size())));
        int foot = 0;
        int edge = 0;
        int covered = 0;
        int bare = 0;
        long wet = 0;
        long filled = 0;
        int mesas = 0;
        int wide = 0;
        int tall = 0;
        int springs = 0;
        int dryLeaks = 0;
        int leaks = 0;
        double ms = 0;
        for (Result r : results) {
            foot += r.rise()[0] >= FOOT_RISE_MIN && r.rise()[0] <= FOOT_RISE_MAX ? 1 : 0;
            edge += Math.abs(r.rise()[BINS - 1]) <= EDGE_RISE_MAX ? 1 : 0;
            covered += r.ground()[0] >= GROUND_FOOT ? 1 : 0;
            bare += r.ground()[BINS - 1] <= GROUND_EDGE ? 1 : 0;
            wet += r.naturalWet();
            filled += r.filled();
            ms = Math.max(ms, r.featureMs());
            for (Mesa mesa : r.mesas()) {
                mesas++;
                wide += mesa.width() >= WIDTH_MIN && mesa.width() <= WIDTH_MAX ? 1 : 0;
                tall += mesa.height() >= HEIGHT_MIN && mesa.height() <= HEIGHT_MAX ? 1 : 0;
                springs += mesa.springs() >= SPRINGS_MIN && mesa.springs() <= SPRINGS_MAX ? 1 : 0;
                dryLeaks += mesa.leaks() == 0 ? 1 : 0;
                leaks += mesa.leaks();
            }
        }
        int n = results.size();
        out.append(line(foot == n, String.format(Locale.ROOT, "the land at the foot stands %.0f-%.0f above the natural land  [%d of %d]", FOOT_RISE_MIN, FOOT_RISE_MAX, foot, n)));
        out.append(line(edge == n, String.format(Locale.ROOT, "the highland's outer edge meets the natural land within %.0f blocks  [%d of %d]", EDGE_RISE_MAX, edge, n)));
        out.append(line(covered == n, String.format(Locale.ROOT, "volcanic ground on %.0f %%+ of the land at the foot  [%d of %d]", 100 * GROUND_FOOT, covered, n)));
        out.append(line(bare == n, String.format(Locale.ROOT, "volcanic ground on at most %.0f %% at the outer edge  [%d of %d]", 100 * GROUND_EDGE, bare, n)));
        out.append(line(filled <= FILLED_MAX * wet, String.format(Locale.ROOT, "rivers, lakes and sea kept: at most %.0f %% of the natural water filled in  [%d of %d columns]", 100 * FILLED_MAX, filled, wet)));
        out.append(line(wide == mesas, String.format(Locale.ROOT, "mesa tops %.0f-%.0f across  [%d of %d]", WIDTH_MIN, WIDTH_MAX, wide, mesas)));
        out.append(line(tall == mesas, String.format(Locale.ROOT, "mesa tops %d-%d above the land around  [%d of %d]", HEIGHT_MIN, HEIGHT_MAX, tall, mesas)));
        out.append(line(springs == mesas, String.format(Locale.ROOT, "hot springs on %.0f-%.0f %% of the mesa tops  [%d of %d]", 100 * SPRINGS_MIN, 100 * SPRINGS_MAX, springs, mesas)));
        out.append(line(leaks == 0, String.format(Locale.ROOT, "hot springs do not leak  [%d of %d mesas dry, %d leaking blocks]", dryLeaks, mesas, leaks)));
        out.append(String.format(Locale.ROOT, "  info  hot spring feature at most %.2f ms per chunk around a mesa on one thread%n", ms));
        return out.toString();
    }

    private static String line(boolean pass, String text) {
        return "  " + (pass ? "PASS" : "FAIL") + "  " + text + "\n";
    }

    private static double quantile(double[] sorted, double p) {
        return sorted.length == 0 ? Double.NaN : sorted[Math.min(sorted.length - 1, (int) Math.floor(p * sorted.length))];
    }
}

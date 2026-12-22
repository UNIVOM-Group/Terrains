package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.volcano.Volcano;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import com.mrlacar.terrains.worldgen.volcano.VolcanoTerraces;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class VolcanoTerracesMetrics {
    static final int SPRINGS_MIN = 3;
    static final double SPRINGS_MEAN = 4;
    static final int CHAINS_MIN = 2;
    static final double CHAINS_MEAN = 3;
    static final double INTACT = 0.95;
    static final double RIMS = 0.9;
    static final double RINGS = 0.6;
    static final int FIT_P90 = 2;
    static final double OVER_SHARE = 0.01;
    static final int OVER_MAX = 8;
    static final double FAR_OVER_SHARE = 0.005;
    static final double ASH_UNTIL = 0.45;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private VolcanoTerracesMetrics() {
    }

    record Result(int springs, int chains, int springSteps, int lavaSteps, int pools, int intact, int leaks, int rimColumns, int rimGood, int ringColumns,
                  int ringGood, int vents, int bubbling, int pairs, int spilling, int fitP50, int fitP90, int fitMax, int wallMax, int digMax, int wallOver, int digOver,
                  int interior, int ashMisses, Map<String, Integer> notes) {
        double rimShare() {
            return (double) this.rimGood / Math.max(1, this.rimColumns);
        }

        double ringShare() {
            return (double) this.ringGood / Math.max(1, this.ringColumns);
        }

        String describe() {
            return String.format(Locale.ROOT, "    terraces: hot springs %d (%d pools), lava pool chains %d (%d pools); pools full %d of %d, leaks %d; rims right %.0f %%, "
                            + "mineral ring %.0f %%; bubbling vents %d of %d; steps spilling %d of %d; level off the ground p50 %d, p90 %d, max %d; "
                            + "walls up to %d, pits up to %d; lava outside the ash zone %d columns; %s%n",
                    this.springs, this.springSteps, this.chains, this.lavaSteps, this.intact, this.pools, this.leaks, 100 * rimShare(), 100 * ringShare(),
                    this.bubbling, this.vents, this.spilling, this.pairs, this.fitP50, this.fitP90, this.fitMax, this.wallMax, this.digMax, this.ashMisses, this.notes);
        }
    }

    private static String beside(List<VolcanoTerraces.Pool> pools, VolcanoTerraces.Pool pool, @Nullable VolcanoTerraces.Pool next, double dx, double dz) {
        if (next == pool) {
            return "its own water";
        }
        if (next != null) {
            return "a higher pool";
        }
        if (pool.edge(dx, dz) < VolcanoTerraces.RIM) {
            for (VolcanoTerraces.Pool other : pools) {
                if (other != pool && other.edge(dx, dz) < VolcanoTerraces.RIM && other.level() > pool.level()) {
                    return "a rim shared with a higher pool";
                }
            }
            return "its rim";
        }
        for (VolcanoTerraces.Pool other : pools) {
            if (other != pool && other.edge(dx, dz) < VolcanoTerraces.RIM) {
                return "another pool's rim";
            }
        }
        return "ground past its rim";
    }

    static Result measure(Volcano volcano, VolcanoField field, List<VolcanoTerraces.Pool> pools, VolcanoPlumbingMetrics.World world) {
        Map<String, Integer> notes = new TreeMap<>();
        VolcanoTerraces.plan(volcano, field, notes);
        Map<Integer, List<VolcanoTerraces.Pool>> byChain = new TreeMap<>();
        for (VolcanoTerraces.Pool pool : pools) {
            byChain.computeIfAbsent(pool.chain(), key -> new ArrayList<>()).add(pool);
        }
        int springs = 0;
        int chains = 0;
        int springSteps = 0;
        int lavaSteps = 0;
        for (List<VolcanoTerraces.Pool> chain : byChain.values()) {
            if (chain.get(0).lava()) {
                chains++;
                lavaSteps += chain.size();
            } else {
                springs++;
                springSteps += chain.size();
            }
        }

        int intact = 0;
        int leaks = 0;
        int vents = 0;
        int bubbling = 0;
        int digMax = 0;
        int digOver = 0;
        int interior = 0;
        int ashMisses = 0;
        IntArrayList fits = new IntArrayList();
        for (VolcanoTerraces.Pool pool : pools) {
            int cx = volcano.x() + (int) Math.round(pool.x());
            int cz = volcano.z() + (int) Math.round(pool.z());
            fits.add(Math.abs(pool.level() - world.ground(cx, cz)));
            int r = (int) Math.ceil(pool.radius() * 1.22) + 1;
            int columns = 0;
            int full = 0;
            boolean bubbles = false;
            for (int z = cz - r; z <= cz + r; z++) {
                for (int x = cx - r; x <= cx + r; x++) {
                    double dx = x - volcano.x();
                    double dz = z - volcano.z();
                    if (VolcanoTerraces.inside(pools, dx, dz) != pool) {
                        continue;
                    }
                    columns++;
                    BlockState top = world.get(x, pool.level(), z);
                    if (pool.lava() ? top.is(Blocks.LAVA) : top.is(Blocks.WATER) || top.is(Blocks.BUBBLE_COLUMN)) {
                        full++;
                    }
                    bubbles |= top.is(Blocks.BUBBLE_COLUMN);
                    int dig = world.ground(x, z) - pool.level();
                    interior++;
                    digMax = Math.max(digMax, dig);
                    if (dig > VolcanoTerraces.DIG_MAX) {
                        digOver++;
                    }
                    if (pool.lava() && volcano.flankPosition(dx, dz) > ASH_UNTIL) {
                        ashMisses++;
                    }
                    for (int y = pool.floor() + 1; y <= pool.level(); y++) {
                        for (int[] side : SIDES) {
                            int nx = x + side[0];
                            int nz = z + side[1];
                            VolcanoTerraces.Pool next = VolcanoTerraces.inside(pools, nx - volcano.x(), nz - volcano.z());
                            if (next != null && next.level() < pool.level()) {
                                continue;
                            }
                            BlockState state = world.get(nx, y, nz);
                            boolean same = pool.lava() ? state.is(Blocks.LAVA) : state.is(Blocks.WATER) || state.is(Blocks.BUBBLE_COLUMN);
                            if (!same && (state.isAir() || state.canBeReplaced() || !state.getFluidState().isEmpty())) {
                                leaks++;
                                notes.merge((pool.lava() ? "lava" : "spring") + " leak into " + (state.isAir() ? "air" : !state.getFluidState().isEmpty() ? "fluid" : "plant")
                                        + (y == pool.level() ? " at the top" : " below the top") + " of " + beside(pools, pool, next, nx - volcano.x(), nz - volcano.z()), 1, Integer::sum);
                            }
                        }
                    }
                }
            }
            if (columns > 0 && full >= INTACT * columns) {
                intact++;
            }
            if (!pool.lava() && pool.step() == 0) {
                vents++;
                if (bubbles) {
                    bubbling++;
                }
            }
        }

        int rimColumns = 0;
        int rimGood = 0;
        int ringColumns = 0;
        int ringGood = 0;
        int wallMax = 0;
        int wallOver = 0;
        String highWall = null;
        Set<Long> seen = new HashSet<>();
        for (VolcanoTerraces.Pool pool : pools) {
            int cx = volcano.x() + (int) Math.round(pool.x());
            int cz = volcano.z() + (int) Math.round(pool.z());
            int r = (int) Math.ceil(pool.reach());
            for (int z = cz - r; z <= cz + r; z++) {
                for (int x = cx - r; x <= cx + r; x++) {
                    if (!seen.add(((long) x << 32) ^ (z & 0xFFFFFFFFL))) {
                        continue;
                    }
                    double dx = x - volcano.x();
                    double dz = z - volcano.z();
                    if (VolcanoTerraces.inside(pools, dx, dz) != null) {
                        continue;
                    }
                    VolcanoTerraces.Pool rim = null;
                    VolcanoTerraces.Pool ring = null;
                    double ringEdge = Double.MAX_VALUE;
                    for (VolcanoTerraces.Pool other : pools) {
                        double edge = other.edge(dx, dz);
                        if (edge < VolcanoTerraces.RIM) {
                            if (rim == null || other.level() > rim.level()) {
                                rim = other;
                            }
                        } else if (edge < VolcanoTerraces.RIM + (other.lava() ? VolcanoTerraces.LAVA_RING : VolcanoTerraces.RING) && edge < ringEdge) {
                            ring = other;
                            ringEdge = edge;
                        }
                    }
                    int ground = world.ground(x, z);
                    if (rim != null) {
                        rimColumns++;
                        BlockState top = topSolid(world, x, z, Math.max(ground, rim.level()) + 2, Math.min(ground, rim.level()) - 2);
                        if (rim.lava() ? top.is(Blocks.BASALT) || top.is(Blocks.BLACKSTONE) : top == GroundBlocks.TRAVERTINE) {
                            rimGood++;
                        }
                        int wall = rim.level() - ground;
                        if (wall > OVER_MAX) {
                            notes.merge("wall over " + OVER_MAX, 1, Integer::sum);
                            if (wall > wallMax) {
                                highWall = String.format(Locale.ROOT, "wall of %d at (%d, %d, %d)", wall, x, rim.level(), z);
                            }
                        }
                        wallMax = Math.max(wallMax, wall);
                        if (wall > VolcanoTerraces.WALL_MAX) {
                            wallOver++;
                        }
                    } else if (ring != null && !ring.lava()) {
                        BlockState top = world.get(x, ground, z);
                        if (top.isAir() || !top.getFluidState().isEmpty()) {
                            continue;
                        }
                        ringColumns++;
                        if (top == GroundBlocks.ORANGE_MAT || top == GroundBlocks.YELLOW_MAT || top.is(Blocks.CALCITE)) {
                            ringGood++;
                        }
                    }
                }
            }
        }

        if (highWall != null) {
            notes.put(highWall, 1);
        }
        int pairs = 0;
        int spilling = 0;
        for (List<VolcanoTerraces.Pool> chain : byChain.values()) {
            for (int k = 0; k + 1 < chain.size(); k++) {
                pairs++;
                if (spills(volcano, pools, chain.get(k), chain.get(k + 1), world)) {
                    spilling++;
                }
            }
        }

        fits.sort(null);
        int fitP50 = fits.isEmpty() ? 0 : fits.getInt(fits.size() / 2);
        int fitP90 = fits.isEmpty() ? 0 : fits.getInt(Math.min(fits.size() - 1, (int) Math.floor(0.9 * fits.size())));
        int fitMax = fits.isEmpty() ? 0 : fits.getInt(fits.size() - 1);
        return new Result(springs, chains, springSteps, lavaSteps, pools.size(), intact, leaks, rimColumns, rimGood, ringColumns, ringGood, vents, bubbling,
                pairs, spilling, fitP50, fitP90, fitMax, wallMax, digMax, wallOver, digOver, interior, ashMisses, notes);
    }

    private static boolean spills(Volcano volcano, List<VolcanoTerraces.Pool> pools, VolcanoTerraces.Pool upper, VolcanoTerraces.Pool lower,
                                  VolcanoPlumbingMetrics.World world) {
        int cx = volcano.x() + (int) Math.round(upper.x());
        int cz = volcano.z() + (int) Math.round(upper.z());
        int r = (int) Math.ceil(upper.radius() * 1.22) + 1;
        for (int z = cz - r; z <= cz + r; z++) {
            for (int x = cx - r; x <= cx + r; x++) {
                if (VolcanoTerraces.inside(pools, x - volcano.x(), z - volcano.z()) != upper) {
                    continue;
                }
                BlockState top = world.get(x, upper.level(), z);
                if (top.getFluidState().isEmpty()) {
                    continue;
                }
                for (int[] side : SIDES) {
                    int nx = x + side[0];
                    int nz = z + side[1];
                    if (VolcanoTerraces.inside(pools, nx - volcano.x(), nz - volcano.z()) == lower && world.get(nx, upper.level(), nz).isAir()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static BlockState topSolid(VolcanoPlumbingMetrics.World world, int x, int z, int from, int to) {
        for (int y = from; y >= to; y--) {
            BlockState state = world.get(x, y, z);
            if (!state.isAir() && state.getFluidState().isEmpty()) {
                return state;
            }
        }
        return Blocks.AIR.defaultBlockState();
    }

    static String targets(List<Result> results) {
        int n = results.size();
        int springsOk = 0;
        int chainsOk = 0;
        double springs = 0;
        double chains = 0;
        int pools = 0;
        int intact = 0;
        int leaks = 0;
        int rimColumns = 0;
        int rimGood = 0;
        int ringColumns = 0;
        int ringGood = 0;
        int vents = 0;
        int bubbling = 0;
        int pairs = 0;
        int spilling = 0;
        int fitOk = 0;
        int wallMax = 0;
        int digMax = 0;
        int wallOver = 0;
        int digOver = 0;
        int interior = 0;
        Map<String, Integer> notes = new TreeMap<>();
        int ashMisses = 0;
        for (Result r : results) {
            r.notes().forEach((key, value) -> notes.merge(key, value, Integer::sum));
            springsOk += r.springs() >= SPRINGS_MIN ? 1 : 0;
            chainsOk += r.chains() >= CHAINS_MIN ? 1 : 0;
            springs += r.springs();
            chains += r.chains();
            pools += r.pools();
            intact += r.intact();
            leaks += r.leaks();
            rimColumns += r.rimColumns();
            rimGood += r.rimGood();
            ringColumns += r.ringColumns();
            ringGood += r.ringGood();
            vents += r.vents();
            bubbling += r.bubbling();
            pairs += r.pairs();
            spilling += r.spilling();
            fitOk += r.fitP90() <= FIT_P90 ? 1 : 0;
            wallMax = Math.max(wallMax, r.wallMax());
            digMax = Math.max(digMax, r.digMax());
            wallOver += r.wallOver();
            digOver += r.digOver();
            interior += r.interior();
            ashMisses += r.ashMisses();
        }
        springs /= Math.max(1, n);
        chains /= Math.max(1, n);
        StringBuilder out = new StringBuilder();
        out.append(line(springsOk == n && springs >= SPRINGS_MEAN, String.format(Locale.ROOT,
                "terraced hot springs: at least %d on every volcano, %.0f+ on average  [%d of %d, mean %.1f]", SPRINGS_MIN, SPRINGS_MEAN, springsOk, n, springs)));
        out.append(line(chainsOk == n && chains >= CHAINS_MEAN, String.format(Locale.ROOT,
                "stacked lava pool chains: at least %d on every volcano, %.0f+ on average  [%d of %d, mean %.1f]", CHAINS_MIN, CHAINS_MEAN, chainsOk, n, chains)));
        out.append(line(intact == pools, String.format(Locale.ROOT, "every pool full to its level on %.0f %%+ of its surface  [%d of %d]", 100 * INTACT,
                intact, pools)));
        out.append(line(leaks == 0, String.format(Locale.ROOT, "no leaks: pool fluid meets open air only where it spills into the next step  [%d faces]", leaks)));
        out.append(line(rimGood >= RIMS * rimColumns, String.format(Locale.ROOT,
                "travertine rims on the springs, basalt and blackstone rims on the lava pools, %.0f %%+  [%.1f %%]", 100 * RIMS,
                100.0 * rimGood / Math.max(1, rimColumns))));
        out.append(line(ringGood >= RINGS * ringColumns, String.format(Locale.ROOT, "orange and yellow mats around the springs, %.0f %%+  [%.1f %%]",
                100 * RINGS, 100.0 * ringGood / Math.max(1, ringColumns))));
        out.append(line(bubbling == vents, String.format(Locale.ROOT, "every spring's top pool bubbles over a magma vent  [%d of %d]", bubbling, vents)));
        out.append(line(spilling == pairs, String.format(Locale.ROOT, "every step spills over into the step below  [%d of %d]", spilling, pairs)));
        out.append(line(fitOk == n, String.format(Locale.ROOT, "pool levels within %d blocks of the ground at the pool centres for 90 %% of pools  [%d of %d]",
                FIT_P90, fitOk, n)));
        int farOver = notes.getOrDefault("wall over " + OVER_MAX, 0);
        out.append(line(wallOver <= OVER_SHARE * rimColumns && digOver <= OVER_SHARE * interior && farOver <= FAR_OVER_SHARE * rimColumns && digMax <= OVER_MAX,
                String.format(Locale.ROOT, "terrace walls at most %d high and pits at most %d deep on %.0f %%+ of the columns, walls over %d (cave mouths) on at most %.1f %%  "
                                + "[walls over: %d of %d columns, %d over %d, pits over: %d of %d, highest %d, deepest %d]", VolcanoTerraces.WALL_MAX, VolcanoTerraces.DIG_MAX,
                        100 * (1 - OVER_SHARE), OVER_MAX, 100 * FAR_OVER_SHARE, wallOver, rimColumns, farOver, OVER_MAX, digOver, interior, wallMax, digMax)));
        out.append(line(ashMisses == 0, String.format(Locale.ROOT, "lava pools stay in the bare ash zone, away from plants  [%d columns outside]", ashMisses)));
        out.append(String.format(Locale.ROOT, "  info  chains turned away by: %s%n", notes));
        return out.toString();
    }

    private static String line(boolean pass, String text) {
        return "  " + (pass ? "PASS" : "FAIL") + "  " + text + "\n";
    }
}

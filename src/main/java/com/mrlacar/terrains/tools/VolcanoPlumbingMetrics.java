package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.volcano.Volcano;
import com.mrlacar.terrains.worldgen.volcano.VolcanoFeature;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import com.mrlacar.terrains.worldgen.volcano.VolcanoPlumbing;
import com.mrlacar.terrains.worldgen.volcano.VolcanoTerraces;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

final class VolcanoPlumbingMetrics {
    static final int CHAMBER_LOW_MIN = -44;
    static final int CHAMBER_MID_MIN = -40;
    static final int CHAMBER_MID_MAX = -15;
    static final double CHAMBER_REACH = 1.15;
    static final double LAKE_STRAY = 0.01;
    static final int CHAMBER_WIDTH_MIN = 18;
    static final int CHAMBER_WIDTH_MAX = 50;
    static final int CHAMBER_TALL_MIN = 6;
    static final int CHAMBER_TALL_MAX = 22;
    static final double WANDER_MIN = 4;
    static final double WANDER_MAX = 16;
    static final double RADIUS_MIN = 2.5;
    static final double RADIUS_MAX = 9.5;
    static final int DEPTH_MIN = 3;
    static final int DEPTH_MAX = 7;
    static final double LAKE_MIN = 0.3;
    static final double LAKE_MAX = 0.75;
    static final double CRUST_MIN = 0.03;
    static final double CRUST_MAX = 0.25;
    static final double SEEN_SHARE = 0.5;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private VolcanoPlumbingMetrics() {
    }

    record Result(int chunks, double featureMs, int chamberLow, int chamberMid, int chamberWidth, int chamberTall, boolean connected, int deepest, int blackstone,
                  int exposed, double wander, double radiusMin, double radiusMax, int dikesPlanned, int dikesSeen, int sillsPlanned, int sillsSeen,
                  int floorColumns, int floorLake, int lakeColumns, int crustColumns, int lakeDepth, VolcanoTerracesMetrics.Result terraces, double planMs) {
        boolean chamberOk() {
            return chamberLow >= CHAMBER_LOW_MIN && chamberMid >= CHAMBER_MID_MIN && chamberMid <= CHAMBER_MID_MAX && chamberWidth >= CHAMBER_WIDTH_MIN
                    && chamberWidth <= CHAMBER_WIDTH_MAX && chamberTall >= CHAMBER_TALL_MIN && chamberTall <= CHAMBER_TALL_MAX;
        }

        boolean conduitOk() {
            return wander >= WANDER_MIN && wander <= WANDER_MAX && radiusMin >= RADIUS_MIN && radiusMax <= RADIUS_MAX;
        }

        double lakeShare() {
            return (double) floorLake / Math.max(1, floorColumns);
        }

        double crustShare() {
            return (double) crustColumns / Math.max(1, lakeColumns);
        }

        String describe() {
            return String.format(Locale.ROOT, "    plumbing: chamber lava from y %d, widest at y %d, %d across, %d levels tall; lava %s from the lake to the chamber; conduit wanders %.1f, "
                            + "radius %.1f-%.1f; blackstone in the conduit %d; lava touching air or water below the lake %d; dikes %d of %d, sills %d of %d; "
                            + "lake on %.0f %% of the floor, %d deep, crust on %.0f %% of it; volcano feature %.2f ms per chunk over %d chunks%n",
                    chamberLow, chamberMid, chamberWidth, chamberTall, connected ? "connected" : "NOT connected, reaching down to y " + deepest, wander, radiusMin, radiusMax, blackstone,
                    exposed, dikesSeen, dikesPlanned, sillsSeen, sillsPlanned, 100 * lakeShare(), lakeDepth, 100 * crustShare(), featureMs, chunks) + terraces.describe();
        }
    }

    static String targets(List<Result> results) {
        int n = results.size();
        int chamber = 0;
        int connected = 0;
        int conduit = 0;
        int clean = 0;
        int sealed = 0;
        int dikes = 0;
        int depth = 0;
        int lake = 0;
        int crust = 0;
        int sills = 0;
        int sillsPlanned = 0;
        double ms = 0;
        int chunks = 0;
        double planTotal = 0;
        double planMax = 0;
        for (Result r : results) {
            planTotal += r.planMs();
            planMax = Math.max(planMax, r.planMs());
            chamber += r.chamberOk() ? 1 : 0;
            connected += r.connected() ? 1 : 0;
            conduit += r.conduitOk() ? 1 : 0;
            clean += r.blackstone() == 0 ? 1 : 0;
            sealed += r.exposed() == 0 ? 1 : 0;
            dikes += r.dikesSeen() >= 2 && r.dikesSeen() >= r.dikesPlanned() - 1 ? 1 : 0;
            depth += r.lakeDepth() >= DEPTH_MIN && r.lakeDepth() <= DEPTH_MAX ? 1 : 0;
            lake += r.lakeShare() >= LAKE_MIN && r.lakeShare() <= LAKE_MAX ? 1 : 0;
            crust += r.crustShare() >= CRUST_MIN && r.crustShare() <= CRUST_MAX ? 1 : 0;
            sills += r.sillsSeen();
            sillsPlanned += r.sillsPlanned();
            ms += r.featureMs() * r.chunks();
            chunks += r.chunks();
        }
        StringBuilder out = new StringBuilder();
        out.append(line(chamber == n, String.format(Locale.ROOT, "magma chamber at y %d to %d, %d-%d across, %d-%d levels tall  [%d of %d]", CHAMBER_MID_MIN,
                CHAMBER_MID_MAX, CHAMBER_WIDTH_MIN, CHAMBER_WIDTH_MAX, CHAMBER_TALL_MIN, CHAMBER_TALL_MAX, chamber, n)));
        out.append(line(connected == n, String.format(Locale.ROOT, "lava runs unbroken from the crater lake down to the chamber  [%d of %d]", connected, n)));
        out.append(line(conduit == n, String.format(Locale.ROOT, "winding conduit: wanders %.0f-%.0f, radius %.1f-%.1f  [%d of %d]", WANDER_MIN, WANDER_MAX,
                RADIUS_MIN, RADIUS_MAX, conduit, n)));
        out.append(line(clean == n, String.format(Locale.ROOT, "no blackstone plug: no blackstone inside the conduit  [%d of %d]", clean, n)));
        out.append(line(sealed == n, String.format(Locale.ROOT, "magma skin: no lava touching air or water below the lake  [%d of %d]", sealed, n)));
        out.append(line(dikes == n, String.format(Locale.ROOT, "dikes: at least 2, all but one of the planned ones present  [%d of %d]", dikes, n)));
        out.append(line(sills >= SEEN_SHARE * sillsPlanned, String.format(Locale.ROOT, "sills present  [%d of %d]", sills, sillsPlanned)));
        out.append(line(depth == n, String.format(Locale.ROOT, "crater lake %d-%d deep  [%d of %d]", DEPTH_MIN, DEPTH_MAX, depth, n)));
        out.append(line(lake == n, String.format(Locale.ROOT, "crater lake on %.0f-%.0f %% of the floor  [%d of %d]", 100 * LAKE_MIN, 100 * LAKE_MAX, lake, n)));
        out.append(line(crust == n, String.format(Locale.ROOT, "crust islands on %.0f-%.0f %% of the lake  [%d of %d]", 100 * CRUST_MIN, 100 * CRUST_MAX, crust, n)));
        out.append(String.format(Locale.ROOT, "  info  volcano feature %.2f ms per chunk on one thread, over %d chunks around the measured volcanoes%n",
                ms / Math.max(1, chunks), chunks));
        out.append(String.format(Locale.ROOT, "  info  hot spring and lava pool plan, once per volcano on one thread: mean %.1f ms, max %.1f ms%n",
                planTotal / Math.max(1, results.size()), planMax));
        List<VolcanoTerracesMetrics.Result> terraces = new ArrayList<>();
        for (Result r : results) {
            terraces.add(r.terraces());
        }
        out.append(VolcanoTerracesMetrics.targets(terraces));
        return out.toString();
    }

    private static String line(boolean pass, String text) {
        return "  " + (pass ? "PASS" : "FAIL") + "  " + text + "\n";
    }

    static Result measure(Volcano volcano, VolcanoField field, CarvedChunks maker, LevelHeightAccessor heights) {
        Volcano.Plumbing p = volcano.plumbing();
        double span = Math.max(VolcanoPlumbing.reach(volcano), volcano.maxCraterRadius()) + 2;
        long planBegin = System.nanoTime();
        VolcanoTerraces.plan(volcano, field, null);
        double planMs = (System.nanoTime() - planBegin) / 1.0e6;
        List<VolcanoTerraces.Pool> pools = volcano.pools(field);
        int p0x = Math.floorDiv(Mth.floor(volcano.x() - span), 16);
        int p1x = Math.floorDiv(Mth.ceil(volcano.x() + span), 16);
        int p0z = Math.floorDiv(Mth.floor(volcano.z() - span), 16);
        int p1z = Math.floorDiv(Mth.ceil(volcano.z() + span), 16);
        int x0 = p0x;
        int x1 = p1x;
        int z0 = p0z;
        int z1 = p1z;
        for (VolcanoTerraces.Pool pool : pools) {
            double px = volcano.x() + pool.x();
            double pz = volcano.z() + pool.z();
            double reach = pool.reach() + 2;
            x0 = Math.min(x0, Math.floorDiv(Mth.floor(px - reach), 16));
            x1 = Math.max(x1, Math.floorDiv(Mth.ceil(px + reach), 16));
            z0 = Math.min(z0, Math.floorDiv(Mth.floor(pz - reach), 16));
            z1 = Math.max(z1, Math.floorDiv(Mth.ceil(pz + reach), 16));
        }
        int c0x = x0;
        int c0z = z0;
        int nx = x1 - x0 + 1;
        int nz = z1 - z0 + 1;
        boolean[] wanted = new boolean[nx * nz];
        for (int i = 0; i < wanted.length; i++) {
            int cx = c0x + i % nx;
            int cz = c0z + i / nx;
            wanted[i] = cx >= p0x && cx <= p1x && cz >= p0z && cz <= p1z
                    || !VolcanoTerraces.near(pools, volcano, cx * 16 - 2, cz * 16 - 2, cx * 16 + 17, cz * 16 + 17).isEmpty();
        }
        ProtoChunk[] chunks = new ProtoChunk[nx * nz];
        AtomicLong spent = new AtomicLong();
        AtomicInteger built = new AtomicInteger();
        Parallel.forEachRow(nx * nz, i -> {
            if (!wanted[i]) {
                return;
            }
            CarvedChunks.Chunk chunk = maker.prepare(c0x + i % nx, c0z + i / nx);
            maker.carve(chunk, maker.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
            chunks[i] = chunk.chunk();
        }, Parallel.Progress.NONE);
        for (ProtoChunk chunk : chunks) {
            if (chunk == null) {
                continue;
            }
            long begin = System.nanoTime();
            VolcanoFeature.apply(chunk, field);
            spent.addAndGet(System.nanoTime() - begin);
            built.incrementAndGet();
        }
        World world = new World(chunks, c0x, c0z, nx, nz, heights.getMinBuildHeight(), heights.getMaxBuildHeight());
        int lavaTop = volcano.lavaTop();
        int floorTop = volcano.floorTop();

        int bx0 = Mth.floor(volcano.x() + p.chamberX() - 1.3 * p.chamberRadius() - 2);
        int bx1 = Mth.ceil(volcano.x() + p.chamberX() + 1.3 * p.chamberRadius() + 2);
        int bz0 = Mth.floor(volcano.z() + p.chamberZ() - 1.3 * p.chamberRadius() - 2);
        int bz1 = Mth.ceil(volcano.z() + p.chamberZ() + 1.3 * p.chamberRadius() + 2);
        int by0 = Mth.floor(p.chamberY() - 1.3 * p.chamberHeight() - 2);
        int by1 = Mth.floor(VolcanoPlumbing.chamberTop(p) + 4);
        int chamberLow = Integer.MAX_VALUE;
        int bestArea = 0;
        int chamberMid = 0;
        int chamberWidth = 0;
        int[] areas = new int[by1 - by0 + 1];
        for (int y = by0; y <= by1; y++) {
            int area = 0;
            int minX = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxZ = Integer.MIN_VALUE;
            for (int z = bz0; z <= bz1; z++) {
                for (int x = bx0; x <= bx1; x++) {
                    if (Math.hypot(x - volcano.x() - p.chamberX(), z - volcano.z() - p.chamberZ()) <= CHAMBER_REACH * p.chamberRadius()
                            && world.get(x, y, z).is(Blocks.LAVA)) {
                        area++;
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minZ = Math.min(minZ, z);
                        maxZ = Math.max(maxZ, z);
                    }
                }
            }
            areas[y - by0] = area;
            if (area > 0) {
                chamberLow = Math.min(chamberLow, y);
            }
            if (area > bestArea) {
                bestArea = area;
                chamberMid = y;
                chamberWidth = Math.max(maxX - minX, maxZ - minZ) + 1;
            }
        }
        int chamberTall = 0;
        for (int area : areas) {
            if (bestArea > 0 && area >= 0.25 * bestArea) {
                chamberTall++;
            }
        }

        int blackstone = 0;
        double wander = 0;
        double radiusMin = Double.MAX_VALUE;
        double radiusMax = 0;
        double bottom = VolcanoPlumbing.chamberTop(p) - 2;
        double ventX = volcano.innerCone() == null ? 0 : volcano.innerCone().dx();
        double ventZ = volcano.innerCone() == null ? 0 : volcano.innerCone().dz();
        double window = p.conduitRadius() * VolcanoPlumbing.WIDEST + 3;
        for (int y = Mth.ceil(VolcanoPlumbing.chamberTop(p) + 3); y <= floorTop - 2; y++) {
            double[] c = VolcanoPlumbing.centre(volcano, y);
            int cx = volcano.x() + Mth.floor(c[0]);
            int cz = volcano.z() + Mth.floor(c[1]);
            int w = Mth.ceil(window);
            int area = 0;
            double sumX = 0;
            double sumZ = 0;
            for (int z = cz - w; z <= cz + w; z++) {
                for (int x = cx - w; x <= cx + w; x++) {
                    BlockState state = world.get(x, y, z);
                    if (state.is(Blocks.LAVA)) {
                        area++;
                        sumX += x - volcano.x();
                        sumZ += z - volcano.z();
                    } else if (state.is(Blocks.BLACKSTONE)) {
                        double ox = x - volcano.x() - c[0];
                        double oz = z - volcano.z() - c[1];
                        if (ox * ox + oz * oz < VolcanoPlumbing.conduitRadius(p, y, Math.atan2(oz, ox)) * VolcanoPlumbing.conduitRadius(p, y, Math.atan2(oz, ox))) {
                            blackstone++;
                        }
                    }
                }
            }
            if (area == 0) {
                radiusMin = 0;
                continue;
            }
            double radius = Math.sqrt(area / Math.PI) + VolcanoPlumbing.SKIN;
            radiusMin = Math.min(radiusMin, radius);
            radiusMax = Math.max(radiusMax, radius);
            double t = Mth.clamp((y - bottom) / Math.max(1, lavaTop - bottom), 0, 1);
            double lineX = Mth.lerp(t, p.chamberX(), ventX);
            double lineZ = Mth.lerp(t, p.chamberZ(), ventZ);
            wander = Math.max(wander, Math.hypot(sumX / area - lineX, sumZ / area - lineZ));
        }
        if (radiusMin == Double.MAX_VALUE) {
            radiusMin = 0;
        }

        double[] vent = VolcanoPlumbing.centre(volcano, lavaTop);
        Set<Long> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        BlockPos start = null;
        for (int ring = 0; ring <= 6 && start == null; ring++) {
            for (int dz = -ring; dz <= ring && start == null; dz++) {
                for (int dx = -ring; dx <= ring && start == null; dx++) {
                    for (int y = lavaTop; y >= lavaTop - 3 && start == null; y--) {
                        int x = volcano.x() + Mth.floor(vent[0]) + dx;
                        int z = volcano.z() + Mth.floor(vent[1]) + dz;
                        if (world.get(x, y, z).is(Blocks.LAVA)) {
                            start = new BlockPos(x, y, z);
                        }
                    }
                }
            }
        }
        boolean connected = false;
        int deepest = Integer.MAX_VALUE;
        int exposed = 0;
        int limit = (int) Math.ceil(span) + 2;
        if (start != null) {
            queue.add(start);
            seen.add(start.asLong());
            while (!queue.isEmpty()) {
                BlockPos at = queue.poll();
                deepest = Math.min(deepest, at.getY());
                if (at.getY() <= chamberMid) {
                    connected = true;
                }
                boolean below = at.getY() < floorTop - 1;
                for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.values()) {
                    BlockPos next = at.relative(direction);
                    if (Math.abs(next.getX() - volcano.x()) > limit || Math.abs(next.getZ() - volcano.z()) > limit || next.getY() > lavaTop
                            || next.getY() < heights.getMinBuildHeight()) {
                        continue;
                    }
                    BlockState state = world.get(next.getX(), next.getY(), next.getZ());
                    if (state.is(Blocks.LAVA)) {
                        if (seen.add(next.asLong())) {
                            queue.add(next);
                        }
                    } else if (below && (state.isAir() || state.is(Blocks.WATER))) {
                        exposed++;
                    }
                }
            }
        }

        int dikesSeen = 0;
        for (Volcano.Dike dike : p.dikes()) {
            int tried = 0;
            int hit = 0;
            double cos = Math.cos(dike.angle());
            double sin = Math.sin(dike.angle());
            for (double along = 3; along <= dike.length() - 2; along += 3) {
                for (int y = Mth.ceil(dike.bottom()) + 1; y <= Mth.floor(dike.top()) - 1; y += 3) {
                    double[] c = VolcanoPlumbing.centre(volcano, Mth.clamp(y, VolcanoPlumbing.conduitBottom(p), lavaTop));
                    double across = dike.tilt() * (y - dike.bottom());
                    int x = volcano.x() + Mth.floor(c[0] + along * cos - across * sin);
                    int z = volcano.z() + Mth.floor(c[1] + along * sin + across * cos);
                    if (y > world.ground(x, z) - VolcanoPlumbing.DIKE_COVER - 1) {
                        continue;
                    }
                    BlockState state = world.get(x, y, z);
                    if (state.isAir() || !state.getFluidState().isEmpty()) {
                        continue;
                    }
                    tried++;
                    if (state.is(Blocks.MAGMA_BLOCK) || state == GroundBlocks.LAVA_CRUST || state.is(Blocks.BASALT) || state.is(Blocks.LAVA)) {
                        hit++;
                    }
                }
            }
            if (tried > 0 && hit >= SEEN_SHARE * tried) {
                dikesSeen++;
            }
        }
        int sillsSeen = 0;
        for (Volcano.Sill sill : p.sills()) {
            int tried = 0;
            int hit = 0;
            int y = Mth.floor(sill.y());
            double[] c = VolcanoPlumbing.centre(volcano, Mth.clamp(y, VolcanoPlumbing.conduitBottom(p), lavaTop));
            for (double r = 0; r <= 0.6 * sill.radius(); r += 2) {
                for (int k = 0; k < 12; k++) {
                    double a = k * Math.PI / 6;
                    int x = volcano.x() + Mth.floor(c[0] + sill.dx() + r * Math.cos(a));
                    int z = volcano.z() + Mth.floor(c[1] + sill.dz() + r * Math.sin(a));
                    if (y > world.ground(x, z) - VolcanoPlumbing.DIKE_COVER - 1) {
                        continue;
                    }
                    BlockState state = world.get(x, y, z);
                    if (state.isAir() || !state.getFluidState().isEmpty() && !state.is(Blocks.LAVA)) {
                        continue;
                    }
                    tried++;
                    if (state.is(Blocks.MAGMA_BLOCK) || state == GroundBlocks.LAVA_CRUST || state.is(Blocks.BASALT) || state.is(Blocks.LAVA)) {
                        hit++;
                    }
                }
            }
            if (tried > 0 && hit >= SEEN_SHARE * tried) {
                sillsSeen++;
            }
        }

        int floorColumns = 0;
        int floorLake = 0;
        int lakeColumns = 0;
        int crustColumns = 0;
        int[] depths = new int[41];
        int reach = Mth.ceil(volcano.maxCraterRadius());
        double clear = p.conduitRadius() * VolcanoPlumbing.WIDEST + 2;
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                if (volcano.flankPosition(dx, dz) >= 0) {
                    continue;
                }
                int x = volcano.x() + dx;
                int z = volcano.z() + dz;
                BlockState top = world.get(x, lavaTop, z);
                boolean lava = top.is(Blocks.LAVA);
                boolean crust = !lava && (top.is(Blocks.MAGMA_BLOCK) || top == GroundBlocks.LAVA_CRUST || top.is(Blocks.BASALT)) && world.get(x, lavaTop - 1, z).is(Blocks.LAVA);
                boolean inner = Math.sqrt(dx * dx + dz * dz) <= 0.75 * volcano.craterRadiusAt(Math.atan2(dz, dx));
                if (inner) {
                    floorColumns++;
                }
                if (!lava && !crust) {
                    continue;
                }
                lakeColumns++;
                if (crust) {
                    crustColumns++;
                }
                if (inner) {
                    floorLake++;
                }
                double vx = dx - vent[0];
                double vz = dz - vent[1];
                if (vx * vx + vz * vz <= clear * clear) {
                    continue;
                }
                int y = lavaTop - 1;
                boolean conduit = false;
                while (y > lavaTop - 40 && world.get(x, y, z).is(Blocks.LAVA)) {
                    double[] centre = VolcanoPlumbing.centre(volcano, y);
                    conduit |= (dx - centre[0]) * (dx - centre[0]) + (dz - centre[1]) * (dz - centre[1]) <= clear * clear;
                    y--;
                }
                if (!conduit) {
                    depths[lavaTop - y]++;
                }
            }
        }
        int lakeDepth = depths.length - 1;
        for (int deeper = depths[lakeDepth]; lakeDepth > 0 && deeper <= LAKE_STRAY * lakeColumns; deeper += depths[lakeDepth]) {
            lakeDepth--;
        }
        return new Result(built.get(), spent.get() / 1.0e6 / Math.max(1, built.get()), chamberLow == Integer.MAX_VALUE ? 0 : chamberLow, chamberMid, chamberWidth, chamberTall,
                connected, deepest, blackstone, exposed, wander, radiusMin, radiusMax, p.dikes().size(), dikesSeen, p.sills().size(), sillsSeen, floorColumns,
                floorLake, lakeColumns, crustColumns, lakeDepth, VolcanoTerracesMetrics.measure(volcano, field, pools, world), planMs);
    }

    record World(ProtoChunk[] chunks, int c0x, int c0z, int nx, int nz, int minY, int maxY) {
        BlockState get(int x, int y, int z) {
            int cx = (x >> 4) - c0x;
            int cz = (z >> 4) - c0z;
            if (cx < 0 || cz < 0 || cx >= nx || cz >= nz || y < minY || y >= maxY) {
                return AIR;
            }
            ProtoChunk chunk = chunks[cz * nx + cx];
            if (chunk == null) {
                return AIR;
            }
            return chunk.getSection(chunk.getSectionIndex(y)).getBlockState(x & 15, y & 15, z & 15);
        }

        int ground(int x, int z) {
            int cx = (x >> 4) - c0x;
            int cz = (z >> 4) - c0z;
            if (cx < 0 || cz < 0 || cx >= nx || cz >= nz) {
                return minY;
            }
            ProtoChunk chunk = chunks[cz * nx + cx];
            return chunk == null ? minY : chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
        }
    }
}

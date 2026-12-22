package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.glacier.Glacier;
import com.mrlacar.terrains.worldgen.glacier.GlacierField;
import com.mrlacar.terrains.worldgen.glacier.MeltPool;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;

import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class GlacierMetrics {
    private static final int SURVEY = 16_384;
    private static final int STEP = 64;
    private static final int MEASURED_SEEDS = 2;
    private static final int EACH = 2;
    private static final int MARGIN = 72;

    private final LandformChecks checks = new LandformChecks();
    private final DoubleArrayList lengths = new DoubleArrayList();
    private final DoubleArrayList widths = new DoubleArrayList();
    private final DoubleArrayList drops = new DoubleArrayList();
    private final DoubleArrayList caveVolumes = new DoubleArrayList();
    private final DoubleArrayList cracks = new DoubleArrayList();
    private final DoubleArrayList cliffs = new DoubleArrayList();
    private final DoubleArrayList lakeWater = new DoubleArrayList();
    private final DoubleArrayList banks = new DoubleArrayList();
    private final DoubleArrayList wallsAbove = new DoubleArrayList();
    private final DoubleArrayList roughness = new DoubleArrayList();
    private long land;
    private long mountains;
    private long glacierCells;
    private int glaciers;
    private int pools;
    private int withPools;
    private int wetPools;
    private int dryPools;
    private int calving;
    private int bergs;
    private int bergsFound;
    private int looseWater;
    private int mouths;
    private int caves;
    private double decorateMillis;
    private int chunks;

    private GlacierMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        return new GlacierMetrics().measure(access, seeds, progress);
    }

    private String measure(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(generator, access);
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            GlacierField field = GlacierField.find(probe.random());
            if (field == null) {
                checks.check(false, "seed %d: no glacier field", seed);
                continue;
            }
            long begin = System.nanoTime();
            List<Glacier> found = glaciers(field);
            double seconds = (System.nanoTime() - begin) / 1.0e9;
            census(probe);
            int ends = (int) found.stream().filter(Glacier::calving).count();
            glaciers += found.size();
            for (Glacier glacier : found) {
                int count = glacier.pools(field).size();
                pools += count;
                withPools += count > 0 ? 1 : 0;
            }
            calving += ends;
            found.sort(Comparator.comparingDouble(g -> Math.hypot(g.nodeX(0), g.nodeZ(0))));
            checks.detail("seed %d: %d glaciers (%d into the sea or a fjord), planned in %.2f s; nearest at %s", seed, found.size(), ends, seconds,
                    found.stream().limit(4).map(g -> String.format(Locale.ROOT, "(%.0f, %.0f)%s", g.endX(), g.endZ(), g.calving() ? " calving" : "")).toList());
            progress.accept(String.format(Locale.ROOT, "seed %d surveyed: %d glaciers", seed, found.size()));
            if (s >= MEASURED_SEEDS) {
                continue;
            }
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            List<Glacier> chosen = new ArrayList<>(found.stream().filter(g -> !g.calving()).limit(EACH).toList());
            chosen.addAll(found.stream().filter(Glacier::calving).limit(EACH).toList());
            for (Glacier glacier : chosen) {
                double minX = Double.MAX_VALUE;
                double minZ = Double.MAX_VALUE;
                double maxX = -Double.MAX_VALUE;
                double maxZ = -Double.MAX_VALUE;
                for (int i = 0; i < glacier.nodes(); i++) {
                    minX = Math.min(minX, glacier.nodeX(i));
                    minZ = Math.min(minZ, glacier.nodeZ(i));
                    maxX = Math.max(maxX, glacier.nodeX(i));
                    maxZ = Math.max(maxZ, glacier.nodeZ(i));
                }
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, (int) minX - MARGIN, (int) minZ - MARGIN, (int) maxX + MARGIN, (int) maxZ + MARGIN);
                glacier(area, glacier, seed);
                for (MeltPool pool : glacier.pools(field)) {
                    int x = Mth.floor(pool.x());
                    int z = Mth.floor(pool.z());
                    if (!area.contains(x, z)) {
                        continue;
                    }
                    boolean frozen = area.state(x, pool.level(), z).is(Blocks.ICE);
                    boolean filled = !area.state(x, pool.level() - (frozen ? 1 : 0), z).getFluidState().isEmpty() || frozen && area.state(x, pool.level() - 1, z).is(Blocks.BLUE_ICE);
                    wetPools += filled ? 1 : 0;
                    dryPools += filled ? 0 : 1;
                    if (!filled) {
                        StringBuilder column = new StringBuilder();
                        for (int y = pool.level() + 3; y > pool.level() - 6; y--) {
                            column.append(y == pool.level() ? " [" : " ").append(area.state(x, y, z).getBlock().getName().getString()).append(y == pool.level() ? "]" : "");
                        }
                        checks.detail("meltwater pool without water at %d %d %d, radius %.1f, depth %d: %s", x, pool.level(), z, pool.radius(), pool.depth(), column);
                    }
                }
                progress.accept(String.format(Locale.ROOT, "seed %d: glacier ending at (%.0f, %.0f) measured", seed, glacier.endX(), glacier.endZ()));
            }
        }
        verdicts();
        return checks.report("Terrains glacier check", start);
    }

    private void census(GeneratorProbe probe) {
        int n = 2 * SURVEY / STEP;
        long[][] rows = new long[n][3];
        Parallel.forEachRow(n, z -> {
            for (int x = 0; x < n; x++) {
                int blockX = x * STEP - SURVEY;
                int blockZ = z * STEP - SURVEY;
                Holder<Biome> biome = probe.biome(blockX, 64, blockZ);
                if (GeneratorProbe.biomeName(biome).contains("ocean")) {
                    continue;
                }
                rows[z][0]++;
                rows[z][1] += probe.erosion(blockX, blockZ) < -0.375 && probe.temperature(blockX, blockZ) < -0.17 ? 1 : 0;
                rows[z][2] += biome.is(TerrainsBiomes.GLACIER) ? 1 : 0;
            }
        }, Parallel.Progress.NONE);
        for (long[] row : rows) {
            land += row[0];
            mountains += row[1];
            glacierCells += row[2];
        }
    }

    private List<Glacier> glaciers(GlacierField field) {
        int cells = SURVEY / GlacierField.CELL;
        int n = 2 * cells;
        Glacier[] found = new Glacier[n * n];
        Parallel.forEachRow(n, row -> {
            for (int i = 0; i < n; i++) {
                found[row * n + i] = field.glacierInCell(i - cells, row - cells);
            }
        }, Parallel.Progress.NONE);
        List<Glacier> list = new ArrayList<>();
        for (Glacier glacier : found) {
            if (glacier != null) {
                list.add(glacier);
                lengths.add(glacier.length());
                widths.add(2 * glacier.nodeWidth(glacier.nodes() / 2));
                drops.add(glacier.nodeHeight(0) - glacier.nodeHeight(glacier.nodes() - 1));
            }
        }
        return list;
    }

    private static boolean icy(BlockState state) {
        return state == GroundBlocks.GLACIAL_ICE || state.is(Blocks.PACKED_ICE) || state.is(Blocks.BLUE_ICE) || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.ICE);
    }

    private void glacier(GeneratedArea area, Glacier glacier, long seed) {
        GeneratedArea.Column[] columns = area.columns();
        Glacier.Place place = new Glacier.Place();
        int ice = 0;
        int surface = 0;
        int cracked = 0;
        int caveAir = 0;
        int water = 0;
        int gravel = 0;
        int lakeColumns = 0;
        int lakeWet = 0;
        int moraine = 0;
        int leaks = 0;
        StringBuilder leakPlaces = new StringBuilder();
        int mouth = 0;
        DoubleArrayList bank = new DoubleArrayList();
        DoubleArrayList walls = new DoubleArrayList();
        double frontTop = 0;
        int frontCount = 0;
        int steps = 0;
        int stepSum = 0;
        Glacier.Lake lake = glacier.lake();
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                int blockX = area.minX + x;
                int blockZ = area.minZ + z;
                GeneratedArea.Column column = columns[z * area.width + x];
                glacier.locate(blockX + 0.5, blockZ + 0.5, place);
                double out = place.distance - place.width;
                if (out < -6) {
                    surface++;
                    ice += icy(column.top()) ? 1 : 0;
                    cracked += column.ground() < place.height - 5 ? 1 : 0;
                    if (column.wet() && column.fluidTop() > 63) {
                        leaks++;
                        if (leakPlaces.length() < 400) {
                            leakPlaces.append(String.format(Locale.ROOT, "on ice (%d, %d, %d) ground %d %s under %s biome %s out %.1f along %.0f of %.0f; ", blockX, column.fluidTop(), blockZ, column.ground(),
                                    area.state(blockX, column.fluidTop(), blockZ), area.state(blockX, column.ground(), blockZ).getBlock().getName().getString(),
                                    GeneratorProbe.biomeName(area.biome(blockX, column.fluidTop(), blockZ)), out, place.along, glacier.length()));
                        }
                    }
                    if (glacier.inCaveSpan(place.along) && Math.abs(place.across - glacier.caveAcross(place.along, place.width)) < glacier.caveRadius(place.along)) {
                        double floor = glacier.caveFloor(place.height);
                        for (int y = (int) Math.ceil(floor); y < floor + 12 && y < column.ground(); y++) {
                            caveAir += area.state(blockX, y, blockZ).isAir() ? 1 : 0;
                        }
                    }
                    if (x + 1 < area.width) {
                        steps++;
                        stepSum += Math.abs(columns[z * area.width + x + 1].ground() - column.ground());
                    }
                    if (place.along > glacier.length() - 10) {
                        frontTop += column.ground();
                        frontCount++;
                    }
                }
                if (out > 24 && out < 48 && place.along > 60 && place.along < glacier.length() - 60 && !place.before) {
                    walls.add(column.ground() - place.height);
                }
                if (out > 0 && out < 9 && column.ground() > 62) {
                    gravel += column.top() == GroundBlocks.TILL || column.top().is(Blocks.GRAVEL) || column.top().is(Blocks.ANDESITE) || column.top().is(Blocks.STONE) || column.top().is(Blocks.COBBLESTONE) ? 1 : 0;
                }
                if (lake != null && out > 3) {
                    double rho = lake.rho(blockX + 0.5, blockZ + 0.5);
                    if (rho < 1.35 && column.wet() && column.fluidTop() > 62) {
                        for (int k = 0; k < 4; k++) {
                            int nx = blockX + (k == 0 ? 1 : k == 1 ? -1 : 0);
                            int nz = blockZ + (k == 2 ? 1 : k == 3 ? -1 : 0);
                            if (area.contains(nx, nz) && area.state(nx, column.fluidTop(), nz).isAir()) {
                                leaks++;
                                if (leakPlaces.length() < 400) {
                                    glacier.locate(nx + 0.5, nz + 0.5, place);
                                    leakPlaces.append(String.format(Locale.ROOT, "edge (%d, %d, %d) rho %.2f out %.1f below %s; ", nx, column.fluidTop(), nz, rho, place.distance - place.width,
                                            area.state(nx, column.fluidTop() - 1, nz).getBlock().getName().getString()));
                                    glacier.locate(blockX + 0.5, blockZ + 0.5, place);
                                }
                            }
                        }
                    }
                    if (rho < 0.9) {
                        lakeColumns++;
                        lakeWet += column.wet() || icy(column.top()) ? 1 : 0;
                        water += column.wet() ? column.fluidTop() - column.ground() : 0;
                    }
                    if (rho > 1.15 && rho < 1.3 && lake.outlet(blockX, blockZ) < 0.8) {
                        bank.add(column.ground() - lake.level());
                        moraine++;
                    }
                }
            }
        }
        if (glacier.hasCave()) {
            double along = glacier.length() + 1;
            for (int z = 0; z < area.depth; z++) {
                for (int x = 0; x < area.width; x++) {
                    int blockX = area.minX + x;
                    int blockZ = area.minZ + z;
                    glacier.locate(blockX + 0.5, blockZ + 0.5, place);
                    if (place.along > along && place.distance > place.width - 9 && place.distance < place.width + 2
                            && Math.abs(place.across - glacier.caveAcross(place.along, place.width)) < 2.5) {
                        mouth += area.state(blockX, (int) glacier.caveFloor(place.height) + 2, blockZ).isAir() ? 1 : 0;
                    }
                }
            }
            caves++;
            mouths += mouth > 0 ? 1 : 0;
            caveVolumes.add(caveAir);
        }
        int seen = 0;
        for (Glacier.Berg berg : glacier.bergs()) {
            int bx = (int) Math.floor(berg.x());
            int bz = (int) Math.floor(berg.z());
            if (area.contains(bx, bz)) {
                boolean found = false;
                for (int y = 60; y < 76; y++) {
                    found |= icy(area.state(bx, y, bz)) && area.state(bx, y, bz).getBlock() != Blocks.ICE;
                }
                seen += found ? 1 : 0;
                bergs++;
            }
        }
        bergsFound += seen;
        looseWater += leaks;
        if (leaks > 0) {
            checks.detail("    %d leaks (%s, lake %s): %s", leaks, glacier.calving() ? "calving" : "lake", lake == null ? "none" : String.format(Locale.ROOT, "y %.0f", lake.level()), leakPlaces);
        }
        cracks.add(100.0 * cracked / Math.max(1, surface));
        if (glacier.calving()) {
            cliffs.add(frontTop / Math.max(1, frontCount) - 62);
        } else {
            lakeWater.add(100.0 * lakeWet / Math.max(1, lakeColumns));
            banks.add(LandformChecks.quantile(bank, 0.5));
        }
        if (!walls.isEmpty()) {
            wallsAbove.add(LandformChecks.quantile(walls, 0.5));
        }
        roughness.add((double) stepSum / Math.max(1, steps));
        decorateMillis += area.decorateMillis() * area.chunks();
        chunks += area.chunks();
        checks.detail("seed %d: glacier ending at (%.0f, %.0f)%s: %.0f long, %.0f wide, ice y %.0f to %.0f; ice or snow on %.0f %% of its surface, crevasses %.1f %%, cave %d blocks of air%s, "
                        + "%d bergs of %d, sides %s above the ice, lake %d columns (%.0f %% water or ice), bank %s, %d gravel and rock columns at the sides, front %.0f above the water",
                seed, glacier.endX(), glacier.endZ(), glacier.calving() ? " in the water" : String.format(Locale.ROOT, " (lake y %.0f)", lake.level()), glacier.length(), 2 * glacier.nodeWidth(glacier.nodes() / 2), glacier.nodeHeight(0),
                glacier.nodeHeight(glacier.nodes() - 1), 100.0 * ice / Math.max(1, surface), 100.0 * cracked / Math.max(1, surface), caveAir, mouth > 0 ? " (open at the front)" : "",
                seen, glacier.bergs().size(), LandformChecks.spread(walls), lakeColumns, 100.0 * lakeWet / Math.max(1, lakeColumns), LandformChecks.spread(bank), gravel,
                frontTop / Math.max(1, frontCount) - 62);
        checks.detail("    path (x, z, ice height, half width): %s", path(glacier));
        profile(area, columns, glacier);
    }

    private static String path(Glacier glacier) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < glacier.nodes(); i += Math.max(1, glacier.nodes() / 8)) {
            out.append(String.format(Locale.ROOT, "(%.0f, %.0f, %.0f, %.0f) ", glacier.nodeX(i), glacier.nodeZ(i), glacier.nodeHeight(i), glacier.nodeWidth(i)));
        }
        return out.toString();
    }

    private void profile(GeneratedArea area, GeneratedArea.Column[] columns, Glacier glacier) {
        int middle = glacier.nodes() / 2;
        double dx = glacier.nodeX(middle + 1) - glacier.nodeX(middle);
        double dz = glacier.nodeZ(middle + 1) - glacier.nodeZ(middle);
        double d = Math.hypot(dx, dz);
        StringBuilder cross = new StringBuilder();
        for (int k = -15; k <= 15; k++) {
            int x = (int) Math.floor(glacier.nodeX(middle) - dz / d * k * 8);
            int z = (int) Math.floor(glacier.nodeZ(middle) + dx / d * k * 8);
            cross.append(area.contains(x, z) ? columns[(z - area.minZ) * area.width + x - area.minX].ground() : 0).append(' ');
        }
        checks.detail("    heights across the middle, every 8 blocks: %s", cross);
        StringBuilder along = new StringBuilder();
        for (int i = 0; i < glacier.nodes(); i += 2) {
            int x = (int) Math.floor(glacier.nodeX(i));
            int z = (int) Math.floor(glacier.nodeZ(i));
            along.append(area.contains(x, z) ? columns[(z - area.minZ) * area.width + x - area.minX].ground() : 0).append(' ');
        }
        for (int k = 1; k <= 14; k++) {
            int x = (int) Math.floor(glacier.endX() + glacier.headingX() * k * 8);
            int z = (int) Math.floor(glacier.endZ() + glacier.headingZ() * k * 8);
            along.append(k == 1 ? "| " : "").append(area.contains(x, z) ? columns[(z - area.minZ) * area.width + x - area.minX].ground() : 0).append(' ');
        }
        checks.detail("    heights down the middle, every 24 blocks, then every 8 beyond the end: %s", along);
    }

    private void verdicts() {
        double share = 100.0 * glacierCells / Math.max(1, land);
        checks.check(share >= 0.15 && share <= 1.5, "glaciers cover 0.15-1.5 %% of the land: %.2f %% (cold mountains %.2f %%)", share, 100.0 * mountains / Math.max(1, land));
        checks.check(glaciers >= 20, "glaciers found: %d, %d of them into water", glaciers, calving);
        checks.check(withPools * 2 >= glaciers && wetPools > 0 && dryPools <= wetPools, "meltwater pools: %d on %d of %d glaciers; in the measured ones %d hold water (frozen over or open), %d do not", pools, withPools,
                glaciers, wetPools, dryPools);
        checks.check(LandformChecks.quantile(widths, 0.05) >= 36 && LandformChecks.quantile(widths, 0.95) <= 126, "glaciers 40-120 blocks wide: %s", LandformChecks.spread(widths));
        checks.check(LandformChecks.quantile(lengths, 0.5) >= 220, "median glacier at least 220 blocks long: %s", LandformChecks.spread(lengths));
        checks.check(LandformChecks.quantile(drops, 0.1) >= 14, "glaciers descend: %s", LandformChecks.spread(drops));
        checks.check(LandformChecks.quantile(cracks, 0) >= 1.5 && LandformChecks.quantile(cracks, 1) <= 22, "crevasses open on 2-20 %% of the ice: %s", LandformChecks.spread(cracks));
        checks.check(LandformChecks.quantile(caveVolumes, 0.5) >= 900, "ice caves (blocks of air): %s; %d of %d open at the front", LandformChecks.spread(caveVolumes), mouths, caves);
        checks.check(caves > 0 && mouths >= caves * 0.6, "ice caves open at the front: %d of %d", mouths, caves);
        checks.check(cliffs.isEmpty() || LandformChecks.quantile(cliffs, 0) >= 9, "ice cliffs above the water: %s", LandformChecks.spread(cliffs));
        checks.check(bergs == 0 || bergsFound >= bergs * 0.45, "icebergs standing in water: %d of %d places", bergsFound, bergs);
        checks.check(lakeWater.isEmpty() || LandformChecks.quantile(lakeWater, 0) >= 85, "lakes at the foot (%% water or ice): %s", LandformChecks.spread(lakeWater));
        checks.check(banks.isEmpty() || LandformChecks.quantile(banks, 0) >= 2, "moraine above the lake: %s", LandformChecks.spread(banks));
        checks.check(LandformChecks.quantile(wallsAbove, 0.5) >= 4, "valley sides above the ice (24-48 blocks from it): %s", LandformChecks.spread(wallsAbove));
        checks.check(looseWater <= 4, "water standing on the ice or leaking from a lake: %d places", looseWater);
        checks.info("mean step between neighbouring ice columns %s; features %.1f ms per chunk (%d chunks)", LandformChecks.spread(roughness), decorateMillis / Math.max(1, chunks), chunks);
    }
}

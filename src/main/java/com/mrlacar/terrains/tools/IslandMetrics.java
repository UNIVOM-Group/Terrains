package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.island.IslandField;
import com.mrlacar.terrains.worldgen.island.IslandGroup;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import java.util.HashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

final class IslandMetrics {
    private static final int SURVEY = 20_480;
    private static final int STEP = 64;
    private static final int MEASURED_SEEDS = 2;
    private static final int MARGIN = 20;
    private static final int FLANK_RAYS = 16;
    private static final int FLANK_STEP = 4;
    private static final int FLANK_FROM = 59;
    private static final int FLANK_WET = 60;
    private static final double OCEAN = -0.19;
    private static final double DEEP = -0.455;

    private final LandformChecks checks = new LandformChecks();
    private final Map<IslandGroup.Kind, Integer> kinds = new EnumMap<>(IslandGroup.Kind.class);
    private final Map<IslandGroup.Kind, Integer> measured = new EnumMap<>(IslandGroup.Kind.class);
    private final DoubleArrayList spacing = new DoubleArrayList();
    private final DoubleArrayList diameters = new DoubleArrayList();
    private final DoubleArrayList lagoonDepths = new DoubleArrayList();
    private final DoubleArrayList ringLand = new DoubleArrayList();
    private final DoubleArrayList ringSand = new DoubleArrayList();
    private final DoubleArrayList corals = new DoubleArrayList();
    private final DoubleArrayList palms = new DoubleArrayList();
    private final DoubleArrayList isleCounts = new DoubleArrayList();
    private final DoubleArrayList beachSand = new DoubleArrayList();
    private final DoubleArrayList jungleLogs = new DoubleArrayList();
    private final DoubleArrayList isleHeights = new DoubleArrayList();
    private final DoubleArrayList islets = new DoubleArrayList();
    private final DoubleArrayList cliffHeights = new DoubleArrayList();
    private final DoubleArrayList cliffRise = new DoubleArrayList();
    private final DoubleArrayList stoneFaces = new DoubleArrayList();
    private final DoubleArrayList spruceLogs = new DoubleArrayList();
    private final DoubleArrayList flankTypical = new DoubleArrayList();
    private final DoubleArrayList flankSteepest = new DoubleArrayList();
    private final DoubleArrayList flankOverall = new DoubleArrayList();
    private long ocean;
    private long openSea;
    private long islandBiome;
    private long raised;
    private long samples;
    private int groups;
    private double decorateMillis;
    private int chunks;
    private long farWrites;

    private IslandMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        return new IslandMetrics().measure(access, seeds, progress);
    }

    private String measure(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(generator, access);
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            IslandField field = IslandField.find(probe.random());
            if (field == null) {
                checks.check(false, "seed %d: no island field", seed);
                continue;
            }
            census(probe, field);
            List<IslandGroup> found = groups(field);
            groups += found.size();
            for (IslandGroup group : found) {
                kinds.merge(group.kind(), 1, Integer::sum);
                double nearest = Double.MAX_VALUE;
                for (IslandGroup other : found) {
                    if (other != group) {
                        nearest = Math.min(nearest, Math.hypot(other.x() - group.x(), other.z() - group.z()));
                    }
                }
                if (nearest < Double.MAX_VALUE) {
                    spacing.add(nearest);
                }
            }
            found.sort(Comparator.comparingDouble(g -> Math.hypot(g.x(), g.z())));
            checks.detail("seed %d: %d island groups; nearest at %s", seed, found.size(),
                    found.stream().limit(6).map(g -> String.format(Locale.ROOT, "(%.0f, %.0f) %s", g.x(), g.z(), g.kind())).toList());
            progress.accept(String.format(Locale.ROOT, "seed %d surveyed: %d groups", seed, found.size()));
            if (s >= MEASURED_SEEDS) {
                continue;
            }
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            for (IslandGroup.Kind kind : IslandGroup.Kind.values()) {
                IslandGroup group = found.stream().filter(g -> g.kind() == kind).findFirst().orElse(null);
                if (group == null) {
                    continue;
                }
                int reach = (int) Math.ceil(group.reach() - IslandField.SHAPE_EXTRA) + MARGIN;
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, (int) group.x() - reach, (int) group.z() - reach,
                        (int) group.x() + reach, (int) group.z() + reach);
                decorateMillis += area.decorateMillis() * area.chunks();
                chunks += area.chunks();
                farWrites += area.farWrites();
                measured.merge(kind, 1, Integer::sum);
                flank(probe, field, group, seed);
                switch (kind) {
                    case ATOLL -> atoll(area, group, field, seed);
                    case TROPICAL -> tropical(area, group, seed);
                    case ROCKY -> rocky(area, group, field, seed);
                }
                progress.accept(String.format(Locale.ROOT, "seed %d: %s at (%.0f, %.0f) measured", seed, kind, group.x(), group.z()));
            }
        }
        verdicts();
        return checks.report("Terrains island check", start);
    }

    private void census(GeneratorProbe probe, IslandField field) {
        int n = 2 * SURVEY / STEP;
        long[][] rows = new long[n][5];
        Parallel.forEachRow(n, z -> {
            for (int x = 0; x < n; x++) {
                int blockX = x * STEP - SURVEY;
                int blockZ = z * STEP - SURVEY;
                rows[z][0]++;
                double continents = probe.continentalness(blockX, blockZ);
                if (continents < OCEAN) {
                    rows[z][1]++;
                }
                if (continents >= DEEP && continents < OCEAN) {
                    rows[z][2]++;
                }
                Holder<Biome> biome = probe.biome(blockX, 64, blockZ);
                if (biome.is(TerrainsBiomes.ATOLL) || biome.is(TerrainsBiomes.TROPICAL_ISLES) || biome.is(TerrainsBiomes.ROCKY_ISLES)) {
                    rows[z][3]++;
                }
                if (field.value(1, blockX, 0, blockZ) > 0.5) {
                    rows[z][4]++;
                }
            }
        }, Parallel.Progress.NONE);
        for (long[] row : rows) {
            samples += row[0];
            ocean += row[1];
            openSea += row[2];
            islandBiome += row[3];
            raised += row[4];
        }
    }

    private List<IslandGroup> groups(IslandField field) {
        int cells = SURVEY / IslandField.CELL;
        int n = 2 * cells;
        IslandGroup[] found = new IslandGroup[n * n];
        Parallel.forEachRow(n, row -> {
            for (int i = 0; i < n; i++) {
                found[row * n + i] = field.groupInCell(i - cells, row - cells);
            }
        }, Parallel.Progress.NONE);
        List<IslandGroup> list = new ArrayList<>();
        for (IslandGroup group : found) {
            if (group != null) {
                list.add(group);
            }
        }
        return list;
    }

    private void atoll(GeneratedArea area, IslandGroup group, IslandField field, long seed) {
        GeneratedArea.Column[] columns = area.columns();
        IslandField.Shape shape = new IslandField.Shape();
        double far = 0;
        int ring = 0;
        int dry = 0;
        int sandy = 0;
        DoubleArrayList depths = new DoubleArrayList();
        int lagoonColumns = 0;
        int lagoonWet = 0;
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                int blockX = area.minX + x;
                int blockZ = area.minZ + z;
                GeneratedArea.Column column = columns[z * area.width + x];
                if (area.biome(blockX, 64, blockZ).is(TerrainsBiomes.ATOLL)) {
                    far = Math.max(far, Math.hypot(blockX + 0.5 - group.x(), blockZ + 0.5 - group.z()));
                }
                field.shape(group, blockX, blockZ, shape);
                if (shape.height >= 59 && shape.inland > -25 && shape.inland < 25) {
                    ring++;
                    if (!column.wet() && column.ground() >= 62) {
                        dry++;
                        sandy += column.top().is(BlockTags.SAND) ? 1 : 0;
                    }
                } else if (shape.inland > 25) {
                    lagoonColumns++;
                    if (column.wet()) {
                        lagoonWet++;
                        depths.add(column.fluidTop() - column.ground());
                    }
                }
            }
        }
        int coral = area.count((y, state) -> y < 63 && (state.is(BlockTags.CORALS) || state.is(BlockTags.CORAL_BLOCKS) || state.is(BlockTags.WALL_CORALS)));
        int pickles = area.count((y, state) -> state.is(Blocks.SEA_PICKLE));
        int logs = area.count((y, state) -> y > 62 && state.is(TerrainsBlocks.PALM_LOG.get()));
        diameters.add(2 * far);
        lagoonDepths.add(LandformChecks.quantile(depths, 0.5));
        ringLand.add(100.0 * dry / Math.max(1, ring));
        ringSand.add(100.0 * sandy / Math.max(1, dry));
        corals.add(coral);
        palms.add(logs);
        checks.detail("seed %d: atoll at (%.0f, %.0f): ring %.0f, half width %.0f, ellipse %.2f, %d passes, lagoon floor %.0f; atoll biome reaches %.0f from the centre; "
                        + "ring %d columns, %.0f %% dry land (%.0f %% sand); lagoon %d columns, %.0f %% water, depth %s; %d coral blocks, %d sea pickles, %d palm logs",
                seed, group.x(), group.z(), group.ring(), group.half(), group.ellipse(), group.passCount(), group.lagoon(), far, ring, 100.0 * dry / Math.max(1, ring),
                100.0 * sandy / Math.max(1, dry), lagoonColumns, 100.0 * lagoonWet / Math.max(1, lagoonColumns), LandformChecks.spread(depths), coral, pickles, logs);
        checks.detail("seed %d: atoll ground %s", seed, ground(columns));
    }

    private static String ground(GeneratedArea.Column[] columns) {
        int[] floors = {62, 50, 36};
        StringBuilder out = new StringBuilder();
        int above = Integer.MAX_VALUE;
        for (int low : floors) {
            Map<Block, Integer> seen = new HashMap<>();
            int total = 0;
            for (GeneratedArea.Column column : columns) {
                if (column.ground() >= low && column.ground() < above) {
                    seen.merge(column.top().getBlock(), 1, Integer::sum);
                    total++;
                }
            }
            out.append(out.isEmpty() ? "" : "; ").append("from y ").append(low).append(" (").append(total).append(" columns)");
            for (Map.Entry<Block, Integer> entry : seen.entrySet().stream().sorted(Map.Entry.<Block, Integer>comparingByValue().reversed()).limit(6).toList()) {
                out.append(String.format(Locale.ROOT, " %s %.0f %%", BlockPalette.name(entry.getKey()), 100.0 * entry.getValue() / total));
            }
            above = low;
        }
        return out.toString();
    }

    private void tropical(GeneratedArea area, IslandGroup group, long seed) {
        GeneratedArea.Column[] columns = area.columns();
        boolean[] land = land(area, columns, TerrainsBiomes.TROPICAL_ISLES);
        List<Integer> sizes = components(area, land);
        int shore = 0;
        int shoreSand = 0;
        Map<String, Integer> others = new java.util.TreeMap<>();
        int highest = 0;
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                int i = z * area.width + x;
                if (!land[i]) {
                    continue;
                }
                highest = Math.max(highest, columns[i].ground());
                if (nearWater(area, land, x, z, 2)) {
                    shore++;
                    if (columns[i].top().is(BlockTags.SAND)) {
                        shoreSand++;
                    } else {
                        others.merge(columns[i].top().getBlock().getName().getString() + (columns[i].ground() > 66 ? " high" : ""), 1, Integer::sum);
                    }
                }
            }
        }
        int logs = area.count((y, state) -> y > 62 && (state.is(Blocks.JUNGLE_LOG) || state.is(TerrainsBlocks.PALM_LOG.get())));
        int leaves = area.count((y, state) -> y > 62 && (state.is(Blocks.JUNGLE_LEAVES) || state.is(TerrainsBlocks.PALM_LEAVES.get())));
        int bamboo = area.count((y, state) -> state.is(Blocks.BAMBOO));
        long isles = sizes.stream().filter(size -> size >= 20).count();
        isleCounts.add(isles);
        beachSand.add(100.0 * shoreSand / Math.max(1, shore));
        jungleLogs.add(logs);
        isleHeights.add(highest - 62);
        checks.detail("seed %d: tropical isles at (%.0f, %.0f): %d planned, %d islands of 20+ columns (sizes %s), top %d; shore %d columns, %.0f %% sand (others %s); %d jungle logs, %d leaves, %d bamboo",
                seed, group.x(), group.z(), group.isles().length, isles, sizes.stream().limit(8).toList(), highest, shore, 100.0 * shoreSand / Math.max(1, shore), others, logs, leaves, bamboo);
        checks.detail("seed %d: ground of the tropical isles %s", seed, ground(columns));
    }

    private void rocky(GeneratedArea area, IslandGroup group, IslandField field, long seed) {
        GeneratedArea.Column[] columns = area.columns();
        boolean[] land = land(area, columns, TerrainsBiomes.ROCKY_ISLES);
        List<Integer> sizes = components(area, land);
        int highest = 0;
        int highX = 0;
        int highZ = 0;
        DoubleArrayList rises = new DoubleArrayList();
        int steep = 0;
        int stony = 0;
        for (int z = 1; z + 1 < area.depth; z++) {
            for (int x = 1; x + 1 < area.width; x++) {
                int i = z * area.width + x;
                if (!land[i]) {
                    continue;
                }
                if (columns[i].ground() > highest) {
                    highest = columns[i].ground();
                    highX = area.minX + x;
                    highZ = area.minZ + z;
                }
                int rise = Math.max(Math.abs(columns[i + 1].ground() - columns[i - 1].ground()), Math.abs(columns[i + area.width].ground() - columns[i - area.width].ground()));
                if (nearWater(area, land, x, z, 3)) {
                    rises.add(rise / 2.0);
                }
                if (rise >= 4) {
                    steep++;
                    BlockState top = columns[i].top();
                    stony += top.is(BlockTags.BASE_STONE_OVERWORLD) || top.is(Blocks.COBBLESTONE) || top.is(Blocks.GRAVEL) ? 1 : 0;
                }
            }
        }
        int logs = area.count((y, state) -> y > 62 && state.is(Blocks.SPRUCE_LOG));
        long isles = sizes.stream().filter(size -> size >= 20).count();
        islets.add(isles);
        cliffHeights.add(highest - 62);
        int cliffs = 0;
        for (double rise : rises) {
            cliffs += rise >= 2 ? 1 : 0;
        }
        cliffRise.add(100.0 * cliffs / Math.max(1, rises.size()));
        stoneFaces.add(100.0 * stony / Math.max(1, steep));
        spruceLogs.add(logs);
        checks.detail("seed %d: rocky isles at (%.0f, %.0f): highest (%d, %d), natural floor there %.0f; planned %s", seed, group.x(), group.z(), highX, highZ, field.floor(highX, highZ),
                java.util.Arrays.stream(group.isles()).map(isle -> String.format(Locale.ROOT, "(%.0f, %.0f) r %.0f top %.0f", isle.x(), isle.z(), isle.radius(), isle.top())).toList());
        checks.detail("seed %d: rocky isles at (%.0f, %.0f): %d planned, %d islets of 20+ columns (sizes %s), top %d; rise at the shore %s per block; steep faces %d, %.0f %% bare rock; %d spruce logs",
                seed, group.x(), group.z(), group.isles().length, isles, sizes.stream().limit(10).toList(), highest, LandformChecks.spread(rises), steep, 100.0 * stony / Math.max(1, steep), logs);
    }

    private void flank(GeneratorProbe probe, IslandField field, IslandGroup group, long seed) {
        int reach = (int) Math.floor(group.reach());
        double[] steepest = new double[FLANK_RAYS];
        double[] overall = new double[FLANK_RAYS];
        String[] where = new String[FLANK_RAYS];
        Parallel.forEachRow(FLANK_RAYS, k -> {
            double angle = 2 * Math.PI * k / FLANK_RAYS;
            double c = Math.cos(angle);
            double s = Math.sin(angle);
            IslandField.Shape shape = new IslandField.Shape();
            int[] ground = new int[reach + 1];
            boolean[] lifted = new boolean[reach + 1];
            int last = -1;
            for (int r = 0; r <= reach; r++) {
                int x = (int) Math.floor(group.x() + c * r);
                int z = (int) Math.floor(group.z() + s * r);
                ground[r] = probe.surface(x, z).ground();
                field.shape(group, x, z, shape);
                lifted[r] = shape.height > shape.floor + 1;
                if (ground[r] >= FLANK_FROM) {
                    last = r;
                }
            }
            steepest[k] = -1;
            if (last < 0) {
                return;
            }
            int end = last;
            while (end < reach && lifted[end + 1]) {
                end++;
            }
            double worst = 0;
            int worstAt = last;
            for (int r = last; r + FLANK_STEP <= end; r++) {
                if (ground[r] > FLANK_WET) {
                    continue;
                }
                double drop = (ground[r] - ground[r + FLANK_STEP]) / (double) FLANK_STEP;
                if (drop > worst) {
                    worst = drop;
                    worstAt = r;
                }
            }
            steepest[k] = worst;
            overall[k] = (ground[last] - ground[end]) / (double) Math.max(1, end - last);
            where[k] = String.format(Locale.ROOT, "ray %d: shore %d, steepest %.2f at %d (%d -> %d), seabed %d at %d", k, last, worst, worstAt, ground[worstAt],
                    ground[Math.min(end, worstAt + FLANK_STEP)], ground[end], end);
        }, percent -> {
        });
        DoubleArrayList rays = new DoubleArrayList();
        DoubleArrayList slopes = new DoubleArrayList();
        int worstRay = -1;
        for (int k = 0; k < FLANK_RAYS; k++) {
            if (steepest[k] >= 0) {
                rays.add(steepest[k]);
                slopes.add(overall[k]);
                worstRay = worstRay < 0 || steepest[k] > steepest[worstRay] ? k : worstRay;
            }
        }
        if (rays.isEmpty()) {
            return;
        }
        flankTypical.add(LandformChecks.quantile(rays, 0.5));
        flankSteepest.add(LandformChecks.quantile(rays, 1));
        flankOverall.add(LandformChecks.quantile(slopes, 0.5));
        checks.detail("seed %d: %s at (%.0f, %.0f): steepest underwater drop per block along %d rays %s; shore-to-seabed slope %s; worst %s", seed, group.kind(), group.x(), group.z(),
                rays.size(), LandformChecks.spread(rays), LandformChecks.spread(slopes), where[worstRay]);
    }

    private static boolean[] land(GeneratedArea area, GeneratedArea.Column[] columns, ResourceKey<Biome> biome) {
        boolean[] land = new boolean[columns.length];
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                int i = z * area.width + x;
                land[i] = !columns[i].wet() && columns[i].ground() >= 62 && area.biome(area.minX + x, 64, area.minZ + z).is(biome);
            }
        }
        return land;
    }

    private static boolean nearWater(GeneratedArea area, boolean[] land, int x, int z, int reach) {
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int nx = x + dx;
                int nz = z + dz;
                if (nx >= 0 && nz >= 0 && nx < area.width && nz < area.depth && !land[nz * area.width + nx]) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<Integer> components(GeneratedArea area, boolean[] land) {
        int[] label = new int[land.length];
        List<Integer> sizes = new ArrayList<>();
        int[] stack = new int[land.length];
        for (int start = 0; start < land.length; start++) {
            if (!land[start] || label[start] != 0) {
                continue;
            }
            int id = sizes.size() + 1;
            int top = 0;
            stack[top++] = start;
            label[start] = id;
            int size = 0;
            while (top > 0) {
                int i = stack[--top];
                size++;
                int x = i % area.width;
                int z = i / area.width;
                int[] next = {x > 0 ? i - 1 : -1, x + 1 < area.width ? i + 1 : -1, z > 0 ? i - area.width : -1, z + 1 < area.depth ? i + area.width : -1};
                for (int j : next) {
                    if (j >= 0 && land[j] && label[j] == 0) {
                        label[j] = id;
                        stack[top++] = j;
                    }
                }
            }
            sizes.add(size);
        }
        sizes.sort(Comparator.reverseOrder());
        return sizes;
    }

    private void verdicts() {
        double share = 100.0 * islandBiome / Math.max(1, ocean);
        double raisedShare = 100.0 * raised / Math.max(1, ocean);
        double km2 = (double) STEP * STEP / 1.0e6;
        checks.check(share >= 0.05 && share <= 3, "island biomes cover at most 3 %% of the ocean: %.2f %% (raised sea floor %.2f %%; ocean %.0f %% of the world, open sea %.0f %%)",
                share, raisedShare, 100.0 * ocean / Math.max(1, samples), 100.0 * openSea / Math.max(1, samples));
        double perGroup = ocean * km2 / Math.max(1, groups);
        checks.check(range(spacing, 1300, 2600), "island groups about 1500-2000 blocks apart over the sea (median nearest neighbour 1300-2600): %s; %d groups %s, one per %.1f km2 of ocean",
                LandformChecks.spread(spacing), groups, kinds, perGroup);
        checks.check(measured.getOrDefault(IslandGroup.Kind.ATOLL, 0) > 0 && measured.getOrDefault(IslandGroup.Kind.TROPICAL, 0) > 0 && measured.getOrDefault(IslandGroup.Kind.ROCKY, 0) > 0,
                "all three kinds measured: %s", measured);
        checks.check(range(diameters, 150, 330), "atolls 150-330 blocks across: %s", LandformChecks.spread(diameters));
        checks.check(range(lagoonDepths, 3, 9), "lagoons 3-9 blocks deep: %s", LandformChecks.spread(lagoonDepths));
        checks.check(range(ringLand, 25, 85), "atoll rings 25-85 %% dry land: %s", LandformChecks.spread(ringLand));
        checks.check(range(ringSand, 80, 100), "atoll land is sand: %s", LandformChecks.spread(ringSand));
        checks.check(range(corals, 40, 1.0e9), "coral in the lagoon (blocks): %s", LandformChecks.spread(corals));
        checks.check(range(palms, 15, 1.0e9), "palms on the atoll (logs): %s", LandformChecks.spread(palms));
        checks.check(range(isleCounts, 2, 8), "2-8 tropical islands per group: %s", LandformChecks.spread(isleCounts));
        checks.check(range(beachSand, 65, 100), "sand beaches around the tropical islands: %s %%", LandformChecks.spread(beachSand));
        checks.check(range(jungleLogs, 150, 1.0e9), "jungle on the tropical islands (logs): %s", LandformChecks.spread(jungleLogs));
        checks.check(range(islets, 3, 10), "3-10 rocky islets per group: %s", LandformChecks.spread(islets));
        checks.check(range(cliffHeights, 18, 45), "rocky islets rise 18-45 blocks: %s", LandformChecks.spread(cliffHeights));
        checks.check(range(cliffRise, 40, 100), "cliffs on the shore of the rocky islets (rising 2+ per block): %s %%", LandformChecks.spread(cliffRise));
        checks.check(range(stoneFaces, 55, 100), "bare rock on steep faces: %s %%", LandformChecks.spread(stoneFaces));
        checks.check(range(spruceLogs, 30, 1.0e9), "spruce on the rocky islets (logs): %s", LandformChecks.spread(spruceLogs));
        checks.check(range(flankTypical, 0, 0.9) && range(flankSteepest, 0, 1.3), "gentle underwater flanks (steepest drop per block, typical ray and worst ray per group): %s, worst %s",
                LandformChecks.spread(flankTypical), LandformChecks.spread(flankSteepest));
        checks.check(farWrites == 0, "features stay inside the 3 x 3 chunks: %d writes outside", farWrites);
        double perChunk = decorateMillis / Math.max(1, chunks);
        checks.check(perChunk <= 9, "features %.1f ms per chunk (%d chunks)", perChunk, chunks);
        checks.info("island biome samples %d of %d ocean samples", islandBiome, ocean);
    }

    private static boolean range(DoubleArrayList values, double min, double max) {
        if (values.isEmpty()) {
            return false;
        }
        double median = LandformChecks.quantile(values, 0.5);
        return median >= min && median <= max;
    }
}

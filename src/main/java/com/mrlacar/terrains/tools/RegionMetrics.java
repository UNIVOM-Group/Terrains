package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.GroundBlend;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import com.mrlacar.terrains.worldgen.painted.PaintedField;
import com.mrlacar.terrains.worldgen.painted.PaintedGround;
import com.mrlacar.terrains.worldgen.shield.ShieldGround;
import com.mrlacar.terrains.worldgen.valley.Fall;
import com.mrlacar.terrains.worldgen.valley.ValleyField;
import com.mrlacar.terrains.worldgen.valley.ValleyGround;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

final class RegionMetrics {
    private static final int N = 340;
    private static final int STEP = 48;
    private static final int ORIGIN = -N * STEP / 2;
    private static final int HALF = 48;
    private static final int PER_SEED = 2;
    private static final int APART = 900;
    private static final int TILE = 8;
    private static final int SEA = 62;
    private static final int FALLS = 2;
    private static final int TIMED = 8;
    private static final int SURVEY_TILES = 250;
    private static final int PROFILE = 168;
    private static final int PROFILE_STEP = 8;
    private static final int MAP_COLUMNS = 80;
    private static final int MAP_ROWS = 50;
    private static final int MAP_STEP = 9;
    private static final int REACH = 4;
    private static final int NEEDLE = 8;
    private static final int NEEDLE_CELLS = 1500;
    private static final String[][] LOOKS = {{"grass_block", "."}, {"granite", "g"}, {"stone", "s"}, {"diorite", "d"}, {"andesite", "a"}, {"tuff", "t"}, {"gravel", ":"}, {"sand", ","},
            {"podzol", "p"}, {"coarse_dirt", "c"}, {"moss_block", "m"}, {"mud", "u"}, {"cobblestone", "o"}, {"mossy_cobblestone", "O"}, {"clay", "l"}, {"dirt", "r"}, {"terracotta", "P"},
            {"orange_terracotta", "N"}, {"yellow_terracotta", "Y"}, {"white_terracotta", "W"}, {"light_gray_terracotta", "L"}, {"red_terracotta", "E"}, {"brown_terracotta", "B"},
            {"gray_terracotta", "G"}, {"pink_terracotta", "K"}, {"smooth_sandstone", "C"}, {"packed_mud", "M"}, {"red_sand", "R"}};
    private static final Map<String, double[]> SHARES = new LinkedHashMap<>();

    static {
        SHARES.put("granite_valley", new double[]{0.8, 2.0});
        SHARES.put("lake_shield", new double[]{1.5, 3.5});
        SHARES.put("painted_hills", new double[]{0.7, 1.8});
        SHARES.put("hoodoos", new double[]{0.4, 1.2});
    }

    private static final class Site {
        private final String name;
        private final DoubleArrayList patches = new DoubleArrayList();
        private final DoubleArrayList heights = new DoubleArrayList();
        private final Map<String, Integer> tops = new HashMap<>();
        private final Map<String, Long> timings = new HashMap<>();
        private final List<String> lines = new ArrayList<>();
        private long cells;
        private int count;
        private long windows;
        private long chunks;
        private long columns;
        private long wet;
        private long tiles;
        private long flat;
        private long trunks;
        private long covered;
        private long falling;
        private long thin;
        private long far;
        private long problems;
        private double millis;
        private double paint;
        private double terrain;
        private long painted;
        private boolean view;
        private char[] looks;
        private long surveyed;
        private long level;
        private long gentle;
        private long water;
        private long standing;
        private long stood;
        private long pillars;
        private long needles;
        private long sampled;

        private Site(String name) {
            this.name = name;
        }

        private String full() {
            return "terrains:" + this.name;
        }
    }

    private record Grid(String[] cells) {
        private String at(int x, int z) {
            return x < 0 || z < 0 || x >= N || z >= N ? "" : this.cells[z * N + x];
        }
    }

    private RegionMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, String wanted, Consumer<String> progress) {
        long start = System.nanoTime();
        LandformChecks checks = new LandformChecks();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        Decorator decorator = new Decorator(generator, access);
        List<String> words = new ArrayList<>(wanted.isEmpty() ? List.of() : List.of(wanted.split("\\+")));
        boolean share = !words.remove("windows");
        boolean map = words.remove("map");
        boolean view = words.remove("view");
        List<Site> sites = new ArrayList<>();
        for (String name : SHARES.keySet()) {
            if (words.isEmpty() || words.stream().anyMatch(name::contains)) {
                sites.add(new Site(name));
                sites.get(sites.size() - 1).view = view;
            }
        }
        long land = 0;
        long all = 0;
        int falls = 0;
        double fallArea = 0;
        DoubleArrayList drops = new DoubleArrayList();
        long leaks = 0;
        long fallWindows = 0;
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            Grid grid = survey(probe);
            for (String name : grid.cells()) {
                land += name.contains("ocean") || name.contains("river") ? 0 : 1;
                all++;
            }
            progress.accept("seed " + seed + " surveyed");
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            ValleyField valley = ValleyField.find(probe.random());
            for (Site site : sites) {
                patches(site, grid);
                tiles(site, probe, grid, seed);
                for (int[] spot : spots(grid, site, seed)) {
                    if (map) {
                        map(site, probe, seed, spot[0], spot[1]);
                    }
                    window(site, carved, decorator, access, probe, seed, spot[0], spot[1]);
                }
                progress.accept("seed " + seed + " " + site.name + " measured");
                if (!site.name.equals("granite_valley") || valley == null) {
                    continue;
                }
                List<Fall> found = new ArrayList<>();
                for (int cellZ = -24; cellZ < 24; cellZ++) {
                    for (int cellX = -24; cellX < 24; cellX++) {
                        Fall fall = valley.fall(cellX, cellZ);
                        if (fall != null) {
                            found.add(fall);
                            drops.add(fall.lip() - fall.pool());
                        }
                    }
                }
                falls += found.size();
                double[] needles = planned(valley, grid, site.full());
                checks.info("seed %d: %.2f %% of the planned valley ground is a needle, %,.0f samples in %,.0f places", seed, 100 * needles[1] / Math.max(1, needles[0]), needles[0], needles[2]);
                int cells = 24 * 150 / STEP;
                for (int j = N / 2 - cells; j < N / 2 + cells; j++) {
                    for (int i = N / 2 - cells; i < N / 2 + cells; i++) {
                        fallArea += site.full().equals(grid.at(i, j)) ? STEP * STEP / 1.0e6 : 0;
                    }
                }
                Collections.shuffle(found, new Random(seed));
                for (Fall fall : found.subList(0, Math.min(FALLS, found.size()))) {
                    fallWindows++;
                    leaks += fallWindow(checks, carved, decorator, access, probe, seed, fall);
                }
                int shown = 0;
                for (Fall fall : found) {
                    if (shown++ == 2) {
                        break;
                    }
                    profile(checks, carved, access, probe, seed, fall);
                }
                progress.accept("seed " + seed + " falls measured");
            }
        }
        checks.info("%,d x %,d blocks surveyed every %d blocks for %d seed(s), %.1f %% land; windows of %d blocks", N * STEP, N * STEP, STEP, seeds.length,
                100.0 * land / all, 2 * HALF);
        for (Site site : sites) {
            double[] range = SHARES.get(site.name);
            double percent = 100.0 * site.cells / land;
            if (share) {
                checks.check(percent >= range[0] && percent <= range[1], "%s covers %.1f-%.1f %% of the land: %.2f %%", site.name, range[0], range[1], percent);
            }
            checks.info("%s: %d patches of 8+ samples, %.1f per 100 square km of land; a point of it lies in a patch of 10/50/90 %%: %.0f / %.0f / %.0f blocks across", site.name, site.count,
                    site.count * 1.0e8 / (land * STEP * STEP), LandformChecks.quantile(site.patches, 0.1),
                    LandformChecks.quantile(site.patches, 0.5), LandformChecks.quantile(site.patches, 0.9));
            checks.info("%s: %,d tiles of 8x8 over all its land: %.0f %% flat (within 2 blocks, dry), %.0f %% gentle (within 4), %.1f %% of the points under water", site.name, site.surveyed,
                    100.0 * site.level / Math.max(1, site.surveyed), 100.0 * site.gentle / Math.max(1, site.surveyed), 100.0 * site.water / Math.max(1, 9 * site.surveyed));
            if (site.windows == 0) {
                checks.check(false, "%s: no window found", site.name);
                continue;
            }
            double columns = Math.max(1, site.columns);
            checks.info("%s: %d windows, %.0f %% of the 8x8 tiles flat (within 2 blocks, dry), %.1f %% water, %.2f trunks a chunk, %.1f %% under leaves, height %.0f / %.0f / %.0f / %.0f / %.0f",
                    site.name, site.windows, 100.0 * site.flat / Math.max(1, site.tiles), 100.0 * site.wet / columns, site.trunks * 256 / columns, 100.0 * site.covered / columns,
                    LandformChecks.quantile(site.heights, 0), LandformChecks.quantile(site.heights, 0.1), LandformChecks.quantile(site.heights, 0.5),
                    LandformChecks.quantile(site.heights, 0.9), LandformChecks.quantile(site.heights, 1));
            checks.info("%s: ground %s", site.name, common(site.tops, columns));
            checks.info("%s: %.2f %% of the ground is a needle (%d or more blocks above the ground %d blocks away on all four sides)", site.name, 100.0 * site.needles / Math.max(1, site.sampled), NEEDLE, REACH);
            if (site.pillars > 0) {
                checks.info("%s: %.2f pillars a chunk of its biome, %.0f %% of the ground stands more than 4 blocks above its 8x8 tile", site.name, site.pillars * 256.0 / columns,
                        100.0 * site.standing / Math.max(1, site.stood));
            }
            checks.info("%s: terrain %.1f ms a chunk on one thread, decoration %.1f ms, painter %.2f ms; own features %s", site.name, site.terrain / site.windows, site.millis / Math.max(1, site.chunks), site.paint / Math.max(1, site.painted),
                    own(site));
            checks.check(site.far == 0, "%s: no writes beyond the 3x3 chunks: %d", site.name, site.far);
            checks.info("%s: falling water %d, thin ground %d, loose blocks %d", site.name, site.falling, site.thin, site.problems);
            site.lines.forEach(line -> checks.detail("%s", line));
        }
        if (falls > 0) {
            checks.info("waterfalls: %d, %.1f a square km of valley, drop %s", falls, falls / Math.max(1.0e-9, fallArea), LandformChecks.spread(drops));
            checks.check(leaks == 0, "waterfalls do not leak: %d sources beside open air in %d windows", leaks, fallWindows);
        }
        return checks.report("Terrains granite valley, lake shield, painted hills and hoodoos", start);
    }

    private static boolean needle(double at, double west, double east, double north, double south) {
        return at - west >= NEEDLE && at - east >= NEEDLE && at - north >= NEEDLE && at - south >= NEEDLE;
    }

    private static double[] planned(ValleyField valley, Grid grid, String name) {
        double[] sums = new double[3];
        int side = STEP / REACH + 2;
        double[] targets = new double[side * side];
        for (int cell = 0; cell < N * N && sums[2] < NEEDLE_CELLS; cell += 7) {
            if (!name.equals(grid.at(cell % N, cell / N))) {
                continue;
            }
            sums[2]++;
            for (int k = 0; k < targets.length; k++) {
                ValleyField.Spot spot = valley.spot(ORIGIN + cell % N * STEP + (k % side - 1) * REACH, ORIGIN + cell / N * STEP + (k / side - 1) * REACH);
                targets[k] = spot.where > 0 ? spot.target : Double.NaN;
            }
            for (int k = 0; k < targets.length; k++) {
                if (k % side > 0 && k / side > 0 && k % side < side - 1 && k / side < side - 1) {
                    sums[0]++;
                    sums[1] += needle(targets[k], targets[k - 1], targets[k + 1], targets[k - side], targets[k + side]) ? 1 : 0;
                }
            }
        }
        return sums;
    }

    private static String own(Site site) {
        StringBuilder out = new StringBuilder();
        site.timings.entrySet().stream().filter(entry -> entry.getKey().startsWith("terrains:") && !entry.getKey().contains("cave")).sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(8).forEach(entry -> out.append(String.format(Locale.ROOT, "%s %.2f; ", entry.getKey().substring(9), entry.getValue() / 1.0e6 / Math.max(1, site.chunks))));
        return out.toString();
    }

    private static String common(Map<String, Integer> map, double columns) {
        return String.join(", ", map.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(12)
                .map(entry -> entry.getKey() + " " + Math.round(100.0 * entry.getValue() / columns)).toList());
    }

    private static Grid survey(GeneratorProbe probe) {
        MultiNoiseBiomeSource source = (MultiNoiseBiomeSource) probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        String[] cells = new String[N * N];
        Parallel.forEachRow(N, row -> {
            for (int column = 0; column < N; column++) {
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(ORIGIN + column * STEP + STEP / 2, CaveTable.SURFACE_SAMPLE_Y,
                        ORIGIN + row * STEP + STEP / 2);
                Climate.TargetPoint target = Climate.target((float) sampler.temperature().compute(point), (float) sampler.humidity().compute(point),
                        (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F, (float) sampler.weirdness().compute(point));
                cells[row * N + column] = GeneratorProbe.biomeName(source.getNoiseBiome(target));
            }
        }, Parallel.Progress.NONE);
        return new Grid(cells);
    }

    private static void patches(Site site, Grid grid) {
        boolean[] seen = new boolean[N * N];
        int[] queue = new int[N * N];
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] || !site.full().equals(grid.cells()[i])) {
                continue;
            }
            int head = 0;
            int tail = 0;
            queue[tail++] = i;
            seen[i] = true;
            while (head < tail) {
                int at = queue[head++];
                for (int k = 0; k < 4; k++) {
                    int x = at % N + (k == 0 ? 1 : k == 1 ? -1 : 0);
                    int z = at / N + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    if (site.full().equals(grid.at(x, z)) && !seen[z * N + x]) {
                        seen[z * N + x] = true;
                        queue[tail++] = z * N + x;
                    }
                }
            }
            site.cells += tail;
            if (tail >= 8) {
                for (int k = 0; k < tail; k++) {
                    site.patches.add(Math.sqrt(tail) * STEP);
                }
                site.count++;
            }
        }
    }

    private static void tiles(Site site, GeneratorProbe probe, Grid grid, long seed) {
        List<Integer> own = new ArrayList<>();
        for (int i = 0; i < N * N; i++) {
            if (site.full().equals(grid.cells()[i])) {
                own.add(i);
            }
        }
        Collections.shuffle(own, new Random(seed));
        int count = Math.min(SURVEY_TILES, own.size());
        int[][] rows = new int[count][];
        Parallel.forEachRow(count, row -> {
            int cell = own.get(row);
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            int wet = 0;
            for (int k = 0; k < 9; k++) {
                GeneratorProbe.Surface surface = probe.surface(ORIGIN + cell % N * STEP + STEP / 2 + k % 3 * 7 / 2, ORIGIN + cell / N * STEP + STEP / 2 + k / 3 * 7 / 2);
                low = Math.min(low, surface.ground());
                high = Math.max(high, surface.ground());
                wet += surface.wet() ? 1 : 0;
            }
            rows[row] = new int[]{wet == 0 && high - low <= 2 ? 1 : 0, wet == 0 && high - low <= 4 ? 1 : 0, wet};
        }, Parallel.Progress.NONE);
        for (int[] row : rows) {
            site.surveyed++;
            site.level += row[0];
            site.gentle += row[1];
            site.water += row[2];
        }
    }

    private static List<int[]> spots(Grid grid, Site site, long seed) {
        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < N * N; i++) {
            int same = 0;
            for (int k = 0; k < 9; k++) {
                same += site.full().equals(grid.at(i % N + k % 3 - 1, i / N + k / 3 - 1)) ? 1 : 0;
            }
            if (same >= 8) {
                candidates.add(i);
            }
        }
        Collections.shuffle(candidates, new Random(seed ^ site.name.hashCode()));
        List<int[]> chosen = new ArrayList<>();
        for (int cell : candidates) {
            int x = ORIGIN + cell % N * STEP + STEP / 2;
            int z = ORIGIN + cell / N * STEP + STEP / 2;
            if (chosen.size() < PER_SEED && chosen.stream().allMatch(p -> Math.hypot(p[0] - x, p[1] - z) >= APART)) {
                chosen.add(new int[]{x, z});
            }
        }
        return chosen;
    }

    private static void window(Site site, CarvedChunks carved, Decorator decorator, RegistryAccess access, GeneratorProbe probe, long seed, int x, int z) {
        int minX = Math.floorDiv(x, 16) * 16 - HALF;
        int minZ = Math.floorDiv(z, 16) * 16 - HALF;
        decorator.timeFeatures(true);
        GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, minX, minZ, minX + 2 * HALF - 1, minZ + 2 * HALF - 1);
        decorator.timings().forEach((name, nanos) -> site.timings.merge(name, nanos, Long::sum));
        decorator.timeFeatures(false);
        site.windows++;
        site.chunks += area.chunks();
        site.millis += area.decorateMillis() * area.chunks();
        site.far += area.farWrites();
        long loose = 0;
        List<String> notes = new ArrayList<>();
        for (Map.Entry<String, LongArrayList> problem : area.unstable().entrySet()) {
            loose += problem.getValue().size();
            if (problem.getKey().startsWith("flowing") || problem.getValue().size() > 12) {
                notes.add(area.describe(problem.getKey(), problem.getValue()));
            }
        }
        site.problems += loose;
        int[] grounds = new int[area.width * area.depth];
        boolean[] wets = new boolean[grounds.length];
        boolean[] own = new boolean[grounds.length];
        long[] sums = new long[6];
        site.looks = new char[grounds.length];
        for (int i = 0; i < grounds.length; i++) {
            column(site, area, i, grounds, wets, own, sums);
        }
        long flat = 0;
        long tiles = 0;
        for (int tz = 0; tz < area.depth; tz += TILE) {
            for (int tx = 0; tx < area.width; tx += TILE) {
                int low = Integer.MAX_VALUE;
                int high = Integer.MIN_VALUE;
                int inside = 0;
                int wet = 0;
                for (int k = 0; k < TILE * TILE; k++) {
                    int i = (tz + k / TILE) * area.width + tx + k % TILE;
                    inside += own[i] ? 1 : 0;
                    wet += wets[i] ? 1 : 0;
                    low = Math.min(low, grounds[i]);
                    high = Math.max(high, grounds[i]);
                }
                if (inside >= TILE * TILE / 2) {
                    tiles++;
                    for (int k = 0; k < TILE * TILE; k++) {
                        site.standing += grounds[(tz + k / TILE) * area.width + tx + k % TILE] > low + 4 ? 1 : 0;
                        site.stood++;
                    }
                    flat += wet == 0 && high - low <= 2 ? 1 : 0;
                }
            }
        }
        site.flat += flat;
        site.tiles += tiles;
        for (int k = 0; k < grounds.length; k++) {
            int kx = k % area.width;
            int kz = k / area.width;
            if (own[k] && kx >= REACH && kz >= REACH && kx < area.width - REACH && kz < area.depth - REACH) {
                site.sampled++;
                site.needles += needle(grounds[k], grounds[k - REACH], grounds[k + REACH], grounds[k - REACH * area.width], grounds[k + REACH * area.width]) ? 1 : 0;
            }
        }
        PaintedField painted = site.name.equals("hoodoos") ? PaintedField.find(probe.random()) : null;
        if (painted != null) {
            for (int cellZ = Math.floorDiv(minZ, PaintedField.CELL); cellZ <= Math.floorDiv(minZ + area.depth - 1, PaintedField.CELL); cellZ++) {
                for (int cellX = Math.floorDiv(minX, PaintedField.CELL); cellX <= Math.floorDiv(minX + area.width - 1, PaintedField.CELL); cellX++) {
                    site.pillars += painted.hoodoo(cellX, cellZ) == null ? 0 : 1;
                }
            }
        }
        double paint = paint(site, area, probe.random());
        long begin = System.nanoTime();
        for (int k = 0; k < TIMED; k++) {
            carved.prepare((minX >> 4) + 1 + k % 4, (minZ >> 4) + 1 + k / 4);
        }
        double terrain = (System.nanoTime() - begin) / 1.0e6 / TIMED;
        site.terrain += terrain;
        site.lines.add(String.format(Locale.ROOT, "%s at %d %d (seed %d): %.0f %% its own biome, %.0f %% flat, %.1f %% water, decoration %.1f ms, painter %.2f ms, terrain %.1f ms, loose %d", site.name,
                minX + HALF, minZ + HALF, seed, 100.0 * sums[0] / grounds.length, 100.0 * flat / Math.max(1, tiles), 100.0 * sums[1] / Math.max(1, sums[0]), area.decorateMillis(), paint, terrain, loose));
        notes.forEach(note -> site.lines.add("    " + note));
        for (int row = 0; row < 3; row++) {
            StringBuilder line = new StringBuilder("    z " + (minZ + area.depth * (2 * row + 1) / 6) + ":");
            for (int i = 0; i < area.width; i += 4) {
                int at = area.depth * (2 * row + 1) / 6 * area.width + i;
                line.append(' ').append(grounds[at]).append(wets[at] ? "~" : "");
            }
            site.lines.add(line.toString());
        }
        if (site.view) {
            for (int row = 0; row < area.depth; row += 2) {
                StringBuilder blocks = new StringBuilder("    ");
                StringBuilder levels = new StringBuilder("   ");
                for (int column = 0; column < area.width; column++) {
                    int i = row * area.width + column;
                    blocks.append(site.looks[i]);
                    levels.append((char) (wets[i] ? '~' : '0' + Math.floorMod(grounds[i], 10)));
                }
                site.lines.add(blocks.append(levels).toString());
            }
        }
    }

    private static char look(BlockState state) {
        String name = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        for (String[] known : LOOKS) {
            if (known[0].equals(name)) {
                return known[1].charAt(0);
            }
        }
        return '?';
    }

    private static void column(Site site, GeneratedArea area, int i, int[] grounds, boolean[] wets, boolean[] own, long[] sums) {
        int x = area.minX + i % area.width;
        int z = area.minZ + i / area.width;
        int y = area.chunk(x, z).getMaxBuildHeight() - 1;
        boolean covered = false;
        boolean falling = false;
        int trunk = Integer.MIN_VALUE;
        BlockState state = Blocks.AIR.defaultBlockState();
        for (; y > area.chunk(x, z).getMinBuildHeight(); y--) {
            state = area.state(x, y, z);
            if (state.isAir()) {
                continue;
            }
            if (state.is(BlockTags.LOGS)) {
                trunk = y;
                continue;
            }
            if (state.is(BlockTags.LEAVES)) {
                covered = true;
                continue;
            }
            if (!state.getFluidState().isEmpty()) {
                wets[i] = true;
                falling |= state.is(Blocks.WATER) && !state.getFluidState().isSource();
                continue;
            }
            if (state.is(Blocks.ICE)) {
                wets[i] = true;
                continue;
            }
            if (state.is(Blocks.SNOW) || !state.blocksMotion()) {
                continue;
            }
            break;
        }
        grounds[i] = y;
        site.looks[i] = wets[i] ? '~' : trunk != Integer.MIN_VALUE ? '|' : covered ? '*' : look(state);
        Holder<Biome> biome = area.biome(x, Math.max(y, SEA), z);
        own[i] = site.full().equals(GeneratorProbe.biomeName(biome));
        if (!own[i]) {
            return;
        }
        sums[0]++;
        site.columns++;
        site.heights.add(y);
        if (wets[i]) {
            sums[1]++;
            site.wet++;
        } else {
            site.tops.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath(), 1, Integer::sum);
        }
        site.trunks += trunk == y + 1 ? 1 : 0;
        site.covered += covered ? 1 : 0;
        site.falling += falling ? 1 : 0;
        site.thin += area.state(x, y - 1, z).isAir() ? 1 : 0;
    }

    private static double paint(Site site, GeneratedArea area, RandomState random) {
        List<ChunkAccess> chunks = new ArrayList<>();
        for (int z = 8; z < area.depth; z += 16) {
            for (int x = 8; x < area.width; x += 16) {
                chunks.add(area.chunk(area.minX + x, area.minZ + z));
            }
        }
        BiomeManager biomes = new BiomeManager((x, y, z) -> area.chunk(Mth.clamp(QuartPos.toBlock(x), area.minX, area.minX + area.width - 1),
                Mth.clamp(QuartPos.toBlock(z), area.minZ, area.minZ + area.depth - 1)).getNoiseBiome(x, y, z), 0L);
        long begin = System.nanoTime();
        for (ChunkAccess chunk : chunks) {
            GroundBlend blend = new GroundBlend(chunk, biomes::getBiome);
            switch (site.name) {
                case "granite_valley" -> ValleyGround.paint(chunk, random, blend);
                case "lake_shield" -> ShieldGround.paint(chunk, random, blend);
                default -> PaintedGround.paint(chunk, random, blend);
            }
        }
        double millis = (System.nanoTime() - begin) / 1.0e6;
        site.paint += millis;
        site.painted += chunks.size();
        return millis / chunks.size();
    }

    private static long fallWindow(LandformChecks checks, CarvedChunks carved, Decorator decorator, RegistryAccess access, GeneratorProbe probe, long seed, Fall fall) {
        int x = fall.x() - 12 * fall.dx();
        int z = fall.z() - 12 * fall.dz();
        int minX = Math.floorDiv(x - 40, 16) * 16;
        int minZ = Math.floorDiv(z - 40, 16) * 16;
        GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, minX, minZ, minX + 95, minZ + 95);
        int falling = 0;
        int sources = 0;
        for (int dz = -24; dz <= 24; dz++) {
            for (int dx = -24; dx <= 24; dx++) {
                for (int y = fall.pool() - 1; y <= fall.lip() + 12; y++) {
                    BlockState state = area.state(x + dx, y, z + dz);
                    if (state.is(Blocks.WATER)) {
                        falling += state.getFluidState().isSource() ? 0 : 1;
                        sources += state.getFluidState().isSource() ? 1 : 0;
                    }
                }
            }
        }
        LongArrayList open = new LongArrayList();
        LongArrayList every = area.unstable().get("flowing water");
        if (every != null) {
            every.longStream().filter(at -> {
                int dx = BlockPos.getX(at) - fall.x();
                int dz = BlockPos.getZ(at) - fall.z();
                int ahead = dx * fall.dx() + dz * fall.dz();
                return Math.abs(dx * fall.dz() - dz * fall.dx()) <= 9 && ahead >= -fall.length() - 6 && ahead <= 22 && BlockPos.getY(at) >= fall.pool() - 3 && wetBeside(area, BlockPos.of(at));
            }).forEach(open::add);
        }
        long leaks = open.size();
        checks.detail("waterfall at %d %d %d facing %d %d (seed %d): lip %d, pool %d, drop %d; %d falling and %d still water blocks; %d sources beside open air", fall.x(), fall.lip(), fall.z(),
                fall.dx(), fall.dz(), seed, fall.lip(), fall.pool(), fall.lip() - fall.pool(), falling, sources, leaks);
        if (leaks > 0) {
            checks.detail("    %s", area.describe("flowing water", open));
        }
        StringBuilder line = new StringBuilder("    along the brook:");
        for (int behind = 60; behind >= -28; behind -= 3) {
            int px = fall.x() - behind * fall.dx();
            int pz = fall.z() - behind * fall.dz();
            if (!area.contains(px, pz)) {
                continue;
            }
            GeneratedArea.Column column = area.column(px, pz);
            line.append(' ').append(behind == 0 ? "|" : "").append(column.wet() ? column.fluidTop() + "~" : String.valueOf(column.ground()));
        }
        checks.detail("%s", line);
        return leaks;
    }

    private static boolean wetBeside(GeneratedArea area, BlockPos at) {
        for (Direction side : Direction.values()) {
            BlockPos next = at.relative(side);
            if (!area.state(next.getX(), next.getY(), next.getZ()).getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static void map(Site site, GeneratorProbe probe, long seed, int x, int z) {
        String[] heights = new String[MAP_ROWS];
        Parallel.forEachRow(MAP_ROWS, row -> {
            StringBuilder left = new StringBuilder();
            StringBuilder right = new StringBuilder();
            for (int column = 0; column < MAP_COLUMNS; column++) {
                int bx = x + (column - MAP_COLUMNS / 2) * MAP_STEP;
                int bz = z + (row - MAP_ROWS / 2) * MAP_STEP;
                GeneratorProbe.Surface surface = probe.surface(bx, bz);
                int level = Math.max(0, (surface.ground() - SEA) / 5);
                left.append(surface.wet() ? '~' : (char) (level < 10 ? '0' + level : Math.min('Z', 'A' + level - 10)));
                String biome = GeneratorProbe.biomeName(probe.biome(bx, Math.max(SEA, surface.top()), bz));
                right.append(biome.equals(site.full()) ? '#' : biome.contains("river") ? '-' : biome.contains("ocean") ? '=' : biome.startsWith("terrains:") ? '+' : '.');
            }
            heights[row] = left + "   " + right;
        }, Parallel.Progress.NONE);
        site.lines.add(String.format(Locale.ROOT, "%s around %d %d (seed %d), %d blocks a character; 0-9A-Z = height above the sea in steps of 5, ~ water; right: # own biome", site.name, x, z, seed, MAP_STEP));
        for (String line : heights) {
            site.lines.add("  " + line);
        }
    }

    private static void profile(LandformChecks checks, CarvedChunks carved, RegistryAccess access, GeneratorProbe probe, long seed, Fall fall) {
        int x = fall.x() + 60 * fall.dx();
        int z = fall.z() + 60 * fall.dz();
        boolean alongX = fall.dx() != 0;
        GeneratedArea area = GeneratedArea.generate(carved, null, access, probe, seed, alongX ? x - PROFILE : x, alongX ? z : z - PROFILE, alongX ? x + PROFILE : x, alongX ? z : z + PROFILE);
        StringBuilder line = new StringBuilder();
        for (int i = -PROFILE; i <= PROFILE; i += PROFILE_STEP) {
            GeneratedArea.Column column = area.column(alongX ? x + i : x, alongX ? z : z + i);
            line.append(' ').append(column.wet() ? column.fluidTop() + "~" : String.valueOf(column.ground()));
        }
        checks.detail("across the valley at %d %d (seed %d), every %d blocks:%s", x, z, seed, PROFILE_STEP, line);
    }
}

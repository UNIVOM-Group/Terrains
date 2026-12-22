package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainsBiomeBuilder;
import com.mrlacar.terrains.worldgen.caves.CaveColumn;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import com.mrlacar.terrains.worldgen.TerrainsBiomeTable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.IntStream;

final class BiomeMetrics {
    private static final int FULL_SIZE = 65_536;
    private static final int QUICK_SIZE = 32_768;
    private static final int STEP = 32;
    private static final int UNDERGROUND_STEP = 256;
    private static final int[] UNDERGROUND_Y = {-56, -40, -24, -8, 8, 24, 40};
    private static final int[] LAYER_Y = {-60, -52, -44, -36, -28, -20, -12, -4, 4, 12, 20, 28, 36, 44, 52, 60, 76, 92};
    private static final String[] SURFACE_GROUPS = {"elsewhere", "desert", "jungle or mangrove (karst counts as the biome it replaced)", "volcano"};
    private static final int SNOW_CHECK_BLOCKS = 2_500;
    private static final float FROZEN_BELOW = -0.45F;
    private static final float SNOW_ALWAYS_BELOW = 0.15F;
    private static final float SNOW_NEVER_FROM = 0.45F;
    private static final double NONE = Double.POSITIVE_INFINITY;
    private static final int SHARE_CLUSTERS = 16_000;
    private static final double WHOLE_CELL_LEAST = 0.6;
    private static final int QUICK_SHARE_CLUSTERS = 5_000;
    private static final int CLUSTER_SIDE = 3;
    private static final int CLUSTER_SPREAD = 640;
    private static final int VANILLA_SHARE_POINTS = 300_000;
    private static final int SHARE_RADIUS = 400_000;
    private static final float[] DEEP_DARK_LIMITS = {-0.40F, -0.44F, -0.48F, -0.52F, -0.56F, -0.60F};
    private static final int SPAWN_SURVEY_SEEDS = 256;
    private static final int RUBBER_RADIUS = 512;
    private static final Set<String> GOOD_SPAWN = Set.of("minecraft:plains", "minecraft:sunflower_plains", "minecraft:forest",
            "minecraft:flower_forest", "minecraft:birch_forest", "minecraft:old_growth_birch_forest", "minecraft:dark_forest",
            "minecraft:savanna");

    private static final Set<String> OVERLAID = Set.of("terrains:karst", "terrains:impact_zone", "terrains:granite_valley", "terrains:lake_shield", "terrains:painted_hills", "terrains:hoodoos");
    private static final Set<String> DESERTS = Set.of("minecraft:desert", "terrains:desert_spires", "terrains:desert_canyon", "terrains:oasis");
    private static final Set<String> JUNGLES = Set.of("minecraft:jungle", "minecraft:sparse_jungle", "minecraft:bamboo_jungle");
    private static final Set<String> FORESTS = Set.of("minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest",
            "minecraft:old_growth_birch_forest", "minecraft:dark_forest", "minecraft:grove");
    private static final Set<String> SWAMPS = Set.of("minecraft:swamp", "minecraft:mangrove_swamp");
    private static final Set<String> RIVERS = Set.of("minecraft:river", "minecraft:frozen_river");
    private static final Set<String> CAVES = Set.of("minecraft:deep_dark", "minecraft:dripstone_caves", "minecraft:lush_caves");

    private static final String[][] GROUPS = {
            {"desert (desert, spires, canyon, oasis)", "minecraft:desert", "terrains:desert_spires", "terrains:desert_canyon", "terrains:oasis"},
            {"plains (plains, sunflower plains)", "minecraft:plains", "minecraft:sunflower_plains"},
            {"forests (GT rubber: forest, flower, birch, old birch, dark, grove)", "minecraft:forest", "minecraft:flower_forest",
                    "minecraft:birch_forest", "minecraft:old_growth_birch_forest", "minecraft:dark_forest", "minecraft:grove"},
            {"jungles (jungle, sparse, bamboo)", "minecraft:jungle", "minecraft:sparse_jungle", "minecraft:bamboo_jungle"},
            {"swamp", "minecraft:swamp"},
            {"mangrove swamp", "minecraft:mangrove_swamp"},
            {"savannas (savanna, plateau, windswept)", "minecraft:savanna", "minecraft:savanna_plateau", "minecraft:windswept_savanna"},
            {"badlands (badlands, eroded, wooded)", "minecraft:badlands", "minecraft:eroded_badlands", "minecraft:wooded_badlands"},
            {"taigas (taiga, old spruce, old pine)", "minecraft:taiga", "minecraft:old_growth_spruce_taiga", "minecraft:old_growth_pine_taiga"},
            {"snowy flat land (snowy plains, snowy taiga, ice spikes)", "minecraft:snowy_plains", "minecraft:snowy_taiga", "minecraft:ice_spikes"},
            {"snowy mountains (slopes, grove, jagged, frozen peaks)", "minecraft:snowy_slopes", "minecraft:grove", "minecraft:jagged_peaks",
                    "minecraft:frozen_peaks"},
            {"meadow and cherry grove", "minecraft:meadow", "minecraft:cherry_grove"},
            {"stony peaks", "minecraft:stony_peaks"},
            {"windswept hills (hills, gravelly, forest)", "minecraft:windswept_hills", "minecraft:windswept_gravelly_hills", "minecraft:windswept_forest"},
            {"beaches and shores (beach, snowy beach, stony shore)", "minecraft:beach", "minecraft:snowy_beach", "minecraft:stony_shore"},
            {"rivers", "minecraft:river", "minecraft:frozen_river"},
            {"mushroom fields", "minecraft:mushroom_fields"},
    };
    private static final String[] SANDY = {"GT sandy (desert family, beach, badlands, wooded badlands)", "minecraft:desert", "terrains:desert_spires",
            "terrains:desert_canyon", "terrains:oasis", "terrains:atoll", "minecraft:beach", "minecraft:badlands", "minecraft:wooded_badlands"};
    private static final String[] SEAS = {"oceans", "minecraft:ocean", "minecraft:deep_ocean", "minecraft:warm_ocean", "minecraft:lukewarm_ocean", "minecraft:deep_lukewarm_ocean",
            "minecraft:cold_ocean", "minecraft:deep_cold_ocean", "minecraft:frozen_ocean", "minecraft:deep_frozen_ocean"};

    private BiomeMetrics() {
    }

    private static final class Grid {
        final GeneratorProbe probe;
        final int n;
        final int origin;
        final byte[] biome;
        final boolean[] frozen;
        final List<Holder<Biome>> palette = new ArrayList<>();
        private final Map<Holder<Biome>, Integer> index = new ConcurrentHashMap<>();

        Grid(GeneratorProbe probe, int size) {
            this.probe = probe;
            this.n = size / STEP;
            this.origin = -size / 2;
            this.biome = new byte[n * n];
            this.frozen = new boolean[n * n];
        }

        int blockX(int cell) {
            return origin + (cell % n) * STEP + STEP / 2;
        }

        int blockZ(int cell) {
            return origin + (cell / n) * STEP + STEP / 2;
        }

        int indexOf(Holder<Biome> holder) {
            Integer known = index.get(holder);
            return known != null ? known : register(holder);
        }

        private synchronized int register(Holder<Biome> holder) {
            Integer known = index.get(holder);
            if (known != null) {
                return known;
            }
            if (palette.size() >= 127) {
                throw new IllegalStateException("too many biomes for the map");
            }
            palette.add(holder);
            index.put(holder, palette.size() - 1);
            return palette.size() - 1;
        }

        String name(int cell) {
            return GeneratorProbe.biomeName(palette.get(biome[cell]));
        }

        boolean[] mask(Predicate<String> biomes) {
            boolean[] byIndex = new boolean[palette.size()];
            for (int i = 0; i < byIndex.length; i++) {
                byIndex[i] = biomes.test(GeneratorProbe.biomeName(palette.get(i)));
            }
            boolean[] mask = new boolean[n * n];
            for (int cell = 0; cell < mask.length; cell++) {
                mask[cell] = byIndex[biome[cell]];
            }
            return mask;
        }

        Map<String, Long> counts() {
            long[] byIndex = new long[palette.size()];
            for (byte b : biome) {
                byIndex[b]++;
            }
            Map<String, Long> counts = new HashMap<>();
            for (int i = 0; i < byIndex.length; i++) {
                counts.merge(GeneratorProbe.biomeName(palette.get(i)), byIndex[i], Long::sum);
            }
            return counts;
        }
    }

    private static final class Totals {
        final String label;
        final Map<String, Long> surface = new HashMap<>();
        long cells;
        final List<String[]> clusters = new ArrayList<>();
        final Map<String, Long> caves = new HashMap<>();
        long cavePoints;
        final List<Double> desertToFrozen = new ArrayList<>();
        final List<Double> desertToSnow = new ArrayList<>();
        final List<Double> jungleToDesert = new ArrayList<>();
        final List<Double> swampToRiver = new ArrayList<>();
        final List<Double> mangroveToWater = new ArrayList<>();
        final List<String> perSeed = new ArrayList<>();
        final List<String> spawns = new ArrayList<>();
        long snowChecked;
        long snowFound;
        final Map<String, Long> snowByBiome = new HashMap<>();
        final List<Map.Entry<Double, String>> snowNearDesert = new ArrayList<>();
        final long[] deepDarkWhatIf = new long[DEEP_DARK_LIMITS.length + 1];
        final long[][] bandClass = new long[5][3];
        final long[][] bandHumidity = new long[5][5];
        final LayerCounts layers = new LayerCounts();

        Totals(String label) {
            this.label = label;
        }

        double share(String biome) {
            return (double) surface.getOrDefault(biome, 0L) / cells;
        }

        double share(String[] group) {
            long sum = 0;
            for (int i = 1; i < group.length; i++) {
                sum += surface.getOrDefault(group[i], 0L);
            }
            return (double) sum / cells;
        }

        double shareError(String[] group) {
            Set<String> names = new HashSet<>(Arrays.asList(group).subList(1, group.length));
            double mean = share(group);
            double squares = 0.0;
            for (String[] cluster : clusters) {
                int hits = 0;
                for (String name : cluster) {
                    hits += names.contains(name) ? 1 : 0;
                }
                double off = (double) hits / cluster.length - mean;
                squares += off * off;
            }
            return Math.sqrt(squares / (clusters.size() - 1.0) / clusters.size());
        }

        double caveShare(String biome) {
            return (double) caves.getOrDefault(biome, 0L) / cavePoints;
        }
    }

    private static final class LayerCounts {
        final Map<String, long[][]> biomes = new HashMap<>();
        final long[][] points = new long[3][SURFACE_GROUPS.length];

        void add(int layer, int group, String biome) {
            biomes.computeIfAbsent(biome, key -> new long[3][SURFACE_GROUPS.length])[layer][group]++;
            points[layer][group]++;
        }

        synchronized void addAll(LayerCounts other) {
            other.biomes.forEach((biome, counts) -> {
                long[][] into = biomes.computeIfAbsent(biome, key -> new long[3][SURFACE_GROUPS.length]);
                for (int layer = 0; layer < 3; layer++) {
                    for (int group = 0; group < SURFACE_GROUPS.length; group++) {
                        into[layer][group] += counts[layer][group];
                    }
                }
            });
            for (int layer = 0; layer < 3; layer++) {
                for (int group = 0; group < SURFACE_GROUPS.length; group++) {
                    points[layer][group] += other.points[layer][group];
                }
            }
        }

        long count(String biome, int layer, int group) {
            long[][] counts = biomes.get(biome);
            if (counts == null) {
                return 0;
            }
            if (group >= 0) {
                return counts[layer][group];
            }
            return sum(counts[layer]);
        }

        long points(int layer, int group) {
            return group >= 0 ? points[layer][group] : sum(points[layer]);
        }

        double share(Set<String> names, int layer, int group) {
            long count = 0;
            for (String name : names) {
                count += count(name, layer, group);
            }
            long total = points(layer, group);
            return total == 0 ? 0.0 : (double) count / total;
        }

        long everywhere(String biome) {
            long count = 0;
            for (int layer = 0; layer < 3; layer++) {
                count += count(biome, layer, -1);
            }
            return count;
        }
    }

    private static final class Survey {
        final String label;
        int seeds;
        int good;
        final Map<String, Integer> biomes = new HashMap<>();
        final List<Double> distances = new ArrayList<>();

        Survey(String label) {
            this.label = label;
        }

        synchronized void add(String biome, double distance, double rubber) {
            seeds++;
            if (GOOD_SPAWN.contains(biome) && rubber <= RUBBER_RADIUS) {
                good++;
            }
            biomes.merge(biome, 1, Integer::sum);
            distances.add(distance);
        }

        double goodShare() {
            return (double) good / seeds;
        }

        String line() {
            double[] sorted = distances.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "  %-9s good start on %3.0f %% of the seeds; distance from (0, 0): median %s, p90 %s, max %s%n",
                    label + ":", 100 * goodShare(), blocks(at(sorted, 0.5)), blocks(at(sorted, 0.9)), blocks(sorted[sorted.length - 1])));
            line.append("            spawn biomes:");
            biomes.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .forEach(entry -> line.append(String.format(Locale.ROOT, " %s %.0f %%", entry.getKey().replace("minecraft:", ""),
                            100.0 * entry.getValue() / seeds)));
            return line.append('\n').toString();
        }
    }

    static String run(RegistryAccess access, long[] seeds, boolean quick, Path folder, Consumer<String> progress) throws IOException {
        int size = quick ? QUICK_SIZE : FULL_SIZE;
        ChunkGenerator terrainsGenerator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanillaGenerator = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Totals terrains = new Totals("Terrains");
        Totals vanilla = new Totals("vanilla");
        StringBuilder maps = new StringBuilder();
        List<Climate.ParameterList<ResourceKey<Biome>>> deepDarkWhatIf = deepDarkWhatIf();

        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            for (Totals totals : List.of(terrains, vanilla)) {
                boolean isTerrains = totals == terrains;
                GeneratorProbe probe = GeneratorProbe.create(totals.label, isTerrains ? terrainsGenerator : vanillaGenerator, access, seed, heights);
                progress.accept(String.format(Locale.ROOT, "biomes of %s, seed %d (%d/%d)", totals.label, seed, s + 1, seeds.length));
                shares(probe, seed, quick ? QUICK_SHARE_CLUSTERS : SHARE_CLUSTERS, totals);
                Grid grid = sample(probe, size);
                measure(grid, totals, seed, isTerrains, heights);
                underground(probe, size, totals, isTerrains ? deepDarkWhatIf : List.of());
                layers(probe, size, totals);
                spawn(grid, totals, seed);
                if (s == 0) {
                    maps.append(writeMaps(grid, folder, isTerrains ? "biomes-terrains" : "biomes-vanilla", seed));
                }
            }
        }

        progress.accept(String.format(Locale.ROOT, "spawn survey on %d seeds", SPAWN_SURVEY_SEEDS));
        Survey terrainsSurvey = spawnSurvey("Terrains", terrainsGenerator, access, heights);
        Survey vanillaSurvey = spawnSurvey("vanilla", vanillaGenerator, access, heights);
        return report(terrains, vanilla, seeds, size, terrainsSurvey, vanillaSurvey) + "\n" + maps;
    }

    static String surface(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator terrainsGenerator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanillaGenerator = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Totals terrains = new Totals("Terrains");
        Totals vanilla = new Totals("vanilla");
        for (long seed : seeds) {
            progress.accept("surface biomes of seed " + seed);
            GeneratorProbe probe = GeneratorProbe.create("Terrains", terrainsGenerator, access, seed, heights);
            shares(probe, seed, QUICK_SHARE_CLUSTERS, terrains);
            measure(sample(probe, QUICK_SIZE), terrains, seed, true, heights);
            shares(GeneratorProbe.create("vanilla", vanillaGenerator, access, seed, heights), seed, QUICK_SHARE_CLUSTERS, vanilla);
        }
        StringBuilder out = new StringBuilder("Terrains surface biomes\n");
        double desertRatio = terrains.share(GROUPS[0]) / vanilla.share(GROUPS[0]);
        target(out, "desert at least 60 % of vanilla's area", desertRatio >= 0.6, String.format(Locale.ROOT, "%.0f %%", 100 * desertRatio));
        oil(out, terrains, vanilla);
        double plainsRatio = terrains.share(GROUPS[1]) / vanilla.share(GROUPS[1]);
        target(out, "more plains than vanilla", plainsRatio > 1.0, String.format(Locale.ROOT, "%.2f x vanilla's, +-%.2f", plainsRatio,
                ratioError(GROUPS[1], terrains, vanilla)));
        target(out, "desert to frozen climate at least 2,000 blocks", min(terrains.desertToFrozen) >= 2_000, blocks(min(terrains.desertToFrozen)));
        target(out, "desert to any snow-covered ground at least 1,500 blocks", min(terrains.desertToSnow) >= 1_500, blocks(min(terrains.desertToSnow)));
        target(out, "no jungle next to a desert (at least 2 cells, 64 blocks, apart)", min(terrains.jungleToDesert) >= 64, blocks(min(terrains.jungleToDesert)));
        out.append("  snow found by height on: ").append(terrains.snowByBiome).append("; closest of them to a desert:\n");
        terrains.snowNearDesert.stream().sorted(Map.Entry.comparingByKey()).limit(8).forEach(entry -> out.append(entry.getValue()).append('\n'));
        terrains.perSeed.forEach(line -> out.append(line).append('\n'));
        out.append("  shares: vanilla, Terrains, ratio and its standard error\n");
        for (String[] group : GROUPS) {
            groupLine(out, group[0], vanilla.share(group), terrains.share(group), ratioError(group, terrains, vanilla));
        }
        groupLine(out, SANDY[0], vanilla.share(SANDY), terrains.share(SANDY), ratioError(SANDY, terrains, vanilla));
        List<String> all = new ArrayList<>(vanilla.surface.keySet());
        terrains.surface.keySet().stream().filter(name -> !all.contains(name)).forEach(all::add);
        all.removeIf(CAVES::contains);
        all.sort(Comparator.comparingDouble((String biome) -> vanilla.share(biome)).reversed());
        for (String biome : all) {
            groupLine(out, biome, vanilla.share(biome), terrains.share(biome));
        }
        return out.toString();
    }

    static String zones(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator terrainsGenerator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanillaGenerator = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Totals terrains = new Totals("Terrains");
        Totals vanilla = new Totals("vanilla");
        for (long seed : seeds) {
            for (Totals totals : List.of(terrains, vanilla)) {
                progress.accept("cave zones of " + totals.label + ", seed " + seed);
                GeneratorProbe probe = GeneratorProbe.create(totals.label, totals == terrains ? terrainsGenerator : vanillaGenerator, access, seed, heights);
                underground(probe, FULL_SIZE, totals, List.of());
                layers(probe, FULL_SIZE, totals);
            }
        }
        progress.accept(String.format(Locale.ROOT, "spawn survey on %d seeds", SPAWN_SURVEY_SEEDS));
        Survey terrainsSurvey = spawnSurvey("Terrains", terrainsGenerator, access, heights);
        Survey vanillaSurvey = spawnSurvey("vanilla", vanillaGenerator, access, heights);
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, "Terrains cave zones and spawn (seeds %s, %,d x %,d blocks around (0, 0))%n",
                Arrays.toString(seeds), FULL_SIZE, FULL_SIZE));
        caves(out, terrains, vanilla);
        layerReport(out, terrains, vanilla);
        starts(out, terrainsSurvey, vanillaSurvey);
        out.append(terrainsSurvey.line()).append(vanillaSurvey.line());
        return out.toString();
    }

    private static void caves(StringBuilder out, Totals terrains, Totals vanilla) {
        for (String cave : List.of("minecraft:deep_dark", "minecraft:dripstone_caves", "minecraft:lush_caves")) {
            double ratio = terrains.caveShare(cave) / vanilla.caveShare(cave);
            target(out, cave.substring("minecraft:".length()) + " 0.75-1.33 of vanilla's", ratio >= 0.75 && ratio <= 1.33,
                    String.format(Locale.ROOT, "%.2f (%.2f %% vs %.2f %% of cave samples)", ratio, 100 * terrains.caveShare(cave), 100 * vanilla.caveShare(cave)));
        }
    }

    private static void starts(StringBuilder out, Survey terrains, Survey vanilla) {
        target(out, String.format(Locale.ROOT, "good start (plains, forest or savanna, GT rubber biomes within %d blocks) more often than vanilla", RUBBER_RADIUS),
                terrains.goodShare() > vanilla.goodShare(), String.format(Locale.ROOT, "%.0f %% of %d seeds (vanilla %.0f %%)", 100 * terrains.goodShare(),
                        terrains.seeds, 100 * vanilla.goodShare()));
    }

    static String junglePairs(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        StringBuilder out = new StringBuilder("Jungle cells closer than 64 blocks to a desert-family cell (cells of " + STEP + " blocks, square of " + FULL_SIZE + ")\n");
        int total = 0;
        for (long seed : seeds) {
            progress.accept("pairs of seed " + seed);
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            Grid grid = sample(probe, FULL_SIZE);
            boolean[] desert = grid.mask(DESERTS::contains);
            boolean[] jungle = grid.mask(JUNGLES::contains);
            double[] toDesert = distances(desert, grid.n);
            int found = 0;
            for (int cell = 0; cell < jungle.length; cell++) {
                if (!jungle[cell] || toDesert[cell] >= 4) {
                    continue;
                }
                found++;
                if (found > 30) {
                    continue;
                }
                int near = -1;
                double best = Double.MAX_VALUE;
                int cx = cell % grid.n;
                int cz = cell / grid.n;
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int x = cx + dx;
                        int z = cz + dz;
                        if (x < 0 || z < 0 || x >= grid.n || z >= grid.n || !desert[z * grid.n + x]) {
                            continue;
                        }
                        double d = dx * dx + dz * dz;
                        if (d < best) {
                            best = d;
                            near = z * grid.n + x;
                        }
                    }
                }
                out.append(String.format(Locale.ROOT, "  seed %d: %s at (%d, %d) %s  |  %s at (%d, %d) %s%n", seed, grid.name(cell), grid.blockX(cell), grid.blockZ(cell),
                        climateText(grid, cell), near < 0 ? "?" : grid.name(near), near < 0 ? 0 : grid.blockX(near), near < 0 ? 0 : grid.blockZ(near),
                        near < 0 ? "" : climateText(grid, near)));
            }
            out.append(String.format(Locale.ROOT, "  seed %d: %d jungle cells closer than 64 blocks%n", seed, found));
            total += found;
        }
        out.append(total == 0 ? "PASS" : "MISS").append("  no jungle next to a desert-family biome (at least 2 cells, 64 blocks, apart): ").append(total).append(" jungle cells closer\n");
        return out.toString();
    }

    private static String climateText(Grid grid, int cell) {
        Climate.TargetPoint c = ground(grid.probe.random().sampler(), grid.blockX(cell), grid.blockZ(cell));
        return String.format(Locale.ROOT, "T %.2f H %.2f C %.2f E %.2f W %.2f", Climate.unquantizeCoord(c.temperature()), Climate.unquantizeCoord(c.humidity()),
                Climate.unquantizeCoord(c.continentalness()), Climate.unquantizeCoord(c.erosion()), Climate.unquantizeCoord(c.weirdness()));
    }

    private static List<Climate.ParameterList<ResourceKey<Biome>>> deepDarkWhatIf() {
        TerrainsBiomeTable table = TerrainsBiomeTable.get();
        List<Climate.ParameterList<ResourceKey<Biome>>> lists = new ArrayList<>();
        lists.add(new Climate.ParameterList<>(TerrainsBiomeBuilder.build(table)));
        for (float limit : DEEP_DARK_LIMITS) {
            lists.add(new Climate.ParameterList<>(TerrainsBiomeBuilder.build(table.withDeepDarkErosionBelow(limit))));
        }
        return lists;
    }

    private static Survey spawnSurvey(String label, ChunkGenerator generator, RegistryAccess access, LevelHeightAccessor heights) {
        Survey survey = new Survey(label);
        long[] surveySeeds = new SplittableRandom(0x5EED_5BA7_0001L).longs(SPAWN_SURVEY_SEEDS).toArray();
        MultiNoiseBiomeSource source = (MultiNoiseBiomeSource) generator.getBiomeSource();
        Parallel.forEachRow(surveySeeds.length, index -> {
            Climate.Sampler sampler = GeneratorProbe.create(label, generator, access, surveySeeds[index], heights).random().sampler();
            BlockPos spawn = sampler.findSpawnPosition();
            String biome = GeneratorProbe.biomeName(source.getNoiseBiome(ground(sampler, spawn.getX(), spawn.getZ())));
            survey.add(biome, Math.sqrt((double) spawn.getX() * spawn.getX() + (double) spawn.getZ() * spawn.getZ()),
                    nearestRubber(source, sampler, spawn));
        }, Parallel.Progress.NONE);
        return survey;
    }

    private static double nearestRubber(MultiNoiseBiomeSource source, Climate.Sampler sampler, BlockPos spawn) {
        double best = NONE;
        int cells = RUBBER_RADIUS / STEP;
        for (int dz = -cells; dz <= cells; dz++) {
            for (int dx = -cells; dx <= cells; dx++) {
                double distance = Math.sqrt(dx * dx + dz * dz) * STEP;
                if (distance > RUBBER_RADIUS || distance >= best) {
                    continue;
                }
                String name = GeneratorProbe.biomeName(source.getNoiseBiome(ground(sampler, spawn.getX() + dx * STEP, spawn.getZ() + dz * STEP)));
                if (FORESTS.contains(name) || JUNGLES.contains(name) || SWAMPS.contains(name)) {
                    best = distance;
                }
            }
        }
        return best;
    }

    private static Grid sample(GeneratorProbe probe, int size) {
        Grid grid = new Grid(probe, size);
        if (!(probe.generator().getBiomeSource() instanceof MultiNoiseBiomeSource source)) {
            throw new IllegalStateException(probe.label() + " does not use a multi-noise biome source");
        }
        Climate.Sampler sampler = probe.random().sampler();
        Parallel.forEachRow(grid.n, row -> {
            for (int column = 0; column < grid.n; column++) {
                int cell = row * grid.n + column;
                Climate.TargetPoint target = ground(sampler, grid.blockX(cell), grid.blockZ(cell));
                grid.biome[cell] = (byte) grid.indexOf(source.getNoiseBiome(target));
                grid.frozen[cell] = target.temperature() < Climate.quantizeCoord(FROZEN_BELOW);
            }
        }, Parallel.Progress.NONE);
        return grid;
    }

    static String writeBiomeMap(GeneratorProbe probe, int size, int step, Path file) throws IOException {
        if (!(probe.generator().getBiomeSource() instanceof MultiNoiseBiomeSource source)) {
            throw new IllegalStateException(probe.label() + " does not use a multi-noise biome source");
        }
        Climate.Sampler sampler = probe.random().sampler();
        int n = size / step;
        int origin = -size / 2;
        int[] rgb = new int[n * n];
        Parallel.forEachRow(n, row -> {
            for (int column = 0; column < n; column++) {
                Climate.TargetPoint target = ground(sampler, origin + column * step + step / 2, origin + row * step + step / 2);
                rgb[row * n + column] = BiomeColors.color(GeneratorProbe.biomeName(source.getNoiseBiome(target)));
            }
        }, Parallel.Progress.NONE);
        Png.write(file, n, n, rgb, 1);
        return String.format(Locale.ROOT, "%s: %s (%,d blocks square around (0, 0), %d blocks per pixel, biomes at the ground)%n",
                probe.label(), file.getFileName(), size, step);
    }

    private static Climate.TargetPoint ground(Climate.Sampler sampler, int x, int z) {
        DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, CaveTable.SURFACE_SAMPLE_Y, z);
        return Climate.target((float) sampler.temperature().compute(point), (float) sampler.humidity().compute(point),
                (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F,
                (float) sampler.weirdness().compute(point));
    }

    private static void shares(GeneratorProbe probe, long seed, int terrainsClusters, Totals totals) {
        boolean scattered = "vanilla".equals(totals.label);
        int side = scattered ? 1 : CLUSTER_SIDE;
        int size = side * side;
        int clusters = scattered ? VANILLA_SHARE_POINTS : terrainsClusters;
        int points = clusters * size;
        MultiNoiseBiomeSource source = (MultiNoiseBiomeSource) probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        SplittableRandom random = new SplittableRandom(seed ^ 0xB10E_5A3E_0001L);
        int[] xs = new int[clusters];
        int[] zs = new int[clusters];
        for (int i = 0; i < clusters; i++) {
            xs[i] = random.nextInt(-SHARE_RADIUS, SHARE_RADIUS);
            zs[i] = random.nextInt(-SHARE_RADIUS, SHARE_RADIUS);
        }
        String[] names = new String[points];
        Climate.TargetPoint[] targets = new Climate.TargetPoint[points];
        IntStream.range(0, clusters).parallel().forEach(cluster -> {
            for (int k = 0; k < size; k++) {
                int i = cluster * size + k;
                targets[i] = ground(sampler, xs[cluster] + k % side * CLUSTER_SPREAD, zs[cluster] + k / side * CLUSTER_SPREAD);
                names[i] = GeneratorProbe.biomeName(source.getNoiseBiome(targets[i]));
            }
        });
        for (String name : names) {
            totals.surface.merge(name, 1L, Long::sum);
        }
        for (int cluster = 0; cluster < clusters; cluster++) {
            totals.clusters.add(Arrays.copyOfRange(names, cluster * size, cluster * size + size));
        }
        totals.cells += points;
        for (Climate.TargetPoint target : targets) {
            if (Climate.unquantizeCoord(target.continentalness()) < -0.11F) {
                continue;
            }
            int band = bandOf(Climate.unquantizeCoord(target.temperature()), TEMPERATURE_EDGES);
            float erosion = Climate.unquantizeCoord(target.erosion());
            int terrain = erosion < -0.375F ? 0 : erosion < 0.05F ? 1 : 2;
            totals.bandClass[band][terrain]++;
            totals.bandHumidity[band][bandOf(Climate.unquantizeCoord(target.humidity()), HUMIDITY_EDGES)]++;
        }
    }

    private static String nearestSnow(Grid grid, boolean[] desert, double[] toSnow, boolean[] snowy) {
        int from = -1;
        for (int cell = 0; cell < desert.length; cell++) {
            if (desert[cell] && (from < 0 || toSnow[cell] < toSnow[from])) {
                from = cell;
            }
        }
        if (from < 0 || toSnow[from] == NONE) {
            return "";
        }
        int reach = (int) Math.ceil(Math.sqrt(toSnow[from])) + 1;
        int fx = from % grid.n;
        int fz = from / grid.n;
        int best = -1;
        double bestDistance = NONE;
        for (int z = Math.max(0, fz - reach); z <= Math.min(grid.n - 1, fz + reach); z++) {
            for (int x = Math.max(0, fx - reach); x <= Math.min(grid.n - 1, fx + reach); x++) {
                double d = (double) (x - fx) * (x - fx) + (double) (z - fz) * (z - fz);
                if (snowy[z * grid.n + x] && d < bestDistance) {
                    bestDistance = d;
                    best = z * grid.n + x;
                }
            }
        }
        if (best < 0) {
            return "";
        }
        Climate.TargetPoint climate = ground(grid.probe.random().sampler(), grid.blockX(best), grid.blockZ(best));
        return String.format(Locale.ROOT, "  (snow: %s at (%d, %d), T %.2f C %.2f E %.2f W %.2f)", grid.name(best),
                grid.blockX(best), grid.blockZ(best), Climate.unquantizeCoord(climate.temperature()),
                Climate.unquantizeCoord(climate.continentalness()), Climate.unquantizeCoord(climate.erosion()),
                Climate.unquantizeCoord(climate.weirdness()));
    }

    private static final float[] TEMPERATURE_EDGES = {-0.45F, -0.15F, 0.2F, 0.55F};
    private static final float[] HUMIDITY_EDGES = {-0.35F, -0.1F, 0.1F, 0.3F};
    private static final String[] TEMPERATURE_BANDS = {"frozen", "cold", "temperate", "warm", "hot"};

    private static int bandOf(float value, float[] edges) {
        int band = 0;
        while (band < edges.length && value >= edges[band]) {
            band++;
        }
        return band;
    }

    private static void measure(Grid grid, Totals totals, long seed, boolean checkHeights, LevelHeightAccessor heights) {
        boolean[] desert = grid.mask(DESERTS::contains);
        double[] toDesert = distances(desert, grid.n);
        double[] toFrozen = distances(grid.frozen, grid.n);

        boolean[] snowy = new boolean[grid.n * grid.n];
        float[] baseTemperature = new float[grid.palette.size()];
        for (int i = 0; i < baseTemperature.length; i++) {
            baseTemperature[i] = grid.palette.get(i).value().getBaseTemperature();
        }
        List<Integer> candidates = new ArrayList<>();
        double checkLimit = Math.pow(SNOW_CHECK_BLOCKS / (double) STEP, 2);
        for (int cell = 0; cell < snowy.length; cell++) {
            float t = baseTemperature[grid.biome[cell]];
            snowy[cell] = t < SNOW_ALWAYS_BELOW;
            if (checkHeights && t >= SNOW_ALWAYS_BELOW && t < SNOW_NEVER_FROM && toDesert[cell] <= checkLimit) {
                candidates.add(cell);
            }
        }
        long[] found = new long[1];
        if (!candidates.isEmpty()) {
            int[] cells = candidates.stream().mapToInt(Integer::intValue).toArray();
            boolean[] cold = new boolean[cells.length];
            int[] tops = new int[cells.length];
            Parallel.forEachRow(cells.length, i -> {
                int cell = cells[i];
                int x = grid.blockX(cell);
                int z = grid.blockZ(cell);
                int top = grid.probe.generator().getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, heights, grid.probe.random());
                tops[i] = top;
                cold[i] = grid.palette.get(grid.biome[cell]).value().coldEnoughToSnow(new BlockPos(x, top, z));
            }, Parallel.Progress.NONE);
            for (int i = 0; i < cells.length; i++) {
                if (cold[i]) {
                    snowy[cells[i]] = true;
                    found[0]++;
                    totals.snowByBiome.merge(grid.name(cells[i]), 1L, Long::sum);
                    int x = grid.blockX(cells[i]);
                    int z = grid.blockZ(cells[i]);
                    double blocks = Math.sqrt(toDesert[cells[i]]) * STEP;
                    Climate.TargetPoint climate = ground(grid.probe.random().sampler(), x, z);
                    totals.snowNearDesert.add(Map.entry(blocks, String.format(Locale.ROOT,
                            "    %,6.0f blocks  seed %-21d (%7d, %7d) y %3d  %-34s T %5.2f H %5.2f C %5.2f E %5.2f W %5.2f",
                            blocks, seed, x, z, tops[i], grid.name(cells[i]), Climate.unquantizeCoord(climate.temperature()),
                            Climate.unquantizeCoord(climate.humidity()), Climate.unquantizeCoord(climate.continentalness()),
                            Climate.unquantizeCoord(climate.erosion()), Climate.unquantizeCoord(climate.weirdness()))));
                }
            }
        }
        totals.snowChecked += candidates.size();
        totals.snowFound += found[0];
        double[] toSnow = distances(snowy, grid.n);

        boolean[] jungle = grid.mask(JUNGLES::contains);
        boolean[] river = grid.mask(RIVERS::contains);
        boolean[] water = grid.mask(name -> RIVERS.contains(name) || name.contains("ocean"));
        double[] toRiver = distances(river, grid.n);
        double[] toWater = distances(water, grid.n);
        boolean[] swamp = grid.mask("minecraft:swamp"::equals);
        boolean[] mangrove = grid.mask("minecraft:mangrove_swamp"::equals);

        double minFrozen = NONE;
        double minSnow = NONE;
        double minJungle = NONE;
        for (int cell = 0; cell < desert.length; cell++) {
            if (desert[cell]) {
                minFrozen = Math.min(minFrozen, add(totals.desertToFrozen, toFrozen[cell]));
                minSnow = Math.min(minSnow, add(totals.desertToSnow, toSnow[cell]));
            }
            if (jungle[cell]) {
                minJungle = Math.min(minJungle, add(totals.jungleToDesert, toDesert[cell]));
            }
            if (swamp[cell]) {
                add(totals.swampToRiver, toRiver[cell]);
            } else if (mangrove[cell]) {
                add(totals.mangroveToWater, toWater[cell]);
            }
        }
        totals.perSeed.add(String.format(Locale.ROOT, "    seed %-21d desert %5.2f %%  desert->frozen %6s  desert->snow %6s  jungle->desert %6s%s",
                seed, 100.0 * count(desert) / desert.length, blocks(minFrozen), blocks(minSnow), blocks(minJungle),
                nearestSnow(grid, desert, toSnow, snowy)));
    }

    private static double add(List<Double> list, double cellsSquared) {
        if (cellsSquared >= 1.0e18) {
            return NONE;
        }
        double distance = Math.sqrt(cellsSquared) * STEP;
        list.add(distance);
        return distance;
    }

    private static int count(boolean[] mask) {
        int count = 0;
        for (boolean b : mask) {
            if (b) {
                count++;
            }
        }
        return count;
    }

    private static void underground(GeneratorProbe probe, int size, Totals totals, List<Climate.ParameterList<ResourceKey<Biome>>> whatIf) {
        int n = size / UNDERGROUND_STEP;
        int origin = -size / 2;
        long[][] counts = new long[n][];
        long[][] whatIfCounts = new long[n][];
        Map<String, Integer> ids = Map.of("minecraft:deep_dark", 0, "minecraft:dripstone_caves", 1, "minecraft:lush_caves", 2);
        Climate.Sampler sampler = probe.random().sampler();
        Parallel.forEachRow(n, row -> {
            long[] local = new long[3];
            long[] localWhatIf = new long[whatIf.size()];
            for (int column = 0; column < n; column++) {
                int x = origin + column * UNDERGROUND_STEP + UNDERGROUND_STEP / 2;
                int z = origin + row * UNDERGROUND_STEP + UNDERGROUND_STEP / 2;
                for (int y : UNDERGROUND_Y) {
                    Integer id = ids.get(GeneratorProbe.biomeName(probe.biome(x, y, z)));
                    if (id != null) {
                        local[id]++;
                    }
                    if (!whatIf.isEmpty()) {
                        Climate.TargetPoint target = sampler.sample(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
                        for (int k = 0; k < whatIf.size(); k++) {
                            if (Biomes.DEEP_DARK.equals(whatIf.get(k).findValue(target))) {
                                localWhatIf[k]++;
                            }
                        }
                    }
                }
            }
            counts[row] = local;
            whatIfCounts[row] = localWhatIf;
        }, Parallel.Progress.NONE);
        String[] names = {"minecraft:deep_dark", "minecraft:dripstone_caves", "minecraft:lush_caves"};
        for (long[] row : counts) {
            for (int i = 0; i < 3; i++) {
                totals.caves.merge(names[i], row[i], Long::sum);
            }
        }
        totals.cavePoints += (long) n * n * UNDERGROUND_Y.length;
        for (long[] row : whatIfCounts) {
            for (int k = 0; k < row.length; k++) {
                totals.deepDarkWhatIf[k] += row[k];
            }
        }
    }

    private static int surfaceGroup(String surface) {
        if (DESERTS.contains(surface)) {
            return 1;
        }
        if (JUNGLES.contains(surface) || "minecraft:mangrove_swamp".equals(surface)) {
            return 2;
        }
        return "terrains:volcano".equals(surface) ? 3 : 0;
    }

    private static void layers(GeneratorProbe probe, int size, Totals totals) {
        CaveTable table = CaveTable.get();
        MultiNoiseBiomeSource source = (MultiNoiseBiomeSource) probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        int n = size / UNDERGROUND_STEP;
        int origin = -size / 2;
        Parallel.forEachRow(n, row -> {
            LayerCounts local = new LayerCounts();
            for (int column = 0; column < n; column++) {
                int x = origin + column * UNDERGROUND_STEP + UNDERGROUND_STEP / 4;
                int z = origin + row * UNDERGROUND_STEP + UNDERGROUND_STEP / 4;
                Climate.TargetPoint top = ground(sampler, x, z);
                String above = GeneratorProbe.biomeName(source.getNoiseBiome(top));
                if (OVERLAID.contains(above)) {
                    above = GeneratorProbe.biomeName(source.getNoiseBiome(new Climate.TargetPoint(top.temperature(), top.humidity(), top.continentalness(),
                            top.erosion(), top.depth(), Climate.quantizeCoord(CaveColumn.UNDERLYING_WEIRDNESS))));
                }
                int group = surfaceGroup(above);
                for (int y : LAYER_Y) {
                    if (sampler.depth().compute(new DensityFunction.SinglePointContext(x, y, z)) < table.minDepth()) {
                        continue;
                    }
                    local.add(table.layerAt(y), group, GeneratorProbe.biomeName(probe.biome(x, y, z)));
                }
            }
            totals.layers.addAll(local);
        }, Parallel.Progress.NONE);
    }

    private static void layerReport(StringBuilder out, Totals terrains, Totals vanilla) {
        CaveTable table = CaveTable.get();
        List<String> special = table.biomes().stream().map(key -> key.location().toString()).toList();
        Set<String> specialSet = Set.copyOf(special);
        String[] layerNames = {
                String.format(Locale.ROOT, "upper (y %d and up)", table.deepBelowY()),
                String.format(Locale.ROOT, "deep (y %d to %d)", table.bottomBelowY(), table.deepBelowY() - 1),
                String.format(Locale.ROOT, "bottom (below y %d)", table.bottomBelowY())};
        out.append("\nUnderground layers\n");
        out.append(String.format(Locale.ROOT, "  biomes every %d blocks at y %s where depth is at least %.2f (cave biomes start there, about%n"
                + "  25 blocks under the ground); shares in %% of each layer's samples, Terrains / vanilla%n",
                UNDERGROUND_STEP, Arrays.toString(LAYER_Y), table.minDepth()));
        LayerCounts t = terrains.layers;
        LayerCounts v = vanilla.layers;
        for (int layer = 0; layer < 3; layer++) {
            out.append(String.format(Locale.ROOT, "  %-22s %,d / %,d samples; special caves %.1f %%%n", layerNames[layer], t.points(layer, -1),
                    v.points(layer, -1), 100 * t.share(specialSet, layer, -1)));
            StringBuilder kinds = new StringBuilder("      ");
            for (String name : special) {
                long count = t.count(name, layer, -1);
                if (count > 0) {
                    kinds.append(String.format(Locale.ROOT, " %s %.1f", name.substring(name.indexOf(':') + 1), 100.0 * count / t.points(layer, -1)));
                }
            }
            out.append(kinds).append('\n');
            StringBuilder caves = new StringBuilder("      ");
            for (String cave : List.of("minecraft:lush_caves", "minecraft:dripstone_caves", "minecraft:deep_dark")) {
                caves.append(String.format(Locale.ROOT, " %s %.1f/%.1f", cave.substring("minecraft:".length()), 100 * t.share(Set.of(cave), layer, -1),
                        100 * v.share(Set.of(cave), layer, -1)));
            }
            Set<String> notPlain = new HashSet<>(specialSet);
            notPlain.addAll(CAVES);
            caves.append(String.format(Locale.ROOT, "  plain underground %.1f/%.1f", 100 * (1 - t.share(notPlain, layer, -1)),
                    100 * (1 - v.share(notPlain, layer, -1))));
            out.append(caves).append('\n');
        }
        double upper = t.share(specialSet, CaveTable.UPPER, -1);
        double deep = t.share(specialSet, CaveTable.DEEP, -1);
        double bottom = t.share(specialSet, CaveTable.BOTTOM, -1);
        target(out, "special caves 45-55 % of the upper layer", upper >= 0.45 && upper <= 0.55, String.format(Locale.ROOT, "%.1f %%", 100 * upper));
        target(out, "special caves 45-55 % of the deep layer", deep >= 0.45 && deep <= 0.55, String.format(Locale.ROOT, "%.1f %%", 100 * deep));
        target(out, "magma depths 25-35 % of the bottom layer", bottom >= 0.25 && bottom <= 0.35, String.format(Locale.ROOT, "%.1f %%", 100 * bottom));
        for (String[] claim : new String[][]{{"terrains:sandstone_caves", "1"}, {"terrains:underground_oasis", "1"}, {"terrains:underground_jungle", "2"}}) {
            long all = t.everywhere(claim[0]);
            int group = Integer.parseInt(claim[1]);
            long[] under = new long[SURFACE_GROUPS.length];
            StringBuilder split = new StringBuilder();
            for (int g = 0; g < under.length; g++) {
                for (int layer = 0; layer < 3; layer++) {
                    under[g] += t.count(claim[0], layer, g);
                }
                split.append(g == 0 ? "" : ", ").append(String.format(Locale.ROOT, "%s %.1f %% (%,d)", SURFACE_GROUPS[g], all == 0 ? 0.0 : 100.0 * under[g] / all,
                        under[g]));
            }
            double share = all == 0 ? 0.0 : (double) under[group] / all;
            String name = claim[0].substring("terrains:".length());
            String value = String.format(Locale.ROOT, "%.1f %% of %,d samples (by surface: %s); it takes %.1f %% of the upper layer under a %s",
                    100 * share, all, split, 100 * t.share(Set.of(claim[0]), CaveTable.UPPER, group), SURFACE_GROUPS[group]);
            if (wholeCell(claim[0])) {
                target(out, String.format(Locale.ROOT, "%s (whole cells) at least %.0f %% under a %s (the %d-of-5 cell vote), never under a %s or %s",
                        name, 100 * WHOLE_CELL_LEAST, SURFACE_GROUPS[group], CaveTable.VOTE_MAJORITY, SURFACE_GROUPS[1], SURFACE_GROUPS[3]),
                        all > 0 && share >= WHOLE_CELL_LEAST && under[1] == 0 && under[3] == 0, value);
            } else {
                target(out, name + " only under a " + SURFACE_GROUPS[group], all > 0 && share >= 0.99, value);
            }
        }
        StringBuilder volcano = new StringBuilder();
        boolean volcanoMet = true;
        for (int layer = 0; layer < 3; layer++) {
            long points = t.points(layer, 3);
            String best = null;
            long bestCount = 0;
            for (String name : special) {
                long count = t.count(name, layer, 3);
                if (count > bestCount) {
                    best = name;
                    bestCount = count;
                }
            }
            double share = points == 0 ? 0.0 : (double) bestCount / points;
            volcanoMet &= points > 0 && share >= 0.6;
            volcano.append(String.format(Locale.ROOT, "%s %s %.0f %% of %,d; ", LAYER_NAMES_SHORT[layer], best == null ? "none" : best.substring(best.indexOf(':') + 1),
                    100 * share, points));
        }
        target(out, "under volcanoes one stack (most samples per layer, lush/dripstone/deep dark keep the rest)", volcanoMet, volcano.toString());
    }

    private static final String[] LAYER_NAMES_SHORT = {"upper", "deep", "bottom"};

    private static void spawn(Grid grid, Totals totals, long seed) {
        Climate.Sampler sampler = grid.probe.random().sampler();
        BlockPos spawn = sampler.findSpawnPosition();
        Climate.TargetPoint target = ground(sampler, spawn.getX(), spawn.getZ());
        double t = target.temperature() / 10000.0;
        double h = target.humidity() / 10000.0;
        double e = target.erosion() / 10000.0;
        double w = target.weirdness() / 10000.0;
        String biome = GeneratorProbe.biomeName(((MultiNoiseBiomeSource) grid.probe.generator().getBiomeSource()).getNoiseBiome(target));
        double rubber = NONE;
        int column = Math.floorDiv(spawn.getX() - grid.origin, STEP);
        int row = Math.floorDiv(spawn.getZ() - grid.origin, STEP);
        if (column >= 0 && column < grid.n && row >= 0 && row < grid.n) {
            double[] toRubber = distances(grid.mask(name -> FORESTS.contains(name) || JUNGLES.contains(name) || SWAMPS.contains(name)), grid.n);
            rubber = Math.sqrt(toRubber[row * grid.n + column]) * STEP;
        }
        totals.spawns.add(String.format(Locale.ROOT, "    seed %-21d (%6d, %6d) %5.0f blocks out  %-28s T %5.2f H %5.2f E %5.2f W %5.2f  forest/jungle/swamp %s",
                seed, spawn.getX(), spawn.getZ(), Math.sqrt((double) spawn.getX() * spawn.getX() + (double) spawn.getZ() * spawn.getZ()),
                biome, t, h, e, w, blocks(rubber)));
    }

    private static void oil(StringBuilder out, Totals terrains, Totals vanilla) {
        double ratio = GtVeinMetrics.oilChance(terrains.share(SANDY), terrains.share(SEAS)) / GtVeinMetrics.oilChance(vanilla.share(SANDY), vanilla.share(SEAS));
        target(out, "GT oil deposits (with their sandy and ocean bonuses) at least 97 % as likely as in vanilla", ratio >= GtVeinMetrics.OIL_MIN,
                String.format(Locale.ROOT, "%.1f %% (sandy biomes %.2f %% vs %.2f %%)", 100 * ratio, 100 * terrains.share(SANDY), 100 * vanilla.share(SANDY)));
    }

    private static String report(Totals terrains, Totals vanilla, long[] seeds, int size, Survey terrainsSurvey, Survey vanillaSurvey) {
        StringBuilder out = new StringBuilder("Terrains biome metrics (phase 2)\n");
        out.append(String.format(Locale.ROOT, "seeds %s; surface biomes on a %d x %d block square around (0, 0), one cell per %d blocks;%n",
                Arrays.toString(seeds), size, size, STEP));
        out.append(String.format(Locale.ROOT, "cave biomes every %d blocks at y %s;%n", UNDERGROUND_STEP, Arrays.toString(UNDERGROUND_Y)));
        out.append(String.format(Locale.ROOT, "biome shares from %,d points per seed (vanilla more), in random clusters within %,d blocks of (0, 0) (climate zones are thousands%n"
                + "of blocks wide, so the square alone would be biased by its own climate).%n", terrains.cells / seeds.length, SHARE_RADIUS));

        out.append("\nTargets\n");
        double desertRatio = terrains.share(GROUPS[0]) / vanilla.share(GROUPS[0]);
        target(out, "desert at least 60 % of vanilla's area (GT oil; the table was estimated at about 70 %)", desertRatio >= 0.6,
                String.format(Locale.ROOT, "%.0f %%", 100 * desertRatio));
        oil(out, terrains, vanilla);
        double plainsRatio = terrains.share(GROUPS[1]) / vanilla.share(GROUPS[1]);
        target(out, "more plains than vanilla", plainsRatio > 1.0, String.format(Locale.ROOT, "%.2f x vanilla's", plainsRatio));
        double frozen = min(terrains.desertToFrozen);
        target(out, "desert to frozen climate at least 2,000 blocks", frozen >= 2_000, blocks(frozen) + " (vanilla " + blocks(min(vanilla.desertToFrozen)) + ")");
        double snow = min(terrains.desertToSnow);
        target(out, "desert to any snow-covered ground at least 1,500 blocks", snow >= 1_500,
                blocks(snow) + " (vanilla, snowy biomes only: " + blocks(min(vanilla.desertToSnow)) + ")");
        double jungle = min(terrains.jungleToDesert);
        target(out, "no jungle next to a desert (at least 2 cells, 64 blocks, apart)", jungle >= 64,
                blocks(jungle) + " (vanilla " + blocks(min(vanilla.jungleToDesert)) + ")");
        caves(out, terrains, vanilla);
        double vanillaDeepDark = vanilla.caveShare("minecraft:deep_dark");
        out.append(String.format(Locale.ROOT, "        deep dark with another erosion limit in the table (share of vanilla's; the table's own %.3f first, as a self-check):%n       ",
                TerrainsBiomeTable.get().deepDarkErosionBelow()));
        for (int k = 0; k < terrains.deepDarkWhatIf.length; k++) {
            float limit = k == 0 ? TerrainsBiomeTable.get().deepDarkErosionBelow() : DEEP_DARK_LIMITS[k - 1];
            out.append(String.format(Locale.ROOT, "  %.3f: %.2f", limit, (double) terrains.deepDarkWhatIf[k] / terrains.cavePoints / vanillaDeepDark));
        }
        out.append('\n');
        layerReport(out, terrains, vanilla);
        starts(out, terrainsSurvey, vanillaSurvey);

        out.append("\nDistances (blocks; one cell is ").append(STEP).append(" blocks, so they are accurate to about ").append(STEP).append(")\n");
        distanceLine(out, "desert to frozen climate (temperature below -0.45)", terrains.desertToFrozen, vanilla.desertToFrozen);
        distanceLine(out, "desert to snow-covered ground", terrains.desertToSnow, vanilla.desertToSnow);
        distanceLine(out, "jungle to desert", terrains.jungleToDesert, vanilla.jungleToDesert);
        out.append(String.format(Locale.ROOT, "  snow: Terrains checked %d cells of cool biomes (taiga, windswept, stony shore) within %,d blocks of a desert"
                + " at their ground height; %d have snow%n", terrains.snowChecked, SNOW_CHECK_BLOCKS, terrains.snowFound));
        if (!terrains.snowByBiome.isEmpty()) {
            out.append("  snow found by height on: ").append(terrains.snowByBiome).append('\n');
            out.append("  closest of them to a desert (distance, seed, position, ground height, biome, climate at the ground):\n");
            terrains.snowNearDesert.stream().sorted(Map.Entry.comparingByKey()).limit(8)
                    .forEach(entry -> out.append(entry.getValue()).append('\n'));
        }
        out.append("  vanilla's snow counts only biomes with snow at any height (its snowy peaks and slopes are such biomes)\n");
        out.append("  per seed, Terrains:\n");
        terrains.perSeed.forEach(line -> out.append(line).append('\n'));
        out.append("  per seed, vanilla:\n");
        vanilla.perSeed.forEach(line -> out.append(line).append('\n'));

        out.append("\nSwamps and mangroves\n");
        out.append(String.format(Locale.ROOT, "  swamp: %.2f %% of the area (vanilla %.2f %%); distance to a river: %s%n",
                100 * terrains.share("minecraft:swamp"), 100 * vanilla.share("minecraft:swamp"), percentiles(terrains.swampToRiver)));
        out.append(String.format(Locale.ROOT, "         vanilla's swamps to a river: %s%n", percentiles(vanilla.swampToRiver)));
        out.append(String.format(Locale.ROOT, "  mangrove swamp: %.2f %% (vanilla %.2f %%); distance to river or sea: %s%n",
                100 * terrains.share("minecraft:mangrove_swamp"), 100 * vanilla.share("minecraft:mangrove_swamp"), percentiles(terrains.mangroveToWater)));
        out.append(String.format(Locale.ROOT, "         vanilla's mangroves to river or sea: %s%n", percentiles(vanilla.mangroveToWater)));

        out.append("\nSpawn (vanilla's search for the noise settings' spawn target; biome at the ground)\n");
        out.append(String.format(Locale.ROOT, "  survey of %d seeds (good start: plains, forest or savanna with GT rubber biomes within %d blocks;%n"
                + "  vanilla's search looks at most 2,048 blocks out and weighs distance, so a large climate zone around (0, 0) can win)%n",
                terrainsSurvey.seeds, RUBBER_RADIUS));
        out.append(terrainsSurvey.line());
        out.append(vanillaSurvey.line());
        out.append("  metric seeds, Terrains:\n");
        terrains.spawns.forEach(line -> out.append(line).append('\n'));
        out.append("  metric seeds, vanilla:\n");
        vanilla.spawns.forEach(line -> out.append(line).append('\n'));

        out.append("\nBiome groups (share of the whole square, oceans included)\n");
        out.append(String.format(Locale.ROOT, "  %-62s %8s %8s %7s%n", "", "vanilla", "Terrains", "ratio"));
        for (String[] group : GROUPS) {
            groupLine(out, group[0], vanilla.share(group), terrains.share(group));
        }
        groupLine(out, SANDY[0], vanilla.share(SANDY), terrains.share(SANDY));
        double rubberVanilla = vanilla.share(GROUPS[2]) + vanilla.share(GROUPS[3]) + vanilla.share("minecraft:swamp") + vanilla.share("minecraft:mangrove_swamp");
        double rubberTerrains = terrains.share(GROUPS[2]) + terrains.share(GROUPS[3]) + terrains.share("minecraft:swamp") + terrains.share("minecraft:mangrove_swamp");
        groupLine(out, "GT rubber tree biomes (forests, jungles, swamps)", rubberVanilla, rubberTerrains);

        out.append("\nEvery surface biome\n");
        List<String> all = new ArrayList<>(vanilla.surface.keySet());
        terrains.surface.keySet().stream().filter(name -> !all.contains(name)).forEach(all::add);
        all.removeIf(CAVES::contains);
        all.sort(Comparator.comparingDouble((String biome) -> vanilla.share(biome)).reversed());
        for (String biome : all) {
            groupLine(out, biome, vanilla.share(biome), terrains.share(biome));
        }

        out.append("\nInland land (continentalness -0.11 and up) by vanilla's temperature bands: share of all sampled points, then\n");
        out.append("each band split by terrain class (erosion) and by vanilla's humidity columns, in % of the band's inland points\n");
        out.append(String.format(Locale.ROOT, "  %-10s %8s %8s %6s   %-13s %-15s %-13s%n", "band", "vanilla", "Terrains", "ratio", "mountains v/T",
                "hills, plat. v/T", "flat v/T"));
        for (int band = 0; band < TEMPERATURE_BANDS.length; band++) {
            long v = sum(vanilla.bandClass[band]);
            long t = sum(terrains.bandClass[band]);
            out.append(String.format(Locale.ROOT, "  %-10s %7.2f%% %7.2f%% %6.2f  ", TEMPERATURE_BANDS[band], 100.0 * v / vanilla.cells,
                    100.0 * t / terrains.cells, (double) t / terrains.cells / ((double) v / vanilla.cells)));
            for (int terrain = 0; terrain < 3; terrain++) {
                out.append(String.format(Locale.ROOT, " %5.1f/%-5.1f   ", 100.0 * vanilla.bandClass[band][terrain] / v,
                        100.0 * terrains.bandClass[band][terrain] / t));
            }
            out.append('\n');
        }
        out.append(String.format(Locale.ROOT, "  %-10s humidity columns, dry to wet (v/T)%n", "band"));
        for (int band = 0; band < TEMPERATURE_BANDS.length; band++) {
            long v = sum(vanilla.bandHumidity[band]);
            long t = sum(terrains.bandHumidity[band]);
            out.append(String.format(Locale.ROOT, "  %-10s", TEMPERATURE_BANDS[band]));
            for (int column = 0; column < 5; column++) {
                out.append(String.format(Locale.ROOT, "  %5.1f/%-5.1f", 100.0 * vanilla.bandHumidity[band][column] / v,
                        100.0 * terrains.bandHumidity[band][column] / t));
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static long sum(long[] values) {
        long sum = 0;
        for (long value : values) {
            sum += value;
        }
        return sum;
    }

    private static boolean wholeCell(String biome) {
        CaveTable table = CaveTable.get();
        for (int layer = 0; layer < 3; layer++) {
            for (CaveTable.Claim claim : table.layer(layer).claims()) {
                if (claim.wholeCell() && table.biome(claim.type()).location().toString().equals(biome)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void target(StringBuilder out, String what, boolean met, String value) {
        out.append(met ? "  ok    " : "  MISS  ").append(what).append(": ").append(value).append('\n');
    }

    private static double ratioError(String[] group, Totals terrains, Totals vanilla) {
        double t = terrains.share(group);
        double v = vanilla.share(group);
        return t == 0.0 || v == 0.0 ? 0.0 : t / v * Math.hypot(terrains.shareError(group) / t, vanilla.shareError(group) / v);
    }

    private static void groupLine(StringBuilder out, String name, double vanilla, double terrains, double error) {
        out.append(String.format(Locale.ROOT, "  %-62s %7.2f%% %7.2f%% %7s  +-%.2f%n", name, 100 * vanilla, 100 * terrains,
                vanilla > 0 ? String.format(Locale.ROOT, "%.2f", terrains / vanilla) : "new", error));
    }

    private static void groupLine(StringBuilder out, String name, double vanilla, double terrains) {
        out.append(String.format(Locale.ROOT, "  %-62s %7.2f%% %7.2f%% %7s%n", name, 100 * vanilla, 100 * terrains,
                vanilla > 0 ? String.format(Locale.ROOT, "%.2f", terrains / vanilla) : "new"));
    }

    private static void distanceLine(StringBuilder out, String what, List<Double> terrains, List<Double> vanilla) {
        out.append("  ").append(what).append('\n');
        out.append("    Terrains: ").append(percentiles(terrains)).append('\n');
        out.append("    vanilla:  ").append(percentiles(vanilla)).append('\n');
    }

    private static String percentiles(List<Double> values) {
        if (values.isEmpty()) {
            return "none in the square";
        }
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return String.format(Locale.ROOT, "min %s, p0.1 %s, p1 %s, p10 %s, median %s, p90 %s (%d cells)", blocks(sorted[0]),
                blocks(at(sorted, 0.001)), blocks(at(sorted, 0.01)), blocks(at(sorted, 0.1)), blocks(at(sorted, 0.5)),
                blocks(at(sorted, 0.9)), sorted.length);
    }

    private static double at(double[] sorted, double q) {
        return sorted[(int) Math.min(sorted.length - 1, Math.floor(q * sorted.length))];
    }

    private static double min(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).min().orElse(NONE);
    }

    private static String blocks(double distance) {
        return distance == NONE ? "none" : String.format(Locale.ROOT, "%,.0f", distance);
    }

    static double[] distances(boolean[] mask, int n) {
        double[] f = new double[n * n];
        for (int i = 0; i < f.length; i++) {
            f[i] = mask[i] ? 0 : 1.0e20;
        }
        IntStream.range(0, n).parallel().forEach(x -> {
            double[] line = new double[n];
            for (int z = 0; z < n; z++) {
                line[z] = f[z * n + x];
            }
            double[] out = transform(line);
            for (int z = 0; z < n; z++) {
                f[z * n + x] = out[z];
            }
        });
        IntStream.range(0, n).parallel().forEach(z -> {
            double[] out = transform(Arrays.copyOfRange(f, z * n, z * n + n));
            System.arraycopy(out, 0, f, z * n, n);
        });
        return f;
    }

    private static double[] transform(double[] f) {
        int n = f.length;
        double[] d = new double[n];
        int[] v = new int[n];
        double[] z = new double[n + 1];
        int k = 0;
        v[0] = 0;
        z[0] = Double.NEGATIVE_INFINITY;
        z[1] = Double.POSITIVE_INFINITY;
        for (int q = 1; q < n; q++) {
            double s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
            while (s <= z[k]) {
                k--;
                s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = Double.POSITIVE_INFINITY;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) {
                k++;
            }
            d[q] = (double) (q - v[k]) * (q - v[k]) + f[v[k]];
        }
        return d;
    }

    private static String writeMaps(Grid grid, Path folder, String name, long seed) throws IOException {
        int half = grid.n / 2;
        int[] whole = new int[half * half];
        int[] colors = new int[grid.palette.size()];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = BiomeColors.color(GeneratorProbe.biomeName(grid.palette.get(i)));
        }
        for (int z = 0; z < half; z++) {
            for (int x = 0; x < half; x++) {
                whole[z * half + x] = colors[grid.biome[(2 * z) * grid.n + 2 * x]];
            }
        }
        Png.write(folder.resolve(name + "-seed" + seed + ".png"), half, half, whole, 1);
        int quarter = grid.n / 4;
        int[] middle = new int[quarter * quarter * 4];
        int from = grid.n / 2 - quarter;
        int side = 2 * quarter;
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                middle[z * side + x] = colors[grid.biome[(from + z) * grid.n + from + x]];
            }
        }
        Png.write(folder.resolve(name + "-seed" + seed + "-middle.png"), side, side, middle, 1);
        int size = grid.n * STEP;
        return String.format(Locale.ROOT, "%s: %s-seed%d.png (%,d blocks square, %d blocks per pixel), %s-seed%d-middle.png (%,d blocks, %d per pixel)%n",
                grid.probe.label(), name, seed, size, 2 * STEP, name, seed, size / 2, STEP);
    }
}

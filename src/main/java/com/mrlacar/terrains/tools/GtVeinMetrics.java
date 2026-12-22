package com.mrlacar.terrains.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class GtVeinMetrics {
    static final String TABLE = "/data/terrains/gt_vein_table/overworld.json";
    private static final String TAGS = "/data/terrains/tags/worldgen/biome/";
    private static final int POINTS = 50_000;
    private static final int SPREAD = 400_000;
    private static final int CLUSTER = 100;
    private static final int CLUSTER_RADIUS = 1500;
    private static final int VEIN_Y = 0;
    private static final int FLUID_Y = 64;
    private static final int TOP_Y = 320;
    private static final int[] GROUND_BUCKETS = {64, 72, 80, 90, 100, 120};
    private static final int TOP_LOST = 8;
    private static final List<String> SANDY_TAGS = List.of("/data/forge/tags/worldgen/biome/is_sandy.json", "/data/gtceu/tags/worldgen/biome/is_sandy.json");
    private static final double ENVIRONMENT_GAIN_MIN = 2.0;
    private static final double OVERALL_MIN = 0.75;
    private static final double OVERALL_MAX = 2.0;
    static final double OIL_MIN = 0.97;
    private static final double OIL_ON_LAND = 35.0 / 95;
    private static final double OIL_IN_SAND = 50.0 / 110;
    private static final double OIL_AT_SEA = 45.0 / 255;
    private static final int TOP_SURFACES = 16;
    private static final Set<String> CAVES = Set.of("terrains:andesite_caves", "terrains:diorite_caves", "terrains:granite_caves", "terrains:mushroom_caves",
            "terrains:sandstone_caves", "terrains:underground_oasis", "terrains:underground_jungle", "terrains:tuff_caves", "terrains:magma_depths", "minecraft:lush_caves",
            "minecraft:dripstone_caves", "minecraft:deep_dark");
    private static final Set<String> GT_SANDY_BASE = Set.of("minecraft:desert", "minecraft:beach", "minecraft:badlands", "minecraft:wooded_badlands");
    private static final Set<String> OCEANS = Set.of("minecraft:ocean", "minecraft:deep_ocean", "minecraft:warm_ocean", "minecraft:lukewarm_ocean",
            "minecraft:deep_lukewarm_ocean", "minecraft:cold_ocean", "minecraft:deep_cold_ocean", "minecraft:frozen_ocean", "minecraft:deep_frozen_ocean");

    private record Vein(String id, String layer, int weight, int minY, int maxY, int added, String tag, Set<String> biomes, String environment) {
        int weightIn(String biome) {
            return weight + (biomes.contains(biome) ? added : 0);
        }
    }

    private GtVeinMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        List<String> problems = new ArrayList<>();
        List<Vein> veins = load(problems);
        Set<String> sandy = new TreeSet<>(GT_SANDY_BASE);
        for (String tag : SANDY_TAGS) {
            JsonObject added = read(tag);
            if (added == null) {
                problems.add("no tag file " + tag);
                continue;
            }
            for (JsonElement value : added.getAsJsonArray("values")) {
                sandy.add(value.isJsonObject() ? value.getAsJsonObject().get("id").getAsString() : value.getAsString());
            }
        }
        Set<String> known = access.registryOrThrow(Registries.BIOME).keySet().stream().map(Object::toString).collect(Collectors.toCollection(TreeSet::new));
        for (Vein vein : veins) {
            for (String biome : vein.biomes()) {
                if (!known.contains(biome)) {
                    problems.add(vein.tag() + " names " + biome + ", which is not a biome");
                }
            }
        }
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Map<String, LongAdder> centres = new ConcurrentHashMap<>();
        LongAdder[] fluids = new LongAdder[7];
        for (int i = 0; i < fluids.length; i++) {
            fluids[i] = new LongAdder();
        }
        List<Map<String, LongAdder>> lostMaps = List.of(new ConcurrentHashMap<>(), new ConcurrentHashMap<>(), new ConcurrentHashMap<>(), new ConcurrentHashMap<>(),
                new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
        Map<String, LongAdder>[] lost = lostMaps.toArray(Map[]::new);
        LongAdder[][] grounds = new LongAdder[2][GROUND_BUCKETS.length + 1];
        for (LongAdder[] row : grounds) {
            for (int i = 0; i < row.length; i++) {
                row[i] = new LongAdder();
            }
        }
        for (long seed : seeds) {
            long seedStart = System.nanoTime();
            GeneratorProbe probe = GeneratorProbe.create("Terrains Default", terrains, access, seed, heights);
            GeneratorProbe plain = GeneratorProbe.create("vanilla Default", vanilla, access, seed, heights);
            SplittableRandom random = new SplittableRandom(seed ^ 0x6E7E_5A3E_0002L);
            int[] xs = new int[POINTS];
            int[] zs = new int[POINTS];
            for (int i = 0; i < POINTS; i++) {
                boolean first = i % CLUSTER == 0;
                int middle = i - i % CLUSTER;
                xs[i] = first ? random.nextInt(-SPREAD, SPREAD) : xs[middle] + random.nextInt(-CLUSTER_RADIUS, CLUSTER_RADIUS);
                zs[i] = first ? random.nextInt(-SPREAD, SPREAD) : zs[middle] + random.nextInt(-CLUSTER_RADIUS, CLUSTER_RADIUS);
            }
            IntStream.range(0, POINTS).parallel().forEach(i -> {
                int x = xs[i];
                int z = zs[i];
                centres.computeIfAbsent(GeneratorProbe.biomeName(probe.biome(x, VEIN_Y, z)), k -> new LongAdder()).increment();
                String ours = GeneratorProbe.biomeName(probe.biome(x, FLUID_Y, z));
                String theirs = GeneratorProbe.biomeName(plain.biome(x, FLUID_Y, z));
                String oursTop = GeneratorProbe.biomeName(probe.biome(x, TOP_Y, z));
                String theirsTop = GeneratorProbe.biomeName(plain.biome(x, TOP_Y, z));
                fluids[0].increment();
                if (sandy.contains(ours)) {
                    fluids[1].increment();
                }
                if (OCEANS.contains(ours)) {
                    fluids[2].increment();
                }
                if (sandy.contains(theirs)) {
                    fluids[3].increment();
                }
                if (OCEANS.contains(theirs)) {
                    fluids[4].increment();
                }
                if (sandy.contains(oursTop) || oursTop.endsWith("badlands")) {
                    lost[4].computeIfAbsent(shortName(oursTop), k -> new LongAdder()).increment();
                }
                if (sandy.contains(theirsTop) || theirsTop.endsWith("badlands")) {
                    lost[5].computeIfAbsent(shortName(theirsTop), k -> new LongAdder()).increment();
                }
                if (sandy.contains(oursTop)) {
                    fluids[5].increment();
                    if (!sandy.contains(ours)) {
                        lost[0].computeIfAbsent(shortName(oursTop) + " -> " + shortName(ours), k -> new LongAdder()).increment();
                        grounds[0][groundBucket(probe.surface(x, z).ground())].increment();
                    }
                }
                if (sandy.contains(theirsTop)) {
                    fluids[6].increment();
                    if (!sandy.contains(theirs)) {
                        lost[1].computeIfAbsent(shortName(theirsTop) + " -> " + shortName(theirs), k -> new LongAdder()).increment();
                        grounds[1][groundBucket(plain.surface(x, z).ground())].increment();
                    }
                }
                if (!sandy.contains(oursTop) && sandy.contains(ours)) {
                    lost[2].computeIfAbsent(shortName(oursTop) + " -> " + shortName(ours), k -> new LongAdder()).increment();
                }
                if (!sandy.contains(theirsTop) && sandy.contains(theirs)) {
                    lost[3].computeIfAbsent(shortName(theirsTop) + " -> " + shortName(theirs), k -> new LongAdder()).increment();
                }
            });
            progress.accept(String.format(Locale.ROOT, "seed %d sampled (%.0f s)", seed, (System.nanoTime() - seedStart) / 1.0e9));
        }
        Map<String, Long> counts = new HashMap<>();
        centres.forEach((biome, adder) -> counts.put(biome, adder.sum()));
        long[] fluid = new long[fluids.length];
        for (int i = 0; i < fluids.length; i++) {
            fluid[i] = fluids[i].sum();
        }
        return report(veins, problems, counts, fluid, lost, grounds, seeds.length, start);
    }

    static double oilChance(double sandy, double ocean) {
        return sandy * OIL_IN_SAND + ocean * OIL_AT_SEA + Math.max(0, 1 - sandy - ocean) * OIL_ON_LAND;
    }

    private static int groundBucket(int ground) {
        int bucket = 0;
        while (bucket < GROUND_BUCKETS.length && ground >= GROUND_BUCKETS[bucket]) {
            bucket++;
        }
        return bucket;
    }

    private static String lostLine(Map<String, LongAdder> pairs, long all) {
        List<Map.Entry<String, Long>> sorted = pairs.entrySet().stream().map(e -> Map.entry(e.getKey(), e.getValue().sum()))
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()).toList();
        long sum = sorted.stream().mapToLong(Map.Entry::getValue).sum();
        StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "%.2f %% of chunks", 100.0 * sum / Math.max(1, all)));
        long rest = 0;
        for (int i = 0; i < sorted.size(); i++) {
            if (i < TOP_LOST) {
                line.append(String.format(Locale.ROOT, "%s%s %.2f %%", i == 0 ? ": " : ", ", sorted.get(i).getKey(), 100.0 * sorted.get(i).getValue() / Math.max(1, all)));
            } else {
                rest += sorted.get(i).getValue();
            }
        }
        if (rest > 0) {
            line.append(String.format(Locale.ROOT, ", others %.2f %%", 100.0 * rest / Math.max(1, all)));
        }
        return line.toString();
    }

    private static String groundLine(LongAdder[] buckets) {
        long sum = 0;
        for (LongAdder bucket : buckets) {
            sum += bucket.sum();
        }
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < buckets.length; i++) {
            String range = i == 0 ? "below " + GROUND_BUCKETS[0] : i == GROUND_BUCKETS.length ? GROUND_BUCKETS[i - 1] + " up" : GROUND_BUCKETS[i - 1] + "-" + (GROUND_BUCKETS[i] - 1);
            line.append(String.format(Locale.ROOT, "%s%s %.0f %%", i == 0 ? "" : ", ", range, 100.0 * buckets[i].sum() / Math.max(1, sum)));
        }
        return line.toString();
    }

    private static String report(List<Vein> veins, List<String> problems, Map<String, Long> counts, long[] fluid, Map<String, LongAdder>[] lost, LongAdder[][] grounds,
                                 int seeds, long start) {
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        StringBuilder out = new StringBuilder();
        out.append("GT ore veins and bedrock fluids in the Terrains Default overworld (phase 5 step 8)\n");
        out.append("How GT reads biomes: a vein cell (every 3 chunks, centre moved by up to 12 blocks) picks one stone-layer and one deepslate-layer vein\n");
        out.append("from the biome at y 0 under its centre, weighted by GT weight plus weight_modifier; a bedrock fluid deposit uses the biome at y 64 at the chunk corner.\n");
        out.append(String.format(Locale.ROOT, "Survey: %,d random points per seed within %,d blocks of (0, 0), %d seeds (%,d points), each read at y 0 for veins and at y 64 for fluids;%n",
                POINTS, SPREAD, seeds, total));
        out.append("climate zones are thousands of blocks wide, so a square of a few thousand blocks would be biased by its own climate.\n\n");

        out.append("Biomes at y 0 under the vein centres\n");
        List<Map.Entry<String, Long>> sorted = counts.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).toList();
        StringBuilder caves = new StringBuilder();
        long caveTotal = 0;
        for (Map.Entry<String, Long> e : sorted) {
            if (CAVES.contains(e.getKey())) {
                caveTotal += e.getValue();
                caves.append(String.format(Locale.ROOT, "%s%s %.2f %%", caves.isEmpty() ? "" : ", ", shortName(e.getKey()), 100.0 * e.getValue() / total));
            }
        }
        out.append(String.format(Locale.ROOT, "  cave biomes %.1f %%: %s%n", 100.0 * caveTotal / total, caves));
        StringBuilder surfaces = new StringBuilder();
        int shown = 0;
        long rest = 0;
        for (Map.Entry<String, Long> e : sorted) {
            if (CAVES.contains(e.getKey())) {
                continue;
            }
            if (shown < TOP_SURFACES) {
                surfaces.append(String.format(Locale.ROOT, "%s%s %.2f %%", surfaces.isEmpty() ? "" : ", ", shortName(e.getKey()), 100.0 * e.getValue() / total));
                shown++;
            } else {
                rest += e.getValue();
            }
        }
        out.append(String.format(Locale.ROOT, "  surface biomes seen through vanilla caves %.1f %%: %s, %d others %.2f %%%n%n", 100.0 * (total - caveTotal) / total, surfaces,
                sorted.size() - CAVES.stream().filter(counts::containsKey).count() - shown, 100.0 * rest / total));

        Map<String, List<Vein>> layers = new LinkedHashMap<>();
        for (Vein vein : veins) {
            layers.computeIfAbsent(vein.layer(), k -> new ArrayList<>()).add(vein);
        }
        List<String> weak = new ArrayList<>();
        List<String> shifted = new ArrayList<>();
        Set<String> unused = new LinkedHashSet<>();
        for (Vein vein : veins) {
            for (String biome : vein.biomes()) {
                if (!counts.containsKey(biome)) {
                    unused.add(shortName(vein.id()) + ": " + shortName(biome));
                }
            }
        }
        for (Map.Entry<String, List<Vein>> layer : layers.entrySet()) {
            List<Vein> list = layer.getValue();
            int sum = list.stream().mapToInt(Vein::weight).sum();
            out.append(String.format(Locale.ROOT, "%s layer (GT weights sum %d): weight +bonus, environment share of vein cells, chance by weight alone, chance inside the environment, chance overall%n",
                    layer.getKey(), sum));
            Map<String, Double> totals = new HashMap<>();
            for (String biome : counts.keySet()) {
                totals.put(biome, (double) list.stream().mapToInt(v -> v.weightIn(biome)).sum());
            }
            for (Vein vein : list) {
                double base = (double) vein.weight() / sum;
                double overall = 0;
                double inside = 0;
                long environment = 0;
                for (Map.Entry<String, Long> e : counts.entrySet()) {
                    double share = vein.weightIn(e.getKey()) / totals.get(e.getKey());
                    overall += share * e.getValue();
                    if (vein.biomes().contains(e.getKey())) {
                        inside += share * e.getValue();
                        environment += e.getValue();
                    }
                }
                overall /= total;
                double insideShare = environment == 0 ? 0 : inside / environment;
                double gain = insideShare / base;
                double change = overall / base;
                out.append(String.format(Locale.ROOT, "  %-26s %4d +%4d  %5.2f %%  %5.1f %%  %5.1f %% (%.1fx)  %5.1f %% (%.2fx)  %s%n", shortName(vein.id()), vein.weight(),
                        vein.added(), 100.0 * environment / total, 100 * base, 100 * insideShare, gain, 100 * overall, change, vein.environment()));
                if (gain < ENVIRONMENT_GAIN_MIN) {
                    weak.add(String.format(Locale.ROOT, "%s %.1fx", shortName(vein.id()), gain));
                }
                if (change < OVERALL_MIN || change > OVERALL_MAX) {
                    shifted.add(String.format(Locale.ROOT, "%s %.2fx", shortName(vein.id()), change));
                }
            }
            out.append('\n');
        }

        List<String> outranked = new ArrayList<>();
        for (String biome : new TreeSet<>(counts.keySet())) {
            for (Map.Entry<String, List<Vein>> layer : layers.entrySet()) {
                List<Vein> boosted = layer.getValue().stream().filter(v -> v.biomes().contains(biome)).toList();
                if (boosted.isEmpty()) {
                    continue;
                }
                int weakest = boosted.stream().mapToInt(v -> v.weightIn(biome)).min().orElse(0);
                for (Vein other : layer.getValue()) {
                    if (!other.biomes().contains(biome) && other.weightIn(biome) >= weakest) {
                        outranked.add(String.format(Locale.ROOT, "%s %s: %s %d >= %d", shortName(biome), layer.getKey(), shortName(other.id()), other.weightIn(biome), weakest));
                    }
                }
            }
        }

        out.append("What a vein cell picks in each cave environment (three most likely veins per layer)\n");
        for (String biome : sorted.stream().map(Map.Entry::getKey).filter(CAVES::contains).toList()) {
            StringBuilder line = new StringBuilder();
            for (Map.Entry<String, List<Vein>> layer : layers.entrySet()) {
                List<Vein> list = layer.getValue();
                double sum = list.stream().mapToInt(v -> v.weightIn(biome)).sum();
                String top = list.stream().sorted((a, b) -> Integer.compare(b.weightIn(biome), a.weightIn(biome))).limit(3)
                        .map(v -> String.format(Locale.ROOT, "%s %.0f %%", shortName(v.id()), 100 * v.weightIn(biome) / sum)).collect(Collectors.joining(", "));
                line.append(String.format(Locale.ROOT, "%s%s: %s", line.isEmpty() ? "" : "; ", layer.getKey(), top));
            }
            out.append(String.format(Locale.ROOT, "  %-20s %s%n", shortName(biome), line));
        }
        out.append('\n');

        double ourSandy = (double) fluid[1] / Math.max(1, fluid[0]);
        double theirSandy = (double) fluid[3] / Math.max(1, fluid[0]);
        double ourOcean = (double) fluid[2] / Math.max(1, fluid[0]);
        double theirOcean = (double) fluid[4] / Math.max(1, fluid[0]);
        out.append("Bedrock fluid deposits (biome at y 64 at the chunk corner)\n");
        out.append(String.format(Locale.ROOT, "  #gtceu:is_sandy (heavy oil +10, oil +5): Terrains %.2f %%, vanilla %.2f %% of chunks (%.0f %%)%n", 100 * ourSandy, 100 * theirSandy,
                100 * ourSandy / Math.max(1e-9, theirSandy)));
        out.append(String.format(Locale.ROOT, "  #minecraft:is_ocean (oil +5, salt water +150/200): Terrains %.2f %%, vanilla %.2f %% of chunks (%.0f %%)%n", 100 * ourOcean,
                100 * theirOcean, 100 * ourOcean / Math.max(1e-9, theirOcean)));
        double ourTop = (double) fluid[5] / Math.max(1, fluid[0]);
        double theirTop = (double) fluid[6] / Math.max(1, fluid[0]);
        out.append(String.format(Locale.ROOT, "  surface biome (y %d) in #gtceu:is_sandy: Terrains %.2f %%, vanilla %.2f %% of chunks (%.0f %%)%n", TOP_Y, 100 * ourTop, 100 * theirTop,
                100 * ourTop / Math.max(1e-9, theirTop)));
        out.append("  surface biomes (y " + TOP_Y + "), sandy ones and eroded badlands:\n");
        out.append("    Terrains " + lostLine(lost[4], fluid[0]) + "\n");
        out.append("    vanilla  " + lostLine(lost[5], fluid[0]) + "\n");
        out.append("  sandy at the surface but not at y 64 (surface -> y 64):\n");
        out.append("    Terrains " + lostLine(lost[0], fluid[0]) + "\n");
        out.append("      ground there: " + groundLine(grounds[0]) + "\n");
        out.append("    vanilla  " + lostLine(lost[1], fluid[0]) + "\n");
        out.append("      ground there: " + groundLine(grounds[1]) + "\n");
        out.append("  sandy at y 64 but not at the surface (surface -> y 64):\n");
        out.append("    Terrains " + lostLine(lost[2], fluid[0]) + "\n");
        out.append("    vanilla  " + lostLine(lost[3], fluid[0]) + "\n\n");

        out.append("Targets\n");
        out.append(target(problems.isEmpty(), "every vein in the table has its tag, and every tagged biome exists  [" + (problems.isEmpty() ? "ok" : String.join("; ", problems)) + "]"));
        out.append(target(unused.isEmpty(), "every tagged biome shows up at y 0, so its bonus can apply  [" + (unused.isEmpty() ? "all" : "never: " + String.join(", ", unused)) + "]"));
        out.append(target(weak.isEmpty(), String.format(Locale.ROOT, "each vein at least %.1fx as likely inside its environment as by GT weight alone  [%s]", ENVIRONMENT_GAIN_MIN,
                weak.isEmpty() ? "all" : String.join(", ", weak))));
        out.append(target(outranked.isEmpty(), "in every environment its boosted veins are the most likely veins of their layer  ["
                + (outranked.isEmpty() ? "all" : String.join("; ", outranked)) + "]"));
        out.append(target(shifted.isEmpty(), String.format(Locale.ROOT, "no vein's overall chance moves outside %.2fx-%.1fx  [%s]", OVERALL_MIN, OVERALL_MAX,
                shifted.isEmpty() ? "all inside" : String.join(", ", shifted))));
        double oil = oilChance(ourSandy, ourOcean) / oilChance(theirSandy, theirOcean);
        out.append(target(oil >= OIL_MIN, String.format(Locale.ROOT, "GT oil deposits (heavy oil and oil with their sandy and ocean bonuses) at least %.0f %% as likely as in vanilla"
                + "  [%.1f %%, sandy chunks %.0f %%]", 100 * OIL_MIN, 100 * oil, 100 * ourSandy / Math.max(1e-9, theirSandy))));
        out.append(String.format(Locale.ROOT, "  (%.0f s)%n", (System.nanoTime() - start) / 1.0e9));
        return out.toString();
    }

    private static String target(boolean pass, String text) {
        return "  " + (pass ? "PASS" : "FAIL") + "  " + text + "\n";
    }

    private static String shortName(String id) {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    private static List<Vein> load(List<String> problems) {
        JsonObject json = read(TABLE);
        if (json == null) {
            throw new IllegalStateException("Terrains GT vein table " + TABLE + " is missing");
        }
        List<Vein> veins = new ArrayList<>();
        for (JsonElement element : json.getAsJsonArray("veins")) {
            JsonObject entry = element.getAsJsonObject();
            String id = entry.get("vein").getAsString();
            String path = shortName(id);
            String tag = "terrains:gt_veins/" + path;
            JsonObject tagJson = read(TAGS + "gt_veins/" + path + ".json");
            Set<String> biomes = new LinkedHashSet<>();
            if (tagJson == null) {
                problems.add(id + " has no tag file " + tag);
            } else {
                for (JsonElement value : tagJson.getAsJsonArray("values")) {
                    biomes.add(value.isJsonObject() ? value.getAsJsonObject().get("id").getAsString() : value.getAsString());
                }
                if (biomes.isEmpty()) {
                    problems.add(tag + " is empty");
                }
            }
            JsonArray height = entry.getAsJsonArray("height");
            veins.add(new Vein(id, entry.get("layer").getAsString(), entry.get("weight").getAsInt(), height.get(0).getAsInt(), height.get(1).getAsInt(),
                    entry.get("added_weight").getAsInt(), tag, biomes, entry.get("environment").getAsString()));
        }
        return veins;
    }

    private static JsonObject read(String resource) {
        try (InputStream stream = GtVeinMetrics.class.getResourceAsStream(resource)) {
            if (stream == null) {
                return null;
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + resource, e);
        }
    }
}

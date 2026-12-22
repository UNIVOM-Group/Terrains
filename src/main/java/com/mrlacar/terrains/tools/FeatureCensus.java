package com.mrlacar.terrains.tools;

import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import com.mrlacar.terrains.worldgen.feature.ClimateFilter;
import com.mrlacar.terrains.worldgen.karst.KarstField;
import com.mrlacar.terrains.worldgen.karst.KarstPit;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

final class FeatureCensus {
    private static final int RADIUS = 6400;
    private static final Set<String> NEED_A_SERVER = Set.of("minecraft:fossil_upper", "minecraft:fossil_lower");
    private static final Set<String> ELSEWHERE = Set.of("terrains:valley_falls");
    private static final int STEP = 32;
    private static final int VERTICAL_STEP = 64;
    private static final int REACH = 40;
    private static final int GRID = 3;
    private static final int GRID_STEP = 12;
    private static final int CLIMBS = 12;
    private static final int SHOWN = 6;
    private static final int PIT_CELLS = 10;
    private static final int HALLS = 4096;
    private static final int CLIMATE_CELLS = 96;
    private static final int CLIMATE_STEP = 80;
    private static final int CLIMATE_LOOKS = 3;
    private static final BlockPos CENTRE = new BlockPos(0, 70, 0);
    private static final int[][] ORIGINS = {{6000, 0}, {-6000, 0}, {0, 6000}, {0, -6000}, {6000, 6000}, {-6000, -6000}, {-6000, 6000}, {6000, -6000}};
    private static final String FREEZE = "minecraft:freeze_top_layer";
    private static final List<String> VANILLA = List.of("plains", "jungle", "desert", "taiga", "warm_ocean", "lush_caves", "dripstone_caves", "frozen_peaks");

    record Place(long seed, BlockPos at, double share) {
    }

    private record Search(Holder<Biome> biome, int seed) {
    }

    private record Spot(String label, int seed, double x, double z) {
        static Spot nearer(@Nullable Spot a, Spot b) {
            return a == null || Math.hypot(b.x(), b.z()) < Math.hypot(a.x(), a.z()) ? b : a;
        }
    }

    static final class Tally implements RegionLevel.Writes {
        private final Map<String, Map<Block, Integer>> blocks = new TreeMap<>();
        private final Map<String, int[]> depths = new HashMap<>();
        private int[] depth = new int[2];
        private final List<PalettedContainer<BlockState>> before = new ArrayList<>();
        private Map<Block, Integer> current = new HashMap<>();
        private ChunkAccess chunk;
        private boolean compared;

        void begin(String name, ChunkAccess chunk) {
            this.chunk = chunk;
            this.current = this.blocks.computeIfAbsent(name, key -> new HashMap<>());
            this.depth = this.depths.computeIfAbsent(name, key -> new int[2]);
            this.compared = name.startsWith(Terrains.MOD_ID + ":") || name.equals(FREEZE);
            this.before.clear();
            if (this.compared) {
                for (LevelChunkSection section : chunk.getSections()) {
                    this.before.add(section.getStates().copy());
                }
            }
        }

        @Override
        public void wrote(BlockPos pos, BlockState old, BlockState state) {
            if (this.compared && pos.getX() >> 4 == this.chunk.getPos().x && pos.getZ() >> 4 == this.chunk.getPos().z) {
                return;
            }
            this.current.merge(state.getBlock(), 1, Integer::sum);
        }

        void end() {
            if (!this.compared) {
                return;
            }
            LevelChunkSection[] sections = this.chunk.getSections();
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int s = 0; s < sections.length; s++) {
                PalettedContainer<BlockState> old = this.before.get(s);
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState now = sections[s].getBlockState(x, y, z);
                            BlockState was = old.get(x, y, z);
                            if (now != was) {
                                this.current.merge(now.getBlock(), 1, Integer::sum);
                                if (!now.isAir()) {
                                    at.set(x, SectionPos.sectionToBlockCoord(this.chunk.getSectionYFromSectionIndex(s), y), z);
                                    this.depth[0]++;
                                    this.depth[1] += BuriedMetrics.buried(this.chunk, at, was) ? 1 : 0;
                                }
                            }
                        }
                    }
                }
            }
        }

        int total(String name) {
            return this.blocks.getOrDefault(name, Map.of()).values().stream().mapToInt(Integer::intValue).sum();
        }

        void addTo(Map<String, Map<Block, Integer>> sums, Map<String, int[]> deep) {
            this.depths.forEach((name, counts) -> {
                int[] sum = deep.computeIfAbsent(name, key -> new int[2]);
                sum[0] += counts[0];
                sum[1] += counts[1];
            });
            this.blocks.forEach((name, counts) -> {
                Map<Block, Integer> sum = sums.computeIfAbsent(name, key -> new HashMap<>());
                counts.forEach((block, count) -> sum.merge(block, count, Integer::sum));
            });
        }
    }

    private FeatureCensus() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        LandformChecks checks = new LandformChecks();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        LevelReader level = LocateCheck.heightsOnly(heights);
        GeneratorProbe[] probes = new GeneratorProbe[seeds.length];
        CarvedChunks[] carved = new CarvedChunks[seeds.length];
        for (int s = 0; s < seeds.length; s++) {
            probes[s] = GeneratorProbe.create("Terrains", generator, access, seeds[s], heights);
            carved[s] = new CarvedChunks(probes[s], access, seeds[s], heights);
        }
        List<Holder<Biome>> biomes = generator.getBiomeSource().possibleBiomes().stream().filter(biome -> name(biome).startsWith(Terrains.MOD_ID + ":"))
                .sorted(Comparator.comparing(FeatureCensus::name)).toList();
        List<Search> searches = new ArrayList<>();
        for (Holder<Biome> biome : biomes) {
            for (int s = 0; s < seeds.length; s++) {
                searches.add(new Search(biome, s));
            }
        }
        Place[] places = new Place[searches.size()];
        Parallel.forEachRow(searches.size(), i -> {
            Search search = searches.get(i);
            places[i] = find(probes[search.seed()], level, search.biome(), seeds[search.seed()], heights, CENTRE);
        }, Parallel.Progress.NONE);
        progress.accept(String.format(Locale.ROOT, "found %d of %d places in %.0f s", Arrays.stream(places).filter(Objects::nonNull).count(), places.length,
                (System.nanoTime() - start) / 1.0e9));

        Decorator decorator = new Decorator(generator, access);
        Map<String, Integer> everywhere = new TreeMap<>();
        Map<String, Set<String>> neverIn = new TreeMap<>();
        Map<String, List<String>> lines = new LinkedHashMap<>();
        Set<String> unseen = new TreeSet<>();
        for (int b = 0; b < biomes.size(); b++) {
            Holder<Biome> biome = biomes.get(b);
            Map<String, Map<Block, Integer>> sums = new TreeMap<>();
            Map<String, int[]> depths = new HashMap<>();
            StringBuilder where = new StringBuilder();
            int areas = 0;
            List<String> unstable = new ArrayList<>();
            for (int s = 0; s < seeds.length; s++) {
                Place place = places[b * seeds.length + s];
                if (place == null) {
                    continue;
                }
                Tally tally = new Tally();
                GeneratedArea area = decorate(carved[s], decorator, access, probes[s], seeds[s], place.at().getX(), place.at().getZ(), tally);
                unstable.add("    unstable, seed " + seeds[s] + ": " + list(area));
                tally.addTo(sums, depths);
                areas++;
                where.append(String.format(Locale.ROOT, "%s seed %d at %s (%.0f %% of it)", areas > 1 ? "," : "", place.seed(), place.at().toShortString(), 100 * place.share()));
            }
            if (areas == 0) {
                unseen.add(name(biome));
                continue;
            }
            List<String> text = new ArrayList<>();
            text.add(name(biome) + ":" + where);
            List<String> never = new ArrayList<>();
            int step = 0;
            for (HolderSet<PlacedFeature> features : generator.getBiomeGenerationSettings(biome).features()) {
                for (Holder<PlacedFeature> feature : features) {
                    String id = feature.unwrapKey().map(key -> key.location().toString()).orElse("inline feature");
                    Map<Block, Integer> counts = sums.getOrDefault(id, Map.of());
                    int total = counts.values().stream().mapToInt(Integer::intValue).sum();
                    everywhere.merge(id, total, Integer::sum);
                    if (total == 0 && id.contains(":ore_")) {
                        continue;
                    }
                    if (total == 0) {
                        never.add(id);
                        neverIn.computeIfAbsent(id, key -> new TreeSet<>()).add(name(biome));
                    } else if (id.startsWith(Terrains.MOD_ID + ":") || id.equals(FREEZE) || step >= 8) {
                        text.add(String.format(Locale.ROOT, "    %-46s %8d %s %s", id, total, deep(depths.get(id)), top(counts, id.equals(FREEZE) ? 3 * SHOWN : SHOWN)));
                    }
                }
                step++;
            }
            text.add("    never: " + (never.isEmpty() ? "none" : String.join(", ", never)));
            text.addAll(unstable);
            lines.put(name(biome), text);
            progress.accept((b + 1) + "/" + biomes.size() + " " + name(biome));
        }
        for (Spot spot : spots(probes, carved)) {
            Tally tally = new Tally();
            GeneratedArea area = decorate(carved[spot.seed()], decorator, access, probes[spot.seed()], seeds[spot.seed()], Mth.floor(spot.x()), Mth.floor(spot.z()), tally);
            Map<String, Map<Block, Integer>> sums = new TreeMap<>();
            Map<String, int[]> depths = new HashMap<>();
            tally.addTo(sums, depths);
            List<String> text = new ArrayList<>();
            text.add(String.format(Locale.ROOT, "%s at %.0f, %.0f, seed %d", spot.label(), spot.x(), spot.z(), seeds[spot.seed()]));
            sums.forEach((id, counts) -> {
                int total = counts.values().stream().mapToInt(Integer::intValue).sum();
                if (id.startsWith(Terrains.MOD_ID + ":") && total > 0) {
                    everywhere.merge(id, total, Integer::sum);
                    text.add(String.format(Locale.ROOT, "    %-46s %8d %s %s", id, total, deep(depths.get(id)), top(counts, SHOWN)));
                }
            });
            text.add("    unstable: " + list(area));
            lines.put(text.get(0), text);
            progress.accept(text.get(0));
        }
        for (String id : missing(everywhere)) {
            Holder<Biome> home = biomes.stream().filter(biome -> neverIn.getOrDefault(id, Set.of()).contains(name(biome))).findFirst().orElse(null);
            if (home == null || ELSEWHERE.contains(id)) {
                continue;
            }
            StringBuilder tries = new StringBuilder();
            for (Place place : secondLooks(access, id, probes, level, home, seeds, heights)) {
                int s = 0;
                while (seeds[s] != place.seed()) {
                    s++;
                }
                Tally tally = new Tally();
                decorate(carved[s], decorator, access, probes[s], seeds[s], place.at().getX(), place.at().getZ(), tally);
                int total = tally.total(id);
                everywhere.merge(id, total, Integer::sum);
                tries.append(String.format(Locale.ROOT, "%s%d at %s (seed %d)", tries.isEmpty() ? "" : ", ", total, place.at().toShortString(), seeds[s]));
            }
            checks.info("%s, blocks placed in more areas of %s: %s", id, name(home), tries);
            progress.accept("looked again for " + id);
        }
        vanilla(checks, access, level, heights, seeds);
        List<String> ours = new ArrayList<>(missing(everywhere));
        ours.removeAll(ELSEWHERE);
        checks.check(ours.isEmpty(), "every Terrains feature places blocks somewhere: %s", ours.isEmpty() ? "yes" : "never " + String.join(", ", ours));
        Map<String, Integer> failures = new TreeMap<>(decorator.failures());
        failures.keySet().removeAll(NEED_A_SERVER);
        checks.check(failures.isEmpty(), "no feature throws: %s", failures.isEmpty() ? "none" : failures);
        neverIn.forEach((id, where) -> {
            if (id.startsWith(Terrains.MOD_ID + ":")) {
                checks.info("%s placed nothing in %s", id, String.join(", ", where));
            }
        });
        checks.info("%d biomes seen, %d beyond the search radius: %s", lines.size(), unseen.size(), String.join(", ", unseen));
        lines.values().forEach(text -> text.forEach(line -> checks.detail("%s", line)));
        return checks.report("Terrains feature census (what every feature of every Terrains biome places in two areas of 80 x 80 blocks)", start);
    }

    private static List<Place> secondLooks(RegistryAccess access, String id, GeneratorProbe[] probes, LevelReader level, Holder<Biome> home, long[] seeds,
                                           LevelHeightAccessor heights) {
        PlacedFeature feature = access.registryOrThrow(Registries.PLACED_FEATURE).get(ResourceLocation.tryParse(id));
        List<ClimateFilter> climate = feature == null ? List.of()
                : feature.placement().stream().filter(ClimateFilter.class::isInstance).map(ClimateFilter.class::cast).toList();
        List<Place> places = new ArrayList<>();
        if (climate.isEmpty()) {
            for (int i = 0; i < ORIGINS.length; i++) {
                int s = i % seeds.length;
                Place place = find(probes[s], level, home, seeds[s], heights, new BlockPos(ORIGINS[i][0], 70, ORIGINS[i][1]));
                if (place != null) {
                    places.add(place);
                }
            }
            return places;
        }
        for (int s = 0; s < seeds.length; s++) {
            places.addAll(inClimate(probes[s], home, seeds[s], climate));
        }
        return places;
    }

    private static List<Place> inClimate(GeneratorProbe probe, Holder<Biome> home, long seed, List<ClimateFilter> climate) {
        if (!(probe.generator().getBiomeSource() instanceof MultiNoiseBiomeSource source)) {
            return List.of();
        }
        Climate.Sampler sampler = probe.random().sampler();
        Set<Long> cells = ConcurrentHashMap.newKeySet();
        Parallel.forEachRow(2 * CLIMATE_CELLS, row -> {
            int z = row - CLIMATE_CELLS;
            for (int x = -CLIMATE_CELLS; x < CLIMATE_CELLS; x++) {
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x * CLIMATE_STEP, CaveTable.SURFACE_SAMPLE_Y, z * CLIMATE_STEP);
                double temperature = sampler.temperature().compute(point);
                if (!climate.stream().allMatch(filter -> filter.allows(temperature))) {
                    continue;
                }
                Climate.TargetPoint target = Climate.target((float) temperature, (float) sampler.humidity().compute(point),
                        (float) sampler.continentalness().compute(point), (float) sampler.erosion().compute(point), 0.0F, (float) sampler.weirdness().compute(point));
                if (source.getNoiseBiome(target).equals(home)) {
                    cells.add(ChunkPos.asLong(x, z));
                }
            }
        }, Parallel.Progress.NONE);
        return cells.stream().sorted(Comparator.comparingInt((Long cell) -> -around(cells, cell)).thenComparingDouble(cell -> Math.hypot(ChunkPos.getX(cell), ChunkPos.getZ(cell))))
                .limit(CLIMATE_LOOKS)
                .map(cell -> new Place(seed, new BlockPos(ChunkPos.getX(cell) * CLIMATE_STEP, 70, ChunkPos.getZ(cell) * CLIMATE_STEP), around(cells, cell) / 9.0)).toList();
    }

    private static int around(Set<Long> cells, long cell) {
        int count = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                count += cells.contains(ChunkPos.asLong(ChunkPos.getX(cell) + dx, ChunkPos.getZ(cell) + dz)) ? 1 : 0;
            }
        }
        return count;
    }

    private static List<String> missing(Map<String, Integer> everywhere) {
        return everywhere.entrySet().stream().filter(entry -> entry.getKey().startsWith(Terrains.MOD_ID + ":") && entry.getValue() == 0).map(Map.Entry::getKey).toList();
    }

    private static GeneratedArea decorate(CarvedChunks carved, Decorator decorator, RegistryAccess access, GeneratorProbe probe, long seed, int x, int z, Tally tally) {
        decorator.tally(tally);
        GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, x - REACH, z - REACH, x + REACH - 1, z + REACH - 1);
        decorator.tally(null);
        return area;
    }

    private static List<Spot> spots(GeneratorProbe[] probes, CarvedChunks[] carved) {
        List<Spot> spots = new ArrayList<>();
        for (int s = 0; s < probes.length; s++) {
            int seed = s;
            KarstField karst = KarstField.find(probes[s].random());
            if (karst != null) {
                Spot[] rows = new Spot[2 * PIT_CELLS];
                Parallel.forEachRow(rows.length, row -> {
                    for (int cell = -PIT_CELLS; cell < PIT_CELLS; cell++) {
                        KarstPit pit = karst.pitInCell(cell, row - PIT_CELLS);
                        if (pit != null) {
                            rows[row] = Spot.nearer(rows[row], new Spot("sinkhole", seed, pit.x(), pit.z()));
                        }
                    }
                }, Parallel.Progress.NONE);
                Arrays.stream(rows).filter(Objects::nonNull).reduce(Spot::nearer).ifPresent(spots::add);
            }
            CaveCaverns caverns = carved[s].openings().caverns();
            if (caverns == null) {
                continue;
            }
            Map<Integer, Spot> halls = new TreeMap<>();
            for (int grid : caverns.table().spacings()) {
                int cells = HALLS / grid;
                Parallel.forEachRow(2 * cells, row -> {
                    for (int cell = -cells; cell < cells; cell++) {
                        CaveCaverns.Plan plan = caverns.plan(grid, cell, row - cells);
                        if (plan.placed()) {
                            Spot spot = new Spot("hall of " + CaveTable.get().biome(plan.type()).location(), seed, plan.x(), plan.z());
                            synchronized (halls) {
                                halls.merge(plan.type(), spot, Spot::nearer);
                            }
                        }
                    }
                }, Parallel.Progress.NONE);
            }
            spots.addAll(halls.values());
        }
        return spots;
    }

    private static void vanilla(LandformChecks checks, RegistryAccess access, LevelReader level, LevelHeightAccessor heights, long[] seeds) {
        ChunkGenerator generator = GeneratorProbe.vanillaDefault(access);
        Decorator decorator = new Decorator(generator, access);
        for (int s = 0; s < seeds.length; s++) {
            GeneratorProbe probe = GeneratorProbe.create("vanilla", generator, access, seeds[s], heights);
            CarvedChunks carved = new CarvedChunks(probe, access, seeds[s], heights);
            for (String id : VANILLA) {
                Holder<Biome> biome = access.registryOrThrow(Registries.BIOME).getHolderOrThrow(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(id)));
                Place place = find(probe, level, biome, seeds[s], heights, CENTRE);
                if (place == null) {
                    continue;
                }
                int x = place.at().getX();
                int z = place.at().getZ();
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seeds[s], x - REACH, z - REACH, x + REACH - 1, z + REACH - 1);
                checks.info("vanilla minecraft:%s, seed %d, one area, unstable: %s", id, seeds[s], list(area));
            }
        }
    }

    private static String list(GeneratedArea area) {
        Map<String, LongArrayList> unstable = area.unstable();
        return unstable.isEmpty() ? "none" : unstable.entrySet().stream().sorted(Comparator.comparingInt(entry -> -entry.getValue().size()))
                .map(entry -> area.describe(entry.getKey(), entry.getValue())).collect(Collectors.joining(", "));
    }

    private static String deep(@Nullable int[] counts) {
        return counts == null || counts[0] == 0 ? "           " : String.format(Locale.ROOT, "%3.0f %% deep ", 100.0 * counts[1] / counts[0]);
    }

    static String top(Map<Block, Integer> counts, int shown) {
        StringBuilder out = new StringBuilder();
        counts.entrySet().stream().sorted(Map.Entry.<Block, Integer>comparingByValue().reversed()).limit(shown)
                .forEach(entry -> out.append(out.isEmpty() ? "" : ", ").append(BuiltInRegistries.BLOCK.getKey(entry.getKey()).getPath()).append(' ').append(entry.getValue()));
        return out + (counts.size() > shown ? ", +" + (counts.size() - shown) : "");
    }

    private static String name(Holder<Biome> biome) {
        return biome.unwrapKey().map(key -> key.location().toString()).orElse("?");
    }

    @Nullable
    static Place find(GeneratorProbe probe, LevelReader level, Holder<Biome> biome, long seed, LevelHeightAccessor heights, BlockPos from) {
        BiomeSource source = probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        Pair<BlockPos, Holder<Biome>> found = source.findClosestBiome3d(from, RADIUS, STEP, VERTICAL_STEP, holder -> holder.equals(biome), sampler, level);
        if (found == null) {
            return null;
        }
        BlockPos at = found.getFirst();
        int best = score(source, sampler, biome, at);
        for (int climb = 0; climb < CLIMBS; climb++) {
            BlockPos next = at;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos to = at.offset(dx * 24, dy * 16, dz * 24);
                        if (heights.isOutsideBuildHeight(to)) {
                            continue;
                        }
                        int value = score(source, sampler, biome, to);
                        if (value > best) {
                            best = value;
                            next = to;
                        }
                    }
                }
            }
            if (next.equals(at)) {
                break;
            }
            at = next;
        }
        return new Place(seed, at, best / (double) ((2 * GRID + 1) * (2 * GRID + 1)));
    }

    private static int score(BiomeSource source, Climate.Sampler sampler, Holder<Biome> biome, BlockPos at) {
        int hits = 0;
        for (int dx = -GRID; dx <= GRID; dx++) {
            for (int dz = -GRID; dz <= GRID; dz++) {
                hits += source.getNoiseBiome(QuartPos.fromBlock(at.getX() + dx * GRID_STEP), QuartPos.fromBlock(at.getY()), QuartPos.fromBlock(at.getZ() + dz * GRID_STEP), sampler)
                        .equals(biome) ? 1 : 0;
            }
        }
        return hits;
    }
}

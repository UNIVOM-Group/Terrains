package com.mrlacar.terrains.tools;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.mixin.NoiseChunkAccessor;
import com.mrlacar.terrains.worldgen.BiomeLookup;
import com.mrlacar.terrains.worldgen.ColumnBiomeSource;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsBiomeParameters;
import com.mrlacar.terrains.worldgen.TerrainsBiomeTable;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import com.mrlacar.terrains.worldgen.caves.CaveZones;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.function.Function;

public final class TerrainsCheck {
    public static final boolean EXPECT_VANILLA_TERRAIN = false;

    private static final List<String> GENERATED_FUNCTIONS = List.of("overworld/erosion_noise", "overworld/flatness",
            "overworld/caves/surface_shield", "overworld/temperature_noise", "overworld/temperature", "overworld/vegetation");

    public static final long[] FIXED_SEEDS = {0L, 42L, 8675309L, -6402189451312983721L};

    private TerrainsCheck() {
    }

    public record Result(int failures, String report) {
        public boolean passed() {
            return failures == 0;
        }
    }

    public static Result run(RegistryAccess access, long[] seeds, boolean compareWithVanilla, Consumer<String> progress) {
        Lines out = new Lines();
        Registry<WorldPreset> presets = access.registryOrThrow(Registries.WORLD_PRESET);

        out.section("Default world preset (minecraft:normal)");
        WorldDimensions normal = presets.getOrThrow(WorldPresets.NORMAL).createWorldDimensions();
        ChunkGenerator overworld = normal.overworld();
        out.check("overworld uses the terrains:overworld noise settings", TerrainsWorldgen.isTerrainsGenerator(overworld), describe(overworld));
        out.check("overworld uses the terrains:overworld biome parameters", TerrainsWorldgen.usesTerrainsBiomes(overworld), describeBiomes(overworld));
        Optional<ChunkGenerator> nether = normal.get(LevelStem.NETHER).map(LevelStem::generator);
        out.check("Nether is vanilla", nether.filter(generator -> settingsAre(generator, NoiseGeneratorSettings.NETHER)
                && biomesAre(generator, MultiNoiseBiomeSourceParameterLists.NETHER)).isPresent(), nether.map(TerrainsCheck::describe).orElse("missing"));
        Optional<ChunkGenerator> end = normal.get(LevelStem.END).map(LevelStem::generator);
        out.check("End is vanilla", end.filter(generator -> settingsAre(generator, NoiseGeneratorSettings.END)
                && generator.getBiomeSource() instanceof TheEndBiomeSource).isPresent(), end.map(TerrainsCheck::describe).orElse("missing"));
        Registry<LevelStem> noDatapackDimensions = new MappedRegistry<>(Registries.LEVEL_STEM, Lifecycle.stable()).freeze();
        Lifecycle lifecycle = normal.bake(noDatapackDimensions).lifecycle();
        out.check("new worlds are not flagged as experimental (no warning screen)", lifecycle == Lifecycle.stable(), lifecycle.toString());

        out.section("Other world presets stay vanilla");
        checkPreset(out, presets, WorldPresets.LARGE_BIOMES, "Large Biomes", generator -> settingsAre(generator, NoiseGeneratorSettings.LARGE_BIOMES)
                && biomesAre(generator, MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        checkPreset(out, presets, WorldPresets.AMPLIFIED, "Amplified", generator -> settingsAre(generator, NoiseGeneratorSettings.AMPLIFIED)
                && biomesAre(generator, MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        checkPreset(out, presets, WorldPresets.SINGLE_BIOME_SURFACE, "Single Biome", generator -> settingsAre(generator, NoiseGeneratorSettings.OVERWORLD)
                && generator.getBiomeSource() instanceof FixedBiomeSource);
        checkPreset(out, presets, WorldPresets.FLAT, "Superflat", generator -> generator instanceof FlatLevelSource);

        out.section("Biome table (phase 2)");
        checkBiomeTable(out, access);
        checkLookup(out, access, GeneratorProbe.create("Terrains Default", overworld, access, seeds[0], GeneratorProbe.overworldHeights(access)));

        out.section("Biome features (phase 4)");
        checkFeatures(out, overworld);

        out.section("Generated terrain and climate data (phases 1 and 2)");
        Registry<DensityFunction> functions = access.registryOrThrow(Registries.DENSITY_FUNCTION);
        for (String name : GENERATED_FUNCTIONS) {
            boolean loaded = functions.containsKey(Terrains.id(name));
            out.check("terrains:" + name + " is loaded", loaded, loaded ? "" : "missing: run runTerrainsGenerate");
        }
        checkRouter(out, access);

        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        out.section("Whole-chunk sampling used by the metrics and detail maps");
        checkChunkSampler(out, GeneratorProbe.create("Terrains Default", overworld, access, seeds[0], heights), access);

        out.section("Carvers and surface lava lakes (phase 3)");
        progress.accept("checking the carving hooks");
        checkCarving(out, access, presets, overworld, seeds[0], heights);

        out.section("Underground zones (phase 5)");
        progress.accept("checking the underground zones");
        checkUnderground(out, access, overworld, seeds[0], heights);

        out.section("Terrain compared with the vanilla Default, same seed");
        if (!compareWithVanilla) {
            out.info("skipped");
        } else {
            out.info("each seed: 64 x 64 columns 192 blocks apart around (0, 0), plus 64 x 64 columns 4 blocks apart;");
            out.info("every block of each column (y -64 to 319, caves and aquifers included) and biomes at 6 heights");
        }
        ChunkGenerator vanillaDefault = GeneratorProbe.vanillaDefault(access);
        for (int i = 0; compareWithVanilla && i < seeds.length; i++) {
            long seed = seeds[i];
            progress.accept(String.format(Locale.ROOT, "comparing seed %d (%d/%d)", seed, i + 1, seeds.length));
            GeneratorProbe terrains = GeneratorProbe.create("Terrains Default", overworld, access, seed, heights);
            GeneratorProbe reference = GeneratorProbe.create("vanilla Default", vanillaDefault, access, seed, heights);
            GeneratorComparison.Result wide = GeneratorComparison.compare(terrains, reference, 0, 0, 6144, 192, Parallel.Progress.NONE);
            GeneratorComparison.Result near = GeneratorComparison.compare(terrains, reference, 0, 0, 128, 4, Parallel.Progress.NONE);
            String detail = "wide: " + wide.summary() + "; near: " + near.summary();
            boolean identical = wide.identical() && near.identical();
            if (EXPECT_VANILLA_TERRAIN) {
                out.check("seed " + seed + " generates exactly vanilla's terrain (phase 0)", identical, detail);
            } else {
                out.info("seed " + seed + ": " + detail);
            }
            for (String example : wide.examples()) {
                out.info("    e.g. " + example);
            }
            for (String example : near.examples()) {
                out.info("    e.g. " + example);
            }
        }

        String header = String.format(Locale.ROOT, "Terrains check: %s (%d failed)%n", out.failures == 0 ? "PASS" : "FAIL", out.failures);
        return new Result(out.failures, header + out.text);
    }

    private static final float[] CONTINENTALNESS_EDGES = {-1.2F, -1.05F, -0.455F, -0.19F, -0.11F, 0.03F, 0.3F, 1.0F};
    private static final float[] EROSION_EDGES = {-1.0F, -0.78F, -0.375F, -0.2225F, 0.05F, 0.45F, 0.55F, 1.0F};
    private static final float[] WEIRDNESS_EDGES = {-1.0F, -0.93333334F, -0.7666667F, -0.56666666F, -0.4F, -0.26666668F, -0.05F,
            0.05F, 0.26666668F, 0.4F, 0.56666666F, 0.7666667F, 0.93333334F, 1.0F};

    private static void checkBiomeTable(Lines out, RegistryAccess access) {
        List<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> vanilla = MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD.provider()
                .apply(Function.identity()).values();
        List<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> ours;
        try {
            ours = TerrainsBiomeParameters.PRESET.provider().apply(Function.<ResourceKey<Biome>>identity()).values();
        } catch (RuntimeException e) {
            out.check("biome table " + TerrainsBiomeTable.RESOURCE + " loads", false, String.valueOf(e.getMessage()));
            return;
        }
        out.check("biome table " + TerrainsBiomeTable.RESOURCE + " loads", true, ours.size() + " entries, vanilla " + vanilla.size());

        Registry<Biome> registry = access.registryOrThrow(Registries.BIOME);
        Set<ResourceKey<Biome>> used = new LinkedHashSet<>();
        ours.forEach(entry -> used.add(entry.getSecond()));
        Set<ResourceKey<Biome>> vanillaUsed = new LinkedHashSet<>();
        vanilla.forEach(entry -> vanillaUsed.add(entry.getSecond()));
        List<String> unknown = used.stream().filter(key -> !registry.containsKey(key)).map(key -> key.location().toString()).sorted().toList();
        out.check("every biome in the table exists", unknown.isEmpty(), unknown.isEmpty() ? used.size() + " biomes" : "unknown: " + unknown);
        List<String> lost = vanillaUsed.stream().filter(key -> !used.contains(key)).map(key -> key.location().toString()).sorted().toList();
        out.check("every biome of vanilla's overworld is still in the table", lost.isEmpty(), lost.isEmpty() ? vanillaUsed.size() + " biomes" : "missing: " + lost);
        List<String> added = used.stream().filter(key -> !vanillaUsed.contains(key)).map(key -> key.location().toString()).sorted().toList();
        out.info(added.isEmpty() ? "no biomes beyond vanilla's overworld ones"
                : "biomes beyond vanilla's overworld (must be in #minecraft:is_overworld): " + added);

        List<Climate.ParameterPoint> ground = ours.stream().map(Pair::getFirst)
                .filter(point -> point.depth().min() <= 0L && point.depth().max() >= 0L).toList();
        float[] temperatures = temperatureEdges();
        float[] humidities = TerrainsBiomeTable.get().humidity();
        int cells = 0;
        int gaps = 0;
        int overlaps = 0;
        String example = "";
        for (int t = 0; t + 1 < temperatures.length; t++) {
            for (int h = 0; h + 1 < humidities.length; h++) {
                for (int c = 0; c + 1 < CONTINENTALNESS_EDGES.length; c++) {
                    for (int e = 0; e + 1 < EROSION_EDGES.length; e++) {
                        for (int w = 0; w + 1 < WEIRDNESS_EDGES.length; w++) {
                            long[] at = {middle(temperatures, t), middle(humidities, h), middle(CONTINENTALNESS_EDGES, c),
                                    middle(EROSION_EDGES, e), 0L, middle(WEIRDNESS_EDGES, w)};
                            int matches = 0;
                            for (Climate.ParameterPoint point : ground) {
                                if (contains(point.temperature(), at[0]) && contains(point.humidity(), at[1]) && contains(point.continentalness(), at[2])
                                        && contains(point.erosion(), at[3]) && contains(point.weirdness(), at[5])) {
                                    matches++;
                                }
                            }
                            cells++;
                            if (matches != 1) {
                                if (matches == 0) {
                                    gaps++;
                                } else {
                                    overlaps++;
                                }
                                if (example.isEmpty()) {
                                    example = String.format(Locale.ROOT, "e.g. T %.3f H %.3f C %.3f E %.3f W %.3f: %d biomes",
                                            at[0] / 10000.0, at[1] / 10000.0, at[2] / 10000.0, at[3] / 10000.0, at[5] / 10000.0, matches);
                                }
                            }
                        }
                    }
                }
            }
        }
        out.check("every ground-level climate cell has exactly one biome", gaps == 0 && overlaps == 0,
                cells + " cells, " + gaps + " without a biome, " + overlaps + " with several" + (example.isEmpty() ? "" : "; " + example));
    }

    private static void checkLookup(Lines out, RegistryAccess access, GeneratorProbe probe) {
        Climate.ParameterList<Holder<Biome>> table = access.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(TerrainsWorldgen.BIOME_PARAMETERS).parameters();
        BiomeLookup lookup = new BiomeLookup(table);
        List<Climate.TargetPoint> targets = new ArrayList<>();
        SplittableRandom random = new SplittableRandom(11);
        for (int i = 0; i < 20_000; i++) {
            long[] at = new long[4];
            for (int k = 0; k < at.length; k++) {
                at[k] = random.nextInt(-12_000, 12_001);
            }
            Climate.Parameter w = table.values().get(random.nextInt(table.values().size())).getFirst().weirdness();
            long weirdness = random.nextBoolean() ? random.nextInt(-12_000, 12_001) : (w.min() + w.max()) / 2;
            for (int k = 0; k < 16; k++) {
                targets.add(new Climate.TargetPoint(at[0], at[1], at[2], at[3], random.nextInt(-6_000, 18_001), weirdness));
            }
        }
        int made = targets.size();
        Climate.Sampler sampler = probe.random().sampler();
        for (int cluster = 0; cluster < 24; cluster++) {
            int x = random.nextInt(-25_000, 25_001);
            int z = random.nextInt(-25_000, 25_001);
            for (int column = 0; column < 160; column++) {
                int qx = x + random.nextInt(60);
                int qz = z + random.nextInt(60);
                for (int qy = -16; qy < 80; qy++) {
                    targets.add(sampler.sample(qx, qy, qz));
                }
            }
        }
        int ties = 0;
        int wrong = 0;
        for (Climate.TargetPoint target : targets) {
            Holder<Biome> ours = lookup.find(target);
            Holder<Biome> vanilla = table.findValue(target);
            if (ours != vanilla) {
                if (nearest(table, ours, target) == nearest(table, vanilla, target)) {
                    ties++;
                } else {
                    wrong++;
                }
            }
        }
        long begin = System.nanoTime();
        for (Climate.TargetPoint target : targets.subList(made, targets.size())) {
            table.findValue(target);
        }
        long middle = System.nanoTime();
        for (Climate.TargetPoint target : targets.subList(made, targets.size())) {
            lookup.find(target);
        }
        double each = 1.0 / (targets.size() - made);
        out.check("the lookup by column finds the same biomes as vanilla's search", wrong == 0,
                String.format(Locale.ROOT, "%d made-up and %d sampled points, %d wrong, %d at a border where two biomes fit equally well; %d depth layers, %.0f ns a point against %.0f",
                        made, targets.size() - made, wrong, ties, lookup.layers(), (System.nanoTime() - middle) * each, (middle - begin) * each));
        out.check("the Terrains Default uses the lookup by column", ((ColumnBiomeSource) probe.generator().getBiomeSource()).terrains$usesLookup(), "");
    }

    private static long nearest(Climate.ParameterList<Holder<Biome>> table, Holder<Biome> biome, Climate.TargetPoint target) {
        return table.values().stream().filter(entry -> entry.getSecond() == biome).mapToLong(entry -> BiomeLookup.fullFitness(entry.getFirst(), target)).min().orElse(Long.MAX_VALUE);
    }

    private static float[] temperatureEdges() {
        List<TerrainsBiomeTable.Row> rows = TerrainsBiomeTable.get().rows();
        float[] edges = new float[rows.size() + 1];
        for (int i = 0; i < rows.size(); i++) {
            edges[i] = rows.get(i).temperatureMin();
        }
        edges[rows.size()] = rows.get(rows.size() - 1).temperatureMax();
        return edges;
    }

    private static long middle(float[] edges, int band) {
        return Climate.quantizeCoord((edges[band] + edges[band + 1]) / 2);
    }

    private static boolean contains(Climate.Parameter parameter, long value) {
        return parameter.min() <= value && value <= parameter.max();
    }

    private static void checkFeatures(Lines out, ChunkGenerator generator) {
        List<Holder<Biome>> biomes = List.copyOf(generator.getBiomeSource().possibleBiomes());
        try {
            List<FeatureSorter.StepFeatureData> steps = FeatureSorter.buildFeaturesPerStep(biomes,
                    biome -> generator.getBiomeGenerationSettings(biome).features(), true);
            int features = steps.stream().mapToInt(step -> step.features().size()).sum();
            out.check("the placed features of all " + biomes.size() + " biomes sort into one order per step (no cycle)", true,
                    features + " features in " + steps.size() + " steps");
        } catch (RuntimeException e) {
            out.check("the placed features of all " + biomes.size() + " biomes sort into one order per step (no cycle)", false, String.valueOf(e.getMessage()));
        }
        List<String> outside = biomes.stream().filter(biome -> !biome.is(BiomeTags.IS_OVERWORLD)).map(GeneratorProbe::biomeName).toList();
        out.check("every biome of the Terrains Default is in #minecraft:is_overworld", outside.isEmpty(),
                outside.isEmpty() ? biomes.size() + " biomes" : "outside: " + outside);
        boolean fjord = biomes.stream().anyMatch(biome -> biome.is(TerrainsBiomes.FJORD));
        boolean volcano = biomes.stream().anyMatch(biome -> biome.is(TerrainsBiomes.VOLCANO));
        out.check("the fjord and volcano biomes can generate", fjord && volcano, "fjord " + fjord + ", volcano " + volcano);
    }

    private static void checkRouter(Lines out, RegistryAccess access) {
        NoiseGeneratorSettings settings = access.registryOrThrow(Registries.NOISE_SETTINGS).get(TerrainsWorldgen.NOISE_SETTINGS);
        if (settings == null) {
            out.check("terrains:overworld noise settings are loaded", false, "missing");
            return;
        }
        JsonObject router = NoiseGeneratorSettings.DIRECT_CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, access), settings)
                .getOrThrow(false, error -> {
                }).getAsJsonObject().getAsJsonObject("noise_router");
        for (String[] slot : new String[][]{{"temperature", "terrains:overworld/temperature"}, {"vegetation", "terrains:overworld/vegetation"}}) {
            JsonElement value = router.get(slot[0]);
            boolean wired = value != null && value.isJsonPrimitive() && slot[1].equals(value.getAsString());
            out.check("router " + slot[0] + " reads " + slot[1], wired, wired ? "" : String.valueOf(value));
        }
    }

    private static void checkChunkSampler(Lines out, GeneratorProbe probe, RegistryAccess access) {
        ChunkSampler sampler = probe.chunks(access);
        int[][] chunks = {{0, 0}, {-7, 12}, {31, -5}, {-150, -260}};
        int mismatches = 0;
        String example = "";
        for (int[] chunk : chunks) {
            ChunkSampler.Columns columns = sampler.fill(chunk[0], chunk[1]);
            for (int z = 0; z < ChunkSampler.WIDTH; z++) {
                for (int x = 0; x < ChunkSampler.WIDTH; x++) {
                    int blockX = chunk[0] * ChunkSampler.WIDTH + x;
                    int blockZ = chunk[1] * ChunkSampler.WIDTH + z;
                    GeneratorProbe.Surface expected = probe.surface(blockX, blockZ);
                    GeneratorProbe.Surface actual = columns.surface(z * ChunkSampler.WIDTH + x);
                    if (!expected.equals(actual)) {
                        if (mismatches == 0) {
                            example = "e.g. (" + blockX + ", " + blockZ + "): chunk " + actual + ", column " + expected;
                        }
                        mismatches++;
                    }
                }
            }
        }
        int total = chunks.length * ChunkSampler.WIDTH * ChunkSampler.WIDTH;
        out.check("chunk fill gives the same ground, water and lava tops as single columns", mismatches == 0,
                mismatches == 0 ? total + " columns of " + chunks.length + " chunks" : mismatches + " of " + total + " columns differ; " + example);
    }

    private static void checkCarving(Lines out, RegistryAccess access, Registry<WorldPreset> presets, ChunkGenerator overworld, long seed,
                                     LevelHeightAccessor heights) {
        int replaceables = BuiltInRegistries.BLOCK.getTag(BlockTags.OVERWORLD_CARVER_REPLACEABLES).map(HolderSet::size).orElse(0);
        out.check("block tags are bound like on a server (#minecraft:overworld_carver_replaceables)", replaceables > 0, replaceables + " blocks");
        boolean water = !Blocks.WATER.defaultBlockState().getFluidState().isEmpty();
        boolean stone = Blocks.STONE.defaultBlockState().blocksMotion();
        out.check("block-state caches are built (fluid states, heightmaps)", water && stone,
                "water has a fluid state: " + water + ", stone blocks motion: " + stone);

        CarvedChunks terrains = new CarvedChunks(GeneratorProbe.create("Terrains Default", overworld, access, seed, heights), access, seed, heights);
        CarvedChunks vanilla = new CarvedChunks(GeneratorProbe.create("vanilla Default", GeneratorProbe.vanillaDefault(access), access, seed, heights),
                access, seed, heights);
        out.check("carving hooks attach to the Terrains Default", terrains.sessionAttached(terrains.noise(0, 0)), "");
        out.check("carving hooks stay off the vanilla Default", !vanilla.sessionAttached(vanilla.noise(0, 0)), "");
        for (ResourceKey<WorldPreset> key : List.of(WorldPresets.LARGE_BIOMES, WorldPresets.AMPLIFIED, WorldPresets.SINGLE_BIOME_SURFACE)) {
            WorldPreset preset = presets.get(key);
            ChunkGenerator generator = preset == null ? null : preset.createWorldDimensions().overworld();
            if (generator instanceof NoiseBasedChunkGenerator) {
                CarvedChunks other = new CarvedChunks(GeneratorProbe.create(key.location().toString(), generator, access, seed, heights), access,
                        seed, heights);
                out.check("carving hooks stay off " + key.location(), !other.sessionAttached(other.noise(0, 0)), "");
            }
        }
        TerrainOpenings.World world = terrains.openings();
        out.check("surface lava lake (minecraft:lake_lava_surface) found for the filter", world.filtersSurfaceLavaLake(), "");
        checkOpeningsWiring(out, access, terrains, world, seed);

        List<ChunkPos> vanillaChunks = new ArrayList<>(vanilla.canyonStarts(40, 3));
        vanillaChunks.add(new ChunkPos(0, 0));
        Identity vanillaHooked = identity(vanilla, vanillaChunks, CarvedChunks.Carving.HOOKED);
        out.check("vanilla Default carved through the hooks: block for block vanilla's carving",
                vanillaHooked.differences() == 0 && vanillaHooked.crossed() > 0, vanillaHooked.describe());

        List<ChunkPos> terrainsChunks = new ArrayList<>(terrains.canyonStarts(40, 3));
        terrainsChunks.add(new ChunkPos(0, 0));
        ChunkPos flat = flatChunk(world);
        if (flat != null) {
            terrainsChunks.add(flat);
        }
        Identity replay = identity(terrains, terrainsChunks, CarvedChunks.Carving.VANILLA_DECISIONS);
        out.check("Terrains Default with vanilla's decisions: block for block vanilla's carving (canyon draws replayed exactly)",
                replay.differences() == 0 && replay.crossed() > 0, replay.describe());
        Identity hooked = identity(terrains, terrainsChunks, CarvedChunks.Carving.HOOKED);
        out.check("Terrains Default: the hooks change the carving", hooked.changedChunks() > 0,
                hooked.changedChunks() + " of " + hooked.chunks() + " chunks differ (" + hooked.differences() + " blocks)"
                        + (flat == null ? "; no fully flat chunk found" : "; flat chunk " + flat));
    }

    private static final List<String> CAVE_FUNCTIONS = List.of("overworld/caves/column", "overworld/caves/marker", "overworld/caves/cheese_offset",
            "overworld/caves/layer_weight", "overworld/caves/spaghetti_offset", "overworld/caves/pillar_boost", "overworld/caves/pillars_zoned");

    private static void checkUnderground(Lines out, RegistryAccess access, ChunkGenerator overworld, long seed, LevelHeightAccessor heights) {
        CaveTable table;
        try {
            table = CaveTable.get();
        } catch (RuntimeException e) {
            out.check("cave table " + CaveTable.RESOURCE + " loads", false, String.valueOf(e.getMessage()));
            return;
        }
        out.check("cave table " + CaveTable.RESOURCE + " loads", !table.biomes().isEmpty(), table.biomes().size() + " cave biomes");
        Registry<Biome> biomes = access.registryOrThrow(Registries.BIOME);
        Set<Holder<Biome>> possible = overworld.getBiomeSource().possibleBiomes();
        List<TagKey<Biome>> tags = List.of(BiomeTags.IS_OVERWORLD, BiomeTags.HAS_MINESHAFT, BiomeTags.STRONGHOLD_BIASED_TO,
                TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("forge", "is_cave")));
        List<String> problems = new ArrayList<>();
        ResourceKey<PlacedFeature> caveRock = ResourceKey.create(Registries.PLACED_FEATURE, Terrains.id("cave_rock"));
        for (ResourceKey<Biome> key : table.biomes()) {
            Optional<Holder.Reference<Biome>> holder = biomes.getHolder(key);
            if (holder.isEmpty()) {
                problems.add(key.location() + " is not registered");
                continue;
            }
            if (!possible.contains(holder.get())) {
                problems.add(key.location() + " cannot generate");
            }
            for (TagKey<Biome> tag : tags) {
                if (!holder.get().is(tag)) {
                    problems.add(key.location() + " is not in #" + tag.location());
                }
            }
            boolean rock = holder.get().value().getGenerationSettings().features().stream()
                    .anyMatch(step -> step.stream().anyMatch(feature -> feature.is(caveRock)));
            if (!rock) {
                problems.add(key.location() + " lacks terrains:cave_rock");
            }
        }
        out.check("every cave biome is registered, can generate, has terrains:cave_rock and is in the overworld, cave, mineshaft and stronghold tags",
                problems.isEmpty(), problems.isEmpty() ? table.biomes().size() + " biomes" : String.join("; ", problems));

        Registry<DensityFunction> functions = access.registryOrThrow(Registries.DENSITY_FUNCTION);
        List<String> missing = CAVE_FUNCTIONS.stream().filter(name -> !functions.containsKey(Terrains.id(name))).toList();
        out.check("cave zone and cave parameter functions are loaded", missing.isEmpty(), missing.isEmpty() ? CAVE_FUNCTIONS.size() + " functions" : "missing " + missing);
        if (!missing.isEmpty() || !(overworld instanceof NoiseBasedChunkGenerator noise)) {
            return;
        }

        GeneratorProbe probe = GeneratorProbe.create("Terrains Default", overworld, access, seed, heights);
        CarvedChunks chunks = new CarvedChunks(probe, access, seed, heights);
        KeyDispatchDataCodec<?> interpolatedCodec = DensityFunctions.interpolated(DensityFunctions.zero()).codec();
        Set<DensityFunction> interpolated = new HashSet<>();
        probe.random().router().mapAll(function -> {
            if (function instanceof DensityFunctions.MarkerOrMarked marker && marker.codec() == interpolatedCodec) {
                interpolated.add(function);
            }
            return function;
        });
        int interpolators = ((NoiseChunkAccessor) chunks.biomes(3, -2).noise()).terrains$interpolators().size();
        out.check("every interpolated function is filled once per chunk (no copies from a function without structural equality)",
                interpolators == interpolated.size(), interpolators + " interpolators in a chunk, " + interpolated.size() + " distinct interpolated functions");
        CaveZones zones = chunks.openings().caves();
        if (zones == null) {
            out.check("the carvers see the cave zones", false, "no cave column");
            return;
        }
        DensityFunction column = Densities.wired(access, noise.generatorSettings().value(), functions.get(Terrains.id("overworld/caves/column")), seed);
        SplittableRandom random = new SplittableRandom(seed ^ 0xCA7E_5EEDL);
        int mismatches = 0;
        int special = 0;
        for (int i = 0; i < 256; i++) {
            int chunkX = random.nextInt(-2_000, 2_000);
            int chunkZ = random.nextInt(-2_000, 2_000);
            int expected = (int) column.compute(new DensityFunction.SinglePointContext(chunkX * 16 + 8, 0, chunkZ * 16 + 8));
            int actual = zones.code(chunkX, chunkZ);
            if (actual != expected || zones.code(chunkX, chunkZ) != expected) {
                mismatches++;
            }
            if (expected != 0) {
                special++;
            }
        }
        out.check("cave zones used by the carvers read the world's noises", mismatches == 0 && special > 0,
                String.format(Locale.ROOT, "256 chunks, %d differ, %d with a special cell", mismatches, special));

        Climate.Sampler sampler = probe.random().sampler();
        int checked = 0;
        int wrong = 0;
        String example = "";
        Set<String> vanillaCaves = Set.of("minecraft:lush_caves", "minecraft:dripstone_caves", "minecraft:deep_dark");
        int middleX = 0;
        int middleZ = 0;
        for (int i = 0; i < 4000 && checked < 600; i++) {
            if (i % 50 == 0) {
                middleX = random.nextInt(-30_000, 30_000);
                middleZ = random.nextInt(-30_000, 30_000);
            }
            int x = middleX + random.nextInt(-1_000, 1_000) & ~3;
            int z = middleZ + random.nextInt(-1_000, 1_000) & ~3;
            int y = random.nextInt(-15, 16) * 4;
            DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(x, y, z);
            if (sampler.depth().compute(point) < table.minDepth() + 0.02) {
                continue;
            }
            int index = CaveTable.unpack((int) column.compute(point), table.layerAt(y));
            if (index == 0) {
                continue;
            }
            checked++;
            String found = GeneratorProbe.biomeName(probe.biome(x, y, z));
            String expected = table.biome(index).location().toString();
            if (!found.equals(expected) && !vanillaCaves.contains(found)) {
                if (wrong == 0) {
                    example = "e.g. (" + x + ", " + y + ", " + z + "): " + found + ", cell says " + expected;
                }
                wrong++;
            }
        }
        out.check("in special cells the biome is the cell's cave biome (or lush caves, dripstone caves, deep dark)", wrong == 0 && checked > 0,
                wrong == 0 ? checked + " points" : wrong + " of " + checked + " points; " + example);

        List<ChunkPos> positions = List.of(new ChunkPos(0, 0), new ChunkPos(7, -3), new ChunkPos(-40, 25), new ChunkPos(120, 64));
        CarvedChunks.Starts starts = chunks.starts();
        long differences = 0;
        long carved = 0;
        for (ChunkPos pos : positions) {
            CarvedChunks.Chunk replica = chunks.prepare(pos.x, pos.z);
            chunks.carve(replica, starts, CarvedChunks.Carving.ZONE_REPLICA, CarvedChunks.CAVES);
            CarvedChunks.Chunk reference = chunks.prepare(pos.x, pos.z);
            chunks.carve(reference, starts, CarvedChunks.Carving.DIRECT, CarvedChunks.CAVES);
            CarvedChunks.Chunk uncarved = chunks.prepare(pos.x, pos.z);
            differences += CarvedChunks.differences(replica.chunk(), reference.chunk());
            carved += CarvedChunks.differences(uncarved.chunk(), reference.chunk());
        }
        out.check("zone carver with vanilla's shapes: block for block vanilla's cave carving", differences == 0 && carved > 0,
                positions.size() + " chunks, " + carved + " blocks carved, " + differences + " differ");
    }

    private static void checkOpeningsWiring(Lines out, RegistryAccess access, CarvedChunks terrains, TerrainOpenings.World world, long seed) {
        Registry<DensityFunction> functions = access.registryOrThrow(Registries.DENSITY_FUNCTION);
        DensityFunction flatnessFunction = functions.get(Terrains.id("overworld/flatness"));
        DensityFunction groundFunction = functions.get(Terrains.id("overworld/sloped_cheese"));
        if (flatnessFunction == null || groundFunction == null) {
            out.check("terrains:overworld/flatness and terrains:overworld/sloped_cheese are loaded", false, "missing");
            return;
        }
        NoiseGeneratorSettings settings = terrains.probe().generator().generatorSettings().value();
        DensityFunction flatness = Densities.wired(access, settings, flatnessFunction, seed);
        DensityFunction ground = Densities.wired(access, settings, groundFunction, seed);
        SplittableRandom random = new SplittableRandom(seed ^ 0xF1A7_5EEDL);
        double worst = 0;
        int groundMismatches = 0;
        String example = "";
        for (int i = 0; i < 64; i++) {
            int x = random.nextInt(-20_000, 20_000);
            int z = random.nextInt(-20_000, 20_000);
            double expected = Mth.clamp(flatness.compute(new DensityFunction.SinglePointContext(x, 0, z)), 0, 1);
            worst = Math.max(worst, Math.abs(world.flatness(x, z) - expected));
            if (i < 24) {
                int expectedTop = -65;
                for (int y = 319; y >= -64; y--) {
                    if (ground.compute(new DensityFunction.SinglePointContext(x, y, z)) > 0) {
                        expectedTop = y;
                        break;
                    }
                }
                int top = world.groundTop(x, z, 319, -64);
                if (top != expectedTop) {
                    if (groundMismatches == 0) {
                        example = "e.g. (" + x + ", " + z + "): " + top + ", router wiring " + expectedTop;
                    }
                    groundMismatches++;
                }
            }
        }
        out.check("flatness used by phase 3 reads the world's noises", worst < 1e-6,
                String.format(Locale.ROOT, "64 points, largest difference %.1e", worst));
        out.check("ground used by the canyon plans reads the world's noises", groundMismatches == 0,
                groundMismatches == 0 ? "24 columns" : groundMismatches + " of 24 columns differ; " + example);
    }

    private record Identity(int chunks, int crossed, int changedChunks, long differences) {
        String describe() {
            return chunks + " chunks, " + crossed + " crossed by canyons, " + differences + " blocks differ";
        }
    }

    private static Identity identity(CarvedChunks chunks, List<ChunkPos> positions, CarvedChunks.Carving carving) {
        CarvedChunks.Starts starts = chunks.starts();
        int crossed = 0;
        int changed = 0;
        long differences = 0;
        for (ChunkPos pos : positions) {
            CarvedChunks.Chunk tested = chunks.prepare(pos.x, pos.z);
            chunks.carve(tested, starts, carving, CarvedChunks.ALL);
            CarvedChunks.Chunk reference = chunks.prepare(pos.x, pos.z);
            chunks.carve(reference, starts, CarvedChunks.Carving.DIRECT, CarvedChunks.ALL);
            int difference = CarvedChunks.differences(tested.chunk(), reference.chunk());
            differences += difference;
            if (difference > 0) {
                changed++;
            }
            CarvedChunks.Chunk uncarved = chunks.prepare(pos.x, pos.z);
            CarvedChunks.Chunk canyons = chunks.prepare(pos.x, pos.z);
            chunks.carve(canyons, starts, CarvedChunks.Carving.DIRECT, CarvedChunks.CANYONS);
            if (CarvedChunks.differences(uncarved.chunk(), canyons.chunk()) > 0) {
                crossed++;
            }
        }
        return new Identity(positions.size(), crossed, changed, differences);
    }

    @Nullable
    private static ChunkPos flatChunk(TerrainOpenings.World world) {
        for (int i = 0; i < 400; i++) {
            int x = (i % 20) * 160 - 1600;
            int z = (i / 20) * 160 - 1600;
            if (world.flatness(x, z) >= 0.99f && world.flatness(x + 16, z) >= 0.99f && world.flatness(x, z + 16) >= 0.99f
                    && world.flatness(x + 16, z + 16) >= 0.99f) {
                return new ChunkPos(x >> 4, z >> 4);
            }
        }
        return null;
    }

    private static void checkPreset(Lines out, Registry<WorldPreset> presets, ResourceKey<WorldPreset> key, String name, java.util.function.Predicate<ChunkGenerator> vanilla) {
        WorldPreset preset = presets.get(key);
        if (preset == null) {
            out.check(name + " (" + key.location() + ") exists", false, "missing");
            return;
        }
        ChunkGenerator generator = preset.createWorldDimensions().overworld();
        boolean touched = TerrainsWorldgen.isTerrainsGenerator(generator) || TerrainsWorldgen.usesTerrainsBiomes(generator);
        out.check(name + " overworld uses vanilla settings", !touched && vanilla.test(generator), describe(generator));
    }

    private static boolean settingsAre(ChunkGenerator generator, ResourceKey<NoiseGeneratorSettings> key) {
        return generator instanceof NoiseBasedChunkGenerator noise && noise.stable(key);
    }

    private static boolean biomesAre(ChunkGenerator generator, ResourceKey<MultiNoiseBiomeSourceParameterList> key) {
        return generator.getBiomeSource() instanceof MultiNoiseBiomeSource biomes && biomes.stable(key);
    }

    static String describe(ChunkGenerator generator) {
        if (generator instanceof NoiseBasedChunkGenerator noise) {
            return GeneratorProbe.describe(noise) + ", " + describeBiomes(generator);
        }
        return generator.getClass().getSimpleName();
    }

    static String describeBiomes(ChunkGenerator generator) {
        BiomeSource source = generator.getBiomeSource();
        if (source instanceof MultiNoiseBiomeSource multiNoise) {
            for (ResourceKey<MultiNoiseBiomeSourceParameterList> key : List.of(TerrainsWorldgen.BIOME_PARAMETERS,
                    MultiNoiseBiomeSourceParameterLists.OVERWORLD, MultiNoiseBiomeSourceParameterLists.NETHER)) {
                if (multiNoise.stable(key)) {
                    return "multi_noise biomes " + key.location();
                }
            }
            return "multi_noise biomes (inline or other list)";
        }
        return source.getClass().getSimpleName();
    }

    private static final class Lines {
        private final StringBuilder text = new StringBuilder();
        private int failures;

        void section(String title) {
            text.append('\n').append(title).append('\n');
        }

        void check(String what, boolean ok, String detail) {
            if (!ok) {
                failures++;
            }
            text.append(ok ? "  PASS  " : "  FAIL  ").append(what);
            if (detail != null && !detail.isEmpty()) {
                text.append("  [").append(detail).append(']');
            }
            text.append('\n');
        }

        void info(String line) {
            text.append("        ").append(line).append('\n');
        }
    }
}

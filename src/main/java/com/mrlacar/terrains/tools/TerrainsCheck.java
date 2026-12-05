package com.mrlacar.terrains.tools;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsBiomeParameters;
import com.mrlacar.terrains.worldgen.TerrainsBiomeTable;
import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Checks that the Terrains Default is wired up correctly and that it is the only thing that changed:
 * which settings each world preset uses, that new Default worlds are not flagged experimental, and how the
 * Default terrain compares with vanilla's for a set of seeds.
 */
public final class TerrainsCheck {
    /**
     * Phase 0 only added the plumbing, so the Terrains Default had to generate exactly vanilla's terrain. Phase 1
     * changes the terrain shape: the block-by-block comparison is now only reported.
     */
    public static final boolean EXPECT_VANILLA_TERRAIN = false;

    /** Density functions written by the terrain-shape generator (runTerrainsGenerate). */
    private static final List<String> GENERATED_FUNCTIONS = List.of("overworld/erosion_noise", "overworld/flatness",
            "overworld/caves/surface_shield", "overworld/temperature_noise", "overworld/temperature", "overworld/vegetation");

    /** Seeds checked in addition to the world's own seed. */
    public static final long[] FIXED_SEEDS = {0L, 42L, 8675309L, -6402189451312983721L};

    private TerrainsCheck() {
    }

    public record Result(int failures, String report) {
        public boolean passed() {
            return failures == 0;
        }
    }

    /**
     * @param compareWithVanilla also compare every block of a few thousand columns per seed with vanilla's
     *                           (slow; only informative once the terrain differs on purpose)
     */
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

    /** Continentalness bands of the biome builders, from mushroom fields to far inland. */
    private static final float[] CONTINENTALNESS_EDGES = {-1.2F, -1.05F, -0.455F, -0.19F, -0.11F, 0.03F, 0.3F, 1.0F};
    private static final float[] EROSION_EDGES = {-1.0F, -0.78F, -0.375F, -0.2225F, 0.05F, 0.45F, 0.55F, 1.0F};
    private static final float[] WEIRDNESS_EDGES = {-1.0F, -0.93333334F, -0.7666667F, -0.56666666F, -0.4F, -0.26666668F, -0.05F,
            0.05F, 0.26666668F, 0.4F, 0.56666666F, 0.7666667F, 0.93333334F, 1.0F};

    /**
     * The data-driven biome table: it loads, names only existing biomes, keeps every vanilla overworld biome, and
     * gives every climate cell at the ground exactly one biome (like vanilla's table, no gaps or overlaps).
     */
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

    /** The Terrains router reads temperature and humidity from the generated climate functions. */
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

    /** Whole chunks filled at once must give the same column tops as single columns from the generator. */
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

    /**
     * Phase 3: the carving hooks attach to the Terrains Default only; through them vanilla's own generator carves exactly
     * as before; the Terrains Default carves exactly like vanilla when the hooks make vanilla's decisions (which checks
     * the replayed canyon draws); the functions behind the decisions read the world's own noises.
     */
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

    /** The flatness and ground functions behind the phase 3 decisions give the same values as the noise router's wiring. */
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

    /** Carves chunks with {@code carving} and straight with vanilla's carvers, and compares every block. */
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

    /** A chunk of fully flat land (flatness 0.99+ at its four corners), or null. */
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

package com.mrlacar.terrains.tools;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.Terrains;
import net.minecraft.core.Holder;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.CloseableResourceManager;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.tags.TagManager;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.data.event.GatherDataEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.resource.ResourcePackLoader;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Headless tools run through Forge's data generator launch, which loads every mod but starts no server and no
 * window. Two Gradle tasks use it:
 * <ul>
 *   <li>{@code runTerrainsGenerate} (JVM property {@value TerrainShapeGenerator#PROPERTY} = resources folder):
 *   writes the terrain-shape JSON of the Terrains Default from {@code TerrainShape}.</li>
 *   <li>{@code runTerrainsCheck} (JVM property {@value #PROPERTY}): loads the world presets and worldgen data the
 *   way a server does, runs {@link TerrainsCheck}, measures the terrain against vanilla
 *   ({@link TerrainMetrics}), the biomes ({@link BiomeMetrics}) and the carvers and lava lakes
 *   ({@link CarvingMetrics}), and renders maps. {@code -PterrainsCheck=quick} skips the block-by-block vanilla
 *   comparison and the wide maps and measures fewer patches; {@code -PterrainsCheck=carving} runs only the checks
 *   and the quick carver measurement; {@code biomes} only the biome metrics on all four seeds; {@code maps} only
 *   the wide maps of seed 0.</li>
 * </ul>
 * Results go to {@code run/terrains-<task>/terrains/<date-time>-<name>/}.
 */
public final class HeadlessCheck {
    /** JVM property of the check: {@code quick}, or anything else for the full check. */
    public static final String PROPERTY = "terrains.check";
    private static final long MAP_SEED = 0L;
    private static final int MAP_RADIUS = 4096;
    private static final int MAP_STEP = 16;

    private HeadlessCheck() {
    }

    public static void onGatherData(GatherDataEvent event) {
        String resources = System.getProperty(TerrainShapeGenerator.PROPERTY, "");
        String check = System.getProperty(PROPERTY, "");
        if (!resources.isEmpty()) {
            generate(Path.of(resources));
        } else if (!check.isEmpty()) {
            check(check.toLowerCase(Locale.ROOT));
        }
    }

    private static void generate(Path resources) {
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), "generate");
        try {
            Files.createDirectories(folder);
            Map<ResourceLocation, JsonObject> sources = new HashMap<>();
            RegistryAccess access = loadWorldgen(TerrainShapeGenerator.vanillaSources(), sources);
            String report = TerrainShapeGenerator.run(access, sources, resources, message -> log("generate", message));
            Files.writeString(folder.resolve("report.txt"), report, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains generate]\n{}", report);
            Terrains.LOGGER.info("[Terrains generate] done: report in {}", folder);
        } catch (Throwable t) {
            crashed("generate", folder, t);
        }
    }

    /**
     * @param mode {@code quick}: shorter metrics, no block-by-block vanilla comparison, no wide maps; {@code carving}:
     *             only the checks and the quick carver measurement (phase 3); anything else: everything in full
     */
    private static void check(String mode) {
        if ("biomes".equals(mode) || "maps".equals(mode)) {
            biomesOrMaps("biomes".equals(mode));
            return;
        }
        boolean carvingOnly = "carving".equals(mode);
        boolean quick = carvingOnly || "quick".equals(mode);
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), carvingOnly ? "carving-check" : quick ? "quick-check" : "headless-check");
        try {
            Files.createDirectories(folder);
            RegistryAccess access = loadWorldgen(List.of(), new HashMap<>());
            long start = System.nanoTime();

            TerrainsCheck.Result result = TerrainsCheck.run(access, TerrainsCheck.FIXED_SEEDS, !quick, message -> log("check", message));
            Files.writeString(folder.resolve("check.txt"), result.report(), StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains check]\n{}", result.report());

            long[] metricSeeds = quick ? new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]} : TerrainsCheck.FIXED_SEEDS;
            if (!carvingOnly) {
                String metrics = TerrainMetrics.run(access, metricSeeds, quick ? 160 : 400, message -> log("metrics", message));
                Files.writeString(folder.resolve("metrics.txt"), metrics, StandardCharsets.UTF_8);
                Terrains.LOGGER.info("[Terrains metrics]\n{}", metrics);

                String biomes = BiomeMetrics.run(access, metricSeeds, quick, folder, message -> log("biomes", message));
                Files.writeString(folder.resolve("biomes.txt"), biomes, StandardCharsets.UTF_8);
                Terrains.LOGGER.info("[Terrains biomes]\n{}", biomes);
            }

            String carving = CarvingMetrics.run(access, metricSeeds, quick, message -> log("carving", message));
            Files.writeString(folder.resolve("carving.txt"), carving, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains carving]\n{}", carving);
            if (carvingOnly) {
                Terrains.LOGGER.info("[Terrains check] {}: results in {} ({} s)", result.passed() ? "PASS" : "FAIL", folder,
                        String.format(Locale.ROOT, "%.0f", (System.nanoTime() - start) / 1.0e9));
                return;
            }

            ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
            ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
            LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
            GeneratorProbe terrainsProbe = GeneratorProbe.create("Terrains Default", terrains, access, MAP_SEED, heights);
            GeneratorProbe vanillaProbe = GeneratorProbe.create("vanilla Default", vanilla, access, MAP_SEED, heights);

            StringBuilder details = new StringBuilder("Detail maps, seed " + MAP_SEED + ": 512 x 512 blocks of noise terrain (caves included; no carvers or features).\n"
                    + "Darker lines mark every 1-block change of ground height.\n\n");
            for (GeneratorProbe probe : List.of(terrainsProbe, vanillaProbe)) {
                DetailMap.Spot spot = DetailMap.findPlains(probe);
                log("maps", "detail map of " + probe.label() + " at " + spot.describe());
                DetailMap map = DetailMap.sample(probe.label(), probe.chunks(access), spot.x(), spot.z(), Parallel.Progress.NONE);
                String name = probe == terrainsProbe ? "detail-terrains" : "detail-vanilla";
                details.append(map.write(folder, name, spot)).append('\n');
            }
            Files.writeString(folder.resolve("detail-maps.txt"), details.toString(), StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains maps]\n{}", details);

            if (!quick) {
                for (GeneratorProbe probe : List.of(terrainsProbe, vanillaProbe)) {
                    String name = probe == terrainsProbe ? "map-terrains-seed" : "map-vanilla-seed";
                    TerrainMap map = TerrainMap.sample(probe, MAP_SEED, 0, 0, MAP_RADIUS, MAP_STEP,
                            percent -> log("maps", name + MAP_SEED + " " + percent + "%"));
                    map.write(folder.resolve(name + MAP_SEED));
                }
            }

            Terrains.LOGGER.info("[Terrains check] {}: results in {} ({} s)", result.passed() ? "PASS" : "FAIL", folder,
                    String.format(Locale.ROOT, "%.0f", (System.nanoTime() - start) / 1.0e9));
        } catch (Throwable t) {
            crashed("check", folder, t);
        }
    }

    /**
     * {@code -PterrainsCheck=biomes}: only {@link BiomeMetrics}, on all four seeds as in the full check (for tuning the
     * biome table). {@code -PterrainsCheck=maps}: wide maps of seed 0, Terrains and vanilla: terrain (height, slope,
     * biomes) {@value #WIDE_TERRAIN_SIZE} blocks square at {@value #WIDE_TERRAIN_STEP} blocks per sample, and ground
     * biomes {@value #WIDE_BIOME_SIZE} blocks square at {@value #WIDE_BIOME_STEP} blocks per pixel.
     */
    private static void biomesOrMaps(boolean biomes) {
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), biomes ? "biomes-check" : "maps");
        try {
            Files.createDirectories(folder);
            RegistryAccess access = loadWorldgen(List.of(), new HashMap<>());
            long start = System.nanoTime();
            if (biomes) {
                String report = BiomeMetrics.run(access, TerrainsCheck.FIXED_SEEDS, false, folder, message -> log("biomes", message));
                Files.writeString(folder.resolve("biomes.txt"), report, StandardCharsets.UTF_8);
                Terrains.LOGGER.info("[Terrains biomes]\n{}", report);
            } else {
                ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
                ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
                LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
                StringBuilder report = new StringBuilder();
                List<GeneratorProbe> probes = List.of(
                        GeneratorProbe.create("Terrains Default", terrains, access, MAP_SEED, heights),
                        GeneratorProbe.create("vanilla Default", vanilla, access, MAP_SEED, heights));
                // The biome maps take seconds, the terrain maps (a full noise column per sample) about 20 minutes each.
                for (GeneratorProbe probe : probes) {
                    log("maps", "wide biome map of " + probe.label());
                    report.append(BiomeMetrics.writeBiomeMap(probe, WIDE_BIOME_SIZE, WIDE_BIOME_STEP,
                            folder.resolve("biomes-wide-" + (probe == probes.get(0) ? "terrains" : "vanilla") + ".png")));
                }
                for (GeneratorProbe probe : probes) {
                    TerrainMap map = TerrainMap.sample(probe, MAP_SEED, 0, 0, WIDE_TERRAIN_SIZE / 2, WIDE_TERRAIN_STEP,
                            percent -> log("maps", "terrain of " + probe.label() + " " + percent + "%"));
                    String name = probe == probes.get(0) ? "terrains" : "vanilla";
                    report.append("\n").append(map.write(folder.resolve("terrain-" + name))).append("\n");
                }
                Files.writeString(folder.resolve("maps.txt"), report.toString(), StandardCharsets.UTF_8);
            }
            Terrains.LOGGER.info("[Terrains check] done: results in {} ({} s)", folder,
                    String.format(Locale.ROOT, "%.0f", (System.nanoTime() - start) / 1.0e9));
        } catch (Throwable t) {
            crashed("check", folder, t);
        }
    }

    private static final int WIDE_TERRAIN_SIZE = 32_768;
    private static final int WIDE_TERRAIN_STEP = 16;
    private static final int WIDE_BIOME_SIZE = 131_072;
    private static final int WIDE_BIOME_STEP = 64;

    private static void log(String tool, String message) {
        Terrains.LOGGER.info("[Terrains {}] {}", tool, message);
    }

    private static void crashed(String tool, Path folder, Throwable t) {
        Terrains.LOGGER.error("[Terrains " + tool + "] crashed", t);
        StringWriter trace = new StringWriter();
        t.printStackTrace(new PrintWriter(trace));
        try {
            Files.createDirectories(folder);
            Files.writeString(folder.resolve("crash.txt"), trace.toString(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // already logged
        }
    }

    /**
     * Vanilla data plus every mod's data, loaded into the worldgen registries like a server loads a new world.
     * The files in {@code rawFiles} are also read as JSON into {@code raw}; they must come from vanilla's own pack.
     */
    private static RegistryAccess loadWorldgen(List<ResourceLocation> rawFiles, Map<ResourceLocation, JsonObject> raw) throws IOException {
        Path noDatapacks = Files.createTempDirectory("terrains-check-datapacks");
        PackRepository packs = ServerPacksSource.createPackRepository(noDatapacks);
        ResourcePackLoader.loadResourcePacks(packs, ServerLifecycleHooks::buildPackFinder);
        WorldLoader.PackConfig config = new WorldLoader.PackConfig(packs, WorldDataConfiguration.DEFAULT, false, true);
        Pair<WorldDataConfiguration, CloseableResourceManager> loaded = config.createResourceManager();
        Terrains.LOGGER.info("[Terrains] data packs: {}", packs.getSelectedIds());
        try (CloseableResourceManager resources = loaded.getSecond()) {
            for (ResourceLocation file : rawFiles) {
                Resource resource = resources.getResource(file).orElseThrow(() -> new IOException("Missing data file " + file));
                if (!"vanilla".equals(resource.sourcePackId())) {
                    throw new IOException(file + " comes from pack " + resource.sourcePackId() + ", expected vanilla's own file");
                }
                try (Reader reader = resource.openAsReader()) {
                    raw.put(file, JsonParser.parseReader(reader).getAsJsonObject());
                }
            }
            LayeredRegistryAccess<RegistryLayer> layers = RegistryLayer.createRegistryAccess();
            RegistryAccess.Frozen worldgen = RegistryDataLoader.load(resources, layers.getAccessForLoading(RegistryLayer.WORLDGEN),
                    RegistryDataLoader.WORLDGEN_REGISTRIES);
            RegistryAccess.Frozen access = layers.replaceFrom(RegistryLayer.WORLDGEN, worldgen).compositeAccess();
            bindTags(access, resources);
            return access;
        }
    }

    /**
     * Binds the tags of every registry from the data packs and then builds the block-state caches, like a server does
     * after loading its data. The data generator launch does neither: carvers would find no block they may replace, and
     * fluid states and heightmaps would be wrong.
     */
    private static void bindTags(RegistryAccess access, ResourceManager resources) {
        access.registries().forEach(entry -> {
            try {
                bindTags(entry, resources);
            } catch (RuntimeException e) {
                Terrains.LOGGER.warn("[Terrains] could not bind the tags of {}", entry.key().location(), e);
            }
        });
        // Not Blocks.rebuildCache(): it walks Block.BLOCK_STATE_REGISTRY, which Forge fills only when it bakes the
        // block registry, and the data generator launch never does. A server gets the same result from the bake.
        for (Block block : BuiltInRegistries.BLOCK) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                state.initCache();
            }
        }
    }

    private static <T> void bindTags(RegistryAccess.RegistryEntry<T> entry, ResourceManager resources) {
        ResourceKey<? extends Registry<T>> key = entry.key();
        Registry<T> registry = entry.value();
        TagLoader<Holder<T>> loader = new TagLoader<>(id -> registry.getHolder(ResourceKey.create(key, id)), TagManager.getTagDir(key));
        Map<TagKey<T>, List<Holder<T>>> tags = new HashMap<>();
        loader.loadAndBuild(resources).forEach((id, holders) -> tags.put(TagKey.create(key, id), List.copyOf(holders)));
        registry.bindTags(tags);
    }
}

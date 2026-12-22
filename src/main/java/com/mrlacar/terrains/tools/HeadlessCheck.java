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

public final class HeadlessCheck {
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
            for (String mode : check.toLowerCase(Locale.ROOT).split(",")) {
                check(mode.trim());
            }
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

    private static void check(String mode) {
        if ("biomes".equals(mode) || "maps".equals(mode)) {
            biomesOrMaps("biomes".equals(mode));
            return;
        }
        if (mode.endsWith(FAST) || "sea".equals(mode) || "landforms".equals(mode) || "volcanoes".equals(mode) || "fjords".equals(mode) || "caves".equals(mode)
                || "caverns".equals(mode) || "deserts".equals(mode) || "hashes".equals(mode) || "faces".equals(mode) || "gtveins".equals(mode) || "stress".equals(mode) || "locate".equals(mode) || "pairs".equals(mode) || "zones".equals(mode) || "monuments".equals(mode) || "breaches".equals(mode) || "fjordlocate".equals(mode) || "cavelocate".equals(mode) || "mushrooms".equals(mode) || "spills".equals(mode) || "wild".equals(mode) || "shapes".equals(mode) || "surface".equals(mode) || "karst".equals(mode) || "glaciers".equals(mode) || "islands".equals(mode) || "craters".equals(mode) || "oasis".equals(mode) || "features".equals(mode) || "buried".equals(mode) || "variety".equals(mode) || "forest".equals(mode) || "patches".equals(mode) || "base".equals(mode) || "cost".equals(mode) || "crags".equals(mode) || mode.startsWith("details") || "mesa".equals(mode) || "edges".equals(mode) || "view".equals(mode) || mode.startsWith("land")) {
            seaOrLandforms(mode);
            return;
        }
        if ("terrain".equals(mode) || "terrain-quick".equals(mode)) {
            terrain("terrain-quick".equals(mode));
            return;
        }
        if ("data".equals(mode)) {
            data();
            return;
        }
        if ("speed".equals(mode)) {
            speed();
            return;
        }
        if ("config".equals(mode)) {
            config();
            return;
        }
        if ("oldchunks".equals(mode)) {
            oldChunks();
            return;
        }
        if ("dump".equals(mode)) {
            dump();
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
            if (!quick) {
                String caves = CaveShapeMetrics.run(access, metricSeeds, message -> log("caves", message));
                Files.writeString(folder.resolve("caves.txt"), caves, StandardCharsets.UTF_8);
                Terrains.LOGGER.info("[Terrains caves]\n{}", caves);
            }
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

    private static void terrain(boolean quick) {
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), quick ? "terrain-quick-check" : "terrain-check");
        try {
            Files.createDirectories(folder);
            RegistryAccess access = loadWorldgen(List.of(), new HashMap<>());
            long start = System.nanoTime();
            long[] seeds = quick ? new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]} : TerrainsCheck.FIXED_SEEDS;
            String metrics = TerrainMetrics.run(access, seeds, quick ? 160 : 1000, message -> log("metrics", message));
            Files.writeString(folder.resolve("metrics.txt"), metrics, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains metrics]\n{}", metrics);
            Terrains.LOGGER.info("[Terrains check] done: results in {} ({} s)", folder,
                    String.format(Locale.ROOT, "%.0f", (System.nanoTime() - start) / 1.0e9));
        } catch (Throwable t) {
            crashed("check", folder, t);
        }
    }

    private static void data() {
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), "data-check");
        try (CloseableResourceManager resources = openResources()) {
            Files.createDirectories(folder);
            String report = DataCheck.run(worldgen(resources), resources);
            Files.writeString(folder.resolve("data.txt"), report, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains data]\n{}", report);
            Terrains.LOGGER.info("[Terrains check] done: results in {}", folder);
        } catch (Throwable t) {
            crashed("data", folder, t);
        }
    }

    private static void oldChunks() {
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), "oldchunks-check");
        try {
            Files.createDirectories(folder);
            String report = OldChunkCheck.run(folder);
            Files.writeString(folder.resolve("oldchunks.txt"), report, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains oldchunks]\n{}", report);
            Terrains.LOGGER.info("[Terrains check] done: results in {}", folder);
        } catch (Throwable t) {
            crashed("oldchunks", folder, t);
        }
    }

    private static void config() {
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), "config-check");
        try {
            Files.createDirectories(folder);
            com.mrlacar.terrains.worldgen.speed.ChunkSpeed.fastOldChunkCheck = false;
            com.mrlacar.terrains.worldgen.speed.ChunkSpeed.parallelSurface = false;
            net.minecraftforge.fml.config.ConfigTracker.INSTANCE.loadConfigs(net.minecraftforge.fml.config.ModConfig.Type.COMMON, folder);
            Path file = folder.resolve("terrains-common.toml");
            StringBuilder report = new StringBuilder(Files.exists(file) ? Files.readString(file) : "no terrains-common.toml written\n");
            report.append("after loading: fast old chunk check ").append(com.mrlacar.terrains.worldgen.speed.ChunkSpeed.fastOldChunkCheck)
                    .append(", parallel surface and carvers ").append(com.mrlacar.terrains.worldgen.speed.ChunkSpeed.parallelSurface).append('\n');
            if (Files.exists(file)) {
                Files.writeString(file, Files.readString(file).replace("parallel_surface_and_carvers = true", "parallel_surface_and_carvers = false"));
                long begin = System.nanoTime();
                while (com.mrlacar.terrains.worldgen.speed.ChunkSpeed.parallelSurface && System.nanoTime() - begin < 15_000_000_000L) {
                    Thread.sleep(50);
                }
                report.append(String.format(Locale.ROOT, "after editing the file: parallel surface and carvers %s (%.1f s)%n", com.mrlacar.terrains.worldgen.speed.ChunkSpeed.parallelSurface,
                        (System.nanoTime() - begin) / 1e9));
            }
            Files.writeString(folder.resolve("config.txt"), report, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains config]\n{}", report);
            Terrains.LOGGER.info("[Terrains check] done: results in {}", folder);
        } catch (Throwable t) {
            crashed("config", folder, t);
        }
    }

    private static void speed() {
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), "speed-check");
        try {
            Files.createDirectories(folder);
            String report = SpeedCheck.run(folder, Long.getLong("terrains.speed.seed", TerrainsCheck.FIXED_SEEDS[0]), message -> log("speed", message));
            Files.writeString(folder.resolve("speed.txt"), report, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains speed]\n{}", report);
            Terrains.LOGGER.info("[Terrains check] done: results in {}", folder);
        } catch (Throwable t) {
            crashed("speed", folder, t);
        }
    }

    private static void dump() {
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), "dump");
        try {
            Files.createDirectories(folder);
            RegistryAccess access = loadWorldgen(List.of(), new HashMap<>());
            String report = FeatureDump.run(access, folder);
            Files.writeString(folder.resolve("dump.txt"), report, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains dump]\n{}", report);
            Terrains.LOGGER.info("[Terrains check] done: results in {}", folder);
        } catch (Throwable t) {
            crashed("dump", folder, t);
        }
    }

    private static void seaOrLandforms(String wanted) {
        boolean fast = wanted.endsWith(FAST);
        String mode = fast ? wanted.substring(0, wanted.length() - FAST.length()) : wanted;
        long[] seeds = fast ? new long[]{TerrainsCheck.FIXED_SEEDS[0]} : TerrainsCheck.FIXED_SEEDS;
        Path folder = ToolOutput.newFolder(FMLPaths.GAMEDIR.get(), mode + "-check");
        try {
            Files.createDirectories(folder);
            RegistryAccess access = loadWorldgen(List.of(), new HashMap<>());
            long start = System.nanoTime();
            String report = switch (mode.startsWith("details") ? "details" : mode.startsWith("land-") ? "land" : mode) {
                case "sea" -> OceanMetrics.run(access, seeds, SEA_REGIONS, folder, message -> log("sea", message));
                case "volcanoes" -> VolcanoMetrics.run(access, seeds, 0, null, message -> log("volcanoes", message));
                case "fjords" -> LandformMetrics.run(access, seeds, 2, 0, null, message -> log("fjords", message));
                case "caves" -> CaveShapeMetrics.run(access, seeds, message -> log("caves", message));
                case "caverns" -> CavernMetrics.run(access, seeds, message -> log("caverns", message));
                case "deserts" -> DesertMetrics.run(access, seeds, message -> log("deserts", message));
                case "wild" -> WildMetrics.run(access, seeds, message -> log("wild", message));
                case "shapes" -> ShapeMetrics.run(access, seeds, message -> log("shapes", message));
                case "gtveins" -> GtVeinMetrics.run(access, seeds, message -> log("gtveins", message));
                case "stress" -> StressCheck.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0]}, message -> log("stress", message));
                case "locate" -> LocateCheck.run(access, new long[]{1079357368759013179L, TerrainsCheck.FIXED_SEEDS[0]}, message -> log("locate", message));
                case "glaciers" -> GlacierMetrics.run(access, seeds, message -> log("glaciers", message));
                case "islands" -> IslandMetrics.run(access, seeds, message -> log("islands", message));
                case "craters" -> CraterMetrics.run(access, seeds, message -> log("craters", message));
                case "oasis" -> OasisMetrics.run(access, seeds, message -> log("oasis", message));
                case "monuments" -> MonumentMetrics.run(access, seeds, message -> log("monuments", message));
                case "breaches" -> BreachMetrics.run(access, seeds, message -> log("breaches", message));
                case "fjordlocate" -> FjordLocateMetrics.run(access, TerrainsCheck.FIXED_SEEDS, message -> log("fjordlocate", message));
                case "cavelocate" -> CaveLocateMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("cavelocate", message));
                case "mushrooms" -> MushroomTreeMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("mushrooms", message));
                case "spills" -> SpillMetrics.run(access, seeds, message -> log("spills", message));
                case "features" -> FeatureCensus.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("features", message));
                case "buried" -> BuriedMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("buried", message));
                case "variety" -> VarietyMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("variety", message));
                case "forest" -> AncientForestMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("forest", message));
                case "patches" -> WildPatchMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("patches", message));
                case "base" -> TerrainsCheck.run(access, TerrainsCheck.FIXED_SEEDS, true, message -> log("base", message)).report();
                case "faces" -> FaceMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("faces", message));
                case "hashes" -> ChunkHashes.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("hashes", message));
                case "cost" -> CarvingMetrics.cost(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("cost", message));
                case "crags" -> CragMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("crags", message));
                case "details" -> DetailMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, mode.length() > 8 ? mode.substring(8) : "",
                        message -> log(mode, message));
                case "edges" -> EdgeMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("edges", message));
                case "view" -> IsoView.run(access, folder);
                case "mesa" -> MesaMetrics.run(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, message -> log("mesa", message));
                case "land" -> RegionMetrics.run(access, fast ? seeds : new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[1]}, mode.length() > 5 ? mode.substring(5) : "",
                        message -> log(mode, message));
                case "karst" -> KarstMetrics.run(access, seeds, message -> log("karst", message));
                case "surface" -> BiomeMetrics.surface(access, new long[]{TerrainsCheck.FIXED_SEEDS[0], TerrainsCheck.FIXED_SEEDS[2]}, message -> log("surface", message));
                case "zones" -> BiomeMetrics.zones(access, seeds, message -> log("zones", message));
                case "pairs" -> BiomeMetrics.junglePairs(access, seeds, message -> log("pairs", message));
                default -> LandformMetrics.run(access, TerrainsCheck.FIXED_SEEDS, 2, LANDFORM_VIEW_SEEDS, folder, message -> log("landforms", message))
                        + "\n" + VolcanoMetrics.run(access, TerrainsCheck.FIXED_SEEDS, LANDFORM_VIEW_SEEDS, folder, message -> log("volcanoes", message));
            };
            Files.writeString(folder.resolve(mode.replace(':', '_') + ".txt"), report, StandardCharsets.UTF_8);
            Terrains.LOGGER.info("[Terrains {}]\n{}", mode, report);
            Terrains.LOGGER.info("[Terrains check] done: results in {} ({} s)", folder,
                    String.format(Locale.ROOT, "%.0f", (System.nanoTime() - start) / 1.0e9));
        } catch (Throwable t) {
            crashed("check", folder, t);
        }
    }

    private static final String FAST = "-fast";
    private static final int SEA_REGIONS = 2;
    private static final int LANDFORM_VIEW_SEEDS = 2;
    private static final int WIDE_TERRAIN_SIZE = 49_152;
    private static final int WIDE_TERRAIN_STEP = 24;
    private static final int WIDE_BIOME_SIZE = 196_608;
    private static final int WIDE_BIOME_STEP = 96;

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
        }
    }

    private static RegistryAccess loadWorldgen(List<ResourceLocation> rawFiles, Map<ResourceLocation, JsonObject> raw) throws IOException {
        try (CloseableResourceManager resources = openResources()) {
            for (ResourceLocation file : rawFiles) {
                Resource resource = resources.getResource(file).orElseThrow(() -> new IOException("Missing data file " + file));
                if (!"vanilla".equals(resource.sourcePackId())) {
                    throw new IOException(file + " comes from pack " + resource.sourcePackId() + ", expected vanilla's own file");
                }
                try (Reader reader = resource.openAsReader()) {
                    raw.put(file, JsonParser.parseReader(reader).getAsJsonObject());
                }
            }
            return worldgen(resources);
        }
    }

    private static CloseableResourceManager openResources() throws IOException {
        Path noDatapacks = Files.createTempDirectory("terrains-check-datapacks");
        PackRepository packs = ServerPacksSource.createPackRepository(noDatapacks);
        ResourcePackLoader.loadResourcePacks(packs, ServerLifecycleHooks::buildPackFinder);
        WorldLoader.PackConfig config = new WorldLoader.PackConfig(packs, WorldDataConfiguration.DEFAULT, false, true);
        Pair<WorldDataConfiguration, CloseableResourceManager> loaded = config.createResourceManager();
        Terrains.LOGGER.info("[Terrains] data packs: {}", packs.getSelectedIds());
        return loaded.getSecond();
    }

    private static RegistryAccess.Frozen worldgen(ResourceManager resources) {
        LayeredRegistryAccess<RegistryLayer> layers = RegistryLayer.createRegistryAccess();
        RegistryAccess.Frozen worldgen = RegistryDataLoader.load(resources, layers.getAccessForLoading(RegistryLayer.WORLDGEN),
                RegistryDataLoader.WORLDGEN_REGISTRIES);
        RegistryAccess.Frozen access = layers.replaceFrom(RegistryLayer.WORLDGEN, worldgen).compositeAccess();
        bindTags(access, resources);
        return access;
    }

    private static void bindTags(RegistryAccess access, ResourceManager resources) {
        access.registries().forEach(entry -> {
            try {
                bindTags(entry, resources);
            } catch (RuntimeException e) {
                Terrains.LOGGER.warn("[Terrains] could not bind the tags of {}", entry.key().location(), e);
            }
        });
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

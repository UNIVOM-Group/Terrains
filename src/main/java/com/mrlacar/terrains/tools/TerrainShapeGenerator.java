package com.mrlacar.terrains.tools;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.TerrainClimate;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.TerrainsBiomeTable;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * Writes the generated worldgen JSON of the Terrains Default from {@link TerrainShape} (terrain shape, phase 1) and
 * {@link TerrainClimate} (climate, phase 2), Gradle task {@code runTerrainsGenerate}, through the data generator
 * launch like the headless check.
 *
 * <p>It samples vanilla's erosion and temperature and the new noises for the fixed seeds to work out the remaps,
 * builds every generated file from vanilla's functions and writes them into the source resources. Run the
 * headless check afterwards: it loads the new files and measures the result.
 */
public final class TerrainShapeGenerator {
    /** JVM property holding the resources folder to write into ({@code src/main/resources}). */
    public static final String PROPERTY = "terrains.generate";
    private static final int SAMPLES_PER_SEED = 150_000;
    private static final int SAMPLE_RADIUS = 150_000;
    /** Climate zones are 2.5 times larger than vanilla's: sample them over a larger area. */
    private static final int CLIMATE_SAMPLE_RADIUS = 400_000;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final ResourceLocation OFFSET = vanillaFunction("overworld/offset");
    private static final ResourceLocation FACTOR = vanillaFunction("overworld/factor");
    private static final ResourceLocation SLOPED_CHEESE = vanillaFunction("overworld/sloped_cheese");
    private static final ResourceLocation ENTRANCES = vanillaFunction("overworld/caves/entrances");
    private static final ResourceLocation NOODLE = vanillaFunction("overworld/caves/noodle");

    private TerrainShapeGenerator() {
    }

    /** Vanilla files the generated ones are built from. */
    static List<ResourceLocation> vanillaSources() {
        return List.of(OFFSET, FACTOR, SLOPED_CHEESE, ENTRANCES, NOODLE);
    }

    private static ResourceLocation vanillaFunction(String name) {
        return ResourceLocation.fromNamespaceAndPath("minecraft", "worldgen/density_function/" + name + ".json");
    }

    /** Generates and writes the files; returns the report. */
    static String run(RegistryAccess access, Map<ResourceLocation, JsonObject> sources, Path resources, Consumer<String> progress) throws IOException {
        Path worldgen = resources.resolve("data").resolve(Terrains.MOD_ID).resolve("worldgen");
        StringBuilder report = new StringBuilder("Terrains worldgen generation (terrain shape and climate)\n");
        report.append("written into ").append(worldgen).append("\n\n");

        // The remaps are measured on the noises as loaded, so new noise files have to be loaded by a second run.
        Registry<NormalNoise.NoiseParameters> noises = access.registryOrThrow(Registries.NOISE);
        boolean erosionCurrent = current(noises, "erosion", TerrainShape.EROSION_FIRST_OCTAVE, TerrainShape.EROSION_AMPLITUDES);
        boolean temperatureCurrent = current(noises, "temperature", TerrainClimate.TEMPERATURE_FIRST_OCTAVE, TerrainClimate.TEMPERATURE_AMPLITUDES);
        if (!erosionCurrent || !temperatureCurrent) {
            if (!erosionCurrent) {
                write(worldgen, "noise/erosion.json", TerrainShape.erosionNoiseParameters());
                report.append("The erosion noise (noise/erosion.json) was missing or out of date and has been written.\n");
            }
            if (!temperatureCurrent) {
                write(worldgen, "noise/temperature.json", TerrainClimate.temperatureNoiseParameters());
                report.append("The temperature noise (noise/temperature.json) was missing or out of date and has been written.\n");
            }
            report.append("Run runTerrainsGenerate once more: the remaps have to be measured on the new noises.\n");
            return report.toString();
        }

        NoiseGeneratorSettings vanillaSettings = access.registryOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        long[] seeds = TerrainsCheck.FIXED_SEEDS;

        progress.accept("sampling erosion");
        DensityFunction newErosionNoise = Densities.decode(access, TerrainShape.erosionNoise().toString());
        Samples erosion = sample(seeds, SAMPLE_RADIUS, 0x5EED_E205_10A1L,
                seed -> RandomState.create(vanillaSettings, access.lookupOrThrow(Registries.NOISE), seed).router().erosion(),
                seed -> Densities.wired(access, vanillaSettings, newErosionNoise, seed));
        TerrainShape.ErosionRemap remap = TerrainShape.erosionRemap(erosion.vanilla(), erosion.fresh());

        report.append(String.format(Locale.ROOT, "Erosion, %d random points per seed within %d blocks of (0, 0), seeds %s%n",
                SAMPLES_PER_SEED, SAMPLE_RADIUS, Arrays.toString(seeds)));
        report.append(String.format(Locale.ROOT, "  vanilla erosion bands: mountains %.1f %%, hills and plateaus %.1f %%, flat %.1f %%%n",
                100 * remap.vanillaMountains(), 100 * remap.vanillaHills(), 100 * remap.vanillaFlat()));
        int[] bands = new int[3];
        for (double value : erosion.fresh()) {
            float mapped = remap.apply(value);
            bands[mapped < TerrainShape.MOUNTAINS_BELOW ? 0 : mapped < TerrainShape.FLAT_FROM ? 1 : 2]++;
        }
        int erosionCount = erosion.fresh().length;
        report.append(String.format(Locale.ROOT, "  Terrains erosion bands after the remap: mountains %.1f %%, hills and plateaus %.1f %%, flat %.1f %%%n",
                100.0 * bands[0] / erosionCount, 100.0 * bands[1] / erosionCount, 100.0 * bands[2] / erosionCount));
        float deepDark = TerrainsBiomeTable.get().deepDarkErosionBelow();
        report.append(String.format(Locale.ROOT, "  deep dark erosion limit: vanilla -0.375 covers %.1f %% of vanilla's points;"
                        + " Terrains %.3f covers %.1f %% (erosion for vanilla's share: %.3f)%n",
                100 * TerrainShape.fractionBelow(erosion.vanilla(), -0.375), deepDark,
                100 * fractionMappedBelow(erosion.fresh(), remap, deepDark),
                remap.apply(TerrainShape.quantile(erosion.fresh(), TerrainShape.fractionBelow(erosion.vanilla(), -0.375)))));
        report.append("  remap points (share of noise values -> noise value -> erosion, derivative):\n");
        double[] quantiles = TerrainShape.remapQuantiles();
        for (int i = 0; i < remap.locations().length; i++) {
            report.append(String.format(Locale.ROOT, "    %6.3f  %9.5f  ->  %9.5f   d %8.4f%n",
                    quantiles[i], remap.locations()[i], remap.values()[i], remap.derivatives()[i]));
        }

        progress.accept("sampling temperature and humidity");
        DensityFunction newTemperatureNoise = Densities.decode(access, TerrainClimate.temperatureNoise().toString());
        DensityFunction newVegetation = Densities.decode(access, TerrainClimate.vegetation().toString());
        Samples temperature = sample(seeds, CLIMATE_SAMPLE_RADIUS, 0x7E39_C11A_7E00L,
                seed -> RandomState.create(vanillaSettings, access.lookupOrThrow(Registries.NOISE), seed).router().temperature(),
                seed -> Densities.wired(access, vanillaSettings, newTemperatureNoise, seed));
        Samples humidity = sample(seeds, CLIMATE_SAMPLE_RADIUS, 0x7E39_C11A_7E01L,
                seed -> RandomState.create(vanillaSettings, access.lookupOrThrow(Registries.NOISE), seed).router().vegetation(),
                seed -> Densities.wired(access, vanillaSettings, newVegetation, seed));
        TerrainClimate.TemperatureRemap temperatureRemap = TerrainClimate.temperatureRemap(temperature.vanilla(), temperature.fresh());
        double[] mappedTemperature = new double[temperature.fresh().length];
        for (int i = 0; i < mappedTemperature.length; i++) {
            mappedTemperature[i] = temperatureRemap.apply(temperature.fresh()[i]);
        }

        report.append(String.format(Locale.ROOT, "%nClimate, %d random points per seed within %d blocks of (0, 0)%n", SAMPLES_PER_SEED, CLIMATE_SAMPLE_RADIUS));
        report.append("  temperature bands (biome table rows): vanilla share -> Terrains share after the remap\n");
        for (TerrainsBiomeTable.Row row : TerrainsBiomeTable.get().rows()) {
            report.append(String.format(Locale.ROOT, "    %-30s %6.2f .. %5.2f   %5.1f %%  ->  %5.1f %%%n", row.name(), row.temperatureMin(), row.temperatureMax(),
                    100 * share(temperature.vanilla(), row.temperatureMin(), row.temperatureMax()),
                    100 * share(sorted(mappedTemperature), row.temperatureMin(), row.temperatureMax())));
        }
        report.append("  humidity bands (biome table columns): vanilla share -> Terrains share (same noise, 2.5 times larger)\n");
        float[] edges = TerrainsBiomeTable.get().humidity();
        for (int j = 0; j + 1 < edges.length; j++) {
            report.append(String.format(Locale.ROOT, "    column %d  %5.2f .. %5.2f   %5.1f %%  ->  %5.1f %%%n", j + 1, edges[j], edges[j + 1],
                    100 * share(humidity.vanilla(), edges[j], edges[j + 1]), 100 * share(humidity.fresh(), edges[j], edges[j + 1])));
        }
        report.append(String.format(Locale.ROOT, "  lush caves (humidity above 0.7): vanilla %.2f %%, Terrains %.2f %%%n",
                100 * share(humidity.vanilla(), 0.7, 2), 100 * share(humidity.fresh(), 0.7, 2)));
        report.append("  temperature remap points (share of noise values -> noise value -> temperature, derivative):\n");
        for (int i = 0; i < temperatureRemap.locations().length; i++) {
            report.append(String.format(Locale.ROOT, "    %6.3f  %9.5f  ->  %9.5f   d %8.4f%n", temperatureRemap.shares()[i],
                    temperatureRemap.locations()[i], temperatureRemap.values()[i], temperatureRemap.derivatives()[i]));
        }

        progress.accept("writing files");
        TerrainShape.Vanilla vanillaFunctions = new TerrainShape.Vanilla(sources.get(OFFSET), sources.get(FACTOR), sources.get(SLOPED_CHEESE),
                sources.get(ENTRANCES), sources.get(NOODLE));
        Map<String, JsonElement> files = new LinkedHashMap<>(TerrainShape.files(vanillaFunctions, remap));
        files.putAll(TerrainClimate.files(temperatureRemap));
        report.append("\nFlat land across the ridges value (river middle -1, plain middle 1; about 50 blocks per 1.0)\n");
        report.append(TerrainShape.flatProfileReport(vanillaFunctions.offset()));

        report.append("\nFiles\n");
        for (Map.Entry<String, JsonElement> file : files.entrySet()) {
            int bytes = write(worldgen, file.getKey(), file.getValue());
            report.append(String.format(Locale.ROOT, "  %-55s %8d bytes%n", file.getKey(), bytes));
        }
        return report.toString();
    }

    private static boolean current(Registry<NormalNoise.NoiseParameters> noises, String name, int firstOctave, double[] amplitudes) {
        NormalNoise.NoiseParameters loaded = noises.get(ResourceKey.create(Registries.NOISE, Terrains.id(name)));
        return loaded != null && loaded.firstOctave() == firstOctave && Arrays.equals(loaded.amplitudes().toDoubleArray(), amplitudes);
    }

    /** Sorted values of a vanilla function and of its replacement at the same random points. */
    private record Samples(double[] vanilla, double[] fresh) {
    }

    private interface PerSeed {
        DensityFunction function(long seed);
    }

    private static Samples sample(long[] seeds, int radius, long salt, PerSeed vanillaFunction, PerSeed freshFunction) {
        double[] vanilla = new double[seeds.length * SAMPLES_PER_SEED];
        double[] fresh = new double[seeds.length * SAMPLES_PER_SEED];
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            DensityFunction vanillaAt = vanillaFunction.function(seed);
            DensityFunction freshAt = freshFunction.function(seed);
            SplittableRandom random = new SplittableRandom(seed ^ salt);
            int[] xs = new int[SAMPLES_PER_SEED];
            int[] zs = new int[SAMPLES_PER_SEED];
            for (int i = 0; i < SAMPLES_PER_SEED; i++) {
                xs[i] = random.nextInt(-radius, radius);
                zs[i] = random.nextInt(-radius, radius);
            }
            int offset = s * SAMPLES_PER_SEED;
            IntStream.range(0, SAMPLES_PER_SEED).parallel().forEach(i -> {
                DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(xs[i], 0, zs[i]);
                vanilla[offset + i] = vanillaAt.compute(point);
                fresh[offset + i] = freshAt.compute(point);
            });
        }
        Arrays.parallelSort(vanilla);
        Arrays.parallelSort(fresh);
        return new Samples(vanilla, fresh);
    }

    private static double[] sorted(double[] values) {
        double[] copy = values.clone();
        Arrays.parallelSort(copy);
        return copy;
    }

    /** Share of sorted values in [from, to). */
    private static double share(double[] sorted, double from, double to) {
        return TerrainShape.fractionBelow(sorted, to) - TerrainShape.fractionBelow(sorted, from);
    }

    private static double fractionMappedBelow(double[] noise, TerrainShape.ErosionRemap remap, double limit) {
        long count = Arrays.stream(noise).parallel().filter(value -> remap.apply(value) < limit).count();
        return (double) count / noise.length;
    }

    private static int write(Path worldgen, String relative, JsonElement json) throws IOException {
        Path path = worldgen.resolve(relative);
        Files.createDirectories(path.getParent());
        String text = GSON.toJson(json) + "\n";
        Files.writeString(path, text, StandardCharsets.UTF_8);
        return text.getBytes(StandardCharsets.UTF_8).length;
    }
}

package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.feature.StrataConfiguration;
import com.mrlacar.terrains.worldgen.feature.StrataFeature;
import com.mrlacar.terrains.worldgen.volcano.VolcanoFeature;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class LandformViews {
    static final int SECTION_MIN_Y = -64;
    static final int SECTION_MAX_Y = 256;
    static final int SECTION_SCALE = 2;
    static final int SECTION_LENGTH = 512;
    private static final int SEA_LINE = 0x4A4A4A;

    private LandformViews() {
    }

    interface Decorator {
        void apply(ProtoChunk chunk);
    }

    static final Decorator NONE = chunk -> {
    };

    static Decorator terrainsFeatures(RegistryAccess access, GeneratorProbe probe, long seed) {
        Registry<ConfiguredFeature<?, ?>> features = access.registryOrThrow(Registries.CONFIGURED_FEATURE);
        StrataConfiguration fjordStrata = strata(features, "fjord_strata");
        StrataConfiguration volcanoStrata = strata(features, "volcano_strata");
        VolcanoField field = VolcanoField.find(probe.random().getOrCreateNoise(VolcanoField.NOISE));
        BiomeSource source = probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        int sea = probe.seaLevel();
        Map<QuartKey, Holder<Biome>> around = new ConcurrentHashMap<>();
        return chunk -> {
            ChunkPos pos = chunk.getPos();
            StrataFeature.NoiseBiomes biomes = (qx, qy, qz) -> QuartPos.toSection(qx) == pos.x && QuartPos.toSection(qz) == pos.z
                    ? chunk.getNoiseBiome(qx, qy, qz)
                    : around.computeIfAbsent(new QuartKey(qx, qy, qz), key -> source.getNoiseBiome(qx, qy, qz, sampler));
            RandomSource random = RandomSource.create(0L);
            StrataFeature.apply(chunk, biomes, seed, fjordStrata, sea, random);
            StrataFeature.apply(chunk, biomes, seed, volcanoStrata, sea, random);
            if (field != null) {
                VolcanoFeature.apply(chunk, field);
            }
        };
    }

    private record QuartKey(int x, int y, int z) {
    }

    private static StrataConfiguration strata(Registry<ConfiguredFeature<?, ?>> features, String name) {
        return (StrataConfiguration) features.getOrThrow(ResourceKey.create(Registries.CONFIGURED_FEATURE, Terrains.id(name))).config();
    }

    private static ProtoChunk make(CarvedChunks maker, Decorator decorator, int chunkX, int chunkZ) {
        ProtoChunk chunk = maker.prepare(chunkX, chunkZ).chunk();
        decorator.apply(chunk);
        return chunk;
    }

    record Relief(int size, int[] relief, int[] biomes, BlockPalette.Seen seen, Map<String, Long> biomeCounts) {
        List<String> biomeLegend(double minShare, int max) {
            long total = this.biomeCounts.values().stream().mapToLong(Long::longValue).sum();
            List<String> lines = new ArrayList<>();
            this.biomeCounts.entrySet().stream()
                    .filter(entry -> entry.getValue() >= minShare * total)
                    .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
                    .limit(max)
                    .forEach(entry -> lines.add(String.format(Locale.ROOT, "%06X|%s", BiomeColors.color(entry.getKey()) & 0xFFFFFF, biomeName(entry.getKey()))));
            return lines;
        }
    }

    static Relief relief(CarvedChunks maker, Decorator decorator, int originX, int originZ, int chunks, int step) {
        int firstX = Math.floorDiv(originX, 16);
        int firstZ = Math.floorDiv(originZ, 16);
        int size = chunks * 16 / step;
        int[] top = new int[size * size];
        int[] color = new int[size * size];
        int[] biome = new int[size * size];
        boolean[] fluid = new boolean[size * size];
        BlockPalette.Seen seen = new BlockPalette.Seen();
        Map<String, Long> biomeCounts = new ConcurrentHashMap<>();
        Parallel.forEachRow(chunks * chunks, index -> {
            int cx = index % chunks;
            int cz = index / chunks;
            ProtoChunk chunk = make(maker, decorator, firstX + cx, firstZ + cz);
            BlockPalette.Seen chunkSeen = new BlockPalette.Seen();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int minY = chunk.getMinBuildHeight();
            for (int z = 0; z < 16; z += step) {
                for (int x = 0; x < 16; x += step) {
                    int blockX = (firstX + cx) * 16 + x;
                    int blockZ = (firstZ + cz) * 16 + z;
                    int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
                    BlockState state = chunk.getBlockState(pos.set(blockX, y, blockZ));
                    while (state.isAir() && y > minY) {
                        state = chunk.getBlockState(pos.set(blockX, --y, blockZ));
                    }
                    int pixel = ((cz * 16 + z) / step) * size + (cx * 16 + x) / step;
                    top[pixel] = y;
                    chunkSeen.add(state);
                    if (state.liquid()) {
                        int floorY = y;
                        BlockState floor = state;
                        while (floor.liquid() && floorY > minY) {
                            floor = chunk.getBlockState(pos.set(blockX, --floorY, blockZ));
                        }
                        color[pixel] = state.is(Blocks.LAVA) ? BlockPalette.color(state) : waterOver(BlockPalette.color(floor), y - floorY);
                        fluid[pixel] = true;
                    } else {
                        color[pixel] = BlockPalette.color(state);
                    }
                    Holder<Biome> holder = chunk.getNoiseBiome(QuartPos.fromBlock(blockX), QuartPos.fromBlock(y), QuartPos.fromBlock(blockZ));
                    String id = GeneratorProbe.biomeName(holder);
                    biome[pixel] = BiomeColors.color(id);
                    biomeCounts.merge(id, 1L, Long::sum);
                }
            }
            synchronized (seen) {
                seen.addAll(chunkSeen);
            }
        }, Parallel.Progress.NONE);
        int[] relief = new int[size * size];
        int[] biomes = new int[size * size];
        for (int pz = 0; pz < size; pz++) {
            for (int px = 0; px < size; px++) {
                int i = pz * size + px;
                double shade = 1;
                if (!fluid[i] && px > 0 && pz > 0) {
                    double drop = (top[i] - top[i - size - 1]) / (double) step;
                    shade = Math.max(0.55, Math.min(1.4, 1 + drop * 0.12));
                }
                relief[i] = MapColors.shade(color[i], shade);
                biomes[i] = MapColors.shade(biome[i], 1 + (shade - 1) * 0.6);
            }
        }
        return new Relief(size, relief, biomes, seen, biomeCounts);
    }

    private static int waterOver(int floor, int depth) {
        int water = MapColors.lerp(0x3C7BE3, 0x0C2257, Math.min(1, depth / 40.0));
        return MapColors.lerp(floor, water, Math.min(1, 0.62 + depth / 14.0));
    }

    record Section(int width, int height, int[] rgb, BlockPalette.Seen seen) {
    }

    static Section section(CarvedChunks maker, Decorator decorator, double centreX, double centreZ, double angle, int length,
                           int minY, int maxY, int scale, int seaLevel) {
        int[] xs = new int[length];
        int[] zs = new int[length];
        Set<Long> needed = new LinkedHashSet<>();
        for (int i = 0; i < length; i++) {
            double t = i - (length - 1) / 2.0;
            xs[i] = (int) Math.floor(centreX + t * Math.cos(angle) + 0.5);
            zs[i] = (int) Math.floor(centreZ + t * Math.sin(angle) + 0.5);
            needed.add(ChunkPos.asLong(xs[i] >> 4, zs[i] >> 4));
        }
        List<Long> keys = new ArrayList<>(needed);
        Map<Long, ProtoChunk> chunks = new ConcurrentHashMap<>();
        Parallel.forEachRow(keys.size(), k -> {
            long key = keys.get(k);
            chunks.put(key, make(maker, decorator, ChunkPos.getX(key), ChunkPos.getZ(key)));
        }, Parallel.Progress.NONE);
        int rows = maxY - minY;
        int width = length * scale;
        int height = rows * scale;
        int[] rgb = new int[width * height];
        BlockPalette.Seen seen = new BlockPalette.Seen();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < length; i++) {
            ProtoChunk chunk = chunks.get(ChunkPos.asLong(xs[i] >> 4, zs[i] >> 4));
            for (int y = minY; y < maxY; y++) {
                BlockState state = chunk.getBlockState(pos.set(xs[i], y, zs[i]));
                seen.add(state);
                int color = BlockPalette.color(state);
                if (state.isAir() && y == seaLevel - 1 && (i / 3) % 2 == 0) {
                    color = SEA_LINE;
                }
                int row = (maxY - 1 - y) * scale;
                for (int dy = 0; dy < scale; dy++) {
                    for (int dx = 0; dx < scale; dx++) {
                        rgb[(row + dy) * width + i * scale + dx] = color;
                    }
                }
            }
        }
        return new Section(width, height, rgb, seen);
    }

    static String biomeName(String id) {
        String path = id.substring(id.indexOf(':') + 1);
        StringBuilder name = new StringBuilder();
        for (String word : path.split("_")) {
            if (!word.isEmpty()) {
                name.append(name.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return name.toString();
    }

    static void writeLines(Path file, List<String> lines) throws IOException {
        Files.writeString(file, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
    }

    static void writePair(Path folder, String name, int width, int height, int[] vanilla, int[] terrains, String caption, List<String> legend) throws IOException {
        Png.write(folder.resolve(name + "-vanilla.png"), width, height, vanilla, 1);
        Png.write(folder.resolve(name + "-terrains.png"), width, height, terrains, 1);
        writeLines(folder.resolve(name + "-labels.txt"), List.of("Before: vanilla 1.20.1 (Default world type)", "After: Terrains (Default world type)", caption));
        writeLines(folder.resolve(name + "-legend.txt"), legend);
    }

    static List<String> blockLegend(String header, BlockPalette.Seen a, BlockPalette.Seen b, long minCount) {
        BlockPalette.Seen both = new BlockPalette.Seen();
        both.addAll(a);
        both.addAll(b);
        List<String> lines = new ArrayList<>();
        lines.add("#" + header);
        lines.addAll(both.legend(minCount, 30));
        return lines;
    }
}

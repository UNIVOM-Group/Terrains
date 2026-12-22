package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

final class ChunkHashes {
    private static final int REACH = 12000;
    private static final int STEP = 160;
    private static final int PER_TARGET = 2;
    private static final int HALF = 24;
    private static final List<ResourceKey<Biome>> TARGETS = List.of(TerrainsBiomes.VOLCANO, TerrainsBiomes.DESERT_CANYON, TerrainsBiomes.OASIS,
            TerrainsBiomes.DESERT_SPIRES, TerrainsBiomes.KARST, TerrainsBiomes.GLACIER, TerrainsBiomes.ATOLL, TerrainsBiomes.TROPICAL_ISLES,
            TerrainsBiomes.ROCKY_ISLES, TerrainsBiomes.ALIEN_CRATER, TerrainsBiomes.IMPACT_ZONE, TerrainsBiomes.HOT_SPRING_MESA, TerrainsBiomes.FJORD,
            TerrainsBiomes.HOODOOS, TerrainsBiomes.PAINTED_HILLS, TerrainsBiomes.GRANITE_VALLEY, Biomes.PLAINS, Biomes.FOREST, Biomes.DESERT);
    private static final Map<BlockState, Long> STATE_CODES = new IdentityHashMap<>();

    private ChunkHashes() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        StringBuilder out = new StringBuilder("Block and biome fingerprints of 3 x 3 finished chunks (features included) at the first places of each landform; bee nests count as air (vanilla places them unseeded).\n\n");
        long all = 17;
        String onlySeed = System.getProperty("terrains.hashes.seed", "");
        for (long seed : seeds) {
            if (!onlySeed.isEmpty() && Long.parseLong(onlySeed) != seed) {
                continue;
            }
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            Decorator decorator = new Decorator(generator, access);
            List<int[]> places = places(probe);
            String only = System.getProperty("terrains.hashes.only", "");
            for (int[] place : places) {
                if (!only.isEmpty() && !TARGETS.get(place[0]).location().getPath().equals(only)) {
                    continue;
                }
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, place[1] - HALF, place[2] - HALF, place[1] + HALF - 1, place[2] + HALF - 1);
                long blocks = blocks(area, place[1] - HALF, place[2] - HALF, probe);
                String dump = System.getProperty("terrains.hashes.dump", "");
                if (!dump.isEmpty()) {
                    dump(area, place[1] - HALF, place[2] - HALF, probe, java.nio.file.Path.of(dump + "-" + seed + "-" + place[1] + "-" + place[2] + ".txt"));
                }
                long biomes = biomes(area, place[1] - HALF, place[2] - HALF, probe);
                all = all * 31 + blocks * 7 + biomes;
                out.append(String.format(Locale.ROOT, "seed %d %-26s at %7d %7d: blocks %016x biomes %016x%n", seed, TARGETS.get(place[0]).location().getPath(),
                        place[1], place[2], blocks, biomes));
            }
            progress.accept("seed " + seed + ": " + places.size() + " places");
        }
        out.append(String.format(Locale.ROOT, "%nall together %016x%n", all));
        return out.toString();
    }

    private static List<int[]> places(GeneratorProbe probe) {
        int[] found = new int[TARGETS.size()];
        List<int[]> places = new ArrayList<>();
        int y = probe.seaLevel() + 8;
        for (int ring = 0; ring * STEP <= REACH; ring++) {
            for (int i = -ring; i <= ring; i++) {
                for (int j = -ring; j <= ring; j++) {
                    if (Math.max(Math.abs(i), Math.abs(j)) != ring) {
                        continue;
                    }
                    int x = i * STEP;
                    int z = j * STEP;
                    Holder<Biome> biome = probe.biome(x, y, z);
                    for (int t = 0; t < TARGETS.size(); t++) {
                        if (found[t] < PER_TARGET && biome.is(TARGETS.get(t))) {
                            found[t]++;
                            places.add(new int[]{t, x, z});
                        }
                    }
                }
            }
        }
        return places;
    }

    private static long code(BlockState state) {
        synchronized (STATE_CODES) {
            return STATE_CODES.computeIfAbsent(state, s -> {
                String text = (s.is(net.minecraft.world.level.block.Blocks.BEE_NEST) || s.is(net.minecraft.world.level.block.Blocks.BEEHIVE) ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : s).toString();
                long h = 1125899906842597L;
                for (int i = 0; i < text.length(); i++) {
                    h = 31 * h + text.charAt(i);
                }
                return h;
            });
        }
    }

    private static long blocks(GeneratedArea area, int minX, int minZ, GeneratorProbe probe) {
        long hash = 1;
        for (int x = minX; x < minX + 2 * HALF; x++) {
            for (int z = minZ; z < minZ + 2 * HALF; z++) {
                for (int y = probe.minY(); y < probe.maxY(); y++) {
                    hash = hash * 1099511628211L + code(area.state(x, y, z));
                }
            }
        }
        return hash;
    }

    private static void dump(GeneratedArea area, int minX, int minZ, GeneratorProbe probe, java.nio.file.Path file) {
        StringBuilder text = new StringBuilder();
        for (int x = minX; x < minX + 2 * HALF; x++) {
            for (int z = minZ; z < minZ + 2 * HALF; z++) {
                for (int y = probe.minY(); y < probe.maxY(); y++) {
                    BlockState state = area.state(x, y, z);
                    if (!state.isAir()) {
                        text.append(x).append(' ').append(y).append(' ').append(z).append(' ').append(state).append('\n');
                    }
                }
            }
        }
        try {
            java.nio.file.Files.writeString(file, text);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static long biomes(GeneratedArea area, int minX, int minZ, GeneratorProbe probe) {
        long hash = 1;
        for (int x = minX; x < minX + 2 * HALF; x += 4) {
            for (int z = minZ; z < minZ + 2 * HALF; z += 4) {
                for (int y = probe.minY(); y < probe.maxY(); y += 4) {
                    Holder<Biome> biome = area.biome(x, y, z);
                    hash = hash * 1099511628211L + biome.unwrapKey().map(key -> (long) key.location().toString().hashCode()).orElse(0L);
                }
            }
        }
        return hash;
    }
}

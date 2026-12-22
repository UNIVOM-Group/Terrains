package com.mrlacar.terrains.tools;

import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.worldgen.ColumnCachedSampler;
import com.mrlacar.terrains.worldgen.caves.CaveLocate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class LocateCheck {
    private static final int RADIUS = 6400;
    private static final int STEP = 32;
    private static final int VERTICAL_STEP = 64;
    private static final int[][] FROM = {{368, 69, -201}, {1295, 80, -214}};
    private static final String[] BIOMES = {"terrains:tuff_caves", "terrains:magma_depths", "terrains:underground_jungle", "terrains:underground_oasis", "terrains:mushroom_caves",
            "terrains:granite_caves", "terrains:fjord", "terrains:volcano", "terrains:hot_spring_mesa", "terrains:karst"};
    private static final String[] RARE_BIOMES = {"terrains:glacier", "terrains:atoll", "terrains:tropical_isles", "terrains:rocky_isles", "terrains:alien_crater", "terrains:impact_zone", "terrains:oasis",
            "terrains:granite_valley", "terrains:lake_shield", "terrains:painted_hills", "terrains:hoodoos"};
    private static final int EXACT_COLUMNS = 4000;

    private LocateCheck() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        StringBuilder out = new StringBuilder();
        out.append("Locate check: the /locate biome search (radius ").append(RADIUS).append(", step ").append(STEP)
                .append(", every ").append(VERTICAL_STEP).append(" blocks up and down) on one thread, as the server thread runs it\n\n");
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        LevelReader level = heightsOnly(heights);
        int failures = 0;
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", terrains, access, seed, heights);
            Exactness exact = exactness(probe, heights, seed);
            out.append(exact.line()).append('\n');
            progress.accept(exact.line());
            if (!exact.same()) {
                failures++;
            }
            int[] plainLevels = Mth.outFromOrigin(70, heights.getMinBuildHeight() + 1, heights.getMaxBuildHeight(), VERTICAL_STEP).toArray();
            ResourceKey<Biome> tuff = key("terrains:tuff_caves");
            int[] caveLevels = CaveLocate.levels(Mth.outFromOrigin(70, heights.getMinBuildHeight() + 1, heights.getMaxBuildHeight(), VERTICAL_STEP),
                    terrains.getBiomeSource().possibleBiomes(), holder -> holder.is(tuff), heights.getMinBuildHeight() + 1, heights.getMaxBuildHeight()).toArray();
            for (int g = 0; g < 3; g++) {
                String label = g == 0 ? "Terrains" : g == 1 ? "Terrains, cave biome target" : "vanilla";
                GeneratorProbe scanned = g == 2 ? GeneratorProbe.create(label, vanilla, access, seed, heights) : GeneratorProbe.create(label, terrains, access, seed, heights);
                int[] levels = g == 1 ? caveLevels : plainLevels;
                long start = System.nanoTime();
                long lookups = fullScan(scanned, levels);
                double seconds = (System.nanoTime() - start) / 1e9;
                String line = String.format(Locale.ROOT, "seed %d %s: a search that finds nothing takes %.1f s (%d heights a column, %d lookups, %.1f us each)",
                        seed, label, seconds, levels.length, lookups, seconds * 1e6 / lookups);
                out.append(line).append('\n');
                progress.accept(line);
            }
            BiomeSource source = probe.generator().getBiomeSource();
            Climate.Sampler sampler = probe.random().sampler();
            List<String> targets = new ArrayList<>(List.of(BIOMES));
            targets.addAll(List.of(RARE_BIOMES));
            for (String biome : targets) {
                boolean rare = targets.indexOf(biome) >= BIOMES.length;
                ResourceKey<Biome> target = key(biome);
                Predicate<Holder<Biome>> predicate = holder -> holder.is(target);
                for (int[] from : FROM) {
                    BlockPos origin = new BlockPos(from[0], from[1], from[2]);
                    long start = System.nanoTime();
                    Pair<BlockPos, Holder<Biome>> found = source.findClosestBiome3d(origin, RADIUS, STEP, VERTICAL_STEP, predicate, sampler, level);
                    double seconds = (System.nanoTime() - start) / 1e9;
                    String line = String.format(Locale.ROOT, "seed %d: /locate biome %s from %s took %.2f s: %s", seed, biome, origin.toShortString(), seconds,
                            found == null ? "not found" : found.getFirst().toShortString() + " (" + (int) Math.sqrt(found.getFirst().distSqr(origin)) + " blocks)");
                    out.append(line).append('\n');
                    progress.accept(line);
                    if (found == null && !rare) {
                        failures++;
                    }
                }
            }
            out.append('\n');
        }
        out.append(failures == 0 ? "PASS" : "FAIL").append("  the cached climate sampler matches the uncached one, and every /locate above finds its biome (rare ones may lie beyond the search radius)\n");
        return out.toString();
    }

    private record Exactness(String line, boolean same) {
    }

    private static Exactness exactness(GeneratorProbe probe, LevelHeightAccessor heights, long seed) {
        Climate.Sampler cached = probe.random().sampler();
        Climate.Sampler plain = ColumnCachedSampler.uncached(probe.random().router(), cached.spawnTarget());
        RandomSource random = RandomSource.create(seed ^ 0x2545F4914F6CDD1DL);
        int lowest = heights.getMinBuildHeight();
        int span = heights.getHeight();
        long points = 0;
        long differ = 0;
        String first = "";
        int previousX = 0;
        int previousZ = 0;
        for (int column = 0; column < EXACT_COLUMNS; column++) {
            boolean revisit = column > 0 && random.nextInt(4) == 0;
            int x = revisit ? previousX : random.nextInt(60000) - 30000;
            int z = revisit ? previousZ : random.nextInt(60000) - 30000;
            if (random.nextInt(3) == 0) {
                x = previousX + random.nextInt(64) - 32;
                z = previousZ + random.nextInt(64) - 32;
            }
            for (int i = 0; i < 8; i++) {
                int y = lowest + random.nextInt(span);
                int qx = QuartPos.fromBlock(x);
                int qy = QuartPos.fromBlock(y);
                int qz = QuartPos.fromBlock(z);
                Climate.TargetPoint a = cached.sample(qx, qy, qz);
                Climate.TargetPoint b = plain.sample(qx, qy, qz);
                points++;
                if (!a.equals(b)) {
                    differ++;
                    if (first.isEmpty()) {
                        first = " (first at " + x + " " + y + " " + z + ": " + a + " vs " + b + ")";
                    }
                }
            }
            previousX = x;
            previousZ = z;
        }
        return new Exactness(String.format(Locale.ROOT, "seed %d: the column-cached climate sampler against the uncached one at %d points: %d differ%s",
                seed, points, differ, first), differ == 0);
    }

    private static ResourceKey<Biome> key(String id) {
        return ResourceKey.create(Registries.BIOME, Objects.requireNonNull(ResourceLocation.tryParse(id)));
    }

    static LevelReader heightsOnly(LevelHeightAccessor heights) {
        return (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[]{LevelReader.class}, (proxy, method, args) -> {
            String name = method.getName();
            if (name.equals("getMinBuildHeight")) {
                return heights.getMinBuildHeight();
            }
            if (name.equals("getMaxBuildHeight")) {
                return heights.getMaxBuildHeight();
            }
            if (name.equals("getHeight")) {
                return heights.getHeight();
            }
            if (name.equals("hashCode")) {
                return System.identityHashCode(proxy);
            }
            if (name.equals("equals")) {
                return proxy == args[0];
            }
            if (name.equals("toString")) {
                return "build heights only";
            }
            throw new UnsupportedOperationException(name);
        });
    }

    private static long fullScan(GeneratorProbe probe, int[] levels) {
        BiomeSource source = probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        long lookups = 0;
        long sink = 0;
        for (BlockPos.MutableBlockPos at : BlockPos.spiralAround(BlockPos.ZERO, RADIUS / STEP, Direction.EAST, Direction.SOUTH)) {
            int qx = QuartPos.fromBlock(at.getX() * STEP);
            int qz = QuartPos.fromBlock(at.getZ() * STEP);
            for (int level : levels) {
                sink += source.getNoiseBiome(qx, QuartPos.fromBlock(level), qz, sampler).hashCode();
                lookups++;
            }
        }
        return sink == 42 ? lookups + 1 : lookups;
    }
}

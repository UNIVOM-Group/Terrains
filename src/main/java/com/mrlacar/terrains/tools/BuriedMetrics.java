package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.volcano.VolcanicGround;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import com.mrlacar.terrains.worldgen.wild.BiomeInFilter;
import com.mrlacar.terrains.worldgen.wild.WildDecoration;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

final class BuriedMetrics {
    private static final int HALF = 48;
    private static final int DEEP = 3;
    private static final double MOST = 0.5;
    private static final int SHOWN = 4;
    private static final BlockPos CENTRE = new BlockPos(0, 70, 0);
    private static final List<BlockPos> ELSEWHERE = List.of(new BlockPos(7000, 70, -7000), new BlockPos(-7000, 70, 7000), new BlockPos(-7000, 70, -7000));
    private static final int PASSES = Integer.getInteger("terrains.buried.passes", 12);
    private static final String ONLY = System.getProperty("terrains.buried.only", "");
    private static final int FOOT = 1600;
    private static final int FOOT_STEP = 16;

    private static final class Sum {
        private final Map<Block, Integer> blocks = new HashMap<>();
        private final Set<String> homes = new TreeSet<>();
        private int chunks;
        private long placed;
        private long buried;

        double share() {
            return this.placed == 0 ? 0 : 1.0 * this.buried / this.placed;
        }
    }

    private static final class Watch implements RegionLevel.Writes {
        private final Long2ObjectOpenHashMap<BlockState> before = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<BlockState> after = new Long2ObjectOpenHashMap<>();

        @Override
        public void wrote(BlockPos pos, BlockState old, BlockState state) {
            this.before.putIfAbsent(pos.asLong(), old);
            this.after.put(pos.asLong(), state);
        }

        void finish(RegionLevel level, String home, Sum sum) {
            boolean any = false;
            for (Long2ObjectMap.Entry<BlockState> entry : this.after.long2ObjectEntrySet()) {
                BlockState old = this.before.get(entry.getLongKey());
                BlockState now = entry.getValue();
                if (old == now || now.isAir()) {
                    continue;
                }
                any = true;
                sum.placed++;
                sum.buried += buried(level.getChunk(BlockPos.of(entry.getLongKey())), BlockPos.of(entry.getLongKey()), old) ? 1 : 0;
                sum.blocks.merge(now.getBlock(), 1, Integer::sum);
            }
            if (any) {
                sum.chunks++;
                sum.homes.add(home);
            }
            clear();
        }

        void clear() {
            this.before.clear();
            this.after.clear();
        }
    }

    private BuriedMetrics() {
    }

    static boolean buried(ChunkAccess chunk, BlockPos pos, BlockState old) {
        return old.blocksMotion() && pos.getY() < chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, pos.getX() & 15, pos.getZ() & 15) - DEEP;
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        LandformChecks checks = new LandformChecks();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        LevelReader level = LocateCheck.heightsOnly(heights);
        List<Holder<PlacedFeature>> features = access.registryOrThrow(Registries.PLACED_FEATURE).getTag(WildDecoration.TAG).orElseThrow().stream().filter(feature -> name(feature).contains(ONLY)).toList();
        Set<Holder<Biome>> possible = generator.getBiomeSource().possibleBiomes();
        List<Holder<Biome>> biomes = features.stream().flatMap(feature -> homes(feature).stream()).distinct().filter(possible::contains).sorted(Comparator.comparing(GeneratorProbe::biomeName)).toList();
        Map<String, Sum> sums = new TreeMap<>();
        Map<String, Sum> more = new TreeMap<>();
        features.forEach(feature -> {
            sums.put(name(feature), new Sum());
            more.put(name(feature), new Sum());
        });
        GeneratorProbe[] probes = new GeneratorProbe[seeds.length];
        CarvedChunks[] carved = new CarvedChunks[seeds.length];
        for (int s = 0; s < seeds.length; s++) {
            probes[s] = GeneratorProbe.create("Terrains", generator, access, seeds[s], heights);
            carved[s] = new CarvedChunks(probes[s], access, seeds[s], heights);
        }
        Survey survey = new Survey(access, level, heights, seeds, probes, carved);
        Holder<Biome> volcano = access.registryOrThrow(Registries.BIOME).getHolderOrThrow(TerrainsBiomes.VOLCANO);
        int areas = survey.run(biomes, CENTRE, 1, sums);
        progress.accept(areas + " areas");
        int again = 0;
        for (int round = 0; round < ELSEWHERE.size(); round++) {
            Set<Holder<Biome>> left = new LinkedHashSet<>();
            for (Holder<PlacedFeature> feature : features) {
                List<Holder<Biome>> all = homes(feature);
                List<Holder<Biome>> homes = all.isEmpty() ? List.of(volcano) : all.stream().filter(possible::contains).toList();
                if (sums.get(name(feature)).placed + more.get(name(feature)).placed == 0 && !homes.isEmpty()) {
                    left.add(homes.get(round % homes.size()));
                }
            }
            again += left.isEmpty() ? 0 : survey.run(List.copyOf(left), ELSEWHERE.get(round), PASSES << round, more);
            progress.accept(again + " more areas");
        }
        List<String> rare = sums.entrySet().stream().filter(entry -> entry.getValue().placed == 0).map(Map.Entry::getKey).toList();
        rare.forEach(name -> sums.put(name, more.get(name)));
        List<Map.Entry<String, Sum>> rows = new ArrayList<>(sums.entrySet());
        rows.sort(Comparator.comparingDouble(row -> -row.getValue().share()));
        List<String> deep = rows.stream().filter(row -> row.getValue().share() > MOST).map(row -> String.format("%s %.0f %%", row.getKey(), 100 * row.getValue().share())).toList();
        checks.check(deep.isEmpty(), "no detail of the wild layer lies mostly under the old ground: %s", deep.isEmpty() ? "yes" : String.join(", ", deep));
        List<String> unseen = new ArrayList<>();
        for (Holder<PlacedFeature> feature : features) {
            if (sums.get(name(feature)).placed > 0) {
                continue;
            }
            List<Holder<Biome>> all = homes(feature);
            int[] forced = survey.force(feature, all.isEmpty() ? volcano : all.stream().filter(possible::contains).findFirst().orElse(volcano));
            checks.info("%s did not come up by chance; put down directly it stands at %d of %d places", name(feature), forced[0], forced[1]);
            if (forced[0] == 0) {
                unseen.add(name(feature));
            }
        }
        unseen.sort(Comparator.naturalOrder());
        checks.check(unseen.isEmpty(), "every detail of the wild layer places blocks: %d of %d%s", rows.size() - unseen.size(), rows.size(), unseen.isEmpty() ? "" : ", none from " + String.join(", ", unseen));
        checks.info("%d areas of %d x %d blocks in %d biomes; not seen there but in %d more areas tried %d times and more: %s", areas, 2 * HALF, 2 * HALF, biomes.size(), again, PASSES, String.join(", ", rare));
        for (Map.Entry<String, Sum> row : rows) {
            Sum sum = row.getValue();
            if (sum.placed > 0) {
                checks.detail("%-38s %7d blocks in %4d chunks, %3.0f %% buried: %s  [%s]", row.getKey(), sum.placed, sum.chunks, 100 * sum.share(), FeatureCensus.top(sum.blocks, SHOWN),
                        String.join(" ", sum.homes));
            }
        }
        return checks.report("Terrains buried details (blocks of the wild layer more than " + DEEP + " blocks under the old ground, in place of solid blocks)", start);
    }

    private record Survey(RegistryAccess access, LevelReader level, LevelHeightAccessor heights, long[] seeds, GeneratorProbe[] probes, CarvedChunks[] carved) {
        int run(List<Holder<Biome>> biomes, BlockPos from, int passes, Map<String, Sum> sums) {
            int areas = 0;
            for (int s = 0; s < this.seeds.length; s++) {
                long seed = this.seeds[s];
                GeneratorProbe probe = this.probes[s];
                FeatureCensus.Place[] places = new FeatureCensus.Place[biomes.size()];
                Parallel.forEachRow(places.length, i -> places[i] = FeatureCensus.find(probe, this.level, biomes.get(i), seed, this.heights, from), Parallel.Progress.NONE);
                for (int i = 0; i < places.length; i++) {
                    if (places[i] == null) {
                        continue;
                    }
                    String home = GeneratorProbe.biomeName(biomes.get(i)).replace("minecraft:", "").replace("terrains:", "");
                    BlockPos at = biomes.get(i).is(TerrainsBiomes.VOLCANO) ? foot(probe, places[i].at()) : places[i].at();
                    int x = at.getX();
                    int z = at.getZ();
                    GeneratedArea.generate(this.carved[s], (region, chunk) -> {
                        for (int pass = 0; pass < passes; pass++) {
                            region.reseed(seed + pass);
                            decorate(region, chunk, probe.generator(), home, sums);
                        }
                    }, this.access, probe, seed, x - HALF, z - HALF, x + HALF - 1, z + HALF - 1);
                    areas++;
                }
            }
            return areas;
        }

        int[] force(Holder<PlacedFeature> feature, Holder<Biome> home) {
            int[] counts = new int[2];
            for (int s = 0; s < this.seeds.length; s++) {
                long seed = this.seeds[s];
                GeneratorProbe probe = this.probes[s];
                List<BlockPos> centres = new ArrayList<>(ELSEWHERE);
                centres.add(CENTRE);
                for (BlockPos from : centres) {
                    FeatureCensus.Place place = FeatureCensus.find(probe, this.level, home, seed, this.heights, from);
                    if (place == null) {
                        continue;
                    }
                    int x = place.at().getX();
                    int z = place.at().getZ();
                    GeneratedArea.generate(this.carved[s], (region, chunk) -> {
                        ChunkPos pos = chunk.getPos();
                        region.center(pos);
                        BlockPos at = new BlockPos(pos.getMiddleBlockX(), region.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, pos.getMiddleBlockX(), pos.getMiddleBlockZ()), pos.getMiddleBlockZ());
                        if (!region.getBiome(at).equals(home)) {
                            return;
                        }
                        counts[1]++;
                        if (feature.value().feature().value().place(region, probe.generator(), RandomSource.create(seed ^ pos.toLong()), at)) {
                            counts[0]++;
                        }
                    }, this.access, probe, seed, x - HALF, z - HALF, x + HALF - 1, z + HALF - 1);
                }
            }
            return counts;
        }
    }

    private static BlockPos foot(GeneratorProbe probe, BlockPos volcano) {
        VolcanoField field = VolcanoField.find(probe.random().getOrCreateNoise(VolcanoField.NOISE));
        for (int away = 0; field != null && away < FOOT; away += FOOT_STEP) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos at = volcano.relative(side, away);
                if (VolcanicGround.covers(field, at.getX(), at.getZ())) {
                    return volcano.relative(side, away + HALF / 2);
                }
            }
        }
        return volcano;
    }

    private static List<Holder<Biome>> homes(Holder<PlacedFeature> feature) {
        return feature.value().placement().stream().filter(BiomeInFilter.class::isInstance).flatMap(filter -> ((BiomeInFilter) filter).biomes().stream()).toList();
    }

    private static void decorate(RegionLevel region, ChunkAccess chunk, ChunkGenerator generator, String home, Map<String, Sum> sums) {
        Watch watch = new Watch();
        region.center(chunk.getPos());
        region.listen(watch);
        WildDecoration.decorate(region, generator, SectionPos.of(chunk.getPos(), region.getMinSection()).origin(), (name, nanos) -> {
            Sum sum = sums.get(name);
            if (sum != null) {
                watch.finish(region, home, sum);
            } else {
                watch.clear();
            }
        });
        region.listen(null);
    }

    private static String name(Holder<PlacedFeature> feature) {
        return feature.unwrapKey().map(key -> key.location().getPath()).orElse("inline");
    }
}

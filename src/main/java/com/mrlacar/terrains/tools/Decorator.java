package com.mrlacar.terrains.tools;

import it.unimi.dsi.fastutil.ints.IntArraySet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.objects.ObjectArraySet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class Decorator implements GeneratedArea.Decoration {
    private final ChunkGenerator generator;
    private final Registry<PlacedFeature> placed;
    private final List<FeatureSorter.StepFeatureData> steps;
    private final Map<String, Integer> failures = new TreeMap<>();
    private final Map<String, Long> timings = new TreeMap<>();
    private boolean timed;
    @Nullable
    private FeatureCensus.Tally tally;

    Decorator(ChunkGenerator generator, RegistryAccess access) {
        this.generator = generator;
        this.placed = access.registryOrThrow(Registries.PLACED_FEATURE);
        this.steps = FeatureSorter.buildFeaturesPerStep(List.copyOf(generator.getBiomeSource().possibleBiomes()),
                biome -> generator.getBiomeGenerationSettings(biome).features(), true);
    }

    void tally(@Nullable FeatureCensus.Tally tally) {
        this.tally = tally;
    }

    synchronized Map<String, Integer> failures() {
        return new TreeMap<>(failures);
    }

    synchronized void timeFeatures(boolean on) {
        timed = on;
        timings.clear();
    }

    synchronized Map<String, Long> timings() {
        return new TreeMap<>(timings);
    }

    @Override
    public void decorate(RegionLevel level, ChunkAccess chunk) {
        ChunkPos pos = chunk.getPos();
        level.center(pos);
        level.listen(tally);
        BlockPos origin = SectionPos.of(pos, level.getMinSection()).origin();
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0L));
        long seed = random.setDecorationSeed(level.getSeed(), origin.getX(), origin.getZ());
        Set<Holder<Biome>> biomes = new ObjectArraySet<>();
        ChunkPos.rangeClosed(pos, 1).forEach(near -> {
            for (LevelChunkSection section : level.getChunk(near.x, near.z).getSections()) {
                section.getBiomes().getAll(biomes::add);
            }
        });
        biomes.retainAll(generator.getBiomeSource().possibleBiomes());
        for (int step = 0; step < steps.size(); step++) {
            FeatureSorter.StepFeatureData data = steps.get(step);
            IntSet indices = new IntArraySet();
            for (Holder<Biome> biome : biomes) {
                List<HolderSet<PlacedFeature>> features = generator.getBiomeGenerationSettings(biome).features();
                if (step < features.size()) {
                    for (Holder<PlacedFeature> feature : features.get(step)) {
                        indices.add(data.indexMapping().applyAsInt(feature.value()));
                    }
                }
            }
            int[] order = indices.toIntArray();
            Arrays.sort(order);
            for (int index : order) {
                PlacedFeature feature = data.features().get(index);
                random.setFeatureSeed(seed, index, step);
                if (tally != null) {
                    tally.begin(placed.getResourceKey(feature).map(key -> key.location().toString()).orElse("inline feature"), chunk);
                }
                long begin = timed ? System.nanoTime() : 0;
                try {
                    feature.placeWithBiomeCheck(level, generator, random, origin);
                    if (timed) {
                        long spent = System.nanoTime() - begin;
                        String name = placed.getResourceKey(feature).map(key -> key.location().toString()).orElse("inline feature");
                        synchronized (this) {
                            timings.merge(name, spent, Long::sum);
                        }
                    }
                } catch (RuntimeException e) {
                    String name = placed.getResourceKey(feature).map(key -> key.location().toString()).orElse("inline feature");
                    synchronized (this) {
                        failures.merge(name, 1, Integer::sum);
                    }
                }
                if (tally != null) {
                    tally.end();
                }
            }
        }
    }
}

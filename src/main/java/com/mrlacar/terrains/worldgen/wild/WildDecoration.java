package com.mrlacar.terrains.worldgen.wild;

import com.mrlacar.terrains.Terrains;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.function.ObjLongConsumer;

public final class WildDecoration {
    public static final TagKey<PlacedFeature> TAG = TagKey.create(Registries.PLACED_FEATURE, Terrains.id("wild"));
    private static final int INDEX_BASE = 0x5717;

    private record Entry(Holder<PlacedFeature> feature, @Nullable HolderSet<Biome> biomes) {
    }

    private static volatile Entry[] known = {};

    private WildDecoration() {
    }

    public static void decorate(WorldGenLevel level, ChunkGenerator generator, BlockPos origin) {
        decorate(level, generator, origin, null);
    }

    public static void decorate(WorldGenLevel level, ChunkGenerator generator, BlockPos origin, @Nullable ObjLongConsumer<String> timing) {
        Optional<HolderSet.Named<PlacedFeature>> features = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).getTag(TAG);
        if (features.isEmpty()) {
            return;
        }
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(RandomSupport.generateUniqueSeed()));
        long seed = random.setDecorationSeed(level.getSeed(), origin.getX(), origin.getZ());
        int step = GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal();
        int index = 0;
        long begin = timing == null ? 0 : System.nanoTime();
        WildColumns.open(level, origin.getX() >> 4, origin.getZ() >> 4);
        if (timing != null) {
            timing.accept("biome survey", System.nanoTime() - begin);
        }
        try {
            for (Entry entry : entries(features.get())) {
                int at = index++;
                if (entry.biomes() != null && !WildColumns.any(entry.biomes())) {
                    continue;
                }
                Holder<PlacedFeature> feature = entry.feature();
                random.setFeatureSeed(seed, INDEX_BASE + at, step);
                long start = timing == null ? 0 : System.nanoTime();
                feature.value().place(level, generator, random, origin);
                if (timing != null) {
                    timing.accept(feature.unwrapKey().map(key -> key.location().getPath()).orElse("inline"), System.nanoTime() - start);
                }
            }
        } finally {
            WildColumns.close();
        }
    }

    private static Entry[] entries(HolderSet<PlacedFeature> features) {
        Entry[] entries = known;
        boolean same = entries.length == features.size();
        for (int i = 0; same && i < entries.length; i++) {
            same = entries[i].feature() == features.get(i);
        }
        if (!same) {
            entries = features.stream().map(feature -> new Entry(feature, biomes(feature.value()))).toArray(Entry[]::new);
            known = entries;
        }
        return entries;
    }

    @Nullable
    private static HolderSet<Biome> biomes(PlacedFeature feature) {
        for (PlacementModifier modifier : feature.placement()) {
            if (modifier instanceof BiomeInFilter filter) {
                return filter.biomes();
            }
        }
        return null;
    }
}

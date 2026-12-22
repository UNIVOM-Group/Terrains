package com.mrlacar.terrains.worldgen;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BiomeLookup {
    private static final int SLOT_BITS = 6;
    private static final long UNKNOWN = -1L;

    private record Layer(long from, long to, Climate.ParameterList<Pair<Climate.ParameterPoint, Holder<Biome>>> entries) {
        private long distance(long depth) {
            return depth < from ? from - depth : Math.max(0L, depth - to);
        }
    }

    private static final class Column {
        private final long[] fitness;
        private final List<Holder<Biome>> biomes;
        private boolean used;
        private long temperature;
        private long humidity;
        private long continentalness;
        private long erosion;
        private long weirdness;

        private Column(int layers) {
            this.fitness = new long[layers];
            this.biomes = new ArrayList<>(Collections.nCopies(layers, null));
        }

        private boolean holds(Climate.TargetPoint target) {
            return used && temperature == target.temperature() && humidity == target.humidity() && continentalness == target.continentalness()
                    && erosion == target.erosion() && weirdness == target.weirdness();
        }

        private void clear(Climate.TargetPoint target) {
            used = true;
            temperature = target.temperature();
            humidity = target.humidity();
            continentalness = target.continentalness();
            erosion = target.erosion();
            weirdness = target.weirdness();
            Arrays.fill(fitness, UNKNOWN);
        }
    }

    private final List<Layer> layers;
    private final ThreadLocal<Column[]> columns;

    public BiomeLookup(Climate.ParameterList<Holder<Biome>> table) {
        Map<Climate.Parameter, List<Pair<Climate.ParameterPoint, Pair<Climate.ParameterPoint, Holder<Biome>>>>> byDepth = new LinkedHashMap<>();
        for (Pair<Climate.ParameterPoint, Holder<Biome>> entry : table.values()) {
            byDepth.computeIfAbsent(entry.getFirst().depth(), depth -> new ArrayList<>()).add(Pair.of(entry.getFirst(), entry));
        }
        this.layers = byDepth.entrySet().stream()
                .map(layer -> new Layer(layer.getKey().min(), layer.getKey().max(), new Climate.ParameterList<>(List.copyOf(layer.getValue()))))
                .toList();
        this.columns = ThreadLocal.withInitial(() -> new Column[1 << SLOT_BITS]);
    }

    public int layers() {
        return layers.size();
    }

    public Holder<Biome> find(Climate.TargetPoint target) {
        Column column = column(target);
        long depth = target.depth();
        int nearest = 0;
        for (int i = 1; i < layers.size(); i++) {
            if (layers.get(i).distance(depth) < layers.get(nearest).distance(depth)) {
                nearest = i;
            }
        }
        long best = Mth.square(layers.get(nearest).distance(depth)) + fitness(column, nearest, target);
        int found = nearest;
        for (int i = 0; i < layers.size(); i++) {
            long apart = Mth.square(layers.get(i).distance(depth));
            if (i != nearest && apart < best) {
                long fitness = apart + fitness(column, i, target);
                if (fitness < best) {
                    best = fitness;
                    found = i;
                }
            }
        }
        return column.biomes.get(found);
    }

    private Column column(Climate.TargetPoint target) {
        long mixed = target.temperature();
        mixed = mixed * 0x9E3779B97F4A7C15L + target.humidity();
        mixed = mixed * 0x9E3779B97F4A7C15L + target.continentalness();
        mixed = mixed * 0x9E3779B97F4A7C15L + target.erosion();
        mixed = (mixed * 0x9E3779B97F4A7C15L + target.weirdness()) * 0x9E3779B97F4A7C15L;
        Column[] slots = columns.get();
        int slot = (int) (mixed >>> (Long.SIZE - SLOT_BITS));
        Column column = slots[slot];
        if (column == null) {
            column = new Column(layers.size());
            slots[slot] = column;
        }
        if (!column.holds(target)) {
            column.clear(target);
        }
        return column;
    }

    private long fitness(Column column, int index, Climate.TargetPoint target) {
        long known = column.fitness[index];
        if (known != UNKNOWN) {
            return known;
        }
        Layer layer = layers.get(index);
        Pair<Climate.ParameterPoint, Holder<Biome>> entry = layer.entries().findValue(new Climate.TargetPoint(target.temperature(), target.humidity(),
                target.continentalness(), target.erosion(), layer.from(), target.weirdness()));
        long fitness = fitness(entry.getFirst(), target);
        column.fitness[index] = fitness;
        column.biomes.set(index, entry.getSecond());
        return fitness;
    }

    private static long fitness(Climate.ParameterPoint point, Climate.TargetPoint target) {
        return Mth.square(point.temperature().distance(target.temperature())) + Mth.square(point.humidity().distance(target.humidity()))
                + Mth.square(point.continentalness().distance(target.continentalness())) + Mth.square(point.erosion().distance(target.erosion()))
                + Mth.square(point.weirdness().distance(target.weirdness())) + Mth.square(point.offset());
    }

    public static long fullFitness(Climate.ParameterPoint point, Climate.TargetPoint target) {
        return fitness(point, target) + Mth.square(point.depth().distance(target.depth()));
    }
}

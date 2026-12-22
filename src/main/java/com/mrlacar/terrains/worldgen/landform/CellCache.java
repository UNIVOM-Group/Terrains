package com.mrlacar.terrains.worldgen.landform;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public final class CellCache<V> {
    private final int limit;
    private volatile Map<Long, V> young = new ConcurrentHashMap<>();
    private volatile Map<Long, V> old = new ConcurrentHashMap<>();

    public CellCache(int limit) {
        this.limit = limit;
    }

    public V get(Long key, Supplier<V> compute) {
        Map<Long, V> young = this.young;
        V value = young.get(key);
        if (value != null) {
            return value;
        }
        value = this.old.get(key);
        if (value == null) {
            value = compute.get();
        }
        young.put(key, value);
        if (young.size() >= this.limit) {
            age(young);
        }
        return value;
    }

    private synchronized void age(Map<Long, V> full) {
        if (this.young == full) {
            this.old = full;
            this.young = new ConcurrentHashMap<>();
        }
    }
}

package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.speed.FastOldChunks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;

final class OldChunkCheck {
    private static final int[][] REGIONS = {{0, 0}, {1, 0}, {2, 0}, {-1, -1}, {0, 1}};

    private OldChunkCheck() {
    }

    static String run(Path folder) throws Exception {
        Constructor<IOWorker> make = IOWorker.class.getDeclaredConstructor(Path.class, boolean.class, String.class);
        make.setAccessible(true);
        Method scan = IOWorker.class.getDeclaredMethod("createOldDataForRegion", int.class, int.class);
        scan.setAccessible(true);
        IOWorker vanilla = make.newInstance(folder.resolve("vanilla"), false, "terrains-vanilla");
        IOWorker fast = make.newInstance(folder.resolve("fast"), false, "terrains-fast");
        ((FastOldChunks) fast).terrains$useFastOldChunkCheck();
        List<IOWorker> both = List.of(vanilla, fast);
        StringBuilder out = new StringBuilder("Old-chunk check: vanilla region scan against the fast one on identical storage.\n");
        SplittableRandom random = new SplittableRandom(42);
        List<Object[]> stored = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            stored.add(new Object[]{new ChunkPos(random.nextInt(0, 32), random.nextInt(0, 32)), random.nextInt(4), random.nextLong()});
        }
        for (int i = 0; i < 60; i++) {
            stored.add(new Object[]{new ChunkPos(random.nextInt(-32, 0), random.nextInt(-32, 0)), random.nextInt(4), random.nextLong()});
        }
        for (IOWorker worker : both) {
            for (Object[] entry : stored) {
                worker.store((ChunkPos) entry[0], chunk((int) entry[1], (long) entry[2]));
            }
            worker.synchronize(true).join();
        }
        List<Object[]> pending = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            pending.add(new Object[]{new ChunkPos(32 + random.nextInt(32), random.nextInt(32)), random.nextInt(4)});
            pending.add(new Object[]{new ChunkPos(random.nextInt(32), random.nextInt(32)), random.nextInt(4)});
            pending.add(new Object[]{new ChunkPos(random.nextInt(32), 32 + random.nextInt(32)), random.nextInt(4)});
        }
        pending.add(new Object[]{new ChunkPos(5, 5), -1});
        long seed = random.nextLong();
        int same = 0;
        for (int[] region : REGIONS) {
            BitSet[] found = new BitSet[2];
            for (int w = 0; w < 2; w++) {
                IOWorker worker = both.get(w);
                SplittableRandom fill = new SplittableRandom(seed);
                for (Object[] entry : pending) {
                    int kind = (int) entry[1];
                    worker.store((ChunkPos) entry[0], kind < 0 ? null : chunk(kind, fill.nextLong()));
                }
                @SuppressWarnings("unchecked")
                CompletableFuture<BitSet> result = (CompletableFuture<BitSet>) scan.invoke(worker, region[0], region[1]);
                found[w] = result.join();
            }
            boolean equal = found[0].equals(found[1]);
            same += equal ? 1 : 0;
            out.append(String.format(Locale.ROOT, "region %3d %3d: vanilla %4d old chunks, fast %4d, %s%n", region[0], region[1], found[0].cardinality(), found[1].cardinality(),
                    equal ? "identical" : "DIFFERENT"));
        }
        out.append(String.format(Locale.ROOT, "%d of %d regions identical; region files: vanilla %s, fast %s%n", same, REGIONS.length,
                list(folder.resolve("vanilla")), list(folder.resolve("fast"))));
        vanilla.close();
        fast.close();
        return out.toString();
    }

    private static String list(Path folder) throws java.io.IOException {
        try (var files = java.nio.file.Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList().toString();
        }
    }

    private static CompoundTag chunk(int kind, long filler) {
        CompoundTag tag = new CompoundTag();
        switch (kind) {
            case 0 -> tag.putInt("DataVersion", 3465);
            case 1 -> tag.putInt("DataVersion", 3120);
            case 2 -> {
                tag.putInt("DataVersion", 3465);
                CompoundTag blending = new CompoundTag();
                blending.putInt("min_section", -4);
                tag.put("blending_data", blending);
            }
            default -> tag.putString("Status", "minecraft:full");
        }
        tag.putString("Status", "minecraft:full");
        ListTag sections = new ListTag();
        SplittableRandom random = new SplittableRandom(filler);
        for (int s = 0; s < 6; s++) {
            CompoundTag section = new CompoundTag();
            long[] data = new long[256];
            for (int i = 0; i < data.length; i++) {
                data[i] = random.nextLong();
            }
            section.put("data", new LongArrayTag(data));
            sections.add(section);
        }
        tag.put("sections", sections);
        return tag;
    }
}

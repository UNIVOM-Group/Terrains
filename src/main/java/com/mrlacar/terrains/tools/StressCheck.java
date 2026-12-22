package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.Terrains;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.File;
import java.lang.management.LockInfo;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

final class StressCheck {
    private static final int SQUARE = 10;
    private static final int SPREAD = 400_000;
    private static final int FAR_SPOTS = 6;
    private static final int SAMPLE_REACH = 2048;
    private static final long STALL_SECONDS = 90;
    private static final int[][] NEAR_SPOTS = {{-737, -429}, {-654, -585}, {-640, 595}, {0, 0}};
    private static final Path DEV_SAVES = Path.of("..", "saves");

    private record Outcome(String text, boolean stuck) {
    }

    private StressCheck() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        StringBuilder out = new StringBuilder();
        out.append("Stress check: worker threads generate chunks (biomes, noise, surface, carvers, then features) at once, as after a teleport,\n");
        out.append("while sampler threads read columns and biomes the way the /terrains map command and /locate do. A watchdog looks for\n");
        out.append("deadlocked threads and for stalls (no chunk finished for " + STALL_SECONDS + " s) and dumps the threads when it finds one.\n\n");
        List<Long> all = new ArrayList<>();
        devSeed(out).ifPresent(all::add);
        for (long seed : seeds) {
            if (!all.contains(seed)) {
                all.add(seed);
            }
        }
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        boolean stuck = false;
        for (long seed : all) {
            Outcome outcome = stress(access, generator, heights, seed, progress);
            out.append(outcome.text());
            if (outcome.stuck()) {
                stuck = true;
                break;
            }
        }
        out.append("\nTargets\n");
        out.append("  ").append(stuck ? "FAIL" : "PASS").append("  no deadlock, stall or failed task while many threads generate and sample at once\n");
        return out.toString();
    }

    private static Optional<Long> devSeed(StringBuilder out) {
        File[] saves = DEV_SAVES.toFile().listFiles();
        if (saves == null) {
            return Optional.empty();
        }
        for (File save : saves) {
            File level = new File(save, "level.dat");
            if (!level.isFile()) {
                continue;
            }
            try {
                CompoundTag root = NbtIo.readCompressed(level);
                CompoundTag data = root.getCompound("Data");
                long seed = data.getCompound("WorldGenSettings").getLong("seed");
                out.append(String.format(Locale.ROOT, "dev save '%s': seed %d (stress tested first, around the places of its log)%n", save.getName(), seed));
                return Optional.of(seed);
            } catch (Exception e) {
                out.append("dev save '").append(save.getName()).append("': cannot read its seed (").append(e).append(")\n");
            }
        }
        return Optional.empty();
    }

    private static Outcome stress(RegistryAccess access, ChunkGenerator generator, LevelHeightAccessor heights, long seed, Consumer<String> progress) {
        long start = System.nanoTime();
        GeneratorProbe probe = GeneratorProbe.create("Terrains Default", generator, access, seed, heights);
        CarvedChunks chunks = new CarvedChunks(probe, access, seed, heights);
        Decorator decorator = new Decorator(generator, access);
        List<int[]> spots = new ArrayList<>();
        Collections.addAll(spots, NEAR_SPOTS);
        SplittableRandom random = new SplittableRandom(seed ^ 0x57E5_5000L);
        for (int i = 0; i < FAR_SPOTS; i++) {
            spots.add(new int[]{random.nextInt(-SPREAD, SPREAD), random.nextInt(-SPREAD, SPREAD)});
        }
        int threads = Math.max(2, Runtime.getRuntime().availableProcessors() - 1);
        int samplerThreads = Math.max(1, threads / 4);
        ExecutorService workers = Executors.newFixedThreadPool(threads, daemon("Stress worker"));
        ExecutorService samplers = Executors.newFixedThreadPool(samplerThreads, daemon("Stress sampler"));
        List<Map<Long, ProtoChunk>> regions = new ArrayList<>();
        List<long[]> tasks = new ArrayList<>();
        for (int s = 0; s < spots.size(); s++) {
            regions.add(new ConcurrentHashMap<>());
            int centreX = Math.floorDiv(spots.get(s)[0], 16);
            int centreZ = Math.floorDiv(spots.get(s)[1], 16);
            for (int dz = -1; dz <= SQUARE; dz++) {
                for (int dx = -1; dx <= SQUARE; dx++) {
                    tasks.add(new long[]{s, centreX - SQUARE / 2 + dx, centreZ - SQUARE / 2 + dz});
                }
            }
        }
        Collections.shuffle(tasks, new Random(seed));
        AtomicLong done = new AtomicLong();
        AtomicLong slowest = new AtomicLong();
        AtomicLong slowestWhere = new AtomicLong();
        AtomicLong samples = new AtomicLong();
        AtomicBoolean finished = new AtomicBoolean();
        AtomicInteger samplerFailures = new AtomicInteger();
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "seed %d: %d spots (%d near spawn and the dev log's places, %d far and cold), %d x %d chunks each plus a ring;"
                + " %d worker threads, %d sampler threads%n", seed, spots.size(), NEAR_SPOTS.length, FAR_SPOTS, SQUARE, SQUARE, threads, samplerThreads));
        for (int s = 0; s < samplerThreads; s++) {
            int salt = s;
            samplers.submit(() -> {
                SplittableRandom local = new SplittableRandom(seed ^ salt * 0x9E37_79B9L);
                while (!finished.get()) {
                    int[] spot = spots.get(local.nextInt(spots.size()));
                    int x = spot[0] + local.nextInt(-SAMPLE_REACH, SAMPLE_REACH);
                    int z = spot[1] + local.nextInt(-SAMPLE_REACH, SAMPLE_REACH);
                    try {
                        probe.surface(x, z);
                        probe.biome(x, 0, z);
                        probe.biome(x, 64, z);
                        probe.biome(x, 320, z);
                    } catch (RuntimeException e) {
                        if (samplerFailures.getAndIncrement() == 0) {
                            Terrains.LOGGER.error("[Terrains stress] sampler failed at {} {}", x, z, e);
                        }
                    }
                    samples.incrementAndGet();
                }
            });
        }
        List<Future<?>> generation = new ArrayList<>();
        for (long[] task : tasks) {
            int spot = (int) task[0];
            int chunkX = (int) task[1];
            int chunkZ = (int) task[2];
            generation.add(workers.submit(() -> {
                long begin = System.nanoTime();
                CarvedChunks.Chunk chunk = chunks.prepare(chunkX, chunkZ);
                chunks.carve(chunk, chunks.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
                ProtoChunk target = chunk.chunk();
                target.setStatus(ChunkStatus.CARVERS);
                Heightmap.primeHeightmaps(target, ChunkStatus.POST_FEATURES);
                regions.get(spot).put(ChunkPos.asLong(chunkX, chunkZ), target);
                long spent = System.nanoTime() - begin;
                if (spent > slowest.get()) {
                    slowest.set(spent);
                    slowestWhere.set(ChunkPos.asLong(chunkX, chunkZ));
                }
                done.incrementAndGet();
            }));
        }
        String problem = watch(generation, done, "chunk generation (" + tasks.size() + " chunks)", progress);
        long generated = System.nanoTime();
        int decorated = 0;
        if (problem == null) {
            for (int colour = 0; colour < 9 && problem == null; colour++) {
                List<Future<?>> batch = new ArrayList<>();
                for (int s = 0; s < spots.size(); s++) {
                    Map<Long, ProtoChunk> region = regions.get(s);
                    int centreX = Math.floorDiv(spots.get(s)[0], 16);
                    int centreZ = Math.floorDiv(spots.get(s)[1], 16);
                    for (int dz = 0; dz < SQUARE; dz++) {
                        for (int dx = 0; dx < SQUARE; dx++) {
                            int chunkX = centreX - SQUARE / 2 + dx;
                            int chunkZ = centreZ - SQUARE / 2 + dz;
                            if (Math.floorMod(chunkX, 3) + 3 * Math.floorMod(chunkZ, 3) != colour) {
                                continue;
                            }
                            batch.add(workers.submit(() -> {
                                RegionLevel level = new RegionLevel(region, access, generator, probe.random(), seed);
                                decorator.decorate(level, region.get(ChunkPos.asLong(chunkX, chunkZ)));
                                done.incrementAndGet();
                            }));
                            decorated++;
                        }
                    }
                }
                problem = watch(batch, done, "features, colour " + colour, progress);
            }
        }
        finished.set(true);
        long end = System.nanoTime();
        if (problem == null) {
            workers.shutdown();
            samplers.shutdown();
        }
        ChunkPos where = new ChunkPos(slowestWhere.get());
        text.append(String.format(Locale.ROOT, "  generated %d chunks in %.1f s (%.1f ms per chunk per thread), slowest chunk %.0f ms at chunk %d %d;"
                        + " features on %d chunks in %.1f s; %,d sampler reads%n", tasks.size(), (generated - start) / 1e9,
                (generated - start) / 1e6 * threads / Math.max(1, tasks.size()), slowest.get() / 1e6, where.x, where.z, decorated, (end - generated) / 1e9,
                samples.get()));
        Map<String, Integer> failures = decorator.failures();
        if (!failures.isEmpty()) {
            text.append("  feature failures: ").append(failures).append('\n');
        }
        if (samplerFailures.get() > 0) {
            text.append("  sampler failures: ").append(samplerFailures.get()).append(" (first one in the log)\n");
        }
        if (problem != null) {
            text.append(problem);
            progress.accept("stuck: " + problem.lines().findFirst().orElse(""));
        } else {
            progress.accept(String.format(Locale.ROOT, "seed %d fine (%.0f s)", seed, (end - start) / 1e9));
        }
        return new Outcome(text.toString(), problem != null);
    }

    private static String watch(List<Future<?>> futures, AtomicLong done, String stage, Consumer<String> progress) {
        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        long lastDone = -1;
        long lastChange = System.nanoTime();
        long lastReport = System.nanoTime();
        while (true) {
            boolean all = true;
            for (Future<?> future : futures) {
                if (!future.isDone()) {
                    all = false;
                    break;
                }
            }
            if (all) {
                for (Future<?> future : futures) {
                    try {
                        future.get();
                    } catch (ExecutionException e) {
                        Terrains.LOGGER.error("[Terrains stress] task failed during {}", stage, e.getCause());
                        return "  FAILED TASK during " + stage + ": " + e.getCause() + "\n" + stack(e.getCause());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return "  interrupted during " + stage + "\n";
                    }
                }
                return null;
            }
            long[] deadlocked = bean.findDeadlockedThreads();
            if (deadlocked != null) {
                return "  DEADLOCK during " + stage + ":\n" + dump(bean.getThreadInfo(deadlocked, true, true), null);
            }
            long now = done.get();
            if (now != lastDone) {
                lastDone = now;
                lastChange = System.nanoTime();
            } else if (System.nanoTime() - lastChange > STALL_SECONDS * 1_000_000_000L) {
                return "  STALL during " + stage + ": no task finished for " + STALL_SECONDS + " s:\n" + dump(bean.dumpAllThreads(true, true), "Stress");
            }
            if (System.nanoTime() - lastReport > 30_000_000_000L) {
                lastReport = System.nanoTime();
                progress.accept(stage + ": " + now + " tasks done");
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "  interrupted during " + stage + "\n";
            }
        }
    }

    private static String dump(ThreadInfo[] infos, String prefix) {
        StringBuilder out = new StringBuilder();
        for (ThreadInfo info : infos) {
            if (info == null || prefix != null && !info.getThreadName().startsWith(prefix)) {
                continue;
            }
            out.append(String.format(Locale.ROOT, "    \"%s\" %s", info.getThreadName(), info.getThreadState()));
            if (info.getLockName() != null) {
                out.append(" waiting for ").append(info.getLockName());
                if (info.getLockOwnerName() != null) {
                    out.append(" held by \"").append(info.getLockOwnerName()).append('"');
                }
            }
            out.append('\n');
            StackTraceElement[] stack = info.getStackTrace();
            MonitorInfo[] monitors = info.getLockedMonitors();
            for (int depth = 0; depth < stack.length; depth++) {
                out.append("      at ").append(stack[depth]).append('\n');
                for (MonitorInfo monitor : monitors) {
                    if (monitor.getLockedStackDepth() == depth) {
                        out.append("        - locked ").append(monitor).append('\n');
                    }
                }
            }
            for (LockInfo lock : info.getLockedSynchronizers()) {
                out.append("      holds ").append(lock).append('\n');
            }
        }
        return out.toString();
    }

    private static String stack(Throwable error) {
        StringBuilder out = new StringBuilder();
        for (Throwable t = error; t != null; t = t.getCause()) {
            out.append("    ").append(t).append('\n');
            for (StackTraceElement element : t.getStackTrace()) {
                out.append("      at ").append(element).append('\n');
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return out.toString();
    }

    private static ThreadFactory daemon(String name) {
        AtomicInteger count = new AtomicInteger();
        return job -> {
            Thread thread = new Thread(job, name + " " + count.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}

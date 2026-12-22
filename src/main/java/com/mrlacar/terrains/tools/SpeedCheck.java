package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.speed.ChunkSpeed;
import com.sun.management.ThreadMXBean;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Unit;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class SpeedCheck {
    private static final int RADIUS = 11;
    private static final int TICKING = 441;
    private static final int INNER = 9;
    private static final int DETAIL = 2;
    private static final int SPREAD = 100_000;
    private static final long LIMIT_SECONDS = 100;
    private static final String[] GROUPS = {"workers", "server thread", "other"};
    private static final double FRAME_MS = 4;

    private SpeedCheck() {
    }

    private record Snapshot(long time, Map<Long, Long> cpu, Map<Long, Long> bytes, Map<Long, String> names, long gcMillis, long gcCount) {
    }

    private record Place(double seconds, double[] cpuSeconds, double[] megabytes, long gcMillis, long gcCount, double worstTick, double meanTick, double[] frames) {
    }

    private static final class Result {
        String variant;
        double spawnSeconds;
        final List<Place> places = new ArrayList<>();
        final Map<Long, Long> carved = new ConcurrentHashMap<>();
        final Map<Long, Long> full = new HashMap<>();
        final Map<Long, int[]> detail = new HashMap<>();
        double[] idleFrames;
    }

    static String run(Path folder, long seed, Consumer<String> progress) throws Exception {
        String[] variants = System.getProperty("terrains.speed", "base,fast").split(",");
        int places = Integer.getInteger("terrains.speed.places", 3);
        boolean hashes = Boolean.getBoolean("terrains.speed.hash");
        boolean frames = Boolean.getBoolean("terrains.speed.frames");
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "Speed check, seed %d: a real game server (chunk map, light engine, main thread) fills %d fresh places of %d ticking chunks each,%n"
                + "as after a teleport. %d logical processors, heap %d MB.%n%n", seed, places, TICKING, Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() >> 20));
        FrameProbe probe = frames ? new FrameProbe() : null;
        List<Result> results = new ArrayList<>();
        for (String variant : variants) {
            results.add(measure(folder, seed, variant.trim(), places, hashes, probe, progress));
        }
        if (probe != null) {
            probe.finish();
        }
        for (Result result : results) {
            describe(out, result);
        }
        compare(out, results);
        return out.toString();
    }

    private static void apply(String variant) {
        ChunkSpeed.fastOldChunkCheck = variant.contains("fast") || variant.contains("oldcheck");
        ChunkSpeed.parallelSurface = variant.contains("fast") || variant.contains("ground");
    }

    private static Result measure(Path folder, long seed, String variant, int places, boolean hashes, FrameProbe probe, Consumer<String> progress) throws Exception {
        Result result = new Result();
        result.variant = variant;
        apply(variant);
        ChunkSpeed.carvedProbe = hashes ? chunk -> result.carved.put(chunk.getPos().toLong(), hash(chunk)) : null;
        long start = System.nanoTime();
        try {
            java.lang.reflect.Field loot = net.minecraftforge.common.ForgeInternalHandler.class.getDeclaredField("INSTANCE");
            loot.setAccessible(true);
            if (loot.get(null) == null) {
                loot.set(null, new net.minecraftforge.common.loot.LootModifierManager());
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        boolean solidBefore = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState().isSolid();
        int states = 0;
        for (net.minecraft.world.level.block.Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            for (net.minecraft.world.level.block.state.BlockState state : block.getStateDefinition().getPossibleStates()) {
                state.initCache();
                states++;
            }
        }
        progress.accept("block caches: stone solid before " + solidBefore + ", after " + net.minecraft.world.level.block.Blocks.STONE.defaultBlockState().isSolid()
                + "; " + states + " block states, id map " + net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.size());
        SpeedServer server = SpeedServer.start(folder.resolve("world-" + variant.replace('+', '-') + "-" + (System.nanoTime() & 0xFFFF)), seed, variant.contains("vanilla"));
        while (!server.isReady()) {
            if (server.crash != null || (System.nanoTime() - start) / 1e9 > LIMIT_SECONDS) {
                throw new IllegalStateException("the test server did not start", server.crash);
            }
            Thread.sleep(5);
        }
        result.spawnSeconds = (System.nanoTime() - start) / 1e9;
        progress.accept(String.format(Locale.ROOT, "%s: server up with its spawn area after %.1f s", variant, result.spawnSeconds));
        priorities(variant);
        ServerLevel level = server.overworld();
        ServerChunkCache chunks = level.getChunkSource();
        List<ChunkPos> spots = spots(level, seed, places);
        if (!Boolean.getBoolean("terrains.speed.spawn") && !Boolean.getBoolean("terrains.speed.cold")) {
            ChunkPos warm = spots(level, seed ^ 0x77A4L, 1).get(0);
            int base = chunks.getTickingGenerated();
            server.execute(() -> chunks.addRegionTicket(TicketType.START, warm, 7, Unit.INSTANCE));
            long begin = System.nanoTime();
            while (chunks.getTickingGenerated() - base < 169 && (System.nanoTime() - begin) / 1e9 < LIMIT_SECONDS) {
                Thread.sleep(5);
            }
            server.submit(() -> chunks.removeRegionTicket(TicketType.START, warm, 7, Unit.INSTANCE)).get();
            progress.accept(String.format(Locale.ROOT, "%s: warm-up place of 169 chunks in %.1f s", variant, (System.nanoTime() - begin) / 1e9));
        }
        Thread.sleep(1500);
        if (probe != null) {
            probe.restart();
            Thread.sleep(2500);
            result.idleFrames = probe.halt();
        }
        for (ChunkPos spot : spots) {
            int base = chunks.getTickingGenerated();
            int loaded = chunks.getLoadedChunksCount();
            server.clearTicks();
            if (probe != null) {
                probe.restart();
            }
            Snapshot before = snapshot();
            server.execute(() -> chunks.addRegionTicket(TicketType.START, spot, RADIUS, Unit.INSTANCE));
            while (chunks.getTickingGenerated() - base < TICKING) {
                if (server.crash != null || (System.nanoTime() - before.time()) / 1e9 > LIMIT_SECONDS) {
                    throw new IllegalStateException("the place at " + spot + " never finished: " + (chunks.getTickingGenerated() - base) + " of " + TICKING, server.crash);
                }
                Thread.sleep(2);
            }
            Snapshot after = snapshot();
            double[] frameTimes = probe == null ? null : probe.halt();
            result.places.add(place(before, after, server, frameTimes));
            CompletableFuture<Void> hashed = server.submit(() -> {
                if (hashes) {
                    for (int dz = -INNER; dz <= INNER; dz++) {
                        for (int dx = -INNER; dx <= INNER; dx++) {
                            LevelChunk chunk = chunks.getChunkNow(spot.x + dx, spot.z + dz);
                            if (chunk != null) {
                                result.full.put(chunk.getPos().toLong(), hash(chunk));
                                if (Math.abs(dx) <= DETAIL && Math.abs(dz) <= DETAIL) {
                                    result.detail.put(chunk.getPos().toLong(), codes(chunk));
                                }
                            }
                        }
                    }
                }
                chunks.removeRegionTicket(TicketType.START, spot, RADIUS, Unit.INSTANCE);
            });
            hashed.get();
            long wait = System.nanoTime();
            while (chunks.getLoadedChunksCount() > loaded + 40 && (System.nanoTime() - wait) / 1e9 < 8) {
                Thread.sleep(20);
            }
            progress.accept(String.format(Locale.ROOT, "%s: place %d %d in %.2f s", variant, spot.x, spot.z, result.places.get(result.places.size() - 1).seconds()));
        }
        priorities("");
        server.halt(true);
        ChunkSpeed.carvedProbe = null;
        return result;
    }

    private static void priorities(String variant) {
        int priority = variant.contains("low") ? Thread.MIN_PRIORITY : variant.contains("below") ? 3 : Thread.NORM_PRIORITY;
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().startsWith("Worker-Main")) {
                thread.setPriority(priority);
            }
        }
    }

    private static List<ChunkPos> spots(ServerLevel level, long seed, int count) {
        GeneratorProbe probe = GeneratorProbe.forLevel(level);
        SplittableRandom random = new SplittableRandom(seed ^ 0x5EED_5BEEDL);
        List<ChunkPos> spots = new ArrayList<>();
        while (spots.size() < count) {
            int x = random.nextInt(-SPREAD, SPREAD);
            int z = random.nextInt(-SPREAD, SPREAD);
            int dry = 0;
            for (int i = 0; i < 9; i++) {
                if (!probe.surface(x + (i % 3 - 1) * 130, z + (i / 3 - 1) * 130).wet()) {
                    dry++;
                }
            }
            if (dry >= 8) {
                spots.add(new ChunkPos(x >> 4, z >> 4));
            }
        }
        return spots;
    }

    private static int group(String name) {
        return name.startsWith("Worker-Main") ? 0 : name.startsWith("Server thread") ? 1 : 2;
    }

    private static Snapshot snapshot() {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long[] ids = bean.getAllThreadIds();
        long[] cpu = bean.getThreadCpuTime(ids);
        long[] bytes = bean.getThreadAllocatedBytes(ids);
        ThreadInfo[] infos = bean.getThreadInfo(ids);
        Map<Long, Long> times = new HashMap<>();
        Map<Long, Long> allocated = new HashMap<>();
        Map<Long, String> names = new HashMap<>();
        for (int i = 0; i < ids.length; i++) {
            if (infos[i] != null && !infos[i].getThreadName().equals(FrameProbe.NAME)) {
                times.put(ids[i], cpu[i]);
                allocated.put(ids[i], bytes[i]);
                names.put(ids[i], infos[i].getThreadName());
            }
        }
        long millis = 0;
        long count = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            millis += gc.getCollectionTime();
            count += gc.getCollectionCount();
        }
        return new Snapshot(System.nanoTime(), times, allocated, names, millis, count);
    }

    private static Place place(Snapshot before, Snapshot after, SpeedServer server, double[] frames) {
        double[] cpu = new double[GROUPS.length];
        double[] megabytes = new double[GROUPS.length];
        after.names().forEach((id, name) -> {
            int group = group(name);
            cpu[group] += (after.cpu().get(id) - before.cpu().getOrDefault(id, 0L)) / 1e9;
            megabytes[group] += (after.bytes().get(id) - before.bytes().getOrDefault(id, 0L)) / 1048576.0;
        });
        return new Place((after.time() - before.time()) / 1e9, cpu, megabytes, after.gcMillis() - before.gcMillis(), after.gcCount() - before.gcCount(),
                server.worstTick.get() / 1e6, server.tickNanos.get() / 1e6 / Math.max(1, server.ticks.get()), frames);
    }

    private static void describe(StringBuilder out, Result result) {
        out.append(String.format(Locale.ROOT, "%s (server start with spawn area %.1f s)%n", result.variant, result.spawnSeconds));
        double seconds = 0;
        double[] cpu = new double[GROUPS.length];
        double[] megabytes = new double[GROUPS.length];
        List<Double> frames = new ArrayList<>();
        for (Place place : result.places) {
            out.append(String.format(Locale.ROOT, "  place: %6.2f s (%5.1f chunks/s), CPU workers %5.1f s, server thread %4.1f s, other %4.1f s; %5.0f MB allocated; GC %d x, %d ms;"
                            + " ticks mean %.0f ms, worst %.0f ms%n", place.seconds(), TICKING / place.seconds(), place.cpuSeconds()[0], place.cpuSeconds()[1], place.cpuSeconds()[2],
                    Arrays.stream(place.megabytes()).sum(), place.gcCount(), place.gcMillis(), place.meanTick(), place.worstTick()));
            seconds += place.seconds();
            for (int g = 0; g < GROUPS.length; g++) {
                cpu[g] += place.cpuSeconds()[g];
                megabytes[g] += place.megabytes()[g];
            }
            if (place.frames() != null) {
                Arrays.stream(place.frames()).forEach(frames::add);
            }
        }
        int chunks = TICKING * result.places.size();
        double all = Arrays.stream(cpu).sum();
        out.append(String.format(Locale.ROOT, "  together: %.1f chunks/s; %.1f ms CPU per ticking chunk (workers %.1f, server thread %.1f, other %.1f); %.1f busy processors; %.2f MB allocated per chunk%n",
                chunks / seconds, all * 1000 / chunks, cpu[0] * 1000 / chunks, cpu[1] * 1000 / chunks, cpu[2] * 1000 / chunks, all / seconds, Arrays.stream(megabytes).sum() / chunks));
        if (result.idleFrames != null) {
            out.append("  imitated render thread, ").append(frameLine("idle", result.idleFrames)).append("; ")
                    .append(frameLine("while chunks generate", frames.stream().mapToDouble(Double::doubleValue).toArray())).append('\n');
        }
        out.append('\n');
    }

    private static String frameLine(String label, double[] times) {
        double[] sorted = times.clone();
        Arrays.sort(sorted);
        double mean = Arrays.stream(sorted).average().orElse(0);
        double slowest = Arrays.stream(sorted, (int) (sorted.length * 0.99), sorted.length).average().orElse(0);
        return String.format(Locale.ROOT, "%s: %.2f ms a frame (%.0f fps), slowest 1%% %.2f ms (%.0f fps), worst %.0f ms", label, mean, 1000 / mean, slowest, 1000 / slowest,
                sorted.length == 0 ? 0 : sorted[sorted.length - 1]);
    }

    private static void compare(StringBuilder out, List<Result> results) {
        Result first = results.get(0);
        for (int i = 1; i < results.size(); i++) {
            Result other = results.get(i);
            if (first.variant.contains("vanilla") != other.variant.contains("vanilla")) {
                continue;
            }
            double speed = first.places.stream().mapToDouble(Place::seconds).sum() / other.places.stream().mapToDouble(Place::seconds).sum();
            out.append(String.format(Locale.ROOT, "%s against %s: %.2f times as fast", other.variant, first.variant, speed));
            if (!first.carved.isEmpty()) {
                out.append("; after carvers ").append(same(first.carved, other.carved)).append("; finished chunks ").append(same(first.full, other.full));
                out.append(transitions(first.detail, other.detail));
            }
            out.append('\n');
        }
    }

    private static String same(Map<Long, Long> one, Map<Long, Long> two) {
        int common = 0;
        int equal = 0;
        for (Map.Entry<Long, Long> entry : one.entrySet()) {
            Long other = two.get(entry.getKey());
            if (other != null) {
                common++;
                if (other.equals(entry.getValue())) {
                    equal++;
                }
            }
        }
        return equal + " of " + common + " chunks identical";
    }

    private static final Map<BlockState, Integer> STATE_INDEX = new ConcurrentHashMap<>();
    private static final List<BlockState> STATES = new ArrayList<>();

    private static int[] codes(ChunkAccess chunk) {
        LevelChunkSection[] sections = chunk.getSections();
        int[] codes = new int[sections.length * 4096];
        for (int s = 0; s < sections.length; s++) {
            for (int i = 0; i < 4096; i++) {
                codes[s * 4096 + i] = index(sections[s].getBlockState(i & 15, i >> 8, i >> 4 & 15));
            }
        }
        return codes;
    }

    private static int index(BlockState state) {
        return STATE_INDEX.computeIfAbsent(state, s -> {
            synchronized (STATES) {
                STATES.add(s);
                return STATES.size() - 1;
            }
        });
    }

    private static String transitions(Map<Long, int[]> one, Map<Long, int[]> two) {
        Map<Long, Integer> counts = new HashMap<>();
        long blocks = 0;
        long differing = 0;
        int chunks = 0;
        for (Map.Entry<Long, int[]> entry : one.entrySet()) {
            int[] other = two.get(entry.getKey());
            if (other == null) {
                continue;
            }
            chunks++;
            int[] mine = entry.getValue();
            for (int i = 0; i < mine.length; i++) {
                blocks++;
                if (mine[i] != other[i]) {
                    differing++;
                    counts.merge((long) mine[i] << 32 | other[i], 1, Integer::sum);
                }
            }
        }
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "%n    blocks of the %d inner chunks: %d of %d differ (%.4f %%)", chunks, differing, blocks, 100.0 * differing / Math.max(1, blocks)));
        counts.entrySet().stream().sorted(Map.Entry.<Long, Integer>comparingByValue().reversed()).limit(14).forEach(entry -> text.append(String.format(Locale.ROOT,
                "%n      %7d  %s -> %s", entry.getValue(), name((int) (entry.getKey() >> 32)), name((int) (long) entry.getKey()))));
        return text.toString();
    }

    private static String name(int index) {
        synchronized (STATES) {
            return STATES.get(index).toString().replace("Block{minecraft:", "").replace("Block{", "").replace("}", "");
        }
    }

    private static final Map<BlockState, Long> STATE_CODES = new ConcurrentHashMap<>();

    static long hash(ChunkAccess chunk) {
        long hash = 1125899906842597L;
        for (LevelChunkSection section : chunk.getSections()) {
            if (section.hasOnlyAir()) {
                hash = hash * 31 + 7;
                continue;
            }
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        hash = (hash ^ code(state)) * 0x100000001B3L;
                    }
                }
            }
        }
        return hash;
    }

    private static long code(BlockState state) {
        return STATE_CODES.computeIfAbsent(state, s -> {
            String text = (s.is(Blocks.BEE_NEST) || s.is(Blocks.BEEHIVE) ? Blocks.AIR.defaultBlockState() : s).toString();
            long code = 1469598103934665603L;
            for (int i = 0; i < text.length(); i++) {
                code = (code ^ text.charAt(i)) * 0x100000001B3L;
            }
            return code;
        });
    }

    private static final class FrameProbe extends Thread {
        static final String NAME = "Frame probe";
        private final int[] next = new int[1 << 20];
        private final int steps;
        private volatile boolean running;
        private volatile boolean finished;
        private volatile boolean paused = true;
        private double[] times = new double[1 << 16];
        private int count;
        private volatile double sink;

        FrameProbe() {
            super(NAME);
            setDaemon(true);
            SplittableRandom random = new SplittableRandom(11);
            for (int i = 0; i < next.length; i++) {
                next[i] = i;
            }
            for (int i = next.length - 1; i > 0; i--) {
                int j = random.nextInt(i);
                int swap = next[i];
                next[i] = next[j];
                next[j] = swap;
            }
            int trial = 200_000;
            for (int i = 0; i < 200; i++) {
                frame(trial);
            }
            long best = Long.MAX_VALUE;
            for (int i = 0; i < 100; i++) {
                long start = System.nanoTime();
                frame(trial);
                best = Math.min(best, System.nanoTime() - start);
            }
            steps = (int) (trial * FRAME_MS * 1e6 / best);
            start();
        }

        private void frame(int length) {
            int at = 0;
            double value = 1;
            for (int i = 0; i < length; i++) {
                at = (i & 31) == 0 ? next[at] : (at * 1664525 + 1013904223) & 0xFFFF;
                value = value * 0.9999 + (next[at] & 255) * 0.001;
            }
            sink = value;
        }

        void restart() {
            count = 0;
            running = true;
        }

        double[] halt() throws InterruptedException {
            running = false;
            while (!paused) {
                Thread.sleep(1);
            }
            return Arrays.copyOf(times, count);
        }

        void finish() {
            finished = true;
            running = false;
        }

        @Override
        public void run() {
            while (!finished) {
                if (!running) {
                    paused = true;
                    try {
                        Thread.sleep(1);
                    } catch (InterruptedException e) {
                        return;
                    }
                    continue;
                }
                paused = false;
                long start = System.nanoTime();
                frame(steps);
                if (count < times.length) {
                    times[count++] = (System.nanoTime() - start) / 1e6;
                }
            }
        }
    }
}

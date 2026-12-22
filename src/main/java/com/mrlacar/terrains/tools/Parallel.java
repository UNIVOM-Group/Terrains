package com.mrlacar.terrains.tools;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

final class Parallel {
    private static final ThreadLocal<Boolean> GENTLE = new ThreadLocal<>();

    private Parallel() {
    }

    static int threads() {
        int cores = Runtime.getRuntime().availableProcessors();
        return gentle() ? Math.max(1, cores / 4) : Math.max(1, cores - 1);
    }

    static <T> T gently(Callable<T> job) throws Exception {
        GENTLE.set(Boolean.TRUE);
        try {
            return job.call();
        } finally {
            GENTLE.remove();
        }
    }

    private static boolean gentle() {
        return Thread.currentThread() instanceof GentleWorker || GENTLE.get() != null;
    }

    static void forEachRow(int rows, IntConsumer row, Progress progress) {
        if (Thread.currentThread() instanceof GentleWorker) {
            for (int index = 0; index < rows; index++) {
                row.accept(index);
            }
            return;
        }
        AtomicInteger done = new AtomicInteger();
        AtomicInteger lastReported = new AtomicInteger();
        ForkJoinPool pool = gentle() ? new ForkJoinPool(threads(), GentleWorker::new, null, false) : new ForkJoinPool(threads());
        try {
            pool.submit(() -> IntStream.range(0, rows).parallel().forEach(index -> {
                row.accept(index);
                int percent = done.incrementAndGet() * 100 / rows / 10 * 10;
                int previous = lastReported.get();
                if (percent > previous && percent < 100 && lastReported.compareAndSet(previous, percent)) {
                    progress.report(percent);
                }
            })).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(cause);
        } finally {
            pool.shutdown();
        }
    }

    private static final class GentleWorker extends ForkJoinWorkerThread {
        private GentleWorker(ForkJoinPool pool) {
            super(pool);
            setPriority(Thread.MIN_PRIORITY);
        }
    }

    @FunctionalInterface
    interface Progress {
        Progress NONE = percent -> {
        };

        void report(int percent);
    }
}

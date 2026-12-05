package com.mrlacar.terrains.tools;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/** Runs row-by-row sampling work on all but one CPU core, so a running game stays responsive. */
final class Parallel {
    private Parallel() {
    }

    static int threads() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
    }

    /**
     * Calls {@code row} for every index in [0, rows) in parallel and reports whole-percent progress
     * (in steps of 10) through {@code progress}, which may be called from any thread.
     */
    static void forEachRow(int rows, IntConsumer row, Progress progress) {
        AtomicInteger done = new AtomicInteger();
        AtomicInteger lastReported = new AtomicInteger();
        ForkJoinPool pool = new ForkJoinPool(threads());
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

    @FunctionalInterface
    interface Progress {
        Progress NONE = percent -> {
        };

        void report(int percent);
    }
}

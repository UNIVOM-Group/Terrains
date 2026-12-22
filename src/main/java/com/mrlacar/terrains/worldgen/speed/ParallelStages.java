package com.mrlacar.terrains.worldgen.speed;

import com.mrlacar.terrains.worldgen.TerrainsWorldgen;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

public final class ParallelStages {
    private static final ThreadLocal<Boolean> INSIDE = new ThreadLocal<>();

    private ParallelStages() {
    }

    public static boolean wanted(ChunkStatus status, ChunkGenerator generator) {
        return (status == ChunkStatus.SURFACE || status == ChunkStatus.CARVERS) && ChunkSpeed.parallelSurface && INSIDE.get() == null
                && TerrainsWorldgen.isTerrainsGenerator(generator);
    }

    public static <T> CompletableFuture<T> run(ServerLevel level, ChunkGenerator generator, ChunkPos pos, Supplier<CompletableFuture<T>> stage) {
        return CompletableFuture.supplyAsync(() -> inside(level, generator, pos, stage), Util.backgroundExecutor()).thenCompose(Function.identity());
    }

    private static <T> CompletableFuture<T> inside(ServerLevel level, ChunkGenerator generator, ChunkPos pos, Supplier<CompletableFuture<T>> stage) {
        INSIDE.set(Boolean.TRUE);
        try {
            return stage.get();
        } catch (Exception exception) {
            CrashReport report = CrashReport.forThrowable(exception, "Exception generating new chunk");
            CrashReportCategory category = report.addCategory("Chunk to be generated");
            category.setDetail("Location", String.format(Locale.ROOT, "%d,%d", pos.x, pos.z));
            category.setDetail("Position hash", ChunkPos.asLong(pos.x, pos.z));
            category.setDetail("Generator", generator);
            ((TerrainsChunkMap) level.getChunkSource().chunkMap).terrains$mainThread().execute(() -> {
                throw new ReportedException(report);
            });
            throw new ReportedException(report);
        } finally {
            INSIDE.remove();
        }
    }
}

package com.mrlacar.terrains.mixin;

import com.mojang.datafixers.util.Either;
import com.mrlacar.terrains.worldgen.speed.ChunkSpeed;
import com.mrlacar.terrains.worldgen.speed.FastOldChunks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

@Mixin(IOWorker.class)
public abstract class IOWorkerMixin implements FastOldChunks {
    @Unique
    private static final int TERRAINS$SIDE = 32;

    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    @Final
    private RegionFileStorage storage;

    @Shadow
    @Final
    private Map<ChunkPos, Object> pendingWrites;

    @Unique
    private volatile boolean terrains$fastOldChunks;

    @Shadow
    protected abstract <T> CompletableFuture<T> submitTask(Supplier<Either<T, Exception>> task);

    @Shadow
    protected abstract boolean isOldChunk(CompoundTag tag);

    @Override
    public void terrains$useFastOldChunkCheck() {
        this.terrains$fastOldChunks = true;
    }

    @Inject(method = "createOldDataForRegion", at = @At("HEAD"), cancellable = true)
    private void terrains$scanRegion(int regionX, int regionZ, CallbackInfoReturnable<CompletableFuture<BitSet>> cir) {
        if (this.terrains$fastOldChunks && ChunkSpeed.fastOldChunkCheck) {
            cir.setReturnValue(this.terrains$scan(regionX, regionZ));
        }
    }

    @Unique
    private CompletableFuture<BitSet> terrains$scan(int regionX, int regionZ) {
        ChunkPos first = ChunkPos.minFromRegion(regionX, regionZ);
        Path file = ((RegionFileStorageAccessor) (Object) this.storage).terrains$folder().resolve("r." + regionX + "." + regionZ + ".mca");
        return this.<Optional<BitSet>>submitTask(() -> Either.left(Files.exists(file) ? Optional.empty() : Optional.of(this.terrains$rows(first, 0, TERRAINS$SIDE, false))))
                .thenCompose(known -> known.map(CompletableFuture::completedFuture).orElseGet(() -> this.terrains$stored(first, new BitSet(), 0)));
    }

    @Unique
    private CompletableFuture<BitSet> terrains$stored(ChunkPos first, BitSet old, int row) {
        if (row == TERRAINS$SIDE) {
            return CompletableFuture.completedFuture(old);
        }
        return this.<BitSet>submitTask(() -> Either.left(this.terrains$rows(first, row, row + 1, true))).thenCompose(found -> {
            old.or(found);
            return this.terrains$stored(first, old, row + 1);
        });
    }

    @Unique
    private BitSet terrains$rows(ChunkPos first, int fromZ, int toZ, boolean stored) {
        BitSet old = new BitSet();
        for (int z = fromZ; z < toZ; z++) {
            for (int x = 0; x < TERRAINS$SIDE; x++) {
                if (this.terrains$old(new ChunkPos(first.x + x, first.z + z), stored)) {
                    old.set(z * TERRAINS$SIDE + x);
                }
            }
        }
        return old;
    }

    @Unique
    private boolean terrains$old(ChunkPos pos, boolean stored) {
        Object pending = this.pendingWrites.get(pos);
        if (pending == null && !stored) {
            return false;
        }
        CollectFields fields = new CollectFields(new FieldSelector(IntTag.TYPE, "DataVersion"), new FieldSelector(CompoundTag.TYPE, "blending_data"));
        try {
            if (pending != null) {
                CompoundTag data = ((PendingStoreAccessor) pending).terrains$data();
                if (data != null) {
                    data.acceptAsRoot(fields);
                }
            } else {
                this.storage.scanChunk(pos, fields);
            }
        } catch (Exception exception) {
            LOGGER.warn("Failed to scan chunk {}", pos, exception);
            return false;
        }
        return fields.getResult() instanceof CompoundTag tag && this.isOldChunk(tag);
    }
}

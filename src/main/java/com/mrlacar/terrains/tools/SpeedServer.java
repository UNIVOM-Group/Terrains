package com.mrlacar.terrains.tools;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Lifecycle;
import net.minecraft.SystemReport;
import net.minecraft.Util;
import net.minecraft.commands.Commands;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.players.PlayerList;
import com.mojang.authlib.yggdrasil.ServicesKeySet;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraftforge.resource.ResourcePackLoader;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.net.Proxy;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

final class SpeedServer extends MinecraftServer {
    private static final Services NO_SERVICES = new Services(null, ServicesKeySet.EMPTY, null, null);

    final AtomicLong worstTick = new AtomicLong();
    final AtomicLong tickNanos = new AtomicLong();
    final AtomicLong ticks = new AtomicLong();
    volatile Throwable crash;

    private SpeedServer(Thread thread, LevelStorageSource.LevelStorageAccess storage, PackRepository packs, WorldStem stem) {
        super(thread, storage, packs, stem, Proxy.NO_PROXY, DataFixers.getDataFixer(), NO_SERVICES, LoggerChunkProgressListener::new);
    }

    static SpeedServer start(Path folder, long seed, boolean vanilla) throws Exception {
        LevelStorageSource.LevelStorageAccess storage = LevelStorageSource.createDefault(folder).createAccess("world");
        PackRepository packs = ServerPacksSource.createPackRepository(storage);
        ResourcePackLoader.loadResourcePacks(packs, ServerLifecycleHooks::buildPackFinder);
        LevelSettings settings = new LevelSettings("Speed", GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        WorldLoader.PackConfig config = new WorldLoader.PackConfig(packs, WorldDataConfiguration.DEFAULT, false, true);
        WorldLoader.InitConfig init = new WorldLoader.InitConfig(config, Commands.CommandSelection.DEDICATED, 4);
        WorldStem stem = Util.<WorldStem>blockUntilDone(executor -> WorldLoader.load(init, context -> {
            Registry<LevelStem> none = new MappedRegistry<>(Registries.LEVEL_STEM, Lifecycle.stable()).freeze();
            RegistryAccess.Frozen worldgen = context.datapackWorldgen();
            WorldDimensions dimensions = worldgen.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions();
            if (vanilla) {
                dimensions = dimensions.replaceOverworldGenerator(worldgen, GeneratorProbe.vanillaDefault(worldgen));
            }
            WorldDimensions.Complete complete = dimensions.bake(none);
            return new WorldLoader.DataLoadOutput<>(new PrimaryLevelData(settings, new WorldOptions(seed, true, false), complete.specialWorldProperty(), complete.lifecycle()),
                    complete.dimensionsRegistryAccess());
        }, WorldStem::new, Util.backgroundExecutor(), executor)).get();
        return MinecraftServer.spin(thread -> new SpeedServer(thread, storage, packs, stem));
    }

    void clearTicks() {
        worstTick.set(0);
        tickNanos.set(0);
        ticks.set(0);
    }

    @Override
    protected void loadLevel() {
        if (Boolean.getBoolean("terrains.speed.spawn")) {
            super.loadLevel();
            return;
        }
        this.createLevels(new LoggerChunkProgressListener(11));
    }

    @Override
    public boolean initServer() {
        this.setPlayerList(new PlayerList(this, this.registries(), this.playerDataStorage, 1) {
        });
        if (!ServerLifecycleHooks.handleServerAboutToStart(this)) {
            return false;
        }
        this.loadLevel();
        return ServerLifecycleHooks.handleServerStarting(this);
    }

    @Override
    public void tickServer(BooleanSupplier hasTime) {
        long start = System.nanoTime();
        super.tickServer(hasTime);
        long spent = System.nanoTime() - start;
        tickNanos.addAndGet(spent);
        ticks.incrementAndGet();
        worstTick.accumulateAndGet(spent, Math::max);
    }

    @Override
    public boolean forceSynchronousWrites() {
        return Boolean.parseBoolean(System.getProperty("terrains.speed.sync", "true"));
    }

    @Override
    public SystemReport fillServerSystemReport(SystemReport report) {
        return report;
    }

    @Override
    public void onServerCrash(net.minecraft.CrashReport report) {
        crash = report.getException();
        com.mrlacar.terrains.Terrains.LOGGER.error("[Terrains speed] the test server crashed\n{}", report.getFriendlyReport());
    }

    @Override
    public boolean isHardcore() {
        return false;
    }

    @Override
    public int getOperatorUserPermissionLevel() {
        return 0;
    }

    @Override
    public int getFunctionCompilationLevel() {
        return 4;
    }

    @Override
    public boolean shouldRconBroadcast() {
        return false;
    }

    @Override
    public boolean isDedicatedServer() {
        return false;
    }

    @Override
    public int getRateLimitPacketsPerSecond() {
        return 0;
    }

    @Override
    public boolean isEpollEnabled() {
        return false;
    }

    @Override
    public boolean isCommandBlockEnabled() {
        return true;
    }

    @Override
    public boolean isPublished() {
        return false;
    }

    @Override
    public boolean shouldInformAdmins() {
        return false;
    }

    @Override
    public boolean isSingleplayerOwner(GameProfile profile) {
        return false;
    }
}

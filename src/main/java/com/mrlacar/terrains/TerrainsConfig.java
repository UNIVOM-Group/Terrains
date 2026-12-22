package com.mrlacar.terrains;

import com.mrlacar.terrains.worldgen.speed.ChunkSpeed;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

public final class TerrainsConfig {
    private static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue FAST_OLD_CHUNK_CHECK;
    private static final ForgeConfigSpec.BooleanValue PARALLEL_SURFACE;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("chunk_generation");
        FAST_OLD_CHUNK_CHECK = builder
                .comment("Looks for old chunks to blend with one region file at a time instead of chunk by chunk. Same result as vanilla. Terrains overworld only.")
                .define("fast_old_chunk_check", true);
        PARALLEL_SURFACE = builder
                .comment("Builds the surface and carves the caves of several chunks at once on the worker threads. Same terrain as without it. Terrains overworld only.")
                .define("parallel_surface_and_carvers", true);
        builder.pop();
        SPEC = builder.build();
    }

    private TerrainsConfig() {
    }

    public static void register(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, SPEC);
        context.getModEventBus().addListener(TerrainsConfig::loaded);
        context.getModEventBus().addListener(TerrainsConfig::reloaded);
    }

    private static void loaded(ModConfigEvent.Loading event) {
        apply(event.getConfig());
    }

    private static void reloaded(ModConfigEvent.Reloading event) {
        apply(event.getConfig());
    }

    private static void apply(ModConfig config) {
        if (config.getSpec() == SPEC) {
            ChunkSpeed.fastOldChunkCheck = FAST_OLD_CHUNK_CHECK.get();
            ChunkSpeed.parallelSurface = PARALLEL_SURFACE.get();
        }
    }
}

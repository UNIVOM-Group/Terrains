package com.mrlacar.terrains;

import com.mojang.logging.LogUtils;
import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.compat.AdAstraGravity;
import com.mrlacar.terrains.worldgen.TerrainsBiomeParameters;
import com.mrlacar.terrains.worldgen.feature.TerrainsFeatures;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(Terrains.MOD_ID)
public final class Terrains {
    public static final String MOD_ID = "terrains";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static final String DEV_TOOLS = "com.mrlacar.terrains.tools.DevTools";

    public Terrains(FMLJavaModLoadingContext context) {
        TerrainsConfig.register(context);
        TerrainsBlocks.register(context.getModEventBus());
        TerrainsBiomeParameters.register();
        TerrainsFeatures.register(context.getModEventBus());
        if (ModList.get().isLoaded("ad_astra")) {
            AdAstraGravity.register();
        }
        devTools(context.getModEventBus());
    }

    private static void devTools(IEventBus modBus) {
        Class<?> tools;
        try {
            tools = Class.forName(DEV_TOOLS);
        } catch (ClassNotFoundException absent) {
            return;
        }
        try {
            tools.getMethod("register", IEventBus.class).invoke(null, modBus);
        } catch (ReflectiveOperationException failed) {
            LOGGER.error("Terrains dev tools failed to start", failed);
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}

package com.mrlacar.terrains;

import com.mojang.logging.LogUtils;
import com.mrlacar.terrains.tools.HeadlessCheck;
import com.mrlacar.terrains.tools.TerrainsCommands;
import com.mrlacar.terrains.worldgen.TerrainsBiomeParameters;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * Terrains changes the overworld of the "Default" world preset only. The preset itself is overridden by
 * data (data/minecraft/worldgen/world_preset/normal.json → terrains:overworld settings and biomes); every
 * other preset keeps vanilla's settings.
 */
@Mod(Terrains.MOD_ID)
public final class Terrains {
    public static final String MOD_ID = "terrains";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Terrains(FMLJavaModLoadingContext context) {
        TerrainsBiomeParameters.register();
        context.getModEventBus().addListener(HeadlessCheck::onGatherData);
        MinecraftForge.EVENT_BUS.addListener(TerrainsCommands::register);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}

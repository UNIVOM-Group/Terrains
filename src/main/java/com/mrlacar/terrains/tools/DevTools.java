package com.mrlacar.terrains.tools;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;

public final class DevTools {
    private DevTools() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(HeadlessCheck::onGatherData);
        MinecraftForge.EVENT_BUS.addListener(TerrainsCommands::register);
    }
}

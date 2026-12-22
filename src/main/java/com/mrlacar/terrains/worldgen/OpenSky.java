package com.mrlacar.terrains.worldgen;

public final class OpenSky {
    private static volatile boolean enabled = true;

    private OpenSky() {
    }

    public static boolean enabled() {
        return enabled;
    }

    public static void enable(boolean on) {
        enabled = on;
    }

    public interface Aquifer {
        void terrains$openSky();
    }
}

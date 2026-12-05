package com.mrlacar.terrains.tools;

/** Colours shared by the map renderers. */
final class MapColors {
    static final int LAVA = 0xFF5A1F;
    static final int RAISED_WATER = 0x2BC4C9;
    static final int VOID = 0x000000;

    private static final int[] LAND_HEIGHTS = {56, 63, 66, 72, 84, 100, 120, 145, 175, 210, 250, 300};
    private static final int[] LAND_COLORS = {0x3F6B34, 0x5A8F45, 0x74A651, 0x8DB45C, 0xB3C36B, 0xD5C67A, 0xC8A16A, 0xA7825E, 0x8B7363, 0xA8A39F, 0xD9D9D9, 0xFFFFFF};

    private MapColors() {
    }

    static int land(int y) {
        if (y <= LAND_HEIGHTS[0]) {
            return LAND_COLORS[0];
        }
        for (int i = 1; i < LAND_HEIGHTS.length; i++) {
            if (y <= LAND_HEIGHTS[i]) {
                double t = (y - LAND_HEIGHTS[i - 1]) / (double) (LAND_HEIGHTS[i] - LAND_HEIGHTS[i - 1]);
                return lerp(LAND_COLORS[i - 1], LAND_COLORS[i], t);
            }
        }
        return LAND_COLORS[LAND_COLORS.length - 1];
    }

    static int water(int depth) {
        return lerp(0x74BCE3, 0x1B3570, Math.max(0, Math.min(1, depth / 40.0)));
    }

    static int lerp(int from, int to, double t) {
        int r = (int) Math.round(((from >> 16) & 255) + (((to >> 16) & 255) - ((from >> 16) & 255)) * t);
        int g = (int) Math.round(((from >> 8) & 255) + (((to >> 8) & 255) - ((from >> 8) & 255)) * t);
        int b = (int) Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
        return (r << 16) | (g << 8) | b;
    }

    static int shade(int color, double factor) {
        int r = Math.min(255, (int) Math.round(((color >> 16) & 255) * factor));
        int g = Math.min(255, (int) Math.round(((color >> 8) & 255) * factor));
        int b = Math.min(255, (int) Math.round((color & 255) * factor));
        return (r << 16) | (g << 8) | b;
    }
}

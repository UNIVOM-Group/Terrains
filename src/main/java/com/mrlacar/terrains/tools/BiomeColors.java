package com.mrlacar.terrains.tools;

import java.util.HashMap;
import java.util.Map;

final class BiomeColors {
    private static final Map<String, Integer> COLORS = new HashMap<>();

    static {
        put("minecraft:ocean", 0x2D5FA8);
        put("minecraft:deep_ocean", 0x1E3F7A);
        put("minecraft:warm_ocean", 0x2E9BC4);
        put("minecraft:lukewarm_ocean", 0x2A78B3);
        put("minecraft:deep_lukewarm_ocean", 0x1F518C);
        put("minecraft:cold_ocean", 0x2C5294);
        put("minecraft:deep_cold_ocean", 0x1D366E);
        put("minecraft:frozen_ocean", 0x7393C4);
        put("minecraft:deep_frozen_ocean", 0x506B9F);
        put("minecraft:river", 0x3F80DB);
        put("minecraft:frozen_river", 0xA8C3EC);
        put("minecraft:beach", 0xE6D9A0);
        put("minecraft:snowy_beach", 0xF0EEDC);
        put("minecraft:stony_shore", 0x8D8D86);
        put("minecraft:mushroom_fields", 0xB377C9);
        put("minecraft:plains", 0x8DBE5A);
        put("minecraft:sunflower_plains", 0xB6CD48);
        put("minecraft:snowy_plains", 0xEEF3F7);
        put("minecraft:ice_spikes", 0xBFE0F2);
        put("minecraft:meadow", 0x9DCC6E);
        put("minecraft:cherry_grove", 0xF0A6C8);
        put("minecraft:desert", 0xE2CD80);
        put("minecraft:savanna", 0xBDB35A);
        put("minecraft:savanna_plateau", 0xA79C4E);
        put("minecraft:windswept_savanna", 0x9D9A60);
        put("minecraft:badlands", 0xC76B2F);
        put("minecraft:wooded_badlands", 0xA66A3A);
        put("minecraft:eroded_badlands", 0xDB873F);
        put("minecraft:swamp", 0x4F6B4A);
        put("minecraft:mangrove_swamp", 0x3D6B39);
        put("minecraft:forest", 0x3E8A3A);
        put("minecraft:flower_forest", 0x62A84C);
        put("minecraft:birch_forest", 0x71B061);
        put("minecraft:old_growth_birch_forest", 0x5B9C4F);
        put("minecraft:dark_forest", 0x2A5925);
        put("minecraft:taiga", 0x3F6C50);
        put("minecraft:snowy_taiga", 0x8FB0A2);
        put("minecraft:old_growth_pine_taiga", 0x4E6C3F);
        put("minecraft:old_growth_spruce_taiga", 0x395C3B);
        put("minecraft:jungle", 0x2E9F2B);
        put("minecraft:sparse_jungle", 0x5CB442);
        put("minecraft:bamboo_jungle", 0x70C03A);
        put("minecraft:windswept_forest", 0x5A7B56);
        put("minecraft:grove", 0xB7D2C5);
        put("minecraft:windswept_hills", 0x7D8B72);
        put("minecraft:windswept_gravelly_hills", 0x8C8C86);
        put("minecraft:snowy_slopes", 0xE2EAF0);
        put("minecraft:frozen_peaks", 0xCCDEEE);
        put("minecraft:jagged_peaks", 0xE9E9E9);
        put("minecraft:stony_peaks", 0xA7A49D);
        put("minecraft:dripstone_caves", 0x8A6E54);
        put("minecraft:lush_caves", 0x6FAB3C);
        put("minecraft:deep_dark", 0x1A2A33);
        put("terrains:fjord", 0x14B8A6);
        put("terrains:volcano", 0xD9381E);
        put("terrains:hot_spring_mesa", 0xE7A86B);
        put("terrains:karst", 0x2F9E6E);
        put("terrains:ancient_forest", 0x1E4A1A);
        put("terrains:ancient_taiga", 0x2B4A33);
        put("terrains:crags", 0x8C8A7E);
        put("terrains:sea_cliffs", 0x7D8C94);
        put("terrains:glacier", 0x9FD8EE);
        put("terrains:atoll", 0xF2E6A8);
        put("terrains:tropical_isles", 0x3FB25A);
        put("terrains:rocky_isles", 0x8C9A8E);
        put("terrains:alien_crater", 0xA05CE0);
        put("terrains:impact_zone", 0x8E6FB5);
        put("terrains:granite_valley", 0xB08A78);
        put("terrains:lake_shield", 0x5F8FA3);
        put("terrains:painted_hills", 0xE0B04A);
        put("terrains:hoodoos", 0xE0703A);
    }

    private BiomeColors() {
    }

    private static void put(String id, int color) {
        COLORS.put(id, color);
    }

    static int color(String biomeId) {
        Integer known = COLORS.get(biomeId);
        if (known != null) {
            return known;
        }
        int hash = biomeId.hashCode() * 0x9E3779B1;
        float hue = (hash >>> 8 & 0xFFFF) / 65535f;
        return hsvToRgb(hue, 0.55f, 0.75f);
    }

    private static int hsvToRgb(float hue, float saturation, float value) {
        float h = hue * 6f;
        int sector = (int) h % 6;
        float f = h - (int) h;
        float p = value * (1 - saturation);
        float q = value * (1 - f * saturation);
        float t = value * (1 - (1 - f) * saturation);
        float r;
        float g;
        float b;
        switch (sector) {
            case 0 -> { r = value; g = t; b = p; }
            case 1 -> { r = q; g = value; b = p; }
            case 2 -> { r = p; g = value; b = t; }
            case 3 -> { r = p; g = q; b = value; }
            case 4 -> { r = t; g = p; b = value; }
            default -> { r = value; g = p; b = q; }
        }
        return (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
    }
}

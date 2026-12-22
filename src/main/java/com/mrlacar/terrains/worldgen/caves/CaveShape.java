package com.mrlacar.terrains.worldgen.caves;

public record CaveShape(float roomChance, float roomSize, float roomHeight, float tunnels, float length, float width, float height,
                        float wiggle, float pitch, float floor, float roof, int lavaDepth, float fissures) {
    public static final float VANILLA_ROOM_CHANCE = 0.25f;
    public static final int NO_LAVA = Integer.MIN_VALUE;
    public static final CaveShape VANILLA = new CaveShape(VANILLA_ROOM_CHANCE, 1, 1, 1, 1, 1, 1, 1, 1, Float.NaN, 1, NO_LAVA, 0);

    public boolean vanilla() {
        return equals(VANILLA);
    }

    public boolean vanillaRooms() {
        return roomChance == VANILLA_ROOM_CHANCE;
    }

    public boolean ownFloor() {
        return !Float.isNaN(floor);
    }

    public boolean lava() {
        return lavaDepth != NO_LAVA;
    }
}

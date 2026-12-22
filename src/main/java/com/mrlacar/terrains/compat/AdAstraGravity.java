package com.mrlacar.terrains.compat;

import com.mrlacar.terrains.Terrains;
import earth.terrarium.adastra.api.events.AdAstraEvents;
import earth.terrarium.adastra.api.systems.GravityApi;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

public final class AdAstraGravity {
    public static final TagKey<Biome> ZERO_GRAVITY = TagKey.create(Registries.BIOME, Terrains.id("zero_gravity"));
    public static final TagKey<Biome> LOW_GRAVITY = TagKey.create(Registries.BIOME, Terrains.id("low_gravity"));
    static final double FROM_Y = 60;
    static final float ZERO = 0;
    static final float LOW = 0.5f;

    private AdAstraGravity() {
    }

    public static void register() {
        AdAstraEvents.EntityGravityEvent.register(AdAstraGravity::gravity);
    }

    private static float gravity(Entity entity, float gravity) {
        double eye = entity.getEyeY();
        if (eye < FROM_Y || entity instanceof WaterAnimal || entity.isInWater() || entity.isInLava()) {
            return gravity;
        }
        Level level = entity.level();
        if (level.dimension() != Level.OVERWORLD || gravity != GravityApi.API.getGravity(level)) {
            return gravity;
        }
        Holder<Biome> biome = level.getNoiseBiome(QuartPos.fromBlock(Mth.floor(entity.getX())), QuartPos.fromBlock(Mth.floor(eye)), QuartPos.fromBlock(Mth.floor(entity.getZ())));
        if (biome.is(ZERO_GRAVITY)) {
            return ZERO;
        }
        return biome.is(LOW_GRAVITY) ? LOW : gravity;
    }
}

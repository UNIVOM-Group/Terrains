package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class WildPatches {
    public enum Kind implements StringRepresentable {
        NONE("none"),
        HOLLOW("hollow"),
        HEATH("heath"),
        THICKET("thicket");

        public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);

        private final String name;

        Kind(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }

    public static final double SCALE = 450.0;
    public static final int CHANNEL = 50;
    public static final double FROM = 0.3;
    public static final double KIND_SCALE = 1600.0;
    public static final int KIND_CHANNEL = 51;
    public static final double HOLLOW_BELOW = 0.0;
    public static final double THICKET_ABOVE = 0.17;

    private WildPatches() {
    }

    public static Kind kind(NormalNoise noise, double x, double z) {
        double patch = WildFeatures.noise(noise, x, z, SCALE, CHANNEL);
        if (patch < FROM) {
            return Kind.NONE;
        }
        return kind(patch, WildFeatures.noise(noise, x, z, KIND_SCALE, KIND_CHANNEL));
    }

    static Kind kind(double patch, double kind) {
        if (patch < FROM) {
            return Kind.NONE;
        }
        return kind < HOLLOW_BELOW ? Kind.HOLLOW : kind > THICKET_ABOVE ? Kind.THICKET : Kind.HEATH;
    }
}

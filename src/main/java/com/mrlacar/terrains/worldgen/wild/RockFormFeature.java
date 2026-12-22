package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

import java.util.Locale;
import java.util.Optional;

public final class RockFormFeature extends Feature<RockFormFeature.Config> {
    public enum Form implements StringRepresentable {
        ARCH, PEDESTAL, PILLAR, FIN, BUTTE, HILL, BOULDER, COLUMNS;

        public static final Codec<Form> CODEC = StringRepresentable.fromEnum(Form::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Config(Form form, IntProvider radius, IntProvider height, RockBands bands, Optional<BlockStateProvider> cover, float coverShare,
                         Optional<BlockStateProvider> scree, int water) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Form.CODEC.fieldOf("form").forGetter(Config::form),
                IntProvider.codec(1, 14).fieldOf("radius").forGetter(Config::radius),
                IntProvider.codec(2, 32).fieldOf("height").forGetter(Config::height),
                RockBands.CODEC.fieldOf("bands").forGetter(Config::bands),
                BlockStateProvider.CODEC.optionalFieldOf("cover").forGetter(Config::cover),
                Codec.floatRange(0, 1).optionalFieldOf("cover_share", 1f).forGetter(Config::coverShare),
                BlockStateProvider.CODEC.optionalFieldOf("scree").forGetter(Config::scree),
                Codec.intRange(0, 12).optionalFieldOf("water", 0).forGetter(Config::water)
        ).apply(instance, Config::new));
    }

    private static final double TALUS_MAX = 5.5;

    public RockFormFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        Config config = context.config();
        RandomSource random = context.random();
        int radius = config.radius().sample(random);
        int height = config.height().sample(random);
        double core = switch (config.form()) {
            case PEDESTAL, PILLAR -> 2;
            case BOULDER -> 1.5;
            case FIN -> 0.6 * radius;
            default -> radius;
        };
        int steepest = config.form() == Form.FIN ? Math.max(3, height - 1) : 2 + height / 4;
        RockMass mass = RockMass.on(context.level(), config.bands(), context.origin(), core, steepest, config.water());
        if (mass == null) {
            return false;
        }
        switch (config.form()) {
            case ARCH -> arch(mass, random, radius, height);
            case PEDESTAL -> pedestal(mass, random, radius, height);
            case PILLAR -> pillar(mass, random, radius, height);
            case FIN -> fin(mass, random, radius, height);
            case BUTTE -> butte(mass, random, radius, height, config.scree().orElse(null));
            case HILL -> hill(mass, random, radius, height);
            case BOULDER -> boulder(mass, random, radius, height);
            case COLUMNS -> columns(mass, random, radius, height);
        }
        return mass.finish(random, config.cover().orElse(null), config.coverShare());
    }

    private static void arch(RockMass mass, RandomSource random, int half, int height) {
        double angle = random.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double thick = 1.1 + 0.1 * half + 0.5 * random.nextDouble();
        double heavy = 0.8 + 0.8 * random.nextDouble();
        double light = 0.2 + 0.5 * random.nextDouble();
        double skew = 0.5 * (random.nextDouble() - 0.5);
        double bend = 3 * (random.nextDouble() - 0.5);
        double phase = random.nextDouble() * Mth.TWO_PI;
        int steps = 3 * (half + height);
        for (int s = 0; s <= steps; s++) {
            double phi = Math.PI * s / steps;
            double up = Math.sin(phi);
            double along = -Math.cos(phi) * half + skew * half * up;
            double side = bend * up;
            double foot = (1 - up) * (1 - up);
            double r = thick * (1 + foot * (along < 0 ? heavy : light) + 0.12 * Math.sin(5 * phi + phase));
            mass.ball(along * cos - side * sin, mass.base + height * Math.pow(up, 0.75), along * sin + side * cos, r, 0.85 * r);
        }
    }

    private static void pedestal(RockMass mass, RandomSource random, int radius, int height) {
        double cap = radius + 0.3 + 0.6 * random.nextDouble();
        double neck = cap * (0.34 + 0.14 * random.nextDouble());
        double foot = cap * (0.5 + 0.25 * random.nextDouble());
        double stretch = 1 + 0.4 * random.nextDouble();
        double turn = random.nextDouble() * Math.PI;
        double lean = 0.12 * random.nextDouble();
        double phase = random.nextDouble() * Mth.TWO_PI;
        for (int up = 0; up <= height; up++) {
            double t = up / (double) height;
            double r = t < 0.3 ? Mth.lerp(t / 0.3, foot, neck) : t < 0.55 ? Mth.lerp(smooth((t - 0.3) / 0.25), neck, cap)
                    : t < 0.86 ? cap * (1 + 0.06 * Math.sin(9 * t + phase)) : cap * (1 - 2.6 * (t - 0.86));
            disc(mass, lean * up * Math.cos(phase), mass.base + up, lean * up * Math.sin(phase), r, t < 0.4 ? 1 : stretch, turn, phase);
        }
    }

    private static void pillar(RockMass mass, RandomSource random, int radius, int height) {
        double thick = radius - 0.4 + 0.8 * random.nextDouble();
        double phase = random.nextDouble() * Mth.TWO_PI;
        double lean = 0.05 * random.nextDouble();
        double wave = 0.85 + 0.5 * random.nextDouble();
        boolean capped = random.nextInt(3) > 0;
        for (int up = 0; up <= height; up++) {
            double t = up / (double) height;
            double r = thick * (1.25 - 0.55 * t + 0.16 * Math.sin(wave * up + phase));
            if (capped && up >= height - 2) {
                r = up == height ? thick * 0.7 : thick * 0.95 + 0.5;
            }
            disc(mass, lean * up * Math.cos(phase), mass.base + up, lean * up * Math.sin(phase), Math.max(0.6, r), 1, 0, phase);
        }
    }

    private static void disc(RockMass mass, double cx, int y, double cz, double r, double stretch, double turn, double phase) {
        int reach = Mth.ceil(r * stretch * 1.2);
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        for (int dz = Mth.floor(cz) - reach; dz <= Mth.ceil(cz) + reach; dz++) {
            for (int dx = Mth.floor(cx) - reach; dx <= Mth.ceil(cx) + reach; dx++) {
                double along = (dx - cx) * cos + (dz - cz) * sin;
                double across = (dz - cz) * cos - (dx - cx) * sin;
                double off = Math.sqrt(along * along / (stretch * stretch) + across * across);
                double edge = r * (1 + 0.12 * Math.cos(3 * Math.atan2(across, along) + phase));
                if (off <= edge) {
                    mass.put(dx, y, dz, null);
                }
            }
        }
    }

    private static void fin(RockMass mass, RandomSource random, int half, int height) {
        double angle = random.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double wide = 1.3 + 0.09 * height + 0.6 * random.nextDouble();
        double bend = 4 * (random.nextDouble() - 0.5);
        double phase = random.nextDouble() * Mth.TWO_PI;
        boolean window = height >= 8 && random.nextBoolean();
        double hole = (random.nextDouble() - 0.5) * half;
        double holeHalf = 1.6 + 0.12 * height + random.nextDouble();
        double holeUp = 0.32 * height;
        int reach = Math.min(RockMass.REACH, half + 3);
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                double along = dx * cos + dz * sin;
                double share = Math.abs(along) / half;
                if (share >= 1) {
                    continue;
                }
                double across = Math.abs(dz * cos - dx * sin - bend * (1 - share * share));
                double taper = 1 - share * share * share;
                double top = height * Math.sqrt(taper) * (0.78 + 0.14 * Math.sin(0.9 * along + phase) + 0.12 * Math.sin(2.1 * along - phase));
                double width = wide * (0.65 + 0.35 * taper) + 0.8 * mass.rough(dx, dz, 6, 0);
                for (int up = 0; up <= top; up++) {
                    if (across > width * (1.25 - 0.5 * up / height)) {
                        break;
                    }
                    double ey = (up - holeUp) / (0.36 * height);
                    double ex = (along - hole) / holeHalf;
                    if (window && ex * ex + ey * ey < 1) {
                        continue;
                    }
                    mass.put(dx, mass.base + up, dz, null);
                }
            }
        }
    }

    private static void butte(RockMass mass, RandomSource random, int radius, int height, BlockStateProvider scree) {
        double[] phase = phases(random);
        double talus = Math.min(TALUS_MAX, 0.4 * height);
        double lower = 0.5 + 0.2 * random.nextDouble();
        int reach = Math.min(RockMass.REACH, Mth.ceil(1.28 * radius + talus) + 1);
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                double angle = Math.atan2(dz, dx);
                double off = Math.sqrt(dx * dx + dz * dz);
                double rough = mass.rough(dx, dz, 7, 1);
                double edge = outline(radius, angle, phase) + 1.4 * rough - (Math.cos(9 * angle + phase[4]) > 0.7 ? 1.3 : 0);
                if (off < edge) {
                    double inside = edge - off;
                    double ledge = 1.6 + 1.6 * Math.cos(2 * angle + phase[3]);
                    double top = inside < ledge ? lower * height : height - (inside < 1 ? 1 : 0);
                    mass.column(dx, dz, mass.base + (int) Math.round(top + 0.8 * rough));
                } else if (off < edge + talus) {
                    double t = (off - edge) / talus;
                    int top = mass.base + (int) Math.round(0.34 * height * Math.pow(1 - t, 1.4) + 1.2 * rough);
                    if (top > mass.ground(dx, dz)) {
                        if (scree == null || rough > 0.25) {
                            mass.column(dx, dz, top);
                        } else {
                            mass.column(dx, dz, top, random, scree);
                        }
                    }
                }
            }
        }
    }

    private static void hill(RockMass mass, RandomSource random, int radius, int height) {
        double[] phase = phases(random);
        int gullies = 4 + random.nextInt(4);
        int reach = Math.min(RockMass.REACH, Mth.ceil(1.3 * radius) + 1);
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                double angle = Math.atan2(dz, dx);
                double rough = mass.rough(dx, dz, 9, 2);
                double q = Math.sqrt(dx * dx + dz * dz) / (outline(radius, angle, phase) + rough);
                if (q >= 1) {
                    continue;
                }
                double gully = 0.5 + 0.5 * Math.cos(gullies * angle + phase[4] + 2 * rough);
                double top = height * Math.pow(1 - q * q, 1.2) * (1 - 0.45 * gully * q) + 0.5 * rough;
                int y = mass.base + (int) Math.round(top);
                if (y > mass.ground(dx, dz)) {
                    mass.column(dx, dz, y);
                } else if (q < 0.93) {
                    mass.put(dx, mass.ground(dx, dz), dz, null);
                }
            }
        }
    }

    private static void boulder(RockMass mass, RandomSource random, int radius, int height) {
        double turn = random.nextDouble() * Math.PI;
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        double a = radius + 0.3 + 0.6 * random.nextDouble();
        double b = a * (0.7 + 0.3 * random.nextDouble());
        double c = 0.5 * height + 0.5;
        double tilt = 0.6 * (random.nextDouble() - 0.5);
        int reach = Mth.ceil(1.2 * a);
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                double along = dx * cos + dz * sin;
                double across = dz * cos - dx * sin;
                double flat = along * along / (a * a) + across * across / (b * b) + 0.25 * mass.rough(dx, dz, 5, 3);
                if (flat >= 1) {
                    continue;
                }
                double half = c * Math.sqrt(1 - Math.max(0, flat));
                double middle = mass.base + 0.5 * c + tilt * along;
                for (int y = (int) Math.round(middle - half); y <= (int) Math.round(middle + half); y++) {
                    mass.put(dx, y, dz, null);
                }
            }
        }
    }

    private static void columns(RockMass mass, RandomSource random, int radius, int height) {
        double[] phase = phases(random);
        int salt = random.nextInt();
        int reach = Math.min(RockMass.REACH, Mth.ceil(1.3 * radius) + 1);
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int row = Math.floorDiv(dz, 2);
                int cell = Math.floorDiv(dx + (row & 1), 2);
                double cx = 2 * cell - (row & 1) + 0.5;
                double cz = 2 * row + 0.5;
                double q = Math.sqrt(cx * cx + cz * cz) / outline(radius, Math.atan2(cz, cx), phase);
                if (q >= 1) {
                    continue;
                }
                double share = (HashCommon.mix(salt + cell * 0x1F1F1F1F ^ row * 0x2545F491) & 255) / 255.0;
                int top = (int) Math.round(height * (1 - q * q) * (0.5 + 0.6 * share));
                if (top > 0) {
                    mass.column(dx, dz, mass.ground(dx, dz) + top);
                }
            }
        }
    }

    private static double[] phases(RandomSource random) {
        double[] phases = new double[5];
        for (int i = 0; i < phases.length; i++) {
            phases[i] = random.nextDouble() * Mth.TWO_PI;
        }
        return phases;
    }

    private static double outline(double radius, double angle, double[] phase) {
        return radius * (1 + 0.14 * Math.cos(2 * angle + phase[0]) + 0.09 * Math.cos(3 * angle + phase[1]) + 0.05 * Math.cos(5 * angle + phase[2]));
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }
}

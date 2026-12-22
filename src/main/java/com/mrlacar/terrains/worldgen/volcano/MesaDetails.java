package com.mrlacar.terrains.worldgen.volcano;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.List;

public final class MesaDetails {
    static final int CONE_MIN = 2;
    static final int CONE_MAX = 6;
    static final double POND = 4.4;
    private static final long SALT = 0x44455441494CL;
    private static final int FALL_APART = 4;
    private static final int LOOK_CLIFF = 6;
    private static final int LOOK_TALUS = 4;
    private static final double CLIFF_END = 20;
    private static final int TRIES = 70;
    private static final double AREA_PER_SET = 9000;

    public enum Kind {
        WELL(-0.03, 1, 3), CONE(-0.04, 1, 3), FUMAROLES(-0.06, 0.6, 2), MUD(-0.06, 0.9, 3), BOULDER(-0.05, 1, 4), PILLAR(-0.05, 1, 4);

        final double dryBelow;
        final double core;
        final double offBrook;

        Kind(double dryBelow, double core, double offBrook) {
            this.dryBelow = dryBelow;
            this.core = core;
            this.offBrook = offBrook;
        }
    }

    public record Spot(Kind kind, double x, double z, double radius, int level, int size, boolean marked, int seed) {
    }

    public record Fall(int index, int high, int low, double x, double z, double radius) {
    }

    public record Stream(MesaLayout.Brook path, int[] levels, List<Fall> falls) {
        int end() {
            return this.path.count - 1;
        }
    }

    public record Curtain(double x, double z, double nx, double nz, double half, double length, int channel) {
    }

    private final List<Stream> streams;
    private final List<Spot> spots;
    private final List<Curtain> curtains;

    private MesaDetails(List<Stream> streams, List<Spot> spots, List<Curtain> curtains) {
        this.streams = List.copyOf(streams);
        this.spots = List.copyOf(spots);
        this.curtains = List.copyOf(curtains);
    }

    public List<Stream> streams() {
        return this.streams;
    }

    public List<Spot> spots() {
        return this.spots;
    }

    public List<Curtain> curtains() {
        return this.curtains;
    }

    static MesaDetails plan(VolcanoMesa mesa, VolcanoField field, NormalNoise noise) {
        return new Planner(mesa, field, noise).plan();
    }

    private static final class Planner {
        private final VolcanoMesa mesa;
        private final VolcanoField field;
        private final NormalNoise noise;
        private final MesaLayout layout;
        private final double threshold;
        private final RandomSource random;
        private final List<Spot> spots = new ArrayList<>();

        private Planner(VolcanoMesa mesa, VolcanoField field, NormalNoise noise) {
            this.mesa = mesa;
            this.field = field;
            this.noise = noise;
            this.layout = mesa.layout(noise);
            this.threshold = mesa.springs(noise).threshold();
            this.random = new XoroshiroRandomSource(mesa.seed() ^ SALT, mesa.seed() * 0x9E3779B97F4A7C15L + SALT);
        }

        private MesaDetails plan() {
            List<Stream> streams = new ArrayList<>();
            for (MesaLayout.Brook brook : this.layout.brooks()) {
                streams.add(stream(brook));
            }
            double sets = Mth.clamp(this.mesa.springs(this.noise).area() / AREA_PER_SET, 0.7, 1.6);
            cones(Mth.floor(sets * 3 + 2 * this.random.nextDouble() + 2));
            fumaroles(Mth.floor(sets * 1.6 + this.random.nextDouble() + 0.7));
            mudPots(Mth.floor(sets * 1.6 + this.random.nextDouble() + 0.7));
            wells(Mth.floor(sets * 4 + 2 * this.random.nextDouble() + 1));
            boulders(Mth.floor(sets * 11), Mth.floor(sets * 5));
            pillars(2 + this.random.nextInt(2));
            return new MesaDetails(streams, this.spots, curtains(streams));
        }

        private int top(double x, double z) {
            return Mth.ceil(this.field.surface(x, z)) - 1;
        }

        private Stream stream(MesaLayout.Brook path) {
            int count = path.count;
            int[] levels = new int[count];
            List<Fall> falls = new ArrayList<>();
            int level = this.mesa.level();
            int last = -FALL_APART;
            for (int i = 0; i < count; i++) {
                int next = level;
                if (path.edge[i] < -3) {
                    if (this.mesa.mainEdge(this.noise, path.x[i], path.z[i]) >= 1.5) {
                        next = this.mesa.lowerLevel();
                    }
                } else if (i - last >= FALL_APART && top(path.x[i], path.z[i]) < level - 1) {
                    int ahead = Math.min(count - 1, i + (path.edge[i] < CLIFF_END ? LOOK_CLIFF : LOOK_TALUS));
                    next = Math.min(level - 2, top(path.x[ahead], path.z[ahead]));
                }
                if (next < level) {
                    falls.add(fall(path, i, level, next));
                    level = next;
                    last = i;
                }
                levels[i] = level;
            }
            int from = count - 6;
            int ground = top(path.x[count - 1], path.z[count - 1]);
            if (ground < level - 1 && last < from - 1) {
                falls.add(fall(path, from, level, ground));
                for (int i = from; i < count; i++) {
                    levels[i] = ground;
                }
            }
            return new Stream(path, levels, List.copyOf(falls));
        }

        private static Fall fall(MesaLayout.Brook path, int index, int high, int low) {
            double radius = 1.7 + Math.min(1.8, (high - low) / 7.0);
            int centre = Math.min(path.count - 1, index + (int) Math.round(0.8 * radius));
            return new Fall(index, high, low, path.x[centre], path.z[centre], radius);
        }

        private boolean free(Kind kind, double x, double z, double radius, double offEdge) {
            radius *= kind.core;
            double main = this.mesa.mainEdge(this.noise, x, z);
            if (this.mesa.edge(this.noise, x, z) > -radius - offEdge || Math.abs(main - 2.5) < radius + 4) {
                return false;
            }
            if (!clear(kind, x, z, radius)) {
                return false;
            }
            if (this.mesa.spring(this.noise, x, z) - this.threshold > kind.dryBelow) {
                return false;
            }
            for (int i = 0; i < 10; i++) {
                double angle = i * Mth.TWO_PI / 10;
                if (this.mesa.spring(this.noise, x + Math.cos(angle) * (radius + 0.6), z + Math.sin(angle) * (radius + 0.6)) - this.threshold > kind.dryBelow) {
                    return false;
                }
            }
            return true;
        }

        private boolean clear(Kind kind, double x, double z, double radius) {
            MesaLayout.Grand grand = this.layout.grand();
            if (grand != null && Math.hypot(x - grand.x(), z - grand.z()) < 1.28 * grand.radius() + radius + 1) {
                return false;
            }
            for (Spot other : this.spots) {
                if (Math.hypot(x - other.x(), z - other.z()) < radius + other.kind().core * other.radius() + 3.5) {
                    return false;
                }
            }
            double from = radius + kind.offBrook;
            for (MesaLayout.Brook brook : this.layout.brooks()) {
                if (brook.within(x, z, x, z, from) && brook.distance(x, z, from) < from) {
                    return false;
                }
            }
            return true;
        }

        private int levelAt(double x, double z) {
            return this.mesa.onUpperTier(this.noise, x, z) ? this.mesa.level() : this.mesa.lowerLevel();
        }

        private double[] anywhere() {
            double angle = this.random.nextDouble() * Mth.TWO_PI;
            double off = 0.8 * this.mesa.width() * Math.sqrt(this.random.nextDouble());
            return new double[]{this.mesa.x() + Math.cos(angle) * off, this.mesa.z() + Math.sin(angle) * off};
        }

        private interface Sample {
            Spot at(double x, double z);
        }

        private void scatter(int wanted, double offEdge, Sample sample) {
            int made = 0;
            for (int i = 0; i < wanted * TRIES && made < wanted; i++) {
                double[] at = anywhere();
                Spot spot = sample.at(at[0], at[1]);
                if (free(spot.kind(), spot.x(), spot.z(), spot.radius(), offEdge)) {
                    this.spots.add(spot);
                    made++;
                }
            }
        }

        private void cones(int wanted) {
            for (int k = 0; k < wanted; k++) {
                int height = k == 0 ? CONE_MAX : k == 1 ? CONE_MAX - 1 : CONE_MIN + this.random.nextInt(3);
                boolean wet = k > 0 && height >= 3 && this.random.nextFloat() < 0.4f;
                scatter(1, 2, (x, z) -> new Spot(Kind.CONE, x, z, 1.3 + 0.75 * height + (wet ? 1 : 0), levelAt(x, z), height, wet, this.random.nextInt()));
            }
        }

        private void fumaroles(int wanted) {
            scatter(wanted, 1, (x, z) -> fumarole(x, z, levelAt(x, z)));
            int made = 0;
            for (int i = 0; i < 2 * TRIES && made < 2; i++) {
                double angle = this.random.nextDouble() * Mth.TWO_PI;
                double off = (0.5 + 0.6 * this.random.nextDouble()) * this.mesa.width();
                double x = this.mesa.x() + Math.cos(angle) * off;
                double z = this.mesa.z() + Math.sin(angle) * off;
                double edge = this.mesa.edge(this.noise, x, z);
                Spot spot = fumarole(x, z, 0);
                if (edge > 21 && edge < 28 && this.mesa.fan(x, z) <= 0 && clear(spot.kind(), x, z, spot.radius())) {
                    this.spots.add(spot);
                    made++;
                }
            }
        }

        private Spot fumarole(double x, double z, int level) {
            return new Spot(Kind.FUMAROLES, x, z, 4.5 + 3.5 * this.random.nextDouble(), level, 2 + this.random.nextInt(3), false, this.random.nextInt());
        }

        private void mudPots(int wanted) {
            scatter(wanted, 2, (x, z) -> new Spot(Kind.MUD, x, z, 2.8 + 2.4 * this.random.nextDouble(), levelAt(x, z), 0, false, this.random.nextInt()));
        }

        private void wells(int wanted) {
            scatter(wanted, 3, (x, z) -> new Spot(Kind.WELL, x, z, 1.5 + 1.7 * this.random.nextDouble(), levelAt(x, z), 4 + this.random.nextInt(6),
                    this.random.nextFloat() < 0.4f, this.random.nextInt()));
        }

        private void boulders(int below, int above) {
            scatter(above, 1, (x, z) -> new Spot(Kind.BOULDER, x, z, 1.2 + 1.2 * this.random.nextDouble(), levelAt(x, z), 0, false, this.random.nextInt()));
            int made = 0;
            for (int i = 0; i < below * TRIES && made < below; i++) {
                double angle = this.random.nextDouble() * Mth.TWO_PI;
                double off = (0.5 + 0.8 * this.random.nextDouble()) * this.mesa.width();
                double x = this.mesa.x() + Math.cos(angle) * off;
                double z = this.mesa.z() + Math.sin(angle) * off;
                double edge = this.mesa.edge(this.noise, x, z);
                double radius = 1.2 + 2.1 * this.random.nextDouble() * this.random.nextDouble();
                if (edge > 12 && edge < 38 && this.mesa.fan(x, z) <= 0 && clear(Kind.BOULDER, x, z, radius)) {
                    this.spots.add(new Spot(Kind.BOULDER, x, z, radius, top(x, z), 0, true, this.random.nextInt()));
                    made++;
                }
            }
        }

        private void pillars(int clusters) {
            for (int k = 0; k < clusters; k++) {
                double[] rim = null;
                for (int i = 0; i < TRIES && rim == null; i++) {
                    rim = rim(this.random.nextDouble() * Mth.TWO_PI);
                }
                if (rim == null) {
                    return;
                }
                int wanted = 2 + this.random.nextInt(3);
                int made = 0;
                for (int i = 0; i < TRIES && made < wanted; i++) {
                    double x = rim[0] + (this.random.nextDouble() - 0.5) * 20;
                    double z = rim[1] + (this.random.nextDouble() - 0.5) * 20;
                    double edge = this.mesa.edge(this.noise, x, z);
                    double radius = 1.5 + 1.1 * this.random.nextDouble();
                    boolean ledge = edge > 7 && edge < 11;
                    if ((ledge || edge > -8 && edge < -2) && Math.abs(this.mesa.mainEdge(this.noise, x, z) - 2.5) > radius + 3 && this.mesa.fan(x, z) <= 0
                            && clear(Kind.PILLAR, x, z, radius)) {
                        this.spots.add(new Spot(Kind.PILLAR, x, z, radius, ledge ? top(x, z) : levelAt(x, z), 7 + this.random.nextInt(ledge ? 12 : 8), ledge,
                                this.random.nextInt()));
                        made++;
                    }
                }
            }
        }

        private double[] rim(double angle) {
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            for (double off = 1.1 * this.mesa.width(); off > 0; off--) {
                double x = this.mesa.x() + cos * off;
                double z = this.mesa.z() + sin * off;
                if (this.mesa.edge(this.noise, x, z) <= 0) {
                    return this.mesa.fan(x, z) > 0 ? null : new double[]{x, z};
                }
            }
            return null;
        }

        private List<Curtain> curtains(List<Stream> streams) {
            List<Curtain> curtains = new ArrayList<>();
            for (Stream stream : streams) {
                MesaLayout.Brook path = stream.path();
                for (int i = 0; i < path.count; i++) {
                    if (path.edge[i] >= 0) {
                        curtains.add(curtain(path.x[i], path.z[i], 5 + 2 * this.random.nextDouble(), 26, curtains.size()));
                        break;
                    }
                }
            }
            int wanted = curtains.size() + 4 + this.random.nextInt(3);
            for (int i = 0; i < TRIES && curtains.size() < wanted; i++) {
                double[] rim = rim(this.random.nextDouble() * Mth.TWO_PI);
                if (rim != null) {
                    curtains.add(curtain(rim[0], rim[1], 3 + 5 * this.random.nextDouble(), 12 + 12 * this.random.nextDouble(), curtains.size()));
                }
            }
            return curtains;
        }

        private Curtain curtain(double x, double z, double half, double length, int channel) {
            double gx = this.mesa.edge(this.noise, x + 4, z) - this.mesa.edge(this.noise, x - 4, z);
            double gz = this.mesa.edge(this.noise, x, z + 4) - this.mesa.edge(this.noise, x, z - 4);
            double size = Math.max(1.0e-6, Math.sqrt(gx * gx + gz * gz));
            return new Curtain(x, z, gx / size, gz / size, half, length, channel);
        }
    }
}

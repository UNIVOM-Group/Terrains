package com.mrlacar.terrains.worldgen.island;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.ColumnMemo;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.landform.Landform;
import com.mrlacar.terrains.worldgen.landform.LandformField;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class IslandField extends LandformField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("islands"));
    public static final List<String> INPUTS = List.of("land", "continents", "temperature");
    public static final List<Landform.Output> OUTPUTS = List.of(new Landform.Output("lift", -2, 2), new Landform.Output("strength", 0, 1),
            new Landform.Output("biome", 0, 3));
    private static final int LAND = 0;
    private static final int CONTINENTS = 1;
    private static final int TEMPERATURE = 2;
    private static final int LIFT = 0;
    private static final int STRENGTH = 1;
    private static final int BIOME = 2;
    public static final double ATOLL = 1;
    public static final double TROPICAL = 2;
    public static final double ROCKY = 3;

    public static final int CELL = 1792;
    static final double INSET = 0.21;
    static final double OPEN_SEA = -0.235;
    static final double DEEP = -0.455;
    static final double RING_COAST = -0.17;
    static final int MONUMENT_SPACING = 32;
    static final double INNER_RING = 0.5;
    static final int INNER_POINTS = 8;
    static final double FLOOR_INSIDE = 57;
    static final int MOTU_SAMPLES = 48;
    static final double MOTU_SPAN = 0.15;
    static final double MOTU_BIAS = -0.03;
    static final double MONUMENT_CLEAR = 40;
    private static final RandomSpreadStructurePlacement MONUMENTS = new RandomSpreadStructurePlacement(MONUMENT_SPACING, 5, RandomSpreadType.TRIANGULAR, 10387313);
    static final int CANDIDATES = 8;
    static final double FLOOR_MAX = 52;
    static final double FROZEN = -0.45;
    static final double WARM = 0.2;
    static final double ATOLL_SHARE = 0.35;
    static final int RING_POINTS = 10;
    static final double RING_MARGIN = 24;

    public static final double SHORE = 62;
    static final double REEF_REACH = 152;
    public static final double SHAPE_EXTRA = REEF_REACH - 34;
    static final double APRON = 2.4;
    static final double APRON_MIN = 8;
    static final double APRON_MAX = 150;
    static final double RIDGE = 0.5;
    static final double RIDGE_RADIUS = 54;
    static final double FAN = 0.22;
    static final double RING_WOBBLE = 0.09;
    static final double RING_MIN = 70;
    static final double RING_MAX = 140;
    static final double HALF_MIN = 9;
    static final double HALF_MAX = 14;
    static final double REEF_FLAT = 60.6;
    static final double MOTU_TOP = 63.6;
    static final double MOTU_HIGH = 1.8;
    static final double PASS_FLOOR = 55.5;
    static final double RING_ROUND = 1.4;
    static final double LAGOON_SLOPE = 14;
    static final double KNOLL = 7;
    static final double WOBBLE_RADIUS = 18;
    static final double SAND_BEYOND = 30;

    static final double ISLE_WOBBLE = 0.18;
    static final double BEACH_WIDTH = 7;
    static final double BEACH_RISE = 1.9;
    static final double HILLS = 2.5;
    static final double CLIFF_SHARE = 0.2;
    static final double CLIFF_MIN = 2.5;
    static final double CLIFF_MAX = 7;
    static final double CLIFF_FOOT = 58.5;
    static final double LEDGE_TOP = 62.8;
    static final double LEDGE_WIDTH = 4.5;
    static final double DOME = 6;
    static final double DOME_SHARE = 0.25;
    static final double TOP_ROUGH = 2;

    private static final long SALT = 0x69736C616E6473L;

    private final Map<Long, Optional<IslandGroup>> groups = new ConcurrentHashMap<>();
    private final ThreadLocal<Sample> last = ThreadLocal.withInitial(Sample::new);
    private volatile long worldSeed;
    private volatile boolean seeded;

    public IslandField(NormalNoise noise, DensityFunction[] inputs) {
        super(noise, inputs);
    }

    @Nullable
    public static IslandField find(RandomState random) {
        return (IslandField) Landform.ISLANDS.find(random);
    }

    @Override
    public double value(int output, int x, int y, int z) {
        Sample sample = sample(x, z);
        return switch (output) {
            case LIFT -> sample.lift;
            case STRENGTH -> sample.strength;
            case BIOME -> sample.biome;
            default -> 0;
        };
    }

    private Sample sample(int x, int z) {
        Sample sample = this.last.get();
        if (!sample.filled || sample.x != x || sample.z != z) {
            sample.x = x;
            sample.z = z;
            sample.filled = true;
            sample.lift = 0;
            sample.strength = 0;
            sample.biome = 0;
            int cellX = Math.floorDiv(x, CELL);
            int cellZ = Math.floorDiv(z, CELL);
            if (!sample.cellKnown || sample.cellX != cellX || sample.cellZ != cellZ) {
                sample.group = groupInCell(cellX, cellZ);
                sample.cellX = cellX;
                sample.cellZ = cellZ;
                sample.cellKnown = true;
            }
            IslandGroup group = sample.group;
            if (group != null && group.touches(x, z, x, z)) {
                read(sample, group);
            }
        }
        return sample;
    }

    private void read(Sample sample, IslandGroup group) {
        Shape shape = sample.shape;
        shape(group, sample.x, sample.z, shape);
        if (shape.height < 0 && shape.biome == 0) {
            return;
        }
        Points points = points();
        double base = baseY(points, points.point(sample.x, sample.z));
        double floor = shape.floor;
        if (shape.height > floor - 2) {
            double target = Math.max(floor, shape.height);
            sample.strength = smooth(-2, 6, shape.height - floor);
            sample.lift = (TerrainShape.baseFor(target) - base) / 128;
        }
        sample.biome = shape.biome;
    }

    public void shape(IslandGroup group, int x, int z, Shape shape) {
        shape.height = -1000;
        shape.biome = 0;
        shape.inland = -1000;
        shape.sand = false;
        shape.gravel = false;
        shape.reef = false;
        Points points = points();
        shape.floor = TerrainShape.surfaceFor(baseY(points, points.point(x, z)));
        switch (group.kind()) {
            case ATOLL -> atoll(group, x, z, shape);
            case TROPICAL -> tropical(group, x, z, shape);
            case ROCKY -> rocky(group, x, z, shape);
        }
    }

    private void atoll(IslandGroup g, int x, int z, Shape shape) {
        double dx = x + 0.5 - g.x();
        double dz = z + 0.5 - g.z();
        double u = dx * g.cos + dz * g.sin;
        double v = (-dx * g.sin + dz * g.cos) / g.ellipse;
        double rho = Math.sqrt(u * u + v * v);
        double c = rho < 1.0e-6 ? 1 : u / rho;
        double s = rho < 1.0e-6 ? 0 : v / rho;
        double r = g.ring * (1 + RING_WOBBLE * around(g, c, s, 0));
        double d = rho - r;
        double w = g.half * (0.75 + 0.25 * (1 + around(g, c, s, 1)));
        if (d > w + REEF_REACH + 2) {
            return;
        }
        double motu = smooth(g.motu + MOTU_BIAS - MOTU_SPAN, g.motu + MOTU_BIAS + MOTU_SPAN, around(g, c, s, 2));
        double crest = Mth.lerp(motu, REEF_FLAT, MOTU_TOP + MOTU_HIGH * smooth(0.1, 0.5, around(g, c, s, 3)));
        double theta = Math.atan2(s, c);
        for (double pass : g.passes) {
            double diff = theta - pass;
            diff -= 2 * Math.PI * Math.floor((diff + Math.PI) / (2 * Math.PI));
            double gap = Math.abs(diff) * r;
            crest = Mth.lerp(1 - smooth(g.passHalf * 0.55, g.passHalf, gap), crest, PASS_FLOOR);
        }
        double height;
        if (Math.abs(d) <= w) {
            double t = d / w;
            height = crest - RING_ROUND * t * t;
        } else if (d < 0) {
            double in = -d - w;
            double floor = g.lagoon + KNOLL * Math.max(0, noise(x * 1.7, 810, z * 1.7) - 0.35);
            height = Mth.lerp(smooth(0, LAGOON_SLOPE, in), crest - RING_ROUND, Math.min(floor, crest - RING_ROUND));
        } else {
            double out = d - w;
            double ridge = ridge(g.x(), g.z(), c, s);
            height = apron(crest - RING_ROUND, out, shape.floor, ridge);
            shape.sand = ridge < -FAN && height > shape.floor + 0.5;
            shape.reef = height > shape.floor + 0.5;
        }
        shape.height = height;
        shape.inland = -d;
        shape.biome = d < w + 5 ? ATOLL : 0;
        shape.sand |= d < w + SAND_BEYOND;
    }

    private double ridge(double x, double z, double c, double s) {
        return noise(x + c * RIDGE_RADIUS + 5000, 890, z + s * RIDGE_RADIUS);
    }

    private static double apron(double start, double off, double floor, double ridge) {
        double depth = start - floor;
        if (depth <= 0) {
            return floor + Math.max(-2, 2 * depth);
        }
        double width = Math.min(APRON_MAX, APRON_MIN + APRON * depth);
        double q = off / width;
        if (q >= 1) {
            return floor - 2;
        }
        double fall = (1 - q) * (1 - q) * (1 + q);
        return floor + depth * fall + RIDGE * depth * q * (1 - q) * ridge - 2 * smooth(0.6, 1, q);
    }

    private double around(IslandGroup g, double c, double s, int k) {
        return noise(g.x() + c * WOBBLE_RADIUS + 1000 * k, 790 + 13 * k, g.z() + s * WOBBLE_RADIUS);
    }

    private double radius(IslandGroup.Isle isle, double dx, double dz, double dist, int salt) {
        double c = dist < 1.0e-6 ? 1 : dx / dist;
        double s = dist < 1.0e-6 ? 0 : dz / dist;
        double spread = Math.max(8, isle.radius() * 0.45);
        return isle.radius() * (1 + ISLE_WOBBLE * noise(isle.x() + c * spread + isle.salt(), salt, isle.z() + s * spread));
    }

    private void tropical(IslandGroup g, int x, int z, Shape shape) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double best = -1000;
        double inlandBest = -1000;
        boolean sandBest = false;
        boolean reefBest = false;
        for (IslandGroup.Isle isle : g.isles) {
            double dx = px - isle.x();
            double dz = pz - isle.z();
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist > isle.radius() * (1 + ISLE_WOBBLE) + g.shelfReach + REEF_REACH) {
                continue;
            }
            double a = radius(isle, dx, dz, dist, 830);
            double inland = a - dist;
            double height;
            boolean sand;
            boolean reef = false;
            if (inland >= 0) {
                double beach = SHORE + BEACH_RISE * smooth(0, BEACH_WIDTH, inland);
                double rise = smooth(BEACH_WIDTH, Math.max(BEACH_WIDTH + 4, 0.72 * a), inland);
                height = beach + (isle.top() - SHORE - BEACH_RISE) * rise + HILLS * noise(x * 0.9, 850, z * 0.9) * smooth(BEACH_WIDTH, BEACH_WIDTH + 10, inland);
                sand = inland < BEACH_WIDTH + 1 && height < SHORE + BEACH_RISE + 1.5;
            } else {
                double off = -inland;
                double near = SHORE - 0.6 - off;
                double flat = g.shelf + (SHORE - 3 - g.shelf) * (1 - smooth(3, 16, off));
                sand = true;
                if (off > g.shelfReach) {
                    double c = dist < 1.0e-6 ? 1 : dx / dist;
                    double s = dist < 1.0e-6 ? 0 : dz / dist;
                    double ridge = ridge(isle.x(), isle.z(), c, s);
                    flat = apron(g.shelf, off - g.shelfReach, shape.floor, ridge);
                    sand = ridge < -FAN && flat > shape.floor + 0.5 || off < g.shelfReach + 6;
                    reef = flat > shape.floor + 0.5;
                }
                height = Math.max(near, flat);
            }
            if (height > best) {
                best = height;
                inlandBest = inland;
                sandBest = sand;
                reefBest = reef;
            }
        }
        shape.height = best;
        shape.inland = inlandBest;
        shape.biome = inlandBest > -0.5 ? TROPICAL : 0;
        shape.sand = best > -1000 && sandBest;
        shape.reef = best > -1000 && reefBest;
    }

    private void rocky(IslandGroup g, int x, int z, Shape shape) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double best = -1000;
        double inlandBest = -1000;
        for (IslandGroup.Isle isle : g.isles) {
            double dx = px - isle.x();
            double dz = pz - isle.z();
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist > isle.radius() * (1 + ISLE_WOBBLE) + LEDGE_WIDTH + REEF_REACH) {
                continue;
            }
            double a = radius(isle, dx, dz, dist, 860);
            double c = dist < 1.0e-6 ? 1 : dx / dist;
            double s = dist < 1.0e-6 ? 0 : dz / dist;
            double ledge = smooth(0.2, 0.5, noise(isle.x() + c * 12 + isle.salt(), 870, isle.z() + s * 12));
            double inland = a - dist;
            double height;
            if (inland >= 0) {
                double cliff = Mth.clamp(CLIFF_SHARE * a, CLIFF_MIN, CLIFF_MAX);
                double q = dist / a;
                double plateau = isle.top() - Math.min(DOME, DOME_SHARE * (isle.top() - SHORE)) * q * q + TOP_ROUGH * noise(x * 1.3, 880, z * 1.3);
                double foot = Mth.lerp(ledge, CLIFF_FOOT, LEDGE_TOP);
                height = foot + (plateau - foot) * Math.sqrt(smooth(0, cliff, inland));
            } else {
                double off = -inland;
                double width = LEDGE_WIDTH * ledge;
                if (off < width) {
                    height = LEDGE_TOP - 0.25 * off;
                } else {
                    height = apron(Mth.lerp(ledge, CLIFF_FOOT, LEDGE_TOP - 0.25 * width), off - width, shape.floor, ridge(isle.x(), isle.z(), c, s));
                }
            }
            if (height > best) {
                best = height;
                inlandBest = inland;
            }
        }
        shape.height = best;
        shape.inland = inlandBest;
        shape.biome = best >= SHORE - 0.3 && inlandBest > -(LEDGE_WIDTH + 3) ? ROCKY : 0;
        shape.gravel = best > 40 && inlandBest < 0 && best > shape.floor;
    }

    @Nullable
    public IslandGroup groupInCell(int cellX, int cellZ) {
        Long key = cell(cellX, cellZ);
        Optional<IslandGroup> known = this.groups.get(key);
        if (known == null) {
            if (this.groups.size() >= MAX_CELLS) {
                this.groups.clear();
            }
            known = Optional.ofNullable(plan(cellX, cellZ));
            this.groups.put(key, known);
        }
        return known.orElse(null);
    }

    @Nullable
    public IslandGroup touching(ChunkPos chunk) {
        IslandGroup group = groupInCell(Math.floorDiv(chunk.getMinBlockX(), CELL), Math.floorDiv(chunk.getMinBlockZ(), CELL));
        return group != null && group.touches(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ()) ? group : null;
    }

    @Nullable
    private IslandGroup plan(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        RandomSource random = random(noise, cellX, cellZ, SALT);
        Points points = points();
        double kind = random.nextDouble();
        for (int k = 0; k < CANDIDATES; k++) {
            double x = (cellX + INSET + (1 - 2 * INSET) * random.nextDouble()) * CELL;
            double z = (cellZ + INSET + (1 - 2 * INSET) * random.nextDouble()) * CELL;
            IslandGroup group = site(points, RandomSource.create(random.nextLong()), x, z, kind);
            if (group != null) {
                return group;
            }
        }
        return null;
    }

    public void seed(long seed) {
        this.worldSeed = seed;
        this.seeded = true;
        this.groups.clear();
    }

    private boolean nearMonument(Points points, double x, double z, double reach) {
        if (!this.seeded) {
            return false;
        }
        double far = reach + MONUMENT_CLEAR;
        int fromX = Math.floorDiv(Mth.floor(x - far) >> 4, MONUMENT_SPACING);
        int toX = Math.floorDiv(Mth.floor(x + far) >> 4, MONUMENT_SPACING);
        int fromZ = Math.floorDiv(Mth.floor(z - far) >> 4, MONUMENT_SPACING);
        int toZ = Math.floorDiv(Mth.floor(z + far) >> 4, MONUMENT_SPACING);
        for (int regionZ = fromZ; regionZ <= toZ; regionZ++) {
            for (int regionX = fromX; regionX <= toX; regionX++) {
                ChunkPos spot = MONUMENTS.getPotentialStructureChunk(this.worldSeed, regionX * MONUMENT_SPACING, regionZ * MONUMENT_SPACING);
                double mx = spot.getMiddleBlockX();
                double mz = spot.getMiddleBlockZ();
                if ((mx - x) * (mx - x) + (mz - z) * (mz - z) < far * far && points.value(CONTINENTS, points.point(mx, mz)) < DEEP) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private IslandGroup site(Points points, RandomSource random, double x, double z, double kind) {
        ColumnMemo.Column centre = points.point(x, z);
        double continents = points.value(CONTINENTS, centre);
        if (continents > OPEN_SEA) {
            return null;
        }
        double temperature = points.value(TEMPERATURE, centre);
        double floorHere = TerrainShape.surfaceFor(baseY(points, centre));
        if (temperature < FROZEN || floorHere > FLOOR_MAX) {
            return null;
        }
        long seed = random.nextLong();
        IslandGroup group;
        if (temperature >= WARM && kind < ATOLL_SHARE) {
            group = atoll(random, x, z, seed);
            group = group.withMotu(motuMedian(group));
        } else {
            group = isles(random, x, z, seed, temperature >= WARM ? IslandGroup.Kind.TROPICAL : IslandGroup.Kind.ROCKY);
        }
        if (group == null) {
            return null;
        }
        double footprint = group.reach() - SHAPE_EXTRA;
        for (int ring = 0; ring < 2; ring++) {
            double around = ring == 0 ? footprint + RING_MARGIN : footprint * INNER_RING;
            int count = ring == 0 ? RING_POINTS : INNER_POINTS;
            for (int k = 0; k < count; k++) {
                double angle = 2 * Math.PI * (k + 0.5 * ring) / count;
                ColumnMemo.Column point = points.point(x + Math.cos(angle) * around, z + Math.sin(angle) * around);
                if (points.value(CONTINENTS, point) > RING_COAST || TerrainShape.surfaceFor(baseY(points, point)) > FLOOR_INSIDE) {
                    return null;
                }
            }
        }
        if (nearMonument(points, x, z, footprint)) {
            return null;
        }
        return group;
    }

    private double motuMedian(IslandGroup g) {
        double[] values = new double[MOTU_SAMPLES];
        for (int i = 0; i < MOTU_SAMPLES; i++) {
            double angle = 2 * Math.PI * i / MOTU_SAMPLES;
            values[i] = around(g, Math.cos(angle), Math.sin(angle), 2);
        }
        java.util.Arrays.sort(values);
        return values[MOTU_SAMPLES / 2];
    }

    private static IslandGroup atoll(RandomSource random, double x, double z, long seed) {
        double ring = Mth.lerp(random.nextDouble(), RING_MIN, RING_MAX);
        double half = Mth.lerp(random.nextDouble(), HALF_MIN, HALF_MAX);
        double ellipse = 0.75 + 0.25 * random.nextDouble();
        double angle = 2 * Math.PI * random.nextDouble();
        double lagoon = 54 + 3 * random.nextDouble();
        int count = 1 + random.nextInt(3);
        double[] passes = new double[count];
        double first = 2 * Math.PI * random.nextDouble();
        for (int i = 0; i < count; i++) {
            passes[i] = first + 2 * Math.PI * (i + 0.3 * (random.nextDouble() - 0.5)) / count;
        }
        double passHalf = 6 + 4 * random.nextDouble();
        return IslandGroup.atoll(x, z, seed, ring, half, ellipse, angle, lagoon, passes, passHalf);
    }

    @Nullable
    private static IslandGroup isles(RandomSource random, double x, double z, long seed, IslandGroup.Kind kind) {
        boolean rocky = kind == IslandGroup.Kind.ROCKY;
        double spread = rocky ? 90 + 80 * random.nextDouble() : 95 + 75 * random.nextDouble();
        int count = rocky ? 4 + random.nextInt(5) : 3 + random.nextInt(4);
        List<IslandGroup.Isle> isles = new ArrayList<>();
        for (int tries = 0; tries < 40 && isles.size() < count; tries++) {
            boolean main = isles.isEmpty();
            double radius;
            double top;
            if (rocky) {
                radius = main ? 22 + 12 * random.nextDouble() : 8 + 12 * random.nextDouble();
                top = main ? 82 + 18 * random.nextDouble() : 68 + 20 * random.nextDouble();
            } else {
                radius = main ? 28 + 18 * random.nextDouble() : 11 + 15 * random.nextDouble();
                top = main ? 72 + 14 * random.nextDouble() : 64 + 9 * random.nextDouble();
            }
            double distance = main ? 0.3 * spread * random.nextDouble() : spread * (0.35 + 0.65 * Math.sqrt(random.nextDouble()));
            double angle = 2 * Math.PI * random.nextDouble();
            double ix = x + Math.cos(angle) * distance;
            double iz = z + Math.sin(angle) * distance;
            boolean free = true;
            for (IslandGroup.Isle other : isles) {
                if (Math.hypot(other.x() - ix, other.z() - iz) - other.radius() - radius < (rocky ? 9 : 12)) {
                    free = false;
                    break;
                }
            }
            if (free) {
                isles.add(new IslandGroup.Isle(ix, iz, radius, top, 1000 + 7919 * isles.size()));
            }
        }
        if (isles.size() < (rocky ? 3 : 2)) {
            return null;
        }
        double shelf = rocky ? 0 : 53 + 4 * random.nextDouble();
        double shelfReach = rocky ? LEDGE_WIDTH : 26 + 14 * random.nextDouble();
        return IslandGroup.isles(kind, x, z, seed, isles.toArray(new IslandGroup.Isle[0]), shelf, shelfReach);
    }

    double noise(double x, double y, double z) {
        NormalNoise noise = noise();
        return noise == null ? 0 : noise.getValue(x, y, z);
    }

    public double floor(int x, int z) {
        Points points = points();
        return TerrainShape.surfaceFor(baseY(points, points.point(x, z)));
    }

    public double continents(double x, double z) {
        Points points = points();
        return points.value(CONTINENTS, points.point(x, z));
    }

    private static double baseY(Points points, ColumnMemo.Column point) {
        return 128 * (1 + points.value(LAND, point));
    }

    public static final class Shape {
        public double height;
        public double biome;
        public double inland;
        public boolean sand;
        public boolean gravel;
        public boolean reef;
        public double floor;
    }

    private static final class Sample {
        private int x;
        private int z;
        private boolean filled;
        private double lift;
        private double strength;
        private double biome;
        private final Shape shape = new Shape();
        private int cellX;
        private int cellZ;
        private boolean cellKnown;
        @Nullable
        private IslandGroup group;
    }
}

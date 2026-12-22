package com.mrlacar.terrains.worldgen.karst;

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
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class KarstField extends LandformField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("karst"));
    public static final List<String> INPUTS = List.of("strength", "base", "rivers", "wet");
    public static final List<Landform.Output> OUTPUTS = List.of(new Landform.Output("towers", -64, 1.5), new Landform.Output("near", 0, 2),
            new Landform.Output("pit", 0, 1), new Landform.Output("lift", -2, 2));
    static final int STRENGTH = 0;
    static final int BASE = 1;
    static final int RIVERS = 2;
    static final int WET = 3;
    private static final int TOWERS = 0;
    private static final int NEAR = 1;
    private static final int PIT = 2;
    private static final int LIFT = 3;

    public static final double VALLEY_BASE = 64.6;
    public static final double VALLEY_SLOPE = 0.1;
    static final double KINK = 0.9;
    static final double WATER_BED = 60.2;
    public static final double FAR = -64;
    static final double DENSITY_MAX = 1.5;

    public static final int CELL = 54;
    static final float CHANCE = 0.75f;
    static final double JITTER = 0.66;
    public static final double STRENGTH_MIN = 0.827;
    static final double RIVER_MIN = -0.62;
    static final double HEIGHT_MIN = 40;
    static final double HEIGHT_MAX = 88;
    static final double RADIUS_MIN = 7.5;
    static final double RADIUS_BY_HEIGHT = 0.11;
    static final double RADIUS_MORE = 4.5;
    static final double REACH_MAX = CELL * 1.5 - 18;
    static final double SEA = 62;
    static final double LOW_AT_EDGE = 0.5;
    static final double EDGE_FELT = 48;
    static final int EDGE_POINTS = 6;
    static final double EDGE_FROM = 0.35;
    static final double FLARE = 4.5;
    static final double FLARE_BY_RADIUS = 0.28;
    static final double STEEPER = 0.55;

    public static final int PIT_CELL = 512;
    static final int PIT_MARGIN = 24;
    static final int PIT_TRIES = 28;
    static final double PIT_RADIUS_MIN = 31;
    static final double PIT_RADIUS_MAX = 44;
    static final int PIT_FLOOR_MIN = 5;
    static final int PIT_FLOOR_MAX = 15;
    static final double PIT_STRENGTH_CENTRE = 0.995;
    static final double PIT_STRENGTH_RING = 0.898;
    static final double PIT_BASE_MIN = 65.5;
    static final double PIT_RIVER_MIN = -0.45;
    static final int PIT_RING = 12;
    static final double PIT_RING_BEYOND = 10;
    public static final double PIT_FULL = 8;
    static final double PIT_FADE = 22;

    private static final long TOWER_SALT = 0x6B61727374L;
    private static final long PIT_SALT = 0x7369_6E6B_686FL;

    private final Map<Long, Optional<KarstTower>> towers = new ConcurrentHashMap<>();
    private final Map<Long, KarstTower[]> around = new ConcurrentHashMap<>();
    private final Map<Long, Optional<KarstPit>> pits = new ConcurrentHashMap<>();
    private final ThreadLocal<Sample> last = ThreadLocal.withInitial(Sample::new);

    public KarstField(NormalNoise noise, DensityFunction[] inputs) {
        super(noise, inputs);
    }

    @Nullable
    public static KarstField find(RandomState random) {
        return (KarstField) Landform.KARST.find(random);
    }

    @Override
    public double value(int output, int x, int y, int z) {
        return switch (output) {
            case TOWERS -> towerDensity(x, y, z);
            case NEAR -> near(x, z);
            case PIT -> pit(x, z);
            case LIFT -> lift(x, z);
            default -> 0;
        };
    }

    private double near(int x, int z) {
        double near = 0;
        for (KarstTower tower : towersAround(x, z)) {
            if (tower.reaches(x, z, 0)) {
                near = 1;
                for (KarstTower.Pillar pillar : tower.pillars) {
                    double dx = x - pillar.x();
                    double dz = z - pillar.z();
                    if (pillar.distance(dx, dz, pillar.foot()) < pillar.wall(pillar.lobe(dx, dz), pillar.foot()) + 1) {
                        return 2;
                    }
                }
            }
        }
        return near;
    }

    private double towerDensity(int x, int y, int z) {
        Sample sample = this.last.get();
        if (!sample.filled || sample.x != x || sample.z != z) {
            sample.read(towersAround(x, z), x, z);
        }
        double best = FAR;
        for (int i = 0; i < sample.count; i++) {
            best = Math.max(best, density(sample, i, y));
        }
        return Math.min(best, DENSITY_MAX);
    }

    private double density(Sample sample, int i, int y) {
        KarstTower.Pillar pillar = sample.pillars[i];
        double dx = sample.x - pillar.x();
        double dz = sample.z - pillar.z();
        double d = pillar.distance(dx, dz, y);
        double radius = pillar.wall(sample.lobes[i], y);
        double wall = (radius - d) * KarstTower.WALL_SLOPE;
        if (wall > KarstTower.ROUGH_FROM && wall < KarstTower.ROUGH_TO) {
            NormalNoise noise = noise();
            if (noise != null) {
                wall += KarstTower.WALL_SLOPE * KarstTower.ROUGHNESS * noise.getValue(sample.x * 1.35, y * 1.7, sample.z * 1.35);
            }
        }
        double q = d / Math.max(1, radius);
        double cap = (pillar.top() - pillar.drop() * Math.min(2, q * q) - y) * KarstTower.CAP_SLOPE;
        return Math.min(wall, cap);
    }

    private double pit(int x, int z) {
        double most = 0;
        for (KarstPit pit : pitsNear(x, z, x, z, PIT_FULL + PIT_FADE)) {
            double d = Math.hypot(x - pit.x(), z - pit.z()) - pit.reach() - PIT_FULL;
            most = Math.max(most, 1 - smooth(0, PIT_FADE, d));
        }
        return most;
    }

    KarstTower[] towersAround(int x, int z) {
        int cellX = Math.floorDiv(x, CELL);
        int cellZ = Math.floorDiv(z, CELL);
        Long key = cell(cellX, cellZ);
        KarstTower[] known = this.around.get(key);
        if (known == null) {
            if (this.around.size() >= MAX_CELLS) {
                this.around.clear();
            }
            List<KarstTower> found = new ArrayList<>();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    KarstTower tower = tower(cellX + dx, cellZ + dz);
                    if (tower != null) {
                        found.add(tower);
                    }
                }
            }
            known = found.toArray(new KarstTower[0]);
            this.around.put(key, known);
        }
        return known;
    }

    public List<KarstTower> towersTouching(ChunkPos chunk) {
        int minX = chunk.getMinBlockX();
        int minZ = chunk.getMinBlockZ();
        List<KarstTower> found = new ArrayList<>(2);
        for (int cellZ = Math.floorDiv(minZ, CELL) - 1; cellZ <= Math.floorDiv(minZ + 15, CELL) + 1; cellZ++) {
            for (int cellX = Math.floorDiv(minX, CELL) - 1; cellX <= Math.floorDiv(minX + 15, CELL) + 1; cellX++) {
                KarstTower tower = tower(cellX, cellZ);
                if (tower != null && tower.touches(minX, minZ, minX + 15, minZ + 15)) {
                    found.add(tower);
                }
            }
        }
        return found;
    }

    @Nullable
    public KarstTower tower(int cellX, int cellZ) {
        Long key = cell(cellX, cellZ);
        Optional<KarstTower> known = this.towers.get(key);
        if (known == null) {
            if (this.towers.size() >= MAX_CELLS) {
                this.towers.clear();
            }
            known = Optional.ofNullable(planTower(cellX, cellZ));
            this.towers.put(key, known);
        }
        return known.orElse(null);
    }

    private double lift(int x, int z) {
        Points points = points();
        ColumnMemo.Column point = points.point(x, z);
        double strength = points.value(STRENGTH, point);
        if (strength <= 0) {
            return 0;
        }
        double base = baseY(points, point);
        double target = TerrainShape.surfaceFor(floor(base));
        if (target > WATER_BED) {
            double wet = points.value(WET, point);
            if (wet > 0) {
                target = Mth.lerp(wet * (1 - pit(x, z)), target, WATER_BED);
            }
        }
        return TerrainShape.liftTowards(base, target, strength);
    }

    private static double floor(double base) {
        double over = base - VALLEY_BASE;
        if (over >= KINK) {
            return VALLEY_BASE + VALLEY_SLOPE * over;
        }
        double bend = Math.max(0, over + KINK);
        return base - (1 - VALLEY_SLOPE) * bend * bend / (4 * KINK);
    }

    private static double valley(double base, double strength) {
        return Mth.lerp(strength, TerrainShape.surfaceFor(base), TerrainShape.surfaceFor(floor(base)));
    }

    private double baseY(Points points, ColumnMemo.Column point) {
        return 128 * (1 + points.value(BASE, point));
    }

    @Nullable
    private KarstTower planTower(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        RandomSource random = random(noise, cellX, cellZ, TOWER_SALT);
        if (random.nextFloat() >= CHANCE) {
            return null;
        }
        double x = (cellX + 0.5 + JITTER * (random.nextDouble() - 0.5)) * CELL;
        double z = (cellZ + 0.5 + JITTER * (random.nextDouble() - 0.5)) * CELL;
        Points points = points();
        ColumnMemo.Column point = points.point(x, z);
        double strength = points.value(STRENGTH, point);
        if (strength < STRENGTH_MIN || points.value(RIVERS, point) < RIVER_MIN) {
            return null;
        }
        double size = random.nextDouble();
        float kind = random.nextFloat();
        double height = Mth.lerp(size, HEIGHT_MIN, HEIGHT_MAX) * Mth.lerp(smooth(EDGE_FROM, 1, inside(points, x, z)), LOW_AT_EDGE, 1);
        double radius = RADIUS_MIN + RADIUS_BY_HEIGHT * height + RADIUS_MORE * random.nextDouble();
        double stretch = 1 + 0.2 * random.nextDouble();
        int more = random.nextFloat() < 0.4f ? 1 : 0;
        if (kind < 0.2f) {
            radius *= 0.62;
            more = 0;
        } else if (kind < 0.42f) {
            stretch = 1.35 + 0.6 * random.nextDouble();
            radius *= 0.9;
        } else if (kind < 0.6f) {
            radius *= 1.22;
            height *= 0.92;
            more = 1 + random.nextInt(2);
        }
        for (KarstPit pit : pitsNear(x, z, x, z, REACH_MAX)) {
            if (Math.hypot(pit.x() - x, pit.z() - z) < pit.reach() + radius * Math.sqrt(stretch) * 1.2 + KarstField.PIT_FULL + FLARE + FLARE_BY_RADIUS * radius) {
                return null;
            }
        }
        double foot = Math.max(SEA, valley(baseY(points, point), strength));
        KarstTower.Pillar[] pillars = new KarstTower.Pillar[1 + more];
        pillars[0] = pillar(random, x, z, radius, foot, height, stretch);
        double around = random.nextDouble() * Mth.TWO_PI;
        for (int i = 1; i <= more; i++) {
            around += 1.8 + 1.6 * random.nextDouble();
            double far = radius * (0.85 + 0.45 * random.nextDouble());
            double share = 0.5 + 0.35 * random.nextDouble();
            pillars[i] = pillar(random, x + Math.cos(around) * far, z + Math.sin(around) * far, radius * (0.45 + 0.3 * random.nextDouble()), foot,
                    height * share, 1 + 0.25 * random.nextDouble());
        }
        KarstTower tower = new KarstTower(x, z, foot, strength, pillars);
        if (tower.reach > REACH_MAX) {
            tower = tower.steeper(STEEPER);
        }
        return tower.reach > REACH_MAX ? new KarstTower(x, z, foot, strength, new KarstTower.Pillar[]{pillar(random, x, z, Math.min(radius, 18), foot, height, 1.1)})
                : tower;
    }

    private static double inside(Points points, double x, double z) {
        double inside = 0;
        for (int k = 0; k < EDGE_POINTS; k++) {
            double angle = k * Mth.TWO_PI / EDGE_POINTS;
            inside += points.value(STRENGTH, points.point(x + Math.cos(angle) * EDGE_FELT, z + Math.sin(angle) * EDGE_FELT));
        }
        return inside / EDGE_POINTS;
    }

    private static KarstTower.Pillar pillar(RandomSource random, double x, double z, double radius, double foot, double height, double stretch) {
        double angle = random.nextDouble() * Mth.TWO_PI;
        double leanAngle = random.nextDouble() * Mth.TWO_PI;
        double lean = 0.07 * random.nextDouble() * random.nextDouble();
        return new KarstTower.Pillar(x, z, radius, foot, foot + height, Math.cos(leanAngle) * lean, Math.sin(leanAngle) * lean, stretch, Math.cos(angle), Math.sin(angle),
                random.nextFloat() * Mth.TWO_PI, random.nextFloat() * Mth.TWO_PI, FLARE + FLARE_BY_RADIUS * radius, 3 + 0.35 * radius + 4 * random.nextDouble());
    }

    public List<KarstPit> pitsTouching(ChunkPos chunk) {
        return pitsNear(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ(), 1);
    }

    private List<KarstPit> pitsNear(double minX, double minZ, double maxX, double maxZ, double beyond) {
        double far = PIT_RADIUS_MAX * (1 + KarstPit.WOBBLE + KarstPit.ROUGH) + 2 + beyond;
        int fromX = Math.floorDiv(Mth.floor(minX - far), PIT_CELL);
        int toX = Math.floorDiv(Mth.floor(maxX + far), PIT_CELL);
        int fromZ = Math.floorDiv(Mth.floor(minZ - far), PIT_CELL);
        int toZ = Math.floorDiv(Mth.floor(maxZ + far), PIT_CELL);
        List<KarstPit> found = List.of();
        for (int cellZ = fromZ; cellZ <= toZ; cellZ++) {
            for (int cellX = fromX; cellX <= toX; cellX++) {
                KarstPit pit = pitInCell(cellX, cellZ);
                if (pit != null) {
                    double dx = Math.max(0, Math.max(minX - pit.x(), pit.x() - maxX));
                    double dz = Math.max(0, Math.max(minZ - pit.z(), pit.z() - maxZ));
                    if (Math.hypot(dx, dz) < pit.reach() + beyond) {
                        if (found.isEmpty()) {
                            found = new ArrayList<>(2);
                        }
                        found.add(pit);
                    }
                }
            }
        }
        return found;
    }

    @Nullable
    public KarstPit pitInCell(int cellX, int cellZ) {
        Long key = cell(cellX, cellZ);
        Optional<KarstPit> known = this.pits.get(key);
        if (known == null) {
            if (this.pits.size() >= MAX_CELLS) {
                this.pits.clear();
            }
            known = Optional.ofNullable(planPit(cellX, cellZ));
            this.pits.put(key, known);
        }
        return known.orElse(null);
    }

    @Nullable
    private KarstPit planPit(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        RandomSource random = random(noise, cellX, cellZ, PIT_SALT);
        Points points = points();
        double radius = Mth.lerp(random.nextDouble(), PIT_RADIUS_MIN, PIT_RADIUS_MAX);
        for (int i = 0; i < PIT_TRIES; i++) {
            double x = cellX * PIT_CELL + PIT_MARGIN + random.nextDouble() * (PIT_CELL - 2 * PIT_MARGIN);
            double z = cellZ * PIT_CELL + PIT_MARGIN + random.nextDouble() * (PIT_CELL - 2 * PIT_MARGIN);
            if (points.value(STRENGTH, points.point(x, z)) < PIT_STRENGTH_CENTRE) {
                continue;
            }
            if (fits(points, x, z, radius + PIT_RING_BEYOND) && fits(points, x, z, radius * 0.5)) {
                double angle = random.nextDouble() * Mth.TWO_PI;
                double far = radius * (0.1 + 0.2 * random.nextDouble());
                return new KarstPit(x, z, radius, PIT_FLOOR_MIN + random.nextInt(PIT_FLOOR_MAX - PIT_FLOOR_MIN + 1), random.nextFloat() * Mth.TWO_PI,
                        random.nextFloat() * Mth.TWO_PI, random.nextFloat() * Mth.TWO_PI, x + Math.cos(angle) * far, z + Math.sin(angle) * far,
                        radius * (0.2 + 0.1 * random.nextDouble()), random.nextLong());
            }
        }
        return null;
    }

    private boolean fits(Points points, double x, double z, double radius) {
        for (int k = 0; k < PIT_RING; k++) {
            double angle = Mth.TWO_PI * k / PIT_RING;
            ColumnMemo.Column point = points.point(x + Math.cos(angle) * radius, z + Math.sin(angle) * radius);
            if (points.value(STRENGTH, point) < PIT_STRENGTH_RING || points.value(RIVERS, point) < PIT_RIVER_MIN || baseY(points, point) < PIT_BASE_MIN) {
                return false;
            }
        }
        return true;
    }

    private static final class Sample {
        private static final int MOST = 9 * 3;
        private final KarstTower.Pillar[] pillars = new KarstTower.Pillar[MOST];
        private final double[] lobes = new double[MOST];
        private int count;
        private int x;
        private int z;
        private boolean filled;

        private void read(KarstTower[] towers, int x, int z) {
            this.x = x;
            this.z = z;
            this.filled = true;
            this.count = 0;
            for (KarstTower tower : towers) {
                if (tower.reaches(x, z, 0)) {
                    for (KarstTower.Pillar pillar : tower.pillars) {
                        this.pillars[this.count] = pillar;
                        this.lobes[this.count] = pillar.lobe(x - pillar.x(), z - pillar.z());
                        this.count++;
                    }
                }
            }
        }
    }
}

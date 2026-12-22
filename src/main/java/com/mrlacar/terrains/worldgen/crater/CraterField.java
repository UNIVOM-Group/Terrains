package com.mrlacar.terrains.worldgen.crater;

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
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class CraterField extends LandformField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("crater"));
    public static final List<String> INPUTS = List.of("land", "continents", "erosion", "flatness", "rivers", "lake", "busy");
    public static final List<Landform.Output> OUTPUTS = List.of(new Landform.Output("lift", -2, 2), new Landform.Output("strength", 0, 1),
            new Landform.Output("biome", 0, 1));
    private static final int LAND = 0;
    private static final int CONTINENTS = 1;
    private static final int EROSION = 2;
    private static final int FLATNESS = 3;
    private static final int RIVERS = 4;
    private static final int LAKE = 5;
    private static final int BUSY = 6;
    private static final int LIFT = 0;
    private static final int STRENGTH = 1;
    private static final int BIOME = 2;
    public static final double ALIEN = 1;
    public static final double BLAST = 0.25;
    public static final double BLAST_SHARE = 1.6;
    public static final double BLAST_WOBBLE = 0.08;
    public static final double BLAST_RIPPLE = 0.04;
    static final double BLAST_RIPPLE_RADIUS = 48;

    public static final int NONE = 0;
    public static final int FLOOR = 1;
    public static final int POOL = 2;
    public static final int WALL = 3;
    public static final int RIM = 4;
    public static final int EJECTA = 5;
    public static final int PIT_FLOOR = 6;
    public static final int PIT_WALL = 7;
    public static final int PIT_RIM = 8;

    public static final int CELL = 2560;
    static final int TILE = CELL / 4;
    static final double REACH_MAX = 122;
    static final int TILE_REACH = (int) REACH_MAX + 2;
    static final double SPACING = 1024;
    static final double SPACING_GAP = 32;
    static final double CONFLICT = Math.max(SPACING, 2 * REACH_MAX + SPACING_GAP);
    static final int CANDIDATES = 96;
    static final double KEEP = 0.55;
    static final double INLAND = -0.05;
    static final double RING_INLAND = -0.1;
    static final double MOUNTAINS = -0.3;
    public static final double FLAT = 0.5;
    static final double FLAT_SHARE = 0.06;
    static final double RIVER_MIN = -0.55;
    static final double LAKE_MAX = 0.3;
    static final double BUSY_MAX = 1.0e-3;
    static final double MEDIAN_MIN = 63;
    static final double MEDIAN_MAX = 150;
    static final double UNEVEN_MAX = 30;
    static final double RING_DIP = 8;
    static final int RING = 24;
    static final double[][] BANDS = {{0.5, 0, 8}, {1, 0.5, 16}, {1, 1, 24}};
    static final double BAND_BEYOND = 24;

    static final double RADIUS_MIN = 50;
    static final double RADIUS_MAX = 65;
    static final double FLOOR_SHARE = 0.52;
    static final double RIM_MIN = 7;
    static final double RIM_MORE = 4;
    static final double WALL_MIN = 12;
    static final double RISE_MAX = 20;
    static final double DEPTH_SHARE = 0.1;
    static final double FLOOR_MIN = 65;
    static final double FLOOR_BELOW = 10;
    static final double EJECTA_SHARE = 0.45;
    static final double RIM_WOBBLE = 0.05;
    static final double FLOOR_WOBBLE = 0.08;
    static final double CREST_WOBBLE = 0.2;
    static final double WOBBLE_RADIUS = 16;
    static final double WALL_POWER = 2.0;
    static final double CREST_ROUND = 5;
    static final double OUTER_SLOPE = 0.45;
    static final double BUMPS = 0.9;
    static final double INNER_FROM = 2;
    static final double INNER_TO = 7;
    static final double RIM_BAND_IN = 3;
    static final double RIM_BAND_OUT = 5;
    static final double EJECTA_FADE = 0.45;
    static final double BIOME_BEYOND = 2;

    static final int PITS_MIN = 2;
    static final int PITS_MORE = 2;
    static final double PIT_FROM = 1.1;
    static final double PIT_RADIUS_MIN = 4.5;
    static final double PIT_RADIUS_MORE = 3;
    static final double PIT_DEPTH = 0.34;
    static final double PIT_RIM_SHARE = 0.13;
    static final double PIT_RISE_MIN = 1.2;
    static final double PIT_FLOOR_SHARE = 0.38;
    static final double PIT_REACH = 1.9;
    static final double PIT_GROUND_MIN = 66;
    static final double PIT_FLOOR_MIN = 64;
    static final double PIT_SLOPE_MAX = 0.6;
    static final double PIT_WOBBLE = 0.08;

    static final int POOLS_MIN = 1;
    static final int POOLS_MORE = 3;
    static final double POOL_RADIUS_MIN = 3.5;
    static final double POOL_RADIUS_MORE = 3;
    static final double POOL_WALL = 0.12;
    public static final double POOL_WOBBLE = 0.15;
    public static final double POOL_BANK = 1.4;

    static final double METEOR_ALONG_MIN = 12;
    static final double METEOR_ALONG_MORE = 2;
    static final double METEOR_ACROSS_MIN = 0.54;
    static final double METEOR_ACROSS_MORE = 0.08;
    static final double METEOR_UP_MIN = 0.48;
    static final double METEOR_UP_MORE = 0.06;
    static final double METEOR_PITCH_MIN = 24;
    static final double METEOR_PITCH_MORE = 8;
    static final double METEOR_EXPOSED_MIN = 9.5;
    static final double METEOR_EXPOSED_MORE = 1.5;
    static final double METEOR_SHIFT = 4;
    static final double CLEFT_MIN = 1.2;
    static final double CLEFT_MORE = 0.6;
    static final int FACETS = 4;
    public static final double HEAVE_FRONT = 3.5;
    public static final double HEAVE_BACK = 1.0;
    public static final double HEAVE_REACH_FRONT = 9;
    public static final double HEAVE_REACH_BACK = 5;
    static final double HEAVE_WOBBLE = 0.25;
    static final int PLATES_MIN = 3;
    static final int PLATES_MORE = 2;
    static final double PLATE_SPREAD = 100;
    static final double PLATE_LENGTH_MIN = 5;
    static final double PLATE_LENGTH_MORE = 3;
    static final double PLATE_WIDTH_MIN = 5;
    static final double PLATE_WIDTH_MORE = 3;
    static final double PLATE_RAISE_MIN = 3;
    static final double PLATE_RAISE_MORE = 2;
    static final int CRACKS_MIN = 3;
    static final int CRACKS_MORE = 3;
    static final double CRACK_LENGTH_MIN = 8;
    static final double CRACK_LENGTH_MORE = 6;
    static final int PIECES_MIN = 2;
    static final int PIECES_MORE = 2;
    static final double PIECE_SPREAD = 150;
    static final int FREE_ROOTS_MIN = 2;
    static final int FREE_ROOTS_MORE = 2;
    static final int CLUSTERS_MIN = 5;
    static final int CLUSTERS_MORE = 4;
    static final int GIANTS_MIN = 3;
    static final int GIANTS_MORE = 4;
    static final int GIANT_HEIGHT_MIN = 14;
    static final int GIANT_HEIGHT_MORE = 9;
    static final int ISLANDS_MIN = 3;
    static final int ISLANDS_MORE = 4;
    static final double ISLAND_RADIUS_MIN = 2.6;
    static final double ISLAND_RADIUS_MORE = 3.0;
    static final double ISLAND_FUNGUS = 4.2;
    static final double ISLAND_LIFT_MIN = 7;
    static final double ISLAND_LIFT_MORE = 9;

    private static final long SALT = 0x6372617465724CL;

    private final Map<Long, Optional<Crater>> planned = new ConcurrentHashMap<>();
    private final Map<Long, Optional<Crater>> craters = new ConcurrentHashMap<>();
    private final ThreadLocal<Sample> last = ThreadLocal.withInitial(Sample::new);

    public CraterField(NormalNoise noise, DensityFunction[] inputs) {
        super(noise, inputs);
    }

    @Nullable
    public static CraterField find(RandomState random) {
        return (CraterField) Landform.CRATER.find(random);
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
            int tileX = Math.floorDiv(x, TILE);
            int tileZ = Math.floorDiv(z, TILE);
            if (!sample.cellKnown || sample.cellX != tileX || sample.cellZ != tileZ) {
                sample.near = near(tileX, tileZ);
                sample.cellX = tileX;
                sample.cellZ = tileZ;
                sample.cellKnown = true;
            }
            for (Crater crater : sample.near) {
                if (crater.reaches(x, z, x, z)) {
                    read(sample, crater);
                    break;
                }
            }
        }
        return sample;
    }

    private void read(Sample sample, Crater crater) {
        Shape shape = sample.shape;
        shape(crater, sample.x, sample.z, shape);
        if (shape.weight <= 0 && shape.ejecta <= 0) {
            sample.biome = shape.biome;
            return;
        }
        Points points = points();
        double base = baseY(points, points.point(sample.x, sample.z));
        double natural = TerrainShape.surfaceFor(base);
        double target = Mth.lerp(shape.weight, natural + shape.ejecta, shape.inner);
        sample.strength = shape.weight;
        sample.lift = (TerrainShape.baseFor(target) - base) / 128;
        sample.biome = shape.biome;
    }

    public void shape(Crater c, int x, int z, Shape out) {
        out.inner = 0;
        out.weight = 0;
        out.ejecta = 0;
        out.biome = 0;
        out.zone = NONE;
        out.slope = 0;
        out.rel = 10;
        out.pool = null;
        out.poolRho = 10;
        out.pit = null;
        double px = x + 0.5;
        double pz = z + 0.5;
        double dx = px - c.x;
        double dz = pz - c.z;
        double r2 = dx * dx + dz * dz;
        if (r2 <= c.mainReach * c.mainReach) {
            main(c, px, pz, dx, dz, Math.sqrt(r2), out);
        }
        for (Crater.Pit pit : c.pits) {
            double ex = px - pit.x();
            double ez = pz - pit.z();
            double far = pit.radius() * PIT_REACH;
            double d2 = ex * ex + ez * ez;
            if (d2 < far * far) {
                pit(pit, ex, ez, Math.sqrt(d2), out);
                break;
            }
        }
        blast(c, px, pz, dx, dz, out);
    }

    private void blast(Crater c, double px, double pz, double dx, double dz, Shape out) {
        if (out.biome != 0) {
            return;
        }
        double r2 = dx * dx + dz * dz;
        if (r2 > c.blastReach * c.blastReach) {
            return;
        }
        double r = Math.sqrt(r2);
        double ca = r < 1.0e-6 ? 1 : dx / r;
        double sa = r < 1.0e-6 ? 0 : dz / r;
        if (r > blastEdge(c, ca, sa)) {
            return;
        }
        Points points = points();
        if (clear(points, points.point(px, pz))) {
            out.biome = BLAST;
        }
    }

    public double blastEdge(Crater c, double ca, double sa) {
        return blastEdge(c.x, c.z, c.radius, ca, sa);
    }

    private double blastEdge(double x, double z, double radius, double ca, double sa) {
        double ripple = noise(x + ca * BLAST_RIPPLE_RADIUS + 7000, 990, z + sa * BLAST_RIPPLE_RADIUS);
        return radius * BLAST_SHARE * (1 + BLAST_WOBBLE * around(x, z, ca, sa, 4) + BLAST_RIPPLE * ripple);
    }

    
    @Nullable
    public Crater craterAt(int x, int z) {
        for (Crater crater : near(Math.floorDiv(x, TILE), Math.floorDiv(z, TILE))) {
            if (crater.reaches(x, z, x, z)) {
                return crater;
            }
        }
        return null;
    }

    private void main(Crater c, double px, double pz, double dx, double dz, double r, Shape out) {
        double ca = r < 1.0e-6 ? 1 : dx / r;
        double sa = r < 1.0e-6 ? 0 : dz / r;
        double rim = c.radius * (1 + RIM_WOBBLE * around(c.x, c.z, ca, sa, 0));
        double floorRadius = c.floorRadius * (1 + FLOOR_WOBBLE * around(c.x, c.z, ca, sa, 1));
        double ground = c.ground(Math.atan2(dz, dx));
        double rise = c.rimRise * (1 + CREST_WOBBLE * around(c.x, c.z, ca, sa, 2));
        double crest = ground + rise;
        double span = Math.max(8, rim - floorRadius);
        double wallRise = Math.max(1, crest - c.floor);
        double inner;
        if (r <= floorRadius) {
            inner = c.floor + BUMPS * noise(px * 0.06, 930, pz * 0.06);
        } else {
            double t = (r - floorRadius) / span;
            double wall = r <= rim ? c.floor + wallRise * Math.pow(t, WALL_POWER) : crest + WALL_POWER * wallRise / span * (r - rim);
            double outer = crest - OUTER_SLOPE * (r - rim);
            inner = smoothMin(wall, outer, CREST_ROUND);
            if (r < rim) {
                out.slope = WALL_POWER * wallRise / span * Math.pow(Math.min(1, t), WALL_POWER - 1);
            }
        }
        out.rel = r / rim;
        out.weight = 1 - smooth(rim - INNER_FROM, rim + INNER_TO, r);
        if (r > rim - INNER_TO) {
            double beyond = Math.max(r, rim);
            double q = rim / beyond;
            out.ejecta = rise * q * q * q * (1 - smooth(rim + EJECTA_FADE * c.ejecta, rim + c.ejecta, r));
        }
        out.biome = r <= rim + BIOME_BEYOND ? ALIEN : 0;
        if (r <= floorRadius) {
            out.zone = FLOOR;
        } else if (r <= rim - RIM_BAND_IN) {
            out.zone = WALL;
        } else if (r <= rim + RIM_BAND_OUT) {
            out.zone = RIM;
        } else if (r <= rim + c.ejecta) {
            out.zone = EJECTA;
        }
        if (r < c.floorRadius * (1 + FLOOR_WOBBLE) + 2) {
            for (Crater.Pool pool : c.pools) {
                double rho = poolRho(pool, px, pz);
                if (rho < out.poolRho) {
                    out.poolRho = rho;
                    out.pool = pool;
                }
            }
            Crater.Pool pool = out.pool;
            if (pool != null && out.poolRho < 1) {
                double rho = out.poolRho;
                inner = Math.min(inner, pool.level() + 0.6 - (pool.depth() + 0.6) * (1 - rho * rho));
                out.zone = POOL;
            }
        }
        out.inner = inner + heave(c, px, pz);
    }

    private void pit(Crater.Pit pit, double ex, double ez, double d, Shape out) {
        double ca = d < 1.0e-6 ? 1 : ex / d;
        double sa = d < 1.0e-6 ? 0 : ez / d;
        double r = pit.radius() * (1 + PIT_WOBBLE * around(pit.x(), pit.z(), ca, sa, 3));
        double floorRadius = r * PIT_FLOOR_SHARE;
        double span = Math.max(2, r - floorRadius);
        double rise = pit.crest() - pit.floor();
        double inner;
        if (d <= floorRadius) {
            inner = pit.floor();
        } else {
            double t = (d - floorRadius) / span;
            double wall = d <= r ? pit.floor() + rise * Math.pow(t, 1.6) : pit.crest() + 1.6 * rise / span * (d - r);
            double outer = pit.crest() - OUTER_SLOPE * (d - r);
            inner = smoothMin(wall, outer, Math.min(CREST_ROUND, 0.25 * r + 1));
        }
        inner += out.ejecta;
        double weight = 1 - smooth(r - 1, r + 4, d);
        double q = r / Math.max(d, r);
        double ejecta = pit.rise() * q * q * q * (1 - smooth(r * 1.3, r * PIT_REACH, d));
        double combined = 1 - (1 - weight) * (1 - out.weight);
        if (combined > 1.0e-9) {
            out.inner = ((1 - weight) * out.weight * out.inner + weight * inner) / combined;
        }
        out.weight = combined;
        out.ejecta += ejecta;
        out.pit = pit;
        int zone = d <= floorRadius + 1 ? PIT_FLOOR : d <= r - 1 ? PIT_WALL : d <= r + 3 ? PIT_RIM : NONE;
        if (zone != NONE) {
            out.zone = zone;
            out.rel = d / r;
        }
    }

    public double poolRho(Crater.Pool pool, double px, double pz) {
        double ex = px - pool.x();
        double ez = pz - pool.z();
        double d = Math.sqrt(ex * ex + ez * ez);
        if (d > pool.radius() * (1 + POOL_WOBBLE) * POOL_BANK + 2) {
            return 10;
        }
        double ca = d < 1.0e-6 ? 1 : ex / d;
        double sa = d < 1.0e-6 ? 0 : ez / d;
        double spread = Math.max(4, pool.radius() * 0.5);
        double radius = pool.radius() * (1 + POOL_WOBBLE * noise(pool.x() + ca * spread, 940, pool.z() + sa * spread));
        return d / radius;
    }

    private static double smoothMin(double a, double b, double k) {
        double h = Math.max(k - Math.abs(a - b), 0) / k;
        return Math.min(a, b) - h * h * k * 0.25;
    }

    private double around(double x, double z, double c, double s, int k) {
        return noise(x + c * WOBBLE_RADIUS + 1000 * k, 900 + 13 * k, z + s * WOBBLE_RADIUS);
    }

    @Nullable
    public Crater craterInCell(int cellX, int cellZ) {
        Long key = cell(cellX, cellZ);
        Optional<Crater> known = this.craters.get(key);
        if (known == null) {
            if (this.craters.size() >= MAX_CELLS) {
                this.craters.clear();
            }
            known = Optional.ofNullable(keep(cellX, cellZ));
            this.craters.put(key, known);
        }
        return known.orElse(null);
    }

    @Nullable
    private Crater keep(int cellX, int cellZ) {
        Crater crater = planned(cellX, cellZ);
        if (crater == null) {
            return null;
        }
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                double nearX = Mth.clamp(crater.x, (cellX + dx) * (double) CELL, (cellX + dx + 1) * (double) CELL);
                double nearZ = Mth.clamp(crater.z, (cellZ + dz) * (double) CELL, (cellZ + dz + 1) * (double) CELL);
                if (dx == 0 && dz == 0 || Math.hypot(nearX - crater.x, nearZ - crater.z) >= CONFLICT) {
                    continue;
                }
                Crater other = planned(cellX + dx, cellZ + dz);
                if (other != null && other.seed > crater.seed
                        && Math.hypot(other.x - crater.x, other.z - crater.z) < Math.max(SPACING, other.outerReach + crater.outerReach + SPACING_GAP)) {
                    return null;
                }
            }
        }
        return crater;
    }

    @Nullable
    private Crater planned(int cellX, int cellZ) {
        Long key = cell(cellX, cellZ);
        Optional<Crater> known = this.planned.get(key);
        if (known == null) {
            if (this.planned.size() >= MAX_CELLS) {
                this.planned.clear();
            }
            known = Optional.ofNullable(plan(cellX, cellZ));
            this.planned.put(key, known);
        }
        return known.orElse(null);
    }

    private Crater[] near(int tileX, int tileZ) {
        int fromX = Math.floorDiv(tileX * TILE - TILE_REACH, CELL);
        int fromZ = Math.floorDiv(tileZ * TILE - TILE_REACH, CELL);
        int toX = Math.floorDiv((tileX + 1) * TILE + TILE_REACH, CELL);
        int toZ = Math.floorDiv((tileZ + 1) * TILE + TILE_REACH, CELL);
        Crater[] found = new Crater[4];
        int count = 0;
        for (int cz = fromZ; cz <= toZ; cz++) {
            for (int cx = fromX; cx <= toX; cx++) {
                Crater crater = craterInCell(cx, cz);
                if (crater != null) {
                    found[count++] = crater;
                }
            }
        }
        return Arrays.copyOf(found, count);
    }

    @Nullable
    public Crater touching(ChunkPos chunk) {
        for (Crater crater : near(Math.floorDiv(chunk.getMinBlockX(), TILE), Math.floorDiv(chunk.getMinBlockZ(), TILE))) {
            if (crater.touches(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ())) {
                return crater;
            }
        }
        return null;
    }

    @Nullable
    private Crater plan(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        RandomSource random = random(noise, cellX, cellZ, SALT);
        if (random.nextDouble() >= KEEP) {
            return null;
        }
        Points points = points();
        boolean flatAllowed = random.nextDouble() < FLAT_SHARE;
        for (int k = 0; k < CANDIDATES; k++) {
            double x = (cellX + random.nextDouble()) * CELL;
            double z = (cellZ + random.nextDouble()) * CELL;
            Crater crater = site(points, RandomSource.create(random.nextLong()), x, z, flatAllowed);
            if (crater != null) {
                return crater;
            }
        }
        return null;
    }

    private boolean clear(Points points, ColumnMemo.Column point) {
        return open(points, point) && points.value(BUSY, point) <= BUSY_MAX;
    }

    private boolean open(Points points, ColumnMemo.Column point) {
        return points.value(CONTINENTS, point) >= RING_INLAND && points.value(LAKE, point) <= LAKE_MAX;
    }

    private boolean dry(Points points, ColumnMemo.Column point) {
        return clear(points, point) && points.value(RIVERS, point) >= RIVER_MIN;
    }

    @Nullable
    private Crater site(Points points, RandomSource random, double x, double z, boolean flatAllowed) {
        ColumnMemo.Column centre = points.point(x, z);
        if (points.value(CONTINENTS, centre) < INLAND || points.value(EROSION, centre) < MOUNTAINS) {
            return null;
        }
        boolean flat = points.value(FLATNESS, centre) >= FLAT;
        if (flat && !flatAllowed || !open(points, centre) || points.value(RIVERS, centre) < RIVER_MIN) {
            return null;
        }
        List<ColumnMemo.Column> busy = new ArrayList<>(64);
        busy.add(centre);
        double radius = Mth.lerp(random.nextDouble(), RADIUS_MIN, RADIUS_MAX);
        double ejecta = radius * EJECTA_SHARE;
        ColumnMemo.Column[] circle = new ColumnMemo.Column[RING];
        for (int i = 0; i < RING; i++) {
            double angle = 2 * Math.PI * i / RING;
            ColumnMemo.Column point = points.point(x + Math.cos(angle) * radius, z + Math.sin(angle) * radius);
            if (!open(points, point)) {
                return null;
            }
            busy.add(point);
            circle[i] = point;
        }
        double[] ring = new double[RING];
        int low = 0;
        int high = 0;
        for (int i = 0; i < RING; i++) {
            ring[i] = TerrainShape.surfaceFor(baseY(points, circle[i]));
            low += ring[i] < MEDIAN_MIN ? 1 : 0;
            high += ring[i] > MEDIAN_MAX ? 1 : 0;
            if (low > RING / 2 || high >= RING - RING / 2) {
                return null;
            }
        }
        double[] sorted = ring.clone();
        Arrays.sort(sorted);
        double median = sorted[RING / 2];
        double lowest = Math.max(sorted[0], median - RING_DIP);
        if (median < MEDIAN_MIN || median > MEDIAN_MAX || sorted[RING - 1] - median > UNEVEN_MAX) {
            return null;
        }
        for (int i = 0; i < RING; i++) {
            ring[i] = Math.max(ring[i], lowest);
        }
        for (double[] band : BANDS) {
            double around = band[0] * radius + band[1] * ejecta + (band[1] >= 1 ? BAND_BEYOND : 0);
            int count = (int) band[2];
            for (int i = 0; i < count; i++) {
                double angle = 2 * Math.PI * (i + 0.5) / count;
                ColumnMemo.Column point = points.point(x + Math.cos(angle) * around, z + Math.sin(angle) * around);
                if (!open(points, point) || band[1] < 1 && points.value(EROSION, point) < MOUNTAINS) {
                    return null;
                }
                busy.add(point);
            }
        }
        double rimRise = Math.max(RIM_MIN + RIM_MORE * random.nextDouble(), FLOOR_MIN + WALL_MIN - lowest);
        if (rimRise > RISE_MAX) {
            return null;
        }
        double depth = DEPTH_SHARE * 2 * radius * (0.9 + 0.25 * random.nextDouble());
        double floor = Math.max(FLOOR_MIN, Math.min(median - depth, lowest - FLOOR_BELOW));
        double floorRadius = radius * FLOOR_SHARE * (0.9 + 0.2 * random.nextDouble());
        for (ColumnMemo.Column point : busy) {
            if (!(points.value(BUSY, point) <= BUSY_MAX)) {
                return null;
            }
        }
        Crater.Pit[] pits = scatter(points, random, x, z, radius);
        double crestMedian = median + rimRise;
        Crater.Meteor meteor = meteor(random, x, z, floor);
        Crater crater = new Crater(x, z, radius, floorRadius, floor, rimRise, ejecta, ring, crestMedian, pits, meteor, flat, random.nextLong());
        if (Math.max(crater.reach(), crater.blastReach()) > REACH_MAX) {
            return null;
        }
        return parts(crater, RandomSource.create(crater.seed ^ 0x2545F4914F6CDD1DL));
    }

    private static Crater.Meteor meteor(RandomSource random, double x, double z, double floor) {
        double along = METEOR_ALONG_MIN + METEOR_ALONG_MORE * random.nextDouble();
        double across = along * (METEOR_ACROSS_MIN + METEOR_ACROSS_MORE * random.nextDouble());
        double up = along * (METEOR_UP_MIN + METEOR_UP_MORE * random.nextDouble());
        double pitch = Math.toRadians(METEOR_PITCH_MIN + METEOR_PITCH_MORE * random.nextDouble());
        double yaw = 2 * Math.PI * random.nextDouble();
        double shift = METEOR_SHIFT * Math.sqrt(random.nextDouble());
        double shiftAngle = 2 * Math.PI * random.nextDouble();
        double sp = along * Math.sin(pitch);
        double cp = up * Math.cos(pitch);
        double half = Math.sqrt(sp * sp + cp * cp);
        double y = floor + METEOR_EXPOSED_MIN + METEOR_EXPOSED_MORE * random.nextDouble() - half;
        double cleft = CLEFT_MIN + CLEFT_MORE * random.nextDouble();
        double cleftShift = (random.nextDouble() - 0.5) * 0.3;
        double[] facets = new double[FACETS * 4];
        for (int i = 0; i < FACETS; i++) {
            double fu = 2 * random.nextDouble() - 1;
            double fv = 2 * random.nextDouble() - 1;
            double fw = 1.3 * random.nextDouble() - 0.3;
            double n = Math.sqrt(fu * fu + fv * fv + fw * fw);
            if (n < 0.2) {
                fu = 0;
                fv = 0;
                fw = 1;
                n = 1;
            }
            facets[i * 4] = fu / n;
            facets[i * 4 + 1] = fv / n;
            facets[i * 4 + 2] = fw / n;
            facets[i * 4 + 3] = 0.8 + 0.1 * random.nextDouble();
        }
        return new Crater.Meteor(x + Math.cos(shiftAngle) * shift, y, z + Math.sin(shiftAngle) * shift, yaw, pitch, along, across, up, floor, cleft, cleftShift,
                facets, random.nextInt(1 << 16));
    }

    private Crater parts(Crater c, RandomSource random) {
        Crater.Pool[] pools = pools(c, random);
        Crater.Plate[] plates = plates(c, random, pools);
        Crater.Fissure[] cracks = cracks(c, random, plates, pools);
        Crater.Piece[] pieces = pieces(c, random, plates, cracks, pools);
        Crater.Fungus[] fungi = fungi(c, random, plates, cracks, pieces, pools);
        Crater.Root[] roots = roots(c, random, fungi);
        Crater.Cluster[] clusters = clusters(c, random, plates, cracks);
        Crater.Island[] islands = islands(c, random, fungi, cracks, pieces, pools, plates);
        return c.with(pools, plates, cracks, pieces, fungi, roots, clusters, islands);
    }

    public double heave(Crater c, double px, double pz) {
        Crater.Meteor m = c.meteor;
        double d = m.gap(px, pz);
        double front = m.front(px, pz);
        double reach = Mth.lerp(front, HEAVE_REACH_BACK, HEAVE_REACH_FRONT);
        if (d >= reach) {
            return 0;
        }
        double t = Math.max(0, d) / reach;
        double height = Mth.lerp(front * front, HEAVE_BACK, HEAVE_FRONT) * (1 + HEAVE_WOBBLE * noise(px * 0.15, 1200, pz * 0.15));
        return height * (1 - t) * (1 - t) * (1 + t);
    }

    static double clearOfImpact(Crater c, double x, double z) {
        Crater.Meteor m = c.meteor;
        double heave = m.gap(x, z) - Mth.lerp(m.front(x, z), HEAVE_REACH_BACK, HEAVE_REACH_FRONT);
        return Math.min(heave, m.outline(x, z));
    }

    private static boolean nearPool(Crater.Pool[] pools, double x, double z, double margin) {
        for (Crater.Pool pool : pools) {
            if (Math.hypot(x - pool.x(), z - pool.z()) < pool.radius() * (1 + POOL_WOBBLE) * POOL_BANK + margin) {
                return true;
            }
        }
        return false;
    }

    private static boolean nearCrack(Crater.Fissure[] cracks, double x, double z, double margin) {
        for (Crater.Fissure crack : cracks) {
            if (crack.gap(x, z, null) < crack.width() + margin) {
                return true;
            }
        }
        return false;
    }

    private static boolean onPlate(Crater.Plate[] plates, double x, double z, double margin) {
        for (Crater.Plate plate : plates) {
            if (plate.covers(x, z, margin)) {
                return true;
            }
        }
        return false;
    }

    private static boolean nearPiece(Crater.Piece[] pieces, double x, double z, double margin) {
        for (Crater.Piece piece : pieces) {
            if (Math.hypot(x - piece.x(), z - piece.z()) < piece.reach() + margin) {
                return true;
            }
        }
        return false;
    }

    private Crater.Pool[] pools(Crater c, RandomSource random) {
        int count = POOLS_MIN + random.nextInt(POOLS_MORE);
        List<Crater.Pool> pools = new ArrayList<>(count);
        int level = Mth.floor(c.floor);
        double outer = c.floorRadius * (1 - FLOOR_WOBBLE) + POOL_WALL * (c.radius - c.floorRadius);
        for (int tries = 0; tries < 40 && pools.size() < count; tries++) {
            double radius = POOL_RADIUS_MIN + POOL_RADIUS_MORE * random.nextDouble();
            double bank = radius * (1 + POOL_WOBBLE) * POOL_BANK;
            double room = outer - bank;
            if (room <= 0) {
                continue;
            }
            double distance = room * Math.sqrt(random.nextDouble());
            double angle = 2 * Math.PI * random.nextDouble();
            double px = c.x + Math.cos(angle) * distance;
            double pz = c.z + Math.sin(angle) * distance;
            if (clearOfImpact(c, px, pz) < bank + 2) {
                continue;
            }
            boolean free = true;
            for (Crater.Pool other : pools) {
                if (Math.hypot(other.x() - px, other.z() - pz) < (other.radius() + radius) * (1 + POOL_WOBBLE) * POOL_BANK + 3) {
                    free = false;
                    break;
                }
            }
            if (free) {
                pools.add(new Crater.Pool(px, pz, radius, level, 2 + random.nextInt(3)));
            }
        }
        return pools.toArray(new Crater.Pool[0]);
    }

    private Crater.Plate[] plates(Crater c, RandomSource random, Crater.Pool[] pools) {
        Crater.Meteor m = c.meteor;
        int count = PLATES_MIN + random.nextInt(PLATES_MORE);
        List<Crater.Plate> plates = new ArrayList<>(count);
        double spread = Math.toRadians(PLATE_SPREAD);
        for (int i = 0; i < count; i++) {
            for (int tries = 0; tries < 6; tries++) {
                double angle = m.yaw + spread * (2 * (i + 0.5) / count - 1) + (random.nextDouble() - 0.5) * 0.4;
                double ca = Math.cos(angle);
                double sa = Math.sin(angle);
                double length = PLATE_LENGTH_MIN + PLATE_LENGTH_MORE * random.nextDouble();
                double width = PLATE_WIDTH_MIN + PLATE_WIDTH_MORE * random.nextDouble();
                double from = m.footRadius(angle) + 0.4 + 0.6 * random.nextDouble();
                double px = m.footX + ca * from;
                double pz = m.footZ + sa * from;
                double front = 0.5 + 0.5 * Math.cos(angle - m.yaw);
                double raise = (PLATE_RAISE_MIN + PLATE_RAISE_MORE * random.nextDouble()) * (0.75 + 0.25 * front);
                Crater.Plate plate = new Crater.Plate(px, pz, angle, length, width, 2 + random.nextInt(2), raise, random.nextInt(1 << 16));
                double cx = px + ca * length * 0.55;
                double cz = pz + sa * length * 0.55;
                double size = 0.5 * Math.hypot(length, width);
                boolean free = !nearPool(pools, cx, cz, size + 1) && Math.hypot(cx - c.x, cz - c.z) < c.floorRadius * (1 - FLOOR_WOBBLE) + 2;
                for (Crater.Plate other : plates) {
                    double ox = other.x() + Math.cos(other.angle()) * other.length() * 0.55;
                    double oz = other.z() + Math.sin(other.angle()) * other.length() * 0.55;
                    if (free && Math.hypot(ox - cx, oz - cz) < 0.85 * (size + 0.5 * Math.hypot(other.length(), other.width())) + 1) {
                        free = false;
                    }
                }
                if (free) {
                    plates.add(plate);
                    break;
                }
            }
        }
        return plates.toArray(new Crater.Plate[0]);
    }

    private Crater.Fissure[] cracks(Crater c, RandomSource random, Crater.Plate[] plates, Crater.Pool[] pools) {
        Crater.Meteor m = c.meteor;
        int count = CRACKS_MIN + random.nextInt(CRACKS_MORE);
        List<Crater.Fissure> cracks = new ArrayList<>(count);
        Shape spot = new Shape();
        double start = 2 * Math.PI * random.nextDouble();
        int points = 5;
        for (int i = 0; i < count; i++) {
            for (int tries = 0; tries < 16; tries++) {
                double angle = start + 2 * Math.PI * (i + 0.15 + 0.7 * random.nextDouble()) / count;
                double from = m.footRadius(angle) + 1.2;
                double length = CRACK_LENGTH_MIN + CRACK_LENGTH_MORE * random.nextDouble();
                double drift = (random.nextDouble() - 0.5) * 0.5;
                double[] xs = new double[points];
                double[] zs = new double[points];
                boolean free = true;
                for (int k = 0; k < points && free; k++) {
                    double t = (double) k / (points - 1);
                    double r = from + length * t;
                    double a = angle + drift * t;
                    double side = k == 0 ? 0 : (random.nextDouble() - 0.5) * 2.4;
                    xs[k] = m.footX + Math.cos(a) * r - Math.sin(a) * side;
                    zs[k] = m.footZ + Math.sin(a) * r + Math.cos(a) * side;
                    shape(c, Mth.floor(xs[k]), Mth.floor(zs[k]), spot);
                    free = (spot.zone == FLOOR || spot.zone == WALL && spot.slope < 0.3) && !nearPool(pools, xs[k], zs[k], 3)
                            && !onPlate(plates, xs[k], zs[k], 0.3) && !nearCrack(cracks.toArray(new Crater.Fissure[0]), xs[k], zs[k], 4);
                }
                if (!free) {
                    continue;
                }
                boolean three = random.nextDouble() < 0.6;
                int[] ventX = three ? new int[]{Mth.floor(xs[1]), Mth.floor(0.5 * (xs[2] + xs[3])), Mth.floor(xs[3])} : new int[]{Mth.floor(xs[1]), Mth.floor(xs[3])};
                int[] ventZ = three ? new int[]{Mth.floor(zs[1]), Mth.floor(0.5 * (zs[2] + zs[3])), Mth.floor(zs[3])} : new int[]{Mth.floor(zs[1]), Mth.floor(zs[3])};
                cracks.add(new Crater.Fissure(xs, zs, 1.5 + 0.7 * random.nextDouble(), 3 + 2 * random.nextDouble(), ventX, ventZ, random.nextInt(1 << 16)));
                break;
            }
        }
        return cracks.toArray(new Crater.Fissure[0]);
    }

    private Crater.Piece[] pieces(Crater c, RandomSource random, Crater.Plate[] plates, Crater.Fissure[] cracks, Crater.Pool[] pools) {
        Crater.Meteor m = c.meteor;
        int count = PIECES_MIN + random.nextInt(PIECES_MORE);
        List<Crater.Piece> pieces = new ArrayList<>(count);
        Shape spot = new Shape();
        double spread = Math.toRadians(PIECE_SPREAD);
        for (int tries = 0; tries < 60 && pieces.size() < count; tries++) {
            double angle = m.yaw + spread * (2 * random.nextDouble() - 1);
            double radius = 2.4 + 1.2 * random.nextDouble();
            double stretch = 0.15 + 0.3 * random.nextDouble();
            double distance = m.footRadius(angle) + 9.5 + radius + 5 * random.nextDouble();
            double px = m.footX + Math.cos(angle) * distance;
            double pz = m.footZ + Math.sin(angle) * distance;
            shape(c, Mth.floor(px), Mth.floor(pz), spot);
            if (spot.zone != FLOOR && (spot.zone != WALL || spot.slope > 0.3)) {
                continue;
            }
            double span = radius * (1 + stretch) * 1.3 + 1;
            if (nearPool(pools, px, pz, span + 1) || onPlate(plates, px, pz, span) || nearCrack(cracks, px, pz, span + 1)
                    || nearPiece(pieces.toArray(new Crater.Piece[0]), px, pz, span + 3) || m.outline(px, pz) < span + 1) {
                continue;
            }
            pieces.add(new Crater.Piece(px, spot.inner, pz, radius, stretch, 2 * Math.PI * random.nextDouble(), random.nextInt(1 << 16)));
        }
        return pieces.toArray(new Crater.Piece[0]);
    }

    private Crater.Fungus[] fungi(Crater c, RandomSource random, Crater.Plate[] plates, Crater.Fissure[] cracks, Crater.Piece[] pieces, Crater.Pool[] pools) {
        Crater.Meteor m = c.meteor;
        int count = GIANTS_MIN + random.nextInt(GIANTS_MORE);
        List<Crater.Fungus> fungi = new ArrayList<>(count);
        Shape spot = new Shape();
        double outer = c.floorRadius * (1 - FLOOR_WOBBLE) + 0.3 * (c.radius - c.floorRadius);
        for (int tries = 0; tries < 120 && fungi.size() < count; tries++) {
            int height = GIANT_HEIGHT_MIN + random.nextInt(GIANT_HEIGHT_MORE);
            int cap = 5 + random.nextInt(3) + (height >= 19 ? 1 : 0);
            double stem = 1.3 + 0.5 * random.nextDouble();
            double distance = outer * Math.sqrt(random.nextDouble());
            double angle = 2 * Math.PI * random.nextDouble();
            double fx = c.x + Math.cos(angle) * distance;
            double fz = c.z + Math.sin(angle) * distance;
            if (clearOfImpact(c, fx, fz) < stem + 3 || nearPool(pools, fx, fz, stem + 3) || nearCrack(cracks, fx, fz, stem + 5)
                    || onPlate(plates, fx, fz, stem + 3) || nearPiece(pieces, fx, fz, stem + 3)) {
                continue;
            }
            shape(c, Mth.floor(fx), Mth.floor(fz), spot);
            if (spot.zone != FLOOR && (spot.zone != WALL || spot.slope > 0.35)) {
                continue;
            }
            double leanAngle = 2 * Math.PI * random.nextDouble();
            double lean = 1 + 2 * random.nextDouble();
            Crater.Fungus fungus = new Crater.Fungus(fx, fz, Mth.floor(spot.inner), height, cap, stem, Math.cos(leanAngle) * lean, Math.sin(leanAngle) * lean,
                    random.nextInt(1 << 16));
            double topX = fungus.centreX(height);
            double topZ = fungus.centreZ(height);
            boolean free = fungus.capY() - 3 > m.top + 2 || m.outline(topX, topZ) > cap + 2;
            for (Crater.Fungus other : fungi) {
                if (free && Math.hypot(other.centreX(other.height()) - topX, other.centreZ(other.height()) - topZ) < other.cap() + cap + 2) {
                    free = false;
                }
            }
            if (free) {
                fungi.add(fungus);
            }
        }
        return fungi.toArray(new Crater.Fungus[0]);
    }

    private Crater.Root[] roots(Crater c, RandomSource random, Crater.Fungus[] fungi) {
        Crater.Meteor m = c.meteor;
        List<Crater.Root> roots = new ArrayList<>();
        for (Crater.Fungus fungus : fungi) {
            double angle = Math.atan2(fungus.z() - m.footZ, fungus.x() - m.footX);
            double from = m.footRadius(angle) - 1;
            double sx = m.footX + Math.cos(angle) * from;
            double sz = m.footZ + Math.sin(angle) * from;
            Crater.Root root = root(random, sx, sz, fungus.x(), fungus.z(), 1.8, 0.9);
            roots.add(root);
            int branches = 1 + random.nextInt(2);
            for (int b = 0; b < branches; b++) {
                int k = 1 + random.nextInt(2);
                double heading = Math.atan2(root.zs()[k + 1] - root.zs()[k], root.xs()[k + 1] - root.xs()[k]);
                double turn = (random.nextBoolean() ? 1 : -1) * (0.5 + 0.5 * random.nextDouble());
                double length = 4 + 4 * random.nextDouble();
                roots.add(root(random, root.xs()[k], root.zs()[k], root.xs()[k] + Math.cos(heading + turn) * length,
                        root.zs()[k] + Math.sin(heading + turn) * length, 1.0, 0.6));
            }
        }
        int free = FREE_ROOTS_MIN + random.nextInt(FREE_ROOTS_MORE);
        for (int i = 0; i < free; i++) {
            double angle = 2 * Math.PI * random.nextDouble();
            double from = m.footRadius(angle) - 1;
            double length = 9 + 6 * random.nextDouble();
            double sx = m.footX + Math.cos(angle) * from;
            double sz = m.footZ + Math.sin(angle) * from;
            double bend = angle + (random.nextDouble() - 0.5) * 0.6;
            roots.add(root(random, sx, sz, sx + Math.cos(bend) * length, sz + Math.sin(bend) * length, 1.4, 0.6));
        }
        return roots.toArray(new Crater.Root[0]);
    }

    private static Crater.Root root(RandomSource random, double sx, double sz, double ex, double ez, double width, double tip) {
        int points = 5;
        double[] xs = new double[points];
        double[] zs = new double[points];
        double dx = ex - sx;
        double dz = ez - sz;
        double length = Math.max(1.0e-6, Math.hypot(dx, dz));
        double nx = -dz / length;
        double nz = dx / length;
        double wiggle = Math.min(3, 0.12 * length);
        double first = (random.nextDouble() - 0.5) * 2;
        double second = (random.nextDouble() - 0.5) * 2;
        for (int k = 0; k < points; k++) {
            double t = (double) k / (points - 1);
            double side = wiggle * Math.sin(Math.PI * t) * (first * (1 - t) + second * t);
            xs[k] = sx + dx * t + nx * side;
            zs[k] = sz + dz * t + nz * side;
        }
        return new Crater.Root(xs, zs, width, tip, random.nextInt(1 << 16));
    }

    private Crater.Cluster[] clusters(Crater c, RandomSource random, Crater.Plate[] plates, Crater.Fissure[] cracks) {
        Crater.Meteor m = c.meteor;
        int count = CLUSTERS_MIN + random.nextInt(CLUSTERS_MORE);
        List<Crater.Cluster> clusters = new ArrayList<>(count);
        for (int tries = 0; tries < 60 && clusters.size() < count; tries++) {
            double angle = 2 * Math.PI * random.nextDouble();
            double distance = m.outlineRadius(angle) + 0.5 + 1.5 * random.nextDouble();
            double px = m.x + Math.cos(angle) * distance;
            double pz = m.z + Math.sin(angle) * distance;
            if (onPlate(plates, px, pz, 0) || nearCrack(cracks, px, pz, 1.5)) {
                continue;
            }
            boolean free = true;
            for (Crater.Cluster other : clusters) {
                if (Math.hypot(other.x() - px, other.z() - pz) < 4) {
                    free = false;
                    break;
                }
            }
            if (free) {
                clusters.add(new Crater.Cluster(px, pz, 1 + random.nextDouble(), random.nextInt(1 << 16)));
            }
        }
        return clusters.toArray(new Crater.Cluster[0]);
    }

    private Crater.Island[] islands(Crater c, RandomSource random, Crater.Fungus[] fungi, Crater.Fissure[] cracks, Crater.Piece[] pieces, Crater.Pool[] pools,
                                    Crater.Plate[] plates) {
        Crater.Meteor m = c.meteor;
        int count = ISLANDS_MIN + random.nextInt(ISLANDS_MORE);
        List<Crater.Island> islands = new ArrayList<>(count);
        Shape spot = new Shape();
        double start = 2 * Math.PI * random.nextDouble();
        for (int i = 0; i < count; i++) {
            for (int tries = 0; tries < 40; tries++) {
                double angle = tries < 16 ? start + 2 * Math.PI * (i + 0.8 * random.nextDouble()) / count : 2 * Math.PI * random.nextDouble();
                double size = ISLAND_RADIUS_MIN + ISLAND_RADIUS_MORE * Math.pow(random.nextDouble(), 1.4);
                double stretch = 0.35 * random.nextDouble();
                double orient = 2 * Math.PI * random.nextDouble();
                double span = size * (1 + stretch) * 1.25;
                double distance = Mth.lerp(random.nextDouble(), 0.3 * c.floorRadius, c.floorRadius + 0.35 * (c.radius - c.floorRadius));
                double ix = c.x + Math.cos(angle) * distance;
                double iz = c.z + Math.sin(angle) * distance;
                if (clearOfImpact(c, ix, iz) < span * 0.5 || m.outline(ix, iz) < span + 3 || nearPool(pools, ix, iz, span + 1) || nearCrack(cracks, ix, iz, span * 0.6 + 1)
                        || onPlate(plates, ix, iz, span * 0.6 + 1) || nearPiece(pieces, ix, iz, span * 0.6)) {
                    continue;
                }
                double depth = size * (1.3 + 0.8 * random.nextDouble());
                double ground = Double.NEGATIVE_INFINITY;
                boolean inside = true;
                for (int k = 0; k <= 6 && inside; k++) {
                    double around = 2 * Math.PI * k / 6;
                    double far = k == 0 ? 0 : span;
                    shape(c, Mth.floor(ix + Math.cos(around) * far), Mth.floor(iz + Math.sin(around) * far), spot);
                    inside = spot.zone == FLOOR || spot.zone == WALL && spot.slope < 0.55;
                    ground = Math.max(ground, spot.inner);
                }
                if (!inside) {
                    continue;
                }
                double iy = ground + depth + ISLAND_LIFT_MIN + ISLAND_LIFT_MORE * random.nextDouble();
                int fungus = size >= ISLAND_FUNGUS ? 3 + random.nextInt(3) : 0;
                double offset = size * 0.35 * random.nextDouble();
                double offsetAngle = 2 * Math.PI * random.nextDouble();
                double fungusX = ix + Math.cos(offsetAngle) * offset;
                double fungusZ = iz + Math.sin(offsetAngle) * offset;
                double bottom = iy - depth - 6;
                double top = iy + 3 + fungus + 3;
                boolean free = true;
                for (Crater.Fungus giant : fungi) {
                    double stem = Math.hypot(giant.x() - ix, giant.z() - iz);
                    if (stem < giant.stem() + 2 + span * 0.9 || bottom < giant.capY() + 6 && Math.hypot(giant.centreX(giant.height()) - ix,
                            giant.centreZ(giant.height()) - iz) < span + giant.cap() + 1.5) {
                        free = false;
                        break;
                    }
                }
                for (Crater.Island other : islands) {
                    if (!free) {
                        break;
                    }
                    if (Math.hypot(other.x() - ix, other.z() - iz) < other.reach() + span) {
                        free = false;
                    }
                }
                if (free) {
                    int scar = (int) Math.round(1.5 + 0.25 * size);
                    islands.add(new Crater.Island(ix, iy, iz, size, depth, stretch, orient, fungusX, fungusZ, fungus, Mth.floor(ground), scar, random.nextInt(1 << 16)));
                    break;
                }
            }
        }
        return islands.toArray(new Crater.Island[0]);
    }

    private Crater.Pit[] scatter(Points points, RandomSource random, double x, double z, double radius) {
        int count = PITS_MIN + random.nextInt(PITS_MORE);
        List<Crater.Pit> pits = new ArrayList<>(count);
        double start = 2 * Math.PI * random.nextDouble();
        for (int i = 0; i < count; i++) {
            for (int tries = 0; tries < 4; tries++) {
                double angle = start + 2 * Math.PI * (i + 0.7 * random.nextDouble()) / count;
                double size = PIT_RADIUS_MIN + PIT_RADIUS_MORE * random.nextDouble();
                double ca = Math.cos(angle);
                double sa = Math.sin(angle);
                double along = radius * PIT_FROM + size + 3 * random.nextDouble();
                if (along + size * 1.3 > blastEdge(x, z, radius, ca, sa) - 2) {
                    continue;
                }
                Crater.Pit pit = pit(points, x + ca * along, z + sa * along, size);
                if (pit == null) {
                    continue;
                }
                boolean free = true;
                for (Crater.Pit other : pits) {
                    if (Math.hypot(other.x() - pit.x(), other.z() - pit.z()) < (other.radius() + size) * PIT_REACH + 2) {
                        free = false;
                        break;
                    }
                }
                if (free) {
                    pits.add(pit);
                    break;
                }
            }
        }
        return pits.toArray(new Crater.Pit[0]);
    }

    @Nullable
    private Crater.Pit pit(Points points, double x, double z, double radius) {
        ColumnMemo.Column centre = points.point(x, z);
        if (!dry(points, centre) || points.value(EROSION, centre) < MOUNTAINS) {
            return null;
        }
        double ground = TerrainShape.surfaceFor(baseY(points, centre));
        if (ground < PIT_GROUND_MIN) {
            return null;
        }
        for (int k = 0; k < 4; k++) {
            double angle = Math.PI * (k + 0.5) / 2;
            ColumnMemo.Column point = points.point(x + Math.cos(angle) * radius * 1.5, z + Math.sin(angle) * radius * 1.5);
            if (!dry(points, point) || Math.abs(TerrainShape.surfaceFor(baseY(points, point)) - ground) > PIT_SLOPE_MAX * radius * 1.5 + 2) {
                return null;
            }
        }
        double rise = Math.max(PIT_RISE_MIN, PIT_RIM_SHARE * radius);
        double floor = Math.max(PIT_FLOOR_MIN, ground - PIT_DEPTH * radius);
        return new Crater.Pit(x, z, radius, floor, ground + rise, rise, 1 + 0.11 * radius);
    }

    double noise(double x, double y, double z) {
        NormalNoise noise = noise();
        return noise == null ? 0 : noise.getValue(x, y, z);
    }

    public double natural(double x, double z) {
        Points points = points();
        return TerrainShape.surfaceFor(baseY(points, points.point(x, z)));
    }

    public double flatness(double x, double z) {
        Points points = points();
        return points.value(FLATNESS, points.point(x, z));
    }

    public double erosion(double x, double z) {
        Points points = points();
        return points.value(EROSION, points.point(x, z));
    }

    private static double baseY(Points points, ColumnMemo.Column point) {
        return 128 * (1 + points.value(LAND, point));
    }

    static long hash(long seed, int x, int y, int z) {
        long h = seed ^ x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        h *= 0x94D049BB133111EBL;
        return h ^ h >>> 32;
    }

    static double unit(long hash) {
        return (hash >>> 11) * 0x1.0p-53;
    }

    public static final class Shape {
        public double inner;
        public double weight;
        public double ejecta;
        public double biome;
        public int zone;
        public double slope;
        public double rel;
        @Nullable
        public Crater.Pool pool;
        public double poolRho;
        @Nullable
        public Crater.Pit pit;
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
        private Crater[] near = new Crater[0];
    }
}

package com.mrlacar.terrains.worldgen.glacier;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.ColumnMemo;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.landform.CellCache;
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
import java.util.Optional;

public final class GlacierField extends LandformField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("glacier"));
    public static final List<String> INPUTS = List.of("land", "temperature", "erosion", "avoid");
    public static final List<Landform.Output> OUTPUTS = List.of(new Landform.Output("lift", -2, 2), new Landform.Output("strength", 0, 1),
            new Landform.Output("biome", 0, 2));
    private static final int LAND = 0;
    private static final int TEMPERATURE = 1;
    private static final int EROSION = 2;
    private static final int AVOID = 3;
    private static final double LAKE_CLEAR = 40;
    private static final int LIFT = 0;
    private static final int STRENGTH = 1;
    private static final int BIOME = 2;
    public static final double ICE = 1;
    public static final double WATER = 2;

    public static final int CELL = 256;
    static final int REACH_CELLS = 5;
    static final double REACH = 150;
    static final int TILE = 128;
    static final int CACHED = 8192;
    static final double SPARE = 30;

    static final int CANDIDATES = 32;
    static final int TRIED = 3;
    static final double COLD = -0.15;
    static final double THAW = -0.1;
    static final double MOUNTAINS = -0.36;
    static final double FOOTHILLS = -0.15;
    static final double SOURCE_MIN = 90;

    static final double STEP = 12;
    static final int NODES = 72;
    static final int NODES_MIN = 11;
    static final double DESCENT_MIN = 18;
    static final int FAN = 4;
    static final double FAN_STEP = 0.13;
    static final double TURN_COST = 0.9;
    static final int STALLED = 9;
    static final double WATER_SURFACE = 60.5;
    static final double LAKE_AT_SEA = 67;
    static final double AFLOAT = 18;
    static final int VALLEY_NODES_MIN = 18;
    static final int VALLEY_NODES_MORE = 30;
    static final double CLIMB_MAX = 13;
    static final double FALL_MIN = 14;
    static final double SIDE = 46;
    static final double WALLED_MIN = 0.45;

    static final double HALF_MIN = 21;
    static final double HALF_MAX = 58;
    static final double FILL = 8;
    static final double RISE_MIN = 0.3;
    static final double RISE_MAX = 8.5;
    static final double EDGE_WOBBLE = 0.13;
    static final double CROWN = 3;
    static final double WALL_MIN = 24;
    static final double WALL_MAX = 92;
    static final double MORAINE = 4.5;
    static final double LAKE_DEPTH = 11;

    private static final long SALT = 0x676C6163696572L;

    private final CellCache<Optional<Glacier>> raw = new CellCache<>(CACHED);
    private final CellCache<Optional<Glacier>> kept = new CellCache<>(CACHED);
    private final CellCache<Glacier[]> tiles = new CellCache<>(CACHED);
    private final ThreadLocal<Sample> last = ThreadLocal.withInitial(Sample::new);

    public GlacierField(NormalNoise noise, DensityFunction[] inputs) {
        super(noise, inputs);
    }

    @Nullable
    public static GlacierField find(RandomState random) {
        return (GlacierField) Landform.GLACIER.find(random);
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
            Glacier[] near = near(x, z);
            if (near.length > 0) {
                read(sample, near);
            }
        }
        return sample;
    }

    private void read(Sample sample, Glacier[] near) {
        double base = Double.NaN;
        for (Glacier glacier : near) {
            if (!glacier.touches(sample.x, sample.z, sample.x, sample.z)) {
                continue;
            }
            if (Double.isNaN(base)) {
                Points points = points();
                base = baseY(points, points.point(sample.x, sample.z));
            }
            shape(sample, glacier, base);
        }
    }

    private void shape(Sample sample, Glacier glacier, double base) {
        Glacier.Place place = sample.place;
        int x = sample.x;
        int z = sample.z;
        glacier.locate(x + 0.5, z + 0.5, place);
        Glacier.Lake lake = glacier.lake();
        double rho = lake == null ? Double.MAX_VALUE : lake.rho(x + 0.5, z + 0.5);
        double land = TerrainShape.surfaceFor(base);
        double width = width(place, x, z);
        double out = place.distance - width;
        double target;
        double strength;
        double biome = 0;
        if (out <= 0) {
            target = iceTop(place, width);
            strength = 1;
            biome = ICE;
        } else {
            double foot = place.height - 2;
            boolean raised = foot > land;
            double wall = raised ? 8 + 1.25 * (foot - land) : Mth.clamp(WALL_MIN + 0.6 * (land - foot), WALL_MIN, WALL_MAX);
            wall = Mth.lerp(smooth(58, 66, land), 5, wall);
            double away = smooth(0, wall, out);
            target = Mth.lerp(away, foot, land);
            strength = 1 - away;
            if (land > 60) {
                double ridge = (out - 5) / 4.5;
                target += MORAINE * Math.exp(-ridge * ridge) * (0.55 + 0.6 * noise(x * 1.1, 620, z * 1.1)) * smooth(60, 66, land);
            }
            if (place.before) {
                double crest = headwall(glacier, place, out, x, z);
                if (place.height + crest > target) {
                    target = place.height + crest;
                    strength = Math.max(strength, 0.55 * smooth(0, 14, crest));
                }
            }
            if (rho < LAKE_FAR) {
                double shore = 1 - smooth(1.3, LAKE_FAR, rho);
                target = Mth.lerp(shore, target, shore(lake, rho, x, z, land));
                strength = Math.max(strength, 1 - smooth(1.4, LAKE_FAR, rho));
                if (rho < 1.04) {
                    biome = WATER;
                }
            }
        }
        if (strength > sample.strength) {
            sample.strength = strength;
            sample.lift = (TerrainShape.baseFor(target) - base) / 128;
        }
        if (biome != 0 && sample.biome != ICE) {
            sample.biome = biome;
        }
    }

    static final double LAKE_FAR = 2.3;

    double shore(Glacier.Lake lake, double rho, int x, int z, double land) {
        if (rho < 1) {
            return lake.level() - 0.6 - LAKE_DEPTH * (1 - rho * rho);
        }
        double lumps = 0.75 + 0.5 * noise(x * 0.9, 640, z * 0.9);
        double open = smooth(0.86, 0.97, lake.outlet(x + 0.5, z + 0.5));
        double up = smooth(1, 1.2, rho);
        double down = 1 - smooth(1.26, 1.75, rho);
        double ridge = lake.level() - 0.6 + lake.moraine() * lumps * up * (0.25 + 0.75 * down) * (1 - 0.85 * open);
        return Math.max(ridge, Mth.lerp(smooth(1, LAKE_FAR, rho), lake.level() + 0.4, lake.level() > Glacier.SEA ? land : Math.max(land, Glacier.SEA + 1)));
    }

    private double headwall(Glacier glacier, Glacier.Place place, double out, int x, int z) {
        double facing = smooth(0, 0.55, place.upstream);
        double rise = smooth(3, 40, out);
        double fall = 1 - smooth(48, Glacier.HEADWALL_REACH, out);
        return glacier.headwall() * facing * rise * fall * (1 + 0.3 * noise(x * 0.7, 660, z * 0.7));
    }

    double width(Glacier.Place place, int x, int z) {
        return place.width * (1 + EDGE_WOBBLE * noise(x * 0.75, 600, z * 0.75));
    }

    double iceTop(Glacier.Place place, double width) {
        double q = Math.min(1, place.distance / width);
        return place.height + CROWN * (0.5 - q * q);
    }

    double noise(double x, double y, double z) {
        NormalNoise noise = noise();
        return noise == null ? 0 : noise.getValue(x, y, z);
    }

    public double land(int x, int z) {
        Points points = points();
        return TerrainShape.surfaceFor(baseY(points, points.point(x, z)));
    }

    private static double baseY(Points points, ColumnMemo.Column point) {
        return 128 * (1 + points.value(LAND, point));
    }

    private static double surface(Points points, double x, double z) {
        return baseY(points, points.point(x, z));
    }

    public List<Glacier> touching(ChunkPos chunk) {
        List<Glacier> found = List.of();
        for (Glacier glacier : near(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ())) {
            if (glacier.touches(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ())) {
                if (found.isEmpty()) {
                    found = new ArrayList<>(2);
                }
                found.add(glacier);
            }
        }
        return found;
    }

    private Glacier[] near(int x, int z) {
        int tileX = Math.floorDiv(x, TILE);
        int tileZ = Math.floorDiv(z, TILE);
        return this.tiles.get(cell(tileX, tileZ), () -> tile(tileX, tileZ));
    }

    private Glacier[] tile(int tileX, int tileZ) {
        double minX = tileX * (double) TILE;
        double minZ = tileZ * (double) TILE;
        List<Glacier> found = new ArrayList<>(2);
        int cellX = Math.floorDiv(tileX * TILE, CELL);
        int cellZ = Math.floorDiv(tileZ * TILE, CELL);
        for (int dz = -REACH_CELLS; dz <= REACH_CELLS; dz++) {
            for (int dx = -REACH_CELLS; dx <= REACH_CELLS; dx++) {
                Glacier glacier = rawInCell(cellX + dx, cellZ + dz);
                if (glacier != null && glacier.touches(minX, minZ, minX + TILE - 1, minZ + TILE - 1) && glacierInCell(cellX + dx, cellZ + dz) != null) {
                    found.add(glacier);
                }
            }
        }
        return found.toArray(new Glacier[0]);
    }

    @Nullable
    public Glacier glacierInCell(int cellX, int cellZ) {
        return this.kept.get(cell(cellX, cellZ), () -> Optional.ofNullable(keep(cellX, cellZ))).orElse(null);
    }

    @Nullable
    private Glacier keep(int cellX, int cellZ) {
        Glacier own = rawInCell(cellX, cellZ);
        if (own == null) {
            return null;
        }
        for (int dz = -REACH_CELLS; dz <= REACH_CELLS; dz++) {
            for (int dx = -REACH_CELLS; dx <= REACH_CELLS; dx++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                Glacier other = rawInCell(cellX + dx, cellZ + dz);
                if (other != null && outranks(other, own) && close(own, other)) {
                    return null;
                }
            }
        }
        return own;
    }

    private static boolean outranks(Glacier other, Glacier own) {
        return other.length() > own.length() || other.length() == own.length() && other.seed() > own.seed();
    }

    private static boolean close(Glacier a, Glacier b) {
        for (int i = 0; i < a.nodes(); i++) {
            for (int j = 0; j < b.nodes(); j++) {
                double dx = a.nodeX(i) - b.nodeX(j);
                double dz = a.nodeZ(i) - b.nodeZ(j);
                double apart = a.nodeWidth(i) + b.nodeWidth(j) + SPARE;
                if (dx * dx + dz * dz < apart * apart) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private Glacier rawInCell(int cellX, int cellZ) {
        return this.raw.get(cell(cellX, cellZ), () -> Optional.ofNullable(plan(cellX, cellZ))).orElse(null);
    }

    @Nullable
    private Glacier plan(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        RandomSource random = random(noise, cellX, cellZ, SALT);
        Points points = points();
        double[][] sources = new double[TRIED][];
        for (int i = 0; i < CANDIDATES; i++) {
            double x = (cellX + random.nextDouble()) * CELL;
            double z = (cellZ + random.nextDouble()) * CELL;
            ColumnMemo.Column point = points.point(x, z);
            if (points.value(TEMPERATURE, point) > COLD || points.value(EROSION, point) > MOUNTAINS) {
                continue;
            }
            double base = baseY(points, point);
            if (base < SOURCE_MIN || points.value(AVOID, point) > 0) {
                continue;
            }
            double[] source = {x, z, base};
            for (int k = 0; k < TRIED; k++) {
                if (sources[k] == null || source[2] > sources[k][2]) {
                    double[] moved = sources[k];
                    sources[k] = source;
                    source = moved;
                    if (source == null) {
                        break;
                    }
                }
            }
        }
        long seed = random.nextLong();
        for (int k = 0; k < TRIED && sources[k] != null; k++) {
            Glacier glacier = trace(points, RandomSource.create(seed + k), sources[k][0], sources[k][1]);
            if (glacier != null) {
                return glacier;
            }
        }
        return null;
    }

    private static double ahead(Points points, double x, double z, double angle) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        return surface(points, x + cos * 18, z + sin * 18) + 0.6 * surface(points, x + cos * 46, z + sin * 46);
    }

    @Nullable
    private static Glacier trace(Points points, RandomSource random, double startX, double startZ) {
        double heading = 0;
        double best = Double.MAX_VALUE;
        for (int k = 0; k < 16; k++) {
            double angle = Mth.TWO_PI * k / 16;
            double cost = surface(points, startX + Math.cos(angle) * 48, startZ + Math.sin(angle) * 48)
                    + 0.5 * surface(points, startX + Math.cos(angle) * 96, startZ + Math.sin(angle) * 96);
            if (cost < best) {
                best = cost;
                heading = angle;
            }
        }
        double[] xs = new double[NODES];
        double[] zs = new double[NODES];
        double[] land = new double[NODES];
        double[] headings = new double[NODES];
        double x = startX;
        double z = startZ;
        xs[0] = x;
        zs[0] = z;
        land[0] = surface(points, x, z);
        headings[0] = heading;
        int count = 1;
        double lowest = land[0];
        int stalled = 0;
        int along = -1;
        int most = VALLEY_NODES_MIN + random.nextInt(VALLEY_NODES_MORE);
        boolean calving = false;
        while (count < NODES) {
            double chosen = heading;
            double least = Double.MAX_VALUE;
            for (int k = -FAN; k <= FAN; k++) {
                double angle = heading + k * FAN_STEP;
                double cost = ahead(points, x, z, angle) + TURN_COST * Math.abs(k);
                if (cost < least) {
                    least = cost;
                    chosen = angle;
                }
            }
            heading = chosen;
            x += Math.cos(heading) * STEP;
            z += Math.sin(heading) * STEP;
            ColumnMemo.Column point = points.point(x, z);
            if (points.value(AVOID, point) > 0) {
                return null;
            }
            double here = baseY(points, point);
            xs[count] = x;
            zs[count] = z;
            headings[count] = heading;
            land[count++] = here;
            if (here < WATER_SURFACE && wide(points, x, z, heading)) {
                calving = true;
                break;
            }
            if (here < lowest - 0.4) {
                lowest = here;
                stalled = 0;
            } else {
                stalled++;
            }
            if (along < 0 && (here < WATER_SURFACE || stalled > STALLED)) {
                along = 0;
            }
            if (along >= 0 && ++along > most || here > lowest + CLIMB_MAX) {
                break;
            }
            if (points.value(TEMPERATURE, point) > THAW || points.value(EROSION, point) > FOOTHILLS) {
                break;
            }
        }
        double half = Mth.clamp(22 + 0.055 * STEP * count + 20 * random.nextDouble(), HALF_MIN, HALF_MAX);
        Glacier.Lake lake = null;
        double end;
        if (calving) {
            count -= Math.max(0, (int) Math.round((half - AFLOAT) / STEP));
            end = Glacier.SEA + 15 + 9 * random.nextDouble();
        } else {
            int low = count - 1;
            while (low > 0 && land[low] > lowest + 2.5) {
                low--;
            }
            double level = land[low] < LAKE_AT_SEA ? Glacier.SEA : Math.floor(land[low]) - 3;
            double radius = Mth.clamp(half * (0.75 + 0.3 * random.nextDouble()), 24, 46);
            heading = headings[low];
            lake = new Glacier.Lake(xs[low], zs[low], radius, Math.cos(heading), Math.sin(heading), 7 + 4 * random.nextDouble(), level);
            count = low + 1 - (int) Math.round((radius * Glacier.Lake.STRETCH * 0.7 + half * 0.9) / STEP);
            end = level + 10 + 5 * random.nextDouble();
        }
        if (count < NODES_MIN || land[0] - end < DESCENT_MIN) {
            return null;
        }
        smoothed(xs, count, 4);
        smoothed(zs, count, 4);
        double[] sides = sides(points, xs, zs, half, count);
        if (sides == null || lake != null && taken(points, lake)) {
            return null;
        }
        int walled = 0;
        for (int i = 2; i < count; i++) {
            walled += sides[i] > land[i] + 3 ? 1 : 0;
        }
        if (walled < WALLED_MIN * (count - 2)) {
            return null;
        }
        smoothed(land, count, 2);
        smoothed(sides, count, 3);
        double[] heights = heights(land, sides, count, end);
        if (heights[0] - heights[count - 1] < FALL_MIN) {
            return null;
        }
        return new Glacier(xs, zs, widths(random, half, count), heights, count, calving, lake, 26 + 18 * random.nextDouble(), REACH, random);
    }

    private static boolean taken(Points points, double x, double z) {
        return points.value(AVOID, points.point(x, z)) > 0;
    }

    private static boolean taken(Points points, Glacier.Lake lake) {
        double far = lake.radius() * Glacier.Lake.STRETCH + LAKE_CLEAR;
        for (int k = 0; k < 8; k++) {
            double angle = Mth.TWO_PI * k / 8;
            if (taken(points, lake.x() + Math.cos(angle) * far, lake.z() + Math.sin(angle) * far)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static double[] sides(Points points, double[] xs, double[] zs, double half, int count) {
        double[] sides = new double[count];
        for (int i = 0; i < count; i++) {
            int from = Math.max(0, i - 1);
            int to = Math.min(count - 1, i + 1);
            double dx = xs[to] - xs[from];
            double dz = zs[to] - zs[from];
            double d = Math.max(1, Math.hypot(dx, dz));
            double far = half + SIDE;
            if (taken(points, xs[i] - dz / d * far, zs[i] + dx / d * far) || taken(points, xs[i] + dz / d * far, zs[i] - dx / d * far)) {
                return null;
            }
            double left = surface(points, xs[i] - dz / d * far, zs[i] + dx / d * far);
            double right = surface(points, xs[i] + dz / d * far, zs[i] - dx / d * far);
            sides[i] = 0.5 * (left + right) + 0.25 * (Math.min(left, right) - Math.max(left, right));
        }
        return sides;
    }

    private static boolean wide(Points points, double x, double z, double heading) {
        int wet = 0;
        for (int k = -2; k <= 2; k++) {
            double angle = heading + 0.45 * k;
            for (int far = 24; far <= 72; far += 24) {
                wet += surface(points, x + Math.cos(angle) * far, z + Math.sin(angle) * far) < WATER_SURFACE - 1 ? 1 : 0;
            }
        }
        return wet >= 9;
    }

    private static void smoothed(double[] values, int count, int passes) {
        for (int pass = 0; pass < passes; pass++) {
            double before = values[0];
            for (int i = 1; i + 1 < count; i++) {
                double here = values[i];
                values[i] = 0.25 * before + 0.5 * here + 0.25 * values[i + 1];
                before = here;
            }
        }
    }

    private static double[] widths(RandomSource random, double half, int count) {
        double phase = random.nextDouble() * Mth.TWO_PI;
        double[] widths = new double[count];
        for (int i = 0; i < count; i++) {
            double t = (double) i / (count - 1);
            double shape = t < 0.3 ? Mth.lerp(smooth(0, 0.3, t), 1.12, 0.86) : t < 0.75 ? Mth.lerp(smooth(0.3, 0.75, t), 0.86, 1) : Mth.lerp(smooth(0.75, 1, t), 1, 0.94);
            widths[i] = half * shape * (1 + 0.08 * Math.sin(i * 0.8 + phase));
        }
        return widths;
    }

    private static double[] heights(double[] land, double[] sides, int count, double end) {
        double[] heights = new double[count];
        for (int i = 0; i < count; i++) {
            double filled = Math.min(land[i] + FILL * smooth(0, 5, i) - 5 * (1 - smooth(0, 4, i)), sides[i] - 7);
            heights[i] = i == 0 ? filled : Math.min(filled, heights[i - 1] - RISE_MIN);
        }
        heights[count - 1] = end;
        for (int i = count - 2; i >= 0; i--) {
            heights[i] = Mth.clamp(heights[i], heights[i + 1] + RISE_MIN, heights[i + 1] + RISE_MAX);
        }
        smoothed(heights, count, 2);
        return heights;
    }

    private static final class Sample {
        private final Glacier.Place place = new Glacier.Place();
        private int x;
        private int z;
        private boolean filled;
        private double lift;
        private double strength;
        private double biome;
    }
}

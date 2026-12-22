package com.mrlacar.terrains.worldgen.valley;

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

public final class ValleyField extends LandformField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("granite_valley"));
    public static final List<String> INPUTS = List.of("where", "land", "line");
    public static final List<Landform.Output> OUTPUTS = List.of(new Landform.Output("lift", -2, 2), new Landform.Output("strength", 0, 1), new Landform.Output("biome", 0, 1));
    private static final int WHERE = 0;
    private static final int LAND = 1;
    private static final int LINE = 2;
    private static final int LIFT = 0;
    private static final int STRENGTH = 1;
    private static final int BIOME = 2;

    public static final double FLOOR = 66.4;
    static final double RIVER_BED = 57.4;
    static final double RIVER_HALF = 4.6;
    static final double BANK_END = 13;
    static final double MEANDER = 34;
    static final double POOL_FROM = 0.16;
    static final double POOL_FULL = 0.42;
    static final double POOL_WIDER = 1.9;
    static final double SPAN = 24;
    static final double SLOPE_MIN = 6.0e-4;
    static final double HALF = 46;
    static final double HALF_MORE = 30;
    static final double HALF_MIN = 32;
    static final double HALF_MAX = 64;
    static final double BUTTRESS = 15;
    static final double GULLY = 8;
    static final double FINE = 1.6;
    static final double OUTCROPS = 0.35;
    static final double RIM = 86;
    static final double RIM_MORE = 60;
    static final double RIM_MIN = 60;
    static final double RIM_MAX = 122;
    static final double FADE_FROM = 95;
    static final double FADE_TO = 215;
    static final double[][] WALL = {{0, 0}, {7, 0.03}, {13, 0.085}, {18, 0.16}, {22, 0.27}, {26, 0.5}, {30, 0.74}, {36, 0.83}, {46, 0.9}, {84, 1}};
    public static final double LIP_AT = 30;
    static final double BIOME_OUT = 90;
    static final double WHOLE = 0.6;

    static final int FALL_CELL = 150;
    static final int FALL_TRIES = 30;
    static final int FALL_STEPS = 5;
    static final double FALL_WHERE = 0.62;
    static final double FALL_APART = 60;
    static final double SQUARE = 0.84;
    static final int LEAST_DROP = 34;
    static final int POOL_AHEAD = 15;
    static final double POOL_OUT = 21;
    static final int BROOK_STEP = 4;
    static final int BROOK_MAX = 52;
    static final int BROOK_MIN = 14;
    static final int BROOK_SPARE = 8;
    static final double BROOK_SAG = 4;

    static final int DOME_CELL = 140;
    static final int DOME_TRIES = 5;
    static final double DOME_FROM = 34;
    static final double DOME_TO = 66;
    static final double DOME_CLEAR = 58;

    static final int TILE = 64;
    static final double REACH = 90;
    private static final long FALL_SALT = 0x66616C6CL;
    private static final long DOME_SALT = 0x646F6D65L;

    public static final class Spot {
        public double x;
        public double z;
        public double where;
        public double whole;
        public double side;
        public double out;
        public double river;
        public double towardX;
        public double towardZ;
        public double land;
        public double base;
        public double rim;
        public double target;
        public double strength;
    }

    private record Near(Fall[] falls, Dome[] domes) {
        private static final Near NOTHING = new Near(new Fall[0], new Dome[0]);
    }

    private static final class Sample {
        private final Spot spot = new Spot();
        private int x;
        private int z;
        private boolean filled;
    }

    private final CellCache<Optional<Fall>> rawFalls = new CellCache<>(MAX_CELLS);
    private final CellCache<Optional<Fall>> falls = new CellCache<>(MAX_CELLS);
    private final CellCache<Optional<Dome>> domes = new CellCache<>(MAX_CELLS);
    private final CellCache<Near> tiles = new CellCache<>(MAX_CELLS);
    private final ThreadLocal<Sample> last = ThreadLocal.withInitial(Sample::new);

    public ValleyField(NormalNoise noise, DensityFunction[] inputs) {
        super(noise, inputs);
    }

    @Nullable
    public static ValleyField find(RandomState random) {
        return (ValleyField) Landform.GRANITE_VALLEY.find(random);
    }

    @Override
    public double value(int output, int x, int y, int z) {
        Spot spot = spot(x, z);
        return switch (output) {
            case LIFT -> spot.strength <= 0 ? 0 : (TerrainShape.baseFor(spot.target) - spot.base) / 128;
            case STRENGTH -> spot.strength;
            case BIOME -> biome(spot);
            default -> 0;
        };
    }

    public Spot spot(int x, int z) {
        Sample sample = this.last.get();
        if (!sample.filled || sample.x != x || sample.z != z) {
            sample.x = x;
            sample.z = z;
            sample.filled = true;
            survey(sample.spot, x, z);
            if (sample.spot.where > 0) {
                details(sample.spot);
            }
        }
        return sample.spot;
    }

    private double biome(Spot spot) {
        return spot.whole > 0.5 && spot.out < BIOME_OUT + 26 * noise(spot.x * 0.5, 130, spot.z * 0.5) ? 1 : 0;
    }

    double noise(double x, double y, double z) {
        NormalNoise noise = noise();
        return noise == null ? 0 : noise.getValue(x, y, z);
    }

    static double wall(double out) {
        if (out <= 0) {
            return 0;
        }
        for (int i = 1; i < WALL.length; i++) {
            if (out < WALL[i][0]) {
                return Mth.lerp((out - WALL[i - 1][0]) / (WALL[i][0] - WALL[i - 1][0]), WALL[i - 1][1], WALL[i][1]);
            }
        }
        return 1;
    }

    private void survey(Spot spot, double x, double z) {
        Points points = points();
        ColumnMemo.Column point = points.point(x, z);
        spot.x = x;
        spot.z = z;
        spot.strength = 0;
        spot.whole = 0;
        spot.out = Double.MAX_VALUE;
        spot.where = points.value(WHERE, point);
        if (spot.where <= 0) {
            return;
        }
        double line = points.value(LINE, point);
        double east = (points.value(LINE, points.point(x + SPAN, z)) - points.value(LINE, points.point(x - SPAN, z))) / (2 * SPAN);
        double south = (points.value(LINE, points.point(x, z + SPAN)) - points.value(LINE, points.point(x, z - SPAN))) / (2 * SPAN);
        double slope = Math.sqrt(east * east + south * south);
        double sign = line < 0 ? -1 : 1;
        spot.side = line / Math.max(slope, SLOPE_MIN);
        spot.towardX = slope < 1.0e-9 ? -1 : -sign * east / slope;
        spot.towardZ = slope < 1.0e-9 ? 0 : -sign * south / slope;
        spot.whole = smooth(0, WHOLE, spot.where);
        double half = Mth.clamp(HALF + HALF_MORE * noise(x * 0.076, 10, z * 0.076), HALF_MIN, HALF_MAX) * (0.4 + 0.6 * spot.whole);
        double rugged = GULLY * noise(x * 0.42, 210, z * 0.42) + FINE * noise(x * 1.07, 50, z * 1.07);
        spot.out = Math.abs(spot.side) - half + BUTTRESS * noise(x * 0.25, 30, z * 0.25) + (rugged > 0 ? OUTCROPS * rugged : rugged);
        double pool = smooth(POOL_FROM, POOL_FULL, noise(x * 0.11, 190, z * 0.11));
        spot.river = Math.abs(spot.side - MEANDER * spot.whole * noise(x * 0.168, 90, z * 0.168)) / (1 + POOL_WIDER * pool * spot.whole);
        spot.base = 128 * (1 + points.value(LAND, point));
        spot.land = TerrainShape.surfaceFor(spot.base);
        double height = Mth.clamp(RIM + RIM_MORE * noise(x * 0.133, 70, z * 0.133), RIM_MIN, RIM_MAX);
        spot.rim = Math.max(spot.land, FLOOR + height * (1 - smooth(FADE_FROM, FADE_TO, spot.out)));
        shape(spot);
    }

    private void shape(Spot spot) {
        double meadow = FLOOR + 1.3 * noise(spot.x * 0.53, 110, spot.z * 0.53);
        double target;
        if (spot.out <= 0 || spot.river < BANK_END) {
            double ground = spot.river < RIVER_HALF ? Mth.lerp(smooth(0, RIVER_HALF, spot.river), RIVER_BED, 61.2) : Mth.lerp(smooth(RIVER_HALF, BANK_END, spot.river), 62.4, meadow);
            target = spot.out <= 0 ? ground : Math.max(ground, meadow + wall(spot.out) * (spot.rim - meadow));
        } else {
            target = meadow + wall(spot.out) * (spot.rim - meadow);
        }
        spot.target = Mth.lerp(spot.whole, spot.land, target);
        spot.strength = spot.whole * (1 - smooth(FADE_FROM + 10, FADE_TO, spot.out));
    }

    private void details(Spot spot) {
        if (spot.out > FADE_TO) {
            return;
        }
        Near near = near(Mth.floor(spot.x), Mth.floor(spot.z));
        if (near.domes.length > 0) {
            double wobble = 0.22 * noise(spot.x * 0.55, 150, spot.z * 0.55);
            double top = spot.rim;
            for (Dome dome : near.domes) {
                top = Math.max(top, dome.top(spot.x, spot.z, wobble));
            }
            if (top > spot.rim) {
                spot.rim = top;
                shape(spot);
            }
        }
        for (Fall fall : near.falls) {
            notch(spot, fall);
        }
    }

    private void notch(Spot spot, Fall fall) {
        int behind = fall.behind(Mth.floor(spot.x), Mth.floor(spot.z));
        int along = fall.along(Mth.floor(spot.x), Mth.floor(spot.z));
        if (behind < -6 || behind > Fall.NOTCH_REACH || Math.abs(along) > 26) {
            return;
        }
        double aside = Math.abs(along - fall.bend(Math.min(behind, fall.length()))) + 6 * noise(spot.x * 0.7, 170, spot.z * 0.7);
        double share = (1 - smooth(5, 19, aside)) * (1 - smooth(fall.length() + 6, Fall.NOTCH_REACH, behind)) * smooth(-6, 0, behind);
        double limit = fall.lip() + 1.3 + Fall.NOTCH_SLOPE * Math.max(0, behind);
        if (share > 0 && spot.target > limit) {
            spot.target = Mth.lerp(share, spot.target, limit);
        } else if (share > 0 && behind >= 0 && spot.target < limit) {
            spot.target = Mth.lerp(0.8 * share, spot.target, limit);
        }
    }

    private Near near(int x, int z) {
        int tileX = Math.floorDiv(x, TILE);
        int tileZ = Math.floorDiv(z, TILE);
        return this.tiles.get(cell(tileX, tileZ), () -> tile(tileX, tileZ));
    }

    private Near tile(int tileX, int tileZ) {
        double minX = tileX * (double) TILE - REACH;
        double minZ = tileZ * (double) TILE - REACH;
        double maxX = minX + TILE + 2 * REACH;
        double maxZ = minZ + TILE + 2 * REACH;
        List<Fall> falls = fallsWithin(minX, minZ, maxX, maxZ);
        List<Dome> domes = new ArrayList<>(2);
        for (int cellZ = Math.floorDiv(Mth.floor(minZ), DOME_CELL); cellZ <= Math.floorDiv(Mth.floor(maxZ), DOME_CELL); cellZ++) {
            for (int cellX = Math.floorDiv(Mth.floor(minX), DOME_CELL); cellX <= Math.floorDiv(Mth.floor(maxX), DOME_CELL); cellX++) {
                int x = cellX;
                int z = cellZ;
                this.domes.get(cell(cellX, cellZ), () -> Optional.ofNullable(planDome(x, z))).ifPresent(domes::add);
            }
        }
        return falls.isEmpty() && domes.isEmpty() ? Near.NOTHING : new Near(falls.toArray(new Fall[0]), domes.toArray(new Dome[0]));
    }

    private List<Fall> fallsWithin(double minX, double minZ, double maxX, double maxZ) {
        List<Fall> found = new ArrayList<>(2);
        for (int cellZ = Math.floorDiv(Mth.floor(minZ), FALL_CELL); cellZ <= Math.floorDiv(Mth.floor(maxZ), FALL_CELL); cellZ++) {
            for (int cellX = Math.floorDiv(Mth.floor(minX), FALL_CELL); cellX <= Math.floorDiv(Mth.floor(maxX), FALL_CELL); cellX++) {
                Fall fall = fall(cellX, cellZ);
                if (fall != null && fall.x() >= minX && fall.x() <= maxX && fall.z() >= minZ && fall.z() <= maxZ) {
                    found.add(fall);
                }
            }
        }
        return found;
    }

    public List<Fall> touching(ChunkPos chunk) {
        double reach = REACH - 24;
        return fallsWithin(chunk.getMinBlockX() - reach, chunk.getMinBlockZ() - reach, chunk.getMaxBlockX() + reach, chunk.getMaxBlockZ() + reach);
    }

    @Nullable
    public Fall fall(int cellX, int cellZ) {
        return this.falls.get(cell(cellX, cellZ), () -> Optional.ofNullable(keepFall(cellX, cellZ))).orElse(null);
    }

    @Nullable
    private Fall rawFall(int cellX, int cellZ) {
        return this.rawFalls.get(cell(cellX, cellZ), () -> Optional.ofNullable(planFall(cellX, cellZ))).orElse(null);
    }

    @Nullable
    private Fall keepFall(int cellX, int cellZ) {
        Fall own = rawFall(cellX, cellZ);
        if (own == null) {
            return null;
        }
        for (int k = 0; k < 9; k++) {
            Fall other = k == 4 ? null : rawFall(cellX + k % 3 - 1, cellZ + k / 3 - 1);
            if (other != null && other.seed() > own.seed() && Math.hypot(other.x() - own.x(), other.z() - own.z()) < FALL_APART) {
                return null;
            }
        }
        return own;
    }

    @Nullable
    private Fall planFall(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        RandomSource random = random(noise, cellX, cellZ, FALL_SALT);
        Spot spot = new Spot();
        for (int i = 0; i < FALL_TRIES; i++) {
            survey(spot, (cellX + random.nextDouble()) * FALL_CELL, (cellZ + random.nextDouble()) * FALL_CELL);
            for (int k = 0; k < FALL_STEPS && spot.where >= FALL_WHERE && Math.abs(spot.out - LIP_AT) > 1 && Math.abs(spot.out) < 110; k++) {
                double move = Mth.clamp(LIP_AT - spot.out, -40, 40);
                survey(spot, spot.x - spot.towardX * move, spot.z - spot.towardZ * move);
            }
            double square = Math.max(Math.abs(spot.towardX), Math.abs(spot.towardZ));
            if (spot.where < FALL_WHERE || Math.abs(spot.out - LIP_AT) > 2 || square < SQUARE) {
                continue;
            }
            boolean alongX = Math.abs(spot.towardX) > Math.abs(spot.towardZ);
            int dx = alongX ? spot.towardX > 0 ? 1 : -1 : 0;
            int dz = alongX ? 0 : spot.towardZ > 0 ? 1 : -1;
            int x = Mth.floor(spot.x);
            int z = Mth.floor(spot.z);
            int lip = Mth.floor(spot.target);
            survey(spot, x + POOL_AHEAD * dx, z + POOL_AHEAD * dz);
            int pool = Mth.clamp(Mth.ceil(spot.target), Mth.ceil(FLOOR), lip);
            if (spot.out > POOL_OUT || lip - pool < LEAST_DROP) {
                continue;
            }
            int held = 0;
            for (int behind = BROOK_STEP; behind <= BROOK_MAX; behind += BROOK_STEP) {
                survey(spot, x - behind * dx, z - behind * dz);
                if (spot.where < FALL_WHERE || spot.target < lip + behind * Fall.BROOK_RISE - BROOK_SAG) {
                    break;
                }
                held = behind;
            }
            int length = Math.min(34 + random.nextInt(16), held - BROOK_SPARE);
            if (length < BROOK_MIN) {
                continue;
            }
            return new Fall(x, z, dx, dz, lip, pool, length, random.nextDouble() * Mth.TWO_PI, random.nextLong());
        }
        return null;
    }

    @Nullable
    private Dome planDome(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        RandomSource random = random(noise, cellX, cellZ, DOME_SALT);
        Spot spot = new Spot();
        for (int i = 0; i < DOME_TRIES; i++) {
            survey(spot, (cellX + random.nextDouble()) * DOME_CELL, (cellZ + random.nextDouble()) * DOME_CELL);
            if (spot.where < FALL_WHERE || spot.out < DOME_FROM || spot.out > DOME_TO
                    || !fallsWithin(spot.x - DOME_CLEAR, spot.z - DOME_CLEAR, spot.x + DOME_CLEAR, spot.z + DOME_CLEAR).isEmpty()) {
                continue;
            }
            return new Dome(spot.x, spot.z, 25 + 18 * random.nextDouble(), spot.rim - 2, 24 + 26 * random.nextDouble());
        }
        return null;
    }
}

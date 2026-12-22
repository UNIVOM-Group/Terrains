package com.mrlacar.terrains.worldgen.caves;

import com.mrlacar.terrains.worldgen.desert.Oasis;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class CaveCaverns {
    public static final int FLOOR_MARGIN = 3;
    public static final int CEILING_MARGIN = 2;
    public static final double OUTLINE = 0.15;
    public static final double CEILING_BUMPS = 0.1;
    public static final double FINE_BUMPS = 1.5;
    public static final double FLOOR_BUMPS = 2.5;
    public static final double FLOOR_HILLS = 0.06;
    public static final double FLOOR_RISE = 0.3;
    public static final double WALL_FROM = 0.6;
    public static final double BASIN_FLAT = 1.5;
    public static final double BASIN = 16.0;
    public static final double SHAFT_LIP = 0.15;
    public static final double SHAFT_WOBBLE = 0.1;
    public static final int SHAFT_MIN_RADIUS = 8;
    public static final int SHAFT_MAX_RADIUS = 28;
    public static final int NO_GROUND = Integer.MIN_VALUE;
    public static final double PILLAR_FLARE = 0.9;
    public static final double PILLAR_WOBBLE = 1.28;
    private static final double PILLAR_INNER = 0.15;
    private static final double PILLAR_OUTER = 0.65;
    private static final double PILLAR_RING = 0.8;
    private static final double OASIS_PILLAR_OUTER = 0.78;
    private static final double OASIS_PILLAR_RING = 0.92;
    public static final int SLIT = 3;
    public static final int ROOF = 18;
    private static final int CELL_SLACK = 64;
    private static final int NEIGHBOUR_GROUND_MARGIN = 3;
    private static final double SHRINK = 0.85;
    private static final int CANDIDATES = 6;
    private static final int CACHE = 1 << 12;
    private static final double TAU = Math.PI * 2;
    private static final double[][] FIT_RINGS = {{0.45, 8}, {0.8, 12}, {1.1, 12}};
    private static final double FIT_SPACING = 24.0;
    private static final int RAYS = 16;
    private static final double RAY_STEP = 12.0;
    private static final double RAY_MARGIN = 4.0;
    private static final int RECENTRES = 2;
    private static final int PLACE_TRIES = 40;
    private static final int FEATURE_SALT = 7919;
    private static final int LAKE_SALT = 104729;
    private static final double LAKE_OFFSET = 0.08;
    private static final double LAKE_CLEAR = 4.0;
    private static final double WELL_INSIDE = OasisWells.BIG_CLEAR;
    private static final double OASIS_OWN = 0.5;
    private static final double OASIS_SHRINK = 0.93;
    private static final int BASE_DEPTH = 6;
    private static final int ROOM_STEPS = 3;

    public enum Outcome {
        NO_ZONE,
        SKIPPED,
        NO_ROOM,
        BIOME,
        PLACED
    }

    public enum Shaft {
        NONE,
        FLAT,
        LOW,
        DEEP,
        CLOSED,
        OPEN
    }

    @FunctionalInterface
    public interface BiomeAt {
        Holder<Biome> at(int x, int y, int z);
    }

    @FunctionalInterface
    public interface FlatnessAt {
        float at(int x, int z);
    }

    @FunctionalInterface
    public interface GroundAt {
        int top(int x, int z, int fromY, int toY);
    }

    @FunctionalInterface
    public interface ColumnCarver {
        void carve(int x, int z, int top, int bottom, boolean dry);
    }

    @FunctionalInterface
    public interface Sealer {
        void seal(int x, int y, int z, boolean solid);
    }

    public record Pillar(double x, double z, double radius, float phase) {
        public double waist(double angle) {
            return radius * (1 + 0.18 * Math.sin(3 * angle + phase) + 0.1 * Math.sin(5 * angle + 2.3 * phase));
        }

        public double reach() {
            return radius * PILLAR_WOBBLE * (1 + PILLAR_FLARE);
        }
    }

    public record Ledge(double angle, double halfWidth, double from, int top, float phase) {
        public double edge(double at) {
            double off = Math.abs(Mth.wrapDegrees((at - angle) * Mth.RAD_TO_DEG)) * Mth.DEG_TO_RAD;
            if (off >= halfWidth) {
                return 2;
            }
            double taper = off / halfWidth;
            return from + (1 - from) * taper * taper * taper + 0.04 * Math.sin(7 * at + phase);
        }
    }

    public record Pool(double x, double z, double radius, boolean fall, float phase) {
        public double outline(double angle) {
            return radius * (1 + 0.15 * Math.sin(2 * angle + phase) + 0.08 * Math.sin(3 * angle + 1.9 * phase));
        }

        public double edge(double px, double pz) {
            double dx = px - x;
            double dz = pz - z;
            return Math.sqrt(dx * dx + dz * dz) - outline(Math.atan2(dz, dx));
        }

        public double reach() {
            return radius * 1.23;
        }
    }

    public record Lake(double x, double z, double radius, float phase) {
        public double outline(double angle) {
            return radius * (1 + 0.12 * Math.sin(2 * angle + phase) + 0.07 * Math.sin(3 * angle + 1.7 * phase));
        }

        public double edge(double px, double pz) {
            double dx = px - x;
            double dz = pz - z;
            return Math.sqrt(dx * dx + dz * dz) - outline(Math.atan2(dz, dx));
        }

        public double reach() {
            return radius * 1.19;
        }
    }

    public record Plan(int gx, int gz, Outcome outcome, int type, double x, double z, double radius, int floor, int height,
                       float p1, float p2, float p3, double ox, double oz, Shaft shaft, double shaftX, double shaftZ, double shaftRadius,
                       @Nullable ResourceKey<Biome> blocker, int room, int grid, boolean dry, List<Pillar> pillars, List<Ledge> ledges,
                       List<Pool> pools, @Nullable Lake lake) {
        public boolean placed() {
            return outcome == Outcome.PLACED;
        }

        public boolean open() {
            return shaft == Shaft.OPEN;
        }

        public double reach() {
            return radius * (1 + OUTLINE);
        }
    }

    private record Features(List<Pillar> pillars, List<Ledge> ledges, List<Pool> pools) {
        static final Features NONE = new Features(List.of(), List.of(), List.of());
    }

    private final CaveTable.Caverns table;
    private final float minDepth;
    private final int floorMin;
    private final DensityFunction column;
    private final DensityFunction depth;
    private final BiomeAt biomes;
    private final FlatnessAt flatness;
    private final GroundAt ground;
    private final PositionalRandomFactory random;
    private final SimplexNoise noise;
    @Nullable
    private final CaveColumn cells;
    @Nullable
    private final OasisWells wells;
    private final AtomicReferenceArray<Plan> plans = new AtomicReferenceArray<>(CACHE);

    public CaveCaverns(CaveTable table, DensityFunction column, DensityFunction depth, BiomeAt biomes, FlatnessAt flatness, GroundAt ground,
                       PositionalRandomFactory random, @Nullable OasisWells wells) {
        this.table = table.caverns();
        this.minDepth = table.minDepth();
        this.floorMin = table.deepBelowY() + FLOOR_MARGIN;
        this.column = column;
        this.depth = depth;
        this.biomes = biomes;
        this.flatness = flatness;
        this.ground = ground;
        this.random = random;
        this.noise = new SimplexNoise(random.fromHashOf("shape"));
        this.cells = CaveColumn.find(column);
        this.wells = wells;
    }

    public CaveTable.Caverns table() {
        return table;
    }

    public boolean any() {
        return table.any();
    }

    public Plan plan(int gx, int gz) {
        return plan(table.spacing(), gx, gz);
    }

    public Plan plan(int grid, int gx, int gz) {
        int slot = (int) (HashCommon.mix(((long) gx << 32 ^ gz & 0xFFFFFFFFL) * 31 + grid) & CACHE - 1);
        Plan plan = plans.get(slot);
        if (plan != null && plan.gx() == gx && plan.gz() == gz && plan.grid() == grid) {
            return plan;
        }
        plan = decide(grid, gx, gz);
        plans.set(slot, plan);
        return plan;
    }

    public List<Plan> near(int minX, int minZ, int maxX, int maxZ) {
        List<Plan> found = new ArrayList<>(2);
        for (int grid : table.spacings()) {
            int reach = Mth.ceil(table.widest(grid) / 2.0 * (1 + OUTLINE)) + 1 + (table.perCell(grid) ? CELL_SLACK : 0);
            for (int gx = Math.floorDiv(minX - reach, grid); gx <= Math.floorDiv(maxX + reach, grid); gx++) {
                for (int gz = Math.floorDiv(minZ - reach, grid); gz <= Math.floorDiv(maxZ + reach, grid); gz++) {
                    Plan plan = plan(grid, gx, gz);
                    if (plan.placed() && plan.x() + plan.reach() >= minX && plan.x() - plan.reach() <= maxX + 1
                            && plan.z() + plan.reach() >= minZ && plan.z() - plan.reach() <= maxZ + 1) {
                        found.add(plan);
                    }
                }
            }
        }
        return found;
    }

    public void carve(ChunkPos pos, int[] groundTops, ColumnCarver carver) {
        if (!table.any()) {
            return;
        }
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        List<Plan> plans = near(minX, minZ, minX + 15, minZ + 15);
        if (plans.isEmpty()) {
            return;
        }
        int[] spans = new int[4];
        for (Plan plan : plans) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int count = spans(plan, minX + x, minZ + z, groundTops[z << 4 | x], spans);
                    for (int i = 0; i < count; i++) {
                        carver.carve(x, z, spans[2 * i], spans[2 * i + 1], plan.dry());
                    }
                }
            }
        }
    }

    public void seal(ChunkPos pos, int[] groundTops, Sealer carver) {
        if (!table.any()) {
            return;
        }
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        for (Plan plan : near(minX, minZ, minX + 15, minZ + 15)) {
            if (plan.dry()) {
                seal(plan, minX, minZ, groundTops, carver);
                restore(plan, minX, minZ, groundTops, carver);
            }
        }
    }

    private void restore(Plan plan, int minX, int minZ, int[] groundTops, Sealer carver) {
        int[] shell = new int[4];
        int[] carved = new int[4];
        for (Pillar pillar : plan.pillars()) {
            double reach = pillar.reach();
            int fromX = Math.max(0, Mth.floor(pillar.x() - reach) - minX);
            int toX = Math.min(15, Mth.ceil(pillar.x() + reach) - minX);
            int fromZ = Math.max(0, Mth.floor(pillar.z() - reach) - minZ);
            int toZ = Math.min(15, Mth.ceil(pillar.z() + reach) - minZ);
            for (int z = fromZ; z <= toZ; z++) {
                for (int x = fromX; x <= toX; x++) {
                    int ground = groundTops[z << 4 | x];
                    int shells = spans(plan, minX + x, minZ + z, ground, shell, false);
                    if (shells == 0) {
                        continue;
                    }
                    int carves = spans(plan, minX + x, minZ + z, ground, carved, true);
                    for (int k = 0; k < shells; k++) {
                        for (int y = shell[2 * k + 1]; y <= shell[2 * k]; y++) {
                            if (!within(carved, carves, y)) {
                                carver.seal(x, y, z, true);
                            }
                        }
                    }
                }
            }
        }
    }

    private void seal(Plan plan, int minX, int minZ, int[] groundTops, Sealer carver) {
        int[][] around = new int[18 * 18][];
        int[] counts = new int[18 * 18];
        int[] buffer = new int[4];
        for (int z = -1; z <= 16; z++) {
            for (int x = -1; x <= 16; x++) {
                boolean inside = x >= 0 && x < 16 && z >= 0 && z < 16;
                int ground = groundTops[Mth.clamp(z, 0, 15) << 4 | Mth.clamp(x, 0, 15)];
                if (!inside && ground != NO_GROUND) {
                    ground += NEIGHBOUR_GROUND_MARGIN;
                }
                int count = spans(plan, minX + x, minZ + z, ground, buffer);
                int index = (z + 1) * 18 + x + 1;
                counts[index] = count;
                around[index] = count == 0 ? null : Arrays.copyOf(buffer, 2 * count);
            }
        }
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int index = (z + 1) * 18 + x + 1;
                int[] own = around[index];
                int ownCount = counts[index];
                for (int side = 0; side < 4; side++) {
                    int other = index + (side == 0 ? 1 : side == 1 ? -1 : side == 2 ? 18 : -18);
                    int[] next = around[other];
                    for (int k = 0; k < counts[other]; k++) {
                        for (int y = next[2 * k + 1]; y <= next[2 * k]; y++) {
                            if (!within(own, ownCount, y)) {
                                carver.seal(x, y, z, false);
                            }
                        }
                    }
                }
                for (int k = 0; k < ownCount; k++) {
                    if (!within(own, ownCount, own[2 * k] + 1)) {
                        carver.seal(x, own[2 * k] + 1, z, false);
                    }
                }
                if (plan.lake() != null && ownCount > 0) {
                    int floor = own[2 * ownCount - 1] - 1;
                    if (floor < plan.floor() + plan.height()) {
                        for (int y = floor; y > floor - BASE_DEPTH; y--) {
                            carver.seal(x, y, z, true);
                        }
                    }
                }
            }
        }
    }

    private static boolean within(@Nullable int[] spans, int count, int y) {
        for (int k = 0; k < count; k++) {
            if (y <= spans[2 * k] && y >= spans[2 * k + 1]) {
                return true;
            }
        }
        return false;
    }

    public int spans(Plan plan, int x, int z, int groundY, int[] out) {
        return spans(plan, x, z, groundY, out, true);
    }

    private int spans(Plan plan, int x, int z, int groundY, int[] out, boolean pillars) {
        double dx = x + 0.5 - plan.x();
        double dz = z + 0.5 - plan.z();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance >= plan.reach()) {
            return 0;
        }
        double angle = Math.atan2(dz, dx);
        double rh = distance / (plan.radius() * (1 + OUTLINE * wave(angle, plan)));
        if (rh >= 1) {
            return 0;
        }
        double ceiling = plan.floor() + plan.height() * (dome(rh) + CEILING_BUMPS * noise.getValue(x / 28.0 + plan.ox(), z / 28.0 + plan.oz()))
                + FINE_BUMPS * noise.getValue(x / 7.0 + plan.oz(), z / 7.0 + plan.ox());
        double wall = Math.max(0, rh - WALL_FROM) / (1 - WALL_FROM);
        double floor = plan.floor() + FLOOR_BUMPS * noise.getValue(x / 22.0 - plan.ox(), z / 22.0 - plan.oz())
                + plan.height() * FLOOR_RISE * wall * wall;
        if (plan.dry()) {
            floor += plan.height() * FLOOR_HILLS * noise.getValue(x / 64.0 + plan.oz(), z / 64.0 - plan.ox());
        }
        if (plan.lake() != null) {
            double edge = plan.lake().edge(x + 0.5, z + 0.5) - BASIN_FLAT;
            if (edge < BASIN) {
                double weight = edge <= 0 ? 1 : 1 - edge / BASIN;
                weight = weight * weight * (3 - 2 * weight);
                floor = Mth.lerp(weight, floor, plan.floor());
            }
        }
        int top = Mth.floor(ceiling);
        int bottom = Mth.floor(floor) + 1;
        if (plan.dry()) {
            for (Ledge ledge : plan.ledges()) {
                if (rh >= ledge.edge(angle)) {
                    bottom = Math.max(bottom, ledge.top() + 1);
                }
            }
            for (Pillar pillar : pillars ? plan.pillars() : List.<Pillar>of()) {
                double px = x + 0.5 - pillar.x();
                double pz = z + 0.5 - pillar.z();
                double reach = pillar.reach();
                double d2 = px * px + pz * pz;
                if (d2 >= reach * reach || top < bottom) {
                    continue;
                }
                double d = Math.sqrt(d2);
                double waist = pillar.waist(Math.atan2(pz, px));
                if (d <= waist) {
                    bottom = top + 1;
                    break;
                }
                double q = (d / waist - 1) / PILLAR_FLARE;
                if (q >= 1) {
                    continue;
                }
                double open = Math.sqrt(Math.sqrt(q));
                int span = top - bottom;
                int low = bottom + (int) Math.floor((1 - open) * 0.5 * span);
                int high = bottom + (int) Math.ceil((1 + open) * 0.5 * span);
                bottom = low;
                top = Math.min(top, high);
            }
            if (groundY != NO_GROUND) {
                top = Math.min(top, groundY - ROOF);
            }
            if (top - bottom < SLIT) {
                bottom = top + 1;
            }
        }
        int count = 0;
        if (plan.open() && groundY != NO_GROUND && groundY > top) {
            double sx = x + 0.5 - plan.shaftX();
            double sz = z + 0.5 - plan.shaftZ();
            double shaft = Math.sqrt(sx * sx + sz * sz) / (plan.shaftRadius() * (1 + SHAFT_WOBBLE * wave(2 * Math.atan2(sz, sx) + 1, plan)));
            if (shaft < 1 + SHAFT_LIP) {
                int from = shaft <= 1 ? top + 1 : top + 1 + Mth.ceil((groundY - top) * (shaft - 1) / SHAFT_LIP);
                if (from <= groundY) {
                    if (top >= bottom && from <= top + 1) {
                        out[0] = groundY;
                        out[1] = bottom;
                        return 1;
                    }
                    out[0] = groundY;
                    out[1] = from;
                    count = 1;
                }
            }
        }
        if (top >= bottom) {
            out[2 * count] = top;
            out[2 * count + 1] = bottom;
            count++;
        }
        return count;
    }

    public static double dome(double rh) {
        return rh <= 0 ? 1 : rh >= 1 ? 0 : Math.pow(1 - Math.pow(rh, 2.5), 0.4);
    }

    private static double wave(double angle, Plan plan) {
        return (0.6 * Math.sin(2 * angle + plan.p1()) + 0.3 * Math.sin(3 * angle + plan.p2()) + 0.25 * Math.sin(5 * angle + plan.p3())) / 1.15;
    }

    public int upperType(double x, double z) {
        return CaveTable.unpack((int) column.compute(new DensityFunction.SinglePointContext(Mth.floor(x), 0, Mth.floor(z))), CaveTable.UPPER);
    }

    private Plan decide(int grid, int gx, int gz) {
        RandomSource dice = random.at(gx, grid == table.spacing() ? 0 : grid, gz);
        float pick = dice.nextFloat();
        double widthPick = dice.nextDouble();
        double heightPick = dice.nextDouble();
        float floorPick = dice.nextFloat();
        float sinkholePick = dice.nextFloat();
        double shaftAngle = dice.nextDouble() * TAU;
        double shaftOffset = dice.nextDouble() * 0.25;
        double shaftScale = 0.35 + 0.2 * dice.nextDouble();
        float p1 = (float) (dice.nextDouble() * TAU);
        float p2 = (float) (dice.nextDouble() * TAU);
        float p3 = (float) (dice.nextDouble() * TAU);
        double ox = dice.nextDouble() * 4096.0;
        double oz = dice.nextDouble() * 4096.0;
        Outcome failed = Outcome.NO_ZONE;
        int failedType = 0;
        double failedX = (gx + 0.5) * grid;
        double failedZ = (gz + 0.5) * grid;
        Trial trial = new Trial();
        boolean perCell = table.perCell(grid);
        if (!perCell && wells != null && table.wells(grid)) {
            for (Oasis oasis : wells.in(gx * grid, gz * grid, (gx + 1) * grid - 1, (gz + 1) * grid - 1)) {
                Plan plan = wellPlan(grid, gx, gz, oasis, widthPick, heightPick, floorPick, p1, p2, p3, ox, oz, trial);
                if (plan != null) {
                    return plan;
                }
            }
        }
        for (int candidate = 0; candidate < (perCell ? 1 : CANDIDATES); candidate++) {
            double x;
            double z;
            int type;
            Inside inside;
            double slack;
            if (perCell) {
                type = cells == null ? 0 : cells.claimedType(gx, gz, CaveTable.UPPER);
                double[] centre = cells == null ? new double[]{failedX, failedZ} : cells.centre(gx, gz);
                x = centre[0];
                z = centre[1];
                long owner = CaveColumn.key(gx, gz);
                inside = (px, pz, d) -> cells.ownerAt(Mth.floor(px), Mth.floor(pz)) == owner;
                slack = CELL_SLACK;
            } else {
                x = (gx + 0.2 + 0.6 * dice.nextDouble()) * grid;
                z = (gz + 0.2 + 0.6 * dice.nextDouble()) * grid;
                type = upperType(x, z);
                int wanted = type;
                CaveTable.Cavern found = table.get(type);
                if (found != null && found.oasis()) {
                    double fromX = gx * (double) grid;
                    double fromZ = gz * (double) grid;
                    double own = OASIS_OWN * Mth.lerp(widthPick, found.minWidth(), found.maxWidth()) / 2.0;
                    inside = (px, pz, d) -> {
                        if (px < fromX || px >= fromX + grid || pz < fromZ || pz >= fromZ + grid) {
                            return false;
                        }
                        int at = upperType(px, pz);
                        return (d <= own ? at == wanted : found.takes(at)) && (wells == null || !wells.underBig(px, pz));
                    };
                } else {
                    inside = (px, pz, d) -> upperType(px, pz) == wanted;
                }
                slack = 0;
            }
            CaveTable.Cavern kind = table.get(type);
            if (kind == null || kind.spacing() != grid || kind.perCell() != perCell) {
                continue;
            }
            failedType = type;
            failedX = x;
            failedZ = z;
            if (pick >= kind.chance()) {
                return none(grid, gx, gz, Outcome.SKIPPED, type, x, z, null, 0);
            }
            int height = Math.min(kind.maxHeight(), kind.minHeight() + (int) (heightPick * (kind.maxHeight() - kind.minHeight() + 1)));
            double radius = Mth.lerp(widthPick, kind.minWidth(), kind.maxWidth()) / 2.0;
            if (kind.dry()) {
                if (!inside.at(x, z, 0)) {
                    failed = Outcome.BIOME;
                    trial.blocker = null;
                    continue;
                }
                double[] centre = recentre(inside, x, z, radius * (1 + OUTLINE) + RAY_MARGIN, grid, gx, gz, slack);
                x = centre[0];
                z = centre[1];
                double ray = kind.oasis() ? room(inside, x, z, radius * (1 + OUTLINE) + RAY_MARGIN) : centre[2];
                radius = Math.min(radius, (ray - RAY_MARGIN) / (1 + OUTLINE));
                if (radius < kind.smallest() / 2.0 - 1.0e-6) {
                    failed = Outcome.BIOME;
                    trial.blocker = null;
                    continue;
                }
            }
            double shrink = kind.oasis() ? OASIS_SHRINK : SHRINK;
            for (; radius >= kind.smallest() / 2.0 - 1.0e-6; radius *= shrink) {
                int[] fit = fit(kind, x, z, radius, height, floorPick, trial);
                if (fit == null) {
                    failed = Outcome.NO_ROOM;
                    continue;
                }
                if (!holds(kind, x, z, radius, fit[0], fit[1], trial)) {
                    failed = Outcome.BIOME;
                    continue;
                }
                Shaft shaft = Shaft.NONE;
                double shaftX = 0;
                double shaftZ = 0;
                double shaftRadius = 0;
                if (kind.sinkholes() > 0) {
                    shaftRadius = Math.max(SHAFT_MIN_RADIUS, Math.min(SHAFT_MAX_RADIUS, radius * shaftScale));
                    shaftX = x + Math.cos(shaftAngle) * shaftOffset * radius;
                    shaftZ = z + Math.sin(shaftAngle) * shaftOffset * radius;
                    shaft = sinkhole(shaftX, shaftZ, shaftRadius, fit[0] + fit[1]);
                    if (shaft == Shaft.OPEN && sinkholePick >= kind.sinkholes()) {
                        shaft = Shaft.CLOSED;
                    }
                }
                Lake lake = kind.oasis() ? lake(kind, grid, gx, gz, x, z, radius, false) : null;
                Features features = kind.dry() ? features(kind, grid, gx, gz, x, z, radius, fit[0], fit[1], shaft == Shaft.OPEN, shaftX, shaftZ,
                        shaftRadius, lake) : Features.NONE;
                return new Plan(gx, gz, Outcome.PLACED, type, x, z, radius, fit[0], fit[1], p1, p2, p3, ox, oz, shaft, shaftX, shaftZ,
                        shaftRadius, null, trial.room, grid, kind.dry(), features.pillars(), features.ledges(), features.pools(), lake);
            }
        }
        return none(grid, gx, gz, failed, failedType, failedX, failedZ, trial.blocker, trial.room);
    }

    @Nullable
    private Plan wellPlan(int grid, int gx, int gz, Oasis oasis, double widthPick, double heightPick, float floorPick, float p1, float p2, float p3,
                          double ox, double oz, Trial trial) {
        Oasis.Well well = oasis.well;
        if (well == null) {
            return null;
        }
        double x = well.x();
        double z = well.z();
        int type = upperType(x, z);
        CaveTable.Cavern kind = table.get(type);
        if (kind == null || !kind.wells() || kind.spacing() != grid) {
            return null;
        }
        double own = OASIS_OWN * Mth.lerp(widthPick, kind.minWidth(), kind.maxWidth()) / 2.0;
        Inside inside = (px, pz, d) -> {
            if (oasis.rho(px, pz) >= WELL_INSIDE) {
                return false;
            }
            int at = upperType(px, pz);
            return d <= own ? at == type : kind.takes(at);
        };
        int height = Math.min(kind.maxHeight(), kind.minHeight() + (int) (heightPick * (kind.maxHeight() - kind.minHeight() + 1)));
        double radius = Mth.lerp(widthPick, kind.minWidth(), kind.maxWidth()) / 2.0;
        radius = Math.min(radius, (room(inside, x, z, radius * (1 + OUTLINE) + RAY_MARGIN) - RAY_MARGIN) / (1 + OUTLINE));
        for (; radius >= kind.smallest() / 2.0 - 1.0e-6; radius *= OASIS_SHRINK) {
            int[] fit = fit(kind, x, z, radius, height, floorPick, trial);
            if (fit == null || !holds(kind, x, z, radius, fit[0], fit[1], trial)) {
                continue;
            }
            Lake lake = lake(kind, grid, gx, gz, x, z, radius, true);
            Features features = features(kind, grid, gx, gz, x, z, radius, fit[0], fit[1], true, x, z, well.radius(), lake);
            return new Plan(gx, gz, Outcome.PLACED, type, x, z, radius, fit[0], fit[1], p1, p2, p3, ox, oz, Shaft.OPEN, x, z, well.radius(), null,
                    trial.room, grid, true, features.pillars(), features.ledges(), features.pools(), lake);
        }
        return null;
    }

    private Lake lake(CaveTable.Cavern kind, int grid, int gx, int gz, double x, double z, double radius, boolean centred) {
        RandomSource dice = random.at(gx, LAKE_SALT + grid, gz);
        double share = Mth.lerp(dice.nextDouble(), kind.lakeMin(), kind.lakeMax());
        double angle = dice.nextDouble() * TAU;
        double offset = centred ? 0 : LAKE_OFFSET * radius * dice.nextDouble();
        float phase = (float) (dice.nextDouble() * TAU);
        return new Lake(x + Math.cos(angle) * offset, z + Math.sin(angle) * offset, share * radius, phase);
    }

    private static double room(Inside inside, double x, double z, double limit) {
        double least = limit;
        for (int k = 0; k < RAYS; k++) {
            double angle = TAU * k / RAYS;
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            double d = RAY_STEP;
            while (d < limit && inside.at(x + cos * d, z + sin * d, d)) {
                d += RAY_STEP;
            }
            if (d < limit) {
                double near = d - RAY_STEP;
                double far = d;
                for (int i = 0; i < ROOM_STEPS; i++) {
                    double middle = (near + far) * 0.5;
                    if (inside.at(x + cos * middle, z + sin * middle, middle)) {
                        near = middle;
                    } else {
                        far = middle;
                    }
                }
                least = Math.min(least, near);
            }
        }
        return least;
    }

    @FunctionalInterface
    private interface Inside {
        boolean at(double x, double z, double distance);
    }

    private double[] recentre(Inside inside, double x, double z, double limit, int grid, int gx, int gz, double slack) {
        double least = limit;
        double[] rays = new double[RAYS];
        for (int round = 0; round <= RECENTRES; round++) {
            double sum = 0;
            least = limit;
            for (int k = 0; k < RAYS; k++) {
                double angle = TAU * k / RAYS;
                double cos = Math.cos(angle);
                double sin = Math.sin(angle);
                double d = RAY_STEP;
                while (d < limit && inside.at(x + cos * d, z + sin * d, d)) {
                    d += RAY_STEP;
                }
                double ray = Math.min(limit, d - RAY_STEP * 0.5);
                rays[k] = ray;
                sum += ray;
                least = Math.min(least, ray);
            }
            if (round == RECENTRES || least >= limit) {
                break;
            }
            double mean = sum / RAYS;
            double sx = 0;
            double sz = 0;
            for (int k = 0; k < RAYS; k++) {
                double angle = TAU * k / RAYS;
                sx += (rays[k] - mean) * Math.cos(angle);
                sz += (rays[k] - mean) * Math.sin(angle);
            }
            double nx = Mth.clamp(x + sx * 2.0 / RAYS, gx * (double) grid - slack, (gx + 1) * (double) grid + slack);
            double nz = Mth.clamp(z + sz * 2.0 / RAYS, gz * (double) grid - slack, (gz + 1) * (double) grid + slack);
            if ((nx - x) * (nx - x) + (nz - z) * (nz - z) < 4 || !inside.at(nx, nz, 0)) {
                break;
            }
            x = nx;
            z = nz;
        }
        return new double[]{x, z, least};
    }

    private Features features(CaveTable.Cavern kind, int grid, int gx, int gz, double x, double z, double radius, int floor, int height,
                              boolean open, double shaftX, double shaftZ, double shaftRadius, @Nullable Lake lake) {
        RandomSource dice = random.at(gx, FEATURE_SALT + grid, gz);
        List<Pillar> pillars = new ArrayList<>();
        int wanted = between(dice, kind.pillars());
        for (int tries = 0; pillars.size() < wanted && tries < PLACE_TRIES * Math.max(1, wanted); tries++) {
            double angle = dice.nextDouble() * TAU;
            double spread = dice.nextDouble();
            double waist = lake == null ? 3.5 + 3.5 * dice.nextDouble() : 2.2 + 1.8 * dice.nextDouble();
            float phase = (float) (dice.nextDouble() * TAU);
            double outer = (lake == null ? PILLAR_RING : OASIS_PILLAR_RING) - (waist * PILLAR_WOBBLE * (1 + PILLAR_FLARE) + 2) / radius;
            if (outer <= PILLAR_INNER) {
                continue;
            }
            double rh = PILLAR_INNER + (Math.min(lake == null ? PILLAR_OUTER : OASIS_PILLAR_OUTER, outer) - PILLAR_INNER) * Math.sqrt(spread);
            Pillar pillar = new Pillar(x + Math.cos(angle) * rh * radius, z + Math.sin(angle) * rh * radius, waist, phase);
            if (!clear(pillar.x(), pillar.z(), pillar.reach() + 4, open, shaftX, shaftZ, shaftRadius)) {
                continue;
            }
            if (lake != null && distance(pillar.x(), pillar.z(), lake.x(), lake.z()) < lake.reach() + pillar.reach() + LAKE_CLEAR) {
                continue;
            }
            boolean apart = true;
            for (Pillar other : pillars) {
                if (distance(pillar.x(), pillar.z(), other.x(), other.z()) < pillar.reach() + other.reach() + 6) {
                    apart = false;
                    break;
                }
            }
            if (apart) {
                pillars.add(pillar);
            }
        }
        List<Ledge> ledges = new ArrayList<>();
        wanted = between(dice, kind.ledges());
        for (int tries = 0; ledges.size() < wanted && tries < PLACE_TRIES * Math.max(1, wanted); tries++) {
            double angle = dice.nextDouble() * TAU;
            double half = 0.35 + 0.35 * dice.nextDouble();
            double from = 0.72 + 0.13 * dice.nextDouble();
            int top = floor + (int) Math.round(height * (0.2 + 0.18 * dice.nextDouble()));
            float phase = (float) (dice.nextDouble() * TAU);
            boolean free = true;
            for (Ledge other : ledges) {
                double off = Math.abs(Mth.wrapDegrees((angle - other.angle()) * Mth.RAD_TO_DEG)) * Mth.DEG_TO_RAD;
                if (off < half + other.halfWidth() + 0.15) {
                    free = false;
                    break;
                }
            }
            if (free) {
                ledges.add(new Ledge(angle, half, from, top, phase));
            }
        }
        List<Pool> pools = new ArrayList<>();
        int falls = between(dice, kind.waterfalls());
        int extra = falls > 0 ? 1 + dice.nextInt(3) : 0;
        for (int i = 0; i < falls + extra; i++) {
            boolean fall = i < falls;
            for (int tries = 0; tries < PLACE_TRIES; tries++) {
                double angle = dice.nextDouble() * TAU;
                double rh = fall ? 0.2 + 0.42 * Math.sqrt(dice.nextDouble()) : 0.1 + 0.6 * Math.sqrt(dice.nextDouble());
                double size = fall ? 3.5 + 2.5 * dice.nextDouble() : 3 + 4 * dice.nextDouble();
                float phase = (float) (dice.nextDouble() * TAU);
                Pool pool = new Pool(x + Math.cos(angle) * rh * radius, z + Math.sin(angle) * rh * radius, size, fall, phase);
                if (!clear(pool.x(), pool.z(), pool.reach() + 4, open, shaftX, shaftZ, shaftRadius)) {
                    continue;
                }
                boolean apart = true;
                for (Pillar pillar : pillars) {
                    if (distance(pool.x(), pool.z(), pillar.x(), pillar.z()) < pool.reach() + pillar.reach() + 3) {
                        apart = false;
                        break;
                    }
                }
                for (Pool other : pools) {
                    if (apart && distance(pool.x(), pool.z(), other.x(), other.z()) < pool.reach() + other.reach() + 6) {
                        apart = false;
                    }
                }
                if (apart) {
                    pools.add(pool);
                    break;
                }
            }
        }
        return new Features(List.copyOf(pillars), List.copyOf(ledges), List.copyOf(pools));
    }

    private static boolean clear(double x, double z, double reach, boolean open, double shaftX, double shaftZ, double shaftRadius) {
        return !open || distance(x, z, shaftX, shaftZ) >= shaftRadius * (1 + SHAFT_LIP + SHAFT_WOBBLE) + reach;
    }

    private static double distance(double ax, double az, double bx, double bz) {
        return Math.sqrt((ax - bx) * (ax - bx) + (az - bz) * (az - bz));
    }

    private static int between(RandomSource dice, int[] range) {
        return range[0] + dice.nextInt(range[1] - range[0] + 1);
    }

    private static final class Trial {
        @Nullable
        ResourceKey<Biome> blocker;
        int room = Integer.MIN_VALUE;
    }

    private static Plan none(int grid, int gx, int gz, Outcome outcome, int type, double x, double z, @Nullable ResourceKey<Biome> blocker, int room) {
        return new Plan(gx, gz, outcome, type, x, z, 0, 0, 0, 0, 0, 0, 0, 0, Shaft.NONE, 0, 0, 0, blocker, room, grid, false, List.of(), List.of(),
                List.of(), null);
    }

    private int deepTop(double x, double z) {
        double atZero = depth.compute(new DensityFunction.SinglePointContext(Mth.floor(x), 0, Mth.floor(z)));
        return Mth.floor((atZero - minDepth) / CaveZones.DEPTH_PER_BLOCK);
    }

    private int[] fit(CaveTable.Cavern kind, double x, double z, double radius, int height, float floorPick, Trial trial) {
        int low = kind.fixedFloor() ? kind.floorLow() : floorMin;
        int high = kind.fixedFloor() ? kind.floorHigh() : Integer.MAX_VALUE;
        double reach = radius * (1 + OUTLINE);
        double floorMax = Double.MAX_VALUE;
        double tallest = Double.MAX_VALUE;
        for (int ring = -1; ring < FIT_RINGS.length; ring++) {
            double distance = ring < 0 ? 0 : FIT_RINGS[ring][0] * radius;
            int points = ring < 0 ? 1 : Math.max((int) FIT_RINGS[ring][1], Mth.ceil(TAU * distance / FIT_SPACING));
            double rise = dome(distance / reach) + CEILING_BUMPS;
            for (int k = 0; k < points; k++) {
                double angle = TAU * k / points;
                int limit = deepTop(x + Math.cos(angle) * distance, z + Math.sin(angle) * distance) - CEILING_MARGIN - Mth.ceil(FINE_BUMPS);
                floorMax = Math.min(floorMax, limit - height * rise);
                tallest = Math.min(tallest, (limit - low) / rise);
            }
        }
        int highestFloor = Math.min(Mth.floor(floorMax), high);
        if (highestFloor >= low) {
            return new int[]{low + Math.min(highestFloor - low, (int) (floorPick * (highestFloor - low + 1))), height};
        }
        int squeezed = Mth.floor(tallest);
        trial.room = Math.max(trial.room, squeezed);
        return squeezed >= kind.minHeight() ? new int[]{low, squeezed} : null;
    }

    private boolean holds(CaveTable.Cavern kind, double x, double z, double radius, int floor, int height, Trial trial) {
        if (!is(kind, x, floor + 2, z, trial) || !is(kind, x, floor + height / 2, z, trial) || !is(kind, x, floor + height - 3, z, trial)) {
            return false;
        }
        double inner = 0.55 * radius;
        for (int k = 0; k < 8; k++) {
            double angle = TAU * k / 8;
            if (!takes(kind, x + Math.cos(angle) * inner, floor + (int) (0.7 * height), z + Math.sin(angle) * inner, trial)) {
                return false;
            }
        }
        double outer = radius * (1 + OUTLINE) + 3;
        for (int k = 0; k < 12; k++) {
            double angle = TAU * (k + 0.5) / 12;
            double px = x + Math.cos(angle) * outer;
            double pz = z + Math.sin(angle) * outer;
            if (!takes(kind, px, floor + 2, pz, trial) || !takes(kind, px, floor + (int) (0.35 * height), pz, trial)) {
                return false;
            }
        }
        return true;
    }

    private boolean is(CaveTable.Cavern kind, double x, int y, double z, Trial trial) {
        return in(kind, x, y, z, trial, false);
    }

    private boolean takes(CaveTable.Cavern kind, double x, int y, double z, Trial trial) {
        return in(kind, x, y, z, trial, true);
    }

    private boolean in(CaveTable.Cavern kind, double x, int y, double z, Trial trial, boolean into) {
        Holder<Biome> biome = biomes.at(Mth.floor(x), y, Mth.floor(z));
        if (biome.is(kind.biome())) {
            return true;
        }
        if (into) {
            for (ResourceKey<Biome> other : kind.into()) {
                if (biome.is(other)) {
                    return true;
                }
            }
        }
        trial.blocker = biome.unwrapKey().orElse(null);
        return false;
    }

    private Shaft sinkhole(double x, double z, double radius, int ceiling) {
        double lip = radius * (1 + SHAFT_LIP) + 2;
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int k = -1; k < 8; k++) {
            double px = k < 0 ? x : x + Math.cos(TAU * k / 8) * lip;
            double pz = k < 0 ? z : z + Math.sin(TAU * k / 8) * lip;
            if (flatness.at(Mth.floor(px), Mth.floor(pz)) > table.sinkholeFlatness()) {
                return Shaft.FLAT;
            }
            int top = deepTop(px, pz);
            int surface = ground.top(Mth.floor(px), Mth.floor(pz), Math.min(top + 128, 319), top);
            lowest = Math.min(lowest, surface);
            highest = Math.max(highest, surface);
        }
        if (lowest < table.sinkholeGround()) {
            return Shaft.LOW;
        }
        return highest - ceiling > table.sinkholeDepth() ? Shaft.DEEP : Shaft.OPEN;
    }
}

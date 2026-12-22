package com.mrlacar.terrains.worldgen.volcano;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class VolcanoTerraces {
    public static final double RIM = 1.8;
    public static final double RING = 3.0;
    public static final double LAVA_RING = 1.5;
    public static final double VENT = 0.35;
    static final double SPILL = 2.0;
    static final float SPRING_FROM = 0.4f;
    static final float SPRING_UNTIL = 0.7f;
    static final float LAVA_FROM = 0.1f;
    static final float LAVA_UNTIL = 0.3f;
    public static final double SPRING_LOW = 0.25;
    public static final double SPRING_HIGH = 0.95;
    public static final double LAVA_LOW = 0.02;
    public static final double LAVA_HIGH = 0.45;
    static final double STREAM_CLEAR = 0.35;
    static final double LAVA_STREAM_CLEAR = 0.12;
    static final int SPRINGS_AT_LEAST = 4;
    static final int CHAINS_AT_LEAST = 4;
    static final int EXTRA_TRIES = 8;
    public static final int WALL_MAX = 6;
    public static final int DIG_MAX = 6;
    static final double SINK_MAX = 2;
    static final int SEAL = 2;
    static final int SAMPLES = 16;
    private static final int TOO_STEEP = Integer.MIN_VALUE;
    private static final int UPHILL = Integer.MIN_VALUE + 1;
    private static final int OFF_GROUND = Integer.MIN_VALUE + 2;
    static final double[] SHIFTS = {0, 0.2, -0.2, 0.4, -0.4, 0.6, -0.6, 0.8, -0.8, 1.0, -1.0, 1.2, -1.2};
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState BUBBLES = Blocks.BUBBLE_COLUMN.defaultBlockState().setValue(BubbleColumnBlock.DRAG_DOWN, true);
    private static final BlockState LAVA = Blocks.LAVA.defaultBlockState();
    private static final BlockState TRAVERTINE = GroundBlocks.TRAVERTINE;
    private static final BlockState CALCITE = Blocks.CALCITE.defaultBlockState();
    private static final BlockState MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState BASALT = Blocks.BASALT.defaultBlockState();
    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState CRUST = GroundBlocks.LAVA_CRUST;
    private static final BlockState ORANGE = GroundBlocks.ORANGE_MAT;
    private static final BlockState YELLOW = GroundBlocks.YELLOW_MAT;

    private VolcanoTerraces() {
    }

    public record Pool(int chain, int step, boolean lava, double x, double z, double radius, float phase, int level, int depth) {
        public double outline(double angle) {
            return shape(this.radius, this.phase, angle);
        }

        public double reach() {
            return this.radius * 1.22 + RIM + (this.lava ? LAVA_RING : RING) + 1;
        }

        public double edge(double dx, double dz) {
            double px = dx - this.x;
            double pz = dz - this.z;
            return Math.sqrt(px * px + pz * pz) - outline(Math.atan2(pz, px));
        }

        public boolean vent(double dx, double dz) {
            double px = dx - this.x;
            double pz = dz - this.z;
            return !this.lava && this.step == 0 && px * px + pz * pz < VENT * VENT * this.radius * this.radius;
        }

        public int floor() {
            return this.level - this.depth;
        }
    }

    static double shape(double radius, double phase, double angle) {
        return radius * (1 + 0.14 * Math.cos(2 * angle - phase) + 0.08 * Math.cos(3 * angle + 1.7 * phase));
    }

    static List<Pool> plan(Volcano volcano, VolcanoField field) {
        return plan(volcano, field, null);
    }

    public static List<Pool> plan(Volcano volcano, VolcanoField field, @Nullable Map<String, Integer> why) {
        RandomSource random = new XoroshiroRandomSource(volcano.seed() ^ 0x5EA7E55A11L, volcano.seed() * 0x9E3779B97F4A7C15L + 0x7E77AC35L);
        List<Pool> pools = new ArrayList<>();
        int springs = 4 + random.nextInt(6);
        int chains = 3 + random.nextInt(5);
        place(volcano, field, random, pools, springs, SPRINGS_AT_LEAST, false, why);
        place(volcano, field, random, pools, chains, CHAINS_AT_LEAST, true, why);
        return List.copyOf(pools);
    }

    private static void place(Volcano volcano, VolcanoField field, RandomSource random, List<Pool> pools, int count, int least, boolean lava,
                              @Nullable Map<String, Integer> why) {
        float base = random.nextFloat() * Mth.TWO_PI;
        List<Float> benches = new ArrayList<>();
        for (Volcano.Bench bench : volcano.benches()) {
            float middle = bench.at() + 0.5f * bench.width();
            if (lava ? middle >= LAVA_FROM && middle <= LAVA_HIGH - 0.1 : middle >= SPRING_FROM && middle <= SPRING_UNTIL + 0.1f) {
                benches.add(middle);
            }
        }
        int made = 0;
        for (int i = 0; i < count + EXTRA_TRIES && (i < count || made < least); i++) {
            float slot = i < count ? i * Mth.TWO_PI / count : (i - count + 0.5f) * Mth.TWO_PI / EXTRA_TRIES;
            float angle = base + slot + (random.nextFloat() - 0.5f) * 0.4f;
            boolean extra = i >= count;
            int steps = lava ? 2 + random.nextInt(extra ? 2 : 3) : 2 + random.nextInt(4);
            float radius = lava ? Mth.lerp(random.nextFloat(), extra ? 1.5f : 1.8f, extra ? 2.2f : 2.8f) : Mth.lerp(random.nextFloat(), 2.5f, 4.5f);
            float drift = (random.nextFloat() - 0.5f) * 0.5f;
            float phase = random.nextFloat() * Mth.TWO_PI;
            float[] starts = new float[SHIFTS.length];
            for (int a = 0; a < starts.length; a++) {
                float drawn = lava ? Mth.lerp(random.nextFloat(), LAVA_FROM, extra ? LAVA_UNTIL + 0.1f : LAVA_UNTIL) : Mth.lerp(random.nextFloat(), SPRING_FROM, SPRING_UNTIL);
                starts[a] = !benches.isEmpty() && a % 2 == 0 ? benches.get((a / 2 + i) % benches.size()) : drawn;
            }
            int chain = pools.isEmpty() ? 0 : pools.get(pools.size() - 1).chain() + 1;
            for (int a = 0; a < SHIFTS.length; a++) {
                int length = a < SHIFTS.length / 2 ? steps : Math.max(2, steps - 1);
                List<Pool> laid = layout(volcano, field, chain, angle + SHIFTS[a], starts[a], length, radius, drift, phase, lava, pools, why);
                if (laid != null) {
                    pools.addAll(laid);
                    made++;
                    break;
                }
            }
        }
    }

    @Nullable
    private static List<Pool> layout(Volcano volcano, VolcanoField field, int chain, double angle, double t, int steps, double radius, double drift,
                                     float phase, boolean lava, List<Pool> placed, @Nullable Map<String, Integer> why) {
        double rc = volcano.craterRadiusAt(angle);
        double r = rc + t * (volcano.radiusAt(angle) - rc);
        double x = r * Math.cos(angle);
        double z = r * Math.sin(angle);
        double heading = angle;
        int previous = Integer.MAX_VALUE;
        Pool last = null;
        List<Pool> laid = new ArrayList<>(steps);
        for (int k = 0; k < steps; k++) {
            double size = radius * (1 - 0.08 * k);
            float poolPhase = phase + 1.3f * k;
            if (last != null) {
                heading += drift * (k % 2 == 1 ? 1 : -0.6);
                double step = last.outline(heading) + shape(size, poolPhase, heading + Math.PI) - SPILL;
                x += step * Math.cos(heading);
                z += step * Math.sin(heading);
            }
            Pool probe = new Pool(chain, k, lava, x, z, size, poolPhase, 0, 0);
            String blocked = clear(volcano, field, probe, placed, lava);
            int level = Integer.MIN_VALUE;
            if (blocked == null) {
                level = level(volcano, field, probe, previous);
                if (level <= OFF_GROUND) {
                    blocked = level == TOO_STEEP ? "steep" : level == UPHILL ? "uphill" : "off the ground";
                }
            }
            if (blocked != null) {
                if (why != null) {
                    why.merge((lava ? "lava " : "spring ") + blocked, 1, Integer::sum);
                }
                return null;
            }
            last = new Pool(chain, k, lava, x, z, size, poolPhase, level, lava || k == 0 ? 2 : 1);
            laid.add(last);
            previous = level;
        }
        return laid;
    }

    private static int level(Volcano volcano, VolcanoField field, Pool pool, int previous) {
        double highest = -Double.MAX_VALUE;
        double lowestRim = Double.MAX_VALUE;
        for (int k = 0; k < SAMPLES; k++) {
            double a = k * Mth.TWO_PI / SAMPLES;
            double reach = pool.outline(a);
            double cos = Math.cos(a);
            double sin = Math.sin(a);
            highest = Math.max(highest, field.surfaceAt(volcano, pool.x() + reach * cos, pool.z() + reach * sin));
            lowestRim = Math.min(lowestRim, field.surfaceAt(volcano, pool.x() + (reach + RIM) * cos, pool.z() + (reach + RIM) * sin));
        }
        int low = Mth.ceil(highest) - (DIG_MAX - 1);
        int high = Mth.floor(lowestRim) + WALL_MAX - 1;
        if (low > high) {
            return TOO_STEEP;
        }
        if (low > previous - 1) {
            return UPHILL;
        }
        double centre = field.surfaceAt(volcano, pool.x(), pool.z());
        int level = Mth.clamp((int) Math.round(centre), low, Math.min(high, previous - 1));
        if (Math.abs(level - centre) > SINK_MAX) {
            return OFF_GROUND;
        }
        return level;
    }

    @Nullable
    private static String clear(Volcano volcano, VolcanoField field, Pool pool, List<Pool> placed, boolean lava) {
        NormalNoise noise = field.noise();
        if (noise == null) {
            return "no noise";
        }
        for (Pool other : placed) {
            double dx = pool.x() - other.x();
            double dz = pool.z() - other.z();
            double gap = pool.reach() + other.reach();
            if (dx * dx + dz * dz < gap * gap) {
                return "crowded";
            }
        }
        double low = lava ? LAVA_LOW : SPRING_LOW;
        double high = lava ? LAVA_HIGH : SPRING_HIGH;
        double margin = RIM + (lava ? LAVA_RING : RING);
        for (int k = 0; k <= SAMPLES; k++) {
            double px = pool.x();
            double pz = pool.z();
            if (k < SAMPLES) {
                double a = k * Mth.TWO_PI / SAMPLES;
                double reach = pool.outline(a) + margin;
                px += reach * Math.cos(a);
                pz += reach * Math.sin(a);
            }
            double t = volcano.flankPosition(px, pz);
            if (t < low || t > high) {
                return "flank";
            }
            if (!volcano.inBiome(px, pz, noise, volcano.x() + Mth.floor(px), volcano.z() + Mth.floor(pz))) {
                return "biome";
            }
            if (volcano.inBreach(px, pz, 6)) {
                return "breach";
            }
            if (volcano.lobeAt(px, pz, t) >= 0) {
                return "tongue";
            }
            if (volcano.coneAt(px, pz) >= 0) {
                return "cone";
            }
            if (nearStream(volcano, px, pz, lava ? LAVA_STREAM_CLEAR : STREAM_CLEAR)) {
                return "stream";
            }
        }
        return null;
    }

    private static boolean nearStream(Volcano volcano, double dx, double dz, double clear) {
        double angle = Math.atan2(dz, dx);
        for (float stream : volcano.streams()) {
            if (Math.abs(Mth.wrapDegrees(Math.toDegrees(angle - stream))) * Mth.DEG_TO_RAD < clear) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static Pool inside(List<Pool> pools, double dx, double dz) {
        Pool inside = null;
        for (Pool pool : pools) {
            if ((inside == null || pool.level() < inside.level()) && pool.edge(dx, dz) < 0) {
                inside = pool;
            }
        }
        return inside;
    }

    public static List<Pool> near(List<Pool> pools, Volcano volcano, int minX, int minZ, int maxX, int maxZ) {
        List<Pool> near = new ArrayList<>();
        for (Pool pool : pools) {
            double px = volcano.x() + pool.x();
            double pz = volcano.z() + pool.z();
            double cx = Mth.clamp(px, minX, maxX) - px;
            double cz = Mth.clamp(pz, minZ, maxZ) - pz;
            double reach = pool.reach();
            if (cx * cx + cz * cz <= reach * reach) {
                near.add(pool);
            }
        }
        return near;
    }

    static void build(ChunkAccess access, Volcano volcano, List<Pool> pools, NormalNoise noise) {
        if (pools.isEmpty()) {
            return;
        }
        ChunkPos chunk = access.getPos();
        List<Pool> near = near(pools, volcano, chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), chunk.getMaxBlockZ());
        if (near.isEmpty()) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = chunk.getMinBlockX() + x;
                int blockZ = chunk.getMinBlockZ() + z;
                double dx = blockX - volcano.x();
                double dz = blockZ - volcano.z();
                int ground = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                Pool inside = inside(near, dx, dz);
                if (inside != null) {
                    interior(access, pos, inside, x, z, blockX, blockZ, dx, dz, ground, near, noise);
                    continue;
                }
                Pool rim = null;
                Pool ring = null;
                double ringEdge = Double.MAX_VALUE;
                for (Pool pool : near) {
                    double edge = pool.edge(dx, dz);
                    if (edge < RIM) {
                        if (rim == null || pool.level() > rim.level()) {
                            rim = pool;
                        }
                    } else if (edge < RIM + (pool.lava() ? LAVA_RING : RING) && edge < ringEdge) {
                        ring = pool;
                        ringEdge = edge;
                    }
                }
                if (rim != null) {
                    rim(access, rim, x, z, blockX, blockZ, ground, lowest(near, rim, dx, dz), noise);
                } else if (ring != null) {
                    ring(access, ring, x, z, blockX, blockZ, ground, noise);
                }
            }
        }
    }

    private static void interior(ChunkAccess access, BlockPos.MutableBlockPos pos, Pool pool, int x, int z, int blockX, int blockZ, double dx, double dz,
                                 int ground, List<Pool> near, NormalNoise noise) {
        int level = pool.level();
        int floor = pool.floor();
        for (int y = ground + 1; y < floor; y++) {
            set(access, x, y, z, pool.lava() ? BASALT : TRAVERTINE);
        }
        for (int y = lowest(near, pool, dx, dz); y < Math.min(floor, ground + 1); y++) {
            patch(access, x, y, z, pool.lava() ? BASALT : TRAVERTINE);
        }
        boolean vent = pool.vent(dx, dz);
        BlockState bed;
        if (pool.lava()) {
            bed = noise.getValue(blockX * 3.0, 7000.0, blockZ * 3.0) > 0 ? MAGMA : BASALT;
        } else {
            bed = vent ? MAGMA : TRAVERTINE;
        }
        set(access, x, floor, z, bed);
        BlockState fluid = pool.lava() ? LAVA : vent ? BUBBLES : WATER;
        for (int y = floor + 1; y <= level; y++) {
            set(access, x, y, z, fluid);
        }
        for (int y = level + 1; y <= ground; y++) {
            set(access, x, y, z, AIR);
        }
        if (spills(near, pool, dx, dz)) {
            for (int y = floor + 1; y <= level; y++) {
                access.markPosForPostprocessing(pos.set(blockX, y, blockZ));
            }
        }
    }

    private static int lowest(List<Pool> near, Pool pool, double dx, double dz) {
        int floor = pool.floor();
        for (Pool other : near) {
            if (other.edge(dx, dz) < RIM) {
                floor = Math.min(floor, other.floor());
            }
        }
        return floor - SEAL;
    }

    private static void patch(ChunkAccess access, int x, int y, int z, BlockState state) {
        if (y >= access.getMinBuildHeight() && y < access.getMaxBuildHeight()) {
            BlockState old = access.getSection(access.getSectionIndex(y)).getBlockState(x, y & 15, z);
            if (old.isAir() || !old.getFluidState().isEmpty() || old.canBeReplaced()) {
                set(access, x, y, z, state);
            }
        }
    }

    public static boolean spills(List<Pool> near, Pool pool, double dx, double dz) {
        for (int k = 0; k < 4; k++) {
            double nx = dx + (k == 0 ? 1 : k == 1 ? -1 : 0);
            double nz = dz + (k == 2 ? 1 : k == 3 ? -1 : 0);
            Pool next = inside(near, nx, nz);
            if (next != null && next.level() < pool.level()) {
                return true;
            }
        }
        return false;
    }

    private static void rim(ChunkAccess access, Pool pool, int x, int z, int blockX, int blockZ, int ground, int lowest, NormalNoise noise) {
        BlockState wall;
        if (pool.lava()) {
            wall = noise.getValue(blockX * 3.0, 7200.0, blockZ * 3.0) > 0.1 ? BASALT : BLACKSTONE;
        } else {
            wall = TRAVERTINE;
        }
        for (int y = lowest; y <= Math.min(ground, pool.level()); y++) {
            patch(access, x, y, z, wall);
        }
        for (int y = ground; y <= Math.max(ground, pool.level()); y++) {
            set(access, x, y, z, wall);
        }
    }

    private static void ring(ChunkAccess access, Pool pool, int x, int z, int blockX, int blockZ, int ground, NormalNoise noise) {
        if (ground < access.getMinBuildHeight() || ground >= access.getMaxBuildHeight()) {
            return;
        }
        LevelChunkSection section = access.getSection(access.getSectionIndex(ground));
        BlockState top = section.getBlockState(x, ground & 15, z);
        if (top.isAir() || !top.getFluidState().isEmpty()) {
            return;
        }
        double n = noise.getValue(blockX * 4.0, 7400.0, blockZ * 4.0);
        BlockState mineral;
        if (pool.lava()) {
            if (n < -0.1) {
                return;
            }
            mineral = n > 0.35 ? MAGMA : n > 0.08 ? CRUST : BASALT;
        } else {
            mineral = n > 0.25 ? YELLOW : n < -0.45 ? CALCITE : ORANGE;
        }
        section.setBlockState(x, ground & 15, z, mineral);
    }

    private static void set(ChunkAccess access, int x, int y, int z, BlockState state) {
        if (y < access.getMinBuildHeight() || y >= access.getMaxBuildHeight()) {
            return;
        }
        LevelChunkSection section = access.getSection(access.getSectionIndex(y));
        if (!section.getBlockState(x, y & 15, z).is(Blocks.BEDROCK)) {
            section.setBlockState(x, y & 15, z, state);
        }
    }
}

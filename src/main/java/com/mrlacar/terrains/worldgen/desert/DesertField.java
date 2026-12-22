package com.mrlacar.terrains.worldgen.desert;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.ColumnMemo;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.landform.LandformField;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

public final class DesertField {
    public static final ResourceKey<NormalNoise.NoiseParameters> NOISE = ResourceKey.create(Registries.NOISE, Terrains.id("desert"));

    public static final int CANYON_CELL = 2048;
    static final int CANYON_STEP = 128;
    static final int CANYON_BORDER = 4;
    static final int CANYON_PICKS = 8;
    static final double CANYON_ROOM = 1.1;
    static final double CANYON_SHARE_MIN = 0.75;
    static final double CANYON_AROUND_SHARE_MIN = 0.5;
    static final int CANYON_SPACING = 1500;
    static final int CANYON_SAME_DESERT_REACH = 4096;
    static final double CANYON_SAME_DESERT_SHARE = 0.8;
    static final float CANYON_RADIUS_MIN = 300f;
    static final float CANYON_RADIUS_MAX = 500f;
    public static final int CANYON_FOOT = 48;
    static final int CANYON_AROUND = 64;
    static final double CANYON_UNEVEN_MAX = 20;
    static final double[][] CANYON_RINGS = {{0.45, 8}, {0.8, 16}, {1.1, 24}};
    static final int CANYON_AROUND_POINTS = 24;

    public static final int OASIS_CELL = 320;
    static final int OASIS_MARGIN = 60;
    static final int OASIS_TRIES = 3;
    static final float OASIS_RADIUS_MIN = 38f;
    static final float OASIS_RADIUS_MAX = 68f;
    static final float BIG_RADIUS_MIN = 135f;
    static final float BIG_RADIUS_MAX = 210f;
    static final double OASIS_LIMIT_MAX = 376;
    static final float BIG_SHARE = 0.42f;
    static final float BIG_SHRINK = 0.85f;
    static final int SMALL_FIT = 8;
    static final int BIG_FIT = 16;
    static final double[] FIT_RINGS = {1.0, 0.66, 0.33};
    static final double FIT_OUT = 4;
    static final int FIT_SPARE = 8;
    static final float DESERT_CHANCE = 0.42f;
    static final float SPIRES_CHANCE = 0.6f;
    static final float BADLANDS_CHANCE = 0.16f;
    static final float CANYON_FLOOR_CHANCE = 0.6f;
    static final double CANYON_FLOOR_ROOM_MIN = 14;
    static final double CANYON_FLOOR_SNAP = 40;
    static final float CANYON_FLOOR_OVER = 8;
    static final double CANYON_FLOOR_CUT = 0.95;
    static final double CANYON_RELIEF_FROM = 0.6;
    static final int POOL_DEPTH_MIN = 3;
    static final int POOL_DEPTH_MAX = 6;
    static final int POOL_TRIES = 12;
    static final double POOL_LEVEL_AT = 0.3;
    static final double POOL_RISE_MAX = 7;
    static final double POOL_DROP_MAX = 2.5;
    static final double CLAY_POOL_RISE_MAX = 4.5;
    static final double CLAY_POOL_DROP_MAX = 1.6;
    static final double CANYON_POOLS_ALONG = 1.35;
    static final double CANYON_POOLS_ASIDE = 4;
    static final double POOL_WITHIN = 0.95;
    static final double CLAY_POOL_WITHIN = 0.82;
    static final float CLAY_POOL_MIN = 2.4f;
    static final float CLAY_POOL_MAX = 4.6f;
    static final double POOL_GAP = 6;
    static final double CLAY_POOL_GAP = 4;
    static final double POOL_GAP_PER_LEVEL = 3;
    static final float MATE_CHANCE = 0.6f;
    static final float CLAY_MATE_CHANCE = 0.45f;
    static final int WATER_ABOVE = 63;
    static final int OASIS_GAP = 4;
    static final int POOL_SAMPLES = 8;
    static final double[] POOL_RINGS = {0, 0.55, 1.0, 1.35};
    static final int CLAY_POOL_SAMPLES = 6;
    static final double[] CLAY_POOL_RINGS = {0, 1.15};
    static final double STRENGTH_FROM = 0.9;
    static final double STRENGTH_UNTIL = 1.25;

    private static final long CANYON_SALT = 0x2545F4914F6CDD1DL;
    private static final long OASIS_SALT = 0x5851F42D4C957F2DL;
    private static final int MAX_CELLS = 4096;

    static final Set<ResourceKey<Biome>> RIVERS = Set.of(Biomes.RIVER, Biomes.FROZEN_RIVER);
    static final Set<ResourceKey<Biome>> WATER = Set.of(Biomes.OCEAN, Biomes.DEEP_OCEAN, Biomes.WARM_OCEAN, Biomes.LUKEWARM_OCEAN,
            Biomes.DEEP_LUKEWARM_OCEAN, Biomes.COLD_OCEAN, Biomes.DEEP_COLD_OCEAN, Biomes.FROZEN_OCEAN, Biomes.DEEP_FROZEN_OCEAN, Biomes.BEACH,
            Biomes.SNOWY_BEACH, Biomes.STONY_SHORE, Biomes.MUSHROOM_FIELDS);
    private static final byte OPEN = 0;
    private static final byte DESERTISH = 1;
    private static final byte BLOCKED = 2;
    static final Set<ResourceKey<Biome>> BADLANDS = Set.of(Biomes.BADLANDS, Biomes.WOODED_BADLANDS, Biomes.ERODED_BADLANDS);
    static final Set<ResourceKey<Biome>> DESERT_LIKE = Set.of(Biomes.DESERT, Biomes.BADLANDS, Biomes.WOODED_BADLANDS, Biomes.ERODED_BADLANDS,
            TerrainsBiomes.DESERT_SPIRES);
    static final Set<ResourceKey<Biome>> OASIS_GROUND = Set.of(Biomes.DESERT, Biomes.BADLANDS, Biomes.ERODED_BADLANDS, TerrainsBiomes.DESERT_SPIRES);

    private static final Map<NormalNoise, DesertField> FIELDS = new WeakHashMap<>();

    private final WeakReference<NormalNoise> noise;
    private final SitePoints.Inputs inputs;
    private final Map<Long, Optional<Canyon>> rawCanyons = new ConcurrentHashMap<>();
    private final Map<Long, Optional<Canyon>> canyons = new ConcurrentHashMap<>();
    private final Map<Long, Optional<Oasis>> rawOases = new ConcurrentHashMap<>();
    private final Map<Long, Optional<Oasis>> oases = new ConcurrentHashMap<>();
    private final ThreadLocal<LastSample> last = ThreadLocal.withInitial(LastSample::new);
    @Nullable
    private volatile SitePoints points;

    private DesertField(NormalNoise noise, SitePoints.Inputs inputs) {
        this.noise = new WeakReference<>(noise);
        this.inputs = inputs;
    }

    static synchronized DesertField of(NormalNoise noise, SitePoints.Inputs inputs) {
        return FIELDS.computeIfAbsent(noise, key -> new DesertField(key, inputs));
    }

    @Nullable
    public static synchronized DesertField find(NormalNoise noise) {
        return FIELDS.get(noise);
    }

    @Nullable
    public NormalNoise noise() {
        return this.noise.get();
    }

    static double noise(NormalNoise noise, double x, double z, double scale, double channel) {
        return noise.getValue(x * 32.0 / scale, channel * 64.0, z * 32.0 / scale);
    }

    double value(DesertDensity.Output output, int x, int z) {
        NormalNoise noise = noise();
        if (noise == null) {
            return 0;
        }
        return switch (output) {
            case LIFT -> {
                Canyon canyon = canyonAt(x, z);
                Canyon.Sample sample = canyon == null ? null : sample(canyon, noise, x, z);
                boolean lifted = sample != null && sample.mesa() > 0;
                Oasis oasis = nearestOasis(x, z, OasisShape.RELIEF_UNTIL);
                if (!lifted && oasis == null) {
                    yield 0;
                }
                SitePoints points = points();
                double base = points.baseY(points.point(x, z));
                double lift = lifted ? canyon.lift(sample, base) : 0;
                if (oasis != null) {
                    double share = !oasis.canyon ? 1 : lifted ? Mth.clamp((sample.cut() - CANYON_RELIEF_FROM) / (CANYON_FLOOR_CUT - CANYON_RELIEF_FROM), 0, 1) : 0;
                    if (share > 0) {
                        lift += share * oasis.lift(noise, x, z, base + lift);
                    }
                }
                yield lift / 128.0;
            }
            case STRENGTH -> {
                Canyon canyon = canyonAt(x, z);
                double strength = canyon == null ? 0 : canyon.strength(sample(canyon, noise, x, z));
                yield strength >= 1 ? 1 : Math.max(strength, oasisStrength(x, z));
            }
            case CANYON_BIOME -> {
                Canyon canyon = canyonAt(x, z);
                if (canyon == null) {
                    yield 0;
                }
                Canyon.Sample sample = sample(canyon, noise, x, z);
                if (canyon.biome(sample)) {
                    yield 1;
                }
                if (sample.mesa() <= Canyon.BIOME_MESA_MIN) {
                    yield 0;
                }
                SitePoints points = points();
                if (DESERT_LIKE.contains(points.biome(points.point(x, z)))) {
                    yield 0;
                }
                yield canyon.red ? 3 : 2;
            }
            case OASIS_BIOME -> oasisAt(x, z) != null ? 1 : 0;
        };
    }

    public Canyon.Sample sample(Canyon canyon, NormalNoise noise, int x, int z) {
        LastSample memo = this.last.get();
        if (memo.canyon == canyon && memo.x == x && memo.z == z) {
            return memo.sample;
        }
        Canyon.Sample sample = canyon.sample(noise, x, z);
        memo.canyon = canyon;
        memo.x = x;
        memo.z = z;
        memo.sample = sample;
        return sample;
    }

    @Nullable
    public Canyon canyonAt(double x, double z) {
        int cellX = Math.floorDiv(Mth.floor(x), CANYON_CELL);
        int cellZ = Math.floorDiv(Mth.floor(z), CANYON_CELL);
        Canyon found = null;
        double best = Double.MAX_VALUE;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                Canyon canyon = canyonInCell(cellX + dx, cellZ + dz);
                if (canyon != null && canyon.contains(x, z)) {
                    double share = Math.hypot(x - canyon.x, z - canyon.z) / around(canyon);
                    if (share < best) {
                        best = share;
                        found = canyon;
                    }
                }
            }
        }
        return found;
    }

    public List<Canyon> canyonsTouching(ChunkPos chunk) {
        int cellX = Math.floorDiv(chunk.getMinBlockX(), CANYON_CELL);
        int cellZ = Math.floorDiv(chunk.getMinBlockZ(), CANYON_CELL);
        List<Canyon> found = new ArrayList<>(1);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                Canyon canyon = canyonInCell(cellX + dx, cellZ + dz);
                if (canyon != null && canyon.touches(chunk)) {
                    found.add(canyon);
                }
            }
        }
        return found;
    }

    public static double around(Canyon canyon) {
        return canyon.radius * 1.25 + CANYON_AROUND;
    }

    @Nullable
    public Canyon canyonInCell(int cellX, int cellZ) {
        Long key = pack(cellX, cellZ);
        Optional<Canyon> known = this.canyons.get(key);
        if (known == null) {
            if (this.canyons.size() >= MAX_CELLS) {
                this.canyons.clear();
            }
            known = this.canyons.computeIfAbsent(key, k -> Optional.ofNullable(keptCanyon(cellX, cellZ)));
        }
        return known.orElse(null);
    }

    @Nullable
    public Canyon rawCanyonInCell(int cellX, int cellZ) {
        Long key = pack(cellX, cellZ);
        Optional<Canyon> known = this.rawCanyons.get(key);
        if (known == null) {
            if (this.rawCanyons.size() >= MAX_CELLS) {
                this.rawCanyons.clear();
            }
            known = this.rawCanyons.computeIfAbsent(key, k -> Optional.ofNullable(canyonSite(cellX, cellZ)));
        }
        return known.orElse(null);
    }

    @Nullable
    private Canyon keptCanyon(int cellX, int cellZ) {
        Canyon canyon = rawCanyonInCell(cellX, cellZ);
        if (canyon == null) {
            return null;
        }
        for (int dz = -1; dz <= 0; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dz == 0 && dx >= 0) {
                    continue;
                }
                Canyon other = rawCanyonInCell(cellX + dx, cellZ + dz);
                if (other == null) {
                    continue;
                }
                double distance = Math.hypot(other.x - canyon.x, other.z - canyon.z);
                if (distance < Math.max(around(other) + around(canyon), CANYON_SPACING) || distance < CANYON_SAME_DESERT_REACH && sameDesert(other, canyon)) {
                    return null;
                }
            }
        }
        return canyon;
    }

    private boolean sameDesert(Canyon a, Canyon b) {
        SitePoints points = points();
        double distance = Math.hypot(b.x - a.x, b.z - a.z);
        int steps = Math.max(2, (int) Math.ceil(distance / CANYON_STEP));
        int good = 0;
        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps;
            ResourceKey<Biome> biome = points.biome(points.point(a.x + t * (b.x - a.x), a.z + t * (b.z - a.z)));
            good += DESERT_LIKE.contains(biome) || RIVERS.contains(biome) ? 1 : 0;
        }
        return good >= CANYON_SAME_DESERT_SHARE * (steps - 1);
    }

    public record CanyonCandidate(int x, int z, float radius, @Nullable Canyon canyon, @Nullable String rejection) {
    }

    @Nullable
    private Canyon canyonSite(int cellX, int cellZ) {
        List<CanyonCandidate> tried = surveyCanyon(cellX, cellZ);
        if (tried == null || tried.isEmpty()) {
            return null;
        }
        return tried.get(tried.size() - 1).canyon();
    }

    @Nullable
    public List<CanyonCandidate> surveyCanyon(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        SitePoints points = points();
        RandomSource random = randomFor(noise, cellX, cellZ, CANYON_SALT);
        int inner = CANYON_CELL / CANYON_STEP;
        int side = inner + 2 * CANYON_BORDER;
        int x0 = cellX * CANYON_CELL + CANYON_STEP / 2 - CANYON_BORDER * CANYON_STEP;
        int z0 = cellZ * CANYON_CELL + CANYON_STEP / 2 - CANYON_BORDER * CANYON_STEP;
        byte[] kinds = new byte[side * side];
        boolean[] desert = new boolean[side * side];
        ColumnMemo.Column[] spots = new ColumnMemo.Column[side * side];
        boolean any = false;
        for (int j = CANYON_BORDER; j < CANYON_BORDER + inner; j++) {
            for (int i = CANYON_BORDER; i < CANYON_BORDER + inner; i++) {
                int index = j * side + i;
                any |= classify(points, x0 + i * CANYON_STEP, z0 + j * CANYON_STEP, kinds, desert, spots, index);
            }
        }
        List<CanyonCandidate> tried = new ArrayList<>();
        int middleX = cellX * CANYON_CELL + CANYON_CELL / 2;
        int middleZ = cellZ * CANYON_CELL + CANYON_CELL / 2;
        if (!any) {
            tried.add(new CanyonCandidate(middleX, middleZ, 0, null, "cell has no desert"));
            return tried;
        }
        for (int j = 0; j < side; j++) {
            for (int i = 0; i < side; i++) {
                int index = j * side + i;
                if (i < CANYON_BORDER || j < CANYON_BORDER || i >= CANYON_BORDER + inner || j >= CANYON_BORDER + inner) {
                    classify(points, x0 + i * CANYON_STEP, z0 + j * CANYON_STEP, kinds, desert, spots, index);
                }
                if (kinds[index] != BLOCKED && points.volcano(spots[index]) > 0) {
                    kinds[index] = BLOCKED;
                }
            }
        }
        double limit = CANYON_RADIUS_MIN * CANYON_ROOM / CANYON_STEP;
        int reach = (int) Math.ceil(limit);
        List<int[]> picks = new ArrayList<>();
        double bestShare = 0;
        for (int j = CANYON_BORDER; j < CANYON_BORDER + inner; j++) {
            for (int i = CANYON_BORDER; i < CANYON_BORDER + inner; i++) {
                if (!desert[j * side + i]) {
                    continue;
                }
                int total = 0;
                int good = 0;
                boolean blocked = false;
                for (int dj = -reach; dj <= reach && !blocked; dj++) {
                    for (int di = -reach; di <= reach; di++) {
                        if (di * di + dj * dj > limit * limit) {
                            continue;
                        }
                        byte kind = kinds[(j + dj) * side + i + di];
                        total++;
                        if (kind == BLOCKED) {
                            blocked = true;
                            break;
                        }
                        good += kind == DESERTISH ? 1 : 0;
                    }
                }
                if (blocked) {
                    continue;
                }
                double share = good / (double) total;
                bestShare = Math.max(bestShare, share);
                if (share >= CANYON_SHARE_MIN) {
                    picks.add(new int[]{i, j, (int) Math.round(share * 1000), random.nextInt()});
                }
            }
        }
        if (picks.isEmpty()) {
            tried.add(new CanyonCandidate(middleX, middleZ, (float) (100 * bestShare), null, "cell has no desert disk"));
            return tried;
        }
        picks.sort((a, b) -> a[2] != b[2] ? Integer.compare(b[2], a[2]) : Integer.compare(a[3], b[3]));
        for (int k = 0; k < Math.min(CANYON_PICKS, picks.size()); k++) {
            int[] pick = picks.get(k);
            int x = x0 + pick[0] * CANYON_STEP + random.nextInt(CANYON_STEP) - CANYON_STEP / 2;
            int z = z0 + pick[1] * CANYON_STEP + random.nextInt(CANYON_STEP) - CANYON_STEP / 2;
            float radius = Mth.lerp(random.nextFloat(), CANYON_RADIUS_MIN, CANYON_RADIUS_MAX);
            long seed = random.nextLong();
            CanyonCandidate candidate = canyonCandidate(points, x, z, radius, seed);
            if (candidate.canyon() == null && radius > CANYON_RADIUS_MIN) {
                tried.add(candidate);
                candidate = canyonCandidate(points, x, z, CANYON_RADIUS_MIN, seed);
            }
            tried.add(candidate);
            if (candidate.canyon() != null) {
                break;
            }
        }
        return tried;
    }

    private static boolean classify(SitePoints points, int x, int z, byte[] kinds, boolean[] desert, ColumnMemo.Column[] spots, int index) {
        ColumnMemo.Column point = points.point(x, z);
        ResourceKey<Biome> biome = points.biome(point);
        boolean desertLike = DESERT_LIKE.contains(biome);
        desert[index] = desertLike;
        spots[index] = point;
        if (WATER.contains(biome)) {
            kinds[index] = BLOCKED;
        } else {
            kinds[index] = desertLike || RIVERS.contains(biome) ? DESERTISH : OPEN;
        }
        return desertLike;
    }

    private static CanyonCandidate canyonCandidate(SitePoints points, int x, int z, float radius, long seed) {
        int total = 1;
        for (double[] ring : CANYON_RINGS) {
            total += (int) ring[1];
        }
        double[] xs = new double[total];
        double[] zs = new double[total];
        String[] names = new String[total];
        xs[0] = x;
        zs[0] = z;
        names[0] = "centre";
        int k = 1;
        for (double[] ring : CANYON_RINGS) {
            int n = (int) ring[1];
            for (int i = 0; i < n; i++) {
                double angle = (i + 0.5 * (ring[0] > 0.6 ? 1 : 0)) * Math.PI * 2 / n;
                xs[k] = x + Math.cos(angle) * radius * ring[0];
                zs[k] = z + Math.sin(angle) * radius * ring[0];
                names[k++] = "ring " + ring[0];
            }
        }
        double[] bases = new double[total];
        int good = 0;
        int desert = 0;
        int badlands = 0;
        int dry = 0;
        for (int i = 0; i < total; i++) {
            ColumnMemo.Column point = points.point(xs[i], zs[i]);
            ResourceKey<Biome> biome = points.biome(point);
            if (points.volcano(point) > 0) {
                return new CanyonCandidate(x, z, radius, null, names[i] + " volcano");
            }
            if (WATER.contains(biome) || i == 0 && !DESERT_LIKE.contains(biome)) {
                return new CanyonCandidate(x, z, radius, null, names[i] + " biome " + biome.location().getPath());
            }
            boolean river = RIVERS.contains(biome);
            if (DESERT_LIKE.contains(biome)) {
                good++;
                desert++;
                badlands += BADLANDS.contains(biome) ? 1 : 0;
            } else if (river) {
                good++;
            }
            bases[i] = river ? Double.NaN : points.baseY(point);
            dry += river ? 0 : 1;
        }
        if (good < CANYON_SHARE_MIN * total) {
            return new CanyonCandidate(x, z, radius, null, "too little desert inside");
        }
        double[] order = new double[dry];
        int d = 0;
        for (double base : bases) {
            if (!Double.isNaN(base)) {
                order[d++] = base;
            }
        }
        Arrays.sort(order);
        double baseY = order[order.length / 2];
        for (int i = 0; i < total; i++) {
            if (!Double.isNaN(bases[i]) && Math.abs(bases[i] - baseY) > CANYON_UNEVEN_MAX) {
                return new CanyonCandidate(x, z, radius, null, names[i] + " uneven");
            }
        }
        double around = radius * 1.25 + CANYON_AROUND;
        int aroundGood = 0;
        for (int i = 0; i < CANYON_AROUND_POINTS; i++) {
            double angle = i * Math.PI * 2 / CANYON_AROUND_POINTS;
            ColumnMemo.Column point = points.point(x + Math.cos(angle) * around, z + Math.sin(angle) * around);
            if (points.volcano(point) > 0) {
                return new CanyonCandidate(x, z, radius, null, "around volcano");
            }
            ResourceKey<Biome> biome = points.biome(point);
            aroundGood += DESERT_LIKE.contains(biome) || RIVERS.contains(biome) ? 1 : 0;
        }
        if (aroundGood < CANYON_AROUND_SHARE_MIN * CANYON_AROUND_POINTS) {
            return new CanyonCandidate(x, z, radius, null, "too little desert around");
        }
        boolean red = badlands * 2 >= desert;
        return new CanyonCandidate(x, z, radius, Canyon.create(x, z, radius, red, baseY, seed), null);
    }

    @Nullable
    public Oasis oasisAt(double x, double z) {
        return nearestOasis(x, z, Oasis.BIOME_UNTIL);
    }

    @Nullable
    private Oasis nearestOasis(double x, double z, double until) {
        int cellX = Math.floorDiv(Mth.floor(x), OASIS_CELL);
        int cellZ = Math.floorDiv(Mth.floor(z), OASIS_CELL);
        Oasis found = null;
        double best = until;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                Oasis oasis = oasisInCell(cellX + dx, cellZ + dz);
                if (oasis != null) {
                    double rho = oasis.rho(x, z);
                    if (rho <= best) {
                        best = rho;
                        found = oasis;
                    }
                }
            }
        }
        return found;
    }

    double oasisStrength(double x, double z) {
        Oasis oasis = nearestOasis(x, z, STRENGTH_UNTIL);
        if (oasis == null) {
            return 0;
        }
        double t = Mth.clamp((oasis.rho(x, z) - STRENGTH_FROM) / (STRENGTH_UNTIL - STRENGTH_FROM), 0, 1);
        return 1 - t * t * (3 - 2 * t);
    }

    public List<Oasis> oasesTouching(ChunkPos chunk) {
        int cellX = Math.floorDiv(chunk.getMinBlockX() + 8, OASIS_CELL);
        int cellZ = Math.floorDiv(chunk.getMinBlockZ() + 8, OASIS_CELL);
        List<Oasis> found = new ArrayList<>(2);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                Oasis oasis = oasisInCell(cellX + dx, cellZ + dz);
                if (oasis != null && oasis.touches(chunk)) {
                    found.add(oasis);
                }
            }
        }
        return found;
    }

    @Nullable
    public Oasis oasisInCell(int cellX, int cellZ) {
        Long key = pack(cellX, cellZ);
        Optional<Oasis> known = this.oases.get(key);
        if (known == null) {
            if (this.oases.size() >= MAX_CELLS) {
                this.oases.clear();
            }
            known = this.oases.computeIfAbsent(key, k -> Optional.ofNullable(keptOasis(cellX, cellZ)));
        }
        return known.orElse(null);
    }

    @Nullable
    private Oasis keptOasis(int cellX, int cellZ) {
        Oasis oasis = rawOasis(cellX, cellZ);
        if (oasis == null) {
            return null;
        }
        int span = oasis.big ? 2 : 1;
        for (int dz = -span; dz <= span; dz++) {
            for (int dx = -span; dx <= span; dx++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                Oasis other = rawOasis(cellX + dx, cellZ + dz);
                if (other == null || !other.big && (Math.abs(dx) > 1 || Math.abs(dz) > 1)) {
                    continue;
                }
                boolean first = dz < 0 || dz == 0 && dx < 0;
                boolean beaten = other.big && !oasis.big || other.big == oasis.big && first;
                if (beaten && Math.hypot(other.x - oasis.x, other.z - oasis.z) < other.limit() + oasis.limit() + OASIS_GAP) {
                    return null;
                }
            }
        }
        return oasis;
    }

    @Nullable
    private Oasis rawOasis(int cellX, int cellZ) {
        Long key = pack(cellX, cellZ);
        Optional<Oasis> known = this.rawOases.get(key);
        if (known == null) {
            if (this.rawOases.size() >= MAX_CELLS) {
                this.rawOases.clear();
            }
            known = this.rawOases.computeIfAbsent(key, k -> Optional.ofNullable(oasisSite(cellX, cellZ)));
        }
        return known.orElse(null);
    }

    @Nullable
    private Oasis oasisSite(int cellX, int cellZ) {
        NormalNoise noise = noise();
        if (noise == null) {
            return null;
        }
        SitePoints points = points();
        RandomSource random = randomFor(noise, cellX, cellZ, OASIS_SALT);
        float roll = random.nextFloat();
        boolean bigRoll = random.nextFloat() < BIG_SHARE;
        int[] xs = new int[OASIS_TRIES];
        int[] zs = new int[OASIS_TRIES];
        long[] seeds = new long[OASIS_TRIES];
        for (int i = 0; i < OASIS_TRIES; i++) {
            xs[i] = cellX * OASIS_CELL + OASIS_MARGIN + random.nextInt(OASIS_CELL - 2 * OASIS_MARGIN);
            zs[i] = cellZ * OASIS_CELL + OASIS_MARGIN + random.nextInt(OASIS_CELL - 2 * OASIS_MARGIN);
            seeds[i] = random.nextLong();
        }
        if (bigRoll) {
            for (int i = 0; i < OASIS_TRIES; i++) {
                Oasis oasis = oasisCandidate(points, noise, xs[i], zs[i], roll, true, seeds[i]);
                if (oasis != null) {
                    return oasis;
                }
            }
        }
        for (int i = 0; i < OASIS_TRIES; i++) {
            Oasis oasis = oasisCandidate(points, noise, xs[i], zs[i], roll, false, seeds[i]);
            if (oasis != null) {
                return oasis;
            }
        }
        return null;
    }

    @Nullable
    private Oasis oasisCandidate(SitePoints points, NormalNoise noise, int x, int z, float roll, boolean big, long seed) {
        RandomSource random = new XoroshiroRandomSource(seed, seed ^ 0x9E3779B97F4A7C15L);
        float smallRadius = Mth.lerp(random.nextFloat(), OASIS_RADIUS_MIN, OASIS_RADIUS_MAX);
        float bigRadius = Mth.lerp(random.nextFloat(), BIG_RADIUS_MIN, BIG_RADIUS_MAX);
        Canyon canyon = canyonAt(x, z);
        if (canyon != null) {
            Canyon.Sample sample = canyon.sample(noise, x, z);
            if (sample.inside() > -CANYON_FOOT) {
                if (big || roll >= CANYON_FLOOR_CHANCE) {
                    return null;
                }
                double[] line = canyon.centreLine(x, z);
                if (line[2] > CANYON_FLOOR_SNAP) {
                    return null;
                }
                int cx = Mth.floor(line[0]);
                int cz = Mth.floor(line[1]);
                Canyon.Sample floor = canyon.sample(noise, cx, cz);
                if (!canyon.floor(floor) || floor.room() < CANYON_FLOOR_ROOM_MIN) {
                    return null;
                }
                float radius = Math.min(smallRadius, (float) floor.room() + CANYON_FLOOR_OVER);
                OasisShape shape = OasisShape.draw(seed, cx, cz, radius, false, canyon, canyon.floorSurface());
                return oasis(points, noise, random, shape, canyon, cx, cz, radius, canyon.red, false, seed);
            }
        }
        ColumnMemo.Column centre = points.point(x, z);
        ResourceKey<Biome> biome = points.biome(centre);
        if (roll >= chance(biome) || points.volcano(centre) > 0) {
            return null;
        }
        boolean red = BADLANDS.contains(biome);
        double natural = TerrainShape.surfaceFor(points.baseY(centre));
        float radius = big ? bigRadius : smallRadius;
        while (true) {
            OasisShape shape = OasisShape.draw(seed, x, z, radius, big, null, natural);
            if (shape.limit() <= OASIS_LIMIT_MAX && fits(points, noise, shape, x, z, big ? BIG_FIT : SMALL_FIT)) {
                Oasis oasis = oasis(points, noise, random, shape, null, x, z, radius, red, big, seed);
                if (oasis != null) {
                    return oasis;
                }
            }
            if (!big || radius <= BIG_RADIUS_MIN) {
                return null;
            }
            radius = Math.max(BIG_RADIUS_MIN, radius * BIG_SHRINK);
        }
    }

    @Nullable
    private static Oasis oasis(SitePoints points, NormalNoise noise, RandomSource random, OasisShape shape, @Nullable Canyon canyon, int x, int z,
                               float radius, boolean red, boolean big, long seed) {
        List<Oasis.Pool> pools = pools(points, noise, random, shape, canyon, x, z, radius, big);
        if (pools == null) {
            return null;
        }
        Oasis oasis = new Oasis(x, z, radius, shape, red, big, canyon != null, pools, seed);
        return oasis.rocks.length < Oasis.ROCKS_MIN ? null : oasis;
    }

    private boolean fits(SitePoints points, NormalNoise noise, OasisShape shape, int x, int z, int n) {
        int spare = n / FIT_SPARE;
        for (int i = 0; i < n; i++) {
            int index = i * OasisShape.OUTLINE / n;
            double angle = OasisShape.angle(index);
            for (double ring : FIT_RINGS) {
                double r = ring * shape.outline(index) + (ring >= 1 ? FIT_OUT : 0);
                double px = x + Math.cos(angle) * r;
                double pz = z + Math.sin(angle) * r;
                ColumnMemo.Column point = points.point(px, pz);
                ResourceKey<Biome> biome = points.biome(point);
                boolean unfit = !OASIS_GROUND.contains(biome) || points.groundY(point) < WATER_ABOVE - 1;
                if (unfit && (ring < 1 || spare-- <= 0 || WATER.contains(biome)) || points.volcano(point) > 0) {
                    return false;
                }
                if (unfit) {
                    continue;
                }
                Canyon canyon = canyonAt(px, pz);
                if (canyon != null && canyon.sample(noise, px, pz).inside() > -CANYON_FOOT) {
                    return false;
                }
            }
        }
        return true;
    }

    private static float chance(ResourceKey<Biome> biome) {
        if (biome.equals(Biomes.DESERT)) {
            return DESERT_CHANCE;
        }
        if (biome.equals(TerrainsBiomes.DESERT_SPIRES)) {
            return SPIRES_CHANCE;
        }
        return OASIS_GROUND.contains(biome) ? BADLANDS_CHANCE : 0;
    }

    @Nullable
    private static List<Oasis.Pool> pools(SitePoints points, NormalNoise noise, RandomSource random, OasisShape shape, @Nullable Canyon canyon, int x, int z,
                                          float radius, boolean big) {
        List<Oasis.Pool> made = new ArrayList<>();
        int main = big ? 3 + random.nextInt(4) : radius > 44 && random.nextBoolean() ? 2 : 1;
        int got = 0;
        for (int attempt = 0; attempt < main * POOL_TRIES && got < main; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double share = big ? 0.65 * Math.sqrt(random.nextDouble()) : got == 0 ? 0.2 * random.nextDouble() : Mth.lerp(random.nextDouble(), 0.4, 0.65);
            float size = big ? Mth.lerp(random.nextFloat(), 8f, 22f) : Mth.clamp(radius * Mth.lerp(random.nextFloat(), 0.2f, 0.32f), 5f, 16f)
                    * (got == 0 ? 1 : 0.65f);
            got += addPool(points, noise, random, shape, canyon, made, x + Math.cos(angle) * share * radius, z + Math.sin(angle) * share * radius, size, false) ? 1 : 0;
        }
        if (got == 0) {
            return null;
        }
        int clay = canyon != null ? 2 + random.nextInt(3) : big ? 6 + random.nextInt(7) : 2 + random.nextInt(5);
        int dug = 0;
        for (int attempt = 0; attempt < clay * 2 * POOL_TRIES && dug < clay; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double share = random.nextDouble();
            double far = canyon != null ? CANYON_POOLS_ASIDE * random.nextDouble() : Math.sqrt(share) * radius;
            double[] from = canyon != null ? canyon.along(x, z, (2 * share - 1) * CANYON_POOLS_ALONG * radius) : new double[]{x, z};
            double px = from[0] + Math.cos(angle) * far;
            double pz = from[1] + Math.sin(angle) * far;
            float size = Mth.lerp(random.nextFloat(), CLAY_POOL_MIN, CLAY_POOL_MAX);
            if (shape.rho(px, pz) <= CLAY_POOL_WITHIN) {
                dug += addPool(points, noise, random, shape, canyon, made, px, pz, size, true) ? 1 : 0;
            }
        }
        return got + dug < Oasis.POOLS_MIN ? null : made;
    }

    private static boolean addPool(SitePoints points, NormalNoise noise, RandomSource random, OasisShape shape, @Nullable Canyon canyon, List<Oasis.Pool> made,
                                   double px, double pz, float size, boolean clay) {
        Oasis.Pool pool = pool(points, noise, random, shape, canyon, made, px, pz, size, clay, null);
        if (pool == null) {
            return false;
        }
        made.add(pool);
        if (random.nextFloat() < (clay ? CLAY_MATE_CHANCE : MATE_CHANCE)) {
            double angle = random.nextDouble() * Math.PI * 2;
            double far = size * Mth.lerp(random.nextDouble(), 0.8, 1.15);
            Oasis.Pool mate = pool(points, noise, random, shape, canyon, made, px + Math.cos(angle) * far, pz + Math.sin(angle) * far,
                    Math.max(CLAY_POOL_MIN, size * Mth.lerp(random.nextFloat(), 0.55f, 0.85f)), clay, pool);
            if (mate != null) {
                made.add(mate);
            }
        }
        return true;
    }

    @Nullable
    private static Oasis.Pool pool(SitePoints points, NormalNoise noise, RandomSource random, OasisShape shape, @Nullable Canyon canyon, List<Oasis.Pool> made,
                                   double px, double pz, float size, boolean clay, @Nullable Oasis.Pool mate) {
        float wobble = 0.2f * random.nextFloat();
        float phase = random.nextFloat() * Mth.TWO_PI;
        int depth = mate != null ? mate.depth() : clay ? 1 + random.nextInt(2) : Mth.randomBetweenInclusive(random, POOL_DEPTH_MIN, POOL_DEPTH_MAX);
        double reach = size * (1 + wobble);
        double[] rings = clay ? CLAY_POOL_RINGS : POOL_RINGS;
        int around = clay ? CLAY_POOL_SAMPLES : POOL_SAMPLES;
        double[] ground = new double[1 + (rings.length - 1) * around];
        int sampled = 0;
        for (int ring = 0; ring < rings.length; ring++) {
            int n = ring == 0 ? 1 : around;
            for (int i = 0; i < n; i++) {
                double angle = (i + 0.5 * (ring & 1)) * Math.PI * 2 / n;
                double sx = px + Math.cos(angle) * reach * rings[ring];
                double sz = pz + Math.sin(angle) * reach * rings[ring];
                if (shape.rho(sx, sz) > POOL_WITHIN) {
                    return null;
                }
                ColumnMemo.Column point = points.point(sx, sz);
                if (!DESERT_LIKE.contains(points.biome(point))) {
                    return null;
                }
                double base = points.baseY(point);
                if (canyon != null) {
                    Canyon.Sample sample = canyon.sample(noise, sx, sz);
                    if (sample.cut() < CANYON_FLOOR_CUT) {
                        return null;
                    }
                    base += canyon.lift(sample, base);
                }
                ground[sampled++] = Oasis.settle(made, shape.surface(noise, sx, sz, TerrainShape.surfaceFor(base)), sx, sz);
            }
        }
        Arrays.sort(ground);
        int level = mate != null ? mate.level() : Mth.floor(ground[(int) (POOL_LEVEL_AT * ground.length)]);
        if (level <= WATER_ABOVE || ground[ground.length - 1] - level > (clay ? CLAY_POOL_RISE_MAX : POOL_RISE_MAX)
                || level - ground[0] > (clay ? CLAY_POOL_DROP_MAX : POOL_DROP_MAX)) {
            return null;
        }
        for (Oasis.Pool other : made) {
            if (other == mate) {
                continue;
            }
            double gap = (clay || other.clay() ? CLAY_POOL_GAP : POOL_GAP) + POOL_GAP_PER_LEVEL * Math.abs(other.level() - level);
            if (Math.hypot(other.x() - px, other.z() - pz) < other.reach() + reach + gap) {
                return null;
            }
        }
        return new Oasis.Pool(px, pz, size, wobble, phase, depth, level, clay);
    }

    public int predictedGround(int x, int z) {
        SitePoints points = points();
        return Mth.floor(TerrainShape.surfaceFor(points.baseY(points.point(x, z)) + 128 * value(DesertDensity.Output.LIFT, x, z)));
    }

    public String predictedBiome(int x, int z) {
        SitePoints points = points();
        return points.biome(points.point(x, z)).location().getPath();
    }

    private SitePoints points() {
        SitePoints wired = this.points;
        if (wired == null) {
            synchronized (this) {
                wired = this.points;
                if (wired == null) {
                    wired = SitePoints.wire(this.inputs);
                    this.points = wired;
                }
            }
        }
        return wired;
    }

    private static Long pack(int cellX, int cellZ) {
        return LandformField.cell(cellX, cellZ);
    }

    private static RandomSource randomFor(NormalNoise noise, int cellX, int cellZ, long salt) {
        double value = noise.getValue(cellX * 4099.0 + 0.37, -777.0 + (salt & 63), cellZ * 4111.0 + 0.61);
        long bits = Double.doubleToLongBits(value) * 0x9E3779B97F4A7C15L;
        bits ^= cellX * 0x632BE59BD9B4E019L;
        bits ^= (long) cellZ * 0x85157AF5L + 0x5DEECE66DL;
        bits ^= salt;
        return new XoroshiroRandomSource(bits, bits ^ 0xD1B54A32D192ED03L);
    }

    private static final class LastSample {
        int x;
        int z;
        Canyon canyon;
        Canyon.Sample sample;
    }
}

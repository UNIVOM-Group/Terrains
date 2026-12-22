package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.desert.PalmTreeFeature;
import com.mrlacar.terrains.worldgen.feature.TerrainsFeatures;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class OasisCavernFeature extends Feature<NoneFeatureConfiguration> {
    public static final int LAKE_DEPTH = 5;
    public static final double BEACH = 2.5;
    public static final double GREEN_UNTIL = 0.47;
    public static final double MIXED_UNTIL = 0.58;
    public static final double DUNES_FROM = 0.6;
    public static final double DUNES_FULL = 0.8;
    public static final int DUNE_HEIGHT = 4;
    public static final int DUNE_ROOM = 5;
    public static final int COVER_ROOM = 4;
    public static final double ZONE_WOBBLE = 0.07;
    public static final int PALM_SPACING = 6;
    public static final double PALM_CHANCE = 0.85;
    public static final int PALM_ROOM = 15;
    public static final double BUSH_CHANCE = 0.6;
    public static final int BUSH_ROOM = 6;
    public static final double BUSH_TALL = 0.35;
    public static final double AZALEA_SHARE = 0.5;
    public static final double FLOWERING_SHARE = 0.3;
    public static final double BUSH_RAGGED = 0.3;
    public static final double ROOF_MOSS = 0.1;
    public static final double ROOF_MOSS_FADE = 0.6;
    public static final int CACTUS_SPACING = 5;
    public static final double CACTUS_CHANCE = 0.35;
    public static final double CANE_CHANCE = 0.45;
    public static final double LILY_CHANCE = 0.05;
    public static final double VINE_WET = 0.045;
    public static final double VINE_GREEN = 0.03;
    public static final double VINE_DRY = 0.01;
    public static final int VINE_MIN = 2;
    public static final int VINE_MAX = 9;
    public static final int VINE_GAP = 3;
    public static final double BERRY_CHANCE = 0.5;
    public static final double STRAND_CHANCE = 0.3;
    public static final double WALL_VINE_CHANCE = 0.45;
    public static final double RIM_FROM = 1.2;
    public static final double RIM_WIDTH = 1.7;
    public static final double RIM_RAISED = 0.35;
    public static final int FOSSILS_MIN = 1;
    public static final int FOSSILS_MAX = 3;
    public static final int FOSSIL_DEPTH = 2;
    public static final int NONE = Integer.MIN_VALUE;
    private static final int LEVEL_SAMPLES = 40;
    private static final int LAYOUTS_KEPT = 128;
    private static final long LAYOUT_SALT = 0x0A515CAFL;
    private static final long PALM_SALT = 0x9A1A7E5L;
    private static final long CACTUS_SALT = 0xCAC705L;
    private static final long BUSH_SALT = 0xB0541EL;
    private static final long NOISE_SALT = 0x5A0D5L;
    private static final double TAU = Math.PI * 2;
    private static final int[][] SEARCH = searchOffsets(16);
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState SANDSTONE = Blocks.SANDSTONE.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState GRASS_BLOCK = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS.defaultBlockState();
    private static final BlockState FERN = Blocks.FERN.defaultBlockState();
    private static final BlockState DEAD_BUSH = Blocks.DEAD_BUSH.defaultBlockState();
    private static final BlockState CACTUS = Blocks.CACTUS.defaultBlockState();
    private static final BlockState SUGAR_CANE = Blocks.SUGAR_CANE.defaultBlockState();
    private static final BlockState LILY_PAD = Blocks.LILY_PAD.defaultBlockState();
    private static final BlockState MELON = Blocks.MELON.defaultBlockState();
    private static final BlockState OAK_LOG = Blocks.OAK_LOG.defaultBlockState();
    private static final BlockState OAK_LEAVES = Blocks.OAK_LEAVES.defaultBlockState();
    private static final BlockState AZALEA_LEAVES = Blocks.AZALEA_LEAVES.defaultBlockState();
    private static final BlockState FLOWERING_AZALEA_LEAVES = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState SUSPICIOUS_SAND = Blocks.SUSPICIOUS_SAND.defaultBlockState();
    private static final BlockState VINE_TIP = Blocks.CAVE_VINES.defaultBlockState().setValue(BlockStateProperties.AGE_25, 25);
    private static final BlockState VINE_BODY = Blocks.CAVE_VINES_PLANT.defaultBlockState();
    private static final BlockState[] FLOWERS = {
            Blocks.DANDELION.defaultBlockState(), Blocks.POPPY.defaultBlockState(), Blocks.ORANGE_TULIP.defaultBlockState(),
            Blocks.OXEYE_DAISY.defaultBlockState(), Blocks.CORNFLOWER.defaultBlockState(), Blocks.ALLIUM.defaultBlockState(),
            Blocks.AZURE_BLUET.defaultBlockState()
    };
    private static final BlockState[] RIM_STONES = {
            Blocks.MOSSY_COBBLESTONE.defaultBlockState(), Blocks.MOSSY_COBBLESTONE.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState(),
            Blocks.ANDESITE.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.MOSSY_COBBLESTONE.defaultBlockState()
    };
    private static final Map<Key, Layout> LAYOUTS = new ConcurrentHashMap<>();
    private static volatile Noise cached;

    private record Noise(long seed, SimplexNoise noise) {
    }

    private record Key(CaveCaverns.Plan plan, long seed) {
    }

    public record Spot(double x, double z) {
    }

    public record Fossil(double x, double z, double angle, int length, boolean skull) {
        public double reach() {
            return length / 2.0 + 4;
        }
    }

    public record Layout(int level, List<Fossil> fossils, List<Spot> sands, List<Spot> rabbits, List<Spot> frogs) {
    }

    public OasisCavernFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        if (!(context.chunkGenerator() instanceof NoiseBasedChunkGenerator generator)) {
            return false;
        }
        CaveCaverns caverns = TerrainOpenings.world(generator, level.registryAccess(), RandomStateSource.of(level)).caverns();
        if (caverns == null) {
            return false;
        }
        ChunkPos pos = new ChunkPos(context.origin());
        boolean placed = false;
        for (CaveCaverns.Plan plan : caverns.near(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ())) {
            if (plan.dry() && plan.lake() != null) {
                placed |= new Hall(level, context.chunkGenerator(), context.random(), caverns, plan, pos).grow();
            }
        }
        return placed;
    }

    public static long mix(long seed, long a, long b) {
        return CavernGardenFeature.mix(seed, a, b);
    }

    public static double unit(long h) {
        return CavernGardenFeature.unit(h);
    }

    private static SimplexNoise noise(long seed) {
        Noise noise = cached;
        if (noise == null || noise.seed() != seed) {
            noise = new Noise(seed, new SimplexNoise(new XoroshiroRandomSource(seed ^ NOISE_SALT)));
            cached = noise;
        }
        return noise.noise();
    }

    public static Layout layoutFor(CaveCaverns caverns, CaveCaverns.Plan plan, long seed) {
        Key key = new Key(plan, seed);
        Layout layout = LAYOUTS.get(key);
        if (layout == null) {
            layout = layout(caverns, plan, seed);
            if (LAYOUTS.size() >= LAYOUTS_KEPT) {
                LAYOUTS.clear();
            }
            LAYOUTS.put(key, layout);
        }
        return layout;
    }

    public static int lakeLevel(CaveCaverns caverns, CaveCaverns.Plan plan) {
        CaveCaverns.Lake lake = plan.lake();
        int[] buffer = new int[4];
        int lowest = Integer.MAX_VALUE;
        for (int k = 0; k < LEVEL_SAMPLES; k++) {
            double angle = TAU * k / LEVEL_SAMPLES;
            double reach = lake.outline(angle) + 1;
            int floor = rawFloor(caverns, plan, lake.x() + Math.cos(angle) * reach, lake.z() + Math.sin(angle) * reach, buffer);
            if (floor != NONE) {
                lowest = Math.min(lowest, floor);
            }
        }
        return lowest == Integer.MAX_VALUE ? rawFloor(caverns, plan, lake.x(), lake.z(), buffer) : lowest;
    }

    private static Layout layout(CaveCaverns caverns, CaveCaverns.Plan plan, long seed) {
        CaveCaverns.Lake lake = plan.lake();
        int lowest = lakeLevel(caverns, plan);
        RandomSource random = new XoroshiroRandomSource(mix(seed ^ LAYOUT_SALT, plan.gx() * 31L + plan.grid(), plan.gz()));
        List<Fossil> fossils = new ArrayList<>();
        int fossilCount = FOSSILS_MIN + random.nextInt(FOSSILS_MAX - FOSSILS_MIN + 1);
        for (int tries = 0; fossils.size() < fossilCount && tries < 40; tries++) {
            double angle = random.nextDouble() * TAU;
            double rh = 0.55 + 0.27 * random.nextDouble();
            double fx = plan.x() + Math.cos(angle) * rh * plan.radius();
            double fz = plan.z() + Math.sin(angle) * rh * plan.radius();
            Fossil fossil = new Fossil(fx, fz, random.nextDouble() * Math.PI, 6 + random.nextInt(6), random.nextFloat() < 0.5f);
            boolean apart = true;
            for (Fossil other : fossils) {
                if (Math.hypot(other.x() - fx, other.z() - fz) < other.reach() + fossil.reach() + 4) {
                    apart = false;
                    break;
                }
            }
            for (CaveCaverns.Pillar pillar : plan.pillars()) {
                if (apart && Math.hypot(pillar.x() - fx, pillar.z() - fz) < pillar.reach() + fossil.reach() + 2) {
                    apart = false;
                }
            }
            if (apart) {
                fossils.add(fossil);
            }
        }
        List<Spot> sands = new ArrayList<>();
        for (Fossil fossil : fossils) {
            int count = 2 + random.nextInt(3);
            for (int k = 0; k < count; k++) {
                double angle = random.nextDouble() * TAU;
                double reach = 2 + random.nextDouble() * (fossil.length() / 2.0 + 2);
                sands.add(new Spot(fossil.x() + Math.cos(angle) * reach, fossil.z() + Math.sin(angle) * reach));
            }
        }
        int shore = plan.open() ? 4 + random.nextInt(4) : 2 + random.nextInt(3);
        for (int k = 0; k < shore; k++) {
            double angle = random.nextDouble() * TAU;
            double reach = lake.outline(angle) + 0.8 + random.nextDouble() * 1.6;
            sands.add(new Spot(lake.x() + Math.cos(angle) * reach, lake.z() + Math.sin(angle) * reach));
        }
        List<Spot> rabbits = new ArrayList<>();
        int rabbitCount = 2 + random.nextInt(3);
        for (int k = 0; k < rabbitCount; k++) {
            double angle = random.nextDouble() * TAU;
            double reach = lake.outline(angle) + 4 + random.nextDouble() * 0.25 * plan.radius();
            rabbits.add(new Spot(lake.x() + Math.cos(angle) * reach, lake.z() + Math.sin(angle) * reach));
        }
        List<Spot> frogs = new ArrayList<>();
        int frogCount = 2 + random.nextInt(2);
        for (int k = 0; k < frogCount; k++) {
            double angle = random.nextDouble() * TAU;
            double reach = lake.outline(angle) + 1.5;
            frogs.add(new Spot(lake.x() + Math.cos(angle) * reach, lake.z() + Math.sin(angle) * reach));
        }
        return new Layout(lowest, List.copyOf(fossils), List.copyOf(sands), List.copyOf(rabbits), List.copyOf(frogs));
    }

    private static int rawFloor(CaveCaverns caverns, CaveCaverns.Plan plan, double x, double z, int[] buffer) {
        int count = caverns.spans(plan, Mth.floor(x), Mth.floor(z), CaveCaverns.NO_GROUND, buffer);
        return count == 0 ? NONE : buffer[1] - 1;
    }

    public static double zone(CaveCaverns.Plan plan, SimplexNoise noise, double px, double pz) {
        CaveCaverns.Lake lake = plan.lake();
        double d = Math.hypot(px - lake.x(), pz - lake.z());
        double t = (d - lake.radius()) / Math.max(1.0, plan.radius() - lake.radius());
        return t + ZONE_WOBBLE * noise.getValue(px / 18.0 + plan.ox(), pz / 18.0 - plan.oz());
    }

    public static int dune(CaveCaverns.Plan plan, SimplexNoise noise, double px, double pz, double zone) {
        if (zone <= DUNES_FROM) {
            return 0;
        }
        double ramp = Mth.clamp((zone - DUNES_FROM) / (DUNES_FULL - DUNES_FROM), 0, 1);
        ramp = ramp * ramp * (3 - 2 * ramp);
        double ridge = 0.55 + 0.45 * noise.getValue(px / 11.0 - plan.oz(), pz / 23.0 + plan.ox());
        return (int) Math.floor(DUNE_HEIGHT * ramp * Mth.clamp(ridge, 0, 1) + 0.25);
    }

    public static SimplexNoise noiseFor(long seed) {
        return noise(seed);
    }

    private static int[][] searchOffsets(int reach) {
        List<int[]> offsets = new ArrayList<>();
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                if (dx * dx + dz * dz <= reach * reach) {
                    offsets.add(new int[]{dx, dz});
                }
            }
        }
        offsets.sort((a, b) -> Integer.compare(a[0] * a[0] + a[1] * a[1], b[0] * b[0] + b[1] * b[1]));
        return offsets.toArray(new int[0][]);
    }

    private static final class Hall {
        private final WorldGenLevel level;
        private final ChunkGenerator generator;
        private final RandomSource random;
        private final CaveCaverns caverns;
        private final CaveCaverns.Plan plan;
        private final CaveCaverns.Lake lake;
        private final ChunkAccess chunk;
        private final int minX;
        private final int minZ;
        private final long seed;
        private final SimplexNoise noise;
        private final Layout layout;
        private final int[] tops = new int[256];
        private final int[] floors = new int[256];
        private final int[] raws = new int[256];
        private final double[] zones = new double[256];
        private final double[] edges = new double[256];
        private final boolean[] wet = new boolean[256];
        private final boolean[] kept = new boolean[256];
        private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

        Hall(WorldGenLevel level, ChunkGenerator generator, RandomSource random, CaveCaverns caverns, CaveCaverns.Plan plan, ChunkPos pos) {
            this.level = level;
            this.generator = generator;
            this.random = random;
            this.caverns = caverns;
            this.plan = plan;
            this.lake = plan.lake();
            this.chunk = level.getChunk(pos.x, pos.z);
            this.minX = pos.getMinBlockX();
            this.minZ = pos.getMinBlockZ();
            this.seed = level.getSeed();
            this.noise = noise(this.seed);
            this.layout = layoutFor(caverns, plan, this.seed);
        }

        boolean grow() {
            if (!scan()) {
                return false;
            }
            dunes();
            cover();
            water();
            fossils();
            sands();
            palms();
            bushes();
            plants();
            cacti();
            roofMoss();
            ceiling();
            if (plan.open()) {
                well();
            }
            creatures();
            return true;
        }

        private boolean scan() {
            int[] spans = new int[4];
            boolean any = false;
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int i = z << 4 | x;
                    tops[i] = NONE;
                    floors[i] = NONE;
                    raws[i] = NONE;
                    if (caverns.spans(plan, minX + x, minZ + z, CaveCaverns.NO_GROUND, spans) == 0) {
                        continue;
                    }
                    double px = minX + x + 0.5;
                    double pz = minZ + z + 0.5;
                    raws[i] = spans[1] - 1;
                    zones[i] = zone(plan, noise, px, pz);
                    edges[i] = lake.edge(px, pz);
                    int top = ceilingAt(minX + x, minZ + z, spans[0], spans[1]);
                    if (top == NONE) {
                        continue;
                    }
                    tops[i] = top;
                    floors[i] = floorAt(minX + x, minZ + z, spans[1], top);
                    any = true;
                }
            }
            return any;
        }

        private int ceilingAt(int x, int z, int top, int bottom) {
            for (int y = top; y >= bottom; y--) {
                if (get(x, y, z).isAir()) {
                    return y;
                }
            }
            return NONE;
        }

        private int floorAt(int x, int z, int bottom, int top) {
            int y = bottom - 1;
            BlockState state = get(x, y, z);
            if (!state.getFluidState().isEmpty()) {
                return NONE;
            }
            if (state.isAir()) {
                for (int k = 0; k < 4 && state.isAir(); k++) {
                    y--;
                    state = get(x, y, z);
                }
                if (state.isAir() || !state.getFluidState().isEmpty()) {
                    return NONE;
                }
            } else {
                for (int k = 0; k < 4 && y + 1 < top; k++) {
                    BlockState up = get(x, y + 1, z);
                    if (up.isAir() || !up.getFluidState().isEmpty() || up.canBeReplaced()) {
                        break;
                    }
                    y++;
                }
            }
            BlockState above = get(x, y + 1, z);
            return above.isAir() || above.canBeReplaced() && above.getFluidState().isEmpty() ? y : NONE;
        }

        private void dunes() {
            for (int i = 0; i < 256; i++) {
                int y = floors[i];
                if (y == NONE || edges[i] < BEACH + 2) {
                    continue;
                }
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                int height = Math.min(dune(plan, noise, x + 0.5, z + 0.5, zones[i]), tops[i] - y - DUNE_ROOM);
                if (height <= 0 || !solid(get(x, y, z))) {
                    continue;
                }
                int k = 1;
                for (; k <= height && get(x, y + k, z).isAir(); k++) {
                    set(x, y + k, z, SAND);
                }
                floors[i] = y + k - 1;
            }
        }

        private void cover() {
            for (int i = 0; i < 256; i++) {
                int y = floors[i];
                if (y == NONE || edges[i] < BEACH + 1) {
                    continue;
                }
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                if (!coverable(get(x, y, z))) {
                    if (!solid(get(x, y, z)) || tops[i] - y < COVER_ROOM || !get(x, y + 1, z).isAir()) {
                        continue;
                    }
                    y++;
                    floors[i] = y;
                }
                double t = zones[i];
                BlockState top = SAND;
                if (t < GREEN_UNTIL) {
                    top = green(x + 0.5, z + 0.5);
                } else if (t < MIXED_UNTIL) {
                    double share = (t - GREEN_UNTIL) / (MIXED_UNTIL - GREEN_UNTIL);
                    double pick = unit(mix(seed ^ 0x3A11EDL, x, z));
                    top = pick > share + 0.25 ? GRASS_BLOCK : pick > share - 0.2 ? COARSE_DIRT : SAND;
                }
                set(x, y, z, top);
                if (top != SAND) {
                    for (int k = 1; k <= 2; k++) {
                        if (coverable(get(x, y - k, z))) {
                            set(x, y - k, z, DIRT);
                        }
                    }
                } else if (!get(x, y - 1, z).isSolid()) {
                    set(x, y, z, SANDSTONE);
                }
            }
        }

        private BlockState green(double px, double pz) {
            double broad = noise.getValue(px / 24.0 + 17.3, pz / 24.0 - 5.1) + 0.4 * noise.getValue(px / 7.0 - 3.3, pz / 7.0 + 41.9);
            if (broad > 0.75) {
                return PODZOL;
            }
            if (broad < -0.8) {
                return COARSE_DIRT;
            }
            return GRASS_BLOCK;
        }

        private void water() {
            int lakeLevel = layout.level();
            if (lakeLevel == NONE) {
                return;
            }
            for (int i = 0; i < 256; i++) {
                int raw = raws[i];
                if (raw == NONE) {
                    continue;
                }
                double e = edges[i];
                if (e >= BEACH + 1) {
                    continue;
                }
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                int floor = floors[i] == NONE ? raw : floors[i];
                if (e < 0) {
                    double share = Mth.clamp(-e / Math.max(1.0, 0.5 * lake.radius()), 0, 1);
                    int depth = 1 + (int) Math.round((LAKE_DEPTH - 1) * share);
                    int bottom = Math.min(lakeLevel - depth + 1, floor + 1);
                    for (int y = bottom - 3; y < bottom - 1; y++) {
                        patch(x, y, z, SANDSTONE);
                    }
                    set(x, bottom - 1, z, share > 0.6 && unit(mix(seed ^ 0xC1A7L, x, z)) < 0.6 ? CLAY : SAND);
                    for (int y = bottom; y <= lakeLevel; y++) {
                        set(x, y, z, WATER);
                    }
                    for (int y = lakeLevel + 1; y <= floor; y++) {
                        set(x, y, z, AIR);
                    }
                    floors[i] = NONE;
                    wet[i] = true;
                    continue;
                }
                int target = lakeLevel + (e < 1.2 ? 0 : 1);
                for (int y = lakeLevel - LAKE_DEPTH - 1; y <= Math.min(floor, lakeLevel); y++) {
                    patch(x, y, z, SANDSTONE);
                }
                if (floor < target) {
                    for (int y = floor + 1; y < target; y++) {
                        set(x, y, z, SANDSTONE);
                    }
                } else if (floor > target && e < BEACH) {
                    for (int y = target + 1; y <= floor; y++) {
                        set(x, y, z, AIR);
                    }
                } else if (floor > target) {
                    target = floor;
                }
                set(x, target, z, SAND);
                if (!get(x, target - 1, z).isSolid()) {
                    set(x, target - 1, z, SANDSTONE);
                }
                floors[i] = target;
            }
        }

        private void fossils() {
            for (Fossil fossil : layout.fossils()) {
                if (fossil.x() + fossil.reach() < minX || fossil.x() - fossil.reach() >= minX + 16 || fossil.z() + fossil.reach() < minZ
                        || fossil.z() - fossil.reach() >= minZ + 16) {
                    continue;
                }
                double cos = Math.cos(fossil.angle());
                double sin = Math.sin(fossil.angle());
                Direction.Axis along = Math.abs(cos) >= Math.abs(sin) ? Direction.Axis.X : Direction.Axis.Z;
                int half = fossil.length() / 2;
                for (int s = -half; s <= half; s++) {
                    double sx = fossil.x() + cos * s;
                    double sz = fossil.z() + sin * s;
                    bone(sx, sz, -FOSSIL_DEPTH, along);
                    boolean ribs = Math.abs(s) <= half - 1 && Math.floorMod(s, 2) == 0;
                    if (ribs) {
                        for (int side = -1; side <= 1; side += 2) {
                            for (int k = 1; k <= 3; k++) {
                                double rx = sx - sin * side * k;
                                double rz = sz + cos * side * k;
                                int rise = k == 1 ? -FOSSIL_DEPTH : k == 2 ? -1 : 0;
                                bone(rx, rz, rise, k == 1 ? along == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X : Direction.Axis.Y);
                            }
                        }
                    }
                }
                if (fossil.skull()) {
                    double hx = fossil.x() + cos * (half + 1.5);
                    double hz = fossil.z() + sin * (half + 1.5);
                    for (int dx = 0; dx <= 1; dx++) {
                        for (int dz = 0; dz <= 1; dz++) {
                            bone(hx + dx, hz + dz, -FOSSIL_DEPTH, Direction.Axis.Y);
                            bone(hx + dx, hz + dz, -1, Direction.Axis.Y);
                        }
                    }
                }
            }
        }

        private void bone(double px, double pz, int rise, Direction.Axis axis) {
            int x = Mth.floor(px);
            int z = Mth.floor(pz);
            if (!inside(x, z)) {
                return;
            }
            int i = index(x, z);
            int floor = floors[i];
            if (floor == NONE || wet[i]) {
                return;
            }
            int y = floor + rise;
            BlockState old = get(x, y, z);
            if (old.is(BlockTags.SAND) || old.is(Blocks.SANDSTONE) || old.is(BlockTags.BASE_STONE_OVERWORLD) || old.is(BlockTags.DIRT)) {
                set(x, y, z, Blocks.BONE_BLOCK.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis));
                if (rise == 0) {
                    kept[i] = true;
                }
            }
        }

        private void sands() {
            for (Spot spot : layout.sands()) {
                int x = Mth.floor(spot.x());
                int z = Mth.floor(spot.z());
                if (!inside(x, z)) {
                    continue;
                }
                int i = index(x, z);
                int y = floors[i];
                if (y == NONE || wet[i] || kept[i]) {
                    continue;
                }
                boolean buried = unit(mix(seed ^ 0x5A7DL, x, z)) < 0.4 && coverable(get(x, y - 1, z)) && solid(get(x, y - 2, z));
                int at = buried ? y - 1 : y;
                if (!buried && !get(x, y, z).is(Blocks.SAND) || !solid(get(x, at - 1, z))) {
                    continue;
                }
                set(x, at, z, SUSPICIOUS_SAND);
                CompoundTag tag = new CompoundTag();
                tag.putString("id", "minecraft:brushable_block");
                tag.putInt("x", x);
                tag.putInt("y", at);
                tag.putInt("z", z);
                tag.putString("LootTable", BuiltInLootTables.DESERT_WELL_ARCHAEOLOGY.toString());
                tag.putLong("LootTableSeed", mix(seed, BlockPos.asLong(x, at, z), 0x5EEDL));
                chunk.setBlockEntityNbt(tag);
                if (!buried) {
                    kept[i] = true;
                }
            }
        }

        private void plants() {
            for (int i = 0; i < 256; i++) {
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                if (wet[i]) {
                    lily(x, z);
                    continue;
                }
                int y = floors[i];
                if (y == NONE || kept[i] || !get(x, y + 1, z).isAir()) {
                    continue;
                }
                BlockState ground = get(x, y, z);
                double r = random.nextDouble();
                double t = zones[i];
                if (edges[i] < BEACH + 1) {
                    if (r < CANE_CHANCE && (ground.is(Blocks.SAND) || ground.is(BlockTags.DIRT)) && besideWater(x, y, z)) {
                        cane(x, y + 1, z);
                    }
                    continue;
                }
                if (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.PODZOL)) {
                    if (r < 0.30) {
                        put(x, y + 1, z, GRASS);
                    } else if (r < 0.40) {
                        tall(x, y + 1, z, Blocks.TALL_GRASS.defaultBlockState());
                    } else if (r < 0.52) {
                        put(x, y + 1, z, FERN);
                    } else if (r < 0.58) {
                        tall(x, y + 1, z, Blocks.LARGE_FERN.defaultBlockState());
                    } else if (r < 0.65) {
                        put(x, y + 1, z, FLOWERS[random.nextInt(FLOWERS.length)]);
                    } else if (r < 0.66 && edges[i] < 12) {
                        put(x, y + 1, z, MELON);
                    }
                } else if (ground.is(Blocks.COARSE_DIRT)) {
                    if (r < 0.14) {
                        put(x, y + 1, z, GRASS);
                    } else if (r < 0.2) {
                        put(x, y + 1, z, DEAD_BUSH);
                    } else if (r < 0.24) {
                        put(x, y + 1, z, FERN);
                    }
                } else if (ground.is(Blocks.SAND) && r < (t >= DUNES_FROM ? 0.03 : 0.05)) {
                    put(x, y + 1, z, DEAD_BUSH);
                }
            }
        }

        private void lily(int x, int z) {
            int lakeLevel = layout.level();
            if (random.nextDouble() >= LILY_CHANCE || !get(x, lakeLevel, z).getFluidState().is(FluidTags.WATER) || !get(x, lakeLevel + 1, z).isAir()) {
                return;
            }
            if (plan.open() && Math.hypot(x + 0.5 - plan.shaftX(), z + 0.5 - plan.shaftZ()) < plan.shaftRadius() + 2) {
                return;
            }
            put(x, lakeLevel + 1, z, LILY_PAD);
        }

        private void palms() {
            for (int cz = Math.floorDiv(minZ, PALM_SPACING); cz <= Math.floorDiv(minZ + 15, PALM_SPACING); cz++) {
                for (int cx = Math.floorDiv(minX, PALM_SPACING); cx <= Math.floorDiv(minX + 15, PALM_SPACING); cx++) {
                    long h = mix(seed ^ PALM_SALT, cx, cz);
                    if (unit(h) >= PALM_CHANCE) {
                        continue;
                    }
                    int px = cx * PALM_SPACING + 1 + (int) (unit(mix(h, 1, 2)) * (PALM_SPACING - 2));
                    int pz = cz * PALM_SPACING + 1 + (int) (unit(mix(h, 3, 4)) * (PALM_SPACING - 2));
                    if (!inside(px, pz)) {
                        continue;
                    }
                    int i = index(px, pz);
                    int y = floors[i];
                    if (y == NONE || wet[i] || kept[i] || edges[i] < BEACH || zones[i] >= GREEN_UNTIL + 0.04 || tops[i] - y < PALM_ROOM) {
                        continue;
                    }
                    BlockState ground = get(px, y, pz);
                    if (!ground.is(Blocks.GRASS_BLOCK) && !ground.is(Blocks.PODZOL) && !ground.is(Blocks.SAND) && !ground.is(Blocks.COARSE_DIRT)) {
                        continue;
                    }
                    if (!get(px, y + 1, pz).isAir()) {
                        continue;
                    }
                    BlockPos base = new BlockPos(px, y + 1, pz);
                    TerrainsFeatures.PALM_TREE.get().place(PalmTreeFeature.NATURAL, level, generator, new XoroshiroRandomSource(mix(h, 5, 6)), base);
                }
            }
        }

        private void bushes() {
            for (int qz = 0; qz < 16; qz += 8) {
                for (int qx = 0; qx < 16; qx += 8) {
                    long h = mix(seed ^ BUSH_SALT, Math.floorDiv(minX + qx, 8), Math.floorDiv(minZ + qz, 8));
                    if (unit(h) >= BUSH_CHANCE) {
                        continue;
                    }
                    int px = minX + qx + 2 + (int) (unit(mix(h, 1, 2)) * 4);
                    int pz = minZ + qz + 2 + (int) (unit(mix(h, 3, 4)) * 4);
                    int i = index(px, pz);
                    int y = floors[i];
                    if (y == NONE || wet[i] || kept[i] || edges[i] < BEACH + 2 || zones[i] >= MIXED_UNTIL || tops[i] - y < BUSH_ROOM) {
                        continue;
                    }
                    BlockState ground = get(px, y, pz);
                    if (!ground.is(Blocks.GRASS_BLOCK) && !ground.is(Blocks.PODZOL) && !ground.is(Blocks.COARSE_DIRT) || !get(px, y + 1, pz).isAir()) {
                        continue;
                    }
                    bush(px, y + 1, pz, mix(h, 5, 6));
                }
            }
        }

        private void bush(int x, int y, int z, long h) {
            boolean azalea = unit(h) < AZALEA_SHARE;
            int trunk = unit(mix(h, 7, 8)) < BUSH_TALL && get(x, y + 1, z).isAir() ? 2 : 1;
            for (int k = 0; k < trunk; k++) {
                put(x, y + k, z, OAK_LOG);
            }
            int crown = y + trunk - 1;
            for (int dy = 0; dy <= 1; dy++) {
                int reach = 2 - dy;
                for (int dz = -reach; dz <= reach; dz++) {
                    for (int dx = -reach; dx <= reach; dx++) {
                        int far = Math.abs(dx) + Math.abs(dz);
                        if (far > reach || dy == 0 && far == 0) {
                            continue;
                        }
                        long leaf = mix(h, BlockPos.asLong(dx, dy, dz), 13);
                        if (far == reach && unit(leaf) < BUSH_RAGGED || !get(x + dx, crown + dy, z + dz).isAir()) {
                            continue;
                        }
                        BlockState state = !azalea ? OAK_LEAVES : unit(mix(leaf, 1, 1)) < FLOWERING_SHARE ? FLOWERING_AZALEA_LEAVES : AZALEA_LEAVES;
                        put(x + dx, crown + dy, z + dz, state.setValue(LeavesBlock.DISTANCE, Math.max(1, far + dy)));
                    }
                }
            }
        }

        private void roofMoss() {
            for (int i = 0; i < 256; i++) {
                int top = tops[i];
                if (top == NONE) {
                    continue;
                }
                double t = wet[i] || edges[i] < BEACH + 2 ? 0 : zones[i];
                if (t >= MIXED_UNTIL) {
                    continue;
                }
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                double fade = t <= GREEN_UNTIL ? 0 : (t - GREEN_UNTIL) / (MIXED_UNTIL - GREEN_UNTIL);
                double patch = noise.getValue(x / 10.0 + 71.3, z / 10.0 - 12.9) + 0.35 * noise.getValue(x / 3.5 - 5.7, z / 3.5 + 8.1);
                if (patch >= ROOF_MOSS + ROOF_MOSS_FADE * fade && mossable(get(x, top + 1, z))) {
                    set(x, top + 1, z, MOSS);
                }
            }
        }

        private static boolean mossable(BlockState state) {
            return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.DIRT) || state.is(BlockTags.TERRACOTTA) || state.is(Blocks.SANDSTONE)
                    || state.is(Blocks.SMOOTH_SANDSTONE) || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.CALCITE) || state.is(Blocks.GRAVEL);
        }

        private void cacti() {
            for (int cz = Math.floorDiv(minZ, CACTUS_SPACING); cz <= Math.floorDiv(minZ + 15, CACTUS_SPACING); cz++) {
                for (int cx = Math.floorDiv(minX, CACTUS_SPACING); cx <= Math.floorDiv(minX + 15, CACTUS_SPACING); cx++) {
                    long h = mix(seed ^ CACTUS_SALT, cx, cz);
                    if (unit(h) >= CACTUS_CHANCE) {
                        continue;
                    }
                    int px = cx * CACTUS_SPACING + 1 + (int) (unit(mix(h, 1, 2)) * (CACTUS_SPACING - 2));
                    int pz = cz * CACTUS_SPACING + 1 + (int) (unit(mix(h, 3, 4)) * (CACTUS_SPACING - 2));
                    if (!inside(px, pz)) {
                        continue;
                    }
                    int i = index(px, pz);
                    int y = floors[i];
                    if (y == NONE || wet[i] || kept[i] || zones[i] < MIXED_UNTIL || !get(px, y, pz).is(Blocks.SAND)) {
                        continue;
                    }
                    int height = 1 + (int) (unit(mix(h, 5, 6)) * 3);
                    height = Math.min(height, tops[i] - y - 2);
                    for (int k = 1; k <= height; k++) {
                        if (!get(px, y + k, pz).isAir() || !clearAround(px, y + k, pz)) {
                            break;
                        }
                        put(px, y + k, pz, CACTUS);
                    }
                }
            }
        }

        private boolean clearAround(int x, int y, int z) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockState next = get(x + side.getStepX(), y, z + side.getStepZ());
                if (next.isSolid() || !next.getFluidState().isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        private void ceiling() {
            int lakeLevel = layout.level();
            for (int i = 0; i < 256; i++) {
                int top = tops[i];
                if (top == NONE) {
                    continue;
                }
                double chance = wet[i] || edges[i] < BEACH + 2 ? VINE_WET : zones[i] < MIXED_UNTIL ? VINE_GREEN : VINE_DRY;
                if (random.nextDouble() >= chance) {
                    continue;
                }
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                if (!get(x, top, z).isAir()) {
                    continue;
                }
                BlockState roof = get(x, top + 1, z);
                if (roof.isAir() || !roof.getFluidState().isEmpty() || !roof.isSolid()) {
                    continue;
                }
                int floor = wet[i] ? lakeLevel : floors[i];
                int want = VINE_MIN + random.nextInt(VINE_MAX - VINE_MIN + 1);
                int lowest = floor == NONE ? top - want : floor + VINE_GAP;
                int length = 0;
                while (length < want && top - length > lowest && get(x, top - length, z).isAir()) {
                    length++;
                }
                for (int k = 0; k < length; k++) {
                    BlockState state = k == length - 1 ? VINE_TIP : VINE_BODY;
                    put(x, top - k, z, state.setValue(BlockStateProperties.BERRIES, random.nextDouble() < BERRY_CHANCE));
                }
            }
        }

        private void well() {
            double sx = plan.shaftX();
            double sz = plan.shaftZ();
            double radius = plan.shaftRadius();
            double reach = radius * RIM_FROM + RIM_WIDTH;
            if (sx + reach < minX || sx - reach >= minX + 16 || sz + reach < minZ || sz - reach >= minZ + 16) {
                return;
            }
            int lakeLevel = layout.level();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int wx = minX + x;
                    int wz = minZ + z;
                    double d = Math.hypot(wx + 0.5 - sx, wz + 0.5 - sz);
                    if (d >= reach) {
                        continue;
                    }
                    if (d >= radius * RIM_FROM) {
                        rim(wx, wz);
                        continue;
                    }
                    int surface = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        int nx = wx + side.getStepX();
                        int nz = wz + side.getStepZ();
                        int wall = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, nx, nz) - 1;
                        if (wall <= surface || !get(nx, wall, nz).isSolid() || !get(wx, wall, wz).isAir()) {
                            continue;
                        }
                        double pick = unit(mix(seed ^ 0x57A4DL, BlockPos.asLong(wx, 0, wz), side.ordinal()));
                        if (pick < STRAND_CHANCE) {
                            strand(wx, wall, wz, side, lakeLevel + 1);
                        } else if (pick < STRAND_CHANCE + WALL_VINE_CHANCE) {
                            strand(wx, wall, wz, side, wall - 2 - (int) (unit(mix(seed, wx, wz)) * 7));
                        }
                    }
                }
            }
        }

        private void strand(int x, int top, int z, Direction side, int lowest) {
            BlockState fresh = Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(side), true);
            for (int y = top; y >= lowest; y--) {
                BlockState old = get(x, y, z);
                if (old.is(Blocks.VINE)) {
                    put(x, y, z, old.setValue(VineBlock.getPropertyForFace(side), true));
                } else if (old.isAir()) {
                    put(x, y, z, fresh);
                } else {
                    return;
                }
            }
        }

        private void rim(int x, int z) {
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x & 15, z & 15);
            BlockState ground = get(x, top, z);
            if (!natural(ground) || !get(x, top + 1, z).isAir()) {
                return;
            }
            long h = mix(seed ^ 0x81A5L, x, z);
            set(x, top, z, RIM_STONES[(int) (unit(h) * RIM_STONES.length)]);
            if (unit(mix(h, 7, 9)) < RIM_RAISED) {
                set(x, top + 1, z, RIM_STONES[(int) (unit(mix(h, 3, 5)) * RIM_STONES.length)]);
            }
        }

        private static boolean natural(BlockState state) {
            return state.is(Blocks.GRASS_BLOCK) || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.SANDSTONE)
                    || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.GRAVEL);
        }

        private void creatures() {
            if (!(chunk instanceof ProtoChunk proto)) {
                return;
            }
            for (Spot spot : layout.rabbits()) {
                BlockPos stand = standing(spot);
                if (stand != null) {
                    CompoundTag rabbit = mob("minecraft:rabbit", stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
                    rabbit.putInt("RabbitType", 4);
                    proto.addEntity(rabbit);
                }
            }
            for (Spot spot : layout.frogs()) {
                BlockPos stand = standing(spot);
                if (stand != null) {
                    CompoundTag frog = mob("minecraft:frog", stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
                    frog.putString("variant", "minecraft:warm");
                    proto.addEntity(frog);
                }
            }
        }

        @Nullable
        private BlockPos standing(Spot spot) {
            int sx = Mth.floor(spot.x());
            int sz = Mth.floor(spot.z());
            if (!inside(sx, sz)) {
                return null;
            }
            for (int[] offset : SEARCH) {
                int x = sx + offset[0];
                int z = sz + offset[1];
                if (!inside(x, z)) {
                    continue;
                }
                int i = index(x, z);
                int floor = floors[i];
                if (floor == NONE || wet[i]) {
                    continue;
                }
                BlockState below = get(x, floor, z);
                if (open(get(x, floor + 1, z)) && open(get(x, floor + 2, z)) && !open(below) && below.getFluidState().isEmpty()) {
                    return new BlockPos(x, floor + 1, z);
                }
            }
            return null;
        }

        private static boolean open(BlockState state) {
            return state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty();
        }

        private CompoundTag mob(String id, double x, int y, double z) {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", id);
            ListTag pos = new ListTag();
            pos.add(DoubleTag.valueOf(x));
            pos.add(DoubleTag.valueOf(y));
            pos.add(DoubleTag.valueOf(z));
            tag.put("Pos", pos);
            ListTag rotation = new ListTag();
            rotation.add(FloatTag.valueOf(random.nextFloat() * 360));
            rotation.add(FloatTag.valueOf(0));
            tag.put("Rotation", rotation);
            tag.putBoolean("PersistenceRequired", true);
            return tag;
        }

        private void tall(int x, int y, int z, BlockState plant) {
            if (!get(x, y + 1, z).isAir()) {
                put(x, y, z, GRASS);
                return;
            }
            put(x, y, z, plant.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER));
            put(x, y + 1, z, plant.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER));
        }

        private void cane(int x, int y, int z) {
            int height = 2 + random.nextInt(3);
            for (int k = 0; k < height && get(x, y + k, z).isAir(); k++) {
                put(x, y + k, z, SUGAR_CANE);
            }
        }

        private boolean besideWater(int x, int y, int z) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (get(x + side.getStepX(), y, z + side.getStepZ()).getFluidState().is(FluidTags.WATER)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean solid(BlockState state) {
            return state.isSolid() && state.getFluidState().isEmpty() && !state.canBeReplaced();
        }

        private static boolean coverable(BlockState state) {
            return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.SAND) && !state.is(Blocks.SUSPICIOUS_SAND) || state.is(Blocks.SANDSTONE)
                    || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.GRAVEL) || state.is(Blocks.GRASS_BLOCK)
                    || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.PODZOL) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.CLAY);
        }

        private void patch(int x, int y, int z, BlockState state) {
            if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) {
                return;
            }
            BlockState old = get(x, y, z);
            if (old.isAir() || !old.getFluidState().isEmpty() || old.canBeReplaced()) {
                set(x, y, z, state);
            }
        }

        private boolean inside(int x, int z) {
            return x >= minX && x < minX + 16 && z >= minZ && z < minZ + 16;
        }

        private int index(int x, int z) {
            return (z - minZ) << 4 | (x - minX);
        }

        private BlockState get(int x, int y, int z) {
            at.set(x, y, z);
            return inside(x, z) ? chunk.getBlockState(at) : level.getBlockState(at);
        }

        private void set(int x, int y, int z, BlockState state) {
            if (y >= chunk.getMinBuildHeight() && y < chunk.getMaxBuildHeight()) {
                chunk.setBlockState(at.set(x, y, z), state, false);
            }
        }

        private void put(int x, int y, int z, BlockState state) {
            at.set(x, y, z);
            if (inside(x, z)) {
                chunk.setBlockState(at, state, false);
            } else {
                level.setBlock(at, state, 2);
            }
        }
    }
}

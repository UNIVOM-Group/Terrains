package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class MushroomCavernFeature extends Feature<NoneFeatureConfiguration> {
    private static final long SALT = 0x5EED_F00D_2B4DL;
    private static final int TRIES = 40;
    private static final int RIM_POINTS = 12;
    private static final int GIANT_ROOM = 19;
    private static final int MEDIUM_ROOM = 10;
    public static final int GIANT_LEAST = 13;
    private static final int MEDIUM_LEAST = 6;
    private static final int SHRINKS = 4;
    private static final double SHRINK = 0.12;
    private static final int UNDER = 2;
    private static final int KEPT = 256;
    private static final double TAU = Math.PI * 2;
    private static final Map<Key, List<GiantMushroom>> TREES = new ConcurrentHashMap<>();

    private record Key(int gx, int gz, int grid, long seed) {
    }

    public MushroomCavernFeature(Codec<NoneFeatureConfiguration> codec) {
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
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        int maxX = pos.getMaxBlockX();
        int maxZ = pos.getMaxBlockZ();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        GiantMushroom.Canvas canvas = new GiantMushroom.Canvas() {
            @Override
            public BlockState get(int x, int y, int z) {
                return level.getBlockState(at.set(x, y, z));
            }

            @Override
            public void set(int x, int y, int z, BlockState state) {
                level.setBlock(at.set(x, y, z), state, 2);
            }
        };
        boolean placed = false;
        for (CaveCaverns.Plan plan : caverns.near(minX, minZ, maxX, maxZ)) {
            CaveTable.Cavern kind = caverns.table().get(plan.type());
            if (kind == null || !grows(kind)) {
                continue;
            }
            for (GiantMushroom tree : trees(caverns, plan, kind, level.getSeed())) {
                tree.draw(canvas, minX, minZ, maxX, maxZ);
                placed = true;
            }
        }
        return placed;
    }

    public static boolean grows(CaveTable.Cavern kind) {
        return kind.giants()[1] > 0 || kind.trees()[1] > 0;
    }

    public static List<GiantMushroom> trees(CaveCaverns caverns, CaveCaverns.Plan plan, CaveTable.Cavern kind, long seed) {
        Key key = new Key(plan.gx(), plan.gz(), plan.grid(), seed);
        List<GiantMushroom> trees = TREES.get(key);
        if (trees == null) {
            trees = plan(caverns, plan, kind, seed);
            if (TREES.size() >= KEPT) {
                TREES.clear();
            }
            TREES.put(key, trees);
        }
        return trees;
    }

    private static List<GiantMushroom> plan(CaveCaverns caverns, CaveCaverns.Plan plan, CaveTable.Cavern kind, long seed) {
        RandomSource dice = new XoroshiroRandomSource(CavernGardenFeature.mix(seed ^ SALT, plan.gx() * 31L + plan.grid(), plan.gz()));
        List<GiantMushroom> trees = new ArrayList<>();
        int[] spans = new int[4];
        int giants = between(dice, kind.giants());
        for (int i = 0; i < giants; i++) {
            for (int tries = 0; tries < TRIES; tries++) {
                GiantMushroom tree = candidate(caverns, plan, dice, spans, true);
                if (tree != null && apart(trees, tree, 2)) {
                    trees.add(tree);
                    break;
                }
            }
        }
        int mediums = between(dice, kind.trees());
        for (int i = 0; i < mediums; i++) {
            for (int tries = 0; tries < TRIES; tries++) {
                GiantMushroom tree = candidate(caverns, plan, dice, spans, false);
                if (tree != null && apart(trees, tree, 1.5)) {
                    trees.add(tree);
                    break;
                }
            }
        }
        return List.copyOf(trees);
    }

    private static GiantMushroom candidate(CaveCaverns caverns, CaveCaverns.Plan plan, RandomSource dice, int[] spans, boolean giant) {
        double angle = dice.nextDouble() * TAU;
        double rh = giant ? 0.1 + 0.5 * Math.sqrt(dice.nextDouble()) : 0.25 + 0.6 * Math.sqrt(dice.nextDouble());
        double x = Math.floor(plan.x() + Math.cos(angle) * rh * plan.radius()) + 0.5;
        double z = Math.floor(plan.z() + Math.sin(angle) * rh * plan.radius()) + 0.5;
        boolean red = dice.nextDouble() < (giant ? 0.4 : 0.45);
        double pick = dice.nextDouble();
        double size = dice.nextDouble();
        double stemPick = dice.nextDouble();
        double leanAngle = dice.nextDouble() * TAU;
        double leanPick = dice.nextDouble();
        int roots = 4 + dice.nextInt(3);
        long salt = dice.nextLong();
        int count = caverns.spans(plan, Mth.floor(x), Mth.floor(z), CaveCaverns.NO_GROUND, spans);
        if (count == 0) {
            return null;
        }
        int floor = spans[2 * count - 1] - 1;
        int ceiling = spans[2 * count - 2];
        int room = ceiling - floor;
        if (room < (giant ? GIANT_ROOM : MEDIUM_ROOM)) {
            return null;
        }
        int dome = giant ? red ? 3 + (int) (size * 2) : 2 : red ? 2 : 1;
        int height = giant ? Mth.clamp((int) Math.round(room * (0.6 + 0.14 * pick)), GIANT_LEAST, 26)
                : Mth.clamp((int) Math.round(room * (0.5 + 0.15 * pick)), MEDIUM_LEAST, 11);
        double cap = giant ? red ? Mth.clamp(3.5 + 0.15 * height + size, 5, 7.5) : Mth.clamp(4.5 + 0.22 * height + 1.5 * size, 6, 10)
                : red ? 2.2 + 0.15 * height + 0.5 * size : 2.6 + 0.2 * height + 0.6 * size;
        double smallest = giant ? red ? 4.5 : 5 : red ? 2.2 : 2.5;
        double stem = giant ? red ? 1.0 + 0.35 * stemPick : 1.2 + 0.4 * stemPick : height >= 9 ? 1.05 : 0.55;
        double lean = (giant ? 0.04 + 0.1 * leanPick : 0.08 * leanPick) * height;
        GiantMushroom tree = new GiantMushroom(x, z, floor, height, Math.cos(leanAngle) * lean, Math.sin(leanAngle) * lean, stem, cap, dome, red,
                giant ? roots : roots - 2, salt);
        for (int shrink = 0; shrink < SHRINKS; shrink++) {
            GiantMushroom sized = tree.withCap(Math.max(smallest, cap * (1 - SHRINK * shrink)));
            int fitted = fit(caverns, plan, sized, spans);
            if (fitted >= (giant ? GIANT_LEAST : MEDIUM_LEAST)) {
                return sized.withHeight(fitted);
            }
            if (sized.cap() <= smallest) {
                break;
            }
        }
        return null;
    }

    private static int fit(CaveCaverns caverns, CaveCaverns.Plan plan, GiantMushroom tree, int[] spans) {
        double cx = tree.centreX(tree.height());
        double cz = tree.centreZ(tree.height());
        int[] bounds = {tree.capY(), Integer.MIN_VALUE};
        for (int k = 0; k < RIM_POINTS; k++) {
            double around = TAU * k / RIM_POINTS;
            double reach = tree.capRadius(around) - 0.3;
            if (!limit(caverns, plan, tree, Mth.floor(cx + Math.cos(around) * reach), Mth.floor(cz + Math.sin(around) * reach), cx, cz, spans, bounds)) {
                return -1;
            }
        }
        int reach = Mth.ceil(tree.cap() * 1.13) + 1;
        for (int bx = Mth.floor(cx - reach); bx <= Mth.ceil(cx + reach); bx++) {
            for (int bz = Mth.floor(cz - reach); bz <= Mth.ceil(cz + reach); bz++) {
                if (!limit(caverns, plan, tree, bx, bz, cx, cz, spans, bounds)) {
                    return -1;
                }
            }
        }
        return bounds[0] - tree.base();
    }

    private static boolean limit(CaveCaverns caverns, CaveCaverns.Plan plan, GiantMushroom tree, int bx, int bz, double cx, double cz, int[] spans, int[] bounds) {
        double dx = bx + 0.5 - cx;
        double dz = bz + 0.5 - cz;
        double q = Math.sqrt(dx * dx + dz * dz) / tree.capRadius(Math.atan2(dz, dx));
        if (q > 1) {
            return true;
        }
        int count = caverns.spans(plan, bx, bz, CaveCaverns.NO_GROUND, spans);
        if (count == 0) {
            return false;
        }
        bounds[0] = Math.min(bounds[0], spans[2 * count - 2] - 1 - tree.surfaceOffset(q));
        bounds[1] = Math.max(bounds[1], spans[2 * count - 1] + UNDER - tree.lowestOffset(q));
        return bounds[0] >= bounds[1] && bounds[0] - tree.base() >= MEDIUM_LEAST;
    }

    private static boolean apart(List<GiantMushroom> trees, GiantMushroom tree, double gap) {
        double tx = tree.centreX(tree.height());
        double tz = tree.centreZ(tree.height());
        for (GiantMushroom other : trees) {
            double ox = other.centreX(other.height());
            double oz = other.centreZ(other.height());
            if (Math.hypot(tx - ox, tz - oz) < tree.cap() + other.cap() + gap
                    || Math.hypot(tree.x() - other.x(), tree.z() - other.z()) < tree.stem() + other.stem() + 8) {
                return false;
            }
        }
        return true;
    }

    private static int between(RandomSource dice, int[] range) {
        return range[0] + dice.nextInt(range[1] - range[0] + 1);
    }
}

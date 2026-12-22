package com.mrlacar.terrains.worldgen.caves;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.feature.TerrainsFeatures;
import com.mrlacar.terrains.worldgen.feature.WallVinesConfiguration;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.ProbabilityFeatureConfiguration;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class CavernGardenFeature extends Feature<CavernGardenConfiguration> {
    public static final int TREE_SPACING = 9;
    private static final int SEARCH_REACH = 22;
    private static final int[][] SEARCH = searchOffsets(SEARCH_REACH);
    public static final double TREE_CHANCE = 0.9;
    public static final int GLOW_SPACING = 9;
    public static final double GLOW_CHANCE = 0.9;
    public static final double WET_REACH = 5;
    public static final double MUD_REACH = 3.5;
    public static final double VINE_CHANCE = 0.012;
    public static final double BLOSSOM_CHANCE = 0.004;
    public static final int VINE_MIN = 8;
    public static final int VINE_MAX = 25;
    public static final double BERRY_CHANCE = 0.33;
    public static final int WALL_TRIES = 10;
    public static final double WALL_FROM = 0.65;
    public static final double BAMBOO_CHANCE = 0.35;
    public static final double MELON_CHANCE = 0.3;
    public static final int NONE = Integer.MIN_VALUE;
    private static final long TREE_SALT = 0x51A7E1L;
    private static final long GLOW_SALT = 0x6106A5L;
    private static final long LIFE_SALT = 0x6A2DE7L;
    private static final long NOISE_SALT = 0x3055E5L;
    private static final double TAU = Math.PI * 2;
    private static final ProbabilityFeatureConfiguration BAMBOO_CONFIG = new ProbabilityFeatureConfiguration(0.0f);
    private static final WallVinesConfiguration WALL_VINES_CONFIG = new WallVinesConfiguration(10, UniformInt.of(1, 3), UniformInt.of(4, 18));
    private static final BlockState GRASS_BLOCK = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState PODZOL = Blocks.PODZOL.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState STEM = Blocks.MUSHROOM_STEM.defaultBlockState();
    private static final BlockState CAP = Blocks.BROWN_MUSHROOM_BLOCK.defaultBlockState().setValue(HugeMushroomBlock.DOWN, false);
    private static final BlockState LIGHT = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS.defaultBlockState();
    private static final BlockState FERN = Blocks.FERN.defaultBlockState();
    private static final BlockState MOSS_CARPET = Blocks.MOSS_CARPET.defaultBlockState();
    private static final BlockState AZALEA = Blocks.AZALEA.defaultBlockState();
    private static final BlockState FLOWERING_AZALEA = Blocks.FLOWERING_AZALEA.defaultBlockState();
    private static final BlockState PROPAGULE = Blocks.MANGROVE_PROPAGULE.defaultBlockState();
    private static final BlockState SUGAR_CANE = Blocks.SUGAR_CANE.defaultBlockState();
    private static final BlockState MELON = Blocks.MELON.defaultBlockState();
    private static final BlockState SPORE_BLOSSOM = Blocks.SPORE_BLOSSOM.defaultBlockState();
    private static final BlockState VINE_TIP = Blocks.CAVE_VINES.defaultBlockState().setValue(BlockStateProperties.AGE_25, 25);
    private static final BlockState VINE_BODY = Blocks.CAVE_VINES_PLANT.defaultBlockState();
    private static final BlockState[] FLOWERS = {
            Blocks.BLUE_ORCHID.defaultBlockState(), Blocks.DANDELION.defaultBlockState(), Blocks.POPPY.defaultBlockState(),
            Blocks.AZURE_BLUET.defaultBlockState(), Blocks.OXEYE_DAISY.defaultBlockState(), Blocks.CORNFLOWER.defaultBlockState(),
            Blocks.LILY_OF_THE_VALLEY.defaultBlockState()
    };
    private static final String[] GENES = {"normal", "normal", "normal", "normal", "normal", "lazy", "worried", "playful", "aggressive", "weak", "brown"};
    private static volatile Noise cached;

    private record Noise(long seed, SimplexNoise noise) {
    }

    public record Spot(double x, double z, double radius, int y) {
    }

    public record Life(List<Spot> groves, List<Spot> melons, List<Spot> parrots, List<Spot> pandas, List<Spot> frogs, List<Spot> fish) {
        public boolean grove(double px, double pz) {
            for (Spot grove : groves) {
                double dx = px - grove.x();
                double dz = pz - grove.z();
                if (dx * dx + dz * dz < grove.radius() * grove.radius()) {
                    return true;
                }
            }
            return false;
        }
    }

    public CavernGardenFeature(Codec<CavernGardenConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<CavernGardenConfiguration> context) {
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
            if (plan.dry() && plan.lake() == null) {
                placed |= new Garden(level, context.chunkGenerator(), context.random(), context.config(), caverns, plan, pos).grow();
            }
        }
        return placed;
    }

    public static long mix(long seed, long a, long b) {
        long h = seed ^ a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return h ^ h >>> 31;
    }

    public static double unit(long h) {
        return (h >>> 11) * 0x1.0p-53;
    }

    private static SimplexNoise noise(long seed) {
        Noise noise = cached;
        if (noise == null || noise.seed() != seed) {
            noise = new Noise(seed, new SimplexNoise(new XoroshiroRandomSource(seed ^ NOISE_SALT)));
            cached = noise;
        }
        return noise.noise();
    }

    public static Life life(CaveCaverns.Plan plan, long seed, CavernWaterFeature.Layout water) {
        RandomSource random = new XoroshiroRandomSource(mix(seed ^ LIFE_SALT, plan.gx() * 31L + plan.grid(), plan.gz()));
        List<Spot> groves = new ArrayList<>();
        int groveCount = 2 + random.nextInt(3);
        for (int k = 0; k < groveCount; k++) {
            groves.add(spot(plan, random, 0.15, 0.6, 5 + random.nextInt(4)));
        }
        List<Spot> melons = new ArrayList<>();
        int melonCount = 3 + random.nextInt(3);
        for (int k = 0; k < melonCount; k++) {
            melons.add(spot(plan, random, 0.1, 0.7, 3));
        }
        List<Spot> parrots = new ArrayList<>();
        int parrotCount = 4 + random.nextInt(3);
        for (int k = 0; k < parrotCount; k++) {
            parrots.add(spot(plan, random, 0.1, 0.55, 0));
        }
        List<Spot> pandas = new ArrayList<>();
        if (random.nextInt(3) == 0) {
            Spot grove = groves.get(0);
            int pandaCount = 2 + random.nextInt(2);
            for (int k = 0; k < pandaCount; k++) {
                double angle = random.nextDouble() * TAU;
                double reach = 1.5 + random.nextDouble() * 2;
                pandas.add(new Spot(grove.x() + Math.cos(angle) * reach, grove.z() + Math.sin(angle) * reach, 0, NONE));
            }
        }
        List<Spot> frogs = new ArrayList<>();
        List<Spot> fish = new ArrayList<>();
        List<CaveCaverns.Pool> pools = water.pools();
        if (!pools.isEmpty()) {
            int frogCount = 3 + random.nextInt(3);
            for (int k = 0; k < frogCount; k++) {
                CaveCaverns.Pool pool = pools.get(k % pools.size());
                double angle = random.nextDouble() * TAU;
                double reach = pool.outline(angle) + 1.8;
                frogs.add(new Spot(pool.x() + Math.cos(angle) * reach, pool.z() + Math.sin(angle) * reach, 0, NONE));
            }
            for (int i = 0; i < pools.size(); i++) {
                CaveCaverns.Pool pool = pools.get(i);
                int fishCount = 1 + random.nextInt(3);
                for (int k = 0; k < fishCount; k++) {
                    double angle = random.nextDouble() * TAU;
                    double reach = pool.outline(angle) * 0.45;
                    fish.add(new Spot(pool.x() + Math.cos(angle) * reach, pool.z() + Math.sin(angle) * reach, 0, water.levels()[i] - 1));
                }
            }
        }
        return new Life(List.copyOf(groves), List.copyOf(melons), List.copyOf(parrots), List.copyOf(pandas), List.copyOf(frogs), List.copyOf(fish));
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
        offsets.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return offsets.toArray(new int[0][]);
    }

    private static Spot spot(CaveCaverns.Plan plan, RandomSource random, double from, double to, double radius) {
        double angle = random.nextDouble() * TAU;
        double rh = from + random.nextDouble() * (to - from);
        return new Spot(plan.x() + Math.cos(angle) * rh * plan.radius(), plan.z() + Math.sin(angle) * rh * plan.radius(), radius, NONE);
    }

    private static final class Garden {
        private final WorldGenLevel level;
        private final ChunkGenerator generator;
        private final RandomSource random;
        private final CavernGardenConfiguration config;
        private final CaveCaverns caverns;
        private final CaveCaverns.Plan plan;
        private final ChunkAccess chunk;
        private final int minX;
        private final int minZ;
        private final long seed;
        private final SimplexNoise noise;
        private final CavernWaterFeature.Layout water;
        private final Life life;
        private final boolean nearWater;
        private final int[] tops = new int[256];
        private final int[] floors = new int[256];
        private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

        Garden(WorldGenLevel level, ChunkGenerator generator, RandomSource random, CavernGardenConfiguration config, CaveCaverns caverns,
               CaveCaverns.Plan plan, ChunkPos pos) {
            this.level = level;
            this.generator = generator;
            this.random = random;
            this.config = config;
            this.caverns = caverns;
            this.plan = plan;
            this.chunk = level.getChunk(pos.x, pos.z);
            this.minX = pos.getMinBlockX();
            this.minZ = pos.getMinBlockZ();
            this.seed = level.getSeed();
            this.noise = noise(this.seed);
            this.water = CavernWaterFeature.layoutFor(caverns, plan);
            this.life = life(plan, this.seed, this.water);
            this.nearWater = wetness(this.minX + 8, this.minZ + 8) < 12 + WET_REACH;
        }

        boolean grow() {
            if (!scan()) {
                return false;
            }
            cover();
            trees();
            glow();
            groves();
            melons();
            undergrowth();
            ceiling();
            walls();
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
                    if (caverns.spans(plan, minX + x, minZ + z, CaveCaverns.NO_GROUND, spans) == 0) {
                        continue;
                    }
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

        private void cover() {
            for (int i = 0; i < 256; i++) {
                int y = floors[i];
                if (y == NONE) {
                    continue;
                }
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                if (!coverable(get(x, y, z))) {
                    continue;
                }
                BlockState top = choose(x + 0.5, z + 0.5);
                set(x, y, z, top);
                BlockState under = top == MUD ? MUD : DIRT;
                for (int k = 1; k <= 2; k++) {
                    if (coverable(get(x, y - k, z))) {
                        set(x, y - k, z, under);
                    }
                }
            }
        }

        private BlockState choose(double px, double pz) {
            double broad = noise.getValue(px / 30.0, pz / 30.0) + 0.45 * noise.getValue(px / 9.0 + 37.1, pz / 9.0 - 11.3);
            if (life.grove(px, pz)) {
                return broad < 0.3 ? PODZOL : GRASS_BLOCK;
            }
            if (nearWater && wetness(px, pz) < MUD_REACH && noise.getValue(px / 6.0 - 71.7, pz / 6.0 + 19.9) > -0.3) {
                return MUD;
            }
            if (broad < -0.55) {
                return MOSS;
            }
            if (broad > 0.6) {
                return PODZOL;
            }
            return GRASS_BLOCK;
        }

        private static boolean coverable(BlockState state) {
            return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.GRAVEL)
                    || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.COBBLED_DEEPSLATE);
        }

        private double wetness(double px, double pz) {
            double best = Double.MAX_VALUE;
            for (CaveCaverns.Pool pool : water.pools()) {
                best = Math.min(best, pool.edge(px, pz));
            }
            for (CavernWaterFeature.Stream stream : water.streams()) {
                best = Math.min(best, stream.distance(px, pz) - CavernWaterFeature.STREAM_WIDTH);
            }
            return best;
        }

        private void trees() {
            for (int cz = Math.floorDiv(minZ, TREE_SPACING); cz <= Math.floorDiv(minZ + 15, TREE_SPACING); cz++) {
                for (int cx = Math.floorDiv(minX, TREE_SPACING); cx <= Math.floorDiv(minX + 15, TREE_SPACING); cx++) {
                    long h = mix(seed ^ TREE_SALT, cx, cz);
                    if (unit(h) >= TREE_CHANCE) {
                        continue;
                    }
                    int px = cx * TREE_SPACING + 1 + (int) (unit(mix(h, 1, 2)) * (TREE_SPACING - 2));
                    int pz = cz * TREE_SPACING + 1 + (int) (unit(mix(h, 3, 4)) * (TREE_SPACING - 2));
                    if (!inside(px, pz)) {
                        continue;
                    }
                    int y = floors[index(px, pz)];
                    if (y == NONE || life.grove(px + 0.5, pz + 0.5) || !get(px, y, pz).is(BlockTags.DIRT) || !get(px, y + 1, pz).isAir()) {
                        continue;
                    }
                    boolean wet = nearWater && wetness(px + 0.5, pz + 0.5) < WET_REACH;
                    Holder<ConfiguredFeature<?, ?>> tree = CavernGardenConfiguration.pick(wet ? config.wetTrees() : config.trees(), unit(mix(h, 5, 6)));
                    if (tree != null) {
                        tree.value().place(level, generator, new XoroshiroRandomSource(mix(h, 7, 8)), new BlockPos(px, y + 1, pz));
                    }
                }
            }
        }

        private void glow() {
            for (int cz = Math.floorDiv(minZ, GLOW_SPACING); cz <= Math.floorDiv(minZ + 15, GLOW_SPACING); cz++) {
                for (int cx = Math.floorDiv(minX, GLOW_SPACING); cx <= Math.floorDiv(minX + 15, GLOW_SPACING); cx++) {
                    long h = mix(seed ^ GLOW_SALT, cx, cz);
                    if (unit(h) >= GLOW_CHANCE) {
                        continue;
                    }
                    int px = cx * GLOW_SPACING + 1 + (int) (unit(mix(h, 1, 2)) * (GLOW_SPACING - 2));
                    int pz = cz * GLOW_SPACING + 1 + (int) (unit(mix(h, 3, 4)) * (GLOW_SPACING - 2));
                    if (!inside(px, pz)) {
                        continue;
                    }
                    int i = index(px, pz);
                    int y = floors[i];
                    if (y == NONE || !get(px, y, pz).is(BlockTags.DIRT)) {
                        continue;
                    }
                    mushroom(px, y, pz, tops[i], new XoroshiroRandomSource(mix(h, 9, 10)));
                }
            }
        }

        private void mushroom(int x, int y, int z, int top, RandomSource r) {
            double u = r.nextDouble();
            int size = u < 0.6 ? 0 : u < 0.9 ? 1 : 2;
            int stem = size == 0 ? 1 + r.nextInt(2) : size == 1 ? 3 + r.nextInt(2) : 6 + r.nextInt(4);
            int radius = size + 1;
            int crown = size;
            int capY = y + 1 + stem;
            if (capY + crown >= top - 1) {
                return;
            }
            for (int k = 1; k <= stem; k++) {
                if (!free(x, y + k, z)) {
                    return;
                }
            }
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (disk(dx, dz, radius) && !free(x + dx, capY, z + dz)) {
                        return;
                    }
                }
            }
            for (int k = 1; k <= stem; k++) {
                put(x, y + k, z, STEM);
            }
            for (int layer = 0; layer <= crown; layer++) {
                int reach = radius - layer;
                for (int dx = -reach; dx <= reach; dx++) {
                    for (int dz = -reach; dz <= reach; dz++) {
                        if (disk(dx, dz, reach) && free(x + dx, capY + layer, z + dz)) {
                            put(x + dx, capY + layer, z + dz, CAP);
                        }
                    }
                }
            }
            double chance = size == 0 ? 0.75 : 0.55;
            int gills = 0;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (!disk(dx, dz, radius) || disk(dx, dz, radius - 1) || r.nextDouble() >= chance || !free(x + dx, capY - 1, z + dz)) {
                        continue;
                    }
                    put(x + dx, capY - 1, z + dz, LIGHT);
                    gills++;
                    if (size == 2 && r.nextDouble() < 0.3 && free(x + dx, capY - 2, z + dz)) {
                        put(x + dx, capY - 2, z + dz, LIGHT);
                    }
                }
            }
            if (gills == 0 && free(x + radius, capY - 1, z)) {
                put(x + radius, capY - 1, z, LIGHT);
            }
        }

        private static boolean disk(int dx, int dz, int radius) {
            return radius >= 0 && dx * dx + dz * dz <= radius * radius + radius * 0.6;
        }

        private void groves() {
            for (Spot grove : life.groves()) {
                if (!near(grove)) {
                    continue;
                }
                for (int i = 0; i < 256; i++) {
                    int y = floors[i];
                    if (y == NONE) {
                        continue;
                    }
                    int x = minX + (i & 15);
                    int z = minZ + (i >> 4);
                    double dx = x + 0.5 - grove.x();
                    double dz = z + 0.5 - grove.z();
                    if (dx * dx + dz * dz >= grove.radius() * grove.radius() || random.nextDouble() >= BAMBOO_CHANCE) {
                        continue;
                    }
                    if (get(x, y, z).is(BlockTags.BAMBOO_PLANTABLE_ON) && get(x, y + 1, z).isAir()) {
                        Feature.BAMBOO.place(BAMBOO_CONFIG, level, generator, random, new BlockPos(x, y + 1, z));
                    }
                }
            }
        }

        private void melons() {
            for (Spot patch : life.melons()) {
                if (!near(patch)) {
                    continue;
                }
                for (int i = 0; i < 256; i++) {
                    int y = floors[i];
                    if (y == NONE) {
                        continue;
                    }
                    int x = minX + (i & 15);
                    int z = minZ + (i >> 4);
                    double dx = x + 0.5 - patch.x();
                    double dz = z + 0.5 - patch.z();
                    if (dx * dx + dz * dz < patch.radius() * patch.radius() && random.nextDouble() < MELON_CHANCE && get(x, y, z).is(Blocks.GRASS_BLOCK)
                            && get(x, y + 1, z).isAir()) {
                        put(x, y + 1, z, MELON);
                    }
                }
            }
        }

        private void undergrowth() {
            for (int i = 0; i < 256; i++) {
                int y = floors[i];
                if (y == NONE) {
                    continue;
                }
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                if (!get(x, y + 1, z).isAir()) {
                    continue;
                }
                BlockState ground = get(x, y, z);
                double r = random.nextDouble();
                if (ground.is(Blocks.GRASS_BLOCK)) {
                    if (r < 0.40) {
                        put(x, y + 1, z, GRASS);
                    } else if (r < 0.52) {
                        tall(x, y + 1, z, Blocks.TALL_GRASS.defaultBlockState());
                    } else if (r < 0.62) {
                        put(x, y + 1, z, FERN);
                    } else if (r < 0.67) {
                        tall(x, y + 1, z, Blocks.LARGE_FERN.defaultBlockState());
                    } else if (r < 0.70) {
                        put(x, y + 1, z, FLOWERS[random.nextInt(FLOWERS.length)]);
                    } else if (r < 0.74 && besideWater(x, y, z)) {
                        cane(x, y + 1, z);
                    }
                } else if (ground.is(Blocks.MOSS_BLOCK)) {
                    if (r < 0.38) {
                        put(x, y + 1, z, MOSS_CARPET);
                    } else if (r < 0.48) {
                        put(x, y + 1, z, AZALEA);
                    } else if (r < 0.54) {
                        put(x, y + 1, z, FLOWERING_AZALEA);
                    } else if (r < 0.66) {
                        put(x, y + 1, z, GRASS);
                    } else if (r < 0.70) {
                        put(x, y + 1, z, FERN);
                    }
                } else if (ground.is(Blocks.PODZOL)) {
                    if (r < 0.30) {
                        put(x, y + 1, z, FERN);
                    } else if (r < 0.42) {
                        tall(x, y + 1, z, Blocks.LARGE_FERN.defaultBlockState());
                    } else if (r < 0.47) {
                        put(x, y + 1, z, Blocks.BROWN_MUSHROOM.defaultBlockState());
                    } else if (r < 0.50) {
                        put(x, y + 1, z, Blocks.RED_MUSHROOM.defaultBlockState());
                    } else if (r < 0.62) {
                        put(x, y + 1, z, GRASS);
                    }
                } else if (ground.is(Blocks.MUD)) {
                    if (r < 0.18) {
                        put(x, y + 1, z, GRASS);
                    } else if (r < 0.24) {
                        put(x, y + 1, z, PROPAGULE);
                    } else if (r < 0.32 && besideWater(x, y, z)) {
                        cane(x, y + 1, z);
                    }
                }
            }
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

        private void ceiling() {
            for (int i = 0; i < 256; i++) {
                int top = tops[i];
                if (top == NONE) {
                    continue;
                }
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                double r = random.nextDouble();
                if (r >= VINE_CHANCE + BLOSSOM_CHANCE || !get(x, top, z).isAir()) {
                    continue;
                }
                BlockState roof = get(x, top + 1, z);
                if (roof.isAir() || !roof.getFluidState().isEmpty()) {
                    continue;
                }
                if (r < VINE_CHANCE) {
                    vine(x, top, z, floors[i]);
                } else {
                    put(x, top, z, SPORE_BLOSSOM);
                }
            }
        }

        private void vine(int x, int top, int z, int floor) {
            int want = VINE_MIN + random.nextInt(VINE_MAX - VINE_MIN + 1);
            int lowest = floor == NONE ? top - want : floor + 4;
            int length = 0;
            while (length < want && top - length > lowest && get(x, top - length, z).isAir()) {
                length++;
            }
            if (length < 2) {
                return;
            }
            for (int k = 0; k < length; k++) {
                boolean berries = random.nextDouble() < BERRY_CHANCE;
                BlockState state = k == length - 1 ? VINE_TIP : VINE_BODY;
                put(x, top - k, z, state.setValue(BlockStateProperties.BERRIES, berries));
            }
        }

        private void walls() {
            for (int k = 0; k < WALL_TRIES; k++) {
                int i = random.nextInt(256);
                int x = minX + (i & 15);
                int z = minZ + (i >> 4);
                if (tops[i] == NONE || floors[i] == NONE) {
                    continue;
                }
                double out = Math.hypot(x + 0.5 - plan.x(), z + 0.5 - plan.z()) / plan.radius();
                int span = tops[i] - floors[i] - 5;
                if (out < WALL_FROM || span < 1) {
                    continue;
                }
                TerrainsFeatures.WALL_VINES.get().place(WALL_VINES_CONFIG, level, generator, random, new BlockPos(x, floors[i] + 3 + random.nextInt(span), z));
            }
        }

        private void creatures() {
            if (!(chunk instanceof ProtoChunk proto)) {
                return;
            }
            for (Spot spot : life.parrots()) {
                BlockPos at = standing(spot, 20);
                if (at != null) {
                    CompoundTag parrot = mob("minecraft:parrot", at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                    parrot.putInt("Variant", random.nextInt(5));
                    proto.addEntity(parrot);
                }
            }
            for (int k = 0; k < life.pandas().size(); k++) {
                Spot spot = life.pandas().get(k);
                BlockPos at = standing(spot, 3);
                if (at != null) {
                    CompoundTag panda = mob("minecraft:panda", at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                    panda.putString("MainGene", GENES[random.nextInt(GENES.length)]);
                    panda.putString("HiddenGene", GENES[random.nextInt(GENES.length)]);
                    if (k == 2) {
                        panda.putInt("Age", -24000);
                    }
                    proto.addEntity(panda);
                }
            }
            for (Spot spot : life.frogs()) {
                BlockPos at = standing(spot, 3);
                if (at != null) {
                    CompoundTag frog = mob("minecraft:frog", at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                    frog.putString("variant", "minecraft:warm");
                    proto.addEntity(frog);
                }
            }
            for (Spot spot : life.fish()) {
                int x = (int) Math.floor(spot.x());
                int z = (int) Math.floor(spot.z());
                if (inside(x, z) && get(x, spot.y(), z).getFluidState().is(FluidTags.WATER)) {
                    CompoundTag fish = mob("minecraft:tropical_fish", x + 0.5, spot.y(), z + 0.5);
                    fish.putInt("Variant", random.nextInt(2) | random.nextInt(6) << 8 | random.nextInt(16) << 16 | random.nextInt(16) << 24);
                    proto.addEntity(fish);
                }
            }
        }

        @Nullable
        private BlockPos standing(Spot spot, int climb) {
            int sx = (int) Math.floor(spot.x());
            int sz = (int) Math.floor(spot.z());
            if (!inside(sx, sz)) {
                return null;
            }
            for (int[] offset : SEARCH) {
                int x = sx + offset[0];
                int z = sz + offset[1];
                if (!inside(x, z)) {
                    continue;
                }
                int floor = floors[index(x, z)];
                if (floor == NONE) {
                    continue;
                }
                for (int y = floor + 1; y <= floor + climb; y++) {
                    BlockState below = get(x, y - 1, z);
                    if (open(get(x, y, z)) && open(get(x, y + 1, z)) && !open(below) && below.getFluidState().isEmpty()) {
                        return new BlockPos(x, y, z);
                    }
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

        private boolean near(Spot spot) {
            return spot.x() + spot.radius() >= minX && spot.x() - spot.radius() < minX + 16 && spot.z() + spot.radius() >= minZ
                    && spot.z() - spot.radius() < minZ + 16;
        }

        private boolean free(int x, int y, int z) {
            BlockState state = get(x, y, z);
            return state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty() && !state.is(BlockTags.LEAVES);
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
            chunk.setBlockState(at.set(x, y, z), state, false);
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

package com.mrlacar.terrains.worldgen.forest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

public final class AncientTreeFeature extends Feature<AncientTreeFeature.Config> {
    public record Config(String style) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("style").forGetter(Config::style)).apply(instance, Config::new));
    }

    private static final int CLOSEST = 7;
    private static final int WIDEST = 12;
    private static final double GLADES = 72;
    private static final int SINK = 6;
    private static final int LEAF_REACH = 6;
    private static final double TAU = Math.PI * 2;

    public AncientTreeFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        if (!level.getBlockState(origin.below()).is(BlockTags.DIRT) || !open(level.getBlockState(origin)) || !flat(level, origin) || crowded(level, origin, spacing(origin))) {
            return false;
        }
        Plan plan = new Plan(level, origin);
        if ("redwood".equals(context.config().style())) {
            redwood(plan, random, origin);
        } else {
            broadleaf(plan, random, origin);
        }
        plan.write(level);
        return true;
    }

    static boolean open(BlockState state) {
        return state.isAir() || state.is(BlockTags.REPLACEABLE_BY_TREES) && state.getFluidState().isEmpty();
    }

    static boolean ground(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.GRAVEL) || state.is(Blocks.SAND) || state.is(Blocks.CLAY)
                || state.is(Blocks.COBBLESTONE) || state.is(Blocks.MOSSY_COBBLESTONE);
    }

    private static boolean flat(WorldGenLevel level, BlockPos origin) {
        for (int k = 0; k < 6; k++) {
            double angle = k * TAU / 6;
            int x = origin.getX() + Mth.floor(Math.cos(angle) * 3.5 + 0.5);
            int z = origin.getZ() + Mth.floor(Math.sin(angle) * 3.5 + 0.5);
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (top > origin.getY() + 2 || top < origin.getY() - 3) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private static int spacing(BlockPos origin) {
        double open = 0.5 - 0.9 * Biome.BIOME_INFO_NOISE.getValue(origin.getX() / GLADES, origin.getZ() / GLADES, false);
        return CLOSEST + Mth.floor((WIDEST - CLOSEST) * Mth.clamp(open, 0, 1) + 0.5);
    }

    private static boolean crowded(WorldGenLevel level, BlockPos origin, int spacing) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int y = origin.getY() + 7;
        for (int dx = -spacing; dx <= spacing; dx += 2) {
            for (int dz = -spacing; dz <= spacing; dz += 2) {
                if (dx * dx + dz * dz <= spacing * spacing && level.getBlockState(at.set(origin.getX() + dx, y, origin.getZ() + dz)).is(BlockTags.LOGS)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void broadleaf(Plan plan, RandomSource random, BlockPos origin) {
        boolean dark = random.nextFloat() < 0.55f;
        Block log = dark ? Blocks.DARK_OAK_LOG : Blocks.OAK_LOG;
        Block wood = dark ? Blocks.DARK_OAK_WOOD : Blocks.OAK_WOOD;
        Block leaves = dark ? Blocks.DARK_OAK_LEAVES : Blocks.OAK_LEAVES;
        int height = 24 + random.nextInt(10);
        boolean wide = random.nextBoolean();
        double radius = wide ? 1.45 + random.nextDouble() * 0.4 : 0.95 + random.nextDouble() * 0.45;
        double cx = origin.getX() + (wide ? 0.5 : 0.0);
        double cz = origin.getZ() + (wide ? 0.5 : 0.0);
        double leanAngle = random.nextDouble() * TAU;
        double lean = 0.6 + random.nextDouble() * 1.6;
        double leanX = Math.cos(leanAngle) * lean;
        double leanZ = Math.sin(leanAngle) * lean;
        int base = origin.getY();
        trunk(plan, log, cx, cz, base, height, radius, wide ? 0.6 : 0.8, 1.1, leanX, leanZ, height);
        roots(plan, wood, random, cx, cz, base, radius, 4 + random.nextInt(3), 3.0, 5.5);
        int branches = 4 + random.nextInt(3);
        double first = random.nextDouble() * TAU;
        for (int k = 0; k < branches; k++) {
            double angle = first + k * TAU / branches + (random.nextDouble() - 0.5) * 0.7;
            double from = height * (0.55 + random.nextDouble() * 0.3);
            double t = from / height;
            double sx = cx + Math.round(leanX * t * t);
            double sz = cz + Math.round(leanZ * t * t);
            double elevation = Math.toRadians(25 + random.nextDouble() * 30);
            double length = 3.0 + random.nextDouble() * 2.0 + height * 0.04;
            double tx = sx + Math.cos(angle) * Math.cos(elevation) * length;
            double tz = sz + Math.sin(angle) * Math.cos(elevation) * length;
            double ty = base + from + Math.sin(elevation) * length;
            limb(plan, wood, sx, base + from, sz, tx, ty, tz, 0.8, 0.5);
            blob(plan, leaves, random, tx, ty + 0.8, tz, 2.8 + random.nextDouble() * 0.8, 2.0 + random.nextDouble() * 0.6);
        }
        double topX = cx + Math.round(leanX);
        double topZ = cz + Math.round(leanZ);
        blob(plan, leaves, random, topX, base + height + 0.5, topZ, 3.6 + random.nextDouble() * 0.8, 2.4);
        blob(plan, leaves, random, topX + (random.nextDouble() - 0.5) * 3, base + height - 2.5, topZ + (random.nextDouble() - 0.5) * 3, 3.2, 2.2);
    }

    private static void redwood(Plan plan, RandomSource random, BlockPos origin) {
        Block log = Blocks.SPRUCE_LOG;
        Block wood = Blocks.SPRUCE_WOOD;
        Block leaves = Blocks.SPRUCE_LEAVES;
        int height = 28 + random.nextInt(11);
        double radius = 1.45 + random.nextDouble() * 0.45;
        double cx = origin.getX() + 0.5;
        double cz = origin.getZ() + 0.5;
        int base = origin.getY();
        trunk(plan, log, cx, cz, base, height, radius, 0.5, 1.3, 0, 0, height);
        roots(plan, wood, random, cx, cz, base, radius, 5 + random.nextInt(3), 2.0, 4.0);
        int crownBase = (int) (height * (0.45 + random.nextDouble() * 0.1));
        double widest = 3.6 + random.nextDouble() * 1.4;
        double twist = random.nextDouble() * TAU;
        for (int y = crownBase; y <= height - 2; y += 3) {
            double share = (double) (height + 2 - y) / (height + 2 - crownBase);
            double reach = 1.2 + (widest - 1.2) * Math.pow(share, 0.85);
            int arms = 4 + random.nextInt(2);
            twist += 0.9 + random.nextDouble() * 0.6;
            for (int k = 0; k < arms; k++) {
                double angle = twist + k * TAU / arms + (random.nextDouble() - 0.5) * 0.5;
                double length = reach * (0.7 + random.nextDouble() * 0.3);
                double tx = cx + Math.cos(angle) * length;
                double tz = cz + Math.sin(angle) * length;
                double ty = base + y - 0.35 * length;
                limb(plan, wood, cx, base + y, cz, tx, ty, tz, 0.5, 0.4);
                blob(plan, leaves, random, tx, ty + 0.4, tz, 1.3 + reach * 0.3, 1.1);
            }
            blob(plan, leaves, random, cx, base + y + 0.5, cz, radius + 1.3, 1.0);
        }
        for (int y = height - 1; y <= height + 3; y++) {
            double r = 1.8 - (y - height + 1) * 0.35;
            blob(plan, leaves, random, cx, base + y + 0.5, cz, Math.max(0.6, r), 0.6);
        }
    }

    private static void trunk(Plan plan, Block log, double cx, double cz, int base, int top, double radius, double taper, double flare,
                              double leanX, double leanZ, int height) {
        BlockState state = log.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        for (int h = -SINK; h <= top; h++) {
            double t = Math.max(0, (double) h / height);
            double r = radius * (1 - (1 - taper) * t);
            if (h < 3) {
                double near = (3 - Math.max(h, 0)) / 3.0;
                r += flare * near * near;
            }
            double x = cx + Math.round(leanX * t * t);
            double z = cz + Math.round(leanZ * t * t);
            int reach = Mth.ceil(r);
            for (int bx = Mth.floor(x - reach); bx <= Mth.floor(x + reach); bx++) {
                for (int bz = Mth.floor(z - reach); bz <= Mth.floor(z + reach); bz++) {
                    double dx = bx + 0.5 - x;
                    double dz = bz + 0.5 - z;
                    if (dx * dx + dz * dz <= r * r) {
                        plan.log(bx, base + h, bz, state, h < 0);
                    }
                }
            }
        }
    }

    private static void roots(Plan plan, Block wood, RandomSource random, double cx, double cz, int base, double radius, int count, double shortest,
                              double longest) {
        double first = random.nextDouble() * TAU;
        for (int k = 0; k < count; k++) {
            double angle = first + k * TAU / count + (random.nextDouble() - 0.5) * 0.6;
            double length = shortest + random.nextDouble() * (longest - shortest);
            double dirX = Math.cos(angle);
            double dirZ = Math.sin(angle);
            limb(plan, wood, cx + dirX * radius * 0.7, base + 2.6, cz + dirZ * radius * 0.7, cx + dirX * (radius + length), base - 1.2,
                    cz + dirZ * (radius + length), 1.0, 0.45);
        }
    }

    private static void limb(Plan plan, Block wood, double x0, double y0, double z0, double x1, double y1, double z1, double from, double to) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double dz = z1 - z0;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        Direction.Axis axis = Math.abs(dy) >= Math.max(Math.abs(dx), Math.abs(dz)) ? Direction.Axis.Y
                : Math.abs(dx) >= Math.abs(dz) ? Direction.Axis.X : Direction.Axis.Z;
        BlockState state = wood.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
        int steps = Math.max(1, Mth.ceil(length * 2));
        for (int i = 0; i <= steps; i++) {
            double s = (double) i / steps;
            double x = x0 + dx * s;
            double y = y0 + dy * s;
            double z = z0 + dz * s;
            double r = from + (to - from) * s;
            int reach = Mth.ceil(r);
            for (int bx = Mth.floor(x - reach); bx <= Mth.floor(x + reach); bx++) {
                for (int by = Mth.floor(y - reach); by <= Mth.floor(y + reach); by++) {
                    for (int bz = Mth.floor(z - reach); bz <= Mth.floor(z + reach); bz++) {
                        double ox = bx + 0.5 - x;
                        double oy = by + 0.5 - y;
                        double oz = bz + 0.5 - z;
                        if (ox * ox + oy * oy + oz * oz <= r * r) {
                            plan.log(bx, by, bz, state, false);
                        }
                    }
                }
            }
        }
    }

    private static void blob(Plan plan, Block leaves, RandomSource random, double x, double y, double z, double across, double tall) {
        BlockState state = leaves.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false).setValue(LeavesBlock.WATERLOGGED, false);
        int rx = Mth.ceil(across);
        int ry = Mth.ceil(tall);
        for (int bx = Mth.floor(x - rx); bx <= Mth.floor(x + rx); bx++) {
            for (int by = Mth.floor(y - ry); by <= Mth.floor(y + ry); by++) {
                for (int bz = Mth.floor(z - rx); bz <= Mth.floor(z + rx); bz++) {
                    double ox = (bx + 0.5 - x) / across;
                    double oy = (by + 0.5 - y) / tall;
                    double oz = (bz + 0.5 - z) / across;
                    double q = ox * ox + oy * oy + oz * oz;
                    if (q > 1 || q > 0.62 && random.nextFloat() < 0.3f) {
                        continue;
                    }
                    plan.leaf(bx, by, bz, state);
                }
            }
        }
    }

    private static void clearPlant(WorldGenLevel level, BlockPos.MutableBlockPos at) {
        BlockState above = level.getBlockState(at);
        if (above.isAir() || above.is(BlockTags.LOGS) || above.is(BlockTags.LEAVES) || !above.getFluidState().isEmpty() || above.isSolid()) {
            return;
        }
        level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
        if (above.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && level.getBlockState(at.move(Direction.UP)).is(above.getBlock())) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
        }
    }

    private static final class Plan {
        private final Long2ObjectOpenHashMap<BlockState> logs = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<BlockState> leaves = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet buried = new LongOpenHashSet();
        private final int minX;
        private final int maxX;
        private final int minZ;
        private final int maxZ;
        private final int minY;
        private final int maxY;

        Plan(WorldGenLevel level, BlockPos origin) {
            int chunkX = origin.getX() >> 4;
            int chunkZ = origin.getZ() >> 4;
            this.minX = (chunkX - 1) << 4;
            this.maxX = ((chunkX + 2) << 4) - 1;
            this.minZ = (chunkZ - 1) << 4;
            this.maxZ = ((chunkZ + 2) << 4) - 1;
            this.minY = level.getMinBuildHeight();
            this.maxY = level.getMaxBuildHeight() - 1;
        }

        private boolean inside(int x, int y, int z) {
            return x >= this.minX && x <= this.maxX && z >= this.minZ && z <= this.maxZ && y >= this.minY && y <= this.maxY;
        }

        void log(int x, int y, int z, BlockState state, boolean sunk) {
            if (!inside(x, y, z)) {
                return;
            }
            long key = BlockPos.asLong(x, y, z);
            if (!this.logs.containsKey(key)) {
                this.logs.put(key, state);
                if (sunk) {
                    this.buried.add(key);
                }
            }
            this.leaves.remove(key);
        }

        void leaf(int x, int y, int z, BlockState state) {
            if (!inside(x, y, z)) {
                return;
            }
            long key = BlockPos.asLong(x, y, z);
            if (!this.logs.containsKey(key)) {
                this.leaves.put(key, state);
            }
        }

        void write(WorldGenLevel level) {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            LongOpenHashSet placed = new LongOpenHashSet();
            for (Long2ObjectMap.Entry<BlockState> entry : this.logs.long2ObjectEntrySet()) {
                long key = entry.getLongKey();
                BlockState current = level.getBlockState(at.set(key));
                boolean ground = ground(current);
                boolean fits = this.buried.contains(key) ? ground
                        : ground || open(current) || current.is(BlockTags.LEAVES) || current.is(Blocks.WATER) || current.is(Blocks.SNOW);
                if (fits) {
                    level.setBlock(at, entry.getValue(), 2);
                    placed.add(key);
                    if (ground) {
                        clearPlant(level, at.move(Direction.UP));
                    }
                }
            }
            LongOpenHashSet free = new LongOpenHashSet();
            LongIterator keys = this.leaves.keySet().iterator();
            while (keys.hasNext()) {
                long key = keys.nextLong();
                if (open(level.getBlockState(at.set(key)))) {
                    free.add(key);
                }
            }
            Long2IntOpenHashMap distance = new Long2IntOpenHashMap();
            distance.defaultReturnValue(Integer.MAX_VALUE);
            LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
            for (long key : placed) {
                distance.put(key, 0);
                queue.enqueue(key);
            }
            while (!queue.isEmpty()) {
                long key = queue.dequeueLong();
                int next = distance.get(key) + 1;
                if (next > LEAF_REACH) {
                    continue;
                }
                for (Direction direction : Direction.values()) {
                    long other = BlockPos.offset(key, direction);
                    if (free.contains(other) && distance.get(other) > next) {
                        distance.put(other, next);
                        queue.enqueue(other);
                    }
                }
            }
            LongIterator written = free.iterator();
            while (written.hasNext()) {
                long key = written.nextLong();
                int d = distance.get(key);
                if (d <= LEAF_REACH) {
                    level.setBlock(at.set(key), this.leaves.get(key).setValue(LeavesBlock.DISTANCE, d), 2);
                }
            }
        }
    }
}

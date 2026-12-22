package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

import javax.annotation.Nullable;

public final class DeadTreeFeature extends Feature<DeadTreeFeature.Config> {
    public record Config(BlockStateProvider log, IntProvider height, float branches, float lean, float gnarled, boolean roots, int water)
            implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockStateProvider.CODEC.fieldOf("log").forGetter(Config::log),
                IntProvider.codec(1, 16).fieldOf("height").forGetter(Config::height),
                Codec.floatRange(0, 1).fieldOf("branches").forGetter(Config::branches),
                Codec.floatRange(0, 1).optionalFieldOf("lean", 0.35f).forGetter(Config::lean),
                Codec.floatRange(0, 1).optionalFieldOf("gnarled", 0f).forGetter(Config::gnarled),
                Codec.BOOL.optionalFieldOf("roots", false).forGetter(Config::roots),
                Codec.intRange(0, 6).optionalFieldOf("water", 0).forGetter(Config::water)
        ).apply(instance, Config::new));
    }

    private static final int SEARCH_DOWN = 12;
    private static final int LIMBS_APART = 2;
    private static final double TAU = Math.PI * 2;
    private static final double GOLDEN = 2.399963;

    public DeadTreeFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        BlockPos base = ground(level, context.origin(), config.water());
        if (base == null) {
            return false;
        }
        int deep = 0;
        while (level.getBlockState(base.above(deep)).is(Blocks.WATER)) {
            deep++;
        }
        int dry = config.height().sample(random);
        for (int up = deep; up <= deep + dry; up++) {
            if (!WildBlocks.free(level.getBlockState(base.above(up)))) {
                return false;
            }
        }
        BlockState log = config.log().getState(random, base);
        BlockState bark = WildBlocks.bark(log);
        if (dry >= 3 && random.nextFloat() < config.gnarled()) {
            gnarled(level, random, base, log, bark, deep, dry);
        } else {
            snag(level, random, config, base, log, bark, deep, dry);
        }
        if (config.roots()) {
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                if (random.nextInt(3) == 0) {
                    BlockPos root = base.relative(direction);
                    if (WildBlocks.free(level.getBlockState(root)) && level.getBlockState(root.below()).isFaceSturdy(level, root.below(), Direction.UP)) {
                        WildBlocks.put(level, root, bark, direction.getAxis());
                    }
                }
            }
        }
        return true;
    }

    @Nullable
    private static BlockPos ground(WorldGenLevel level, BlockPos origin, int water) {
        BlockPos.MutableBlockPos at = origin.mutable();
        int deep = 0;
        while (deep <= water && level.getBlockState(at).is(Blocks.WATER)) {
            at.move(Direction.UP);
            deep++;
        }
        if (deep > water) {
            return null;
        }
        at.set(origin);
        for (int i = 0; i < SEARCH_DOWN; i++) {
            BlockState below = level.getBlockState(at.below());
            if (!WildBlocks.free(below)) {
                return below.getFluidState().isEmpty() && below.isFaceSturdy(level, at.below(), Direction.UP) && (deep > 0 || WildBlocks.free(level.getBlockState(at))) ? at.immutable() : null;
            }
            at.move(Direction.DOWN);
        }
        return null;
    }

    private static void snag(WorldGenLevel level, RandomSource random, Config config, BlockPos base, BlockState log, BlockState bark, int deep, int dry) {
        int height = deep + dry;
        boolean leans = random.nextFloat() < config.lean() && dry >= 4;
        Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        int bend = leans ? deep + Math.min(dry - 2, Mth.ceil(dry * (0.5 + 0.3 * random.nextDouble()))) : height;
        BlockPos.MutableBlockPos at = base.mutable();
        int last = Integer.MIN_VALUE / 2;
        for (int up = 0; up < height; up++) {
            boolean top = up + 1 == height;
            WildBlocks.put(level, at, top || up == bend ? bark : log, Direction.Axis.Y);
            if (up == bend) {
                at.move(side);
                if (!WildBlocks.free(level.getBlockState(at))) {
                    return;
                }
                WildBlocks.put(level, at, bark, Direction.Axis.Y);
                last = up;
            } else if (!top && up >= deep + Math.max(1, dry * 2 / 5) && up - last >= LIMBS_APART && random.nextFloat() < config.branches() * 1.2f) {
                side = random.nextInt(3) == 0 ? side.getClockWise() : side.getOpposite();
                BlockPos stub = at.relative(side);
                if (WildBlocks.free(level.getBlockState(stub))) {
                    WildBlocks.put(level, stub, bark, side.getAxis());
                    if (random.nextInt(4) == 0 && WildBlocks.free(level.getBlockState(stub.above()))) {
                        WildBlocks.put(level, stub.above(), bark, Direction.Axis.Y);
                    }
                }
                last = up;
            }
            at.move(Direction.UP);
        }
    }

    private static void gnarled(WorldGenLevel level, RandomSource random, BlockPos base, BlockState log, BlockState bark, int deep, int dry) {
        double angle = random.nextDouble() * TAU;
        double drift = 0.6 + 0.16 * dry * random.nextDouble();
        double x = base.getX() + 0.5;
        double z = base.getZ() + 0.5;
        int height = deep + dry;
        BlockPos.MutableBlockPos at = base.mutable();
        double[] xs = new double[height];
        double[] zs = new double[height];
        for (int up = 0; up < height; up++) {
            double t = Math.max(0, up - deep) / (double) dry;
            xs[up] = x + Math.cos(angle) * drift * t * t;
            zs[up] = z + Math.sin(angle) * drift * t * t;
            if (!walk(level, at, xs[up], base.getY() + up, zs[up], up + 2 < height && up > 0 ? log : bark, bark)) {
                return;
            }
        }
        int limbs = 2 + Math.min(3, dry / 3) + random.nextInt(2);
        double turn = angle + Math.PI * (0.7 + 0.6 * random.nextDouble());
        for (int i = 0; i < limbs; i++) {
            int up = height - 1 - (int) Math.round((double) i / limbs * dry * 0.55);
            double length = Math.min(5, 1.6 + dry * 0.24 + 0.5 * i) * (0.75 + 0.5 * random.nextDouble());
            limb(level, random, xs[up], base.getY() + up, zs[up], turn, length, bark);
            turn += GOLDEN + 0.6 * (random.nextDouble() - 0.5);
        }
    }

    private static void limb(WorldGenLevel level, RandomSource random, double x, double y, double z, double angle, double length, BlockState bark) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        double rise = 0.25 + 0.3 * random.nextDouble();
        double curl = (0.5 + 0.7 * random.nextDouble()) / length;
        int twig = length > 3 ? 2 + random.nextInt(2) : 99;
        int steps = Mth.ceil(length);
        for (int i = 1; i <= steps; i++) {
            double far = Math.min(i, length);
            double bx = x + Math.cos(angle) * far;
            double bz = z + Math.sin(angle) * far;
            double by = y + rise * far + curl * far * far * 0.5;
            if (!walk(level, at, bx, by, bz, bark, bark)) {
                return;
            }
            if (i == twig) {
                double aside = angle + (random.nextBoolean() ? 1.1 : -1.1);
                BlockPos.MutableBlockPos off = at.mutable();
                walk(level, off, at.getX() + 0.5 + Math.cos(aside), at.getY() + 0.9 * random.nextDouble() + 0.3, at.getZ() + 0.5 + Math.sin(aside), bark, bark);
            }
        }
    }

    private static boolean walk(WorldGenLevel level, BlockPos.MutableBlockPos at, double x, double y, double z, BlockState upright, BlockState bark) {
        int tx = Mth.floor(x);
        int ty = Mth.floor(y);
        int tz = Mth.floor(z);
        if (at.getX() == tx && at.getY() == ty && at.getZ() == tz) {
            return level.getBlockState(at).is(bark.getBlock()) || level.getBlockState(at).is(upright.getBlock()) || step(level, at, upright, Direction.Axis.Y);
        }
        while (at.getX() != tx || at.getY() != ty || at.getZ() != tz) {
            int dx = tx - at.getX();
            int dy = ty - at.getY();
            int dz = tz - at.getZ();
            Direction.Axis axis;
            if (dx != 0 && Math.abs(dx) >= Math.abs(dz)) {
                at.move(Mth.sign(dx), 0, 0);
                axis = Direction.Axis.X;
            } else if (dz != 0) {
                at.move(0, 0, Mth.sign(dz));
                axis = Direction.Axis.Z;
            } else {
                at.move(0, Mth.sign(dy), 0);
                axis = Direction.Axis.Y;
            }
            if (!step(level, at, axis == Direction.Axis.Y ? upright : bark, axis)) {
                return false;
            }
        }
        return true;
    }

    private static boolean step(WorldGenLevel level, BlockPos.MutableBlockPos at, BlockState wood, Direction.Axis axis) {
        BlockState state = level.getBlockState(at);
        if (state.is(wood.getBlock())) {
            return true;
        }
        if (!WildBlocks.free(state) && !state.is(Blocks.WATER)) {
            return false;
        }
        WildBlocks.put(level, at, wood, axis);
        return true;
    }
}

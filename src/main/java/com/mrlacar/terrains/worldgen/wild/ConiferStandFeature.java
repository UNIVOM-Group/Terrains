package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

public final class ConiferStandFeature extends Feature<ConiferStandFeature.Config> {
    public record Config(BlockStateProvider trunk, BlockStateProvider leaves, BlockStateProvider snag, BlockStateProvider foot, HolderSet<Block> ground,
                         IntProvider count, IntProvider height, int spread, int spacing, float dead, int fallen, float litter) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockStateProvider.CODEC.fieldOf("trunk").forGetter(Config::trunk),
                BlockStateProvider.CODEC.fieldOf("leaves").forGetter(Config::leaves),
                BlockStateProvider.CODEC.fieldOf("snag").forGetter(Config::snag),
                BlockStateProvider.CODEC.fieldOf("foot").forGetter(Config::foot),
                RegistryCodecs.homogeneousList(Registries.BLOCK).fieldOf("ground").forGetter(Config::ground),
                IntProvider.codec(1, 24).fieldOf("count").forGetter(Config::count),
                IntProvider.codec(4, 24).fieldOf("height").forGetter(Config::height),
                Codec.intRange(1, 11).fieldOf("spread").forGetter(Config::spread),
                Codec.intRange(2, 8).fieldOf("spacing").forGetter(Config::spacing),
                Codec.floatRange(0, 1).fieldOf("dead").forGetter(Config::dead),
                Codec.intRange(0, 6).optionalFieldOf("fallen", 0).forGetter(Config::fallen),
                Codec.floatRange(0, 1).optionalFieldOf("litter", 0f).forGetter(Config::litter)
        ).apply(instance, Config::new));
    }

    private static final int SHORTEST = 4;
    private static final double TAU = Math.PI * 2;

    public ConiferStandFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        Config config = context.config();
        BlockPos origin = context.origin();
        int count = config.count().sample(random);
        int[] xs = new int[count];
        int[] zs = new int[count];
        int placed = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int attempt = 0; attempt < count * 4 && placed < count; attempt++) {
            double far = attempt == 0 ? 0 : Math.sqrt(random.nextDouble());
            double angle = random.nextDouble() * TAU;
            int x = origin.getX() + Mth.floor(Math.cos(angle) * far * config.spread() + 0.5);
            int z = origin.getZ() + Mth.floor(Math.sin(angle) * far * config.spread() + 0.5);
            if (near(xs, zs, placed, x, z, config.spacing())) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (!level.getBlockState(at.set(x, y - 1, z)).is(config.ground()) || crowded(level, at, x, y + 2, z, config.spacing() - 1)) {
                continue;
            }
            int height = Math.max(SHORTEST, Mth.floor(config.height().sample(random) * (1 - 0.4 * far * far) + 0.5));
            if (!clear(level, at, x, y, z, height)) {
                continue;
            }
            if (random.nextFloat() < config.dead()) {
                snag(level, random, config, at, x, y, z, height);
            } else {
                conifer(level, random, config, at, x, y, z, height);
            }
            xs[placed] = x;
            zs[placed++] = z;
        }
        if (placed == 0) {
            return false;
        }
        int fallen = config.fallen() == 0 ? 0 : random.nextInt(config.fallen() + 1);
        Direction wind = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        for (int i = 0; i < fallen; i++) {
            int x = origin.getX() + random.nextInt(2 * config.spread() + 1) - config.spread();
            int z = origin.getZ() + random.nextInt(2 * config.spread() + 1) - config.spread();
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            int length = 3 + random.nextInt(6);
            BlockPos start = new BlockPos(x, y, z);
            if (level.getBlockState(start.below()).is(config.ground()) && FallenLogFeature.fits(level, start, wind, length)) {
                for (int k = 0; k < length; k++) {
                    at.set(start).move(wind, k);
                    WildBlocks.put(level, at, config.snag().getState(random, at), wind.getAxis());
                }
            }
        }
        return true;
    }

    private static boolean near(int[] xs, int[] zs, int count, int x, int z, int spacing) {
        for (int i = 0; i < count; i++) {
            int dx = xs[i] - x;
            int dz = zs[i] - z;
            if (dx * dx + dz * dz < spacing * spacing) {
                return true;
            }
        }
        return false;
    }

    private static boolean crowded(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int y, int z, int reach) {
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (dx * dx + dz * dz <= reach * reach && level.getBlockState(at.set(x + dx, y, z + dz)).is(BlockTags.LOGS)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean clear(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int y, int z, int height) {
        for (int up = 0; up < height; up++) {
            BlockState state = level.getBlockState(at.set(x, y + up, z));
            if (!WildBlocks.free(state) && !state.is(BlockTags.LEAVES)) {
                return false;
            }
        }
        return true;
    }

    private static void snag(WorldGenLevel level, RandomSource random, Config config, BlockPos.MutableBlockPos at, int x, int y, int z, int height) {
        int foot = 1 + random.nextInt(Math.max(1, height / 4));
        for (int up = 0; up < height; up++) {
            at.set(x, y + up, z);
            WildBlocks.put(level, at, (up < foot ? config.foot() : config.snag()).getState(random, at), Direction.Axis.Y);
        }
        int stubs = random.nextInt(height < 7 ? 2 : 3);
        Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        int up = height - 2 - random.nextInt(2);
        for (int i = 0; i < stubs && up > height * 2 / 5 && up > foot; i++) {
            at.set(x, y + up, z).move(side);
            if (WildBlocks.free(level.getBlockState(at))) {
                WildBlocks.put(level, at, config.snag().getState(random, at), side.getAxis());
            }
            side = random.nextInt(3) == 0 ? side.getClockWise() : side.getOpposite();
            up -= 2 + random.nextInt(2);
        }
    }

    private static void conifer(WorldGenLevel level, RandomSource random, Config config, BlockPos.MutableBlockPos at, int x, int y, int z, int height) {
        int tip = height + 1;
        int bare = Math.max(1, Mth.floor(height * (0.16 + 0.16 * random.nextDouble())));
        double widest = Mth.clamp(height * 0.18, 1.7, 3.1) * (0.88 + 0.24 * random.nextDouble());
        int tier = height < 9 ? 2 : 3;
        int crown = tip - bare;
        for (int up = tip; up > bare; up--) {
            int down = tip - up;
            double radius = down < 2 ? 0 : Math.max(0.8, (0.9 + (widest - 0.9) * Math.pow((double) down / crown, 0.8)) * tierShare(tier, (down - 2) % tier));
            int reach = Mth.floor(radius + 0.3);
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    double far = Math.sqrt(dx * dx + dz * dz);
                    if (far > radius + 0.3 || far > Math.max(1, radius - 0.6) && random.nextInt(6) == 0) {
                        continue;
                    }
                    if (!open(level.getBlockState(at.set(x + dx, y + up, z + dz)))) {
                        continue;
                    }
                    int distance = Math.abs(dx) + Math.abs(dz) + Math.max(0, up - height + 1);
                    if (distance > 0 && distance < LeavesBlock.DECAY_DISTANCE) {
                        WildBlocks.clearPlant(level, at);
                        level.setBlock(at, config.leaves().getState(random, at).setValue(LeavesBlock.DISTANCE, distance), 2);
                    }
                }
            }
        }
        for (int up = 0; up < height; up++) {
            at.set(x, y + up, z);
            WildBlocks.put(level, at, config.trunk().getState(random, at), Direction.Axis.Y);
        }
        if (config.litter() > 0) {
            litter(level, random, config, at, x, y, z);
        }
    }

    private static double tierShare(int tier, int step) {
        if (step == tier - 1) {
            return 1;
        }
        return tier == 2 ? 0.55 : step == 0 ? 0.45 : 0.75;
    }

    private static boolean open(BlockState state) {
        return state.isAir() || state.is(BlockTags.REPLACEABLE_BY_TREES) && state.getFluidState().isEmpty() && !state.is(BlockTags.LEAVES);
    }

    private static void litter(WorldGenLevel level, RandomSource random, Config config, BlockPos.MutableBlockPos at, int x, int y, int z) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int far = dx * dx + dz * dz;
                if (far > 5 || random.nextFloat() >= config.litter() * (far > 2 ? 0.5f : 1f)) {
                    continue;
                }
                for (int up = 1; up >= -2; up--) {
                    BlockState state = level.getBlockState(at.set(x + dx, y + up, z + dz));
                    if (state.is(Blocks.GRASS_BLOCK)) {
                        level.setBlock(at, Blocks.PODZOL.defaultBlockState(), 2);
                    }
                    if (!WildBlocks.free(state)) {
                        break;
                    }
                }
            }
        }
    }
}

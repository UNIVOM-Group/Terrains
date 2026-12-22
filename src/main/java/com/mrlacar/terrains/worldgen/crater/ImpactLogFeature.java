package com.mrlacar.terrains.worldgen.crater;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.caves.CaveColumn;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public final class ImpactLogFeature extends Feature<NoneFeatureConfiguration> {
    static final double SPREAD = 0.3;
    static final double STUMP_ONLY = 0.15;
    static final double TALL_STUMP = 0.4;
    static final double REACH = 13.5;
    static final double FOREST = 1.0;
    static final double OPEN_WOODS = 0.45;
    static final double SWAMP = 0.6;
    static final double OPEN = 0.12;
    static final double CHARRED_NEAR = 1.3;
    static final double CHARRED_FAR = 0.5;
    private static final BlockState CHARRED = GroundBlocks.CHARRED_LOG;

    public ImpactLogFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    private enum Wood {
        OAK(Blocks.OAK_LOG, 4, 4),
        BIRCH(Blocks.BIRCH_LOG, 5, 4),
        SPRUCE(Blocks.SPRUCE_LOG, 6, 5),
        JUNGLE(Blocks.JUNGLE_LOG, 6, 6),
        ACACIA(Blocks.ACACIA_LOG, 4, 3),
        DARK_OAK(Blocks.DARK_OAK_LOG, 5, 4),
        CHERRY(Blocks.CHERRY_LOG, 4, 3),
        MANGROVE(Blocks.MANGROVE_LOG, 4, 4);

        private final Block log;
        private final int min;
        private final int more;

        Wood(Block log, int min, int more) {
            this.log = log;
            this.min = min;
            this.more = more;
        }
    }

    public static ResourceKey<Biome> underlying(RandomState state, BlockPos pos) {
        Climate.TargetPoint target = state.sampler().sample(QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()), QuartPos.fromBlock(pos.getZ()));
        return CaveColumn.surfaces().findValue(new Climate.TargetPoint(target.temperature(), target.humidity(), target.continentalness(), target.erosion(), 0L,
                Climate.quantizeCoord(CaveColumn.UNDERLYING_WEIRDNESS)));
    }

    private static Wood wood(String path) {
        if (path.contains("dark_forest")) {
            return Wood.DARK_OAK;
        }
        if (path.contains("birch")) {
            return Wood.BIRCH;
        }
        if (path.contains("cherry")) {
            return Wood.CHERRY;
        }
        if (path.contains("mangrove")) {
            return Wood.MANGROVE;
        }
        if (path.contains("jungle")) {
            return Wood.JUNGLE;
        }
        if (path.contains("savanna") || path.contains("acacia")) {
            return Wood.ACACIA;
        }
        if (path.contains("taiga") || path.contains("spruce") || path.contains("grove") || path.contains("snowy")) {
            return Wood.SPRUCE;
        }
        return Wood.OAK;
    }

    public static double density(String path) {
        if (path.contains("sparse") || path.contains("savanna") || path.contains("wooded") || path.contains("windswept")) {
            return OPEN_WOODS;
        }
        if (path.contains("swamp")) {
            return SWAMP;
        }
        if (path.contains("forest") || path.contains("taiga") || path.contains("jungle") || path.contains("grove")) {
            return FOREST;
        }
        return OPEN;
    }

    static boolean free(BlockState state) {
        return state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    static boolean ground(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(GroundBlocks.LOOSE);
    }

    private static int surface(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int y, int z) {
        for (int k = y + 2; k >= y - 2; k--) {
            if (free(level.getBlockState(at.set(x, k, z))) && ground(level.getBlockState(at.set(x, k - 1, z)))) {
                return k;
            }
        }
        return Integer.MIN_VALUE;
    }

    private void lay(WorldGenLevel level, BlockPos.MutableBlockPos at, BlockState state) {
        BlockState above = level.getBlockState(at.above());
        if (above.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && above.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            setBlock(level, at.above(), Blocks.AIR.defaultBlockState());
        }
        setBlock(level, at, state);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        BlockPos origin = context.origin();
        RandomState randomState = RandomStateSource.of(level);
        CraterField field = CraterField.find(randomState);
        if (field == null || field.noise() == null) {
            return false;
        }
        Crater crater = field.craterAt(origin.getX(), origin.getZ());
        if (crater == null) {
            return false;
        }
        String under = underlying(randomState, origin).location().getPath();
        if (random.nextDouble() >= density(under)) {
            return false;
        }
        if (!ground(level.getBlockState(origin.below())) || !free(level.getBlockState(origin))) {
            return false;
        }
        Wood wood = wood(under);
        double angle = Math.atan2(origin.getZ() + 0.5 - crater.z(), origin.getX() + 0.5 - crater.x()) + (random.nextDouble() - 0.5) * 2 * SPREAD;
        double cx = Math.cos(angle);
        double cz = Math.sin(angle);
        Direction.Axis axis = Math.abs(cx) >= Math.abs(cz) ? Direction.Axis.X : Direction.Axis.Z;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int stump = random.nextDouble() < TALL_STUMP ? 2 : 1;
        for (int i = 0; i < stump; i++) {
            if (!free(level.getBlockState(at.setWithOffset(origin, 0, i, 0)))) {
                break;
            }
            lay(level, at, CHARRED.setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
        }
        if (random.nextDouble() < STUMP_ONLY) {
            return true;
        }
        int length = wood.min + random.nextInt(wood.more);
        double far = (Math.hypot(origin.getX() - crater.x(), origin.getZ() - crater.z()) - crater.radius()) / (crater.outerReach() - crater.radius());
        int charred = Mth.ceil(length * Mth.lerp(Mth.clamp(far, 0, 1), CHARRED_NEAR, CHARRED_FAR));
        int y = origin.getY();
        int lastX = origin.getX();
        int lastZ = origin.getZ();
        int placed = 0;
        for (double s = 1.2 + random.nextDouble(); placed < length && s < REACH; s += 0.5) {
            int bx = Mth.floor(origin.getX() + 0.5 + cx * s);
            int bz = Mth.floor(origin.getZ() + 0.5 + cz * s);
            if (bx == lastX && bz == lastZ) {
                continue;
            }
            int top = surface(level, at, bx, y, bz);
            if (top == Integer.MIN_VALUE || Math.abs(top - y) > 1) {
                break;
            }
            y = top;
            BlockState log = placed < charred ? CHARRED.setValue(RotatedPillarBlock.AXIS, axis) : wood.log.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
            lay(level, at.set(bx, y, bz), log);
            lastX = bx;
            lastZ = bz;
            placed++;
        }
        return true;
    }
}

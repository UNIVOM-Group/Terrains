package com.mrlacar.terrains.worldgen.feature;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;

public final class SeaStackFeature extends Feature<SeaRockConfiguration> {
    private static final int SINK = 2;
    private static final double TAPER = 0.4;
    private static final double NOTCH = 0.6;

    public SeaStackFeature(Codec<SeaRockConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<SeaRockConfiguration> context) {
        WorldGenLevel level = context.level();
        RandomSource random = context.random();
        SeaRockConfiguration config = context.config();
        StrataConfiguration strata = StrataFeature.strata(config.strata());
        if (strata == null) {
            return false;
        }
        boolean warm = StrataFeature.warm(level, strata, context.origin().getX(), context.origin().getZ());
        BlockPos origin = context.origin();
        int sea = context.chunkGenerator().getSeaLevel();
        int floor = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, origin.getX(), origin.getZ());
        int depth = sea - floor;
        if (depth < config.minDepth() || depth > config.maxDepth()
                || !level.getBlockState(new BlockPos(origin.getX(), floor, origin.getZ())).is(Blocks.WATER)) {
            return false;
        }
        int top = sea - 1 + config.size().sample(random);
        double base = config.thickness().sample(random) + 0.3 + random.nextDouble() * 0.5;
        int bottom = floor - SINK;
        double phase = random.nextDouble() * Mth.TWO_PI;
        double lean = (random.nextDouble() - 0.5) * 0.08;
        double leanAngle = random.nextDouble() * Mth.TWO_PI;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean placed = false;
        for (int y = bottom; y <= top; y++) {
            double t = (double) (y - bottom) / Math.max(1, top - bottom);
            double r = base * (1.0 - TAPER * t) + 0.35 * Math.sin(y * 0.6 + phase);
            if (y >= sea - 2 && y <= sea + 1) {
                r -= NOTCH;
            }
            r = Math.max(r, 1.0);
            double cx = origin.getX() + 0.5 + Math.cos(leanAngle) * lean * (y - bottom);
            double cz = origin.getZ() + 0.5 + Math.sin(leanAngle) * lean * (y - bottom);
            int reach = Mth.ceil(r) + 2;
            for (int dz = -reach; dz <= reach; dz++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    int x = origin.getX() + dx;
                    int z = origin.getZ() + dz;
                    double ox = x + 0.5 - cx;
                    double oz = z + 0.5 - cz;
                    if (ox * ox + oz * oz > r * r) {
                        continue;
                    }
                    at.set(x, y, z);
                    BlockState old = level.getBlockState(at);
                    if (!SeaRockConfiguration.open(old)) {
                        continue;
                    }
                    SeaRockConfiguration.put(level, at, old, StrataFeature.rockAt(level.getSeed(), strata, at.getX(), y, at.getZ(), warm));
                    placed = true;
                }
            }
        }
        return placed;
    }
}

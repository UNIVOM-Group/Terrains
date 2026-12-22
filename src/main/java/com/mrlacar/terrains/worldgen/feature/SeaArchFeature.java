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

public final class SeaArchFeature extends Feature<SeaRockConfiguration> {
    private static final int HALF_WIDTH = 1;
    private static final int MAX_LEG = 16;

    public SeaArchFeature(Codec<SeaRockConfiguration> codec) {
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
        int depth = sea - level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, origin.getX(), origin.getZ());
        if (depth < config.minDepth() || depth > config.maxDepth()) {
            return false;
        }
        int outer = config.size().sample(random);
        int ring = Math.min(config.thickness().sample(random), outer - 2);
        double inner = outer - ring;
        double angle = random.nextDouble() * Math.PI;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        int base = sea - 1;
        int lowest = base;
        for (int side = -1; side <= 1; side += 2) {
            double leg = side * (outer - ring / 2.0);
            int fx = Mth.floor(origin.getX() + 0.5 + leg * cos);
            int fz = Mth.floor(origin.getZ() + 0.5 + leg * sin);
            int floor = level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, fx, fz);
            if (base - floor > MAX_LEG || !level.getBlockState(new BlockPos(fx, floor, fz)).is(Blocks.WATER) && floor < sea) {
                return false;
            }
            lowest = Math.min(lowest, floor);
        }
        int reach = outer + HALF_WIDTH + 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean placed = false;
        for (int y = lowest - 4; y <= base + outer; y++) {
            int dy = y - base;
            for (int dz = -reach; dz <= reach; dz++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    double u = (dx + 0.5) * cos + (dz + 0.5) * sin;
                    double w = -(dx + 0.5) * sin + (dz + 0.5) * cos;
                    if (Math.abs(w) > HALF_WIDTH + 0.5) {
                        continue;
                    }
                    double r = dy >= 0 ? Math.sqrt(u * u + (dy + 0.5) * (dy + 0.5)) : Math.abs(u);
                    if (r > outer + 0.5 || r < inner - 0.5) {
                        continue;
                    }
                    at.set(origin.getX() + dx, y, origin.getZ() + dz);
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

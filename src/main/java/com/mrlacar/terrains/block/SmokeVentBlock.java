package com.mrlacar.terrains.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

public final class SmokeVentBlock extends Block {
    static final int PUFFS = 3;
    static final double SPREAD = 0.6;
    static final double LIFT = 0.6;
    static final double RISE = 0.07;

    public SmokeVentBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!level.getBlockState(pos.above()).isAir()) {
            return;
        }
        for (int i = 0; i < PUFFS; i++) {
            double x = pos.getX() + 0.5 + (random.nextDouble() - 0.5) * SPREAD;
            double y = pos.getY() + 1.0 + random.nextDouble() * LIFT;
            double z = pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * SPREAD;
            level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true, x, y, z, 0.0, RISE, 0.0);
        }
    }
}

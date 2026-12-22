package com.mrlacar.terrains.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

public final class GeyserVentBlock extends Block {
    static final int PERIOD_MIN = 500;
    static final int PERIOD_SPREAD = 600;
    static final int ERUPTION = 160;
    static final int JETS = 24;
    static final int DROPS = 8;

    public GeyserVentBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!level.getBlockState(pos.above()).isAir()) {
            return;
        }
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 1.05;
        double z = pos.getZ() + 0.5;
        if (!erupting(level.getGameTime(), pos)) {
            if (random.nextInt(3) == 0) {
                level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y, z, 0.0, 0.04, 0.0);
            }
            return;
        }
        for (int i = 0; i < JETS; i++) {
            level.addAlwaysVisibleParticle(ParticleTypes.CLOUD, true, x + 0.12 * random.nextGaussian(), y + 0.6 * random.nextDouble(), z + 0.12 * random.nextGaussian(),
                    0.025 * random.nextGaussian(), 0.2 + 0.7 * random.nextDouble(), 0.025 * random.nextGaussian());
        }
        for (int i = 0; i < DROPS; i++) {
            level.addParticle(ParticleTypes.FALLING_WATER, x + 0.7 * random.nextGaussian(), y + 2 + 5 * random.nextDouble(), z + 0.7 * random.nextGaussian(), 0.0, 0.0, 0.0);
        }
        level.playLocalSound(x, y, z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.3f, 0.5f + 0.3f * random.nextFloat(), false);
    }

    static boolean erupting(long time, BlockPos pos) {
        long seed = Mth.getSeed(pos);
        int period = PERIOD_MIN + (int) Math.floorMod(seed >> 8, (long) PERIOD_SPREAD);
        return Math.floorMod(time + (seed & 0xFFFF), (long) period) < ERUPTION;
    }
}

package com.mrlacar.terrains.worldgen.volcano;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import com.mrlacar.terrains.worldgen.feature.TerrainsFeatures;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class SpringFilter extends PlacementFilter {
    public static final Codec<SpringFilter> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.FLOAT.fieldOf("from").forGetter(filter -> filter.from),
            Codec.FLOAT.fieldOf("to").forGetter(filter -> filter.to)
    ).apply(instance, SpringFilter::new));

    private final float from;
    private final float to;

    private SpringFilter(float from, float to) {
        this.from = from;
        this.to = to;
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        VolcanoField field = VolcanoField.find(RandomStateSource.of(context.getLevel()).getOrCreateNoise(VolcanoField.NOISE));
        NormalNoise noise = field == null ? null : field.noise();
        if (noise == null) {
            return false;
        }
        for (VolcanoMesa mesa : field.mesasTouching(new ChunkPos(pos))) {
            if (mesa.edge(noise, pos.getX(), pos.getZ()) > 0) {
                continue;
            }
            double value = mesa.warmth(noise, pos.getX(), pos.getZ());
            if (value >= this.from && value <= this.to) {
                return true;
            }
        }
        return false;
    }

    @Override
    public PlacementModifierType<?> type() {
        return TerrainsFeatures.SPRING_FILTER.get();
    }
}

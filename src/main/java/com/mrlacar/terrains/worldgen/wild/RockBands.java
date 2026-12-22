package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.mixin.SurfaceSystemInvoker;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public record RockBands(boolean badlands, List<BlockState> rocks, int thickness, boolean single) {
    public static final Codec<RockBands> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("badlands", false).forGetter(RockBands::badlands),
            BlockState.CODEC.listOf().optionalFieldOf("rocks", List.of()).forGetter(RockBands::rocks),
            Codec.intRange(1, 8).optionalFieldOf("thickness", 2).forGetter(RockBands::thickness),
            Codec.BOOL.optionalFieldOf("single", false).forGetter(RockBands::single)
    ).apply(instance, RockBands::new));

    @FunctionalInterface
    interface Rocks {
        BlockState at(int x, int y, int z);
    }

    Rocks open(WorldGenLevel level, BlockPos origin) {
        if (this.badlands) {
            SurfaceSystemInvoker system = (SurfaceSystemInvoker) RandomStateSource.of(level).surfaceSystem();
            return system::terrains$getBand;
        }
        if (this.rocks.isEmpty()) {
            return (x, y, z) -> Blocks.STONE.defaultBlockState();
        }
        int seed = HashCommon.mix((int) (level.getSeed() ^ level.getSeed() >>> 32));
        if (this.single) {
            BlockState rock = this.rocks.get(Math.floorMod(HashCommon.mix(seed ^ HashCommon.mix(origin.getX() * 31 + origin.getZ())), this.rocks.size()));
            return (x, y, z) -> rock;
        }
        return (x, y, z) -> this.rocks.get(Math.floorMod(HashCommon.mix(seed + Math.floorDiv(y, this.thickness)), this.rocks.size()));
    }
}

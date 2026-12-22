package com.mrlacar.terrains.mixin;

import com.mrlacar.terrains.worldgen.OpenSky;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Aquifer.NoiseBasedAquifer.class)
public abstract class NoiseBasedAquiferMixin implements OpenSky.Aquifer {
    @Unique
    private static final byte terrains$OPEN = 1;
    @Unique
    private static final byte terrains$MIXED = 2;
    @Unique
    private static final int terrains$PRESSURE_REACH = 6;

    @Shadow
    @Final
    protected Aquifer.FluidStatus[] aquiferCache;

    @Shadow
    @Final
    protected long[] aquiferLocationCache;

    @Shadow
    @Final
    private PositionalRandomFactory positionalRandomFactory;

    @Shadow
    @Final
    private Aquifer.FluidPicker globalFluidPicker;

    @Shadow
    protected boolean shouldScheduleFluidUpdate;

    @Shadow
    @Final
    protected int minGridX;

    @Shadow
    @Final
    protected int minGridY;

    @Shadow
    @Final
    protected int minGridZ;

    @Shadow
    @Final
    protected int gridSizeX;

    @Shadow
    @Final
    protected int gridSizeZ;

    @Unique
    private byte[] terrains$bands;

    @Shadow
    protected abstract int getIndex(int gridX, int gridY, int gridZ);

    @Shadow
    private Aquifer.FluidStatus getAquiferStatus(long location) {
        throw new AssertionError();
    }

    @Override
    public void terrains$openSky() {
        this.terrains$bands = new byte[this.aquiferCache.length / (this.gridSizeX * this.gridSizeZ)];
    }

    @Inject(method = "computeSubstance", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/Aquifer$FluidPicker;computeFluid(III)Lnet/minecraft/world/level/levelgen/Aquifer$FluidStatus;",
            ordinal = 0), cancellable = true, require = 0)
    private void terrains$openAir(DensityFunction.FunctionContext context, double density, CallbackInfoReturnable<BlockState> cir) {
        byte[] bands = this.terrains$bands;
        if (bands == null) {
            return;
        }
        int band = Math.floorDiv(context.blockY() + 1, 12) - this.minGridY;
        if (band < 1 || band >= bands.length - 1) {
            return;
        }
        byte kind = bands[band];
        if (kind == 0) {
            kind = this.terrains$classify(band);
            bands[band] = kind;
        }
        if (kind == terrains$OPEN) {
            this.shouldScheduleFluidUpdate = false;
            cir.setReturnValue(Blocks.AIR.defaultBlockState());
        }
    }

    @Unique
    private byte terrains$classify(int band) {
        int gridY = band + this.minGridY;
        int lowest = gridY * 12 - 1;
        int cornerX = (this.minGridX + 1) * 16;
        int cornerZ = (this.minGridZ + 1) * 16;
        for (int y = lowest; y < lowest + 12; y++) {
            if (!this.globalFluidPicker.computeFluid(cornerX, y, cornerZ).at(y).isAir()) {
                return terrains$MIXED;
            }
        }
        int limit = lowest - terrains$PRESSURE_REACH;
        for (int dy = -1; dy <= 1; dy++) {
            int y = gridY + dy;
            for (int dz = 0; dz < this.gridSizeZ; dz++) {
                int z = this.minGridZ + dz;
                for (int dx = 0; dx < this.gridSizeX; dx++) {
                    int x = this.minGridX + dx;
                    int index = this.getIndex(x, y, z);
                    long location = this.aquiferLocationCache[index];
                    if (location == Long.MAX_VALUE) {
                        RandomSource random = this.positionalRandomFactory.at(x, y, z);
                        location = BlockPos.asLong(x * 16 + random.nextInt(10), y * 12 + random.nextInt(9), z * 16 + random.nextInt(10));
                        this.aquiferLocationCache[index] = location;
                    }
                    if (((FluidStatusAccessor) (Object) this.getAquiferStatus(location)).terrains$level() > limit) {
                        return terrains$MIXED;
                    }
                }
            }
        }
        return terrains$OPEN;
    }
}

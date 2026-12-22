package com.mrlacar.terrains.worldgen.desert;

import com.mrlacar.terrains.worldgen.ColumnMemo;
import com.mrlacar.terrains.worldgen.TerrainShape;
import com.mrlacar.terrains.worldgen.caves.CaveColumn;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;

final class SitePoints {
    record Inputs(DensityFunction temperature, DensityFunction vegetation, DensityFunction continents, DensityFunction erosion,
                  DensityFunction ridges, DensityFunction flatness, DensityFunction base, DensityFunction volcano) {
        Inputs mapAll(DensityFunction.Visitor visitor) {
            return new Inputs(temperature.mapAll(visitor), vegetation.mapAll(visitor), continents.mapAll(visitor), erosion.mapAll(visitor),
                    ridges.mapAll(visitor), flatness.mapAll(visitor), base.mapAll(visitor), volcano.mapAll(visitor));
        }
    }

    private final Inputs functions;
    private final int slots;

    private SitePoints(Inputs functions, int slots) {
        this.functions = functions;
        this.slots = slots;
    }

    static SitePoints wire(Inputs inputs) {
        ColumnMemo wiring = new ColumnMemo();
        Inputs wired = inputs.mapAll(wiring);
        return new SitePoints(wired, wiring.slots());
    }

    ColumnMemo.Column point(double x, double z) {
        return new ColumnMemo.Column((int) Math.floor(x), (int) Math.floor(z), this.slots);
    }

    ResourceKey<Biome> biome(ColumnMemo.Column point) {
        Climate.TargetPoint target = Climate.target((float) this.functions.temperature().compute(point), (float) this.functions.vegetation().compute(point),
                (float) this.functions.continents().compute(point), (float) this.functions.erosion().compute(point), 0.0F,
                (float) this.functions.ridges().compute(point));
        return CaveColumn.surfaces().findValue(target);
    }

    double flatness(ColumnMemo.Column point) {
        return this.functions.flatness().compute(point);
    }

    double volcano(ColumnMemo.Column point) {
        return this.functions.volcano().compute(point);
    }

    double baseY(ColumnMemo.Column point) {
        return 128 * (1 + this.functions.base().compute(point));
    }

    int groundY(ColumnMemo.Column point) {
        return (int) Math.floor(TerrainShape.surfaceFor(baseY(point)));
    }
}

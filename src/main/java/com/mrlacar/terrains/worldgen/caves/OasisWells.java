package com.mrlacar.terrains.worldgen.caves;

import com.mrlacar.terrains.worldgen.desert.DesertField;
import com.mrlacar.terrains.worldgen.desert.Oasis;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public final class OasisWells {
    public static final double BIG_CLEAR = 1.08;
    private static final int WELL_REACH = 100;

    private final NormalNoise noise;
    @Nullable
    private volatile DesertField field;

    public OasisWells(NormalNoise noise) {
        this.noise = noise;
    }

    @Nullable
    private DesertField field() {
        DesertField known = field;
        if (known == null) {
            known = DesertField.find(noise);
            field = known;
        }
        return known;
    }

    public List<Oasis> in(int minX, int minZ, int maxX, int maxZ) {
        DesertField desert = field();
        if (desert == null) {
            return List.of();
        }
        List<Oasis> found = new ArrayList<>(1);
        for (int cz = Math.floorDiv(minZ - WELL_REACH, DesertField.OASIS_CELL); cz <= Math.floorDiv(maxZ + WELL_REACH, DesertField.OASIS_CELL); cz++) {
            for (int cx = Math.floorDiv(minX - WELL_REACH, DesertField.OASIS_CELL); cx <= Math.floorDiv(maxX + WELL_REACH, DesertField.OASIS_CELL); cx++) {
                Oasis oasis = desert.oasisInCell(cx, cz);
                if (oasis == null || !oasis.big || oasis.well == null) {
                    continue;
                }
                Oasis.Well well = oasis.well;
                if (well.x() >= minX && well.x() < maxX + 1 && well.z() >= minZ && well.z() < maxZ + 1) {
                    found.add(oasis);
                }
            }
        }
        return found;
    }

    public boolean underBig(double x, double z) {
        DesertField desert = field();
        if (desert == null) {
            return false;
        }
        int cellX = Math.floorDiv(Mth.floor(x), DesertField.OASIS_CELL);
        int cellZ = Math.floorDiv(Mth.floor(z), DesertField.OASIS_CELL);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                Oasis oasis = desert.oasisInCell(cellX + dx, cellZ + dz);
                if (oasis != null && oasis.big && oasis.rho(x, z) <= BIG_CLEAR) {
                    return true;
                }
            }
        }
        return false;
    }
}

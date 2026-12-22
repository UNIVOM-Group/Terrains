package com.mrlacar.terrains.worldgen.volcano;

import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.Arrays;

final class MesaPainter {
    private static final int MARGIN = 2;
    private static final int SIDE = 16 + 2 * MARGIN;
    private static final int[] STEPS = {1, -1, SIDE, -SIDE};
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int NONE = Integer.MIN_VALUE;
    private static final double CORRIDOR = 8;
    private static final double BANK_FROM = 1.9;
    private static final double BANK_SLOPE = 0.35;
    private static final int CURTAIN_DEPTH = 14;
    private static final int SEAL_BEHIND = 6;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState LIP = WATER.setValue(LiquidBlock.LEVEL, 1);
    private static final BlockState FALLING = WATER.setValue(LiquidBlock.LEVEL, 8);
    private static final BlockState BUBBLES = Blocks.BUBBLE_COLUMN.defaultBlockState().setValue(BubbleColumnBlock.DRAG_DOWN, true);
    private static final BlockState MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState TRAVERTINE = GroundBlocks.TRAVERTINE;
    private static final BlockState CALCITE = Blocks.CALCITE.defaultBlockState();
    private static final BlockState DRIPSTONE = Blocks.DRIPSTONE_BLOCK.defaultBlockState();
    private static final BlockState DIORITE = Blocks.DIORITE.defaultBlockState();
    private static final BlockState GRANITE = Blocks.GRANITE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final BlockState PACKED_MUD = Blocks.PACKED_MUD.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState SANDSTONE = Blocks.SMOOTH_SANDSTONE.defaultBlockState();
    private static final BlockState SULPHUR = Blocks.YELLOW_TERRACOTTA.defaultBlockState();
    private static final BlockState YELLOW = GroundBlocks.YELLOW_MAT;
    private static final BlockState ORANGE = GroundBlocks.ORANGE_MAT;
    private static final BlockState BROWN = GroundBlocks.BROWN_MAT;
    private static final BlockState GREEN = GroundBlocks.GREEN_MAT;
    private static final BlockState BLUE = Blocks.LIGHT_BLUE_TERRACOTTA.defaultBlockState();
    private static final BlockState DEEP = Blocks.CYAN_TERRACOTTA.defaultBlockState();
    private static final BlockState[] BANDS = {Blocks.TERRACOTTA.defaultBlockState(), TRAVERTINE, GRANITE, DRIPSTONE, Blocks.WHITE_TERRACOTTA.defaultBlockState(), TUFF,
            Blocks.ORANGE_TERRACOTTA.defaultBlockState(), ANDESITE};

    private final ChunkAccess access;
    private final VolcanoMesa mesa;
    private final NormalNoise noise;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final int minX;
    private final int minZ;

    private MesaPainter(ChunkAccess access, VolcanoMesa mesa, NormalNoise noise) {
        this.access = access;
        this.mesa = mesa;
        this.noise = noise;
        this.minX = access.getPos().getMinBlockX();
        this.minZ = access.getPos().getMinBlockZ();
    }

    static boolean paint(ChunkAccess access, VolcanoMesa mesa, VolcanoField field, NormalNoise noise) {
        MesaPainter painter = new MesaPainter(access, mesa, noise);
        MesaDetails details = mesa.details(field, noise);
        boolean painted = false;
        MesaLayout.Grand grand = mesa.layout(noise).grand();
        if (grand != null && painter.near(grand.x(), grand.z(), 2 * grand.radius())) {
            painter.grand(grand);
            painted = true;
        }
        for (MesaDetails.Curtain curtain : details.curtains()) {
            if (painter.near(curtain.x(), curtain.z(), curtain.length() + curtain.half())) {
                painter.curtain(curtain);
                painted = true;
            }
        }
        for (MesaDetails.Stream stream : details.streams()) {
            if (stream.path().within(painter.minX, painter.minZ, painter.minX + 15, painter.minZ + 15, CORRIDOR + 1)) {
                painter.stream(stream);
                painted = true;
            }
        }
        for (MesaDetails.Spot spot : details.spots()) {
            if (painter.near(spot.x(), spot.z(), 2.1 * spot.radius() + 3)) {
                painter.spot(spot);
                painted = true;
            }
        }
        return painted;
    }

    private boolean near(double x, double z, double reach) {
        double dx = x - Mth.clamp(x, this.minX, this.minX + 15);
        double dz = z - Mth.clamp(z, this.minZ, this.minZ + 15);
        return dx * dx + dz * dz <= reach * reach;
    }

    private double noise(double x, double y, double z, double scale) {
        return this.noise.getValue(x * scale, y, z * scale);
    }

    private int ground(int x, int z) {
        return this.access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
    }

    private BlockState at(int x, int y, int z) {
        return this.access.getBlockState(this.pos.set(x, y, z));
    }

    private void set(int x, int y, int z, BlockState state) {
        this.access.setBlockState(this.pos.set(x, y, z), state, false);
    }

    private boolean wet(int x, int y, int z) {
        return !at(x, y, z).getFluidState().isEmpty();
    }

    private int cut(int x, int z, int limit) {
        int ground = ground(x, z);
        if (ground <= limit) {
            return ground;
        }
        limit = held(x, z, limit, ground);
        for (int y = ground; y > limit; y--) {
            set(x, y, z, AIR);
        }
        BlockState top = at(x, limit, z);
        if (top.isAir() || !top.getFluidState().isEmpty()) {
            set(x, limit, z, TRAVERTINE);
        } else if (top.is(Blocks.DIRT)) {
            set(x, limit, z, GRASS);
        }
        return limit;
    }

    private int held(int x, int z, int limit, int ground) {
        for (int y = ground; y > limit; y--) {
            for (int[] side : SIDES) {
                int nx = x + side[0];
                int nz = z + side[1];
                if (nx >> 4 == this.minX >> 4 && nz >> 4 == this.minZ >> 4 && at(nx, y, nz).getFluidState().isSource()) {
                    return y;
                }
            }
        }
        return limit;
    }

    private void seal(int x, int z, int level) {
        for (int y = level; y > level - SEAL_BEHIND; y--) {
            BlockState old = at(x, y, z);
            if (old.isAir()) {
                set(x, y, z, TRAVERTINE);
            }
        }
    }

    private void fill(int x, int z, int top, BlockState state) {
        for (int y = ground(x, z) + 1; y <= top; y++) {
            set(x, y, z, state);
        }
    }

    private void cover(int x, int z, BlockState state) {
        int ground = ground(x, z);
        if (wet(x, ground + 1, z)) {
            return;
        }
        BlockState old = at(x, ground, z);
        if (!old.isAir() && old.getFluidState().isEmpty()) {
            set(x, ground, z, state);
        }
    }

    private void basin(int x, int z, int level, int depth, BlockState bed, BlockState fluid) {
        HotSpringFeature.basin(this.access, this.pos, x, z, level, depth, bed, fluid);
    }

    private void rim(int x, int z, int level, BlockState wall) {
        HotSpringFeature.rim(this.access, this.pos, x, z, level, 1, wall);
        cut(x, z, level);
        cover(x, z, wall);
    }

    private void grand(MesaLayout.Grand grand) {
        int level = this.mesa.level();
        for (int z = this.minZ; z < this.minZ + 16; z++) {
            for (int x = this.minX; x < this.minX + 16; x++) {
                double q = grand.share(this.noise, x, z);
                if (q > 1.9) {
                    continue;
                }
                double speckle = noise(x, 5400.0, z, 6.0);
                if (q < 1) {
                    boolean vent = q < 0.3 && speckle > 0.42;
                    int depth = q < 0.4 ? 6 : q < 0.55 ? 4 : q < 0.72 ? 3 : q < 0.87 ? 2 : 1;
                    double tone = q + 0.05 * speckle;
                    BlockState bed = vent ? MAGMA : tone < 0.4 ? DEEP : tone < 0.56 ? BLUE : tone < 0.72 ? GREEN : tone < 0.87 ? YELLOW : ORANGE;
                    basin(x, z, level, depth, bed, vent ? BUBBLES : WATER);
                    continue;
                }
                boolean shore = false;
                for (int[] side : SIDES) {
                    shore |= grand.share(this.noise, x + side[0], z + side[1]) < 1;
                }
                if (shore) {
                    rim(x, z, level, speckle > 0.3 ? YELLOW : ORANGE);
                    continue;
                }
                if (q < 1.25) {
                    cut(x, z, level + 1);
                }
                BlockState mineral = streak(grand.x(), grand.z(), grand.radius(), x, z, q, 0.16, 0.42, speckle);
                if (mineral == null && q < 1.45 + 0.2 * speckle) {
                    double patch = noise(x, 6250.0, z, 3.2);
                    mineral = patch > 0.12 ? TRAVERTINE : patch > -0.12 ? CALCITE : patch > -0.3 ? DIORITE : null;
                }
                if (mineral != null) {
                    cover(x, z, mineral);
                }
            }
        }
    }

    private BlockState streak(double cx, double cz, double radius, int x, int z, double q, double shortest, double longest, double speckle) {
        double angle = Math.atan2(z - cz, x - cx);
        double around = 6.2 * Math.max(radius, 4);
        double finger = this.noise.getValue(Math.cos(angle) * around + cx, 6200.0, Math.sin(angle) * around + cz);
        double length = shortest + longest * Mth.clamp(0.5 + 1.1 * finger, 0, 1);
        double t = (q - 1) / length + 0.12 * speckle;
        if (t > 1) {
            return null;
        }
        return t < 0.2 ? speckle > 0.25 ? YELLOW : ORANGE : t < 0.5 ? speckle < -0.2 ? BROWN : ORANGE : t < 0.78 ? speckle > 0 ? BROWN : ORANGE : BROWN;
    }

    private void stream(MesaDetails.Stream stream) {
        MesaLayout.Brook path = stream.path();
        int[] nearest = new int[SIDE * SIDE];
        double[] away = new double[SIDE * SIDE];
        Arrays.fill(away, Double.MAX_VALUE);
        int x0 = this.minX - MARGIN;
        int z0 = this.minZ - MARGIN;
        for (int i = 0; i < path.count; i++) {
            int fromI = Math.max(0, Mth.floor(path.x[i] - CORRIDOR) - x0);
            int toI = Math.min(SIDE - 1, Mth.ceil(path.x[i] + CORRIDOR) - x0);
            int fromJ = Math.max(0, Mth.floor(path.z[i] - CORRIDOR) - z0);
            int toJ = Math.min(SIDE - 1, Mth.ceil(path.z[i] + CORRIDOR) - z0);
            for (int j = fromJ; j <= toJ; j++) {
                for (int k = fromI; k <= toI; k++) {
                    double dx = x0 + k - path.x[i];
                    double dz = z0 + j - path.z[i];
                    double d = dx * dx + dz * dz;
                    int c = j * SIDE + k;
                    if (d < away[c]) {
                        away[c] = d;
                        nearest[c] = i;
                    }
                }
            }
        }
        int[] water = new int[SIDE * SIDE];
        int[] depth = new int[SIDE * SIDE];
        Arrays.fill(water, NONE);
        for (int c = 0; c < water.length; c++) {
            if (away[c] <= CORRIDOR * CORRIDOR) {
                fill(stream, nearest[c], Math.sqrt(away[c]), x0 + c % SIDE, z0 + c / SIDE, c, water, depth);
            }
        }
        for (int j = MARGIN; j < SIDE - MARGIN; j++) {
            for (int k = MARGIN; k < SIDE - MARGIN; k++) {
                int c = j * SIDE + k;
                if (away[c] <= CORRIDOR * CORRIDOR) {
                    int need = NONE;
                    for (int step : STEPS) {
                        need = Math.max(need, water[c + step]);
                    }
                    channel(stream, nearest[c], Math.sqrt(away[c]), x0 + k, z0 + j, water[c], depth[c], need);
                    for (int step : STEPS) {
                        int beside = water[c + step];
                        if (beside != NONE && beside < (water[c] == NONE ? need : water[c] - depth[c])) {
                            seal(x0 + k, z0 + j, beside);
                        }
                    }
                }
            }
        }
    }

    private void fill(MesaDetails.Stream stream, int i, double d, int x, int z, int c, int[] water, int[] depth) {
        if (d <= 1.05 + 0.3 * noise(i, 6500.0, stream.path().x[0], 4.0)) {
            water[c] = stream.levels()[i];
            depth[c] = 1;
        }
        for (int k = 0; k < stream.falls().size(); k++) {
            MesaDetails.Fall fall = stream.falls().get(k);
            boolean inside = i >= fall.index() && (k + 1 == stream.falls().size() || i < stream.falls().get(k + 1).index());
            double off = Math.hypot(x - fall.x(), z - fall.z());
            if (inside && off <= fall.radius()) {
                water[c] = fall.low();
                depth[c] = off < 0.6 * fall.radius() ? 3 : 2;
            }
        }
        int end = stream.end();
        double pond = Math.hypot(x - stream.path().x[end], z - stream.path().z[end]);
        if (pond <= MesaDetails.POND && stream.levels()[i] == stream.levels()[end]) {
            water[c] = stream.levels()[end];
            depth[c] = pond < 2.4 ? 3 : 2;
        }
    }

    private void channel(MesaDetails.Stream stream, int i, double d, int x, int z, int water, int depth, int need) {
        double edge = stream.path().edge[i];
        double speckle = noise(x, 6600.0, z, 5.0);
        if (water != NONE) {
            if (need <= water && wet(x, water, z)) {
                return;
            }
            BlockState bed = edge < 2 ? speckle > 0.2 ? YELLOW : speckle < -0.3 ? CALCITE : TRAVERTINE
                    : edge < 24 ? speckle > 0.2 ? DRIPSTONE : TRAVERTINE : speckle > 0.15 ? GRAVEL : speckle < -0.3 ? CLAY : TRAVERTINE;
            basin(x, z, water, depth, bed, WATER);
            for (int y = water + 1; y <= need; y++) {
                set(x, y, z, y == need ? LIP : FALLING);
            }
            return;
        }
        if (need != NONE) {
            if (!wet(x, need, z)) {
                rim(x, z, need, edge < 2 ? speckle > 0 ? ORANGE : YELLOW : edge < 24 ? speckle > 0.25 ? DRIPSTONE : TRAVERTINE : speckle > 0.2 ? DRIPSTONE : ANDESITE);
            }
            return;
        }
        int level = stream.levels()[i];
        int top = cut(x, z, level + Math.max(0, Mth.ceil((d - BANK_FROM) / BANK_SLOPE)));
        double share = (d - 2) / (2.4 + 1.6 * speckle);
        if (share > 1 || top > level + 2 || wet(x, top + 1, z)) {
            return;
        }
        if (edge < 24) {
            cover(x, z, share < 0.4 ? speckle > 0.1 ? YELLOW : ORANGE : share < 0.75 ? speckle > 0 ? ORANGE : BROWN : BROWN);
        } else if (speckle > -0.1) {
            cover(x, z, share < 0.4 ? speckle > 0.25 ? ORANGE : DRIPSTONE : speckle > 0.2 ? GRAVEL : COARSE_DIRT);
        }
    }

    private void curtain(MesaDetails.Curtain curtain) {
        for (int z = this.minZ; z < this.minZ + 16; z++) {
            for (int x = this.minX; x < this.minX + 16; x++) {
                double dx = x - curtain.x();
                double dz = z - curtain.z();
                double out = dx * curtain.nx() + dz * curtain.nz();
                if (out < -3 || out > curtain.length()) {
                    continue;
                }
                double aside = dx * curtain.nz() - dz * curtain.nx() + 1.2 * noise(x, 6700.0, z, 3.0);
                double across = aside / curtain.half();
                if (Math.abs(across) >= 1.2) {
                    continue;
                }
                double stripe = this.noise.getValue(aside * 9.0, 6750.0 + 50 * curtain.channel(), curtain.x());
                double strength = 1 - across * across - 0.55 * Math.max(0, out) / curtain.length() + 0.5 * stripe;
                if (strength < 0.3 || this.mesa.fan(x, z) > 0.5) {
                    continue;
                }
                BlockState rock = stripe > 0.3 ? CALCITE : stripe > -0.1 ? TRAVERTINE : stripe > -0.25 ? YELLOW : stripe > -0.42 ? DRIPSTONE : TRAVERTINE;
                int top = ground(x, z);
                int low = top;
                for (int[] side : SIDES) {
                    low = Math.min(low, ground(Mth.clamp(x + side[0], this.minX, this.minX + 15), Mth.clamp(z + side[1], this.minZ, this.minZ + 15)));
                }
                if (wet(x, top + 1, z) || low == top && out > 2) {
                    continue;
                }
                for (int y = top; y > Math.max(low - 1, top - CURTAIN_DEPTH); y--) {
                    BlockState old = at(x, y, z);
                    if (!old.isAir() && old.getFluidState().isEmpty()) {
                        set(x, y, z, rock);
                    }
                }
            }
        }
    }

    private void spot(MesaDetails.Spot spot) {
        double reach = 2.1 * spot.radius() + 3;
        int fromX = Math.max(this.minX, Mth.floor(spot.x() - reach));
        int toX = Math.min(this.minX + 15, Mth.ceil(spot.x() + reach));
        int fromZ = Math.max(this.minZ, Mth.floor(spot.z() - reach));
        int toZ = Math.min(this.minZ + 15, Mth.ceil(spot.z() + reach));
        for (int z = fromZ; z <= toZ; z++) {
            for (int x = fromX; x <= toX; x++) {
                switch (spot.kind()) {
                    case WELL -> well(spot, x, z);
                    case CONE -> cone(spot, x, z);
                    case FUMAROLES -> fumaroles(spot, x, z);
                    case MUD -> mud(spot, x, z);
                    case BOULDER -> boulder(spot, x, z);
                    case PILLAR -> pillar(spot, x, z);
                }
            }
        }
        if (spot.kind() == MesaDetails.Kind.FUMAROLES) {
            smoke(spot);
        }
    }

    private static double away(MesaDetails.Spot spot, int x, int z) {
        return Math.hypot(x - spot.x(), z - spot.z());
    }

    private void well(MesaDetails.Spot spot, int x, int z) {
        int level = spot.level() + (spot.marked() ? 1 : 0);
        double d = away(spot, x, z);
        double speckle = noise(x, 5400.0, z, 6.0);
        if (d < spot.radius()) {
            double q = d / spot.radius();
            int depth = Math.max(2, (int) Math.round(spot.size() * (1 - 0.55 * q * q)));
            boolean vent = (spot.seed() & 1) == 0 && d < 0.8;
            basin(x, z, level, depth, vent ? MAGMA : q < 0.5 ? DEEP : q < 0.8 ? BLUE : GREEN, vent ? BUBBLES : WATER);
            return;
        }
        boolean shore = false;
        for (int[] side : SIDES) {
            shore |= away(spot, x + side[0], z + side[1]) < spot.radius();
        }
        if (shore) {
            rim(x, z, level, speckle > 0.3 ? CALCITE : TRAVERTINE);
            return;
        }
        double beyond = d - spot.radius();
        if (beyond < 2.4) {
            cut(x, z, spot.level());
            fill(x, z, spot.level() - (beyond < 1.8 ? 0 : 1), TRAVERTINE);
        }
        BlockState mineral = streak(spot.x(), spot.z(), spot.radius(), x, z, 1 + beyond / 4, 0.35, 0.8, speckle);
        if (mineral != null || beyond < 1.8) {
            cover(x, z, mineral == null ? TRAVERTINE : mineral);
        }
    }

    private void cone(MesaDetails.Spot spot, int x, int z) {
        double d = away(spot, x, z);
        double speckle = noise(x, 5400.0, z, 6.0);
        int height = spot.size();
        double throat = spot.marked() ? 1.5 : 0.6;
        int crater = spot.level() + height - 1;
        if (d < throat) {
            fill(x, z, crater - 3, TRAVERTINE);
            cut(x, z, crater);
            if (spot.marked()) {
                boolean vent = d < 0.8;
                basin(x, z, crater, 2, vent ? MAGMA : TRAVERTINE, vent ? BUBBLES : WATER);
            } else {
                fill(x, z, crater, TRAVERTINE);
                set(x, crater, z, TerrainsBlocks.GEYSER_VENT.get().defaultBlockState());
            }
            return;
        }
        double q = d / spot.radius();
        BlockState mineral = streak(spot.x(), spot.z(), spot.radius(), x, z, 1 + Math.max(0, q - 0.55), 0.25, 0.75, speckle);
        if (q < 1) {
            double lip = throat + 1.3;
            double slope = d < lip ? height : height * Math.pow(Math.max(0, (spot.radius() - d) / (spot.radius() - lip)), 1.5) + 0.8 * speckle;
            int top = spot.level() + (height <= 3 && !spot.marked() && d < lip ? height - 1 : Math.max(0, (int) Math.round(Math.min(slope, height))));
            cut(x, z, top);
            BlockState rock = speckle > 0.35 ? CALCITE : speckle < -0.35 ? DRIPSTONE : speckle < -0.22 ? DIORITE : TRAVERTINE;
            fill(x, z, top, rock);
            cover(x, z, q > 0.55 && mineral != null ? mineral : rock);
            return;
        }
        if (mineral != null) {
            cover(x, z, mineral);
        }
    }

    private void fumaroles(MesaDetails.Spot spot, int x, int z) {
        double q = away(spot, x, z) / spot.radius() + 0.22 * noise(x, 6800.0, z, 3.0);
        if (q >= 1.15) {
            return;
        }
        double speckle = noise(x, 6850.0, z, 7.0);
        if (q > 0.75 && speckle > 2.2 * (1.15 - q)) {
            return;
        }
        cover(x, z, speckle > 0.28 ? SANDSTONE : speckle > -0.12 ? SULPHUR : speckle > -0.28 ? CALCITE : q < 0.8 ? TUFF : GRAVEL);
    }

    private void smoke(MesaDetails.Spot spot) {
        RandomSource random = RandomSource.create(spot.seed());
        for (int k = 0; k < spot.size(); k++) {
            double angle = random.nextDouble() * Mth.TWO_PI;
            double off = 0.7 * spot.radius() * Math.sqrt(random.nextDouble());
            int vx = Mth.floor(spot.x() + Math.cos(angle) * off);
            int vz = Mth.floor(spot.z() + Math.sin(angle) * off);
            for (int dz = -2; dz <= 2; dz++) {
                for (int dx = -2; dx <= 2; dx++) {
                    int x = vx + dx;
                    int z = vz + dz;
                    int from = dx * dx + dz * dz;
                    if (from > 5 || x >> 4 != this.minX >> 4 || z >> 4 != this.minZ >> 4) {
                        continue;
                    }
                    if (from == 0) {
                        cover(x, z, TerrainsBlocks.SMOKE_VENT.get().defaultBlockState());
                    } else if (!at(x, ground(x, z), z).is(TerrainsBlocks.SMOKE_VENT.get())) {
                        cover(x, z, from <= 2 ? SULPHUR : noise(x, 6850.0, z, 7.0) > 0 ? SANDSTONE : SULPHUR);
                    }
                }
            }
        }
    }

    private boolean sunken(MesaDetails.Spot spot, int x, int z) {
        return away(spot, x, z) / spot.radius() + 0.2 * noise(x, 6900.0, z, 3.4) < 0.78;
    }

    private boolean bubbling(MesaDetails.Spot spot, int x, int z) {
        return away(spot, x, z) < 0.66 * spot.radius() && ((x * 3 + z * 5 + spot.seed()) % 7 == 0);
    }

    private void mud(MesaDetails.Spot spot, int x, int z) {
        double q = away(spot, x, z) / spot.radius() + 0.2 * noise(x, 6900.0, z, 3.4);
        if (q >= 1.35) {
            return;
        }
        int level = spot.level();
        double speckle = noise(x, 6950.0, z, 7.0);
        if (!sunken(spot, x, z)) {
            if (q < 1.1) {
                cut(x, z, level);
                fill(x, z, level, PACKED_MUD);
            }
            if (q < 1.05 || speckle > 0) {
                cover(x, z, speckle > 0.2 ? COARSE_DIRT : speckle < -0.25 ? CLAY : PACKED_MUD);
            }
            return;
        }
        int top = cut(x, z, level - 1);
        fill(x, z, level - 1, MUD);
        cover(x, z, speckle < -0.35 ? CLAY : MUD);
        boolean contained = top < level && bubbling(spot, x, z);
        for (int[] side : SIDES) {
            contained &= !bubbling(spot, x + side[0], z + side[1]);
        }
        if (contained) {
            basin(x, z, level - 1, 1, MAGMA, BUBBLES);
            for (int[] side : SIDES) {
                int nx = x + side[0];
                int nz = z + side[1];
                if (nx >> 4 == this.minX >> 4 && nz >> 4 == this.minZ >> 4 && ground(nx, nz) < level - 1) {
                    fill(nx, nz, level - 1, MUD);
                }
            }
        }
    }

    private void boulder(MesaDetails.Spot spot, int x, int z) {
        double dx = (x - spot.x()) / spot.radius();
        double dz = (z - spot.z()) / (spot.radius() * (0.8 + 0.1 * (spot.seed() & 3)));
        double off = dx * dx + dz * dz + 0.22 * noise(x, 7000.0, z, 7.0);
        if (off >= 1) {
            return;
        }
        int ground = ground(x, z);
        int top = spot.level() + (int) Math.round(0.3 * spot.radius() + spot.radius() * Math.sqrt(1 - off));
        if (wet(x, ground + 1, z) || top <= ground || ground < spot.level() - 5) {
            return;
        }
        int kind = Math.floorMod(spot.seed() >> 2, 5);
        BlockState rock = kind == 0 ? TRAVERTINE : kind == 1 ? TUFF : kind == 2 ? GRANITE : ANDESITE;
        cover(x, z, rock);
        fill(x, z, top, rock);
    }

    private void pillar(MesaDetails.Spot spot, int x, int z) {
        double d = away(spot, x, z);
        double widest = spot.radius() + 0.9;
        if (d >= widest + 0.6) {
            return;
        }
        int ground = ground(x, z);
        if (wet(x, ground + 1, z) || ground < spot.level() - 8) {
            return;
        }
        int height = spot.size();
        double rough = 0.35 * noise(x, 7100.0, z, 7.0);
        for (int y = ground + 1; y <= spot.level() + height; y++) {
            double t = (y - spot.level()) / (double) height;
            double radius = spot.radius() * (1.12 - 0.42 * Mth.clamp(t, 0, 1) + 0.13 * Math.sin(0.95 * y + (spot.seed() & 7)));
            boolean cap = y > spot.level() + height - 2;
            if (cap) {
                radius = spot.radius() * 0.75 + 0.9;
            }
            if (d + rough < radius) {
                int band = Math.floorMod(Math.floorDiv(y + (spot.seed() >> 3 & 7), 2) * 5 + (spot.seed() >> 6 & 7), BANDS.length);
                set(x, y, z, cap ? ANDESITE : BANDS[band]);
            }
        }
    }
}

package com.mrlacar.terrains.worldgen.crater;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Arrays;

public final class CraterImpact {
    static final double ROUGH = 0.1;
    static final double ROUGH_FINE = 0.05;
    static final double ROUGH_BOUND = 1.3 * (ROUGH + ROUGH_FINE);
    public static final double MANTLE = 0.74;
    static final double LINING = 0.6;
    public static final double CAVITY = 0.46;
    static final double TEETH = 0.37;
    static final double TEETH_SHARE = 0.25;
    static final double VEIN = 0.05;
    static final double LIP = 0.7;
    static final double CLEFT_LENGTH = 0.72;
    static final double CLEFT_POWER = 1.1;
    static final double TEAL_SHARE = 0.22;
    static final double SCAR_EDGE = 1.08;
    static final double SCAR_STUBS = 0.12;
    static final double PLATE_TUFTS = 0.22;
    static final double PLATE_ROOTS = 0.2;
    static final double ARCH = 0.35;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState TURF = CraterBlocks.TURF;
    private static final BlockState SOIL = CraterBlocks.SOIL;
    private static final BlockState FOLIAGE = CraterBlocks.FOLIAGE;
    private static final BlockState POD = CraterBlocks.POD;
    private static final BlockState TENDRIL = CraterBlocks.TENDRIL;
    private static final BlockState IMPACTITE = CraterBlocks.IMPACTITE;
    private static final BlockState GLOWING = CraterBlocks.GLOWING;
    private static final BlockState STAR_CORE = CraterBlocks.STAR_CORE;
    private static final BlockState VIOLET = CraterBlocks.VIOLET;
    private static final BlockState TEAL = CraterBlocks.TEAL;

    private CraterImpact() {
    }

    public static void place(CraterField field, ChunkAccess chunk) {
        if (field.noise() == null) {
            return;
        }
        ChunkPos at = chunk.getPos();
        Crater crater = field.touching(at);
        if (crater == null) {
            return;
        }
        Ground ground = new Ground(chunk);
        for (Crater.Island island : crater.islands) {
            scar(field, crater, island, ground);
        }
        for (Crater.Root root : crater.roots) {
            root(field, crater, root, ground);
        }
        for (Crater.Plate plate : crater.plates) {
            plate(field, crater, plate, ground);
        }
        meteor(field, crater, ground);
        for (Crater.Piece piece : crater.pieces) {
            piece(field, crater, piece, ground);
        }
        for (Crater.Cluster cluster : crater.clusters) {
            cluster(crater, cluster, ground);
        }
    }

    private static final class Ground {
        final ChunkAccess chunk;
        final int minX;
        final int minZ;
        final int[] tops = new int[256];
        final boolean[] wet = new boolean[256];
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        Ground(ChunkAccess chunk) {
            this.chunk = chunk;
            this.minX = chunk.getPos().getMinBlockX();
            this.minZ = chunk.getPos().getMinBlockZ();
            Arrays.fill(this.tops, Integer.MIN_VALUE);
        }

        boolean inside(int x, int z) {
            return x >= minX && x < minX + 16 && z >= minZ && z < minZ + 16;
        }

        int top(int x, int z) {
            int i = (z - minZ) << 4 | (x - minX);
            if (this.tops[i] == Integer.MIN_VALUE) {
                int y = Math.max(chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x & 15, z & 15), chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15)) + 3;
                y = Math.min(y, chunk.getMaxBuildHeight() - 1);
                int min = chunk.getMinBuildHeight() + 1;
                while (y > min) {
                    BlockState state = chunk.getBlockState(pos.set(x, y, z));
                    if (!state.isAir() && !CraterBlocks.loose(state)) {
                        this.wet[i] = !state.getFluidState().isEmpty();
                        break;
                    }
                    y--;
                }
                this.tops[i] = y;
            }
            return this.tops[i];
        }

        boolean wet(int x, int z) {
            top(x, z);
            return this.wet[(z - minZ) << 4 | (x - minX)];
        }

        void lower(int x, int z, int y) {
            this.tops[(z - minZ) << 4 | (x - minX)] = y;
        }

        BlockState get(int x, int y, int z) {
            return chunk.getBlockState(pos.set(x, y, z));
        }

        void set(int x, int y, int z, BlockState state) {
            if (y > chunk.getMinBuildHeight() && y < chunk.getMaxBuildHeight() - 1) {
                chunk.setBlockState(pos.set(x, y, z), state, false);
            }
        }

        void grow(int x, int y, int z, BlockState state) {
            BlockState there = get(x, y, z);
            if (there.isAir() || CraterBlocks.loose(there)) {
                set(x, y, z, state);
            }
        }
    }

    private static boolean soft(BlockState state) {
        return state.getBlock() == TENDRIL.getBlock() || state == TURF || state == SOIL || state.is(BlockTags.DIRT) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(GroundBlocks.LOOSE);
    }

    private static boolean onCrack(Crater crater, double px, double pz) {
        for (Crater.Fissure fissure : crater.fissures) {
            if (fissure.gap(px, pz, null) < 0.5 * fissure.width() + CraterGround.LIP + 0.5) {
                return true;
            }
        }
        return false;
    }

    private static void scar(CraterField field, Crater crater, Crater.Island island, Ground ground) {
        double reach = island.reach() * SCAR_EDGE;
        int fromX = Math.max(ground.minX, Mth.floor(island.x() - reach));
        int toX = Math.min(ground.minX + 15, Mth.ceil(island.x() + reach));
        int fromZ = Math.max(ground.minZ, Mth.floor(island.z() - reach));
        int toZ = Math.min(ground.minZ + 15, Mth.ceil(island.z() + reach));
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        double ca = Math.cos(island.angle());
        double sa = Math.sin(island.angle());
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                double rho = CraterSky.islandRho(field, island, ca, sa, x, z);
                if (rho >= SCAR_EDGE) {
                    continue;
                }
                double fall = 1 - rho * rho / (SCAR_EDGE * SCAR_EDGE);
                int depth = (int) Math.round(island.scar() * Math.sqrt(fall));
                if (depth < 1 || ground.wet(x, z)) {
                    continue;
                }
                int g = ground.top(x, z);
                if (!soft(ground.get(x, g, z))) {
                    continue;
                }
                for (int y = g + 3; y > g - depth; y--) {
                    if (ground.get(x, y, z).getFluidState().isEmpty()) {
                        ground.set(x, y, z, AIR);
                    }
                }
                int top = g - depth;
                double dice = CraterSky.dice(crater, 197, x, top, z);
                ground.set(x, top, z, dice < 0.06 ? GLOWING : SOIL);
                ground.lower(x, z, top);
                if (rho < 0.9 && CraterSky.dice(crater, 199, x, top, z) < SCAR_STUBS) {
                    ground.set(x, top + 1, z, TENDRIL);
                }
            }
        }
    }

    private static void root(CraterField field, Crater crater, Crater.Root root, Ground ground) {
        double reach = Math.max(root.width(), root.tip()) + 1;
        int fromX = Math.max(ground.minX, Mth.floor(Crater.minOf(root.xs()) - reach));
        int toX = Math.min(ground.minX + 15, Mth.ceil(Crater.maxOf(root.xs()) + reach));
        int fromZ = Math.max(ground.minZ, Mth.floor(Crater.minOf(root.zs()) - reach));
        int toZ = Math.min(ground.minZ + 15, Mth.ceil(Crater.maxOf(root.zs()) + reach));
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        int last = root.xs().length - 1;
        double dx = root.xs()[last] - root.xs()[0];
        double dz = root.zs()[last] - root.zs()[0];
        BlockState fibre = Math.abs(dx) >= Math.abs(dz) ? CraterBlocks.TENDRIL_X : CraterBlocks.TENDRIL_Z;
        double[] along = new double[1];
        int salt = root.salt() & 127;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                double px = x + 0.5;
                double pz = z + 0.5;
                double d = root.gap(px, pz, along);
                if (d > root.halfWidth(along[0]) + 0.35 || crater.meteor.gap(px, pz) < -0.5 || onCrack(crater, px, pz) || ground.wet(x, z)) {
                    continue;
                }
                int g = ground.top(x, z);
                if (!soft(ground.get(x, g, z))) {
                    continue;
                }
                boolean arch = field.noise(px * 3.0, 1600 + salt, pz * 3.0) > ARCH;
                int y = arch ? g + 1 : g;
                ground.set(x, y, z, fibre);
                for (int k = y + 1; k <= g + 3; k++) {
                    if (CraterBlocks.loose(ground.get(x, k, z))) {
                        ground.set(x, k, z, AIR);
                    }
                }
            }
        }
    }

    private static void plate(CraterField field, Crater crater, Crater.Plate plate, Ground ground) {
        double reach = plate.reach();
        double cx = plate.x() + Math.cos(plate.angle()) * plate.length() * 0.5;
        double cz = plate.z() + Math.sin(plate.angle()) * plate.length() * 0.5;
        int fromX = Math.max(ground.minX, Mth.floor(cx - reach));
        int toX = Math.min(ground.minX + 15, Mth.ceil(cx + reach));
        int fromZ = Math.max(ground.minZ, Mth.floor(cz - reach));
        int toZ = Math.min(ground.minZ + 15, Mth.ceil(cz + reach));
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        int salt = plate.salt() & 127;
        double halfLength = plate.length() * 0.5;
        double halfWidth = plate.width() * 0.5;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                double px = x + 0.5;
                double pz = z + 0.5;
                double s = plate.along(px, pz);
                double t = plate.side(px, pz);
                double sn = (s - halfLength) / halfLength;
                double tn = t / halfWidth;
                double outline = sn * sn * sn * sn + tn * tn * tn * tn;
                if (outline > 1 + 0.3 * field.noise(px * 4.0, 1500 + salt, pz * 4.0) || crater.meteor.gap(px, pz) < 0 || onCrack(crater, px, pz)
                        || ground.wet(x, z)) {
                    continue;
                }
                double q = Mth.clamp(s / plate.length(), 0, 1);
                int lift = (int) Math.round(plate.raise() * Math.pow(1 - q, 1.3) + 0.4 * field.noise(px * 5.0, 1510 + salt, pz * 5.0));
                if (lift < 1) {
                    continue;
                }
                int g = ground.top(x, z);
                if (!soft(ground.get(x, g, z))) {
                    continue;
                }
                int top = g + lift;
                int bottom = Math.max(g + 1, top - (int) plate.thick() + 1);
                for (int y = g + 1; y < bottom; y++) {
                    ground.set(x, y, z, AIR);
                }
                if (bottom > g + 1) {
                    ground.set(x, g, z, SOIL);
                }
                for (int y = bottom; y <= top; y++) {
                    BlockState state;
                    if (y == top) {
                        state = TURF;
                    } else if (y == top - 1) {
                        state = SOIL;
                    } else {
                        double dice = CraterSky.dice(crater, 227, x, y, z);
                        state = dice < 0.14 ? IMPACTITE : dice < 0.19 ? GLOWING : STONE;
                    }
                    ground.set(x, y, z, state);
                }
                for (int k = top + 1; k <= top + 3; k++) {
                    if (CraterBlocks.loose(ground.get(x, k, z))) {
                        ground.set(x, k, z, AIR);
                    }
                }
                double dice = CraterSky.dice(crater, 229, x, top, z);
                if (dice < PLATE_TUFTS) {
                    ground.grow(x, top + 1, z, dice < 0.03 ? POD : FOLIAGE);
                }
                int gap = bottom - g - 1;
                double under = CraterSky.dice(crater, 233, x, bottom, z);
                if (gap >= 2 && under < PLATE_ROOTS) {
                    int length = gap >= 3 && under < PLATE_ROOTS * 0.4 ? 2 : 1;
                    for (int k = 1; k <= length; k++) {
                        ground.grow(x, bottom - k, z, TENDRIL);
                    }
                }
            }
        }
    }

    static double cleftMargin(CraterField field, Crater.Meteor m, double u, double v, double w) {
        if (w <= 0 || Math.abs(u) >= CLEFT_LENGTH) {
            return 1;
        }
        double s = u / CLEFT_LENGTH;
        double taper = Math.sqrt(1 - s * s);
        int salt = m.salt & 127;
        double centre = m.cleftShift + 0.06 * field.noise(u * 30, 1400 + salt, 0);
        double half = (m.cleft / m.across) * Math.pow(w, CLEFT_POWER) * taper * (1 + 0.3 * field.noise(u * 45, 1410 + salt, w * 10)) + 0.04;
        return Math.abs(v - centre) - half;
    }

    static double edge(CraterField field, double px, double py, double pz) {
        return 1 + ROUGH * field.noise(px * 2.0, py * 2.0 + 400, pz * 2.0) + ROUGH_FINE * field.noise(px * 5.0, py * 5.0 + 410, pz * 5.0);
    }

    public static double depth(CraterField field, Crater.Meteor m, int x, int y, int z) {
        double px = x + 0.5;
        double py = y + 0.5;
        double pz = z + 0.5;
        double u = m.localAlong(px, py, pz);
        double v = m.localAcross(px, pz);
        double w = m.localUp(px, py, pz);
        double rho = Math.sqrt(u * u + v * v + w * w);
        if (rho > 1 + ROUGH_BOUND) {
            return 2;
        }
        double e = edge(field, px, py, pz);
        for (int i = 0; i < m.facets.length; i += 4) {
            if (u * m.facets[i] + v * m.facets[i + 1] + w * m.facets[i + 2] > m.facets[i + 3] * e) {
                return 2;
            }
        }
        return rho / e;
    }

    private static void meteor(CraterField field, Crater crater, Ground ground) {
        Crater.Meteor m = crater.meteor;
        double reach = Math.max(m.spanAlong, m.across) * (1 + ROUGH_BOUND) + 1;
        int fromX = Math.max(ground.minX, Mth.floor(m.x - reach));
        int toX = Math.min(ground.minX + 15, Mth.ceil(m.x + reach));
        int fromZ = Math.max(ground.minZ, Mth.floor(m.z - reach));
        int toZ = Math.min(ground.minZ + 15, Mth.ceil(m.z + reach));
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        double margin = Math.max(m.spanAlong, m.across) * ROUGH_BOUND + 1;
        double tall = (m.top - m.y) * (1 + ROUGH_BOUND);
        int fromY = Mth.floor(m.y - tall) - 1;
        int toY = Mth.ceil(m.y + tall) + 1;
        double lip = LIP / m.across;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                if (m.outline(x + 0.5, z + 0.5) > margin) {
                    continue;
                }
                int g = ground.top(x, z);
                for (int y = fromY; y <= toY; y++) {
                    double px = x + 0.5;
                    double py = y + 0.5;
                    double pz = z + 0.5;
                    double u = m.localAlong(px, py, pz);
                    double v = m.localAcross(px, pz);
                    double w = m.localUp(px, py, pz);
                    double rho = Math.sqrt(u * u + v * v + w * w);
                    if (rho > 1 + ROUGH_BOUND) {
                        continue;
                    }
                    double e = edge(field, px, py, pz);
                    double q = rho / e;
                    if (q > 1) {
                        continue;
                    }
                    boolean cut = false;
                    for (int i = 0; i < m.facets.length && !cut; i += 4) {
                        cut = u * m.facets[i] + v * m.facets[i + 1] + w * m.facets[i + 2] > m.facets[i + 3] * e;
                    }
                    if (cut) {
                        continue;
                    }
                    double cleft = y >= g ? cleftMargin(field, m, u, v, w) : 1;
                    double dice = CraterSky.dice(crater, 211, x, y, z);
                    BlockState state;
                    if (cleft < 0) {
                        state = AIR;
                    } else if (q < CAVITY) {
                        state = q > TEETH && field.noise(px * 3.5, py * 3.5 + 1430, pz * 3.5) > TEETH_SHARE ? crystal(dice) : AIR;
                    } else if (q < LINING) {
                        state = crystal(dice);
                    } else if (q < MANTLE) {
                        state = dice < 0.55 ? STAR_CORE : dice < 0.9 ? GLOWING : IMPACTITE;
                    } else if (cleft < lip || Math.abs(field.noise(px * 2.6, py * 2.6 + 450, pz * 2.6)) < VEIN) {
                        state = GLOWING;
                    } else {
                        state = dice < 0.04 ? GLOWING : IMPACTITE;
                    }
                    ground.set(x, y, z, state);
                }
            }
        }
    }

    private static BlockState crystal(double dice) {
        return dice < TEAL_SHARE ? TEAL : VIOLET;
    }

    private static void piece(CraterField field, Crater crater, Crater.Piece piece, Ground ground) {
        double reach = piece.reach();
        int fromX = Math.max(ground.minX, Mth.floor(piece.x() - reach));
        int toX = Math.min(ground.minX + 15, Mth.ceil(piece.x() + reach));
        int fromZ = Math.max(ground.minZ, Mth.floor(piece.z() - reach));
        int toZ = Math.min(ground.minZ + 15, Mth.ceil(piece.z() + reach));
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        double ca = Math.cos(piece.angle());
        double sa = Math.sin(piece.angle());
        int salt = piece.salt() & 127;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                int top = Integer.MIN_VALUE;
                for (int y = Mth.floor(piece.y() - reach); y <= Mth.ceil(piece.y() + reach); y++) {
                    double dx = x + 0.5 - piece.x();
                    double dy = (y + 0.5 - piece.y()) / 0.8;
                    double dz = z + 0.5 - piece.z();
                    double along = (dx * ca + dz * sa) / (1 + piece.stretch());
                    double across = -dx * sa + dz * ca;
                    double d = Math.sqrt(along * along + across * across + dy * dy);
                    double edge = piece.radius() * (1 + 0.22 * field.noise(x * 1.2, y * 1.2 + 500 + salt, z * 1.2));
                    if (d > edge) {
                        continue;
                    }
                    double dice = CraterSky.dice(crater, 239, x, y, z);
                    BlockState state;
                    if (d < 0.45 * edge) {
                        state = dice < 0.5 ? STAR_CORE : GLOWING;
                    } else if (Math.abs(field.noise(x * 2.6, y * 2.6 + 450, z * 2.6)) < VEIN || dice < 0.05) {
                        state = GLOWING;
                    } else {
                        state = IMPACTITE;
                    }
                    ground.set(x, y, z, state);
                    top = y;
                }
                if (top != Integer.MIN_VALUE && top > ground.top(x, z) && CraterSky.dice(crater, 241, x, top, z) < 0.12) {
                    ground.set(x, top, z, crystal(CraterSky.dice(crater, 243, x, top, z)));
                }
            }
        }
    }

    private static void cluster(Crater crater, Crater.Cluster cluster, Ground ground) {
        double reach = cluster.reach();
        int fromX = Math.max(ground.minX, Mth.floor(cluster.x() - reach));
        int toX = Math.min(ground.minX + 15, Mth.ceil(cluster.x() + reach));
        int fromZ = Math.max(ground.minZ, Mth.floor(cluster.z() - reach));
        int toZ = Math.min(ground.minZ + 15, Mth.ceil(cluster.z() + reach));
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        double teal = (cluster.salt() & 3) == 0 ? 0.7 : 0.15;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                double px = x + 0.5;
                double pz = z + 0.5;
                double d = Math.hypot(px - cluster.x(), pz - cluster.z());
                if (d > reach || crater.meteor.gap(px, pz) < 0.3 || ground.wet(x, z)) {
                    continue;
                }
                double dice = CraterSky.dice(crater, 251 + (cluster.salt() & 31), x, 0, z);
                int height = Math.min(3, (int) Math.floor((cluster.size() + 1.4) * (1 - d / reach) + 0.7 * dice));
                int g = ground.top(x, z);
                if (!soft(ground.get(x, g, z)) && !ground.get(x, g, z).is(CraterBlocks.GLOWING.getBlock())) {
                    continue;
                }
                if (height < 1) {
                    if (dice < 0.35) {
                        ground.set(x, g, z, GLOWING);
                    }
                    continue;
                }
                ground.set(x, g, z, GLOWING);
                for (int k = 1; k <= height; k++) {
                    ground.grow(x, g + k, z, CraterSky.dice(crater, 257, x, g + k, z) < teal ? TEAL : VIOLET);
                }
            }
        }
    }
}

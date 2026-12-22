package com.mrlacar.terrains.worldgen.crater;

import com.mrlacar.terrains.worldgen.RandomStateSource;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.GlowSquid;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

public final class CraterSky {
    static final double POD_SHARE = 0.045;
    static final double DRAPE_SHARE = 0.32;
    static final double ISLAND_HANG = 0.2;
    static final double STREAK = 0.035;
    static final double STEM_FLARE = 1.7;
    static final double CAP_SPOTS = 0.13;
    static final double GILLS = 0.24;
    static final int PLANT_STACK = 8;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState TURF = CraterBlocks.TURF;
    private static final BlockState SOIL = CraterBlocks.SOIL;
    private static final BlockState FOLIAGE = CraterBlocks.FOLIAGE;
    private static final BlockState POD = CraterBlocks.POD;
    private static final BlockState TENDRIL = CraterBlocks.TENDRIL;
    private static final BlockState IMPACTITE = CraterBlocks.IMPACTITE;
    private static final BlockState GLOWING = CraterBlocks.GLOWING;
    private static final BlockState VIOLET = CraterBlocks.VIOLET;
    private static final BlockState STEM = CraterBlocks.STEM;
    private static final BlockState CAP = CraterBlocks.CAP;

    private CraterSky() {
    }

    public static void place(WorldGenLevel level, BlockPos origin) {
        CraterField field = CraterField.find(RandomStateSource.of(level));
        if (field == null || field.noise() == null) {
            return;
        }
        ChunkPos at = new ChunkPos(origin);
        Crater crater = field.touching(at);
        if (crater == null || !crater.skyTouches(at.getMinBlockX(), at.getMinBlockZ(), at.getMaxBlockX(), at.getMaxBlockZ())) {
            return;
        }
        ChunkAccess chunk = level.getChunk(at.x, at.z);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Crater.Island island : crater.islands) {
            island(chunk, field, crater, island, at, pos);
        }
        for (Crater.Fungus fungus : crater.fungi) {
            giant(chunk, crater, fungus, at, pos);
        }
        squids(level, crater, at);
    }

    private static boolean plant(BlockState state) {
        return !state.isAir() && !state.isSolid() && state.getFluidState().isEmpty();
    }

    private static boolean open(BlockState state) {
        return state.isAir() || plant(state);
    }

    private static void put(ChunkAccess chunk, BlockPos.MutableBlockPos pos, int x, int y, int z, BlockState state) {
        if (y <= chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight() - 1) {
            return;
        }
        chunk.setBlockState(pos.set(x, y, z), state, false);
        if (state.isAir()) {
            return;
        }
        for (int k = 1; k <= PLANT_STACK && y + k < chunk.getMaxBuildHeight(); k++) {
            BlockState above = chunk.getBlockState(pos.set(x, y + k, z));
            if (!plant(above) || above.is(Blocks.CAVE_VINES) || above.is(Blocks.CAVE_VINES_PLANT) || above.is(Blocks.HANGING_ROOTS)
                    || above.is(Blocks.SPORE_BLOSSOM) || above.is(Blocks.GLOW_LICHEN)) {
                return;
            }
            chunk.setBlockState(pos, AIR, false);
        }
    }

    private static void grow(ChunkAccess chunk, BlockPos.MutableBlockPos pos, int x, int y, int z, BlockState state) {
        if (y <= chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight() - 1) {
            return;
        }
        if (open(chunk.getBlockState(pos.set(x, y, z)))) {
            chunk.setBlockState(pos, state, false);
        }
    }

    private static void hang(ChunkAccess chunk, BlockPos.MutableBlockPos pos, int x, int y, int z, int length, BlockState state, BlockState tip) {
        for (int i = 0; i < length; i++) {
            int at = y - i;
            if (at <= chunk.getMinBuildHeight() || !chunk.getBlockState(pos.set(x, at, z)).isAir()) {
                return;
            }
            chunk.setBlockState(pos, i == length - 1 && tip != null ? tip : state, false);
        }
    }

    static double dice(Crater crater, int salt, int x, int y, int z) {
        return CraterField.unit(CraterField.hash(crater.seed + salt, x, y, z));
    }

    static double islandRho(CraterField field, Crater.Island island, double ca, double sa, int x, int z) {
        double dx = x + 0.5 - island.x();
        double dz = z + 0.5 - island.z();
        double along = (dx * ca + dz * sa) / (1 + island.stretch());
        double across = -dx * sa + dz * ca;
        double d = Math.sqrt(along * along + across * across);
        if (d > island.radius() * 1.25 + 0.5) {
            return 2;
        }
        double wobble = 1 + 0.2 * field.noise(x * 2.0, 560 + island.salt() % 89, z * 2.0);
        return d / (island.radius() * wobble);
    }

    private static int islandTop(Crater.Island island, double rho) {
        return Mth.floor(island.y() + 1.5 * (1 - rho * rho));
    }

    private static void island(ChunkAccess chunk, CraterField field, Crater crater, Crater.Island island, ChunkPos at, BlockPos.MutableBlockPos pos) {
        double reach = island.reach();
        int fromX = Math.max(at.getMinBlockX(), Mth.floor(island.x() - reach));
        int toX = Math.min(at.getMaxBlockX(), Mth.ceil(island.x() + reach));
        int fromZ = Math.max(at.getMinBlockZ(), Mth.floor(island.z() - reach));
        int toZ = Math.min(at.getMaxBlockZ(), Mth.ceil(island.z() + reach));
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        double ca = Math.cos(island.angle());
        double sa = Math.sin(island.angle());
        int stemX = Mth.floor(island.fungusX());
        int stemZ = Mth.floor(island.fungusZ());
        int salt = island.salt() % 97;
        double lean = field.noise(island.x() * 4.0, 1320 + salt, island.z() * 4.0) < 0 ? -1 : 1;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                double rho = islandRho(field, island, ca, sa, x, z);
                if (rho >= 1) {
                    continue;
                }
                int top = islandTop(island, rho);
                double thickness = island.depth() * Math.pow(1 - Math.pow(rho, 1.5), 0.9) * (0.8 + 0.3 * field.noise(x * 2.5, 1300 + salt, z * 2.5)) + 1;
                int bottom = Mth.floor(island.y() - thickness);
                for (int y = bottom; y <= top; y++) {
                    int k = top - y;
                    BlockState state;
                    if (k == 0) {
                        state = TURF;
                    } else if (k <= 2) {
                        state = SOIL;
                    } else if (k <= 4 && dice(crater, 87, x, y, z) < 0.55) {
                        state = SOIL;
                    } else if (Math.abs(field.noise(x * 1.8, y * 1.8 + 590, z * 1.8)) < STREAK) {
                        state = dice(crater, 83, x, y, z) < 0.7 ? GLOWING : VIOLET;
                    } else {
                        double dice = dice(crater, 89, x, y, z);
                        state = dice < 0.72 ? STONE : dice < 0.95 ? IMPACTITE : GLOWING;
                    }
                    chunk.setBlockState(pos.set(x, y, z), state, false);
                }
                double dice = dice(crater, 131 + salt, x, top, z);
                boolean stem = island.fungus() > 0 && x == stemX && z == stemZ;
                if (!stem) {
                    double bush = lean * field.noise(x * 4.0, 1320 + salt, z * 4.0);
                    if (dice < POD_SHARE) {
                        grow(chunk, pos, x, top + 1, z, POD);
                    } else if (bush > 0) {
                        int height = bush > 0.4 && rho < 0.7 ? 2 : 1;
                        for (int k = 1; k <= height; k++) {
                            grow(chunk, pos, x, top + k, z, FOLIAGE);
                        }
                    }
                }
                double under = dice(crater, 137 + salt, x, bottom, z);
                if (rho > 0.68 && under < DRAPE_SHARE) {
                    hang(chunk, pos, x, bottom - 1, z, 1 + (int) ((rho - 0.68) / 0.32 * 4 * (0.5 + under / DRAPE_SHARE)), FOLIAGE, null);
                } else if (rho < 0.55 && under < ISLAND_HANG) {
                    hang(chunk, pos, x, bottom - 1, z, 2 + (int) (under / ISLAND_HANG * 5), TENDRIL, under < ISLAND_HANG * 0.4 ? POD : null);
                }
            }
        }
        if (island.fungus() > 0) {
            double rho = islandRho(field, island, ca, sa, stemX, stemZ);
            if (rho < 1) {
                int base = islandTop(island, rho);
                if (stemX >= at.getMinBlockX() && stemX <= at.getMaxBlockX() && stemZ >= at.getMinBlockZ() && stemZ <= at.getMaxBlockZ()) {
                    for (int y = base + 1; y <= base + island.fungus() + 1; y++) {
                        chunk.setBlockState(pos.set(stemX, y, stemZ), STEM, false);
                    }
                }
                cap(chunk, crater, stemX + 0.5, stemZ + 0.5, base + island.fungus() + 1, 2, 1, 1, island.salt(), at, pos);
            }
        }
    }

    private static void giant(ChunkAccess chunk, Crater crater, Crater.Fungus fungus, ChunkPos at, BlockPos.MutableBlockPos pos) {
        double reach = fungus.reach();
        if (fungus.x() + reach < at.getMinBlockX() || fungus.x() - reach > at.getMaxBlockX() + 1 || fungus.z() + reach < at.getMinBlockZ()
                || fungus.z() - reach > at.getMaxBlockZ() + 1) {
            return;
        }
        int height = fungus.height();
        int dome = fungus.cap() >= 7 ? 4 : 3;
        int salt = fungus.salt();
        int roots = 4 + salt % 3;
        for (int i = 0; i < roots; i++) {
            double angle = 2 * Math.PI * (i + 0.6 * ((salt >> (i * 3)) & 7) / 8.0) / roots;
            double length = fungus.stem() + 3.5 + ((salt >> (i * 2 + 1)) & 3);
            double ca = Math.cos(angle);
            double sa = Math.sin(angle);
            BlockState fibre = Math.abs(ca) >= Math.abs(sa) ? CraterBlocks.TENDRIL_X : CraterBlocks.TENDRIL_Z;
            for (double s = 0; s <= length; s += 0.5) {
                double q = s / length;
                double cx = fungus.x() + ca * s;
                double cz = fungus.z() + sa * s;
                double cy = fungus.ground() + 0.5 + 3.2 * Math.pow(1 - q, 1.6) - 0.8 * q;
                double r = 1.05 - 0.5 * q;
                ball(chunk, pos, at, cx, cy, cz, r, q < 0.25 ? TENDRIL : fibre);
            }
        }
        for (int h = -3; h < height + dome - 1; h++) {
            double cx = fungus.centreX(h);
            double cz = fungus.centreZ(h);
            double flare = Math.max(0, 1 - Math.max(0, h) / 5.0);
            double r = fungus.stem() + STEM_FLARE * flare * flare;
            int fromX = Math.max(at.getMinBlockX(), Mth.floor(cx - r));
            int toX = Math.min(at.getMaxBlockX(), Mth.ceil(cx + r));
            int fromZ = Math.max(at.getMinBlockZ(), Mth.floor(cz - r));
            int toZ = Math.min(at.getMaxBlockZ(), Mth.ceil(cz + r));
            int y = fungus.ground() + h;
            for (int x = fromX; x <= toX; x++) {
                for (int z = fromZ; z <= toZ; z++) {
                    double dx = x + 0.5 - cx;
                    double dz = z + 0.5 - cz;
                    if (dx * dx + dz * dz > r * r) {
                        continue;
                    }
                    put(chunk, pos, x, y, z, STEM);
                    if (h == -3) {
                        for (int k = 1; k <= 40 && y - k > chunk.getMinBuildHeight() && open(chunk.getBlockState(pos.set(x, y - k, z))); k++) {
                            chunk.setBlockState(pos, STEM, false);
                        }
                    }
                }
            }
        }
        cap(chunk, crater, fungus.centreX(height), fungus.centreZ(height), fungus.capY(), fungus.cap(), dome, 2 + salt % 2, salt, at, pos);
    }

    private static void ball(ChunkAccess chunk, BlockPos.MutableBlockPos pos, ChunkPos at, double cx, double cy, double cz, double r, BlockState state) {
        int fromX = Math.max(at.getMinBlockX(), Mth.floor(cx - r));
        int toX = Math.min(at.getMaxBlockX(), Mth.ceil(cx + r));
        int fromZ = Math.max(at.getMinBlockZ(), Mth.floor(cz - r));
        int toZ = Math.min(at.getMaxBlockZ(), Mth.ceil(cz + r));
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                for (int y = Mth.floor(cy - r); y <= Mth.ceil(cy + r); y++) {
                    double dx = x + 0.5 - cx;
                    double dy = y + 0.5 - cy;
                    double dz = z + 0.5 - cz;
                    if (dx * dx + dy * dy + dz * dz <= r * r) {
                        put(chunk, pos, x, y, z, state);
                    }
                }
            }
        }
    }

    private static void cap(ChunkAccess chunk, Crater crater, double cx, double cz, int capY, int cap, int dome, int skirt, int salt, ChunkPos at,
                            BlockPos.MutableBlockPos pos) {
        int bx = Mth.floor(cx);
        int bz = Mth.floor(cz);
        for (int dx = -cap; dx <= cap; dx++) {
            for (int dz = -cap; dz <= cap; dz++) {
                int x = bx + dx;
                int z = bz + dz;
                if (x < at.getMinBlockX() || x > at.getMaxBlockX() || z < at.getMinBlockZ() || z > at.getMaxBlockZ()) {
                    continue;
                }
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > cap + 0.45) {
                    continue;
                }
                double q = d / (cap + 0.45);
                int upper = (int) Math.round(dome * (1 - q * q));
                int lower = upper - (q > 0.78 ? skirt : q < 0.45 ? 1 : 0);
                for (int y = lower; y <= upper; y++) {
                    BlockState state = y == upper && dice(crater, 167 + salt, x, capY + y, z) < CAP_SPOTS ? POD : CAP;
                    BlockState there = chunk.getBlockState(pos.set(x, capY + y, z));
                    if (open(there) || there == FOLIAGE) {
                        chunk.setBlockState(pos, state, false);
                    }
                }
                if (q > 0.7 && cap >= 3 && dice(crater, 173 + salt, x, capY, z) < GILLS) {
                    grow(chunk, pos, x, capY + lower - 1, z, POD);
                }
            }
        }
    }

    private static void squids(WorldGenLevel level, Crater crater, ChunkPos at) {
        if (!(level instanceof WorldGenRegion region)) {
            return;
        }
        for (Crater.Pool pool : crater.pools) {
            if (Mth.floor(pool.x()) >> 4 != at.x || Mth.floor(pool.z()) >> 4 != at.z) {
                continue;
            }
            int count = pool.radius() >= 6 ? 2 : 1;
            for (int i = 0; i < count; i++) {
                double angle = 2 * Math.PI * dice(crater, 181, i, pool.level(), 0);
                double x = pool.x() + (i == 0 ? 0 : Math.cos(angle) * pool.radius() * 0.4);
                double z = pool.z() + (i == 0 ? 0 : Math.sin(angle) * pool.radius() * 0.4);
                BlockPos spot = BlockPos.containing(x, pool.level() - 1, z);
                if (!level.getFluidState(spot).is(FluidTags.WATER) || !level.getFluidState(spot.above()).is(FluidTags.WATER)) {
                    continue;
                }
                GlowSquid squid = EntityType.GLOW_SQUID.create(region.getLevel());
                if (squid == null) {
                    continue;
                }
                squid.moveTo(x, pool.level() - 1 + 0.1, z, (float) (360 * angle / (2 * Math.PI)), 0);
                squid.setPersistenceRequired();
                level.addFreshEntity(squid);
            }
        }
    }
}

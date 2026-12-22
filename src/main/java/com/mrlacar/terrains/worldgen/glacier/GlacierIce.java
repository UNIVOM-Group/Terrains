package com.mrlacar.terrains.worldgen.glacier;

import com.mrlacar.terrains.worldgen.Basins;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.List;

public final class GlacierIce {
    static final double THICKNESS = 30;
    static final double FRONT = 26;
    static final double FRONT_JAGGED = 3.2;
    static final double FACE = 9;
    static final double MORAINE_WIDTH = 9;
    static final double RIDGE_OUT = 4.4;
    static final double RIDGE_HALF = 2.3;
    static final double RIDGE_HEIGHT = 4.2;
    static final double SCOURED = 0.16;
    static final double SNOW_RIDGE = -0.2;
    private static final int SEA = (int) Glacier.SEA;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState ICE = GroundBlocks.GLACIAL_ICE;
    private static final BlockState TILL = GroundBlocks.TILL;
    private static final BlockState BLUE_ICE = Blocks.BLUE_ICE.defaultBlockState();
    private static final BlockState SNOW = Blocks.SNOW_BLOCK.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();

    private GlacierIce() {
    }

    public static void lay(ChunkAccess chunk, RandomState randomState) {
        GlacierField field = GlacierField.find(randomState);
        if (field == null || field.noise() == null) {
            return;
        }
        List<Glacier> near = field.touching(chunk.getPos());
        for (Glacier glacier : near) {
            new Painter(chunk, field, glacier).paint();
        }
    }

    private static final class Painter {
        private final ChunkAccess chunk;
        private final GlacierField field;
        private final Glacier glacier;
        private final Glacier.Place place = new Glacier.Place();
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        private final RandomSource random;

        private Painter(ChunkAccess chunk, GlacierField field, Glacier glacier) {
            this.chunk = chunk;
            this.field = field;
            this.glacier = glacier;
            this.random = RandomSource.create(chunk.getPos().toLong() * 0x9E3779B97F4A7C15L ^ glacier.seed());
        }

        private void paint() {
            ChunkPos at = this.chunk.getPos();
            Glacier.Lake lake = this.glacier.lake();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int blockX = at.getMinBlockX() + x;
                    int blockZ = at.getMinBlockZ() + z;
                    this.glacier.locate(blockX + 0.5, blockZ + 0.5, this.place);
                    double width = this.field.width(this.place, blockX, blockZ);
                    double toEnd = this.glacier.length() - this.place.along;
                    boolean front = toEnd < FRONT;
                    if (front) {
                        width += FRONT_JAGGED * this.field.noise(blockX * 3.4, 700, blockZ * 3.4) * Mth.clamp(1 - toEnd / FRONT, 0, 1);
                    }
                    double out = this.place.distance - width;
                    double rho = lake == null ? Double.MAX_VALUE : lake.rho(blockX + 0.5, blockZ + 0.5);
                    if (out <= 0) {
                        ice(x, z, blockX, blockZ, width, toEnd);
                    } else if (out < FACE && toEnd < FRONT) {
                        face(x, z, blockX, blockZ, rho);
                    }
                    if (out > 0) {
                        if (rho < 1.03) {
                            bed(x, z);
                        } else if (out < MORAINE_WIDTH + 2 * this.random.nextDouble() || rho < 1.6) {
                            rubble(x, z, rho < 1.6 ? Math.max(0.35, 1.15 - Math.abs(rho - 1.22) * 1.5) : 1 - out / (MORAINE_WIDTH + 3));
                            if (rho >= 1.7) {
                                ridge(x, z, blockX, blockZ, out);
                            }
                        }
                    }
                }
            }
            for (MeltPool pool : this.glacier.pools(this.field)) {
                pool(pool);
            }
            if (lake == null || lake.level() <= Glacier.SEA) {
                for (Glacier.Berg berg : this.glacier.bergs()) {
                    berg(berg);
                }
            }
        }

        private void ice(int x, int z, int blockX, int blockZ, double width, double toEnd) {
            int top = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
            double q = Math.min(1, this.place.distance / width);
            double surface = this.field.iceTop(this.place, width);
            boolean front = toEnd < FRONT;
            if (front) {
                surface -= serac(blockX, blockZ) * Mth.clamp(1 - toEnd / FRONT, 0, 1);
            }
            int level = this.glacier.lake() == null ? SEA : (int) this.glacier.lake().level();
            int target = (int) Math.round(surface);
            if (front || top < target) {
                for (int y = top + 1; y <= target; y++) {
                    set(blockX, y, blockZ, ICE);
                }
                for (int y = top; y > target; y--) {
                    set(blockX, y, blockZ, y <= SEA ? WATER : AIR);
                }
                top = target;
            }
            for (int y = top + 1; y > level && !get(x, y, z).getFluidState().isEmpty(); y++) {
                set(blockX, y, blockZ, AIR);
            }
            double thick = Math.max(5, THICKNESS * Math.sqrt(1 - q * q));
            int bottom = (int) Math.floor(top - thick);
            if (front && this.glacier.calving()) {
                bottom = Math.min(bottom, SEA - 26);
            } else if (front) {
                bottom = Math.min(bottom, level - 13);
            }
            bottom = Math.max(bottom, this.chunk.getMinBuildHeight() + 6);
            double snowLine = this.glacier.length() * (0.46 + 0.12 * this.field.noise(blockX * 0.9, 720, blockZ * 0.9));
            boolean snowy = this.place.along < snowLine;
            double band = this.field.noise(blockX * 1.3, 740, blockZ * 1.3);
            double streak = snowy ? this.field.noise(this.place.along * 0.8, 750, this.place.across * 3.2) : 0;
            double medial = Math.abs(this.place.across - 0.32 * width * Math.sin(this.place.along / 130 + this.glacier.headwall()));
            boolean dirty = !snowy && medial < 2.2 + 1.2 * band && toEnd > 0;
            boolean brook = !front && !snowy && brook();
            if (brook && top > SEA + 3) {
                set(blockX, top, blockZ, AIR);
                top--;
            }
            boolean cave = this.glacier.inCaveSpan(this.place.along);
            double caveRadius = cave ? this.glacier.caveRadius(this.place.along) : 0;
            double caveOff = cave ? (this.place.across - this.glacier.caveAcross(this.place.along, this.place.width)) : 0;
            double floor = cave ? this.glacier.caveFloor(this.place.height) : 0;
            double inner = cave ? caveOff / caveRadius : 2;
            double shell = cave ? caveOff / (caveRadius + Glacier.CAVE_SHELL) : 2;
            double innerHigh = Math.abs(inner) < 1 ? floor + 1 + 1.35 * caveRadius * Math.sqrt(1 - inner * inner) : -1;
            double shellHigh = Math.abs(shell) < 1 ? floor + 1 + Glacier.CAVE_SHELL + 1.35 * caveRadius * Math.sqrt(1 - shell * shell) : -1;
            boolean skylight = innerHigh > 0 && Math.abs(inner) < 0.55;
            for (int y = top; y >= bottom; y--) {
                int below = top - y;
                if (innerHigh > 0 && y >= floor && y <= innerHigh && y > SEA) {
                    set(blockX, y, blockZ, AIR);
                    continue;
                }
                double crack = below <= 24 ? this.glacier.crevasse(this.place.along, this.place.across, skylight ? below * 0.72 : below) : -1;
                if (crack > 0 && y > SEA + 1) {
                    set(blockX, y, blockZ, AIR);
                    continue;
                }
                put(x, y, z, shellHigh > 0 && y >= floor - 2 && y <= shellHigh || brook && below < 2 ? BLUE_ICE : block(blockX, y, blockZ, below, snowy, dirty, band, streak, crack));
            }
            if (streak < SNOW_RIDGE && !front && top > SEA && get(x, top, z).is(Blocks.SNOW_BLOCK)) {
                set(blockX, top + 1, blockZ, SNOW);
            }
        }

        private boolean brook() {
            for (MeltPool pool : this.glacier.pools(this.field)) {
                if (pool.brook(this.place.along, this.place.across)) {
                    return true;
                }
            }
            return false;
        }

        private void pool(MeltPool pool) {
            ChunkPos at = this.chunk.getPos();
            double reach = pool.reach();
            int fromX = Math.max(at.getMinBlockX(), Mth.floor(pool.x() - reach));
            int toX = Math.min(at.getMaxBlockX(), Mth.ceil(pool.x() + reach));
            int fromZ = Math.max(at.getMinBlockZ(), Mth.floor(pool.z() - reach));
            int toZ = Math.min(at.getMaxBlockZ(), Mth.ceil(pool.z() + reach));
            for (int blockZ = fromZ; blockZ <= toZ; blockZ++) {
                for (int blockX = fromX; blockX <= toX; blockX++) {
                    double q = poolShare(pool, blockX, blockZ);
                    if (q < 1) {
                        Basins.pool(this.chunk, this.pos, blockX, blockZ, pool.level(), 1 + (int) Math.round((pool.depth() - 1) * (1 - q * q)), BLUE_ICE, WATER, ICE);
                    } else if (poolShare(pool, blockX + 1, blockZ) < 1 || poolShare(pool, blockX - 1, blockZ) < 1 || poolShare(pool, blockX, blockZ + 1) < 1
                            || poolShare(pool, blockX, blockZ - 1) < 1) {
                        Basins.rim(this.chunk, this.pos, blockX, blockZ, pool.level(), pool.depth(), BLUE_ICE);
                        lower(blockX, blockZ, pool.level());
                    } else {
                        lower(blockX, blockZ, pool.level() + (int) Math.ceil(1.3 * (q - 1) * pool.radius()));
                    }
                }
            }
        }

        private double poolShare(MeltPool pool, int blockX, int blockZ) {
            return pool.share(blockX + 0.5, blockZ + 0.5) + 0.16 * this.field.noise(blockX * 2.6, 760, blockZ * 2.6);
        }

        private void lower(int blockX, int blockZ, int limit) {
            int top = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, blockX & 15, blockZ & 15);
            for (int y = top; y > limit; y--) {
                set(blockX, y, blockZ, AIR);
            }
        }

        private BlockState block(int blockX, int y, int blockZ, int below, boolean snowy, boolean dirty, double band, double streak, double crack) {
            if (below == 0 && dirty) {
                return this.random.nextInt(5) == 0 ? ANDESITE : this.random.nextInt(6) == 0 ? COBBLESTONE : TILL;
            }
            if (snowy && below < 3) {
                return below < 2 && streak > SCOURED ? ICE : SNOW;
            }
            if (below == 0 && band > 0.12) {
                return SNOW;
            }
            if (crack > -1.1 && below > 3) {
                return BLUE_ICE;
            }
            if (!snowy && below < 2 && Math.abs(Math.sin(this.place.along * 0.31 + 0.02 * this.place.across * this.place.across / Math.max(8, this.place.width) * 4)) < 0.1) {
                return BLUE_ICE;
            }
            return below > 6 && this.field.noise(blockX * 2.2, y * 2.6, blockZ * 2.2) > 0.24 ? BLUE_ICE : ICE;
        }

        private double serac(int blockX, int blockZ) {
            long cell = (blockX + (blockZ >> 3)) / 5 * 0x632BE59BD9B4E019L ^ (blockZ + (blockX >> 3)) / 5 * 0x9E3779B97F4A7C15L ^ this.glacier.seed();
            cell ^= cell >>> 29;
            cell *= 0xBF58476D1CE4E5B9L;
            return ((cell >>> 40) & 7) * 0.75;
        }

        private void face(int x, int z, int blockX, int blockZ, double rho) {
            Glacier.Lake lake = this.glacier.lake();
            double land = rho < 1 ? this.field.shore(lake, rho, blockX, blockZ, 0) : this.field.land(blockX, blockZ);
            if (rho >= 1 && (lake != null && lake.level() > Glacier.SEA || land > Glacier.SEA - 1.5)) {
                return;
            }
            int top = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
            for (int y = top; y > land; y--) {
                set(blockX, y, blockZ, y <= SEA ? WATER : AIR);
            }
        }

        private void bed(int x, int z) {
            int top = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
            for (int y = top; y > top - 3; y--) {
                if (loose(get(x, y, z))) {
                    put(x, y, z, this.random.nextInt(5) == 0 ? CLAY : GRAVEL);
                }
            }
        }

        private void rubble(int x, int z, double share) {
            if (this.random.nextDouble() > share) {
                return;
            }
            int top = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
            int deep = 1 + this.random.nextInt(3);
            for (int y = top; y > top - deep; y--) {
                if (loose(get(x, y, z))) {
                    int kind = this.random.nextInt(12);
                    put(x, y, z, kind < 8 ? TILL : kind < 10 ? ANDESITE : kind < 11 ? STONE : COBBLESTONE);
                }
            }
            if (this.random.nextInt(34) == 0 && top > SEA) {
                int blockX = this.chunk.getPos().getMinBlockX() + x;
                int blockZ = this.chunk.getPos().getMinBlockZ() + z;
                set(blockX, top + 1, blockZ, this.random.nextBoolean() ? ANDESITE : COBBLESTONE);
            }
        }

        private void ridge(int x, int z, int blockX, int blockZ, double out) {
            int top = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
            if (top <= SEA || !loose(get(x, top, z))) {
                return;
            }
            double off = (out - RIDGE_OUT - 1.2 * this.field.noise(blockX * 1.1, 785, blockZ * 1.1)) / RIDGE_HALF;
            double high = Mth.clamp(0.6 + 1.1 * this.field.noise(blockX * 0.7, 780, blockZ * 0.7), 0, 1.25);
            int rise = (int) Math.round(RIDGE_HEIGHT * high * Math.exp(-off * off));
            for (int y = top + 1; y <= top + rise; y++) {
                int kind = this.random.nextInt(16);
                set(blockX, y, blockZ, kind < 10 ? TILL : kind < 12 ? STONE : kind < 14 ? ANDESITE : COBBLESTONE);
            }
        }

        private static boolean loose(BlockState state) {
            return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.STONE) || state.is(Blocks.SNOW_BLOCK)
                    || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.PACKED_ICE) || state == ICE || state.is(Blocks.CLAY) || state.is(Blocks.CALCITE)
                    || state.is(GroundBlocks.LOOSE);
        }

        private void berg(Glacier.Berg berg) {
            ChunkPos at = this.chunk.getPos();
            double far = berg.radius() * berg.stretch() + 1;
            int fromX = Math.max(at.getMinBlockX(), Mth.floor(berg.x() - far));
            int toX = Math.min(at.getMaxBlockX(), Mth.ceil(berg.x() + far));
            int fromZ = Math.max(at.getMinBlockZ(), Mth.floor(berg.z() - far));
            int toZ = Math.min(at.getMaxBlockZ(), Mth.ceil(berg.z() + far));
            for (int blockZ = fromZ; blockZ <= toZ; blockZ++) {
                for (int blockX = fromX; blockX <= toX; blockX++) {
                    int x = blockX & 15;
                    int z = blockZ & 15;
                    int ground = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                    if (ground > SEA - 3) {
                        continue;
                    }
                    double dx = blockX + 0.5 - berg.x();
                    double dz = blockZ + 0.5 - berg.z();
                    double along = (dx * berg.cos() + dz * berg.sin()) / berg.stretch();
                    double across = -dx * berg.sin() + dz * berg.cos();
                    double facet = Math.max(Math.abs(along), Math.max(Math.abs(across), 0.72 * (Math.abs(along) + Math.abs(across)))) / berg.radius();
                    facet += 0.16 * this.field.noise(blockX * 3.1, 800 + (berg.seed() & 63), blockZ * 3.1);
                    if (facet >= 1) {
                        continue;
                    }
                    double tilt = 1 + 0.35 * across / berg.radius();
                    int high = SEA + (int) Math.round(Math.max(0.6, berg.height() * tilt * Math.min(1, 1.9 * (1 - facet))));
                    int low = Math.max(ground + 1, SEA - (int) Math.round(1 + 2.2 * berg.height() * (1 - facet * facet)));
                    for (int y = low; y <= high; y++) {
                        boolean blue = this.field.noise(blockX * 2.4, y * 2.4, blockZ * 2.4) > 0.3;
                        set(blockX, y, blockZ, y == high && y > SEA + 1 && this.random.nextInt(3) > 0 ? SNOW : blue ? BLUE_ICE : ICE);
                    }
                }
            }
        }

        private BlockState get(int x, int y, int z) {
            return this.chunk.getSection(this.chunk.getSectionIndex(y)).getBlockState(x, y & 15, z);
        }

        private void put(int x, int y, int z, BlockState state) {
            LevelChunkSection section = this.chunk.getSection(this.chunk.getSectionIndex(y));
            section.setBlockState(x, y & 15, z, state, false);
        }

        private void set(int blockX, int y, int blockZ, BlockState state) {
            this.chunk.setBlockState(this.pos.set(blockX, y, blockZ), state, false);
        }
    }
}

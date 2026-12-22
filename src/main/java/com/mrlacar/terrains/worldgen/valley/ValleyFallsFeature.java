package com.mrlacar.terrains.worldgen.valley;

import com.mojang.serialization.Codec;
import com.mrlacar.terrains.worldgen.Basins;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public final class ValleyFallsFeature extends Feature<NoneFeatureConfiguration> {
    private static final int NONE = Integer.MIN_VALUE;
    private static final double POND = 4.3;
    private static final double POOL_BACK = 6.5;
    private static final double POOL_LONG = 6.0;
    private static final double POOL_WIDE = 5.4;
    private static final int CHUTE = 17;
    private static final int WIDEST = 14;
    private static final int BACK = 3;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState LIP = WATER.setValue(LiquidBlock.LEVEL, 1);
    private static final BlockState FALLING = WATER.setValue(LiquidBlock.LEVEL, 8);
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState MOSSY = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState[] BEDS = {GRAVEL, STONE, GRAVEL, COBBLESTONE, Blocks.ANDESITE.defaultBlockState(), GRAVEL, STONE, Blocks.CLAY.defaultBlockState()};
    private static final BlockState[] SHORES = {MOSS, MOSSY, STONE, MOSS, GRAVEL, MOSSY, COBBLESTONE, MOSS};

    public ValleyFallsFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        ValleyField field = ValleyField.find(RandomStateSource.of(level));
        if (field == null || field.noise() == null) {
            return false;
        }
        ChunkPos at = new ChunkPos(context.origin());
        boolean placed = false;
        for (Fall fall : field.touching(at)) {
            placed |= new Painter(level.getChunk(at.x, at.z), fall).paint();
        }
        return placed;
    }

    static int water(Fall fall, int along, int behind) {
        if (behind >= 0) {
            if (behind <= fall.length() && Math.abs(along - fall.bend(behind)) <= 1) {
                return fall.level(behind);
            }
            return behind >= fall.length() - 5 && Math.hypot(along - fall.bend(fall.length()), behind - fall.length()) <= POND ? fall.level(fall.length()) : NONE;
        }
        return pool(along, behind) <= 1 ? fall.pool() : NONE;
    }

    private static double pool(int along, int behind) {
        double b = (behind + POOL_BACK) / POOL_LONG;
        double a = along / POOL_WIDE;
        return Math.sqrt(a * a + b * b);
    }

    private static final class Painter {
        private final ChunkAccess chunk;
        private final Fall fall;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        private Painter(ChunkAccess chunk, Fall fall) {
            this.chunk = chunk;
            this.fall = fall;
        }

        private boolean paint() {
            ChunkPos at = this.chunk.getPos();
            boolean painted = false;
            for (int z = at.getMinBlockZ(); z <= at.getMaxBlockZ(); z++) {
                for (int x = at.getMinBlockX(); x <= at.getMaxBlockX(); x++) {
                    int behind = this.fall.behind(x, z);
                    int along = this.fall.along(x, z);
                    if (behind < -CHUTE - 3 || behind > this.fall.length() + POND + 6 || Math.abs(along) > WIDEST) {
                        continue;
                    }
                    painted = true;
                    if (behind >= 0) {
                        brook(x, z, along, behind);
                    } else {
                        chute(x, z, along, behind);
                    }
                }
            }
            return painted;
        }

        private void brook(int x, int z, int along, int behind) {
            int hash = hash(x, z);
            int level = water(this.fall, along, behind);
            if (behind < BACK && Math.abs(along) <= 5) {
                seal(x, z, this.fall.pool() - 2, this.fall.level(behind) - 1);
            }
            if (level != NONE) {
                Basins.pool(this.chunk, this.pos, x, z, level, behind > this.fall.length() - 3 ? 2 : 1, BEDS[hash & 7], WATER, STONE);
                int above = Math.max(water(this.fall, along, behind + 1), Math.max(water(this.fall, along + 1, behind), water(this.fall, along - 1, behind)));
                if (above > level) {
                    set(x, level + 1, z, LIP);
                }
                return;
            }
            int held = beside(along, behind);
            if (held != NONE) {
                Basins.rim(this.chunk, this.pos, x, z, held, 1, STONE);
                lower(x, z, held + (hash & 1));
                cover(x, z, SHORES[hash >> 3 & 7]);
                return;
            }
            double aside = Math.min(Math.abs(along - this.fall.bend(Math.min(behind, this.fall.length()))) - 1.0,
                    Math.hypot(along - this.fall.bend(this.fall.length()), behind - this.fall.length()) - POND);
            if (aside < 7) {
                lower(x, z, this.fall.level(behind) + 1 + (int) Math.ceil(0.8 * aside));
                if (aside < 3 && (hash & 3) == 0) {
                    cover(x, z, SHORES[hash >> 3 & 7]);
                }
            }
        }

        private int beside(int along, int behind) {
            return Math.max(Math.max(water(this.fall, along + 1, behind), water(this.fall, along - 1, behind)),
                    Math.max(water(this.fall, along, behind + 1), behind == 0 ? NONE : water(this.fall, along, behind - 1)));
        }

        private void chute(int x, int z, int along, int behind) {
            int hash = hash(x, z);
            int level = this.fall.pool();
            double q = pool(along, behind);
            if (q <= 1) {
                Basins.pool(this.chunk, this.pos, x, z, level, q < 0.6 ? 3 : 2, BEDS[hash & 7], WATER, STONE);
                if (behind == -1 && Math.abs(along) <= 1) {
                    for (int y = level + 1; y <= this.fall.lip(); y++) {
                        set(x, y, z, y == this.fall.lip() ? LIP : FALLING);
                    }
                }
                return;
            }
            boolean shore = water(this.fall, along + 1, behind) == level || water(this.fall, along - 1, behind) == level
                    || behind > -CHUTE - 3 && water(this.fall, along, Math.min(-1, behind + 1)) == level || water(this.fall, along, behind - 1) == level;
            if (shore) {
                Basins.rim(this.chunk, this.pos, x, z, level, 2, STONE);
            }
            open(x, z, along, behind, level + (shore ? hash & 1 : 1 + (hash & 1)));
            if (q < 2) {
                cover(x, z, SHORES[hash >> 3 & 7]);
            }
        }

        private void open(int x, int z, int along, int behind, int floor) {
            int ground = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
            if (behind < -CHUTE || ground <= floor) {
                return;
            }
            double high = this.fall.lip() - this.fall.pool();
            int cut = NONE;
            for (int y = ground; y > floor; y--) {
                double share = (y - this.fall.pool()) / high;
                if (Math.abs(along) < 8.5 - 4.5 * share) {
                    set(x, y, z, AIR);
                    cut = y;
                }
            }
            if (cut != NONE && cut == floor + 1) {
                set(x, floor, z, SHORES[hash(x, z) >> 6 & 7]);
            }
        }

        private void seal(int x, int z, int from, int to) {
            for (int y = from; y <= to; y++) {
                BlockState old = this.chunk.getBlockState(this.pos.set(x, y, z));
                if (old.isAir() || !old.getFluidState().isEmpty()) {
                    this.chunk.setBlockState(this.pos, STONE, false);
                }
            }
        }

        private void lower(int x, int z, int limit) {
            int ground = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15);
            if (ground <= limit) {
                return;
            }
            for (int y = ground; y > limit; y--) {
                set(x, y, z, AIR);
            }
            BlockState top = this.chunk.getBlockState(this.pos.set(x, limit, z));
            if (top.is(BlockTags.DIRT)) {
                this.chunk.setBlockState(this.pos, GRASS, false);
            }
        }

        private void cover(int x, int z, BlockState state) {
            for (int y = this.chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15) + 1, low = y - 80; y > low; y--) {
                BlockState old = this.chunk.getBlockState(this.pos.set(x, y, z));
                if (!old.getFluidState().isEmpty()) {
                    return;
                }
                if (!old.isAir() && !old.canBeReplaced()) {
                    this.chunk.setBlockState(this.pos, state, false);
                    return;
                }
            }
        }

        private void set(int x, int y, int z, BlockState state) {
            this.chunk.setBlockState(this.pos.set(x, y, z), state, false);
        }

        private static int hash(int x, int z) {
            return HashCommon.mix(x * 0x1F1F1F1F ^ z * 0x2545F491) >>> 4;
        }
    }
}

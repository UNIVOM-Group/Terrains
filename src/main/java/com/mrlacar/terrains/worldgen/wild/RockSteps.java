package com.mrlacar.terrains.worldgen.wild;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import javax.annotation.Nullable;

import java.util.Map;

public final class RockSteps {
    public static final TagKey<Biome> FULL = TagKey.create(Registries.BIOME, Terrains.id("rock_steps"));
    public static final TagKey<Biome> GENTLE = TagKey.create(Registries.BIOME, Terrains.id("gentle_rock_steps"));
    private static final int SEA = 63;
    private static final int SKY = QuartPos.fromBlock(300);
    private static final int BLUR = 2;
    private static final int QUARTS = 4 + 2 * BLUR;
    private static final int POINTS = 16 / WildColumns.GRID + 1;
    private static final float GENTLE_SHARE = 0.6f;
    private static final double LOW_STEP = 4.5;
    private static final double HIGH_STEP = 8.5;
    private static final double WALL = 0.28;
    private static final double SEEN = 0.3;
    private static final int SWAY_CHANNEL = 160;
    private static final int KIND_CHANNEL = 161;
    private static final int FINE_CHANNEL = 162;
    private static final double BUILT_REACH = 12;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState DIORITE = Blocks.DIORITE.defaultBlockState();
    private static final BlockState GRANITE = Blocks.GRANITE.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState MOSSY = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState[] MILD_ROCKS = {STONE, STONE, ANDESITE, STONE, TUFF, ANDESITE, STONE, STONE};
    private static final BlockState[] COLD_ROCKS = {STONE, STONE, ANDESITE, STONE, STONE, DIORITE, STONE, ANDESITE};
    private static final BlockState[] DRY_ROCKS = {GRANITE, STONE, GRANITE, GRANITE, ANDESITE, GRANITE, STONE, GRANITE};
    private static final BlockState[] MILD_SCREE = {GRAVEL, COBBLESTONE, STONE, MOSSY, GRAVEL, ANDESITE, COARSE_DIRT, COBBLESTONE};
    private static final BlockState[] COLD_SCREE = {GRAVEL, COBBLESTONE, STONE, ANDESITE, GRAVEL, STONE, GRAVEL, COBBLESTONE};
    private static final BlockState[] DRY_SCREE = {GRAVEL, GRANITE, COARSE_DIRT, GRANITE, GRAVEL, STONE, COARSE_DIRT, GRANITE};

    private RockSteps() {
    }

    public static boolean rocky(Holder<Biome> biome) {
        return biome.is(FULL) || biome.is(GENTLE);
    }

    public static void cut(ChunkAccess chunk, RandomState random, BiomeManager biomes, @Nullable StructureManager structures) {
        ChunkPos at = chunk.getPos();
        int minX = at.getMinBlockX();
        int minZ = at.getMinBlockZ();
        float[] strength = strength(biomes, minX, minZ);
        if (strength == null) {
            return;
        }
        int[] tops = new int[256];
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int i = 0; i < 256; i++) {
            tops[i] = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, i & 15, i >> 4);
            low = Math.min(low, tops[i]);
            high = Math.max(high, tops[i]);
        }
        if (high - low < 3 || high <= SEA + 2) {
            return;
        }
        boolean[] built = built(structures, at);
        NormalNoise noise = random.getOrCreateNoise(WildFeatures.NOISE);
        float[] sway = WildColumns.grid(noise, minX, minZ, 46, SWAY_CHANNEL);
        float[] kinds = WildColumns.grid(noise, minX, minZ, 120, KIND_CHANNEL);
        float[] fine = WildColumns.grid(noise, minX, minZ, 11, FINE_CHANNEL);
        float warmth = biomes.getNoiseBiomeAtQuart(QuartPos.fromBlock(minX + 8), SKY, QuartPos.fromBlock(minZ + 8)).value().getBaseTemperature();
        BlockState[] rocks = warmth > 1 ? DRY_ROCKS : warmth < 0.3f ? COLD_ROCKS : MILD_ROCKS;
        BlockState[] scree = warmth > 1 ? DRY_SCREE : warmth < 0.3f ? COLD_SCREE : MILD_SCREE;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 256; i++) {
            int x = i & 15;
            int z = i >> 4;
            int top = tops[i];
            double share = WildColumns.at(strength, x, z) * Math.min(1, (top - SEA - 2) / 8.0);
            if (share < 0.08) {
                continue;
            }
            double slope = slope(tops, x, z);
            share *= smooth((slope - 0.22) / 0.26) * (1 - smooth((slope - 2.4) / 1.2));
            if (built != null) {
                share *= beside(built, x, z);
            }
            if (share < 0.08) {
                continue;
            }
            double kind = WildColumns.at(kinds, x, z);
            double small = share * smooth((kind + 0.1) / 0.16);
            double big = share * smooth((-kind - 0.14) / 0.16);
            if (Math.max(small, big) < 0.08) {
                continue;
            }
            double phase = 3.4 * WildColumns.at(sway, x, z) + 0.9 * WildColumns.at(fine, x, z);
            double step = small > big ? LOW_STEP : HIGH_STEP;
            double t = (top + phase) / step;
            double f = t - Math.floor(t);
            double part = Math.max(small, big);
            int now = top + (int) Math.round(part * step * (smooth((f - 0.5 + WALL / 2) / WALL) - f));
            double beyond = (f - 0.5) * step;
            double near = 1.5 * slope + 0.4;
            boolean lip = part > SEEN && beyond >= 0 && beyond < near;
            boolean foot = part > SEEN && beyond < 0 && beyond > -near;
            if (now == top && !lip && !foot) {
                continue;
            }
            int hash = HashCommon.mix((minX + x) * 0x1F1F1F1F ^ (minZ + z) * 0x2545F491);
            shape(chunk, pos, minX + x, minZ + z, top, now, lip, foot, step, rocks, scree, (int) Math.round(2 * phase), hash);
        }
    }

    private static void shape(ChunkAccess chunk, BlockPos.MutableBlockPos pos, int x, int z, int top, int now, boolean lip, boolean foot, double step,
                              BlockState[] rocks, BlockState[] scree, int sway, int hash) {
        BlockState surface = chunk.getBlockState(pos.set(x, top, z));
        BlockState under = chunk.getBlockState(pos.set(x, top - 1, z));
        if (surface.isAir() || under.isAir() || !chunk.getBlockState(pos.set(x, top + 1, z)).getFluidState().isEmpty()) {
            return;
        }
        for (int y = Math.min(top, now) - 1; y < top; y++) {
            BlockState old = chunk.getBlockState(pos.set(x, y, z));
            if (old.isAir() || !old.getFluidState().isEmpty()) {
                return;
            }
        }
        boolean earth = under.is(BlockTags.DIRT) || under.is(Blocks.SNOW_BLOCK) || under.is(Blocks.GRAVEL) || under.is(GroundBlocks.LOOSE);
        for (int y = now + 1; y <= top; y++) {
            chunk.setBlockState(pos.set(x, y, z), AIR, false);
        }
        for (int y = top; y < now; y++) {
            chunk.setBlockState(pos.set(x, y, z), rock(rocks, y, sway), false);
        }
        if (lip) {
            for (int y = now - 1; y >= now - step - 2; y--) {
                BlockState old = chunk.getBlockState(pos.set(x, y, z));
                if (soft(old)) {
                    chunk.setBlockState(pos, rock(rocks, y, sway), false);
                }
            }
            chunk.setBlockState(pos.set(x, now, z), (hash & 7) < 3 ? rock(rocks, now, sway) : surface, false);
            return;
        }
        if (now != top && earth) {
            chunk.setBlockState(pos.set(x, now - 1, z), under, false);
        }
        chunk.setBlockState(pos.set(x, now, z), foot && (hash & 15) < (surface.is(Blocks.SNOW_BLOCK) ? 4 : 8) ? scree[hash >>> 8 & 7] : surface, false);
    }

    private static boolean soft(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY) || state.is(Blocks.SNOW_BLOCK)
                || state.is(GroundBlocks.LOOSE);
    }

    private static BlockState rock(BlockState[] rocks, int y, int sway) {
        return rocks[HashCommon.mix(Math.floorDiv(y * 2 + sway, 5)) & 7];
    }

    private static double slope(int[] tops, int x, int z) {
        int west = Math.max(0, x - 3);
        int east = Math.min(15, x + 3);
        int north = Math.max(0, z - 3);
        int south = Math.min(15, z + 3);
        double dx = (tops[z << 4 | east] - tops[z << 4 | west]) / (double) (east - west);
        double dz = (tops[south << 4 | x] - tops[north << 4 | x]) / (double) (south - north);
        return Math.sqrt(dx * dx + dz * dz);
    }

    @Nullable
    private static float[] strength(BiomeManager biomes, int minX, int minZ) {
        int qx0 = QuartPos.fromBlock(minX) - BLUR;
        int qz0 = QuartPos.fromBlock(minZ) - BLUR;
        float[] shares = new float[QUARTS * QUARTS];
        boolean any = false;
        Holder<Biome> last = null;
        float share = 0;
        for (int j = 0; j < QUARTS; j++) {
            for (int i = 0; i < QUARTS; i++) {
                Holder<Biome> biome = biomes.getNoiseBiomeAtQuart(qx0 + i, SKY, qz0 + j);
                if (biome != last) {
                    last = biome;
                    share = biome.is(FULL) ? 1 : biome.is(GENTLE) ? GENTLE_SHARE : 0;
                }
                shares[j * QUARTS + i] = share;
                any |= share > 0;
            }
        }
        if (!any) {
            return null;
        }
        float[] grid = new float[POINTS * POINTS];
        for (int j = 0; j < POINTS; j++) {
            for (int i = 0; i < POINTS; i++) {
                float sum = 0;
                for (int b = 0; b < 2 * BLUR; b++) {
                    for (int a = 0; a < 2 * BLUR; a++) {
                        sum += shares[(j + b) * QUARTS + i + a];
                    }
                }
                grid[j * POINTS + i] = sum / (4 * BLUR * BLUR);
            }
        }
        return grid;
    }

    @Nullable
    private static boolean[] built(@Nullable StructureManager structures, ChunkPos at) {
        if (structures == null) {
            return null;
        }
        boolean[] built = null;
        for (int k = 0; k < 9; k++) {
            BlockPos middle = new BlockPos(at.getMinBlockX() + 8 + 16 * (k % 3 - 1), 0, at.getMinBlockZ() + 8 + 16 * (k / 3 - 1));
            for (Map.Entry<Structure, LongSet> entry : structures.getAllStructuresAt(middle).entrySet()) {
                if (!entry.getValue().isEmpty() && entry.getKey().step() == GenerationStep.Decoration.SURFACE_STRUCTURES) {
                    built = built == null ? new boolean[9] : built;
                    built[k] = true;
                }
            }
        }
        return built;
    }

    private static double beside(boolean[] built, int x, int z) {
        double nearest = BUILT_REACH;
        for (int k = 0; k < 9; k++) {
            if (built[k]) {
                int minX = 16 * (k % 3 - 1);
                int minZ = 16 * (k / 3 - 1);
                double dx = x - Mth.clamp(x, minX, minX + 15);
                double dz = z - Mth.clamp(z, minZ, minZ + 15);
                nearest = Math.min(nearest, Math.sqrt(dx * dx + dz * dz));
            }
        }
        return smooth(nearest / BUILT_REACH);
    }

    private static double smooth(double t) {
        double k = Mth.clamp(t, 0, 1);
        return k * k * (3 - 2 * k);
    }
}

package com.mrlacar.terrains.worldgen.volcano;

import com.mrlacar.terrains.worldgen.GroundBlocks;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.List;

public final class VolcanicGround {
    public static final double SHARE = 0.84;
    static final double FALL = 1.4;
    static final double SPREAD = 5.6;
    static final double JITTER = 0.34;
    static final double JITTER_FADES = 0.35;
    static final double FLOWS_OVERGROWN = 0.95;
    static final int DEPTH = 3;
    static final int SHORE = 64;
    static final int SHALLOW = 10;
    static final double SHORE_SHARE = 1.2;
    static final double SHORE_FALL = 0.7;
    static final double ROCK_PART = 0.26;
    static final double PUMICE_FROM = 0.46;
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
    private static final BlockState ASH = GroundBlocks.ASH;
    private static final BlockState PUMICE = GroundBlocks.PUMICE;
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState BASALT = Blocks.BASALT.defaultBlockState();
    private static final BlockState BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState();

    private VolcanicGround() {
    }

    public static void paint(ChunkAccess access, RandomState randomState) {
        VolcanoField field = VolcanoField.find(randomState.getOrCreateNoise(VolcanoField.NOISE));
        NormalNoise noise = field == null ? null : field.noise();
        if (noise == null) {
            return;
        }
        ChunkPos chunk = access.getPos();
        List<Volcano> near = field.near(chunk);
        if (near.isEmpty()) {
            return;
        }
        RandomSource random = RandomSource.create(chunk.toLong() * 0x9E3779B97F4A7C15L ^ near.get(0).seed());
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = chunk.getMinBlockX() + x;
                int blockZ = chunk.getMinBlockZ() + z;
                int top = access.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
                if (top < access.getMinBuildHeight() || top >= access.getMaxBuildHeight()) {
                    continue;
                }
                BlockState surface = access.getSection(access.getSectionIndex(top)).getBlockState(x, top & 15, z);
                boolean wet = !surface.getFluidState().isEmpty();
                if (wet) {
                    int floor = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                    if (top - floor > SHALLOW || floor < access.getMinBuildHeight()) {
                        continue;
                    }
                    top = floor;
                    surface = access.getSection(access.getSectionIndex(top)).getBlockState(x, top & 15, z);
                }
                boolean shore = top <= SHORE && (surface.is(BlockTags.SAND) || surface.is(Blocks.GRAVEL)) && (wet || coast(access, blockX, top, blockZ));
                if (wet ? !shore : !soil(surface)) {
                    continue;
                }
                BlockState cover = null;
                for (Volcano volcano : near) {
                    cover = cover(volcano, field, noise, random, blockX, blockZ, shore);
                    if (cover != null) {
                        break;
                    }
                }
                if (cover != null) {
                    lay(access, x, z, top, cover);
                }
            }
        }
    }

    private static boolean coast(ChunkAccess access, int x, int y, int z) {
        Holder<Biome> biome = access.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
        return biome.is(BiomeTags.IS_BEACH) || biome.is(BiomeTags.IS_RIVER) || biome.is(BiomeTags.IS_OCEAN);
    }

    public static boolean covers(VolcanoField field, int x, int z) {
        NormalNoise noise = field.noise();
        if (noise == null) {
            return false;
        }
        for (Volcano volcano : field.near(new ChunkPos(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z)))) {
            double dx = x - volcano.x();
            double dz = z - volcano.z();
            double angle = Math.atan2(dz, dx);
            if (Math.sqrt(dx * dx + dz * dz) - volcano.radiusAt(angle) < volcano.highland().reachAt(angle) && !ownBiome(volcano, field, noise, x, z)) {
                return true;
            }
        }
        return false;
    }

    private static boolean ownBiome(Volcano volcano, VolcanoField field, NormalNoise noise, int x, int z) {
        if (volcano.inBiome(x - volcano.x(), z - volcano.z(), noise, x, z)) {
            return true;
        }
        for (VolcanoMesa mesa : volcano.mesas(field)) {
            if (mesa.inBiome(noise, x, z)) {
                return true;
            }
        }
        return false;
    }

    private static void lay(ChunkAccess access, int x, int z, int top, BlockState cover) {
        int depth = cover == COARSE_DIRT ? 1 : DEPTH;
        for (int y = top; y > top - depth && y >= access.getMinBuildHeight(); y--) {
            LevelChunkSection section = access.getSection(access.getSectionIndex(y));
            if (!soil(section.getBlockState(x, y & 15, z))) {
                return;
            }
            section.setBlockState(x, y & 15, z, cover);
        }
    }

    public static boolean soil(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.STONE) || state.is(Blocks.SNOW_BLOCK)
                || state.is(GroundBlocks.LOOSE) || state.is(BlockTags.TERRACOTTA) || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE);
    }

    @Nullable
    private static BlockState cover(Volcano volcano, VolcanoField field, NormalNoise noise, RandomSource random, int x, int z, boolean shore) {
        double dx = x - volcano.x();
        double dz = z - volcano.z();
        double r = Math.sqrt(dx * dx + dz * dz);
        double angle = Math.atan2(dz, dx);
        double beyond = r - volcano.radiusAt(angle);
        VolcanoHighland highland = volcano.highland();
        double u = beyond / highland.reachAt(angle);
        if (u >= 1 || ownBiome(volcano, field, noise, x, z)) {
            return null;
        }
        double outward = Mth.clamp(u, 0, 1);
        Volcano.Cone cinder = highland.cinderAt(dx, dz);
        if (cinder != null) {
            double n = noise.getValue(x * 3.0, 3400.0, z * 3.0);
            return n > 0.22 ? BASALT : n > -0.2 ? ASH : n > -0.42 ? TUFF : PUMICE;
        }
        double fine = noise.getValue(x * 4.6, 3550.0, z * 4.6);
        if (highland.flowAt(beyond, r, angle) != null && 0.5 + 0.5 * fine > FLOWS_OVERGROWN * outward - 0.08) {
            return noise.getValue(x * 3.0, 3700.0, z * 3.0) > 0.02 ? BASALT : BLACKSTONE;
        }
        double share = shore ? SHORE_SHARE * Math.pow(1 - outward, SHORE_FALL) : SHARE * Math.pow(1 - outward, FALL);
        double patch = noise.getValue(x * 1.5, 3850.0, z * 1.5) + 0.4 * fine;
        double rank = 1 / (1 + Math.exp(-SPREAD * patch)) + JITTER * Math.min(1, share / JITTER_FADES) * (random.nextDouble() - 0.5);
        if (rank >= share) {
            return null;
        }
        if (shore) {
            return GroundBlocks.BLACK_SAND;
        }
        double kind = 0.5 + 0.5 * Mth.clamp(noise.getValue(x * 1.1, 4000.0, z * 1.1) * 1.6, -1, 1) + 0.32 * (random.nextDouble() - 0.5);
        double rocky = Mth.lerp(outward, 0.58, 0.3);
        if (kind >= rocky + 0.24) {
            return COARSE_DIRT;
        }
        if (noise.getValue(x * 2.4, 4150.0, z * 2.4) > PUMICE_FROM) {
            return PUMICE;
        }
        return kind < rocky - ROCK_PART ? TUFF : ASH;
    }
}

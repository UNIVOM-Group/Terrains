package com.mrlacar.terrains.worldgen;

import com.mrlacar.terrains.worldgen.caves.CaveTable;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkAccess;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Function;

public final class GroundBlend implements Function<BlockPos, Holder<Biome>> {
    private static final int Y = CaveTable.SURFACE_SAMPLE_Y;
    private static final int RING = 12;
    private static final int STEP = 8;
    private static final int SAMPLES = (16 + 2 * RING) / STEP + 1;
    private static final double WIDE = 9;
    private static final double WIDE_REACH = 5.5;
    private static final double SMALL = 3.4;
    private static final double SMALL_REACH = 3;
    private static final double SPECK_REACH = 1.4;
    private static final int STEEP = 3;
    private static final Set<ResourceKey<Biome>> LAYERED = Set.of(Biomes.ERODED_BADLANDS, Biomes.BADLANDS, Biomes.WOODED_BADLANDS, TerrainsBiomes.DESERT_CANYON,
            TerrainsBiomes.DESERT_SPIRES, TerrainsBiomes.PAINTED_HILLS, TerrainsBiomes.HOODOOS, TerrainsBiomes.HOT_SPRING_MESA, TerrainsBiomes.VOLCANO,
            TerrainsBiomes.ALIEN_CRATER);

    private final Function<BlockPos, Holder<Biome>> biomes;
    private final Holder<Biome>[] around;
    private final boolean mixed;
    private final BlockPos.MutableBlockPos moved = new BlockPos.MutableBlockPos();
    @Nullable
    private final byte[] moves;
    private final int minX;
    private final int minZ;

    @SuppressWarnings("unchecked")
    public GroundBlend(ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes) {
        this.biomes = biomes;
        this.minX = chunk.getPos().getMinBlockX();
        this.minZ = chunk.getPos().getMinBlockZ();
        this.around = new Holder[SAMPLES * SAMPLES];
        boolean mixed = false;
        boolean layered = false;
        for (int i = 0; i < this.around.length; i++) {
            Holder<Biome> biome = biomes.apply(this.moved.set(this.minX - RING + i % SAMPLES * STEP, Y, this.minZ - RING + i / SAMPLES * STEP));
            this.around[i] = biome;
            mixed |= biome != this.around[0];
            layered |= biome.is(LAYERED::contains);
        }
        this.mixed = mixed;
        this.moves = mixed ? moves(chunk, layered) : null;
    }

    public static Function<BlockPos, Holder<Biome>> of(ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes) {
        GroundBlend blend = new GroundBlend(chunk, biomes);
        return blend.mixed ? blend : biomes;
    }

    private byte[] moves(ChunkAccess chunk, boolean layered) {
        byte[] moves = new byte[512];
        int[] tops = ChunkGrid.tops(chunk);
        for (int i = 0; i < 256; i++) {
            int x = i & 15;
            int z = i >> 4;
            if (tops[i] - ChunkGrid.lowest(tops, x, z) >= STEEP) {
                continue;
            }
            int blockX = this.minX + x;
            int blockZ = this.minZ + z;
            if (layered) {
                Holder<Biome> own = this.biomes.apply(this.moved.set(blockX, Y, blockZ));
                boolean edge = x == 0 || z == 0 || x == 15 || z == 15;
                if (own.is(Biomes.ERODED_BADLANDS) || edge && own.is(LAYERED::contains)) {
                    continue;
                }
            }
            int speck = HashCommon.mix(blockX * 0x1F1F1F1F ^ blockZ * 0x2545F491);
            moves[2 * i] = (byte) Math.round(WIDE_REACH * noise(blockX / WIDE, blockZ / WIDE, 0x3C6EF35F) + SMALL_REACH * noise(blockX / SMALL, blockZ / SMALL, 0x19660D)
                    + SPECK_REACH * ((speck >>> 4 & 255) / 127.5 - 1));
            moves[2 * i + 1] = (byte) Math.round(WIDE_REACH * noise(blockX / WIDE, blockZ / WIDE, 0x5BD1E995) + SMALL_REACH * noise(blockX / SMALL, blockZ / SMALL, 0x27D4EB2F)
                    + SPECK_REACH * ((speck >>> 14 & 255) / 127.5 - 1));
        }
        return moves;
    }

    private static double noise(double x, double z, int salt) {
        int cellX = (int) Math.floor(x);
        int cellZ = (int) Math.floor(z);
        double fx = x - cellX;
        double fz = z - cellZ;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double near = node(cellX, cellZ, salt) + fx * (node(cellX + 1, cellZ, salt) - node(cellX, cellZ, salt));
        double far = node(cellX, cellZ + 1, salt) + fx * (node(cellX + 1, cellZ + 1, salt) - node(cellX, cellZ + 1, salt));
        return near + fz * (far - near);
    }

    private static double node(int cellX, int cellZ, int salt) {
        return (HashCommon.mix(cellX * 0x2C1B3C6D ^ cellZ * 0x297A2D39 ^ salt) >>> 6 & 1023) / 511.5 - 1;
    }

    @Override
    public Holder<Biome> apply(BlockPos pos) {
        if (this.moves == null) {
            return this.biomes.apply(pos);
        }
        int i = (pos.getZ() & 15) << 4 | pos.getX() & 15;
        return this.biomes.apply(this.moved.set(pos.getX() + this.moves[2 * i], pos.getY(), pos.getZ() + this.moves[2 * i + 1]));
    }

    @Nullable
    @SafeVarargs
    public final byte[] kinds(ResourceKey<Biome>... wanted) {
        boolean near = false;
        for (Holder<Biome> biome : this.around) {
            near |= kind(biome, wanted) > 0;
        }
        if (!near) {
            return null;
        }
        byte[] kinds = new byte[256];
        if (!this.mixed) {
            Arrays.fill(kinds, kind(this.around[0], wanted));
            return kinds;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean any = false;
        for (int i = 0; i < 256; i++) {
            kinds[i] = kind(apply(pos.set(this.minX + (i & 15), Y, this.minZ + (i >> 4))), wanted);
            any |= kinds[i] > 0;
        }
        return any ? kinds : null;
    }

    private static byte kind(Holder<Biome> biome, ResourceKey<Biome>[] wanted) {
        for (int k = 0; k < wanted.length; k++) {
            if (biome.is(wanted[k])) {
                return (byte) (k + 1);
            }
        }
        return 0;
    }
}

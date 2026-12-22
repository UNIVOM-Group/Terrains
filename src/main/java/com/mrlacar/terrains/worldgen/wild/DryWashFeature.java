package com.mrlacar.terrains.worldgen.wild;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.worldgen.RandomStateSource;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class DryWashFeature extends Feature<DryWashFeature.Config> {
    public record Config(HolderSet<Biome> biomes, int spacing, float width, int channel, float presence, HolderSet<Block> replace,
                         BlockStateProvider bed, BlockStateProvider bank, HolderSet<PlacedFeature> plants, float plantChance) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                RegistryCodecs.homogeneousList(Registries.BIOME).fieldOf("biomes").forGetter(Config::biomes),
                Codec.intRange(64, 1024).fieldOf("spacing").forGetter(Config::spacing),
                Codec.floatRange(1, 6).fieldOf("width").forGetter(Config::width),
                Codec.intRange(0, 255).fieldOf("channel").forGetter(Config::channel),
                Codec.floatRange(-1, 1).fieldOf("presence").forGetter(Config::presence),
                RegistryCodecs.homogeneousList(Registries.BLOCK).fieldOf("replace").forGetter(Config::replace),
                BlockStateProvider.CODEC.fieldOf("bed").forGetter(Config::bed),
                BlockStateProvider.CODEC.fieldOf("bank").forGetter(Config::bank),
                PlacedFeature.LIST_CODEC.optionalFieldOf("plants", HolderSet.direct()).forGetter(Config::plants),
                Codec.floatRange(0, 1).optionalFieldOf("plant_chance", 0f).forGetter(Config::plantChance)
        ).apply(instance, Config::new));
    }

    private static final double BANK = 2.2;
    private static final double SLACK = 0.45;
    private static final double TYPICAL_SLOPE = 2.6;
    private static final double PRESENCE_SCALE = 900;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    public DryWashFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> context) {
        WorldGenLevel level = context.level();
        Config config = context.config();
        int minX = context.origin().getX() & ~15;
        int minZ = context.origin().getZ() & ~15;
        WildColumns.Cover cover = WildColumns.cover(level, minX, minZ, config.biomes());
        if (cover == WildColumns.Cover.NONE) {
            return false;
        }
        NormalNoise noise = RandomStateSource.of(level).getOrCreateNoise(WildFeatures.NOISE);
        float[] line = WildColumns.grid(noise, minX, minZ, config.spacing(), config.channel());
        double least = SLACK * TYPICAL_SLOPE / config.spacing();
        double reach = config.width() + BANK;
        if (!WildColumns.near(line, least, reach)) {
            return false;
        }
        if (WildFeatures.noise(noise, minX + 8, minZ + 8, PRESENCE_SCALE, config.channel() + 1) < config.presence() || WildBlocks.surfaceStructure(level, minX + 8, minZ + 8, 8)) {
            return false;
        }
        RandomSource random = context.random();
        int sea = context.chunkGenerator().getSeaLevel();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        IntArrayList banks = new IntArrayList();
        boolean placed = false;
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                double off = Math.abs(WildColumns.at(line, dx, dz)) / Math.max(least, WildColumns.slope(line, dx, dz)) + 0.5 * (random.nextDouble() - 0.5);
                if (off > reach) {
                    continue;
                }
                int x = minX + dx;
                int z = minZ + dz;
                int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
                at.set(x, top, z);
                while (level.getBlockState(at).is(Blocks.CACTUS)) {
                    at.move(0, -1, 0);
                }
                top = at.getY();
                if (!level.getBlockState(at).is(config.replace()) || !level.getFluidState(at.above()).isEmpty()
                        || cover == WildColumns.Cover.MIXED && !config.biomes().contains(level.getBiome(at.above()))) {
                    continue;
                }
                if (off >= config.width()) {
                    if (random.nextInt(3) > 0) {
                        level.setBlock(at, config.bank().getState(random, at), 2);
                        WildBlocks.clearLoose(level, at.set(x, top + 1, z));
                        placed = true;
                    }
                    banks.add(dz << 4 | dx);
                    continue;
                }
                int depth = dry(level, at, top, sea) ? off < 0.55 * config.width() ? 2 : 1 : 0;
                for (int y = top; y > top - depth; y--) {
                    level.setBlock(at.set(x, y, z), AIR, 2);
                }
                level.setBlock(at.set(x, top - depth, z), config.bed().getState(random, at), 2);
                for (int y = top + 1; y <= top + 4 && !level.getBlockState(at.set(x, y, z)).isAir(); y++) {
                    if (!WildBlocks.free(level.getBlockState(at)) && !level.getBlockState(at).is(Blocks.CACTUS)) {
                        break;
                    }
                    WildBlocks.clearPlant(level, at);
                }
                placed = true;
            }
        }
        if (!banks.isEmpty() && config.plants().size() > 0 && random.nextFloat() < config.plantChance()) {
            int spot = banks.getInt(random.nextInt(banks.size()));
            int x = minX + (spot & 15);
            int z = minZ + (spot >> 4);
            config.plants().getRandomElement(random).ifPresent(plant -> plant.value().place(level, context.chunkGenerator(), random,
                    new BlockPos(x, level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z), z)));
        }
        return placed;
    }

    private static boolean dry(WorldGenLevel level, BlockPos.MutableBlockPos at, int top, int sea) {
        if (top - 2 <= sea) {
            return false;
        }
        int x = at.getX();
        int z = at.getZ();
        boolean dry = level.getFluidState(at.set(x, top - 2, z)).isEmpty() && level.getBlockState(at).isSolidRender(level, at);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int y = top; y > top - 3 && dry; y--) {
                dry = level.getFluidState(at.set(x + side.getStepX(), y, z + side.getStepZ())).isEmpty();
            }
        }
        at.set(x, top, z);
        return dry;
    }
}

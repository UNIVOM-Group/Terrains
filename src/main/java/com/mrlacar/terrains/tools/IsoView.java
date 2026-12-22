package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.TerrainShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class IsoView {
    private static final Map<Block, Integer> COLORS = new HashMap<>();
    private static final int SKY = 0xBFD6EA;

    static {
        COLORS.put(Blocks.OAK_LEAVES, 0x4E7F2A);
        COLORS.put(Blocks.DARK_OAK_LEAVES, 0x3F6A22);
        COLORS.put(Blocks.SPRUCE_LEAVES, 0x3E5F3E);
        COLORS.put(Blocks.BIRCH_LEAVES, 0x6F9440);
        COLORS.put(Blocks.ACACIA_LEAVES, 0x6B8F2E);
        COLORS.put(Blocks.JUNGLE_LEAVES, 0x3F8A20);
        COLORS.put(Blocks.AZALEA_LEAVES, 0x5C7A33);
        COLORS.put(Blocks.OAK_LOG, 0x6B5434);
        COLORS.put(Blocks.OAK_WOOD, 0x6B5434);
        COLORS.put(Blocks.DARK_OAK_LOG, 0x3E2C17);
        COLORS.put(Blocks.DARK_OAK_WOOD, 0x3E2C17);
        COLORS.put(Blocks.SPRUCE_LOG, 0x3F2B17);
        COLORS.put(Blocks.SPRUCE_WOOD, 0x3F2B17);
        COLORS.put(Blocks.STRIPPED_SPRUCE_LOG, 0x735A35);
        COLORS.put(Blocks.STRIPPED_SPRUCE_WOOD, 0x735A35);
        COLORS.put(Blocks.BIRCH_LOG, 0xD8D6CF);
        COLORS.put(Blocks.BIRCH_WOOD, 0xD8D6CF);
        COLORS.put(Blocks.STRIPPED_BIRCH_LOG, 0xC5B077);
        COLORS.put(Blocks.STRIPPED_BIRCH_WOOD, 0xC5B077);
        COLORS.put(Blocks.ACACIA_LOG, 0x676157);
        COLORS.put(Blocks.ACACIA_WOOD, 0x676157);
        COLORS.put(Blocks.MANGROVE_LOG, 0x544429);
        COLORS.put(Blocks.JUNGLE_LOG, 0x554419);
        COLORS.put(Blocks.JUNGLE_WOOD, 0x554419);
        COLORS.put(Blocks.TERRACOTTA, 0x985E43);
        COLORS.put(Blocks.ORANGE_TERRACOTTA, 0xA15325);
        COLORS.put(Blocks.YELLOW_TERRACOTTA, 0xBA8523);
        COLORS.put(Blocks.WHITE_TERRACOTTA, 0xD1B2A1);
        COLORS.put(Blocks.LIGHT_GRAY_TERRACOTTA, 0x876A61);
        COLORS.put(Blocks.RED_TERRACOTTA, 0x8F3D2E);
        COLORS.put(Blocks.BROWN_TERRACOTTA, 0x4D3323);
        COLORS.put(Blocks.GRAY_TERRACOTTA, 0x392A23);
        COLORS.put(Blocks.PINK_TERRACOTTA, 0xA14E4E);
        COLORS.put(Blocks.SMOOTH_SANDSTONE, 0xE0D6AA);
        COLORS.put(Blocks.PACKED_MUD, 0x8E6B50);
        COLORS.put(Blocks.COBBLESTONE, 0x7F7F7F);
        COLORS.put(Blocks.MOSSY_COBBLESTONE, 0x6E775F);
        COLORS.put(Blocks.SMOKER, 0x555049);
    }

    private IsoView() {
    }

    private static int color(BlockState state) {
        Integer own = COLORS.get(state.getBlock());
        return own != null ? own : BlockPalette.color(state);
    }

    static String run(RegistryAccess access, Path folder) throws IOException {
        long start = System.nanoTime();
        StringBuilder out = new StringBuilder();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        Decorator decorator = new Decorator(generator, access);
        long seed = Long.getLong("terrains.view.seed", TerrainsCheck.FIXED_SEEDS[0]);
        int scale = Integer.getInteger("terrains.view.scale", 4);
        GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
        CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
        int number = 0;
        for (String spec : System.getProperty("terrains.view", "").split(";")) {
            if (spec.isBlank()) {
                continue;
            }
            String[] parts = spec.trim().split(":");
            String name = parts[0];
            int size = parts.length > 2 ? Integer.parseInt(parts[2]) : 112;
            int x;
            int z;
            if (parts.length > 1 && parts[1].contains(",")) {
                x = Integer.parseInt(parts[1].split(",")[0]);
                z = Integer.parseInt(parts[1].split(",")[1]);
            } else if (name.startsWith("foot")) {
                int[] foot = foot(probe, parts.length > 1 && !parts[1].isBlank() ? Integer.parseInt(parts[1]) : 0, size);
                if (foot == null) {
                    out.append(name).append(": not found\n");
                    continue;
                }
                x = foot[0];
                z = foot[1];
            } else {
                int from = parts.length > 1 && !parts[1].isBlank() ? Integer.parseInt(parts[1]) : 0;
                ResourceLocation id = name.contains("minecraft_") ? new ResourceLocation(name.substring(10)) : Terrains.id(name);
                var found = ((MultiNoiseBiomeSource) generator.getBiomeSource()).findClosestBiome3d(new BlockPos(from, 80, from), 12000, 32, 64, holder -> holder.is(id),
                        probe.random().sampler(), LocateCheck.heightsOnly(heights));
                if (found == null) {
                    out.append(name).append(": not found\n");
                    continue;
                }
                x = found.getFirst().getX();
                z = found.getFirst().getZ();
            }
            GeneratedArea area = GeneratedArea.generate(carved, Boolean.getBoolean("terrains.view.bare") ? null : decorator::decorate, access, probe, seed, x - size / 2, z - size / 2, x + size / 2 - 1, z + size / 2 - 1);
            Path file = folder.resolve(String.format(Locale.ROOT, "%02d-%s.png", number++, name));
            draw(area, heights, scale, file);
            out.append(String.format(Locale.ROOT, "%s at %d %d, %d wide, %.1f ms a chunk: %s%n", name, x, z, size, area.decorateMillis(), file.getFileName()));
        }
        for (String id : System.getProperty("terrains.view.plot", "").split(",")) {
            if (!id.isBlank()) {
                out.append(plot(access, carved, probe, heights, seed, new ResourceLocation(id.trim()), folder, number++));
            }
        }
        return out.append(String.format(Locale.ROOT, "%.0f s%n", (System.nanoTime() - start) / 1e9)).toString();
    }

    private static int[] foot(GeneratorProbe probe, int from, int size) {
        DensityFunction depth = probe.random().router().depth();
        int half = size * 7 / 20;
        for (int ring = 0; ring < 80; ring++) {
            for (int side = 0; side < Math.max(1, 8 * ring); side++) {
                double angle = side * Math.PI * 2 / Math.max(1, 8 * ring);
                int x = from + (int) Math.round(96 * ring * Math.cos(angle));
                int z = from + (int) Math.round(96 * ring * Math.sin(angle));
                double flat = level(depth, x + half, z + half);
                double wide = level(depth, x + half, z);
                if (flat < 64.5 || flat > 71 || wide < 64.5 || Math.abs(wide - flat) > 8) {
                    continue;
                }
                double high = level(depth, x - half, z - half);
                double middle = level(depth, x, z);
                if (high >= flat + 26 && high <= flat + 60 && middle > flat && middle < high) {
                    return new int[]{x, z};
                }
            }
        }
        return null;
    }

    private static double level(DensityFunction depth, int x, int z) {
        return TerrainShape.surfaceFor(128 * depth.compute(new DensityFunction.SinglePointContext(x, 0, z)));
    }

    private static String plot(RegistryAccess access, CarvedChunks carved, GeneratorProbe probe, LevelHeightAccessor heights, long seed, ResourceLocation id, Path folder,
                               int number) throws IOException {
        int size = Integer.getInteger("terrains.view.plotsize", 64);
        int step = Integer.getInteger("terrains.view.plotstep", 1);
        ConfiguredFeature<?, ?> feature = access.registryOrThrow(Registries.CONFIGURED_FEATURE).get(id);
        if (feature == null) {
            return id + ": no such feature\n";
        }
        DetailMap.Spot spot = DetailMap.findPlains(probe);
        int[] placed = new int[2];
        GeneratedArea area = GeneratedArea.generate(carved, (level, chunk) -> {
            ChunkPos pos = chunk.getPos();
            level.center(pos);
            if (Math.floorMod(pos.x, step) != 0 || Math.floorMod(pos.z, step) != 0) {
                return;
            }
            int x = pos.getMiddleBlockX();
            int z = pos.getMiddleBlockZ();
            BlockPos origin = new BlockPos(x, level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z), z);
            placed[1]++;
            if (feature.place(level, probe.generator(), RandomSource.create(seed + pos.toLong()), origin)) {
                placed[0]++;
            }
        }, access, probe, seed, spot.x(), spot.z(), spot.x() + size - 1, spot.z() + size - 1);
        Path file = folder.resolve(String.format(Locale.ROOT, "%02d-plot-%s.png", number, id.getPath().replace('/', '_')));
        draw(area, heights, Integer.getInteger("terrains.view.scale", 4), file);
        return String.format(Locale.ROOT, "%s placed %d of %d, %.2f ms each: %s%n", id, placed[0], placed[1], area.decorateMillis() * area.chunks() / Math.max(1, placed[1]), file.getFileName());
    }

    static void draw(GeneratedArea area, LevelHeightAccessor heights, int s, Path file) throws IOException {
        int w = area.width;
        int d = area.depth;
        int bottom = heights.getMaxBuildHeight();
        int top = heights.getMinBuildHeight();
        for (int z = 0; z < d; z += 2) {
            for (int x = 0; x < w; x += 2) {
                int ground = area.column(area.minX + x, area.minZ + z).ground();
                bottom = Math.min(bottom, ground);
            }
        }
        bottom = Math.max(heights.getMinBuildHeight(), bottom - 6);
        for (int y = heights.getMaxBuildHeight() - 1; y > bottom && top == heights.getMinBuildHeight(); y--) {
            for (int z = 0; z < d && top == heights.getMinBuildHeight(); z += 2) {
                for (int x = 0; x < w; x += 2) {
                    if (!area.state(area.minX + x, y, area.minZ + z).isAir()) {
                        top = y;
                        break;
                    }
                }
            }
        }
        int tall = top - bottom + 2;
        BlockState[] cells = new BlockState[w * d * tall];
        int high = tall;
        int low = bottom;
        Parallel.forEachRow(d, z -> {
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < high; y++) {
                    BlockState state = area.state(area.minX + x, low + y, area.minZ + z);
                    boolean skip = state.isAir() || !state.blocksMotion() && state.getFluidState().isEmpty() || state.is(Blocks.SNOW) || state.is(Blocks.BARRIER);
                    cells[(z * w + x) * high + y] = skip ? null : state;
                }
            }
        }, Parallel.Progress.NONE);
        int width = (w + d) * s + 8;
        int height = (w + d) * s / 2 + tall * s + 8;
        int[] rgb = new int[width * height];
        Arrays.fill(rgb, SKY);
        int offsetX = d * s + 4;
        int offsetY = tall * s + 4;
        for (int sum = 0; sum <= w + d - 2; sum++) {
            for (int x = Math.max(0, sum - d + 1); x <= Math.min(w - 1, sum); x++) {
                int z = sum - x;
                for (int y = 0; y < tall; y++) {
                    BlockState state = cells[(z * w + x) * tall + y];
                    if (state == null) {
                        continue;
                    }
                    boolean openTop = y + 1 >= tall || see(cells[(z * w + x) * tall + y + 1], state);
                    boolean openX = x + 1 >= w || see(cells[(z * w + x + 1) * tall + y], state);
                    boolean openZ = z + 1 >= d || see(cells[((z + 1) * w + x) * tall + y], state);
                    if (!openTop && !openX && !openZ) {
                        continue;
                    }
                    int hash = (x * 73428767 ^ y * 912931 ^ z * 42317861) >>> 7;
                    double grain = state.getBlock() instanceof LeavesBlock ? 0.86 + 0.028 * (hash & 7) : 0.95 + 0.014 * (hash & 7);
                    int base = MapColors.shade(color(state), grain);
                    double light = shaded(cells, w, d, tall, x, y, z) ? 0.6 : 1.0;
                    int px = offsetX + (x - z) * s;
                    int py = offsetY + (x + z) * s / 2 - y * s;
                    paint(rgb, width, height, px, py, s, openTop ? MapColors.shade(base, 1.06 * light) : -1, openZ ? MapColors.shade(base, 0.8 * (0.4 + 0.6 * light)) : -1,
                            openX ? MapColors.shade(base, 0.62 * (0.5 + 0.5 * light)) : -1);
                }
            }
        }
        Png.write(file, width, height, rgb, 1);
    }

    private static boolean see(BlockState neighbour, BlockState self) {
        return neighbour == null || !neighbour.getFluidState().isEmpty() && self.getFluidState().isEmpty();
    }

    private static boolean shaded(BlockState[] cells, int w, int d, int tall, int x, int y, int z) {
        double sx = x + 0.5;
        double sy = y + 1.2;
        double sz = z + 0.5;
        for (int i = 0; i < 44; i++) {
            sx -= 0.62;
            sy += 0.9;
            sz += 0.28;
            int cx = (int) Math.floor(sx);
            int cy = (int) Math.floor(sy);
            int cz = (int) Math.floor(sz);
            if (cx < 0 || cz < 0 || cx >= w || cz >= d || cy >= tall) {
                return false;
            }
            BlockState state = cells[(cz * w + cx) * tall + cy];
            if (state != null && state.getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static void paint(int[] rgb, int width, int height, int px, int py, int s, int top, int left, int right) {
        for (int dx = -s; dx < s; dx++) {
            int across = dx < 0 ? s + dx : s - 1 - dx;
            int to = (across + (s & 1)) / 2;
            int from = -to;
            int column = px + dx;
            if (column < 0 || column >= width) {
                continue;
            }
            if (top != -1) {
                for (int dy = from; dy <= to; dy++) {
                    int row = py + dy;
                    if (row >= 0 && row < height) {
                        rgb[row * width + column] = top;
                    }
                }
            }
            int side = dx < 0 ? left : right;
            if (side != -1) {
                for (int dy = to + 1; dy <= to + s; dy++) {
                    int row = py + dy;
                    if (row >= 0 && row < height) {
                        rgb[row * width + column] = side;
                    }
                }
            }
        }
    }
}

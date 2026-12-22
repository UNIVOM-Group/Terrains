package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import com.mrlacar.terrains.worldgen.caves.OasisCavernFeature;
import com.mrlacar.terrains.worldgen.desert.DesertField;
import com.mrlacar.terrains.worldgen.desert.Oasis;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

final class OasisMetrics {
    private static final int SURVEY = 12288;
    private static final int STEP = 128;
    private static final int MEASURED_SEEDS = 4;
    private static final int WELL_HALLS = 2;
    private static final int HIDDEN_HALLS = 1;
    private static final int MARGIN = 20;
    private static final int BELOW = 8;
    private static final Set<String> DESERTS = Set.of("minecraft:desert", "terrains:desert_spires", "terrains:desert_canyon", "terrains:oasis");

    private static final class Hall {
        String where;
        boolean open;
        double width;
        int height;
        int floor;
        int level;
        double drop = Double.NaN;
        int lake;
        int lakeWet;
        int dry;
        int stray;
        int lava;
        int shaft;
        int shaftOpen;
        int rimColumns;
        int rim;
        int strands;
        int strandsDown;
        int green;
        int greenGround;
        int far;
        int farSand;
        int farGrass;
        int dunes;
        int palms;
        int leafBushes;
        int roofMoss;
        int canes;
        int ferns;
        int grasses;
        int flowers;
        int melons;
        int bushes;
        int cacti;
        int berries;
        int lilies;
        int bones;
        int suspicious;
        int loot;
        int rabbits;
        int frogs;
        int floorless;
        final java.util.Map<String, Integer> greenBlocks = new java.util.TreeMap<>();
        final java.util.Map<String, Integer> farBlocks = new java.util.TreeMap<>();
        final java.util.Map<String, Integer> roofBlocks = new java.util.TreeMap<>();
        final List<String> samples = new ArrayList<>();
        List<String> plan = List.of();
        List<String> section = List.of();
    }

    private static char ground(GeneratedArea area, int x, int z, int floor) {
        BlockState up = area.state(x, floor + 1, z);
        if (up.is(BlockTags.LOGS)) {
            return 'T';
        }
        if (up.is(Blocks.CACTUS)) {
            return 'c';
        }
        if (up.is(Blocks.SUGAR_CANE)) {
            return '|';
        }
        BlockState state = area.state(x, floor, z);
        if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL)) {
            return up.isAir() ? '-' : '"';
        }
        if (state.is(Blocks.COARSE_DIRT)) {
            return ',';
        }
        if (state.is(Blocks.SAND)) {
            return up.is(Blocks.DEAD_BUSH) ? 'x' : '.';
        }
        if (state.is(Blocks.SUSPICIOUS_SAND)) {
            return 'S';
        }
        if (state.is(Blocks.BONE_BLOCK)) {
            return 'b';
        }
        return state.is(Blocks.SANDSTONE) ? ':' : 'o';
    }

    private static List<String> plan(GeneratedArea area, CaveCaverns caverns, CaveCaverns.Plan plan, int level) {
        int[] spans = new int[4];
        int reach = (int) Math.ceil(plan.reach()) + 2;
        List<String> lines = new ArrayList<>();
        for (int z = (int) Math.floor(plan.z()) - reach; z <= plan.z() + reach; z += 2) {
            StringBuilder line = new StringBuilder();
            for (int x = (int) Math.floor(plan.x()) - reach; x <= plan.x() + reach; x++) {
                if (!area.contains(x, z) || caverns.spans(plan, x, z, CaveCaverns.NO_GROUND, spans) == 0) {
                    line.append(' ');
                    continue;
                }
                if (plan.open() && Math.hypot(x + 0.5 - plan.shaftX(), z + 0.5 - plan.shaftZ()) < plan.shaftRadius()) {
                    line.append('O');
                    continue;
                }
                if (area.state(x, level, z).getFluidState().is(FluidTags.WATER)) {
                    line.append('~');
                    continue;
                }
                int floor = spans[1] - 1;
                for (int y = floor; y <= spans[0] && !area.state(x, y, z).isAir() && !soft(area.state(x, y, z)); y++) {
                    floor = y;
                }
                line.append(ground(area, x, z, floor));
            }
            lines.add(line.toString().stripTrailing());
        }
        return lines;
    }

    private static List<String> section(GeneratedArea area, CaveCaverns.Plan plan, int level) {
        int z = (int) Math.floor(plan.open() ? plan.shaftZ() : plan.z());
        int reach = (int) Math.ceil(plan.reach()) + 3;
        int top = plan.floor() + plan.height() + 6;
        if (plan.open()) {
            top = Math.max(top, area.column((int) Math.floor(plan.shaftX()) + 10, z).ground() + 6);
        }
        List<String> lines = new ArrayList<>();
        for (int y = top; y >= level - 8; y--) {
            StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "%4d ", y));
            for (int x = (int) Math.floor(plan.x()) - reach; x <= plan.x() + reach; x++) {
                BlockState state = area.contains(x, z) ? area.state(x, y, z) : Blocks.STONE.defaultBlockState();
                line.append(state.isAir() ? ' ' : state.getFluidState().is(FluidTags.WATER) ? '~' : state.is(Blocks.LAVA) ? '!' : state.is(Blocks.VINE) ? '|'
                        : state.is(Blocks.CAVE_VINES) || state.is(Blocks.CAVE_VINES_PLANT) ? ';' : state.is(BlockTags.LEAVES) ? '%' : state.is(BlockTags.LOGS) ? 'T'
                        : state.is(Blocks.CACTUS) ? 'c' : soft(state) ? '"' : state.is(BlockTags.SAND) ? '.' : state.is(BlockTags.DIRT) ? ',' : '#');
            }
            lines.add(line.toString().stripTrailing());
        }
        return lines;
    }

    private static String profile(GeneratedArea area, int x, int z, int top, int raw) {
        StringBuilder out = new StringBuilder("(" + x + ", " + z + ") top " + top + " raw " + raw + ": ");
        String last = "";
        int from = 0;
        for (int y = top + 3; y >= raw - 14; y--) {
            String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(area.state(x, y, z).getBlock()).getPath();
            if (!name.equals(last)) {
                if (!last.isEmpty()) {
                    out.append(last).append(" ").append(from).append("..").append(y + 1).append(", ");
                }
                last = name;
                from = y;
            }
        }
        return out.append(last).append(" ").append(from).append("..").toString();
    }

    private static void sample(GeneratedArea area, Hall hall, int x, int z, int top, int raw, String why) {
        if (hall.samples.size() < 8) {
            hall.samples.add(why + " " + profile(area, x, z, top, raw));
        }
    }

    private final LandformChecks checks = new LandformChecks();
    private final DoubleArrayList widths = new DoubleArrayList();
    private final DoubleArrayList heightsFound = new DoubleArrayList();
    private final DoubleArrayList floors = new DoubleArrayList();
    private final List<Hall> halls = new ArrayList<>();
    private int big;
    private int wells;
    private int matched;
    private int hidden;
    private int squares;
    private long samples;
    private long desert;
    private double decorateMillis;
    private int chunks;
    private long farWrites;

    private OasisMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        return new OasisMetrics().measure(access, seeds, progress);
    }

    private String measure(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        CaveTable table = CaveTable.get();
        CaveTable.Caverns config = table.caverns();
        int type = 0;
        for (int i = 1; i <= table.biomes().size(); i++) {
            if (config.get(i) != null && config.get(i).oasis()) {
                type = i;
            }
        }
        if (type == 0) {
            return "Underground oases: the cave table has no oasis cavern\n";
        }
        CaveTable.Cavern kind = config.get(type);
        int grid = kind.spacing();
        Decorator decorator = new Decorator(generator, access);
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            CaveCaverns caverns = carved.openings().caverns();
            DesertField field = DesertField.find(probe.random().getOrCreateNoise(DesertField.NOISE));
            if (caverns == null || field == null) {
                checks.check(false, "seed %d: no caverns or no desert field", seed);
                continue;
            }
            census(probe);
            List<Oasis> oases = bigOases(field);
            List<CaveCaverns.Plan> wellPlans = new ArrayList<>();
            for (Oasis oasis : oases) {
                big++;
                Oasis.Well well = oasis.well;
                if (well == null) {
                    checks.detail("seed %d: no room for a well in the oasis at (%d, %d), radius %.0f", seed, oasis.x, oasis.z, oasis.radius);
                    continue;
                }
                wells++;
                CaveCaverns.Plan plan = caverns.plan(grid, Math.floorDiv((int) Math.floor(well.x()), grid), Math.floorDiv((int) Math.floor(well.z()), grid));
                if (plan.placed() && plan.open() && plan.lake() != null && Math.hypot(plan.shaftX() - well.x(), plan.shaftZ() - well.z()) < 0.5) {
                    matched++;
                    wellPlans.add(plan);
                } else {
                    int at = caverns.upperType(well.x(), well.z());
                    checks.detail("seed %d: no hall below the well at (%.0f, %.0f) of the oasis at (%d, %d), radius %.0f; caves there: %s; square: %s%s", seed,
                            well.x(), well.z(), oasis.x, oasis.z, oasis.radius, at == 0 ? "vanilla" : table.biome(at).location().getPath(), plan.outcome(),
                            plan.placed() ? plan.open() ? " (another well)" : " (hidden)" : "");
                }
            }
            List<CaveCaverns.Plan> hiddenPlans = hiddenPlans(caverns, grid, type);
            hidden += hiddenPlans.size();
            for (CaveCaverns.Plan plan : wellPlans) {
                size(plan);
            }
            for (CaveCaverns.Plan plan : hiddenPlans) {
                size(plan);
            }
            progress.accept(String.format(Locale.ROOT, "seed %d surveyed: %d big oases, %d halls below them, %d hidden halls", seed, oases.size(),
                    wellPlans.size(), hiddenPlans.size()));
            if (s >= MEASURED_SEEDS) {
                continue;
            }
            Comparator<CaveCaverns.Plan> near = Comparator.comparingDouble(p -> Math.hypot(p.x(), p.z()));
            wellPlans.sort(near);
            hiddenPlans.sort(near);
            List<CaveCaverns.Plan> chosen = new ArrayList<>(wellPlans.subList(0, Math.min(WELL_HALLS, wellPlans.size())));
            chosen.addAll(hiddenPlans.subList(0, Math.min(HIDDEN_HALLS, hiddenPlans.size())));
            for (CaveCaverns.Plan plan : chosen) {
                int reach = (int) Math.ceil(plan.reach()) + MARGIN;
                int px = (int) Math.floor(plan.x());
                int pz = (int) Math.floor(plan.z());
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, px - reach, pz - reach, px + reach, pz + reach);
                decorateMillis += area.decorateMillis() * area.chunks();
                chunks += area.chunks();
                farWrites += area.farWrites();
                halls.add(hall(area, caverns, plan, seed));
                progress.accept(String.format(Locale.ROOT, "seed %d: measured the %s hall at (%d, %d)", seed, plan.open() ? "well" : "hidden", px, pz));
            }
        }
        verdicts(kind);
        return checks.report("Terrains underground oasis check", start);
    }

    private void census(GeneratorProbe probe) {
        int n = 2 * SURVEY / STEP;
        long[][] rows = new long[n][2];
        Parallel.forEachRow(n, z -> {
            for (int x = 0; x < n; x++) {
                rows[z][0]++;
                String biome = probe.biome(x * STEP - SURVEY, 120, z * STEP - SURVEY).unwrapKey().map(key -> key.location().toString()).orElse("");
                if (DESERTS.contains(biome)) {
                    rows[z][1]++;
                }
            }
        }, Parallel.Progress.NONE);
        for (long[] row : rows) {
            samples += row[0];
            desert += row[1];
        }
    }

    private static List<Oasis> bigOases(DesertField field) {
        int from = Math.floorDiv(-SURVEY, DesertField.OASIS_CELL);
        int to = Math.floorDiv(SURVEY - 1, DesertField.OASIS_CELL);
        int n = to - from + 1;
        Oasis[] found = new Oasis[n * n];
        Parallel.forEachRow(n, row -> {
            for (int i = 0; i < n; i++) {
                found[row * n + i] = field.oasisInCell(from + i, from + row);
            }
        }, Parallel.Progress.NONE);
        List<Oasis> list = new ArrayList<>();
        for (Oasis oasis : found) {
            if (oasis != null && oasis.big) {
                list.add(oasis);
            }
        }
        return list;
    }

    private List<CaveCaverns.Plan> hiddenPlans(CaveCaverns caverns, int grid, int type) {
        int from = Math.floorDiv(-SURVEY, grid);
        int to = Math.floorDiv(SURVEY - 1, grid);
        int n = to - from + 1;
        CaveCaverns.Plan[] found = new CaveCaverns.Plan[n * n];
        int[] oasisSquares = new int[n];
        Parallel.forEachRow(n, row -> {
            for (int i = 0; i < n; i++) {
                CaveCaverns.Plan plan = caverns.plan(grid, from + i, from + row);
                if (caverns.upperType((from + i + 0.5) * grid, (from + row + 0.5) * grid) == type) {
                    oasisSquares[row]++;
                }
                if (plan.placed() && plan.type() == type && !plan.open()) {
                    found[row * n + i] = plan;
                }
            }
        }, Parallel.Progress.NONE);
        for (int count : oasisSquares) {
            squares += count;
        }
        List<CaveCaverns.Plan> list = new ArrayList<>();
        for (CaveCaverns.Plan plan : found) {
            if (plan != null) {
                list.add(plan);
            }
        }
        return list;
    }

    private void size(CaveCaverns.Plan plan) {
        widths.add(plan.radius() * 2);
        heightsFound.add(plan.height());
        floors.add(plan.floor());
    }

    private static boolean soft(BlockState state) {
        return GeneratedArea.plant(state) || state.is(Blocks.CAVE_VINES) || state.is(Blocks.CAVE_VINES_PLANT) || state.is(Blocks.GLOW_LICHEN) || state.is(Blocks.VINE);
    }

    private static boolean sandy(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.SANDSTONE) || state.is(Blocks.SUSPICIOUS_SAND) || state.is(Blocks.BONE_BLOCK) || state.is(Blocks.RED_SAND)
                || state.is(Blocks.RED_SANDSTONE);
    }

    private static boolean rimStone(BlockState state) {
        return state.is(Blocks.MOSSY_COBBLESTONE) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.ANDESITE) || state.is(Blocks.STONE);
    }

    private static boolean lower(BlockState state) {
        return !state.hasProperty(DoublePlantBlock.HALF) || state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER;
    }

    private static Hall hall(GeneratedArea area, CaveCaverns caverns, CaveCaverns.Plan plan, long seed) {
        Hall hall = new Hall();
        OasisCavernFeature.Layout layout = OasisCavernFeature.layoutFor(caverns, plan, seed);
        SimplexNoise noise = OasisCavernFeature.noiseFor(seed);
        CaveCaverns.Lake lake = plan.lake();
        hall.where = String.format(Locale.ROOT, "seed %d (%.0f, %.0f)", seed, plan.x(), plan.z());
        hall.open = plan.open();
        hall.width = plan.radius() * 2;
        hall.height = plan.height();
        hall.floor = plan.floor();
        hall.level = layout.level();
        int[] spans = new int[4];
        int reach = (int) Math.ceil(plan.reach());
        for (int z = (int) Math.floor(plan.z()) - reach; z <= plan.z() + reach; z++) {
            for (int x = (int) Math.floor(plan.x()) - reach; x <= plan.x() + reach; x++) {
                if (!area.contains(x, z)) {
                    continue;
                }
                int ground = CaveCaverns.NO_GROUND;
                if (!plan.open() || Math.hypot(x + 0.5 - plan.shaftX(), z + 0.5 - plan.shaftZ()) > plan.shaftRadius() * 1.4) {
                    int surface = area.column(x, z).ground();
                    ground = surface == GeneratorProbe.NONE ? CaveCaverns.NO_GROUND : surface;
                }
                if (caverns.spans(plan, x, z, ground, spans) == 0) {
                    continue;
                }
                column(area, caverns, plan, layout, lake, noise, hall, x, z, spans[0], spans[1] - 1);
            }
        }
        if (plan.open()) {
            shaft(area, plan, hall);
        }
        creatures(area, plan, hall);
        hall.plan = plan(area, caverns, plan, hall.level);
        hall.section = section(area, plan, hall.level);
        return hall;
    }

    private static void column(GeneratedArea area, CaveCaverns caverns, CaveCaverns.Plan plan, OasisCavernFeature.Layout layout, CaveCaverns.Lake lake,
                               SimplexNoise noise, Hall hall, int x, int z, int top, int raw) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double edge = lake.edge(px, pz);
        double zone = OasisCavernFeature.zone(plan, noise, px, pz);
        int floor = GeneratorProbe.NONE;
        boolean water = false;
        ProtoChunk chunk = area.chunk(x, z);
        for (int y = top + 1; y >= raw - BELOW; y--) {
            BlockState state = area.state(x, y, z);
            if (state.isAir()) {
                continue;
            }
            if (state.is(Blocks.LAVA)) {
                hall.lava += y >= raw ? 1 : 0;
                continue;
            }
            BlockState below = area.state(x, y - 1, z);
            if (state.is(Blocks.OAK_LOG)) {
                hall.leafBushes += below.is(BlockTags.LOGS) ? 0 : 1;
            } else if (state.is(BlockTags.LOGS)) {
                hall.palms += below.is(BlockTags.LOGS) ? 0 : 1;
            } else if (state.is(Blocks.MOSS_BLOCK)) {
                hall.roofMoss += y > raw + 4 ? 1 : 0;
            } else if (state.is(Blocks.SUGAR_CANE)) {
                hall.canes += below.is(Blocks.SUGAR_CANE) ? 0 : 1;
            } else if (state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN)) {
                hall.ferns += lower(state) ? 1 : 0;
            } else if (state.is(Blocks.GRASS) || state.is(Blocks.TALL_GRASS)) {
                hall.grasses += lower(state) ? 1 : 0;
            } else if (state.is(BlockTags.SMALL_FLOWERS)) {
                hall.flowers++;
            } else if (state.is(Blocks.MELON)) {
                hall.melons++;
            } else if (state.is(Blocks.DEAD_BUSH)) {
                hall.bushes++;
            } else if (state.is(Blocks.CACTUS)) {
                hall.cacti += below.is(Blocks.CACTUS) ? 0 : 1;
            } else if (state.is(Blocks.LILY_PAD)) {
                hall.lilies++;
            } else if (state.is(Blocks.BONE_BLOCK)) {
                hall.bones++;
            } else if (state.is(Blocks.SUSPICIOUS_SAND)) {
                hall.suspicious++;
                CompoundTag tag = chunk == null ? null : chunk.getBlockEntityNbt(new BlockPos(x, y, z));
                hall.loot += tag != null && tag.getString("LootTable").contains("archaeology") ? 1 : 0;
            } else if ((state.is(Blocks.CAVE_VINES) || state.is(Blocks.CAVE_VINES_PLANT)) && state.getValue(BlockStateProperties.BERRIES)) {
                hall.berries++;
            }
        }
        for (int y = raw; y <= Math.min(top, raw + 12); y++) {
            BlockState state = area.state(x, y, z);
            if (state.isAir() || !state.getFluidState().isEmpty() || soft(state)) {
                break;
            }
            floor = y;
        }
        for (int y = floor == GeneratorProbe.NONE ? raw : floor + 1; y <= top; y++) {
            if (area.state(x, y, z).getFluidState().is(FluidTags.WATER)) {
                water = true;
                break;
            }
        }
        if (edge < OasisCavernFeature.BEACH + 2 || zone < OasisCavernFeature.MIXED_UNTIL) {
            for (int y = top + 1; y > raw + 4; y--) {
                BlockState roof = area.state(x, y, z);
                if (!roof.isAir()) {
                    hall.roofBlocks.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(roof.getBlock()).getPath(), 1, Integer::sum);
                    break;
                }
            }
        }
        if (edge < -1) {
            hall.lake++;
            hall.lakeWet += area.state(x, hall.level, z).getFluidState().is(FluidTags.WATER) ? 1 : 0;
            return;
        }
        if (edge < OasisCavernFeature.BEACH + 2) {
            return;
        }
        if (floor == GeneratorProbe.NONE) {
            if (hall.floorless++ % 400 == 0) {
                sample(area, hall, x, z, top, raw, "floorless");
            }
            return;
        }
        hall.dry++;
        hall.stray += water ? 1 : 0;
        if (water && hall.stray % 60 == 1) {
            sample(area, hall, x, z, top, raw, "stray");
        }
        BlockState ground = area.state(x, floor, z);
        String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ground.getBlock()).getPath();
        (zone < 0.3 ? hall.greenBlocks : zone > 0.62 ? hall.farBlocks : new java.util.TreeMap<String, Integer>()).merge(name, 1, Integer::sum);
        if (zone > 0.62 && !sandy(ground) && hall.farBlocks.getOrDefault(name, 0) % 50 == 1) {
            sample(area, hall, x, z, top, raw, "far " + name);
        }
        if (zone < 0.3) {
            hall.green++;
            hall.greenGround += ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.PODZOL) || ground.is(Blocks.COARSE_DIRT) ? 1 : 0;
        } else if (zone > 0.62) {
            hall.far++;
            hall.farSand += sandy(ground) ? 1 : 0;
            hall.farGrass += ground.is(Blocks.GRASS_BLOCK) ? 1 : 0;
            hall.dunes += floor - raw >= 2 && ground.is(BlockTags.SAND) ? 1 : 0;
        }
    }

    private static void shaft(GeneratedArea area, CaveCaverns.Plan plan, Hall hall) {
        double sx = plan.shaftX();
        double sz = plan.shaftZ();
        double radius = plan.shaftRadius();
        int far = (int) Math.ceil(radius * 1.2 + 6);
        DoubleArrayList around = new DoubleArrayList();
        for (int z = (int) Math.floor(sz) - far; z <= sz + far; z++) {
            for (int x = (int) Math.floor(sx) - far; x <= sx + far; x++) {
                double d = Math.hypot(x + 0.5 - sx, z + 0.5 - sz);
                if (!area.contains(x, z)) {
                    continue;
                }
                GeneratedArea.Column column = area.column(x, z);
                if (d <= radius * 0.8) {
                    hall.shaft++;
                    hall.shaftOpen += column.wet() && Math.abs(column.fluidTop() - hall.level) <= 1 && column.ground() < hall.level ? 1 : 0;
                } else if (d >= radius * OasisCavernFeature.RIM_FROM && d < radius * OasisCavernFeature.RIM_FROM + OasisCavernFeature.RIM_WIDTH) {
                    hall.rimColumns++;
                    hall.rim += rimStone(column.top()) ? 1 : 0;
                } else if (d >= radius * 1.2 + 3 && d < radius * 1.2 + 6 && column.ground() != GeneratorProbe.NONE) {
                    around.add(column.ground());
                }
                if (d < radius * 1.3) {
                    int lowest = Integer.MAX_VALUE;
                    int vines = 0;
                    for (int y = hall.level; y <= hall.level + 200; y++) {
                        if (area.state(x, y, z).is(Blocks.VINE)) {
                            vines++;
                            lowest = Math.min(lowest, y);
                        }
                    }
                    hall.strands += vines > 0 ? 1 : 0;
                    hall.strandsDown += lowest <= hall.level + 3 ? 1 : 0;
                }
            }
        }
        hall.drop = LandformChecks.quantile(around, 0.5) - hall.level;
    }

    private static void creatures(GeneratedArea area, CaveCaverns.Plan plan, Hall hall) {
        for (int cz = area.minZ; cz < area.minZ + area.depth; cz += 16) {
            for (int cx = area.minX; cx < area.minX + area.width; cx += 16) {
                ProtoChunk chunk = area.chunk(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (CompoundTag tag : chunk.getEntities()) {
                    ListTag pos = tag.getList("Pos", Tag.TAG_DOUBLE);
                    double x = pos.getDouble(0);
                    double y = pos.getDouble(1);
                    double z = pos.getDouble(2);
                    if (Math.hypot(x - plan.x(), z - plan.z()) > plan.reach() || y < hall.level - 2 || y > plan.floor() + plan.height()) {
                        continue;
                    }
                    String id = tag.getString("id");
                    hall.rabbits += "minecraft:rabbit".equals(id) ? 1 : 0;
                    hall.frogs += "minecraft:frog".equals(id) ? 1 : 0;
                }
            }
        }
    }

    private int least(ToIntFunction<Hall> value) {
        return halls.stream().mapToInt(value).min().orElse(0);
    }

    private static double share(int part, int whole) {
        return whole == 0 ? Double.NaN : (double) part / whole;
    }

    private double leastShare(ToIntFunction<Hall> part, ToIntFunction<Hall> whole, boolean openOnly) {
        double least = Double.MAX_VALUE;
        for (Hall hall : halls) {
            if (openOnly && !hall.open) {
                continue;
            }
            double share = share(part.applyAsInt(hall), whole.applyAsInt(hall));
            if (Double.isNaN(share)) {
                return Double.NaN;
            }
            least = Math.min(least, share);
        }
        return least == Double.MAX_VALUE ? Double.NaN : least;
    }

    private double mostShare(ToIntFunction<Hall> part, ToIntFunction<Hall> whole) {
        double most = 0;
        for (Hall hall : halls) {
            double share = share(part.applyAsInt(hall), whole.applyAsInt(hall));
            most = Double.isNaN(share) ? most : Math.max(most, share);
        }
        return most;
    }

    private void verdicts(CaveTable.Cavern kind) {
        double km = samples * (double) STEP * STEP / 1.0e6;
        double desertKm = desert * (double) STEP * STEP / 1.0e6;
        checks.info("%d big oases and %d hidden halls in %.0f km2 (%.0f km2 of desert); oasis caves under %d of the hall squares", big, hidden, km, desertKm, squares);
        checks.check(big > 0 && wells == big && matched == big, "every big oasis has a natural well with a hall below it: %d wells and %d halls for %d big oases",
                wells, matched, big);
        checks.check(hidden > 0, "more halls lie hidden under the desert: %d (%.2f per km2 of desert)", hidden, hidden / Math.max(1, desertKm));
        double w10 = LandformChecks.quantile(widths, 0.1);
        double w50 = LandformChecks.quantile(widths, 0.5);
        checks.check(w10 >= kind.smallest() && w50 >= kind.minWidth() && LandformChecks.quantile(widths, 1) <= kind.maxWidth() + 1.0e-6,
                "halls %d-%d wide (tight spots down to %d): %s", kind.minWidth(), kind.maxWidth(), kind.smallest(), LandformChecks.spread(widths));
        checks.check(LandformChecks.quantile(heightsFound, 0) >= kind.minHeight() && LandformChecks.quantile(heightsFound, 1) <= kind.maxHeight(),
                "halls %d-%d high: %s; floors at %s", kind.minHeight(), kind.maxHeight(), LandformChecks.spread(heightsFound), LandformChecks.spread(floors));
        checks.check(halls.size() >= MEASURED_SEEDS * 2, "halls measured: %d", halls.size());
        double open = leastShare(h -> h.shaftOpen, h -> h.shaft, true);
        checks.check(open >= 0.95, "the well is open from the oasis down to the lake (at least 95 %% of it): %.0f %%", 100 * open);
        checks.check(halls.stream().filter(h -> h.open).allMatch(h -> h.strandsDown >= 2), "vines hang down to the water in every well: %s",
                halls.stream().filter(h -> h.open).map(h -> h.strandsDown + " of " + h.strands).toList());
        checks.check(halls.stream().filter(h -> h.open).allMatch(h -> h.rim >= 8), "old stones ring every well: %s",
                halls.stream().filter(h -> h.open).map(h -> h.rim + " of " + h.rimColumns).toList());
        double wet = leastShare(h -> h.lakeWet, h -> h.lake, false);
        checks.check(wet >= 0.98, "the lake is full: at least %.1f %% of its columns", 100 * wet);
        double stray = mostShare(h -> h.stray, h -> h.dry);
        checks.check(stray <= 0.01, "no stray water outside the lake (at most 1 %%): %.2f %%", 100 * stray);
        checks.check(halls.stream().allMatch(h -> h.lava == 0), "no lava in the halls: %s", halls.stream().map(h -> h.lava).toList());
        double green = leastShare(h -> h.greenGround, h -> h.green, false);
        checks.check(green >= 0.9, "the belt around the lake is green (at least 90 %% grass, podzol or coarse dirt): %.0f %%", 100 * green);
        double sand = leastShare(h -> h.farSand, h -> h.far, false);
        double grass = mostShare(h -> h.farGrass, h -> h.far);
        checks.check(sand >= 0.9 && grass <= 0.02, "the far part is desert (at least 90 %% sand or sandstone, at most 2 %% grass): %.0f %%, %.1f %%", 100 * sand, 100 * grass);
        checks.check(least(h -> h.dunes) >= 30, "dunes rise towards the walls: at least %d columns per hall", least(h -> h.dunes));
        checks.check(least(h -> h.palms) >= 8, "palms: at least %d per hall", least(h -> h.palms));
        checks.check(least(h -> h.leafBushes) >= 10, "leaf bushes in the green belt: at least %d per hall", least(h -> h.leafBushes));
        checks.check(least(h -> h.roofMoss) >= 150, "moss on the roof above the lake and the green belt: at least %d blocks per hall", least(h -> h.roofMoss));
        checks.check(least(h -> h.canes) >= 15 && least(h -> h.ferns) >= 40 && least(h -> h.flowers) >= 15, "sugar cane, ferns and flowers: at least %d, %d and %d per hall",
                least(h -> h.canes), least(h -> h.ferns), least(h -> h.flowers));
        checks.check(least(h -> h.cacti) >= 8 && least(h -> h.bushes) >= 8, "cacti and dead bushes: at least %d and %d per hall", least(h -> h.cacti),
                least(h -> h.bushes));
        checks.check(least(h -> h.berries) >= 15, "glow berries under the roof: at least %d per hall", least(h -> h.berries));
        checks.check(least(h -> h.bones) >= 8, "buried fossils: at least %d bone blocks per hall", least(h -> h.bones));
        checks.check(least(h -> h.suspicious) >= 2 && halls.stream().allMatch(h -> h.loot == h.suspicious),
                "suspicious sand with archaeology loot: at least %d per hall, all of it loaded", least(h -> h.suspicious));
        checks.check(least(h -> h.rabbits) >= 1 && least(h -> h.frogs) >= 1, "rabbits and frogs live in every hall: at least %d and %d", least(h -> h.rabbits),
                least(h -> h.frogs));
        checks.check(farWrites == 0, "no block is written out of reach: %d", farWrites);
        checks.info("placing the features costs %.1f ms per chunk around the halls", decorateMillis / Math.max(1, chunks));
        for (Hall h : halls) {
            checks.detail("%s %s: %.0f wide, %d high, floor y %d, lake y %d%s; lake %d/%d wet, stray %d of %d, green %d/%d, far sand %d/%d, far grass %d, dunes %d",
                    h.where, h.open ? "well hall" : "hidden hall", h.width, h.height, h.floor, h.level,
                    h.open ? String.format(Locale.ROOT, ", drop %.0f, shaft %d/%d open, rim %d/%d, strands %d (%d down)", h.drop, h.shaftOpen, h.shaft, h.rim,
                            h.rimColumns, h.strands, h.strandsDown) : "",
                    h.lakeWet, h.lake, h.stray, h.dry, h.greenGround, h.green, h.farSand, h.far, h.farGrass, h.dunes);
            checks.detail("    floorless %d; green %s; far %s", h.floorless, h.greenBlocks, h.farBlocks);
            for (String line : h.samples) {
                checks.detail("      %s", line);
            }
            checks.detail("    floor plan (~ lake, | cane, T palm, \" - green, , coarse dirt, . sand, x dead bush, c cactus, b bones, S suspicious sand, O well):");
            for (String line : h.plan) {
                checks.detail("%s", line);
            }
            checks.detail("    section west to east through the middle:");
            for (String line : h.section) {
                checks.detail("%s", line);
            }
            checks.detail("    palms %d, leaf bushes %d, roof moss %d, cane %d, ferns %d, grass %d, flowers %d, melons %d, dead bushes %d, cacti %d, berries %d, lily pads %d, bones %d, suspicious sand %d (%d loot), rabbits %d, frogs %d",
                    h.palms, h.leafBushes, h.roofMoss, h.canes, h.ferns, h.grasses, h.flowers, h.melons, h.bushes, h.cacti, h.berries, h.lilies, h.bones, h.suspicious, h.loot, h.rabbits, h.frogs);
            checks.detail("    roof over the lake and the green belt: %s", h.roofBlocks);
        }
    }
}

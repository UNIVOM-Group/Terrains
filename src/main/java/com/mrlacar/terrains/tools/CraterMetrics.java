package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.worldgen.CraterShape;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.crater.Crater;
import com.mrlacar.terrains.worldgen.crater.CraterField;
import com.mrlacar.terrains.worldgen.crater.CraterImpact;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class CraterMetrics {
    private static final int SURVEY = 21_504;
    private static final int STEP = 128;
    private static final int MEASURED_SEEDS = 3;
    private static final int MARGIN = 24;
    private static final int RAYS = 32;
    private static final double LAND = -0.11;
    private static final double MOUNTAINS = -0.375;

    private final LandformChecks checks = new LandformChecks();
    private final DoubleArrayList spacing = new DoubleArrayList();
    private final DoubleArrayList pitCounts = new DoubleArrayList();
    private final DoubleArrayList pitsOutside = new DoubleArrayList();
    private final DoubleArrayList outerDiameters = new DoubleArrayList();
    private final DoubleArrayList diameters = new DoubleArrayList();
    private final DoubleArrayList depths = new DoubleArrayList();
    private final DoubleArrayList rimAbove = new DoubleArrayList();
    private final DoubleArrayList wallSlopes = new DoubleArrayList();
    private final DoubleArrayList strayWater = new DoubleArrayList();
    private final DoubleArrayList poolsWet = new DoubleArrayList();
    private final DoubleArrayList poolLights = new DoubleArrayList();
    private final DoubleArrayList floorCover = new DoubleArrayList();
    private final DoubleArrayList wallRock = new DoubleArrayList();
    private final DoubleArrayList fungi = new DoubleArrayList();
    private final DoubleArrayList tallFungi = new DoubleArrayList();
    private final DoubleArrayList meteorBlocks = new DoubleArrayList();
    private final DoubleArrayList meteorExposed = new DoubleArrayList();
    private final DoubleArrayList meteorBuried = new DoubleArrayList();
    private final DoubleArrayList meteorSeated = new DoubleArrayList();
    private final DoubleArrayList meteorOpen = new DoubleArrayList();
    private final DoubleArrayList meteorHollow = new DoubleArrayList();
    private final DoubleArrayList piecesMade = new DoubleArrayList();
    private final DoubleArrayList piecesBuried = new DoubleArrayList();
    private final DoubleArrayList platesMade = new DoubleArrayList();
    private final DoubleArrayList platesRaised = new DoubleArrayList();
    private final DoubleArrayList rootsMade = new DoubleArrayList();
    private final DoubleArrayList rootsIntact = new DoubleArrayList();
    private final DoubleArrayList clustersMade = new DoubleArrayList();
    private final DoubleArrayList clusterTallest = new DoubleArrayList();
    private final DoubleArrayList islandScars = new DoubleArrayList();
    private final DoubleArrayList undergrowth = new DoubleArrayList();
    private final DoubleArrayList lights = new DoubleArrayList();
    private final DoubleArrayList biomeInside = new DoubleArrayList();
    private final DoubleArrayList biomeOutside = new DoubleArrayList();
    private final DoubleArrayList pitDepths = new DoubleArrayList();
    private final DoubleArrayList pitFragments = new DoubleArrayList();
    private final DoubleArrayList islandsFloating = new DoubleArrayList();
    private final DoubleArrayList islandGrowth = new DoubleArrayList();
    private final DoubleArrayList islandDrapes = new DoubleArrayList();
    private final DoubleArrayList giantsMade = new DoubleArrayList();
    private final DoubleArrayList giantsStanding = new DoubleArrayList();
    private final DoubleArrayList giantsRooted = new DoubleArrayList();
    private final DoubleArrayList capPods = new DoubleArrayList();
    private final DoubleArrayList veins = new DoubleArrayList();
    private final DoubleArrayList smokes = new DoubleArrayList();
    private final DoubleArrayList impactCalled = new DoubleArrayList();
    private final DoubleArrayList impactElsewhere = new DoubleArrayList();
    private final DoubleArrayList impactBeyond = new DoubleArrayList();
    private final DoubleArrayList impactRing = new DoubleArrayList();
    private final DoubleArrayList fallenLogs = new DoubleArrayList();
    private final DoubleArrayList radialLogs = new DoubleArrayList();
    private final DoubleArrayList standingTrunks = new DoubleArrayList();
    private final DoubleArrayList stumps = new DoubleArrayList();
    private final DoubleArrayList impactShards = new DoubleArrayList();
    private boolean monsters;
    private int vents;
    private int ventEntities;
    private long impactLand;
    private boolean villages;
    private long samples;
    private long land;
    private long alien;
    private int craters;
    private int flat;
    private int mountains;
    private double decorateMillis;
    private int chunks;
    private long farWrites;

    private CraterMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        return new CraterMetrics().measure(access, seeds, progress);
    }

    private String measure(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(generator, access);
        Holder<Biome> zone = access.registryOrThrow(Registries.BIOME).getHolderOrThrow(TerrainsBiomes.IMPACT_ZONE);
        villages = zone.is(BiomeTags.HAS_VILLAGE_PLAINS) || zone.is(BiomeTags.HAS_VILLAGE_DESERT) || zone.is(BiomeTags.HAS_VILLAGE_SAVANNA)
                || zone.is(BiomeTags.HAS_VILLAGE_SNOWY) || zone.is(BiomeTags.HAS_VILLAGE_TAIGA);
        monsters = !access.registryOrThrow(Registries.BIOME).getOrThrow(TerrainsBiomes.ALIEN_CRATER).getMobSettings()
                .getMobs(net.minecraft.world.entity.MobCategory.MONSTER).isEmpty();
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            CraterField field = CraterField.find(probe.random());
            if (field == null) {
                checks.check(false, "seed %d: no crater field", seed);
                continue;
            }
            census(probe);
            List<Crater> found = craters(field);
            craters += found.size();
            for (Crater crater : found) {
                flat += crater.flat() ? 1 : 0;
                mountains += field.erosion(crater.x(), crater.z()) < MOUNTAINS ? 1 : 0;
                pitCounts.add(crater.pits().length);
                int beyond = 0;
                for (Crater.Pit pit : crater.pits()) {
                    double dx = pit.x() - crater.x();
                    double dz = pit.z() - crater.z();
                    double d = Math.max(1.0e-6, Math.hypot(dx, dz));
                    beyond += d + pit.radius() > field.blastEdge(crater, dx / d, dz / d) ? 1 : 0;
                }
                pitsOutside.add(beyond);
                double nearest = Double.MAX_VALUE;
                for (Crater other : found) {
                    if (other != crater) {
                        nearest = Math.min(nearest, Math.hypot(other.x() - crater.x(), other.z() - crater.z()));
                    }
                }
                if (nearest < Double.MAX_VALUE) {
                    spacing.add(nearest);
                }
            }
            found.sort(Comparator.comparingDouble(c -> Math.hypot(c.x(), c.z())));
            checks.detail("seed %d: %d craters; nearest at %s", seed, found.size(), found.stream().limit(5)
                    .map(c -> String.format(Locale.ROOT, "(%.0f, %.0f) r %.0f%s", c.x(), c.z(), c.radius(), c.flat() ? " flat" : "")).toList());
            progress.accept(String.format(Locale.ROOT, "seed %d surveyed: %d craters", seed, found.size()));
            if (s >= MEASURED_SEEDS || found.isEmpty()) {
                continue;
            }
            Crater crater = found.get(0);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            int reach = (int) Math.ceil(crater.blastReach()) + MARGIN;
            GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, (int) crater.x() - reach, (int) crater.z() - reach,
                    (int) crater.x() + reach, (int) crater.z() + reach);
            decorateMillis += area.decorateMillis() * area.chunks();
            chunks += area.chunks();
            farWrites += area.farWrites();
            crater(area, crater, field, seed);
            parts(area, crater, field, seed);
            impact(area, crater, field, probe, seed);
            for (int i = 0; i < Math.min(2, crater.pits().length); i++) {
                Crater.Pit pit = crater.pits()[i];
                int far = (int) Math.ceil(pit.radius() * 1.9) + 8;
                GeneratedArea pitArea = GeneratedArea.generate(carved, null, access, probe, seed, (int) pit.x() - far, (int) pit.z() - far,
                        (int) pit.x() + far, (int) pit.z() + far);
                pit(pitArea, pit, seed);
            }
            progress.accept(String.format(Locale.ROOT, "seed %d: crater at (%.0f, %.0f) measured", seed, crater.x(), crater.z()));
        }
        verdicts();
        return checks.report("Terrains crater check", start);
    }

    private void census(GeneratorProbe probe) {
        int n = 2 * SURVEY / STEP;
        long[][] rows = new long[n][4];
        Parallel.forEachRow(n, z -> {
            for (int x = 0; x < n; x++) {
                int blockX = x * STEP - SURVEY;
                int blockZ = z * STEP - SURVEY;
                rows[z][0]++;
                if (probe.continentalness(blockX, blockZ) >= LAND) {
                    rows[z][1]++;
                }
                Holder<Biome> biome = probe.biome(blockX, 120, blockZ);
                if (biome.is(TerrainsBiomes.ALIEN_CRATER)) {
                    rows[z][2]++;
                } else if (biome.is(TerrainsBiomes.IMPACT_ZONE)) {
                    rows[z][3]++;
                }
            }
        }, Parallel.Progress.NONE);
        for (long[] row : rows) {
            samples += row[0];
            land += row[1];
            alien += row[2];
            impactLand += row[3];
        }
    }

    private List<Crater> craters(CraterField field) {
        int cells = SURVEY / CraterField.CELL;
        int n = 2 * cells;
        Crater[] found = new Crater[n * n];
        Parallel.forEachRow(n, row -> {
            for (int i = 0; i < n; i++) {
                found[row * n + i] = field.craterInCell(i - cells, row - cells);
            }
        }, Parallel.Progress.NONE);
        List<Crater> list = new ArrayList<>();
        for (Crater crater : found) {
            if (crater != null) {
                list.add(crater);
            }
        }
        return list;
    }

    private static boolean crystal(BlockState state) {
        return state.is(TerrainsBlocks.VIOLET_CRYSTAL.get()) || state.is(TerrainsBlocks.TEAL_CRYSTAL.get());
    }

    private static int top(GeneratedArea area, CraterField field, Crater crater, CraterField.Shape shape, int x, int z) {
        field.shape(crater, x, z, shape);
        double planned = shape.weight >= 1 ? shape.inner : Mth.lerp(shape.weight, field.natural(x + 0.5, z + 0.5) + shape.ejecta, shape.inner);
        int y = Mth.ceil(planned) + 8;
        int limit = y + 48;
        while (y < limit && !skip(area.state(x, y, z))) {
            y++;
        }
        return ground(area, x, z, y);
    }

    private static boolean skip(BlockState state) {
        return state.isAir() || GeneratedArea.plant(state) || !state.getFluidState().isEmpty() || crystal(state) || state.is(TerrainsBlocks.STAR_CORE.get())
                || state.is(TerrainsBlocks.ALIEN_STEM.get()) || state.is(TerrainsBlocks.ALIEN_CAP.get()) || state.is(Blocks.PEARLESCENT_FROGLIGHT)
                || state.is(Blocks.AMETHYST_BLOCK) || state.is(Blocks.VERDANT_FROGLIGHT) || state.is(Blocks.CAVE_VINES) || state.is(Blocks.CAVE_VINES_PLANT) || state.is(Blocks.SPORE_BLOSSOM)
                || state.is(Blocks.TWISTING_VINES) || state.is(Blocks.TWISTING_VINES_PLANT) || state.is(Blocks.WARPED_ROOTS) || state.is(Blocks.NETHER_SPROUTS)
                || state.is(Blocks.WARPED_FUNGUS) || state.is(Blocks.GLOW_LICHEN) || state.is(Blocks.SEA_PICKLE) || state.is(Blocks.SMALL_AMETHYST_BUD)
                || state.is(Blocks.MEDIUM_AMETHYST_BUD) || state.is(Blocks.LARGE_AMETHYST_BUD) || state.is(Blocks.AMETHYST_CLUSTER) || loose(state);
    }

    private static int ground(GeneratedArea area, int x, int z, int fromY) {
        for (int y = fromY; y > fromY - 160; y--) {
            BlockState state = area.state(x, y, z);
            if (!skip(state)) {
                return y;
            }
        }
        return GeneratorProbe.NONE;
    }

    private static boolean wetColumn(GeneratedArea area, int x, int z, int ground, int fromY) {
        for (int y = ground + 1; y <= fromY; y++) {
            if (!area.state(x, y, z).getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void crater(GeneratedArea area, Crater crater, CraterField field, long seed) {
        CraterField.Shape shape = new CraterField.Shape();
        CraterField.Shape scratch = new CraterField.Shape();
        DoubleArrayList crestHeights = new DoubleArrayList();
        DoubleArrayList crestRadii = new DoubleArrayList();
        DoubleArrayList slopes = new DoubleArrayList();
        for (int k = 0; k < RAYS; k++) {
            double angle = 2 * Math.PI * k / RAYS;
            double c = Math.cos(angle);
            double s = Math.sin(angle);
            int best = Integer.MIN_VALUE;
            double bestR = 0;
            for (double r = 0.6 * crater.radius(); r <= 1.35 * crater.radius(); r += 1) {
                int x = (int) Math.floor(crater.x() + c * r);
                int z = (int) Math.floor(crater.z() + s * r);
                if (!area.contains(x, z)) {
                    continue;
                }
                int g = top(area, field, crater, scratch, x, z);
                if (g > best) {
                    best = g;
                    bestR = r;
                }
            }
            if (best == Integer.MIN_VALUE) {
                continue;
            }
            crestHeights.add(best);
            crestRadii.add(bestR);
            double steepest = 0;
            for (double r = crater.floorRadius(); r + 6 <= bestR; r += 2) {
                int x0 = (int) Math.floor(crater.x() + c * r);
                int z0 = (int) Math.floor(crater.z() + s * r);
                int x1 = (int) Math.floor(crater.x() + c * (r + 6));
                int z1 = (int) Math.floor(crater.z() + s * (r + 6));
                steepest = Math.max(steepest, (top(area, field, crater, scratch, x1, z1) - top(area, field, crater, scratch, x0, z0)) / 6.0);
            }
            slopes.add(steepest);
        }
        double crest = LandformChecks.quantile(crestHeights, 0.5);
        double rim = LandformChecks.quantile(crestRadii, 0.5);
        DoubleArrayList floors = new DoubleArrayList();
        DoubleArrayList around = new DoubleArrayList();
        int inside = 0;
        int insideAlien = 0;
        int outside = 0;
        int outsideAlien = 0;
        int dryInside = 0;
        int stray = 0;
        StringBuilder strayAt = new StringBuilder();
        int poolColumns = 0;
        int poolWet = 0;
        int floorColumns = 0;
        int floorCovered = 0;
        int grown = 0;
        int steep = 0;
        int rocky = 0;
        for (int z = 1; z + 1 < area.depth; z++) {
            for (int x = 1; x + 1 < area.width; x++) {
                int blockX = area.minX + x;
                int blockZ = area.minZ + z;
                double r = Math.hypot(blockX + 0.5 - crater.x(), blockZ + 0.5 - crater.z());
                if (r > crater.mainReach() + MARGIN - 2) {
                    continue;
                }
                field.shape(crater, blockX, blockZ, shape);
                boolean alienBiome = area.biome(blockX, 120, blockZ).is(TerrainsBiomes.ALIEN_CRATER);
                if (r < rim - 4) {
                    inside++;
                    insideAlien += alienBiome ? 1 : 0;
                } else if (r > rim + 12) {
                    outside++;
                    outsideAlien += alienBiome ? 1 : 0;
                }
                int g = top(area, field, crater, scratch, blockX, blockZ);
                if (g == GeneratorProbe.NONE) {
                    continue;
                }
                boolean wet = wetColumn(area, blockX, blockZ, g, g + 12);
                double rho = 10;
                for (Crater.Pool pool : crater.pools()) {
                    rho = Math.min(rho, field.poolRho(pool, blockX + 0.5, blockZ + 0.5));
                }
                if (r < rim - 3) {
                    if (rho >= CraterField.POOL_BANK) {
                        dryInside++;
                        stray += wet ? 1 : 0;
                        if (wet && strayAt.length() < 160) {
                            strayAt.append(String.format(Locale.ROOT, " (%d, %d, %d)", blockX, g, blockZ));
                        }
                    } else if (rho < 0.9) {
                        poolColumns++;
                        poolWet += wet ? 1 : 0;
                    }
                }
                boolean disturbed = disturbed(crater, blockX + 0.5, blockZ + 0.5, true);
                if (r < crater.floorRadius() - 2 && rho >= CraterField.POOL_BANK && !wet && !disturbed) {
                    floors.add(g);
                }
                if (r < crater.floorRadius() - 2 && rho >= CraterField.POOL_BANK + 0.4 && !wet && !disturbed) {
                    floorColumns++;
                    BlockState top = area.state(blockX, g, blockZ);
                    floorCovered += top.is(TerrainsBlocks.ALIEN_TURF.get()) || top.is(TerrainsBlocks.ALIEN_SOIL.get()) ? 1 : 0;
                    grown += loose(area.state(blockX, g + 1, blockZ)) ? 1 : 0;
                }
                if (shape.zone == CraterField.WALL && shape.slope > 0.65) {
                    int east = top(area, field, crater, scratch, blockX + 1, blockZ);
                    int west = top(area, field, crater, scratch, blockX - 1, blockZ);
                    int south = top(area, field, crater, scratch, blockX, blockZ + 1);
                    int north = top(area, field, crater, scratch, blockX, blockZ - 1);
                    if (Math.max(Math.abs(east - west), Math.abs(south - north)) >= 2) {
                        steep++;
                        BlockState top = area.state(blockX, g, blockZ);
                        rocky += top.is(Blocks.TUFF) || top.is(Blocks.DEEPSLATE) || top.is(Blocks.CALCITE) || top.is(Blocks.SMOOTH_BASALT)
                                || top.is(BlockTags.BASE_STONE_OVERWORLD) || top.is(TerrainsBlocks.IMPACTITE.get()) || top.is(TerrainsBlocks.GLOWING_IMPACTITE.get())
                                || crystal(top) ? 1 : 0;
                    }
                }
                if (r > crater.radius() + crater.ejecta() + 6 && r < crater.radius() + crater.ejecta() + 18) {
                    around.add(g);
                }
            }
        }
        double floor = LandformChecks.quantile(floors, 0.5);
        double surroundings = LandformChecks.quantile(around, 0.5);
        int stems = area.count((y, state) -> state.is(TerrainsBlocks.ALIEN_STEM.get()) && y > floor - 3);
        int small = 0;
        int medium = 0;
        int giantStems = 0;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        it.unimi.dsi.fastutil.longs.LongArrayList queue = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                int blockX = area.minX + x;
                int blockZ = area.minZ + z;
                for (int y = (int) floor - 12; y < (int) crest + 4; y++) {
                    long start = net.minecraft.core.BlockPos.asLong(blockX, y, blockZ);
                    if (!area.state(blockX, y, blockZ).is(TerrainsBlocks.ALIEN_STEM.get()) || seen.contains(start)) {
                        continue;
                    }
                    seen.add(start);
                    queue.clear();
                    queue.add(start);
                    int low = y;
                    int high = y;
                    while (!queue.isEmpty()) {
                        long at = queue.removeLong(queue.size() - 1);
                        int ax = net.minecraft.core.BlockPos.getX(at);
                        int ay = net.minecraft.core.BlockPos.getY(at);
                        int az = net.minecraft.core.BlockPos.getZ(at);
                        low = Math.min(low, ay);
                        high = Math.max(high, ay);
                        for (Direction side : Direction.values()) {
                            int nx = ax + side.getStepX();
                            int ny = ay + side.getStepY();
                            int nz = az + side.getStepZ();
                            long next = net.minecraft.core.BlockPos.asLong(nx, ny, nz);
                            if (area.contains(nx, nz) && !seen.contains(next) && area.state(nx, ny, nz).is(TerrainsBlocks.ALIEN_STEM.get())) {
                                seen.add(next);
                                queue.add(next);
                            }
                        }
                    }
                    int tall = high - low + 1;
                    if (tall >= 14) {
                        giantStems++;
                    } else if (tall >= 7) {
                        medium++;
                    } else if (tall >= 4) {
                        small++;
                    }
                }
            }
        }
        int bases = small + medium + giantStems;
        int emitters = area.count((y, state) -> y > floor - 6 && state.getLightEmission() >= 7);
        int bedLights = area.count((y, state) -> y < floor + 2 && y > floor - 8 && (state.is(TerrainsBlocks.STAR_CORE.get())
                || state.is(TerrainsBlocks.GLOWING_IMPACTITE.get()) || crystal(state) || y <= floor - 1 && state.is(TerrainsBlocks.GLOW_POD.get())));
        Crater.Meteor m = crater.meteor();
        int body = 0;
        int buried = 0;
        int open = 0;
        int hollow = 0;
        int highest = Integer.MIN_VALUE;
        int footprint = 0;
        int seated = 0;
        int floorY = Mth.floor(floor);
        double bodyReach = Math.max(m.spanAlong, m.across) * 1.25 + 1;
        for (int x = Mth.floor(m.x - bodyReach); x <= Mth.ceil(m.x + bodyReach); x++) {
            for (int z = Mth.floor(m.z - bodyReach); z <= Mth.ceil(m.z + bodyReach); z++) {
                if (!area.contains(x, z)) {
                    continue;
                }
                int lowest = Integer.MAX_VALUE;
                boolean covered = false;
                for (int y = Mth.ceil(m.top) + 4; y >= Mth.floor(m.bottom) - 3; y--) {
                    BlockState state = area.state(x, y, z);
                    double depth = CraterImpact.depth(field, m, x, y, z);
                    if (depth <= 1 && meteorite(state)) {
                        body++;
                        buried += y <= floorY ? 1 : 0;
                        highest = Math.max(highest, y);
                        lowest = Math.min(lowest, y);
                        if (!covered && depth < CraterImpact.MANTLE && (crystal(state) || state.getLightEmission() >= 10)) {
                            open++;
                        }
                    } else if (depth < CraterImpact.CAVITY && state.isAir()) {
                        hollow++;
                    }
                    if (!state.isAir() && !loose(state)) {
                        covered = true;
                    }
                }
                if (m.gap(x + 0.5, z + 0.5) < -0.5 && lowest != Integer.MAX_VALUE) {
                    footprint++;
                    BlockState below = area.state(x, lowest - 1, z);
                    seated += !below.isAir() && below.getFluidState().isEmpty() ? 1 : 0;
                }
            }
        }
        diameters.add(2 * rim);
        depths.add(crest - floor);
        rimAbove.add(crest - surroundings);
        wallSlopes.add(LandformChecks.quantile(slopes, 0.5));
        strayWater.add(100.0 * stray / Math.max(1, dryInside));
        if (poolColumns > 0) {
            poolsWet.add(100.0 * poolWet / poolColumns);
        }
        poolLights.add((double) bedLights / Math.max(1, crater.pools().length));
        floorCover.add(100.0 * floorCovered / Math.max(1, floorColumns));
        wallRock.add(100.0 * rocky / Math.max(1, steep));
        fungi.add(bases);
        tallFungi.add(medium + giantStems);
        meteorBlocks.add(body);
        meteorExposed.add(highest == Integer.MIN_VALUE ? 0 : highest - floor);
        meteorBuried.add(100.0 * buried / Math.max(1, body));
        meteorSeated.add(100.0 * seated / Math.max(1, footprint));
        meteorOpen.add(open);
        meteorHollow.add(hollow);
        undergrowth.add(100.0 * grown / Math.max(1, floorColumns));
        lights.add(emitters);
        biomeInside.add(100.0 * insideAlien / Math.max(1, inside));
        biomeOutside.add(100.0 * outsideAlien / Math.max(1, outside));
        checks.detail("seed %d: crater at (%.0f, %.0f): planned radius %.0f, floor %.1f, rim rise %.1f, ejecta %.0f, %d pools, %d pits %s, meteorite %.0f x %.0f x %.0f tilted %.0f deg, centre y %.1f, top y %.1f, %d plates, %d cracks, %d pieces, %d roots, %d clusters, %d islands, %d giant fungi%s",
                seed, crater.x(), crater.z(), crater.radius(), crater.floor(), crater.rimRise(), crater.ejecta(), crater.pools().length, crater.pits().length,
                java.util.Arrays.stream(crater.pits()).map(p -> String.format(Locale.ROOT, "%.0f", p.radius())).toList(), 2 * m.along, 2 * m.across, 2 * m.up,
                Math.toDegrees(m.pitch), m.y, m.top, crater.plates().length, crater.fissures().length, crater.pieces().length, crater.roots().length,
                crater.clusters().length, crater.islands().length, crater.fungi().length, crater.flat() ? ", on flat land" : "");
        checks.detail("seed %d: measured rim radius %.0f, crest %.0f, floor %.0f, surroundings %.0f; steepest wall per ray %s; stray water %d of %d dry columns%s; pools %d of %d wet, %d bed lights",
                seed, rim, crest, floor, surroundings, LandformChecks.spread(slopes), stray, dryInside, strayAt, poolWet, poolColumns, bedLights);
        checks.detail("seed %d: floor %d columns, %.0f %% alien turf; steep walls %d columns, %.0f %% rock; %d fungus trees (%d small, %d medium, %d giant; %d stem blocks), %d light blocks",
                seed, floorColumns, 100.0 * floorCovered / Math.max(1, floorColumns), steep, 100.0 * rocky / Math.max(1, steep), bases, small, medium, giantStems, stems, emitters);
        checks.detail("seed %d: meteorite %d blocks, top %d (floor %.0f), %d below the floor, %d of %d footprint columns seated, %d glowing blocks open to the sky, %d hollow air; alien biome %.0f %% inside the rim, %.1f %% outside",
                seed, body, highest, floor, buried, seated, footprint, open, hollow, 100.0 * insideAlien / Math.max(1, inside), 100.0 * outsideAlien / Math.max(1, outside));
    }

    private static boolean meteorite(BlockState state) {
        return state.is(TerrainsBlocks.IMPACTITE.get()) || state.is(TerrainsBlocks.GLOWING_IMPACTITE.get()) || state.is(TerrainsBlocks.STAR_CORE.get()) || crystal(state);
    }

    private static boolean disturbed(Crater crater, double x, double z, boolean heave) {
        Crater.Meteor m = crater.meteor();
        if (m.outline(x, z) < 1 || heave && m.gap(x, z) < CraterField.HEAVE_REACH_FRONT + 1) {
            return true;
        }
        for (Crater.Plate plate : crater.plates()) {
            if (plate.covers(x, z, 1)) {
                return true;
            }
        }
        for (Crater.Piece piece : crater.pieces()) {
            if (Math.hypot(x - piece.x(), z - piece.z()) < piece.reach() + 1) {
                return true;
            }
        }
        for (Crater.Cluster cluster : crater.clusters()) {
            if (Math.hypot(x - cluster.x(), z - cluster.z()) < cluster.reach() + 1) {
                return true;
            }
        }
        for (Crater.Island island : crater.islands()) {
            if (Math.hypot(x - island.x(), z - island.z()) < island.reach()) {
                return true;
            }
        }
        for (Crater.Fissure fissure : crater.fissures()) {
            if (fissure.gap(x, z, null) < fissure.width() + 2) {
                return true;
            }
        }
        return false;
    }

    private static boolean nearStem(Crater crater, double x, double z) {
        for (Crater.Fungus fungus : crater.fungi()) {
            if (Math.hypot(x - fungus.x(), z - fungus.z()) < fungus.stem() + 3.5) {
                return true;
            }
        }
        return false;
    }

    private static void pointAt(double[] xs, double[] zs, double t, double[] out) {
        double total = 0;
        for (int k = 1; k < xs.length; k++) {
            total += Math.hypot(xs[k] - xs[k - 1], zs[k] - zs[k - 1]);
        }
        double target = t * total;
        for (int k = 1; k < xs.length; k++) {
            double length = Math.hypot(xs[k] - xs[k - 1], zs[k] - zs[k - 1]);
            if (target <= length || k == xs.length - 1) {
                double s = length < 1.0e-9 ? 0 : Math.min(1, target / length);
                out[0] = xs[k - 1] + (xs[k] - xs[k - 1]) * s;
                out[1] = zs[k - 1] + (zs[k] - zs[k - 1]) * s;
                return;
            }
            target -= length;
        }
    }

    private static boolean loose(BlockState state) {
        return state.is(TerrainsBlocks.ALIEN_FOLIAGE.get()) || state.is(TerrainsBlocks.GLOW_POD.get()) || state.is(TerrainsBlocks.ALIEN_TENDRIL.get());
    }

    private static boolean isle(BlockState state) {
        return state.is(TerrainsBlocks.IMPACTITE.get()) || state.is(TerrainsBlocks.GLOWING_IMPACTITE.get()) || state.is(Blocks.STONE) || state.is(TerrainsBlocks.ALIEN_SOIL.get())
                || state.is(TerrainsBlocks.ALIEN_TURF.get()) || crystal(state);
    }

    private void parts(GeneratedArea area, Crater crater, CraterField field, long seed) {
        int floor = Mth.floor(crater.floor());
        int buriedPieces = 0;
        StringBuilder pieceNotes = new StringBuilder();
        for (Crater.Piece piece : crater.pieces()) {
            int reach = (int) Math.ceil(piece.reach());
            int planned = Mth.floor(piece.y());
            int above = 0;
            int below = 0;
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    for (int y = Mth.floor(piece.y()) - reach; y <= Mth.ceil(piece.y()) + reach; y++) {
                        if (meteorite(area.state(Mth.floor(piece.x()) + dx, y, Mth.floor(piece.z()) + dz))) {
                            if (y > planned) {
                                above++;
                            } else {
                                below++;
                            }
                        }
                    }
                }
            }
            buriedPieces += above >= 8 && below >= 8 ? 1 : 0;
            pieceNotes.append(String.format(Locale.ROOT, " r %.1f %d up %d down;", piece.radius(), above, below));
        }
        piecesMade.add(crater.pieces().length);
        piecesBuried.add(100.0 * buriedPieces / Math.max(1, crater.pieces().length));
        int raisedPlates = 0;
        StringBuilder plateNotes = new StringBuilder();
        for (Crater.Plate plate : crater.plates()) {
            double c = Math.cos(plate.angle());
            double s = Math.sin(plate.angle());
            int px = Mth.floor(plate.x() + c * 1.2);
            int pz = Mth.floor(plate.z() + s * 1.2);
            int top = ground(area, px, pz, floor + 24);
            BlockState surface = area.state(px, top, pz);
            double off = plate.width() * 0.6 + 2.5;
            int left = ground(area, Mth.floor(plate.x() + c * 2 - s * off), Mth.floor(plate.z() + s * 2 + c * off), floor + 24);
            int right = ground(area, Mth.floor(plate.x() + c * 2 + s * off), Mth.floor(plate.z() + s * 2 - c * off), floor + 24);
            int side = Math.min(left, right);
            boolean raised = surface.is(TerrainsBlocks.ALIEN_TURF.get()) && top - side >= 2;
            raisedPlates += raised ? 1 : 0;
            plateNotes.append(String.format(Locale.ROOT, " %s %d over %d;", surface.getBlock().getDescriptionId().replace("block.", ""), top, side));
        }
        platesMade.add(crater.plates().length);
        platesRaised.add(100.0 * raisedPlates / Math.max(1, crater.plates().length));
        int mainRoots = 0;
        int intactRoots = 0;
        StringBuilder rootNotes = new StringBuilder();
        double[] at = new double[2];
        for (Crater.Root root : crater.roots()) {
            if (root.width() < 1.75) {
                continue;
            }
            mainRoots++;
            int samples = 0;
            int present = 0;
            for (int k = 3; k <= 19; k++) {
                pointAt(root.xs(), root.zs(), k / 20.0, at);
                if (crater.meteor().outline(at[0], at[1]) < 0.5 || disturbed(crater, at[0], at[1], false) || nearStem(crater, at[0], at[1])) {
                    continue;
                }
                int x = Mth.floor(at[0]);
                int z = Mth.floor(at[1]);
                int g = ground(area, x, z, floor + 24);
                if (g == GeneratorProbe.NONE || wetColumn(area, x, z, g, g + 3)) {
                    continue;
                }
                samples++;
                boolean found = false;
                for (int dx = -1; dx <= 1 && !found; dx++) {
                    for (int dz = -1; dz <= 1 && !found; dz++) {
                        for (int y = g - 2; y <= g + 2 && !found; y++) {
                            found = area.state(x + dx, y, z + dz).is(TerrainsBlocks.ALIEN_TENDRIL.get());
                        }
                    }
                }
                present += found ? 1 : 0;
                if (!found && rootNotes.length() < 1800) {
                    rootNotes.append(String.format(Locale.ROOT, " miss (%d, %d) g %d %s/%s/%s;", x, z, g, area.state(x, g, z).getBlock().getDescriptionId().replace("block.", ""),
                            area.state(x, g + 1, z).getBlock().getDescriptionId().replace("block.", ""), area.state(x, g + 2, z).getBlock().getDescriptionId().replace("block.", "")));
                }
            }
            intactRoots += present >= 0.8 * samples ? 1 : 0;
            rootNotes.append(String.format(Locale.ROOT, " %d of %d;", present, samples));
        }
        rootsMade.add(mainRoots);
        rootsIntact.add(100.0 * intactRoots / Math.max(1, mainRoots));
        int glowingClusters = 0;
        int tallest = 0;
        for (Crater.Cluster cluster : crater.clusters()) {
            int reach = (int) Math.ceil(cluster.reach()) + 1;
            int crystals = 0;
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int x = Mth.floor(cluster.x()) + dx;
                    int z = Mth.floor(cluster.z()) + dz;
                    if (crater.meteor().gap(x + 0.5, z + 0.5) < 0.3) {
                        continue;
                    }
                    int stack = 0;
                    for (int y = floor - 4; y <= floor + 16; y++) {
                        if (crystal(area.state(x, y, z))) {
                            crystals++;
                            stack++;
                            tallest = Math.max(tallest, stack);
                        } else {
                            stack = 0;
                        }
                    }
                }
            }
            glowingClusters += crystals >= 2 ? 1 : 0;
        }
        clustersMade.add(glowingClusters);
        clusterTallest.add(tallest);
        int giants = 0;
        int standing = 0;
        int rooted = 0;
        int pods = 0;
        StringBuilder trees = new StringBuilder();
        for (Crater.Fungus fungus : crater.fungi()) {
            giants++;
            int bx = Mth.floor(fungus.x());
            int bz = Mth.floor(fungus.z());
            int tx = Mth.floor(fungus.centreX(fungus.height() - 2));
            int tz = Mth.floor(fungus.centreZ(fungus.height() - 2));
            boolean stem = area.state(bx, fungus.ground() + 2, bz).is(TerrainsBlocks.ALIEN_STEM.get())
                    && area.state(tx, fungus.capY() - 2, tz).is(TerrainsBlocks.ALIEN_STEM.get());
            int cx = Mth.floor(fungus.centreX(fungus.height()));
            int cz = Mth.floor(fungus.centreZ(fungus.height()));
            int capBlocks = 0;
            int here = 0;
            for (int dx = -fungus.cap(); dx <= fungus.cap(); dx++) {
                for (int dz = -fungus.cap(); dz <= fungus.cap(); dz++) {
                    for (int y = fungus.capY() - 3; y <= fungus.capY() + 4; y++) {
                        BlockState state = area.state(cx + dx, y, cz + dz);
                        capBlocks += state.is(TerrainsBlocks.ALIEN_CAP.get()) || state.is(TerrainsBlocks.GLOW_POD.get()) ? 1 : 0;
                        here += state.is(TerrainsBlocks.GLOW_POD.get()) ? 1 : 0;
                    }
                }
            }
            boolean capped = capBlocks >= 0.5 * Math.PI * fungus.cap() * fungus.cap();
            standing += stem && capped ? 1 : 0;
            int y = fungus.ground() + 2;
            while (y > fungus.ground() - 12 && area.state(bx, y - 1, bz).is(TerrainsBlocks.ALIEN_STEM.get())) {
                y--;
            }
            rooted += area.state(bx, y - 1, bz).isSolid() ? 1 : 0;
            if (!area.state(bx, y - 1, bz).isSolid()) {
                trees.append(String.format(Locale.ROOT, " unrooted at (%d, %d, %d) over %s planned ground %d;", bx, y - 1, bz, area.state(bx, y - 1, bz).getBlock().getDescriptionId(), fungus.ground()));
            }
            pods += here;
            trees.append(String.format(Locale.ROOT, " %d tall cap %d%s%s %d pods;", fungus.height(), fungus.cap(), stem ? "" : " no stem", capped ? "" : " no cap", here));
        }
        giantsMade.add(giants);
        giantsStanding.add(100.0 * standing / Math.max(1, giants));
        giantsRooted.add(100.0 * rooted / Math.max(1, giants));
        capPods.add((double) pods / Math.max(1, giants));
        int floating = 0;
        int scarred = 0;
        int overgrown = 0;
        int drapes = 0;
        for (Crater.Island island : crater.islands()) {
            int x = Mth.floor(island.x());
            int z = Mth.floor(island.z());
            int lowest = Integer.MAX_VALUE;
            for (int y = Mth.floor(island.y() - island.depth()) - 3; y <= Mth.floor(island.y()) + 3; y++) {
                if (isle(area.state(x, y, z))) {
                    lowest = Math.min(lowest, y);
                }
            }
            if (lowest == Integer.MAX_VALUE) {
                continue;
            }
            boolean free = true;
            for (int y = lowest - 1; y >= lowest - 6; y--) {
                BlockState state = area.state(x, y, z);
                if (!state.isAir() && !loose(state)) {
                    free = false;
                    break;
                }
            }
            floating += free ? 1 : 0;
            int reach = (int) Math.ceil(island.reach());
            int above = 0;
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    for (int y = Mth.floor(island.y() - island.depth()) - 9; y <= Mth.floor(island.y()) + island.fungus() + 6; y++) {
                        BlockState state = area.state(x + dx, y, z + dz);
                        if (y > island.y() + 0.5) {
                            above += loose(state) || state.is(TerrainsBlocks.ALIEN_STEM.get()) || state.is(TerrainsBlocks.ALIEN_CAP.get()) ? 1 : 0;
                        } else if (y < island.y() - 1 && y > island.ground() + 1) {
                            drapes += state.is(TerrainsBlocks.ALIEN_FOLIAGE.get()) || state.is(TerrainsBlocks.ALIEN_TENDRIL.get()) ? 1 : 0;
                        }
                    }
                }
            }
            overgrown += above >= 3 ? 1 : 0;
            int under = ground(area, x, z, Mth.floor(island.y() - island.depth() * 1.2) - 2);
            DoubleArrayList edge = new DoubleArrayList();
            for (int k = 0; k < 8; k++) {
                double angle = 2 * Math.PI * k / 8;
                int ex = Mth.floor(island.x() + Math.cos(angle) * (island.reach() + 1.5));
                int ez = Mth.floor(island.z() + Math.sin(angle) * (island.reach() + 1.5));
                if (area.contains(ex, ez)) {
                    edge.add(ground(area, ex, ez, Mth.floor(island.y() - island.depth() * 1.2) - 2));
                }
            }
            scarred += under != GeneratorProbe.NONE && !edge.isEmpty() && LandformChecks.quantile(edge, 0.5) - under >= 1 ? 1 : 0;
        }
        islandsFloating.add(floating);
        islandGrowth.add(100.0 * overgrown / Math.max(1, crater.islands().length));
        islandDrapes.add(drapes);
        islandScars.add(100.0 * scarred / Math.max(1, crater.islands().length));
        int smoking = 0;
        int here = 0;
        StringBuilder notes = new StringBuilder();
        for (Crater.Fissure fissure : crater.fissures()) {
            for (int i = 0; i < fissure.ventX().length; i++) {
                int x = fissure.ventX()[i];
                int z = fissure.ventZ()[i];
                vents++;
                here++;
                boolean seen = false;
                for (int y = floor - 10; y <= floor + 4; y++) {
                    BlockState state = area.state(x, y, z);
                    if (state.is(TerrainsBlocks.SMOKE_VENT.get())) {
                        seen = true;
                        boolean open = true;
                        for (int k = 1; k <= 6; k++) {
                            BlockState above = area.state(x, y + k, z);
                            if (open && !above.isAir()) {
                                notes.append(String.format(Locale.ROOT, " (%d, %d) covered by %s %d up;", x, z, above.getBlock().getDescriptionId(), k));
                                open = false;
                            }
                        }
                        smoking += open ? 1 : 0;
                        ventEntities += area.chunk(x, z).getBlockEntity(new BlockPos(x, y, z)) != null ? 1 : 0;
                        break;
                    }
                }
                if (!seen) {
                    int y = floor + 30;
                    while (y > floor - 12 && area.state(x, y, z).isAir()) {
                        y--;
                    }
                    notes.append(String.format(Locale.ROOT, " (%d, %d) no vent, top %s at %d (floor %d);", x, z, area.state(x, y, z).getBlock().getDescriptionId(), y, floor));
                }
            }
        }
        smokes.add(smoking);
        int vein = 0;
        CraterField.Shape shape = new CraterField.Shape();
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                int blockX = area.minX + x;
                int blockZ = area.minZ + z;
                double r = Math.hypot(blockX + 0.5 - crater.x(), blockZ + 0.5 - crater.z());
                if (r > crater.radius() * 1.06 || r < crater.floorRadius() * 0.9) {
                    continue;
                }
                field.shape(crater, blockX, blockZ, shape);
                if (shape.zone != CraterField.WALL) {
                    continue;
                }
                for (int y = Mth.floor(shape.inner) - 5; y <= Mth.floor(shape.inner) + 2; y++) {
                    BlockState state = area.state(blockX, y, blockZ);
                    vein += state.is(TerrainsBlocks.GLOWING_IMPACTITE.get()) || crystal(state) ? 1 : 0;
                }
            }
        }
        veins.add(vein);
        checks.detail("seed %d: %d giant fungi (%d standing with caps, %d rooted):%s %d of %d islands floating (%d overgrown, %d drape blocks, %d over a scar); %d glowing wall vein blocks; %d of %d vents smoking%s",
                seed, giants, standing, rooted, trees, floating, crater.islands().length, overgrown, drapes, scarred, vein, smoking, here, notes);
        checks.detail("seed %d: %d pieces (%d half-buried):%s %d plates (%d raised):%s %d main roots (%d unbroken):%s %d crystal clusters (%d with crystals), tallest stack %d",
                seed, crater.pieces().length, buriedPieces, pieceNotes, crater.plates().length, raisedPlates, plateNotes, mainRoots, intactRoots, rootNotes,
                crater.clusters().length, glowingClusters, tallest);
    }

    private void impact(GeneratedArea area, Crater crater, CraterField field, GeneratorProbe probe, long seed) {
        CraterField.Shape shape = new CraterField.Shape();
        CraterField.Shape scratch = new CraterField.Shape();
        int called = 0;
        int calledImpact = 0;
        int other = 0;
        int otherImpact = 0;
        int beyond = 0;
        int beyondImpact = 0;
        int ring = 0;
        int ringImpact = 0;
        int horizontal = 0;
        int radial = 0;
        int trunks = 0;
        int edgeTrunks = 0;
        StringBuilder where = new StringBuilder();
        int stumpCount = 0;
        int shards = 0;
        double inner = crater.radius() * 1.05 + 6;
        double outer = crater.radius() * 1.35;
        int zoned = 0;
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                var biome = area.biome(area.minX + x, 120, area.minZ + z);
                zoned += biome.is(TerrainsBiomes.IMPACT_ZONE) || biome.is(TerrainsBiomes.ALIEN_CRATER) ? 1 : 0;
            }
        }
        for (int z = 1; z + 1 < area.depth; z++) {
            for (int x = 1; x + 1 < area.width; x++) {
                int blockX = area.minX + x;
                int blockZ = area.minZ + z;
                double dx = blockX + 0.5 - crater.x();
                double dz = blockZ + 0.5 - crater.z();
                double r = Math.hypot(dx, dz);
                if (r < inner) {
                    continue;
                }
                boolean impact = area.biome(blockX, 120, blockZ).is(TerrainsBiomes.IMPACT_ZONE);
                if (r > crater.radius() * 1.75) {
                    if (r < crater.blastReach() + MARGIN - 2) {
                        beyond++;
                        beyondImpact += impact ? 1 : 0;
                    }
                    continue;
                }
                if ((blockX & 3) == 0 && (blockZ & 3) == 0) {
                    field.shape(crater, blockX, blockZ, shape);
                    if (shape.biome == CraterField.BLAST && CraterShape.green(probe.temperature(blockX, blockZ), probe.vegetation(blockX, blockZ))) {
                        called++;
                        calledImpact += impact ? 1 : 0;
                    } else {
                        other++;
                        otherImpact += impact ? 1 : 0;
                    }
                }
                if (r < outer) {
                    ring++;
                    ringImpact += impact ? 1 : 0;
                }
                if (!impact) {
                    continue;
                }
                int g = top(area, field, crater, scratch, blockX, blockZ);
                if (g == GeneratorProbe.NONE) {
                    continue;
                }
                BlockState ground = area.state(blockX, g, blockZ);
                BlockState lying = area.state(blockX, g + 1, blockZ);
                if (lying.is(BlockTags.LOGS) || ground.is(TerrainsBlocks.CHARRED_LOG.get()) && ground.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y) {
                    BlockState log = lying.is(BlockTags.LOGS) ? lying : ground;
                    Direction.Axis axis = log.getValue(RotatedPillarBlock.AXIS);
                    if (axis == Direction.Axis.Y) {
                        if (area.state(blockX, g + 2, blockZ).is(BlockTags.LOGS) && area.state(blockX, g + 3, blockZ).is(BlockTags.LOGS)) {
                            boolean deep = true;
                            for (int[] step : new int[][]{{6, 0}, {-6, 0}, {0, 6}, {0, -6}}) {
                                deep &= area.biome(blockX + step[0], 120, blockZ + step[1]).is(TerrainsBiomes.IMPACT_ZONE);
                            }
                            if (deep) {
                                trunks++;
                                where.append(String.format(Locale.ROOT, " %s at (%d, %d, %d) %.2f radii;", log.getBlock().getDescriptionId(), blockX, g + 1, blockZ, r / crater.radius()));
                            } else {
                                edgeTrunks++;
                            }
                        }
                    } else {
                        horizontal++;
                        radial += (axis == Direction.Axis.X) == (Math.abs(dx) >= Math.abs(dz)) ? 1 : 0;
                    }
                }
                if (ground.is(TerrainsBlocks.CHARRED_LOG.get()) && ground.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y && !area.state(blockX, g - 1, blockZ).is(TerrainsBlocks.CHARRED_LOG.get())) {
                    stumpCount++;
                }
                for (int y = g - 1; y <= g + 1; y++) {
                    BlockState state = area.state(blockX, y, blockZ);
                    boolean open = scratch.zone == CraterField.EJECTA || scratch.zone == CraterField.NONE;
                    if (open && (state.is(TerrainsBlocks.IMPACTITE.get()) || state.is(TerrainsBlocks.GLOWING_IMPACTITE.get()) || state.is(Blocks.CRYING_OBSIDIAN) || state.is(Blocks.OBSIDIAN))) {
                        shards++;
                        break;
                    }
                }
            }
        }
        impactCalled.add(called == 0 ? 100 : 100.0 * calledImpact / called);
        impactElsewhere.add(100.0 * otherImpact / Math.max(1, other));
        impactBeyond.add(100.0 * beyondImpact / Math.max(1, beyond));
        impactRing.add(100.0 * ringImpact / Math.max(1, ring));
        if (ringImpact >= 0.9 * ring) {
            outerDiameters.add(2 * Math.sqrt(zoned / Math.PI));
        }
        standingTrunks.add(trunks);
        if (ringImpact >= 0.2 * ring) {
            fallenLogs.add(horizontal / (ringImpact / 1000.0));
            radialLogs.add(100.0 * radial / Math.max(1, horizontal));
            stumps.add(stumpCount);
            impactShards.add(shards);
        }
        checks.detail("seed %d: impact zone %.0f %% of the ring out to 1.35 radii, %d of %d quarts where the field and climate call for it, %d of %d elsewhere, %d of %d beyond 1.75 radii; %d fallen log blocks (%d radial), %d charred stumps, %d standing trunks inside (%d at the zone edge), %d shard columns%s",
                seed, 100.0 * ringImpact / Math.max(1, ring), calledImpact, called, otherImpact, other, beyondImpact, beyond, horizontal, radial, stumpCount, trunks, edgeTrunks, shards, where);
    }

    private void pit(GeneratedArea area, Crater.Pit pit, long seed) {
        DoubleArrayList rims = new DoubleArrayList();
        for (int k = 0; k < 16; k++) {
            double angle = 2 * Math.PI * k / 16;
            int best = Integer.MIN_VALUE;
            for (double r = 0.5 * pit.radius(); r <= 1.5 * pit.radius() + 2; r += 1) {
                int x = (int) Math.floor(pit.x() + Math.cos(angle) * r);
                int z = (int) Math.floor(pit.z() + Math.sin(angle) * r);
                if (area.contains(x, z)) {
                    best = Math.max(best, ground(area, x, z, (int) pit.crest() + 30));
                }
            }
            if (best != Integer.MIN_VALUE) {
                rims.add(best);
            }
        }
        int fragment = 0;
        int lowest = Integer.MAX_VALUE;
        int reach = (int) Math.ceil(pit.radius() * 0.35) + 1;
        for (int x = (int) pit.x() - reach; x <= pit.x() + reach; x++) {
            for (int z = (int) pit.z() - reach; z <= pit.z() + reach; z++) {
                for (int y = (int) pit.floor() - 6; y <= pit.floor() + pit.fragment() + 4; y++) {
                    BlockState state = area.state(x, y, z);
                    if (state.is(TerrainsBlocks.GLOWING_IMPACTITE.get()) || state.is(TerrainsBlocks.STAR_CORE.get())) {
                        fragment++;
                    }
                }
                int g = ground(area, x, z, (int) pit.crest() + 30);
                if (g != GeneratorProbe.NONE && Math.hypot(x + 0.5 - pit.x(), z + 0.5 - pit.z()) < pit.radius() * 0.35) {
                    lowest = Math.min(lowest, g);
                }
            }
        }
        double crest = LandformChecks.quantile(rims, 0.5);
        pitDepths.add(lowest == Integer.MAX_VALUE ? 0 : crest - lowest);
        pitFragments.add(fragment);
        checks.detail("seed %d: pit at (%.0f, %.0f) r %.0f: planned floor %.0f crest %.0f; measured crest %.0f, lowest %d, %d fragment blocks",
                seed, pit.x(), pit.z(), pit.radius(), pit.floor(), pit.crest(), crest, lowest == Integer.MAX_VALUE ? -1 : lowest, fragment);
    }

    private void verdicts() {
        double km2 = (double) STEP * STEP / 1.0e6;
        double perCrater = land * km2 / Math.max(1, craters);
        checks.check(perCrater >= 12 && perCrater <= 25, "one crater per %.0f km2 of land (12-25; about one per 25 km2 of world): %d craters, nearest neighbour %s", perCrater, craters,
                LandformChecks.spread(spacing));
        checks.check(flat <= 0.2 * craters, "craters on flat land: %d of %d (at most 20 %%)", flat, craters);
        checks.check(mountains == 0, "craters in the mountains: %d", mountains);
        checks.check(LandformChecks.quantile(pitCounts, 1) <= 3 && LandformChecks.quantile(pitsOutside, 1) == 0,
                "a few small pits, all inside the impact zone: %s pits, %s reaching outside", LandformChecks.spread(pitCounts), LandformChecks.spread(pitsOutside));
        checks.check(range(diameters, 95, 140), "craters 100-130 blocks across (rim to rim): %s", LandformChecks.spread(diameters));
        checks.check(range(outerDiameters, 150, 215), "crater and impact zone together 150-215 blocks across where the zone rings the crater (circle of the same area): %s",
                LandformChecks.spread(outerDiameters));
        checks.check(range(depths, 12, 40), "12-40 blocks from the rim down to the floor: %s", LandformChecks.spread(depths));
        checks.check(range(rimAbove, 4, 24), "rim 4-24 blocks above the land around: %s", LandformChecks.spread(rimAbove));
        checks.check(range(wallSlopes, 0.6, 3), "steep inner walls (steepest rise per block along each ray): %s", LandformChecks.spread(wallSlopes));
        checks.check(LandformChecks.quantile(strayWater, 1) <= 1, "no stray water inside the crater: %s %%", LandformChecks.spread(strayWater));
        checks.check(poolsWet.isEmpty() || range(poolsWet, 85, 100), "glowing pools hold water: %s %%", LandformChecks.spread(poolsWet));
        checks.check(range(poolLights, 3, 1.0e9), "light blocks under each pool: %s", LandformChecks.spread(poolLights));
        checks.check(!monsters, "no ordinary monsters spawn in the crater: %s", monsters ? "monster spawners listed" : "none listed");
        checks.check(range(floorCover, 70, 100), "floor covered in alien turf and soil: %s %%", LandformChecks.spread(floorCover));
        checks.check(range(undergrowth, 15, 70), "alien undergrowth on the floor (foliage, glow pods, creeping roots): %s %% of the floor", LandformChecks.spread(undergrowth));
        checks.check(range(wallRock, 50, 100), "steep walls are bare rock: %s %%", LandformChecks.spread(wallRock));
        checks.check(range(fungi, 12, 1.0e9) && range(tallFungi, 5, 1.0e9), "fungus trees in the crater (4+ blocks tall): %s, of them 7+ tall: %s", LandformChecks.spread(fungi),
                LandformChecks.spread(tallFungi));
        checks.check(range(giantsMade, 3, 6) && range(giantsStanding, 100, 100) && range(giantsRooted, 100, 100) && range(capPods, 1, 1.0e9),
                "giant fungi: %s per crater, %s %% standing with caps, %s %% rooted in the ground, %s glow pods per cap", LandformChecks.spread(giantsMade),
                LandformChecks.spread(giantsStanding), LandformChecks.spread(giantsRooted), LandformChecks.spread(capPods));
        checks.check(range(meteorBlocks, 1500, 1.0e9) && range(meteorExposed, 8, 13), "a meteorite sticks out of the crater floor: %s blocks, top %s blocks above the floor",
                LandformChecks.spread(meteorBlocks), LandformChecks.spread(meteorExposed));
        checks.check(range(meteorBuried, 25, 60) && LandformChecks.quantile(meteorSeated, 0) >= 95,
                "it is driven into the ground: %s %% of it below the floor, %s %% of its footprint seated with no gap below", LandformChecks.spread(meteorBuried),
                LandformChecks.spread(meteorSeated));
        checks.check(range(meteorOpen, 15, 1.0e9) && range(meteorHollow, 40, 1.0e9),
                "its split top shows the glowing geode: %s glowing or crystal blocks open to the sky, %s air blocks in the hollow", LandformChecks.spread(meteorOpen),
                LandformChecks.spread(meteorHollow));
        checks.check(range(piecesMade, 2, 3) && range(piecesBuried, 100, 100), "broken-off pieces lie half-buried nearby: %s per crater, %s %% half-buried",
                LandformChecks.spread(piecesMade), LandformChecks.spread(piecesBuried));
        checks.check(range(platesMade, 3, 5) && range(platesRaised, 80, 100), "heaved-up ground plates around the meteorite: %s per crater, %s %% raised 2+ blocks with turf on top",
                LandformChecks.spread(platesMade), LandformChecks.spread(platesRaised));
        checks.check(range(rootsMade, 3, 6) && range(rootsIntact, 80, 100), "root veins from the meteorite to each giant fungus: %s per crater, %s %% unbroken",
                LandformChecks.spread(rootsMade), LandformChecks.spread(rootsIntact));
        checks.check(range(clustersMade, 4, 1.0e9) && LandformChecks.quantile(clusterTallest, 1) <= 3,
                "crystal clusters at the meteorite's foot: %s with crystals per crater, tallest stack %s (at most 3)", LandformChecks.spread(clustersMade),
                LandformChecks.spread(clusterTallest));
        checks.check(range(islandsFloating, 2, 1.0e9) && range(islandGrowth, 80, 100) && range(islandDrapes, 15, 1.0e9) && range(islandScars, 80, 100),
                "torn-up ground floats over its scar: %s floating per crater, %s %% with growth on top, %s hanging blocks below, %s %% over a sunken scar",
                LandformChecks.spread(islandsFloating), LandformChecks.spread(islandGrowth), LandformChecks.spread(islandDrapes), LandformChecks.spread(islandScars));
        checks.check(LandformChecks.quantile(smokes, 0) >= 4 && ventEntities == 0, "smoke columns from the cracks around the meteorite: %s per crater, %d vents, %d with a block entity",
                LandformChecks.spread(smokes), vents, ventEntities);
        checks.check(range(veins, 40, 1.0e9), "glowing veins on the crater walls (blocks): %s", LandformChecks.spread(veins));
        checks.check(range(impactCalled, 97, 100) && LandformChecks.quantile(impactElsewhere, 1) <= 1 && LandformChecks.quantile(impactBeyond, 1) <= 0.5,
                "impact zone where the crater and a green climate call for it: %s %%; elsewhere %s %%, beyond 1.75 radii %s %%", LandformChecks.spread(impactCalled),
                LandformChecks.spread(impactElsewhere), LandformChecks.spread(impactBeyond));
        checks.check(LandformChecks.quantile(standingTrunks, 1) == 0 && (LandformChecks.quantile(impactRing, 1) < 20 || range(radialLogs, 75, 100)),
                "trees in the impact zone lie flat and point away from the crater: %s %% of fallen logs radial, %s standing trunks away from the zone edge, %s fallen logs per 1000 m2, %s charred stumps",
                LandformChecks.spread(radialLogs), LandformChecks.spread(standingTrunks), LandformChecks.spread(fallenLogs), LandformChecks.spread(stumps));
        checks.check(LandformChecks.quantile(impactRing, 1) < 20 || range(impactShards, 10, 1.0e9), "half-buried impactite in the impact zone (columns): %s",
                LandformChecks.spread(impactShards));
        checks.check(!villages, "no village can start in the impact zone (village biome tags): %s", villages ? "tagged" : "none");
        checks.check(range(lights, 400, 1.0e9), "light blocks in the crater: %s", LandformChecks.spread(lights));
        checks.check(range(biomeInside, 90, 100) && LandformChecks.quantile(biomeOutside, 1) <= 5, "alien crater biome inside the rim %s %%, outside %s %%",
                LandformChecks.spread(biomeInside), LandformChecks.spread(biomeOutside));
        checks.check(range(pitDepths, 1.5, 15), "small craters are pits (rim to bottom): %s", LandformChecks.spread(pitDepths));
        checks.check(range(pitFragments, 3, 1.0e9), "a half-buried meteorite fragment in each small crater (blocks): %s", LandformChecks.spread(pitFragments));
        checks.check(farWrites == 0, "features stay inside the 3 x 3 chunks: %d writes outside", farWrites);
        double perChunk = decorateMillis / Math.max(1, chunks);
        checks.check(perChunk <= 12, "features %.1f ms per chunk (%d chunks)", perChunk, chunks);
        checks.info("alien crater biome %.3f %% of land (%d of %d land samples), impact zone %.3f %%, impact zone around the measured craters %s %% of the ring out to 1.35 radii",
                100.0 * alien / Math.max(1, land), alien, land, 100.0 * impactLand / Math.max(1, land), LandformChecks.spread(impactRing));
    }

    private static boolean range(DoubleArrayList values, double min, double max) {
        if (values.isEmpty()) {
            return false;
        }
        double median = LandformChecks.quantile(values, 0.5);
        return median >= min && median <= max;
    }
}

package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.karst.KarstField;
import com.mrlacar.terrains.worldgen.karst.KarstPit;
import com.mrlacar.terrains.worldgen.karst.KarstPits;
import com.mrlacar.terrains.worldgen.karst.KarstTower;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

final class KarstMetrics {
    private static final int SURVEY = 16_384;
    private static final int STEP = 64;
    private static final int WINDOW = 256;
    private static final int WINDOWS = 3;
    private static final int PITS = 2;
    private static final int MEASURED_SEEDS = 2;
    private static final Set<String> FOREST = Set.of("minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest", "minecraft:old_growth_birch_forest",
            "minecraft:dark_forest", "minecraft:jungle", "minecraft:sparse_jungle", "minecraft:bamboo_jungle");
    private static final byte OTHER = 0;
    private static final byte KARST = 1;
    private static final byte WOODED_HILLS = 2;
    private static final byte WOODED = 3;
    private static final byte SEA = 4;
    private static final int NEAR = 1;
    private static final int PIT = 2;
    private static final int VALLEY = 58;

    private final LandformChecks checks = new LandformChecks();
    private final long[] kinds = new long[5];
    private final DoubleArrayList towerHeights = new DoubleArrayList();
    private final DoubleArrayList steepness = new DoubleArrayList();
    private final DoubleArrayList pitDepths = new DoubleArrayList();
    private final DoubleArrayList pitWidths = new DoubleArrayList();
    private final DoubleArrayList pitSoil = new DoubleArrayList();
    private final DoubleArrayList pitTrees = new DoubleArrayList();
    private long valleyPatches;
    private long levelPatches;
    private long gentlePatches;
    private long innerPatches;
    private long innerLevel;
    private long innerGentle;
    private long columns;
    private long wet;
    private long towerColumns;
    private long vines;
    private long leaves;
    private long moss;
    private int chunksDecorated;
    private double decorateMillis;
    private int pitsMeasured;
    private int pitsDry;
    private int pitCount;
    private int joinedPits;
    private int searchedPits;
    private int cavernFalls;
    private double karstArea;
    private long farWrites;
    private final long[][] rock = new long[2][3];

    private KarstMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        return new KarstMetrics().measure(access, seeds, progress);
    }

    private String measure(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(generator, access);
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            KarstField field = KarstField.find(probe.random());
            if (field == null) {
                checks.check(false, "seed %d: no karst field", seed);
                continue;
            }
            List<int[]> regions = census(probe);
            List<KarstPit> pits = pits(field);
            checks.detail("seed %d: %d karst regions (largest %s), %d sinkholes; first regions at %s", seed, regions.size(),
                    regions.isEmpty() ? "none" : String.format(Locale.ROOT, "%.2f km2", regions.get(0)[2] * STEP * STEP / 1.0e6), pits.size(),
                    regions.stream().limit(4).map(r -> "(" + r[0] + ", " + r[1] + ")").toList());
            progress.accept(String.format(Locale.ROOT, "seed %d surveyed: %d regions, %d sinkholes", seed, regions.size(), pits.size()));
            if (s >= MEASURED_SEEDS) {
                continue;
            }
            CarvedChunks chunks = new CarvedChunks(probe, access, seed, heights);
            for (int[] region : regions.subList(0, Math.min(WINDOWS, regions.size()))) {
                GeneratedArea area = GeneratedArea.generate(chunks, decorator, access, probe, seed, region[0] - WINDOW / 2, region[1] - WINDOW / 2,
                        region[0] + WINDOW / 2 - 1, region[1] + WINDOW / 2 - 1);
                window(area, field, seed, region);
                progress.accept(String.format(Locale.ROOT, "seed %d: window at (%d, %d) measured", seed, region[0], region[1]));
            }
            pits.sort(Comparator.comparingDouble(p -> p.x() * p.x() + p.z() * p.z()));
            List<KarstPit> measured = new ArrayList<>(pits.subList(0, Math.min(PITS, pits.size())));
            CaveCaverns caverns = TerrainOpenings.world(probe.generator(), access, probe.random()).caverns();
            List<KarstPit> joined = pits.stream().filter(pit -> joins(pit, caverns) >= 0.25).toList();
            joinedPits += joined.size();
            searchedPits += pits.size();
            if (!joined.isEmpty()) {
                measured.remove(joined.get(0));
                measured.add(joined.get(0));
            }
            for (KarstPit pit : measured) {
                int reach = (int) Math.ceil(pit.reach()) + 20;
                GeneratedArea area = GeneratedArea.generate(chunks, decorator, access, probe, seed, (int) pit.x() - reach, (int) pit.z() - reach, (int) pit.x() + reach,
                        (int) pit.z() + reach);
                pitsMeasured++;
                pitsDry += sinkhole(area, pit, seed, caverns) ? 1 : 0;
                farWrites += area.farWrites();
                progress.accept(String.format(Locale.ROOT, "seed %d: sinkhole at (%.0f, %.0f) measured", seed, pit.x(), pit.z()));
            }
        }
        verdicts();
        return checks.report("Terrains karst check", start);
    }

    private static double joins(KarstPit pit, CaveCaverns caverns) {
        int reach = (int) Math.ceil(pit.reach());
        List<CaveCaverns.Plan> below = KarstPits.dry(caverns, (int) pit.x() - reach, (int) pit.z() - reach, (int) pit.x() + reach, (int) pit.z() + reach);
        if (below.isEmpty()) {
            return 0;
        }
        int[] spans = new int[4];
        int count = 0;
        int open = 0;
        for (int z = -reach; z <= reach; z += 4) {
            for (int x = -reach; x <= reach; x += 4) {
                int blockX = (int) pit.x() + x;
                int blockZ = (int) pit.z() + z;
                if (pit.rho(blockX, blockZ) < 0.75) {
                    count++;
                    open += KarstPits.cavernTop(caverns, below, blockX, blockZ, 66, spans) >= pit.floor() - KarstPits.CONNECT ? 1 : 0;
                }
            }
        }
        return (double) open / Math.max(1, count);
    }

    private List<int[]> census(GeneratorProbe probe) {
        int n = 2 * SURVEY / STEP;
        byte[] kind = new byte[n * n];
        Parallel.forEachRow(n, z -> {
            for (int x = 0; x < n; x++) {
                int blockX = x * STEP - SURVEY;
                int blockZ = z * STEP - SURVEY;
                Holder<Biome> biome = probe.biome(blockX, 64, blockZ);
                String name = GeneratorProbe.biomeName(biome);
                double erosion = probe.erosion(blockX, blockZ);
                kind[z * n + x] = biome.is(TerrainsBiomes.KARST) ? KARST : name.contains("ocean") ? SEA
                        : !FOREST.contains(name) ? OTHER : erosion > -0.375 && erosion < 0.05 ? WOODED_HILLS : WOODED;
            }
        }, Parallel.Progress.NONE);
        for (byte k : kind) {
            kinds[k]++;
        }
        List<int[]> regions = regions(kind, n);
        karstArea += regions.stream().mapToLong(r -> r[2]).sum() * (double) STEP * STEP;
        return regions;
    }

    private List<KarstPit> pits(KarstField field) {
        List<KarstPit> pits = new ArrayList<>();
        int cells = SURVEY / KarstField.PIT_CELL;
        for (int cz = -cells; cz < cells; cz++) {
            for (int cx = -cells; cx < cells; cx++) {
                KarstPit pit = field.pitInCell(cx, cz);
                if (pit != null) {
                    pits.add(pit);
                }
            }
        }
        pitCount += pits.size();
        return pits;
    }

    private void window(GeneratedArea area, KarstField field, long seed, int[] region) {
        GeneratedArea.Column[] ground = area.columns();
        boolean[] karst = new boolean[ground.length];
        boolean[] tower = new boolean[ground.length];
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                int i = z * area.width + x;
                int blockX = area.minX + x;
                int blockZ = area.minZ + z;
                karst[i] = area.biome(blockX, 64, blockZ).is(TerrainsBiomes.KARST);
                double near = field.value(NEAR, blockX, 0, blockZ);
                tower[i] = near > 0.5 || field.value(PIT, blockX, 0, blockZ) > 0;
                if (karst[i]) {
                    columns++;
                    wet += ground[i].wet() ? 1 : 0;
                    towerColumns += near > 1.5 ? 1 : 0;
                }
            }
        }
        for (int z = 0; z + 8 <= area.depth; z += 8) {
            for (int x = 0; x + 8 <= area.width; x += 8) {
                int low = Integer.MAX_VALUE;
                int high = Integer.MIN_VALUE;
                boolean valley = true;
                for (int k = 0; k < 64 && valley; k++) {
                    int i = (z + k / 8) * area.width + x + k % 8;
                    valley = karst[i] && !tower[i] && !ground[i].wet();
                    low = Math.min(low, ground[i].ground());
                    high = Math.max(high, ground[i].ground());
                }
                if (valley) {
                    valleyPatches++;
                    levelPatches += high - low <= 2 ? 1 : 0;
                    gentlePatches += high - low <= 4 ? 1 : 0;
                    boolean inner = true;
                    for (int dz = -24; dz <= 24 && inner; dz += 12) {
                        for (int dx = -24; dx <= 24 && inner; dx += 12) {
                            int px = x + 4 + dx;
                            int pz = z + 4 + dz;
                            inner = px >= 0 && pz >= 0 && px < area.width && pz < area.depth && karst[pz * area.width + px];
                        }
                    }
                    if (inner) {
                        innerPatches++;
                        innerLevel += high - low <= 2 ? 1 : 0;
                        innerGentle += high - low <= 4 ? 1 : 0;
                    }
                }
            }
        }
        int towers = 0;
        int cx0 = Math.floorDiv(area.minX, KarstField.CELL);
        int cz0 = Math.floorDiv(area.minZ, KarstField.CELL);
        for (int cz = cz0; cz <= cz0 + area.depth / KarstField.CELL + 1; cz++) {
            for (int cx = cx0; cx <= cx0 + area.width / KarstField.CELL + 1; cx++) {
                KarstTower t = field.tower(cx, cz);
                if (t != null && area.contains((int) (t.x - t.reach), (int) (t.z - t.reach)) && area.contains((int) (t.x + t.reach), (int) (t.z + t.reach))) {
                    towers++;
                    tower(area, ground, t);
                }
            }
        }
        int v = area.count((y, state) -> y > 55 && state.is(Blocks.VINE));
        int l = area.count((y, state) -> y > 55 && state.is(BlockTags.LEAVES));
        int m = area.count((y, state) -> y > 55 && state.is(Blocks.MOSS_BLOCK));
        vines += v;
        leaves += l;
        moss += m;
        chunksDecorated += area.chunks();
        decorateMillis += area.decorateMillis() * area.chunks();
        farWrites += area.farWrites();
        rock(area, ground, karst);
        checks.detail("seed %d: window at (%d, %d): %d towers whole inside, %d vines, %d leaves, %d moss, %.1f ms features per chunk", seed, region[0], region[1], towers, v, l, m,
                area.decorateMillis());
    }

    private void rock(GeneratedArea area, GeneratedArea.Column[] ground, boolean[] karst) {
        for (int z = 0; z < area.depth; z += 2) {
            for (int x = 0; x < area.width; x += 2) {
                int i = z * area.width + x;
                for (int y = 0; karst[i] && y <= ground[i].ground(); y++) {
                    BlockState state = area.state(area.minX + x, y, area.minZ + z);
                    if (state.isAir() || !state.getFluidState().isEmpty()) {
                        continue;
                    }
                    long[] layer = rock[y < VALLEY ? 0 : 1];
                    layer[0]++;
                    layer[1] += state.is(BlockTags.STONE_ORE_REPLACEABLES) ? 1 : 0;
                    layer[2] += state.is(TerrainsBlocks.LIMESTONE.get()) || state.is(TerrainsBlocks.MOSSY_LIMESTONE.get()) ? 1 : 0;
                }
            }
        }
    }

    private void tower(GeneratedArea area, GeneratedArea.Column[] ground, KarstTower tower) {
        int top = Integer.MIN_VALUE;
        KarstTower.Pillar main = tower.pillars[0];
        int r = (int) Math.ceil(main.radius());
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                top = Math.max(top, at(area, ground, (int) tower.x + dx, (int) tower.z + dz));
            }
        }
        double height = top - tower.foot;
        towerHeights.add(height);
        if (height < 20) {
            return;
        }
        for (int k = 0; k < 16; k++) {
            double angle = Math.PI * 2 * k / 16;
            double from = -1;
            double to = -1;
            for (double d = 0; d < tower.reach; d += 0.5) {
                int h = at(area, ground, (int) Math.floor(tower.x + Math.cos(angle) * d), (int) Math.floor(tower.z + Math.sin(angle) * d));
                double part = (h - tower.foot) / height;
                if (part < 0.75 && from < 0) {
                    from = d;
                }
                if (part < 0.2) {
                    to = d;
                    break;
                }
            }
            if (from >= 0 && to >= 0) {
                steepness.add(0.55 * height / Math.max(1, to - from));
            }
        }
    }

    private static int at(GeneratedArea area, GeneratedArea.Column[] ground, int x, int z) {
        return area.contains(x, z) ? ground[(z - area.minZ) * area.width + x - area.minX].ground() : 0;
    }

    private boolean sinkhole(GeneratedArea area, KarstPit pit, long seed, CaveCaverns caverns) {
        List<CaveCaverns.Plan> below = KarstPits.dry(caverns, area.minX, area.minZ, area.minX + area.width - 1, area.minZ + area.depth - 1);
        GeneratedArea.Column[] ground = area.columns();
        int rim = 0;
        int rimCount = 0;
        int floor = 0;
        int floorCount = 0;
        int soil = 0;
        int cavern = 0;
        int open = 0;
        int fluidOnWalls = 0;
        int fluidSources = 0;
        int fluidLava = 0;
        int fluidInCavernColumns = 0;
        int fluidLow = Integer.MAX_VALUE;
        int fluidHigh = Integer.MIN_VALUE;
        List<String> fluidAt = new ArrayList<>();
        int ponds = 0;
        int logs = 0;
        for (int z = 0; z < area.depth; z++) {
            for (int x = 0; x < area.width; x++) {
                int blockX = area.minX + x;
                int blockZ = area.minZ + z;
                GeneratedArea.Column column = ground[z * area.width + x];
                double rho = pit.rho(blockX + 0.5, blockZ + 0.5);
                double beyond = Math.hypot(blockX + 0.5 - pit.x(), blockZ + 0.5 - pit.z()) - pit.reach();
                if (beyond > 3 && beyond < 14) {
                    rim += column.ground();
                    rimCount++;
                }
                if (rho < 0.8) {
                    floorCount++;
                    floor += column.ground();
                    if (column.ground() < pit.floor() - 14) {
                        cavern++;
                    } else if (column.top().is(BlockTags.DIRT) || column.top().is(Blocks.MOSS_BLOCK)) {
                        soil++;
                    }
                    ponds += column.wet() ? 1 : 0;
                }
                if (rho < 1.1) {
                    int[] halls = halls(caverns, below, blockX, blockZ);
                    for (int y = pit.floor() + 2; y < 60; y++) {
                        FluidState fluid = area.state(blockX, y, blockZ).getFluidState();
                        if (!fluid.isEmpty() && exposed(area, blockX, y, blockZ) && !inside(halls, y)) {
                            fluidOnWalls++;
                            fluidSources += fluid.isSource() ? 1 : 0;
                            fluidLava += fluid.is(FluidTags.LAVA) ? 1 : 0;
                            fluidInCavernColumns += column.ground() < pit.floor() - 14 ? 1 : 0;
                            fluidLow = Math.min(fluidLow, y);
                            fluidHigh = Math.max(fluidHigh, y);
                            if (fluid.isSource() && fluidAt.size() < 6) {
                                fluidAt.add(String.format(Locale.ROOT, "%d %d %d rho %.2f", blockX, y, blockZ, rho));
                            }
                        }
                    }
                }
                if (rho < 0.85) {
                    for (int y = pit.floor() - 2; y < pit.floor() + 30; y++) {
                        logs += area.state(blockX, y, blockZ).is(BlockTags.LOGS) ? 1 : 0;
                    }
                }
                open += rho < 1 && column.ground() < 50 ? 1 : 0;
            }
        }
        double depth = (double) rim / Math.max(1, rimCount) - (double) floor / Math.max(1, floorCount);
        double width = 2 * Math.sqrt(open / Math.PI);
        double soilShare = (double) soil / Math.max(1, floorCount - cavern - ponds);
        if (cavern < floorCount / 4) {
            pitDepths.add(depth);
        }
        pitWidths.add(width);
        if (floorCount - cavern - ponds > 200) {
            pitSoil.add(soilShare);
        }
        if (cavern < floorCount / 4) {
            pitTrees.add(logs);
        } else {
            cavernFalls++;
        }
        checks.detail("seed %d: sinkhole at (%.0f, %.0f): %.0f blocks across, %.0f deep (floor y %d), soil on %.0f %% of the dry floor, pond on %d columns, %d of %d columns fall into a cavern, "
                + "%d logs, %d fluid blocks on the walls", seed, pit.x(), pit.z(), width, depth, pit.floor(), 100 * soilShare, ponds, cavern, floorCount, logs, fluidOnWalls);
        if (fluidOnWalls > 12) {
            checks.detail("seed %d: sinkhole at (%.0f, %.0f) wall fluid: %d sources, %d lava, %d in cavern columns, y %d to %d, sources at %s", seed, pit.x(), pit.z(),
                    fluidSources, fluidLava, fluidInCavernColumns, fluidLow, fluidHigh, fluidAt);
        }
        return fluidOnWalls <= 12;
    }

    private static int[] halls(CaveCaverns caverns, List<CaveCaverns.Plan> below, int x, int z) {
        int[] all = new int[0];
        int[] spans = new int[4];
        for (CaveCaverns.Plan plan : below) {
            int count = caverns.spans(plan, x, z, CaveCaverns.NO_GROUND, spans);
            if (count > 0) {
                int old = all.length;
                all = Arrays.copyOf(all, old + 2 * count);
                System.arraycopy(spans, 0, all, old, 2 * count);
            }
        }
        return all;
    }

    private static boolean inside(int[] halls, int y) {
        for (int i = 0; i < halls.length; i += 2) {
            if (y >= halls[i + 1] && y <= halls[i] + 1) {
                return true;
            }
        }
        return false;
    }

    private static boolean exposed(GeneratedArea area, int x, int y, int z) {
        return area.state(x + 1, y, z).isAir() || area.state(x - 1, y, z).isAir() || area.state(x, y, z + 1).isAir() || area.state(x, y, z - 1).isAir();
    }

    private void verdicts() {
        long land = kinds[OTHER] + kinds[KARST] + kinds[WOODED_HILLS] + kinds[WOODED];
        double share = (double) kinds[KARST] / Math.max(1, land);
        double ofHills = (double) kinds[KARST] / Math.max(1, kinds[KARST] + kinds[WOODED_HILLS]);
        checks.check(share >= 0.02 && share <= 0.045, "karst covers 2-4.5 %% of the land: %.2f %%", 100 * share);
        checks.check(ofHills >= 0.2 && ofHills <= 0.42, "about a third of the wooded hills are karst (20-42 %%): %.0f %%", 100 * ofHills);
        double low = LandformChecks.quantile(towerHeights, 0.1);
        double mid = LandformChecks.quantile(towerHeights, 0.5);
        double high = LandformChecks.quantile(towerHeights, 0.95);
        checks.check(low >= 22 && mid >= 40 && mid <= 80 && high >= 65 && high <= 110, "towers stand 40-90 blocks above the valley (p10 %.0f, median %.0f, p95 %.0f)", low, mid, high);
        double steep = LandformChecks.quantile(steepness, 0.5);
        checks.check(steep >= 3, "tower walls near vertical: median rise %.1f blocks per block", steep);
        double levelShare = (double) levelPatches / Math.max(1, valleyPatches);
        double gentleShare = (double) gentlePatches / Math.max(1, valleyPatches);
        double innerLevelShare = (double) innerLevel / Math.max(1, innerPatches);
        double innerGentleShare = (double) innerGentle / Math.max(1, innerPatches);
        checks.check(innerLevelShare >= 0.6 && innerGentleShare >= 0.85, "valleys between the towers level, 24+ blocks inside the karst (8 x 8 patches within 2 blocks %.0f %%, within 4 blocks %.0f %% of %d)",
                100 * innerLevelShare, 100 * innerGentleShare, innerPatches);
        checks.info("all karst valley patches incl. the edges: within 2 blocks %.0f %%, within 4 blocks %.0f %% of %d", 100 * levelShare, 100 * gentleShare, valleyPatches);
        double wetShare = (double) wet / Math.max(1, columns);
        checks.check(wetShare >= 0.04 && wetShare <= 0.22, "streams and ponds on 4-22 %% of the karst: %.1f %%", 100 * wetShare);
        double towerShare = (double) towerColumns / Math.max(1, columns);
        checks.check(towerShare >= 0.12 && towerShare <= 0.4, "towers stand on 12-40 %% of the karst: %.1f %%", 100 * towerShare);
        double per = 256.0 / Math.max(1, columns);
        checks.check(vines * per >= 45, "walls overgrown (at least 45 vines per chunk): %.0f vines, %.0f leaves, %.1f moss blocks per chunk", vines * per, leaves * per, moss * per);
        double perKm = pitCount / Math.max(0.01, karstArea / 1.0e6);
        checks.check(perKm >= 1 && perKm <= 8, "1-8 sinkholes per km2 of karst: %.1f (%d in %.1f km2)", perKm, pitCount, karstArea / 1.0e6);
        checks.check(pitsMeasured > 0 && pitsDry == pitsMeasured, "sinkholes with no more water on their walls than a spring or two (12 blocks; the waterfalls of a cavern below do not count): %d of %d",
                pitsDry, pitsMeasured);
        checks.check(joinedPits == 0 || cavernFalls > 0, "sinkholes open into an underground jungle: %d of %d, measured %d", joinedPits, searchedPits, cavernFalls);
        checks.check(LandformChecks.quantile(pitDepths, 0) >= 40 && LandformChecks.quantile(pitWidths, 0) >= 55 && LandformChecks.quantile(pitWidths, 1) <= 105,
                "sinkholes 60-90 blocks wide and 45+ deep: widths %s, depths %s", LandformChecks.spread(pitWidths), LandformChecks.spread(pitDepths));
        checks.check(pitSoil.isEmpty() || LandformChecks.quantile(pitSoil, 0) >= 0.5, "sinkhole floors covered with soil: %s", LandformChecks.spread(pitSoil));
        checks.check(LandformChecks.quantile(pitTrees, 0) >= 8, "trees on sinkhole floors (logs): %s", LandformChecks.spread(pitTrees));
        checks.check(farWrites == 0, "features stay inside the 3 x 3 chunks: %d writes outside", farWrites);
        checks.info("features of karst chunks: %.1f ms per chunk on one thread (%d chunks), %.0f %% of the windows is karst", decorateMillis / Math.max(1, chunksDecorated), chunksDecorated,
                100.0 * columns / Math.max(1, chunksDecorated * 256.0));
        for (int i = 0; i < rock.length; i++) {
            double all = Math.max(1, rock[i][0]) / 100.0;
            checks.info("karst rock %s: GT veins can replace %.1f %%, limestone skin %.1f %%", i == 0 ? "from y 0 to the valleys" : "above the valleys", rock[i][1] / all, rock[i][2] / all);
        }
        checks.info("tower heights min/p10/median/p90/max %s; wall steepness %s", LandformChecks.spread(towerHeights), LandformChecks.spread(steepness));
    }

    private static List<int[]> regions(byte[] kind, int n) {
        int[] seen = new int[n * n];
        List<int[]> found = new ArrayList<>();
        IntArrayFIFOQueue queue = new IntArrayFIFOQueue();
        for (int i = 0; i < kind.length; i++) {
            if (kind[i] != KARST || seen[i] != 0) {
                continue;
            }
            int id = found.size() + 1;
            seen[i] = id;
            queue.enqueue(i);
            List<Integer> members = new ArrayList<>();
            while (!queue.isEmpty()) {
                int cell = queue.dequeueInt();
                members.add(cell);
                int cx = cell % n;
                int cz = cell / n;
                int[] next = {cx > 0 ? cell - 1 : -1, cx < n - 1 ? cell + 1 : -1, cz > 0 ? cell - n : -1, cz < n - 1 ? cell + n : -1};
                for (int other : next) {
                    if (other >= 0 && kind[other] == KARST && seen[other] == 0) {
                        seen[other] = id;
                        queue.enqueue(other);
                    }
                }
            }
            int best = members.get(0);
            int most = -1;
            for (int cell : members) {
                int around = 0;
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int x = cell % n + dx;
                        int z = cell / n + dz;
                        around += x >= 0 && z >= 0 && x < n && z < n && kind[z * n + x] == KARST ? 1 : 0;
                    }
                }
                if (around > most) {
                    most = around;
                    best = cell;
                }
            }
            found.add(new int[]{best % n * STEP - SURVEY, best / n * STEP - SURVEY, members.size()});
        }
        found.sort(Comparator.comparingInt((int[] r) -> r[2]).reversed());
        return found;
    }
}

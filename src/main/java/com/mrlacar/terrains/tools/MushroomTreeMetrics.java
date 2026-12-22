package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import com.mrlacar.terrains.worldgen.caves.GiantMushroom;
import com.mrlacar.terrains.worldgen.caves.MushroomCavernFeature;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

final class MushroomTreeMetrics {
    private static final int CAVERNS_PER_SEED = 4;
    private static final int RINGS = 30;
    private static final int PATCHES_PER_SEED = 2;
    private static final int PATCH = 40;
    private static final int PATCH_STEP = 96;
    private static final int PATCH_SEARCH = 3000;
    private static final int[] PATCH_LEVELS = {40, 20, 0, -20};
    private static final int CAVERN_CLEARANCE = 110;

    private MushroomTreeMetrics() {
    }

    private static final class Caps {
        int ours;
        int oursLit;
        int vanilla;
        int giants;
        final List<Integer> stems = new ArrayList<>();
    }

    private static final class Tally {
        int caverns;
        int giants;
        int mediums;
        int fewest = Integer.MAX_VALUE;
        int most;
        int red;
        int lowest = Integer.MAX_VALUE;
        int tallest;
        double capSum;
        int trunks;
        int whole;
        int meets;
        int covered;
        int rooted;
        int lights;
        int giantLights;
        final List<Integer> gaps = new ArrayList<>();
        double decorateMillis;
        int chunks;
        int patches;
        int patchMediums;
        int patchLit;
        int patchVanilla;
        final List<Integer> patchStems = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        final Map<String, Integer> blockers = new TreeMap<>();
        int geodes;
        long roomyChecked;
        long open88;
        long open70;
        long open50;
        long plants;
        long lichen;
        long groundCover;
        long floorSpots;
        long roomySpots;
        long roomierSpots;
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Decorator decorator = new Decorator(terrains, access);
        CaveTable table = CaveTable.get();
        ResourceKey<Biome> key = ResourceKey.create(Registries.BIOME, Terrains.id("mushroom_caves"));
        int type = table.index(key);
        Tally t = new Tally();
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", terrains, access, seed, heights);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            CaveCaverns caverns = carved.openings().caverns();
            CaveTable.Cavern kind = caverns == null ? null : caverns.table().get(type);
            if (kind == null) {
                return "mushroom_caves has no caverns\n";
            }
            for (CaveCaverns.Plan plan : find(caverns, type, kind.spacing())) {
                List<GiantMushroom> trees = MushroomCavernFeature.trees(caverns, plan, kind, seed);
                int reach = Mth.ceil(plan.reach()) + 12;
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, (int) plan.x() - reach, (int) plan.z() - reach,
                        (int) plan.x() + reach, (int) plan.z() + reach);
                t.caverns++;
                t.decorateMillis += area.decorateMillis();
                t.chunks += area.chunks();
                int giants = 0;
                for (GiantMushroom tree : trees) {
                    boolean giant = tree.height() >= 13;
                    giants += giant ? 1 : 0;
                    t.mediums += giant ? 0 : 1;
                    measure(t, area, tree, giant, seed);
                }
                t.giants += giants;
                t.fewest = Math.min(t.fewest, giants);
                t.most = Math.max(t.most, giants);
                Caps caps = caps(area, (int) plan.x() - reach, (int) plan.z() - reach, (int) plan.x() + reach, (int) plan.z() + reach, plan.floor() - 6,
                        plan.floor() + plan.height() + 6);
                progress.accept(String.format(Locale.ROOT, "seed %d: mushroom cavern at %d %d (%.0f across, %d high): %d giant and %d middle trees planned; caps found: %d ours (%d giant), %d vanilla",
                        seed, (int) plan.x(), (int) plan.z(), 2 * plan.radius(), plan.height(), giants, trees.size() - giants, caps.ours, caps.giants, caps.vanilla));
            }
            for (BlockPos patch : patches(probe, caverns, key)) {
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, patch.getX() - PATCH, patch.getZ() - PATCH, patch.getX() + PATCH,
                        patch.getZ() + PATCH);
                Caps caps = caps(area, patch.getX() - PATCH, patch.getZ() - PATCH, patch.getX() + PATCH, patch.getZ() + PATCH, patch.getY() - 48, patch.getY() + 48);
                for (int x = patch.getX() - PATCH; x <= patch.getX() + PATCH; x++) {
                    for (int z = patch.getZ() - PATCH; z <= patch.getZ() + PATCH; z++) {
                        for (int y = Math.max(1, patch.getY() - 48); y <= Math.min(128, patch.getY() + 48); y++) {
                            if (!area.state(x, y, z).isAir() || !area.state(x, y - 1, z).blocksMotion() || !area.biome(x, y, z).is(key)) {
                                continue;
                            }
                            int air = 1;
                            while (air < 16 && area.state(x, y + air, z).isAir()) {
                                air++;
                            }
                            t.floorSpots++;
                            t.roomySpots += air >= 9 ? 1 : 0;
                            t.roomierSpots += air >= 12 ? 1 : 0;
                            if (air >= 8) {
                                int capY = y - 1 + Math.min(air - 2, 8);
                                int total = 0;
                                int open = 0;
                                for (int dx = -4; dx <= 4; dx++) {
                                    for (int dz = -4; dz <= 4; dz++) {
                                        if (dx * dx + dz * dz > 16) {
                                            continue;
                                        }
                                        for (int dy = -1; dy <= 2; dy++) {
                                            total++;
                                            open += area.state(x + dx, capY + dy, z + dz).isAir() ? 1 : 0;
                                        }
                                    }
                                }
                                t.roomyChecked++;
                                t.open88 += open >= 0.88 * total ? 1 : 0;
                                t.open70 += open >= 0.7 * total ? 1 : 0;
                                t.open50 += open >= 0.5 * total ? 1 : 0;
                            }
                        }
                        for (int y = Math.max(1, patch.getY() - 48); y <= Math.min(128, patch.getY() + 48); y++) {
                            BlockState state = area.state(x, y, z);
                            t.plants += state.is(Blocks.BROWN_MUSHROOM) || state.is(Blocks.RED_MUSHROOM) ? 1 : 0;
                            t.lichen += state.is(Blocks.GLOW_LICHEN) ? 1 : 0;
                            t.groundCover += state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.MYCELIUM) ? 1 : 0;
                        }
                    }
                }
                t.patches++;
                t.patchMediums += caps.ours;
                t.patchLit += caps.oursLit;
                t.patchVanilla += caps.vanilla;
                t.patchStems.addAll(caps.stems);
                progress.accept(String.format(Locale.ROOT, "seed %d: ordinary mushroom caves around %d %d %d: %d of our middle trees (%d lit), %d vanilla huge mushrooms",
                        seed, patch.getX(), patch.getY(), patch.getZ(), caps.ours, caps.oursLit, caps.vanilla));
            }
        }
        return report(t, start);
    }

    private static List<CaveCaverns.Plan> find(CaveCaverns caverns, int type, int grid) {
        List<CaveCaverns.Plan> found = new ArrayList<>();
        for (int ring = 0; ring <= RINGS && found.size() < CAVERNS_PER_SEED; ring++) {
            for (int gx = -ring; gx <= ring && found.size() < CAVERNS_PER_SEED; gx++) {
                for (int gz = -ring; gz <= ring && found.size() < CAVERNS_PER_SEED; gz++) {
                    if (Math.max(Math.abs(gx), Math.abs(gz)) != ring) {
                        continue;
                    }
                    CaveCaverns.Plan plan = caverns.plan(grid, gx, gz);
                    if (plan.placed() && plan.type() == type) {
                        found.add(plan);
                    }
                }
            }
        }
        return found;
    }

    private static List<BlockPos> patches(GeneratorProbe probe, CaveCaverns caverns, ResourceKey<Biome> key) {
        List<BlockPos> found = new ArrayList<>();
        BiomeSource source = probe.generator().getBiomeSource();
        Climate.Sampler sampler = probe.random().sampler();
        for (int r = 0; r <= PATCH_SEARCH && found.size() < PATCHES_PER_SEED; r += PATCH_STEP) {
            for (int x = -r; x <= r && found.size() < PATCHES_PER_SEED; x += PATCH_STEP) {
                for (int z = -r; z <= r && found.size() < PATCHES_PER_SEED; z += PATCH_STEP) {
                    if (Math.max(Math.abs(x), Math.abs(z)) != r) {
                        continue;
                    }
                    if (!caverns.near(x - CAVERN_CLEARANCE, z - CAVERN_CLEARANCE, x + CAVERN_CLEARANCE, z + CAVERN_CLEARANCE).isEmpty()) {
                        continue;
                    }
                    for (int y : PATCH_LEVELS) {
                        Holder<Biome> biome = source.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), sampler);
                        if (biome.is(key)) {
                            found.add(new BlockPos(x, y, z));
                            break;
                        }
                    }
                }
            }
        }
        return found;
    }

    private static void measure(Tally t, GeneratedArea area, GiantMushroom tree, boolean giant, long seed) {
        t.red += tree.red() ? 1 : 0;
        if (giant) {
            t.lowest = Math.min(t.lowest, tree.height());
            t.tallest = Math.max(t.tallest, tree.height());
            t.capSum += tree.cap();
        }
        int present = 0;
        int levels = 0;
        int trunkTop = tree.capY() + tree.dome() - 2;
        for (int y = tree.base() + 1; y <= trunkTop; y++) {
            int h = y - tree.base();
            levels++;
            if (area.state(Mth.floor(tree.centreX(h)), y, Mth.floor(tree.centreZ(h))).is(Blocks.MUSHROOM_STEM)) {
                present++;
            }
        }
        t.trunks++;
        boolean whole = present >= 0.9 * levels;
        t.whole += whole ? 1 : 0;
        int cx = Mth.floor(tree.centreX(tree.height()));
        int cz = Mth.floor(tree.centreZ(tree.height()));
        boolean meets = area.state(cx, trunkTop, cz).is(Blocks.MUSHROOM_STEM) && cap(area.state(cx, trunkTop + 1, cz));
        t.meets += meets ? 1 : 0;
        int columns = 0;
        int capped = 0;
        int lights = 0;
        int reach = Mth.ceil(tree.cap() * 1.15) + 1;
        for (int x = cx - reach; x <= cx + reach; x++) {
            for (int z = cz - reach; z <= cz + reach; z++) {
                double dx = x + 0.5 - tree.centreX(tree.height());
                double dz = z + 0.5 - tree.centreZ(tree.height());
                double q = Math.sqrt(dx * dx + dz * dz) / tree.capRadius(Math.atan2(dz, dx));
                if (q > 1) {
                    continue;
                }
                boolean any = false;
                for (int y = tree.capY() - 4; y <= tree.capY() + tree.dome(); y++) {
                    BlockState state = area.state(x, y, z);
                    any |= cap(state);
                    lights += state.is(Blocks.SHROOMLIGHT) ? 1 : 0;
                }
                if (q <= 0.9) {
                    columns++;
                    capped += any ? 1 : 0;
                }
            }
        }
        boolean covered = capped >= 0.8 * columns;
        t.covered += covered ? 1 : 0;
        t.lights += lights;
        if (giant) {
            t.giantLights += lights;
        }
        int foot = tree.base() - 2;
        while (foot > tree.base() - 16 && area.state(Mth.floor(tree.x()), foot - 1, Mth.floor(tree.z())).is(Blocks.MUSHROOM_STEM)) {
            foot--;
        }
        BlockState under = area.state(Mth.floor(tree.x()), foot - 1, Mth.floor(tree.z()));
        boolean rooted = under.blocksMotion() && under.getFluidState().isEmpty();
        if (!whole) {
            for (int y = tree.base() + 1; y <= trunkTop; y++) {
                int h = y - tree.base();
                BlockState state = area.state(Mth.floor(tree.centreX(h)), y, Mth.floor(tree.centreZ(h)));
                if (!state.is(Blocks.MUSHROOM_STEM)) {
                    t.blockers.merge("trunk: " + name(state), 1, Integer::sum);
                }
            }
        }
        if (capped < 0.8 * columns) {
            for (int x = cx - reach; x <= cx + reach; x++) {
                for (int z = cz - reach; z <= cz + reach; z++) {
                    double dx = x + 0.5 - tree.centreX(tree.height());
                    double dz = z + 0.5 - tree.centreZ(tree.height());
                    double q = Math.sqrt(dx * dx + dz * dz) / tree.capRadius(Math.atan2(dz, dx));
                    if (q > 0.9) {
                        continue;
                    }
                    int y = tree.capY() + tree.surfaceOffset(q);
                    BlockState state = area.state(x, y, z);
                    if (!cap(state)) {
                        t.blockers.merge("cap: " + name(state), 1, Integer::sum);
                    }
                }
            }
        }
        t.rooted += rooted ? 1 : 0;
        if (giant) {
            int y = tree.capY() + tree.surfaceOffset(0) + 1;
            int gap = 0;
            while (gap < 40 && !area.state(cx, y + gap, cz).blocksMotion()) {
                gap++;
            }
            t.gaps.add(gap);
        }
        boolean geode = geode(area, tree, reach);
        if (geode && (!whole || !meets || !covered || !rooted)) {
            t.trunks--;
            t.whole -= whole ? 1 : 0;
            t.meets -= meets ? 1 : 0;
            t.covered -= covered ? 1 : 0;
            t.rooted -= rooted ? 1 : 0;
            t.geodes++;
        }
        if (!whole || !meets || !covered || !rooted) {
            t.notes.add(String.format(Locale.ROOT, "seed %d %s tree at %d %d %d, %d high: trunk %d of %d%s%s%s%s", seed, giant ? "giant" : "middle", Mth.floor(tree.x()),
                    tree.base(), Mth.floor(tree.z()), tree.height(), present, levels, meets ? "" : ", trunk does not meet the cap", covered ? ""
                            : String.format(Locale.ROOT, ", cap covers %d of %d columns", capped, columns), rooted ? "" : ", not rooted (" + name(under) + " under it)",
                    geode ? " (an amethyst geode cuts through it)" : ""));
        }
    }

    private static boolean geode(GeneratedArea area, GiantMushroom tree, int reach) {
        int cx = Mth.floor(tree.centreX(tree.height()));
        int cz = Mth.floor(tree.centreZ(tree.height()));
        int x0 = Math.min(cx, Mth.floor(tree.x())) - reach;
        int x1 = Math.max(cx, Mth.floor(tree.x())) + reach;
        int z0 = Math.min(cz, Mth.floor(tree.z())) - reach;
        int z1 = Math.max(cz, Mth.floor(tree.z())) + reach;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = tree.base() - 2; y <= tree.top(); y++) {
                    BlockState state = area.state(x, y, z);
                    if (state.is(Blocks.CALCITE) || state.is(Blocks.SMOOTH_BASALT) || state.is(Blocks.AMETHYST_BLOCK) || state.is(Blocks.BUDDING_AMETHYST)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Caps caps(GeneratedArea area, int minX, int minZ, int maxX, int maxZ, int minY, int maxY) {
        Caps caps = new Caps();
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    if (!cap(area.state(x, y, z)) || !seen.add(BlockPos.asLong(x, y, z))) {
                        continue;
                    }
                    queue.enqueue(BlockPos.asLong(x, y, z));
                    boolean ours = true;
                    boolean lit = false;
                    int blocks = 0;
                    long lowest = BlockPos.asLong(x, y, z);
                    while (!queue.isEmpty()) {
                        long at = queue.dequeueLong();
                        int ax = BlockPos.getX(at);
                        int ay = BlockPos.getY(at);
                        int az = BlockPos.getZ(at);
                        BlockState state = area.state(ax, ay, az);
                        blocks++;
                        if (!state.getValue(HugeMushroomBlock.NORTH) || !state.getValue(HugeMushroomBlock.WEST)) {
                            ours = false;
                        }
                        if (ay < BlockPos.getY(lowest)) {
                            lowest = at;
                        }
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dy = -1; dy <= 1; dy++) {
                                for (int dz = -1; dz <= 1; dz++) {
                                    if (dx == 0 && dy == 0 && dz == 0 || !area.contains(ax + dx, az + dz)) {
                                        continue;
                                    }
                                    BlockState next = area.state(ax + dx, ay + dy, az + dz);
                                    if (next.is(Blocks.SHROOMLIGHT)) {
                                        lit = true;
                                    } else if (cap(next) && seen.add(BlockPos.asLong(ax + dx, ay + dy, az + dz))) {
                                        queue.enqueue(BlockPos.asLong(ax + dx, ay + dy, az + dz));
                                    }
                                }
                            }
                        }
                    }
                    if (blocks < 6) {
                        continue;
                    }
                    if (ours) {
                        caps.ours++;
                        caps.oursLit += lit ? 1 : 0;
                        int stem = stem(area, minX, minZ, maxX, maxZ, lowest);
                        caps.stems.add(stem);
                        caps.giants += stem >= 12 ? 1 : 0;
                    } else {
                        caps.vanilla++;
                    }
                }
            }
        }
        return caps;
    }

    private static int stem(GeneratedArea area, int minX, int minZ, int maxX, int maxZ, long lowest) {
        int best = 0;
        int x0 = BlockPos.getX(lowest);
        int y0 = BlockPos.getY(lowest);
        int z0 = BlockPos.getZ(lowest);
        for (int x = Math.max(minX, x0 - 10); x <= Math.min(maxX, x0 + 10); x++) {
            for (int z = Math.max(minZ, z0 - 10); z <= Math.min(maxZ, z0 + 10); z++) {
                for (int y = y0 - 1; y <= y0 + 6; y++) {
                    if (!area.state(x, y, z).is(Blocks.MUSHROOM_STEM) || !cap(area.state(x, y + 1, z))) {
                        continue;
                    }
                    int length = 0;
                    int k = y;
                    int sx = x;
                    int sz = z;
                    while (length < 40) {
                        if (area.state(sx, k, sz).is(Blocks.MUSHROOM_STEM)) {
                            length++;
                            k--;
                            continue;
                        }
                        boolean moved = false;
                        for (int dx = -1; dx <= 1 && !moved; dx++) {
                            for (int dz = -1; dz <= 1 && !moved; dz++) {
                                if (area.state(sx + dx, k, sz + dz).is(Blocks.MUSHROOM_STEM)) {
                                    sx += dx;
                                    sz += dz;
                                    moved = true;
                                }
                            }
                        }
                        if (!moved) {
                            break;
                        }
                    }
                    best = Math.max(best, length);
                }
            }
        }
        return best;
    }

    private static boolean cap(BlockState state) {
        return state.is(Blocks.RED_MUSHROOM_BLOCK) || state.is(Blocks.BROWN_MUSHROOM_BLOCK);
    }

    private static String report(Tally t, long start) {
        StringBuilder out = new StringBuilder();
        out.append("Mushroom tree check: the mushroom caverns nearest the origin (").append(CAVERNS_PER_SEED).append(" per seed) and ordinary mushroom caves away from caverns\n");
        out.append("(").append(PATCHES_PER_SEED).append(" areas of ").append(2 * PATCH + 1).append(" by ").append(2 * PATCH + 1)
                .append(" blocks per seed), generated with their features. Caps are told apart by their faces: vanilla huge mushrooms hide inner faces, ours show skin on every side.\n\n");
        int trees = t.giants + t.mediums;
        double median = t.gaps.isEmpty() ? 0 : t.gaps.stream().sorted().toList().get(t.gaps.size() / 2);
        int smallest = t.gaps.stream().mapToInt(Integer::intValue).min().orElse(0);
        out.append(String.format(Locale.ROOT, "Caverns: %d; giant trees %d (%d to %d per cavern), middle trees %d; %.0f %% red%n", t.caverns, t.giants, t.fewest, t.most, t.mediums,
                100.0 * t.red / Math.max(1, trees)));
        out.append(String.format(Locale.ROOT, "Giants: %d to %d blocks to the cap, cap radius %.1f on average; air above the cap centre to the roof: median %.0f, least %d%n",
                t.lowest == Integer.MAX_VALUE ? 0 : t.lowest, t.tallest, t.capSum / Math.max(1, t.giants), median, smallest));
        out.append(String.format(Locale.ROOT, "Trunks whole %d of %d, meeting the cap %d, caps whole %d, rooted %d; shroomlights %.1f per giant, %.1f per tree%n", t.whole, t.trunks,
                t.meets, t.covered, t.rooted, (double) t.giantLights / Math.max(1, t.giants), (double) t.lights / Math.max(1, trees)));
        out.append(String.format(Locale.ROOT, "Cavern areas: %.1f ms of features per chunk (%d chunks)%n", t.decorateMillis / Math.max(1, t.chunks), t.chunks));
        List<Integer> stems = t.patchStems.stream().sorted().toList();
        out.append(String.format(Locale.ROOT, "Ordinary mushroom caves: %d areas, %d of our middle trees (%d lit by shroomlights), %d vanilla huge mushrooms; stems %s%n", t.patches,
                t.patchMediums, t.patchLit, t.patchVanilla, stems.isEmpty() ? "none" : stems.get(0) + " to " + stems.get(stems.size() - 1) + " blocks"));
        out.append(String.format(Locale.ROOT, "Ordinary mushroom cave floor (y 1 to 128, in the biome): %d floor blocks open above, %d with 9+ blocks of air over them, %d with 12+%n",
                t.floorSpots, t.roomySpots, t.roomierSpots));
        out.append(String.format(Locale.ROOT, "  floors with 8+ air: %d; a radius-4 cap there would sit in 88%%+ air at %d, 70%%+ at %d, 50%%+ at %d; small mushrooms %d, glow lichen %d, rooted/coarse dirt or mycelium %d%n",
                t.roomyChecked, t.open88, t.open70, t.open50, t.plants, t.lichen, t.groundCover));
        if (!t.blockers.isEmpty()) {
            out.append("Blocks found where a trunk or cap should be: ").append(t.blockers).append('\n');
        }
        for (String note : t.notes) {
            out.append("  ").append(note).append('\n');
        }
        out.append("\nTargets\n");
        target(out, "every cavern measured grows 2 to 4 giant trees", t.caverns > 0 && t.fewest >= 2 && t.most <= 4, t.fewest + " to " + t.most);
        target(out, "giants stand 13 to 26 blocks to the cap", t.giants > 0 && t.lowest >= 13 && t.tallest <= 26, t.lowest + " to " + t.tallest);
        out.append(String.format(Locale.ROOT, "  info  %d trees cut by an amethyst geode (vanilla geodes overwrite whatever they meet) left out of the next line%n", t.geodes));
        target(out, "every tree's trunk is whole, meets its cap, has a whole cap and is rooted",
                t.whole == t.trunks && t.meets == t.trunks && t.covered == t.trunks && t.rooted == t.trunks,
                String.format(Locale.ROOT, "%d, %d, %d, %d of %d", t.whole, t.meets, t.covered, t.rooted, t.trunks));
        target(out, "giants are lit by shroomlights under the cap (4+ per giant)", (double) t.giantLights / Math.max(1, t.giants) >= 4,
                String.format(Locale.ROOT, "%.1f", (double) t.giantLights / Math.max(1, t.giants)));
        target(out, "giants reach near the roof (median air above the cap 12 or less) without touching it (1+ block of air over the cap)", median <= 12 && smallest >= 1,
                String.format(Locale.ROOT, "median %.0f, least %d", median, smallest));
        target(out, "ordinary mushroom caves grow middle trees (1+ per area)", t.patches > 0 && t.patchMediums >= t.patches,
                t.patchMediums + " in " + t.patches + " areas");
        out.append(String.format(Locale.ROOT, "%n%.0f s%n", (System.nanoTime() - start) / 1e9));
        return out.toString();
    }

    private static void target(StringBuilder out, String what, boolean pass, String value) {
        out.append(pass ? "  PASS  " : "  FAIL  ").append(what).append("  [").append(value).append("]\n");
    }

    private static String name(BlockState state) {
        return state.getBlock().getDescriptionId().replace("block.minecraft.", "").replace("block.", "");
    }
}

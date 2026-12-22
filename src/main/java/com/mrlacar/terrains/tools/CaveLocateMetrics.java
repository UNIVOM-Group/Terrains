package com.mrlacar.terrains.tools;

import com.mojang.datafixers.util.Pair;
import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.caves.CaveLocate;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

final class CaveLocateMetrics {
    private static final int RADIUS = 6400;
    private static final int STEP = 32;
    private static final int VERTICAL_STEP = 64;
    private static final int ORIGINS = 12;
    private static final int RING = 4000;
    private static final int AREA = 12;
    private static final int NEAR = 300;
    private static final int VANILLA_EVERY = 3;
    private static final String[] BIOMES = {"underground_oasis", "mushroom_caves"};

    private CaveLocateMetrics() {
    }

    private static final class Tally {
        int searches;
        int found;
        int inCavern;
        int passable;
        int sees;
        int far;
        int fallbacks;
        int candidates;
        double distance;
        double millis;
        double slowest;
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator terrains = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        LevelReader level = LocateCheck.heightsOnly(heights);
        Decorator decorator = new Decorator(terrains, access);
        CaveTable table = CaveTable.get();
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "Cave locate check: /locate biome from %d places on a %d-block ring per seed, as vanilla searches (from every %s place, radius %d, step %d, every %d blocks up and down%n",
                ORIGINS, RING, VANILLA_EVERY == 3 ? "third" : VANILLA_EVERY + "th", RADIUS, STEP, VERTICAL_STEP));
        out.append("plus the cave layer levels) and as Terrains now answers for cavern biomes (the nearest cavern, a standing spot inside it).\n");
        out.append("Each place found is generated with its features; a player sent there must stand in open space inside the cavern.\n\n");
        Tally[][] tallies = new Tally[BIOMES.length][2];
        for (int b = 0; b < BIOMES.length; b++) {
            tallies[b][0] = new Tally();
            tallies[b][1] = new Tally();
        }
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", terrains, access, seed, heights);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            CaveCaverns caverns = carved.openings().caverns();
            BiomeSource source = probe.generator().getBiomeSource();
            Climate.Sampler sampler = probe.random().sampler();
            for (int b = 0; b < BIOMES.length; b++) {
                ResourceKey<Biome> key = ResourceKey.create(Registries.BIOME, Terrains.id(BIOMES[b]));
                int type = table.index(key);
                CaveTable.Cavern kind = caverns == null ? null : caverns.table().get(type);
                if (kind == null) {
                    out.append("seed ").append(seed).append(": ").append(BIOMES[b]).append(" has no caverns\n");
                    continue;
                }
                for (int o = 0; o < ORIGINS; o++) {
                    double angle = 2 * Math.PI * o / ORIGINS;
                    BlockPos origin = new BlockPos((int) Math.round(RING * Math.cos(angle)), 70, (int) Math.round(RING * Math.sin(angle)));
                    boolean baseline = o % VANILLA_EVERY == 0;
                    long began = System.nanoTime();
                    Pair<BlockPos, Holder<Biome>> hit = baseline ? source.findClosestBiome3d(origin, RADIUS, STEP, VERTICAL_STEP, holder -> holder.is(key), sampler, level) : null;
                    if (baseline) {
                        timed(tallies[b][0], began);
                    }
                    BlockPos vanilla = hit == null ? null : hit.getFirst();
                    began = System.nanoTime();
                    CaveLocate.Spot spot = CaveLocate.nearest(caverns, origin, RADIUS * CaveLocate.FARTHEST, Set.of(type), seed);
                    timed(tallies[b][1], began);
                    GeneratedArea near = vanilla == null ? null : GeneratedArea.generate(carved, decorator, access, probe, seed, vanilla.getX() - AREA, vanilla.getZ() - AREA,
                            vanilla.getX() + AREA, vanilla.getZ() + AREA);
                    BlockPos ours = null;
                    GeneratedArea around = null;
                    int landedOn = 0;
                    if (spot != null) {
                        int reach = AREA + CaveLocate.SETTLE;
                        for (BlockPos planned : spot.spots()) {
                            GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, planned.getX() - reach, planned.getZ() - reach,
                                    planned.getX() + reach, planned.getZ() + reach);
                            BlockPos settled = CaveLocate.settle(area::state, planned);
                            if (around == null) {
                                around = area;
                                ours = planned;
                            }
                            landedOn++;
                            if (settled != null) {
                                around = area;
                                ours = settled;
                                break;
                            }
                        }
                        tallies[b][1].fallbacks += landedOn > 1 ? 1 : 0;
                        tallies[b][1].candidates += spot.spots().size();
                    }
                    String a = baseline ? judge(tallies[b][0], vanilla, near, origin, caverns, type, b) : "not run";
                    String c = judge(tallies[b][1], ours, around, origin, caverns, type, b) + (spot == null ? "" : String.format(Locale.ROOT, " [landing %d of %d]",
                            landedOn, spot.spots().size()));
                    String line = String.format(Locale.ROOT, "seed %d %s from %d, %d: vanilla %s; Terrains %s", seed, BIOMES[b], origin.getX(), origin.getZ(), a, c);
                    out.append(line).append('\n');
                    progress.accept(line);
                }
            }
        }
        out.append('\n');
        out.append("Targets\n");
        for (int b = 0; b < BIOMES.length; b++) {
            Tally v = tallies[b][0];
            Tally t = tallies[b][1];
            out.append(String.format(Locale.ROOT, "  info  %s, vanilla search: found %d of %d, %d inside the cavern, %d standing clear and dry, %d see it (mean %.0f blocks away; %.0f ms a search, slowest %.0f)%n",
                    BIOMES[b], v.found, v.searches, v.inCavern, v.passable, v.sees, v.distance / Math.max(1, v.found), v.millis / Math.max(1, v.searches), v.slowest));
            out.append(String.format(Locale.ROOT, "  info  %s, Terrains search: found %d of %d, %d inside the cavern, %d standing clear and dry, %d see it (mean %.0f blocks away, %d beyond the vanilla %d; %.0f ms a search, slowest %.0f)%n",
                    BIOMES[b], t.found, t.searches, t.inCavern, t.passable, t.sees, t.distance / Math.max(1, t.found), t.far, RADIUS, t.millis / Math.max(1, t.searches), t.slowest));
            out.append(String.format(Locale.ROOT, "  info  %s, Terrains landing: %.1f candidate spots per cavern, %d searches needed a later candidate%n", BIOMES[b],
                    (double) t.candidates / Math.max(1, t.found), t.fallbacks));
            out.append(t.found == t.searches ? "  PASS" : "  FAIL").append(String.format(Locale.ROOT, "  %s: every search finds a cavern  [%d of %d]%n", BIOMES[b], t.found, t.searches));
            boolean all = t.inCavern == t.found && t.passable == t.found;
            out.append(all ? "  PASS" : "  FAIL").append(String.format(Locale.ROOT, "  %s: every place found is inside the cavern (feet at most 1 below its planned floor), the 2x2 blocks a /tp lands in clear and dry over a floor  [%d and %d of %d]%n", BIOMES[b],
                    t.inCavern, t.passable, t.found));
            out.append(t.sees >= 0.9 * t.found ? "  PASS" : "  FAIL").append(String.format(Locale.ROOT, "  %s: the %s is in sight from at least 90%% of them  [%d of %d]%n", BIOMES[b],
                    b == 0 ? "lake" : "giant mushroom", t.sees, t.found));
        }
        out.append(String.format(Locale.ROOT, "%n%.0f s%n", (System.nanoTime() - start) / 1e9));
        return out.toString();
    }

    private static void timed(Tally tally, long began) {
        double millis = (System.nanoTime() - began) / 1e6;
        tally.millis += millis;
        tally.slowest = Math.max(tally.slowest, millis);
    }

    private static String judge(Tally tally, BlockPos pos, GeneratedArea area, BlockPos origin, CaveCaverns caverns, int type, int biome) {
        tally.searches++;
        if (pos == null) {
            return "not found";
        }
        tally.found++;
        tally.distance += Math.hypot(pos.getX() - origin.getX(), pos.getZ() - origin.getZ());
        tally.far += Math.max(Math.abs(pos.getX() - origin.getX()), Math.abs(pos.getZ() - origin.getZ())) > RADIUS ? 1 : 0;
        int[] spans = new int[4];
        boolean inside = false;
        double nearest = Double.MAX_VALUE;
        for (CaveCaverns.Plan plan : caverns.near(pos.getX() - NEAR, pos.getZ() - NEAR, pos.getX() + NEAR, pos.getZ() + NEAR)) {
            if (plan.type() != type) {
                continue;
            }
            nearest = Math.min(nearest, Math.max(0, Math.hypot(pos.getX() + 0.5 - plan.x(), pos.getZ() + 0.5 - plan.z()) - plan.radius()));
            int count = caverns.spans(plan, pos.getX(), pos.getZ(), CaveCaverns.NO_GROUND, spans);
            for (int k = 0; k < count; k++) {
                if (pos.getY() >= spans[2 * k + 1] - 1 && pos.getY() + 1 <= spans[2 * k]) {
                    inside = true;
                }
            }
        }
        BlockState feet = area.state(pos.getX(), pos.getY(), pos.getZ());
        BlockState head = area.state(pos.getX(), pos.getY() + 1, pos.getZ());
        boolean open = CaveLocate.stands(area::state, pos.getX(), pos.getY(), pos.getZ());
        int seen = 0;
        for (int x = pos.getX() - AREA; x <= pos.getX() + AREA; x++) {
            for (int z = pos.getZ() - AREA; z <= pos.getZ() + AREA; z++) {
                for (int y = pos.getY() - 4; y <= pos.getY() + 24; y++) {
                    BlockState state = area.state(x, y, z);
                    if (biome == 0 ? state.is(Blocks.WATER) && y <= pos.getY() + 1 : state.is(Blocks.MUSHROOM_STEM) || state.is(Blocks.SHROOMLIGHT)) {
                        seen++;
                    }
                }
            }
        }
        boolean sees = seen >= (biome == 0 ? 20 : 30);
        tally.inCavern += inside ? 1 : 0;
        tally.passable += open ? 1 : 0;
        tally.sees += sees ? 1 : 0;
        return String.format(Locale.ROOT, "%d %d %d (%d away)%s, %s, feet %s head %s, %d %s blocks around%s", pos.getX(), pos.getY(), pos.getZ(),
                (int) Math.hypot(pos.getX() - origin.getX(), pos.getZ() - origin.getZ()), inside ? " inside the cavern" : nearest == Double.MAX_VALUE
                        ? " no cavern within " + NEAR : String.format(Locale.ROOT, " %.0f blocks outside the nearest cavern", nearest),
                open ? "open" : "BLOCKED", name(feet), name(head), seen, biome == 0 ? "water" : "stem/light", sees ? "" : " (NOT IN SIGHT)");
    }

    private static String name(BlockState state) {
        return state.getBlock().getDescriptionId().replace("block.minecraft.", "").replace("block.", "");
    }
}

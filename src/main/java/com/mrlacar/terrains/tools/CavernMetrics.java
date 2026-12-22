package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.TerrainOpenings;
import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.caves.CaveTable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class CavernMetrics {
    private static final int SURVEY_BLOCKS = 9216;
    private static final int CARVED_PER_TYPE = 3;
    private static final int CARVED_PER_DRY = 2;
    private static final int CARVED_SEEDS = 4;
    private static final double PLACED_SHARE = 0.35;
    private static final double DRY_PLACED_SHARE = 0.8;
    private static final int ROOF_MIN = 18;
    private static final double STANDING = 0.9;
    private static final double SEEPAGE_PER = 10000.0;

    private CavernMetrics() {
    }

    static final class Tally {
        final Map<CaveCaverns.Outcome, Long> outcomes = new EnumMap<>(CaveCaverns.Outcome.class);
        final Map<CaveCaverns.Shaft, Long> shafts = new EnumMap<>(CaveCaverns.Shaft.class);
        final List<Integer> widths = new ArrayList<>();
        final List<Integer> heights = new ArrayList<>();
        final List<Integer> floors = new ArrayList<>();
        final List<CaveCaverns.Plan> placed = new ArrayList<>();
        final Map<String, Long> blockers = new java.util.TreeMap<>();
        final List<Integer> rooms = new ArrayList<>();
        long blocks;
        long air;
        long water;
        long lava;
        long solid;
        long shaftColumns;
        long shaftOpen;
        int carved;
        final long[] census = new long[CavernCensus.Count.values().length];
        long decorateNanos;
        long decoratedChunks;
        long farWrites;
        int decorated;
        int shells;
        long shellAir;
        long seepage;
        int roofMin = Integer.MAX_VALUE;
        int pillars;
        int standing;
        int walled;
        int broken;
        int watered;
        int falls;
        int flowing;
        int pools;
        int wet;
        int streams;
        int streamPoints;
        int streamWet;

        synchronized void shell(CavernShapeMetrics.Shell shell) {
            shells++;
            shellAir += shell.air();
            seepage += shell.seepage();
            roofMin = Math.min(roofMin, shell.roofMin());
            pillars += shell.pillars();
            standing += shell.standing();
            walled += shell.walled();
            broken += shell.broken();
        }

        synchronized void water(CavernShapeMetrics.Water water) {
            watered++;
            falls += water.falls();
            flowing += water.flowing();
            pools += water.pools();
            wet += water.wet();
            streams += water.streams();
            streamPoints += water.streamPoints();
            streamWet += water.streamWet();
        }

        synchronized void add(CaveCaverns.Plan plan) {
            outcomes.merge(plan.outcome(), 1L, Long::sum);
            if (plan.outcome() == CaveCaverns.Outcome.BIOME) {
                blockers.merge(plan.blocker() == null ? "unknown" : plan.blocker().location().toString(), 1L, Long::sum);
            }
            if (plan.outcome() == CaveCaverns.Outcome.NO_ROOM) {
                rooms.add(plan.room());
            }
            if (plan.placed()) {
                shafts.merge(plan.shaft(), 1L, Long::sum);
                widths.add((int) Math.round(2 * plan.radius()));
                heights.add(plan.height());
                floors.add(plan.floor());
                placed.add(plan);
            }
        }

        synchronized void inside(long blocks, long air, long water, long lava, long solid, long shaftColumns, long shaftOpen) {
            this.blocks += blocks;
            this.air += air;
            this.water += water;
            this.lava += lava;
            this.solid += solid;
            this.shaftColumns += shaftColumns;
            this.shaftOpen += shaftOpen;
            this.carved++;
        }

        int withPandas;
        long parrotMin = Long.MAX_VALUE;
        long parrotMax;

        synchronized void decorated(long[] counts, long nanos, long chunks, long far) {
            for (int i = 0; i < counts.length; i++) {
                census[i] += counts[i];
            }
            decorateNanos += nanos;
            decoratedChunks += chunks;
            farWrites += far;
            decorated++;
            long parrots = counts[CavernCensus.Count.PARROTS.ordinal()];
            parrotMin = Math.min(parrotMin, parrots);
            parrotMax = Math.max(parrotMax, parrots);
            withPandas += counts[CavernCensus.Count.PANDAS.ordinal()] > 0 ? 1 : 0;
        }

        long get(CavernCensus.Count count) {
            return census[count.ordinal()];
        }

        long trees() {
            return get(CavernCensus.Count.JUNGLE) + get(CavernCensus.Count.MEGA_JUNGLE) + get(CavernCensus.Count.CHERRY) + get(CavernCensus.Count.MANGROVE)
                    + get(CavernCensus.Count.AZALEA);
        }

        long dry() {
            return get(CavernCensus.Count.FLOOR) - get(CavernCensus.Count.WATER);
        }

        double dryShare(CavernCensus.Count count) {
            long dry = dry();
            return dry == 0 ? 0 : 100.0 * get(count) / dry;
        }

        double perCavern(CavernCensus.Count count) {
            return decorated == 0 ? 0 : (double) get(count) / decorated;
        }

        double share(CavernCensus.Count count) {
            long floor = get(CavernCensus.Count.FLOOR);
            return floor == 0 ? 0 : 100.0 * get(count) / floor;
        }

        long count(CaveCaverns.Outcome outcome) {
            return outcomes.getOrDefault(outcome, 0L);
        }

        long sites() {
            return outcomes.values().stream().mapToLong(Long::longValue).sum();
        }
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        CaveTable table = CaveTable.get();
        CaveTable.Caverns config = table.caverns();
        Tally[] tallies = new Tally[table.biomes().size() + 1];
        for (int i = 0; i < tallies.length; i++) {
            tallies[i] = new Tally();
        }
        long planNanos = 0;
        long plans = 0;
        long carveNanos = 0;
        long carveChunks = 0;
        Decorator decorator = new Decorator(generator, access);
        for (int s = 0; s < seeds.length; s++) {
            long seed = seeds[s];
            GeneratorProbe probe = GeneratorProbe.create("Terrains Default", generator, access, seed, heights);
            CarvedChunks chunks = new CarvedChunks(probe, access, seed, heights);
            TerrainOpenings.World world = chunks.openings();
            CaveCaverns caverns = world.caverns();
            if (caverns == null) {
                return "Caverns: the cave table lists no cavern biomes, or the Terrains generator is missing\n";
            }
            long[] nanos = new long[1];
            List<CaveCaverns.Plan> found = new ArrayList<>();
            for (int grid : config.spacings()) {
                int cells = SURVEY_BLOCKS / grid;
                int side = 2 * cells;
                Parallel.forEachRow(side, row -> {
                    long begin = System.nanoTime();
                    List<CaveCaverns.Plan> local = new ArrayList<>();
                    for (int column = 0; column < side; column++) {
                        local.add(caverns.plan(grid, column - cells, row - cells));
                    }
                    long time = System.nanoTime() - begin;
                    synchronized (found) {
                        found.addAll(local);
                        nanos[0] += time;
                    }
                }, Parallel.Progress.NONE);
            }
            planNanos += nanos[0];
            plans += found.size();
            for (CaveCaverns.Plan plan : found) {
                if (plan.outcome() != CaveCaverns.Outcome.NO_ZONE) {
                    tallies[plan.type()].add(plan);
                }
            }
            progress.accept(String.format(Locale.ROOT, "seed %d: %d sites surveyed", seed, found.size()));
            if (s >= CARVED_SEEDS) {
                continue;
            }
            List<CaveCaverns.Plan> sample = new ArrayList<>();
            for (int type = 1; type < tallies.length; type++) {
                if (config.get(type) == null) {
                    continue;
                }
                final int wanted = type;
                List<CaveCaverns.Plan> ofType = new ArrayList<>(found.stream().filter(p -> p.placed() && p.type() == wanted).toList());
                ofType.sort(Comparator.comparingDouble(p -> p.x() * p.x() + p.z() * p.z()));
                int per = config.get(type).dry() ? CARVED_PER_DRY : CARVED_PER_TYPE;
                List<CaveCaverns.Plan> chosen = new ArrayList<>(ofType.subList(0, Math.min(per, ofType.size())));
                ofType.stream().filter(CaveCaverns.Plan::open).filter(p -> !chosen.contains(p)).findFirst().ifPresent(p -> {
                    if (chosen.size() == per && chosen.stream().noneMatch(CaveCaverns.Plan::open)) {
                        chosen.set(per - 1, p);
                    }
                });
                sample.addAll(chosen);
            }
            for (CaveCaverns.Plan plan : sample) {
                int fromX = (int) Math.floor((plan.x() - plan.reach()) / 16);
                int toX = (int) Math.floor((plan.x() + plan.reach()) / 16);
                int fromZ = (int) Math.floor((plan.z() - plan.reach()) / 16);
                int toZ = (int) Math.floor((plan.z() + plan.reach()) / 16);
                int count = (toX - fromX + 1) * (toZ - fromZ + 1);
                int outer = toX - fromX + 3;
                Map<Long, ProtoChunk> region = new ConcurrentHashMap<>();
                Map<Long, int[]> grounds = new ConcurrentHashMap<>();
                long[] totals = new long[8];
                Parallel.forEachRow(outer * (toZ - fromZ + 3), i -> {
                    int chunkX = fromX - 1 + i % outer;
                    int chunkZ = fromZ - 1 + i / outer;
                    CarvedChunks.Chunk chunk = chunks.prepare(chunkX, chunkZ);
                    ProtoChunk target = chunk.chunk();
                    int minY = target.getMinBuildHeight();
                    int[] ground = new int[256];
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            int top = target.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                            ground[z << 4 | x] = top < minY ? CaveCaverns.NO_GROUND : top;
                        }
                    }
                    long begin = System.nanoTime();
                    chunks.carve(chunk, chunks.starts(), CarvedChunks.Carving.HOOKED, CarvedChunks.ALL);
                    long time = System.nanoTime() - begin;
                    region.put(ChunkPos.asLong(chunkX, chunkZ), target);
                    grounds.put(ChunkPos.asLong(chunkX, chunkZ), ground);
                    if (chunkX < fromX || chunkX > toX || chunkZ < fromZ || chunkZ > toZ) {
                        return;
                    }
                    long[] local = new long[8];
                    int[] spans = new int[4];
                    LevelChunkSection[] sections = target.getSections();
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            int index = z << 4 | x;
                            int spanCount = caverns.spans(plan, chunkX * 16 + x, chunkZ * 16 + z, ground[index], spans);
                            for (int k = 0; k < spanCount; k++) {
                                for (int y = spans[2 * k + 1]; y <= spans[2 * k]; y++) {
                                    int section = (y - minY) >> 4;
                                    if (section < 0 || section >= sections.length) {
                                        continue;
                                    }
                                    BlockState state = sections[section].getBlockState(x, y & 15, z);
                                    local[0]++;
                                    if (state.isAir()) {
                                        local[1]++;
                                    } else if (state.is(Blocks.WATER)) {
                                        local[2]++;
                                    } else if (state.is(Blocks.LAVA)) {
                                        local[3]++;
                                    } else {
                                        local[4]++;
                                    }
                                }
                            }
                            if (plan.open() && spanCount > 0 && spans[0] == ground[index] && ground[index] != CaveCaverns.NO_GROUND) {
                                local[5]++;
                                int section = (ground[index] - minY) >> 4;
                                if (section >= 0 && section < sections.length && sections[section].getBlockState(x, ground[index] & 15, z).isAir()) {
                                    local[6]++;
                                }
                            }
                        }
                    }
                    local[7] = time;
                    synchronized (totals) {
                        for (int k = 0; k < 8; k++) {
                            totals[k] += local[k];
                        }
                    }
                }, Parallel.Progress.NONE);
                tallies[plan.type()].inside(totals[0], totals[1], totals[2], totals[3], totals[4], totals[5], totals[6]);
                carveNanos += totals[7];
                carveChunks += count;
                if (plan.dry()) {
                    tallies[plan.type()].shell(CavernShapeMetrics.shell(caverns, plan, region, grounds, fromX, toX, fromZ, toZ));
                }
                for (ProtoChunk target : region.values()) {
                    target.setStatus(ChunkStatus.CARVERS);
                    Heightmap.primeHeightmaps(target, ChunkStatus.POST_FEATURES);
                }
                RegionLevel level = new RegionLevel(region, access, chunks.probe().generator(), chunks.probe().random(), seed);
                long begin = System.nanoTime();
                for (int chunkZ = fromZ; chunkZ <= toZ; chunkZ++) {
                    for (int chunkX = fromX; chunkX <= toX; chunkX++) {
                        decorator.decorate(level, region.get(ChunkPos.asLong(chunkX, chunkZ)));
                    }
                }
                long decorateTime = System.nanoTime() - begin;
                tallies[plan.type()].decorated(CavernCensus.count(caverns, plan, region, grounds, fromX, toX, fromZ, toZ, generator.getSeaLevel()),
                        decorateTime, count, level.farWrites());
                if (plan.dry()) {
                    tallies[plan.type()].water(CavernShapeMetrics.water(caverns, plan, region));
                }
                progress.accept(String.format(Locale.ROOT, "seed %d: carved and decorated the %s cavern at %d %d (%d chunks)", seed,
                        table.biome(plan.type()).location().getPath(), (int) plan.x(), (int) plan.z(), count));
            }
        }
        return report(seeds, table, tallies, planNanos, plans, carveNanos, carveChunks, decorator);
    }

    private static int percentile(List<Integer> values, double q) {
        if (values.isEmpty()) {
            return 0;
        }
        int[] sorted = values.stream().mapToInt(Integer::intValue).sorted().toArray();
        return sorted[Math.min(sorted.length - 1, (int) Math.floor(q * sorted.length))];
    }

    private static String report(long[] seeds, CaveTable table, Tally[] tallies, long planNanos, long plans, long carveNanos, long carveChunks,
                                 Decorator decorator) {
        CaveTable.Caverns config = table.caverns();
        StringBuilder out = new StringBuilder();
        out.append("Caverns (phase 6 step 6), seeds ").append(Arrays.toString(seeds)).append('\n');
        StringBuilder grids = new StringBuilder();
        for (int type = 1; type < tallies.length; type++) {
            CaveTable.Cavern kind = config.get(type);
            if (kind != null) {
                grids.append(grids.isEmpty() ? "" : ", ").append(table.biome(type).location().getPath()).append(' ').append(kind.spacing());
            }
        }
        out.append("Survey: within ").append(SURVEY_BLOCKS).append(" blocks of (0, 0), every cavern biome has one site per square of its own spacing (")
                .append(grids).append(").\nsites: sites whose upper-layer zone is that biome; placed: the cavern fits")
                .append(" (room: not enough rock between y ").append(table.deepBelowY() + CaveCaverns.FLOOR_MARGIN)
                .append(", or the biome's own floor range, and the cave biomes' top; biome: the cavern would leave the biome, e.g. into lush caves or the surface).\n")
                .append("Width and height in blocks (p10 p50 p90), floor: the cavern's base y (p50).\n\n");
        out.append(String.format(Locale.ROOT, "  %-19s %6s %7s %7s %6s %7s %-14s %-14s %6s%n", "biome", "sites", "placed", "skipped", "room", "biome",
                "width", "height", "floor"));
        for (int type = 1; type < tallies.length; type++) {
            Tally t = tallies[type];
            if (config.get(type) == null || t.sites() == 0) {
                continue;
            }
            out.append(String.format(Locale.ROOT, "  %-19s %6d %7d %7d %6d %7d %-14s %-14s %6d%n", table.biome(type).location().getPath(), t.sites(),
                    t.count(CaveCaverns.Outcome.PLACED), t.count(CaveCaverns.Outcome.SKIPPED), t.count(CaveCaverns.Outcome.NO_ROOM),
                    t.count(CaveCaverns.Outcome.BIOME),
                    percentile(t.widths, 0.1) + " " + percentile(t.widths, 0.5) + " " + percentile(t.widths, 0.9),
                    percentile(t.heights, 0.1) + " " + percentile(t.heights, 0.5) + " " + percentile(t.heights, 0.9), percentile(t.floors, 0.5)));
        }
        out.append("\nWhy sites fail. biome: the biome found where the cavern would reach (last check that failed); room: the tallest cavern\n")
                .append("that would have fit (p10 p50 p90).\n");
        for (int type = 1; type < tallies.length; type++) {
            Tally t = tallies[type];
            if (config.get(type) == null || t.sites() == 0) {
                continue;
            }
            StringBuilder blockers = new StringBuilder();
            t.blockers.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(6)
                    .forEach(e -> blockers.append(" ").append(e.getKey()).append(" ").append(e.getValue()));
            out.append(String.format(Locale.ROOT, "  %-19s biome:%s; room %d %d %d%n", table.biome(type).location().getPath(), blockers,
                    percentile(t.rooms, 0.1), percentile(t.rooms, 0.5), percentile(t.rooms, 0.9)));
        }
        out.append("\nSinkholes: the ground above each cavern (flat land: flatness above ")
                .append(config.sinkholeFlatness()).append("; low: ground under y ").append(config.sinkholeGround())
                .append("; too deep: more than ").append(config.sinkholeDepth()).append(" blocks of rock above). Caverns under hills or mountains\n")
                .append("roll the sinkhole chance.\n");
        for (int type = 1; type < tallies.length; type++) {
            Tally t = tallies[type];
            CaveTable.Cavern kind = config.get(type);
            if (kind == null || kind.sinkholes() <= 0 || t.placed.isEmpty()) {
                continue;
            }
            long open = t.shafts.getOrDefault(CaveCaverns.Shaft.OPEN, 0L);
            long eligible = open + t.shafts.getOrDefault(CaveCaverns.Shaft.CLOSED, 0L);
            out.append(String.format(Locale.ROOT, "  %-19s placed %d: under flat land %d, ground too low %d, too deep %d; under hills or mountains %d, of them open %d (%.0f %%)%n",
                    table.biome(type).location().getPath(), t.placed.size(), t.shafts.getOrDefault(CaveCaverns.Shaft.FLAT, 0L),
                    t.shafts.getOrDefault(CaveCaverns.Shaft.LOW, 0L), t.shafts.getOrDefault(CaveCaverns.Shaft.DEEP, 0L), eligible, open,
                    eligible == 0 ? 0 : 100.0 * open / eligible));
        }
        out.append("\nCarved: the caverns nearest (0, 0) of the first ").append(CARVED_SEEDS).append(" seeds (").append(CARVED_PER_TYPE)
                .append(" per biome and seed, one with a sinkhole where there is one), every chunk they touch generated and carved.\n")
                .append("Blocks inside the planned shape: air, water, lava, or still solid (aquifer barriers, blocks carvers cannot replace).\n")
                .append("shaft: columns of open sinkholes, and how many end in air at the ground.\n");
        for (int type = 1; type < tallies.length; type++) {
            Tally t = tallies[type];
            if (t.carved == 0) {
                continue;
            }
            out.append(String.format(Locale.ROOT, "  %-19s %d caverns, %,d blocks: air %.1f %%, water %.1f %%, lava %.1f %%, solid %.1f %%; shaft columns %d, open %d%n",
                    table.biome(type).location().getPath(), t.carved, t.blocks, 100.0 * t.air / t.blocks, 100.0 * t.water / t.blocks,
                    100.0 * t.lava / t.blocks, 100.0 * t.solid / t.blocks, t.shaftColumns, t.shaftOpen));
        }
        out.append("\nGiant caverns (dry: carved as plain air, the water and lava around them sealed off). roof: the least rock between the cavern\n")
                .append("and the ground over it, outside sinkholes; seepage: water or lava blocks outside the planned shape that touch its air (per ")
                .append((int) SEEPAGE_PER).append(" air blocks);\npillars standing: solid halfway up the cavern around them with open air there (walled: against the walls; broken: cut through by other caves); ")
                .append("waterfalls flowing (after decoration): water in the ceiling and halfway down; pools and streams: water at their level.\n");
        for (int type = 1; type < tallies.length; type++) {
            Tally t = tallies[type];
            if (t.shells == 0) {
                continue;
            }
            out.append(String.format(Locale.ROOT, "  %-19s %d caverns: roof at least %d; seepage %d (%.2f per %d); pillars %d planned (%.1f per cavern), %d standing (%d walled, %d broken); "
                            + "ledges %.1f per placed cavern%n", table.biome(type).location().getPath(), t.shells, t.roofMin, t.seepage,
                    t.shellAir == 0 ? 0 : SEEPAGE_PER * t.seepage / t.shellAir, (int) SEEPAGE_PER, t.pillars, (double) t.pillars / t.shells, t.standing, t.walled, t.broken,
                    t.placed.isEmpty() ? 0 : t.placed.stream().mapToInt(p -> p.ledges().size()).average().orElse(0)));
            if (t.watered > 0) {
                out.append(String.format(Locale.ROOT, "      waterfalls %d planned (%.1f per cavern), %d flowing; pools %d, %d with water; streams %d, water on %.0f %% of their course%n",
                        t.falls, (double) t.falls / t.watered, t.flowing, t.pools, t.wet, t.streams,
                        t.streamPoints == 0 ? 0 : 100.0 * t.streamWet / t.streamPoints));
            }
        }
        out.append("\nDecorated: the same caverns after every chunk they touch got its features (vanilla's feature loop over the chunk and its\n")
                .append("neighbours; features that need a running server fail here and are listed below). Floor: the top block under each cavern column\n")
                .append("(water: a pool or flooded floor). Trees count trunk bases, bees the bees inside the nests. Spots: sand (turtles, below y ")
                .append(63 + 4).append(") or frog ground with an air block above;\n")
                .append("lit: within ").append(CavernCensus.BERRY_LIGHT - CavernCensus.SPAWN_LIGHT)
                .append(" blocks (Manhattan) of a glow berry, so the light there is ").append(CavernCensus.SPAWN_LIGHT).append(" or more.\n");
        for (int type = 1; type < tallies.length; type++) {
            Tally t = tallies[type];
            if (t.decorated == 0) {
                continue;
            }
            CaveTable.Cavern kind = config.get(type);
            if (kind != null && kind.oasis()) {
                out.append(String.format(Locale.ROOT, "  %-19s %d caverns (plants, lake and wells: see the oasis check); decoration %.1f ms per chunk (%d chunks), writes refused outside the 3x3 chunks: %d%n",
                        table.biome(type).location().getPath(), t.decorated, t.decoratedChunks == 0 ? 0 : t.decorateNanos / 1.0e6 / t.decoratedChunks, t.decoratedChunks,
                        t.farWrites));
                continue;
            }
            if (kind != null && kind.dry()) {
                gardenLines(out, table.biome(type).location().getPath(), t);
                out.append(String.format(Locale.ROOT, "      decoration %.1f ms per chunk (%d chunks), writes refused outside the 3x3 chunks: %d%n",
                        t.decoratedChunks == 0 ? 0 : t.decorateNanos / 1.0e6 / t.decoratedChunks, t.decoratedChunks, t.farWrites));
                continue;
            }
            out.append(String.format(Locale.ROOT, "  %-19s %d caverns, %,d floor columns: mud %.0f %%, moss %.0f %%, dirt %.0f %%, clay %.0f %%, sand %.0f %%, "
                            + "water %.0f %%, rooted dirt %.0f %%, coarse dirt %.0f %%, bare rock %.0f %%%n", table.biome(type).location().getPath(), t.decorated,
                    t.get(CavernCensus.Count.FLOOR), t.share(CavernCensus.Count.MUD), t.share(CavernCensus.Count.MOSS), t.share(CavernCensus.Count.DIRT),
                    t.share(CavernCensus.Count.CLAY), t.share(CavernCensus.Count.SAND), t.share(CavernCensus.Count.WATER),
                    t.share(CavernCensus.Count.ROOTED_DIRT), t.share(CavernCensus.Count.COARSE_DIRT), t.share(CavernCensus.Count.BARE)));
            long trees = t.get(CavernCensus.Count.MANGROVE) + t.get(CavernCensus.Count.CHERRY);
            out.append(String.format(Locale.ROOT, "      per cavern: mangroves %.1f, cherries %.1f, azaleas %.1f, huge red mushrooms %.1f, huge brown mushrooms %.1f; "
                            + "bee nests %.1f (%.0f %% of mangroves and cherries: %.0f %% of mangroves, %.0f %% of cherries), bees %.1f (%.1f per nest)%n",
                    t.perCavern(CavernCensus.Count.MANGROVE), t.perCavern(CavernCensus.Count.CHERRY), t.perCavern(CavernCensus.Count.AZALEA),
                    t.perCavern(CavernCensus.Count.RED_MUSHROOM), t.perCavern(CavernCensus.Count.BROWN_MUSHROOM), t.perCavern(CavernCensus.Count.NESTS),
                    trees == 0 ? 0 : 100.0 * t.get(CavernCensus.Count.NESTS) / trees,
                    t.get(CavernCensus.Count.MANGROVE) == 0 ? 0 : 100.0 * t.get(CavernCensus.Count.MANGROVE_NESTS) / t.get(CavernCensus.Count.MANGROVE),
                    t.get(CavernCensus.Count.CHERRY) == 0 ? 0 : 100.0 * t.get(CavernCensus.Count.CHERRY_NESTS) / t.get(CavernCensus.Count.CHERRY),
                    t.perCavern(CavernCensus.Count.BEES),
                    t.get(CavernCensus.Count.NESTS) == 0 ? 0 : (double) t.get(CavernCensus.Count.BEES) / t.get(CavernCensus.Count.NESTS)));
            double floor = Math.max(1, t.get(CavernCensus.Count.FLOOR)) / 1000.0;
            out.append(String.format(Locale.ROOT, "      per 1000 floor columns: vines %.0f, cave vine blocks %.0f (with berries %.0f), hanging roots %.0f, small mushrooms %.0f; "
                            + "sand spots %.0f (lit %.0f), frog spots %.0f (lit %.0f)%n",
                    t.get(CavernCensus.Count.VINES) / floor, t.get(CavernCensus.Count.CAVE_VINES) / floor, t.get(CavernCensus.Count.BERRIES) / floor,
                    t.get(CavernCensus.Count.HANGING_ROOTS) / floor, t.get(CavernCensus.Count.SMALL_MUSHROOMS) / floor,
                    t.get(CavernCensus.Count.SAND_SPOTS) / floor, t.get(CavernCensus.Count.LIT_SAND_SPOTS) / floor,
                    t.get(CavernCensus.Count.FROG_SPOTS) / floor, t.get(CavernCensus.Count.LIT_FROG_SPOTS) / floor));
            out.append(String.format(Locale.ROOT, "      decoration %.1f ms per chunk (%d chunks), writes refused outside the 3x3 chunks: %d%n",
                    t.decoratedChunks == 0 ? 0 : t.decorateNanos / 1.0e6 / t.decoratedChunks, t.decoratedChunks, t.farWrites));
        }
        Map<String, Integer> failures = decorator.failures();
        out.append("  features that failed: ").append(failures.isEmpty() ? "none" : failures.toString()).append('\n');
        out.append(String.format(Locale.ROOT, "%nTiming: %.3f ms per site plan (%d plans), %.2f ms per carved chunk with a cavern (all carvers, %d chunks)%n",
                plans == 0 ? 0 : planNanos / 1.0e6 / plans, plans, carveChunks == 0 ? 0 : carveNanos / 1.0e6 / carveChunks, carveChunks));
        out.append("\nTargets\n");
        for (int type = 1; type < tallies.length; type++) {
            Tally t = tallies[type];
            CaveTable.Cavern kind = config.get(type);
            if (kind == null) {
                continue;
            }
            String name = table.biome(type).location().getPath();
            int w50 = percentile(t.widths, 0.5);
            int h10 = percentile(t.heights, 0.1);
            int h90 = percentile(t.heights, 0.9);
            double placedShare = kind.dry() && !kind.oasis() ? DRY_PLACED_SHARE : PLACED_SHARE;
            target(out, name + ": caverns placed at " + Math.round(100 * placedShare) + " %+ of the sites",
                    t.sites() > 0 && t.count(CaveCaverns.Outcome.PLACED) >= placedShare * t.sites(), t.count(CaveCaverns.Outcome.PLACED) + " of " + t.sites());
            if (kind.dry()) {
                int w10 = percentile(t.widths, 0.1);
                int w90 = percentile(t.widths, 0.9);
                target(out, name + ": width " + kind.minWidth() + "-" + kind.maxWidth() + " (p10 at least " + kind.smallest() + " after shrinking) and height "
                                + kind.minHeight() + "-" + kind.maxHeight() + " (p10 to p90)", !t.widths.isEmpty() && w10 >= kind.smallest()
                                && w50 >= kind.minWidth() && w90 <= kind.maxWidth() && h10 >= kind.minHeight() && h90 <= kind.maxHeight(),
                        "width p10 " + w10 + " p50 " + w50 + " p90 " + w90 + ", height p10 " + h10 + " p90 " + h90);
                int lowest = t.floors.stream().mapToInt(Integer::intValue).min().orElse(0);
                int highest = t.floors.stream().mapToInt(Integer::intValue).max().orElse(0);
                target(out, name + ": floor at y " + kind.floorLow() + " to " + kind.floorHigh(), !t.floors.isEmpty() && lowest >= kind.floorLow()
                        && highest <= kind.floorHigh(), "y " + lowest + " to " + highest);
                if (t.shells > 0) {
                    double pillars = (double) t.pillars / t.shells;
                    target(out, name + ": at least " + ROOF_MIN + " blocks of rock over the caverns outside sinkholes", t.roofMin >= ROOF_MIN, "least " + t.roofMin);
                    target(out, name + ": no water or lava seeping in from the walls (at most 1 block per " + (int) SEEPAGE_PER + " air blocks)",
                            t.seepage <= t.shellAir / SEEPAGE_PER, t.seepage + " blocks");
                    target(out, name + ": " + kind.pillars()[0] + "-" + kind.pillars()[1] + " rock pillars per cavern, 90 %+ standing",
                            pillars >= kind.pillars()[0] && pillars <= kind.pillars()[1] && t.standing >= STANDING * t.pillars,
                            String.format(Locale.ROOT, "%.1f per cavern, %d of %d standing", pillars, t.standing, t.pillars));
                }
                if (t.watered > 0) {
                    double falls = (double) t.falls / t.watered;
                    target(out, name + ": " + kind.waterfalls()[0] + "-" + kind.waterfalls()[1] + " waterfalls per cavern, 90 %+ flowing into pools; pools and streams"
                                    + " hold water (90 %+)", falls >= kind.waterfalls()[0] && falls <= kind.waterfalls()[1] && t.flowing >= STANDING * t.falls
                                    && t.wet >= STANDING * t.pools && t.streamWet >= STANDING * t.streamPoints,
                            String.format(Locale.ROOT, "%.1f per cavern, %d of %d flowing, pools %d of %d, stream %d of %d", falls, t.flowing, t.falls, t.wet,
                                    t.pools, t.streamWet, t.streamPoints));
                }
            } else {
                target(out, name + ": width " + kind.minWidth() + "-" + kind.maxWidth() + " and height " + kind.minHeight() + "-" + kind.maxHeight()
                                + " (p10 to p90)", !t.widths.isEmpty() && w50 >= kind.minWidth() && w50 <= kind.maxWidth() && h10 >= kind.minHeight()
                                && h90 <= kind.maxHeight(),
                        "width p50 " + w50 + ", height p10 " + h10 + " p90 " + h90);
            }
            if (t.carved > 0) {
                target(out, name + ": the carved caverns are mostly open (air and water 85 %+, water at most 20 %)",
                        (t.air + t.water) >= 0.85 * t.blocks && t.water <= 0.2 * t.blocks,
                        String.format(Locale.ROOT, "air %.1f %%, water %.1f %%", 100.0 * t.air / t.blocks, 100.0 * t.water / t.blocks));
            }
            if (kind.dry() && !kind.oasis() && t.decorated > 0) {
                gardenTargets(out, name, t);
            }
            if (!kind.dry() && t.decorated > 0 && t.get(CavernCensus.Count.MANGROVE) + t.get(CavernCensus.Count.CHERRY) > 0) {
                long trees = t.get(CavernCensus.Count.MANGROVE) + t.get(CavernCensus.Count.CHERRY);
                double nests = (double) t.get(CavernCensus.Count.NESTS) / trees;
                target(out, name + ": mangroves and cherries in the caverns (3+ and 2+ per cavern)",
                        t.perCavern(CavernCensus.Count.MANGROVE) >= 3 && t.perCavern(CavernCensus.Count.CHERRY) >= 2,
                        String.format(Locale.ROOT, "%.1f and %.1f", t.perCavern(CavernCensus.Count.MANGROVE), t.perCavern(CavernCensus.Count.CHERRY)));
                target(out, name + ": bee nests on about 30 % of those trees (20-40 %), 2-3 bees in each", nests >= 0.2 && nests <= 0.4
                                && t.get(CavernCensus.Count.BEES) >= 2 * t.get(CavernCensus.Count.NESTS) && t.get(CavernCensus.Count.BEES) <= 3 * t.get(CavernCensus.Count.NESTS),
                        String.format(Locale.ROOT, "%.0f %%, %d bees in %d nests", 100 * nests, t.get(CavernCensus.Count.BEES), t.get(CavernCensus.Count.NESTS)));
                target(out, name + ": glow berries light sand by the water (lit sand spots in every cavern on average 10+)",
                        t.perCavern(CavernCensus.Count.LIT_SAND_SPOTS) >= 10,
                        String.format(Locale.ROOT, "%.1f lit of %.1f sand spots per cavern", t.perCavern(CavernCensus.Count.LIT_SAND_SPOTS),
                                t.perCavern(CavernCensus.Count.SAND_SPOTS)));
                target(out, name + ": floor mostly mud, moss, clay, sand and pools (70 %+)", 100 - t.share(CavernCensus.Count.BARE)
                        - t.share(CavernCensus.Count.DIRT) >= 70, String.format(Locale.ROOT, "%.0f %%", 100 - t.share(CavernCensus.Count.BARE) - t.share(CavernCensus.Count.DIRT)));
            }
            if (!kind.dry() && t.decorated > 0 && t.get(CavernCensus.Count.RED_MUSHROOM) + t.get(CavernCensus.Count.BROWN_MUSHROOM) > 0) {
                target(out, name + ": huge red and brown mushrooms (2+ per cavern) and hanging roots under the roof",
                        t.perCavern(CavernCensus.Count.RED_MUSHROOM) + t.perCavern(CavernCensus.Count.BROWN_MUSHROOM) >= 2
                                && t.get(CavernCensus.Count.HANGING_ROOTS) > 0,
                        String.format(Locale.ROOT, "%.1f mushrooms, %.0f hanging roots per cavern",
                                t.perCavern(CavernCensus.Count.RED_MUSHROOM) + t.perCavern(CavernCensus.Count.BROWN_MUSHROOM),
                                t.perCavern(CavernCensus.Count.HANGING_ROOTS)));
                target(out, name + ": floor mostly rooted and coarse dirt (60 %+)", t.share(CavernCensus.Count.ROOTED_DIRT)
                        + t.share(CavernCensus.Count.COARSE_DIRT) >= 60, String.format(Locale.ROOT, "%.0f %%",
                        t.share(CavernCensus.Count.ROOTED_DIRT) + t.share(CavernCensus.Count.COARSE_DIRT)));
            }
            if (kind.sinkholes() > 0 && !t.placed.isEmpty()) {
                long open = t.shafts.getOrDefault(CaveCaverns.Shaft.OPEN, 0L);
                long eligible = open + t.shafts.getOrDefault(CaveCaverns.Shaft.CLOSED, 0L);
                double share = eligible == 0 ? 0 : (double) open / eligible;
                target(out, name + ": about " + Math.round(100 * kind.sinkholes()) + " % of the caverns under hills or mountains open (within 15 points)",
                        eligible > 0 && Math.abs(share - kind.sinkholes()) <= 0.15,
                        String.format(Locale.ROOT, "%d of %d, %.0f %%", open, eligible, 100 * share));
                if (t.shaftColumns > 0) {
                    target(out, name + ": carved sinkholes reach the open air (90 %+ of their columns end in air at the ground)",
                            t.shaftOpen >= 0.9 * t.shaftColumns, t.shaftOpen + " of " + t.shaftColumns);
                }
            }
        }
        return out.toString();
    }

    private static void gardenLines(StringBuilder out, String name, Tally t) {
        long dry = t.dry();
        long trees = t.trees();
        double per = Math.max(1, t.decorated);
        out.append(String.format(Locale.ROOT, "  %-19s %d caverns, %,d floor columns, %,d dry: grass %.0f %%, moss %.0f %%, mud %.0f %%, podzol %.0f %%, dirt %.0f %%, "
                        + "rooted dirt %.0f %%, clay %.0f %%, sand %.0f %%, bare rock %.0f %% of the dry floor; water on %.0f %% of all%n", name, t.decorated,
                t.get(CavernCensus.Count.FLOOR), dry, t.dryShare(CavernCensus.Count.GRASS), t.dryShare(CavernCensus.Count.MOSS),
                t.dryShare(CavernCensus.Count.MUD), t.dryShare(CavernCensus.Count.PODZOL), t.dryShare(CavernCensus.Count.DIRT),
                t.dryShare(CavernCensus.Count.ROOTED_DIRT), t.dryShare(CavernCensus.Count.CLAY), t.dryShare(CavernCensus.Count.SAND),
                t.dryShare(CavernCensus.Count.BARE), t.share(CavernCensus.Count.WATER)));
        out.append(String.format(Locale.ROOT, "      undergrowth on %.0f %% of the dry floor; light %d+ on %.0f %% of it (within %d blocks of a shroomlight or %d of a glow berry)%n",
                t.dryShare(CavernCensus.Count.UNDERGROWTH), CavernCensus.SPAWN_LIGHT, t.dryShare(CavernCensus.Count.LIT_FLOOR),
                CavernCensus.SHROOM_LIGHT - CavernCensus.SPAWN_LIGHT, CavernCensus.BERRY_LIGHT - CavernCensus.SPAWN_LIGHT));
        out.append(String.format(Locale.ROOT, "      trees per cavern: jungle %.1f, mega jungle %.1f, cherries %.1f, mangroves %.1f, azaleas %.1f (one per %.0f dry floor columns); "
                        + "bushes %.1f; bee nests %.1f (%.0f %% of the trees), bees %.1f (%.1f per nest)%n",
                t.get(CavernCensus.Count.JUNGLE) / per, t.get(CavernCensus.Count.MEGA_JUNGLE) / per, t.get(CavernCensus.Count.CHERRY) / per,
                t.get(CavernCensus.Count.MANGROVE) / per, t.get(CavernCensus.Count.AZALEA) / per, trees == 0 ? 0 : (double) dry / trees,
                t.get(CavernCensus.Count.BUSHES) / per, t.get(CavernCensus.Count.NESTS) / per, trees == 0 ? 0 : 100.0 * t.get(CavernCensus.Count.NESTS) / trees,
                t.get(CavernCensus.Count.BEES) / per, t.get(CavernCensus.Count.NESTS) == 0 ? 0 : (double) t.get(CavernCensus.Count.BEES) / t.get(CavernCensus.Count.NESTS)));
        long tipCount = Math.max(1, t.get(CavernCensus.Count.VINE_TIPS));
        out.append(String.format(Locale.ROOT, "      plants per cavern: bamboo stalks %.1f, melons %.1f, cocoa %.1f, vines %.0f, cave vines %.1f (%.0f %% %d-%d long, "
                        + "%.0f %% shorter, %.0f %% longer), glow berries %.0f, spore blossoms %.1f, glow mushrooms %.1f, shroomlights %.0f%n",
                t.get(CavernCensus.Count.BAMBOO) / per, t.get(CavernCensus.Count.MELONS) / per, t.get(CavernCensus.Count.COCOA) / per,
                t.get(CavernCensus.Count.VINES) / per, t.get(CavernCensus.Count.VINE_TIPS) / per,
                100.0 * t.get(CavernCensus.Count.LONG_VINES) / tipCount, CavernCensus.LONG_VINE_MIN, CavernCensus.LONG_VINE_MAX,
                100.0 * t.get(CavernCensus.Count.SHORT_VINES) / tipCount, 100.0 * t.get(CavernCensus.Count.OVERLONG_VINES) / tipCount,
                t.get(CavernCensus.Count.BERRIES) / per,
                t.get(CavernCensus.Count.SPORE_BLOSSOMS) / per, t.get(CavernCensus.Count.STEMS) / per, t.get(CavernCensus.Count.SHROOMLIGHTS) / per));
        out.append(String.format(Locale.ROOT, "      creatures: parrots %d-%d per cavern, pandas in %d of %d caverns (%.1f per cavern), frogs %.1f, tropical fish %.1f per cavern%n",
                t.parrotMin == Long.MAX_VALUE ? 0 : t.parrotMin, t.parrotMax, t.withPandas, t.decorated, t.get(CavernCensus.Count.PANDAS) / per,
                t.get(CavernCensus.Count.FROGS) / per, t.get(CavernCensus.Count.FISH) / per));
    }

    private static void gardenTargets(StringBuilder out, String name, Tally t) {
        long dry = t.dry();
        long trees = t.trees();
        double cover = t.dryShare(CavernCensus.Count.GRASS) + t.dryShare(CavernCensus.Count.MOSS) + t.dryShare(CavernCensus.Count.MUD)
                + t.dryShare(CavernCensus.Count.PODZOL);
        target(out, name + ": dry floor 80 %+ grass, moss, mud or podzol", cover >= 80, String.format(Locale.ROOT, "%.0f %%", cover));
        target(out, name + ": undergrowth on 50 %+ of the dry floor", t.dryShare(CavernCensus.Count.UNDERGROWTH) >= 50,
                String.format(Locale.ROOT, "%.0f %%", t.dryShare(CavernCensus.Count.UNDERGROWTH)));
        target(out, name + ": at least one tree per 200 dry floor columns, and jungle, mega jungle, cherry, mangrove and azalea trees all present",
                trees > 0 && trees * 200 >= dry && t.get(CavernCensus.Count.JUNGLE) > 0 && t.get(CavernCensus.Count.MEGA_JUNGLE) > 0
                        && t.get(CavernCensus.Count.CHERRY) > 0 && t.get(CavernCensus.Count.MANGROVE) > 0 && t.get(CavernCensus.Count.AZALEA) > 0,
                String.format(Locale.ROOT, "one per %.0f, %d trees", trees == 0 ? 0 : (double) dry / trees, trees));
        double nests = trees == 0 ? 0 : (double) t.get(CavernCensus.Count.NESTS) / trees;
        long hives = t.get(CavernCensus.Count.NESTS);
        long bees = t.get(CavernCensus.Count.BEES);
        target(out, name + ": bee nests on 25-45 % of the trees, 2-3 bees in each", nests >= 0.25 && nests <= 0.45 && bees >= 2 * hives && bees <= 3 * hives,
                String.format(Locale.ROOT, "%.0f %%, %d bees in %d nests", 100 * nests, bees, hives));
        target(out, name + ": light " + CavernCensus.SPAWN_LIGHT + "+ on 30 %+ of the dry floor", t.dryShare(CavernCensus.Count.LIT_FLOOR) >= 30,
                String.format(Locale.ROOT, "%.0f %%", t.dryShare(CavernCensus.Count.LIT_FLOOR)));
        long tips = t.get(CavernCensus.Count.VINE_TIPS);
        boolean plants = t.get(CavernCensus.Count.BAMBOO) > 0 && t.get(CavernCensus.Count.MELONS) > 0 && t.get(CavernCensus.Count.COCOA) > 0
                && t.get(CavernCensus.Count.VINES) > 0 && t.get(CavernCensus.Count.SPORE_BLOSSOMS) > 0 && t.get(CavernCensus.Count.BERRIES) > 0;
        target(out, name + ": bamboo, melons, cocoa, vines, spore blossoms and glow berries present; 70 %+ of the cave vines "
                        + CavernCensus.LONG_VINE_MIN + "-" + CavernCensus.LONG_VINE_MAX + " long", plants && tips > 0 && t.get(CavernCensus.Count.LONG_VINES) >= 0.7 * tips,
                String.format(Locale.ROOT, "bamboo %d, melons %d, cocoa %d, vines %d, spore blossoms %d, berries %d, long vines %d of %d",
                        t.get(CavernCensus.Count.BAMBOO), t.get(CavernCensus.Count.MELONS), t.get(CavernCensus.Count.COCOA), t.get(CavernCensus.Count.VINES),
                        t.get(CavernCensus.Count.SPORE_BLOSSOMS), t.get(CavernCensus.Count.BERRIES), t.get(CavernCensus.Count.LONG_VINES), tips));
        target(out, name + ": 3-6 parrots in every cavern, pandas in some caverns but at most 60 %, frogs and tropical fish present",
                t.parrotMin >= 3 && t.parrotMax <= 6 && t.withPandas >= 1 && t.withPandas <= 0.6 * t.decorated && t.get(CavernCensus.Count.FROGS) > 0
                        && t.get(CavernCensus.Count.FISH) > 0,
                String.format(Locale.ROOT, "parrots %d-%d, pandas in %d of %d, frogs %d, fish %d", t.parrotMin == Long.MAX_VALUE ? 0 : t.parrotMin, t.parrotMax,
                        t.withPandas, t.decorated, t.get(CavernCensus.Count.FROGS), t.get(CavernCensus.Count.FISH)));
    }

    private static void target(StringBuilder out, String what, boolean ok, String value) {
        out.append(String.format(Locale.ROOT, "  %-5s %s  [%s]%n", ok ? "PASS" : "MISS", what, value));
    }
}

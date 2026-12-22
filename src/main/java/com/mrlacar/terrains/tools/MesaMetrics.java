package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.block.TerrainsBlocks;
import com.mrlacar.terrains.worldgen.GroundBlocks;
import com.mrlacar.terrains.worldgen.volcano.HotSpringFeature;
import com.mrlacar.terrains.worldgen.volcano.MesaDetails;
import com.mrlacar.terrains.worldgen.volcano.MesaLayout;
import com.mrlacar.terrains.worldgen.volcano.Volcano;
import com.mrlacar.terrains.worldgen.volcano.VolcanoField;
import com.mrlacar.terrains.worldgen.volcano.VolcanoMesa;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

final class MesaMetrics {
    private static final int CELLS = 6;
    private static final int PER_SEED = 2;
    private static final int MAP_STEP = 2;
    private static final double AROUND = 46;
    private static final double COST_MAX = 3.0;
    private static final double ERROR_MAX = 4.0;

    private MesaMetrics() {
    }

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        LandformChecks checks = new LandformChecks();
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        ChunkGenerator generator = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        Decorator decorator = new Decorator(generator, access);
        int mesas = 0;
        int grands = 0;
        int brooks = 0;
        int falls = 0;
        int leaks = 0;
        long far = 0;
        int vents = 0;
        double worstCost = 0;
        double worstError = 0;
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", generator, access, seed, heights);
            CarvedChunks carved = new CarvedChunks(probe, access, seed, heights);
            VolcanoField field = VolcanoField.find(probe.random().getOrCreateNoise(VolcanoField.NOISE));
            NormalNoise noise = field.noise();
            List<VolcanoMesa> found = new ArrayList<>();
            for (int cell = 0; cell < CELLS * CELLS && found.size() < PER_SEED; cell++) {
                Volcano volcano = field.volcanoInCell(cell % CELLS - CELLS / 2, cell / CELLS - CELLS / 2);
                if (volcano != null) {
                    volcano.mesas(field).stream().limit(PER_SEED - found.size()).forEach(found::add);
                }
            }
            for (VolcanoMesa mesa : found) {
                mesas++;
                long begin = System.nanoTime();
                MesaLayout layout = mesa.layout(noise);
                long planned = System.nanoTime();
                MesaDetails details = mesa.details(field, noise);
                double layoutMs = (planned - begin) / 1.0e6;
                double detailMs = (System.nanoTime() - planned) / 1.0e6;
                double half = Math.min(mesa.reach(), 0.7 * mesa.width() + AROUND);
                int x0 = Mth.floor(mesa.x() - half);
                int z0 = Mth.floor(mesa.z() - half);
                int x1 = Mth.ceil(mesa.x() + half);
                int z1 = Mth.ceil(mesa.z() + half);
                double[] cost = cost(carved, field, mesa, x0, z0, x1, z1);
                double[] error = error(carved, field, mesa, details);
                GeneratedArea area = GeneratedArea.generate(carved, decorator, access, probe, seed, x0, z0, x1, z1);
                grands += layout.grand() == null ? 0 : 1;
                brooks += layout.brooks().size();
                Map<MesaDetails.Kind, Integer> kinds = new EnumMap<>(MesaDetails.Kind.class);
                details.spots().forEach(spot -> kinds.merge(spot.kind(), 1, Integer::sum));
                int tallest = 0;
                for (MesaDetails.Stream stream : details.streams()) {
                    for (MesaDetails.Fall fall : stream.falls()) {
                        falls += fall.high() - fall.low() >= 5 ? 1 : 0;
                        tallest = Math.max(tallest, fall.high() - fall.low());
                    }
                }
                LongArrayList flowing = area.unstable().entrySet().stream().filter(entry -> entry.getKey().startsWith("flowing"))
                        .map(Map.Entry::getValue).findFirst().orElse(new LongArrayList());
                int near = 0;
                StringBuilder examples = new StringBuilder();
                for (long at : flowing) {
                    net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.of(at);
                    if (pos.getY() > mesa.land() - 12 && mesa.edge(noise, pos.getX(), pos.getZ()) < 60 && !rock(area, pos)) {
                        near++;
                        if (near <= 4) {
                            examples.append(String.format(Locale.ROOT, " (%s edge %.0f)", pos.toShortString(), mesa.edge(noise, pos.getX(), pos.getZ())));
                        }
                    }
                }
                leaks += near;
                far += area.farWrites();
                int geysers = area.count((y, state) -> state.is(TerrainsBlocks.GEYSER_VENT.get()));
                int smoke = area.count((y, state) -> state.is(TerrainsBlocks.SMOKE_VENT.get()));
                int logs = area.count((y, state) -> state.is(BlockTags.LOGS));
                vents += geysers;
                worstCost = Math.max(worstCost, cost[0]);
                worstError = Math.max(worstError, error[1]);
                checks.detail("seed %d, mesa at %.0f, %.0f, level %d, land %.0f, %.0f wide: grand pool %s, %d brooks, tallest fall %d, spots %s, %d curtains", seed, mesa.x(), mesa.z(),
                        mesa.level(), mesa.land(), mesa.width(), layout.grand() == null ? "none" : String.format(Locale.ROOT, "%.0f across at %.0f, %.0f", 2 * layout.grand().radius(),
                                layout.grand().x(), layout.grand().z()), layout.brooks().size(), tallest, kinds, details.curtains().size());
                checks.detail("    plan %.1f + %.1f ms; spring feature %.2f ms per chunk on average, at most %.2f; guessed ground off by %.1f on average, p95 %.1f; leaks %d%s;"
                        + " vents %d, smoke vents %d, logs %d; decoration %.1f ms per chunk", layoutMs, detailMs, cost[0], cost[1], error[0], error[1], near, examples, geysers, smoke, logs,
                        area.decorateMillis());
                for (MesaDetails.Stream stream : details.streams()) {
                    checks.detail("    brook: %s", profile(stream, field));
                }
                if (mesas == 1) {
                    map(checks, area, mesa, noise);
                }
                progress.accept("mesa " + mesas + " done");
            }
        }
        checks.check(mesas > 0 && grands >= 0.8 * mesas, "a grand pool on at least 80 %% of the mesas  [%d of %d]", grands, mesas);
        checks.check(brooks >= 1.5 * mesas, "brooks, 1.5 or more a mesa  [%d on %d mesas, %d falls of 5 blocks or more]", brooks, mesas, falls);
        checks.check(leaks == 0, "no spring water beside open air  [%d blocks]", leaks);
        checks.check(vents >= 2 * mesas, "geyser vents, 2 or more a mesa  [%d]", vents);
        checks.check(far == 0, "no writes outside the neighbouring chunks  [%d]", far);
        checks.check(worstCost <= COST_MAX, "spring feature at most %.1f ms a chunk  [%.2f]", COST_MAX, worstCost);
        checks.check(worstError <= ERROR_MAX, "ground along the brooks guessed within %.0f blocks at p95  [%.1f]", ERROR_MAX, worstError);
        Map<String, Integer> failures = decorator.failures();
        checks.check(failures.isEmpty(), "no feature throws: %s", failures.isEmpty() ? "none" : failures);
        return checks.report("Terrains hot spring mesa details", start);
    }

    private static boolean rock(GeneratedArea area, net.minecraft.core.BlockPos pos) {
        BlockState above = area.state(pos.getX(), pos.getY() + 1, pos.getZ());
        return !above.isAir() && above.getFluidState().isEmpty();
    }

    private static double[] cost(CarvedChunks carved, VolcanoField field, VolcanoMesa mesa, int x0, int z0, int x1, int z1) {
        List<ProtoChunk> chunks = new ArrayList<>();
        for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
            for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
                if (mesa.touches(new ChunkPos(cx, cz))) {
                    chunks.add(carved.prepare(cx, cz).chunk());
                }
            }
        }
        double sum = 0;
        double most = 0;
        for (ProtoChunk chunk : chunks) {
            long begin = System.nanoTime();
            HotSpringFeature.apply(chunk, field);
            double ms = (System.nanoTime() - begin) / 1.0e6;
            sum += ms;
            most = Math.max(most, ms);
        }
        return new double[]{sum / Math.max(1, chunks.size()), most};
    }

    private static double[] error(CarvedChunks carved, VolcanoField field, VolcanoMesa mesa, MesaDetails details) {
        List<Double> off = new ArrayList<>();
        Map<Long, ProtoChunk> chunks = new java.util.HashMap<>();
        for (MesaDetails.Stream stream : details.streams()) {
            for (int i = 0; i < stream.path().count(); i += 2) {
                int x = Mth.floor(stream.path().x(i));
                int z = Mth.floor(stream.path().z(i));
                ProtoChunk chunk = chunks.computeIfAbsent(ChunkPos.asLong(x >> 4, z >> 4), key -> carved.prepare(x >> 4, z >> 4).chunk());
                off.add(Math.abs(chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x & 15, z & 15) - (Math.ceil(field.surface(x, z)) - 1)));
            }
        }
        if (off.isEmpty()) {
            return new double[]{0, 0};
        }
        double[] sorted = off.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return new double[]{Arrays.stream(sorted).average().orElse(0), sorted[(int) (0.95 * (sorted.length - 1))]};
    }

    private static String profile(MesaDetails.Stream stream, VolcanoField field) {
        StringBuilder out = new StringBuilder();
        int level = Integer.MAX_VALUE;
        for (int i = 0; i < stream.path().count(); i++) {
            if (stream.levels()[i] != level) {
                level = stream.levels()[i];
                out.append(String.format(Locale.ROOT, "%s%d at step %d (edge %.0f, ground %.0f)", out.isEmpty() ? "" : " -> ", level, i, stream.path().edge(i),
                        Math.ceil(field.surface(stream.path().x(i), stream.path().z(i))) - 1));
            }
        }
        int end = stream.path().count() - 1;
        return out.append(String.format(Locale.ROOT, "; ends after %d steps on ground %.0f", end + 1, Math.ceil(field.surface(stream.path().x(end), stream.path().z(end))) - 1)).toString();
    }

    private static void map(LandformChecks checks, GeneratedArea area, VolcanoMesa mesa, NormalNoise noise) {
        for (int z = 0; z < area.depth; z += 2 * MAP_STEP) {
            StringBuilder row = new StringBuilder("    ");
            for (int x = 0; x < area.width; x += MAP_STEP) {
                row.append(sign(area, mesa, noise, area.minX + x, area.minZ + z));
            }
            checks.detail("%s", row.toString().stripTrailing());
        }
    }

    private static char sign(GeneratedArea area, VolcanoMesa mesa, NormalNoise noise, int x, int z) {
        int y = area.chunk(x, z).getMaxBuildHeight() - 1;
        while (y > 0 && (area.state(x, y, z).isAir() || !area.state(x, y, z).blocksMotion() && area.state(x, y, z).getFluidState().isEmpty())) {
            y--;
        }
        BlockState state = area.state(x, y, z);
        if (!state.getFluidState().isEmpty()) {
            return '~';
        }
        if (state.is(TerrainsBlocks.GEYSER_VENT.get())) {
            return 'V';
        }
        if (state.is(TerrainsBlocks.SMOKE_VENT.get())) {
            return 'S';
        }
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) {
            return 'T';
        }
        if (state == GroundBlocks.TRAVERTINE || state.is(Blocks.CALCITE) || state.is(Blocks.WHITE_TERRACOTTA) || state.is(Blocks.DIORITE)) {
            return '#';
        }
        if (state == GroundBlocks.YELLOW_MAT || state.is(Blocks.YELLOW_TERRACOTTA) || state.is(Blocks.SMOOTH_SANDSTONE)) {
            return 'y';
        }
        if (state == GroundBlocks.GREEN_MAT) {
            return 'g';
        }
        if (state == GroundBlocks.ORANGE_MAT || state == GroundBlocks.BROWN_MAT || state.is(Blocks.ORANGE_TERRACOTTA) || state.is(Blocks.RED_TERRACOTTA) || state.is(Blocks.BROWN_TERRACOTTA)) {
            return 'o';
        }
        if (state.is(Blocks.MUD) || state.is(Blocks.PACKED_MUD) || state.is(Blocks.CLAY)) {
            return 'm';
        }
        if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL)) {
            return mesa.edge(noise, x, z) < 0 ? '"' : mesa.edge(noise, x, z) < 46 ? '\'' : ' ';
        }
        if (state.is(Blocks.COARSE_DIRT) || state.is(Blocks.DIRT) || state.is(Blocks.GRAVEL)) {
            return ':';
        }
        return mesa.edge(noise, x, z) < 60 ? '%' : '.';
    }
}

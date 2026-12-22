package com.mrlacar.terrains.tools;

import com.mrlacar.terrains.worldgen.MonumentDepth;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;

import java.util.Optional;
import java.util.function.Consumer;

final class MonumentMetrics {
    private static final int SITES = 8;
    private static final int RINGS = 14;
    private static final int STEP = 3;
    private static final int VANILLA_SITES = 3;
    private final LandformChecks checks = new LandformChecks();
    private final DoubleArrayList lowered = new DoubleArrayList();
    private final DoubleArrayList gapTypical = new DoubleArrayList();
    private final DoubleArrayList gapWorst = new DoubleArrayList();
    private final DoubleArrayList cutTypical = new DoubleArrayList();
    private final DoubleArrayList cutWorst = new DoubleArrayList();
    private final DoubleArrayList vanillaGapWorst = new DoubleArrayList();
    private final DoubleArrayList vanillaCutWorst = new DoubleArrayList();
    private int sites;
    private int reloadsKept;
    private int vanillaSites;
    private int vanillaKept;

    static String run(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        return new MonumentMetrics().measure(access, seeds, progress);
    }

    private String measure(RegistryAccess access, long[] seeds, Consumer<String> progress) {
        long start = System.nanoTime();
        ChunkGenerator ours = access.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).createWorldDimensions().overworld();
        ChunkGenerator vanilla = GeneratorProbe.vanillaDefault(access);
        LevelHeightAccessor heights = GeneratorProbe.overworldHeights(access);
        Structure monument = access.registryOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.OCEAN_MONUMENT);
        StructureSet set = access.registryOrThrow(Registries.STRUCTURE_SET).getOrThrow(BuiltinStructureSets.OCEAN_MONUMENTS);
        RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) set.placement();
        for (long seed : seeds) {
            GeneratorProbe probe = GeneratorProbe.create("Terrains", ours, access, seed, heights);
            survey(access, probe, monument, placement, seed, heights, false);
            progress.accept("seed " + seed + " done");
        }
        GeneratorProbe plain = GeneratorProbe.create("Vanilla", vanilla, access, seeds[0], heights);
        survey(access, plain, monument, placement, seeds[0], heights, true);
        checks.check(sites >= seeds.length * SITES / 2, "monuments found: %d", sites);
        checks.check(reloadsKept == sites, "monuments keep their height when a saved world reloads them: %d of %d", reloadsKept, sites);
        checks.check(vanillaSites > 0 && vanillaKept == vanillaSites, "other world types keep vanilla monuments at y 39: %d of %d", vanillaKept, vanillaSites);
        checks.check(LandformChecks.quantile(gapTypical, 0.5) <= 2 && LandformChecks.quantile(gapWorst, 0.5) <= 12,
                "monuments sit on the seabed (gap under the floor, typical and worst column per monument): %s, worst %s (vanilla height would leave worst %s)",
                LandformChecks.spread(gapTypical), LandformChecks.spread(gapWorst), LandformChecks.spread(vanillaGapWorst));
        checks.check(LandformChecks.quantile(cutTypical, 0.5) <= 2 && LandformChecks.quantile(cutWorst, 0.5) <= 12,
                "little seabed cut away (seabed above the floor, typical and worst column per monument): %s, worst %s (vanilla height would cut worst %s)",
                LandformChecks.spread(cutTypical), LandformChecks.spread(cutWorst), LandformChecks.spread(vanillaCutWorst));
        checks.info("monuments lowered below y 39 by %s blocks", LandformChecks.spread(lowered));
        return checks.report("Terrains monument check", start);
    }

    private void survey(RegistryAccess access, GeneratorProbe probe, Structure monument, RandomSpreadStructurePlacement placement, long seed, LevelHeightAccessor heights, boolean plain) {
        NoiseBasedChunkGenerator generator = probe.generator();
        RandomState random = probe.random();
        int wanted = plain ? VANILLA_SITES : SITES;
        int found = 0;
        for (int ring = 0; ring <= RINGS && found < wanted; ring++) {
            for (int rx = -ring; rx <= ring && found < wanted; rx++) {
                for (int rz = -ring; rz <= ring && found < wanted; rz++) {
                    if (Math.max(Math.abs(rx), Math.abs(rz)) != ring) {
                        continue;
                    }
                    ChunkPos chunk = placement.getPotentialStructureChunk(seed, rx * placement.spacing(), rz * placement.spacing());
                    Structure.GenerationContext context = new Structure.GenerationContext(access, generator, generator.getBiomeSource(), random, null, seed, chunk, heights,
                            biome -> monument.biomes().contains(biome));
                    Optional<Structure.GenerationStub> stub = monument.findValidGenerationPoint(context);
                    if (stub.isEmpty()) {
                        continue;
                    }
                    PiecesContainer pieces = stub.get().getPiecesBuilder().build();
                    if (pieces.isEmpty()) {
                        continue;
                    }
                    found++;
                    BoundingBox box = pieces.pieces().get(0).getBoundingBox();
                    int base = box.minY();
                    int again = OceanMonumentStructure.regeneratePiecesAfterLoad(chunk, seed, pieces).pieces().get(0).getBoundingBox().minY();
                    if (plain) {
                        vanillaSites++;
                        vanillaKept += base == MonumentDepth.VANILLA_Y && again == base ? 1 : 0;
                        continue;
                    }
                    sites++;
                    reloadsKept += again == base ? 1 : 0;
                    lowered.add(MonumentDepth.VANILLA_Y - base);
                    DoubleArrayList gaps = new DoubleArrayList();
                    DoubleArrayList cuts = new DoubleArrayList();
                    int vanillaGap = 0;
                    int vanillaCut = 0;
                    for (int x = box.minX(); x <= box.maxX(); x += STEP) {
                        for (int z = box.minZ(); z <= box.maxZ(); z += STEP) {
                            int floor = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heights, random);
                            gaps.add(Math.max(0, base - floor));
                            cuts.add(Math.max(0, floor - base));
                            vanillaGap = Math.max(vanillaGap, MonumentDepth.VANILLA_Y - floor);
                            vanillaCut = Math.max(vanillaCut, floor - MonumentDepth.VANILLA_Y);
                        }
                    }
                    gapTypical.add(LandformChecks.quantile(gaps, 0.5));
                    gapWorst.add(LandformChecks.quantile(gaps, 1));
                    cutTypical.add(LandformChecks.quantile(cuts, 0.5));
                    cutWorst.add(LandformChecks.quantile(cuts, 1));
                    vanillaGapWorst.add(Math.max(0, vanillaGap));
                    vanillaCutWorst.add(Math.max(0, vanillaCut));
                    checks.detail("seed %d: monument at (%d, %d): floor y %d (reload %d); seabed gap under it %s, seabed cut %s", seed, box.minX() + MonumentDepth.REACH,
                            box.minZ() + MonumentDepth.REACH, base, again, LandformChecks.spread(gaps), LandformChecks.spread(cuts));
                }
            }
        }
    }
}

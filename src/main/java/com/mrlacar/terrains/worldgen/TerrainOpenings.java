package com.mrlacar.terrains.worldgen;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.mixin.CanyonWorldCarverInvoker;
import com.mrlacar.terrains.mixin.CarvingMaskAccessor;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.carver.CanyonCarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CanyonWorldCarver;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import org.apache.commons.lang3.mutable.MutableBoolean;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Phase 3: the holes that vanilla adds after the terrain itself, on the Terrains Default only.
 *
 * <ul>
 *   <li><b>Old-style caves</b> (vanilla's {@code cave} and {@code cave_extra_underground} carvers): on flat land three
 *   in four cave systems keep a roof of {@value #CAVE_ROOF} blocks of ground, so about a quarter of vanilla's
 *   openings remain. The roof thins out where flat land turns into hills; hills and mountains keep vanilla's caves.
 *   Below the roof every tunnel is carved exactly as in vanilla.</li>
 *   <li><b>Canyons</b> (vanilla's {@code canyon} carver): a canyon that would cut the ground keeps doing so with
 *   chance {@value #CANYON_KEEP_FLAT} on flat land and {@value #CANYON_KEEP_ELSEWHERE} elsewhere. The others are moved
 *   down whole, shape unchanged, under at least {@value #CANYON_ROOF} blocks of ground, so there are as many canyons
 *   underground as in vanilla.</li>
 *   <li><b>Surface lava lakes</b> ({@code minecraft:lake_lava_surface}): none on flat land, half of them where the land
 *   is not flat at all, in between on the slopes from one to the other. Lava lakes underground are vanilla's.</li>
 * </ul>
 *
 * <p>"Flat land" is the terrain's own flatness ({@code terrains:overworld/flatness}: 1 on fully flat land, 0 on hills,
 * mountains and the sea). Every choice is fixed by the world seed and the position, so a world generates the same
 * however its chunks are loaded. Nothing changes for other world presets or dimensions, for other mods' carvers and
 * features, or for anything later generation steps place.
 *
 * <p>Hooks: {@code CarvingContextMixin} attaches a {@link Session} to each chunk's carving when the chunk generator
 * runs on the Terrains noise settings; {@code ConfiguredWorldCarverMixin} hands vanilla's cave and canyon carvers to
 * it; {@code PlacedFeatureMixin} filters the surface lava lake.
 */
public final class TerrainOpenings {
    /** Share of cave systems on fully flat land that keep a roof; the others are vanilla's. */
    public static final float CAVE_ROOFED_SHARE = 0.75f;
    /** Blocks of ground kept over roofed caves on flat land. */
    public static final int CAVE_ROOF = 8;
    /** Rise in flatness over which a roofed cave's roof grows from nothing to full, at the edge of flat land. */
    public static final float CAVE_ROOF_RAMP = 0.1f;

    /** Share of ground-cutting canyons that stay as they are, on fully flat land. */
    public static final float CANYON_KEEP_FLAT = 0.25f;
    /** Share of ground-cutting canyons that stay as they are, where the land is not flat (hills, mountains, sea floor). */
    public static final float CANYON_KEEP_ELSEWHERE = 0.5f;
    /** A canyon cuts the ground when less than this many blocks of ground would remain over it anywhere. */
    public static final int CANYON_CUT_MARGIN = 3;
    /** Blocks of ground left over canyons that are moved down. */
    public static final int CANYON_ROOF = 8;
    /** Moved canyons are centred no lower than this unless the ground forces them deeper (vanilla's lowest centre). */
    public static final int CANYON_LOWEST = 10;
    /** Deepest a canyon is moved down. */
    public static final int CANYON_MAX_DROP = 96;
    /** Carving steps per stretch of canyon tested against the ground (about 4 blocks of its length). */
    private static final int WINDOW_STEPS = 4;
    /** Plans kept per world before the cache starts over (they are cheap to redo; about 100 bytes each). */
    private static final int MAX_PLANS = 65_536;

    /** Share of surface lava lakes kept where the land is not flat at all (hills, mountains). */
    public static final float LAVA_LAKE_KEEP = 0.5f;
    /** Flatness from which no surface lava lakes are kept (flat land starts at about 0.84, the flat erosion band). */
    public static final float LAVA_LAKE_NONE_FROM = 0.8f;

    public static final ResourceKey<PlacedFeature> LAKE_LAVA_SURFACE = ResourceKey.create(Registries.PLACED_FEATURE,
            ResourceLocation.withDefaultNamespace("lake_lava_surface"));
    private static final ResourceKey<DensityFunction> FLATNESS = ResourceKey.create(Registries.DENSITY_FUNCTION,
            Terrains.id("overworld/flatness"));
    private static final ResourceKey<DensityFunction> TERRAINS_GROUND = ResourceKey.create(Registries.DENSITY_FUNCTION,
            Terrains.id("overworld/sloped_cheese"));
    private static final ResourceKey<DensityFunction> VANILLA_GROUND = ResourceKey.create(Registries.DENSITY_FUNCTION,
            ResourceLocation.withDefaultNamespace("overworld/sloped_cheese"));

    private static final int NO_GROUND = Integer.MIN_VALUE;
    private static final Object WORLD_LOCK = new Object();

    private TerrainOpenings() {
    }

    // ----------------------------------------------------------------------------------------------------------
    // Entry points of the hooks

    /** The carving session of one chunk, or null when the chunk generator is not the Terrains Default's. */
    @Nullable
    public static Session session(NoiseBasedChunkGenerator generator, RegistryAccess access, RandomState random) {
        return TerrainsWorldgen.isTerrainsGenerator(generator) ? new Session(world(generator, access, random)) : null;
    }

    /** The state of one world (one random state), made on first use. Works for any noise generator (tools use it). */
    public static World world(NoiseBasedChunkGenerator generator, RegistryAccess access, RandomState random) {
        TerrainsRandomState holder = (TerrainsRandomState) (Object) random;
        if (holder.terrains$openings() instanceof World world) {
            return world;
        }
        synchronized (WORLD_LOCK) {
            if (holder.terrains$openings() instanceof World world) {
                return world;
            }
            World world = new World(TerrainsWorldgen.isTerrainsGenerator(generator), access, random);
            holder.terrains$setOpenings(world);
            return world;
        }
    }

    /**
     * Places {@code placed} like vanilla's {@code PlacedFeature.placeWithBiomeCheck} when it is the surface lava lake,
     * skipping the positions {@link World#keepSurfaceLavaLake} rejects; returns null for every other feature, which
     * vanilla then places as usual. The caller has checked that the generator is the Terrains Default's.
     */
    @Nullable
    public static Boolean placeSurfaceLavaLake(PlacedFeature placed, WorldGenLevel level, NoiseBasedChunkGenerator generator,
                                               RandomSource random, BlockPos origin) {
        if (placed.feature().value().feature() != Feature.LAKE) {
            return null;
        }
        World world = world(generator, level.registryAccess(), level.getLevel().getChunkSource().randomState());
        if (placed != world.surfaceLavaLake) {
            return null;
        }
        PlacementContext context = new PlacementContext(level, generator, Optional.of(placed));
        Stream<BlockPos> positions = Stream.of(origin);
        for (PlacementModifier modifier : placed.placement()) {
            positions = positions.flatMap(position -> modifier.getPositions(context, random, position));
        }
        ConfiguredFeature<?, ?> feature = placed.feature().value();
        MutableBoolean any = new MutableBoolean();
        positions.forEach(position -> {
            // The filter draws from its own seeded random, so kept lakes come out exactly as vanilla's.
            if (world.keepSurfaceLavaLake(position) && feature.place(level, generator, random, position)) {
                any.setTrue();
            }
        });
        return any.booleanValue();
    }

    // ----------------------------------------------------------------------------------------------------------
    // Per world

    /** Per world: the functions and caches behind the choices. Safe to use from several threads. */
    public static final class World {
        /** Terrain flatness, wired to this world's noises; null for generators other than the Terrains Default. */
        @Nullable
        private final DensityFunction flatness;
        /** Terrain body without caves (above 0: solid ground), wired to this world's noises. */
        private final DensityFunction ground;
        private final PositionalRandomFactory caveRandom;
        private final PositionalRandomFactory canyonRandom;
        private final PositionalRandomFactory lakeRandom;
        @Nullable
        private final PlacedFeature surfaceLavaLake;
        @Nullable
        private final Registry<ConfiguredWorldCarver<?>> carvers;
        private final Map<CanyonKey, CanyonPlan> canyons = new ConcurrentHashMap<>();
        private final AtomicLong plansMade = new AtomicLong();
        private final AtomicLong planNanos = new AtomicLong();

        private World(boolean terrains, RegistryAccess access, RandomState random) {
            Registry<DensityFunction> functions = access.registry(Registries.DENSITY_FUNCTION).orElse(null);
            this.flatness = terrains ? wired(functions, FLATNESS, random) : null;
            if (terrains && flatness == null) {
                Terrains.LOGGER.warn("[Terrains] {} is missing: flat land will get vanilla's caves, canyons and lava lakes", FLATNESS.location());
            }
            DensityFunction ground = wired(functions, terrains ? TERRAINS_GROUND : VANILLA_GROUND, random);
            this.ground = ground != null ? ground : random.router().finalDensity();
            this.caveRandom = random.getOrCreateRandomFactory(Terrains.id("old_caves"));
            this.canyonRandom = random.getOrCreateRandomFactory(Terrains.id("canyons"));
            this.lakeRandom = random.getOrCreateRandomFactory(Terrains.id("surface_lava_lakes"));
            this.surfaceLavaLake = access.registry(Registries.PLACED_FEATURE).map(registry -> registry.get(LAKE_LAVA_SURFACE)).orElse(null);
            this.carvers = access.registry(Registries.CONFIGURED_CARVER).orElse(null);
        }

        /** A registered density function wired to the world's noises the way its random state wires the noise router. */
        @Nullable
        private static DensityFunction wired(@Nullable Registry<DensityFunction> functions, ResourceKey<DensityFunction> key, RandomState random) {
            DensityFunction function = functions == null ? null : functions.get(key);
            if (function == null) {
                return null;
            }
            PositionalRandomFactory positional = ((TerrainsRandomState) (Object) random).terrains$random();
            return function.mapAll(new DensityFunction.Visitor() {
                @Override
                public DensityFunction apply(DensityFunction f) {
                    return f instanceof BlendedNoise blended ? blended.withNewRandom(positional.fromHashOf(ResourceLocation.withDefaultNamespace("terrain"))) : f;
                }

                @Override
                public DensityFunction.NoiseHolder visitNoise(DensityFunction.NoiseHolder holder) {
                    return holder.noiseData().unwrapKey()
                            .map(noise -> new DensityFunction.NoiseHolder(holder.noiseData(), random.getOrCreateNoise(noise)))
                            .orElse(holder);
                }
            });
        }

        /** Flatness of the land at a column: 1 fully flat, 0 hills, mountains and sea. */
        public float flatness(int x, int z) {
            return flatness == null ? 0 : (float) Mth.clamp(flatness.compute(new DensityFunction.SinglePointContext(x, 0, z)), 0, 1);
        }

        /** Whether the terrain body (caves left out) is solid at a block. */
        boolean solid(double x, int y, double z) {
            return ground.compute(new DensityFunction.SinglePointContext(Mth.floor(x), y, Mth.floor(z))) > 0;
        }

        /** Number that tells one configured carver from another, the same in every run. */
        public int salt(ConfiguredWorldCarver<?> carver) {
            if (carvers != null) {
                Optional<ResourceKey<ConfiguredWorldCarver<?>>> key = carvers.getResourceKey(carver);
                if (key.isPresent()) {
                    return key.get().location().hashCode();
                }
            }
            return 31 * BuiltInRegistries.CARVER.getId(carver.worldCarver()) + Float.floatToIntBits(carver.config().probability);
        }

        /**
         * Whether a surface lava lake may be placed here: never on flat land (flatness {@value #LAVA_LAKE_NONE_FROM} and up),
         * half of the time where the land is not flat at all, in between on the slopes from one to the other.
         */
        public boolean keepSurfaceLavaLake(BlockPos position) {
            float keep = LAVA_LAKE_KEEP * Math.max(0, 1 - flatness(position.getX(), position.getZ()) / LAVA_LAKE_NONE_FROM);
            return keep > 0 && lakeRandom.at(position.getX(), 0, position.getZ()).nextFloat() < keep;
        }

        /** Where a canyon is carved (cached per canyon; the same answer for every chunk it reaches). */
        public CanyonPlan plan(Canyon canyon, CanyonCarverConfiguration config, WorldGenerationContext context, ChunkPos start, int salt) {
            CanyonKey key = new CanyonKey(start.toLong(), salt);
            CanyonPlan plan = canyons.get(key);
            if (plan == null) {
                long begin = System.nanoTime();
                plan = decide(canyon, config, context.getGenDepth(), start, salt);
                planNanos.addAndGet(System.nanoTime() - begin);
                plansMade.incrementAndGet();
                if (canyons.size() >= MAX_PLANS) {
                    canyons.clear();
                }
                CanyonPlan raced = canyons.putIfAbsent(key, plan);
                if (raced != null) {
                    plan = raced;
                }
            }
            return plan;
        }

        private CanyonPlan decide(Canyon canyon, CanyonCarverConfiguration config, int genDepth, ChunkPos start, int salt) {
            List<Window> windows = windows(path(canyon, config, genDepth));
            float cutFlatness = -1;
            for (Window window : windows) {
                if (!covered(window, 0, CANYON_CUT_MARGIN)) {
                    cutFlatness = Math.max(cutFlatness, flatness(Mth.floor(window.x()), Mth.floor(window.z())));
                }
            }
            if (cutFlatness < 0) {
                return new CanyonPlan(canyon.y(), Outcome.UNDERGROUND, 0, 0);
            }
            RandomSource dice = canyonRandom.at(start.x, salt, start.z);
            if (dice.nextFloat() < Mth.lerp(cutFlatness, CANYON_KEEP_ELSEWHERE, CANYON_KEEP_FLAT)) {
                return new CanyonPlan(canyon.y(), Outcome.KEPT, cutFlatness, 0);
            }
            int highest = canyon.y() - lowestDrop(windows);
            int lowest = Math.min(CANYON_LOWEST, highest);
            int y = lowest + dice.nextInt(highest - lowest + 1);
            return new CanyonPlan(y, Outcome.MOVED, cutFlatness, canyon.y() - y);
        }

        /** Smallest drop that leaves {@link #CANYON_ROOF} blocks of ground over every stretch (2-block steps). */
        private int lowestDrop(List<Window> windows) {
            if (!allCovered(windows, CANYON_MAX_DROP)) {
                return CANYON_MAX_DROP;
            }
            int low = 0;
            int high = CANYON_MAX_DROP;
            while (high - low > 2) {
                int middle = (low + high) >>> 1;
                if (allCovered(windows, middle)) {
                    high = middle;
                } else {
                    low = middle;
                }
            }
            return high;
        }

        private boolean allCovered(List<Window> windows, int drop) {
            for (Window window : windows) {
                if (!covered(window, drop, CANYON_ROOF)) {
                    return false;
                }
            }
            return true;
        }

        /** Whether {@code roof} blocks of ground lie over a stretch of canyon moved down by {@code drop}: middle and both sides. */
        private boolean covered(Window window, int drop, int roof) {
            int y = window.top() - drop + roof;
            double side = 0.75 * window.radius();
            double sideX = -Mth.sin(window.yaw()) * side;
            double sideZ = Mth.cos(window.yaw()) * side;
            return solid(window.x(), y, window.z()) && solid(window.x() + sideX, y, window.z() + sideZ)
                    && solid(window.x() - sideX, y, window.z() - sideZ);
        }

        /** For the tools: middles of the stretches of a canyon, moved down by {@code drop}, that cut the ground. */
        public List<BlockPos> cuts(Canyon canyon, CanyonCarverConfiguration config, int genDepth, int drop) {
            List<BlockPos> cuts = new ArrayList<>();
            for (Window window : windows(path(canyon, config, genDepth))) {
                if (!covered(window, drop, CANYON_CUT_MARGIN)) {
                    cuts.add(BlockPos.containing(window.x(), window.top() - drop, window.z()));
                }
            }
            return cuts;
        }

        /** For the tools: highest block from {@code fromY} down to {@code toY} where the cave-free terrain is solid, or {@code toY - 1}. */
        public int groundTop(int x, int z, int fromY, int toY) {
            for (int y = fromY; y >= toY; y--) {
                if (solid(x, y, z)) {
                    return y;
                }
            }
            return toY - 1;
        }

        /** For the tools: whether the surface lava lake was found in the registry (the filter has something to act on). */
        public boolean filtersSurfaceLavaLake() {
            return surfaceLavaLake != null;
        }

        /** For the tools: canyon plans made so far and the time they took. */
        public long plansMade() {
            return plansMade.get();
        }

        public long planNanos() {
            return planNanos.get();
        }
    }

    private record CanyonKey(long start, int salt) {
    }

    /** What happens to a canyon. */
    public enum Outcome {
        /** Never comes near the ground: vanilla's. */
        UNDERGROUND,
        /** Cuts the ground and is kept as it is. */
        KEPT,
        /** Would cut the ground; moved down. */
        MOVED
    }

    /**
     * @param y            height of the canyon's start, where it is carved
     * @param cutFlatness  highest flatness where it would cut the ground (0 if it does not)
     * @param drop         how far it was moved down
     */
    public record CanyonPlan(int y, Outcome outcome, float cutFlatness, int drop) {
    }

    /** The draws of vanilla's {@code CanyonWorldCarver.carve}, in its order. */
    public record Canyon(double x, int y, double z, float yaw, float pitch, double yScale, float thickness, int length, long seed) {
        public static Canyon draw(CanyonWorldCarver carver, CanyonCarverConfiguration config, WorldGenerationContext context,
                                  RandomSource random, ChunkPos start) {
            int range = (carver.getRange() * 2 - 1) * 16;
            double x = start.getBlockX(random.nextInt(16));
            int y = config.y.sample(random, context);
            double z = start.getBlockZ(random.nextInt(16));
            float yaw = random.nextFloat() * (float) (Math.PI * 2);
            float pitch = config.verticalRotation.sample(random);
            double yScale = config.yScale.sample(random);
            float thickness = config.shape.thickness.sample(random);
            int length = (int) (range * config.shape.distanceFactor.sample(random));
            long seed = random.nextLong();
            return new Canyon(x, y, z, yaw, pitch, yScale, thickness, length, seed);
        }
    }

    /** One carving step of a canyon: where it is, the top block it carves, its half-width and heading. */
    private record Step(double x, double z, int top, double radius, float yaw) {
    }

    /** A few carving steps tested together: middle position, highest top, widest half-width. */
    private record Window(double x, double z, int top, double radius, float yaw) {
    }

    /**
     * The carving steps of a canyon, replaying the draws of vanilla's {@code CanyonWorldCarver.doCarve} (width factors
     * first, then per step) without carving anything. The path does not depend on the canyon's height, so moving the
     * canyon down only lowers every top.
     */
    private static List<Step> path(Canyon canyon, CanyonCarverConfiguration config, int genDepth) {
        RandomSource random = RandomSource.create(canyon.seed());
        for (int j = 0; j < genDepth; j++) {
            if (j == 0 || random.nextInt(config.shape.widthSmoothness) == 0) {
                random.nextFloat();
                random.nextFloat();
            }
        }
        List<Step> steps = new ArrayList<>(canyon.length());
        double x = canyon.x();
        double y = canyon.y();
        double z = canyon.z();
        float yaw = canyon.yaw();
        float pitch = canyon.pitch();
        float thickness = canyon.thickness();
        int length = canyon.length();
        float yawChange = 0.0F;
        float pitchChange = 0.0F;
        for (int step = 0; step < length; step++) {
            double horizontal = 1.5 + Mth.sin(step * (float) Math.PI / length) * thickness;
            double vertical = horizontal * canyon.yScale();
            horizontal *= config.shape.horizontalRadiusFactor.sample(random);
            vertical = verticalRadius(config, random, vertical, length, step);
            float cosPitch = Mth.cos(pitch);
            float sinPitch = Mth.sin(pitch);
            x += Mth.cos(yaw) * cosPitch;
            y += sinPitch;
            z += Mth.sin(yaw) * cosPitch;
            pitch *= 0.7F;
            pitch += pitchChange * 0.05F;
            yaw += yawChange * 0.05F;
            pitchChange *= 0.8F;
            yawChange *= 0.5F;
            pitchChange += (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 2.0F;
            yawChange += (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 4.0F;
            if (random.nextInt(4) != 0) {
                steps.add(new Step(x, z, Mth.floor(y + vertical) + 1, horizontal, yaw));
            }
        }
        return steps;
    }

    private static double verticalRadius(CanyonCarverConfiguration config, RandomSource random, double radius, float length, float step) {
        float centre = 1.0F - Mth.abs(0.5F - step / length) * 2.0F;
        float factor = config.shape.verticalRadiusDefaultFactor + config.shape.verticalRadiusCenterFactor * centre;
        return factor * radius * Mth.randomBetween(random, 0.75F, 1.0F);
    }

    private static List<Window> windows(List<Step> steps) {
        List<Window> windows = new ArrayList<>(steps.size() / WINDOW_STEPS + 1);
        for (int from = 0; from < steps.size(); from += WINDOW_STEPS) {
            int to = Math.min(steps.size(), from + WINDOW_STEPS);
            Step middle = steps.get((from + to - 1) / 2);
            int top = Integer.MIN_VALUE;
            double radius = 0;
            for (int i = from; i < to; i++) {
                top = Math.max(top, steps.get(i).top());
                radius = Math.max(radius, steps.get(i).radius());
            }
            windows.add(new Window(middle.x(), middle.z(), top, radius, middle.yaw()));
        }
        return windows;
    }

    /** Roof kept over a roofed cave system drawn {@code dice} (below {@link #CAVE_ROOFED_SHARE}) where the land has this flatness. */
    public static int caveRoof(float flatness, float dice) {
        float t = (CAVE_ROOFED_SHARE * flatness - dice) / (CAVE_ROOFED_SHARE * CAVE_ROOF_RAMP);
        return Math.round(CAVE_ROOF * Mth.clamp(t, 0, 1));
    }

    // ----------------------------------------------------------------------------------------------------------
    // Per chunk

    /**
     * Carving of one chunk on the Terrains Default (one per carving context). Used by one thread at a time, like the
     * carving context itself.
     */
    public static final class Session {
        private final World world;
        private boolean vanillaDecisions;
        @Nullable
        private ChunkAccess chunk;
        /** Highest solid block of each column before any carver ran, index {@code z * 16 + x}. */
        private final int[] ground = new int[256];
        /** Flatness at the chunk's four corners, read when first needed. */
        @Nullable
        private float[] corners;

        private Session(World world) {
            this.world = world;
        }

        /**
         * For the tools: carve everything as vanilla would (no roofs, every canyon where vanilla puts it) while still
         * going through these hooks, to show they reproduce vanilla exactly.
         */
        public void useVanillaDecisions() {
            this.vanillaDecisions = true;
        }

        /**
         * Carves for vanilla's {@code ConfiguredWorldCarver.carve} when the carver is vanilla's cave or canyon carver;
         * returns false (vanilla carves) for any other carver.
         */
        public boolean carve(ConfiguredWorldCarver<?> carver, CarvingContext context, ChunkAccess chunk,
                             Function<BlockPos, Holder<Biome>> biomes, RandomSource random, Aquifer aquifer, ChunkPos start,
                             CarvingMask mask) {
            if (SharedConstants.debugVoidTerrain(chunk.getPos())) {
                return false;
            }
            if (this.chunk != chunk) {
                readGround(chunk);
            }
            WorldCarver<?> type = carver.worldCarver();
            if (type == WorldCarver.CAVE) {
                return cave(carver, context, chunk, biomes, random, aquifer, start, mask);
            }
            if (type == WorldCarver.CANYON && type instanceof CanyonWorldCarver canyonCarver
                    && carver.config() instanceof CanyonCarverConfiguration config) {
                return canyon(canyonCarver, config, world.salt(carver), context, chunk, biomes, random, aquifer, start, mask);
            }
            return false;
        }

        /** Read once per chunk, before the first carver runs: carvers lower the heightmaps as they go. */
        private void readGround(ChunkAccess chunk) {
            this.chunk = chunk;
            this.corners = null;
            int minY = chunk.getMinBuildHeight();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int top = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                    ground[z << 4 | x] = top < minY ? NO_GROUND : top;
                }
            }
        }

        private boolean cave(ConfiguredWorldCarver<?> carver, CarvingContext context, ChunkAccess chunk,
                             Function<BlockPos, Holder<Biome>> biomes, RandomSource random, Aquifer aquifer, ChunkPos start,
                             CarvingMask mask) {
            if (vanillaDecisions) {
                return false;
            }
            float dice = world.caveRandom.at(start.x, world.salt(carver), start.z).nextFloat();
            if (dice >= CAVE_ROOFED_SHARE) {
                return false;
            }
            int[] ceilings = ceilings(chunk, dice);
            if (ceilings == null) {
                return false;
            }
            CarvingMask.Mask previous = ((CarvingMaskAccessor) mask).terrains$additionalMask();
            // Positions the mask reports as taken are skipped without being marked, so other carvers can still use them.
            mask.setAdditionalMask((x, y, z) -> y > ceilings[(z & 15) << 4 | (x & 15)] || previous.test(x, y, z));
            try {
                carveAsVanilla(carver, context, chunk, biomes, random, aquifer, start, mask);
            } finally {
                mask.setAdditionalMask(previous);
            }
            return true;
        }

        /** Highest block a roofed cave may carve in each column, or null if no column of this chunk needs a roof. */
        @Nullable
        private int[] ceilings(ChunkAccess chunk, float dice) {
            if (corners == null) {
                int x0 = chunk.getPos().getMinBlockX();
                int z0 = chunk.getPos().getMinBlockZ();
                corners = new float[]{world.flatness(x0, z0), world.flatness(x0 + 16, z0), world.flatness(x0, z0 + 16),
                        world.flatness(x0 + 16, z0 + 16)};
            }
            float most = Math.max(Math.max(corners[0], corners[1]), Math.max(corners[2], corners[3]));
            if (caveRoof(most, dice) == 0) {
                return null;
            }
            int[] ceilings = new int[256];
            boolean any = false;
            for (int z = 0; z < 16; z++) {
                float tz = (z + 0.5f) / 16;
                for (int x = 0; x < 16; x++) {
                    float tx = (x + 0.5f) / 16;
                    float flatness = Mth.lerp(tz, Mth.lerp(tx, corners[0], corners[1]), Mth.lerp(tx, corners[2], corners[3]));
                    int roof = caveRoof(flatness, dice);
                    int index = z << 4 | x;
                    if (roof > 0 && ground[index] != NO_GROUND) {
                        ceilings[index] = ground[index] - roof;
                        any = true;
                    } else {
                        ceilings[index] = Integer.MAX_VALUE;
                    }
                }
            }
            return any ? ceilings : null;
        }

        private boolean canyon(CanyonWorldCarver carver, CanyonCarverConfiguration config, int salt, CarvingContext context,
                               ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes, RandomSource random, Aquifer aquifer,
                               ChunkPos start, CarvingMask mask) {
            Canyon canyon = Canyon.draw(carver, config, context, random, start);
            int y = vanillaDecisions ? canyon.y() : world.plan(canyon, config, context, start, salt).y();
            ((CanyonWorldCarverInvoker) carver).terrains$doCarve(context, config, chunk, biomes, canyon.seed(), aquifer, canyon.x(), y,
                    canyon.z(), canyon.thickness(), canyon.yaw(), canyon.pitch(), 0, canyon.length(), canyon.yScale(), mask);
            return true;
        }
    }

    /** Vanilla's carving of one configured carver, without going through the hooks again. */
    public static <C extends CarverConfiguration> boolean carveAsVanilla(ConfiguredWorldCarver<C> carver, CarvingContext context,
                                                                         ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
                                                                         RandomSource random, Aquifer aquifer, ChunkPos start,
                                                                         CarvingMask mask) {
        return carver.worldCarver().carve(context, carver.config(), chunk, biomes, random, aquifer, start, mask);
    }
}

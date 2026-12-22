package com.mrlacar.terrains.worldgen;

import com.mrlacar.terrains.Terrains;
import com.mrlacar.terrains.mixin.CanyonWorldCarverInvoker;
import com.mrlacar.terrains.mixin.CarvingMaskAccessor;
import com.mrlacar.terrains.worldgen.caves.CaveCaverns;
import com.mrlacar.terrains.worldgen.caves.CaveShape;
import com.mrlacar.terrains.worldgen.caves.CaveZones;
import com.mrlacar.terrains.worldgen.caves.OasisWells;
import com.mrlacar.terrains.worldgen.desert.DesertField;
import com.mrlacar.terrains.worldgen.caves.ZoneCaveCarver;
import com.mrlacar.terrains.worldgen.glacier.GlacierField;
import com.mrlacar.terrains.worldgen.crater.CraterField;
import com.mrlacar.terrains.worldgen.crater.CraterImpact;
import com.mrlacar.terrains.worldgen.crater.CraterPools;
import com.mrlacar.terrains.worldgen.glacier.GlacierLakes;
import com.mrlacar.terrains.worldgen.karst.KarstField;
import com.mrlacar.terrains.worldgen.karst.KarstPits;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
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
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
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
import net.minecraft.world.level.levelgen.carver.CaveCarverConfiguration;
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

public final class TerrainOpenings {
    public static final float CAVE_ROOFED_SHARE = 0.75f;
    public static final int CAVE_ROOF = 8;
    public static final float CAVE_ROOF_RAMP = 0.1f;

    public static final float CANYON_KEEP_FLAT = 0.25f;
    public static final float CANYON_KEEP_ELSEWHERE = 0.5f;
    public static final int CANYON_CUT_MARGIN = 3;
    public static final int CANYON_ROOF = 8;
    public static final int CANYON_LOWEST = 10;
    public static final int CANYON_MAX_DROP = 96;
    public static final float CANYON_TALL_SHARE = 0.3f;
    public static final float CANYON_DEEP_SHARE = 0.1f;
    public static final float CANYON_TALL_MIN = 1.5f;
    public static final float CANYON_TALL_MAX = 2.0f;
    public static final int CANYON_DEEP_BOTTOM_LOW = -40;
    public static final int CANYON_DEEP_BOTTOM_HIGH = -10;
    public static final int CANYON_DEEP_HEIGHT_MIN = 80;
    public static final int CANYON_DEEP_HEIGHT_MAX = 110;
    public static final int CANYON_DEEP_SHRUNK_MIN = 40;
    public static final float CANYON_DEEP_THICKNESS = 3.0f;
    public static final int CANYON_FLOOR = -50;
    private static final int WINDOW_STEPS = 4;
    private static final int MAX_PLANS = 65_536;
    private static final int RECENT_COLUMNS = 256;

    public static final float LAVA_LAKE_KEEP = 0.5f;
    public static final float LAVA_LAKE_NONE_FROM = 0.8f;

    public static final ResourceKey<PlacedFeature> LAKE_LAVA_SURFACE = ResourceKey.create(Registries.PLACED_FEATURE,
            ResourceLocation.withDefaultNamespace("lake_lava_surface"));
    private static final ResourceKey<DensityFunction> FLATNESS = ResourceKey.create(Registries.DENSITY_FUNCTION,
            Terrains.id("overworld/flatness"));
    private static final ResourceKey<DensityFunction> TERRAINS_GROUND = ResourceKey.create(Registries.DENSITY_FUNCTION,
            Terrains.id("overworld/sloped_cheese"));
    private static final ResourceKey<DensityFunction> VANILLA_GROUND = ResourceKey.create(Registries.DENSITY_FUNCTION,
            ResourceLocation.withDefaultNamespace("overworld/sloped_cheese"));
    private static final ResourceKey<DensityFunction> CAVE_COLUMN = ResourceKey.create(Registries.DENSITY_FUNCTION,
            Terrains.id("overworld/caves/column"));
    private static final ResourceKey<DensityFunction> DEPTH = ResourceKey.create(Registries.DENSITY_FUNCTION,
            Terrains.id("overworld/depth"));

    private static final int NO_GROUND = ZoneCaveCarver.NO_GROUND;
    private static final Object WORLD_LOCK = new Object();

    private TerrainOpenings() {
    }

    @Nullable
    public static Session session(NoiseBasedChunkGenerator generator, RegistryAccess access, RandomState random) {
        return TerrainsWorldgen.isTerrainsGenerator(generator) ? new Session(world(generator, access, random)) : null;
    }

    public static World world(NoiseBasedChunkGenerator generator, RegistryAccess access, RandomState random) {
        TerrainsRandomState holder = (TerrainsRandomState) (Object) random;
        if (holder.terrains$openings() instanceof World world) {
            return world;
        }
        synchronized (WORLD_LOCK) {
            if (holder.terrains$openings() instanceof World world) {
                return world;
            }
            World world = new World(TerrainsWorldgen.isTerrainsGenerator(generator), generator.getBiomeSource(), access, random);
            holder.terrains$setOpenings(world);
            return world;
        }
    }

    @Nullable
    public static Boolean placeSurfaceLavaLake(PlacedFeature placed, WorldGenLevel level, NoiseBasedChunkGenerator generator,
                                               RandomSource random, BlockPos origin) {
        if (placed.feature().value().feature() != Feature.LAKE) {
            return null;
        }
        World world = world(generator, level.registryAccess(), RandomStateSource.of(level));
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
            if (world.keepSurfaceLavaLake(position) && feature.place(level, generator, random, position)) {
                any.setTrue();
            }
        });
        return any.booleanValue();
    }

    public static final class World {
        @Nullable
        private final DensityFunction flatness;
        private final DensityFunction ground;
        private final int slots;
        private final ThreadLocal<ColumnMemo.Column[]> recent = ThreadLocal.withInitial(() -> new ColumnMemo.Column[RECENT_COLUMNS]);
        private final PositionalRandomFactory caveRandom;
        private final PositionalRandomFactory canyonRandom;
        private final PositionalRandomFactory sizeRandom;
        private final PositionalRandomFactory lakeRandom;
        @Nullable
        private final PlacedFeature surfaceLavaLake;
        @Nullable
        private final Registry<ConfiguredWorldCarver<?>> carvers;
        @Nullable
        private final CaveZones caves;
        @Nullable
        private final CaveCaverns caverns;
        @Nullable
        private final KarstField karst;
        @Nullable
        private final GlacierField glaciers;
        @Nullable
        private final CraterField craters;
        private final Map<CanyonKey, CanyonPlan> canyons = new ConcurrentHashMap<>();
        private final AtomicLong plansMade = new AtomicLong();
        private final AtomicLong planNanos = new AtomicLong();

        private World(boolean terrains, BiomeSource biomeSource, RegistryAccess access, RandomState random) {
            Registry<DensityFunction> functions = access.registry(Registries.DENSITY_FUNCTION).orElse(null);
            ColumnMemo memo = new ColumnMemo();
            DensityFunction flatness = terrains ? wired(functions, FLATNESS, random) : null;
            if (terrains && flatness == null) {
                Terrains.LOGGER.warn("[Terrains] {} is missing: flat land will get vanilla's caves, canyons and lava lakes", FLATNESS.location());
            }
            this.flatness = flatness == null ? null : flatness.mapAll(memo);
            DensityFunction ground = wired(functions, terrains ? TERRAINS_GROUND : VANILLA_GROUND, random);
            this.ground = (ground != null ? ground : random.router().finalDensity()).mapAll(memo);
            this.slots = memo.slots();
            this.caveRandom = random.getOrCreateRandomFactory(Terrains.id("old_caves"));
            this.canyonRandom = random.getOrCreateRandomFactory(Terrains.id("canyons"));
            this.sizeRandom = random.getOrCreateRandomFactory(Terrains.id("canyon_sizes"));
            this.lakeRandom = random.getOrCreateRandomFactory(Terrains.id("surface_lava_lakes"));
            this.surfaceLavaLake = access.registry(Registries.PLACED_FEATURE).map(registry -> registry.get(LAKE_LAVA_SURFACE)).orElse(null);
            this.carvers = access.registry(Registries.CONFIGURED_CARVER).orElse(null);
            DensityFunction caveColumn = terrains ? wired(functions, CAVE_COLUMN, random) : null;
            DensityFunction depth = terrains ? wired(functions, DEPTH, random) : null;
            this.caves = caveColumn == null || depth == null ? null : new CaveZones(caveColumn, depth);
            Climate.Sampler sampler = random.sampler();
            this.caverns = caves == null || !caves.table().caverns().any() ? null : new CaveCaverns(caves.table(), caveColumn, depth,
                    (x, y, z) -> biomeSource.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), sampler),
                    this::flatness, this::groundTop, random.getOrCreateRandomFactory(Terrains.id("caverns")),
                    new OasisWells(random.getOrCreateNoise(DesertField.NOISE)));
            this.karst = terrains ? KarstField.find(random) : null;
            this.glaciers = terrains ? GlacierField.find(random) : null;
            this.craters = terrains ? CraterField.find(random) : null;
        }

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

        @Nullable
        public CaveZones caves() {
            return caves;
        }

        @Nullable
        public CaveCaverns caverns() {
            return caverns;
        }

        private ColumnMemo.Column column(int x, int z) {
            ColumnMemo.Column[] columns = recent.get();
            int index = (x * 31 + z * 7) & RECENT_COLUMNS - 1;
            ColumnMemo.Column column = columns[index];
            if (column == null || column.blockX() != x || column.blockZ() != z) {
                column = new ColumnMemo.Column(x, z, slots);
                columns[index] = column;
            }
            return column;
        }

        public float flatness(int x, int z) {
            return flatness == null ? 0 : (float) Mth.clamp(flatness.compute(column(x, z).at(0)), 0, 1);
        }

        boolean solid(double x, int y, double z) {
            return ground.compute(column(Mth.floor(x), Mth.floor(z)).at(y)) > 0;
        }

        public int salt(ConfiguredWorldCarver<?> carver) {
            if (carvers != null) {
                Optional<ResourceKey<ConfiguredWorldCarver<?>>> key = carvers.getResourceKey(carver);
                if (key.isPresent()) {
                    return key.get().location().hashCode();
                }
            }
            return 31 * BuiltInRegistries.CARVER.getId(carver.worldCarver()) + Float.floatToIntBits(carver.config().probability);
        }

        public boolean keepSurfaceLavaLake(BlockPos position) {
            float keep = LAVA_LAKE_KEEP * Math.max(0, 1 - flatness(position.getX(), position.getZ()) / LAVA_LAKE_NONE_FROM);
            return keep > 0 && lakeRandom.at(position.getX(), 0, position.getZ()).nextFloat() < keep;
        }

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
            RandomSource sizes = sizeRandom.at(start.x, salt, start.z);
            float sizeDice = sizes.nextFloat();
            Size drawn = sizeDice < CANYON_DEEP_SHARE ? Size.DEEP : sizeDice < CANYON_DEEP_SHARE + CANYON_TALL_SHARE ? Size.TALL : Size.NORMAL;
            float stretch = Mth.lerp(sizes.nextFloat(), CANYON_TALL_MIN, CANYON_TALL_MAX);
            int bottom = Mth.randomBetweenInclusive(sizes, CANYON_DEEP_BOTTOM_LOW, CANYON_DEEP_BOTTOM_HIGH);
            int height = Mth.randomBetweenInclusive(sizes, CANYON_DEEP_HEIGHT_MIN, CANYON_DEEP_HEIGHT_MAX);
            List<Step> unit = drawn == Size.DEEP ? path(canyon.reshaped(canyon.y(), 1.0, deepThickness(canyon)), config, genDepth) : List.of();
            Canyon shaped = switch (drawn) {
                case NORMAL -> canyon;
                case TALL -> canyon.reshaped(canyon.y(), canyon.yScale() * stretch, canyon.thickness());
                case DEEP -> deep(canyon, unit, bottom, height);
            };
            List<Window> windows = windows(path(shaped, config, genDepth));
            float cutFlatness = -1;
            for (Window window : windows) {
                if (!covered(window, 0, CANYON_CUT_MARGIN)) {
                    cutFlatness = Math.max(cutFlatness, flatness(Mth.floor(window.x()), Mth.floor(window.z())));
                }
            }
            if (cutFlatness < 0) {
                return new CanyonPlan(shaped, shaped, Outcome.UNDERGROUND, drawn, drawn, 0, 0);
            }
            RandomSource dice = canyonRandom.at(start.x, salt, start.z);
            if (dice.nextFloat() < Mth.lerp(cutFlatness, CANYON_KEEP_ELSEWHERE, CANYON_KEEP_FLAT)) {
                return new CanyonPlan(shaped, shaped, Outcome.KEPT, drawn, drawn, cutFlatness, 0);
            }
            if (drawn == Size.DEEP) {
                Canyon shrunk = shrink(canyon, unit, config, genDepth, bottom, height);
                if (shrunk != null) {
                    return new CanyonPlan(shaped, shrunk, Outcome.MOVED, Size.DEEP, drawn, cutFlatness,
                            extent(shaped, config, genDepth).top() - extent(shrunk, config, genDepth).top());
                }
            } else if (drawn == Size.TALL) {
                Canyon lowered = lower(shaped, windows, config, genDepth, dice);
                if (lowered != null) {
                    return new CanyonPlan(shaped, lowered, Outcome.MOVED, Size.TALL, drawn, cutFlatness, shaped.y() - lowered.y());
                }
            }
            List<Window> plain = drawn == Size.NORMAL ? windows : windows(path(canyon, config, genDepth));
            if (drawn != Size.NORMAL && allCovered(plain, 0)) {
                return new CanyonPlan(shaped, canyon, Outcome.MOVED, Size.NORMAL, drawn, cutFlatness, 0);
            }
            int highest = canyon.y() - lowestDrop(plain);
            int lowest = Math.min(CANYON_LOWEST, highest);
            int y = lowest + dice.nextInt(highest - lowest + 1);
            return new CanyonPlan(shaped, canyon.reshaped(y, canyon.yScale(), canyon.thickness()), Outcome.MOVED, Size.NORMAL, drawn,
                    cutFlatness, canyon.y() - y);
        }

        @Nullable
        private Canyon shrink(Canyon canyon, List<Step> unit, CanyonCarverConfiguration config, int genDepth, int bottom, int height) {
            int low = CANYON_DEEP_SHRUNK_MIN;
            if (!allCovered(windows(path(deep(canyon, unit, bottom, low), config, genDepth)), 0)) {
                return null;
            }
            int high = height;
            while (high - low > 2) {
                int middle = (low + high) >>> 1;
                if (allCovered(windows(path(deep(canyon, unit, bottom, middle), config, genDepth)), 0)) {
                    low = middle;
                } else {
                    high = middle;
                }
            }
            return deep(canyon, unit, bottom, low);
        }

        @Nullable
        private Canyon lower(Canyon shaped, List<Window> windows, CanyonCarverConfiguration config, int genDepth, RandomSource dice) {
            if (!allCovered(windows, CANYON_MAX_DROP)) {
                return null;
            }
            int highest = shaped.y() - lowestDrop(windows);
            int lowest = Math.min(CANYON_LOWEST, highest);
            int y = Math.max(lowest + dice.nextInt(highest - lowest + 1), shaped.y() + CANYON_FLOOR - extent(shaped, config, genDepth).bottom());
            return y > highest ? null : shaped.reshaped(y, shaped.yScale(), shaped.thickness());
        }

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

        private boolean covered(Window window, int drop, int roof) {
            int y = window.top() - drop + roof;
            double side = 0.75 * window.radius();
            double sideX = -Mth.sin(window.yaw()) * side;
            double sideZ = Mth.cos(window.yaw()) * side;
            return solid(window.x(), y, window.z()) && solid(window.x() + sideX, y, window.z() + sideZ)
                    && solid(window.x() - sideX, y, window.z() - sideZ);
        }

        public List<BlockPos> cuts(Canyon canyon, CanyonCarverConfiguration config, int genDepth, int drop) {
            List<BlockPos> cuts = new ArrayList<>();
            for (Window window : windows(path(canyon, config, genDepth))) {
                if (!covered(window, drop, CANYON_CUT_MARGIN)) {
                    cuts.add(BlockPos.containing(window.x(), window.top() - drop, window.z()));
                }
            }
            return cuts;
        }

        public int groundTop(int x, int z, int fromY, int toY) {
            for (int y = fromY; y >= toY; y--) {
                if (solid(x, y, z)) {
                    return y;
                }
            }
            return toY - 1;
        }

        public boolean filtersSurfaceLavaLake() {
            return surfaceLavaLake != null;
        }

        public long plansMade() {
            return plansMade.get();
        }

        public long planNanos() {
            return planNanos.get();
        }
    }

    private record CanyonKey(long start, int salt) {
    }

    public enum Outcome {
        UNDERGROUND,
        KEPT,
        MOVED
    }

    public enum Size {
        NORMAL,
        TALL,
        DEEP
    }

    public record CanyonPlan(Canyon shaped, Canyon carved, Outcome outcome, Size size, Size drawn, float cutFlatness, int drop) {
        public int y() {
            return carved.y();
        }
    }

    public record Extent(int bottom, int top, int height) {
    }

    public static Extent extent(Canyon canyon, CanyonCarverConfiguration config, int genDepth) {
        int bottom = Integer.MAX_VALUE;
        int top = Integer.MIN_VALUE;
        int height = 0;
        for (Step step : path(canyon, config, genDepth)) {
            int low = Mth.floor(step.y() - step.vertical());
            bottom = Math.min(bottom, low);
            top = Math.max(top, step.top());
            height = Math.max(height, step.top() - low);
        }
        return bottom == Integer.MAX_VALUE ? new Extent(canyon.y(), canyon.y(), 0) : new Extent(bottom, top, height);
    }

    private static float deepThickness(Canyon canyon) {
        return Math.max(canyon.thickness(), CANYON_DEEP_THICKNESS);
    }

    private static Canyon deep(Canyon canyon, List<Step> unit, int bottom, int height) {
        double tallest = 0;
        for (Step step : unit) {
            tallest = Math.max(tallest, step.vertical());
        }
        if (tallest <= 0) {
            return canyon;
        }
        double scale = height / (2.0 * tallest);
        double lowest = Double.MAX_VALUE;
        for (Step step : unit) {
            lowest = Math.min(lowest, step.y() - scale * step.vertical());
        }
        return canyon.reshaped(canyon.y() + Mth.floor(bottom - lowest), scale, deepThickness(canyon));
    }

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

        public Canyon reshaped(int y, double yScale, float thickness) {
            return new Canyon(x, y, z, yaw, pitch, yScale, thickness, length, seed);
        }
    }

    private record Step(double x, double y, double z, int top, double radius, double vertical, float yaw) {
    }

    private record Window(double x, double z, int top, double radius, float yaw) {
    }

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
                steps.add(new Step(x, y, z, Mth.floor(y + vertical) + 1, horizontal, vertical, yaw));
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

    public static int caveRoof(float flatness, float dice) {
        float t = (CAVE_ROOFED_SHARE * flatness - dice) / (CAVE_ROOFED_SHARE * CAVE_ROOF_RAMP);
        return Math.round(CAVE_ROOF * Mth.clamp(t, 0, 1));
    }

    public static final class Session {
        private final World world;
        private boolean vanillaDecisions;
        private boolean unmovedCanyons;
        private boolean vanillaShapes;
        private boolean noCaverns;
        private boolean cavernsCarved;
        private boolean pitsCarved;
        @Nullable
        private ChunkAccess chunk;
        private final int[] ground = new int[256];
        @Nullable
        private float[] corners;
        private boolean shapedRead;
        @Nullable
        private int[] shapedCeilings;

        private Session(World world) {
            this.world = world;
        }

        public void useVanillaShapes() {
            this.vanillaShapes = true;
        }

        public void useVanillaDecisions() {
            this.vanillaDecisions = true;
        }

        public void useUnmovedCanyons() {
            this.unmovedCanyons = true;
        }

        public void skipCaverns() {
            this.noCaverns = true;
        }

        public boolean carve(ConfiguredWorldCarver<?> carver, CarvingContext context, ChunkAccess chunk,
                             Function<BlockPos, Holder<Biome>> biomes, RandomSource random, Aquifer aquifer, ChunkPos start,
                             CarvingMask mask) {
            if (SharedConstants.debugVoidTerrain(chunk.getPos())) {
                return false;
            }
            if (this.chunk != chunk) {
                readGround(chunk);
                cavernsCarved = false;
                pitsCarved = false;
                if (!vanillaDecisions && !vanillaShapes && !noCaverns) {
                    CaveCarverConfiguration config = ZoneCaveCarver.cavernConfig(carver.config());
                    CaveCaverns.ColumnCarver columns = (x, z, top, bottom, dry) ->
                            ZoneCaveCarver.INSTANCE.carveColumn(context, config, chunk, biomes, aquifer, mask, x, z, top, bottom, dry);
                    if (world.caverns != null) {
                        world.caverns.carve(chunk.getPos(), ground, columns);
                        cavernsCarved = true;
                    }
                    if (world.karst != null) {
                        pitsCarved = KarstPits.carve(world.karst, chunk.getPos(), ground, world.caverns, columns);
                    }
                }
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

        public void finish(ChunkAccess chunk) {
            if (cavernsCarved && this.chunk == chunk && world.caverns != null) {
                world.caverns.seal(chunk.getPos(), ground, (x, y, z, solid) -> ZoneCaveCarver.seal(chunk, x, y, z, solid));
            }
            if (pitsCarved && this.chunk == chunk && world.karst != null) {
                KarstPits.finish(world.karst, chunk, ground, world.caverns);
            }
            if (world.glaciers != null && !vanillaDecisions && !vanillaShapes) {
                GlacierLakes.fill(world.glaciers, chunk);
            }
            if (world.craters != null && !vanillaDecisions && !vanillaShapes) {
                CraterPools.fill(world.craters, chunk);
                CraterImpact.place(world.craters, chunk);
            }
        }

        private void readGround(ChunkAccess chunk) {
            this.chunk = chunk;
            this.corners = null;
            this.shapedRead = false;
            this.shapedCeilings = null;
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
            CaveZones caves = world.caves;
            int code = caves != null && carver.config() instanceof CaveCarverConfiguration ? caves.code(start.x, start.z) : 0;
            float dice = world.caveRandom.at(start.x, world.salt(carver), start.z).nextFloat();
            int[] ceilings = dice < CAVE_ROOFED_SHARE ? ceilings(chunk, dice) : null;
            if (ceilings == null && code == 0) {
                return false;
            }
            CarvingMask.Mask previous = ((CarvingMaskAccessor) mask).terrains$additionalMask();
            if (ceilings != null) {
                mask.setAdditionalMask((x, y, z) -> y > ceilings[(z & 15) << 4 | (x & 15)] || previous.test(x, y, z));
            }
            try {
                if (code != 0) {
                    int top = caves.deepTop(start.x, start.z);
                    if (!shapedRead) {
                        shapedCeilings = vanillaShapes ? null : ceilings(chunk, 0.0f);
                        shapedRead = true;
                    }
                    ZoneCaveCarver.INSTANCE.carveZones(context, (CaveCarverConfiguration) carver.config(), chunk, biomes, random, aquifer, start, mask,
                            y -> !vanillaShapes && y <= top ? caves.shape(code, y) : CaveShape.VANILLA, ground, shapedCeilings);
                } else {
                    carveAsVanilla(carver, context, chunk, biomes, random, aquifer, start, mask);
                }
            } finally {
                if (ceilings != null) {
                    mask.setAdditionalMask(previous);
                }
            }
            return true;
        }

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
            Canyon carved = canyon;
            if (!vanillaDecisions) {
                CanyonPlan plan = world.plan(canyon, config, context, start, salt);
                carved = unmovedCanyons ? plan.shaped() : plan.carved();
            }
            ((CanyonWorldCarverInvoker) carver).terrains$doCarve(context, config, chunk, biomes, carved.seed(), aquifer, carved.x(), carved.y(),
                    carved.z(), carved.thickness(), carved.yaw(), carved.pitch(), 0, carved.length(), carved.yScale(), mask);
            return true;
        }
    }

    public static <C extends CarverConfiguration> boolean carveAsVanilla(ConfiguredWorldCarver<C> carver, CarvingContext context,
                                                                         ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
                                                                         RandomSource random, Aquifer aquifer, ChunkPos start,
                                                                         CarvingMask mask) {
        return carver.worldCarver().carve(context, carver.config(), chunk, biomes, random, aquifer, start, mask);
    }
}

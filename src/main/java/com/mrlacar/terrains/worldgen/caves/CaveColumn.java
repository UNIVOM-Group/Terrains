package com.mrlacar.terrains.worldgen.caves;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.mrlacar.terrains.worldgen.TerrainLandforms;
import com.mrlacar.terrains.worldgen.TerrainsBiomeParameters;
import com.mrlacar.terrains.worldgen.TerrainsBiomes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Supplier;

public final class CaveColumn implements DensityFunction {
    private static final Set<ResourceKey<Biome>> OVERLAID = Set.of(TerrainsBiomes.KARST, TerrainsBiomes.IMPACT_ZONE, TerrainsBiomes.ANCIENT_FOREST, TerrainsBiomes.ANCIENT_TAIGA,
            TerrainsBiomes.GRANITE_VALLEY, TerrainsBiomes.LAKE_SHIELD, TerrainsBiomes.PAINTED_HILLS, TerrainsBiomes.HOODOOS);
    private static final MapCodec<CaveColumn> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            NoiseHolder.CODEC.fieldOf("noise").forGetter(f -> f.noise),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("temperature").forGetter(f -> f.temperature),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("humidity").forGetter(f -> f.humidity),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("continents").forGetter(f -> f.continents),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("erosion").forGetter(f -> f.erosion),
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("ridges").forGetter(f -> f.ridges)
    ).apply(instance, CaveColumn::new));
    public static final KeyDispatchDataCodec<CaveColumn> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);
    public static final double MAX_CODE = 32768.0;
    public static final long NO_CELL = Long.MIN_VALUE;
    public static final float UNDERLYING_WEIRDNESS = -0.15F;
    private static final long U_SALT = 0xD1B54A32D192ED03L;
    private static final int UNWARP_STEPS = 4;
    private static final double VOTE_REACH = 0.22;
    private static final double[][] VOTE_POINTS = {{0, 0}, {VOTE_REACH, 0}, {-VOTE_REACH, 0}, {0, VOTE_REACH}, {0, -VOTE_REACH}};
    private static final int VOTE_CACHE = 1 << 13;
    private static final AtomicReferenceArray<Vote> VOTE_SLOTS = new AtomicReferenceArray<>(VOTE_CACHE);

    private static volatile Climate.ParameterList<ResourceKey<Biome>> surfaces;

    private final NoiseHolder noise;
    private final DensityFunction temperature;
    private final DensityFunction humidity;
    private final DensityFunction continents;
    private final DensityFunction erosion;
    private final DensityFunction ridges;
    private final CaveTable table;
    private final long seed;
    private int hash;

    public CaveColumn(NoiseHolder noise, DensityFunction temperature, DensityFunction humidity, DensityFunction continents,
                      DensityFunction erosion, DensityFunction ridges) {
        this.noise = noise;
        this.temperature = temperature;
        this.humidity = humidity;
        this.continents = continents;
        this.erosion = erosion;
        this.ridges = ridges;
        this.table = CaveTable.get();
        this.seed = noise.noise() == null ? 0L : seedOf(noise);
    }

    private static long seedOf(NoiseHolder noise) {
        long a = Double.doubleToLongBits(noise.getValue(1234.5, 0.0, -6789.25));
        long b = Double.doubleToLongBits(noise.getValue(-4321.75, 0.0, 9876.5));
        return mix(a * 0x9E3779B97F4A7C15L ^ Long.rotateLeft(b, 29));
    }

    private static long mix(long value) {
        long z = value;
        z = (z ^ z >>> 30) * 0xBF58476D1CE4E5B9L;
        z = (z ^ z >>> 27) * 0x94D049BB133111EBL;
        return z ^ z >>> 31;
    }

    private static double unit(long bits) {
        return (bits >>> 11) * 0x1.0p-53;
    }

    @Override
    public double compute(FunctionContext context) {
        if (noise.noise() == null) {
            return 0.0;
        }
        return evaluate(context, null);
    }

    private double evaluate(FunctionContext context, @Nullable long[] owner) {
        int x = context.blockX();
        int z = context.blockZ();
        double warp = table.cellWarp();
        double wx = x + warp * noise.getValue(x, 0.0, z);
        double wz = z + warp * noise.getValue(x + 5000.5, 0.0, z - 5000.5);
        double size = table.cellSize();
        double fx = wx / size;
        double fz = wz / size;
        int cx = Mth.floor(fx);
        int cz = Mth.floor(fz);
        double best = Double.MAX_VALUE;
        double second = Double.MAX_VALUE;
        long bestHash = 0L;
        long secondHash = 0L;
        int bestCx = 0;
        int bestCz = 0;
        int secondCx = 0;
        int secondCz = 0;
        double bestX = 0;
        double bestZ = 0;
        double secondX = 0;
        double secondZ = 0;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                long hash = cellHash(cx + dx, cz + dz);
                double px = cx + dx + 0.1 + 0.8 * unit(hash);
                double pz = cz + dz + 0.1 + 0.8 * unit(mix(hash ^ 0x5DEECE66DL));
                double distance = (fx - px) * (fx - px) + (fz - pz) * (fz - pz);
                if (distance < best) {
                    second = best;
                    secondHash = bestHash;
                    secondCx = bestCx;
                    secondCz = bestCz;
                    secondX = bestX;
                    secondZ = bestZ;
                    best = distance;
                    bestHash = hash;
                    bestCx = cx + dx;
                    bestCz = cz + dz;
                    bestX = px;
                    bestZ = pz;
                } else if (distance < second) {
                    second = distance;
                    secondHash = hash;
                    secondCx = cx + dx;
                    secondCz = cz + dz;
                    secondX = px;
                    secondZ = pz;
                }
            }
        }
        double u = unit(mix(bestHash ^ U_SALT));
        double apart = Math.sqrt((secondX - bestX) * (secondX - bestX) + (secondZ - bestZ) * (secondZ - bestZ));
        double edge = apart > 1.0e-9 ? (second - best) / (2.0 * apart) * size : size;
        double border = edge;
        long ownerKey = NO_CELL;
        double weirdness = ridges.compute(context);
        boolean volcano = Math.abs(weirdness - TerrainLandforms.VOLCANO_MARKER) <= CaveTable.MARKER_HALF_WIDTH;
        Votes own = new Votes(bestCx, bestCz, bestX, bestZ);
        Surface surface = new Surface(context, weirdness);
        int code = owner != null ? 0 : table.code(u, volcano, surface, own);
        int spread = table.spread();
        if (!volcano && spread > 0) {
            if (table.wholeClaimed(u, own)) {
                if (!table.perColumn(surface)) {
                    ownerKey = key(bestCx, bestCz);
                }
            } else {
                double secondU = unit(mix(secondHash ^ U_SALT));
                Votes other = new Votes(secondCx, secondCz, secondX, secondZ);
                if (table.wholeClaimed(secondU, other)) {
                    if (edge >= spread) {
                        border = edge - spread;
                    } else if (!table.perColumn(surface)) {
                        if (owner == null) {
                            code = table.dilate(code, secondU, other);
                        }
                        border = Math.min(edge, spread - edge);
                        ownerKey = key(secondCx, secondCz);
                    }
                }
            }
        }
        if (owner != null) {
            owner[0] = ownerKey;
        }
        double fade = Mth.clamp(border / table.edgeFade(), 0.0, 1.0);
        return code + 0.25 * fade;
    }

    private long cellHash(int cellX, int cellZ) {
        return mix(seed ^ cellX * 0x632BE59BD9B4E019L ^ cellZ * 0x85157AF5L);
    }

    public static long key(int cellX, int cellZ) {
        return (long) cellX << 32 | cellZ & 0xFFFFFFFFL;
    }

    public long ownerAt(int x, int z) {
        if (noise.noise() == null) {
            return NO_CELL;
        }
        long[] owner = new long[1];
        evaluate(new DensityFunction.SinglePointContext(x, 0, z), owner);
        return owner[0];
    }

    public int claimedType(int cellX, int cellZ, int layer) {
        if (noise.noise() == null) {
            return 0;
        }
        long hash = cellHash(cellX, cellZ);
        double px = cellX + 0.1 + 0.8 * unit(hash);
        double pz = cellZ + 0.1 + 0.8 * unit(mix(hash ^ 0x5DEECE66DL));
        return table.layer(layer).whole(unit(mix(hash ^ U_SALT)), new Votes(cellX, cellZ, px, pz));
    }

    public double[] centre(int cellX, int cellZ) {
        long hash = cellHash(cellX, cellZ);
        double size = table.cellSize();
        double warp = table.cellWarp();
        double sx = (cellX + 0.1 + 0.8 * unit(hash)) * size;
        double sz = (cellZ + 0.1 + 0.8 * unit(mix(hash ^ 0x5DEECE66DL))) * size;
        double x = sx;
        double z = sz;
        for (int i = 0; i < UNWARP_STEPS; i++) {
            double nx = sx - warp * noise.getValue(x, 0.0, z);
            double nz = sz - warp * noise.getValue(x + 5000.5, 0.0, z - 5000.5);
            x = nx;
            z = nz;
        }
        long wanted = key(cellX, cellZ);
        if (ownerAt(Mth.floor(x), Mth.floor(z)) == wanted) {
            return new double[]{x, z};
        }
        if (ownerAt(Mth.floor(sx), Mth.floor(sz)) == wanted) {
            return new double[]{sx, sz};
        }
        return new double[]{x, z};
    }

    @Nullable
    public static CaveColumn find(DensityFunction function) {
        CaveColumn[] found = new CaveColumn[1];
        function.mapAll(f -> {
            if (found[0] == null && f instanceof CaveColumn column) {
                found[0] = column;
            }
            return f;
        });
        return found[0];
    }

    private final class Votes implements Supplier<ResourceKey<Biome>[]> {
        private final int cellX;
        private final int cellZ;
        private final double px;
        private final double pz;
        @Nullable
        private ResourceKey<Biome>[] value;

        Votes(int cellX, int cellZ, double px, double pz) {
            this.cellX = cellX;
            this.cellZ = cellZ;
            this.px = px;
            this.pz = pz;
        }

        @Override
        public ResourceKey<Biome>[] get() {
            ResourceKey<Biome>[] surfaces = value;
            if (surfaces == null) {
                surfaces = votes(cellX, cellZ, px, pz);
                value = surfaces;
            }
            return surfaces;
        }
    }

    private final class Surface implements Supplier<ResourceKey<Biome>> {
        private final FunctionContext context;
        private final double weirdness;
        @Nullable
        private ResourceKey<Biome> value;

        Surface(FunctionContext context, double weirdness) {
            this.context = context;
            this.weirdness = weirdness;
        }

        @Override
        public ResourceKey<Biome> get() {
            ResourceKey<Biome> known = value;
            if (known == null) {
                known = surfaceBiome(context, weirdness);
                value = known;
            }
            return known;
        }
    }

    private ResourceKey<Biome>[] votes(int cellX, int cellZ, double px, double pz) {
        int slot = (int) (mix(seed ^ cellX * 0x9E3779B97F4A7C15L ^ cellZ * 0xC2B2AE3D27D4EB4FL) & VOTE_CACHE - 1);
        Vote vote = VOTE_SLOTS.get(slot);
        if (vote != null && vote.seed() == seed && vote.cellX() == cellX && vote.cellZ() == cellZ) {
            return vote.surfaces();
        }
        @SuppressWarnings("unchecked")
        ResourceKey<Biome>[] surfaces = new ResourceKey[VOTE_POINTS.length];
        double size = table.cellSize();
        for (int i = 0; i < VOTE_POINTS.length; i++) {
            DensityFunction.SinglePointContext point = new DensityFunction.SinglePointContext(Mth.floor((px + VOTE_POINTS[i][0]) * size), 0,
                    Mth.floor((pz + VOTE_POINTS[i][1]) * size));
            surfaces[i] = surfaceBiome(point, ridges.compute(point));
            if (OVERLAID.contains(surfaces[i])) {
                surfaces[i] = surfaceBiome(point, UNDERLYING_WEIRDNESS);
            }
        }
        VOTE_SLOTS.set(slot, new Vote(seed, cellX, cellZ, surfaces));
        return surfaces;
    }

    private record Vote(long seed, int cellX, int cellZ, ResourceKey<Biome>[] surfaces) {
    }

    private ResourceKey<Biome> surfaceBiome(FunctionContext context, double weirdness) {
        Climate.TargetPoint target = Climate.target((float) temperature.compute(context), (float) humidity.compute(context),
                (float) continents.compute(context), (float) erosion.compute(context), 0.0F, (float) weirdness);
        return surfaces().findValue(target);
    }

    public static Climate.ParameterList<ResourceKey<Biome>> surfaces() {
        Climate.ParameterList<ResourceKey<Biome>> list = surfaces;
        if (list == null) {
            synchronized (CaveColumn.class) {
                list = surfaces;
                if (list == null) {
                    long below = Climate.quantizeCoord(CaveTable.FIRST_MARKER - 2.0f);
                    long surfaceDepth = Climate.quantizeCoord(0.0f);
                    List<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> kept = new ArrayList<>();
                    for (Pair<Climate.ParameterPoint, ResourceKey<Biome>> entry : TerrainsBiomeParameters.entries()) {
                        Climate.ParameterPoint point = entry.getFirst();
                        if (point.depth().min() == surfaceDepth && point.depth().max() == surfaceDepth && point.weirdness().max() < below) {
                            kept.add(entry);
                        }
                    }
                    list = new Climate.ParameterList<>(kept);
                    surfaces = list;
                }
            }
        }
        return list;
    }

    public static double fade(double code) {
        return (code - Math.floor(code)) * 4.0;
    }

    @Override
    public void fillArray(double[] values, ContextProvider provider) {
        provider.fillAllDirectly(values, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new CaveColumn(visitor.visitNoise(noise), temperature.mapAll(visitor), humidity.mapAll(visitor),
                continents.mapAll(visitor), erosion.mapAll(visitor), ridges.mapAll(visitor)));
    }

    @Override
    public double minValue() {
        return 0.0;
    }

    @Override
    public double maxValue() {
        return MAX_CODE;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof CaveColumn column && hashCode() == column.hashCode() && noise.equals(column.noise)
                && temperature.equals(column.temperature) && humidity.equals(column.humidity) && continents.equals(column.continents)
                && erosion.equals(column.erosion) && ridges.equals(column.ridges);
    }

    @Override
    public int hashCode() {
        int h = hash;
        if (h == 0) {
            h = Objects.hash(noise, temperature, humidity, continents, erosion, ridges) | 1;
            hash = h;
        }
        return h;
    }
}

package com.mrlacar.terrains.worldgen.desert;

import com.mrlacar.terrains.worldgen.TerrainShape;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.List;

public final class Canyon {
    static final float TALUS = 20f;
    static final float CLIFF = 8f;
    static final float EDGE_WOBBLE = 10f;
    static final float WIDTH_WOBBLE = 0.12f;
    static final float WALL_ROUGHNESS = 1.5f;
    static final float MAIN_HALF_MIN = 20f;
    static final float MAIN_HALF_MAX = 35f;
    static final float BRANCH_HALF_MIN = 12.5f;
    static final float BRANCH_HALF_MAX = 22f;
    static final float TWIG_HALF_MAX = 16f;
    static final int[] HEIGHTS = {40, 48, 56};
    static final int DEPTH_MIN = 40;
    static final double BIOME_MESA_MIN = 0.05;
    static final double BIOME_CUT_MIN = 0.03;
    static final double TOP_MESA_MIN = 0.97;
    static final double FLOOR_MARGIN = 4;
    static final int BAND_BELOW = 24;
    static final int BAND_ABOVE = 96;

    private static final BlockState[] DESERT_BANDS = {
            Blocks.SANDSTONE.defaultBlockState(), Blocks.SANDSTONE.defaultBlockState(), Blocks.SANDSTONE.defaultBlockState(),
            Blocks.SANDSTONE.defaultBlockState(), Blocks.SMOOTH_SANDSTONE.defaultBlockState(), Blocks.SMOOTH_SANDSTONE.defaultBlockState(),
            Blocks.SMOOTH_SANDSTONE.defaultBlockState(), Blocks.TERRACOTTA.defaultBlockState(), Blocks.TERRACOTTA.defaultBlockState(),
            Blocks.WHITE_TERRACOTTA.defaultBlockState(), Blocks.YELLOW_TERRACOTTA.defaultBlockState(), Blocks.ORANGE_TERRACOTTA.defaultBlockState()
    };
    private static final BlockState[] RED_BANDS = {
            Blocks.RED_SANDSTONE.defaultBlockState(), Blocks.RED_SANDSTONE.defaultBlockState(), Blocks.RED_SANDSTONE.defaultBlockState(),
            Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState(), Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState(), Blocks.TERRACOTTA.defaultBlockState(),
            Blocks.TERRACOTTA.defaultBlockState(), Blocks.ORANGE_TERRACOTTA.defaultBlockState(), Blocks.ORANGE_TERRACOTTA.defaultBlockState(),
            Blocks.RED_TERRACOTTA.defaultBlockState(), Blocks.BROWN_TERRACOTTA.defaultBlockState(), Blocks.WHITE_TERRACOTTA.defaultBlockState(),
            Blocks.LIGHT_GRAY_TERRACOTTA.defaultBlockState()
    };

    public record Sample(double inside, double mesa, double cut, double room) {
    }

    private record Path(float[] xs, float[] zs, float[] half, float run, boolean benched, float minX, float minZ, float maxX, float maxZ) {
        static Path of(float[] xs, float[] zs, float[] half, float run, boolean benched) {
            float minX = Float.MAX_VALUE;
            float minZ = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float maxZ = -Float.MAX_VALUE;
            float widest = 0;
            for (int i = 0; i < xs.length; i++) {
                minX = Math.min(minX, xs[i]);
                minZ = Math.min(minZ, zs[i]);
                maxX = Math.max(maxX, xs[i]);
                maxZ = Math.max(maxZ, zs[i]);
                widest = Math.max(widest, half[i]);
            }
            float pad = widest * (1 + WIDTH_WOBBLE) + WALL_ROUGHNESS + 2;
            return new Path(xs, zs, half, run, benched, minX - pad, minZ - pad, maxX + pad, maxZ + pad);
        }

        boolean near(double x, double z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }

        void cut(double x, double z, double widthScale, double roughness, double[] out) {
            for (int i = 0; i + 1 < xs.length; i++) {
                double ax = xs[i];
                double az = zs[i];
                double ex = xs[i + 1] - ax;
                double ez = zs[i + 1] - az;
                double length = ex * ex + ez * ez;
                double t = length > 0 ? Mth.clamp(((x - ax) * ex + (z - az) * ez) / length, 0, 1) : 0;
                double qx = ax + t * ex - x;
                double qz = az + t * ez - z;
                double w = (half[i] + t * (half[i + 1] - half[i])) * widthScale;
                double squared = qx * qx + qz * qz;
                double reach = w + Math.abs(roughness);
                if (squared >= reach * reach) {
                    continue;
                }
                double s = Math.sqrt(squared) + roughness;
                if (s >= w) {
                    continue;
                }
                double floorHalf = w - run;
                double c = s <= floorHalf ? 1 : 1 - wall((s - floorHalf) / run, benched);
                out[0] = Math.max(out[0], c);
                out[1] = Math.max(out[1], floorHalf - s);
            }
        }
    }

    private record Spot(Path path, int segment, double x, double z, double squared) {
    }

    public final int x;
    public final int z;
    public final float radius;
    public final int height;
    public final int floorLift;
    public final boolean red;
    public final double baseY;
    public final long seed;
    private final float[] outline;
    private final Path[] paths;
    private final int minX;
    private final int minZ;
    private final int maxX;
    private final int maxZ;
    private final float tiltX;
    private final float tiltZ;
    private volatile BlockState[] bands;

    private Canyon(int x, int z, float radius, int height, int floorLift, boolean red, double baseY, long seed, float[] outline, Path[] paths,
                   float tiltX, float tiltZ) {
        this.x = x;
        this.z = z;
        this.radius = radius;
        this.height = height;
        this.floorLift = floorLift;
        this.red = red;
        this.baseY = baseY;
        this.seed = seed;
        this.outline = outline;
        this.paths = paths;
        this.tiltX = tiltX;
        this.tiltZ = tiltZ;
        int reach = (int) Math.ceil(radius * (1 + Math.abs(outline[0]) + Math.abs(outline[2]) + Math.abs(outline[4])) + EDGE_WOBBLE * 1.5f
                + DesertField.CANYON_FOOT + 8);
        this.minX = x - reach;
        this.minZ = z - reach;
        this.maxX = x + reach;
        this.maxZ = z + reach;
    }

    static Canyon create(int x, int z, float radius, boolean red, double baseY, long seed) {
        RandomSource random = new XoroshiroRandomSource(seed, seed ^ 0x6A09E667F3BCC909L);
        float[] outline = {0.12f * random.nextFloat(), random.nextFloat() * Mth.TWO_PI, 0.08f * random.nextFloat(), random.nextFloat() * Mth.TWO_PI,
                0.05f * random.nextFloat(), random.nextFloat() * Mth.TWO_PI};
        int height = HEIGHTS[random.nextInt(HEIGHTS.length)];
        int floorLift = 8 * random.nextInt((height - DEPTH_MIN) / 8 + 1);
        List<Path> paths = new ArrayList<>();
        double alpha = random.nextDouble() * Math.PI * 2;
        double lateral = (random.nextDouble() - 0.5) * 0.5 * radius;
        double reach = radius * 1.25 + 40;
        double ux = Math.cos(alpha);
        double uz = Math.sin(alpha);
        double sx = x - ux * reach - uz * lateral;
        double sz = z - uz * reach + ux * lateral;
        double ex = x + ux * reach - uz * lateral * (random.nextDouble() - 0.5);
        double ez = z + uz * reach + ux * lateral * (random.nextDouble() - 0.5);
        float mainHalf = Mth.lerp(random.nextFloat(), MAIN_HALF_MIN, MAIN_HALF_MAX);
        Path main = meander(random, sx, sz, Math.atan2(ez - sz, ex - sx), Math.hypot(ex - sx, ez - sz), mainHalf, mainHalf, 32, 0.07, false);
        paths.add(main);
        int branches = 2 + random.nextInt(3);
        for (int i = 0; i < branches; i++) {
            int at = 6 + random.nextInt(main.xs().length - 12);
            double tangent = Math.atan2(main.zs()[at + 1] - main.zs()[at - 1], main.xs()[at + 1] - main.xs()[at - 1]);
            double side = random.nextBoolean() ? 1 : -1;
            double angle = tangent + side * Math.toRadians(35 + 40 * random.nextDouble());
            double length = radius * (0.35 + 0.45 * random.nextDouble());
            float half = Mth.lerp(random.nextFloat(), BRANCH_HALF_MIN, BRANCH_HALF_MAX);
            Path branch = meander(random, main.xs()[at], main.zs()[at], angle, length, half, half * 0.85f, 16, 0.1, true);
            paths.add(branch);
            if (random.nextFloat() < 0.4f) {
                int from = 5 + random.nextInt(6);
                double twigTangent = Math.atan2(branch.zs()[from + 1] - branch.zs()[from - 1], branch.xs()[from + 1] - branch.xs()[from - 1]);
                double twigAngle = twigTangent + (random.nextBoolean() ? 1 : -1) * Math.toRadians(40 + 30 * random.nextDouble());
                float twigHalf = Mth.lerp(random.nextFloat(), BRANCH_HALF_MIN, TWIG_HALF_MAX);
                paths.add(meander(random, branch.xs()[from], branch.zs()[from], twigAngle, radius * (0.2 + 0.2 * random.nextDouble()), twigHalf,
                        twigHalf * 0.85f, 10, 0.1, true));
            }
        }
        float tiltX = (random.nextFloat() - 0.5f) * 0.03f;
        float tiltZ = (random.nextFloat() - 0.5f) * 0.03f;
        return new Canyon(x, z, radius, height, floorLift, red, baseY, seed, outline, paths.toArray(Path[]::new), tiltX, tiltZ);
    }

    private static Path meander(RandomSource random, double x0, double z0, double angle, double length, float halfStart, float halfEnd, int points,
                                double wander, boolean anchored) {
        double ux = Math.cos(angle);
        double uz = Math.sin(angle);
        double a1 = wander * length * (0.5 + random.nextDouble());
        double f1 = 0.8 + 1.2 * random.nextDouble();
        double p1 = random.nextDouble() * Math.PI * 2;
        double a2 = 0.5 * wander * length * random.nextDouble();
        double f2 = 2.5 + 2.0 * random.nextDouble();
        double p2 = random.nextDouble() * Math.PI * 2;
        double start = anchored ? a1 * Math.sin(p1) + a2 * Math.sin(p2) : 0;
        float[] xs = new float[points];
        float[] zs = new float[points];
        float[] half = new float[points];
        for (int i = 0; i < points; i++) {
            double t = (double) i / (points - 1);
            double lateral = a1 * Math.sin(Math.PI * 2 * f1 * t + p1) + a2 * Math.sin(Math.PI * 2 * f2 * t + p2) - start;
            xs[i] = (float) (x0 + ux * length * t - uz * lateral);
            zs[i] = (float) (z0 + uz * length * t + ux * lateral);
            half[i] = Mth.lerp((float) t, halfStart, halfEnd);
        }
        float run = Mth.clamp(0.4f * Math.max(halfStart, halfEnd), 7f, 16f);
        boolean benched = Math.max(halfStart, halfEnd) >= 24f && random.nextBoolean();
        return Path.of(xs, zs, half, benched ? Math.max(run, 14f) : run, benched);
    }

    static double wall(double u, boolean benched) {
        if (!benched) {
            return smooth(u);
        }
        return 0.5 * smooth(u / 0.4) + 0.5 * smooth((u - 0.6) / 0.4);
    }

    private static double smooth(double u) {
        double t = Mth.clamp(u, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static double mesa(double inside) {
        if (inside <= 0) {
            return 0;
        }
        if (inside < TALUS) {
            return 0.25 * smooth(inside / TALUS);
        }
        return 0.25 + 0.75 * smooth((inside - TALUS) / CLIFF);
    }

    public boolean contains(double px, double pz) {
        return px >= minX && px <= maxX && pz >= minZ && pz <= maxZ;
    }

    public boolean touches(ChunkPos chunk) {
        return chunk.getMaxBlockX() >= minX && chunk.getMinBlockX() <= maxX && chunk.getMaxBlockZ() >= minZ && chunk.getMinBlockZ() <= maxZ;
    }

    public int minX() {
        return minX;
    }

    public int minZ() {
        return minZ;
    }

    public int maxX() {
        return maxX;
    }

    public int maxZ() {
        return maxZ;
    }

    public double edge(NormalNoise noise, double px, double pz) {
        double angle = Math.atan2(pz - z, px - x);
        double shape = 1 + outline[0] * Math.cos(2 * angle - outline[1]) + outline[2] * Math.cos(3 * angle - outline[3])
                + outline[4] * Math.cos(4 * angle - outline[5]);
        return radius * shape + EDGE_WOBBLE * DesertField.noise(noise, px, pz, 64, 7);
    }

    public Sample sample(NormalNoise noise, double px, double pz) {
        double dx = px - x;
        double dz = pz - z;
        double inside = edge(noise, px, pz) - Math.sqrt(dx * dx + dz * dz);
        if (inside < -DesertField.CANYON_FOOT) {
            return new Sample(inside, 0, 0, 0);
        }
        double mesa = mesa(inside);
        double[] out = {0, -Double.MAX_VALUE};
        boolean near = false;
        for (Path path : paths) {
            if (path.near(px, pz)) {
                near = true;
                break;
            }
        }
        if (near && mesa > 0) {
            double widthScale = 1 + WIDTH_WOBBLE * DesertField.noise(noise, px, pz, 48, 21);
            double roughness = WALL_ROUGHNESS * DesertField.noise(noise, px, pz, 10, 31);
            for (Path path : paths) {
                if (path.near(px, pz)) {
                    path.cut(px, pz, widthScale, roughness, out);
                }
            }
        }
        return new Sample(inside, mesa, out[0], Math.max(0, out[1]));
    }

    private Spot nearest(double px, double pz) {
        double best = Double.MAX_VALUE;
        Spot found = null;
        for (Path path : paths) {
            float[] xs = path.xs();
            float[] zs = path.zs();
            for (int i = 0; i + 1 < xs.length; i++) {
                double ax = xs[i];
                double az = zs[i];
                double ex = xs[i + 1] - ax;
                double ez = zs[i + 1] - az;
                double length = ex * ex + ez * ez;
                double t = length > 0 ? Mth.clamp(((px - ax) * ex + (pz - az) * ez) / length, 0, 1) : 0;
                double qx = ax + t * ex;
                double qz = az + t * ez;
                double squared = (qx - px) * (qx - px) + (qz - pz) * (qz - pz);
                if (squared < best) {
                    best = squared;
                    found = new Spot(path, i, qx, qz, squared);
                }
            }
        }
        return found;
    }

    public double[] centreLine(double px, double pz) {
        Spot spot = nearest(px, pz);
        return new double[]{spot.x(), spot.z(), Math.sqrt(spot.squared())};
    }

    double[] along(double px, double pz, double distance) {
        Spot spot = nearest(px, pz);
        float[] xs = spot.path().xs();
        float[] zs = spot.path().zs();
        int step = distance < 0 ? -1 : 1;
        double left = Math.abs(distance);
        double ax = spot.x();
        double az = spot.z();
        for (int next = step > 0 ? spot.segment() + 1 : spot.segment(); next >= 0 && next < xs.length; next += step) {
            double ex = xs[next] - ax;
            double ez = zs[next] - az;
            double length = Math.sqrt(ex * ex + ez * ez);
            if (length > 0 && length >= left) {
                return new double[]{ax + ex * left / length, az + ez * left / length};
            }
            left -= length;
            ax = xs[next];
            az = zs[next];
        }
        return new double[]{ax, az};
    }

    public double lift(Sample sample, double localBaseY) {
        double level = baseY - localBaseY;
        double top = (level + height) * sample.mesa();
        return top - sample.cut() * Math.max(0, top - level - floorLift);
    }

    public double strength(Sample sample) {
        return sample.inside() >= 0 ? 1 : Mth.clamp(1 + sample.inside() / DesertField.CANYON_FOOT, 0, 1);
    }

    public boolean biome(Sample sample) {
        return sample.mesa() > BIOME_MESA_MIN && (sample.cut() > BIOME_CUT_MIN || sample.mesa() < TOP_MESA_MIN);
    }

    public boolean floor(Sample sample) {
        return sample.mesa() >= 0.999 && sample.cut() >= 0.999 && sample.room() >= FLOOR_MARGIN;
    }

    double floorSurface() {
        return TerrainShape.surfaceFor(baseY + floorLift);
    }

    public int floorY() {
        return (int) Math.floor(floorSurface());
    }

    public int groundY() {
        return (int) Math.floor(TerrainShape.surfaceFor(baseY));
    }

    public BlockState band(NormalNoise noise, int px, int py, int pz) {
        BlockState[] table = bands();
        double shifted = py + tiltX * (px - x) + tiltZ * (pz - z) + 1.2 * DesertField.noise(noise, px, pz, 80, 61);
        int index = Mth.floor(shifted) - (groundY() - BAND_BELOW);
        return table[Mth.clamp(index, 0, table.length - 1)];
    }

    private BlockState[] bands() {
        BlockState[] table = this.bands;
        if (table == null) {
            RandomSource random = new XoroshiroRandomSource(seed ^ 0x3C6EF372FE94F82BL, seed);
            BlockState[] palette = red ? RED_BANDS : DESERT_BANDS;
            table = new BlockState[BAND_BELOW + BAND_ABOVE];
            BlockState previous = null;
            int at = 0;
            while (at < table.length) {
                BlockState rock = palette[random.nextInt(palette.length)];
                if (rock == previous) {
                    continue;
                }
                int thickness = 1 + random.nextInt(rock.is(Blocks.SANDSTONE) || rock.is(Blocks.RED_SANDSTONE) ? 6 : 3);
                for (int k = 0; k < thickness && at < table.length; k++) {
                    table[at++] = rock;
                }
                previous = rock;
            }
            this.bands = table;
        }
        return table;
    }
}

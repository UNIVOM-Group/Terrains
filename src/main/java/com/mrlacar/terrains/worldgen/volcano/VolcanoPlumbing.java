package com.mrlacar.terrains.worldgen.volcano;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.ArrayList;
import java.util.List;

public final class VolcanoPlumbing {
    static final float CHAMBER_LOW = -40f;
    static final float CHAMBER_HIGH = -15f;
    public static final double SKIN = 1.6;
    static final double CHAMBER_LOBES = 0.3;
    static final double CHAMBER_GRAIN = 0.12;
    static final double CHAMBER_EDGE = 1 + CHAMBER_LOBES + CHAMBER_GRAIN;
    static final double ALONG = 0.18;
    static final double ALONG_FINE = 0.08;
    static final double ACROSS = 0.16;
    static final double ACROSS_FINE = 0.08;
    public static final double WIDEST = (1 + ALONG + ALONG_FINE) * (1 + ACROSS + ACROSS_FINE);
    static final double NARROWEST = 2.5;
    public static final int DIKE_COVER = 3;
    private static final BlockState LAVA = Blocks.LAVA.defaultBlockState();
    private static final BlockState MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();
    private static final BlockState BASALT = Blocks.BASALT.defaultBlockState();

    private VolcanoPlumbing() {
    }

    static Volcano.Plumbing draw(RandomSource random) {
        float halfHeight = Mth.lerp(random.nextFloat(), 6f, 10f);
        float chamberRadius = Mth.lerp(random.nextFloat(), 13f, 22f);
        float chamberY = Mth.lerp(random.nextFloat(), CHAMBER_LOW + halfHeight, CHAMBER_HIGH - halfHeight);
        float offAngle = random.nextFloat() * Mth.TWO_PI;
        float off = random.nextFloat() * 12f;
        float conduit = Mth.lerp(random.nextFloat(), 3.5f, 5.5f);
        float wander = Mth.lerp(random.nextFloat(), 6f, 14f);
        float[] bends = new float[10];
        float most = 0;
        for (int i = 2; i < 8; i += 2) {
            bends[i] = random.nextFloat() * 2 - 1;
            bends[i + 1] = random.nextFloat() * 2 - 1;
            most = Math.max(most, (float) Math.hypot(bends[i], bends[i + 1]));
        }
        for (int i = 2; i < 8; i++) {
            bends[i] /= Math.max(0.2f, most);
        }
        List<Volcano.Dike> dikes = new ArrayList<>();
        int dikeCount = 2 + random.nextInt(3);
        float start = random.nextFloat() * Mth.TWO_PI;
        for (int i = 0; i < dikeCount; i++) {
            float angle = start + i * Mth.TWO_PI / dikeCount + (random.nextFloat() - 0.5f) * 0.8f;
            float bottom = chamberY - 0.5f * halfHeight + random.nextFloat() * 20f;
            dikes.add(new Volcano.Dike(angle, (random.nextFloat() - 0.5f) * 0.3f, Mth.lerp(random.nextFloat(), 25f, 60f), Mth.lerp(random.nextFloat(), 1.5f, 4f),
                    bottom, bottom + Mth.lerp(random.nextFloat(), 40f, 120f)));
        }
        List<Volcano.Sill> sills = new ArrayList<>();
        int sillCount = random.nextInt(3);
        for (int i = 0; i < sillCount; i++) {
            float angle = random.nextFloat() * Mth.TWO_PI;
            float sillRadius = Mth.lerp(random.nextFloat(), 10f, 22f);
            float reach = 0.7f * sillRadius;
            sills.add(new Volcano.Sill(Mth.cos(angle) * reach, chamberY + halfHeight + Mth.lerp(random.nextFloat(), 8f, 45f), Mth.sin(angle) * reach,
                    sillRadius, Mth.lerp(random.nextFloat(), 1.5f, 3.5f)));
        }
        return new Volcano.Plumbing(Mth.cos(offAngle) * off, chamberY, Mth.sin(offAngle) * off, chamberRadius, halfHeight, conduit, wander, bends,
                dikes, sills);
    }

    public static double chamberTop(Volcano.Plumbing p) {
        return p.chamberY() + p.chamberHeight();
    }

    public static int conduitBottom(Volcano.Plumbing p) {
        return Mth.floor(p.chamberY());
    }

    public static double[] centre(Volcano volcano, double y) {
        Volcano.Plumbing p = volcano.plumbing();
        double bottom = chamberTop(p) - 2;
        double top = volcano.lavaTop();
        double t = Mth.clamp((y - bottom) / Math.max(1, top - bottom), 0, 1);
        double ventX = volcano.innerCone() == null ? 0 : volcano.innerCone().dx();
        double ventZ = volcano.innerCone() == null ? 0 : volcano.innerCone().dz();
        double x = Mth.lerp(t, p.chamberX(), ventX);
        double z = Mth.lerp(t, p.chamberZ(), ventZ);
        float[] bends = p.bends();
        int n = bends.length / 2;
        double k = t * (n - 1);
        int i = Mth.clamp((int) Math.floor(k), 0, n - 2);
        double f = k - i;
        double envelope = Math.sin(Math.PI * t);
        x += p.wander() * envelope * catmullRom(bends, i, f, 0);
        z += p.wander() * envelope * catmullRom(bends, i, f, 1);
        return new double[]{x, z};
    }

    private static double catmullRom(float[] bends, int i, double f, int axis) {
        int n = bends.length / 2;
        double p0 = bends[2 * Math.max(0, i - 1) + axis];
        double p1 = bends[2 * i + axis];
        double p2 = bends[2 * Math.min(n - 1, i + 1) + axis];
        double p3 = bends[2 * Math.min(n - 1, i + 2) + axis];
        return 0.5 * (2 * p1 + (-p0 + p2) * f + (2 * p0 - 5 * p1 + 4 * p2 - p3) * f * f + (-p0 + 3 * p1 - 3 * p2 + p3) * f * f * f);
    }

    public static double conduitRadius(Volcano.Plumbing p, double y, double angle) {
        double along = 1 + ALONG * Math.sin(y / 11.0 + p.chamberX()) + ALONG_FINE * Math.sin(y / 5.3 + p.chamberZ());
        double across = 1 + ACROSS * Math.cos(2 * angle - y / 13.0 - p.chamberY()) + ACROSS_FINE * Math.cos(3 * angle - y / 17.0 + p.wander());
        return Math.max(NARROWEST, p.conduitRadius() * along * across);
    }

    public static double reach(Volcano volcano) {
        Volcano.Plumbing p = volcano.plumbing();
        double centre = Math.max(Math.hypot(p.chamberX(), p.chamberZ()), volcano.innerCone() == null ? 0 : Math.hypot(volcano.innerCone().dx(),
                volcano.innerCone().dz())) + 1.2 * p.wander();
        double most = Math.hypot(p.chamberX(), p.chamberZ()) + p.chamberRadius() * Math.sqrt(CHAMBER_EDGE) + 2;
        most = Math.max(most, centre + p.conduitRadius() * WIDEST + 2);
        for (Volcano.Dike dike : p.dikes()) {
            most = Math.max(most, centre + dike.length() + Math.abs(dike.tilt()) * (dike.top() - dike.bottom()) + dike.thickness() + 2);
        }
        for (Volcano.Sill sill : p.sills()) {
            most = Math.max(most, centre + Math.hypot(sill.dx(), sill.dz()) + sill.radius() + 2);
        }
        return most;
    }

    public static int lowest(Volcano.Plumbing p) {
        double low = p.chamberY() - p.chamberHeight() * Math.sqrt(CHAMBER_EDGE) - 1;
        for (Volcano.Dike dike : p.dikes()) {
            low = Math.min(low, dike.bottom());
        }
        for (Volcano.Sill sill : p.sills()) {
            low = Math.min(low, sill.y() - sill.thickness());
        }
        return Mth.floor(low);
    }

    public static int highest(Volcano.Plumbing p) {
        double high = chamberTop(p) + 1;
        for (Volcano.Dike dike : p.dikes()) {
            high = Math.max(high, dike.top());
        }
        for (Volcano.Sill sill : p.sills()) {
            high = Math.max(high, sill.y() + sill.thickness());
        }
        return Mth.ceil(high);
    }

    static void fill(ChunkAccess access, Volcano volcano, NormalNoise noise) {
        Volcano.Plumbing p = volcano.plumbing();
        ChunkPos chunk = access.getPos();
        double nearestX = Mth.clamp(volcano.x(), chunk.getMinBlockX(), chunk.getMaxBlockX()) - volcano.x();
        double nearestZ = Mth.clamp(volcano.z(), chunk.getMinBlockZ(), chunk.getMaxBlockZ()) - volcano.z();
        double reach = reach(volcano);
        if (nearestX * nearestX + nearestZ * nearestZ > reach * reach) {
            return;
        }
        int bottom = Math.max(access.getMinBuildHeight() + 5, lowest(p));
        int lavaTop = Math.min(volcano.lavaTop(), access.getMaxBuildHeight() - 1);
        int highest = Math.min(Math.max(lavaTop, highest(p)), access.getMaxBuildHeight() - 1);
        int conduitBottom = conduitBottom(p);
        double[][] centres = new double[Math.max(1, lavaTop - conduitBottom + 1)][];
        for (int y = conduitBottom; y <= lavaTop; y++) {
            centres[y - conduitBottom] = centre(volcano, y);
        }
        double[] dikeCos = new double[p.dikes().size()];
        double[] dikeSin = new double[p.dikes().size()];
        for (int i = 0; i < dikeCos.length; i++) {
            dikeCos[i] = Math.cos(p.dikes().get(i).angle());
            dikeSin[i] = Math.sin(p.dikes().get(i).angle());
        }
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = chunk.getMinBlockX() + x;
                int blockZ = chunk.getMinBlockZ() + z;
                double dx = blockX - volcano.x();
                double dz = blockZ - volcano.z();
                if (dx * dx + dz * dz > reach * reach) {
                    continue;
                }
                int ground = access.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
                int top = Math.min(Math.max(ground, lavaTop), highest);
                for (int y = bottom; y <= top; y++) {
                    LevelChunkSection section = access.getSection(access.getSectionIndex(y));
                    BlockState old = section.getBlockState(x, y & 15, z);
                    if (old.is(Blocks.BEDROCK)) {
                        continue;
                    }
                    BlockState state = pick(volcano, p, noise, dx, y, dz, blockX, blockZ, ground, lavaTop, conduitBottom, centres, dikeCos, dikeSin, old);
                    if (state != null) {
                        section.setBlockState(x, y & 15, z, state);
                    }
                }
            }
        }
    }

    private static BlockState pick(Volcano volcano, Volcano.Plumbing p, NormalNoise noise, double dx, int y, double dz, int blockX, int blockZ, int ground,
                                   int lavaTop, int conduitBottom, double[][] centres, double[] dikeCos, double[] dikeSin, BlockState old) {
        boolean wall = false;
        if (y >= conduitBottom && y <= lavaTop) {
            int i = y - conduitBottom;
            double[] c = centres[i];
            double[] up = centres[Math.min(i + 1, centres.length - 1)];
            double widest = p.conduitRadius() * WIDEST;
            double cx = dx - c[0];
            double cz = dz - c[1];
            double ux = dx - up[0];
            double uz = dz - up[1];
            double r2 = cx * cx + cz * cz;
            double u2 = ux * ux + uz * uz;
            if (r2 < widest * widest || u2 < widest * widest) {
                double r = Math.sqrt(r2);
                double u = Math.sqrt(u2);
                double radius = r2 < widest * widest ? conduitRadius(p, y, Math.atan2(cz, cx)) : 0;
                double upper = u2 < widest * widest ? conduitRadius(p, y + 1, Math.atan2(uz, ux)) : 0;
                boolean inside = r < radius || u < upper;
                if (inside && (y > ground || r < radius - SKIN || u < upper - SKIN)) {
                    return LAVA;
                }
                wall = inside;
            }
        }
        double ex = dx - p.chamberX();
        double ey = y - p.chamberY();
        double ez = dz - p.chamberZ();
        double chamber = (ex * ex + ez * ez) / (p.chamberRadius() * p.chamberRadius()) + ey * ey / (p.chamberHeight() * p.chamberHeight());
        if (chamber < CHAMBER_EDGE) {
            double edge = 1 + CHAMBER_LOBES * noise.getValue(blockX * 1.5, y * 1.5 + 2500.0, blockZ * 1.5)
                    + CHAMBER_GRAIN * noise.getValue(blockX * 5.0, y * 5.0 + 2000.0, blockZ * 5.0);
            if (chamber < edge) {
                double depth = (Math.sqrt(edge) - Math.sqrt(chamber)) * Math.min(p.chamberRadius(), p.chamberHeight());
                return depth > SKIN ? LAVA : skin(noise, blockX, y, blockZ);
            }
        }
        if (wall) {
            return skin(noise, blockX, y, blockZ);
        }
        if (y > ground - DIKE_COVER || old.isAir() || !old.getFluidState().isEmpty()) {
            return null;
        }
        double[] c = centres[Mth.clamp(y - conduitBottom, 0, centres.length - 1)];
        double ox = dx - c[0];
        double oz = dz - c[1];
        for (int i = 0; i < dikeCos.length; i++) {
            Volcano.Dike dike = p.dikes().get(i);
            if (y < dike.bottom() || y > dike.top()) {
                continue;
            }
            double along = ox * dikeCos[i] + oz * dikeSin[i];
            if (along < 0 || along > dike.length()) {
                continue;
            }
            double across = -ox * dikeSin[i] + oz * dikeCos[i] - dike.tilt() * (y - dike.bottom());
            double half = 0.5 * dike.thickness() * (1 - 0.6 * along / dike.length());
            if (Math.abs(across) < half * 1.35 && Math.abs(across) < half * (1 + 0.35 * noise.getValue(blockX * 3.0, y * 3.0 + 3000.0, blockZ * 3.0))) {
                return dikeRock(noise, blockX, y, blockZ);
            }
        }
        for (Volcano.Sill sill : p.sills()) {
            double off = Math.abs(y - sill.y());
            if (off > sill.thickness()) {
                continue;
            }
            double sx = ox - sill.dx();
            double sz = oz - sill.dz();
            double d2 = (sx * sx + sz * sz) / (sill.radius() * sill.radius());
            if (d2 >= 1) {
                continue;
            }
            double half = 0.5 * sill.thickness() * (1 - d2) * (1 + 0.3 * noise.getValue(blockX * 3.0, 4000.0, blockZ * 3.0));
            if (off < half) {
                return dikeRock(noise, blockX, y, blockZ);
            }
        }
        return null;
    }

    private static BlockState skin(NormalNoise noise, int x, int y, int z) {
        return noise.getValue(x * 5.0, y * 5.0 + 5000.0, z * 5.0) > 0.25 ? BASALT : MAGMA;
    }

    private static BlockState dikeRock(NormalNoise noise, int x, int y, int z) {
        return noise.getValue(x * 4.0, y * 4.0 + 6000.0, z * 4.0) > 0.35 ? BASALT : MAGMA;
    }
}

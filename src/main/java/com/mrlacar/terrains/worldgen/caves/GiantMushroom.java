package com.mrlacar.terrains.worldgen.caves;

import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

public record GiantMushroom(double x, double z, int base, int height, double leanX, double leanZ, double stem, double cap, int dome, boolean red,
                            int roots, long salt) {
    private static final BlockState STEM = Blocks.MUSHROOM_STEM.defaultBlockState();
    private static final BlockState BROWN = Blocks.BROWN_MUSHROOM_BLOCK.defaultBlockState().setValue(HugeMushroomBlock.DOWN, false);
    private static final BlockState RED = Blocks.RED_MUSHROOM_BLOCK.defaultBlockState().setValue(HugeMushroomBlock.DOWN, false);
    private static final BlockState LIGHT = Blocks.SHROOMLIGHT.defaultBlockState();
    private static final BlockState MYCELIUM = Blocks.MYCELIUM.defaultBlockState();
    private static final double FLARE = 1.3;
    private static final double ROOT_REACH = 6.5;
    private static final double GILLS = 0.09;
    private static final double BELL_LIGHTS = 0.14;
    private static final double MYCELIUM_SHARE = 0.55;
    private static final double SKIRT_FROM = 0.74;
    private static final double RIM_FROM = 0.86;
    private static final int SINK = 32;
    private static final double TAU = Math.PI * 2;

    public interface Canvas {
        BlockState get(int x, int y, int z);

        void set(int x, int y, int z, BlockState state);
    }

    public GiantMushroom withHeight(int height) {
        return new GiantMushroom(x, z, base, height, leanX, leanZ, stem, cap, dome, red, roots, salt);
    }

    public GiantMushroom withCap(double cap) {
        return new GiantMushroom(x, z, base, height, leanX, leanZ, stem, cap, dome, red, roots, salt);
    }

    public double reach() {
        return Math.max(cap * 1.13 + Math.hypot(leanX, leanZ), stem + ROOT_REACH) + 1.5;
    }

    public int capY() {
        return base + height;
    }

    public int top() {
        return capY() + dome + 1;
    }

    public double centreX(int h) {
        double t = Mth.clamp(h / (double) height, 0, 1);
        return x + leanX * t * t;
    }

    public double centreZ(int h) {
        double t = Mth.clamp(h / (double) height, 0, 1);
        return z + leanZ * t * t;
    }

    public double rootAngle(int i) {
        return TAU * (i + 0.55 * unit(i, 1)) / roots;
    }

    public double rootLength(int i) {
        return stem + 2.5 + (ROOT_REACH - 2.5) * unit(i, 2) * Math.min(1, stem);
    }

    public double capRadius(double angle) {
        return cap * (1 + 0.07 * Math.sin(3 * angle + 6 * unit(0, 3)) + 0.05 * Math.sin(5 * angle + 6 * unit(0, 4)));
    }

    public int surfaceOffset(double q) {
        if (red) {
            return (int) Math.round(dome * (1 - Math.pow(q, 2.2)));
        }
        return (int) Math.round(dome * (1 - q * q)) - (q > RIM_FROM ? 1 : 0);
    }

    public int undersideOffset(double q) {
        if (red) {
            int from = surfaceOffset(q) - (q < 0.5 ? 1 : 0);
            if (q > SKIRT_FROM) {
                from = Math.min(from, -(int) Math.round(2.2 * (q - SKIRT_FROM) / (1 - SKIRT_FROM)));
            }
            return from;
        }
        return surfaceOffset(q) - (q < 0.6 ? 1 : 0);
    }

    public int lowestOffset(double q) {
        return undersideOffset(q) - 1;
    }

    public void draw(Canvas canvas, int minX, int minZ, int maxX, int maxZ) {
        int reach = Mth.ceil(reach());
        if (x + reach < minX || x - reach > maxX + 1 || z + reach < minZ || z - reach > maxZ + 1) {
            return;
        }
        mycelium(canvas, minX, minZ, maxX, maxZ);
        roots(canvas, minX, minZ, maxX, maxZ);
        trunk(canvas, minX, minZ, maxX, maxZ);
        if (red) {
            bell(canvas, minX, minZ, maxX, maxZ);
        } else {
            flat(canvas, minX, minZ, maxX, maxZ);
        }
    }

    private void mycelium(Canvas canvas, int minX, int minZ, int maxX, int maxZ) {
        double reach = Math.max(stem + 2, cap * MYCELIUM_SHARE);
        for (int bx = Math.max(minX, Mth.floor(x - reach)); bx <= Math.min(maxX, Mth.ceil(x + reach)); bx++) {
            for (int bz = Math.max(minZ, Mth.floor(z - reach)); bz <= Math.min(maxZ, Mth.ceil(z + reach)); bz++) {
                double d = Math.hypot(bx + 0.5 - x, bz + 0.5 - z);
                if (d > reach || unit(bx, bz, 5) > 1.15 - d / reach) {
                    continue;
                }
                for (int y = base + 2; y >= base - 2; y--) {
                    BlockState state = canvas.get(bx, y, bz);
                    if (state.isAir() || state.canBeReplaced()) {
                        continue;
                    }
                    if ((state.is(BlockTags.DIRT) || state.is(BlockTags.BASE_STONE_OVERWORLD)) && !state.is(Blocks.MYCELIUM)) {
                        canvas.set(bx, y, bz, MYCELIUM);
                    }
                    break;
                }
            }
        }
    }

    private void roots(Canvas canvas, int minX, int minZ, int maxX, int maxZ) {
        for (int i = 0; i < roots; i++) {
            double angle = rootAngle(i);
            double length = rootLength(i);
            double ca = Math.cos(angle);
            double sa = Math.sin(angle);
            for (double s = stem * 0.6; s <= length; s += 0.5) {
                double q = s / length;
                double cx = x + ca * s;
                double cz = z + sa * s;
                double cy = base + 0.5 + 1.6 * Math.pow(1 - q, 1.8) - 0.7 * q;
                double r = Math.max(0.75, (0.95 - 0.45 * q) * Math.min(1.4, 0.6 + 0.35 * stem));
                ball(canvas, minX, minZ, maxX, maxZ, cx, cy, cz, r);
            }
        }
    }

    private void trunk(Canvas canvas, int minX, int minZ, int maxX, int maxZ) {
        for (int h = -2; h < height + dome - 1; h++) {
            double cx = centreX(h);
            double cz = centreZ(h);
            double flare = Math.max(0, 1 - Math.max(0, h) / 4.0);
            double r = stem + FLARE * flare * flare * Math.min(1, stem);
            int y = base + h;
            for (int bx = Math.max(minX, Mth.floor(cx - r)); bx <= Math.min(maxX, Mth.ceil(cx + r)); bx++) {
                for (int bz = Math.max(minZ, Mth.floor(cz - r)); bz <= Math.min(maxZ, Mth.ceil(cz + r)); bz++) {
                    double dx = bx + 0.5 - cx;
                    double dz = bz + 0.5 - cz;
                    if (dx * dx + dz * dz > r * r) {
                        continue;
                    }
                    put(canvas, bx, y, bz, STEM);
                    if (h == -2) {
                        sink(canvas, bx, y - 1, bz);
                    }
                }
            }
        }
    }

    private static void sink(Canvas canvas, int x, int y, int z) {
        for (int k = 0; k < SINK; k++) {
            BlockState old = canvas.get(x, y - k, z);
            if (old.getFluidState().is(Fluids.LAVA) || old.blocksMotion() && old.getFluidState().isEmpty()) {
                return;
            }
            canvas.set(x, y - k, z, STEM);
        }
    }

    private void flat(Canvas canvas, int minX, int minZ, int maxX, int maxZ) {
        double cx = centreX(height);
        double cz = centreZ(height);
        int capY = capY();
        int reach = Mth.ceil(cap * 1.13) + 1;
        double inner = (stem + 1.2) / cap;
        for (int bx = Math.max(minX, Mth.floor(cx - reach)); bx <= Math.min(maxX, Mth.ceil(cx + reach)); bx++) {
            for (int bz = Math.max(minZ, Mth.floor(cz - reach)); bz <= Math.min(maxZ, Mth.ceil(cz + reach)); bz++) {
                double dx = bx + 0.5 - cx;
                double dz = bz + 0.5 - cz;
                double q = Math.sqrt(dx * dx + dz * dz) / capRadius(Math.atan2(dz, dx));
                if (q > 1) {
                    continue;
                }
                int surface = capY + surfaceOffset(q);
                int underside = capY + undersideOffset(q);
                for (int y = underside; y <= surface; y++) {
                    put(canvas, bx, y, bz, BROWN);
                }
                if (q > inner && q < 0.85 && unit(bx, bz, 6) < GILLS) {
                    put(canvas, bx, underside - 1, bz, LIGHT);
                }
            }
        }
    }

    private void bell(Canvas canvas, int minX, int minZ, int maxX, int maxZ) {
        double cx = centreX(height);
        double cz = centreZ(height);
        int capY = capY();
        int reach = Mth.ceil(cap * 1.13) + 1;
        for (int bx = Math.max(minX, Mth.floor(cx - reach)); bx <= Math.min(maxX, Mth.ceil(cx + reach)); bx++) {
            for (int bz = Math.max(minZ, Mth.floor(cz - reach)); bz <= Math.min(maxZ, Mth.ceil(cz + reach)); bz++) {
                double dx = bx + 0.5 - cx;
                double dz = bz + 0.5 - cz;
                double q = Math.sqrt(dx * dx + dz * dz) / capRadius(Math.atan2(dz, dx));
                if (q > 1) {
                    continue;
                }
                int outer = capY + surfaceOffset(q);
                int from = capY + undersideOffset(q);
                for (int y = from; y <= outer; y++) {
                    put(canvas, bx, y, bz, RED);
                }
                if (q < 0.62 && q * cap > stem + 0.8 && unit(bx, bz, 7) < BELL_LIGHTS) {
                    put(canvas, bx, from - 1, bz, LIGHT);
                }
            }
        }
    }

    private void ball(Canvas canvas, int minX, int minZ, int maxX, int maxZ, double cx, double cy, double cz, double r) {
        for (int bx = Math.max(minX, Mth.floor(cx - r)); bx <= Math.min(maxX, Mth.ceil(cx + r)); bx++) {
            for (int bz = Math.max(minZ, Mth.floor(cz - r)); bz <= Math.min(maxZ, Mth.ceil(cz + r)); bz++) {
                for (int y = Mth.floor(cy - r); y <= Mth.ceil(cy + r); y++) {
                    double dx = bx + 0.5 - cx;
                    double dy = y + 0.5 - cy;
                    double dz = bz + 0.5 - cz;
                    if (dx * dx + dy * dy + dz * dz <= r * r) {
                        put(canvas, bx, y, bz, STEM);
                    }
                }
            }
        }
    }

    private static void put(Canvas canvas, int x, int y, int z, BlockState state) {
        BlockState old = canvas.get(x, y, z);
        if (old.isAir() || old.canBeReplaced() && !old.getFluidState().is(Fluids.LAVA) || old.is(BlockTags.REPLACEABLE_BY_TREES)
                || old.is(BlockTags.DIRT) || old.is(BlockTags.BASE_STONE_OVERWORLD) || old.is(Blocks.GRAVEL) || old.is(Blocks.CLAY)) {
            canvas.set(x, y, z, state);
        }
    }

    private double unit(int a, int b) {
        return CavernGardenFeature.unit(CavernGardenFeature.mix(salt, a, b));
    }

    private double unit(int a, int b, int c) {
        return CavernGardenFeature.unit(CavernGardenFeature.mix(salt ^ c * 0x632BE59BD9B4E019L, a, b));
    }
}

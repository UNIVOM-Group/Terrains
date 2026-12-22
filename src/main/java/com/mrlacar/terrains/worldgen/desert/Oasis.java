package com.mrlacar.terrains.worldgen.desert;

import com.mrlacar.terrains.worldgen.TerrainShape;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class Oasis {
    public static final double BIOME_UNTIL = 1.0;
    public static final double GREEN_UNTIL = 0.93;
    public static final double PAINT_UNTIL = 1.15;
    public static final int POOLS_MIN = 3;
    public static final int ROCKS_MIN = 5;
    static final double BEACH = 1.5;
    static final double LEVEL_OUT = 7;
    static final double CLAY_LEVEL_OUT = 4.5;
    static final int SMALL_ROCKS = 9;
    static final int BIG_ROCKS = 28;
    static final float WET_ROCKS = 0.45f;
    static final float STANDING_ROCKS = 0.14f;
    static final float EDGE_ROCKS = 0.85f;
    public static final double WELL_RADIUS_MIN = 3.5;
    public static final double WELL_RADIUS_MAX = 4.5;
    public static final double WELL_WITHIN = 0.45;
    public static final double WELL_POOL_CLEAR = 9;
    public static final double WELL_ROCK_CLEAR = 3;
    static final int WELL_TRIES = 96;
    private static final long WELL_SALT = 0x2F7A1C93D54E6B08L;

    public record Well(double x, double z, double radius) {
    }

    public record Pool(double x, double z, float radius, float wobble, float phase, int depth, int level, boolean clay) {
        public double rho(double px, double pz) {
            double dx = px - x;
            double dz = pz - z;
            double angle = Math.atan2(dz, dx);
            return Math.sqrt(dx * dx + dz * dz) / (radius * (1 + wobble * Math.cos(2 * angle - phase)));
        }

        public double reach() {
            return radius * (1 + Math.abs(wobble));
        }

        double past(double px, double pz) {
            return (rho(px, pz) - 1) * radius;
        }

        boolean within(double px, double pz, double out) {
            double dx = px - x;
            double dz = pz - z;
            double far = reach() * (1 + out / radius) + 1;
            return dx * dx + dz * dz <= far * far;
        }
    }

    public record Rock(double x, double z, float radius, float height, float turn, boolean mossy) {
        double reach() {
            return radius * 1.4 + 1;
        }

        boolean touches(ChunkPos chunk) {
            double reach = reach();
            return x + reach >= chunk.getMinBlockX() && x - reach <= chunk.getMaxBlockX() + 1 && z + reach >= chunk.getMinBlockZ()
                    && z - reach <= chunk.getMaxBlockZ() + 1;
        }
    }

    public final int x;
    public final int z;
    public final float radius;
    public final boolean red;
    public final boolean big;
    public final boolean canyon;
    public final Pool[] pools;
    public final Rock[] rocks;
    @Nullable
    public final Well well;
    public final long seed;
    private final OasisShape shape;

    Oasis(int x, int z, float radius, OasisShape shape, boolean red, boolean big, boolean canyon, List<Pool> pools, long seed) {
        this.x = x;
        this.z = z;
        this.radius = radius;
        this.shape = shape;
        this.red = red;
        this.big = big;
        this.canyon = canyon;
        this.pools = pools.toArray(Pool[]::new);
        this.seed = seed;
        this.rocks = rocks(RandomSource.create(seed ^ 0x3C6EF372FE94F82BL));
        this.well = big ? well(RandomSource.create(seed ^ WELL_SALT)) : null;
    }

    @Nullable
    private Well well(RandomSource random) {
        double size = Mth.lerp(random.nextDouble(), WELL_RADIUS_MIN, WELL_RADIUS_MAX);
        for (int i = 0; i < WELL_TRIES; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double far = WELL_WITHIN * this.radius * Math.sqrt(random.nextDouble());
            double px = this.x + 0.5 + Math.cos(angle) * far;
            double pz = this.z + 0.5 + Math.sin(angle) * far;
            if (rho(px, pz) > WELL_WITHIN) {
                continue;
            }
            boolean clear = true;
            for (Pool pool : this.pools) {
                if (pool.past(px, pz) < size + WELL_POOL_CLEAR) {
                    clear = false;
                    break;
                }
            }
            for (Rock rock : this.rocks) {
                if (clear && Math.hypot(rock.x() - px, rock.z() - pz) < rock.reach() + size + WELL_ROCK_CLEAR) {
                    clear = false;
                }
            }
            if (clear) {
                return new Well(px, pz, size);
            }
        }
        return null;
    }

    private Rock[] rocks(RandomSource random) {
        int wanted = this.big ? BIG_ROCKS + random.nextInt(13) : SMALL_ROCKS + random.nextInt(6);
        List<Rock> made = new ArrayList<>(wanted);
        for (int i = 0; i < wanted * 6 && made.size() < wanted; i++) {
            float kind = random.nextFloat();
            double angle = random.nextDouble() * Math.PI * 2;
            double amount = random.nextDouble();
            float size = random.nextFloat();
            float rockRadius = Mth.lerp(size * size, 0.9f, 2.5f);
            float height = Math.max(0.8f, rockRadius * Mth.lerp(random.nextFloat(), 0.6f, 1.1f));
            float turn = random.nextFloat() * Mth.TWO_PI;
            boolean mossy = kind < WET_ROCKS || random.nextFloat() < 0.35f;
            double px;
            double pz;
            boolean standing = false;
            if (kind < WET_ROCKS) {
                Pool near = this.pools[random.nextInt(this.pools.length)];
                standing = kind < STANDING_ROCKS && !near.clay();
                double wide = near.radius() * (1 + near.wobble() * Math.cos(2 * angle - near.phase()));
                double far = standing ? wide - 0.2 - 1.6 * amount : wide + rockRadius + 0.6 + 2.5 * amount;
                px = near.x() + Math.cos(angle) * far;
                pz = near.z() + Math.sin(angle) * far;
            } else {
                double target = kind < EDGE_ROCKS ? Mth.lerp(amount, 0.8, 1.08) : 0.85 * Math.sqrt(amount);
                double far = 0;
                while (far < 2 * this.radius && rho(this.x + Math.cos(angle) * far, this.z + Math.sin(angle) * far) < target) {
                    far += 1;
                }
                px = this.x + Math.cos(angle) * far;
                pz = this.z + Math.sin(angle) * far;
            }
            if (rho(px, pz) > PAINT_UNTIL - 0.04 || !clear(made, px, pz, rockRadius, standing)) {
                continue;
            }
            made.add(new Rock(px, pz, rockRadius, height, turn, mossy));
        }
        return made.toArray(Rock[]::new);
    }

    private boolean clear(List<Rock> made, double px, double pz, float rockRadius, boolean standing) {
        for (Pool pool : this.pools) {
            if (!(standing && !pool.clay()) && pool.past(px, pz) < rockRadius + 0.4) {
                return false;
            }
        }
        for (Rock rock : made) {
            if (Math.hypot(rock.x() - px, rock.z() - pz) < rock.radius() + rockRadius + 1) {
                return false;
            }
        }
        return true;
    }

    public double rho(double px, double pz) {
        return this.shape.rho(px, pz);
    }

    public int biomeCorners(int px, int pz) {
        int fromX = px - 2 >> 2 << 2;
        int fromZ = pz - 2 >> 2 << 2;
        int inside = 0;
        for (int dz = 0; dz <= 4; dz += 4) {
            for (int dx = 0; dx <= 4; dx += 4) {
                inside += rho(fromX + dx, fromZ + dz) <= BIOME_UNTIL ? 1 : 0;
            }
        }
        return inside;
    }

    public double across() {
        return this.shape.across();
    }

    public int ponds(boolean clay) {
        int count = 0;
        for (int i = 0; i < this.pools.length; i++) {
            Pool pool = this.pools[i];
            boolean counted = pool.clay() == clay;
            for (int j = 0; j < i && counted; j++) {
                Pool other = this.pools[j];
                counted = other.level() != pool.level() || Math.hypot(other.x() - pool.x(), other.z() - pool.z()) >= other.reach() + pool.reach();
            }
            count += counted ? 1 : 0;
        }
        return count;
    }

    double ledge(NormalNoise noise, double px, double pz, double rho) {
        return this.shape.ledge(noise, px, pz, rho);
    }

    static double settle(Iterable<Pool> pools, double surface, double px, double pz) {
        double settled = surface;
        for (Pool pool : pools) {
            double out = pool.clay() ? CLAY_LEVEL_OUT : LEVEL_OUT;
            if (!pool.within(px, pz, out)) {
                continue;
            }
            double past = pool.past(px, pz);
            if (past < out) {
                double t = Mth.clamp((past - BEACH) / (out - BEACH), 0, 1);
                settled = Mth.lerp(1 - t * t * (3 - 2 * t), settled, pool.level() + 0.6);
            }
        }
        return settled;
    }

    double lift(NormalNoise noise, double px, double pz, double base) {
        double natural = TerrainShape.surfaceFor(base);
        double surface = settle(Arrays.asList(this.pools), this.shape.surface(noise, px, pz, natural), px, pz);
        return surface == natural ? 0 : TerrainShape.baseFor(surface) - base;
    }

    public double reach() {
        return this.shape.reach();
    }

    double limit() {
        return this.shape.limit();
    }

    public boolean touches(ChunkPos chunk) {
        double reach = reach();
        double nearestX = Math.max(chunk.getMinBlockX(), Math.min(x, chunk.getMaxBlockX()));
        double nearestZ = Math.max(chunk.getMinBlockZ(), Math.min(z, chunk.getMaxBlockZ()));
        return (nearestX - x) * (nearestX - x) + (nearestZ - z) * (nearestZ - z) <= reach * reach;
    }

    List<Pool> poolsTouching(ChunkPos chunk, double out) {
        List<Pool> found = new ArrayList<>();
        for (Pool pool : this.pools) {
            double far = pool.reach() * (1 + out / pool.radius()) + 1;
            if (pool.x() + far >= chunk.getMinBlockX() && pool.x() - far <= chunk.getMaxBlockX() + 1 && pool.z() + far >= chunk.getMinBlockZ()
                    && pool.z() - far <= chunk.getMaxBlockZ() + 1) {
                found.add(pool);
            }
        }
        return found;
    }

    List<Rock> rocksTouching(ChunkPos chunk) {
        List<Rock> found = new ArrayList<>();
        for (Rock rock : this.rocks) {
            if (rock.touches(chunk)) {
                found.add(rock);
            }
        }
        return found;
    }
}

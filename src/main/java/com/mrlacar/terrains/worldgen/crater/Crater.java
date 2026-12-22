package com.mrlacar.terrains.worldgen.crater;

import net.minecraft.util.Mth;

public final class Crater {
    public record Pit(double x, double z, double radius, double floor, double crest, double rise, double fragment) {
    }

    public record Pool(double x, double z, double radius, int level, double depth) {
    }

    public record Island(double x, double y, double z, double radius, double depth, double stretch, double angle, double fungusX, double fungusZ, int fungus,
                         int ground, int scar, int salt) {
        public double reach() {
            return radius * (1 + stretch) * 1.25 + 3;
        }
    }

    public record Fungus(double x, double z, int ground, int height, int cap, double stem, double leanX, double leanZ, int salt) {
        public int capY() {
            return ground + height;
        }

        public double centreX(double h) {
            double q = Mth.clamp(h / height, 0, 1);
            return x + leanX * q * q;
        }

        public double centreZ(double h) {
            double q = Mth.clamp(h / height, 0, 1);
            return z + leanZ * q * q;
        }

        public double reach() {
            return Math.max(cap + 1.5, stem + 7) + Math.hypot(leanX, leanZ);
        }
    }

    public record Fissure(double[] xs, double[] zs, double width, double depth, int[] ventX, int[] ventZ, int salt) {
        public double gap(double px, double pz, double[] along) {
            return path(xs, zs, px, pz, along);
        }
    }

    public record Plate(double x, double z, double angle, double length, double width, double thick, double raise, int salt) {
        public double along(double px, double pz) {
            return (px - x) * Math.cos(angle) + (pz - z) * Math.sin(angle);
        }

        public double side(double px, double pz) {
            return -(px - x) * Math.sin(angle) + (pz - z) * Math.cos(angle);
        }

        public boolean covers(double px, double pz, double margin) {
            double s = along(px, pz);
            return s > -margin && s < length * 1.15 + margin && Math.abs(side(px, pz)) < width * 0.6 + margin;
        }

        public double reach() {
            return Math.hypot(length * 1.15, width * 0.6) + 2;
        }
    }

    public record Piece(double x, double y, double z, double radius, double stretch, double angle, int salt) {
        public double reach() {
            return radius * (1 + stretch) * 1.3 + 1;
        }
    }

    public record Root(double[] xs, double[] zs, double width, double tip, int salt) {
        public double gap(double px, double pz, double[] along) {
            return path(xs, zs, px, pz, along);
        }

        public double halfWidth(double t) {
            return 0.5 * Mth.lerp(t, width, tip);
        }
    }

    public record Cluster(double x, double z, double size, int salt) {
        public double reach() {
            return 1.5 + 0.5 * size;
        }
    }

    public static final class Meteor {
        public final double x;
        public final double y;
        public final double z;
        public final double yaw;
        public final double pitch;
        public final double along;
        public final double across;
        public final double up;
        public final double ground;
        public final double cleft;
        public final double cleftShift;
        public final double[] facets;
        public final int salt;
        final double ca;
        final double sa;
        final double cp;
        final double sp;
        public final double footX;
        public final double footZ;
        public final double footAlong;
        public final double footAcross;
        public final double spanAlong;
        public final double top;
        public final double bottom;

        Meteor(double x, double y, double z, double yaw, double pitch, double along, double across, double up, double ground, double cleft, double cleftShift,
               double[] facets, int salt) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
            this.along = along;
            this.across = across;
            this.up = up;
            this.ground = ground;
            this.cleft = cleft;
            this.cleftShift = cleftShift;
            this.facets = facets;
            this.salt = salt;
            this.ca = Math.cos(yaw);
            this.sa = Math.sin(yaw);
            this.cp = Math.cos(pitch);
            this.sp = Math.sin(pitch);
            double h = ground - y;
            double p = cp * cp / (along * along) + sp * sp / (up * up);
            double q = h * sp * cp * (1 / (up * up) - 1 / (along * along));
            double r = h * h * (sp * sp / (along * along) + cp * cp / (up * up));
            double k = Math.max(0.05, 1 - r + q * q / p);
            double shift = -q / p;
            this.footX = x + ca * shift;
            this.footZ = z + sa * shift;
            this.footAlong = Math.sqrt(k / p);
            this.footAcross = across * Math.sqrt(k);
            this.spanAlong = Math.sqrt(along * cp * along * cp + up * sp * up * sp);
            double half = Math.sqrt(along * sp * along * sp + up * cp * up * cp);
            this.top = y + half;
            this.bottom = y - half;
        }

        public double localAlong(double px, double py, double pz) {
            double a = (px - x) * ca + (pz - z) * sa;
            return (a * cp - (py - y) * sp) / along;
        }

        public double localAcross(double px, double pz) {
            return (-(px - x) * sa + (pz - z) * ca) / across;
        }

        public double localUp(double px, double py, double pz) {
            double a = (px - x) * ca + (pz - z) * sa;
            return (a * sp + (py - y) * cp) / up;
        }

        public double gap(double px, double pz) {
            double dx = px - footX;
            double dz = pz - footZ;
            return ellipseGap(dx * ca + dz * sa, -dx * sa + dz * ca, footAlong, footAcross);
        }

        public double outline(double px, double pz) {
            double dx = px - x;
            double dz = pz - z;
            return ellipseGap(dx * ca + dz * sa, -dx * sa + dz * ca, spanAlong, across);
        }

        public double footRadius(double angle) {
            double c = Math.cos(angle - yaw);
            double s = Math.sin(angle - yaw);
            return 1 / Math.sqrt(c * c / (footAlong * footAlong) + s * s / (footAcross * footAcross));
        }

        public double outlineRadius(double angle) {
            double c = Math.cos(angle - yaw);
            double s = Math.sin(angle - yaw);
            return 1 / Math.sqrt(c * c / (spanAlong * spanAlong) + s * s / (across * across));
        }

        public double front(double px, double pz) {
            double dx = px - footX;
            double dz = pz - footZ;
            double a = dx * ca + dz * sa;
            double h = Math.hypot(dx, dz);
            return h < 1.0e-6 ? 1 : 0.5 + 0.5 * a / h;
        }

        public double reach() {
            return Math.max(spanAlong, across) * 1.25 + 2;
        }

        static double ellipseGap(double a, double b, double p, double q) {
            double f = Math.sqrt(a * a / (p * p) + b * b / (q * q));
            double grad = Math.sqrt(a * a / (p * p * p * p) + b * b / (q * q * q * q));
            if (grad < 1.0e-9) {
                return -Math.min(p, q);
            }
            return (f - 1) * f / grad;
        }
    }

    final double x;
    final double z;
    final double radius;
    final double floorRadius;
    final double floor;
    final double rimRise;
    final double ejecta;
    final double[] ring;
    final double crestMedian;
    final Pit[] pits;
    final Pool[] pools;
    final Meteor meteor;
    final Plate[] plates;
    final Fissure[] fissures;
    final Piece[] pieces;
    final Fungus[] fungi;
    final Root[] roots;
    final Cluster[] clusters;
    final Island[] islands;
    final boolean flat;
    final long seed;
    final double reach;
    final double mainReach;
    final double blastReach;
    final double outerReach;
    final double skyReach;

    Crater(double x, double z, double radius, double floorRadius, double floor, double rimRise, double ejecta, double[] ring, double crestMedian, Pit[] pits,
           Meteor meteor, boolean flat, long seed) {
        this(x, z, radius, floorRadius, floor, rimRise, ejecta, ring, crestMedian, pits, new Pool[0], meteor, new Plate[0], new Fissure[0], new Piece[0],
                new Fungus[0], new Root[0], new Cluster[0], new Island[0], flat, seed);
    }

    Crater(double x, double z, double radius, double floorRadius, double floor, double rimRise, double ejecta, double[] ring, double crestMedian, Pit[] pits,
           Pool[] pools, Meteor meteor, Plate[] plates, Fissure[] fissures, Piece[] pieces, Fungus[] fungi, Root[] roots, Cluster[] clusters, Island[] islands,
           boolean flat, long seed) {
        this.x = x;
        this.z = z;
        this.radius = radius;
        this.floorRadius = floorRadius;
        this.floor = floor;
        this.rimRise = rimRise;
        this.ejecta = ejecta;
        this.ring = ring;
        this.crestMedian = crestMedian;
        this.pits = pits;
        this.pools = pools;
        this.meteor = meteor;
        this.plates = plates;
        this.fissures = fissures;
        this.pieces = pieces;
        this.fungi = fungi;
        this.roots = roots;
        this.clusters = clusters;
        this.islands = islands;
        this.flat = flat;
        this.seed = seed;
        this.mainReach = radius * (1 + CraterField.RIM_WOBBLE) + ejecta + 2;
        double reach = this.mainReach;
        for (Pit pit : pits) {
            reach = Math.max(reach, Math.hypot(pit.x() - x, pit.z() - z) + pit.radius() * CraterField.PIT_REACH + 2);
        }
        this.reach = reach;
        this.blastReach = radius * CraterField.BLAST_SHARE * (1 + CraterField.BLAST_WOBBLE + CraterField.BLAST_RIPPLE) + 2;
        this.outerReach = Math.max(reach, this.blastReach);
        double sky = 8;
        for (Island island : islands) {
            sky = Math.max(sky, Math.hypot(island.x() - x, island.z() - z) + island.reach() + 2);
        }
        for (Fungus fungus : fungi) {
            sky = Math.max(sky, Math.hypot(fungus.x() - x, fungus.z() - z) + fungus.reach() + 2);
        }
        for (Pool pool : pools) {
            sky = Math.max(sky, Math.hypot(pool.x() - x, pool.z() - z) + 2);
        }
        this.skyReach = sky;
    }

    Crater with(Pool[] pools, Plate[] plates, Fissure[] fissures, Piece[] pieces, Fungus[] fungi, Root[] roots, Cluster[] clusters, Island[] islands) {
        return new Crater(x, z, radius, floorRadius, floor, rimRise, ejecta, ring, crestMedian, pits, pools, meteor, plates, fissures, pieces, fungi, roots,
                clusters, islands, flat, seed);
    }

    static double path(double[] xs, double[] zs, double px, double pz, double[] along) {
        double total = 0;
        for (int k = 1; k < xs.length; k++) {
            total += Math.hypot(xs[k] - xs[k - 1], zs[k] - zs[k - 1]);
        }
        total = Math.max(1.0e-6, total);
        double best = Double.MAX_VALUE;
        double walked = 0;
        for (int k = 0; k + 1 < xs.length; k++) {
            double ax = xs[k];
            double az = zs[k];
            double bx = xs[k + 1] - ax;
            double bz = zs[k + 1] - az;
            double length = Math.sqrt(bx * bx + bz * bz);
            double length2 = Math.max(1.0e-6, length * length);
            double s = Mth.clamp(((px - ax) * bx + (pz - az) * bz) / length2, 0, 1);
            double d = Math.hypot(px - ax - bx * s, pz - az - bz * s);
            if (d < best) {
                best = d;
                if (along != null) {
                    along[0] = (walked + s * length) / total;
                }
            }
            walked += length;
        }
        return best;
    }

    static double minOf(double[] values) {
        double m = values[0];
        for (double v : values) {
            m = Math.min(m, v);
        }
        return m;
    }

    static double maxOf(double[] values) {
        double m = values[0];
        for (double v : values) {
            m = Math.max(m, v);
        }
        return m;
    }

    public double x() {
        return this.x;
    }

    public double z() {
        return this.z;
    }

    public double radius() {
        return this.radius;
    }

    public double floorRadius() {
        return this.floorRadius;
    }

    public double floor() {
        return this.floor;
    }

    public double rimRise() {
        return this.rimRise;
    }

    public double ejecta() {
        return this.ejecta;
    }

    public double crestMedian() {
        return this.crestMedian;
    }

    public Pit[] pits() {
        return this.pits;
    }

    public Pool[] pools() {
        return this.pools;
    }

    public Meteor meteor() {
        return this.meteor;
    }

    public Plate[] plates() {
        return this.plates;
    }

    public Fissure[] fissures() {
        return this.fissures;
    }

    public Piece[] pieces() {
        return this.pieces;
    }

    public Fungus[] fungi() {
        return this.fungi;
    }

    public Root[] roots() {
        return this.roots;
    }

    public Cluster[] clusters() {
        return this.clusters;
    }

    public Island[] islands() {
        return this.islands;
    }

    public double blastReach() {
        return this.blastReach;
    }

    public double outerReach() {
        return this.outerReach;
    }

    public boolean flat() {
        return this.flat;
    }

    public double reach() {
        return this.reach;
    }

    public double mainReach() {
        return this.mainReach;
    }

    public long seed() {
        return this.seed;
    }

    double ground(double angle) {
        int n = this.ring.length;
        double t = (angle / (2 * Math.PI)) * n;
        t -= Math.floor(t / n) * n;
        int i = (int) Math.floor(t);
        double f = t - i;
        double a = this.ring[i % n];
        double b = this.ring[(i + 1) % n];
        return Mth.lerp(f * f * (3 - 2 * f), a, b);
    }

    public boolean touches(int minX, int minZ, int maxX, int maxZ) {
        double nearX = Mth.clamp(this.x, minX, maxX + 1);
        double nearZ = Mth.clamp(this.z, minZ, maxZ + 1);
        double dx = nearX - this.x;
        double dz = nearZ - this.z;
        return dx * dx + dz * dz <= this.reach * this.reach;
    }

    public boolean reaches(int minX, int minZ, int maxX, int maxZ) {
        double nearX = Mth.clamp(this.x, minX, maxX + 1);
        double nearZ = Mth.clamp(this.z, minZ, maxZ + 1);
        double dx = nearX - this.x;
        double dz = nearZ - this.z;
        return dx * dx + dz * dz <= this.outerReach * this.outerReach;
    }

    public boolean skyTouches(int minX, int minZ, int maxX, int maxZ) {
        double nearX = Mth.clamp(this.x, minX, maxX + 1);
        double nearZ = Mth.clamp(this.z, minZ, maxZ + 1);
        double dx = nearX - this.x;
        double dz = nearZ - this.z;
        return dx * dx + dz * dz <= this.skyReach * this.skyReach;
    }

    public boolean crowded(double px, double pz, double topY, double margin) {
        if (this.meteor.outline(px, pz) < margin + 2) {
            return true;
        }
        for (Plate plate : this.plates) {
            if (plate.covers(px, pz, margin)) {
                return true;
            }
        }
        for (Piece piece : this.pieces) {
            if (Math.hypot(px - piece.x(), pz - piece.z()) < piece.reach() + margin) {
                return true;
            }
        }
        for (Cluster cluster : this.clusters) {
            if (Math.hypot(px - cluster.x(), pz - cluster.z()) < cluster.reach() + 1 + margin) {
                return true;
            }
        }
        for (Root root : this.roots) {
            if (root.gap(px, pz, null) < root.width() * 0.5 + 1) {
                return true;
            }
        }
        for (Fungus fungus : this.fungi) {
            double d = Math.hypot(px - fungus.x(), pz - fungus.z());
            if (topY >= fungus.capY() - 4 ? d < fungus.reach() + margin : d < fungus.stem() + 7 + 0.5 * Math.hypot(fungus.leanX(), fungus.leanZ()) + Math.min(margin, 4)) {
                return true;
            }
        }
        for (Fissure fissure : this.fissures) {
            if (fissure.gap(px, pz, null) < fissure.width() + 2 + margin) {
                return true;
            }
        }
        for (Island island : this.islands) {
            if (topY < island.y() - island.depth() - 8) {
                continue;
            }
            if (Math.hypot(px - island.x(), pz - island.z()) < island.reach() + margin) {
                return true;
            }
        }
        return false;
    }
}

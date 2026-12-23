package de.legoshi.parkourcalc.core.routesearch;

import java.util.List;

final class PlanDrift {

    static final int EAST = 1;
    static final int WEST = 2;
    static final int SOUTH = 4;
    static final int NORTH = 8;
    static final int ANY = EAST | WEST | SOUTH | NORTH;

    private static final double STILL = 0.005;
    private static final double SLACK = 1.0e-5;
    private static final double EXTRA = 1.001;
    private static final double SAME = 1.0e-9;

    final double west;
    final double east;
    final double north;
    final double south;
    private final double slowX;
    private final double fastX;
    private final double slowZ;
    private final double fastZ;

    private PlanDrift(double west, double east, double north, double south, double slowX, double fastX, double slowZ, double fastZ) {
        this.west = west;
        this.east = east;
        this.north = north;
        this.south = south;
        this.slowX = slowX;
        this.fastX = fastX;
        this.slowZ = slowZ;
        this.fastZ = fastZ;
    }

    static PlanDrift at(double x, double z, double motionX, double motionZ) {
        return new PlanDrift(x - SLACK, x + SLACK, z - SLACK, z + SLACK, motionX, motionX, motionZ, motionZ);
    }

    PlanDrift moved(double push, double drag, int walls) {
        double p = push * EXTRA + SLACK;
        double x0 = low(slowX) - p;
        double x1 = high(fastX) + p;
        double z0 = low(slowZ) - p;
        double z1 = high(fastZ) + p;
        if ((walls & EAST) != 0) {
            x0 = Math.min(x0, 0.0);
        }
        if ((walls & WEST) != 0) {
            x1 = Math.max(x1, 0.0);
        }
        if ((walls & SOUTH) != 0) {
            z0 = Math.min(z0, 0.0);
        }
        if ((walls & NORTH) != 0) {
            z1 = Math.max(z1, 0.0);
        }
        return new PlanDrift(west + x0, east + x1, north + z0, south + z1, x0 * drag, x1 * drag, z0 * drag, z1 * drag);
    }

    int turning(double push) {
        double p = push * EXTRA + SLACK;
        return (low(slowX) - p > 0.0 ? EAST : 0) | (high(fastX) + p < 0.0 ? WEST : 0)
                | (low(slowZ) - p > 0.0 ? SOUTH : 0) | (high(fastZ) + p < 0.0 ? NORTH : 0);
    }

    PlanDrift inside(List<double[]> rects) {
        double x0 = Double.POSITIVE_INFINITY;
        double x1 = Double.NEGATIVE_INFINITY;
        double z0 = Double.POSITIVE_INFINITY;
        double z1 = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < rects.size(); i++) {
            double[] rect = rects.get(i);
            double fromX = Math.max(west, rect[0]);
            double toX = Math.min(east, rect[1]);
            double fromZ = Math.max(north, rect[2]);
            double toZ = Math.min(south, rect[3]);
            if (fromX <= toX && fromZ <= toZ) {
                x0 = Math.min(x0, fromX);
                x1 = Math.max(x1, toX);
                z0 = Math.min(z0, fromZ);
                z1 = Math.max(z1, toZ);
            }
        }
        if (x0 > x1) {
            return null;
        }
        return x0 == west && x1 == east && z0 == north && z1 == south ? this : new PlanDrift(x0, x1, z0, z1, slowX, fastX, slowZ, fastZ);
    }

    PlanDrift slowedTo(double most) {
        return new PlanDrift(west, east, north, south, Math.min(slowX, most), Math.max(fastX, -most), Math.min(slowZ, most), Math.max(fastZ, -most));
    }

    static PlanDrift joined(PlanDrift a, PlanDrift b) {
        if (a == null || b == null || a == b) {
            return a == null ? null : b;
        }
        if (a.holds(b)) {
            return a;
        }
        if (b.holds(a)) {
            return b;
        }
        return new PlanDrift(Math.min(a.west, b.west), Math.max(a.east, b.east), Math.min(a.north, b.north), Math.max(a.south, b.south),
                Math.min(a.slowX, b.slowX), Math.max(a.fastX, b.fastX), Math.min(a.slowZ, b.slowZ), Math.max(a.fastZ, b.fastZ));
    }

    private boolean holds(PlanDrift o) {
        return west <= o.west && east >= o.east && north <= o.north && south >= o.south
                && slowX <= o.slowX && fastX >= o.fastX && slowZ <= o.slowZ && fastZ >= o.fastZ;
    }

    static boolean covers(PlanDrift wide, PlanDrift narrow) {
        return wide == null || narrow != null && narrow.west >= wide.west - SAME && narrow.east <= wide.east + SAME
                && narrow.north >= wide.north - SAME && narrow.south <= wide.south + SAME
                && narrow.slowX >= wide.slowX - SAME && narrow.fastX <= wide.fastX + SAME
                && narrow.slowZ >= wide.slowZ - SAME && narrow.fastZ <= wide.fastZ + SAME;
    }

    private static double low(double slow) {
        return slow > 0.0 && slow < STILL ? 0.0 : slow;
    }

    private static double high(double fast) {
        return fast < 0.0 && fast > -STILL ? 0.0 : fast;
    }
}

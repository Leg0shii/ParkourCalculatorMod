package de.legoshi.parkourcalc.core.routesearch;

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

    PlanDrift inside(double fromX, double toX, double fromZ, double toZ) {
        double x0 = Math.max(west, fromX);
        double x1 = Math.min(east, toX);
        double z0 = Math.max(north, fromZ);
        double z1 = Math.min(south, toZ);
        return x0 > x1 || z0 > z1 ? null : new PlanDrift(x0, x1, z0, z1, slowX, fastX, slowZ, fastZ);
    }

    PlanDrift slowedTo(double most) {
        return new PlanDrift(west, east, north, south, Math.min(slowX, most), Math.max(fastX, -most), Math.min(slowZ, most), Math.max(fastZ, -most));
    }

    static PlanDrift joined(PlanDrift a, PlanDrift b) {
        if (a == null || b == null || a == b) {
            return a == null ? null : b;
        }
        return new PlanDrift(Math.min(a.west, b.west), Math.max(a.east, b.east), Math.min(a.north, b.north), Math.max(a.south, b.south),
                Math.min(a.slowX, b.slowX), Math.max(a.fastX, b.fastX), Math.min(a.slowZ, b.slowZ), Math.max(a.fastZ, b.fastZ));
    }

    static boolean same(PlanDrift a, PlanDrift b) {
        return a == b || a != null && b != null && a.west == b.west && a.east == b.east && a.north == b.north && a.south == b.south
                && a.slowX == b.slowX && a.fastX == b.fastX && a.slowZ == b.slowZ && a.fastZ == b.fastZ;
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

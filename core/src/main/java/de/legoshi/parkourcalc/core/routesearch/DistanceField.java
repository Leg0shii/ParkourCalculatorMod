package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.routesearch.BlockGrid.Kind;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DistanceField {

    public static final int GROUNDED = 4;
    public static final int WALKED_OFF = 3;
    public static final int JUMPED = 2;
    public static final int CLIMBED_OUT = 1;
    public static final int AIRBORNE = 2;
    private static final int STATES = GROUNDED + 1;
    private static final int NO_STATE = -1;
    private static final int UNREACHABLE = -2;
    private static final int UNREACHABLE_CLIMB = -3;
    private static final int CLIMB_BIT = 1 << 30;
    private static final int AREA_BIT = 1 << 30;
    private static final int LINK = 3;
    private static final double CONTACT = 0.1;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] SIDE_EDGE = {FieldSolver.EDGE_WEST, FieldSolver.EDGE_EAST, FieldSolver.EDGE_NORTH, FieldSolver.EDGE_SOUTH};

    public static final class Costs {
        public double walk = 4.5;
        public double swim = 5.0;
        public double climb = 8.5;
        public double jump = 3.0;
        public double fall = 1.0;
        public int drift = 4;
    }

    private final int x0;
    private final int y0;
    private final int z0;
    private final int sx;
    private final int sy;
    private final int sz;
    private final Kind[] kinds;
    private final byte[] tops;
    private final Map<Integer, AABB> narrow;
    private final byte[] edges;
    private final double[][] targets;
    private final float[] dist;
    private final int[] via;
    private final byte[] support;
    private final int[] stand;
    private final int[] links;
    private final byte[] landingKind;
    private final Vec3dCore origin;
    private final AABB goal;
    private final Costs costs;
    private final boolean steep;
    private final boolean headroom;

    private DistanceField(BlockGrid grid, Vec3dCore origin, AABB goal, Costs costs, int x0, int y0, int z0, int x1, int y1, int z1) {
        this.origin = origin;
        this.goal = goal;
        this.costs = costs;
        this.steep = false;
        this.headroom = false;
        this.x0 = x0;
        this.y0 = y0;
        this.z0 = z0;
        this.sx = x1 - x0 + 1;
        this.sy = y1 - y0 + 1;
        this.sz = z1 - z0 + 1;
        int cells = sx * sy * sz;
        kinds = new Kind[cells];
        tops = new byte[cells];
        narrow = new HashMap<Integer, AABB>();
        edges = allEdges(cells);
        targets = new double[cells][];
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    Kind k = grid.kind(x0 + x, y0 + y, z0 + z);
                    kinds[index(x, y, z)] = k == null ? Kind.SOLID : k;
                    tops[index(x, y, z)] = k == Kind.THIN || k == Kind.CLIMB
                            ? FieldSolver.edgesOf(grid.boxes(x0 + x, y0 + y, z0 + z), x0 + x, y0 + y, z0 + z) : FieldSolver.EDGE_ALL;
                    if (k == Kind.THIN) {
                        AABB top = highest(grid.boxes(x0 + x, y0 + y, z0 + z));
                        if (top != null) narrow.put(index(x, y, z), top);
                    }
                    if (k == Kind.CLIMB) {
                        double[] t = freeArea(x0 + x, z0 + z, grid.boxes(x0 + x, y0 + y, z0 + z));
                        if (t != null) targets[index(x, y, z)] = t;
                    }
                }
            }
        }
        dist = new float[cells * STATES];
        via = new int[cells * STATES];
        support = new byte[cells];
        landingKind = new byte[cells];
        stand = null;
        links = null;
        Arrays.fill(dist, Float.POSITIVE_INFINITY);
        Arrays.fill(via, -1);
    }

    private DistanceField(DistanceField read, boolean headroom, boolean steep) {
        this.x0 = read.x0;
        this.y0 = read.y0;
        this.z0 = read.z0;
        this.sx = read.sx;
        this.sy = read.sy;
        this.sz = read.sz;
        this.kinds = read.kinds;
        this.tops = read.tops;
        this.narrow = read.narrow;
        this.edges = read.tops;
        this.targets = read.targets;
        this.dist = new float[kinds.length * STATES];
        this.via = new int[kinds.length * STATES];
        this.support = new byte[kinds.length];
        this.landingKind = new byte[kinds.length];
        this.stand = null;
        this.links = null;
        Arrays.fill(dist, Float.POSITIVE_INFINITY);
        Arrays.fill(via, -1);
        this.origin = read.origin;
        this.goal = read.goal;
        this.costs = read.costs;
        this.steep = steep;
        this.headroom = headroom;
    }

    private static AABB highest(List<AABB> boxes) {
        AABB out = null;
        if (boxes == null) return null;
        for (AABB b : boxes) if (out == null || b.max.y > out.max.y) out = b;
        return out;
    }

    private static byte[] allEdges(int cells) {
        byte[] out = new byte[cells];
        Arrays.fill(out, FieldSolver.EDGE_ALL);
        return out;
    }

    private DistanceField(DistanceField built, float maxFinite) {
        this.x0 = built.x0;
        this.y0 = built.y0;
        this.z0 = built.z0;
        this.sx = built.sx;
        this.sy = built.sy;
        this.sz = built.sz;
        this.kinds = built.kinds;
        this.tops = built.tops;
        this.narrow = built.narrow;
        this.edges = built.edges;
        this.origin = built.origin;
        this.goal = built.goal;
        this.costs = built.costs;
        this.steep = built.steep;
        this.headroom = built.headroom;
        this.targets = built.targets;
        this.dist = null;
        this.via = built.via;
        this.support = built.support;
        this.landingKind = built.landingKind;
        this.stand = new int[kinds.length * 2];
        this.links = new int[built.dist.length * LINK];
        fillLinks(built.dist);
        fillStands();
    }

    private void fillStands() {
        int c = 0;
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++, c++) {
                    Kind k = kinds[c];
                    for (int g = 0; g < 2; g++) {
                        int s = stateAt(x, y, z, g == 1);
                        if (k == Kind.CLIMB) s = s >= 0 ? s | CLIMB_BIT : s == UNREACHABLE ? UNREACHABLE_CLIMB : s;
                        stand[c * 2 + g] = s;
                    }
                }
            }
        }
    }

    private void fillLinks(float[] dist) {
        int cells = kinds.length;
        int[] at = new int[cells];
        int c = 0;
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++, c++) at[c] = x | z << 10 | y << 20 | (targets[c] == null ? 0 : AREA_BIT);
            }
        }
        for (int s = 0, l = 0; s < dist.length; s++, l += LINK) {
            int next = via[s];
            links[l] = Float.floatToRawIntBits(dist[s]);
            if (next < 0) {
                links[l + 2] = -1;
                continue;
            }
            links[l + 1] = Float.floatToRawIntBits(dist[next]);
            links[l + 2] = at[next / STATES];
        }
    }

    public static DistanceField build(BlockGrid grid, Vec3dCore start, AABB goal, int margin, int below, Costs costs) {
        double gx0 = clamp(goal.min.x, start.x - margin, start.x + margin);
        double gx1 = clamp(goal.max.x, start.x - margin, start.x + margin);
        double gz0 = clamp(goal.min.z, start.z - margin, start.z + margin);
        double gz1 = clamp(goal.max.z, start.z - margin, start.z + margin);
        double gy0 = Double.isInfinite(goal.min.y) ? start.y : goal.min.y;
        double gy1 = Double.isInfinite(goal.max.y) ? start.y : goal.max.y;
        int x0 = (int) Math.floor(Math.min(start.x, gx0)) - margin;
        int x1 = (int) Math.floor(Math.max(start.x, gx1)) + margin;
        int z0 = (int) Math.floor(Math.min(start.z, gz0)) - margin;
        int z1 = (int) Math.floor(Math.max(start.z, gz1)) + margin;
        int y0 = (int) Math.floor(Math.min(start.y, gy0)) - below;
        int y1 = (int) Math.floor(Math.max(start.y, gy1)) + margin;
        return new DistanceField(grid, start, goal, costs, x0, y0, z0, x1, y1, z1).solve();
    }

    static double[] freeArea(int x, int z, List<AABB> boxes) {
        if (boxes == null || boxes.isEmpty()) return null;
        AABB b = boxes.get(0);
        double lx = b.min.x - RouteProbe.HALF_WIDTH;
        double hx = b.max.x + RouteProbe.HALF_WIDTH;
        double lz = b.min.z - RouteProbe.HALF_WIDTH;
        double hz = b.max.z + RouteProbe.HALF_WIDTH;
        double[][] strips = {
                {x, Math.min(x + 1.0, lx), z, z + 1.0},
                {Math.max(x, hx), x + 1.0, z, z + 1.0},
                {x, x + 1.0, z, Math.min(z + 1.0, lz)},
                {x, x + 1.0, Math.max(z, hz), z + 1.0}
        };
        int best = -1;
        double bestArea = 0.0;
        for (int i = 0; i < strips.length; i++) {
            double[] st = strips[i];
            double area = Math.max(0.0, st[1] - st[0]) * Math.max(0.0, st[3] - st[2]);
            if (area > bestArea) {
                bestArea = area;
                best = i;
            }
        }
        if (best < 0) return null;
        double[] st = strips[best];
        double ax = st[0];
        double bx = st[1];
        double az = st[2];
        double bz = st[3];
        if (best == 0) ax = Math.max(ax, bx - CONTACT);
        if (best == 1) bx = Math.min(bx, ax + CONTACT);
        if (best == 2) az = Math.max(az, bz - CONTACT);
        if (best == 3) bz = Math.min(bz, az + CONTACT);
        return new double[]{ax, bx, az, bz, (b.min.x + b.max.x) * 0.5, (b.min.z + b.max.z) * 0.5};
    }


    private static double clamp(double v, double lo, double hi) {
        if (Double.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    private DistanceField solve() {
        byte[] codes = new byte[kinds.length];
        for (int c = 0; c < codes.length; c++) codes[c] = (byte) kinds[c].ordinal();
        FieldSolver solver = new FieldSolver(codes, edges, headroom, support, dist, via, x0, y0, z0, sx, sy, sz);
        return new DistanceField(this, solver.solve(goal, costs, steep));
    }

    private boolean supported(int x, int y, int z) {
        if (!inside(x, y, z)) return supportedNow(x, y, z);
        int i = index(x, y, z);
        byte known = support[i];
        if (known == 0) {
            known = supportedNow(x, y, z) ? (byte) 1 : (byte) 2;
            support[i] = known;
        }
        return known == 1;
    }

    private boolean supportedNow(int x, int y, int z) {
        Kind k = kindAt(x, y, z);
        return inWater(x, y, z) || k == Kind.CLIMB || footing(x, y, z);
    }

    private boolean footing(int x, int y, int z) {
        return footing(x, y, z, headroom);
    }

    private boolean footing(int x, int y, int z, boolean headroom) {
        if (kindAt(x, y, z) == Kind.STEP || hasTop(x, y - 1, z)) return true;
        for (int i = 0; i < SIDES.length; i++) {
            int[] d = SIDES[i];
            if (hasTop(x + d[0], y - 1, z + d[1]) && kindAt(x + d[0], y, z + d[1]) != Kind.SOLID
                    && (!headroom || kindAt(x + d[0], y + 1, z + d[1]) != Kind.SOLID)
                    && (edgeAt(x + d[0], y - 1, z + d[1]) & SIDE_EDGE[i]) != 0) return true;
        }
        return false;
    }

    private int edgeAt(int x, int y, int z) {
        if (!inside(x, y, z)) return FieldSolver.EDGE_ALL;
        return edges[index(x, y, z)];
    }

    private boolean hasTop(int x, int y, int z) {
        if (!standsOn(x, y, z)) return false;
        return kindAt(x, y, z) != Kind.CLIMB || kindAt(x, y + 1, z) != Kind.CLIMB;
    }

    private boolean standsOn(int x, int y, int z) {
        Kind k = kindAt(x, y, z);
        return k == Kind.SOLID || k == Kind.THIN || k == Kind.CLIMB;
    }

    private boolean inWater(int x, int y, int z) {
        if (waterColumn(x, y, z)) return true;
        return waterColumn(x + 1, y, z) || waterColumn(x - 1, y, z) || waterColumn(x, y, z + 1)
                || waterColumn(x, y, z - 1);
    }

    private boolean waterColumn(int x, int y, int z) {
        return kindAt(x, y, z) == Kind.WATER || (inside(x, y + 1, z) && kindAt(x, y + 1, z) == Kind.WATER)
                || (inside(x, y + 2, z) && kindAt(x, y + 2, z) == Kind.WATER);
    }

    private boolean passable(int x, int y, int z) {
        if (!inside(x, y, z) || !inside(x, y + 1, z)) return false;
        Kind feet = kindAt(x, y, z);
        Kind head = kindAt(x, y + 1, z);
        if (feet == Kind.SOLID || head == Kind.SOLID || head == Kind.STEP) return false;
        return feet != Kind.STEP || kindAt(x, y + 2, z) != Kind.SOLID;
    }

    private Kind kindAt(int x, int y, int z) {
        if (!inside(x, y, z)) return Kind.SOLID;
        return kinds[index(x, y, z)];
    }

    private boolean inside(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < sx && y < sy && z < sz;
    }

    private int index(int x, int y, int z) {
        return (y * sz + z) * sx + x;
    }


    private int stateAt(int x, int y, int z, boolean onGround) {
        if (inside(x, y, z) && kindAt(x, y, z) == Kind.SOLID) y++;
        if (!inside(x, y, z) || !passable(x, y, z)) return NO_STATE;
        int b = supported(x, y, z) || onGround ? GROUNDED : AIRBORNE;
        int s = index(x, y, z) * STATES + b;
        if (b != GROUNDED && Float.isInfinite(dist(s)) && supported(x, y, z)) s = index(x, y, z) * STATES + GROUNDED;
        for (int k = WALKED_OFF; k >= CLIMBED_OUT && b == GROUNDED && Float.isInfinite(dist(s)) && !supported(x, y, z); k--) {
            s = index(x, y, z) * STATES + k;
        }
        return Float.isInfinite(dist(s)) ? UNREACHABLE : s;
    }

    private float dist(int state) {
        return Float.intBitsToFloat(links[state * LINK]);
    }

}

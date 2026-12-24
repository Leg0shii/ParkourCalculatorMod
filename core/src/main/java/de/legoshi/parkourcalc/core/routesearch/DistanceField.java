package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.routesearch.BlockGrid.Kind;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class DistanceField {

    public static final int GROUNDED = 4;
    public static final int WALKED_OFF = 3;
    public static final int JUMPED = 2;
    public static final int CLIMBED_OUT = 1;
    public static final int AIRBORNE = 2;
    private static final int STATES = GROUNDED + 1;
    private static final double EPS = 1.0e-6;
    public static final int ANCHOR_LADDER = 0;
    public static final int ANCHOR_WATER = 1;
    public static final int ANCHOR_TOP = 2;
    private static final int NO_STATE = -1;
    private static final int UNREACHABLE = -2;
    private static final int UNREACHABLE_CLIMB = -3;
    private static final int CLIMB_BIT = 1 << 30;
    private static final int AREA_BIT = 1 << 30;
    private static final int COLUMN = (1 << 20) - 1;
    private static final int LINK = 3;
    private static final int WAYPOINT_STEPS = 6;
    private static final double CONTACT = 0.1;
    private static final double CONTACT_EPS = 1.0e-4;
    private static final int DEEP_FALL = 4;
    private static final double AIR_SPEED = 0.3;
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
    private final java.util.Map<Integer, AABB> narrow;
    private final byte[] edges;
    private final double[][] targets;
    private final float[] dist;
    private final int[] via;
    private final byte[] support;
    private final int[] stand;
    private final int[] links;
    private final float maxFinite;
    private volatile int[][] landingBounds;
    private volatile int landingFloor = Integer.MIN_VALUE;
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
        narrow = new java.util.HashMap<Integer, AABB>();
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
        maxFinite = 0f;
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
        this.maxFinite = 0f;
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

    public AABB standArea(int wx, int wy, int wz) {
        int x = wx - x0;
        int y = wy - y0;
        int z = wz - z0;
        AABB top = inside(x, y, z) ? narrow.get(index(x, y, z)) : null;
        if (top == null) top = new AABB(new Vec3dCore(wx, wy, wz), new Vec3dCore(wx + 1, wy + 1, wz + 1));
        double side = RouteProbe.HALF_WIDTH - CONTACT_EPS;
        double lx = walled(x - 1, y, z) ? wx + RouteProbe.HALF_WIDTH : top.min.x - side;
        double hx = walled(x + 1, y, z) ? wx + 1 - RouteProbe.HALF_WIDTH : top.max.x + side;
        double lz = walled(x, y, z - 1) ? wz + RouteProbe.HALF_WIDTH : top.min.z - side;
        double hz = walled(x, y, z + 1) ? wz + 1 - RouteProbe.HALF_WIDTH : top.max.z + side;
        return new AABB(new Vec3dCore(Math.max(lx, top.min.x - side), top.max.y, Math.max(lz, top.min.z - side)),
                new Vec3dCore(Math.min(hx, top.max.x + side), top.max.y, Math.min(hz, top.max.z + side)));
    }

    private boolean walled(int x, int y, int z) {
        return kindAt(x, y + 1, z) == Kind.SOLID || kindAt(x, y + 2, z) == Kind.SOLID;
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
        this.maxFinite = maxFinite;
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

    public DistanceField exactTops() {
        if (exact()) return null;
        boolean flat = fallsTooFlat();
        if (!flat && !hasNarrowTops() && !skimsLedge()) return null;
        DistanceField exact = new DistanceField(this, true, false).solve();
        if (flat || exact.fallsTooFlat()) {
            DistanceField steeper = new DistanceField(this, true, true).solve();
            if (steeper.reaches(origin)) return steeper;
        }
        if (!exact.reaches(origin)) exact = new DistanceField(this, false, false).solve();
        return exact.reaches(origin) ? exact : null;
    }

    private boolean exact() {
        return edges == tops;
    }

    private boolean reaches(Vec3dCore from) {
        return nearestState(from) >= 0;
    }

    private int nearestState(Vec3dCore from) {
        int x = (int) Math.floor(from.x) - x0;
        int y = (int) Math.floor(from.y + EPS) - y0;
        int z = (int) Math.floor(from.z) - z0;
        if (!inside(x, y, z)) return -1;
        int s = index(x, y, z) * STATES;
        int best = -1;
        for (int b = 0; b < STATES; b++) {
            if (!Float.isInfinite(dist(s + b)) && (best < 0 || dist(s + b) < dist(best))) best = s + b;
        }
        return best;
    }

    private boolean fallsTooFlat() {
        int layer = sx * sz;
        int left = -1;
        int s = nearestState(origin);
        for (int step = 0; step < via.length && s >= 0; step++, s = via[s]) {
            int c = s / STATES;
            if (s % STATES != GROUNDED) continue;
            if (left >= 0) {
                int drop = left / layer - c / layer;
                double dx = c % sx - left % sx;
                double dz = (c / sx) % sz - (left / sx) % sz;
                if (drop >= DEEP_FALL && Math.sqrt(dx * dx + dz * dz) - 1.0 > AIR_SPEED * fallTicks(drop)) return true;
            }
            left = c;
        }
        return false;
    }

    private static int fallTicks(double drop) {
        double y = 0.0;
        double vy = 0.42;
        int ticks = 0;
        while (y > -drop) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
            ticks++;
        }
        return ticks;
    }

    private boolean skimsLedge() {
        int s = nearestState(origin);
        for (int step = 0; step < via.length && s >= 0; step++, s = via[s]) {
            if (blockedLedge(s / STATES)) return true;
        }
        return false;
    }

    private boolean blockedLedge(int cell) {
        int x = cell % sx;
        int y = cell / (sx * sz);
        int z = (cell / sx) % sz;
        return !inWater(x, y, z) && kindAt(x, y, z) != Kind.CLIMB && footing(x, y, z, false) && !footing(x, y, z, true);
    }

    private boolean hasNarrowTops() {
        for (byte e : tops) if (e != FieldSolver.EDGE_ALL) return true;
        return false;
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

    public float maxFinite() {
        return maxFinite;
    }

    public double cellDistance(int wx, int wy, int wz, int budget) {
        int x = wx - x0;
        int y = wy - y0;
        int z = wz - z0;
        if (!inside(x, y, z)) return Double.NaN;
        return dist(index(x, y, z) * STATES + budget);
    }

    public double distance(RouteProbe p) {
        return distance(p.position.x, p.position.y, p.position.z, p.onGround);
    }

    public double distance(double px, double py, double pz, boolean onGround) {
        int s = bestState(px, py, pz, onGround);
        if (s == NO_STATE) return Double.NaN;
        if (s == UNREACHABLE) return Double.POSITIVE_INFINITY;
        return value(px, py, pz, s);
    }

    public int[] climbWall(Vec3dCore position) {
        return climbWall(position.x, position.y, position.z);
    }

    public int[] climbWall(double px, double py, double pz) {
        int x = (int) Math.floor(px) - x0;
        int y = (int) Math.floor(py + EPS) - y0;
        int z = (int) Math.floor(pz) - z0;
        if (!inside(x, y, z) || kindAt(x, y, z) != Kind.CLIMB) return null;
        double[] area = target(index(x, y, z));
        if (area != null) {
            double ox = area[4] - (x + x0 + 0.5);
            double oz = area[5] - (z + z0 + 0.5);
            if (Math.abs(ox) >= Math.abs(oz)) return new int[]{ox < 0 ? -1 : 1, 0};
            return new int[]{0, oz < 0 ? -1 : 1};
        }
        int[] best = null;
        double bestGap = Double.POSITIVE_INFINITY;
        for (int[] d : SIDES) {
            if (kindAt(x + d[0], y, z + d[1]) != Kind.SOLID) continue;
            double gap = d[0] > 0 ? x + x0 + 1 - px : d[0] < 0 ? px - (x + x0)
                    : d[1] > 0 ? z + z0 + 1 - pz : pz - (z + z0);
            if (gap < bestGap) {
                bestGap = gap;
                best = d;
            }
        }
        return best == null ? null : new int[]{best[0], best[1]};
    }

    public List<double[]> climbTargets(Vec3dCore position, double reach) {
        List<double[]> out = new ArrayList<double[]>();
        int r = (int) Math.ceil(reach);
        int px = (int) Math.floor(position.x) - x0;
        int py = (int) Math.floor(position.y + EPS) - y0;
        int pz = (int) Math.floor(position.z) - z0;
        for (int x = px - r; x <= px + r; x++) {
            for (int z = pz - r; z <= pz + r; z++) {
                for (int y = py - 1; y <= py + 1; y++) {
                    if (!inside(x, y, z) || kindAt(x, y, z) != Kind.CLIMB) continue;
                    int c = index(x, y, z);
                    double[] area = targets[c];
                    if (area == null || Float.isInfinite(dist(c * STATES + GROUNDED))) continue;
                    double dx = gap(position.x, area[0], area[1]);
                    double dz = gap(position.z, area[2], area[3]);
                    if (dx * dx + dz * dz > reach * reach) continue;
                    out.add(new double[]{area[0], area[1], area[2], area[3]});
                    break;
                }
            }
        }
        return out;
    }

    public List<int[]> chain(RouteProbe p) {
        List<int[]> out = new ArrayList<int[]>();
        int layer = sx * sz;
        int s = bestState(p);
        for (int step = 0; step < via.length && s >= 0; step++, s = via[s]) {
            int c = s / STATES;
            int x = c % sx;
            int z = (c / sx) % sz;
            int y = c / layer;
            out.add(new int[]{x + x0, y + y0, z + z0, s % STATES, kindAt(x, y, z).ordinal(), supported(x, y, z) ? 1 : 0});
        }
        return out;
    }

    public List<int[]> climbColumns(RouteProbe p) {
        List<int[]> out = new ArrayList<int[]>();
        int s = bestState(p);
        if (s < 0) return out;
        int layer = sx * sz;
        int inside = kindAt(s / STATES % sx, s / STATES / layer, s / STATES / sx % sz) == Kind.CLIMB ? s / STATES % layer : -1;
        int last = inside;
        for (int step = 0; step < via.length && s >= 0; step++, s = via[s]) {
            int c = s / STATES;
            int column = c % layer;
            int x = c % sx;
            int z = (c / sx) % sz;
            int y = c / layer;
            if (kindAt(x, y, z) != Kind.CLIMB) {
                last = -1;
                continue;
            }
            if (column == last) continue;
            last = column;
            if (column == inside) continue;
            inside = -1;
            int low = y;
            int high = y;
            while (kindAt(x, low - 1, z) == Kind.CLIMB) low--;
            while (kindAt(x, high + 1, z) == Kind.CLIMB) high++;
            out.add(new int[]{x + x0, z + z0, low + y0, high + y0 + 1});
        }
        return out;
    }

    public List<int[]> anchors(RouteProbe p) {
        return anchors(p, false);
    }

    public List<int[]> anchors(RouteProbe p, boolean withTops) {
        List<int[]> out = new ArrayList<int[]>();
        int s = bestState(p);
        if (s < 0) return out;
        int layer = sx * sz;
        boolean flown = false;
        boolean skimmed = false;
        long own = anchorKey(anchorAt(s / STATES));
        long last = own;
        for (int step = 0; step < via.length && s >= 0; step++, s = via[s]) {
            int[] anchor = anchorAt(s / STATES);
            long key = anchorKey(anchor);
            flown |= s % STATES != GROUNDED;
            skimmed |= withTops && s % STATES != GROUNDED && blockedLedge(s / STATES);
            if (withTops && flown && anchor == null && s % STATES == GROUNDED && dist(s) > 0f) {
                int top = stageSupport(s / STATES, skimmed);
                if (top >= 0) {
                    out.add(new int[]{ANCHOR_TOP, top % sx + x0, (top / sx) % sz + z0, top / layer + y0, top / layer + y0 + 1});
                }
                flown = false;
                skimmed = false;
            }
            if (key == last) continue;
            last = key;
            if (anchor == null || key == own) continue;
            own = -1;
            int x = anchor[1];
            int y = anchor[2];
            int z = anchor[3];
            boolean water = anchor[0] == ANCHOR_WATER;
            Kind kind = water ? Kind.WATER : Kind.CLIMB;
            int low = y;
            int high = y;
            while (kindAt(x, low - 1, z) == kind) low--;
            while (kindAt(x, high + 1, z) == kind) high++;
            if (water && (kindAt(x, low - 1, z) != Kind.OPEN || kindAt(x, low - 2, z) != Kind.OPEN)) continue;
            out.add(new int[]{anchor[0], x + x0, z + z0, low + y0, high + y0 + 1});
        }
        return out;
    }

    private int stageSupport(int cell, boolean anyBlock) {
        int x = cell % sx;
        int y = cell / (sx * sz);
        int z = (cell / sx) % sz;
        if (y == 0 || kindAt(x, y, z) == Kind.STEP || inWater(x, y, z)) return -1;
        int below = index(x, y - 1, z);
        if (hasTop(x, y - 1, z)) return narrow.containsKey(below) || anyBlock && kindAt(x, y - 1, z) == Kind.SOLID ? below : -1;
        int found = -1;
        for (int i = 0; i < SIDES.length; i++) {
            int[] d = SIDES[i];
            if (!inside(x + d[0], y - 1, z + d[1]) || !hasTop(x + d[0], y - 1, z + d[1]) || kindAt(x + d[0], y, z + d[1]) == Kind.SOLID
                    || headroom && kindAt(x + d[0], y + 1, z + d[1]) == Kind.SOLID
                    || (edgeAt(x + d[0], y - 1, z + d[1]) & SIDE_EDGE[i]) == 0) continue;
            int side = index(x + d[0], y - 1, z + d[1]);
            if (!narrow.containsKey(side) && !(anyBlock && kindAt(x + d[0], y - 1, z + d[1]) == Kind.SOLID)) return -1;
            if (found < 0) found = side;
        }
        return found;
    }

    public List<int[]> anchorsBeside(RouteProbe p) {
        List<int[]> out = new ArrayList<int[]>();
        int s = bestState(p);
        if (s < 0) return out;
        int layer = sx * sz;
        java.util.Set<Long> seen = new java.util.HashSet<Long>();
        int first = s / STATES;
        for (int[] near : climbsBeside(first % sx, first / layer, (first / sx) % sz)) seen.add(anchorKey(near));
        for (int step = 0; step < via.length && s >= 0; step++, s = via[s]) {
            int c = s / STATES;
            if (c == first) continue;
            for (int[] near : climbsBeside(c % sx, c / layer, (c / sx) % sz)) {
                if (!seen.add(anchorKey(near))) continue;
                int x = near[1];
                int z = near[3];
                int low = near[2];
                int high = near[2];
                while (kindAt(x, low - 1, z) == Kind.CLIMB) low--;
                while (kindAt(x, high + 1, z) == Kind.CLIMB) high++;
                out.add(new int[]{ANCHOR_LADDER, x + x0, z + z0, low + y0, high + y0 + 1});
            }
        }
        return out;
    }

    private List<int[]> climbsBeside(int x, int y, int z) {
        List<int[]> out = new ArrayList<int[]>();
        if (kindAt(x, y, z) == Kind.CLIMB) out.add(new int[]{ANCHOR_LADDER, x, y, z});
        if (inside(x, y - 1, z) && kindAt(x, y - 1, z) == Kind.CLIMB) out.add(new int[]{ANCHOR_LADDER, x, y - 1, z});
        for (int[] d : SIDES) {
            if (inside(x + d[0], y, z + d[1]) && kindAt(x + d[0], y, z + d[1]) == Kind.CLIMB) {
                out.add(new int[]{ANCHOR_LADDER, x + d[0], y, z + d[1]});
            } else if (inside(x + d[0], y - 1, z + d[1]) && kindAt(x + d[0], y - 1, z + d[1]) == Kind.CLIMB) {
                out.add(new int[]{ANCHOR_LADDER, x + d[0], y - 1, z + d[1]});
            }
        }
        return out;
    }

    private long anchorKey(int[] anchor) {
        if (anchor == null) return -1L;
        return ((long) (anchor[3] * sx + anchor[1]) << 1) | anchor[0];
    }

    private int[] anchorAt(int c) {
        int x = c % sx;
        int z = (c / sx) % sz;
        int y = c / (sx * sz);
        if (kindAt(x, y, z) == Kind.CLIMB) return new int[]{ANCHOR_LADDER, x, y, z};
        int w = waterCell(x, y, z);
        if (w >= 0) return new int[]{ANCHOR_WATER, x, w, z};
        if (footing(x, y, z)) return null;
        for (int[] d : SIDES) {
            w = waterCell(x + d[0], y, z + d[1]);
            if (w >= 0) return new int[]{ANCHOR_WATER, x + d[0], w, z + d[1]};
        }
        return null;
    }

    private int waterCell(int x, int y, int z) {
        for (int k = 0; k <= 2; k++) {
            if (inside(x, y + k, z) && kindAt(x, y + k, z) == Kind.WATER) return y + k;
        }
        return -1;
    }

    public double[] waypoint(RouteProbe p) {
        return waypoint(p.position.x, p.position.y, p.position.z, p.onGround);
    }

    public double[] waypoint(double px, double py, double pz, boolean onGround) {
        long way = way(px, py, pz, onGround);
        return way == NO_WAY ? null : new double[]{wayX(way), wayZ(way)};
    }

    static final long NO_WAY = -1L;
    private static final int WAY_AREA = 1;
    private static final int WAY_CELL = 2;
    private static final int WAY_OWN = 3;

    long way(double px, double py, double pz, boolean onGround) {
        int s = bestState(px, py, pz, onGround);
        if (s < 0) return NO_WAY;
        int start = s / STATES;
        int column = start % sx | (start / sx) % sz << 10;
        for (int step = 0; step < WAYPOINT_STEPS; step++) {
            int at = links[s * LINK + 2];
            if (at < 0) break;
            s = via[s];
            if ((at & COLUMN) == column) continue;
            if ((at & AREA_BIT) != 0) return (long) WAY_AREA << 32 | s / STATES;
            return (long) WAY_CELL << 32 | at & COLUMN;
        }
        return targets[start] == null ? NO_WAY : (long) WAY_OWN << 32 | start;
    }

    double wayX(long way) {
        int kind = (int) (way >>> 32);
        if (kind == WAY_CELL) return ((int) way & 1023) + x0 + 0.5;
        double[] area = targets[(int) way];
        return kind == WAY_AREA ? (area[0] + area[1]) * 0.5 : area[4];
    }

    double wayZ(long way) {
        int kind = (int) (way >>> 32);
        if (kind == WAY_CELL) return ((int) way >> 10 & 1023) + z0 + 0.5;
        double[] area = targets[(int) way];
        return kind == WAY_AREA ? (area[2] + area[3]) * 0.5 : area[5];
    }

    private int bestState(RouteProbe p) {
        return bestState(p.position.x, p.position.y, p.position.z, p.onGround);
    }

    private int bestState(double px, double py, double pz, boolean onGround) {
        int y = (int) Math.floor(py + EPS) - y0;
        if (y < 0 || y >= sy) return NO_STATE;
        int ax = (int) Math.floor(px - RouteProbe.HALF_WIDTH + EPS) - x0;
        int bx = (int) Math.floor(px + RouteProbe.HALF_WIDTH - EPS) - x0;
        int az = (int) Math.floor(pz - RouteProbe.HALF_WIDTH + EPS) - z0;
        int bz = (int) Math.floor(pz + RouteProbe.HALF_WIDTH - EPS) - z0;
        int cx = (int) Math.floor(px) - x0;
        int cz = (int) Math.floor(pz) - z0;
        int best = NO_STATE;
        double bestValue = Double.NaN;
        int ground = onGround ? 1 : 0;
        for (int x = Math.max(ax, 0); x <= bx && x < sx; x++) {
            for (int z = Math.max(az, 0); z <= bz && z < sz; z++) {
                int s = stand[index(x, y, z) * 2 + ground];
                if (s == NO_STATE) continue;
                if (s < 0) {
                    if (s == UNREACHABLE_CLIMB && (x != cx || z != cz)) continue;
                    if (best == NO_STATE) best = UNREACHABLE;
                    continue;
                }
                if ((s & CLIMB_BIT) != 0) {
                    if (x != cx || z != cz) continue;
                    s &= ~CLIMB_BIT;
                }
                if (ax == bx && az == bz) return s;
                double v = value(px, py, pz, s);
                if (Double.isNaN(bestValue) || v < bestValue) {
                    bestValue = v;
                    best = s;
                }
            }
        }
        return best;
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

    private double[] target(int cell) {
        return cell < 0 || cell >= targets.length ? null : targets[cell];
    }

    private double value(double px, double py, double pz, int s) {
        int l = s * LINK;
        float d = Float.intBitsToFloat(links[l]);
        int at = links[l + 2];
        if (at < 0) return d;
        float ahead = Float.intBitsToFloat(links[l + 1]);
        int ny = (at >> 20 & 1023) + y0;
        double ddy = gap(py, ny, ny + 1);
        double ddx;
        double ddz;
        if ((at & AREA_BIT) == 0) {
            int nx = (at & 1023) + x0;
            int nz = (at >> 10 & 1023) + z0;
            ddx = gap(px, nx, nx + 1);
            ddz = gap(pz, nz, nz + 1);
        } else {
            double[] area = targets[via[s] / STATES];
            ddx = gap(px, area[0], area[1]);
            ddz = gap(pz, area[2], area[3]);
        }
        double gap = ddx * ddx + ddy * ddy + ddz * ddz;
        double t = gap >= 1.0 ? 1.0 : Math.sqrt(gap);
        return ahead + (d - ahead) * t;
    }

    private static double gap(double v, double lo, double hi) {
        if (v < lo) return lo - v;
        if (v > hi) return v - hi;
        return 0.0;
    }

    public double landing(double px, double py, double pz, double vx, double vy, double vz, double thrust, int maxTicks,
                          double tickCost, double steerCost, int extraLayers) {
        double y = py;
        double w = vy;
        double f = 1.0;
        double drift = 0.0;
        double reach = 0.0;
        int layer = (int) Math.floor(y + EPS);
        double best = Double.POSITIVE_INFINITY;
        int left = -1;
        int lowest = landingFloor();
        for (int n = 1; n <= maxTicks; n++) {
            y += w;
            w = (w - 0.08) * 0.98;
            int now = (int) Math.floor(y + EPS);
            if (now < layer) {
                double cx = px + vx * drift;
                double cz = pz + vz * drift;
                for (int l = layer; l > now && left != 0; l--) {
                    if (l - y0 >= sy) continue;
                    double v = landingLayer(cx, cz, l, reach, steerCost) + n * tickCost;
                    if (v < best) best = v;
                    if (left > 0) left--;
                    else if (left < 0 && best < Double.POSITIVE_INFINITY) left = extraLayers;
                }
            }
            drift += f;
            f *= 0.91;
            reach += thrust * drift;
            layer = now;
            if (left == 0 || now < lowest) return best;
        }
        return best < Double.POSITIVE_INFINITY ? best : Double.NaN;
    }

    private double landingLayer(double cx, double cz, int wy, double reach, double steerCost) {
        int y = wy - y0;
        if (y < 0 || y >= sy) return Double.POSITIVE_INFINITY;
        double wide = reach + RouteProbe.HALF_WIDTH;
        int ax = (int) Math.floor(cx - wide) - x0;
        int bx = (int) Math.floor(cx + wide) - x0;
        int az = (int) Math.floor(cz - wide) - z0;
        int bz = (int) Math.floor(cz + wide) - z0;
        int[] bounds = layerBounds(y);
        if (ax < bounds[0]) ax = bounds[0];
        if (az < bounds[2]) az = bounds[2];
        if (bx > bounds[1]) bx = bounds[1];
        if (bz > bounds[3]) bz = bounds[3];
        double best = Double.POSITIVE_INFINITY;
        for (int z = az; z <= bz; z++) {
            for (int x = ax; x <= bx; x++) {
                int c = index(x, y, z);
                byte known = landingKind[c];
                if (known == 0) {
                    known = landingKindNow(x, y, z);
                    landingKind[c] = known;
                }
                if (known == 1) continue;
                int s = c * STATES + GROUNDED;
                double grow = known == 3 ? RouteProbe.HALF_WIDTH : 0.0;
                double lx = x + x0;
                double hx = lx + 1.0;
                double lz = z + z0;
                double hz = lz + 1.0;
                double ex = cx < lx - grow ? lx - grow : cx > hx + grow ? hx + grow : cx;
                double ez = cz < lz - grow ? lz - grow : cz > hz + grow ? hz + grow : cz;
                double d = Math.sqrt((ex - cx) * (ex - cx) + (ez - cz) * (ez - cz));
                if (d > reach) continue;
                double qx = ex < lx ? lx : ex > hx ? hx : ex;
                double qz = ez < lz ? lz : ez > hz ? hz : ez;
                double v = valueAt(qx, wy, qz, s) + (reach > 1.0e-9 ? steerCost * d / reach : 0.0);
                if (v < best) best = v;
            }
        }
        return best;
    }

    private byte landingKindNow(int x, int y, int z) {
        if (!passable(x, y, z) || !supported(x, y, z)) return 1;
        if (Float.isInfinite(dist(index(x, y, z) * STATES + GROUNDED))) return 1;
        Kind k = kindAt(x, y, z);
        if (k == Kind.STEP || hasTop(x, y - 1, z)) return 3;
        if (k == Kind.CLIMB || inWater(x, y, z)) return 2;
        return 1;
    }

    private int landingFloor() {
        int known = landingFloor;
        if (known != Integer.MIN_VALUE) return known;
        int found = y0 + sy;
        for (int y = 0; y < sy; y++) {
            int[] b = layerBounds(y);
            if (b[0] <= b[1]) {
                found = y0 + y;
                break;
            }
        }
        landingFloor = found;
        return found;
    }

    private int[] layerBounds(int y) {
        int[][] all = landingBounds;
        if (all == null) {
            all = new int[sy][];
            landingBounds = all;
        }
        int[] b = all[y];
        if (b != null) return b;
        b = new int[]{Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE};
        for (int z = 0; z < sz; z++) {
            for (int x = 0; x < sx; x++) {
                if (!passable(x, y, z) || !supported(x, y, z)) continue;
                if (Float.isInfinite(dist(index(x, y, z) * STATES + GROUNDED))) continue;
                if (x < b[0]) b[0] = x;
                if (x > b[1]) b[1] = x;
                if (z < b[2]) b[2] = z;
                if (z > b[3]) b[3] = z;
            }
        }
        all[y] = b;
        return b;
    }

    private double valueAt(double px, double py, double pz, int s) {
        int l = s * LINK;
        float d = Float.intBitsToFloat(links[l]);
        int next = via[s];
        if (next < 0) return d;
        float ahead = Float.intBitsToFloat(links[l + 1]);
        int nc = next / STATES;
        int nx = nc % sx + x0;
        int nz = (nc / sx) % sz + z0;
        int ny = nc / (sx * sz) + y0;
        double[] area = target(nc);
        double ddx = area == null ? gap(px, nx, nx + 1) : gap(px, area[0], area[1]);
        double ddy = gap(py, ny, ny + 1);
        double ddz = area == null ? gap(pz, nz, nz + 1) : gap(pz, area[2], area[3]);
        double t = Math.min(1.0, Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz));
        return ahead + (d - ahead) * t;
    }
    private static final double RUN_PUSH = 0.1274;
    private static final double JUMP_PUSH = 0.3274;
    private static final double GROUND_DRAG = 0.546;

    public double takeoff(double px, double py, double pz, double vx, double vz, double hx, double hz, int runTicks,
                          double slack, double thrust, int maxTicks, double tickCost, double steerCost, int extraLayers,
                          AABB goal) {
        double qx = px;
        double qz = pz;
        double ux = vx;
        double uz = vz;
        double best = Double.POSITIVE_INFINITY;
        boolean unknown = false;
        boolean ran = true;
        double lastX = px;
        double lastZ = pz;
        int cy = (int) Math.floor(py + EPS) - y0;
        for (int k = 0; k <= runTicks; k++) {
            if (k > 0) {
                boolean held = standing(qx, cy, qz);
                double fromX = qx;
                double fromZ = qz;
                double dx = ux + RUN_PUSH * hx;
                double dz = uz + RUN_PUSH * hz;
                qx += dx;
                qz += dz;
                ux = dx * GROUND_DRAG;
                uz = dz * GROUND_DRAG;
                int cx = (int) Math.floor(qx) - x0;
                int cz = (int) Math.floor(qz) - z0;
                if (!inside(cx, cy, cz) || !passable(cx, cy, cz)) {
                    ran = false;
                    break;
                }
                if (held) {
                    lastX = fromX;
                    lastZ = fromZ;
                }
                if (!held) {
                    double d = landingFrom(qx, py - 0.0784, qz, ux, -0.1552, uz, thrust, maxTicks, tickCost, steerCost,
                            extraLayers, 0.0, 0.0, goal);
                    if (Double.isNaN(d)) unknown = true;
                    else if (k * tickCost + d < best) best = k * tickCost + d;
                    if (k > 1) {
                        double lo = 0.0;
                        double hi = 1.0;
                        for (int i = 0; i < 5; i++) {
                            double mid = (lo + hi) * 0.5;
                            if (standing(fromX + (lastX - fromX) * mid, cy, fromZ + (lastZ - fromZ) * mid)) hi = mid;
                            else lo = mid;
                        }
                        double ex = qx + (lastX - fromX) * hi;
                        double ez = qz + (lastZ - fromZ) * hi;
                        double e = landingFrom(ex + ux, py + 0.42, ez + uz, ux * GROUND_DRAG, 0.3332, uz * GROUND_DRAG, thrust,
                                maxTicks, tickCost, steerCost, extraLayers, JUMP_PUSH + slack, JUMP_PUSH * GROUND_DRAG, goal);
                        if (Double.isNaN(e)) unknown = true;
                        else if ((k + 1) * tickCost + e < best) best = (k + 1) * tickCost + e;
                    }
                    ran = false;
                    break;
                }
            }
            double d = landingFrom(qx + ux, py + 0.42, qz + uz, ux * GROUND_DRAG, 0.3332, uz * GROUND_DRAG, thrust, maxTicks,
                    tickCost, steerCost, extraLayers, JUMP_PUSH + slack, JUMP_PUSH * GROUND_DRAG, goal);
            if (Double.isNaN(d)) unknown = true;
            else if ((k + 1) * tickCost + d < best) best = (k + 1) * tickCost + d;
        }
        if (ran) {
            int cx = (int) Math.floor(qx) - x0;
            int cz = (int) Math.floor(qz) - z0;
            int s = stateAt(cx, cy, cz, true);
            if (s >= 0) {
                double d = runTicks * tickCost + valueAt(qx, py, qz, s);
                if (d < best) best = d;
            }
        }
        if (best < Double.POSITIVE_INFINITY) return best;
        return unknown ? Double.NaN : Double.POSITIVE_INFINITY;
    }

    public double landing(double px, double py, double pz, double vx, double vy, double vz, double thrust, int maxTicks,
                          double tickCost, double steerCost, int extraLayers, AABB goal) {
        return landingFrom(px, py, pz, vx, vy, vz, thrust, maxTicks, tickCost, steerCost, extraLayers, 0.0, 0.0, goal);
    }

    private double landingFrom(double px, double py, double pz, double vx, double vy, double vz, double thrust, int maxTicks,
                               double tickCost, double steerCost, int extraLayers, double reach0, double boost, AABB goal) {
        double y = py;
        double w = vy;
        double f = 1.0;
        double drift = 0.0;
        double reach = 0.0;
        int layer = (int) Math.floor(y + EPS);
        double best = Double.POSITIVE_INFINITY;
        int left = -1;
        int lowest = landingFloor();
        for (int n = 1; n <= maxTicks; n++) {
            y += w;
            w = (w - 0.08) * 0.98;
            int now = (int) Math.floor(y + EPS);
            if (now < layer) {
                double cx = px + vx * drift;
                double cz = pz + vz * drift;
                for (int l = layer; l > now && left != 0; l--) {
                    if (l - y0 >= sy) continue;
                    double v = landingLayerIn(cx, cz, l, reach + reach0 + boost * drift, steerCost, goal) + n * tickCost;
                    if (v < best) best = v;
                    if (left > 0) left--;
                    else if (left < 0 && best < Double.POSITIVE_INFINITY) left = extraLayers;
                }
            }
            drift += f;
            f *= 0.91;
            reach += thrust * drift;
            layer = now;
            if (left == 0 || now < lowest) return best;
        }
        return best < Double.POSITIVE_INFINITY ? best : Double.NaN;
    }

    private double landingLayerIn(double cx, double cz, int wy, double reach, double steerCost, AABB goal) {
        if (goal == null) return landingLayer(cx, cz, wy, reach, steerCost);
        int y = wy - y0;
        if (y < 0 || y >= sy) return Double.POSITIVE_INFINITY;
        double wide = reach + RouteProbe.HALF_WIDTH;
        int ax = (int) Math.floor(cx - wide) - x0;
        int bx = (int) Math.floor(cx + wide) - x0;
        int az = (int) Math.floor(cz - wide) - z0;
        int bz = (int) Math.floor(cz + wide) - z0;
        int[] bounds = layerBounds(y);
        if (ax < bounds[0]) ax = bounds[0];
        if (az < bounds[2]) az = bounds[2];
        if (bx > bounds[1]) bx = bounds[1];
        if (bz > bounds[3]) bz = bounds[3];
        double best = Double.POSITIVE_INFINITY;
        for (int z = az; z <= bz; z++) {
            for (int x = ax; x <= bx; x++) {
                int c = index(x, y, z);
                byte known = landingKind[c];
                if (known == 0) {
                    known = landingKindNow(x, y, z);
                    landingKind[c] = known;
                }
                if (known == 1) continue;
                int s = c * STATES + GROUNDED;
                double grow = known == 3 ? RouteProbe.HALF_WIDTH : 0.0;
                double lx = x + x0;
                double hx = lx + 1.0;
                double lz = z + z0;
                double hz = lz + 1.0;
                double glx = lx - grow;
                double ghx = hx + grow;
                double glz = lz - grow;
                double ghz = hz + grow;
                if (dist(s) == 0f) {
                    if (goal.min.x > glx) glx = goal.min.x;
                    if (goal.max.x < ghx) ghx = goal.max.x;
                    if (goal.min.z > glz) glz = goal.min.z;
                    if (goal.max.z < ghz) ghz = goal.max.z;
                    if (glx > ghx || glz > ghz) continue;
                }
                double ex = cx < glx ? glx : cx > ghx ? ghx : cx;
                double ez = cz < glz ? glz : cz > ghz ? ghz : cz;
                double d = Math.sqrt((ex - cx) * (ex - cx) + (ez - cz) * (ez - cz));
                if (d > reach) continue;
                double qx = ex < lx ? lx : ex > hx ? hx : ex;
                double qz = ez < lz ? lz : ez > hz ? hz : ez;
                double v = valueAt(qx, wy, qz, s) + (reach > 1.0e-9 ? steerCost * d / reach : 0.0);
                if (v < best) best = v;
            }
        }
        return best;
    }

    private boolean standing(double qx, int cy, double qz) {
        int ax = (int) Math.floor(qx - RouteProbe.HALF_WIDTH + EPS) - x0;
        int bx = (int) Math.floor(qx + RouteProbe.HALF_WIDTH - EPS) - x0;
        int az = (int) Math.floor(qz - RouteProbe.HALF_WIDTH + EPS) - z0;
        int bz = (int) Math.floor(qz + RouteProbe.HALF_WIDTH - EPS) - z0;
        for (int x = ax; x <= bx; x++) {
            for (int z = az; z <= bz; z++) {
                if (!inside(x, cy, z)) continue;
                Kind k = kindAt(x, cy, z);
                if (k == Kind.STEP || k == Kind.CLIMB || k == Kind.WATER) return true;
                if (inside(x, cy - 1, z) && hasTop(x, cy - 1, z)) return true;
            }
        }
        return false;
    }
}

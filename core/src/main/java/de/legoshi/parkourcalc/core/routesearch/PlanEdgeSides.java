package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class PlanEdgeSides {

    private static final boolean EARLIER = !"false".equals(System.getProperty("pkc.plan.edgeEarlier"));
    private static final double INERTIA = 0.005;
    private static final double ACTIVE = 1.0e-3;
    private static final double TINY = 1.0e-9;
    private static final double REACH = 2.0;
    private static final double FAR = 1.0e9;
    private static final double INSET = 1.0e-6;
    private static final double DEEP = 0.02;
    private static final double SAME = 1.0e-6;
    private static final long MOST_TICKS = 1L << 14;
    private static final double SLACK = 0.03;
    private static final int LINES = 24;
    private static final double GOLDEN = 0.5 * (Math.sqrt(5.0) - 1.0);

    static final class Flip {
        final int tick;
        final double[] cell;
        final double x;
        final double z;
        final double bound;
        final double away;
        final long row;
        double nextX = Double.NaN;
        double nextZ = Double.NaN;

        Flip(int tick, double[] cell, double x, double z, double bound, double away, long row) {
            this.tick = tick;
            this.cell = cell;
            this.x = x;
            this.z = z;
            this.bound = bound;
            this.away = away;
            this.row = row;
        }

        void place(double[] atX, double[] atZ) {
            atX[tick] = x;
            atZ[tick] = z;
            if (!Double.isNaN(nextX)) {
                atX[tick + 1] = nextX;
                atZ[tick + 1] = nextZ;
            }
        }
    }

    private static final class Ground {
        final List<double[]> blocks = new ArrayList<double[]>();
        final List<double[]> cells = new ArrayList<double[]>();
        List<double[]> support;
        Ground loose;
    }

    private static final class Force {
        final double[][] pull;
        double level;

        Force(int n) {
            pull = new double[2][n];
        }
    }

    private final PlanEdge edge;
    private final PlanEdgeCone cone;
    private final int n;
    private final Ground[] grounds;
    private final double[][] onPlace;
    private final double[][] onSpeed;
    private final double[][][] span;
    private final Force rest;
    private final Force side;
    private final Set<String> hard = new HashSet<String>();

    PlanEdgeSides(PlanEdge edge) {
        this.edge = edge;
        cone = edge.cone;
        n = edge.n;
        grounds = new Ground[n + 1];
        onPlace = new double[2][n + 1];
        onSpeed = new double[2][n + 1];
        span = new double[2][2][n + 1];
        rest = new Force(n);
        side = new Force(n);
    }

    double bound() {
        clear();
        double sum = 0.0;
        for (int k = 0; k < cone.rows; k++) {
            sum += load(k);
        }
        costates(rest, sum);
        return Math.min(cone.mostRoom, mixed(0.0, 1.0));
    }

    static double lift(PlanEdge.Found f, int g, int axis) {
        return INERTIA * Math.abs((axis == 0 ? f.pullX : f.pullZ)[g]);
    }

    boolean stays(Flip flip, Map<Integer, Flip> made) {
        for (int k = 0; k < cone.rows; k++) {
            if (cone.weight[k] > ACTIVE && !cone.onMove[k] && name(k) == flip.row) {
                hard.add(fact(flip.row, flip.tick, made));
                return true;
            }
        }
        return false;
    }

    List<Flip> flips(PlanEdge.Found f, Map<Integer, Flip> made) {
        List<Flip> out = new ArrayList<Flip>();
        Set<Long> asked = new HashSet<Long>();
        for (int k = 0; k < cone.rows; k++) {
            if (cone.weight[k] < ACTIVE || cone.onMove[k] || !asked.add(name(k))) {
                continue;
            }
            int first = EARLIER && cone.axis[k] == 0 ? Math.max(1, cone.tick[k] - 1) : cone.tick[k];
            for (int t = first; t <= Math.min(n, cone.tick[k] + 1); t++) {
                if (hard.isEmpty() || !hard.contains(fact(name(k), t, made))) {
                    flips(f, k, t, out);
                }
            }
        }
        return out;
    }

    private static String fact(long row, int tick, Map<Integer, Flip> made) {
        Flip before = made.get(tick - 1);
        Flip after = made.get(tick + 1);
        return row + "@" + tick + (before == null ? "" : "b" + said(before.cell)) + (after == null ? "" : "a" + said(after.cell));
    }

    private long name(int k) {
        long side = (cone.axis[k] == 0 ? 0L : 1L) + (cone.sign[k] > 0.0 ? 0L : 2L);
        return (Math.round(cone.limit[k] / SAME) * 4L + side) * MOST_TICKS + cone.tick[k];
    }

    private void flips(PlanEdge.Found f, int k, int t, List<Flip> out) {
        Ground ground = ground(t);
        if (ground == null || !known(ground, k)) {
            return;
        }
        without(k, t);
        Set<Spot> seen = new HashSet<Spot>();
        for (double[] raw : ground.cells) {
            if (implies(raw, k)) {
                continue;
            }
            double x = inner(raw[0], raw[1], f.x[t]);
            double z = inner(raw[2], raw[3], f.z[t]);
            if (implies(cell(ground, x, z), k)) {
                double line = cone.sign[k] * cone.limit[k];
                boolean low = cone.sign[k] < 0.0;
                x = cone.axis[k] == 0 ? inner(low ? raw[0] : line, low ? line : raw[1], x) : x;
                z = cone.axis[k] == 1 ? inner(low ? raw[2] : line, low ? line : raw[3], z) : z;
            }
            if (flip(ground, k, t, x, z, f, seen, out) && t < cone.tick[k]) {
                Flip made = out.get(out.size() - 1);
                made.nextX = f.x[t + 1] + x - f.x[t];
                made.nextZ = f.z[t + 1] + z - f.z[t];
            }
        }
        if (ground.loose != null && cone.tick[k] == t) {
            double past = cone.sign[k] * (cone.limit[k] + DEEP);
            double x = cone.axis[k] == 0 ? past : f.x[t];
            double z = cone.axis[k] == 0 ? f.z[t] : past;
            double[] next = nearest(ground.support, f.x[t + 1], f.z[t + 1]);
            if (!allowed(ground, x, z) && flip(ground.loose, k, t, x, z, f, seen, out)) {
                Flip made = out.get(out.size() - 1);
                made.nextX = next[0];
                made.nextZ = next[1];
            }
        }
    }

    private boolean flip(Ground ground, int k, int t, double x, double z, PlanEdge.Found f, Set<Spot> seen, List<Flip> out) {
        if (!allowed(ground, x, z)) {
            return false;
        }
        double[] cell = cell(ground, x, z);
        if (implies(cell, k) || !seen.add(new Spot(cell)) || !reaches(0, k, t, cell) || !reaches(1, k, t, cell)) {
            return false;
        }
        double bound = cone.mostRoom;
        for (int s = 0; s < 4; s++) {
            if (Math.abs(cell[s]) < FAR) {
                bound = Math.min(bound, against(t, s, cell[s]));
            }
        }
        out.add(new Flip(t, cell, x, z, bound, Far.of(x - f.x[t], z - f.z[t]), name(k)));
        return true;
    }

    private static double[] nearest(List<double[]> rects, double x, double z) {
        double least = Double.MAX_VALUE;
        double[] out = null;
        for (double[] r : rects) {
            double atX = inner(r[0], r[1], x);
            double atZ = inner(r[2], r[3], z);
            double far = Far.of(atX - x, atZ - z);
            if (far < least) {
                least = far;
                out = new double[]{atX, atZ};
            }
        }
        return out;
    }

    private boolean reaches(int axis, int k, int t, double[] cell) {
        for (double[][] line : span) {
            Arrays.fill(line[0], -FAR);
            Arrays.fill(line[1], FAR);
        }
        for (int j = 0; j < cone.rows; j++) {
            boolean gone = !cone.onMove[j] && (cone.tick[j] == t || cone.tick[j] == cone.tick[k] && cone.sign[j] == cone.sign[k] && Math.abs(cone.limit[j] - cone.limit[k]) < SAME);
            if (cone.axis[j] == axis && !gone) {
                double[][] line = span[cone.onMove[j] ? 1 : 0];
                int g = cone.tick[j];
                if (cone.sign[j] > 0.0) {
                    line[1][g] = Math.min(line[1][g], cone.limit[j] + SLACK);
                } else {
                    line[0][g] = Math.max(line[0][g], -cone.limit[j] - SLACK);
                }
            }
        }
        span[0][0][t] = cell[2 * axis] - SLACK;
        span[0][1][t] = cell[2 * axis + 1] + SLACK;
        double low = cone.start[axis];
        double high = low;
        double slow = 0.0;
        double fast = 0.0;
        for (int g = 0; g < n; g++) {
            if (cone.stop[axis][g]) {
                low = cone.wall[axis][g];
                high = low;
                slow = 0.0;
                fast = 0.0;
                if (g + 1 == t && (low < span[0][0][t] || low > span[0][1][t])) {
                    return false;
                }
                continue;
            }
            double glide = cone.glide[axis][g];
            if (glide != 0.0) {
                low = Math.max(span[0][0][g + 1], low + glide);
                high = Math.min(span[0][1][g + 1], high + glide);
                slow = glide;
                fast = glide;
                if (low > high) {
                    return false;
                }
                continue;
            }
            slow = Math.max(span[1][0][g + 1], (g == 0 ? cone.speed[axis] : cone.keep[axis][g] * slow) - edge.radius[g]);
            fast = Math.min(span[1][1][g + 1], (g == 0 ? cone.speed[axis] : cone.keep[axis][g] * fast) + edge.radius[g]);
            double nextLow = Math.max(span[0][0][g + 1], low + slow);
            double nextHigh = Math.min(span[0][1][g + 1], high + fast);
            slow = Math.max(slow, nextLow - high);
            fast = Math.min(fast, nextHigh - low);
            low = nextLow;
            high = nextHigh;
            if (low > high || slow > fast) {
                return false;
            }
        }
        return true;
    }

    private static final class Spot {
        private final long low;
        private final long high;
        private final long west;
        private final long east;

        private Spot(double[] cell) {
            low = Math.round(cell[0] / SAME);
            high = Math.round(cell[1] / SAME);
            west = Math.round(cell[2] / SAME);
            east = Math.round(cell[3] / SAME);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Spot)) {
                return false;
            }
            Spot s = (Spot) o;
            return low == s.low && high == s.high && west == s.west && east == s.east;
        }

        @Override
        public int hashCode() {
            long mixed = ((low * 31L + high) * 31L + west) * 31L + east;
            mixed *= 0x9E3779B97F4A7C15L;
            return (int) (mixed >>> 32);
        }
    }

    static String said(double[] cell) {
        StringBuilder b = new StringBuilder();
        for (double v : cell) {
            b.append(Math.round(v / SAME)).append(' ');
        }
        return b.toString();
    }

    private static double inner(double low, double high, double at) {
        double deep = Math.min(DEEP, 0.5 * (high - low));
        return Math.max(low + deep, Math.min(high - deep, at));
    }

    private boolean implies(double[] cell, int k) {
        int s = 2 * cone.axis[k] + (cone.sign[k] > 0.0 ? 1 : 0);
        return cone.sign[k] * cell[s] <= cone.limit[k] + SAME;
    }

    private boolean known(Ground ground, int k) {
        double at = cone.sign[k] * cone.limit[k];
        int s = 2 * cone.axis[k] + (cone.sign[k] > 0.0 ? 0 : 1);
        for (double[] r : ground.blocks) {
            if (Math.abs(r[s] - at) < SAME) {
                return true;
            }
        }
        if (ground.support != null && (ground.loose != null || ground.support.size() > 1)) {
            for (double[] r : ground.support) {
                if (Math.abs(r[s ^ 1] - at) < SAME) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean kept;

    private void clear() {
        for (int a = 0; a < 2; a++) {
            Arrays.fill(onPlace[a], 0.0);
            Arrays.fill(onSpeed[a], 0.0);
        }
    }

    private double load(int k) {
        (cone.onMove[k] ? onSpeed : onPlace)[cone.axis[k]][cone.tick[k]] += cone.sign[k] * cone.weight[k];
        return cone.weight[k] * cone.limit[k];
    }

    private void without(int out, int t) {
        clear();
        double sum = 0.0;
        double level = 0.0;
        long gone = name(out);
        for (int k = 0; k < cone.rows; k++) {
            if (cone.weight[k] < TINY || !cone.onMove[k] && (cone.tick[k] == t || name(k) == gone)) {
                continue;
            }
            level += load(k);
            sum += cone.weight[k];
        }
        kept = sum >= ACTIVE;
        if (!kept) {
            return;
        }
        costates(rest, level);
        for (double[] line : rest.pull) {
            for (int g = 0; g < n; g++) {
                line[g] /= sum;
            }
        }
        rest.level /= sum;
    }

    private void costates(Force to, double level) {
        double left = level;
        for (int a = 0; a < 2; a++) {
            double p = 0.0;
            double v = 0.0;
            for (int g = n - 1; g >= 0; g--) {
                p += onPlace[a][g + 1];
                v += onSpeed[a][g + 1];
                if (cone.stop[a][g]) {
                    left -= cone.wall[a][g] * p;
                    p = 0.0;
                    v = 0.0;
                    to.pull[a][g] = 0.0;
                } else if (cone.glide[a][g] != 0.0) {
                    left -= cone.glide[a][g] * (p + v);
                    v = 0.0;
                    to.pull[a][g] = 0.0;
                } else {
                    double both = p + v;
                    to.pull[a][g] = both;
                    if (g == 0) {
                        left -= cone.speed[a] * both;
                    }
                    v = g == 0 ? 0.0 : cone.keep[a][g] * both;
                }
            }
            left -= cone.start[a] * p;
        }
        to.level = left;
    }

    private double against(int t, int s, double at) {
        clear();
        double sign = s % 2 == 0 ? -1.0 : 1.0;
        onPlace[s / 2][t] = sign;
        costates(side, sign * at);
        double least = mixed(1.0, 0.0);
        if (!kept) {
            return least;
        }
        double low = 0.0;
        double high = 1.0;
        double a = high - GOLDEN * (high - low);
        double b = low + GOLDEN * (high - low);
        double atA = mixed(a, 1.0 - a);
        double atB = mixed(b, 1.0 - b);
        for (int i = 0; i < LINES; i++) {
            if (atA < atB) {
                high = b;
                b = a;
                atB = atA;
                a = high - GOLDEN * (high - low);
                atA = mixed(a, 1.0 - a);
            } else {
                low = a;
                a = b;
                atA = atB;
                b = low + GOLDEN * (high - low);
                atB = mixed(b, 1.0 - b);
            }
        }
        return Math.min(least, Math.min(mixed(0.0, 1.0), Math.min(atA, atB)));
    }

    private double mixed(double ofSide, double ofRest) {
        double sum = ofSide * side.level + ofRest * rest.level;
        for (int g = 0; g < n; g++) {
            double x = ofSide * side.pull[0][g] + ofRest * rest.pull[0][g];
            double z = ofSide * side.pull[1][g] + ofRest * rest.pull[1][g];
            sum += edge.radius[g] * Math.sqrt(x * x + z * z);
        }
        return sum;
    }

    private Ground ground(int tick) {
        if (grounds[tick] != null) {
            return grounds[tick];
        }
        for (PlanEdge.Part p : edge.parts) {
            int t = tick - p.from;
            if (t >= 1 && t <= p.rollout.length && p.scene != null) {
                grounds[tick] = ground(p, t);
                return grounds[tick];
            }
        }
        return null;
    }

    private static Ground ground(PlanEdge.Part p, int t) {
        Ground out = new Ground();
        WindowRollout r = p.rollout;
        boolean end = t == r.length;
        FastPlayer at = r.states[t];
        boolean climbs = r.climbsTo[t] >= 0 || r.climbsTo[t - 1] >= 0;
        boolean steps = false;
        double low = at.posY;
        double high = at.posY;
        if (!end && r.stepsTo[t] < 0 && !climbs) {
            low = Math.min(low, r.states[t + 1].posY);
            high = Math.max(high, r.states[t + 1].posY);
        }
        if (!end && r.landsLowOn[t] >= 0) {
            WindowContact lower = p.plan.contact(r.landsLowOn[t]).lower;
            out.support = lower.rects;
            low = Math.min(low, lower.height);
        } else if (!end && r.standsOn[t] >= 0) {
            out.support = p.plan.contact(r.standsOn[t]).rects;
            steps = p.rows.stepsFromEdge && at.onGround;
        } else if (r.stepsTo[t - 1] >= 0) {
            out.support = p.plan.contact(r.stepsTo[t - 1]).rects;
        }
        low += 1.0e-6;
        high += WindowScene.BODY - 1.0e-6;
        FastWorld world = p.scene.at(p.rows.offset + Math.min(t, r.length - 1));
        Set<Spot> seen = new HashSet<Spot>();
        for (int y = WindowScene.floor(low) - 1; y <= WindowScene.floor(high); y++) {
            for (int x = WindowScene.floor(at.posX - REACH); x <= WindowScene.floor(at.posX + REACH); x++) {
                for (int z = WindowScene.floor(at.posZ - REACH); z <= WindowScene.floor(at.posZ + REACH); z++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        if (y + kind.boxes[6 * q + 1] < high && y + kind.boxes[6 * q + 4] > low) {
                            double[] rect = WindowScene.grown(kind.boxes, 6 * q, x, z);
                            if (seen.add(new Spot(rect))) {
                                out.blocks.add(rect);
                            }
                        }
                    }
                }
            }
        }
        cells(out, at.posX, at.posZ);
        if (steps) {
            out.loose = new Ground();
            out.loose.blocks.addAll(out.blocks);
        }
        return out;
    }

    private static void cells(Ground out, double x, double z) {
        List<Double> xs = new ArrayList<Double>();
        List<Double> zs = new ArrayList<Double>();
        fresh(xs, x);
        fresh(zs, z);
        for (double[] r : out.blocks) {
            fresh(xs, r[0] - INSET);
            fresh(xs, r[1] + INSET);
            fresh(zs, r[2] - INSET);
            fresh(zs, r[3] + INSET);
        }
        if (out.support != null) {
            for (double[] r : out.support) {
                fresh(xs, r[0] + INSET);
                fresh(xs, r[1] - INSET);
                fresh(zs, r[2] + INSET);
                fresh(zs, r[3] - INSET);
            }
        }
        Set<Spot> seen = new HashSet<Spot>();
        for (double atX : xs) {
            for (double atZ : zs) {
                if (allowed(out, atX, atZ)) {
                    double[] cell = cell(out, atX, atZ);
                    if (seen.add(new Spot(cell))) {
                        out.cells.add(cell);
                    }
                }
            }
        }
    }

    private static void fresh(List<Double> known, double at) {
        for (double o : known) {
            if (Math.abs(o - at) < 0.1 * INSET) {
                return;
            }
        }
        known.add(at);
    }

    private static boolean allowed(Ground g, double x, double z) {
        for (double[] r : g.blocks) {
            if (x > r[0] && x < r[1] && z > r[2] && z < r[3]) {
                return false;
            }
        }
        if (g.support == null) {
            return true;
        }
        for (double[] r : g.support) {
            if (x > r[0] && x < r[1] && z > r[2] && z < r[3]) {
                return true;
            }
        }
        return false;
    }

    private static double[] cell(Ground g, double x, double z) {
        double[] out = {-FAR, FAR, -FAR, FAR};
        if (g.support != null) {
            double room = 0.0;
            for (double[] r : g.support) {
                double d = Math.min(Math.min(x - r[0], r[1] - x), Math.min(z - r[2], r[3] - z));
                if (d > room) {
                    room = d;
                    System.arraycopy(r, 0, out, 0, 4);
                }
            }
        }
        for (double[] r : g.blocks) {
            double west = r[0] - x;
            double east = x - r[1];
            double north = r[2] - z;
            double south = z - r[3];
            double most = Math.max(Math.max(west, east), Math.max(north, south));
            if (most == west) {
                out[1] = Math.min(out[1], r[0]);
            } else if (most == east) {
                out[0] = Math.max(out[0], r[1]);
            } else if (most == north) {
                out[3] = Math.min(out[3], r[2]);
            } else {
                out[2] = Math.max(out[2], r[3]);
            }
        }
        return out;
    }
}

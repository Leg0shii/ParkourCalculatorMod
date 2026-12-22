package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

final class ProofMap {

    static final int NEVER = 1 << 20;
    private static final double STEP = 0.6F;
    private static final double EDGE = 1.0e-5;
    private static final double CLIMB = 0.1177;
    private static final double RUNG = 0.1181;
    private static final double AIR_PUSH = 0.02601;
    private static final double JUMP_PUSH = 0.3275;
    private static final double TOP_SPEED = 0.395;
    private static final int LONGEST = 200;
    private static final double[] JUMP = arc(0.42F);
    private static final double[] DROP = arc(-0.0784000015258789);
    private static final double[] HANG = arc(CLIMB);
    private static final double[] SLIP = arc(-0.15D);

    private static final double[] NOTHING = new double[0];

    static final class Pad {
        final double x0;
        final double x1;
        final double z0;
        final double z1;
        final double low;
        double high;
        final boolean ladder;
        final boolean slime;
        double[] near = NOTHING;
        boolean goal;
        boolean pool;
        double[] sink;
        int toGoal = NEVER;
        int fromStart = NEVER;

        Pad(double x0, double x1, double z0, double z1, double low, double high, boolean ladder, boolean slime) {
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.low = low;
            this.high = high;
            this.ladder = ladder;
            this.slime = slime;
        }

        boolean plain() {
            return near.length == 0 && !goal && !touch();
        }

        boolean touch() {
            return ladder || pool;
        }
    }

    private final double[] walked = new double[LONGEST + 1];
    private final double[] hung = new double[LONGEST + 1];
    private final double[] waded = new double[LONGEST + 1];
    private double[] soar;
    private double entry;
    private double highest;
    double apex;
    double lowStart;
    private final double[] far = new double[LONGEST + 1];
    private final ProofSearch.Goal goal;
    private final double keep;
    private final double overrun;
    private List<Pad> pads = new ArrayList<Pad>();
    private Pad[] useful = new Pad[0];

    private static double[] arc(double speed) {
        double[] out = new double[LONGEST + 1];
        double y = 0.0;
        double v = speed;
        for (int n = 1; n <= LONGEST; n++) {
            y += v;
            out[n] = y;
            v = (v - 0.08D) * 0.9800000190734863D;
            if (Math.abs(v) < 0.005D) v = 0.0D;
        }
        return out;
    }

    ProofMap(List<FastWorld> worlds, double[] region, ProofSearch.Goal goal, FastPlayer start) {
        boolean ice = false;
        double top = region[4];
        for (int x = floor(region[0]); x <= floor(region[3]); x++) {
            for (int z = floor(region[2]); z <= floor(region[5]); z++) {
                for (int y = floor(region[1]); y <= floor(region[4]); y++) {
                    ice |= read(worlds, x, y, z);
                }
            }
        }
        if (ExactWater.ON) for (double[] b : ExactWater.pools(worlds, region)) {
            Pad pool = new Pad(b[0], b[3], b[2], b[5], b[1], b[4], false, false);
            pool.pool = true;
            pads.add(pool);
        }
        highest = top + 2.0;
        this.goal = goal;
        double fast = Math.max(TOP_SPEED, Math.hypot(start.motionX, start.motionZ));
        keep = ice ? 0.8919 : slippery() ? 0.7281 : 0.5461;
        if (slippery()) fast = Math.max(fast, 0.68);
        if (ice) fast = Math.max(fast, 0.8918 * JUMP_PUSH / (1.0 - 0.8918));
        overrun = fast + AIR_PUSH + 0.001;
        double speed = fast + JUMP_PUSH;
        double hang = 0.2122;
        for (int n = 1; n <= LONGEST; n++) {
            walked[n] = walked[n - 1] + speed;
            speed = speed * (n == 1 ? keep : 0.9101) + AIR_PUSH;
            hung[n] = hung[n - 1] + hang;
            hang = hang * 0.9101 + AIR_PUSH;
        }
        double wade = fast + ExactWater.PUSH;
        for (int n = 1; n <= LONGEST; n++) {
            waded[n] = waded[n - 1] + wade;
            wade = n == 1 ? wade * 0.8001 : wade * 0.9101 + AIR_PUSH;
            wade = n == 1 ? wade + AIR_PUSH : wade;
        }
        entry = start.motionY;
        soar = ExactWater.soar(LONGEST, slippery() ? 4.0 : start.motionY);
        List<Pad> goals = new ArrayList<Pad>();
        for (Pad p : pads) {
            if (p.touch() || Math.abs(p.low - goal.y) > goal.tolerance + EDGE) continue;
            double x0 = Math.max(p.x0 - overrun, goal.minX);
            double x1 = Math.min(p.x1 + overrun, goal.maxX);
            double z0 = Math.max(p.z0 - overrun, goal.minZ);
            double z1 = Math.min(p.z1 + overrun, goal.maxZ);
            if (x0 > x1 + EDGE || z0 > z1 + EDGE) continue;
            Pad g = new Pad(x0, x1, z0, z1, p.low, p.high, false, p.slime);
            g.toGoal = 0;
            g.goal = true;
            goals.add(g);
        }
        pads.addAll(goals);
        far(fast);
        markSteps();
        lift();
        backward(goals);
    }

    private void far(double fast) {
        double walk = Math.max(0.1301, (JUMP_PUSH - 0.2) * 1.03);
        double air = fast;
        double run = fast;
        double airWay = 0.0;
        double runWay = 0.0;
        for (int n = 1; n <= LONGEST; n++) {
            double fly = air + AIR_PUSH;
            double leap = run + JUMP_PUSH;
            double step = run + walk;
            double nextAirWay = Math.max(airWay + fly, runWay + leap);
            double nextRunWay = Math.max(airWay + fly, runWay + step);
            air = Math.max(fly * 0.9101, leap * keep);
            run = Math.max(fly * 0.9101, step * keep);
            airWay = nextAirWay;
            runWay = nextRunWay;
            far[n] = Math.max(airWay, runWay);
        }
    }

    private boolean slippery() {
        for (Pad p : pads) if (p.slime) return true;
        return false;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private boolean read(List<FastWorld> worlds, int x, int y, int z) {
        boolean ice = false;
        boolean covered = true;
        for (FastWorld w : worlds) {
            BlockKind above = w.at(x, y + 1, z);
            covered &= above.boxCount == 1 && above.boxes[0] <= 0 && above.boxes[1] <= 0 && above.boxes[2] <= 0
                    && above.boxes[3] >= 1 && above.boxes[4] >= 1 && above.boxes[5] >= 1;
        }
        Set<BlockKind> seen = new HashSet<BlockKind>();
        for (FastWorld w : worlds) {
            BlockKind kind = w.at(x, y, z);
            if (!seen.add(kind)) continue;
            if (kind.slipperiness > 0.9F) ice = true;
            if (kind.has(BlockKind.LADDER)) {
                for (double at = y; at < y + 1; at += RUNG) {
                    pads.add(new Pad(x, x + 1, z, z + 1, at, Math.min(y + 1, at + RUNG), true, false));
                }
            }
            double half = ProofRuleLines.HALF;
                        for (int i = 0; i < kind.boxCount; i++) {
                double[] b = ProofRuleLines.box(kind, i, x, y, z);
                if (covered && b[4] >= y + 1) continue;
                pads.add(new Pad(b[0] - half, b[3] + half, b[2] - half, b[5] + half, b[4], b[4], false, slimeUnder(worlds, x, floor(b[4] - 0.20000000298023224D), z)));
            }
        }
        return ice;
    }

    private static boolean slimeUnder(List<FastWorld> worlds, int x, int y, int z) {
        for (FastWorld w : worlds) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) if (w.at(x + dx, y, z + dz).has(BlockKind.SLIME)) return true;
            }
        }
        return false;
    }

    private void markSteps() {
        for (Pad p : pads) {
            if (p.touch()) continue;
            TreeSet<Double> found = new TreeSet<Double>();
            for (Pad q : pads) {
                if (q.touch() || q == p || q.low >= p.low - EDGE || q.low < p.low - STEP - 3.92 || gap(p, q.x0, q.x1, q.z0, q.z1) > overrun) continue;
                found.add(q.low);
            }
            p.near = new double[found.size()];
            int n = 0;
            for (double y : found) p.near[n++] = y;
        }
    }

    private void lift() {
        for (Pad p : pads) {
            if (p.pool) p.sink = ExactWater.sink(LONGEST, Math.min(entry, 0.0D) + fallen(p));
            if (p.touch() || p.near.length == 0) continue;
            double most = p.low;
            for (double floor : p.near) {
                int n = 1;
                while (n < LONGEST && DROP[n] > floor - highest) n++;
                most = Math.max(most, floor + DROP[n - 1] - DROP[n]);
            }
            p.high = Math.min(highest, most);
        }
    }

    private double fallen(Pad pool) {
        int n = 1;
        while (n < LONGEST && DROP[n] > pool.low - highest) n++;
        return Math.min(-0.0784000015258789, DROP[n] - DROP[n - 1]);
    }

    private static int steps(double[] arc, double[] drop, double low, double high, Pad to) {
        int best = NEVER;
        for (double floor : to.near) {
            double needed = to.low - STEP - floor - EDGE;
            if (low <= floor + EDGE && high >= floor - EDGE && needed <= 0.0) return 1;
            for (int n = 1; n <= LONGEST; n++) {
                if (high + arc[n] > floor + EDGE || arc[n] >= arc[n - 1] && arc[n] != 0.0) continue;
                if (arc[n - 1] - arc[n] < needed) break;
                int fall = 1;
                while (drop[fall - 1] - drop[fall] < needed && (arc[fall - 1] - arc[fall] < needed)) fall++;
                best = Math.min(best, fall);
                break;
            }
        }
        return best;
    }

    private static double gap(Pad p, double x0, double x1, double z0, double z1) {
        double dx = Math.max(0.0, Math.max(p.x0 - x1, x0 - p.x1));
        double dz = Math.max(0.0, Math.max(p.z0 - z1, z0 - p.z1));
        return dx == 0.0 ? dz : dz == 0.0 ? dx : Math.sqrt(dx * dx + dz * dz);
    }

    private int earliest(double[] arc, double from, double high, Pad to, double step) {
        double rise = to.low - step - high - EDGE;
        if (rise > 0.0) {
            for (int n = 1; n <= LONGEST && arc[n] > arc[n - 1]; n++) if (arc[n] >= rise) return to.touch() ? n : n + 1;
            return NEVER;
        }
        if (arc[1] > 0.0 && arc != JUMP && arc != HANG) {
            for (int n = 1; n <= LONGEST; n++) if (from + arc[n] <= to.high + EDGE) return Math.min(n, falls(DROP, from, to.high));
            return NEVER;
        }
        if (arc == JUMP) return falls(DROP, from, to.high);
        if (arc == HANG) return falls(SLIP, from, to.high);
        for (int n = 1; n <= LONGEST; n++) if (from + arc[n] <= to.high + EDGE) return n;
        return NEVER;
    }

    private static int falls(double[] arc, double from, double to) {
        for (int n = 1; n <= LONGEST; n++) if (from + arc[n] <= to + EDGE) return n;
        return NEVER;
    }

    private static int latest(double[] arc, double high, Pad to, double step) {
        for (int n = 1; n <= LONGEST; n++) if (high + arc[n] < to.low - step - EDGE && arc[n] <= arc[n - 1]) return n;
        return LONGEST;
    }

    private int swims(Pad from, Pad to) {
        double gap = gap(from, to.x0, to.x1, to.z0, to.z1) - EDGE;
        double rise = to.low - from.high - EDGE;
        int first = NEVER;
        if (rise > 0.0) {
            for (int n = 1; n <= LONGEST && soar[n] > soar[n - 1]; n++) if (soar[n] >= rise) {
                first = to.touch() ? n : n + 1;
                break;
            }
        } else {
            first = falls(from.sink, from.low, to.high);
        }
        int last = latest(soar, from.high, to, 0.0);
        int step = Math.min(steps(soar, from.sink, from.low, from.high, to), steps(from.sink, from.sink, from.low, from.high, to));
        if (step < NEVER) {
            first = Math.min(first, step);
            last = Math.max(last, latest(soar, from.high, to, STEP));
        }
        for (int n = first; n <= last && n <= LONGEST; n++) if (waded[to.plain() ? n - 1 : n] >= gap) return n;
        return NEVER;
    }

    private int ticks(Pad from, Pad to) {
        if (from.pool) return swims(from, to);
        double gap = gap(from, to.x0, to.x1, to.z0, to.z1) - EDGE - (from.ladder ? 0.0 : overrun);
        double[] reach = from.ladder ? hung : walked;
        double[] arc = from.ladder ? HANG : JUMP;
        if (!from.ladder && !to.touch() && to.low <= from.high + STEP + EDGE && to.high >= from.low - EDGE && gap <= reach[1]) return 1;
        int first;
        int last;
        if (from.slime) {
            if (to.low > highest) return NEVER;
            first = bounce(from.high, to);
            if (first == NEVER) return NEVER;
            if (to.high < from.low) first = Math.max(first, falls(DROP, from.low, to.high));
            last = LONGEST;
        } else {
            first = earliest(arc, from.low, from.high, to, 0.0);
            last = latest(arc, from.high, to, 0.0);
            int step = from.ladder ? Math.min(steps(arc, SLIP, from.low, from.high, to), steps(SLIP, SLIP, from.low, from.high, to)) : steps(arc, DROP, from.low, from.high, to);
            if (step < NEVER) {
                first = Math.min(first, Math.max(step, earliest(arc, from.low, from.high, to, STEP)));
                last = Math.max(last, latest(arc, from.high, to, STEP));
            }
        }
        for (int n = first; n <= last && n <= LONGEST; n++) if (reach[to.plain() ? n - 1 : n] >= gap) return n;
        return NEVER;
    }

    private int bounce(double from, Pad to) {
        int n = 1;
        while (n < LONGEST && DROP[n] > from - highest) n++;
        double speed = Math.max(0.42, DROP[n - 1] - DROP[n]);
        double rise = to.low - STEP - from - EDGE;
        double up = 0.0;
        for (int t = 1; t <= LONGEST; t++) {
            up += speed;
            if (up >= rise) return t;
            speed = (speed - 0.08D) * 0.98001D;
            if (speed <= 0.0) return NEVER;
        }
        return NEVER;
    }

    private int distance(double gap) {
        for (int n = 0; n <= LONGEST; n++) if (far[n] >= gap - EDGE) return n;
        return LONGEST;
    }

    private void backward(List<Pad> goals) {
        boolean[] done = new boolean[pads.size()];
        Pad[] all = pads.toArray(new Pad[0]);
        int[] apart = new int[all.length];
        for (int i = 0; i < all.length; i++) {
            if (!all[i].goal) apart[i] = distance(gap(all[i], goal.minX, goal.maxX, goal.minZ, goal.maxZ) - (all[i].touch() ? 0.0 : overrun));
        }
        while (true) {
            int best = -1;
            for (int i = 0; i < all.length; i++) if (!done[i] && all[i].toGoal < NEVER && (best < 0 || all[i].toGoal < all[best].toGoal)) best = i;
            if (best < 0) return;
            done[best] = true;
            for (int i = 0; i < all.length; i++) {
                if (done[i]) continue;
                int n = ticks(all[i], all[best]);
                if (n < NEVER) all[i].toGoal = Math.min(all[i].toGoal, Math.max(apart[i], all[best].toGoal + n));
            }
        }
    }

    void limit(int horizon, ProofNode start) {
        lowStart = start.y;
        double apex = start.y;
        double[] own = arc(Math.max(start.ground ? 0.42F : 0.0, start.vy));
        for (int n = 1; n < LONGEST; n++) apex = Math.max(apex, start.y + own[n]);
        this.apex = apex;
        for (int round = 0; round < 6; round++) {
            for (Pad p : pads) {
                p.fromStart = NEVER;
                if (!p.goal) p.toGoal = NEVER;
            }
            lift();
            List<Pad> goals = new ArrayList<Pad>();
            for (Pad p : pads) if (p.goal) goals.add(p);
            backward(goals);
            forward(horizon, start);
            double top = apex;
            for (Pad p : useful) top = Math.max(top, p.high + 1.2523);
            top += 0.01;
            if (top >= highest) break;
            highest = top;
        }
    }

    private void forward(int horizon, ProofNode start) {
        double x0 = -start.set.support(-1, 0, 0);
        double x1 = start.set.support(1, 0, 0);
        double z0 = -start.set.support(0, -1, 0);
        double z1 = start.set.support(0, 1, 0);
        List<Pad> all = new ArrayList<Pad>();
        for (Pad p : pads) if (p.toGoal <= horizon) all.add(p);
        for (Pad p : all) p.fromStart = arrive(start.set, start.y, start.y, start.vy, start.ground, p, horizon);
        Set<Pad> open = new HashSet<Pad>(all);
        while (true) {
            Pad best = null;
            for (Pad p : open) if (p.fromStart < NEVER && (best == null || p.fromStart < best.fromStart)) best = p;
            if (best == null) break;
            open.remove(best);
            best.fromStart = Math.max(best.fromStart, distance(gap(best, x0, x1, z0, z1)));
            for (Pad p : open) {
                int n = ticks(best, p);
                if (n < NEVER) p.fromStart = Math.min(p.fromStart, best.fromStart + n);
            }
        }
        List<Pad> kept = new ArrayList<Pad>();
        for (Pad p : all) if (p.fromStart + p.toGoal <= horizon) kept.add(p);
        kept.sort((a, b) -> Integer.compare(a.toGoal, b.toGoal));
        useful = kept.toArray(new Pad[0]);
    }

    Pad[] useful() {
        return useful;
    }

    int size() {
        return pads.size();
    }

    boolean alive(ProofSet set, double low, double high, double vy, boolean ground, int ticks) {
        double[] arc = null;
        double x0 = -set.support(-1, 0, 0);
        double x1 = set.support(1, 0, 0);
        double z0 = -set.support(0, -1, 0);
        double z1 = set.support(0, 1, 0);
        double left = set.supportSpeed(-1, 0);
        double right = set.supportSpeed(1, 0);
        double back = set.supportSpeed(0, -1);
        double forth = set.supportSpeed(0, 1);
        for (Pad p : useful) {
            if (p.toGoal > ticks) break;
            if (inside(p, low, high, ground, x0, x1, z0, z1)) return true;
            if (arc == null) arc = arc(Math.abs(vy) < 0.005D ? 0.0D : vy);
            if (arrive(p, arc, low, high, vy, ground, x0, x1, z0, z1, left, right, back, forth, ticks - p.toGoal) < NEVER) return true;
        }
        return false;
    }

    boolean wets(ProofSet set, double low, double high, double vy, boolean ground, int ticks) {
        for (Pad p : useful) if (p.pool && p.toGoal <= ticks && arrive(set, low, high, vy, ground, p, ticks - p.toGoal) < NEVER) return true;
        return false;
    }

    int pools() {
        int n = 0;
        for (Pad p : useful) if (p.pool) n++;
        return n;
    }

    double top() {
        return highest;
    }

    private static boolean inside(Pad p, double low, double high, boolean ground, double x0, double x1, double z0, double z1) {
        return (p.touch() || ground) && p.low <= high + EDGE && p.high >= low - EDGE
                && p.x0 <= x1 + EDGE && p.x1 >= x0 - EDGE && p.z0 <= z1 + EDGE && p.z1 >= z0 - EDGE;
    }

    private int arrive(ProofSet set, double low, double high, double vy, boolean ground, Pad to, int ticks) {
        double x0 = -set.support(-1, 0, 0);
        double x1 = set.support(1, 0, 0);
        double z0 = -set.support(0, -1, 0);
        double z1 = set.support(0, 1, 0);
        if (inside(to, low, high, ground, x0, x1, z0, z1)) return 0;
        return arrive(to, arc(Math.abs(vy) < 0.005D ? 0.0D : vy), low, high, vy, ground, x0, x1, z0, z1, set.supportSpeed(-1, 0),
                set.supportSpeed(1, 0), set.supportSpeed(0, -1), set.supportSpeed(0, 1), ticks);
    }

    private int arrive(Pad to, double[] own, double low, double high, double vy, boolean ground, double x0, double x1, double z0, double z1,
                       double left, double right, double back, double forth, int ticks) {
        double[] arc = ground && vy <= 0.42 ? JUMP : own;
        int first = earliest(arc, low, high, to, 0.0);
        int last = latest(arc, high, to, 0.0);
        int step = ground ? 1 : steps(arc, DROP, low, high, to);
        if (step < NEVER) {
            first = Math.min(first, Math.max(step, earliest(arc, low, high, to, STEP)));
            last = Math.max(last, latest(arc, high, to, STEP));
        }
        if (ground) {
            if (to.low <= high + STEP + EDGE && to.high >= low - EDGE) first = 1;
        }
        last = Math.min(last, ticks);
        if (first > last) return NEVER;
        double lead = 0.0;
        double push = 0.0;
        double carry = 1.0;
        double speed = 0.0;
        for (int n = 1; n <= last; n++) {
            speed += n == 1 && ground ? JUMP_PUSH : AIR_PUSH;
            lead += carry;
            push += speed;
            double kept = n == 1 && ground ? keep : 0.9101;
            carry *= kept;
            speed *= kept;
            if (n < first) continue;
            if (x1 + Math.max(0.0, lead * right) + push < to.x0 - EDGE || x0 - Math.max(0.0, lead * left) - push > to.x1 + EDGE) continue;
            if (z1 + Math.max(0.0, lead * forth) + push < to.z0 - EDGE || z0 - Math.max(0.0, lead * back) - push > to.z1 + EDGE) continue;
            return n;
        }
        return NEVER;
    }

    double[] bounds() {
        double[] out = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (Pad p : useful) {
            out[0] = Math.min(out[0], p.x0);
            out[1] = Math.min(out[1], p.low);
            out[2] = Math.min(out[2], p.z0);
            out[3] = Math.max(out[3], p.x1);
            out[4] = Math.max(out[4], p.high);
            out[5] = Math.max(out[5], p.z1);
        }
        return out;
    }

    double[] tops() {
        double[] out = new double[useful.length];
        int n = 0;
        for (Pad p : useful) if (!p.touch()) out[n++] = p.low;
        out = Arrays.copyOf(out, n);
        Arrays.sort(out);
        int m = 0;
        for (int i = 0; i < n; i++) if (m == 0 || out[m - 1] != out[i]) out[m++] = out[i];
        return Arrays.copyOf(out, m);
    }

    double[][] floors() {
        java.util.TreeMap<Double, Double> found = new java.util.TreeMap<Double, Double>();
        for (Pad p : useful) {
            if (p.touch()) continue;
            for (double floor : p.near) found.merge(floor, p.low, Math::min);
        }
        double[][] out = new double[2][found.size()];
        int n = 0;
        for (java.util.Map.Entry<Double, Double> e : found.entrySet()) {
            out[0][n] = e.getKey();
            out[1][n++] = e.getValue();
        }
        return out;
    }

    double[] peaks(double[] tops) {
        double[] out = tops.clone();
        for (Pad p : useful) {
            if (p.touch()) continue;
            int i = Arrays.binarySearch(tops, p.low);
            out[i] = Math.max(out[i], p.high);
        }
        return out;
    }

    int least(double low, double high, boolean ladder) {
        for (Pad p : useful) if (!p.pool && p.ladder == ladder && p.low <= high + EDGE && p.high >= low - EDGE) return p.toGoal;
        return NEVER;
    }

    String describe() {
        StringBuilder out = new StringBuilder();
        for (Pad p : useful) {
            out.append(String.format(java.util.Locale.ROOT, "PAD %s y %.3f x %.2f..%.2f z %.2f..%.2f start %d goal %d%s%n", p.pool ? "pool" : p.ladder ? "ladder" : "top", p.low,
                    p.x0, p.x1, p.z0, p.z1, p.fromStart, p.toGoal, p.near.length > 0 ? " near" : ""));
        }
        return out.toString();
    }

    int slimes() {
        int n = 0;
        for (Pad p : useful) if (p.slime) n++;
        return n;
    }

    int[] slimeRows() {
        int[] out = new int[useful.length];
        int n = 0;
        for (Pad p : useful) if (p.slime) out[n++] = floor(p.low - 0.20000000298023224D);
        return Arrays.copyOf(out, n);
    }

    int[] ladderRows() {
        int[] out = new int[useful.length];
        int n = 0;
        for (Pad p : useful) if (p.ladder) out[n++] = floor(p.low + EDGE);
        return Arrays.copyOf(out, n);
    }
}

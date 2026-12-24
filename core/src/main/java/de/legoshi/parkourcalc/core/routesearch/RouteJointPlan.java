package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

final class RouteJointPlan {

    static final double MARGIN = Double.parseDouble(System.getProperty("pkc.route.jointMargin", "2.0e-5"));
    private static final double RELEVANT = 1.3;
    private static final double INSET = 1.0e-4;
    private static final double JUMP_PUSH = 0.2;
    private static final double ANYWHERE = 50.0;
    private static final double ANY_SPEED = 0.75;
    private static final double NEAR = 0.4;
    private static final double TOUCH = 1.0e-9;
    private static final double TOUCH_HEIGHT = 1.0e-7;
    private static final double PRESS = 5.0;
    private static final double SKEWED_UNDER = 0.967;
    private static final boolean BOTH_SIDES = !"false".equals(System.getProperty("pkc.route.jointBothSides"));
    private static final boolean UP = !"false".equals(System.getProperty("pkc.route.jointUp"));
    private static final double CUT = 0.0049999;
    private static final double CUT_OUT = 0.00501;
    private static final RouteJointScript.Step NOTHING = new RouteJointScript.Step();
    private static final int FINER = Integer.getInteger("pkc.route.jointFiner", 8);
    private static final double FINE = 1.0e-7;
    private static final int PASSES = 24;
    private static final int TILTS = 6;
    private static final double TURNS_UNDER = 1.0e-2;
    private static final int TURNED = Integer.getInteger("pkc.route.jointTurned", 2);
    private static final double CLASH = Double.parseDouble(System.getProperty("pkc.route.jointClash", "1.0e4"));
    private static final double STUCK = Double.parseDouble(System.getProperty("pkc.route.jointStuck", "1.0e-4"));
    private static final double NEARBY = 0.8;
    private static final boolean HOLDS = !"false".equals(System.getProperty("pkc.route.jointHolds"));
    private static final double EARLY = Double.parseDouble(System.getProperty("pkc.route.jointEarly", "1.0e-3"));
    private static final double FAR_OFF = 30.0;

    final RouteJointScript script;
    final RouteJointChain chain;
    private double[][] closeBy = new double[16][];
    private double[][] across = new double[16][];
    private double[] acrossX = new double[33];
    final double[] goal;
    static final class Choice {
        final int tick;
        final int kind;
        final double[] rect;
        double price;

        Choice(int tick, int kind, double[] rect) {
            this.tick = tick;
            this.kind = kind;
            this.rect = rect;
        }

        String name() {
            return tick + "k" + kind + Arrays.toString(rect);
        }

        boolean is(int t, int k, double[] r) {
            return tick == t && kind == k && Math.abs(rect[0] - r[0]) + Math.abs(rect[1] - r[1]) + Math.abs(rect[2] - r[2]) + Math.abs(rect[3] - r[3]) < 1.0e-6;
        }
    }

    private static final int SUPPORT = 4;
    private static final int SIDE_LATE = 5;
    private static final int SIDE_EARLY = 6;
    private static final int CUTS = 7;
    private static final int MOST_CUTS = Integer.getInteger("pkc.route.jointCuts", 2);
    private static final double CUT_REACH = 4.0;
    private static final double CUT_WORTH = 0.1;
    private int later;
    private Choice[] why;
    List<Choice> banned = new ArrayList<Choice>();
    int n;
    int first;
    boolean loose;
    private boolean blank;
    private int lost;
    boolean warm;
    boolean gentle;
    boolean whole;
    RouteJointScript.Step[] steps;
    int[] counts;
    int[] stayAt;
    double[] x;
    double[] z;
    double cost;
    double margin = MARGIN;
    double lastHold = 1.0e-6;
    private double parent = Double.MAX_VALUE;
    int passes;
    private final double[] box = new double[4];
    boolean[] cutX;
    boolean[] cutZ;
    static final double RESTS = 1.0e3;
    static final double SLIM = 1.0e2;
    static final double SLIM_PART = 0.98F;
    final Map<Integer, Double> forced = new TreeMap<Integer, Double>();
    private double nearX;
    private double nearZ;
    private int[][] sides;
    private double[][][] seen;

    RouteJointPlan(RouteJointScript script, double[] goal, int most) {
        this.script = script;
        this.goal = goal;
        chain = new RouteJointChain(most);
    }

    static int[] ownCounts(RouteJointScript script) {
        int[] out = new int[script.stays.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = script.stays.get(i).ticks;
        }
        return out;
    }

    void begin(int[] ownCounts, RouteJointPlan like) {
        begin(ownCounts, like, 0);
    }

    void begin(int[] ownCounts, RouteJointPlan like, int lean) {
        counts = ownCounts.clone();
        int own = script.steps.length;
        int total = own;
        for (int i = 0; i < counts.length; i++) {
            total += counts[i] - script.stays.get(i).ticks;
        }
        n = total;
        steps = new RouteJointScript.Step[n];
        stayAt = new int[n];
        cutX = new boolean[n];
        cutZ = new boolean[n];
        x = new double[n + 1];
        z = new double[n + 1];
        sides = new int[n + 1][];
        seen = new double[n + 1][][];
        int[] oldCounts = like == null ? ownCounts(script) : like.counts;
        int to = 0;
        int from = 0;
        chain.n = n;
        chain.from = 0;
        first = 0;
        loose = false;
        whole = true;
        for (int i = 0; i < own; ) {
            int k = script.stayOf[i];
            if (k < 0) {
                steps[to] = script.steps[i];
                stayAt[to] = -1;
                guess(to, from, 0.0, like);
                to++;
                from++;
                i++;
                continue;
            }
            RouteJointScript.Stay stay = script.stays.get(k);
            int have = oldCounts[k];
            int want = counts[k];
            for (int j = 0; j < want; j++) {
                steps[to] = j == want - 1 ? script.steps[stay.first + stay.ticks - 1] : have == want ? script.steps[stay.first + j] : stay.run;
                stayAt[to] = k;
                double at = lean == 1 ? j == want - 1 ? have - 1 : Math.min(j, Math.max(0, have - 2))
                        : lean == 2 ? Math.max(0, j - want + have)
                        : want == 1 ? have - 1 : (double) j * (have - 1) / (want - 1);
                int low = Math.min(have - 1, (int) at);
                guess(to, from + low, at - low, like);
                to++;
            }
            from += have;
            i += stay.ticks;
        }
        guess(n, from, 0.0, like);
        chain.startX = script.path[0][0];
        chain.startZ = script.path[0][1];
        chain.moveX = script.start.motionX;
        chain.moveZ = script.start.motionZ;
        for (int t = 0; t < n; t++) {
            RouteJointScript.Step s = steps[t];
            cutX[t] = s.cutX;
            cutZ[t] = s.cutZ;
            chain.radius[t] = s.radius;
            chain.full[t] = false;
            chain.clamps[t] = s.ladder;
            chain.stopX[t] = s.stopX;
            chain.stopZ[t] = s.stopZ;
            chain.wallX[t] = s.wallX;
            chain.wallZ[t] = s.wallZ;
            if (t > 0 && stayAt[t] >= 0) {
                double most = CUT / steps[t - 1].carry;
                cutX[t] |= Math.abs(x[t] - x[t - 1]) <= most;
                cutZ[t] |= Math.abs(z[t] - z[t - 1]) <= most;
            }
        }
    }

    int stayStart(int stay) {
        int t = 0;
        while (t < n && stayAt[t] != stay) {
            t++;
        }
        return t;
    }

    void shake(Random random, double wide) {
        double[] a = new double[4];
        double[] b = new double[4];
        for (int k = 0; k < 4; k++) {
            a[k] = wide * random.nextGaussian();
            b[k] = wide * random.nextGaussian();
        }
        for (int t = 1; t <= n; t++) {
            for (int k = 0; k < 4; k++) {
                double part = StrictMath.sin((k + 1) * Math.PI * t / (n + 1));
                x[t] += part * a[k];
                z[t] += part * b[k];
            }
        }
    }

    private static final boolean NEXT_TOLD = Boolean.getBoolean("pkc.route.jointNextTold");

    void window(int a, int b) {
        int end = b + 1 < counts.length ? stayStart(b + 1) : n;
        whole = end == n;
        if (!whole && !NEXT_TOLD) {
            steps[end] = script.stays.get(b + 1).run.copy();
            steps[end].stands = false;
        }
        n = end;
        chain.n = end;
        if (a > 0) {
            first = stayStart(a - 1) + counts[a - 1] - 2;
            if (first < 0) {
                first = 0;
                return;
            }
            for (int j = 0; script.plain != null && !NEXT_TOLD && j < script.plain[a].length; j++) {
                steps[first + 1 + j] = script.plain[a][j];
                chain.radius[first + 1 + j] = script.plain[a][j].radius;
            }
            loosen();
        }
    }

    private void loosen() {
        loose = true;
        chain.from = first;
        chain.startX = x[first];
        chain.startZ = z[first];
        chain.moveX = 0.0;
        chain.moveZ = 0.0;
        for (int t = first; t < first + 2; t++) {
            chain.radius[t] = t == first ? ANYWHERE : ANY_SPEED;
            chain.stopX[t] = false;
            chain.stopZ[t] = false;
            chain.clamps[t] = false;
            cutX[t] = false;
            cutZ[t] = false;
            chain.thrustX[t] = x[t + 1] - x[t];
            chain.thrustZ[t] = z[t + 1] - z[t];
        }
    }

    boolean block(int end) {
        first = stayStart(0) - 2;
        if (first < 0) {
            return false;
        }
        whole = end == n;
        n = end;
        chain.n = end;
        loosen();
        blank = true;
        chain.tiltAt = first + 2;
        return true;
    }

    void seed(RouteJointPlan other, int at, int until, boolean bans) {
        int far = until - n;
        for (int t = n; t >= first; t--) {
            int k = Math.max(at - 2 + t - first, t + far);
            k = Math.max(other.first, Math.min(t - first < 2 ? at - 2 + t - first : k, other.n));
            x[t] = other.x[k];
            z[t] = other.z[k];
            if (t < n && k < other.n) {
                chain.thrustX[t] = other.chain.thrustX[k];
                chain.thrustZ[t] = other.chain.thrustZ[k];
                cutX[t] = !free(t) && other.cutX[k];
                cutZ[t] = !free(t) && other.cutZ[k];
            }
        }
        for (Choice c : other.banned) {
            if (bans && c.tick - far > first + 1 && c.tick <= until) {
                banned.add(new Choice(c.tick - far, c.kind, c.rect));
            }
        }
        if (loose) {
            chain.startX = x[first];
            chain.startZ = z[first];
            for (int t = first; t < first + 2; t++) {
                chain.thrustX[t] = x[t + 1] - x[t];
                chain.thrustZ[t] = z[t + 1] - z[t];
            }
        }
    }

    void take(RouteJointPlan part, int at, int until) {
        int far = until - part.n;
        for (int t = Math.max(at, first + 1); t <= until; t++) {
            int k = t - far;
            if (k <= part.first || k > part.n) {
                continue;
            }
            x[t] = part.x[k];
            z[t] = part.z[k];
            if (t < until && !free(t)) {
                chain.thrustX[t] = part.chain.thrustX[k];
                chain.thrustZ[t] = part.chain.thrustZ[k];
                cutX[t] = part.cutX[k];
                cutZ[t] = part.cutZ[k];
                if (part.steps[k].skewed && steps[t].jump && !steps[t].skewed && steps[t].radius > JUMP_PUSH) {
                    step(t, steps[t].skewed());
                }
            }
        }
        warm = true;
    }

    double tilt(double[] from, double[] to, boolean exact, double near) {
        chain.tiltFrom = from;
        chain.tiltTo = to;
        double least = Double.MAX_VALUE;
        boolean still = false;
        for (int k = 0; k < (exact ? 2 : 1); k++) {
            for (int t = chain.from; k == 1 && t < n; t++) {
                chain.full[t] = steps[t].jump && steps[t].radius > JUMP_PUSH && !free(t);
            }
            least = Double.MAX_VALUE;
            collect();
            for (passes = 0; passes < TILTS; passes++) {
                toRim();
                double now = chain.newton(passes == 0 ? 1.0e-3 : 1.0e-5, 1.0e-7, 30) + clash() + lost;
                for (int t = first + 1; t <= n; t++) {
                    x[t] = chain.placeX[t];
                    z[t] = chain.placeZ[t];
                }
                still = Math.abs(now - least) <= near && chain.left <= near;
                least = Math.min(least, now);
                if (still) {
                    break;
                }
                cutsAsMoved();
                collect();
            }
        }
        cost = least;
        return still ? least : RouteJointCut.OUT;
    }

    double[] prices(int tick) {
        chain.newton(1.0e-6, 1.0e-9, 20);
        return chain.prices(tick);
    }

    double jumpsFull(double enough) {
        List<Integer> dents = new ArrayList<Integer>();
        for (int t = chain.from; t < n && forced.isEmpty() && TURNED > 0; t++) {
            if (steps[t].jump && steps[t].radius > JUMP_PUSH && !free(t) && Far.of(chain.thrustX[t], chain.thrustZ[t]) < 0.999 * steps[t].radius) {
                dents.add(t);
            }
        }
        State had = dents.isEmpty() ? null : new State();
        double least = jumpsAtRim(enough, false);
        if (had == null || least < RouteJointPool.CLEAN || least > TURNS_UNDER) {
            return least;
        }
        dents.sort((a, b) -> Double.compare(had.push(a), had.push(b)));
        int turned = Math.min(TURNED, dents.size());
        State best = new State();
        if (had.push(dents.get(0)) < SKEWED_UNDER) {
            had.restore();
            for (int t : dents) {
                if (had.push(t) < SKEWED_UNDER) {
                    step(t, steps[t].skewed());
                }
            }
            if (jumpsAtRim(enough, true) < RouteJointPool.CLEAN) {
                return cost;
            }
            if (cost < least) {
                least = cost;
                best = new State();
            }
        }
        for (int mask = 0; mask < 1 << turned; mask++) {
            had.restore();
            for (int i = 0; i < turned; i++) {
                int t = dents.get(i);
                double at = Math.atan2(chain.thrustZ[t], chain.thrustX[t]) + ((mask >> i & 1) == 0 ? 1.0 : -1.0) * Math.acos(Math.min(1.0, had.push(t)));
                chain.thrustX[t] = steps[t].radius * StrictMath.cos(at);
                chain.thrustZ[t] = steps[t].radius * StrictMath.sin(at);
            }
            if (jumpsAtRim(enough, true) < RouteJointPool.CLEAN) {
                return cost;
            }
            if (cost < least) {
                least = cost;
                best = new State();
            }
        }
        best.restore();
        return cost;
    }

    private void step(int t, RouteJointScript.Step s) {
        steps[t] = s;
        chain.radius[t] = s.radius;
    }

    private final class State {
        private final RouteJointScript.Step[] made = steps.clone();
        private final double[] atX = x.clone();
        private final double[] atZ = z.clone();
        private final double[] pushX = chain.thrustX.clone();
        private final double[] pushZ = chain.thrustZ.clone();
        private final boolean[] stillX = cutX.clone();
        private final boolean[] stillZ = cutZ.clone();
        private final double price = cost;

        double push(int t) {
            return Far.of(pushX[t], pushZ[t]) / steps[t].radius;
        }

        void restore() {
            System.arraycopy(atX, 0, x, 0, atX.length);
            System.arraycopy(atZ, 0, z, 0, atZ.length);
            System.arraycopy(pushX, 0, chain.thrustX, 0, pushX.length);
            System.arraycopy(pushZ, 0, chain.thrustZ, 0, pushZ.length);
            System.arraycopy(stillX, 0, cutX, 0, stillX.length);
            System.arraycopy(stillZ, 0, cutZ, 0, stillZ.length);
            for (int t = chain.from; t < n; t++) {
                if (steps[t] != made[t]) {
                    step(t, made[t]);
                }
            }
            cost = price;
        }
    }

    private double jumpsAtRim(double enough, boolean again) {
        boolean any = again;
        for (int t = chain.from; t < n; t++) {
            if (steps[t].jump && steps[t].radius > JUMP_PUSH && !free(t)) {
                chain.full[t] = true;
                any |= Far.of(chain.thrustX[t], chain.thrustZ[t]) < 0.9999 * steps[t].radius;
            }
        }
        for (Map.Entry<Integer, Double> e : forced.entrySet()) {
            int t = e.getKey();
            if (t >= chain.from && t < n && !free(t)) {
                any = true;
                if (e.getValue() == RESTS) {
                    chain.radius[t] = 0.0;
                    chain.thrustX[t] = 0.0;
                    chain.thrustZ[t] = 0.0;
                    continue;
                }
                boolean slim = slim(t);
                double at = slim ? e.getValue() - SLIM : e.getValue();
                double push = slim ? SLIM_PART * steps[t].radius : steps[t].radius;
                if (slim) {
                    chain.radius[t] = push;
                }
                chain.full[t] = true;
                chain.thrustX[t] = -push * StrictMath.sin(at);
                chain.thrustZ[t] = push * StrictMath.cos(at);
            }
        }
        if (!any) {
            toRim();
            return cost;
        }
        return settle(enough);
    }

    boolean slim(int t) {
        Double at = forced.get(t);
        return at != null && at != RESTS && at > 0.5 * SLIM;
    }

    private boolean free(int t) {
        return loose && t < first + 2;
    }

    private void guess(int to, int from, double part, RouteJointPlan like) {
        double[] a = like == null ? script.path[from] : new double[]{like.x[from], like.z[from]};
        x[to] = a[0];
        z[to] = a[1];
        if (part > 0.0) {
            double[] b = like == null ? script.path[from + 1] : new double[]{like.x[from + 1], like.z[from + 1]};
            x[to] += part * (b[0] - a[0]);
            z[to] += part * (b[1] - a[1]);
        }
        if (to < n) {
            chain.thrustX[to] = like == null ? script.thrust[from][0] : like.chain.thrustX[from];
            chain.thrustZ[to] = like == null ? script.thrust[from][1] : like.chain.thrustZ[from];
        }
    }

    void toRim() {
        for (int t = chain.from; t < chain.n; t++) {
            double ux = chain.thrustX[t];
            double uz = chain.thrustZ[t];
            double length = Math.sqrt(ux * ux + uz * uz);
            double scale = free(t) || gentle && !chain.full[t] && length <= steps[t].radius ? 1.0 : length > 1.0e-9 ? steps[t].radius / length : 0.0;
            chain.nearX[t] = scale * ux;
            chain.nearZ[t] = scale * uz;
        }
    }

    List<String> choices() {
        List<String> out = new ArrayList<String>();
        for (int t = first + 1; t <= n; t++) {
            if (t < n && cutX[t]) {
                out.add(t + " stopX");
            }
            if (t < n && cutZ[t]) {
                out.add(t + " stopZ");
            }
            for (int i = 0; i < 4; i++) {
                Choice c = why[4 * t + i];
                if (c != null) {
                    out.add(t + " " + i + " " + c.name());
                }
            }
        }
        return out;
    }

    int lost() {
        return lost;
    }

    int inside() {
        int out = 0;
        for (int t = 0; t < n; t++) {
            if (Far.of(chain.thrustX[t], chain.thrustZ[t]) < 0.995 * steps[t].radius) {
                out++;
            }
        }
        return out;
    }

    double spread(int most) {
        double[] keptX = new double[n];
        double[] keptZ = new double[n];
        double kept = cost;
        for (int i = 0; i < most; i++) {
            System.arraycopy(chain.thrustX, 0, keptX, 0, n);
            System.arraycopy(chain.thrustZ, 0, keptZ, 0, n);
            toRim();
            chain.newton(1.0e-3, lastHold, 12);
            chain.hold = 0.0;
            double next = chain.follow() + clash();
            if (next > 1.0e-10) {
                System.arraycopy(keptX, 0, chain.thrustX, 0, n);
                System.arraycopy(keptZ, 0, chain.thrustZ, 0, n);
                chain.follow();
                break;
            }
            kept = next;
        }
        for (int t = 1; t <= n; t++) {
            x[t] = chain.placeX[t];
            z[t] = chain.placeZ[t];
        }
        cost = kept;
        return kept;
    }

    double settle(double enough) {
        collect();
        double best = Double.MAX_VALUE;
        for (passes = warm ? 3 : 0; passes < PASSES; passes++) {
            toRim();
            chain.newton(passes == 0 && !gentle ? 1.0e-2 : passes < 3 ? 1.0e-3 : 1.0e-4, passes < 3 ? 1.0e-4 : lastHold, 12);
            for (int t = first + 1; t <= n; t++) {
                x[t] = chain.placeX[t];
                z[t] = chain.placeZ[t];
            }
            cutsAsMoved();
            collect();
            chain.hold = 0.0;
            cost = chain.follow() + clash() + lost;
            if (cost < enough) {
                return cost;
            }
            if (cost > EARLY && (passes == 2 && cost > 0.93 * best || cost > 4.0 * parent)) {
                break;
            }
            boolean settled = cost > STUCK || cost < RouteJointPool.CLEAN;
            if (passes >= (settled ? warm ? 4 : 3 : warm ? 6 : 7) && cost > 0.93 * best) {
                break;
            }
            best = Math.min(best, cost);
        }
        for (int k = 0; k < FINER && cost >= RouteJointPool.CLEAN && cost < FINE; k++) {
            toRim();
            chain.newton(1.0e-5, 1.0e-9, 20);
            for (int t = first + 1; t <= n; t++) {
                x[t] = chain.placeX[t];
                z[t] = chain.placeZ[t];
            }
            cutsAsMoved();
            collect();
            chain.hold = 0.0;
            cost = chain.follow() + clash() + lost;
        }
        return cost;
    }

    private double clash() {
        double sum = 0.0;
        for (int k = 2 * (first + 1); k <= 2 * n + 1; k++) {
            double over = chain.low[k] - chain.high[k];
            if (over > 0.0) {
                sum += CLASH * over * over;
            }
        }
        return sum;
    }

    void carries() {
        for (int t = chain.from; t < n && t <= chain.n; t++) {
            RouteJointScript.Step before = t == 0 ? null : steps[t - 1];
            double carry = before == null ? 1.0 : before.carry;
            boolean stopX = before != null && before.stopX && !(blank && t == first + 2);
            boolean stopZ = before != null && before.stopZ && !(blank && t == first + 2);
            double driftX = steps[t].driftX;
            double driftZ = steps[t].driftZ;
            boolean plain = !free(t) && !(t == chain.from && t > 0);
            chain.driftX[t] = plain && !cutX[t] ? driftX : 0.0;
            chain.driftZ[t] = plain && !cutZ[t] ? driftZ : 0.0;
            chain.carryX[t] = stopX || cutX[t] ? 0.0 : carry;
            chain.carryZ[t] = stopZ || cutZ[t] ? 0.0 : carry;
            if (free(t)) {
                chain.carryX[t] = 0.0;
                chain.carryZ[t] = 0.0;
                chain.lowMove[2 * t] = chain.lowMove[2 * t + 1] = -RouteJointChain.OPEN;
                chain.highMove[2 * t] = chain.highMove[2 * t + 1] = RouteJointChain.OPEN;
                continue;
            }
            if (t == chain.from && t > 0) {
                chain.carryX[t] = 1.0;
                chain.carryZ[t] = 1.0;
                continue;
            }
            double most = CUT / carry;
            if (t > 0) {
                double openX = cutX[t] && !stopX ? most : RouteJointChain.OPEN;
                double openZ = cutZ[t] && !stopZ ? most : RouteJointChain.OPEN;
                chain.lowMove[2 * t] = -openX - driftX / carry;
                chain.highMove[2 * t] = openX - driftX / carry;
                chain.lowMove[2 * t + 1] = -openZ - driftZ / carry;
                chain.highMove[2 * t + 1] = openZ - driftZ / carry;
            }
        }
        if (whole && goal.length > 4 && chain.n == n) {
            double carry = steps[n - 1].carry;
            for (int i = 0; i < 2; i++) {
                chain.lowMove[2 * n + i] = goal[4 + 2 * i] / carry;
                chain.highMove[2 * n + i] = goal[5 + 2 * i] / carry;
            }
        }
    }

    long rounds() {
        return chain.rounds;
    }

    void cutsAsMoved() {
        for (int t = chain.from + 1; t < chain.n; t++) {
            if (free(t)) {
                continue;
            }
            double most = CUT / steps[t - 1].carry;
            cutX[t] = Math.abs(chain.goneX[t] + steps[t].driftX / steps[t - 1].carry) <= most * (cutX[t] ? 1.05 : 1.0);
            cutZ[t] = Math.abs(chain.goneZ[t] + steps[t].driftZ / steps[t - 1].carry) <= most * (cutZ[t] ? 1.05 : 1.0);
        }
        holdCuts();
    }

    private void holdCuts() {
        for (Choice c : banned) {
            if (c.kind == CUTS && c.tick > chain.from && c.tick < n && !free(c.tick)) {
                (c.rect[0] == 0.0 ? cutX : cutZ)[c.tick] = c.rect[1] == 0.0;
            }
        }
    }

    private void pushCuts() {
        for (Choice c : banned) {
            if (c.kind == CUTS && c.rect[1] != 0.0 && c.tick > chain.from && c.tick < n && !free(c.tick)) {
                RouteJointScript.Step before = steps[c.tick - 1];
                boolean x = c.rect[0] == 0.0;
                if (x ? before.stopX : before.stopZ) {
                    continue;
                }
                double drift = (x ? steps[c.tick].driftX : steps[c.tick].driftZ) / before.carry;
                int k = 2 * c.tick + (x ? 0 : 1);
                if (c.rect[1] > 0.0) {
                    chain.lowMove[k] = CUT_OUT / before.carry - drift;
                } else {
                    chain.highMove[k] = -CUT_OUT / before.carry - drift;
                }
            }
        }
    }

    private void cutDoubts(List<Choice> out) {
        double[][] slope = new double[2][n];
        chain.slopes(slope[0], slope[1]);
        List<Choice> found = new ArrayList<Choice>();
        for (int t = chain.from + 1; t < n; t++) {
            RouteJointScript.Step before = steps[t - 1];
            for (int axis = 0; axis < 2 && !free(t) && !free(t - 1); axis++) {
                if (axis == 0 ? before.stopX : before.stopZ) {
                    continue;
                }
                boolean cut = axis == 0 ? cutX[t] : cutZ[t];
                double v = before.carry * (axis == 0 ? chain.goneX[t] : chain.goneZ[t]) + (axis == 0 ? steps[t].driftX : steps[t].driftZ);
                double on = slope[axis][t];
                double gain = cut ? CUT * Math.abs(on) : Math.abs(v) < CUT_REACH * CUT ? v * on : 0.0;
                if (gain > CUT_WORTH * cost) {
                    Choice c = new Choice(t, CUTS, new double[]{axis, cut ? on > 0.0 ? -1.0 : 1.0 : 0.0, 0.0, 0.0});
                    c.price = gain;
                    found.add(c);
                }
            }
        }
        found.sort((p, q) -> Double.compare(q.price, p.price));
        out.addAll(found.size() > MOST_CUTS ? found.subList(0, MOST_CUTS) : found);
    }

    void collect() {
        chain.open();
        if (why == null || why.length < 4 * n + 4) {
            why = new Choice[4 * n + 8];
        }
        Arrays.fill(why, null);
        lost = 0;
        holdCuts();
        carries();
        pushCuts();
        script.passes(x, z, steps, first, Math.min(n, steps.length));
        for (int t = first + (blank ? 2 : 1); t <= n; t++) {
            RouteJointScript.Step before = loose && t <= first + 2 ? NOTHING : steps[t - 1];
            RouteJointScript.Step s = t < steps.length ? steps[t] : null;
            box[0] = box[2] = -RouteJointChain.OPEN;
            box[1] = box[3] = RouteJointChain.OPEN;
            double px = x[t];
            double pz = z[t];
            if (t == steps.length) {
                box[0] = goal[0];
                box[1] = goal[1];
                box[2] = goal[2];
                box[3] = goal[3];
            } else {
                if (s.ladder) {
                    lost += script.rungs(s, t) ? 0 : 1;
                    cut(s.cell);
                }
            }
            if (t < steps.length && s.wet) {
                pick(script.pools(s, px, pz, t), px, pz);
                if (s.pool != null) {
                    cut(s.pool);
                }
            }
            if (before.climbs) {
                cut(before.cellAfter);
            }
            if (before.bounces) {
                cut(before.slime);
            }
            if (before.rises && Math.abs(before.to - before.from) < TOUCH_HEIGHT) {
                trips(t, before);
            } else if (before.rises || UP && before.stands && before.to > before.from + TOUCH_HEIGHT) {
                pick(script.ends(before, px, pz, t - 1), px, pz);
            }
            if (before.slips) {
                pick(script.edges(before, px, pz, t - 1), px, pz);
            }
            boolean ends = t == steps.length;
            if (!ends && s.rises && !s.grounded && Math.abs(s.to - s.from) < TOUCH_HEIGHT) {
                double[][] tops = script.tops(s, px, pz, t);
                if (tops.length > 0) {
                    pick(tops, px, pz);
                }
            }
            if (!ends && s.bumps) {
                pick(script.lids(s, px, pz, t), px, pz);
            }
            double[][] walls = s != null ? script.sweep(s, px, pz, t) : script.still(before, px, pz, t - 1);
            if (t >= first + (blank ? 3 : loose ? 2 : 1)) {
                corner(t);
            }
            for (Choice c : banned) {
                if (c.tick == t && c.kind < SUPPORT) {
                    if (c.kind == 0) {
                        box[0] = Math.max(box[0], c.rect[0]);
                    } else if (c.kind == 1) {
                        box[1] = Math.min(box[1], c.rect[1]);
                    } else if (c.kind == 2) {
                        box[2] = Math.max(box[2], c.rect[2]);
                    } else {
                        box[3] = Math.min(box[3], c.rect[3]);
                    }
                }
            }
            if (!ends && s.stands) {
                stand(t, beside(script.tops(s, px, pz, t), before), walls, px, pz, before);
            }
            sideWalls(t, walls, px, pz, before);
            if (HOLDS && (before.stopX || before.stopZ)) {
                held(t, before);
            }
            if (before.kicks && t > first + (loose ? 2 : 0)) {
                kick(t, before);
            }
            int k = 2 * t;
            chain.low[k] = box[0] > -1.0e8 ? box[0] + margin : box[0];
            chain.high[k] = box[1] < 1.0e8 ? box[1] - margin : box[1];
            chain.low[k + 1] = box[2] > -1.0e8 ? box[2] + margin : box[2];
            chain.high[k + 1] = box[3] < 1.0e8 ? box[3] - margin : box[3];
            if (before.stopX) {
                chain.low[k] = before.signX > 0 ? before.wallX + PRESS * margin : -RouteJointChain.OPEN;
                chain.high[k] = before.signX > 0 ? RouteJointChain.OPEN : before.wallX - PRESS * margin;
            }
            if (before.stopZ) {
                chain.low[k + 1] = before.signZ > 0 ? before.wallZ + PRESS * margin : -RouteJointChain.OPEN;
                chain.high[k + 1] = before.signZ > 0 ? RouteJointChain.OPEN : before.wallZ - PRESS * margin;
            }
        }
    }

    private void kick(int t, RouteJointScript.Step before) {
        double qx = before.stopX ? before.wallX : x[t] + before.carry * (x[t] - x[t - 1]);
        double qz = before.stopZ ? before.wallZ : z[t] + before.carry * (z[t] - z[t - 1]);
        int k = 2 * t;
        chain.lead[t] = before.carry;
        chain.lowLead[k] = chain.lowLead[k + 1] = -RouteJointChain.OPEN;
        chain.highLead[k] = chain.highLead[k + 1] = RouteJointChain.OPEN;
        for (double[] r : script.kicked(before, x[t], z[t], t - 1)) {
            double west = before.stopX ? qx <= r[0] ? RouteJointChain.OPEN : -RouteJointChain.OPEN : r[0] - qx;
            double east = before.stopX ? qx >= r[1] ? RouteJointChain.OPEN : -RouteJointChain.OPEN : qx - r[1];
            double north = before.stopZ ? qz <= r[2] ? RouteJointChain.OPEN : -RouteJointChain.OPEN : r[2] - qz;
            double south = before.stopZ ? qz >= r[3] ? RouteJointChain.OPEN : -RouteJointChain.OPEN : qz - r[3];
            double most = Math.max(Math.max(west, east), Math.max(north, south));
            if (most == west) {
                chain.highLead[k] = Math.min(chain.highLead[k], r[0] - margin);
            } else if (most == east) {
                chain.lowLead[k] = Math.max(chain.lowLead[k], r[1] + margin);
            } else if (most == north) {
                chain.highLead[k + 1] = Math.min(chain.highLead[k + 1], r[2] - margin);
            } else {
                chain.lowLead[k + 1] = Math.max(chain.lowLead[k + 1], r[3] + margin);
            }
        }
    }

    private double[][] beside(double[][] rects, RouteJointScript.Step before) {
        if (!before.stopX && !before.stopZ) {
            return rects;
        }
        List<double[]> out = new ArrayList<double[]>();
        for (double[] r : rects) {
            if ((!before.stopX || before.wallX > r[0] + TOUCH && before.wallX < r[1] - TOUCH) && (!before.stopZ || before.wallZ > r[2] + TOUCH && before.wallZ < r[3] - TOUCH)) {
                out.add(r);
            }
        }
        return out.size() == rects.length ? rects : out.toArray(new double[0][]);
    }

    private void cut(double[] r) {
        box[0] = Math.max(box[0], r[0]);
        box[1] = Math.min(box[1], r[1]);
        box[2] = Math.max(box[2], r[2]);
        box[3] = Math.min(box[3], r[3]);
    }

    private void held(int t, RouteJointScript.Step before) {
        double[][] rects = script.still(before, x[t], z[t], t - 1);
        double[] r = before.stopZ ? edge(rects, x[t], before.wallZ, before.signZ, 0) : null;
        if (r != null) {
            box[0] = Math.max(box[0], r[0] + PRESS * margin);
            box[1] = Math.min(box[1], r[1] - PRESS * margin);
        }
        r = before.stopX && t > first + 1 && !steps[t - 2].stopZ ? edge(rects, z[t - 1], before.wallX, before.signX, 2) : null;
        if (r != null) {
            int e = 2 * (t - 1) + 1;
            chain.low[e] = Math.max(chain.low[e], r[2] + PRESS * margin);
            chain.high[e] = Math.min(chain.high[e], r[3] - PRESS * margin);
        }
    }

    private static double[] edge(double[][] rects, double at, double wall, int sign, int along) {
        double[] out = null;
        double most = -Double.MAX_VALUE;
        for (double[] r : rects) {
            double side = r[2 - along + (sign > 0 ? 0 : 1)];
            double room = Math.min(at - r[along], r[along + 1] - at);
            if (Math.abs(side - wall) < TOUCH_HEIGHT && room > most) {
                most = room;
                out = r;
            }
        }
        return out;
    }

    private void trips(int t, RouteJointScript.Step before) {
        double px = x[t];
        double pz = z[t];
        double ox = x[t - 1];
        double oz = z[t - 1];
        double best = Double.MAX_VALUE;
        double[] held = null;
        boolean first = false;
        for (double[] r : script.trips(before, px, pz, t - 1)) {
            double inX = Math.max(0.0, Math.max(r[0] - px, px - r[1]));
            double along = Math.max(0.0, Math.max(r[2] - oz, oz - r[3]));
            double outX = Math.max(0.0, Math.min(ox - r[0], r[1] - ox));
            double early = inX * inX + along * along + outX * outX;
            double cross = Math.max(0.0, oz + pz < r[2] + r[3] ? r[2] - pz : pz - r[3]);
            double outZ = Math.max(0.0, Math.min(oz - r[2], r[3] - oz));
            double late = inX * inX + cross * cross + outZ * outZ;
            if (Math.min(early, late) < best) {
                best = Math.min(early, late);
                held = r;
                first = early <= late;
            }
        }
        if (held == null) {
            lost++;
            return;
        }
        box[0] = Math.max(box[0], held[0]);
        box[1] = Math.min(box[1], held[1]);
        int e = 2 * (t - 1) + 1;
        if (first) {
            if (t > this.first + 1) {
                chain.low[e] = Math.max(chain.low[e], held[2] + margin);
                chain.high[e] = Math.min(chain.high[e], held[3] - margin);
            }
        } else if (oz < 0.5 * (held[2] + held[3])) {
            box[2] = Math.max(box[2], held[2]);
        } else {
            box[3] = Math.min(box[3], held[3]);
        }
    }

    private void pick(double[][] rects, double px, double pz) {
        double best = -1.0e18;
        double[] held = null;
        lost += rects.length == 0 ? 1 : 0;
        for (double[] r : rects) {
            double a = Math.min(px - r[0], r[1] - px);
            double b = Math.min(pz - r[2], r[3] - pz);
            double room = a < 0.0 && b < 0.0 ? -Math.sqrt(a * a + b * b) : Math.min(a, b);
            if (room > best) {
                best = room;
                held = r;
            }
        }
        if (held != null) {
            cut(held);
        }
    }

    private void stand(int t, double[][] rects, double[][] walls, double px, double pz, RouteJointScript.Step before) {
        boolean open = false;
        lost += rects.length == 0 ? 1 : 0;
        for (double[] r : rects) {
            open |= !banned(t, SUPPORT, r);
        }
        double[] kept = box.clone();
        double[] held = null;
        double best = Double.MAX_VALUE;
        double room = -Double.MAX_VALUE;
        boolean free = !before.stopX && !before.stopZ;
        for (int turn = free ? 0 : 1; turn < 2 && held == null; turn++) {
            for (double[] r : turn == 0 ? roomy(t, rects, walls) : rects) {
                if (open && banned(t, SUPPORT, r)) {
                    continue;
                }
                System.arraycopy(kept, 0, box, 0, 4);
                cut(r);
                double offX = Math.max(0.0, Math.max(box[0] - px, px - box[1]));
                double offZ = Math.max(0.0, Math.max(box[2] - pz, pz - box[3]));
                if (offX * offX + offZ * offZ > best) {
                    continue;
                }
                double far = free && turn == 1 ? Double.MAX_VALUE : nearest(walls, px, pz, before.stopX, before.stopZ, best < Double.MAX_VALUE ? best + 2.0e-12 : best);
                double wide = Math.min(Math.min(px - r[0], r[1] - px), Math.min(pz - r[2], r[3] - pz));
                if (far < best - 1.0e-12 || far <= best + 1.0e-12 && wide > room) {
                    best = far;
                    room = wide;
                    held = r;
                }
            }
        }
        System.arraycopy(kept, 0, box, 0, 4);
        if (held != null) {
            because(t, SUPPORT, held);
        }
    }

    private double[][] roomy(int t, double[][] rects, double[][] walls) {
        double[][][] had = steps[t].roomy().get(rects);
        if (had != null && had[0] == walls) {
            return had[1];
        }
        double[] kept = box.clone();
        List<double[]> out = new ArrayList<double[]>();
        for (double[] r : rects) {
            System.arraycopy(r, 0, box, 0, 4);
            double x = 0.5 * (r[0] + r[1]);
            double z = 0.5 * (r[2] + r[3]);
            if (nearest(walls, x, z, false, false) < Double.MAX_VALUE) {
                out.add(r);
            }
        }
        System.arraycopy(kept, 0, box, 0, 4);
        double[][] all = out.size() == rects.length ? rects : out.toArray(new double[0][]);
        steps[t].roomy().put(rects, new double[][][]{walls, all});
        return all;
    }

    private boolean banned(int t, int kind, double[] r) {
        for (Choice c : banned) {
            if (c.is(t, kind, r)) {
                return true;
            }
        }
        return false;
    }

    private void because(int t, int kind, double[] r) {
        Choice c = null;
        for (int i = 0; i < 4; i++) {
            if (kind != SUPPORT && kind < SUPPORT && i != (kind ^ 1)) {
                continue;
            }
            if (kind > SUPPORT && i > 1) {
                continue;
            }
            double to = kind == SUPPORT ? r[i] : kind < SUPPORT ? r[kind] : r[i ^ 1];
            boolean tighter = (i & 1) == 0 ? to > box[i] : to < box[i];
            if (kind > SUPPORT && i != later) {
                continue;
            }
            if (tighter) {
                box[i] = to;
                c = c == null ? new Choice(t, kind, r) : c;
                why[4 * t + i] = c;
            }
        }
    }

    private boolean free(double[][] walls, double qx, double qz, boolean fixedX, boolean fixedZ) {
        for (double[] r : walls) {
            double inX = Math.min(qx - r[0], r[1] - qx);
            double inZ = Math.min(qz - r[2], r[3] - qz);
            if (inX > (fixedX ? 1.0e-7 : -0.9 * INSET) && inZ > (fixedZ ? 1.0e-7 : -0.9 * INSET)) {
                return false;
            }
        }
        return true;
    }

    private double nearest(double[][] walls, double px, double pz, boolean fixedX, boolean fixedZ) {
        return nearest(walls, px, pz, fixedX, fixedZ, Double.MAX_VALUE);
    }

    private double nearest(double[][] walls, double px, double pz, boolean fixedX, boolean fixedZ, double most) {
        double lowX = box[0] + INSET;
        double highX = box[1] - INSET;
        double lowZ = box[2] + INSET;
        double highZ = box[3] - INSET;
        double toX = fixedX ? px : Math.max(lowX, Math.min(highX, px));
        double toZ = fixedZ ? pz : Math.max(lowZ, Math.min(highZ, pz));
        nearX = toX;
        nearZ = toZ;
        if (lowX > highX || lowZ > highZ) {
            return Double.MAX_VALUE;
        }
        double offX = fixedX ? Math.max(0.0, Math.max(box[0] - px, px - box[1])) : 0.0;
        double offZ = fixedZ ? Math.max(0.0, Math.max(box[2] - pz, pz - box[3])) : 0.0;
        double off = offX * offX + offZ * offZ;
        if (free(walls, toX, toZ, fixedX, fixedZ)) {
            return off + (toX - px) * (toX - px) + (toZ - pz) * (toZ - pz);
        }
        double best = Double.MAX_VALUE;
        for (double wide = NEARBY; best > wide * wide && wide < FAR_OFF; wide *= 2.0) {
            if (toX >= px - wide && toX <= px + wide && toZ >= pz - wide && toZ <= pz + wide) {
                best = near(walls, px, pz, toX, toZ, fixedX, fixedZ, wide, most);
            }
            boolean whole = px - wide <= lowX && px + wide >= highX && pz - wide <= lowZ && pz + wide >= highZ;
            if (whole || wide * wide >= most) {
                break;
            }
        }
        return best == Double.MAX_VALUE ? best : best + off;
    }

    private double beyond(int most, double from, int way, boolean fixed, double limit, double pz) {
        double z = from;
        double deep = fixed ? 1.0e-7 : -0.9 * INSET;
        for (int left = most, i = 0; left > 0; left--, i = i + 1 == most ? 0 : i + 1) {
            if (Math.min(z - across[i][2], across[i][3] - z) > deep) {
                if (fixed) {
                    return Double.NaN;
                }
                z = way > 0 ? across[i][3] + INSET : across[i][2] - INSET;
                if ((z - pz) * (z - pz) >= limit) {
                    return Double.NaN;
                }
                left = most + 1;
            }
        }
        return z;
    }

    private double near(double[][] all, double px, double pz, double toX, double toZ, boolean fixedX, boolean fixedZ, double wide, double most) {
        double lowX = Math.max(box[0] + INSET, px - wide);
        double highX = Math.min(box[1] - INSET, px + wide);
        double lowZ = Math.max(box[2] + INSET, pz - wide);
        double highZ = Math.min(box[3] - INSET, pz + wide);
        double x0 = fixedX ? px : lowX;
        double x1 = fixedX ? px : highX;
        double z0 = fixedZ ? pz : lowZ;
        double z1 = fixedZ ? pz : highZ;
        if (closeBy.length < all.length) {
            closeBy = new double[2 * all.length][];
            across = new double[2 * all.length][];
        }
        int m = 0;
        for (double[] r : all) {
            if (r[0] <= x1 && r[1] >= x0 && r[2] <= z1 && r[3] >= z0) {
                closeBy[m++] = r;
            }
        }
        double[][] walls = closeBy;
        if (acrossX.length < 2 * m + 1) {
            acrossX = new double[4 * m + 1];
        }
        int open = 0;
        for (int i = -1; i < 2 * m; i++) {
            double cx = i < 0 ? toX : walls[i >> 1][i & 1] + ((i & 1) == 0 ? -INSET : INSET);
            if ((!fixedX || i < 0) && (fixedX || cx >= lowX && cx <= highX) && (cx - px) * (cx - px) < most) {
                acrossX[open++] = cx;
            }
        }
        double best = Double.MAX_VALUE;
        while (open > 0) {
            double cx = acrossX[0];
            for (int i = 1; i < open; i++) {
                cx = Math.abs(acrossX[i] - px) < Math.abs(cx - px) ? acrossX[i] : cx;
            }
            int left = 0;
            for (int i = 0; i < open; i++) {
                if (acrossX[i] != cx) {
                    acrossX[left++] = acrossX[i];
                }
            }
            open = left;
            double dx = (cx - px) * (cx - px);
            if (dx >= Math.min(best, most)) {
                break;
            }
            int k = 0;
            for (int w = 0; w < m; w++) {
                double inX = Math.min(cx - walls[w][0], walls[w][1] - cx);
                if (inX > (fixedX ? 1.0e-7 : -0.9 * INSET)) {
                    across[k++] = walls[w];
                }
            }
            for (int way = -1; way <= 1; way += 2) {
                double cz = beyond(k, toZ, way, fixedZ, Math.min(best, most) - dx, pz);
                if (cz < lowZ && !fixedZ || cz > highZ && !fixedZ || cz != cz) {
                    continue;
                }
                double far = dx + (cz - pz) * (cz - pz);
                if (far < best && far < most) {
                    best = far;
                    nearX = cx;
                    nearZ = cz;
                }
            }
        }
        return best;
    }

    private void sideWalls(int t, double[][] walls, double px, double pz, RouteJointScript.Step before) {
        boolean fixedX = before.stopX;
        boolean fixedZ = before.stopZ;
        nearest(walls, px, pz, fixedX, fixedZ);
        double qx = nearX;
        double qz = nearZ;
        int[] own = new int[walls.length];
        for (int i = 0; i < walls.length; i++) {
            double[] r = walls[i];
            double west = r[0] - qx;
            double east = qx - r[1];
            double north = r[2] - qz;
            double south = qz - r[3];
            own[i] = -1;
            if (Math.max(Math.max(west, east), Math.max(north, south)) > RELEVANT) {
                continue;
            }
            double lead = 1.0e-7;
            double a = west + lead * (r[0] - px);
            double b = east + lead * (px - r[1]);
            double c = north + lead * (r[2] - pz);
            double d = south + lead * (pz - r[3]);
            double most = Math.max(Math.max(a, b), Math.max(c, d));
            int side = most == a ? 0 : most == b ? 1 : most == c ? 2 : 3;
            own[i] = side;
            if (side < 2 ? !fixedX : !fixedZ) {
                because(t, side, r);
            }
        }
        sides[t] = own;
        seen[t] = walls;
    }

    private void corner(int t) {
        RouteJointScript.Step before = steps[t - 1];
        boolean stopped = t < 2 || steps[t - 2].stopZ;
        int e = 2 * (t - 1) + 1;
        for (double[] r : script.still(before, x[t], z[t], t - 1)) {
            double west = r[0] - x[t];
            double east = x[t] - r[1];
            double north = r[2] - z[t - 1];
            double south = z[t - 1] - r[3];
            double outX = Math.max(west, east);
            double outZ = Math.max(north, south);
            if (Math.max(outX, outZ) > NEAR || stopped && outZ > -TOUCH || before.stopX && outX > -TOUCH) {
                continue;
            }
            if (before.stopX && stopped || t > first + 1 && (chain.low[e] >= r[3] || chain.high[e] <= r[2])) {
                continue;
            }
            boolean early = before.stopX || !stopped && (outZ > outX ? !banned(t, SIDE_EARLY, r) : banned(t, SIDE_LATE, r));
            if (early) {
                if (north > south) {
                    if (r[2] - margin < chain.high[e]) {
                        chain.high[e] = r[2] - margin;
                        why[4 * (t - 1) + 3] = new Choice(t, SIDE_EARLY, r);
                    }
                } else if (r[3] + margin > chain.low[e]) {
                    chain.low[e] = r[3] + margin;
                    why[4 * (t - 1) + 2] = new Choice(t, SIDE_EARLY, r);
                }
            } else {
                later = west > east ? 1 : 0;
                because(t, SIDE_LATE, r);
            }
        }
    }

    List<Choice> doubts(int most) {
        List<Choice> out = new ArrayList<Choice>();
        for (int t = first + 1; t <= n; t++) {
            double a = over(chain.meantX[t], chain.low[2 * t], chain.high[2 * t]);
            double b = over(chain.meantZ[t], chain.low[2 * t + 1], chain.high[2 * t + 1]);
            for (int i = 0; i < 2; i++) {
                double v = i == 0 ? a : b;
                double crossed = BOTH_SIDES ? chain.low[2 * t + i] - chain.high[2 * t + i] : 0.0;
                for (int side = 0; side < 2; side++) {
                    double worth = crossed > 0.0 ? Math.max(crossed, Math.abs(v)) : (side == 0 ? v < 0.0 : v > 0.0) ? Math.abs(v) : 0.0;
                    Choice c = worth == 0.0 ? null : why[4 * t + 2 * i + side];
                    if (c != null) {
                        if (c.price == 0.0) {
                            out.add(c);
                        }
                        c.price = Math.max(c.price, worth);
                    }
                }
            }
        }
        out.sort((p, q) -> Double.compare(q.price, p.price));
        List<Choice> best = out.size() > most ? new ArrayList<Choice>(out.subList(0, most)) : out;
        if (MOST_CUTS > 0) {
            cutDoubts(best);
        }
        return best;
    }

    void from(RouteJointPlan other, Choice ban) {
        banned = new ArrayList<Choice>(other.banned);
        if (ban != null) {
            banned.add(ban);
        }
        warm = true;
        parent = Math.max(other.cost, EARLY);
        System.arraycopy(other.x, 0, x, 0, n + 1);
        System.arraycopy(other.z, 0, z, 0, n + 1);
        System.arraycopy(other.chain.thrustX, 0, chain.thrustX, 0, n);
        System.arraycopy(other.chain.thrustZ, 0, chain.thrustZ, 0, n);
        for (int t = 0; t < n; t++) {
            if (other.steps[t].skewed && !steps[t].skewed) {
                step(t, other.steps[t]);
            }
        }
    }

    String where(int most) {
        StringBuilder out = new StringBuilder();
        int listed = 0;
        for (int t = first + 1; t <= n && listed < most; t++) {
            int k = 2 * t;
            double a = over(chain.meantX[t], chain.low[k], chain.high[k]);
            double b = over(chain.meantZ[t], chain.low[k + 1], chain.high[k + 1]);
            double e = Math.max(0.0, Far.of(chain.thrustX[t - 1], chain.thrustZ[t - 1]) - chain.radius[t - 1]);
            for (int i = k; i < k + 2; i++) {
                if (chain.low[i] > chain.high[i]) {
                    out.append(String.format(java.util.Locale.ROOT, " %d crossed %s %.7f>%.7f at %.7f", t, i == k ? "x" : "z", chain.low[i], chain.high[i], i == k ? x[t] : z[t]));
                }
            }
            if (Math.abs(a) + Math.abs(b) + e > 1.0e-4) {
                out.append(String.format(java.util.Locale.ROOT, " %d(s%d):%.4f,%.4f,%.4f", t, t < n ? stayAt[t] : -1, a, b, e));
                listed++;
            }
        }
        return out.toString();
    }

    private static double over(double at, double low, double high) {
        return at < low ? at - low : at > high ? at - high : 0.0;
    }

    String inside(int most) {
        StringBuilder out = new StringBuilder();
        int listed = 0;
        for (int t = 1; t < n && listed < most; t++) {
            RouteJointScript.Step s = steps[t];
            for (double[] r : script.sweep(s, x[t], z[t], t)) {
                double inX = Math.min(x[t] - r[0], r[1] - x[t]);
                double inZ = Math.min(z[t] - r[2], r[3] - z[t]);
                if (inX > 1.0e-7 && inZ > 1.0e-7 && listed++ < most) {
                    out.append(String.format(java.util.Locale.ROOT, "\n  t%d at %.6f %.6f y %.4f>%.4f floor %.4f ladder %b in %s stop %b %b", t, x[t], z[t], s.from, s.to, s.floor, s.ladder, Arrays.toString(r), steps[t - 1].stopX, steps[t - 1].stopZ));
                }
            }
            if (s.stands) {
                double[][] tops = script.tops(s, x[t], z[t], t);
                boolean on = false;
                for (double[] r : tops) {
                    on |= x[t] > r[0] && x[t] < r[1] && z[t] > r[2] && z[t] < r[3];
                }
                if (!on && listed++ < most) {
                    out.append(String.format(java.util.Locale.ROOT, "\n  t%d at %.6f %.6f y %.4f>%.4f floor %.4f no support of %d", t, x[t], z[t], s.from, s.to, s.floor, tops.length));
                }
            }
        }
        return out.toString();
    }

    int[] trouble(double least) {
        int low = -1;
        int high = -1;
        for (int t = first + 1; t <= n; t++) {
            int k = 2 * t;
            double over = Math.abs(over(chain.meantX[t], chain.low[k], chain.high[k])) + Math.abs(over(chain.meantZ[t], chain.low[k + 1], chain.high[k + 1]))
                    + Math.max(0.0, Far.of(chain.thrustX[t - 1], chain.thrustZ[t - 1]) - chain.radius[t - 1]);
            if (over > least) {
                low = low < 0 ? t : low;
                high = t;
            }
        }
        int a = 0;
        int b = 0;
        for (int i = 0; i < counts.length; i++) {
            int at = stayStart(i);
            a = at < low ? i : a;
            b = at < high ? i : b;
        }
        return new int[]{a, b};
    }
}

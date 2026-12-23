package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

final class ExactWaterBodies {

    static final boolean ON = !"false".equals(System.getProperty("pkc.exact.waterInside"));
    private static final double HALF = ProofRuleLines.HALF;
    private static final double SURE = 0.299D - 1.0e-6D;
    private static final double BOTTOM = 1.399D - 1.0e-6D;
    private static final double TOP = 0.599D - 1.0e-6D;
    private static final double BODY = 1.8D;
    private static final double STEP = 0.6000001D;
    private static final double OVER = 1.0e-6D;
    private static final double EDGE = 1.0e-5D;
    private static final double KEEP = 0.8001D;
    private static final double AIR_KEEP = 0.9101D;
    private static final double AIR_PUSH = 0.02601D;
    private static final double SWIM_PUSH = 0.02001D;
    private static final int APEX = 60;
    private static final int LONGEST = 200;
    private static final int LATEST = 40;

    private static final class Core {
        final double[] low;
        final double[] high;
        final boolean[] shut = new boolean[4];
        Body body;

        Core(int[] from, int[] to) {
            low = new double[] {from[0] - SURE, from[1] - BOTTOM, from[2] - SURE};
            high = new double[] {to[0] + 1 + SURE, to[1] + TOP, to[2] + 1 + SURE};
        }

        boolean holds(double x0, double x1, double z0, double z1, double y0, double y1) {
            return x0 > low[0] && x1 < high[0] && z0 > low[2] && z1 < high[2] && y0 > low[1] && y1 < high[1];
        }

        boolean touches(double x0, double x1, double z0, double z1, double y0, double y1) {
            double more = 2.0D * OVER;
            return x1 > low[0] - more && x0 < high[0] + more && z1 > low[2] - more && z0 < high[2] + more && y1 > low[1] - more && y0 < high[1] + more;
        }

        double edge(int side) {
            int axis = side < 2 ? 0 : 2;
            return side % 2 == 0 ? high[axis] : -low[axis];
        }
    }

    private static final class Body {
        final List<ProofMap.Pad> pads = new ArrayList<ProofMap.Pad>();
        double top = Double.NEGATIVE_INFINITY;
        boolean flows;
        boolean whole = true;
        double[][] speeds;
        double[][] leads;
        double[][] pushes;
    }

    private final List<Core> cores = new ArrayList<Core>();

    ExactWaterBodies(List<FastWorld> worlds, List<ProofMap.Pad> pads) {
        ExactWater water = new ExactWater(worlds);
        List<Body> bodies = bodies(pads);
        List<int[]> cells = new ArrayList<int[]>();
        for (Body b : bodies) {
            for (ProofMap.Pad p : b.pads) {
                int[] cell = {floor((p.x0 + p.x1) / 2.0D), (int) Math.round(p.low + 1.4D), floor((p.z0 + p.z1) / 2.0D)};
                boolean wet = true;
                for (FastWorld world : worlds) {
                    wet &= world.at(cell[0], cell[1], cell[2]).has(BlockKind.WATER);
                    b.flows |= water.flowing(world, cell[0], cell[1], cell[2], cell[0], cell[1], cell[2]);
                }
                if (wet) cells.add(cell);
                else b.whole = false;
            }
            reach(b);
        }
        for (int[][] box : merged(cells)) {
            Core core = new Core(box[0], box[1]);
            for (Body b : bodies) {
                for (ProofMap.Pad p : b.pads) {
                    if (p.x0 <= box[0][0] && p.x1 >= box[0][0] + 1 && p.z0 <= box[0][2] && p.z1 >= box[0][2] + 1 && Math.round(p.low + 1.4D) == box[0][1]) core.body = b;
                }
            }
            for (int side = 0; side < 4; side++) {
                core.shut[side] = true;
                for (FastWorld world : worlds) core.shut[side] &= shut(world, core, side);
            }
            cores.add(core);
        }
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private static List<Body> bodies(List<ProofMap.Pad> pads) {
        List<Body> out = new ArrayList<Body>();
        for (ProofMap.Pad p : pads) {
            if (!p.pool) continue;
            Body into = null;
            for (int i = 0; i < out.size(); i++) {
                Body b = out.get(i);
                boolean meets = false;
                for (ProofMap.Pad q : b.pads) {
                    meets |= p.x0 <= q.x1 && p.x1 >= q.x0 && p.z0 <= q.z1 && p.z1 >= q.z0 && p.low <= q.high && p.high >= q.low;
                }
                if (!meets) continue;
                if (into == null) {
                    into = b;
                    continue;
                }
                into.pads.addAll(b.pads);
                into.top = Math.max(into.top, b.top);
                out.remove(i--);
            }
            if (into == null) out.add(into = new Body());
            into.pads.add(p);
            into.top = Math.max(into.top, p.high);
        }
        return out;
    }

    private static void reach(Body b) {
        double wet = SWIM_PUSH + (b.flows ? ExactWater.FLOW + 1.0e-4D : 0.0D);
        double dry = AIR_PUSH + (b.flows ? ExactWater.FLOW + 1.0e-4D : 0.0D);
        b.leads = new double[LATEST + 1][LONGEST + 1];
        b.pushes = new double[LATEST + 1][LONGEST + 1];
        b.speeds = new double[LATEST + 1][LONGEST + 1];
        for (int out = 0; out <= LATEST; out++) {
            double carry = 1.0D;
            double speed = 0.0D;
            for (int n = 1; n <= LONGEST; n++) {
                speed += n <= out ? wet : dry;
                b.leads[out][n] = b.leads[out][n - 1] + carry;
                b.pushes[out][n] = b.pushes[out][n - 1] + speed;
                double kept = n <= out ? KEEP : AIR_KEEP;
                carry *= kept;
                speed *= kept;
                b.speeds[out][n] = speed;
            }
        }
    }

    private static List<int[][]> merged(List<int[]> cells) {
        List<int[][]> out = new ArrayList<int[][]>();
        for (int[] c : cells) out.add(new int[][] {c.clone(), c.clone()});
        for (int axis = 0; axis < 3; axis++) {
            for (boolean again = true; again;) {
                again = false;
                for (int i = 0; i < out.size(); i++) {
                    for (int j = 0; j < out.size(); j++) {
                        if (i == j || !joins(out.get(i), out.get(j), axis)) continue;
                        out.get(i)[1][axis] = out.get(j)[1][axis];
                        out.remove(j);
                        if (j < i) i--;
                        j = -1;
                        again = true;
                    }
                }
            }
        }
        return out;
    }

    private static boolean joins(int[][] a, int[][] b, int axis) {
        for (int i = 0; i < 3; i++) if (i != axis && (a[0][i] != b[0][i] || a[1][i] != b[1][i])) return false;
        return a[1][axis] + 1 == b[0][axis];
    }

    private static boolean shut(FastWorld world, Core core, int side) {
        int axis = side < 2 ? 0 : 2;
        int cross = 2 - axis;
        double at = side % 2 == 0 ? core.high[axis] : core.low[axis];
        double[] low = {core.low[cross] - 2.0D * OVER, core.low[1]};
        double[] high = {core.high[cross] + 2.0D * OVER, core.high[1] + STEP};
        List<double[]> covers = new ArrayList<double[]>();
        int[] from = new int[3];
        int[] to = new int[3];
        from[axis] = floor(at) - 2;
        to[axis] = floor(at) + 2;
        from[cross] = floor(low[0]) - 2;
        to[cross] = floor(high[0]) + 2;
        from[1] = floor(low[1]) - 2;
        to[1] = floor(high[1] + BODY) + 1;
        for (int x = from[0]; x <= to[0]; x++) {
            for (int y = from[1]; y <= to[1]; y++) {
                for (int z = from[2]; z <= to[2]; z++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] b = ProofRuleLines.box(kind, q, x, y, z);
                        if (b[axis] - HALF > at - OVER || b[axis + 3] + HALF < at + OVER) continue;
                        covers.add(new double[] {b[cross] - HALF, b[cross + 3] + HALF, b[1] - BODY, b[4]});
                    }
                }
            }
        }
        return covered(covers, low, high);
    }

    private static boolean covered(List<double[]> covers, double[] low, double[] high) {
        TreeSet<Double> across = new TreeSet<Double>(Arrays.asList(low[0], high[0]));
        TreeSet<Double> upward = new TreeSet<Double>(Arrays.asList(low[1], high[1]));
        for (double[] c : covers) {
            for (int i = 0; i < 2; i++) if (c[i] > low[0] && c[i] < high[0]) across.add(c[i]);
            for (int i = 2; i < 4; i++) if (c[i] > low[1] && c[i] < high[1]) upward.add(c[i]);
        }
        for (Double a = across.first(); across.higher(a) != null; a = across.higher(a)) {
            for (Double y = upward.first(); upward.higher(y) != null; y = upward.higher(y)) {
                double atA = (a + across.higher(a)) / 2.0D;
                double atY = (y + upward.higher(y)) / 2.0D;
                boolean held = false;
                for (double[] c : covers) held |= c[0] < atA && c[1] > atA && c[2] < atY && c[3] > atY;
                if (!held) return false;
            }
        }
        return true;
    }

    int size() {
        return cores.size();
    }

    String describe() {
        StringBuilder out = new StringBuilder();
        for (Core c : cores) {
            out.append(String.format(java.util.Locale.ROOT, "WATER x %.3f..%.3f y %.3f..%.3f z %.3f..%.3f shut %s flows %s pads %d%n", c.low[0], c.high[0], c.low[1], c.high[1], c.low[2], c.high[2],
                    Arrays.toString(c.shut), c.body.flows, c.body.pads.size()));
        }
        return out.toString();
    }

    interface Flight {
        double most(int side, int n);

        double speed(int side, int n);

        double fastest(int n);

        double slowest(int n);

        boolean wet();
    }

    boolean soaked(ProofMap.Pad[] useful, double[] place, double[] speed, double low, double high, double slow, double fast, boolean ground, int ticks) {
        double slip = 2.0D * OVER;
        for (Core c : cores) {
            if (!c.touches(-place[1], place[0], -place[3], place[2], low, high)) continue;
            double[] own = new double[4];
            for (int side = 0; side < 4; side++) own[side] = Math.min(place[side], c.edge(side) + slip);
            if (leaves(useful, c, own, speed, Math.max(low, c.low[1] - slip), Math.min(high, c.high[1] + slip), slow, fast, ground, ticks, 1)) return true;
        }
        return false;
    }

    Object body(ProofMap.Pad pool) {
        for (Core c : cores) if (c.body.pads.contains(pool)) return c.body.whole ? c.body : null;
        return null;
    }

    Boolean arrives(ProofMap.Pad[] useful, double[] place, double[] speed, double low, double high, double slow, double fast, boolean ground, int ticks) {
        if (ticks >= LONGEST - 2) return null;
        for (Core c : cores) {
            if (c.holds(-place[1], place[0], -place[3], place[2], low, high)) return leaves(useful, c, place, speed, low, high, slow, fast, ground, ticks, 1);
        }
        return null;
    }

    boolean through(ProofMap.Pad[] useful, Object body, Flight flight, double[] highest, double[] lowest, int ticks, int more) {
        for (Core c : cores) {
            if (c.body != body) continue;
            double flow = c.body.flows ? ExactWater.FLOW : 0.0D;
            double slip = 2.0D * OVER;
            int last = ticks - least(c.body);
            for (int n = 1; n < ticks && n <= last; n++) {
                double low = Math.max(lowest[n], c.low[1] - slip);
                double high = Math.min(highest[n], c.high[1] + slip);
                if (low > high) continue;
                double[] place = new double[4];
                double[] speed = new double[4];
                boolean in = true;
                for (int side = 0; side < 4 && in; side++) {
                    place[side] = Math.min(flight.most(side, n), c.edge(side) + slip);
                    in = place[side] >= -c.edge(side ^ 1) - slip;
                }
                if (!in) continue;
                for (int side = 0; side < 4; side++) speed[side] = flight.speed(side, n) + flow;
                if (!far(useful, c.body, place, speed, ticks - n)) continue;
                double fast = flight.fastest(n) + flow;
                double slow = flight.slowest(n) - flow;
                double keep = flight.wet() ? 0.5D : n == 1 ? 0.54D : 0.9D;
                for (int side = 0; side < 4; side++) {
                    if (c.shut[side] || flight.most(side, n - 1) < c.edge(side) - slip) continue;
                    double[] own = place.clone();
                    double[] pace = speed.clone();
                    own[side ^ 1] = Math.min(own[side ^ 1], -c.edge(side) + speed[side ^ 1] / keep + EDGE);
                    pace[side] = flow;
                    if (leaves(useful, c, own, pace, low, high, slow, fast, false, ticks - n, more)) return true;
                }
                double fall = Math.max(0.0D, -flight.slowest(n - 1)) + flow + EDGE;
                if (highest[n - 1] >= c.high[1] - slip && high >= c.high[1] - fall
                        && leaves(useful, c, place, speed, Math.max(low, c.high[1] - fall), high, slow, flight.wet() ? fast : Math.min(fast, flow), false, ticks - n, more)) return true;
                double climb = Math.max(0.0D, flight.fastest(n - 1)) + flow + EDGE;
                if (lowest[n - 1] <= c.low[1] + slip && low <= c.low[1] + climb
                        && leaves(useful, c, place, speed, low, Math.min(high, c.low[1] + climb), slow, fast, false, ticks - n, more)) return true;
            }
        }
        return false;
    }

    private static boolean far(ProofMap.Pad[] useful, Body body, double[] place, double[] speed, int ticks) {
        double[] leads = body.leads[0];
        double[] pushes = body.pushes[0];
        for (ProofMap.Pad p : useful) {
            int n = ticks - p.toGoal;
            if (n < 1) break;
            double push = pushes[n] + EDGE;
            if (place[0] + leads[n] * speed[0] + push < p.x0 || place[1] + leads[n] * speed[1] + push < -p.x1) continue;
            if (place[2] + leads[n] * speed[2] + push < p.z0 || place[3] + leads[n] * speed[3] + push < -p.z1) continue;
            if (!p.pool || !body.pads.contains(p)) return true;
        }
        return false;
    }

    private static int least(Body body) {
        int least = ProofMap.NEVER;
        for (ProofMap.Pad p : body.pads) least = Math.min(least, p.toGoal);
        return least;
    }

    private boolean leaves(ProofMap.Pad[] useful, Core core, double[] place, double[] speed, double low, double high, double slow, double fast, boolean ground, int ticks, int more) {
        Body body = core.body;
        double flow = body.flows ? ExactWater.FLOW : 0.0D;
        double apex = 0.0D;
        double rise = Math.max(fast, 0.0D) + flow + ExactWater.SWIM;
        for (int n = 0; n < APEX && rise > 0.0D; n++) {
            apex += rise;
            rise = n == 0 ? Math.max(ExactWater.HOP, rise * KEEP - ExactWater.SINK) : (rise - 0.08D) * 0.98001D;
        }
        double top = Math.max(high, body.top) + apex + OVER;
        double up = Math.max(fast, 0.0D) + flow;
        double down = Math.min(slow, 0.0D) - flow;
        int[] leaves = new int[4];
        int first = LATEST;
        for (int side = 0; side < 4; side++) {
            if (core.shut[side]) continue;
            int n = 1;
            while (n < LATEST && place[side] + body.leads[LATEST][n] * speed[side] + body.pushes[LATEST][n] + EDGE < core.edge(side)) n++;
            leaves[side] = n;
            first = Math.min(first, n);
        }
        Swim swim = new Swim(core, ticks, low, high, up, down, flow, first);
        if (goes(useful, new Way(body, place, speed, LATEST, -1, 0.0D, swim, 0, top, false), low, high, ground, ticks, more)) return true;
        if (swim.above <= ticks) {
            if (goes(useful, new Way(body, place, speed, Math.min(swim.above, LATEST), -1, 0.0D, swim, swim.above, top, false), low, high, ground, ticks, more)) return true;
        }
        if (swim.below <= ticks) {
            if (goes(useful, new Way(body, place, speed, Math.min(swim.below, LATEST), -1, 0.0D, swim, swim.below, top, body.pads.size() == 1 && swim.staysUnder()), low, high, ground, ticks, more)) return true;
        }
        for (int side = 0; side < 4; side++) {
            if (core.shut[side] || leaves[side] > ticks) continue;
            if (goes(useful, new Way(body, place, speed, leaves[side], side ^ 1, -core.edge(side), swim, leaves[side], top, false), low, high, ground, ticks, more)) return true;
        }
        return false;
    }

    private static final class Rise {
        final double[] highest;
        final double[] lowest;
        final double[] ups;
        final double[] downs;

        Rise(double[] highest, double[] lowest, double[] ups, double[] downs) {
            this.highest = highest;
            this.lowest = lowest;
            this.ups = ups;
            this.downs = downs;
        }
    }

    private static final class Swim {
        final Core core;
        final int size;
        final double flow;
        final int side;
        final double[] highest;
        final double[] lowest;
        final double[] ups;
        final double[] downs;
        int above = LONGEST;
        int below = LONGEST;

        Swim(Core core, int ticks, double low, double high, double up, double down, double flow, int first) {
            this.core = core;
            this.flow = flow;
            side = first - 1;
            size = ticks + 2;
            highest = new double[size];
            lowest = new double[size];
            ups = new double[size];
            downs = new double[size];
            highest[0] = high;
            lowest[0] = low;
            ups[0] = up;
            downs[0] = down;
            for (int n = 1; n < size; n++) {
                double swum = (ups[n - 1] + ExactWater.SWIM) * KEEP - ExactWater.SINK + flow;
                boolean hops = n >= side || highest[n - 1] + swum + STEP + OVER >= core.high[1] + 1.0D - TOP;
                double most = highest[n - 1] + ups[n - 1] + ExactWater.SWIM + OVER;
                double least = lowest[n - 1] + downs[n - 1] - OVER;
                if (most >= core.high[1]) above = Math.min(above, n);
                if (least <= core.low[1]) below = Math.min(below, n);
                highest[n] = Math.min(most, core.high[1] + 2.0D * OVER);
                lowest[n] = Math.max(least, core.low[1] - 2.0D * OVER);
                ups[n] = Math.max(0.0D, hops ? Math.max(ExactWater.HOP + flow, swum) : swum);
                downs[n] = Math.min(downs[n - 1] * 0.8D - ExactWater.SINK, n > side || n >= above || n >= below ? (downs[n - 1] - 0.08D) * 0.98D : 0.0D) - flow;
            }
        }

        boolean staysUnder() {
            return downs[below - 1] * 0.8D - ExactWater.SINK - flow > -1.0D + OVER;
        }

        Rise inside() {
            return new Rise(highest, lowest, ups, downs);
        }

        Rise leaving(int out, double top, boolean under) {
            double[] most = highest.clone();
            double[] least = lowest.clone();
            double[] rise = ups.clone();
            double[] fall = downs.clone();
            for (int m = out; m < size; m++) {
                double y = under ? core.low[1] + OVER : highest[m - 1] + ups[m - 1] + ExactWater.SWIM + OVER;
                double v = under ? m >= side ? ExactWater.HOP + flow : 0.0D : ups[m];
                most[m] = Math.min(top, m == out ? y : Math.max(y, most[m - 1] + rise[m - 1] + ExactWater.SWIM + OVER));
                double hop = under && m < side ? 0.0D : ExactWater.HOP + flow;
                rise[m] = m == out ? Math.max(v, hop) : Math.max(Math.max(v, hop), rise[m - 1] * KEEP - ExactWater.SINK + ExactWater.SWIM + flow);
            }
            for (int n = out; n < size; n++) {
                least[n] = Math.min(lowest[n], least[n - 1] + fall[n - 1] - OVER);
                fall[n] = Math.min(downs[n], (fall[n - 1] - 0.08D) * 0.98D - flow);
            }
            return new Rise(most, least, rise, fall);
        }
    }

    private static final class Way implements Flight {
        final Body body;
        final double[] place;
        final double[] speed;
        final int out;
        final int turned;
        final double from;
        private final Swim swim;
        private final int leaving;
        private final double top;
        private final boolean under;
        private Rise rise;

        Way(Body body, double[] place, double[] speed, int out, int turned, double from, Swim swim, int leaving, double top, boolean under) {
            this.body = body;
            this.place = place;
            this.speed = speed;
            this.out = out;
            this.turned = turned;
            this.from = from;
            this.swim = swim;
            this.leaving = leaving;
            this.top = top;
            this.under = under;
        }

        Rise rise() {
            if (rise == null) rise = leaving == 0 ? swim.inside() : swim.leaving(leaving, top, under);
            return rise;
        }

        @Override
        public boolean wet() {
            return true;
        }

        @Override
        public double most(int side, int n) {
            double most = place[side] + body.leads[out][n] * speed[side] + body.pushes[out][n] + EDGE;
            return side == turned && n >= out ? Math.min(most, from + 2.0D * OVER + body.pushes[0][n - out]) : most;
        }

        @Override
        public double fastest(int n) {
            return rise().ups[n] + ExactWater.SWIM;
        }

        @Override
        public double slowest(int n) {
            return rise().downs[n];
        }

        @Override
        public double speed(int side, int n) {
            double most = (body.leads[out][n + 1] - body.leads[out][n]) * speed[side] + body.speeds[out][n];
            return side == turned && n >= out ? Math.min(most, body.speeds[0][n - out]) : most;
        }
    }

    private boolean goes(ProofMap.Pad[] useful, Way way, double low, double high, boolean ground, int ticks, int more) {
        double[] highest = null;
        double[] lowest = null;
        List<Body> tried = null;
        int at = -1;
        double x1 = 0.0D;
        double x0 = 0.0D;
        double z1 = 0.0D;
        double z0 = 0.0D;
        for (ProofMap.Pad p : useful) {
            int n = ticks - p.toGoal;
            if (n < 1) break;
            if (n != at) {
                at = n;
                x1 = way.most(0, n);
                x0 = way.most(1, n);
                z1 = way.most(2, n);
                z0 = way.most(3, n);
            }
            if (x1 < p.x0 || x0 < -p.x1 || z1 < p.z0 || z0 < -p.z1) continue;
            if (p.pool && way.body.pads.contains(p)) continue;
            if (highest == null) {
                highest = way.rise().highest;
                lowest = way.rise().lowest;
            }
            if (!meets(p, highest, lowest, low, high, ground, n)) continue;
            Object body = p.pool && more > 0 ? body(p) : null;
            if (body == null) return true;
            if (tried == null) tried = new ArrayList<Body>(2);
            if (tried.contains(body)) continue;
            tried.add((Body) body);
            if (through(useful, body, way, highest, lowest, ticks, more - 1)) return true;
        }
        return false;
    }

    private static boolean meets(ProofMap.Pad p, double[] highest, double[] lowest, double low, double high, boolean ground, int n) {
        if (p.touch()) return lowest[n] <= p.high + EDGE && highest[n] >= p.low - EDGE;
        if (ground && p.low <= high + STEP + EDGE && p.high >= low - EDGE) return true;
        if (highest[n - 1] >= p.low - EDGE && lowest[n] <= p.low + EDGE) return true;
        for (double near : p.near) if (highest[n - 1] >= Math.max(near, p.low - STEP) - EDGE && lowest[n] <= near + EDGE) return true;
        return false;
    }
}

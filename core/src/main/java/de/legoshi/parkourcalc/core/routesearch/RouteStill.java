package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.BandQp;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

final class RouteStill {

    private static final double CELL = 360.0 / 65536.0;
    static final double SMALL = Double.parseDouble(System.getProperty("pkc.route.stillSmall", "4"));
    private static final double UNSEEN = 0.05;
    private static final double DUST = 0.02;
    private static final double PRICE = Double.parseDouble(System.getProperty("pkc.route.stillPrice", RouteStyle.ON ? "1.5" : "0.5"));
    private static final double GIVEN = RouteStyle.ON ? 0.0 : PRICE;
    private static final double FAINT = 0.2;
    private static final double TURN = 0.3;
    private static final double BEND = 1.0;
    private static final double EASE = 0.02;
    private static final double KEEP = 0.02;
    private static final double EVEN = 0.2;
    private static final double[] SHARP = {1.0, 0.3, 0.1, 0.03, 0.03, 0.03};
    private static final double ROWS = 1.0e5;
    private static final double SHAPE = 100.0;
    private static final double CAP = 3.0e5;
    private static final double NEAR = 0.4;
    private static final double DONE = 2.0e-7;
    private static final double CLOSE = 1.0e-3;
    private static final double SURE = 5.0e-5;
    private static final double SPREAD = 8.0;
    private static final int LINE_STEPS = 6;
    private static final int LANDINGS = 6;
    private static final int CELL_TURNS = 8;
    private static final int AROUND = 40;
    private static final int LONG = 110;
    private static final int PAUSE = 6;
    private static final int SOON = 8;
    private static final int KINDS = 4;
    private static final double FAR = 6.0;

    static final class Result {
        float[] yaws;
        double before;
        double after;
        int zones;
        int stilled;
    }

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final int[] keys;
    private final BooleanSupplier cancelled;
    private final long until;
    private final PlanCalmModel model;
    private final RouteCells cells;
    private final int[] set;
    private final int n;
    private final int[] tightest;

    private float[] nowYaws;
    private double[] now;
    private FastPlayer[] trace;
    private double nowScore;

    private int open;
    private int shut;
    private int[] way;
    private int[] top;
    private boolean[] edited;
    private int[] var;
    private int vars;
    private double[] aim;
    private PlanCalmModel.Path path;
    private PlanCalmModel.Path next;

    private RouteStill(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] rect,
                       int[] keys, float[] yaws, int viaTick, double[] via, long nanos, BooleanSupplier cancelled) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.keys = keys;
        this.cancelled = cancelled;
        until = System.nanoTime() + nanos;
        n = keys.length;
        tightest = new int[2 * KINDS * 2 * (n / SOON + 1)];
        nowYaws = yaws.clone();
        trace = play(nowYaws);
        set = new int[n];
        for (int t = 0; t < n; t++) {
            set[t] = PlanCalmModel.setOf(keys[t]);
        }
        now = unwrapped(nowYaws);
        boolean lands = trace[n] != null && goal.reached(trace[n]);
        model = lands ? new PlanCalmModel(world, worlds, trace, keys, yaws, rect) : null;
        cells = new RouteCells(model);
        if (lands) {
            model.viaTick = viaTick;
            model.via = via;
            model.measured = true;
            path = model.new Path();
            next = model.new Path();
            nowScore = score(nowYaws, trace);
        }
    }

    static Result still(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] rect,
                        int[] keys, float[] yaws, int viaTick, double[] via, long nanos, BooleanSupplier cancelled) {
        RouteStill still = new RouteStill(world, worlds, origin, goal, rect, keys, yaws, viaTick, via, nanos, cancelled);
        if (still.model == null || !still.model.gap.isEmpty()) {
            return null;
        }
        Result out = new Result();
        out.before = wiggles(still.turns(still.now));
        out.zones = still.zones(still.turns(still.now)).size();
        still.dust();
        still.clean(out);
        still.dust();
        out.yaws = still.nowYaws;
        out.after = wiggles(still.turns(still.now));
        return out.after < out.before ? out : null;
    }

    static double price(float from, float[] yaws) {
        double[] turns = turnsOf(from, yaws);
        return RouteStyle.ON ? price(turns) : PRICE * wiggles(turns);
    }

    static double extra(float from, float[] yaws) {
        return RouteStyle.ON ? dust(from, yaws) : price(from, yaws);
    }

    static double dust(float from, float[] yaws) {
        int count = 0;
        for (double turn : turnsOf(from, yaws)) {
            count += turn != 0.0 && Math.abs(turn) < UNSEEN ? 1 : 0;
        }
        return DUST * count;
    }

    static double price(double[] turns) {
        double[] seen = new double[turns.length];
        for (int t = 0; t < turns.length; t++) {
            seen[t] = Math.abs(turns[t]) < UNSEEN ? 0.0 : turns[t];
        }
        return PRICE * wiggles(seen);
    }

    private static double wiggles(double[] turns) {
        double out = 0.0;
        for (int[] lobe : lobes(turns)) {
            double mass = 0.0;
            for (int t = lobe[0]; t < lobe[1]; t++) {
                mass += Math.abs(turns[t]);
                out += turns[t] != 0.0 && Math.abs(turns[t]) < UNSEEN ? 0.05 : 0.0;
            }
            out += mass < SMALL ? Math.min(1.0, 0.3 + mass) : 0.0;
            out += dips(turns, lobe[0], lobe[1]);
        }
        return out;
    }

    private static double dips(double[] turns, int from, int to) {
        double sum = 0.0;
        double high = Math.abs(turns[from]);
        double low = high;
        for (int t = from + 1; t < to; t++) {
            double rate = Math.abs(turns[t]);
            if (rate < low) {
                low = rate;
            } else if (rate > low) {
                double depth = Math.min(high, rate) - low;
                if (depth > 0.1) {
                    sum += 0.5 * depth / (depth + 1.0);
                }
                high = rate >= high ? rate : high;
                low = rate;
            }
        }
        return sum;
    }

    private static List<int[]> lobes(double[] turns) {
        List<int[]> out = new ArrayList<int[]>();
        int from = -1;
        int last = -1;
        for (int t = 0; t <= turns.length; t++) {
            if (t < turns.length && turns[t] == 0.0) {
                continue;
            }
            if (from >= 0 && (t == turns.length || turns[t] * turns[last] < 0.0 || t - last > PAUSE)) {
                out.add(new int[]{from, last + 1});
                from = -1;
            }
            if (t < turns.length) {
                from = from < 0 ? t : from;
                last = t;
            }
        }
        return out;
    }

    private List<int[]> zones(double[] turns) {
        List<int[]> out = new ArrayList<int[]>();
        int[] zone = null;
        for (int[] lobe : lobes(turns)) {
            double mass = 0.0;
            for (int t = lobe[0]; t < lobe[1]; t++) {
                mass += Math.abs(turns[t]);
            }
            if (mass >= SMALL) {
                zone = null;
            } else if (zone != null) {
                zone[1] = lobe[1];
            } else {
                zone = lobe;
                out.add(zone);
            }
        }
        return out;
    }

    private void dust() {
        float[] tried = nowYaws.clone();
        FastPlayer[] played = null;
        float before = origin.yaw;
        for (int t = 0; t < n; t++) {
            float was = tried[t];
            if (was != before && Math.abs(PlanCalm.wrap(was - before)) < 2.0 * CELL) {
                tried[t] = before;
                played = play(tried);
                if (!lands(played)) {
                    tried[t] = was;
                }
            }
            before = tried[t];
        }
        take(tried, play(tried), nowScore + UNSEEN);
    }

    private void clean(Result out) {
        if (n <= LONG) {
            List<int[]> zones = zones(turns(now));
            if (zones.size() > 1) {
                window(0, n);
                Arrays.fill(edited, false);
                for (int[] zone : zones) {
                    Arrays.fill(edited, zone[0], zone[1], true);
                    Arrays.fill(way, zone[0], zone[1], 0);
                }
                out.stilled += attempt() ? zones.size() : 0;
            }
        }
        boolean[] seen = new boolean[n];
        while (!spent()) {
            double[] turns = turns(now);
            int[] most = null;
            double mass = 0.0;
            for (int[] zone : zones(turns)) {
                double sum = 0.0;
                boolean done = false;
                for (int t = zone[0]; t < zone[1]; t++) {
                    sum += Math.abs(turns[t]);
                    done |= seen[t];
                }
                if (!done && sum > mass) {
                    mass = sum;
                    most = zone;
                }
            }
            if (most == null) {
                break;
            }
            Arrays.fill(seen, most[0], most[1], true);
            out.stilled += settle(most) ? 1 : 0;
        }
        for (int[] lobe : lobes(turns(now))) {
            if (spent()) {
                break;
            }
            double[] turns = turns(now);
            if (dips(turns, lobe[0], lobe[1]) > 0.0) {
                window(lobe[0], lobe[1]);
                round(lobe[0], lobe[1]);
                attempt();
            }
        }
        sweep();
    }

    private void sweep() {
        double[] turns = turns(now);
        List<int[]> todo = new ArrayList<int[]>();
        for (int t = 0; t < n; t++) {
            int from = t;
            boolean moves = false;
            while (t < n && Math.abs(turns[t]) < FAINT) {
                moves |= turns[t++] != 0.0;
            }
            if (moves) {
                todo.add(new int[]{from, t});
            }
        }
        for (int i = 0; i < todo.size() && !spent(); i++) {
            int from = todo.get(i)[0];
            int to = todo.get(i)[1];
            turns = turns(now);
            boolean moves = false;
            for (int t = from; t < to; t++) {
                moves |= turns[t] != 0.0;
            }
            window(from, to);
            Arrays.fill(way, from, to, 0);
            if (moves && !attempt() && to - from > 1) {
                todo.add(new int[]{from, (from + to) / 2});
                todo.add(new int[]{(from + to) / 2, to});
            }
        }
    }

    private boolean plain(int from, int to, float facing) {
        float[] tried = nowYaws.clone();
        Arrays.fill(tried, from, to, facing);
        double before = wiggles(turns(now));
        double after = wiggles(turns(unwrapped(tried)));
        if (after > before - 0.01) {
            return false;
        }
        FastPlayer[] played = play(tried);
        return lands(played) && take(tried, played, nowScore + GIVEN * (before - after));
    }

    private boolean settle(int[] zone) {
        int from = zone[0];
        int to = zone[1];
        if (plain(from, to, from == 0 ? origin.yaw : nowYaws[from - 1]) || plain(from, to, nowYaws[to - 1])) {
            return true;
        }
        window(from, to);
        Arrays.fill(way, from, to, 0);
        if (attempt()) {
            return true;
        }
        double net = now[to - 1] - (from == 0 ? origin.yaw : now[from - 1]);
        int first = !mixed(from, to) ? net >= 0.0 ? -1 : 1 : net >= 0.0 ? 1 : -1;
        for (int turn = 0; turn < (mixed(from, to) ? 2 : 1) && !spent(); turn++) {
            window(from, to);
            Arrays.fill(way, from, to, turn == 0 ? first : -first);
            round(from, to);
            if (attempt()) {
                return true;
            }
        }
        window(from, to);
        if (attempt()) {
            return true;
        }
        if (to - from < 4) {
            return false;
        }
        int middle = (from + to) / 2;
        for (int half = 0; half < 2 && !spent(); half++) {
            window(from, to);
            Arrays.fill(way, half == 0 ? from : middle, half == 0 ? middle : to, 0);
            if (attempt()) {
                return true;
            }
        }
        return false;
    }

    private boolean mixed(int from, int to) {
        double[] turns = turns(now);
        boolean up = false;
        boolean down = false;
        for (int t = from; t < to; t++) {
            up |= turns[t] > 0.0;
            down |= turns[t] < 0.0;
        }
        return up && down;
    }

    private void keep() {
        double[] turns = turns(now);
        for (int[] lobe : lobes(turns)) {
            if (lobe[1] > open && lobe[0] < shut && dips(turns, lobe[0], lobe[1]) == 0.0) {
                round(lobe[0], lobe[1]);
            }
        }
    }

    private void round(int from, int to) {
        double[] turns = turns(now);
        int peak = from;
        for (int t = from; t < to; t++) {
            peak = Math.abs(turns[t]) > Math.abs(turns[peak]) ? t : peak;
        }
        for (int t = from + 1; t < to; t++) {
            top[t] = t <= peak ? 1 : -1;
        }
    }

    private void window(int from, int to) {
        open = n <= LONG ? 0 : Math.max(0, from - AROUND);
        shut = n <= LONG ? n : Math.min(n, to + AROUND);
        double[] turns = turns(now);
        way = new int[n];
        top = new int[n];
        edited = new boolean[n];
        Arrays.fill(edited, from, to, true);
        keep();
        for (int t = 0; t < n; t++) {
            way[t] = turns[t] > 0.0 ? 1 : turns[t] < 0.0 ? -1 : 0;
        }
    }

    private boolean attempt() {
        double before = wiggles(turns(now));
        prepare();
        double[] yaw = tied(now);
        yaw = solve(yaw);
        if (yaw == null) {
            return false;
        }
        for (int turn = 0; turn < LANDINGS && !spent(); turn++) {
            float[] tried = floats(yaw);
            FastPlayer[] played = rounded(tried);
            if (played != null) {
                double after = wiggles(turns(unwrapped(tried)));
                return after < before - 0.01 && take(tried, played, nowScore + GIVEN * (before - after));
            }
            yaw = solve(yaw);
            if (yaw == null) {
                return false;
            }
        }
        return false;
    }

    private void prepare() {
        var = new int[n + 1];
        vars = 0;
        var[0] = -1;
        for (int t = 0; t < n; t++) {
            boolean free = t >= open && t < shut;
            var[t + 1] = !free ? -1 : way[t] == 0 ? t == open ? -1 : var[t] : vars++;
        }
        aim = turns(now);
        for (int t = open; t < shut; t++) {
            aim[t] = way[t] == 0 ? 0.0 : aim[t];
        }
        double[][] at = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            at[0][t] = trace[t].posX;
            at[1][t] = trace[t].posZ;
        }
        model.forget();
        model.freeze(at);
        model.firm();
        model.known(nowYaws, 0, 0);
        model.run(now, set, path);
        model.hold(path);
        model.run(now, set, path);
        cells.remember();
        double[] spare = new double[model.count];
        for (int k = 0; k < model.count; k++) {
            spare[k] = Math.max(0.0, path.miss[k] + DONE);
            spare[k] = path.miss[k] > -DONE && path.miss[k] < CLOSE ? spare[k] : 0.0;
        }
        model.shift(spare, -1.0);
        model.known(nowYaws, open, shut);
    }

    private double[] tied(double[] from) {
        double[] out = from.clone();
        for (int t = open; t < shut; t++) {
            if (way[t] == 0) {
                out[t] = t == 0 ? origin.yaw : out[t - 1];
            }
        }
        return out;
    }

    private double at(double[] yaw, int t) {
        return t < 0 ? origin.yaw : yaw[t];
    }

    private double[] turns(double[] yaw) {
        double[] out = new double[n];
        for (int t = 0; t < n; t++) {
            out[t] = yaw[t] - at(yaw, t - 1);
        }
        return out;
    }

    private double cost(double[] yaw, double sharp) {
        double sum = 0.0;
        for (int t = open; t < Math.min(n, shut + 2); t++) {
            double d = at(yaw, t) - at(yaw, t - 1);
            double was = t == 0 ? 0.0 : at(yaw, t - 1) - at(yaw, t - 2);
            double bend = d - was;
            double off = d - aim[t];
            double shift = off - (t == 0 ? 0.0 : was - aim[t - 1]);
            sum += 0.5 * KEEP * off * off / (1.0 + Math.abs(aim[t])) + 0.5 * EVEN * shift * shift;
            if (edited[t]) {
                sum += TURN * soft(d, sharp) + BEND * soft(bend, sharp) + 0.5 * EASE * bend * bend;
            }
            double wrong = shape(t, d, was);
            sum += SHAPE * wrong;
        }
        return sum;
    }

    private double shape(int t, double d, double was) {
        double wrong = t < shut ? Math.max(0.0, -way[t] * d) : 0.0;
        if (t < shut && t > open && top[t] != 0) {
            wrong += Math.max(0.0, -top[t] * way[t] * (d - was));
        }
        return wrong;
    }

    private static double soft(double v, double sharp) {
        double a = Math.abs(v);
        return a - sharp * Math.log(1.0 + a / sharp);
    }

    private double merit(double[] yaw, PlanCalmModel.Path along, double sharp) {
        double sum = 0.0;
        for (int k = 0; k < model.count; k++) {
            sum += model.end(k) > open ? Math.max(0.0, along.miss[k]) : 0.0;
        }
        return cost(yaw, sharp) + ROWS * sum;
    }

    private void term(double[][] h, double[] g, int t, double c0, double c1, double c2, double value, double q) {
        double[] coef = {c0, c1, c2};
        for (int i = 0; i < 3; i++) {
            int a = t - i < 0 ? -1 : var[t - i + 1];
            if (a < 0 || coef[i] == 0.0) {
                continue;
            }
            g[a] += q * value * coef[i];
            for (int j = 0; j < 3; j++) {
                int b = t - j < 0 ? -1 : var[t - j + 1];
                if (b >= 0 && b <= a && coef[j] != 0.0) {
                    h[a][a - b] += q * coef[i] * coef[j];
                }
            }
        }
    }

    private double[] line(int t, double c0, double c1, double c2) {
        double[] out = new double[vars];
        double[] coef = {c0, c1, c2};
        for (int i = 0; i < 3; i++) {
            int a = t - i < 0 ? -1 : var[t - i + 1];
            if (a >= 0) {
                out[a] += coef[i];
            }
        }
        return out;
    }

    private double[] solve(double[] from) {
        RunGroup.check();
        double[] yaw = from;
        if (vars == 0) {
            return yaw;
        }
        model.run(yaw, set, path);
        double[] pull = new double[n];
        double[] slope = new double[n];
        double damping = 1.0e-4;
        double still = Double.MAX_VALUE;
        for (int step = 0; step < 4 * SHARP.length && !spent(); step++) {
            double sharp = SHARP[Math.min(step / 2, SHARP.length - 1)];
            double[][] h = new double[vars][BandQp.BAND + 1];
            double[] g = new double[vars];
            List<double[]> rows = new ArrayList<double[]>();
            List<Double> bounds = new ArrayList<Double>();
            for (int t = open; t < Math.min(n, shut + 2); t++) {
                double d = at(yaw, t) - at(yaw, t - 1);
                double was = t == 0 ? 0.0 : at(yaw, t - 1) - at(yaw, t - 2);
                if (edited[t]) {
                    term(h, g, t, 1.0, -1.0, 0.0, d, TURN / (Math.abs(d) + sharp));
                    term(h, g, t, 1.0, -2.0, 1.0, d - was, BEND / (Math.abs(d - was) + sharp) + EASE);
                }
                term(h, g, t, 1.0, -2.0, 1.0, d - aim[t] - (t == 0 ? 0.0 : was - aim[t - 1]), EVEN);
                term(h, g, t, 1.0, -1.0, 0.0, d - aim[t], KEEP / (1.0 + Math.abs(aim[t])));
                if (t < shut && way[t] != 0) {
                    if (way[t] * d < FAR) {
                        rows.add(line(t, way[t], -way[t], 0.0));
                        bounds.add(-way[t] * d);
                    }
                    if (top[t] != 0 && t > open && top[t] * way[t] * (d - was) < FAR) {
                        double s = top[t] * way[t];
                        rows.add(line(t, s, -2.0 * s, s));
                        bounds.add(-s * (d - was));
                    }
                }
            }
            Arrays.fill(tightest, -1);
            for (int k = 0; k < model.count; k++) {
                int at = behind(k);
                if (at >= 0 && (tightest[at] < 0 || path.miss[k] > path.miss[tightest[at]])) {
                    tightest[at] = k;
                }
            }
            for (int k = 0; k < model.count; k++) {
                if (path.miss[k] < -NEAR || model.end(k) <= open || behind(k) >= 0 && tightest[behind(k)] != k) {
                    continue;
                }
                model.slope(k, path, slope, pull, open);
                double[] line = new double[vars];
                boolean moves = false;
                for (int t = open; t < shut; t++) {
                    int v = var[t + 1];
                    if (v >= 0 && slope[t] != 0.0) {
                        line[v] -= slope[t];
                        moves = true;
                    }
                }
                if (moves) {
                    rows.add(line);
                    bounds.add(path.miss[k]);
                }
            }
            double before = merit(yaw, path, sharp);
            boolean moved = false;
            for (int tries = 0; tries < 4 && !moved; tries++, damping *= 10.0) {
                double[] move = BandQp.solve(BandQp.factor(h, damping), g, rows, bounds, CAP);
                double most = 0.0;
                for (double v : move) {
                    most = Math.max(most, Math.abs(v));
                }
                double alpha = most > SPREAD ? SPREAD / most : 1.0;
                for (int i = 0; i < LINE_STEPS && !moved; i++, alpha *= 0.4) {
                    double[] u = yaw.clone();
                    for (int t = open; t < shut; t++) {
                        u[t] += var[t + 1] >= 0 ? alpha * move[var[t + 1]] : 0.0;
                    }
                    model.run(u, set, next, path, open);
                    if (merit(u, next, sharp) < before - 1.0e-7) {
                        moved = true;
                        yaw = u;
                        PlanCalmModel.Path was = path;
                        path = next;
                        next = was;
                    }
                }
            }
            damping = Math.max(1.0e-6, damping / 100.0);
            if (step == 5 && missed() > 0.02 || step == 9 && missed() > CLOSE) {
                return null;
            }
            if (step >= 2 * SHARP.length - 2) {
                double after = merit(yaw, path, sharp);
                if (!moved || still - after < 1.0e-3) {
                    break;
                }
                still = after;
            }
        }
        return missed() < SURE && bent(yaw) < 1.0e-3 ? yaw : null;
    }

    private int behind(int k) {
        int late = model.end(k) - shut - SOON;
        return late < 0 ? -1 : 2 * KINDS * 2 * (late / SOON) + 2 * KINDS * model.axis[k] + 2 * model.kind[k] + (model.sign[k] > 0.0 ? 1 : 0);
    }

    private double missed() {
        double most = 0.0;
        for (int k = 0; k < model.count; k++) {
            most = model.end(k) > open ? Math.max(most, path.miss[k]) : most;
        }
        return most;
    }

    private double bent(double[] yaw) {
        double sum = 0.0;
        for (int t = open; t < shut; t++) {
            sum += shape(t, at(yaw, t) - at(yaw, t - 1), t == 0 ? 0.0 : at(yaw, t - 1) - at(yaw, t - 2));
        }
        return sum;
    }

    private float[] floats(double[] yaw) {
        float[] out = nowYaws.clone();
        for (int t = open; t < shut; t++) {
            out[t] = way[t] == 0 ? t == 0 ? origin.yaw : out[t - 1] : (float) (nowYaws[t] + PlanCalm.wrap(yaw[t] - now[t]));
        }
        return out;
    }

    private FastPlayer[] rounded(float[] tried) {
        int[] moved = new int[n];
        int[] leader = new int[n];
        for (int t = 0; t < n; t++) {
            leader[t] = var[t + 1] < 0 ? -1 : t > 0 && var[t] == var[t + 1] ? leader[t - 1] : t;
        }
        FastPlayer[] played = null;
        for (int i = 0; i < CELL_TURNS && !spent(); i++) {
            model.known(tried, 0, 0);
            model.run(now, set, next);
            int changes = cells.fix(tried, played, next, moved, leader);
            if (played != null && changes == 0) {
                break;
            }
            played = play(tried);
            if (lands(played)) {
                model.known(nowYaws, open, shut);
                return played;
            }
        }
        model.known(nowYaws, open, shut);
        if (played == null) {
            return null;
        }
        model.guards(path);
        model.tighten(played, path);
        return null;
    }

    private boolean lands(FastPlayer[] played) {
        return played[n] != null && goal.reached(played[n]) && model.breaks(played) == 0 && model.passesVia(played);
    }

    private boolean take(float[] yaws, FastPlayer[] played, double most) {
        if (Arrays.equals(yaws, nowYaws) || !lands(played)) {
            return false;
        }
        double score = score(yaws, played);
        if (score > most) {
            return false;
        }
        nowYaws = yaws;
        now = unwrapped(yaws);
        trace = played;
        nowScore = Math.min(nowScore, score);
        return true;
    }

    private double score(float[] yaws, FastPlayer[] played) {
        return RouteTrend.score(origin, yaws, keys, played);
    }

    private double[] unwrapped(float[] yaws) {
        double[] out = new double[n];
        double at = origin.yaw;
        for (int t = 0; t < n; t++) {
            at += PlanCalm.wrap(yaws[t] - at);
            out[t] = at;
        }
        return out;
    }

    private FastPlayer[] play(float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[n + 1];
        out[0] = p.copy();
        for (int i = 0; i < n; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
            if (i + 1 < n && goal.reached(p)) {
                return out;
            }
        }
        return out;
    }

    private boolean spent() {
        return System.nanoTime() >= until || cancelled.getAsBoolean();
    }

    static double[] turnsOf(float from, float[] yaws) {
        double[] out = new double[yaws.length];
        for (int t = 0; t < out.length; t++) {
            out[t] = PlanCalm.wrap(yaws[t] - (t == 0 ? from : yaws[t - 1]));
        }
        return out;
    }

    static String told(Result out) {
        return out == null ? "still: nothing" : String.format(Locale.ROOT, "still %.2f to %.2f, small turns %d, calmed %d", out.before, out.after, out.zones, out.stilled);
    }
}

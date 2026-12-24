package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

final class ConvexWindow {

    private static final double SEED = Double.parseDouble(System.getProperty("pkc.convex.longSeed", "0.3"));
    private static final double SHORT_SEED = Double.parseDouble(System.getProperty("pkc.convex.shortSeed", "0.3"));
    private static final double CALM = Double.parseDouble(System.getProperty("pkc.convex.calm", "1.0"));
    private static final int LEAST_SIZE = Integer.getInteger("pkc.convex.windowLeast", 10);
    private static final int MOST_SIZE = Integer.getInteger("pkc.convex.windowMost", 24);
    private static final int WIDEST = Integer.getInteger("pkc.convex.widest", 45);
    private static final double WIDENS = Double.parseDouble(System.getProperty("pkc.convex.widens", "1.0"));
    private static final double TIRES = Double.parseDouble(System.getProperty("pkc.convex.tires", "0.3"));
    private static final int REACH = 8;
    private static final int ROUNDS = Integer.getInteger("pkc.convex.windowRounds", 5);
    private static final int PUMPS = Integer.getInteger("pkc.convex.windowPumps", 0);
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.convex.windowNear", "0.4"));
    private static final double LATE = Double.parseDouble(System.getProperty("pkc.convex.windowLate", "0.4"));
    private static final double[] MIDDLE = ladder(System.getProperty("pkc.convex.windowMiddle", "40,640"));
    private static final double[] LEAD = ladder(System.getProperty("pkc.convex.windowLead", "40,640"));
    private static final double FLICK = Double.parseDouble(System.getProperty("pkc.convex.flick", "0.5"));
    private static final double FLICK_TURN = 44.0;
    private static final double DROP = 0.5;
    private static final double AWAY = 0.006;
    private static final double AWAY_FREE = 50.0;
    private static final double FIRST = 500.0;
    private static final double GROWS = 1.7;
    private static final double SHRINKS = 0.8;
    private static final double LEAST_STRAIN = 50.0;
    private static final double SEES = 1.5;
    private static final double LEAST = 1.0e-3;
    private static final double PUMPED = 0.1;
    private static final double PUMP_STIFF = 1.0e4;
    private static final int SETS = PlanCalmModel.SETS.length;
    private static final boolean TOLD = Boolean.getBoolean("pkc.convex.trace");

    private final PlanCalmModel model;
    private final PlanCalmModel.Path path;
    private final RouteTrend trend;
    private final FastPlayer origin;
    private final BooleanSupplier over;
    private final RouteSmoother.Better better;
    private final int n;
    private final double[] fails;
    private final ConvexGrid grid = new ConvexGrid(Math.max(MOST_SIZE, WIDEST));
    private final Map<String, Double> paid = new HashMap<String, Double>();
    private final double[] sin = new double[ConvexGrid.YAWS];
    private final double[] cos = new double[ConvexGrid.YAWS];
    private final double[] flickSin = new double[ConvexGrid.YAWS];
    private final double[] flickCos = new double[ConvexGrid.YAWS];
    private RouteTrend.Result shown;
    private PlanCalmModel.Rows frozen;
    private int from;
    private int to;
    private double[] yaw;
    private int[] set;
    private double[] calm;
    private double[] offs;
    private double[][] place;
    private double[] heads;
    private boolean[] straight;
    private double zero;
    private double rate;
    private double joins;
    private double after;
    private boolean fast;
    private boolean endsFast;
    private int count;
    private int[] side;
    private String[] names;
    private double[][] lines;
    private double[] rest;
    private double[][] heft;
    private List<int[]> seen;
    private int tried;
    private int laid;
    private int gained;
    private final int[][] kinds = new int[5][3];
    private final long[] clock = new long[5];

    private static double[] ladder(String text) {
        if (text.isEmpty()) {
            return new double[0];
        }
        String[] parts = text.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = Double.parseDouble(parts[i]);
        }
        return out;
    }

    private ConvexWindow(PlanCalmModel model, RouteTrend trend, FastPlayer origin, BooleanSupplier over, RouteSmoother.Better better) {
        this.model = model;
        this.trend = trend;
        this.origin = origin;
        this.over = over;
        this.better = better;
        n = model.n;
        path = model.new Path();
        fails = new double[n];
    }

    static void calm(RouteSmoother.Task task, RouteSmoother.Better better) {
        calm(task.world, task.worlds, task.origin(), task.goal, task.rect, task.viaTick, task.via, task.keys(), task.yaws(), task.coreNanos, task::spentNanos, task::over, better);
    }

    private static void calm(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] rect, int viaTick, double[] via,
                             int[] keys, float[] yaws, long nanos, LongSupplier clock, BooleanSupplier over, RouteSmoother.Better better) {
        long first = clock.getAsLong();
        double seed = RouteTrend.worth(world, worlds, origin, keys, yaws) < CALM * keys.length ? 0.0 : RouteChainCalm.covers(keys.length) ? SEED : SHORT_SEED;
        BooleanSupplier seeded = () -> over.getAsBoolean() || clock.getAsLong() - first > seed * nanos;
        PlanCalm.Result plan = null;
        if (seed > 0.0 && RouteChainCalm.covers(keys.length)) {
            RouteChainCalm.Config config = new RouteChainCalm.Config();
            config.nanos = 8 * nanos;
            config.cancelled = seeded;
            config.onCalmer = better::take;
            plan = new RouteChainCalm(world, worlds, origin, goal, rect, config).calm(keys, yaws);
        } else if (seed > 0.0) {
            plan = quick(world, worlds, origin, goal, rect, viaTick, via, keys, yaws, 8 * nanos, seeded);
        }
        if (plan != null && plan.found) {
            better.take(plan.keys, plan.yaws);
            keys = plan.keys;
            yaws = plan.yaws;
        }
        RouteTrend trend = new RouteTrend(world, worlds, origin.copy(), goal, rect, over);
        trend.via(viaTick, via);
        trend.start(keys, yaws);
        if (trend.starts() == 0 || !trend.opens(8 * nanos)) {
            return;
        }
        PlanCalmModel model = new PlanCalmModel(world, worlds, trend.trace(), keys, yaws, rect);
        ConvexWindow window = new ConvexWindow(model, trend, origin, over, better);
        Random random = new Random(5L);
        double start = trend.lead().score;
        while (!over.getAsBoolean()) {
            long at = System.nanoTime();
            window.step(random);
            window.clock[3] += System.nanoTime() - at;
        }
        if (TOLD) {
            System.out.printf(Locale.ROOT, "WINDOW %d ticks, %.1f to %.1f, windows %d laid %d gained %d | grid %d ms rows %d mix %d lay %d all %d %s%n", keys.length, start, trend.lead().score, window.tried, window.laid, window.gained, window.clock[0] / 1000000, window.clock[1] / 1000000, window.clock[4] / 1000000, window.clock[2] / 1000000, window.clock[3] / 1000000, Arrays.deepToString(window.kinds));
        }
    }

    private static PlanCalm.Result quick(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] rect, int viaTick, double[] via,
                                         int[] keys, float[] yaws, long nanos, BooleanSupplier over) {
        PlanCalm.Config config = new PlanCalm.Config();
        RouteShelf shelf = new RouteShelf(5);
        config.nanos = nanos;
        config.viaTick = Math.max(0, viaTick);
        config.via = via;
        config.shelf = shelf;
        config.cancelled = over;
        PlanCalm.Result plan = PlanCalm.solve(world, worlds, origin.copy(), keys, yaws, goal, rect, config);
        double least = plan.found ? RouteTrend.worth(world, worlds, origin, plan.keys, plan.yaws) : RouteTrend.worth(world, worlds, origin, keys, yaws);
        for (RouteShelf.Route route : shelf.all()) {
            double worth = RouteTrend.worth(world, worlds, origin, route.keys, route.yaws);
            if (worth < least) {
                least = worth;
                plan.keys = route.keys;
                plan.yaws = route.yaws;
                plan.found = true;
            }
        }
        return plan;
    }

    private void step(Random random) {
        long at = System.nanoTime();
        opened();
        pick(random);
        rows();
        clock[1] += System.nanoTime() - at;
        if (count == 0) {
            return;
        }
        tried++;
        int before = gained;
        solve();
        if (gained > before) {
            Arrays.fill(fails, Math.max(0, from - REACH), Math.min(n, to + REACH), 0.0);
        } else {
            for (int t = from; t < to; t++) {
                fails[t] += (double) LEAST_SIZE / (to - from);
            }
        }
    }

    private void opened() {
        RouteTrend.Result lead = trend.lead();
        if (yaw != null && lead == shown) {
            model.forget();
            model.rows(frozen);
            return;
        }
        shown = lead;
        yaw = trend.led();
        set = trend.keyed();
        FastPlayer[] played = trend.played();
        place = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            place[0][t] = played[t].posX;
            place[1][t] = played[t].posZ;
        }
        double[] turn = new double[n];
        int[] keys = new int[n];
        for (int t = 0; t < n; t++) {
            turn[t] = yaw[t] - (t == 0 ? origin.yaw : yaw[t - 1]);
            keys[t] = trend.lead().keys[t];
        }
        offs = new double[n];
        for (int t = 0; t + 1 < n; t++) {
            if (RouteStyle.flicks(origin.turnRate, turn, keys, place, t)) {
                offs[t] = turn[t];
            }
        }
        calm = yaw.clone();
        for (int t = 0; t < n; t++) {
            calm[t] -= offs[t];
        }
        heads = new double[n];
        straight = new boolean[n];
        for (int t = 0; t < n; t++) {
            heads[t] = RouteStyle.heading(place, t);
            straight[t] = model.jumps[t] && RouteStyle.straight(place, t);
        }
        model.forget();
        model.freeze(place);
        frozen = model.rows();
    }

    private void pick(Random random) {
        double[] each = new double[n];
        ConvexGrid.walk(origin.turnRate, calm, origin.yaw, 0, n, each);
        double sum = 0.0;
        for (int t = 0; t < n; t++) {
            each[t] = (0.02 + each[t]) / (1.0 + TIRES * fails[t]);
            sum += each[t];
        }
        double at = random.nextDouble() * sum;
        int middle = 0;
        for (double so = 0.0; middle < n - 1 && so + each[middle] < at; middle++) {
            so += each[middle];
        }
        int most = Math.min(WIDEST, MOST_SIZE + (int) (WIDENS * fails[middle]));
        int size = Math.min(n, LEAST_SIZE + random.nextInt(most - LEAST_SIZE + 1));
        from = Math.max(0, Math.min(n - size, middle - random.nextInt(size)));
        to = Math.min(n, from + size);
        zero = from == 0 ? origin.yaw : calm[from - 1];
        rate = from == 0 ? origin.turnRate : calm[from - 1] - (from == 1 ? origin.yaw : calm[from - 2]);
        joins = to == n ? Double.NaN : calm[to] - zero;
        after = to + 1 >= n ? 0.0 : calm[to + 1] - calm[to];
        fast = model.sprintsAtStart;
        for (int t = 0; t < from; t++) {
            fast = model.sprintsAfter(t, set[t], fast);
        }
        endsFast = fast;
        for (int t = from; t < to; t++) {
            endsFast = model.sprintsAfter(t, set[t], endsFast);
        }
        for (int y = 0; y < ConvexGrid.YAWS; y++) {
            sin[y] = StrictMath.sin(Angles.rad(zero + y * ConvexGrid.STEP));
            cos[y] = StrictMath.cos(Angles.rad(zero + y * ConvexGrid.STEP));
            flickSin[y] = StrictMath.sin(Angles.rad(zero + y * ConvexGrid.STEP + FLICK_TURN));
            flickCos[y] = StrictMath.cos(Angles.rad(zero + y * ConvexGrid.STEP + FLICK_TURN));
        }
    }

    private void rows() {
        model.run(yaw, set, path);
        double[] miss = Arrays.copyOf(path.miss, model.count);
        boolean[][] held = {path.keeps[0].clone(), path.keeps[1].clone()};
        Arrays.fill(held[0], from, to, true);
        Arrays.fill(held[1], from, to, true);
        model.held = held;
        model.run(yaw, set, path);
        model.held = null;
        side = new int[model.count + 4 * n];
        names = new String[side.length];
        lines = new double[side.length][];
        rest = new double[side.length];
        heft = new double[2][to - from];
        Arrays.fill(heft[0], LEAST);
        Arrays.fill(heft[1], LEAST);
        count = 0;
        double[] gain = new double[to - from];
        for (int k = 0; k < model.count; k++) {
            if (miss[k] >= -SEES && model.end(k) > from && gain(model.axis[k], model.kind[k], model.tick[k], model.sign[k], gain)) {
                double[] most = heft[model.axis[k]];
                for (int t = 0; t < gain.length; t++) {
                    most[t] = Math.max(most[t], gain[t] * gain[t]);
                }
                line(model.axis[k], Math.min(0.0, miss[k]), gain, "k" + model.kind[k] + "t" + model.tick[k] + "xz".charAt(model.axis[k]) + (model.sign[k] > 0 ? "+" : "-"));
            }
        }
        for (int i = 0; i < 2; i++) {
            for (int t = Math.max(1, from); t < n; t++) {
                if (model.rung[t]) {
                    double move = path.move[i][t];
                    double sign = move < 0.0 ? 1.0 : -1.0;
                    boolean clamped = path.clamped[i][t];
                    if (gain(i, PlanCalmModel.MOVE, t, clamped ? sign : -sign, gain)) {
                        line(i, Math.min(0.0, (clamped ? 1.0 : -1.0) * (PlanCalmModel.RUNG_SPEED - Math.abs(move))), gain, "rung" + t + "xz".charAt(i));
                    }
                }
            }
        }
    }

    private void line(int i, double miss, double[] gain, String name) {
        double sum = miss;
        for (int t = 0; t < gain.length; t++) {
            sum -= gain[t] * path.thrust[i][from + t];
        }
        side[count] = i;
        names[count] = name;
        lines[count] = gain.clone();
        rest[count++] = sum;
    }

    private boolean gain(int i, int kind, int tick, double sign, double[] gain) {
        Arrays.fill(gain, 0.0);
        double along = kind == PlanCalmModel.MOVE ? 0.0 : 1.0;
        double speed = 0.0;
        boolean moves = false;
        int t = tick - 1;
        if (kind == PlanCalmModel.REACH) {
            t = tick;
            speed = 1.0;
        } else if (kind != PlanCalmModel.PLACE) {
            t = tick;
            boolean raw = kind == PlanCalmModel.RAW;
            double g = raw && path.clamped[i][t] ? 0.0 : raw ? model.slows[t] : 1.0;
            if (t >= from && t < to) {
                gain[t - from] = g * sign;
                moves = g != 0.0;
            }
            speed = path.keeps[i][t] ? g : 0.0;
            t--;
        }
        for (; t >= from && model.hit[i][t] == 0; t--) {
            double g = path.clamped[i][t] ? 0.0 : model.slows[t] * ((model.stuck[i][t] ? 0.0 : along) + model.drag[t] * speed);
            if (t < to) {
                gain[t - from] = g * sign;
                moves |= Math.abs(g) > 1.0e-4;
            }
            speed = path.keeps[i][t] ? g : 0.0;
        }
        return moves;
    }

    private void solve() {
        int size = to - from;
        double[][] known = {Arrays.copyOfRange(path.thrust[0], from, to), Arrays.copyOfRange(path.thrust[1], from, to)};
        ConvexMix mix = new ConvexMix(count);
        double own = ConvexGrid.walk(rate, calm, zero, from, to, null);
        if (to < n) {
            own += ConvexGrid.walk(calm[to - 1] - (to - 1 == from ? zero : calm[to - 2]), calm, calm[to - 1], to, Math.min(n, to + 2), null);
        }
        for (int t = from; t < to; t++) {
            own += offs[t] != 0.0 ? FLICK : 0.0;
        }
        mix.add(own, values(known), known, null, null);
        double[] center = new double[count];
        for (int k = 0; k < count; k++) {
            Double was = paid.get(names[k]);
            center[k] = was == null ? 0.0 : was;
        }
        seen = new ArrayList<int[]>();
        double[] turned = new double[size];
        int[] pressed = new int[size];
        double[] cost = new double[1];
        double strain = FIRST;
        double bound = Double.NEGATIVE_INFINITY;
        double lead = trend.lead().score;
        for (int round = 0; round < ROUNDS && !over.getAsBoolean(); round++) {
            long at = System.nanoTime();
            mix.solve(strain, center);
            clock[4] += System.nanoTime() - at;
            double[] prices = round == 0 ? center : mix.prices.clone();
            double[][] slope = slope(prices);
            offers(slope, 0.0, known);
            solved();
            double[][] push = pushes(turned, pressed, cost, slope);
            double[] value = values(push);
            double low = cost[0] + pay(prices, value);
            if (round == 0 || low > bound + 0.1 * (mix.worth - bound)) {
                center = prices;
                bound = low;
                strain *= round == 0 ? 1.0 : GROWS;
            } else {
                strain = Math.max(LEAST_STRAIN, strain * SHRINKS);
            }
            mix.add(cost[0], value, push, turned, pressed);
            if (TOLD && tried <= 6) {
                System.out.printf(Locale.ROOT, "WINDOW %d %d-%d rows %d own %.2f round %d mix %.2f bound %.2f way %.2f miss %.4f%n", tried, from, to, count, own, round, mix.worth, bound, cost[0], most(value));
            }
            if (most(value) < NEAR && cost[0] < own && fresh(pressed)) {
                lay(turned, pressed, center, 0);
            }
            if (trend.lead().score < lead - 0.05 || mix.worth - bound < 0.05 + 0.03 * mix.worth) {
                break;
            }
        }
        mix.solve(strain, center);
        for (int k = 0; k < count; k++) {
            if (mix.prices[k] > 0.0) {
                paid.put(names[k], mix.prices[k]);
            } else {
                paid.remove(names[k]);
            }
        }
        if (trend.lead().score < lead - 0.05) {
            return;
        }
        for (int j : mix.order()) {
            if (mix.sets.get(j) != null && !over.getAsBoolean() && most(mix.values.get(j)) < LATE && fresh(mix.sets.get(j))) {
                lay(mix.yaws.get(j), mix.sets.get(j), center, 1);
            }
        }
        double[][] slope = slope(mix.prices);
        around(slope, mix.middle(size), MIDDLE, 2, lead, own);
        around(slope, known, LEAD, 3, lead, own);
    }

    private void around(double[][] slope, double[][] middle, double[] ladder, int kind, double lead, double own) {
        double[] turned = new double[to - from];
        int[] pressed = new int[to - from];
        double[] cost = new double[1];
        for (int i = 0; i < ladder.length && !over.getAsBoolean() && trend.lead().score >= lead - 0.05; i++) {
            offers(slope, ladder[i], middle);
            solved();
            double[][] push = pushes(turned, pressed, cost, slope);
            if (most(values(push)) < NEAR && cost[0] < own + 1.0 && fresh(pressed)) {
                lay(turned, pressed, new double[count], kind);
            }
        }
    }

    private void lay(double[] turned, int[] pressed, double[] center, int kind) {
        double[] cost = new double[1];
        double[] prices = center.clone();
        for (int k = 0; k < count; k++) {
            prices[k] *= 0.5;
        }
        double[] way = turned.clone();
        int[] sets = pressed.clone();
        double got = land(way, sets, kind);
        double least = Double.POSITIVE_INFINITY;
        for (int turn = 0; turn < PUMPS && got <= 0.0 && got > -PUMPED && -got < 0.9 * least && !over.getAsBoolean(); turn++) {
            least = Math.max(-got, 1.0e-3);
            double[][] all = trend.closest();
            double[][] close = {Arrays.copyOfRange(all[0], from, to), Arrays.copyOfRange(all[1], from, to)};
            double[] value = values(close);
            for (int k = 0; k < count; k++) {
                prices[k] = Math.max(0.0, prices[k] + 0.5 * PUMP_STIFF * Math.max(-0.01, value[k] + 0.001));
            }
            double[][] slope = slope(prices);
            offers(slope, PUMP_STIFF, close);
            solved();
            pushes(way, sets, cost, slope);
            if (!fresh(sets)) {
                break;
            }
            got = land(way, sets, 4);
        }
    }

    private void solved() {
        long at = System.nanoTime();
        grid.solve(rate, fast, to - from, joins, after, endsFast);
        clock[0] += System.nanoTime() - at;
    }

    private double land(double[] turned, int[] pressed, int kind) {
        double[] whole = yaw.clone();
        int[] sets = set.clone();
        double[] flicks = offs.clone();
        double at = zero;
        for (int t = from; t < to; t++) {
            int code = pressed[t - from];
            flicks[t] = code < SETS ? 0.0 : code < 2 * SETS ? FLICK_TURN : -FLICK_TURN;
            sets[t] = code % SETS;
            at += PlanCalm.wrap(turned[t - from] - at);
            whole[t] = at + flicks[t];
        }
        if (to < n) {
            double turns = 360.0 * Math.rint((at - calm[to]) / 360.0);
            for (int t = to; t < n; t++) {
                whole[t] += turns;
            }
        }
        double before = trend.lead().score;
        long began = System.nanoTime();
        double got = trend.lay(whole, sets, flicks, from, to);
        clock[2] += System.nanoTime() - began;
        laid++;
        kinds[kind][0]++;
        kinds[kind][1] += got > 0.0 ? 1 : 0;
        kinds[kind][2] += trend.lead().score < before ? 1 : 0;
        RouteTrend.Result lead = trend.lead();
        if (lead.score < before) {
            gained++;
            if (better != null) {
                better.take(lead.keys, lead.yaws);
            }
        }
        if (TOLD && tried <= 40) {
            System.out.printf(Locale.ROOT, "WINDOW %d %d-%d laid %.4f lead %.2f%n", tried, from, to, got, lead.score);
        }
        return got;
    }

    private double[][] pushes(double[] turned, int[] pressed, double[] cost, double[][] slope) {
        int size = to - from;
        double[][] push = new double[2][size];
        double[] base = new double[2];
        boolean quick = fast;
        cost[0] = grid.cost;
        for (int t = 0; t < size; t++) {
            int code = grid.set[t];
            turned[t] = zero + grid.yaw[t];
            pressed[t] = code;
            model.thrust(from + t, turned[t] + (code < SETS ? 0.0 : code < 2 * SETS ? FLICK_TURN : -FLICK_TURN), code % SETS, quick, base);
            quick = model.sprintsAfter(from + t, code % SETS, quick);
            for (int i = 0; i < 2; i++) {
                push[i][t] = base[i];
                cost[0] -= slope[i][t] * base[i];
            }
        }
        return push;
    }

    private void offers(double[][] slope, double stiff, double[][] center) {
        double[] base = new double[2];
        for (int t = 0; t < to - from; t++) {
            int tick = from + t;
            double goes = heads[tick];
            double x = center[0][t];
            double z = center[1][t];
            double wx = 0.5 * stiff * heft[0][t];
            double wz = 0.5 * stiff * heft[1][t];
            for (int way = 0; way < 4; way++) {
                Arrays.fill(grid.price[t][way], 1.0e8F);
            }
            boolean flicks = FLICK > 0.0 && straight[tick] && tick + 1 < to;
            for (int f = 0; f < 2; f++) {
                for (int k = 0; k < SETS; k++) {
                    model.thrust(tick, 0.0, k, f == 1, base);
                    int g = model.sprintsAfter(tick, k, f == 1) ? 1 : 0;
                    double own = f != g ? DROP : k == PlanCalmModel.STILL && f == 0 && tick > 0 ? 0.05 : 0.0;
                    float[] price = grid.price[t][2 * f + g];
                    byte[] keys = grid.keys[t][2 * f + g];
                    for (int turn = 0; turn < (flicks ? 3 : 1); turn++) {
                        double extra = own + (turn == 0 ? 0.0 : FLICK);
                        for (int y = 0; y < ConvexGrid.YAWS; y++) {
                            double c = cos[y];
                            double s = sin[y];
                            if (turn == 1) {
                                c = flickCos[y];
                                s = flickSin[y];
                            } else if (turn == 2) {
                                int back = (y - (int) (2 * FLICK_TURN) / ConvexGrid.STEP + ConvexGrid.YAWS) % ConvexGrid.YAWS;
                                c = flickCos[back];
                                s = flickSin[back];
                            }
                            double px = base[0] * c - base[1] * s;
                            double pz = base[0] * s + base[1] * c;
                            float cost = (float) (extra + slope[0][t] * px + slope[1][t] * pz + wx * (px - x) * (px - x) + wz * (pz - z) * (pz - z));
                            if (cost < price[y]) {
                                price[y] = cost;
                                keys[y] = (byte) (k + turn * SETS);
                            }
                        }
                    }
                }
            }
            for (int y = 0; !Double.isNaN(goes) && y < ConvexGrid.YAWS; y++) {
                float off = (float) (AWAY * Math.max(0.0, Math.abs(PlanCalm.wrap(zero + y * ConvexGrid.STEP - goes)) - AWAY_FREE));
                for (int way = 0; way < 4; way++) {
                    grid.price[t][way][y] += off;
                }
            }
        }
    }

    private double[][] slope(double[] prices) {
        double[][] slope = new double[2][to - from];
        for (int k = 0; k < count; k++) {
            if (prices[k] > 0.0) {
                double[] into = slope[side[k]];
                for (int t = 0; t < into.length; t++) {
                    into[t] += prices[k] * lines[k][t];
                }
            }
        }
        return slope;
    }

    private double[] values(double[][] push) {
        double[] out = new double[count];
        for (int k = 0; k < count; k++) {
            double[] own = push[side[k]];
            double[] line = lines[k];
            double sum = rest[k];
            for (int t = 0; t < line.length; t++) {
                sum += line[t] * own[t];
            }
            out[k] = sum;
        }
        return out;
    }

    private static double pay(double[] prices, double[] value) {
        double sum = 0.0;
        for (int k = 0; k < prices.length; k++) {
            sum += prices[k] * value[k];
        }
        return sum;
    }

    private static double most(double[] value) {
        double most = 0.0;
        for (double v : value) {
            most = Math.max(most, v);
        }
        return most;
    }

    private boolean fresh(int[] pressed) {
        for (int[] other : seen) {
            if (Arrays.equals(other, pressed)) {
                return false;
            }
        }
        seen.add(pressed.clone());
        return true;
    }
}

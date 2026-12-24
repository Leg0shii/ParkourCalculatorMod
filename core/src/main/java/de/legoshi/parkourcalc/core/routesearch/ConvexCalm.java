package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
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

public final class ConvexCalm {

    private static final double DROP = Double.parseDouble(System.getProperty("pkc.convex.drop", "0.5"));
    private static final double AWAY = Double.parseDouble(System.getProperty("pkc.convex.away", "0.012"));
    private static final double AWAY_FREE = 50.0;
    private static final double[] LADDER = ladder(System.getProperty("pkc.convex.ladder", "10,40,160,640,2560,10240"));
    private static final boolean FREE = Boolean.parseBoolean(System.getProperty("pkc.convex.free", "true"));
    private static final int PASSES = Integer.getInteger("pkc.convex.passes", 40);
    private static final double ENOUGH = 0.05;
    private static final int ROUNDS = Integer.getInteger("pkc.convex.rounds", 30);
    private static final double FIRST = Double.parseDouble(System.getProperty("pkc.convex.first", "500"));
    private static final double GROWS = Double.parseDouble(System.getProperty("pkc.convex.grows", "1.7"));
    private static final double LEAP = Double.parseDouble(System.getProperty("pkc.convex.leap", "0.85"));
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.convex.near", "0.4"));
    private static final boolean WANDER = Boolean.parseBoolean(System.getProperty("pkc.convex.wander", "true"));
    private static final double SHAKE = Double.parseDouble(System.getProperty("pkc.convex.shake", "100"));
    private static final int PUMPS = Integer.getInteger("pkc.convex.pumps", 6);
    private static final double PUMPED = Double.parseDouble(System.getProperty("pkc.convex.pumped", "0.1"));
    private static final double PUMP = Double.parseDouble(System.getProperty("pkc.convex.pump", "0.5"));
    private static final double PUMP_STIFF = Double.parseDouble(System.getProperty("pkc.convex.pumpStiff", "10000"));
    private static final double BASE = Double.parseDouble(System.getProperty("pkc.convex.base", "0.5"));
    private static final double LOW = Double.parseDouble(System.getProperty("pkc.convex.low", "2"));
    private static final double HIGH = Double.parseDouble(System.getProperty("pkc.convex.high", "5"));
    private static final double MUCH = Double.parseDouble(System.getProperty("pkc.convex.much", "1.3"));
    private static final double SHARE = Double.parseDouble(System.getProperty("pkc.convex.share", "0.9"));
    private static final int IDLE = Integer.getInteger("pkc.convex.idle", 1);
    private static final boolean REST = Boolean.parseBoolean(System.getProperty("pkc.convex.rest", "true"));
    private static final double SHRINKS = Double.parseDouble(System.getProperty("pkc.convex.shrinks", "0.8"));
    private static final double LEAST_STRAIN = 50.0;
    private static final double SEES = 1.5;
    private static final double LEAST = 1.0e-3;
    private static final boolean TOLD = Boolean.getBoolean("pkc.convex.trace");

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public double score;
        public String note = "";
    }

    private final PlanCalmModel model;
    private final FastPlayer origin;
    private final int n;
    private final int[] given;
    private final double[][] place;
    private final ConvexGrid grid;
    private final PlanCalmModel.Path path;
    private int count;
    private int[] side;
    private String[] names;
    private double[][] lines;
    private double[] rest;
    private final double[][] heft;
    private final double[] sin = new double[ConvexGrid.YAWS];
    private final double[] cos = new double[ConvexGrid.YAWS];
    private final RouteTrend trend;
    private final BooleanSupplier over;
    private final RouteSmoother.Better better;

    private ConvexCalm(PlanCalmModel model, FastPlayer origin, int[] keys, double[][] place, RouteTrend trend, BooleanSupplier over,
                       RouteSmoother.Better better) {
        this.better = better;
        this.model = model;
        this.origin = origin;
        this.given = keys;
        this.place = place;
        this.trend = trend;
        this.over = over;
        n = keys.length;
        grid = new ConvexGrid(n);
        path = model.new Path();
        heft = new double[2][n];
        for (int y = 0; y < ConvexGrid.YAWS; y++) {
            sin[y] = StrictMath.sin(Angles.rad(origin.yaw + y * ConvexGrid.STEP));
            cos[y] = StrictMath.cos(Angles.rad(origin.yaw + y * ConvexGrid.STEP));
        }
    }

    public static Result calm(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] rect,
                              int[] keys, float[] yaws, long nanos, BooleanSupplier cancelled) {
        final long until = System.nanoTime() + nanos;
        BooleanSupplier over = () -> System.nanoTime() > until || cancelled.getAsBoolean();
        return calm(world, worlds, origin, goal, rect, -1, null, keys, yaws, nanos, System::nanoTime, over, null);
    }

    static Result calm(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] rect, int viaTick, double[] via,
                       int[] keys, float[] yaws, long nanos, LongSupplier clock, BooleanSupplier over, RouteSmoother.Better better) {
        Result best = null;
        Map<String, Double> prices = new HashMap<String, Double>();
        final long began = System.nanoTime();
        int idle = 0;
        final long first = clock.getAsLong();
        final BooleanSupplier stopped = over;
        BooleanSupplier halt = over;
        over = () -> stopped.getAsBoolean() || clock.getAsLong() - first > SHARE * nanos;
        for (int pass = 0; pass < PASSES && idle < IDLE && !over.getAsBoolean(); pass++) {
            RouteTrend trend = new RouteTrend(world, worlds, origin.copy(), goal, rect, over);
            trend.via(viaTick, via);
            trend.start(keys, yaws);
            if (trend.starts() == 0 || !trend.opens(8 * nanos)) {
                return best;
            }
            FastPlayer[] trace = trend.trace();
            PlanCalmModel model = new PlanCalmModel(world, worlds, trace, keys, yaws, rect);
            double[][] place = new double[2][keys.length + 1];
            for (int t = 0; t <= keys.length; t++) {
                place[0][t] = trace[t].posX;
                place[1][t] = trace[t].posZ;
            }
            double before = trend.lead().score;
            ConvexCalm calm = new ConvexCalm(model, origin, keys, place, trend, over, better);
            calm.began = began;
            Result out = calm.run(yaws, pass, prices, idle > 0);
            idle = out.score > before - ENOUGH ? idle + 1 : 0;
            best = out;
            keys = out.keys;
            yaws = out.yaws;
        }
        if (TOLD) {
            System.out.printf(Locale.ROOT, "CONVEX all grids %d of %.1f ms, lays %d of %.1f ms%n", grids, gridNanos / 1e6 / Math.max(1, grids), lays, layNanos / 1e6 / Math.max(1, lays));
            grids = 0;
            lays = 0;
            gridNanos = 0;
            layNanos = 0;
        }
        if (REST && !halt.getAsBoolean()) {
            RouteTrend trend = new RouteTrend(world, worlds, origin.copy(), goal, rect, halt);
            trend.via(viaTick, via);
            trend.start(keys, yaws);
            RouteTrend.Result out = trend.smooth(Math.max(1L, 2 * (nanos - (clock.getAsLong() - first))), 1);
            if (out != null && better != null) {
                better.take(out.keys, out.yaws);
            }
        }
        return best;
    }

    private long began;

    private Result run(float[] yaws, int pass, Map<String, Double> paid, boolean calmly) {
        double[] yaw = new double[n];
        int[] set = new int[n];
        double at = origin.yaw;
        for (int t = 0; t < n; t++) {
            at += PlanCalm.wrap(yaws[t] - at);
            yaw[t] = at;
            set[t] = PlanCalmModel.setOf(given[t]);
        }
        model.forget();
        model.freeze(place);
        model.run(yaw, set, path);
        if (FREE) {
            model.held = new boolean[2][n];
            Arrays.fill(model.held[0], true);
            Arrays.fill(model.held[1], true);
            model.run(yaw, set, path);
            model.held = null;
        }
        weigh();
        lines();
        double[][] known = {path.thrust[0].clone(), path.thrust[1].clone()};
        double[] first = values(known);
        for (int k = 0; k < count; k++) {
            rest[k] -= Math.max(0.0, first[k]);
            first[k] = Math.min(0.0, first[k]);
        }
        ConvexMix mix = new ConvexMix(count);
        mix.add(trend.lead().score, first, known, null, null);
        double[] cost = {0.0};
        double given = trend.lead().score;
        seen = new ArrayList<int[]>();
        double[] center = new double[count];
        asked = center;
        for (int k = 0; k < count; k++) {
            Double was = paid.get(names[k]);
            center[k] = was == null ? 0.0 : was;
        }
        if (pass > 0 && !calmly) {
            around(slope(center), known, yaw, set, cost, seen, "lead", pass);
            if (trend.lead().score < LEAP * given) {
                return result();
            }
        }
        double strain = FIRST;
        double bound = Double.NEGATIVE_INFINITY;
        for (int round = 0; round < ROUNDS && !over.getAsBoolean(); round++) {
            mix.solve(strain, center);
            double[] prices = round == 0 ? center : mix.prices.clone();
            double[][] slope = slope(prices);
            offers(slope, 0.0, known);
            solve();
            double[][] push = pushes(yaw, set, cost, slope);
            double[] value = values(push);
            double low = cost[0] + pay(prices, value);
            if (TOLD) {
                System.out.printf(Locale.ROOT, "CONVEX pass %d round %d strain %.0f mix %.2f low %.2f best %.2f way %.2f miss %.4f at %.0f ms%n", pass, round, strain, mix.worth, low, bound, cost[0], most(value), (System.nanoTime() - began) / 1e6);
            }
            if (round == 0 || low > bound + 0.1 * (mix.worth - bound)) {
                center = prices;
                bound = low;
                asked = center;
                strain *= round == 0 ? 1.0 : GROWS;
            } else {
                strain = Math.max(LEAST_STRAIN, strain * SHRINKS);
            }
            mix.add(cost[0], value, push, yaw, set);
            if (most(value) < NEAR && fresh(seen, set)) {
                lay(yaw, set, "atom", most(value), pass);
            }
            if (!calmly && trend.lead().score < LEAP * given || mix.worth - bound < 0.05 + 0.03 * mix.worth) {
                break;
            }
        }
        mix.solve(strain, center);
        paid.clear();
        for (int k = 0; k < count; k++) {
            if (mix.prices[k] > 0.0) {
                paid.put(names[k], mix.prices[k]);
            }
        }
        if (!calmly && trend.lead().score < LEAP * given) {
            return result();
        }
        for (int j : mix.order()) {
            if (mix.sets.get(j) != null && !over.getAsBoolean() && fresh(seen, mix.sets.get(j))) {
                lay(mix.yaws.get(j), mix.sets.get(j), "late", mix.share(j), pass);
            }
        }
        around(slope(mix.prices), mix.middle(n), yaw, set, cost, seen, "near", pass);
        if (calmly || pass == 0) {
            around(slope(mix.prices), known, yaw, set, cost, seen, "lead", pass);
        }
        if (WANDER && !(trend.lead().score < LEAP * given)) {
            wander(slope(mix.prices), mix.middle(n), yaw, set, cost, seen, pass);
        }
        return result();
    }

    static long gridNanos;
    static long layNanos;
    static int grids;
    static int lays;

    private void solve() {
        long at = System.nanoTime();
        grid.solve(origin.turnRate, model.sprintsAtStart);
        gridNanos += System.nanoTime() - at;
        grids++;
    }

    private void wander(double[][] slope, double[][] middle, double[] yaw, int[] set, double[] cost, List<int[]> seen, int pass) {
        Random random = new Random(31L * pass + 7L);
        double[][] known = held(trend.lead());
        double[][] center = new double[2][n];
        double[][] pull = new double[2][n];
        double given = trend.lead().score;
        while (!over.getAsBoolean()) {
            double share = random.nextInt(3) == 0 ? 0.0 : random.nextDouble();
            double much = MUCH * random.nextDouble();
            double shaken = random.nextInt(4) == 0 ? 0.0 : SHAKE * Math.pow(10.0, -1.5 * random.nextDouble());
            double stiff = Math.pow(10.0, LOW + (HIGH - LOW) * random.nextDouble());
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    center[i][t] = (1.0 - share) * known[i][t] + share * middle[i][t];
                    pull[i][t] = much * slope[i][t] + (shaken == 0.0 ? 0.0 : shaken * random.nextGaussian());
                }
            }
            offers(pull, stiff, center);
            solve();
            pushes(yaw, set, cost, pull);
            if (!fresh(seen, set)) {
                continue;
            }
            double before = trend.lead().score;
            lay(yaw, set, "wander", stiff, pass);
            if (trend.lead().score < before) {
                known = held(trend.lead());
            }
            if (trend.lead().score < LEAP * given) {
                return;
            }
        }
    }

    private double[][] held(RouteTrend.Result from) {
        double[][] push = new double[2][n];
        double[] base = new double[2];
        boolean quick = model.sprintsAtStart;
        for (int t = 0; t < n; t++) {
            int set = PlanCalmModel.setOf(from.keys[t]);
            model.thrust(t, from.yaws[t], set, quick, base);
            quick = model.sprintsAfter(t, set, quick);
            push[0][t] = base[0];
            push[1][t] = base[1];
        }
        return push;
    }

    private void around(double[][] slope, double[][] middle, double[] yaw, int[] set, double[] cost, List<int[]> seen, String from, int pass) {
        for (double stiff : LADDER) {
            if (over.getAsBoolean()) {
                return;
            }
            offers(slope, stiff, middle);
            solve();
            pushes(yaw, set, cost, slope);
            if (fresh(seen, set)) {
                lay(yaw, set, from, stiff, pass);
            }
        }
    }

    private Result result() {
        RouteTrend.Result lead = trend.lead();
        Result out = new Result();
        out.keys = lead.keys;
        out.yaws = lead.yaws;
        out.score = lead.score;
        return out;
    }

    private void lay(double[] yaw, int[] set, String from, double share, int pass) {
        double[] cost = new double[1];
        double[] prices = asked.clone();
        double laid = land(yaw, set, from, share, pass);
        for (int k = 0; k < count; k++) {
            prices[k] *= BASE;
        }
        double least = Double.POSITIVE_INFINITY;
        for (int turn = 0; turn < PUMPS && laid <= 0.0 && laid > -PUMPED && -laid < 0.9 * least && !over.getAsBoolean(); turn++) {
            least = Math.max(-laid, 1.0e-3);
            double[][] close = trend.closest();
            double[] value = values(close);
            for (int k = 0; k < count; k++) {
                prices[k] = Math.max(0.0, prices[k] + PUMP * PUMP_STIFF * Math.max(-0.01, value[k] + 0.001));
            }
            double[][] slope = slope(prices);
            offers(slope, PUMP_STIFF, close);
            solve();
            pushes(yaw, set, cost, slope);
            if (!fresh(seen, set)) {
                break;
            }
            laid = land(yaw, set, "pump", turn, pass);
        }
    }

    private double[] asked;
    private List<int[]> seen;

    private double land(double[] yaw, int[] set, String from, double share, int pass) {
        double before = trend.lead().score;
        long at = System.nanoTime();
        double laid = trend.lay(yaw, set);
        layNanos += System.nanoTime() - at;
        lays++;
        RouteTrend.Result lead = trend.lead();
        if (lead.score < before && better != null) {
            better.take(lead.keys, lead.yaws);
        }
        if (TOLD) {
            System.out.printf(Locale.ROOT, "CONVEX pass %d %s %.3f laid %.4f lead %.2f at %.0f ms%n", pass, from, share, laid, lead.score, (System.nanoTime() - began) / 1e6);
        }
        return laid;
    }

    private double[][] pushes(double[] yaw, int[] set, double[] cost, double[][] slope) {
        double[][] push = new double[2][n];
        double[] base = new double[2];
        boolean quick = model.sprintsAtStart;
        cost[0] = grid.cost;
        for (int t = 0; t < n; t++) {
            yaw[t] = origin.yaw + grid.yaw[t];
            set[t] = grid.set[t];
            model.thrust(t, yaw[t], set[t], quick, base);
            quick = model.sprintsAfter(t, set[t], quick);
            for (int i = 0; i < 2; i++) {
                push[i][t] = base[i];
                cost[0] -= slope[i][t] * base[i];
            }
        }
        return push;
    }

    private double[][] slope(double[] prices) {
        double[][] slope = new double[2][n];
        for (int k = 0; k < count; k++) {
            if (prices[k] > 0.0) {
                double[] into = slope[side[k]];
                for (int t = 0; t < n; t++) {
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
            double sum = rest[k];
            for (int t = 0; t < n; t++) {
                sum += lines[k][t] * own[t];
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

    private void lines() {
        int most = model.count + 4 * n;
        side = new int[most];
        names = new String[most];
        lines = new double[most][];
        rest = new double[most];
        count = 0;
        double[] gain = new double[n];
        for (int k = 0; k < model.count; k++) {
            if (path.miss[k] >= -SEES) {
                gain(k, gain);
                line(model.axis[k], path.miss[k], gain, "k" + model.kind[k] + "t" + model.tick[k] + "xz".charAt(model.axis[k]) + (model.sign[k] > 0 ? "+" : "-"));
            }
        }
        for (int i = 0; i < 2; i++) {
            for (int t = 1; t < n; t++) {
                double move = path.move[i][t];
                if (model.rung[t]) {
                    double sign = move < 0.0 ? 1.0 : -1.0;
                    gain(i, PlanCalmModel.MOVE, t, path.clamped[i][t] ? sign : -sign, gain);
                    line(i, (path.clamped[i][t] ? 1.0 : -1.0) * (PlanCalmModel.RUNG_SPEED - Math.abs(move)), gain, "rung" + t + "xz".charAt(i));
                }
                if (!path.keeps[i][t] && model.hit[i][t - 1] == 0) {
                    double speed = model.drag[t - 1] * (path.place[i][t] - path.place[i][t - 1]);
                    for (int sign = -1; sign <= 1; sign += 2) {
                        gain(i, PlanCalmModel.MOVE, t - 1, sign * model.drag[t - 1] * model.slows[t - 1], gain);
                        line(i, sign * speed - model.inertia, gain, "rest" + t + "xz".charAt(i));
                    }
                }
            }
        }
    }

    private void line(int i, double miss, double[] gain, String name) {
        double sum = miss;
        double size = 0.0;
        for (int t = 0; t < n; t++) {
            sum -= gain[t] * path.thrust[i][t];
            size += Math.abs(gain[t]);
        }
        if (size > 0.0) {
            side[count] = i;
            names[count] = name;
            lines[count] = gain.clone();
            rest[count++] = sum;
        }
    }

    private String misses() {
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < model.count; k++) {
            if (path.miss[k] > 1.0e-3) {
                out.append(String.format(Locale.ROOT, " k%d t%d a%d %+.0f %.4f", model.kind[k], model.tick[k], model.axis[k], model.sign[k], path.miss[k]));
            }
        }
        return out.toString();
    }

    private static double[] ladder(String text) {
        String[] parts = text.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = Double.parseDouble(parts[i]);
        }
        return out;
    }

    private static boolean fresh(List<int[]> seen, int[] set) {
        for (int[] other : seen) {
            if (Arrays.equals(other, set)) {
                return false;
            }
        }
        seen.add(set.clone());
        return true;
    }

    private void weigh() {
        double[] gain = new double[n];
        for (int i = 0; i < 2; i++) {
            Arrays.fill(heft[i], LEAST);
        }
        for (int k = 0; k < model.count; k++) {
            if (path.miss[k] < -SEES) {
                continue;
            }
            gain(k, gain);
            double[] most = heft[model.axis[k]];
            for (int t = 0; t < n; t++) {
                most[t] = Math.max(most[t], gain[t] * gain[t]);
            }
        }
    }

    private void gain(int k, double[] gain) {
        gain(model.axis[k], model.kind[k], model.tick[k], model.sign[k], gain);
    }

    private void gain(int i, int kind, int tick, double sign, double[] gain) {
        Arrays.fill(gain, 0.0);
        double along = kind == PlanCalmModel.MOVE ? 0.0 : 1.0;
        double speed = 0.0;
        int t = tick - 1;
        if (kind == PlanCalmModel.REACH) {
            t = tick;
            speed = 1.0;
        } else if (kind != PlanCalmModel.PLACE) {
            t = tick;
            boolean raw = kind == PlanCalmModel.RAW;
            double g = raw && path.clamped[i][t] ? 0.0 : raw ? model.slows[t] : 1.0;
            gain[t] = g * sign;
            speed = path.keeps[i][t] ? g : 0.0;
            t--;
        }
        for (; t >= 0 && model.hit[i][t] == 0; t--) {
            double g = path.clamped[i][t] ? 0.0 : model.slows[t] * ((model.stuck[i][t] ? 0.0 : along) + model.drag[t] * speed);
            gain[t] = g * sign;
            speed = path.keeps[i][t] ? g : 0.0;
        }
    }

    private void offers(double[][] slope, double stiff, double[][] center) {
        double[] base = new double[2];
        for (int t = 0; t < n; t++) {
            double goes = RouteStyle.heading(place, t);
            double x = center[0][t];
            double z = center[1][t];
            double sx = slope[0][t];
            double sz = slope[1][t];
            double wx = 0.5 * stiff * heft[0][t];
            double wz = 0.5 * stiff * heft[1][t];
            for (int way = 0; way < 4; way++) {
                Arrays.fill(grid.price[t][way], 1.0e8F);
            }
            for (int f = 0; f < 2; f++) {
                for (int k = 0; k < PlanCalmModel.SETS.length; k++) {
                    model.thrust(t, 0.0, k, f == 1, base);
                    int g = model.sprintsAfter(t, k, f == 1) ? 1 : 0;
                    double own = f != g || k == PlanCalmModel.STILL && f == 0 && t > 0 ? f != g ? DROP : 0.05 : 0.0;
                    float[] price = grid.price[t][2 * f + g];
                    byte[] keys = grid.keys[t][2 * f + g];
                    for (int y = 0; y < ConvexGrid.YAWS; y++) {
                        double px = base[0] * cos[y] - base[1] * sin[y] - x;
                        double pz = base[0] * sin[y] + base[1] * cos[y] - z;
                        float cost = (float) (own + sx * (px + x) + sz * (pz + z) + wx * px * px + wz * pz * pz);
                        if (cost < price[y]) {
                            price[y] = cost;
                            keys[y] = (byte) k;
                        }
                    }
                }
            }
            if (Double.isNaN(goes)) {
                continue;
            }
            for (int y = 0; y < ConvexGrid.YAWS; y++) {
                double off = Math.max(0.0, Math.abs(PlanCalm.wrap(origin.yaw + y * ConvexGrid.STEP - goes)) - AWAY_FREE);
                for (int way = 0; way < 4; way++) {
                    grid.price[t][way][y] += (float) (AWAY * off);
                }
            }
        }
    }
}

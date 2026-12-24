package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.HeadingBand;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public final class RouteShapes implements RouteSmoother {

    private static final double CLOSE = 1.0e-3;
    private static final double RAD = Math.PI / 180.0;
    private static final double ROW_PRICE = 3.0e4;
    private static final double SHAPE_PRICE = 30.0;
    private static final double BAND_PRICE = 1.0 / 45.0;
    private static final double FAR_OFF = Double.parseDouble(System.getProperty("pkc.shapes.far", "0.06"));
    private static final double[] SET_PRICE = {0.0, 0.01, 0.01, 0.03, 0.03, 0.06, 0.06, 0.06, 0.05};
    private static final double KEYS_WORTH = 0.15;
    private static final int LANDS = 8;

    private Task task;
    private Better better;
    private int n;
    private int[] routeKeys;
    private float[] routeYaws;
    private FastPlayer[] trace;
    private PlanCalmModel model;
    private PlanCalmModel.Path path;
    private double[][] place;
    private double from;
    private double[] low;
    private double[] high;
    private ShapePlan plan;
    private ShapeFit quick;
    private double[] line;
    private double[] pull;
    private boolean[] fast;
    private double[][] want;
    private double[][] off;
    private double[][] given;
    private double bestWorth;
    private int[] bestKeys;
    private float[] bestYaws;
    public final StringBuilder note = new StringBuilder();
    public long layTime;
    public long fitTime;
    public long buildTime;
    public long turnsDone;
    public long rowsDone;
    public long varsDone;
    public int laid;
    public int solved;
    public int landed;
    private static final boolean TRACED = Boolean.getBoolean("pkc.shapes.trace");

    private static final class Draft {
        double[] yaw;
        double[] flick;
        int[] set;
        List<Span> spans = new ArrayList<Span>();
        double miss;
        double off;
        double cost;
        double rate;
        double merit;
        double[][] thrust;
        double[][] grad;
        boolean[] fast;

        double[] seen() {
            double[] out = yaw.clone();
            for (int t = 0; t < out.length; t++) {
                out[t] += flick[t];
            }
            return out;
        }

        Draft copy() {
            Draft out = new Draft();
            out.yaw = yaw.clone();
            out.flick = flick.clone();
            out.set = set.clone();
            out.spans = spans;
            out.miss = miss;
            out.off = off;
            out.cost = cost;
            out.rate = rate;
            out.merit = merit;
            out.thrust = thrust;
            out.grad = grad;
            out.fast = fast;
            return out;
        }
    }

    @Override
    public void smooth(Task task, Better better) {
        this.task = task;
        this.better = better;
        routeKeys = task.keys();
        routeYaws = task.yaws();
        if (ROUNDS_LONG > 0 && RouteChainCalm.covers(task.ticks())) {
            for (int round = 0; round < ROUNDS_LONG && !task.over(); round++) {
                chain(CHAIN_FIRST / ROUNDS_LONG);
                trend(TREND_LONG / ROUNDS_LONG);
            }
        } else {
            chain(CHAIN_FIRST);
            if (SEED_FIRST) {
                seeded();
            }
            trend(task.ticks() > WHOLE ? TREND_LONG : TREND_SHORT);
            chain(CHAIN_LAST);
        }
        if (KIN) {
            kin();
            return;
        }
        if (!SEED_FIRST) {
            seeded();
        }
        if (!open()) {
            return;
        }
        Random random = new Random(Long.getLong("pkc.shapes.seed", 7L));
        int run = 0;
        for (; !task.over(); run++) {
            if (TRACED) {
                note.append("\nRUN ").append(run);
            }
            run(run, random);
        }
        if (TRACED && work != null) {
            model.run(work.seen(), work.set, path);
            for (int k = 0; k < model.count; k++) {
                if (path.miss[k] > 5.0e-5) {
                    note.append(String.format(Locale.ROOT, "%nLEFT kind %d tick %d axis %d sign %.0f limit %.4f miss %.6f", model.kind[k], model.tick[k], model.axis[k], model.sign[k], model.limit[k], path.miss[k]));
                }
            }
            System.out.println(note.append(String.format(Locale.ROOT, "%nruns %d laid %d %d ms solved %d %d ms landed %d best %.2f chained %d/%d freed %d/%d build %d ms its %.1f rows %.0f vars %.0f", run, laid, layTime / 1000000L, solved, fitTime / 1000000L, landed, bestWorth, chainedWell, chained, freedWell, freed, buildTime / 1000000L, turnsDone / (double) solved, rowsDone / (double) solved, varsDone / (double) solved)));
        }
    }

    private static final double CHAIN_FIRST = Double.parseDouble(System.getProperty("pkc.shapes.chainFirst", "0.5"));
    private static final double CHAIN_LAST = Double.parseDouble(System.getProperty("pkc.shapes.chainLast", "0"));
    private static final double CHAIN_ROUGH = Double.parseDouble(System.getProperty("pkc.shapes.chainRough", "0"));

    private int chains;
    private static final boolean CHAIN_JUDGED = Boolean.getBoolean("pkc.shapes.chainJudged");
    private static final int CHAIN_SIZES = Integer.getInteger("pkc.shapes.chainSize", 40);

    private void chain(double share) {
        if (share <= 0.0 || !RouteChainCalm.covers(task.ticks())) {
            return;
        }
        RouteChainCalm.Config config = new RouteChainCalm.Config();
        config.judged = RouteStyle.ON && CHAIN_JUDGED;
        config.clock = task::spentNanos;
        config.nanos = (long) (share * task.coreNanos);
        config.quietNanos = config.nanos;
        if (CHAIN_ROUGH > 0.0) {
            config.rough = CHAIN_ROUGH;
        }
        config.firstNanos = Long.getLong("pkc.shapes.chainMs", 250L) * 1_000_000L;
        if (CHAIN_SIZES > 0) {
            config.sizes = new int[]{CHAIN_SIZES};
        }
        config.seed = 77L * chains++;
        config.cancelled = task::over;
        PlanCalm.Result out = new RouteChainCalm(task, config).calm(routeKeys, routeYaws);
        if (!out.found || !task.lands(out.keys, out.yaws)) {
            return;
        }
        double before = task.worth(routeKeys, routeYaws);
        double after = task.worth(out.keys, out.yaws);
        note.append(String.format(Locale.ROOT, " | chain %.2f to %.2f at %.2f", before, after, task.spentNanos() / 1.0e9));
        if (after < before) {
            better.take(out.keys, out.yaws);
            routeKeys = out.keys;
            routeYaws = out.yaws;
        }
    }

    private static final int ROUNDS_LONG = Integer.getInteger("pkc.shapes.rounds", 2);

    private void trend(double share) {
        if (share <= 0.0) {
            return;
        }
        RouteTrend trend = new RouteTrend(task.world, task.worlds, task.origin(), task.goal, task.rect, task::over);
        trend.clock = task::spentNanos;
        trend.via(task.viaTick, task.via);
        trend.start(routeKeys, routeYaws);
        RouteTrend.Result out = trend.smooth((long) (share * task.coreNanos), 1);
        if (out == null || !task.lands(out.keys, out.yaws)) {
            return;
        }
        if (task.worth(out.keys, out.yaws) < task.worth(routeKeys, routeYaws)) {
            better.take(out.keys, out.yaws);
            routeKeys = out.keys;
            routeYaws = out.yaws;
        }
    }

    private static final boolean KIN = Boolean.getBoolean("pkc.shapes.kin");

    private String signature(FastPlayer[] p, int[] keys) {
        StringBuilder out = new StringBuilder();
        for (int t = 1; t < p.length; t++) {
            out.append(p[t].onGround ? 'g' : p[t].collidedHorizontally ? 'w' : '.').append(Math.round(p[t].posY * 20.0) % 64).append(' ');
        }
        return out.toString();
    }

    private void kin() {
        n = task.ticks();
        from = task.origin().yaw;
        long begun = System.nanoTime();
        Random random = new Random(5L);
        java.util.LinkedHashMap<String, Object[]> found = new java.util.LinkedHashMap<String, Object[]>();
        List<Object[]> pool = new ArrayList<Object[]>();
        FastPlayer[] first = play(routeKeys, routeYaws);
        Object[] own = {routeKeys, routeYaws};
        found.put(signature(first, routeKeys), own);
        pool.add(own);
        int lands = 0;
        int plays = 0;
        while (System.nanoTime() - begun < 400_000_000L) {
            Object[] now = pool.get(random.nextInt(pool.size()));
            int[] keys = ((int[]) now[0]).clone();
            float[] yaws = ((float[]) now[1]).clone();
            int moves = 1 + random.nextInt(3);
            for (int m = 0; m < moves; m++) {
                int at = random.nextInt(n);
                int until = Math.min(n, at + 1 + random.nextInt(8));
                double pick = random.nextDouble();
                if (pick < 0.7) {
                    float by = (float) (random.nextGaussian() * Math.pow(10.0, 2.0 * random.nextDouble()));
                    for (int t = at; t < until; t++) {
                        yaws[t] += by;
                    }
                } else if (pick < 0.85) {
                    for (int t = at; t < until; t++) {
                        keys[t] ^= 32;
                    }
                } else {
                    int s = PlanCalmModel.SETS[random.nextInt(PlanCalmModel.SETS.length)];
                    for (int t = at; t < until; t++) {
                        keys[t] = keys[t] & ~PlanCalmModel.MOVES | s;
                    }
                }
            }
            plays++;
            FastPlayer[] p = play(keys, yaws);
            if (!task.goal.reached(p[n]) || !task.lands(keys, yaws)) {
                continue;
            }
            lands++;
            String name = signature(p, keys);
            if (!found.containsKey(name)) {
                Object[] next = {keys, yaws};
                found.put(name, next);
                pool.add(next);
            }
        }
        System.out.println("KIN plays " + plays + " lands " + lands + " kinds " + found.size());
        int i = 0;
        for (java.util.Map.Entry<String, Object[]> e : found.entrySet()) {
            if (i++ >= 24) {
                break;
            }
            int[] keys = (int[]) e.getValue()[0];
            float[] yaws = (float[]) e.getValue()[1];
            PlanCalm.Config config = new PlanCalm.Config();
            config.threads = 1;
            config.nanos = 500_000_000L;
            PlanCalm.Result out = PlanCalm.solve(task.world, task.worlds, task.origin(), keys, yaws, task.goal, task.rect, config);
            System.out.println(String.format(Locale.ROOT, "KIN %d %s rate %.0f style %.2f", i, out.found, out.cost, out.found ? task.worth(out.keys, out.yaws) : -1.0));
        }
    }

    private static final boolean SEED_FIRST = Boolean.getBoolean("pkc.shapes.seedFirst");

    private void seeded() {
        double share = task.ticks() > WHOLE ? SEED_LONG : SEED_SHORT;
        if (share <= 0.0) {
            return;
        }
        PlanCalm.Config config = new PlanCalm.Config();
        config.threads = 1;
        config.judged = RouteStyle.ON;
        config.clock = task::spentNanos;
        config.nanos = (long) (share * task.coreNanos);
        config.viaTick = task.viaTick;
        config.via = task.via;
        config.cancelled = task::over;
        PlanCalm.Result out = PlanCalm.solve(task.world, task.worlds, task.origin(), routeKeys, routeYaws, task.goal, task.rect, config);
        if (!out.found || !task.lands(out.keys, out.yaws)) {
            return;
        }
        if (task.worth(out.keys, out.yaws) < task.worth(routeKeys, routeYaws)) {
            better.take(out.keys, out.yaws);
            routeKeys = out.keys;
            routeYaws = out.yaws;
        }
    }

    private static final double SEED_LONG = Double.parseDouble(System.getProperty("pkc.shapes.seedLong", "0"));
    private static final double SEED_SHORT = Double.parseDouble(System.getProperty("pkc.shapes.seedShort", "0.8"));
    private static final double TREND_LONG = Double.parseDouble(System.getProperty("pkc.shapes.trendLong", "0.48"));
    private static final double TREND_SHORT = Double.parseDouble(System.getProperty("pkc.shapes.trendShort", "0.19"));

    private boolean open() {
        n = task.ticks();
        from = task.origin().yaw;
        trace = play(routeKeys, routeYaws);
        if (!task.goal.reached(trace[n])) {
            note.append("route misses");
            return false;
        }
        model = new PlanCalmModel(task.world, task.worlds, trace, routeKeys, routeYaws, task.rect);
        model.viaTick = task.viaTick;
        model.via = task.via;
        if (!model.gap.isEmpty()) {
            note.append("not covered: ").append(model.gap);
            return false;
        }
        place = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        path = model.new Path();
        plan = new ShapePlan(n);
        quick = new ShapeFit(n);
        line = new double[n];
        lean = new int[n];
        seenAt = new int[n];
        sine = new float[ShapePlan.BINS];
        cosine = new float[ShapePlan.BINS];
        Arrays.fill(lean, -1);
        pull = new double[n];
        fast = new boolean[n + 1];
        want = new double[2][n];
        off = new double[2][n];
        given = new double[2][n];
        bestWorth = task.worth(routeKeys, routeYaws);
        band();
        double[] yaw = doubles(routeYaws);
        int[] set = sets(routeKeys);
        baseYaw = yaw;
        baseSet = set;
        basePlayed = trace;
        frame();
        model.run(yaw, set, path);
        for (int i = 0; i < 2; i++) {
            System.arraycopy(path.thrust[i], 0, given[i], 0, n);
        }
        String look = System.getProperty("pkc.shapes.look");
        if (look != null) {
            try {
                List<String> l = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(look, System.getProperty("pkc.shapes.case") + ".calm"));
                int[] k2 = new int[n];
                float[] y2 = new float[n];
                for (int t = 0; t < n; t++) {
                    String[] p = l.get(t).split(" ");
                    k2[t] = Integer.parseInt(p[0]);
                    y2[t] = Float.parseFloat(p[1]);
                }
                FastPlayer[] b = play(k2, y2);
                model.run(doubles(y2), sets(k2), path);
                note.append(String.format(Locale.ROOT, "%nLOOK missed %.5f worth %.2f", path.missed, task.worth(k2, y2)));
                for (int t = 0; t <= n; t++) {
                    note.append(String.format(Locale.ROOT, "%n  t%d raw %.3f %.3f %.3f %b  calm %.3f %.3f %.3f %b model %.3f %.3f keys %d %d", t, trace[t].posX, trace[t].posY, trace[t].posZ, trace[t].onGround, b[t].posX, b[t].posY, b[t].posZ, b[t].onGround, path.place[0][t], path.place[1][t], t < n ? routeKeys[t] : 0, t < n ? k2[t] : 0));
                }
                for (int k = 0; k < model.count; k++) {
                    if (path.miss[k] > 5.0e-5) {
                        note.append(String.format(Locale.ROOT, "%n  row kind %d tick %d axis %d sign %.0f limit %.4f miss %.6f", model.kind[k], model.tick[k], model.axis[k], model.sign[k], model.limit[k], path.miss[k]));
                    }
                }
            } catch (java.io.IOException e) {
                note.append(e);
            }
            System.out.println(note);
            return false;
        }
        note.append(String.format(Locale.ROOT, "rows %d miss %.6f from %.2f", model.count, path.missed, bestWorth));
        return true;
    }

    private void band() {
        double[] heading = new double[n];
        HeadingBand band = HeadingBand.of(RouteTrend.path(place), heading);
        low = new double[n];
        high = new double[n];
        for (int t = 0; t < n; t++) {
            low[t] = band.lo(t);
            high[t] = band.hi(t);
        }
    }

    private Draft raw() {
        Draft out = new Draft();
        out.yaw = new double[n];
        double before = from;
        for (int t = 0; t < n; t++) {
            before += PlanCalm.wrap(routeYaws[t] - before);
            out.yaw[t] = before;
        }
        out.flick = new double[n];
        out.set = sets(routeKeys);
        out.spans = signed(out.yaw);
        price = ROW_PRICE;
        fit(out, 0);
        return out;
    }

    private List<Span> signed(double[] yaw) {
        List<Span> out = new ArrayList<Span>();
        double before = from;
        int first = -1;
        int way = 0;
        double most = 0.0;
        int peak = 0;
        for (int t = 0; t <= n; t++) {
            double d = t == n ? 0.0 : yaw[t] - before;
            before = t == n ? before : yaw[t];
            int sign = Math.abs(d) < 1.0e-6 ? 0 : d > 0.0 ? 1 : -1;
            if (sign != way) {
                if (way != 0) {
                    out.add(new Span(first, t, way, peak));
                }
                first = t;
                way = sign;
                most = 0.0;
            }
            if (Math.abs(d) > most) {
                most = Math.abs(d);
                peak = t;
            }
        }
        return out;
    }

    private Draft kept;
    private int wa;
    private int wb;
    private double base;
    private int[] seenAt;

    private void window(int run, Random random) {
        wa = 0;
        wb = n;
        if (n > WHOLE && run >= WHOLE_RUNS) {
            double[] rough = new double[n + 1];
            double before = from;
            double last = 0.0;
            for (int t = 0; t < n; t++) {
                double d = work.yaw[t] - before;
                rough[t + 1] = rough[t] + (0.02 + ShapePlan.cost(d) + ShapePlan.change(d - last)) / (1.0 + seenAt[t]);
                before = work.yaw[t];
                last = d;
            }
            double[] more = new double[n + 1];
            model.run(work.seen(), work.set, path);
            for (int k = 0; k < model.count; k++) {
                double miss = heavy(k) * path.miss[k];
                if (miss > SOFT_CLOSE * 0.1) {
                    int until = Math.min(n, model.tick[k] + 1);
                    int first = Math.max(0, until - 30);
                    for (int t = first; t < until; t++) {
                        more[t + 1] += MISS_PULL * Math.min(1.0, miss) / (until - first) / (1.0 + seenAt[t]);
                    }
                }
            }
            double sum0 = 0.0;
            for (int t = 0; t < n; t++) {
                sum0 += more[t + 1];
                rough[t + 1] += sum0;
            }
            double most = -1.0;
            for (int pick = 0; pick < 6; pick++) {
                int length = WINDOW - 8 + random.nextInt(17);
                int first = Math.max(0, Math.min(n - length, random.nextInt(n) - length / 2));
                double sum = rough[first + length] - rough[first];
                if (sum > most) {
                    most = sum;
                    wa = first;
                    wb = first + length;
                }
            }
            wa = wa == 0 ? 0 : rests(wa);
            wb = wb == n ? n : rests(wb);
            for (int t = wa; t < wb; t++) {
                seenAt[t]++;
            }
        }
        List<Span> out = new ArrayList<Span>();
        for (Span span : work.spans) {
            int[] cuts = {span.from, Math.max(span.from, Math.min(span.until, wa)), Math.max(span.from, Math.min(span.until, wb)), span.until};
            for (int i = 0; i < 3; i++) {
                if (cuts[i + 1] > cuts[i]) {
                    out.add(new Span(cuts[i], cuts[i + 1], span.sign, span.peak));
                }
            }
        }
        work.spans = out;
        base = wa == 0 ? from : work.yaw[wa - 1];
        for (int y = 0; y < ShapePlan.BINS; y++) {
            sine[y] = (float) Math.sin((base + y * ShapePlan.BIN) * RAD);
            cosine[y] = (float) Math.cos((base + y * ShapePlan.BIN) * RAD);
        }
        owed = null;
        fa = Math.max(0, wa - EARLIER);
        fb = Math.min(n, wb + LATER);
    }

    private static final int EARLIER = Integer.getInteger("pkc.shapes.earlier", 10);
    private static final int LATER = Integer.getInteger("pkc.shapes.laterTicks", 40);
    private int fa;
    private int fb;

    private static final double MISS_PULL = Double.parseDouble(System.getProperty("pkc.shapes.missPull", "200"));
    private Draft work;

    private int rests(int t) {
        int best = t;
        double least = 1.0e9;
        for (int i = Math.max(1, t - 5); i <= Math.min(n - 1, t + 5); i++) {
            double turn = Math.abs(work.yaw[i] - work.yaw[i - 1]) + 0.01 * Math.abs(i - t);
            if (turn < least) {
                least = turn;
                best = i;
            }
        }
        return best;
    }

    private static final int WINDOW = Integer.getInteger("pkc.shapes.window", 24);
    private static final int WHOLE_RUNS = Integer.getInteger("pkc.shapes.wholeRuns", 0);
    private static final double WHOLE_SHARE = Double.parseDouble(System.getProperty("pkc.shapes.wholeShare", "0.6"));
    private static final double LONG_PRICE = Double.parseDouble(System.getProperty("pkc.shapes.longPrice", "300"));
    private static final double LONG_HARD = Double.parseDouble(System.getProperty("pkc.shapes.longHard", "30"));
    private static final int FIRST_FITS = Integer.getInteger("pkc.shapes.firstFits", 10);
    private static final double BORROW = Double.parseDouble(System.getProperty("pkc.shapes.borrow", "0.4"));
    private void close() {
        int a = wa;
        int b = wb;
        wa = 0;
        wb = n;
        base = from;
        fa = 0;
        fb = n;
        Draft last = work.copy();
        price = 3.0e3;
        fit(last, 4);
        price = ROW_PRICE;
        fit(last, 6);
        if (TRACED) {
            note.append(String.format(Locale.ROOT, "%n   CLOSE miss %.5f off %.5f rate %.2f from miss %.5f off %.5f rate %.2f", last.miss, last.off, last.rate, work.miss, work.off, work.rate));
        }
        if (last.rate + ROW_PRICE * last.off < work.rate + ROW_PRICE * work.off) {
            work = last;
        }
        if (last.miss < SOFT_CLOSE && last.rate < kept.rate - 0.01) {
            Draft down = last.copy();
            if (land(down)) {
                kept = down;
                work = down.copy();
                owed = null;
            }
        }
        wa = a;
        wb = b;
        base = wa == 0 ? from : work.yaw[wa - 1];
    }

    private static final double CLOSE_AT = Double.parseDouble(System.getProperty("pkc.shapes.closeAt", "0.03"));
    private static final boolean SAFE_SIDE = Boolean.parseBoolean(System.getProperty("pkc.shapes.safe", "true"));
    private int chained;
    private int chainedWell;
    private static final int CHAIN = Integer.getInteger("pkc.shapes.chain", 0);
    private static final double CHAIN_SHARE = Double.parseDouble(System.getProperty("pkc.shapes.chainShare", "0.7"));
    private static final double CHAIN_FROM = 0.002;
    private static final double CHAIN_MOST = 1.0;
    private static final int WHOLE = Integer.getInteger("pkc.shapes.whole", 56);

    private void run(int run, Random random) {
        kept = kept == null ? raw() : kept;
        work = work == null || n <= WHOLE || SAFE_SIDE ? kept : work;
        window(run, random);
        if (n <= WHOLE && random.nextDouble() < WAYS && way(run, random)) {
            work = kept;
        } else if (n <= WHOLE && WAYS > 0.0) {
            work = promising != null ? promising : kept;
            promising = null;
        }
        Draft now = work.copy();
        Draft least = now;
        boolean wide = n > WHOLE;
        boolean opening = wide && run < WHOLE_RUNS;
        if (TRACED) {
            note.append(String.format(Locale.ROOT, " window %d %d miss %.5f rate %.1f", wa, wb, work.miss, work.rate));
        }
        if (run == 0) {
            show(now);
        }
        double[] taste = new double[9];
        double hot = run == 0 ? HEAT * 2.0 : HEAT;
        double began = task.spentNanos();
        double span = (run == 0 ? FIRST_SHARE : LATER_SHARE) * task.coreNanos * (wb - wa < n ? WINDOW / (double) n : run < WHOLE_RUNS && n > WHOLE ? WHOLE_SHARE : 1.0);
        double middle = MIDDLE;
        for (int turn = 0; !task.over(); turn++) {
            double part = (task.spentNanos() - began) / span;
            if (part >= 1.0) {
                break;
            }
            double heat = hot * Math.pow(0.05, part);
            price = wide && !SAFE_SIDE ? LONG_PRICE * Math.pow(LONG_HARD, Math.min(1.0, 1.4 * task.spentNanos() / (double) task.coreNanos)) : SOFT_PRICE * Math.pow(HARD, part);
            now.merit = now.rate + price * now.off;
            least.merit = least.rate + price * least.off;
            for (int s = 0; s < 9; s++) {
                taste[s] = SET_PRICE[s] * 2.0 * random.nextDouble();
            }
            if (random.nextDouble() < BACK_HOME) {
                now = wide ? least.copy() : kept.copy();
                now.merit = now.rate + price * now.off;
            }
            Draft next;
            String what;
            double pick = opening ? LAYS * (0.8 + 0.2 * random.nextDouble()) : random.nextDouble();
            double stiff = Math.max(300.0, middle * Math.exp(SPREAD * random.nextGaussian()));
            if (pick < LAYS * DUALS) {
                stiff = 100.0 * Math.pow(30.0, random.nextDouble());
                next = priced(now, stiff, taste);
                what = "dual";
            } else if (pick < LAYS) {
                aim(now, stiff, 0.03 * Math.pow(40.0, random.nextDouble()));
                if (wide && !opening && now.off > SOFT_CLOSE && random.nextDouble() < BORROW) {
                    stiff = 3.0e4 * Math.pow(300.0, random.nextDouble());
                    int length = 5 + random.nextInt(45);
                    int begins = Math.max(wa, wa - length / 2 + random.nextInt(wb - wa));
                    for (int t = begins; t < Math.min(wb, begins + length); t++) {
                        want[0][t] = kept.thrust[0][t];
                        want[1][t] = kept.thrust[1][t];
                    }
                }
                if (pick < 0.7 * LAYS) {
                    int length = 1 + random.nextInt(10);
                    int first = wa + random.nextInt(wb - wa);
                    int s = random.nextInt(9);
                    for (int t = first; t < Math.min(wb, first + length); t++) {
                        lean[t] = s;
                    }
                }
                double worth = 0.5 + random.nextDouble();
                next = lay(now, stiff, worth, taste);
                for (int link = 0; link < CHAIN && next != null && !task.over(); link++) {
                    fit(next, 2);
                    if (next.off < CHAIN_FROM || next.off > CHAIN_MOST) {
                        break;
                    }
                    double sum = 0.0;
                    for (int t = wa; t < wb; t++) {
                        sum += next.grad[0][t] * next.grad[0][t] + next.grad[1][t] * next.grad[1][t];
                    }
                    if (sum <= 0.0) {
                        break;
                    }
                    double back = CHAIN_SHARE * price * next.off / sum;
                    for (int t = wa; t < wb; t++) {
                        off[0][t] -= back * next.grad[0][t];
                        off[1][t] -= back * next.grad[1][t];
                    }
                    System.arraycopy(next.fast, wa, fast, wa, wb - wa);
                    Draft other = lay(now, stiff, worth, taste);
                    if (other == null) {
                        break;
                    }
                    fit(other, 2);
                    chained++;
                    if (other.merit >= next.merit) {
                        break;
                    }
                    chainedWell++;
                    next = other;
                }
                Arrays.fill(lean, -1);
                what = "prox";
            } else {
                next = moved(now, random);
                what = "move";
            }
            if (next == null) {
                continue;
            }
            fit(next, opening ? FIRST_FITS : FITS);
            tell(what, turn, stiff, next);
            if (what.equals("prox")) {
                middle = Math.max(1.0e3, Math.min(1.0e7, middle * (next.off > (wide ? now.off + SOFT_CLOSE : SOFT_CLOSE) ? STEPS : 1.0 / STEPS)));
            }
            if (next.merit < now.merit - heat * Math.log(1.0 - random.nextDouble()) - 1.0e-6) {
                now = next;
            }
            if (next.merit < least.merit) {
                least = next;
            }
            if (next.rate < kept.rate - 0.01 && next.miss < SOFT_CLOSE) {
                Draft last = next.copy();
                price = ROW_PRICE;
                fit(last, FITS);
                if (last.miss < CLOSE && last.rate < kept.rate - 0.01 && land(last)) {
                    kept = last;
                    now = last.copy();
                    least = last;
                    owed = null;
                }
            }
        }
        work = least;
        if (wide && (opening || work.off < CLOSE_AT)) {
            close();
        }
    }

    private static final double WAYS = Double.parseDouble(System.getProperty("pkc.shapes.ways", "0"));
    private static final int WAY_TURNS = Integer.getInteger("pkc.shapes.wayTurns", 40);
    private static final double WAY_FROM = Double.parseDouble(System.getProperty("pkc.shapes.wayFrom", "100"));
    private static final double WAY_TO = Double.parseDouble(System.getProperty("pkc.shapes.wayTo", "1e5"));
    private ShapeWay[] ways;
    private Draft promising;
    private static final double WAY_WORTH = Double.parseDouble(System.getProperty("pkc.shapes.wayWorth", "300"));

    private boolean way(int run, Random random) {
        if (ways == null) {
            ways = new ShapeWay[]{new ShapeWay(n), new ShapeWay(n)};
        }
        boolean better = false;
        double[][] owes = new double[2][n];
        double[] taste = new double[9];
        for (int s = 0; s < 9; s++) {
            taste[s] = SET_PRICE[s] * 2.0 * random.nextDouble();
        }
        Draft now = kept.copy();
        double[][] to = {now.thrust[0].clone(), now.thrust[1].clone()};
        System.arraycopy(now.fast, 0, fast, 0, n + 1);
        double from = WAY_FROM * Math.pow(10.0, random.nextDouble() - 0.5);
        double until = WAY_TO * Math.pow(10.0, random.nextDouble() - 0.5);
        double worth = 0.7 + 0.6 * random.nextDouble();
        double was = from;
        for (int turn = 0; turn < WAY_TURNS && !task.over(); turn++) {
            double stiff = from * Math.pow(until / from, turn / (double) (WAY_TURNS - 1));
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    owes[i][t] *= was / stiff;
                    want[i][t] = to[i][t];
                    off[i][t] = -owes[i][t];
                }
            }
            was = stiff;
            Draft next = lay(now, stiff, worth, taste);
            if (next == null) {
                break;
            }
            price = SOFT_PRICE;
            fit(next, 0);
            double most = 0.0;
            for (int i = 0; i < 2; i++) {
                project(i, owes[i]);
                for (int t = 0; t < n; t++) {
                    double w = ways[i].push[t] / 100.0;
                    owes[i][t] -= w;
                    to[i][t] = path.thrust[i][t] + w;
                    most = Math.max(most, Math.abs(w));
                }
            }
            System.arraycopy(next.fast, 0, fast, 0, n + 1);
            double miss = next.miss;
            if (miss < WAY_NEAR) {
                fit(next, FITS);
            }
            tell("way", turn, stiff, next);
            if (TRACED) {
                note.append(String.format(Locale.ROOT, " first %.4f pull %.4f", miss, most));
            }
            if (promising == null || next.rate + WAY_WORTH * next.off < promising.rate + WAY_WORTH * promising.off) {
                promising = next.copy();
            }
            if (next.rate < kept.rate - 0.01 && next.miss < SOFT_CLOSE) {
                price = ROW_PRICE;
                fit(next, FITS);
                if (next.miss < CLOSE && next.rate < kept.rate - 0.01 && land(next)) {
                    kept = next;
                    owed = null;
                    better = true;
                }
            }
        }
        return better;
    }

    private static final double WAY_NEAR = Double.parseDouble(System.getProperty("pkc.shapes.wayNear", "0.3"));
    private static final double WAY_PRICE = 1.0e4;

    private void project(int i, double[] target) {
        ShapeWay q = ways[i];
        q.begin();
        for (int t = 0; t < n; t++) {
            boolean stops = model.hit[i][t] != 0;
            double goes = path.clamped[i][t] || stops ? 0.0 : model.slows[t];
            double keep = path.keeps[i][t] ? 1.0 : 0.0;
            double carried = model.stuck[i][t] ? 0.0 : goes;
            q.along[t] = stops ? 0.0 : 1.0;
            q.thrust[t] = carried * keep;
            q.keeps[t] = model.drag[t] * goes * keep;
            q.placeShare[t] = carried;
            q.speedShare[t] = model.drag[t] * goes;
            q.target[t] = 100.0 * target[t];
        }
        for (int k = 0; k < model.count; k++) {
            if (model.axis[k] != i) {
                continue;
            }
            int t = model.tick[k];
            double way = model.sign[k];
            double limit = -100.0 * path.miss[k];
            double keep = t < n && path.keeps[i][t] ? 1.0 : 0.0;
            if (model.kind[k] == PlanCalmModel.PLACE) {
                q.row(t, way, 0.0, 0.0, limit, WAY_PRICE);
            } else if (model.kind[k] == PlanCalmModel.RAW) {
                double goes = path.clamped[i][t] ? 0.0 : model.slows[t];
                q.row(t, way, way * goes * keep, way * goes, limit, WAY_PRICE);
            } else if (model.kind[k] == PlanCalmModel.REACH) {
                q.row(t + 1, way, way, 0.0, limit, WAY_PRICE);
            } else {
                q.row(t, 0.0, way * keep, way, limit, WAY_PRICE);
            }
        }
        q.solve();
    }

    private double[] owed;
    private int owes;

    private Draft priced(Draft now, double stiff, double[] taste) {
        if (owed == null || owed.length != model.count) {
            owed = new double[model.count];
            owes = 0;
        }
        model.run(now.seen(), now.set, path);
        double[][] g = new double[2][n];
        double[] reach = new double[n];
        for (int k = 0; k < owed.length; k++) {
            if (owed[k] <= 0.0) {
                continue;
            }
            Arrays.fill(reach, 0.0);
            gain(k, reach);
            for (int t = 0; t < n; t++) {
                g[model.axis[k]][t] += owed[k] * reach[t];
            }
        }
        double[][] kept = now.grad;
        now.grad = g;
        aim(now, stiff, 1.0);
        now.grad = kept;
        Draft next = lay(now, stiff, 1.0, taste);
        if (next == null) {
            return null;
        }
        model.run(next.seen(), next.set, path);
        double size = 0.0;
        for (int k = 0; k < owed.length; k++) {
            double miss = heavy(k) * path.miss[k];
            size += miss > 0.0 || owed[k] > 0.0 ? miss * miss : 0.0;
        }
        double step = OWED * Math.max(0.1, 1.0 / (1.0 + owes++ / 15.0)) / Math.max(1.0e-5, size);
        for (int k = 0; k < owed.length; k++) {
            owed[k] = Math.max(0.0, Math.min(2.0e4, owed[k] + step * heavy(k) * path.miss[k]));
        }
        return next;
    }

    private static final double OWED = Double.parseDouble(System.getProperty("pkc.shapes.owed", "5"));
    private static final double DUALS = Double.parseDouble(System.getProperty("pkc.shapes.duals", "0.2"));
    private static final double MIDDLE = Double.parseDouble(System.getProperty("pkc.shapes.middle", "3e4"));
    private static final double SPREAD = Double.parseDouble(System.getProperty("pkc.shapes.spread", "1.2"));
    private static final double STEPS = Double.parseDouble(System.getProperty("pkc.shapes.steps", "1.25"));
    private static final double BACK_HOME = Double.parseDouble(System.getProperty("pkc.shapes.home", "0.03"));
    private int shown;
    private int[] lean;

    private void show(Draft at) {
        if (!TRACED) {
            return;
        }
        model.run(at.seen(), at.set, path);
        note.append(String.format(Locale.ROOT, "%n   SHOW miss %.4f rate %.2f:", at.miss, at.rate));
        double before = from;
        for (int t = 0; t < n; t++) {
            int k = pressed(at.set)[t];
            note.append(String.format(Locale.ROOT, " %.1f%s%s", at.yaw[t] + at.flick[t] - before, ((k & 1) != 0 ? "W" : "") + ((k & 4) != 0 ? "A" : "") + ((k & 2) != 0 ? "S" : "") + ((k & 8) != 0 ? "D" : "") + ((k & 16) != 0 ? "J" : ""),
                    (model.hit[0][t] != 0 ? "x" : "") + (model.hit[1][t] != 0 ? "z" : "") + (model.ground[t] ? "_" : "") + (model.rung[t] ? "#" : "")));
            before = at.yaw[t] + at.flick[t];
        }
        for (int k = 0; k < model.count; k++) {
            if (path.miss[k] > -2.0e-4) {
                note.append(String.format(Locale.ROOT, "%n      kind %d tick %d axis %d sign %.0f limit %.4f miss %.5f", model.kind[k], model.tick[k], model.axis[k], model.sign[k], model.limit[k], path.miss[k]));
            }
        }
    }

    private void tell(String what, int turn, double stiff, Draft next) {
        if (TRACED) {
            note.append(String.format(Locale.ROOT, "%n   %s %d stiff %.0f turns %d plan %.2f miss %.4f rate %.2f merit %.2f", what, turn, stiff, next.spans.size(), plan.total, next.miss, next.rate, next.merit));
        }
    }

    private void aim(Draft now, double stiff, double share) {
        double way = share / stiff;
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                want[i][t] = now.thrust[i][t];
                off[i][t] = -now.grad[i][t] * way;
            }
        }
        System.arraycopy(now.fast, 0, fast, 0, n + 1);
    }

    private double rate(double[] yaw, int[] set) {
        int[] keys = pressed(set);
        double[] wrapped = new double[n];
        for (int t = 0; t < n; t++) {
            wrapped[t] = PlanCalm.wrap(yaw[t]);
        }
        return TREND * RouteTrend.score(from, wrapped, path.place) + RouteStyle.whole(from, trace[0].turnRate, yaw, keys, path.place);
    }

    private static final double SOFT_PRICE = Double.parseDouble(System.getProperty("pkc.shapes.soft", "3000"));
    private static final double SOFT_CLOSE = 0.01;
    private static final int STALE = Integer.getInteger("pkc.shapes.stale", 150);
    private double price = SOFT_PRICE;

    private static final double STIFF = Double.parseDouble(System.getProperty("pkc.shapes.stiff", "600"));
    private static final double FIRST_SHARE = Double.parseDouble(System.getProperty("pkc.shapes.first", "0.35"));
    private static final double LATER_SHARE = Double.parseDouble(System.getProperty("pkc.shapes.later", "0.2"));
    private static final double LEAN = 3.0;
    private static final double TREND = Double.parseDouble(System.getProperty("pkc.shapes.trend", "0.2"));
    private static final double HARD = Double.parseDouble(System.getProperty("pkc.shapes.hard", "10"));
    private static final double LAYS = Double.parseDouble(System.getProperty("pkc.shapes.lays", "0.6"));
    private static final double HEAT = Double.parseDouble(System.getProperty("pkc.shapes.heat", "2"));
    private static final int FITS = Integer.getInteger("pkc.shapes.fits", 4);

    private Draft lay(Draft now, double stiff, double worth, double[] taste) {
        laid++;
        long begun = System.nanoTime();
        double[] v = new double[2];
        for (int t = wa; t < wb; t++) {
            float[] price = plan.price[t - wa];
            double ax = want[0][t] + off[0][t];
            double az = want[1][t] + off[1][t];
            double half = 0.5 * stiff;
            for (int y = 0; y < ShapePlan.BINS; y++) {
                price[y] = Float.POSITIVE_INFINITY;
            }
            for (int s = 0; s < 9; s++) {
                push(t, 0.0, 1.0, s, fast[t], v);
                double side = v[0];
                double ahead = v[1];
                float base = (float) (taste[s] + (lean[t] < 0 || lean[t] == s ? 0.0 : LEAN) + half * (side * side + ahead * ahead + ax * ax + az * az));
                float c = (float) (-2.0 * half * (side * ax + ahead * az));
                float d = (float) (-2.0 * half * (side * az - ahead * ax));
                for (int y = 0; y < ShapePlan.BINS; y++) {
                    price[y] = Math.min(price[y], base + c * cosine[y] + d * sine[y]);
                }
            }
            if (model.jumps[t]) {
                float[] plain = Arrays.copyOf(price, ShapePlan.BINS);
                float worthFlick = (float) flickPrice(t);
                for (int y = 0; y < ShapePlan.BINS; y++) {
                    price[y] = Math.min(plain[y], worthFlick + Math.min(plain[y + ShapePlan.BINS / 8 & ShapePlan.BINS - 1], plain[y - ShapePlan.BINS / 8 & ShapePlan.BINS - 1]));
                }
            }
            if (low[t] != Double.NEGATIVE_INFINITY) {
                for (int y = 0; y < ShapePlan.BINS; y++) {
                    price[y] += (float) away(t, base + y * ShapePlan.BIN);
                }
            }
        }
        double turned = wb == n ? 0.0 : now.yaw[wb] - base;
        int end = wb == n ? -1 : (int) Math.round(turned / ShapePlan.BIN) & ShapePlan.BINS - 1;
        List<ShapePlan.Turn> turns = plan.lay(wb - wa, worth, end);
        layTime += System.nanoTime() - begun;
        if (turns == null) {
            return null;
        }
        Draft out = now.copy();
        double[] yaw = ShapePlan.facing(base, turns, wb - wa);
        System.arraycopy(yaw, 0, out.yaw, wa, wb - wa);
        List<Span> spans = new ArrayList<Span>();
        for (Span span : now.spans) {
            if (span.until <= wa) {
                spans.add(span);
            }
        }
        spans.addAll(spanned(turns));
        for (Span span : now.spans) {
            if (span.from >= wb) {
                spans.add(span);
            }
        }
        out.spans = spans;
        if (wb < n) {
            double left = PlanCalm.wrap(turned - (yaw[wb - wa - 1] - base));
            double whole = Math.rint((turned - left - (yaw[wb - wa - 1] - base)) / 360.0) * 360.0;
            for (int t = wb; t < n && whole != 0.0; t++) {
                out.yaw[t] -= whole;
            }
            if (!spread(out, left)) {
                return null;
            }
        }
        out.set = keys(now, out.yaw, out.flick, stiff, taste);
        return out;
    }

    private boolean spread(Draft out, double left) {
        if (Math.abs(left) < 1.0e-9) {
            return true;
        }
        Span best = null;
        double most = -1.0;
        for (Span span : out.spans) {
            if (span.from < wa || span.until > wb) {
                continue;
            }
            double size = span.until - span.from + (span.sign * left > 0.0 ? 100.0 : 0.0);
            if (size > most) {
                most = size;
                best = span;
            }
        }
        if (best == null) {
            return false;
        }
        double part = left / (best.until - best.from);
        for (int t = best.from; t < wb; t++) {
            out.yaw[t] += part * Math.min(best.until - best.from, t - best.from + 1);
        }
        return true;
    }

    private double flickPrice(int t) {
        return t == 0 || t + 1 >= n || !RouteStyle.straight(place, t) ? BENT_FLICK : FLICK;
    }

    private static final double FLICK = 0.6;
    private static final double BENT_FLICK = 9.0;
    private static final double SNAP = 45.0;
    private float[] sine;
    private float[] cosine;

    private double away(int t, double yaw) {
        if (low[t] == Double.NEGATIVE_INFINITY) {
            return 0.0;
        }
        double mid = 0.5 * (low[t] + high[t]);
        double over = Math.abs(PlanCalm.wrap(yaw - mid)) - 0.5 * (high[t] - low[t]);
        return over > 0.0 ? over * BAND_PRICE : 0.0;
    }

    private void push(int t, double yaw, int set, boolean before, double[] out) {
        push(t, Math.sin(yaw * RAD), Math.cos(yaw * RAD), set, before, out);
    }

    private void push(int t, double sin, double cos, int set, boolean before, double[] out) {
        boolean goes = model.sprintsAfter(t, set, before);
        boolean quick = !model.wet[t] && (model.ground[t] ? goes : before);
        double size = set == PlanCalmModel.STILL ? 0.0 : model.pace[t] * (quick ? PlanCalmModel.FAST : 1.0) * PlanCalmModel.length(set, model.sneaks[t]);
        out[0] = -(sin * PlanCalmModel.SIDE_COS[set] + cos * PlanCalmModel.SIDE_SIN[set]) * size;
        out[1] = (cos * PlanCalmModel.SIDE_COS[set] - sin * PlanCalmModel.SIDE_SIN[set]) * size;
        if (model.jumps[t] && goes) {
            out[0] -= sin * PlanCalmModel.BOOST;
            out[1] += cos * PlanCalmModel.BOOST;
        }
    }

    private int[] keys(Draft now, double[] yaw, double[] flick, double stiff, double[] taste) {
        double[][] cost = new double[n + 1][18];
        int[][] by = new int[n + 1][18];
        int[][] snap = new int[n + 1][18];
        boolean goes = wa == 0 ? model.sprintsAtStart : now.fast[wa];
        Arrays.fill(cost[wa], 1.0e18);
        cost[wa][(goes ? 9 : 0) + (wa == 0 ? 0 : now.set[wa - 1])] = 0.0;
        double[] v = new double[2];
        for (int t = wa; t < wb; t++) {
            Arrays.fill(cost[t + 1], 1.0e18);
            for (int was = 0; was < 2; was++) {
                for (int s = 0; s < 9; s++) {
                    double least = 1.0e18;
                    int best = -1;
                    for (int b = 0; b < 9; b++) {
                        double c = cost[t][was * 9 + b];
                        if (c >= 1.0e17) {
                            continue;
                        }
                        c += t == 0 ? 0.0 : KEYS_WORTH * RouteStyle.switches(PlanCalmModel.SETS[b], PlanCalmModel.SETS[s]);
                        if (c < least) {
                            least = c;
                            best = b;
                        }
                    }
                    if (best < 0) {
                        continue;
                    }
                    int to = (model.sprintsAfter(t, s, was == 1) ? 9 : 0) + s;
                    double own = taste[s] + (lean[t] < 0 || lean[t] == s ? 0.0 : LEAN);
                    for (int f = -1; f < 2; f++) {
                        if (f != 0 && !model.jumps[t]) {
                            continue;
                        }
                        push(t, yaw[t] + f * SNAP, s, was == 1, v);
                        double dx = v[0] - want[0][t] - off[0][t];
                        double dz = v[1] - want[1][t] - off[1][t];
                        double sum = least + 0.5 * stiff * (dx * dx + dz * dz) + own + (f == 0 ? 0.0 : flickPrice(t));
                        if (sum < cost[t + 1][to]) {
                            cost[t + 1][to] = sum;
                            by[t + 1][to] = was * 9 + best;
                            snap[t + 1][to] = f;
                        }
                    }
                }
            }
        }
        int at = 0;
        for (int i = 0; i < 18 && wb < n; i++) {
            cost[wb][i] += (i >= 9) == now.fast[wb] ? 0.0 : LEAN;
        }
        for (int i = 1; i < 18; i++) {
            at = cost[wb][i] < cost[wb][at] ? i : at;
        }
        int[] out = now.set.clone();
        Arrays.fill(flick, wa, wb, 0.0);
        for (int t = wb; t > wa; t--) {
            fast[t] = at >= 9;
            flick[t - 1] = snap[t][at] * SNAP;
            out[t - 1] = at % 9;
            at = by[t][at];
        }
        return out;
    }

    private void gain(int k, double[] out) {
        int i = model.axis[k];
        double way = model.sign[k];
        double at = model.kind[k] == PlanCalmModel.MOVE ? 0.0 : 1.0;
        double speed = 0.0;
        int t = model.tick[k] - 1;
        if (model.kind[k] == PlanCalmModel.REACH) {
            t = model.tick[k];
            speed = 1.0;
        } else if (model.kind[k] != PlanCalmModel.PLACE) {
            t = model.tick[k];
            boolean stiff = model.kind[k] == PlanCalmModel.RAW && path.clamped[i][t];
            double gain = stiff ? 0.0 : model.kind[k] == PlanCalmModel.RAW ? model.slows[t] : 1.0;
            out[t] = gain * way;
            speed = path.keeps[i][t] ? gain : 0.0;
            t--;
        }
        for (; t >= 0 && model.hit[i][t] == 0; t--) {
            double gain = path.clamped[i][t] ? 0.0 : model.slows[t] * ((model.stuck[i][t] ? 0.0 : at) + model.drag[t] * speed);
            out[t] = gain * way;
            speed = path.keeps[i][t] ? gain : 0.0;
        }
    }

    private void fit(Draft now, int rounds) {
        grad = null;
        fitted(now, rounds);
        model.run(now.seen(), now.set, path);
        if (rounds > 0 && FREE > 0 && path.missed > FREE_FROM && path.missed < FREE_MOST) {
            Draft more = now.copy();
            free = true;
            fitted(more, FREE);
            free = false;
            if (respan(more)) {
                fitted(more, 2);
                model.run(more.seen(), more.set, path);
                double after = rate(more.seen(), more.set) + price * over();
                model.run(now.seen(), now.set, path);
                double before = rate(now.seen(), now.set) + price * over();
                freed++;
                if (after < before) {
                    freedWell++;
                    now.yaw = more.yaw;
                    now.flick = more.flick;
                    now.spans = more.spans;
                }
            }
            model.run(now.seen(), now.set, path);
        }
        now.miss = path.missed;
        now.rate = rate(now.seen(), now.set);
        now.off = over();
        now.merit = now.rate + price * now.off;
        now.thrust = new double[][]{path.thrust[0].clone(), path.thrust[1].clone()};
        now.grad = grad == null ? now.grad == null ? new double[2][n] : now.grad : grad;
        now.fast = new boolean[n + 1];
        now.fast[0] = model.sprintsAtStart;
        for (int t = 0; t < n; t++) {
            now.fast[t + 1] = model.sprintsAfter(t, now.set[t], now.fast[t]);
        }
    }

    private boolean respan(Draft now) {
        int[] sign = new int[n];
        int[] peak = new int[n];
        spans(now, sign, peak);
        double[] d = new double[n];
        double lost = 0.0;
        int big = -1;
        for (int t = fa; t < fb; t++) {
            d[t] = now.yaw[t] - (t == 0 ? from : now.yaw[t - 1]);
            if (sign[t] == 0 && Math.abs(d[t]) < SMALL) {
                lost += d[t];
                d[t] = 0.0;
            }
            big = d[t] != 0.0 && (big < 0 || Math.abs(d[t]) > Math.abs(d[big])) ? t : big;
        }
        if (big < 0) {
            return false;
        }
        d[big] += lost;
        double at = fa == 0 ? from : now.yaw[fa - 1];
        for (int t = fa; t < fb; t++) {
            at += d[t];
            now.yaw[t] = at;
        }
        List<Span> out = new ArrayList<Span>();
        int t = fa;
        for (Span span : now.spans) {
            fresh(out, d, t, Math.min(fb, span.from));
            out.add(span);
            t = Math.max(t, span.until);
        }
        fresh(out, d, t, fb);
        now.spans = out;
        return true;
    }

    private void fresh(List<Span> out, double[] d, int from, int until) {
        int t = from;
        while (t < until) {
            if (d[t] == 0.0) {
                t++;
                continue;
            }
            int first = t;
            int peak = t;
            while (t < until && d[t] * d[first] > 0.0) {
                peak = Math.abs(d[t]) > Math.abs(d[peak]) ? t : peak;
                t++;
            }
            out.add(new Span(first, t, d[first] > 0.0 ? 1 : -1, peak));
        }
    }

    private static final double SMALL = 0.05;
    private static final int FREE = Integer.getInteger("pkc.shapes.free", 2);
    private static final double FREE_FROM = Double.parseDouble(System.getProperty("pkc.shapes.freeFrom", "0.002"));
    private static final double FREE_MOST = Double.parseDouble(System.getProperty("pkc.shapes.freeMost", "0.1"));
    private static final double REST_PRICE = Double.parseDouble(System.getProperty("pkc.shapes.rest", "1"));
    private boolean free;
    private int freed;
    private int freedWell;
    private double[][] grad;

    private void fitted(Draft now, int rounds) {
        int[] sign = new int[n];
        int[] peak = new int[n];
        spans(now, sign, peak);
        model.run(now.seen(), now.set, path);
        now.miss = path.missed;
        now.cost = shape(now.yaw) + bent(now.flick);
        double trust = 25.0;
        for (int round = 0; round < rounds; round++) {
            double[] next = step(now, sign, peak, trust);
            if (next == null) {
                return;
            }
            double before = now.cost + price / 100.0 * over();
            double length = 1.0;
            boolean taken = false;
            for (int cut = 0; cut < 4; cut++, length *= 0.4) {
                double[] yaw = new double[n];
                double[] flick = new double[n];
                double[] seen = new double[n];
                double most = 0.0;
                for (int t = 0; t < n; t++) {
                    yaw[t] = now.yaw[t] + length * (next[t] - now.yaw[t]);
                    flick[t] = now.flick[t] + length * next[n + t];
                    seen[t] = yaw[t] + flick[t];
                    most = Math.max(most, Math.abs(yaw[t] - now.yaw[t]) + Math.abs(flick[t] - now.flick[t]));
                }
                model.run(seen, now.set, path);
                double cost = shape(yaw) + bent(flick);
                double after = cost + price / 100.0 * over();
                if (after < before) {
                    now.yaw = yaw;
                    now.flick = flick;
                    now.cost = cost;
                    now.miss = path.missed;
                    taken = true;
                    if (before - after < 1.0e-3 && most < 0.05) {
                        return;
                    }
                    break;
                }
            }
            if (!taken) {
                model.run(now.seen(), now.set, path);
                return;
            }
        }
    }

    private double heavy(int k) {
        return model.kind[k] == PlanCalmModel.RAW ? RAW_WORTH : 1.0;
    }

    private static final double RAW_WORTH = Double.parseDouble(System.getProperty("pkc.shapes.raw", "50"));
    private static final double LAND_PRICE = Double.parseDouble(System.getProperty("pkc.shapes.land", "3e5"));

    private double over() {
        double sum = 0.0;
        for (int k = 0; k < model.count; k++) {
            sum += heavy(k) * Math.max(0.0, path.miss[k]);
        }
        return sum;
    }

    private static double bent(double[] flick) {
        double out = 0.0;
        for (double f : flick) {
            out += f == 0.0 ? 0.0 : BEND * (Math.abs(f) - SNAP) * (Math.abs(f) - SNAP);
        }
        return out;
    }

    private static final double BEND = 0.01;

    private double shape(double[] yaw) {
        double out = 0.0;
        double before = from;
        double last = 0.0;
        for (int t = 0; t < n; t++) {
            double d = yaw[t] - before;
            out += ShapePlan.cost(d) + 0.01 * Math.abs(d) + (t == 0 ? 0.0 : ShapePlan.change(d - last)) + away(t, yaw[t]);
            before = yaw[t];
            last = d;
        }
        return out;
    }

    private static final class Span {
        final int from;
        final int until;
        final int sign;
        final int peak;

        Span(int from, int until, int sign, int peak) {
            this.from = from;
            this.until = until;
            this.sign = sign;
            this.peak = Math.max(from, Math.min(until - 1, peak));
        }
    }

    private List<Span> spanned(List<ShapePlan.Turn> turns) {
        List<Span> out = new ArrayList<Span>();
        for (int j = 0; j < turns.size(); j++) {
            ShapePlan.Turn turn = turns.get(j);
            int first = Math.max(j == 0 ? 0 : turns.get(j - 1).until(), turn.from - WIDER);
            int until = Math.min(j + 1 == turns.size() ? wb - wa : turns.get(j + 1).from, turn.until() + WIDER);
            first = Math.max(first + wa, out.isEmpty() ? wa : out.get(out.size() - 1).until);
            out.add(new Span(first, until + wa, turn.amount > 0.0 ? 1 : -1, wa + turn.from + turn.ticks / 2));
        }
        return out;
    }

    private void spans(Draft now, int[] sign, int[] peak) {
        Arrays.fill(sign, 0);
        Arrays.fill(peak, -1);
        for (Span span : now.spans) {
            for (int t = Math.max(fa, span.from); t < Math.min(fb, span.until); t++) {
                sign[t] = span.sign;
                peak[t] = span.peak;
            }
        }
    }

    private double[] suited(double[] yaw, List<Span> spans) {
        double[] out = yaw.clone();
        double at = base;
        double before = base;
        double lost = 0.0;
        int j = 0;
        for (int t = wa; t < wb; t++) {
            double d = yaw[t] - before;
            before = yaw[t];
            while (j < spans.size() && spans.get(j).until <= t) {
                j++;
            }
            boolean in = j < spans.size() && spans.get(j).from <= t;
            if (in && d * spans.get(j).sign >= 0.0) {
                at += d;
            } else {
                lost += d;
            }
            if (in && lost * spans.get(j).sign > 0.0) {
                double part = lost / Math.max(1, Math.min(3, spans.get(j).until - t));
                at += part;
                lost -= part;
            }
            out[t] = at;
        }
        return out;
    }

    private Draft moved(Draft now, Random random) {
        Draft next = now.copy();
        double pick = random.nextDouble();
        if (pick < 0.06) {
            int t = wa + random.nextInt(wb - wa);
            for (int i = wa; i < wb && !model.jumps[t]; i++) {
                t = t + 1 == wb ? wa : t + 1;
            }
            if (!model.jumps[t]) {
                return null;
            }
            next.flick[t] = next.flick[t] != 0.0 ? 0.0 : random.nextBoolean() ? SNAP : -SNAP;
            return next;
        }
        if (pick < 0.45) {
            return rekeyed(next, random) ? next : null;
        }
        List<Span> spans = new ArrayList<Span>();
        List<Span> early = new ArrayList<Span>();
        List<Span> late = new ArrayList<Span>();
        for (Span span : now.spans) {
            (span.until <= wa ? early : span.from >= wb ? late : spans).add(span);
        }
        int j = spans.isEmpty() ? -1 : random.nextInt(spans.size());
        if (j < 0 || pick > 0.88) {
            int length = 2 + random.nextInt(8);
            int first = wa + random.nextInt(Math.max(1, wb - wa - 1));
            int until = Math.min(wb, first + length);
            List<Span> out = new ArrayList<Span>();
            boolean put = false;
            Span fresh = new Span(first, until, random.nextBoolean() ? 1 : -1, first + random.nextInt(length));
            for (Span span : spans) {
                if (span.from >= first && !put) {
                    out.add(fresh);
                    put = true;
                }
                if (span.from < first) {
                    out.add(new Span(span.from, Math.min(span.until, first), span.sign, span.peak));
                }
                if (span.until > until) {
                    if (!put) {
                        out.add(fresh);
                        put = true;
                    }
                    out.add(new Span(Math.max(until, span.from), span.until, span.sign, span.peak));
                }
            }
            if (!put) {
                out.add(fresh);
            }
            spans = out;
        } else if (pick > 0.82) {
            spans.remove(j);
        } else if (pick > 0.76 && j + 1 < spans.size()) {
            Span a = spans.get(j);
            Span b = spans.remove(j + 1);
            spans.set(j, new Span(a.from, b.until, random.nextBoolean() ? a.sign : b.sign, random.nextBoolean() ? a.peak : b.peak));
        } else {
            Span a = spans.get(j);
            int least = j == 0 ? wa : spans.get(j - 1).until;
            int most = j + 1 == spans.size() ? wb : spans.get(j + 1).from;
            int first = a.from;
            int until = a.until;
            int peak = a.peak;
            int step = (1 + random.nextInt(4)) * (random.nextBoolean() ? 1 : -1);
            int what = random.nextInt(4);
            if (what == 0) {
                first += step;
            } else if (what == 1) {
                until += step;
            } else if (what == 2) {
                peak += step;
            } else {
                first += step;
                until += step;
                peak += step;
            }
            first = Math.max(least, Math.min(wb - 1, first));
            until = Math.min(most, until);
            if (until <= first) {
                return null;
            }
            spans.set(j, new Span(first, until, a.sign, peak));
        }
        next.yaw = suited(now.yaw, spans);
        early.addAll(spans);
        early.addAll(late);
        next.spans = early;
        return wb == n || spread(next, now.yaw[wb - 1] - next.yaw[wb - 1]) ? next : null;
    }

    private boolean rekeyed(Draft next, Random random) {
        double[] v = new double[2];
        double most = 0.0;
        int best = -1;
        int bestSet = 0;
        double scale = Math.pow(10.0, -random.nextDouble());
        for (int t = wa; t < wb; t++) {
            push(t, next.yaw[t] + next.flick[t], next.set[t], next.fast[t], v);
            double x = v[0];
            double z = v[1];
            for (int s = 0; s < 9; s++) {
                if (s == next.set[t]) {
                    continue;
                }
                push(t, next.yaw[t] + next.flick[t], s, next.fast[t], v);
                double dx = v[0] - x;
                double dz = v[1] - z;
                double size = Math.max(0.02, model.pace[t]);
                double gain = -scale * (next.grad[0][t] * dx + next.grad[1][t] * dz) - (dx * dx + dz * dz) / (size * size) - KEYS_WORTH * switched(next.set, t, s)
                        - 2.0 * Math.log(1.0 / Math.max(1.0e-9, random.nextDouble()) - 1.0 + 1.0e-9);
                if (best < 0 || gain > most) {
                    most = gain;
                    best = t;
                    bestSet = s;
                }
            }
        }
        if (best < 0) {
            return false;
        }
        int until = Math.min(wb, best + (random.nextInt(3) == 0 ? 1 + random.nextInt(5) : 1));
        for (int t = best; t < until; t++) {
            next.set[t] = bestSet;
        }
        return true;
    }

    private double switched(int[] set, int t, int now) {
        double out = 0.0;
        if (t > 0) {
            out += RouteStyle.switches(PlanCalmModel.SETS[set[t - 1]], PlanCalmModel.SETS[now]) - RouteStyle.switches(PlanCalmModel.SETS[set[t - 1]], PlanCalmModel.SETS[set[t]]);
        }
        if (t + 1 < n) {
            out += RouteStyle.switches(PlanCalmModel.SETS[now], PlanCalmModel.SETS[set[t + 1]]) - RouteStyle.switches(PlanCalmModel.SETS[set[t]], PlanCalmModel.SETS[set[t + 1]]);
        }
        return out;
    }

    private static final int WIDER = Integer.getInteger("pkc.shapes.wider", 2);

    private double[] step(Draft now, int[] sign, int[] peak, double trust) {
        solved++;
        long begun = System.nanoTime();
        ShapeFit q = quick;
        q.begin(fa, fb);
        q.stays = STAYS;
        boolean any = false;
        for (int t = fa; t <= Math.min(n - 1, fb); t++) {
            double was = now.yaw[t] - (t == 0 ? from : now.yaw[t - 1]);
            double prior = t == 0 ? 0.0 : now.yaw[t - 1] - (t == 1 ? from : now.yaw[t - 2]);
            boolean turns = t < fb && (free || sign[t] != 0);
            any |= turns;
            q.turns[t] = turns;
            q.flicks[t] = t < fb && now.flick[t] != 0.0;
            q.square[t] = SQUARE + 0.5 * EASE;
            q.pull[t] = 2.0 * SQUARE * was + 0.01 * sign[t];
            q.jerk[t] = t == 0 ? 0.0 : JERK;
            q.lean[t] = was - prior;
            q.bend[t] = now.flick[t] - Math.signum(now.flick[t]) * SNAP;
            if (!turns) {
                continue;
            }
            if (sign[t] == 0) {
                q.row(t, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, -was, REST_PRICE);
                q.row(t, 0, 0.0, 0.0, 0.0, 0.0, 0.0, -1.0, was, REST_PRICE);
                continue;
            }
            q.row(t, 0, 0.0, 0.0, 0.0, 0.0, 0.0, -sign[t], sign[t] * was, SHAPE_PRICE);
            if (t > fa && sign[t - 1] != 0 && peak[t - 1] == peak[t]) {
                double way = (t <= peak[t] ? 1.0 : -1.0) * sign[t];
                q.row(t, 0, 0.0, 0.0, 0.0, 0.0, way, -way, way * (was - prior), SHAPE_PRICE);
            }
        }
        if (!any) {
            return null;
        }
        for (int i = 0; i < 2; i++) {
            for (int t = fa; t < n; t++) {
                boolean stops = model.hit[i][t] != 0;
                double goes = path.clamped[i][t] || stops ? 0.0 : model.slows[t];
                double keep = path.keeps[i][t] ? 1.0 : 0.0;
                double carried = model.stuck[i][t] ? 0.0 : goes;
                q.along[i][t] = stops ? 0.0 : 1.0;
                q.thrust[i][t] = carried * keep;
                q.keeps[i][t] = model.drag[t] * goes * keep;
                q.placeShare[i][t] = carried;
                q.speedShare[i][t] = model.drag[t] * goes;
                q.swings[i][t] = 100.0 * RAD * (i == 0 ? -path.thrust[1][t] : path.thrust[0][t]);
            }
        }
        int firstRow = q.count;
        int[] rowOf = new int[model.count];
        int used = 0;
        for (int k = 0; k < model.count; k++) {
            if (path.miss[k] < -FAR_OFF || model.end(k) <= fa) {
                continue;
            }
            int i = model.axis[k];
            int t = model.tick[k];
            double way = heavy(k) * model.sign[k];
            double limit = -100.0 * heavy(k) * path.miss[k];
            double worth = price / 100.0;
            double keep = t < n && path.keeps[i][t] ? 1.0 : 0.0;
            double swing = t < fb ? q.swings[i][t] : 0.0;
            if (model.kind[k] == PlanCalmModel.PLACE) {
                q.row(t, i, way, 0.0, 0.0, 0.0, 0.0, 0.0, limit, worth);
            } else if (model.kind[k] == PlanCalmModel.RAW) {
                double goes = path.clamped[i][t] ? 0.0 : model.slows[t];
                q.row(t, i, way, way * goes * keep, way * goes * swing, 0.0, 0.0, 0.0, limit, worth);
            } else if (model.kind[k] == PlanCalmModel.REACH) {
                q.row(t + 1, i, way, way, 0.0, 0.0, 0.0, 0.0, limit, worth);
            } else {
                q.row(t, i, 0.0, way * keep, way * swing, 0.0, 0.0, 0.0, limit, worth);
            }
            rowOf[used++] = k;
        }
        for (int t = fa; t < fb; t++) {
            if (low[t] == Double.NEGATIVE_INFINITY) {
                continue;
            }
            double mid = 0.5 * (low[t] + high[t]);
            double tilt = PlanCalm.wrap(now.yaw[t] - mid);
            double room = 0.5 * (high[t] - low[t]);
            if (Math.abs(tilt) < room - 30.0) {
                continue;
            }
            double way = Math.signum(tilt);
            q.row(t, 0, 0.0, 0.0, 0.0, way, 0.0, 0.0, room - way * tilt, BAND_PRICE);
        }
        long built = System.nanoTime();
        buildTime += built - begun;
        boolean good = q.solve();
        turnsDone += q.rounds;
        rowsDone += q.count;
        fitTime += System.nanoTime() - begun;
        if (!good) {
            return null;
        }
        costates(q, firstRow, rowOf, used);
        double[] out = new double[2 * n];
        double at = 0.0;
        double most = 0.0;
        for (int t = fa; t < fb; t++) {
            at += q.turns[t] ? q.turned[t] : 0.0;
            out[t] = at;
            most = Math.max(most, Math.abs(at));
        }
        if (fb < n) {
            double sum = 0.0;
            double size = 0.0;
            for (int t = fa; t < fb; t++) {
                size += q.turns[t] ? Math.abs(q.turned[t]) : 0.0;
            }
            double left = out[fb - 1];
            for (int t = fa; t < fb; t++) {
                sum += q.turns[t] ? Math.abs(q.turned[t]) : 0.0;
                out[t] -= size > 0.0 ? left * sum / size : 0.0;
            }
        }
        double cut = most > trust ? trust / most : 1.0;
        for (int t = 0; t < n; t++) {
            out[t] = now.yaw[t] + cut * out[t];
            out[n + t] = t >= fa && t < fb && q.flicks[t] ? cut * q.flicked[t] : 0.0;
        }
        return out;
    }

    private void costates(ShapeFit q, int firstRow, int[] rowOf, int used) {
        grad = new double[2][n];
        double[][] onPlace = new double[2][n + 2];
        double[][] onSpeed = new double[2][n + 2];
        double[][] onMove = new double[2][n + 1];
        for (int j = 0; j < used; j++) {
            int k = rowOf[j];
            int i = model.axis[k];
            int t = model.tick[k];
            double w = 100.0 * heavy(k) * q.pays(firstRow + j) * model.sign[k];
            if (model.kind[k] == PlanCalmModel.PLACE) {
                onPlace[i][t] += w;
            } else if (model.kind[k] == PlanCalmModel.RAW) {
                onPlace[i][t] += w;
                onMove[i][t] += path.clamped[i][t] ? 0.0 : w * model.slows[t];
            } else if (model.kind[k] == PlanCalmModel.REACH) {
                onPlace[i][t + 1] += w;
                onSpeed[i][t + 1] += w;
            } else {
                onMove[i][t] += w;
            }
        }
        for (int i = 0; i < 2; i++) {
            double place = onPlace[i][n];
            double speed = onSpeed[i][n];
            for (int t = n - 1; t >= 0; t--) {
                boolean stops = model.hit[i][t] != 0;
                double goes = path.clamped[i][t] || stops ? 0.0 : model.slows[t];
                double move = onMove[i][t] + goes * ((model.stuck[i][t] ? 0.0 : place) + model.drag[t] * speed);
                grad[i][t] = move;
                place = (stops ? 0.0 : place) + onPlace[i][t];
                speed = (path.keeps[i][t] ? move : 0.0) + onSpeed[i][t];
            }
        }
    }

    private static final double STAYS = 10.0;
    private static final double SQUARE = 0.001;
    private static final double JERK = 0.0025;
    private static final double EASE = 1.0e-5;

    private void frame() {
        model.forget();
        model.freeze(place);
        model.firm();
        if (!SETTLED) {
            return;
        }
        model.run(baseYaw, baseSet, path);
        model.learn(basePlayed, path);
        model.run(baseYaw, baseSet, path);
        for (int k = 0; k < model.count; k++) {
            if (path.miss[k] > 0.0 && path.miss[k] < NEAR) {
                model.limit[k] -= path.miss[k] + 1.0e-9;
            }
        }
    }

    private static final boolean SETTLED = Boolean.parseBoolean(System.getProperty("pkc.shapes.settled", "true"));
    private static final double NEAR = 5.0e-4;
    private double[] baseYaw;
    private int[] baseSet;
    private FastPlayer[] basePlayed;

    private boolean land(Draft now) {
        double[][] around = {path.place[0].clone(), path.place[1].clone()};
        double[][] was = place;
        place = around;
        frame();
        model.run(now.seen(), now.set, path);
        model.hold(path);
        boolean done = false;
        int[] sign = new int[n];
        int[] peak = new int[n];
        spans(now, sign, peak);
        price = LAND_PRICE;
        String how = "";
        for (int turn = 0; turn < LANDS && !task.over(); turn++) {
            fit(now, 6);
            if (now.miss > 10.0 * CLOSE) {
                break;
            }
            int[] keys = pressed(now.set);
            float[] yaws = floats(now);
            FastPlayer[] played = play(keys, yaws);
            how = String.format(Locale.ROOT, " %.6f/%d", now.miss, model.breaks(played));
            if (task.goal.reached(played[n]) && task.lands(keys, yaws)) {
                landed++;
                baseYaw = now.seen();
                baseSet = now.set.clone();
                basePlayed = played;
                for (int t = 0; t <= n; t++) {
                    place[0][t] = played[t].posX;
                    place[1][t] = played[t].posZ;
                }
                double worth = task.worth(keys, yaws);
                if (TRACED) {
                    note.append(String.format(Locale.ROOT, " LANDS turn %d worth %.2f", turn, worth));
                }
                if (worth < bestWorth) {
                    bestWorth = worth;
                    bestKeys = keys;
                    bestYaws = yaws;
                    better.take(keys, yaws);
                }
                done = true;
                break;
            }
            model.learn(played, path);
            model.tighten(played, path);
            model.run(now.seen(), now.set, path);
        }
        if (TRACED && !done) {
            note.append(" no landing").append(how);
            if (shown++ < 4) {
                FastPlayer[] played = play(pressed(now.set), floats(now));
                int b = model.breaks(played);
                for (int t = Math.max(1, b - 3); b > 0 && t <= Math.min(n, b + 1); t++) {
                    note.append(String.format(Locale.ROOT, "%n      t%d played %.5f %.5f y %.4f g%b  model %.5f %.5f  route %.5f %.5f y %.4f g%b", t, played[t].posX, played[t].posZ, played[t].posY, played[t].onGround, path.place[0][t], path.place[1][t], trace[t].posX, trace[t].posZ, trace[t].posY, trace[t].onGround));
                }
                for (int k = 0; k < model.count; k++) {
                    if (path.miss[k] > -1.0e-3) {
                        note.append(String.format(Locale.ROOT, "%n      kind %d tick %d axis %d sign %.0f limit %.4f miss %.6f", model.kind[k], model.tick[k], model.axis[k], model.sign[k], model.limit[k], path.miss[k]));
                    }
                }
            }
        }
        if (!done) {
            place = was;
        }
        frame();
        fit(now, 0);
        return done;
    }

    private int[] pressed(int[] set) {
        int[] out = new int[n];
        for (int t = 0; t < n; t++) {
            out[t] = routeKeys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, set[t]);
        }
        return out;
    }

    private float[] floats(Draft now) {
        float[] out = new float[n];
        double before = from;
        float last = (float) from;
        for (int t = 0; t < n; t++) {
            boolean stands = Math.abs(now.yaw[t] - before) < 1.0e-9;
            last = stands ? last : (float) now.yaw[t];
            out[t] = now.flick[t] == 0.0 ? last : (float) (now.yaw[t] + now.flick[t]);
            before = now.yaw[t];
        }
        return out;
    }

    private static double[] doubles(float[] yaws) {
        double[] out = new double[yaws.length];
        for (int t = 0; t < out.length; t++) {
            out[t] = yaws[t];
        }
        return out;
    }

    private static int[] sets(int[] keys) {
        int[] out = new int[keys.length];
        for (int t = 0; t < out.length; t++) {
            out[t] = PlanCalmModel.setOf(keys[t]);
        }
        return out;
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(task.worldAt(0));
        FastPlayer p = task.origin();
        FastPlayer[] out = new FastPlayer[n + 1];
        out[0] = p.copy();
        for (int t = 0; t < n; t++) {
            p.yaw = yaws[t];
            movement.world(task.worldAt(t));
            movement.tick(p, keys[t]);
            out[t + 1] = p.copy();
        }
        return out;
    }

    static boolean leaps(int keys) {
        return (keys & FastMovement.JUMP) != 0;
    }
}

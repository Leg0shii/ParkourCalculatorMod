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
    private static final double FAR_OFF = 0.5;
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
    private ShapeQuad quad;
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
        if (!open()) {
            return;
        }
        Random random = new Random(Long.getLong("pkc.shapes.seed", 7L));
        if (System.getProperty("pkc.shapes.look") != null) {
            look();
            System.out.println(note);
            return;
        }
        int run = 0;
        for (; !task.over(); run++) {
            if (TRACED) {
                note.append("\nRUN ").append(run);
            }
            run(run, random);
        }
        if (TRACED) {
            System.out.println(note.append(String.format(Locale.ROOT, "%nruns %d laid %d %d ms solved %d %d ms landed %d best %.2f", run, laid, layTime / 1000000L, solved, fitTime / 1000000L, landed, bestWorth)));
        }
    }

    private boolean open() {
        n = task.ticks();
        routeKeys = task.keys();
        routeYaws = task.yaws();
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
        quad = new ShapeQuad(2 * n);
        line = new double[n];
        lean = new int[n];
        sine = new float[ShapePlan.BINS];
        cosine = new float[ShapePlan.BINS];
        for (int y = 0; y < ShapePlan.BINS; y++) {
            sine[y] = (float) Math.sin((from + y * ShapePlan.BIN) * RAD);
            cosine[y] = (float) Math.cos((from + y * ShapePlan.BIN) * RAD);
        }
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
        model.freeze(place);
        model.run(yaw, set, path);
        for (int i = 0; i < 2; i++) {
            System.arraycopy(path.thrust[i], 0, given[i], 0, n);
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

    private void run(int run, Random random) {
        Draft now = kept == null ? raw() : kept.copy();
        kept = kept == null ? now : kept;
        if (run == 0) {
            show(now);
        }
        double[] taste = new double[9];
        Draft least = now;
        double hot = run == 0 ? HEAT * 2.0 : HEAT;
        double began = task.spentNanos();
        double span = (run == 0 ? FIRST_SHARE : LATER_SHARE) * task.coreNanos;
        for (int turn = 0; !task.over(); turn++) {
            double part = (task.spentNanos() - began) / span;
            if (part >= 1.0) {
                break;
            }
            double heat = hot * Math.pow(0.05, part);
            price = SOFT_PRICE * Math.pow(HARD, part);
            now.merit = now.rate + price * now.off;
            for (int s = 0; s < 9; s++) {
                taste[s] = SET_PRICE[s] * 2.0 * random.nextDouble();
            }
            if (random.nextDouble() < BACK_HOME) {
                now = kept.copy();
                now.merit = now.rate + price * now.off;
            }
            Draft next;
            String what;
            double pick = random.nextDouble();
            double stiff = 1000.0 * Math.pow(STIFFER, random.nextDouble());
            if (pick < LAYS * DUALS) {
                stiff = 100.0 * Math.pow(30.0, random.nextDouble());
                next = priced(now, stiff, taste);
                what = "dual";
            } else if (pick < LAYS) {
                aim(now, stiff, 0.03 * Math.pow(40.0, random.nextDouble()));
                if (pick < 0.7 * LAYS) {
                    int length = 1 + random.nextInt(10);
                    int first = random.nextInt(n);
                    int s = random.nextInt(9);
                    for (int t = first; t < Math.min(n, first + length); t++) {
                        lean[t] = s;
                    }
                }
                next = lay(stiff, 0.5 + random.nextDouble(), taste);
                Arrays.fill(lean, -1);
                what = "prox";
            } else {
                next = moved(now, random);
                what = "move";
            }
            if (next == null) {
                continue;
            }
            fit(next, FITS);
            tell(what, turn, stiff, next);
            if (next.merit < now.merit - heat * Math.log(1.0 - random.nextDouble()) - 1.0e-6) {
                now = next;
            }
            if (next.rate < kept.rate - 0.01 && next.miss < SOFT_CLOSE) {
                Draft last = next.copy();
                price = ROW_PRICE;
                fit(last, FITS);
                if (last.miss < CLOSE && last.rate < kept.rate - 0.01 && land(last)) {
                    kept = last;
                    now = last;
                }
            }
        }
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
        Draft next = lay(stiff, 1.0, taste);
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
    private static final double STIFFER = Double.parseDouble(System.getProperty("pkc.shapes.stiffer", "3000"));
    private static final double BACK_HOME = Double.parseDouble(System.getProperty("pkc.shapes.home", "0.03"));
    private int shown;
    private int[] lean;

    private void look() {
        try {
            List<String> rows = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(System.getProperty("pkc.shapes.look")));
            Draft at = new Draft();
            at.yaw = new double[n];
            at.set = new int[n];
            at.flick = new double[n];
            double before = from;
            for (int t = 0; t < n; t++) {
                String[] f = rows.get(t).trim().split(" ");
                before += PlanCalm.wrap(Double.parseDouble(f[1]) - before);
                at.yaw[t] = before;
                at.set[t] = PlanCalmModel.setOf(Integer.parseInt(f[0]));
            }
            fit(at, 0);
            show(at);
            for (double stiff = 600.0; stiff < 1.0e5; stiff *= 3.0) {
                aim(at, stiff, 0.0);
                Draft next = lay(stiff, 1.0, SET_PRICE);
                Draft same = next.copy();
                same.miss = -1;
                same.rate = plan.total;
                show(same);
                price = 500.0;
                fit(next, 20);
                show(next);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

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

    private Draft lay(double stiff, double worth, double[] taste) {
        laid++;
        long begun = System.nanoTime();
        double[] v = new double[2];
        for (int t = 0; t < n; t++) {
            float[] price = plan.price[t];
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
                    price[y] += (float) away(t, from + y * ShapePlan.BIN);
                }
            }
        }
        Draft out = new Draft();
        List<ShapePlan.Turn> turns = plan.lay(worth);
        layTime += System.nanoTime() - begun;
        out.yaw = ShapePlan.facing(from, turns, n);
        out.spans = spanned(turns);
        out.flick = new double[n];
        out.set = keys(out.yaw, out.flick, stiff, taste);
        return out;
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

    private int[] keys(double[] yaw, double[] flick, double stiff, double[] taste) {
        double[][] cost = new double[n + 1][18];
        int[][] by = new int[n + 1][18];
        int[][] snap = new int[n + 1][18];
        Arrays.fill(cost[0], 1.0e18);
        cost[0][(model.sprintsAtStart ? 9 : 0)] = 0.0;
        double[] v = new double[2];
        for (int t = 0; t < n; t++) {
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
        for (int i = 1; i < 18; i++) {
            at = cost[n][i] < cost[n][at] ? i : at;
        }
        int[] out = new int[n];
        for (int t = n; t > 0; t--) {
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
            int until = Math.min(j + 1 == turns.size() ? n : turns.get(j + 1).from, turn.until() + WIDER);
            first = Math.max(first, out.isEmpty() ? 0 : out.get(out.size() - 1).until);
            out.add(new Span(first, until, turn.amount > 0.0 ? 1 : -1, turn.from + turn.ticks / 2));
        }
        return out;
    }

    private void spans(Draft now, int[] sign, int[] peak) {
        Arrays.fill(sign, 0);
        Arrays.fill(peak, -1);
        for (Span span : now.spans) {
            for (int t = span.from; t < span.until; t++) {
                sign[t] = span.sign;
                peak[t] = span.peak;
            }
        }
    }

    private double[] suited(double[] yaw, List<Span> spans) {
        double[] out = new double[n];
        double at = from;
        double before = from;
        double lost = 0.0;
        int j = 0;
        for (int t = 0; t < n; t++) {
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
            int t = random.nextInt(n);
            for (int i = 0; i < n && !model.jumps[t]; i++) {
                t = (t + 1) % n;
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
        List<Span> spans = new ArrayList<Span>(now.spans);
        int j = spans.isEmpty() ? -1 : random.nextInt(spans.size());
        if (j < 0 || pick > 0.88) {
            int length = 2 + random.nextInt(8);
            int first = random.nextInt(Math.max(1, n - 1));
            int until = Math.min(n, first + length);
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
            int least = j == 0 ? 0 : spans.get(j - 1).until;
            int most = j + 1 == spans.size() ? n : spans.get(j + 1).from;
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
            first = Math.max(least, Math.min(n - 1, first));
            until = Math.min(most, until);
            if (until <= first) {
                return null;
            }
            spans.set(j, new Span(first, until, a.sign, peak));
        }
        next.spans = spans;
        next.yaw = suited(now.yaw, spans);
        return next;
    }

    private boolean rekeyed(Draft next, Random random) {
        double[] v = new double[2];
        double most = 0.0;
        int best = -1;
        int bestSet = 0;
        double scale = Math.pow(10.0, -random.nextDouble());
        for (int t = 0; t < n; t++) {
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
        int until = Math.min(n, best + (random.nextInt(3) == 0 ? 1 + random.nextInt(5) : 1));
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
        ShapeQuad q = quad;
        int[] spot = new int[n];
        int vars = 0;
        for (int t = 0; t < n; t++) {
            spot[t] = sign[t] != 0 ? vars++ : -1;
        }
        int[] snap = new int[n];
        for (int t = 0; t < n; t++) {
            snap[t] = now.flick[t] != 0.0 ? vars++ : -1;
        }
        if (vars == 0) {
            return null;
        }
        q.begin(vars);
        double[] was = new double[n];
        for (int t = 0; t < n; t++) {
            was[t] = now.yaw[t] - (t == 0 ? from : now.yaw[t - 1]);
        }
        for (int t = 0; t < n; t++) {
            int a = spot[t];
            int b = t == 0 ? -1 : spot[t - 1];
            double prior = t == 0 ? 0.0 : was[t - 1];
            if (a >= 0) {
                q.hess[a][a] += 2.0 * SQUARE + EASE;
                q.pull[a] += 2.0 * SQUARE * was[t] + 0.01 * sign[t];
            }
            if (t > 0) {
                double c = was[t] - prior;
                if (a >= 0) {
                    q.hess[a][a] += 2.0 * JERK;
                    q.pull[a] += 2.0 * JERK * c;
                }
                if (b >= 0) {
                    q.hess[b][b] += 2.0 * JERK;
                    q.pull[b] -= 2.0 * JERK * c;
                }
                if (a >= 0 && b >= 0) {
                    q.hess[a][b] -= 2.0 * JERK;
                }
            }
            if (a < 0) {
                continue;
            }
            q.row(sign[t] * was[t], SHAPE_PRICE)[a] = -sign[t];
            double way = t <= peak[t] ? 1.0 : -1.0;
            double c = way * sign[t] * (was[t] - (b >= 0 && peak[t - 1] == peak[t] ? prior : 0.0));
            if (b >= 0 && peak[t - 1] == peak[t] && t > 0) {
                double[] row = q.row(c, SHAPE_PRICE);
                row[a] = -way * sign[t];
                row[b] = way * sign[t];
            }
        }
        for (int t = 0; t < n; t++) {
            if (snap[t] >= 0) {
                q.hess[snap[t]][snap[t]] += 2.0 * BEND;
                q.pull[snap[t]] += 2.0 * BEND * (now.flick[t] - Math.signum(now.flick[t]) * SNAP);
            }
        }
        int firstRow = q.count;
        int[] rowOf = new int[model.count];
        int used = 0;
        for (int k = 0; k < model.count; k++) {
            if (path.miss[k] < -FAR_OFF) {
                continue;
            }
            rowOf[used++] = k;
            model.slope(k, path, line, pull);
            double heavy = 100.0 * heavy(k);
            double[] row = q.row(-heavy * path.miss[k], price / 100.0);
            double sum = 0.0;
            for (int t = n - 1; t >= 0; t--) {
                sum += line[t];
                if (snap[t] >= 0) {
                    row[snap[t]] = heavy * line[t];
                }
                if (spot[t] >= 0) {
                    row[spot[t]] = heavy * sum;
                }
            }
        }
        for (int t = 0; t < n; t++) {
            if (low[t] == Double.NEGATIVE_INFINITY) {
                continue;
            }
            double mid = 0.5 * (low[t] + high[t]);
            double lean = PlanCalm.wrap(now.yaw[t] - mid);
            double room = 0.5 * (high[t] - low[t]);
            if (Math.abs(lean) < room - 30.0) {
                continue;
            }
            double way = Math.signum(lean);
            double[] row = q.row(room - way * lean, BAND_PRICE);
            for (int s = 0; s <= t; s++) {
                if (spot[s] >= 0) {
                    row[spot[s]] = way;
                }
            }
        }
        boolean good = q.solve();
        fitTime += System.nanoTime() - begun;
        if (!good) {
            return null;
        }
        grad = new double[2][n];
        double[] reach = new double[n];
        for (int j = 0; j < used; j++) {
            double w = 100.0 * heavy(rowOf[j]) * q.pays(firstRow + j);
            if (w < 1.0e-3) {
                continue;
            }
            Arrays.fill(reach, 0.0);
            gain(rowOf[j], reach);
            double[] g = grad[model.axis[rowOf[j]]];
            for (int t = 0; t < n; t++) {
                g[t] += w * reach[t];
            }
        }
        double[] out = new double[2 * n];
        double at = 0.0;
        double most = 0.0;
        for (int t = 0; t < n; t++) {
            at += spot[t] >= 0 ? q.x[spot[t]] : 0.0;
            out[t] = at;
            most = Math.max(most, Math.abs(at));
        }
        double cut = most > trust ? trust / most : 1.0;
        for (int t = 0; t < n; t++) {
            out[t] = now.yaw[t] + cut * out[t];
            out[n + t] = snap[t] >= 0 ? cut * q.x[snap[t]] : 0.0;
        }
        return out;
    }

    private static final double SQUARE = 0.001;
    private static final double JERK = 0.0025;
    private static final double EASE = 1.0e-5;

    private boolean land(Draft now) {
        double[][] around = {path.place[0].clone(), path.place[1].clone()};
        model.forget();
        model.freeze(around);
        model.firm();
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
        model.forget();
        model.freeze(place);
        model.run(now.seen(), now.set, path);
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

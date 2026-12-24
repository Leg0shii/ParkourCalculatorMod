package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;

import java.util.Arrays;

final class WholeCalmSmoother implements RouteSmoother {

    static boolean TRACE = Boolean.getBoolean("lc.trace");
    private static final int LANDS = 8;
    private static final int CELL_TURNS = 12;
    private static final double CLOSE = 1.0e-6;
    private static final double FINE = 1.0e-5;

    private Task task;
    private Better better;
    private PlanCalmModel model;
    private FastPlayer origin;
    private int[] given;
    private int n;
    private WholeCalmSolver solver;
    private WholeCalmKeys chooser;
    private WholeCalmFlow flow;
    private RouteCells cells;
    private Way best;

    static final class Way {
        double[] yaw;
        int[] set;
        int[] keys;
        float[] yaws;
        double score;
        PlanCalmModel.Path path;
    }

    @Override
    public void smooth(Task task, Better better) {
        this.task = task;
        this.better = better;
        n = task.ticks();
        origin = task.origin();
        boolean windows = RouteChainCalm.covers(n);
        int turns = Integer.getInteger("lc.turns", 2);
        for (int turn = 0; turn < turns && !task.over(); turn++) {
            long from = task.spentNanos();
            long share = (task.coreNanos - from) / (turns - turn);
            until = from + (long) (SEED * share);
            int[] keys = best == null || !windows ? task.keys() : best.keys;
            float[] yaws = best == null || !windows ? task.yaws() : best.yaws;
            PlanCalm.Result seed = seed(keys, yaws, turn);
            until = from + share;
            if (seed != null && seed.found) {
                double score = RouteStyle.whole(origin, seed.yaws, seed.keys, play(seed.keys, seed.yaws));
                say("SEED style " + score + " after " + task.spentNanos() / 1.0e9);
                if (best == null || score < best.score) {
                    best = new Way();
                    best.keys = seed.keys;
                    best.yaws = seed.yaws;
                    best.score = score;
                    better.take(seed.keys, seed.yaws);
                }
                keys = seed.keys;
                yaws = seed.yaws;
            }
            plans = turn > 0 || seed != null && seed.found ? 0 : Integer.getInteger("lc.plans", 3);
            begin(keys, yaws);
            say("TURN " + turn + " ends at " + (best == null ? -1.0 : best.score) + " after " + task.spentNanos() / 1.0e9);
        }
    }

    private long until;

    private boolean over() {
        return task.over() || task.spentNanos() > until;
    }

    private void begin(int[] keys, float[] yaws) {
        given = keys;
        FastPlayer[] trace = play(given, yaws);
        model = new PlanCalmModel(task.world, task.worlds, trace, given, yaws, task.rect);
        if (!model.gap.isEmpty()) {
            say("gap " + model.gap);
            return;
        }
        model.viaTick = task.viaTick;
        model.via = task.via;
        double[][] place = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        Way raw = new Way();
        raw.yaw = new double[n];
        raw.set = new int[n];
        double at = origin.yaw;
        for (int t = 0; t < n; t++) {
            at += PlanCalm.wrap(yaws[t] - at);
            raw.yaw[t] = at;
            raw.set[t] = PlanCalmModel.setOf(given[t]);
        }
        model.freeze(place);
        sides = model.rows();
        solver = new WholeCalmSolver(model, origin.yaw, origin.turnRate);
        chooser = new WholeCalmKeys(model, origin.yaw, origin.turnRate);
        cells = new RouteCells(model);
        free();
        model.run(raw.yaw, raw.set, solver.path);
        say("rows " + model.count + " missed " + solver.path.missed);
        first(raw);
    }

    private int plans;
    private static final double SEED = Double.parseDouble(System.getProperty("lc.seeds", "0.5"));

    private PlanCalm.Result seed(int[] keys, float[] yaws, int turn) {
        if (SEED <= 0.0) {
            return null;
        }
        long nanos = until - task.spentNanos();
        if (RouteChainCalm.covers(keys.length)) {
            RouteChainCalm.Config windows = new RouteChainCalm.Config();
            windows.threads = 1;
            windows.nanos = nanos;
            windows.quietNanos = nanos;
            windows.cancelled = this::over;
            return new RouteChainCalm(task, keys, windows).calm(keys, yaws);
        }
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = nanos;
        config.seed = 1000L * turn;
        config.viaTick = task.viaTick;
        config.via = task.via;
        config.cancelled = this::over;
        return PlanCalm.solve(task.world, task.worlds, task.origin(), keys, yaws, task.goal, task.rect, config);
    }

    private void first(Way raw) {
        flow = new WholeCalmFlow(model, solver.path);
        flow.loose = 0.001;
        model.held = null;
        model.run(raw.yaw, raw.set, solver.path);
        rawPath = model.new Path();
        model.run(raw.yaw, raw.set, rawPath);
        say("raw misses " + rawPath.missed);
        free();
        WholeCalmBand.Pace pace = new WholeCalmBand.Pace();
        pace.steps = 15;
        pace.end = 1.0e-4;
        boolean lands = flow.smooth(1024.0, 4.0, pace);
        say("flow " + lands + " missed " + flow.missed);
        Way way = new Way();
        way.yaw = raw.yaw.clone();
        way.set = raw.set.clone();
        lean = new double[2][n];
        rho = Double.parseDouble(System.getProperty("lc.rho", "30"));
        round = 0;
        Way plan = way;
        for (int turn = 0; turn < plans && !over(); turn++) {
            agree(plan, turn == 0 ? Integer.getInteger("lc.rounds", 60) : 15, Double.parseDouble(System.getProperty("lc.rate", "1.05")));
            Way next = new Way();
            next.yaw = plan.yaw.clone();
            next.set = plan.set.clone();
            settle(next, 60, 0.01);
            say("settle missed " + solver.missed + " steps " + solver.steps + " style " + style(next, solver.path) + worst(solver.path));
            if (solver.missed < 0.01) {
                pattern(next);
                settle(next, 40, 0.001);
                say("cut off missed " + solver.missed + " style " + style(next, solver.path) + worst(solver.path));
            }
            way = next;
            if (solver.missed < CLOSE) {
                break;
            }
        }
        if (solver.missed > CLOSE) {
            Way planned = way;
            way = new Way();
            way.yaw = raw.yaw.clone();
            way.set = raw.set.clone();
            solver.path = model.new Path();
            solver.next = model.new Path();
            free();
            model.rows(sides);
            model.held = null;
            model.run(way.yaw, way.set, solver.path);
            say("raw run missed " + solver.path.missed);
            pattern(way);
            model.run(way.yaw, way.set, solver.path);
            say("raw held missed " + solver.path.missed + worst(solver.path));
            settle(way, 60, Double.parseDouble(System.getProperty("lc.mu", "0.001")));
            say("raw settled missed " + solver.missed + " style " + style(way, solver.path) + worst(solver.path));
            if (solver.missed < CLOSE) {
                land(way);
            }
            for (int turn = 0; turn < 2 && !over(); turn++) {
                blend(way, planned, 0, n);
                say("blend " + turn + " missed " + solver.missed + " style " + style(way, solver.path));
            }
        }
        if (solver.missed < CLOSE) {
            land(way);
        }
        improve(way);
    }




    private void renew(Way way) {
        double was = value(way);
        PlanCalmModel.Rows rows = model.rows();
        PlanCalmModel.Rows kept = sides;
        boolean[][] held = model.held;
        PlanCalmModel.Path before = solver.path;
        solver.path = solver.next;
        solver.next = before;
        Way next = new Way();
        next.yaw = way.yaw.clone();
        next.set = way.set.clone();
        model.run(next.yaw, next.set, solver.path);
        pattern(next);
        settle(next, 30, 0.001);
        if (value(next) < was + 5.0) {
            way.yaw = next.yaw;
            return;
        }
        sides = kept;
        model.rows(rows);
        model.held = held;
        solver.next = solver.path;
        solver.path = before;
        solver.missed = before.missed;
    }

    private void blend(Way way, Way planned, int open, int shut) {
        if (over()) {
            return;
        }
        boolean differs = false;
        for (int t = open; t < shut && !differs; t++) {
            differs = way.set[t] != planned.set[t] || Math.abs(PlanCalm.wrap(way.yaw[t] - planned.yaw[t])) > 2.0;
        }
        if (!differs) {
            return;
        }
        Way next = new Way();
        next.yaw = way.yaw.clone();
        next.set = way.set.clone();
        double at = open == 0 ? origin.yaw : next.yaw[open - 1];
        for (int t = open; t < n; t++) {
            at += PlanCalm.wrap((t < shut ? planned.yaw[t] : way.yaw[t]) - at);
            next.yaw[t] = at;
            next.set[t] = t < shut ? planned.set[t] : way.set[t];
        }
        double was = value(way);
        PlanCalmModel.Path before = solver.path;
        solver.path = solver.next;
        solver.next = before;
        settle(next, 40, 0.001);
        double then = value(next);
        if (then < was) {
            way.yaw = next.yaw;
            way.set = next.set;
            renew(way);
            say("  took " + open + " " + shut + " value " + was + " to " + then + " then " + value(way));
            return;
        }
        solver.next = solver.path;
        solver.path = before;
        if (shut - open > 16) {
            int middle = (open + shut) / 2;
            blend(way, planned, open, middle);
            blend(way, planned, middle, shut);
        }
    }


    private void improve(Way way) {
        PlanCalmModel.Path wanted = model.new Path();
        java.util.Random random = new java.util.Random(Long.getLong("lc.seed", 7L));
        double[] rough = new double[n];
        hard = HARD;
        if (value(way) < OUT) {
            Way kept = new Way();
            kept.yaw = way.yaw.clone();
            PlanCalmModel.Path held = solver.path;
            solver.path = solver.next;
            solver.next = held;
            settle(way, 40, 0.001);
            if (value(way) >= OUT) {
                hard = 1.0e6;
                way.yaw = kept.yaw;
                solver.next = solver.path;
                solver.path = held;
            }
        }
        renew(way);
        double now = value(way);
        double low = now;
        keep(way);
        int taken = 0;
        int tried = 0;
        int full = 0;
        int[] wins = new int[4];
        int[] looks = new int[4];
        plain();
        WholeCalmBand.Pace pace = local();
        solver.survey(way.yaw, way.set, pace);
        double[][] prices = {solver.costate[0].clone(), solver.costate[1].clone()};
        while (!over() && tried < Integer.getInteger("lc.tries", 1000000)) {
            tried++;
            since++;
            plain();
            System.arraycopy(prices[0], 0, solver.costate[0], 0, n + 1);
            System.arraycopy(prices[1], 0, solver.costate[1], 0, n + 1);
            Way next = new Way();
            next.yaw = way.yaw.clone();
            next.set = way.set.clone();
            double weak = LOW * Math.exp(random.nextDouble() * Math.log(160.0 / LOW));
            shift = 0.03 * Math.exp(random.nextDouble() * 3.0);
            int middle = spot(way, rough, random);
            int half = 3 + (int) (27.0 * random.nextDouble() * random.nextDouble());
            int open = Math.max(0, middle - half);
            int shut = Math.min(n, middle + half + 1);
            int kind = arm(random);
            long began = System.nanoTime();
            double had = now;
            if (kind == 3) {
                int wide = 8 + (int) (50.0 * random.nextDouble());
                open = Math.max(0, middle - (int) (wide * random.nextDouble()));
                shut = Math.min(n, open + wide);
                same(next, open, shut, random);
            }
            if (kind == 0) {
                wish(wanted, weak);
                WholeCalmKeys.Taste taste = new WholeCalmKeys.Taste();
                taste.weak = weak;
                taste.stays = true;
                taste.eased = random.nextBoolean();
                chooser.choose(next.yaw, next.set, wanted, open, shut, taste);
            }
            int from = Math.max(0, open - 6 - random.nextInt(10));
            int to = Math.min(n, shut + 8 + random.nextInt(12));
            boolean fast = model.sprintsAtStart;
            for (int t = 0; t < from; t++) {
                fast = model.sprintsAfter(t, next.set[t], fast);
            }
            boolean joins = random.nextDouble() < SHUT && to < n;
            boolean runs = fast;
            boolean ran = fast;
            for (int t = from; t < to; t++) {
                runs = model.sprintsAfter(t, next.set[t], runs);
                ran = model.sprintsAfter(t, way.set[t], ran);
            }
            if (runs != ran && to < n) {
                continue;
            }
            looks[kind]++;
            signs = signs(next.yaw);
            clean(next.yaw, 0.3 * Math.exp(4.0 * random.nextDouble()));
            if (kind == 1) {
                merge(next, random, 1 + random.nextInt(2), open, shut);
            }
            System.arraycopy(signs, 0, solver.way, 0, n);
            if (kind == 2 || random.nextInt(2) == 0) {
                ease(next, random, kind == 2 ? 0.6 : 1.0);
            }
            PlanCalmModel.Path before = solver.path;
            solver.path = solver.next;
            solver.next = before;
            solver.solve(next.yaw, next.set, before, from, to, fast, joins, pace);
            double guess = guess(next, to);
            for (int deep = 0; deep < DEEP && kind % 3 == 0 && guess > now - 0.03; deep++) {
                weak = Math.min(300.0, weak * 2.0);
                shift = 0.03 * Math.exp(random.nextDouble() * 3.0);
                wish(wanted, weak);
                WholeCalmKeys.Taste taste = new WholeCalmKeys.Taste();
                taste.weak = weak;
                taste.stays = true;
                taste.eased = random.nextBoolean();
                double[] yaw = next.yaw.clone();
                int[] set = next.set.clone();
                chooser.choose(next.yaw, next.set, wanted, open, shut, taste);
                runs = fast;
                for (int t = from; t < to; t++) {
                    runs = model.sprintsAfter(t, next.set[t], runs);
                }
                if (runs != ran && to < n) {
                    next.yaw = yaw;
                    next.set = set;
                    break;
                }
                signs = signs(next.yaw);
                clean(next.yaw, 1.0);
                System.arraycopy(signs, 0, solver.way, 0, n);
                Arrays.fill(solver.rise, 0);
                if (random.nextBoolean()) {
                    ease(next, random, 1.0);
                }
                solver.solve(next.yaw, next.set, before, from, to, fast, joins, pace);
                guess = guess(next, to);
                deeps++;
            }
            double then = guess;
            double heat = -HEAT * Math.log(1.0 - random.nextDouble());
            if (joins && guess < now + heat) {
                model.run(next.yaw, next.set, solver.path);
                solver.missed = solver.path.missed;
                guess = value(next);
                then = guess;
                joined++;
            }
            boolean better = guess < now - 0.03 || guess < now + heat && guess > now + 0.03;
            if (better && !joins) {
                full++;
                settle(next, 25, FULL_MU);
                then = value(next);
                better = then < now - 1.0e-3 || then < now + heat;
                if (TRACE && full < 60) {
                    say("try " + tried + " kind " + kind + " window " + open + " " + shut + " value " + (float) now + " guess " + (float) guess + " to " + (float) then + " missed " + (float) solver.missed + " steps " + solver.steps);
                }
            }
            if (!better) {
                solver.next = solver.path;
                solver.path = before;
                spent[kind] += System.nanoTime() - began;
                continue;
            }
            taken++;
            wins[kind]++;
            joinsWon += joins ? 1 : 0;
            way.yaw = next.yaw;
            way.set = next.set;
            if (solver.missed < 1.0e-4 && (best == null || then < best.score - 0.5)) {
                land(way);
            } else if (taken % 4 == 0) {
                renew(way);
            }
            plain();
            solver.survey(way.yaw, way.set, pace);
            prices[0] = solver.costate[0].clone();
            prices[1] = solver.costate[1].clone();
            now = value(way);
            if (now < low) {
                gained[kind] += Math.min(20.0, low - now);
                low = now;
                keep(way);
                since = 0;
            }
            spent[kind] += System.nanoTime() - began;
            if (low < OUT && now > low + 1.0e-9 && (now >= OUT || since > STALE)) {
                restore(way);
                solver.survey(way.yaw, way.set, pace);
                prices[0] = solver.costate[0].clone();
                prices[1] = solver.costate[1].clone();
                now = value(way);
                since = 0;
            }
        }
        if (!task.over() && (best == null || now < best.score - 0.01)) {
            until += 100000000L;
            land(way);
        }
        say("tried " + tried + " looks " + Arrays.toString(looks) + " deeps " + deeps + " joined " + joined + " full " + full + " won " + joinsWon + " taken " + taken + " " + Arrays.toString(wins) + " spent " + Arrays.toString(spent) + " gained " + Arrays.toString(gained) + " value " + now + " low " + low);
    }

    private static final int KINDS = Integer.getInteger("lc.kinds", 4);

    private void same(Way way, int open, int shut, java.util.Random random) {
        int set = random.nextInt(3);
        boolean flicks = set > 0 && random.nextBoolean();
        int wide = 3 + random.nextInt(10);
        double[][] place = solver.path.place;
        double at = open == 0 ? origin.yaw : way.yaw[open - 1];
        double before = way.yaw[shut - 1];
        for (int t = open; t < shut; t++) {
            int from = Math.max(0, t - wide);
            int to = Math.min(n, t + wide + 1);
            double x = place[0][to] - place[0][from];
            double z = place[1][to] - place[1][from];
            double heads = x * x + z * z < 1.0e-6 ? way.yaw[t] : Angles.deg(Math.atan2(-x, z));
            way.set[t] = flicks && model.jumps[t] ? 0 : set;
            at += PlanCalm.wrap(heads - PlanCalmModel.SIDE[way.set[t]] - at);
            way.yaw[t] = at;
        }
        double turns = 360.0 * Math.rint((at - before) / 360.0);
        for (int t = shut; t < n; t++) {
            way.yaw[t] += turns;
        }
    }

    private static final int STALE = Integer.getInteger("lc.stale", 60);
    private int since;
    private final double[] gained = new double[4];
    private final double[] spent = new double[4];
    private Way kept;
    private PlanCalmModel.Rows keptSides;
    private PlanCalmModel.Rows keptRows;
    private boolean[][] keptHeld;

    private int arm(java.util.Random random) {
        double sum = 0.0;
        double[] worth = new double[KINDS];
        for (int k = 0; k < KINDS; k++) {
            worth[k] = (gained[k] + 1.0) / (spent[k] + 2.0e7);
            sum += worth[k];
        }
        double at = random.nextDouble() * 1.3 * sum;
        for (int k = 0; k < KINDS; k++) {
            at -= worth[k];
            if (at < 0.0) {
                return k;
            }
        }
        return random.nextInt(KINDS);
    }

    private void keep(Way way) {
        kept = new Way();
        kept.yaw = way.yaw.clone();
        kept.set = way.set.clone();
        keptSides = sides;
        keptRows = model.rows();
        keptHeld = model.held == null ? null : new boolean[][]{model.held[0].clone(), model.held[1].clone()};
    }

    private void restore(Way way) {
        way.yaw = kept.yaw.clone();
        way.set = kept.set.clone();
        sides = keptSides;
        model.rows(keptRows);
        model.held = keptHeld == null ? null : new boolean[][]{keptHeld[0].clone(), keptHeld[1].clone()};
        model.run(way.yaw, way.set, solver.path);
        solver.missed = solver.path.missed;
    }

    private int deeps;
    private int joined;
    private int joinsWon;
    private static final double SHUT = Double.parseDouble(System.getProperty("lc.shut", "0.5"));

    private double guess(Way next, int to) {
        return style(next, solver.path) + (to < n ? solver.tail() : 0.0) + (solver.missed > FINE ? OUT : 0.0) + 20000.0 * solver.missed;
    }

    private WholeCalmBand.Pace local() {
        WholeCalmBand.Pace pace = new WholeCalmBand.Pace();
        pace.steps = Integer.getInteger("lc.steps", 25);
        pace.first = Double.parseDouble(System.getProperty("lc.lmu", "1e-3"));
        pace.damp = 0.01;
        pace.cap = hard;
        return pace;
    }

    private double hard = Double.parseDouble(System.getProperty("lc.first", "1e6"));
    private static final double HEAT = Double.parseDouble(System.getProperty("lc.heat", "0.5"));
    private static final double LOW = Double.parseDouble(System.getProperty("lc.low", "1"));
    private static final int DEEP = Integer.getInteger("lc.deep", 3);
    private static final double OUT = 1.0e6;
    private static final double FULL_MU = Double.parseDouble(System.getProperty("lc.fmu", "1e-2"));
    private static final double HARD = Double.parseDouble(System.getProperty("lc.hard", "1e5"));


    private void plain() {
        Arrays.fill(solver.way, 0);
        Arrays.fill(solver.rise, 0);
    }

    private int[] signs(double[] yaw) {
        int[] sign = new int[n];
        int last = 0;
        for (int t = 0; t < n; t++) {
            double d = yaw[t] - (t == 0 ? origin.yaw : yaw[t - 1]);
            sign[t] = Math.abs(d) > 0.05 ? d > 0.0 ? 1 : -1 : last;
            last = sign[t];
        }
        for (int t = n - 2; t >= 0; t--) {
            sign[t] = sign[t] == 0 ? sign[t + 1] : sign[t];
        }
        return sign;
    }

    private int[] signs;

    private void clean(double[] yaw, double small) {
        for (boolean again = true; again; ) {
            again = false;
            double least = small;
            int at = -1;
            int until = -1;
            for (int from = 0; from < n; ) {
                int to = from + 1;
                while (to < n && signs[to] == signs[from]) {
                    to++;
                }
                double mass = Math.abs(yaw[to - 1] - (from == 0 ? origin.yaw : yaw[from - 1]));
                if (mass < least && to - from < n) {
                    least = mass;
                    at = from;
                    until = to;
                }
                from = to;
            }
            if (at >= 0) {
                Arrays.fill(signs, at, until, -signs[at]);
                again = true;
            }
        }
    }

    private void merge(Way way, java.util.Random random, int count, int open, int shut) {
        int[] sign = signs;
        for (int turn = 0; turn < count; turn++) {
            int at = -1;
            int until = -1;
            double least = Double.MAX_VALUE;
            for (int from = 0; from < n; ) {
                int to = from + 1;
                while (to < n && sign[to] == sign[from]) {
                    to++;
                }
                double mass = (1.0 + Math.abs(way.yaw[to - 1] - (from == 0 ? origin.yaw : way.yaw[from - 1]))) * -Math.log(1.0 - random.nextDouble());
                if (mass < least && to > open && from < shut) {
                    least = mass;
                    at = from;
                    until = to;
                }
                from = to;
            }
            Arrays.fill(sign, at, until, -sign[at]);
        }
    }

    private void ease(Way way, java.util.Random random, double share) {
        int[] sign = signs;
        for (int from = 0; from < n; ) {
            int to = from + 1;
            while (to < n && sign[to] == sign[from]) {
                to++;
            }
            if (random.nextDouble() < share) {
                int peak = from;
                double most = 0.0;
                for (int t = from; t < to; t++) {
                    double d = Math.abs(way.yaw[t] - (t == 0 ? origin.yaw : way.yaw[t - 1])) * (0.7 + 0.3 * random.nextDouble());
                    if (d > most) {
                        most = d;
                        peak = t;
                    }
                }
                for (int t = from + 1; t < to; t++) {
                    solver.rise[t] = t <= peak ? sign[from] : -sign[from];
                }
            }
            from = to;
        }
    }

    private double value(Way way) {
        double sum = 0.0;
        for (int k = 0; k < model.count; k++) {
            sum += Math.max(0.0, solver.path.miss[k]);
        }
        return style(way, solver.path) + (sum > FINE ? OUT : 0.0) + 20000.0 * sum;
    }

    private void wish(PlanCalmModel.Path wanted, double weak) {
        PlanCalmModel.Path path = solver.path;
        for (int i = 0; i < 2; i++) {
            System.arraycopy(path.place[i], 0, wanted.place[i], 0, n + 1);
        }
        double most = 0.0;
        for (int t = 0; t < n; t++) {
            double unit = flow.size(t) / (2.0 * weak);
            most = Math.max(most, unit * Math.sqrt(solver.costate[0][t] * solver.costate[0][t] + solver.costate[1][t] * solver.costate[1][t]));
        }
        double share = Math.min(1.0, shift / Math.max(1.0e-12, most)) / (2.0 * weak);
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                double unit = flow.size(t);
                wanted.thrust[i][t] = path.thrust[i][t] - unit * unit * share * solver.costate[i][t];
            }
        }
        shifted = most;
    }

    private double shifted;
    private double shift;

    private int spot(Way way, double[] rough, java.util.Random random) {
        double sum = 0.0;
        double before = origin.yaw;
        double was = 0.0;
        for (int t = 0; t < n; t++) {
            double d = way.yaw[t] - before;
            rough[t] = 0.05 + 0.02 * Math.abs(d) + 0.03 * Math.abs(d - was) + (t > 0 ? RouteStyle.switches(PlanCalmModel.SETS[way.set[t - 1]], PlanCalmModel.SETS[way.set[t]]) : 0.0);
            before = way.yaw[t];
            was = d;
        }
        for (int k = 0; k < model.count; k++) {
            double miss = solver.path.miss[k];
            for (int t = Math.max(0, model.tick[k] - 15); miss > CLOSE && t < Math.min(n, model.tick[k] + 3); t++) {
                rough[t] += Math.min(10.0, 1000.0 * miss);
            }
        }
        for (int t = 0; t < n; t++) {
            sum += rough[t];
        }
        double at = random.nextDouble() * sum;
        for (int t = 0; t < n; t++) {
            at -= rough[t];
            if (at <= 0.0) {
                return t;
            }
        }
        return n - 1;
    }

    private static WholeCalmBand.Pace quick() {
        WholeCalmBand.Pace pace = new WholeCalmBand.Pace();
        pace.steps = 15;
        pace.end = 1.0e-4;
        pace.first = 1.0e-3;
        pace.cap = Double.parseDouble(System.getProperty("lc.cap", "1e6"));
        return pace;
    }

    private double pattern(Way way) {
        if (solver.path.missed < CLOSE) {
            double[][] planned = {solver.path.place[0].clone(), solver.path.place[1].clone()};
            model.freeze(planned);
            boolean[][] keeps = {solver.path.keeps[0].clone(), solver.path.keeps[1].clone()};
            model.held = keeps;
            model.run(way.yaw, way.set, solver.path);
            if (solver.path.missed < 1.0e-4) {
                sides = model.rows();
            } else {
                say("  sides kept, new ones miss by " + solver.path.missed);
            }
        }
        model.rows(sides);
        model.forget();
        model.run(way.yaw, way.set, solver.path);
        double off = solver.path.missed;
        model.firm();
        model.hold(solver.path);
        return off;
    }

    private PlanCalmModel.Rows sides;

    private static final int PRESS = Integer.getInteger("lc.press", 1);
    private static final double NEED = Double.parseDouble(System.getProperty("lc.need", "0"));
    private static final double WEAK = Double.parseDouble(System.getProperty("lc.half", "1"));
    private static final double FULL = Double.parseDouble(System.getProperty("lc.full", "1e4"));
    private static final String REFRESH = " " + System.getProperty("lc.refresh", "0 25 40 50 60 75 90 105 120 135") + " ";
    private PlanCalmModel.Path rawPath;

    private void refresh(WholeCalmBand.Pace pace) {
        boolean[] raw = new boolean[n];
        PlanCalmModel.Path mixed = model.new Path();
        PlanCalmModel.Rows rows = model.rows();
        boolean[][] held = model.held == null ? null : new boolean[][]{model.held[0].clone(), model.held[1].clone()};
        for (int turn = 0; turn < 6; turn++) {
            model.rows(sides);
            model.forget();
            for (int i = 0; i < 2; i++) {
                System.arraycopy(flow.path.thrust[i], 0, mixed.thrust[i], 0, n);
            }
            model.drive(mixed);
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    if (raw[t]) {
                        mixed.move[i][t] = rawPath.move[i][t];
                        mixed.keeps[i][t] = rawPath.keeps[i][t];
                        mixed.clamped[i][t] = rawPath.clamped[i][t];
                    }
                }
            }
            model.firm();
            model.hold(mixed);
            flow.solve(pace);
            if (flow.missed > 1.0e-3) say("  refresh " + turn + " missed " + flow.missed + (flow.missed > 1.0e-4 ? worst(flow.path) : ""));
            for (int j = 0; j < 8 && (j < 2 || flow.offSize() > 1.0e-3 || flow.missed > 1.0e-4); j++) {
                flow.press(true);
                flow.solve(pace);
            }
            say("    over " + flow.offSize() + " at " + flow.over + " missed " + flow.missed);
            if (flow.missed < 1.0e-4) {
                return;
            }
            for (int k = 0; k < model.count; k++) {
                for (int t = Math.max(0, model.tick[k] - 15 - 15 * turn); flow.path.miss[k] > 1.0e-5 && t < Math.min(n, model.tick[k] + 2); t++) {
                    raw[t] = true;
                }
            }
        }
        if (round > 0) {
            model.rows(rows);
            model.held = held;
            flow.press(false);
            flow.solve(pace);
        }
    }

    private double[][] lean;
    private double rho;
    private int round;

    private void agree(Way way, int turns, double rate) {
        PlanCalmModel.Path from = flow.path;
        double[][] u = lean;
        flow.turn = 0.1;
        flow.bend = 0.1;
        flow.loose = 0.0;
        flow.full = FULL;
        flow.press(false);
        WholeCalmBand.Pace pace = quick();
        PlanCalmModel.Path wanted = model.new Path();
        double[] need = new double[n];
        for (int turn = 0; turn < turns && !over(); turn++) {
            if (REFRESH.indexOf(" " + round + " ") >= 0) {
                refresh(pace);
                from = flow.path;
            }
            for (int i = 0; i < 2; i++) {
                System.arraycopy(from.place[i], 0, wanted.place[i], 0, n + 1);
                for (int t = 0; t < n; t++) {
                    wanted.thrust[i][t] = from.thrust[i][t] + u[i][t] * flow.size(t) + NEED * need[t] / rho * from.thrust[i][t];
                }
            }
            WholeCalmKeys.Taste taste = new WholeCalmKeys.Taste();
            taste.weak = WEAK * rho;
            taste.eased = round > 0;
            chooser.choose(way.yaw, way.set, wanted, 0, n, taste);
            chooser.ease(way.yaw, way.set, wanted, 0, n, taste, 6);
            model.run(way.yaw, way.set, solver.next);
            for (int t = 0; t < n; t++) {
                for (int i = 0; i < 2 && flow.size(t) > 0.0; i++) {
                    double keyed = solver.next.thrust[i][t] / flow.size(t);
                    u[i][t] += from.thrust[i][t] / flow.size(t) - keyed;
                    flow.aim[i][t] = keyed - u[i][t];
                    u[i][t] /= rate;
                }
            }
            if (TRACE && turn % 5 == 4) {
                say("  round " + turn + " rho " + (float) rho + " missed " + (float) solver.next.missed + " style " + (float) style(way, solver.next));
            }
            Arrays.fill(flow.pull, rho);
            for (int j = 0; j < PRESS && (j == 0 || flow.offSize() > 1.0e-3); j++) {
                flow.solve(pace);
                for (int t = 0; t < n; t++) {
                    need[t] = flow.need(t);
                }
                flow.press(true);
            }
            from = flow.path;
            rho *= rate;
            round++;
        }
        say("agree flow over " + flow.offSize() + " at " + flow.over + " missed " + flow.missed + " missed " + solver.next.missed + " style " + style(way, solver.next));
    }

    private void free() {
        model.forget();
        boolean[][] all = new boolean[2][n];
        Arrays.fill(all[0], true);
        Arrays.fill(all[1], true);
        model.held = all;
    }

    private boolean settle(Way way, int steps, double first) {
        WholeCalmBand.Pace pace = new WholeCalmBand.Pace();
        pace.steps = steps;
        pace.first = first;
        pace.damp = 0.01;
        pace.cap = hard;
        return solver.solve(way.yaw, way.set, pace);
    }

    private boolean land(Way way) {
        double off = pattern(way);
        cells.remember();
        for (int turn = 0; turn < LANDS && !over(); turn++) {
            boolean ok = settle(way, 40, 1.0e-3);
            say(" land " + turn + " cut off by " + off + " solved " + ok + " missed " + solver.missed + " steps " + solver.steps + (solver.missed > CLOSE ? worst(solver.path) : ""));
            if (solver.missed > CLOSE) {
                if (!model.guards(solver.path) && turn > 2) {
                    return false;
                }
                continue;
            }
            Way out = new Way();
            out.yaw = way.yaw.clone();
            out.set = way.set.clone();
            out.keys = new int[n];
            out.yaws = new float[n];
            for (int t = 0; t < n; t++) {
                out.keys[t] = given[t] & ~PlanCalmModel.MOVES | model.keysOf(t, way.set[t]);
                out.yaws[t] = (float) way.yaw[t];
            }
            FastPlayer[] played = rounded(out);
            if (played[n] != null && task.goal.reached(played[n]) && model.breaks(played) == 0 && model.passesVia(played)) {
                out.score = RouteStyle.whole(origin, out.yaws, out.keys, played);
                say(" LANDED style " + out.score);
                if (best == null || out.score < best.score) {
                    best = out;
                    better.take(out.keys, out.yaws);
                }
                return true;
            }
            model.guards(solver.path);
            model.tighten(played, solver.path);
        }
        return false;
    }

    private FastPlayer[] rounded(Way out) {
        model.track(out.yaws, out.set, solver.path, 0);
        int[] moved = new int[n];
        FastPlayer[] played = null;
        for (int turn = 0; turn < CELL_TURNS; turn++) {
            model.known(out.yaws, 0, 0);
            model.run(out.yaw, out.set, solver.next);
            int changes = cells.fix(out.yaws, played, solver.next, moved);
            if (played != null && changes == 0) {
                break;
            }
            played = play(out.keys, out.yaws);
            if (played[n] != null && task.goal.reached(played[n]) && model.breaks(played) == 0) {
                break;
            }
        }
        model.known(null, 0, 0);
        return played;
    }

    private double style(Way way, PlanCalmModel.Path path) {
        int[] keys = new int[n];
        for (int t = 0; t < n; t++) {
            keys[t] = given[t] & ~PlanCalmModel.MOVES | model.keysOf(t, way.set[t]);
        }
        return RouteStyle.whole(origin.yaw, origin.turnRate, way.yaw, keys, path.place);
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(task.worldAt(0));
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.world(task.worldAt(t));
            movement.tick(p, keys[t]);
            out[t + 1] = p.copy();
        }
        return out;
    }


    private void ticks(Way way, PlanCalmModel.Path path, int from, int to) {
        for (int t = from; t < to && TRACE; t++) {
            System.out.printf("   t%d set %d %s%s size %.4f of %.4f head %.1f yaw %.1f move %.4f %.4f place %.4f %.4f keeps %b %b%n", t, way.set[t], model.jumps[t] ? "J" : " ", model.ground[t] ? "G" : " ",
                    Math.hypot(path.thrust[0][t], path.thrust[1][t]), flow.size(t), Math.toDegrees(Math.atan2(-path.thrust[0][t], path.thrust[1][t])), way.yaw[t], path.move[0][t], path.move[1][t], path.place[0][t + 1], path.place[1][t + 1], path.keeps[0][t], path.keeps[1][t]);
        }
    }

    private String worst(PlanCalmModel.Path path) {
        StringBuilder out = new StringBuilder();
        boolean[] seen = new boolean[model.count];
        for (int j = 0; j < 3; j++) {
            int most = -1;
            for (int k = 0; k < model.count; k++) {
                most = !seen[k] && (most < 0 || path.miss[k] > path.miss[most]) ? k : most;
            }
            seen[most] = true;
            out.append(String.format(" [%d %s%d sign %.0f limit %.4f miss %.1e hit %d]", model.tick[most], "PLACE RAW MOVE REACH".split(" ")[model.kind[most]], model.axis[most], model.sign[most], model.limit[most], path.miss[most], model.hit[model.axis[most]][Math.min(n - 1, model.tick[most])]));
        }
        return out.toString();
    }

    private void say(String line) {
        if (TRACE) {
            System.out.printf("%7.1f ms %s%n", task.spentNanos() / 1.0e6, line);
        }
    }
}

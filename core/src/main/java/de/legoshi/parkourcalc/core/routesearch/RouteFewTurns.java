package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.TurnSmooth;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;

public final class RouteFewTurns {

    private static final double SUM_ROOM = 1.02;
    private static final double SOFT_TURN = 20.0;
    private static final double SAME_TURN = 1.0e-3;
    private static final double TURN_MARGIN = 0.01;
    private static final double SAME_HEIGHT = 1.0e-7;
    private static final double SAME_SCORE = 1.0e-9;
    private static final double WIDE = 1.0e6;
    private static final double BEND = 0.2;
    private static final double OVER = 500.0;
    private static final double DOUBTFUL = 0.05;
    private static final double SHORTER = 0.3;
    private static final double LONGEST_STEP = 25.0;
    private static final double[] STIFFS = {1.0e5, 1.0e7, 1.0e9};
    private static final double[] HOPELESS = {0.05, 2.0e-3, 5.0e-4};
    private static final int[] STEPS = {8, 8, 10};
    private static final int LANDINGS = 4;
    private static final int SHIFT = 3;
    private static final int MOST_PUTS = 3;
    private static final int PATIENCE = 800;
    private static final int NUDGES = 40;
    private static final int[] NUDGE = {1, 1, 2, 3, 5, 9};
    private static final int SWITCH = 2;
    private static final int MOST_KEPT = 3;
    private static final double ROW_WORTH = 0.3;
    private static final double ROW_WATCH = 0.07;
    private static final double ROW_RATE = 0.2;
    private static final long SEED = 11L;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final RouteGoal goal;
    private final List<InputRow> rows;
    private final long end;
    private final BooleanSupplier cancelled;
    private final Movement189 movement;
    private final FastPlayer origin;
    private final int n;
    private final int[] keys;
    private final int[] sets;
    private final Random random = new Random(SEED);
    private FastPlayer[] trace;
    private PlanCalmModel model;
    private double mostTurn;
    private double mostSum;
    private int mostHard;
    private double mostRate;
    private int given;
    private double mostWatch;
    private boolean strict;
    private boolean steady = true;
    private int failures;
    private Line best;
    private Line kept;

    private RouteFewTurns(FastWorld world, FastWorld[] worlds, Checkpoint start, RouteGoal goal, List<InputRow> rows, long nanos,
                          BooleanSupplier cancelled) {
        this.world = world;
        this.worlds = worlds;
        this.goal = goal;
        this.rows = rows;
        this.cancelled = cancelled;
        end = System.nanoTime() + nanos;
        movement = Movement189.on(world);
        origin = ((FastSimulator.State) start).player.copy();
        n = rows.size();
        keys = new int[n];
        sets = new int[n];
        for (int t = 0; t < n; t++) {
            keys[t] = pressed(rows.get(t));
            sets[t] = PlanCalmModel.setOf(keys[t]);
        }
    }

    public static List<InputRow> fewer(FastWorld world, FastWorld[] worlds, Checkpoint start, RouteGoal goal, List<InputRow> rows,
                                       long nanos, BooleanSupplier cancelled) {
        if (rows == null || rows.size() < 2) {
            return null;
        }
        return new RouteFewTurns(world, worlds, start, goal, rows, nanos, cancelled).run();
    }

    private static final class Line {
        double[] yaw;
        boolean[] turns;
        FastPlayer[] played;
        float[] facing;
        PlanCalmModel.Path path;

        int count() {
            int out = 0;
            for (boolean turn : turns) {
                out += turn ? 1 : 0;
            }
            return out;
        }
    }

    private boolean spent() {
        return System.nanoTime() > end || cancelled.getAsBoolean();
    }

    private List<InputRow> run() {
        Line first = given();
        if (first.count() < 2 || !goal.reached(RouteProbe.read(at(trace[n])))) {
            return null;
        }
        allow(first);
        if (!replays(first)) {
            return null;
        }
        best = first;
        prepare();
        kept = first;
        sparser();
        strict = true;
        sparser();
        turnBack();
        sparser();
        while (!spent() && shuffled()) {
            sparser();
        }
        turnBack();
        List<InputRow> out = kept.count() < first.count() ? written(kept) : null;
        return out != null && lands(out) ? out : null;
    }

    private void sparser() {
        boolean gained = true;
        while (gained && !spent()) {
            gained = pass();
        }
    }

    private void hold(boolean value) {
        if (steady != value) {
            steady = value;
            if (model != null) {
                rebase();
            }
        }
    }

    private void turnBack() {
        if (best != kept) {
            best = kept;
            if (model != null) {
                rebase();
            }
        }
    }

    private void take(Line next) {
        best = next;
        if (next.count() < kept.count() && calm(next.yaw)) {
            kept = next;
        }
        if (model != null) {
            rebase();
        }
    }

    private Line given() {
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(new FastSimulator.State(origin));
        trace = new FastPlayer[n + 1];
        trace[0] = origin.copy();
        Line out = new Line();
        out.yaw = new double[n];
        out.turns = new boolean[n];
        float before = origin.yaw;
        double unwound = before;
        for (int t = 0; t < n; t++) {
            sim.applyInput(rows.get(t));
            float yaw = sim.player().yaw;
            unwound += Math.IEEEremainder(yaw - before, 360.0);
            out.yaw[t] = unwound;
            out.turns[t] = yaw != before;
            before = yaw;
            movement.world(worldAt(t));
            sim.tick();
            trace[t + 1] = sim.player().copy();
        }
        trace[0].speed = rows.get(0).getSpeedAmplifier();
        trace[0].jumpBoost = rows.get(0).getJumpBoostAmplifier();
        trace[0].slowness = rows.get(0).getSlownessAmplifier();
        return out;
    }

    private void allow(Line line) {
        double most = 0.0;
        double sum = 0.0;
        double before = origin.yaw;
        for (double yaw : line.yaw) {
            double d = Math.abs(yaw - before);
            most = Math.max(most, d);
            sum += d;
            mostHard += d > SOFT_TURN ? 1 : 0;
            before = yaw;
        }
        mostTurn = Math.max(most, SOFT_TURN);
        mostSum = sum * SUM_ROOM;
        mostRate = rate(line.yaw) + sum * (SUM_ROOM - 1.0);
        given = line.count();
        mostWatch = watch(line.yaw) + SAME_SCORE;
    }

    private double rate(double[] yaw) {
        return PlanCalm.rate(origin.yaw, floats(yaw));
    }

    private static float[] floats(double[] yaw) {
        float[] out = new float[yaw.length];
        for (int t = 0; t < out.length; t++) {
            out[t] = (float) yaw[t];
        }
        return out;
    }

    private double watch(double[] yaw) {
        return TurnSmooth.watch(origin.yaw, floats(yaw));
    }

    private boolean allowed(double[] yaw) {
        double sum = 0.0;
        int hard = 0;
        double before = origin.yaw;
        for (double y : yaw) {
            double d = Math.abs(y - before);
            if (d > mostTurn + SAME_TURN) {
                return false;
            }
            sum += d;
            hard += d > SOFT_TURN ? 1 : 0;
            before = y;
        }
        if (sum > mostSum || hard > mostHard) {
            return false;
        }
        if (!strict) {
            return nervous(yaw) < nervous(best.yaw);
        }
        return calm(yaw) || !calm(best.yaw) && watch(yaw) < watch(best.yaw);
    }

    private double nervous(double[] yaw) {
        return watch(yaw) + ROW_WORTH * rows(yaw);
    }

    private int rows(double[] yaw) {
        int out = 0;
        double before = origin.yaw;
        for (double y : yaw) {
            out += y != before ? 1 : 0;
            before = y;
        }
        return out;
    }

    private boolean calm(double[] yaw) {
        int spared = given - rows(yaw);
        return watch(yaw) <= mostWatch + ROW_WATCH * spared && rate(yaw) <= mostRate + ROW_RATE * spared;
    }

    private FastWorld worldAt(int t) {
        return worlds == null ? world : worlds[Math.min(t, worlds.length - 1)];
    }

    private static FastSimulator at(FastPlayer p) {
        FastSimulator sim = new FastSimulator(null);
        sim.restoreCheckpoint(new FastSimulator.State(p));
        return sim;
    }

    private void play(Line line) {
        FastPlayer p = origin.copy();
        line.played = new FastPlayer[n + 1];
        line.facing = new float[n];
        line.played[0] = trace[0];
        for (int t = 0; t < n; t++) {
            InputRow row = rows.get(t);
            p.speed = row.getSpeedAmplifier();
            p.jumpBoost = row.getJumpBoostAmplifier();
            p.slowness = row.getSlownessAmplifier();
            if (line.turns[t]) {
                float turn = FacingTurn.to(p.yaw, (float) line.yaw[t]);
                p.yaw += turn;
                line.facing[t] = turn;
            }
            movement.world(worldAt(t));
            movement.tick(p, keys[t]);
            line.played[t + 1] = p.copy();
            FastPlayer q = trace[t + 1];
            if (p.onGround != q.onGround || p.collidedHorizontally != q.collidedHorizontally || p.medium != q.medium
                    || Math.abs(p.posY - q.posY) > SAME_HEIGHT) {
                return;
            }
        }
    }

    private boolean replays(Line line) {
        play(line);
        FastPlayer last = line.played[n];
        return last != null && last.onGround == trace[n].onGround && last.collidedHorizontally == trace[n].collidedHorizontally
                && last.medium == trace[n].medium && Math.abs(last.posY - trace[n].posY) <= SAME_HEIGHT
                && goal.reached(RouteProbe.read(at(last)));
    }

    private void prepare() {
        AABB r = goal.region();
        double[] rect = {finite(r.min.x, origin.posX - WIDE), finite(r.max.x, origin.posX + WIDE),
                finite(r.min.z, origin.posZ - WIDE), finite(r.max.z, origin.posZ + WIDE)};
        float[] yaws = new float[n];
        for (int t = 0; t < n; t++) {
            yaws[t] = (float) best.yaw[t];
        }
        PlanCalmModel made = new PlanCalmModel(world, worlds, trace, keys, yaws, rect);
        if (!made.gap.isEmpty()) {
            return;
        }
        model = made;
        rebase();
        if (best.path.missed > DOUBTFUL) {
            model = null;
        }
    }

    private static double finite(double v, double fallback) {
        return Double.isInfinite(v) || Double.isNaN(v) ? fallback : v;
    }

    private void rebase() {
        double[][] place = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            place[0][t] = best.played[t].posX;
            place[1][t] = best.played[t].posZ;
        }
        best.path = model.new Path();
        model.forget();
        model.freeze(place);
        model.run(best.yaw, sets, best.path);
        model.learn(best.played, best.path);
        model.run(best.yaw, sets, best.path);
        if (steady) {
            model.hold(best.path);
            model.run(best.yaw, sets, best.path);
        }
        for (int k = 0; k < model.count; k++) {
            model.limit[k] -= Math.max(0.0, best.path.miss[k]);
        }
        model.run(best.yaw, sets, best.path);
    }

    private boolean pass() {
        boolean gained = runs();
        for (int size = Math.max(1, best.count() / 2); size > 0; size /= 2) {
            List<Integer> ticks = smallestFirst();
            for (int from = 0; from < ticks.size(); from += size) {
                if (spent()) {
                    return false;
                }
                boolean[] turns = best.turns.clone();
                for (int t : ticks.subList(from, Math.min(ticks.size(), from + size))) {
                    turns[t] = false;
                }
                gained |= attempt(turns);
            }
        }
        return gained;
    }

    private boolean runs() {
        boolean gained = false;
        for (int from = 0; from < n; from++) {
            int until = from;
            while (until < n && best.turns[until]) {
                until++;
            }
            for (int keep = 1; keep <= MOST_KEPT && until - from > keep && !spent(); keep++) {
                if (attempt(largest(from, until, keep))) {
                    gained = true;
                    break;
                }
            }
            from = until;
        }
        return gained;
    }

    private boolean[] largest(int from, int until, int keep) {
        boolean[] turns = best.turns.clone();
        Arrays.fill(turns, from, until, false);
        for (int i = 0; i < keep; i++) {
            int most = -1;
            for (int t = from; t < until; t++) {
                if (!turns[t] && (most < 0 || turn(t) > turn(most))) {
                    most = t;
                }
            }
            turns[most] = true;
        }
        return turns;
    }

    private double turn(int t) {
        return Math.abs(best.yaw[t] - (t == 0 ? origin.yaw : best.yaw[t - 1]));
    }

    private List<Integer> smallestFirst() {
        List<Integer> out = new ArrayList<Integer>();
        final double[] size = new double[n];
        for (int t = 0; t < n; t++) {
            size[t] = turn(t);
            if (best.turns[t]) {
                out.add(t);
            }
        }
        out.sort((a, b) -> Double.compare(size[a], size[b]));
        return out;
    }

    private boolean shuffled() {
        for (int idle = 0; idle < PATIENCE && !spent(); idle++) {
            int count = best.count();
            if (count < 2) {
                return false;
            }
            int[] at = new int[count];
            int k = 0;
            for (int t = 0; t < n; t++) {
                if (best.turns[t]) {
                    at[k++] = t;
                }
            }
            int size = 2 + (int) (random.nextDouble() * random.nextDouble() * (count - 1));
            int one = random.nextInt(count - size + 1);
            boolean[] turns = best.turns.clone();
            for (int i = 0; i < size; i++) {
                turns[at[one + i]] = false;
            }
            int from = Math.max(0, at[one] - SHIFT);
            int until = Math.min(n - 1, at[one + size - 1] + SHIFT);
            int puts = 1 + random.nextInt(Math.min(size - 1, MOST_PUTS));
            for (int i = 0; i < puts; i++) {
                turns[from + random.nextInt(until - from + 1)] = true;
            }
            if (attempt(turns)) {
                return true;
            }
        }
        return false;
    }

    private boolean attempt(boolean[] turns) {
        if (tried(turns)) {
            failures = 0;
            return true;
        }
        if (++failures % SWITCH == 0) {
            hold(!steady);
        }
        return false;
    }

    private boolean tried(boolean[] turns) {
        Line next = new Line();
        next.turns = turns;
        if (model == null) {
            return guess(next);
        }
        next.yaw = gathered(turns, best.yaw);
        next.path = model.new Path();
        boolean learned = false;
        for (int landing = 0; landing < LANDINGS; landing++) {
            if (!fit(next, landing > 0) || !allowed(next.yaw)) {
                break;
            }
            if (replays(next)) {
                take(next);
                return true;
            }
            if (landing == 0 || landing == LANDINGS - 1) {
                Line nudged = nudged(next);
                if (nudged != null && allowed(nudged.yaw)) {
                    take(nudged);
                    return true;
                }
            }
            if (!learned && !steady) {
                model.hold(next.path);
            }
            learned = true;
            model.learn(next.played, next.path);
            model.tighten(next.played, next.path);
        }
        if (learned) {
            rebase();
        }
        return false;
    }

    private Line nudged(Line from) {
        int depth = depth(from);
        int first = depth;
        double[] yaw = from.yaw;
        int[] at = new int[n];
        int count = 0;
        for (int t = 0; t < n && t < depth; t++) {
            if (from.turns[t]) {
                at[count++] = t;
            }
        }
        for (int i = 0; count > 0 && i < NUDGES && !spent(); i++) {
            Line next = new Line();
            next.turns = from.turns;
            next.path = from.path;
            next.yaw = yaw.clone();
            for (int k = 1 + random.nextInt(2); k > 0; k--) {
                double by = NUDGE[random.nextInt(NUDGE.length)] * (random.nextBoolean() ? FacingTurn.CELL : -FacingTurn.CELL);
                int t = at[random.nextInt(count)];
                do {
                    next.yaw[t++] += by;
                } while (t < n && !from.turns[t]);
            }
            if (replays(next)) {
                return next;
            }
            int reached = depth(next);
            if (reached >= depth) {
                depth = reached;
                yaw = next.yaw;
            } else if (i > NUDGES / 2 && depth == first) {
                return null;
            }
        }
        return null;
    }

    private int depth(Line line) {
        int t = 0;
        while (t < n && line.played[t + 1] != null) {
            t++;
        }
        return t;
    }

    private boolean guess(Line next) {
        for (int way = 0; way < 3; way++) {
            next.yaw = way == 0 ? gathered(next.turns, best.yaw) : held(next.turns, best.yaw, way == 1);
            if (allowed(next.yaw) && replays(next)) {
                take(next);
                return true;
            }
        }
        return false;
    }

    private double[] held(boolean[] turns, double[] yaw, boolean first) {
        double[] out = new double[n];
        double now = origin.yaw;
        for (int t = 0; t < n; t++) {
            if (turns[t]) {
                int last = t;
                while (last + 1 < n && !turns[last + 1]) {
                    last++;
                }
                now = yaw[first ? t : last];
            }
            out[t] = now;
        }
        return out;
    }

    private double[] gathered(boolean[] turns, double[] yaw) {
        double[] out = new double[n];
        for (int t = 0; t < n; ) {
            int until = t + 1;
            while (until < n && !turns[until]) {
                until++;
            }
            double sum = 0.0;
            for (int q = t; q < until; q++) {
                sum += yaw[q];
            }
            Arrays.fill(out, t, until, turns[t] ? sum / (until - t) : origin.yaw);
            t = until;
        }
        return out;
    }

    private double price(double[] yaw, PlanCalmModel.Path path, double stiff) {
        double sum = 0.0;
        double before = origin.yaw;
        for (int t = 0; t < n; t++) {
            double d = yaw[t] - before;
            if (d != 0.0) {
                double over = Math.max(0.0, Math.abs(d) - mostTurn + TURN_MARGIN);
                sum += Math.sqrt(d * d + BEND * BEND) - BEND + OVER * over * over;
            }
            before = yaw[t];
        }
        for (int k = 0; k < model.count; k++) {
            sum += path.miss[k] > 0.0 ? stiff * path.miss[k] * path.miss[k] : 0.0;
        }
        return sum;
    }

    private boolean fit(Line at, boolean warm) {
        int[] block = new int[n];
        int m = 0;
        for (int t = 0; t < n; t++) {
            m += at.turns[t] ? 1 : 0;
            block[t] = m - 1;
        }
        PlanCalmModel.Path next = model.new Path();
        double[] yaw = new double[n];
        double[] line = new double[n];
        double[] curve = new double[n];
        Step solver = new Step(m);
        double[] pull = solver.pull;
        double[] facing = new double[m];
        double[] move = solver.move;
        model.run(at.yaw, sets, at.path);
        for (int s = warm ? STIFFS.length - 1 : 0; s < STIFFS.length; s++) {
            double stiff = STIFFS[s];
            double cost = price(at.yaw, at.path, stiff);
            double damping = 1.0e-6;
            for (int step = 0; step < STEPS[s]; step++) {
                Arrays.fill(pull, 0.0);
                Arrays.fill(solver.bend, 0.0);
                Arrays.fill(solver.weight, 0.0);
                solver.count = 0;
                for (int t = 0; t < n; t++) {
                    if (block[t] >= 0) {
                        facing[block[t]] = at.yaw[t];
                    }
                }
                for (int j = 0; j < m; j++) {
                    double d = facing[j] - (j == 0 ? origin.yaw : facing[j - 1]);
                    double over = Math.max(0.0, Math.abs(d) - mostTurn + TURN_MARGIN);
                    double w = 1.0 / Math.sqrt(d * d + BEND * BEND);
                    double force = w * d + 2.0 * OVER * over * Math.signum(d);
                    w += over > 0.0 ? 2.0 * OVER : 0.0;
                    pull[j] -= force;
                    solver.bend[j] += w;
                    if (j > 0) {
                        pull[j - 1] += force;
                        solver.bend[j - 1] += w;
                        solver.beside[j] = -w;
                    }
                }
                for (int k = 0; k < model.count; k++) {
                    double miss = at.path.miss[k];
                    if (miss <= 0.0) {
                        continue;
                    }
                    model.slope(k, at.path, line, curve);
                    double[] row = solver.row(miss);
                    for (int t = 0; t < model.end(k); t++) {
                        if (block[t] >= 0) {
                            row[block[t]] += line[t];
                            solver.bend[block[t]] += Math.max(0.0, 2.0 * stiff * miss * curve[t]);
                        }
                    }
                    for (int i = 0; i < m; i++) {
                        solver.weight[i] += 2.0 * stiff * row[i] * row[i];
                    }
                }
                boolean gained = false;
                double drop = 0.0;
                double scale = 1.0;
                for (int tries = 0; tries < 5 && !gained; tries++) {
                    if (tries == 1) {
                        scale *= SHORTER;
                    } else {
                        solver.solve(2.0 * stiff, damping);
                        scale = 1.0;
                    }
                    double most = 0.0;
                    for (double v : move) {
                        most = Math.max(most, Math.abs(v));
                    }
                    scale = Math.min(scale, LONGEST_STEP / Math.max(most, LONGEST_STEP) * scale);
                    for (int t = 0; t < n; t++) {
                        yaw[t] = block[t] < 0 ? origin.yaw : at.yaw[t] + scale * move[block[t]];
                    }
                    model.run(yaw, sets, next);
                    double now = price(yaw, next, stiff);
                    if (now < cost - SAME_SCORE) {
                        drop = cost - now;
                        cost = now;
                        double[] oldYaw = at.yaw;
                        at.yaw = yaw;
                        yaw = oldYaw;
                        PlanCalmModel.Path oldPath = at.path;
                        at.path = next;
                        next = oldPath;
                        damping = Math.max(1.0e-9, damping * 0.1);
                        gained = true;
                    } else if (tries > 0) {
                        damping = Math.max(1.0e-4, damping) * 20.0;
                    }
                }
                if (!gained || drop < 1.0e-3 * cost) {
                    break;
                }
            }
            if (at.path.missed > HOPELESS[s]) {
                return false;
            }
        }
        return true;
    }

    private static final class Step {
        final int m;
        final double[] pull;
        final double[] move;
        final double[] bend;
        final double[] beside;
        final double[] weight;
        final double[] pivot;
        final double[] free;
        final double[] factor;
        double[][] rows = new double[0][];
        double[][] through = new double[0][];
        double[][] small = new double[0][];
        double[] miss = new double[0];
        double[] force = new double[0];
        int count;

        Step(int m) {
            this.m = m;
            pull = new double[m];
            move = new double[m];
            bend = new double[m];
            beside = new double[m];
            weight = new double[m];
            pivot = new double[m];
            free = new double[m];
            factor = new double[m];
        }

        double[] row(double by) {
            if (count == rows.length) {
                int size = 2 * count + 8;
                rows = Arrays.copyOf(rows, size);
                through = Arrays.copyOf(through, size);
                small = new double[size][size];
                miss = Arrays.copyOf(miss, size);
                force = new double[size];
                for (int i = count; i < size; i++) {
                    rows[i] = new double[m];
                    through[i] = new double[m];
                }
            }
            Arrays.fill(rows[count], 0.0);
            miss[count] = by;
            return rows[count++];
        }

        private void chain(double[] in, double[] out) {
            double before = 0.0;
            for (int i = 0; i < m; i++) {
                before = in[i] - factor[i] * before;
                out[i] = before;
            }
            double after = 0.0;
            for (int i = m - 1; i >= 0; i--) {
                after = out[i] * pivot[i] - (i + 1 < m ? factor[i + 1] * after : 0.0);
                out[i] = after;
            }
        }

        void solve(double stiff, double damping) {
            for (int i = 0; i < m; i++) {
                factor[i] = i == 0 ? 0.0 : beside[i] * pivot[i - 1];
                pivot[i] = 1.0 / (bend[i] + damping * (bend[i] + weight[i]) + 1.0e-9 - (i == 0 ? 0.0 : factor[i] * beside[i]));
            }
            chain(pull, free);
            for (int i = 0; i < count; i++) {
                chain(rows[i], through[i]);
                force[i] = miss[i] + dot(rows[i], free, m);
                for (int j = 0; j <= i; j++) {
                    small[i][j] = dot(rows[i], through[j], m);
                }
                small[i][i] += 1.0 / stiff + 1.0e-14 * small[i][i];
            }
            for (int i = 0; i < count; i++) {
                double[] row = small[i];
                for (int j = 0; j <= i; j++) {
                    double sum = row[j] - dot(row, small[j], j);
                    row[j] = i == j ? Math.sqrt(Math.max(sum, 1.0e-3 / stiff)) : sum / small[j][j];
                }
                force[i] = (force[i] - dot(row, force, i)) / row[i];
            }
            System.arraycopy(free, 0, move, 0, m);
            for (int i = count - 1; i >= 0; i--) {
                for (int k = i + 1; k < count; k++) {
                    force[i] -= small[k][i] * force[k];
                }
                force[i] /= small[i][i];
                for (int q = 0; q < m; q++) {
                    move[q] -= through[i][q] * force[i];
                }
            }
        }

        private static double dot(double[] a, double[] b, int size) {
            double sum = 0.0;
            for (int i = 0; i < size; i++) {
                sum += a[i] * b[i];
            }
            return sum;
        }
    }

    private List<InputRow> written(Line line) {
        List<InputRow> out = new ArrayList<InputRow>(n);
        for (int t = 0; t < n; t++) {
            InputRow row = rows.get(t).copy();
            row.setYawLocked(false);
            row.setYaw(line.facing[t] == 0.0F ? null : Float.valueOf(line.facing[t]));
            out.add(row);
        }
        return out;
    }

    private boolean lands(List<InputRow> out) {
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(new FastSimulator.State(origin));
        for (int t = 0; t < n; t++) {
            sim.applyInput(out.get(t));
            movement.world(worldAt(t));
            sim.tick();
        }
        return goal.reached(RouteProbe.read(sim));
    }

    private static int pressed(InputRow row) {
        int k = 0;
        k |= row.isKeyActive(InputRow.Key.W) ? FastMovement.W : 0;
        k |= row.isKeyActive(InputRow.Key.S) ? FastMovement.S : 0;
        k |= row.isKeyActive(InputRow.Key.A) ? FastMovement.A : 0;
        k |= row.isKeyActive(InputRow.Key.D) ? FastMovement.D : 0;
        k |= row.isKeyActive(InputRow.Key.JUMP) ? FastMovement.JUMP : 0;
        k |= row.isKeyActive(InputRow.Key.SNEAK) ? FastMovement.SNEAK : 0;
        k |= row.isKeyActive(InputRow.Key.SPRINT) ? FastMovement.SPRINT : 0;
        return k;
    }
}

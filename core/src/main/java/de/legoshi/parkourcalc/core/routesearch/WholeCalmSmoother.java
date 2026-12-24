package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.Arrays;

final class WholeCalmSmoother implements RouteSmoother {

    static boolean TRACE;
    private static final int LANDS = 8;
    private static final int CELL_TURNS = 12;
    private static final double CLOSE = 1.0e-6;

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
        given = task.keys();
        n = given.length;
        origin = task.origin();
        float[] yaws = task.yaws();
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

    private void first(Way raw) {
        flow = new WholeCalmFlow(model, solver.path);
        flow.loose = 0.001;
        model.held = null;
        model.run(raw.yaw, raw.set, solver.path);
        ticks(raw, solver.path, 0, 13);
        free();
        WholeCalmBand.Pace pace = new WholeCalmBand.Pace();
        pace.steps = 15;
        pace.end = 1.0e-4;
        boolean lands = flow.smooth(1024.0, 4.0, pace);
        say("flow " + lands + " missed " + flow.missed);
        Way way = new Way();
        way.yaw = raw.yaw.clone();
        way.set = raw.set.clone();
        agree(way, flow.path, 30, 10.0, 1.1);
        free();
        settle(way, 60, 0.01);
        say("settle missed " + solver.missed + " steps " + solver.steps + " style " + style(way, solver.path) + worst(solver.path));
        pattern(way);
        settle(way, 40, 0.001);
        say("cut off missed " + solver.missed + " style " + style(way, solver.path) + worst(solver.path));
        for (int turn = 1; turn <= 8 && solver.missed > CLOSE && !task.over(); turn++) {
            back(way, raw, 10 + 8 * turn);
            pattern(way);
            settle(way, 60, 0.001);
            if (solver.missed > CLOSE) {
                pattern(way);
                settle(way, 60, 0.001);
            }
            say("back " + turn + " missed " + solver.missed + " style " + style(way, solver.path) + worst(solver.path));
        }
        if (solver.missed < CLOSE) {
            land(way);
        }
        improve(way);
    }

    private void back(Way way, Way raw, int wide) {
        boolean[] rough = new boolean[n];
        for (int k = 0; k < model.count; k++) {
            if (solver.path.miss[k] > CLOSE) {
                for (int t = Math.max(0, model.tick[k] - wide); t < Math.min(n, model.tick[k] + 3); t++) {
                    rough[t] = true;
                }
            }
        }
        double turns = 0.0;
        for (int t = 0; t < n; t++) {
            if (rough[t]) {
                double now = t == 0 ? origin.yaw : way.yaw[t - 1];
                way.set[t] = raw.set[t];
                way.yaw[t] = now + PlanCalm.wrap(raw.yaw[t] - now);
            } else if (t > 0 && rough[t - 1]) {
                turns = way.yaw[t - 1] + PlanCalm.wrap(way.yaw[t] - way.yaw[t - 1]) - way.yaw[t];
                way.yaw[t] += turns;
            } else {
                way.yaw[t] += turns;
            }
        }
    }

    private void improve(Way way) {
        PlanCalmModel.Path wanted = model.new Path();
        java.util.Random random = new java.util.Random(7L);
        double[] rough = new double[n];
        double now = value(way);
        int taken = 0;
        int tried = 0;
        while (!task.over() && tried < Integer.getInteger("lc.tries", 1000)) {
            tried++;
            Way next = new Way();
            next.yaw = way.yaw.clone();
            next.set = way.set.clone();
            double weak = 3.0 * Math.exp(random.nextDouble() * 4.0);
            shift = 0.03 * Math.exp(random.nextDouble() * 3.0);
            int middle = spot(way, rough, random);
            int half = 3 + (int) (27.0 * random.nextDouble() * random.nextDouble());
            int open = Math.max(0, middle - half);
            int shut = Math.min(n, middle + half + 1);
            wish(wanted, weak);
            WholeCalmKeys.Taste taste = new WholeCalmKeys.Taste();
            taste.weak = weak;
            taste.stays = true;
            PlanCalmModel.Path before = solver.path;
            solver.path = solver.next;
            solver.next = before;
            double[][] prices = {solver.costate[0].clone(), solver.costate[1].clone()};
            chooser.choose(next.yaw, next.set, wanted, open, shut, taste);
            int changes = 0;
            for (int t = 0; t < n; t++) {
                changes += next.set[t] != way.set[t] ? 1 : 0;
            }
            settle(next, 30, 0.001);
            double then = value(next);
            boolean better = then < now - 1.0e-3;
            if (tried % 50 == 1 || better && tried % 5 == 0) {
                say("try " + tried + " weak " + (float) weak + " window " + open + " " + shut + " shift " + (float) shifted + " changes " + changes + " value " + (float) now + " to " + (float) then + " missed " + (float) solver.missed + " steps " + solver.steps);
            }
            if (!better) {
                solver.next = solver.path;
                solver.path = before;
                System.arraycopy(prices[0], 0, solver.costate[0], 0, n + 1);
                System.arraycopy(prices[1], 0, solver.costate[1], 0, n + 1);
                continue;
            }
            taken++;
            way.yaw = next.yaw;
            way.set = next.set;
            if (solver.missed < 1.0e-4 && (best == null || then < best.score - 0.5)) {
                land(way);
            } else {
                pattern(way);
                settle(way, 30, 0.001);
            }
            now = value(way);
        }
        say("tried " + tried + " taken " + taken + " value " + now);
    }

    private double value(Way way) {
        double sum = 0.0;
        for (int k = 0; k < model.count; k++) {
            sum += Math.max(0.0, solver.path.miss[k]);
        }
        return style(way, solver.path) + 3000.0 * sum;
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

    private void agree(Way way, PlanCalmModel.Path from, int turns, double rho, double rate) {
        double[][] u = new double[2][n];
        flow.turn = 0.1;
        flow.bend = 0.1;
        flow.loose = 0.0;
        flow.full = 1000.0;
        WholeCalmBand.Pace pace = quick();
        PlanCalmModel.Path wanted = model.new Path();
        for (int turn = 0; turn < turns && !task.over(); turn++) {
            for (int i = 0; i < 2; i++) {
                System.arraycopy(from.place[i], 0, wanted.place[i], 0, n + 1);
                for (int t = 0; t < n; t++) {
                    wanted.thrust[i][t] = from.thrust[i][t] + u[i][t] * flow.size(t);
                }
            }
            WholeCalmKeys.Taste taste = new WholeCalmKeys.Taste();
            taste.weak = rho;
            chooser.choose(way.yaw, way.set, wanted, 0, n, taste);
            model.run(way.yaw, way.set, solver.next);
            for (int t = 0; t < n; t++) {
                for (int i = 0; i < 2 && flow.size(t) > 0.0; i++) {
                    double keyed = solver.next.thrust[i][t] / flow.size(t);
                    u[i][t] += from.thrust[i][t] / flow.size(t) - keyed;
                    flow.aim[i][t] = keyed - u[i][t];
                    u[i][t] /= rate;
                }
            }
            flow.pull = rho;
            flow.solve(pace);
            from = flow.path;
            rho *= rate;
        }
        say("agree missed " + solver.next.missed + " style " + style(way, solver.next));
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
        return solver.solve(way.yaw, way.set, pace);
    }

    private boolean land(Way way) {
        double off = pattern(way);
        cells.remember();
        for (int turn = 0; turn < LANDS && !task.over(); turn++) {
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
            if (TRACE) {
                strays(played, out);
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

    private void strays(FastPlayer[] played, Way way) {
        int broke = model.breaks(played);
        int first = n;
        for (int t = 1; t <= n && first == n; t++) {
            first = played[t] == null || Math.abs(played[t].posX - solver.path.place[0][t]) > 1.0e-3 || Math.abs(played[t].posZ - solver.path.place[1][t]) > 1.0e-3 ? t : n;
        }
        for (int t = Math.max(0, first - 2); t < Math.min(n, first + 1); t++) {
            for (double[] b : model.bodies.get(t)) {
                System.out.println("   box " + t + " " + Arrays.toString(b));
            }
        }
        for (int k = 0; k < model.count; k++) {
            if (Math.abs(model.tick[k] - first) < 3) {
                System.out.println("   row " + model.tick[k] + " kind " + model.kind[k] + " axis " + model.axis[k] + " sign " + model.sign[k] + " limit " + model.limit[k]);
            }
        }
        say("  played breaks at " + broke + " flips " + model.flips(played) + " strays at " + first);
        for (int t = Math.max(1, Math.min(first, broke == 0 ? n : broke) - 2); t < Math.min(n, first + 2); t++) {
            FastPlayer p = played[t];
            FastPlayer a = model.trace[t];
            if (p != null) {
                System.out.printf("   s%d %s set %d played %.5f %.5f %.5f ground %b hit %b | plan %.5f %.5f | raw %.5f %.5f %.5f ground %b hit %b | rung %b wet %b hits %d %d clamped %b %b keeps %b %b%n", t, model.jumps[t] ? "J" : "-", way.set[t], p.posX, p.posY, p.posZ, p.onGround, p.collidedHorizontally,
                        solver.path.place[0][t], solver.path.place[1][t], a.posX, a.posY, a.posZ, a.onGround, a.collidedHorizontally, model.rung[t], model.wet[t], model.hit[0][t], model.hit[1][t], solver.path.clamped[0][t], solver.path.clamped[1][t], solver.path.keeps[0][t], solver.path.keeps[1][t]);
            }
        }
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

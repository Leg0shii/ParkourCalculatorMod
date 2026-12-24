package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ThrustCalm implements RouteSmoother {

    private static final double NONE = 1.0e18;
    private static final double[] FIRM = {1.0e6, 1.0e7, 1.0e9};
    private static final double[] WORTHS = {1.0, 1.0, 1.0};
    private static final double FIRST = Double.parseDouble(System.getProperty("pkc.thrust.first", "30000"));
    private static final double RAISE = Double.parseDouble(System.getProperty("pkc.thrust.raise", "4"));
    private static final int STEPS = Integer.getInteger("pkc.thrust.steps", 30);
    private static final double[] HOLDS = {300.0, 5000.0};
    private static final double REACH = Double.parseDouble(System.getProperty("pkc.thrust.reach", "3000"));
    private static final double[] NEARS = {1000.0, 100.0, 10000.0, 100000.0};
    private static final int DOWN = Integer.getInteger("pkc.thrust.down", 60);
    private static final int EVERY = Integer.getInteger("pkc.thrust.every", 4);
    private static final int LATER = Integer.getInteger("pkc.thrust.later", 8);
    private static final double CLOSE = 1.0e-4;
    private static final int LANDS = 4;
    private static final boolean NOTES = Boolean.getBoolean("pkc.thrust.notes");

    private Task task;
    private Better better;
    private int n;
    private int[] keys;
    private float[] yaws;
    private double worth;

    private static final class Plan {
        double[] yaw;
        int[] set;
        double missed;
        double worth;
        double style;
        double before;
        String parts;
        double[] prices;
        int tried;
        boolean landed;
    }

    @Override
    public void smooth(Task task, Better better) {
        this.task = task;
        this.better = better;
        keys = task.keys();
        yaws = task.yaws();
        n = keys.length;
        if (n == 0) {
            return;
        }
        worth = task.worth(keys, yaws);
        for (int round = 0; round < WORTHS.length && !task.over(); round++) {
            round(WORTHS[round]);
        }
    }

    private void round(double keyWorth) {
        FastPlayer origin = task.origin();
        FastPlayer[] trace = play(origin);
        PlanCalmModel model = new PlanCalmModel(task.world, task.worlds, trace, keys, yaws, task.rect);
        if (!model.gap.isEmpty()) {
            note("gap " + model.gap);
            return;
        }
        model.viaTick = task.viaTick;
        model.via = task.via;
        double[][] place = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        model.freeze(place);
        double[] yaw = new double[n];
        int[] set = new int[n];
        double before = origin.yaw;
        for (int t = 0; t < n; t++) {
            before += PlanCalm.wrap(yaws[t] - before);
            yaw[t] = before;
            set[t] = PlanCalmModel.setOf(keys[t]);
        }
        PlanCalmModel.Path path = model.new Path();
        model.run(yaw, set, path);
        model.learn(trace, path);
        model.run(yaw, set, path);
        ThrustFlow flow = new ThrustFlow(model, path, true);
        ThrustCamera camera = new ThrustCamera(model, origin.yaw, place, keyWorth);
        ThrustStep newton = new ThrustStep(model, origin.yaw, origin.turnRate);
        walk(model, flow, camera, newton, origin, yaw, set);
    }

    private List<Plan> walk(PlanCalmModel model, ThrustFlow flow, ThrustCamera camera, ThrustStep newton, FastPlayer origin, double[] yaw, int[] set) {
        List<Plan> plans = new ArrayList<Plan>();
        Set<String> seen = new HashSet<String>();
        double[][] pull = new double[2][n];
        double[][] mixed = new double[2][n];
        List<double[][]> thrusts = new ArrayList<double[][]>();
        PlanCalmModel.Path path = model.new Path();
        ThrustPrices prices = new ThrustPrices(flow.size(), REACH);
        Plan raw = plan(model, newton, origin, yaw, set, FIRST, path);
        plans.add(raw);
        note(String.format(java.util.Locale.ROOT, "raw keys style %.2f missed %.5f", raw.style, raw.missed));
        double[] excess = new double[flow.size()];
        double[] idle = new double[flow.size()];
        column(model, flow, prices, thrusts, raw, path, excess);
        int known = plans.size();
        Plan lead = null;
        double best = NONE;
        flow.excess(mixed, idle);
        for (int step = 0; step < STEPS && !task.over(); step++) {
            flow.pull(prices.price, pull);
            if (!camera.plan(pull, null, null, 0.0)) {
                note("no camera");
                break;
            }
            flow.excess(camera.thrust, excess);
            double worth = camera.cost;
            for (int k = 0; k < excess.length; k++) {
                worth -= prices.price[k] * (excess[k] - idle[k]);
            }
            thrusts.add(new double[][]{camera.thrust[0].clone(), camera.thrust[1].clone()});
            double most = 0.0;
            for (double e : excess) {
                most = Math.max(most, e);
            }
            boolean better = prices.add(excess, worth);
            boolean fresh = seen.add(Arrays.toString(camera.keys));
            Plan next = null;
            if (fresh && step >= LATER) {
                next = plan(model, newton, origin, camera.yaw, camera.keys, FIRST, path);
                plans.add(next);
            }
            if (NOTES) {
                note(String.format(java.util.Locale.ROOT, "%2d style %.2f over %.4f %s value %.3f hoped %.3f reach %.0f %s at %.2fs", step, worth, most, better ? "up" : "--", prices.value(), prices.hoped, prices.reach,
                        next == null ? "" : String.format(java.util.Locale.ROOT, "newton %.4f style %.2f missed %.5f", next.before, next.style, next.missed), task.spentNanos() / 1.0e9));
                if (next != null) {
                    model.run(next.yaw, next.set, path);
                    note("     " + words(model, next, path));
                }
            }
            for (double hold : step >= LATER ? HOLDS : new double[0]) {
                for (int i = 0; i < 2; i++) {
                    Arrays.fill(mixed[i], 0.0);
                    for (int k = 0; k < thrusts.size(); k++) {
                        for (int t = 0; t < n; t++) {
                            mixed[i][t] += prices.share(k) * thrusts.get(k)[i][t];
                        }
                    }
                }
                flow.pull(prices.price, pull);
                if (camera.plan(pull, mixed, flow.weight, hold) && seen.add(Arrays.toString(camera.keys))) {
                    Plan near = plan(model, newton, origin, camera.yaw, camera.keys, FIRST, path);
                    plans.add(near);
                    if (next == null || rank(near) < rank(next)) {
                        next = near;
                    }
                    if (NOTES) {
                        note(String.format(java.util.Locale.ROOT, "   mixed %.0f newton %.4f style %.2f missed %.5f at %.2fs", hold, near.before, near.style, near.missed, task.spentNanos() / 1.0e9));
                    }
                }
            }
            for (int k = known; k < plans.size(); k++) {
                if (plans.get(k).missed < 1.0e-3) {
                    column(model, flow, prices, thrusts, plans.get(k), path, excess);
                }
            }
            known = plans.size();
            if (next != null && rank(next) < best) {
                best = rank(next);
                lead = next;
            }
            if (step >= LATER && (step - LATER) % EVERY == EVERY - 1 && lead != null) {
                model.run(lead.yaw, lead.set, path);
                if (!flow.leans(path)) {
                    flow.lean(model, path);
                    for (int k = 0; k < thrusts.size(); k++) {
                        flow.excess(thrusts.get(k), excess);
                        prices.again(k, excess);
                    }
                    flow.excess(new double[2][n], idle);
                    prices.settle();
                    note("leans on " + lead.style + " " + lead.missed);
                }
                lead = null;
                best = NONE;
            }
        }
        descend(model, flow, camera, newton, origin, plans, seen, path);
        return plans;
    }

    private void column(PlanCalmModel model, ThrustFlow flow, ThrustPrices prices, List<double[][]> thrusts, Plan plan, PlanCalmModel.Path path, double[] excess) {
        model.run(plan.yaw, plan.set, path);
        flow.excess(path.thrust, excess);
        if (prices.column(excess, plan.style)) {
            thrusts.add(new double[][]{path.thrust[0].clone(), path.thrust[1].clone()});
        }
    }

    private void descend(PlanCalmModel model, ThrustFlow flow, ThrustCamera camera, ThrustStep newton, FastPlayer origin, List<Plan> plans, Set<String> seen, PlanCalmModel.Path path) {
        double[][] pull = new double[2][n];
        for (int step = 0; step < DOWN && !task.over(); step++) {
            Plan from = null;
            for (Plan plan : plans) {
                if (plan.tried < NEARS.length && (from == null || rank(plan) + 1.5 * plan.tried < rank(from) + 1.5 * from.tried)) {
                    from = plan;
                }
            }
            if (from == null) {
                return;
            }
            double hold = NEARS[from.tried++];
            model.run(from.yaw, from.set, path);
            flow.lean(model, path);
            flow.pullOf(from.prices, pull);
            double[][] aim = {path.thrust[0].clone(), path.thrust[1].clone()};
            if (!camera.plan(pull, aim, flow.weight, hold) || !seen.add(Arrays.toString(camera.keys))) {
                continue;
            }
            Plan next = plan(model, newton, origin, camera.yaw, camera.keys, FIRST, path);
            plans.add(next);
            if (NOTES) {
                note(String.format(java.util.Locale.ROOT, "down %d from %.2f/%.5f hold %.0f style %.2f raw %.4f missed %.5f at %.2fs", step, from.style, from.missed, hold, next.style, next.before, next.missed, task.spentNanos() / 1.0e9));
            }
        }
    }

    private static double rank(Plan plan) {
        return plan.style + 2000.0 * plan.missed;
    }

    private Plan plan(PlanCalmModel model, ThrustStep step, FastPlayer origin, double[] yaw, int[] set, double stiff, PlanCalmModel.Path path) {
        Plan out = new Plan();
        out.yaw = yaw.clone();
        out.set = set.clone();
        model.run(out.yaw, out.set, path);
        out.before = path.missed;
        step.shape(out.yaw, out.set);
        step.refine(out.yaw, out.set, 14);
        model.run(out.yaw, out.set, path);
        int[] pressed = new int[n];
        for (int t = 0; t < n; t++) {
            pressed[t] = model.keysOf(t, out.set[t]);
        }
        out.missed = path.missed;
        out.prices = step.prices();
        out.style = RouteStyle.whole(origin.yaw, origin.turnRate, out.yaw, pressed, path.place);
        if (NOTES) {
            double[] d = new double[n];
            double was = origin.yaw;
            double turns = 0.0;
            double jerk = 0.0;
            for (int t = 0; t < n; t++) {
                d[t] = out.yaw[t] - was;
                was = out.yaw[t];
                turns += RouteStyle.SQUARE * d[t] * d[t] + RouteStyle.TRAVEL * Math.abs(d[t]) + 0.03 * Math.max(0.0, Math.abs(d[t]) - 30.0);
                double c = t == 0 ? 0.0 : d[t] - d[t - 1];
                jerk += RouteStyle.JERK * c * c + RouteStyle.CHANGE * Math.abs(c);
            }
            double keysOnly = RouteStyle.cost(0.0, 0.0, new double[n], pressed, new double[2][n + 1]);
            out.parts = String.format(java.util.Locale.ROOT, "keys %.2f turns %.2f jerk %.2f still %.2f watch %.2f rest %.2f", keysOnly, turns, jerk, RouteStill.price(d), 0.3 * EvenTurn.watch(d),
                    RouteStyle.cost(origin.yaw, origin.turnRate, out.yaw, pressed, path.place) - keysOnly - turns - jerk);
        }
        out.worth = out.style + stiff * path.missed * path.missed;
        land(model, out);
        return out;
    }

    private FastPlayer[] play(FastPlayer origin) {
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(task.world);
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

    private static double[] wrapped(double[] yaw) {
        double[] out = new double[yaw.length];
        for (int t = 0; t < out.length; t++) {
            out[t] = PlanCalm.wrap(yaw[t]);
        }
        return out;
    }

    private void land(PlanCalmModel model, Plan plan) {
        if (plan.landed || plan.missed > 5.0e-4 || plan.style > 0.98 * worth - 0.05) {
            return;
        }
        plan.landed = true;
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = 400_000_000L;
        config.cancelled = task::over;
        config.viaTick = task.viaTick;
        config.via = task.via;
        config.draftKeys = new int[n];
        config.draftYaws = new float[n];
        for (int t = 0; t < n; t++) {
            config.draftKeys[t] = PlanCalmModel.SETS[plan.set[t]];
            config.draftYaws[t] = (float) plan.yaw[t];
        }
        PlanCalm.Result out = PlanCalm.solve(task.world, task.worlds, task.origin(), keys, yaws, task.goal, task.rect, config);
        double now = out.found ? task.worth(out.keys, out.yaws) : NONE;
        if (NOTES) {
            note(plan.parts);
            note(words(model, plan, null));
            note(String.format(java.util.Locale.ROOT, "land miss %.5f worth %.2f found %b now %.2f %s at %.2fs", plan.missed, plan.style, out.found, out.found ? now : -1.0, out.note, task.spentNanos() / 1.0e9));
        }
        if (now < worth && task.lands(out.keys, out.yaws)) {
            worth = now;
            keys = out.keys;
            yaws = out.yaws;
            better.take(keys, yaws);
        }
    }

    private String words(PlanCalmModel model, Plan plan, PlanCalmModel.Path path) {
        StringBuilder out = new StringBuilder();
        double before = task.origin().yaw;
        for (int t = 0; t < n; t++) {
            out.append(' ').append("W|WA|WD|A|D|S|SA|SD|-".split("\\|")[plan.set[t]]).append(Math.round(plan.yaw[t] - before));
            before = plan.yaw[t];
        }
        return out.toString();
    }

    private static void note(String text) {
        if (NOTES) {
            System.out.println("THRUST " + text);
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ThrustCalm implements RouteSmoother {

    private static final double NONE = 1.0e18;
    private static final double[] WORTHS = {1.0, 1.0, 1.0};
    private static final int STEPS = Integer.getInteger("pkc.thrust.steps", 30);
    private static final double[] HOLDS = {300.0, 5000.0};
    private static final double REACH = Double.parseDouble(System.getProperty("pkc.thrust.reach", "3000"));
    private static final double[] NEARS = {1000.0, 100.0, 10000.0};
    private static final double DUAL_MISS = 0.35;
    private static final int EVERY = Integer.getInteger("pkc.thrust.every", 4);
    private static final boolean SPLIT = !"false".equals(System.getProperty("pkc.thrust.split"));
    private static final double[] TIGHTS = numbers("pkc.thrust.tights", "300,3000,60");
    private static final int TURNS = Integer.getInteger("pkc.thrust.turns", 10);
    private static final double TIRED = Double.parseDouble(System.getProperty("pkc.thrust.tired", "2"));
    private static final double GROW = Double.parseDouble(System.getProperty("pkc.thrust.grow", "1"));
    private static final double RAY = Double.parseDouble(System.getProperty("pkc.thrust.ray", "600"));
    private static final double RAY_GROWS = Double.parseDouble(System.getProperty("pkc.thrust.rayGrows", "2"));
    private static final double RAY_MISS = 0.3;
    private static final double LEANS = Double.parseDouble(System.getProperty("pkc.thrust.leans", "0.5"));
    private static final double SPLIT_MISS = Double.parseDouble(System.getProperty("pkc.thrust.splitMiss", "5"));
    private static final boolean NOTES = Boolean.getBoolean("pkc.thrust.notes");

    private Task task;
    private Better better;
    private int n;
    private int[] keys;
    private float[] yaws;
    private double worth;
    private FastPlayer origin;
    private PlanCalmModel model;
    private PlanCalmModel.Path path;
    private ThrustFlow flow;
    private ThrustFlow near;
    private ThrustCamera camera;
    private ThrustStep fine;
    private ThrustPrices prices;
    private double[] excess;
    private final List<Plan> plans = new ArrayList<Plan>();
    private final List<double[][]> thrusts = new ArrayList<double[][]>();
    private final Set<String> seen = new HashSet<String>();

    private static final class Plan {
        double[] yaw;
        int[] set;
        double missed;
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
        origin = task.origin();
        FastPlayer[] trace = play(origin);
        model = new PlanCalmModel(task.world, task.worlds, trace, keys, yaws, task.rect);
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
        path = model.new Path();
        model.run(yaw, set, path);
        model.learn(trace, path);
        model.run(yaw, set, path);
        flow = new ThrustFlow(model, path, true);
        near = new ThrustFlow(model, path, true);
        camera = new ThrustCamera(model, origin.yaw, place, keyWorth);
        fine = new ThrustStep(model, origin.yaw, origin.turnRate);
        plans.clear();
        seen.clear();
        thrusts.clear();
        prices = new ThrustPrices(flow.size(), REACH);
        excess = new double[flow.size()];
        Plan raw = plan(yaw, set);
        note(String.format(java.util.Locale.ROOT, "raw keys style %.2f missed %.5f", raw.style, raw.missed));
        if (SPLIT) {
            split();
        } else {
            walk();
        }
    }

    private void split() {
        double[][] none = new double[2][n];
        double[][] off = new double[2][n];
        double[][] aim = new double[2][n];
        double[][] want = new double[2][n];
        double[][] inside = new double[2][n];
        int dry = 0;
        while (!task.over()) {
            Plan from = null;
            for (Plan plan : plans) {
                if (plan.tried < TIGHTS.length && (from == null || rank(plan) + TIRED * plan.tried < rank(from) + TIRED * from.tried)) {
                    from = plan;
                }
            }
            if (from == null) {
                int had = plans.size();
                for (int more = 0; more < 6 && plans.size() == had && !task.over(); more++) {
                    wander(dry++);
                }
                if (plans.size() == had) {
                    return;
                }
                continue;
            }
            double hold = TIGHTS[from.tried++];
            model.run(from.yaw, from.set, path);
            near.lean(model, path);
            if (from.missed > 1.0e-3) {
                Arrays.fill(off[0], 0.0);
                Arrays.fill(off[1], 0.0);
            } else {
                near.pullOf(from.prices, off);
            }
            double best = from.style;
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    inside[i][t] = path.thrust[i][t];
                    off[i][t] /= 2.0 * hold * near.weight[i][t];
                }
            }
            double ray = RAY;
            for (int turn = 0; turn < TURNS && !task.over(); turn++) {
                RunGroup.check();
                for (int i = 0; i < 2; i++) {
                    for (int t = 0; t < n; t++) {
                        aim[i][t] = inside[i][t] - off[i][t];
                    }
                }
                if (!camera.plan(none, aim, near.weight, hold)) {
                    break;
                }
                for (int i = 0; i < 2; i++) {
                    for (int t = 0; t < n; t++) {
                        want[i][t] = camera.thrust[i][t] + off[i][t];
                    }
                }
                model.run(camera.yaw, camera.keys, path);
                if (path.missed < LEANS && !near.leans(path)) {
                    near.lean(model, path);
                }
                near.forget();
                near.nearest(want, inside);
                double far = 0.0;
                for (int i = 0; i < 2; i++) {
                    for (int t = 0; t < n; t++) {
                        off[i][t] = (want[i][t] - inside[i][t]) / GROW;
                        double gap = camera.thrust[i][t] - inside[i][t];
                        far += near.weight[i][t] * gap * gap;
                    }
                }
                Plan next = tryCamera(SPLIT_MISS);
                double held = hold;
                hold *= GROW;
                say(String.format(java.util.Locale.ROOT, "split %.2f/%.5f hold %.0f turn %d cost %.2f far %.4f", from.style, from.missed, held, turn, camera.cost, Math.sqrt(far)), next);
                if (next != null && next.missed < 5.0e-4 && next.style < best - 0.5) {
                    break;
                }
                if (next != null && next.missed > 1.0e-3 && next.missed < RAY_MISS && RAY > 0.0) {
                    double sum = 0.0;
                    for (int k = 0; k < model.count; k++) {
                        sum += next.prices[k];
                    }
                    if (sum > 0.0) {
                        near.pullOf(next.prices, none);
                        for (int i = 0; i < 2; i++) {
                            for (int t = 0; t < n; t++) {
                                off[i][t] += ray * none[i][t] / sum / (2.0 * hold * near.weight[i][t]);
                                none[i][t] = 0.0;
                            }
                        }
                        ray *= RAY_GROWS;
                    }
                }
            }
        }
    }

    private boolean wander(int step) {
        double[][] pull = new double[2][n];
        double[][] mixed = new double[2][n];
        flow.pull(prices.price, pull);
        if (!camera.plan(pull, null, null, 0.0)) {
            return false;
        }
        double worth = camera.style(pull, null, null, 0.0);
        flow.excess(camera.thrust, excess);
        thrusts.add(new double[][]{camera.thrust[0].clone(), camera.thrust[1].clone()});
        boolean better = prices.add(excess, worth);
        Plan dual = tryCamera(DUAL_MISS);
        say("dual " + step + (better ? " up" : " --") + String.format(java.util.Locale.ROOT, " cost %.2f value %.3f hoped %.3f reach %.0f", worth, prices.value(), prices.hoped, prices.reach), dual);
        for (int i = 0; i < 2; i++) {
            Arrays.fill(mixed[i], 0.0);
            for (int k = 0; k < thrusts.size(); k++) {
                double share = prices.share(k);
                if (share == 0.0) {
                    continue;
                }
                double[] from = thrusts.get(k)[i];
                for (int t = 0; t < n; t++) {
                    mixed[i][t] += share * from[t];
                }
            }
        }
        flow.pull(prices.price, pull);
        double hold = HOLDS[step % HOLDS.length];
        if (!task.over() && camera.plan(pull, mixed, flow.weight, hold)) {
            worth = camera.style(pull, mixed, flow.weight, hold);
            flow.excess(camera.thrust, excess);
            if (prices.column(excess, worth)) {
                thrusts.add(new double[][]{camera.thrust[0].clone(), camera.thrust[1].clone()});
            }
            say("mix  " + step + String.format(java.util.Locale.ROOT, " hold %.0f cost %.2f", hold, worth), tryCamera(NONE));
        }
        return true;
    }

    private void walk() {
        double[][] pull = new double[2][n];
        int leant = 0;
        for (int step = 0; step < STEPS && !task.over(); step++) {
            if (!wander(step)) {
                break;
            }
            descend(pull);
            if (step % EVERY == EVERY - 1) {
                Plan lead = null;
                for (int k = leant; k < plans.size(); k++) {
                    lead = lead == null || rank(plans.get(k)) < rank(lead) ? plans.get(k) : lead;
                }
                leant = plans.size();
                if (lead != null) {
                    lean(lead);
                }
            }
        }
        while (!task.over() && descend(pull)) {
            RunGroup.check();
        }
    }

    private void lean(Plan lead) {
        model.run(lead.yaw, lead.set, path);
        if (flow.leans(path)) {
            return;
        }
        flow.lean(model, path);
        for (int k = 0; k < thrusts.size(); k++) {
            flow.excess(thrusts.get(k), excess);
            prices.again(k, excess);
        }
        prices.settle();
    }

    private Plan tryCamera(double most) {
        if (!seen.add(Arrays.toString(camera.keys))) {
            return null;
        }
        if (most < NONE) {
            model.run(camera.yaw, camera.keys, path);
            if (path.missed > most) {
                return null;
            }
        }
        return plan(camera.yaw, camera.keys);
    }

    private boolean descend(double[][] pull) {
        Plan from = null;
        for (Plan plan : plans) {
            if (plan.tried < NEARS.length && (from == null || rank(plan) + 1.5 * plan.tried < rank(from) + 1.5 * from.tried)) {
                from = plan;
            }
        }
        if (from == null || task.over()) {
            return false;
        }
        double hold = NEARS[from.tried++];
        model.run(from.yaw, from.set, path);
        near.lean(model, path);
        near.pullOf(from.prices, pull);
        double[][] aim = {path.thrust[0].clone(), path.thrust[1].clone()};
        if (camera.plan(pull, aim, near.weight, hold)) {
            say("down from " + String.format(java.util.Locale.ROOT, "%.2f/%.5f hold %.0f", from.style, from.missed, hold), tryCamera(NONE));
        }
        return true;
    }

    private void say(String what, Plan plan) {
        if (NOTES) {
            note(what + (plan == null ? "" : String.format(java.util.Locale.ROOT, " fine %.4f style %.2f missed %.5f", plan.before, plan.style, plan.missed)) + String.format(java.util.Locale.ROOT, " at %.2fs", task.spentNanos() / 1.0e9));
        }
    }

    private static double rank(Plan plan) {
        return plan.style + 2000.0 * plan.missed;
    }

    private Plan plan(double[] yaw, int[] set) {
        Plan out = new Plan();
        out.yaw = yaw.clone();
        out.set = set.clone();
        model.run(out.yaw, out.set, path);
        out.before = path.missed;
        fine.shape(out.yaw, out.set);
        fine.refine(out.yaw, out.set, 14);
        model.run(out.yaw, out.set, path);
        int[] pressed = new int[n];
        for (int t = 0; t < n; t++) {
            pressed[t] = model.keysOf(t, out.set[t]);
        }
        out.missed = path.missed;
        out.prices = fine.prices();
        out.style = RouteStyle.whole(origin.yaw, origin.turnRate, out.yaw, pressed, path.place);
        if (NOTES && out.missed > 1.0e-3) {
            StringBuilder b = new StringBuilder("LEFT ");
            for (int k = 0; k < model.count; k++) {
                if (path.miss[k] > 1.0e-3) {
                    b.append(" kind").append(model.kind[k]).append("t").append(model.tick[k]).append(model.axis[k] == 0 ? "x" : "z").append(model.sign[k] > 0 ? "+" : "-").append(String.format(java.util.Locale.ROOT, "%.3f", path.miss[k]));
                }
            }
            b.append(" | priced");
            for (int k = 0; k < out.prices.length; k++) {
                if (out.prices[k] > 1.0) {
                    if (k < model.count) {
                        b.append(" kind").append(model.kind[k]).append("t").append(model.tick[k]).append(model.axis[k] == 0 ? "x" : "z").append(model.sign[k] > 0 ? "+" : "-").append(String.format(java.util.Locale.ROOT, ":%.0f", out.prices[k]));
                    } else {
                        int at = k - model.count;
                        b.append(" CUT").append(at / n == 0 ? "x" : "z").append(at % n).append(path.keeps[at / n][at % n] ? "keep" : "stop").append(String.format(java.util.Locale.ROOT, ":%.0f", out.prices[k]));
                    }
                }
            }
            b.append(" steps ").append(fine.steps);
            note(b.toString());
        }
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
        plans.add(out);
        if (out.missed < 1.0e-3) {
            flow.excess(path.thrust, excess);
            if (prices.column(excess, out.style)) {
                thrusts.add(new double[][]{path.thrust[0].clone(), path.thrust[1].clone()});
            }
        }
        land(out);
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

    private void land(Plan plan) {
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
            note(words(plan));
            note(String.format(java.util.Locale.ROOT, "land miss %.5f worth %.2f found %b now %.2f %s at %.2fs", plan.missed, plan.style, out.found, out.found ? now : -1.0, out.note, task.spentNanos() / 1.0e9));
        }
        if (now < worth && task.lands(out.keys, out.yaws)) {
            worth = now;
            keys = out.keys;
            yaws = out.yaws;
            better.take(keys, yaws);
        }
    }

    private String words(Plan plan) {
        StringBuilder out = new StringBuilder();
        double before = task.origin().yaw;
        for (int t = 0; t < n; t++) {
            out.append(' ').append("W|WA|WD|A|D|S|SA|SD|-".split("\\|")[plan.set[t]]).append(Math.round(plan.yaw[t] - before));
            before = plan.yaw[t];
        }
        return out.toString();
    }

    private static double[] numbers(String name, String usual) {
        String[] parts = System.getProperty(name, usual).split(",");
        double[] out = new double[parts.length];
        for (int k = 0; k < out.length; k++) {
            out[k] = Double.parseDouble(parts[k]);
        }
        return out;
    }

    private static void note(String text) {
        if (NOTES) {
            System.out.println("THRUST " + text);
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

public final class ThrustCalm implements RouteSmoother {

    private static final double NONE = 1.0e18;
    private static final double[] TIGHTS = numbers("pkc.thrust.tights", "300,3000,60");
    private static final int TURNS = 10;
    private static final double TIRED = 2.0;
    private static final double GROW = 1.0;
    private static final double RAY = 200.0;
    private static final double RAY_GROWS = 2.0;
    private static final double RAY_FADES = 0.8;
    private static final double RAY_MOST = 3000.0;
    private static final double RAY_MISS = 0.3;
    private static final double MOST_PULL = 2500.0;
    private static final double[] FREES = numbers("pkc.thrust.frees", "0");
    private static final int FREE_TURNS = 15;
    private static final int TAIL = 0;
    private static final double SHARP_HOLD = 2000.0;
    private static final double SHARP_GROW = 1.5;
    private static final int REFINE = 14;
    private static final double AROUND_HOLD = 1000.0;
    private static final double MOST_THRUST = 0.6;
    private static final String TURNS_OF = "c40,q40,t20";
    private static final double OTHER = 12.0;
    private static final double ALIKE = 0.75;
    private static final int SPOT_LEAST = 8;
    private static final int SPOT_MOST = 20;
    private static final int SPOT_TURNS = 6;
    private static final double SPOT_GROW = 2.0;
    private static final double SPOT_FIRM = 30.0;
    private static final int CATCHES = 16;
    private static final double[] CATCH_STAGES = numbers("pkc.thrust.catchStages", "6,20,3,40,2,60,1,150");
    private static final double CATCH_HOPE = 5.0;
    private static final double CATCH_CLOSE = 0.3;
    private static final double CATCH_ROUGH = 1.0;
    private static final double CATCH_PRICE = 2000.0;
    private static final int CATCH_TURNS = 5;
    private static final double CATCH_MISS = 5.0e-4;
    private static final double CROSS = 0.4;
    private static final double CROSS_TIRED = 0.1;
    private static final int CROSS_LOOKS = 20;
    private static final int CROSS_KEEPS = 3;
    private static final int CROSS_TURNS = 8;
    private static final double CROSS_HOLD = 150.0;
    private static final double CHANCE_WON = 2.0;
    private static final double CHANCE_LOST = 0.85;
    private static final double CHANCE_LEAST = 0.1;
    private static final double CHANCE_MOST = 4.0;
    private static final double[] SPOT_HOLDS = numbers("pkc.thrust.spotHolds", "60,300,20,1000,3000");
    private static final int PATIENT = 2;
    private static final double FRESH = 0.9;
    private static final double SPLIT_MISS = 5.0;

    double[] motion;
    double after = Double.NaN;
    Judge judge;
    double[][] rooms;
    double[] chances = chances();
    String order = TURNS_OF;
    int level;
    private Task task;
    private Better better;
    private int n;
    private int[] keys;
    private float[] yaws;
    private double worth;
    final Random random = new Random(7L);
    private long until;
    private FastPlayer origin;
    private PlanCalmModel model;
    private PlanCalmModel.Path path;
    private ThrustFlow near;
    private ThrustCamera camera;
    private ThrustCamera wide;
    private ThrustCamera sharp;
    private ThrustStep fine;
    private final List<Way> bank = new ArrayList<Way>();
    private final List<Plan> plans = new ArrayList<Plan>();
    private final Set<String> sides = new HashSet<String>();
    private double[][] crossed;
    private ThrustCatch.Way way;
    private final Set<String> seen = new HashSet<String>();

    interface Judge {
        double worth(int[] keys, float[] yaws);
    }

    private static final class Way {
        final int[] keys;
        final float[] yaws;
        final double worth;

        Way(int[] keys, float[] yaws, double worth) {
            this.keys = keys;
            this.yaws = yaws;
            this.worth = worth;
        }
    }

    private static final class Plan {
        double[] yaw;
        int[] set;
        double missed;
        double style;
        double[] prices;
        double[][] place;
        int tried;
        int crossed;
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
        if (judge == null && n > ThrustLong.WHOLE && !order.startsWith("c100")) {
            new ThrustLong().smooth(task, better);
            return;
        }
        worth = judge(keys, yaws);
        double end = 0.0;
        for (String part : order.split(",")) {
            end += Double.parseDouble(part.substring(1)) / 100.0;
            long stop = (long) (task.coreNanos * end);
            if (part.charAt(0) == 'm') {
                rounds(stop);
            } else if (part.charAt(0) == 'c') {
                catches(stop);
            } else if (part.charAt(0) == 'q') {
                quick(stop, part.length());
            } else {
                trend(stop, part.charAt(0) - 't');
            }
        }
    }

    private boolean over() {
        return task.over() || task.spentNanos() >= until;
    }

    private void keep(int[] keys, float[] yaws, double now) {
        for (int k = 0; k < bank.size(); k++) {
            Way way = bank.get(k);
            int same = 0;
            for (int t = 0; t < n; t++) {
                same += Math.abs(PlanCalm.wrap(way.yaws[t] - yaws[t])) < OTHER ? 1 : 0;
            }
            if (same > ALIKE * n) {
                if (way.worth <= now) {
                    return;
                }
                bank.remove(k--);
            }
        }
        int at = 0;
        while (at < bank.size() && bank.get(at).worth <= now) {
            at++;
        }
        bank.add(at, new Way(keys, yaws, now));
    }

    private void quick(long end, int seed) {
        long left = end - task.spentNanos();
        if (left <= 0L || task.over()) {
            return;
        }
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = left;
        config.threads = 1;
        config.seed = seed;
        config.cancelled = () -> task.over() || task.spentNanos() >= end;
        config.motion = motion;
        config.after = after;
        config.viaTick = task.viaTick;
        config.via = task.via;
        PlanCalm.Result out = PlanCalm.solve(task.world, task.worlds, task.origin(), keys, yaws, task.goal, task.rect, config);
        note(String.format(Locale.ROOT, "quick from %.2f found %b to %.2f at %.2fs", worth, out.found, out.found ? judge(out.keys, out.yaws) : -1.0, task.spentNanos() / 1.0e9));
        if (out.found) {
            offer(out.keys, out.yaws);
        }
    }

    private void trend(long end, int rank) {
        long left = end - task.spentNanos();
        if (left <= 0L || task.over()) {
            return;
        }
        RouteTrend trend = new RouteTrend(task.world, task.worlds, task.origin(), task.goal, task.rect, task::over);
        trend.via(task.viaTick, task.via);
        Way way = rank < bank.size() ? bank.get(rank) : null;
        trend.start(way == null ? keys : way.keys, way == null ? yaws : way.yaws);
        RouteTrend.Result out = trend.smooth(left, task.threads);
        note(String.format(Locale.ROOT, "trend %d of %d from %.2f best %.2f to %.2f at %.2fs", rank, bank.size(), way == null ? worth : way.worth, worth, out == null ? -1.0 : task.worth(out.keys, out.yaws), task.spentNanos() / 1.0e9));
        if (out != null) {
            offer(out.keys, out.yaws);
        }
    }

    private double judge(int[] keys, float[] yaws) {
        return judge == null ? task.worth(keys, yaws) : judge.worth(keys, yaws);
    }

    private void offer(int[] keys, float[] yaws) {
        double now = judge(keys, yaws);
        if (now < NONE && task.lands(keys, yaws)) {
            keep(keys, yaws, now);
        }
        if (now < worth && task.lands(keys, yaws)) {
            worth = now;
            this.keys = keys;
            this.yaws = yaws;
            better.take(keys, yaws);
        }
    }

    private void rounds(long until) {
        this.until = until;
        int idle = 0;
        while (idle < 3 && !over()) {
            double before = worth;
            round(1.0);
            idle = worth < before ? 0 : idle + 1;
        }
    }

    private void round(double keyWorth) {
        origin = task.origin();
        way = null;
        round(play(origin), keyWorth);
    }

    private void catches(long end) {
        if (judge != null) {
            return;
        }
        origin = task.origin();
        FastPlayer[] trace = play(origin);
        List<ThrustCatch.Way> ways = new ThrustCatch(task.world, task.worlds, trace, keys).ways(CATCHES);
        if (ways.isEmpty()) {
            return;
        }
        double before = worth;
        for (int stage = 0; stage < CATCH_STAGES.length; stage += 2) {
            int most = Math.min(ways.size(), (int) CATCH_STAGES[stage]);
            for (int k = 0; k < most && !task.over() && task.spentNanos() < end; k++) {
                until = Math.min(end, task.spentNanos() + (long) (CATCH_STAGES[stage + 1] * 1.0e6 * n / 50.0));
                way = ways.get(k);
                if (stage > 0 && way.value > CATCH_HOPE * worth) {
                    break;
                }
                round(way.trace, 1.0);
                for (Plan plan : plans) {
                    double value = plan.style + CATCH_PRICE * Math.max(0.0, plan.missed - 1.0e-5);
                    if (value < way.value) {
                        way.value = value;
                        way.yaw = plan.yaw;
                        way.set = plan.set;
                    }
                }
                note(String.format(Locale.ROOT, "catch stage %d %s value %.2f best %.2f at %.2fs", stage / 2, way.name, way.value, worth, task.spentNanos() / 1.0e9));
            }
            Collections.sort(ways, (x, y) -> Double.compare(x.value, y.value));
            if (stage > 0 && ways.get(0).value > Math.max(CATCH_CLOSE * before, CATCH_ROUGH * n)) {
                break;
            }
        }
        way = null;
    }

    private void round(FastPlayer[] trace, double keyWorth) {
        model = new PlanCalmModel(task.world, task.worlds, trace, way == null ? keys : way.keys, yaws, task.rect, null, way != null);
        if (!model.gap.isEmpty()) {
            return;
        }
        model.motion = motion;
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
        if (way != null && way.yaw != null) {
            yaw = way.yaw.clone();
            set = way.set.clone();
        }
        path = model.new Path();
        model.run(yaw, set, path);
        if (way == null) {
            model.learn(trace, path);
            model.run(yaw, set, path);
        }
        near = new ThrustFlow(model, path, true);
        wide = new ThrustCamera(model, ThrustCamera.WIDE, origin.yaw, place, keyWorth);
        sharp = new ThrustCamera(model, ThrustCamera.FINE, origin.yaw, place, keyWorth);
        camera = wide;
        fine = new ThrustStep(model, origin.yaw, origin.turnRate);
        wide.after = after;
        sharp.after = after;
        fine.after = after;
        plans.clear();
        seen.clear();
        sides.clear();
        Plan raw = plan(yaw, set);
        split();
    }

    private void split() {
        for (int k = 0; k + 1 < FREES.length && !over(); k += 2) {
            alternate(plans.get(0), FREES[k], FREES[k + 1], FREE_TURNS, true, null);
        }
        double began = worth;
        double last = worth;
        int since = 0;
        int spots = 0;
        while (!over()) {
            since = worth < last ? 0 : since + 1;
            last = worth;
            if ((since > PATIENT || spots > 0)) {
                spot(spots++);
                continue;
            }
            if (since > PATIENT && worth < FRESH * began) {
                return;
            }
            Plan from = null;
            for (Plan plan : plans) {
                if (plan.tried < TIGHTS.length && (from == null || rank(plan) + TIRED * plan.tried < rank(from) + TIRED * from.tried)) {
                    from = plan;
                }
            }
            if (from == null) {
                return;
            }
            alternate(from, TIGHTS[from.tried++], GROW, TURNS, false, null);
        }
    }

    static double[] chances() {
        double[] out = new double[SPOT_HOLDS.length];
        Arrays.fill(out, 1.0);
        return out;
    }

    private void spot(int turn) {
        if (random.nextDouble() < CROSS && cross()) {
            return;
        }
        Plan from = null;
        for (Plan plan : plans) {
            if (plan.missed < 5.0e-4 && (from == null || plan.style < from.style)) {
                from = plan;
            }
        }
        if (from == null) {
            from = plans.get(0);
        }
        double[] rough = new double[n];
        double sum = 0.0;
        double was = 0.0;
        double before = origin.yaw;
        for (int t = 0; t < n; t++) {
            double d = from.yaw[t] - before;
            before = from.yaw[t];
            rough[t] = 0.05 + RouteStyle.CHANGE * Math.abs(d - was) + RouteStyle.JERK * (d - was) * (d - was) + RouteStyle.SQUARE * d * d
                    + (t > 0 && from.set[t] != from.set[t - 1] ? 0.3 : 0.0);
            was = d;
            sum += rough[t];
        }
        double at = random.nextDouble() * sum;
        int middle = 0;
        while (middle < n - 1 && at > rough[middle]) {
            at -= rough[middle++];
        }
        int size = SPOT_LEAST + random.nextInt(SPOT_MOST - SPOT_LEAST + 1);
        int first = Math.max(0, middle - random.nextInt(size));
        double[] firm = new double[n];
        for (int t = 0; t < n; t++) {
            firm[t] = t >= first && t < first + size ? 1.0 : SPOT_FIRM;
        }
        double all = 0.0;
        for (double c : chances) {
            all += c;
        }
        double pick = random.nextDouble() * all;
        int arm = 0;
        while (arm < chances.length - 1 && pick > chances[arm]) {
            pick -= chances[arm++];
        }
        double stood = worth;
        alternate(from, SPOT_HOLDS[arm], SPOT_GROW, SPOT_TURNS, false, firm);
        chances[arm] = worth < stood ? Math.min(CHANCE_MOST, CHANCE_WON * chances[arm]) : Math.max(CHANCE_LEAST, CHANCE_LOST * chances[arm]);
    }

    private boolean cross() {
        Plan from = null;
        for (Plan plan : plans) {
            if (plan.missed < 5.0e-4 && (from == null || plan.style * (1.0 + CROSS_TIRED * plan.crossed) < from.style * (1.0 + CROSS_TIRED * from.crossed))) {
                from = plan;
            }
        }
        if (from == null) {
            from = plans.get(0);
        }
        from.crossed++;
        for (int look = 0; look < CROSS_LOOKS; look++) {
            model.freeze(from.place);
            PlanCalmModel.Rows rows = model.rows();
            double[][] place = PlanCalmCorner.across(model, from.place, random);
            if (place == null) {
                return false;
            }
            model.freeze(place);
            if (!model.same(rows) && sides.add(side(from))) {
                crossed = place;
                alternate(from, CROSS_HOLD, SPOT_GROW, CROSS_TURNS, false, null);
                crossed = null;
                return true;
            }
        }
        return false;
    }

    private String side(Plan from) {
        long sum = 1125899906842597L;
        for (int k = 0; k < model.count; k++) {
            sum = 31L * sum + model.tick[k];
            sum = 31L * sum + model.kind[k];
            sum = 31L * sum + model.axis[k];
            sum = 31L * sum + (long) model.sign[k];
            sum = 31L * sum + Math.round(1000.0 * model.limit[k]);
        }
        return Arrays.hashCode(from.set) + " " + sum;
    }

    private void alternate(Plan from, double first, double grow, int turns, boolean free, double[] firm) {
        double[][] kick = new double[2][n];
        double[][] off = new double[2][n];
        double[][] aim = new double[2][n];
        double[][] want = new double[2][n];
        double[][] inside = new double[2][n];
        double hold = first;
        near.firm = firm;
        model.freeze(crossed == null ? from.place : crossed);
        model.run(from.yaw, from.set, path);
        near.lean(model, path);
        if (from.missed < 1.0e-3 && !free && crossed == null) {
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
        for (int turn = 0; turn < turns && !over(); turn++) {
            RunGroup.check();
            boolean loose = free && turn == 0;
            if (turn == turns - TAIL) {
                double next = Math.max(hold, SHARP_HOLD);
                for (int i = 0; i < 2; i++) {
                    for (int t = 0; t < n; t++) {
                        off[i][t] *= hold / next;
                    }
                }
                hold = next;
            }
            camera = hold >= SHARP_HOLD || firm != null ? sharp : wide;
            grow = hold >= SHARP_HOLD && firm == null ? SHARP_GROW : grow;
            cap(off, hold);
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    aim[i][t] = inside[i][t] - off[i][t];
                }
            }
            if (!camera.plan(kick, loose ? null : aim, loose ? null : near.weight, loose ? 0.0 : hold)) {
                return;
            }
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    kick[i][t] *= RAY_FADES;
                    want[i][t] = camera.thrust[i][t] + off[i][t];
                }
            }
            model.run(camera.yaw, camera.keys, path);
            if (hold < AROUND_HOLD && (crossed == null || turn >= CROSS_KEEPS)) {
                model.freeze(path.place);
                model.run(camera.yaw, camera.keys, path);
            }
            near.lean(model, path);
            near.forget();
            near.nearest(want, inside);
            double far = 0.0;
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    inside[i][t] = Math.max(-MOST_THRUST, Math.min(MOST_THRUST, inside[i][t]));
                    off[i][t] = (want[i][t] - inside[i][t]) / grow;
                    double gap = camera.thrust[i][t] - inside[i][t];
                    far += near.weight[i][t] * gap * gap;
                }
            }
            Plan next = tryCamera(SPLIT_MISS);
            hold *= grow;
            if (next != null && next.missed < 5.0e-4 && next.style < best - 0.5 && !free) {
                return;
            }
            if (next != null && next.missed > 1.0e-3 && next.missed < RAY_MISS) {
                double sum = 0.0;
                for (int k = 0; k < model.count; k++) {
                    sum += next.prices[k];
                }
                if (sum > 0.0) {
                    model.run(next.yaw, next.set, path);
                    near.lean(model, path);
                    near.pullOf(next.prices, want);
                    for (int i = 0; i < 2; i++) {
                        for (int t = 0; t < n; t++) {
                            kick[i][t] += ray * want[i][t] / sum;
                        }
                    }
                    ray = Math.min(RAY_MOST, ray * RAY_GROWS);
                }
            }
        }
    }

    private void cap(double[][] off, double hold) {
        double sum = 0.0;
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                sum += near.weight[i][t] * off[i][t] * off[i][t];
            }
        }
        double size = 2.0 * hold * Math.sqrt(sum);
        if (size > MOST_PULL) {
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    off[i][t] *= MOST_PULL / size;
                }
            }
        }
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

    private static double rank(Plan plan) {
        return plan.style + 2000.0 * plan.missed;
    }

    private Plan plan(double[] yaw, int[] set) {
        Plan out = new Plan();
        out.yaw = yaw.clone();
        out.set = set.clone();
        model.run(out.yaw, out.set, path);
        model.freeze(path.place);
        model.run(out.yaw, out.set, path);
        out.place = new double[][]{path.place[0].clone(), path.place[1].clone()};
        fine.shape(out.yaw, out.set);
        fine.refine(out.yaw, out.set, REFINE);
        model.run(out.yaw, out.set, path);
        int[] pressed = new int[n];
        for (int t = 0; t < n; t++) {
            pressed[t] = model.keysOf(t, out.set[t]);
        }
        out.missed = path.missed;
        Arrays.copyOf(path.miss, model.count);
        out.prices = fine.prices();
        out.style = RouteStyle.whole(origin.yaw, origin.turnRate, out.yaw, pressed, path.place);
        plans.add(out);
        land(out);
        return out;
    }

    private FastPlayer[] play(FastPlayer origin) {
        return play(origin, keys, yaws);
    }

    private FastPlayer[] play(FastPlayer origin, int[] keys, float[] yaws) {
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

    private void caught(Plan plan) {
        if (plan.missed > CATCH_MISS) {
            return;
        }
        double[] yaw = plan.yaw.clone();
        PlanCalmModel.Rows rows = model.rows();
        int[] pressed = new int[n];
        float[] turned = new float[n];
        for (int turn = 0; turn < CATCH_TURNS && !over(); turn++) {
            for (int t = 0; t < n; t++) {
                pressed[t] = way.keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, plan.set[t]);
                turned[t] = (float) yaw[t];
            }
            if (task.lands(pressed, turned)) {
                note(String.format(Locale.ROOT, "caught %s style %.2f landed %.2f after %d at %.2fs", way.name, plan.style, judge(pressed, turned), turn, task.spentNanos() / 1.0e9));
                offer(pressed.clone(), turned.clone());
                break;
            }
            FastPlayer[] played = play(origin, pressed, turned);
            model.learn(played, path);
            model.tighten(played, path);
            fine.shape(yaw, plan.set);
            fine.refine(yaw, plan.set, REFINE);
            model.run(yaw, plan.set, path);
        }
        model.rows(rows);
    }

    private void land(Plan plan) {
        if (way != null) {
            caught(plan);
            return;
        }
        if (plan.landed || plan.missed > 5.0e-4 || plan.style > 0.98 * worth - 0.05) {
            return;
        }
        plan.landed = true;
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = 400_000_000L;
        config.cancelled = this::over;
        config.motion = motion;
        config.after = after;
        config.viaTick = task.viaTick;
        config.via = task.via;
        config.draftKeys = new int[n];
        config.draftYaws = new float[n];
        for (int t = 0; t < n; t++) {
            config.draftKeys[t] = PlanCalmModel.SETS[plan.set[t]];
            config.draftYaws[t] = (float) plan.yaw[t];
        }
        PlanCalm.Result out;
        double now;
        while (true) {
            if (rooms != null) {
                config.motion = Arrays.copyOfRange(rooms[level], 4, 8);
            }
            out = PlanCalm.solve(task.world, task.worlds, task.origin(), keys, yaws, task.goal, rooms == null ? task.rect : Arrays.copyOf(rooms[level], 4), config);
            now = out.found ? judge(out.keys, out.yaws) : NONE;
            if (!out.found || now < NONE || rooms == null || level + 1 >= rooms.length || over()) {
                break;
            }
            level++;
        }
        if (now < NONE) {
            keep(out.keys, out.yaws, now);
        }
        if (now < worth && task.lands(out.keys, out.yaws)) {
            worth = now;
            keys = out.keys;
            yaws = out.yaws;
            better.take(keys, yaws);
        }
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
    }
}

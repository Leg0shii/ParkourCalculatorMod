package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class RouteCalm implements RouteSmoother {

    static double p(String name, double usual) {
        return Double.parseDouble(System.getProperty("rc." + name, "" + usual));
    }

    static final boolean TRACE = Boolean.getBoolean("rc.trace");
    private static final int STILL = PlanCalmModel.STILL;
    private static final double[] LIKED = {0.0, 0.0, 0.0, 0.9, 0.9, 1.2, 1.2, 1.2, 0.9};
    private static final int[] MIRRORED = {0, 2, 1, 4, 3, 5, 7, 6, 8};
    private static final double CLOSE = 1.0e-3;
    private static final double HOPELESS = 1.0e-2;
    private static final double LANDED = 1.0e-4;
    private static final int LANDS = 6;
    private static final double PIN = p("pin", 50.0);
    private static final double STILLED = p("stilled", 0.01);
    private static final int CELL_TURNS = 8;
    private static final double HEAT = p("heat", 2.0);
    private static final double WARM = p("warm", 0.4);
    private static final double COOL = p("cool", 0.02);
    private static final double FIRST_PRICE = p("price", 300.0);
    private static final double LAST_PRICE = p("last", 3.0e5);
    private static final int ROUGH = (int) p("rough", 5);
    private static final double RUN = p("run", 0.4);
    private static final double CORNERS = p("corners", 0.08);
    private static final double LADDERS = p("ladders", 0.05);
    private static final int KEPT = 6;
    private static final int PARTS = 8;
    private static final double CAMERAS = p("cameras", 0.05);
    private static final double SOFTER = p("softer", 1);
    private static final double STIFF_LOW = p("stifflow", 1.5);
    private static final double STIFF_MORE = p("stiffmore", 2.0);
    private static final int EASED = (int) p("eased", 4);
    private static final double[] SOFT = {1.0e-6};
    private static final double[] GIVES = {1.0e-4, 1.0e-5, 1.0e-6, 1.0e-7};
    private static final int TURNS = (int) p("turns", 6);
    private static final int PIECES = (int) p("pieces", 30);
    private static final double FLICKS = p("flicks", 0.06);
    private static final int LOOKS = 200;
    private static final double GROW = p("grow", 1.5);
    private static final int GROWN = (int) p("grown", 9);
    private static final int FULL = (int) p("full", 3);
    private static final int STRAINS = 40;
    private static final double STRAINED = p("strained", 0.02);
    private static final int REFREEZES = (int) p("refreezes", 4);
    private static final double GAINS = p("gains", 0.97);
    private static final double LEAST_RUNS = p("leastruns", 8);
    private static final double ROUGH_RUNS = p("roughruns", 60);
    private static final double SEEN = p("seen", 0.006);
    private static final double PATIENCE = p("patience", 2.0);
    private static final double CATCHES = p("catches", 4.0);
    private static final double FIRM = 1.0e4;
    private static final int WINDOW = (int) p("window", 40);
    private static final int PUSHES = (int) p("pushes", 2);
    private static final int EDGE = (int) p("edge", 6);
    private static final int SWEEPS = (int) p("sweeps", 5);
    private static final double HIGH = p("high", 3.0);
    private static final double LOWER = p("lower", 0.4);
    private static final double PIECED = p("pieced", 0.5);
    private static final int PIECE = 16;
    private static final double RANK_PRICE = p("rank", 1.0e3);
    private static final double HALF_PRICE = p("half", 1.0e4);
    private static final double PUSHED = p("pushed", 0.5);
    private static final double SWEPT = p("swept", 0.3);
    private static final double APART = p("apart", 0.0);
    private static final double RAMPS = p("ramps", 0.5);
    private static final double STEADIES = p("steadies", 0.12);
    private static final double COMBS = p("combs", 0.35);
    private static final int COMBED = (int) p("combed", 6);
    private static final double SAME = p("same", 0.02);
    private static final double WHOLE = p("whole", 0.2);
    private static final int NEAR_BY = (int) p("nearby", 8);
    private static final double CHAINS = p("chains", 0.03);
    private static final int BREADTH = (int) p("breadth", 50);
    private static final double BREEDS = p("breeds", 0.3);
    private static final double CHAINED = p("chained", 0.3);
    private static final double EXACT = p("exact", 0.6);
    private static final double FLAT = p("flat", 0.3);
    private static final double SHRINKS = 0.7;
    private static final double[] HOLDS = {1000.0, 300.0, 30.0};
    private static final double SPLITS = p("splits", 0.6);
    private static final int SPLIT_TURNS = (int) p("splitturns", 3);
    private static final double HOLD_LOW = p("holdlow", 1.5);
    private static final double HOLD_MORE = p("holdmore", 2.0);
    private static final double SURVEY = p("survey", 0.25);

    private Task task;
    private Better better;
    private FastPlayer origin;
    private int n;
    private final Random random = new Random((long) p("seed", 5));
    private final List<Way> landed = new ArrayList<Way>();
    private final List<Way> pool = new ArrayList<Way>();
    private double best;
    private double held;
    private long gained;
    private long run;
    private long drafts;
    private long taken;
    private long cameraNanos;
    private int cameras;
    private int cameraGood;
    private int cameraBest;
    private double lastLanded;
    private boolean ladders;
    private boolean pushes;

    private final class Way {
        double[] yaw;
        int[] set;
        double style;
        double missed;
        double[][] place;
        Course course;

        double worth(double price) {
            return style + price * missed;
        }

        Way copy() {
            Way out = new Way();
            out.yaw = yaw.clone();
            out.set = set.clone();
            out.course = course;
            return out;
        }
    }

    private final class Course {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] trace;
        final PlanCalmModel model;
        final ThrustStep step;
        final PlanCalmModel.Path path;
        final PlanCalmModel.Path next;
        final RouteCells cells;
        final double[][] place;
        final Way given;
        private ThrustCamera camera;

        Course(FastPlayer[] trace, int[] keys, float[] yaws, boolean guessed) {
            this.keys = keys;
            this.yaws = yaws;
            this.trace = trace;
            model = new PlanCalmModel(task.world, task.worlds, trace, keys, yaws, task.rect, null, guessed);
            model.viaTick = task.viaTick;
            model.via = task.via;
            model.measured = true;
            step = new ThrustStep(model, origin.yaw, origin.turnRate);
            step.looks = task.looks == null ? null : task;
            path = model.new Path();
            next = model.new Path();
            cells = new RouteCells(model);
            place = new double[2][n + 1];
            for (int t = 0; t <= n; t++) {
                place[0][t] = trace[t].posX;
                place[1][t] = trace[t].posZ;
            }
            given = new Way();
            given.course = this;
            given.yaw = new double[n];
            given.set = new int[n];
            double before = origin.yaw;
            for (int t = 0; t < n; t++) {
                before += RouteStyle.wrap(yaws[t] - before);
                given.yaw[t] = before;
                given.set[t] = PlanCalmModel.setOf(keys[t]);
            }
            if (model.gap.isEmpty()) {
                model.freeze(place);
                judge(given);
            }
        }

        void judge(Way way) {
            model.run(way.yaw, way.set, path);
            rate(way, path);
        }

        void rate(Way way, PlanCalmModel.Path at) {
            way.missed = at.missed;
            way.place = new double[][]{at.place[0].clone(), at.place[1].clone()};
            int[] pressed = new int[n];
            for (int t = 0; t < n; t++) {
                pressed[t] = keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, way.set[t]);
            }
            way.style = RouteStyle.whole(origin.yaw, origin.turnRate, way.yaw, pressed, way.place);
            for (int t = 0; t < n && task.looks != null; t++) {
                way.style += ThrustStep.ASTRAY * ThrustStep.square(task.astray(t, way.yaw[t]));
            }
        }

        Way ladder(Way from) {
            CalmLadder ladder = CalmLadder.next(task, trace, keys, yaws, from.place, random);
            if (ladder == null) {
                return null;
            }
            Course other = new Course(ladder.trace, ladder.keys, yaws, true);
            if (!other.model.gap.isEmpty()) {
                return null;
            }
            Way out = from.copy();
            out.course = other;
            other.refine(out, 30);
            return out;
        }

        boolean camera(Way way, int first, int last) {
            refine(way, 1);
            if (camera == null) {
                camera = new ThrustCamera(model, ThrustCamera.WIDE, origin.yaw, way.place, 1.0);
            }
            double[][] pull = step.pull(way.yaw, way.set);
            double[][] aim = step.thrust();
            double[][] weight = new double[2][n];
            window(way, first, last);
            for (int t = 0; t < n; t++) {
                double size = Math.max(1.0e-6, aim[0][t] * aim[0][t] + aim[1][t] * aim[1][t]);
                weight[0][t] = 1.0 / size;
                weight[1][t] = 1.0 / size;
            }
            if (!camera.plan(pull, aim, weight, Math.pow(10.0, STIFF_LOW + STIFF_MORE * random.nextDouble()))) {
                return false;
            }
            follow(way, first, last);
            return true;
        }

        private void window(Way way, int first, int last) {
            boolean fast = model.sprintsAtStart;
            for (int t = 0; t < first; t++) {
                fast = model.sprintsAfter(t, way.set[t], fast);
            }
            camera.window(first, last, before(way, first), fast, last == n ? Double.NaN : way.yaw[last]);
        }

        private Way push(Way from, int first, int last) {
            Way least = from;
            for (int k = 0; k < PUSHES && least.missed > CLOSE; k++) {
                Way next = least.copy();
                model.freeze(least.place);
                step.shape(next.yaw, next.set);
                step.ease(next.yaw, next.set, SOFT, 3);
                if (!camera(next, first, last)) {
                    break;
                }
                step.shape(next.yaw, next.set);
                step.ease(next.yaw, next.set, SOFT, 6);
                refine(next, 15);
                least = next.worth(LAST_PRICE) < least.worth(LAST_PRICE) ? next : least;
            }
            return least;
        }

        private void follow(Way way, int first, int last) {
            double around = last == n ? 0.0 : 360.0 * Math.rint((camera.yaw[last - 1] - way.yaw[last]) / 360.0);
            for (int t = last; t < n; t++) {
                way.yaw[t] += around;
            }
            for (int t = first; t < last; t++) {
                if (way.set[t] != STILL) {
                    way.yaw[t] = camera.yaw[t];
                    way.set[t] = camera.keys[t] == STILL && (model.hit[0][t] != 0 || model.hit[1][t] != 0) ? way.set[t] : camera.keys[t];
                }
            }
        }

        double strain(Way from, int rounds) {
            double[] most = new double[n];
            double[] push = new double[2];
            for (int t = 0; t < n; t++) {
                for (int set = 0; set < PlanCalmModel.SETS.length; set++) {
                    model.thrust(t, 0.0, set, true, push);
                    most[t] = Math.max(most[t], Math.hypot(push[0], push[1]));
                }
            }
            model.freeze(from.place);
            model.run(from.yaw, from.set, path);
            ThrustFlow near = new ThrustFlow(model, path, true);
            double[][] want = {path.thrust[0].clone(), path.thrust[1].clone()};
            double[][] inside = new double[2][n];
            double over = Double.MAX_VALUE;
            for (int turn = 0; turn < REFREEZES; turn++) {
                double last = over;
                for (int round = 0; round < rounds; round++) {
                    near.nearest(want, inside);
                    over = 0.0;
                    for (int t = 0; t < n; t++) {
                        double size = Math.hypot(inside[0][t], inside[1][t]);
                        double by = size > most[t] ? most[t] / size : 1.0;
                        over = Math.max(over, size / Math.max(1.0e-6, most[t]) - 1.0);
                        want[0][t] = by * inside[0][t];
                        want[1][t] = by * inside[1][t];
                    }
                }
                System.arraycopy(want[0], 0, path.thrust[0], 0, n);
                System.arraycopy(want[1], 0, path.thrust[1], 0, n);
                model.drive(path);
                if (over < STRAINED) {
                    from.place = new double[][]{path.place[0].clone(), path.place[1].clone()};
                    break;
                }
                if (over > SHRINKS * last) {
                    break;
                }
                model.freeze(path.place);
                near.lean(model, path);
                near.forget();
            }
            return over;
        }

        Way split(Way from, double hold, int turns) {
            return split(from, hold, turns, 0, n);
        }

        Way split(Way from, double hold, int turns, int first, int last) {
            if (camera == null) {
                camera = new ThrustCamera(model, ThrustCamera.WIDE, origin.yaw, from.place, 1.0);
            }
            window(from, first, last);
            step.window(Math.max(0, first - EDGE), Math.min(n, last + EDGE));
            model.freeze(from.place);
            model.run(from.yaw, from.set, path);
            ThrustFlow near = new ThrustFlow(model, path, true);
            near.firm = new double[n];
            for (int t = 0; t < n; t++) {
                near.firm[t] = t < first || t >= last ? FIRM : 1.0;
            }
            near.lean(model, path);
            double[][] none = new double[2][n];
            double[][] off = new double[2][n];
            double[][] aim = new double[2][n];
            double[][] want = new double[2][n];
            double[][] inside = {path.thrust[0].clone(), path.thrust[1].clone()};
            Way least = null;
            for (int turn = 0; turn < turns && !over(); turn++) {
                for (int i = 0; i < 2; i++) {
                    for (int t = first; t < last; t++) {
                        aim[i][t] = inside[i][t] - off[i][t];
                    }
                }
                if (!camera.plan(none, aim, near.weight, hold)) {
                    break;
                }
                Way next = from.copy();
                next.course = this;
                follow(next, first, last);
                model.run(next.yaw, next.set, path);
                model.freeze(path.place);
                model.run(next.yaw, next.set, path);
                for (int i = 0; i < 2; i++) {
                    for (int t = 0; t < n; t++) {
                        want[i][t] = t < first || t >= last ? path.thrust[i][t] : camera.thrust[i][t] + off[i][t];
                    }
                }
                near.lean(model, path);
                near.forget();
                near.nearest(want, inside);
                for (int i = 0; i < 2; i++) {
                    for (int t = 0; t < n; t++) {
                        inside[i][t] = Math.max(-0.6, Math.min(0.6, inside[i][t]));
                        off[i][t] = want[i][t] - inside[i][t];
                    }
                }
                step.shape(next.yaw, next.set);
                step.ease(next.yaw, next.set, SOFT, 6);
                refine(next, 15);
                next = pushes ? push(next, first, last) : next;
                least = least == null || next.worth(LAST_PRICE) < least.worth(LAST_PRICE) ? next : least;
            }
            step.window(0, n);
            return least;
        }

        Way ease(Way way, double[][] around) {
            Way least = null;
            for (int turn = 0; turn < EASED && (least == null || least.missed > CLOSE); turn++) {
                model.freeze(turn == 0 ? around : way.place);
                step.shape(way.yaw, way.set);
                step.ease(way.yaw, way.set, GIVES, 10);
                refine(way, 20);
                if (least == null || way.worth(LAST_PRICE) < least.worth(LAST_PRICE)) {
                    least = way.copy();
                    least.style = way.style;
                    least.missed = way.missed;
                    least.place = way.place;
                }
            }
            return least;
        }

        void refine(Way way, int steps) {
            drafts++;
            step.shape(way.yaw, way.set);
            rate(way, step.refine(way.yaw, way.set, steps));
        }

        boolean land(Way way) {
            PlanCalmModel.Rows rows = model.rows();
            model.freeze(way.place);
            Way at = way.copy();
            refine(at, 20);
            if (at.missed > HOPELESS) {
                model.rows(rows);
                return false;
            }
            model.run(at.yaw, at.set, path);
            model.freeze(path.place);
            model.firm();
            model.hold(path);
            cells.remember();
            step.pin = PIN;
            boolean lands = false;
            for (int turn = 0; turn < LANDS && !lands && !over(); turn++) {
                refine(at, 30);
                model.run(at.yaw, at.set, path);
                if (path.missed > LANDED) {
                    if (!model.guards(path) && turn > 2) {
                        break;
                    }
                    continue;
                }
                int[] pressed = new int[n];
                float[] turned = new float[n];
                int[] leader = new int[n];
                for (int t = 0; t < n; t++) {
                    pressed[t] = keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, at.set[t]);
                    boolean still = Math.abs(at.yaw[t] - before(at, t)) < STILLED;
                    leader[t] = !still ? t : t == 0 ? -1 : leader[t - 1];
                    turned[t] = still ? t == 0 ? origin.yaw : turned[t - 1] : (float) at.yaw[t];
                }
                FastPlayer[] played = rounded(at, pressed, turned, leader);
                lands = lands(played, turned);
                if (lands) {
                    offer(pressed, turned, at);
                } else {
                    model.guards(path);
                    model.tighten(played, path);
                }
            }
            step.pin = 0.0;
            model.forget();
            model.rows(rows);
            return lands;
        }

        private boolean lands(FastPlayer[] played, float[] turned) {
            return task.goal.reached(played[n]) && model.breaks(played) == 0 && model.passesVia(played) && task.holds(played, turned);
        }

        private FastPlayer[] rounded(Way at, int[] pressed, float[] turned, int[] leader) {
            int[] moved = new int[n];
            FastPlayer[] played = null;
            for (int turn = 0; turn < CELL_TURNS; turn++) {
                model.known(turned, 0, 0);
                model.run(at.yaw, at.set, next);
                int changes = cells.fix(turned, played, next, moved, leader);
                if (played != null && changes == 0) {
                    break;
                }
                played = task.play(pressed, turned);
                if (lands(played, turned)) {
                    break;
                }
            }
            model.known(null, 0, 0);
            return played;
        }
    }

    private Way anneal(Way from, double first, long nanos, boolean whole) {
        long began = task.spentNanos();
        from.course.model.freeze(from.place);
        Way now = from.copy();
        now.course.refine(now, 20);
        Way least = now;
        Way safe = now.missed < CLOSE ? now : null;
        int rounds = 0;
        int switched = 0;
        while (!over()) {
            double done = (task.spentNanos() - began) / (double) nanos;
            if (done >= 1.0) {
                break;
            }
            Course course = now.course;
            double heat = first * Math.pow(COOL, done);
            double price = FIRST_PRICE * Math.pow(LAST_PRICE / FIRST_PRICE, done);
            double bar = now.worth(price) - heat * Math.log(1.0 - random.nextDouble());
            PlanCalmModel.Rows rows = null;
            Way way = now.copy();
            double dice = random.nextDouble();
            if (ladders && whole && dice < LADDERS) {
                way = course.ladder(now);
                if (way == null) {
                    continue;
                }
            } else if (dice > 1.0 - CORNERS) {
                double[][] across = PlanCalmCorner.across(course.model, now.place, random);
                if (across == null) {
                    continue;
                }
                rows = course.model.rows();
                course.model.freeze(across);
                if (course.model.same(rows)) {
                    course.model.rows(rows);
                    continue;
                }
                course.refine(way, 20);
            } else if (dice > 1.0 - CORNERS - CAMERAS) {
                long at = task.spentNanos();
                boolean planned;
                if (random.nextDouble() < PIECED) {
                    rows = course.model.rows();
                    int wide = PIECE + random.nextInt(WINDOW);
                    int begin = random.nextInt(n) - wide / 2;
                    Way next = course.split(now, Math.pow(10.0, HOLD_LOW + HOLD_MORE * random.nextDouble()), 1, Math.max(0, begin), Math.min(n, begin + wide));
                    planned = next != null;
                    way = planned ? next : way;
                } else {
                    planned = course.camera(way, 0, n);
                if (planned) {
                    if (SOFTER > 0.0) {
                        course.step.shape(way.yaw, way.set);
                        course.step.ease(way.yaw, way.set, SOFTER > 1.0 ? GIVES : new double[]{1.0e-6}, 6);
                    }
                    course.refine(way, 20);
                }
                }
                cameraNanos += task.spentNanos() - at;
                cameras++;
                cameraGood += planned && way.worth(price) < bar ? 1 : 0;
                cameraBest += planned && way.worth(LAST_PRICE) < least.worth(LAST_PRICE) ? 1 : 0;
                if (!planned) {
                    if (rows != null) {
                        course.model.rows(rows);
                    }
                    continue;
                }
            } else {
                change(way);
                aim(way);
                around(way, now);
                course.refine(way, ROUGH);
                course.step.window(0, n);
            }
            if (way.worth(price) < bar) {
                switched += way.course != course ? 1 : 0;
                now = way;
                taken++;
                least = now.worth(LAST_PRICE) < least.worth(LAST_PRICE) ? now : least;
                safe = now.missed < CLOSE && (safe == null || now.style < safe.style) ? now : safe;
            } else if (rows != null) {
                course.model.rows(rows);
            }
            if (++rounds % 50 == 0 && now.missed < CLOSE) {
                now.course.model.freeze(now.place);
                now.course.judge(now);
            }
        }
        if (!whole) {
            return least;
        }
        lastLanded = -1.0;
        boolean lands = least.course.land(least);
        if (!lands && safe != null && safe != least) {
            lands = safe.course.land(safe);
        }
        say(String.format("anneal from %.2f heat %.2f rounds %d switched %d least %.2f missed %.1e lands %b %.2f best %.2f drafts %d taken %d", from.style, first, rounds, switched, least.style, least.missed, lands, lastLanded, best, drafts, taken));
        return least;
    }

    private void say(String line) {
        if (TRACE) {
            System.out.printf("%6.2f %s%n", task.spentNanos() / 1.0e9, line);
        }
    }

    @Override
    public void smooth(Task task, Better better) {
        Course course = begin(task, better);
        ladders = CalmLadder.covers(course.trace);
        if (n > 0 && course.model.gap.isEmpty()) {
            epochs(Collections.singletonList(course.given));
        }
    }

    void longer(Task task, double share, Better better) {
        Course old = begin(task, better);
        int ticks = n;
        List<Way> ways = new ArrayList<Way>();
        for (int t = 0; t < ticks && !task.over(); t++) {
            if (!old.trace[t].onGround || t > 0 && old.trace[t - 1].onGround) {
                continue;
            }
            FastPlayer[] trace = new FastPlayer[ticks + 2];
            int[] keys = new int[ticks + 1];
            float[] yaws = new float[ticks + 1];
            for (int i = 0; i <= ticks + 1; i++) {
                trace[i] = old.trace[i <= t ? i : i - 1];
                if (i <= ticks) {
                    keys[i] = old.keys[i <= t ? i : i - 1] & ~(i == t ? FastMovement.JUMP : 0);
                    yaws[i] = old.yaws[i <= t ? i : i - 1];
                }
            }
            this.task = task.with(keys, yaws);
            n = ticks + 1;
            Course course = new Course(trace, keys, yaws, true);
            if (course.model.gap.isEmpty()) {
                ways.add(course.given);
            }
        }
        best *= share;
        if (!ways.isEmpty()) {
            epochs(ways);
        }
    }

    private Course begin(Task task, Better better) {
        this.task = task;
        this.better = better;
        origin = task.origin();
        n = task.ticks();
        best = task.worth(task.keys(), task.yaws());
        return new Course(task.play(task.keys(), task.yaws()), task.keys(), task.yaws(), false);
    }

    private void epochs(List<Way> starts) {
        run = Math.min((long) (RUN * 1.0e9 * n / 50.0), task.coreNanos / PARTS);
        held = best;
        gained = 0L;
        for (int epoch = 0; !over(); epoch++) {
            survey(epoch == 0 || landed.isEmpty() ? starts : Collections.singletonList(landed.get(random.nextInt(Math.min(2, landed.size())))));
            for (int turn = 0; turn < TURNS && !landed.isEmpty() && !over(); turn++) {
                Way from = landed.get(turn % 2 == 0 ? 0 : random.nextInt(landed.size()));
                double dice = random.nextDouble();
                if (dice < BREEDS) {
                    if (random.nextDouble() < CHAINED) {
                        pool.add(chain(starts.get(0)));
                    }
                    List<Way> others = new ArrayList<Way>(pool);
                    others.addAll(landed);
                    Way way = breed(from, others, run / 2);
                    if (way != from) {
                        way.course.land(way);
                    }
                } else if (dice < BREEDS + COMBS) {
                    comb(from, run);
                } else {
                    anneal(from, WARM * Math.pow(4.0, random.nextDouble()), run, true);
                }
            }
        }
    }

    private void settle(List<Way> ways) {
        Way least = null;
        for (Way way : ways) {
            least = least == null || way.worth(LAST_PRICE) < least.worth(LAST_PRICE) ? way : least;
        }
        if (!over() && least.style < best && least.missed < HOPELESS) {
            least.course.land(least);
        }
    }

    private Way chain(Way start) {
        Way way = start;
        for (int turn = 0; turn < SWEEPS && !over(); turn++) {
            way = sweep(way, HIGH - turn * LOWER);
        }
        return way;
    }

    private Way breed(Way from, List<Way> others, long nanos) {
        long began = task.spentNanos();
        Way way = from;
        int good = 0;
        int tried = 0;
        while (!over() && task.spentNanos() - began < nanos) {
            Way other = others.get(random.nextInt(others.size()));
            if (++tried > LOOKS && good == 0 && tried > LOOKS * others.size()) {
                break;
            }
            int first = random.nextInt(n) - PIECE / 2;
            Way next = other == way ? null : cross(way, other, Math.max(0, first), Math.min(n, first + PIECE + random.nextInt(BREADTH)));
            if (next != null && next.worth(LAST_PRICE) < way.worth(LAST_PRICE)) {
                way = next;
                good++;
            }
        }
        say(String.format("breed %d good %d from %.1f/%.0e to %.1f/%.0e", tried, good, from.style, from.missed, way.style, way.missed));
        return way;
    }

    private Way cross(Way way, Way other, int first, int last) {
        Course course = way.course;
        if (other.course != course) {
            FastPlayer[] trace = course.trace.clone();
            int[] keys = course.keys.clone();
            System.arraycopy(other.course.trace, first + 1, trace, first + 1, last - first);
            System.arraycopy(other.course.keys, first, keys, first, last - first);
            course = new Course(trace, keys, course.yaws, true);
            if (!course.model.gap.isEmpty()) {
                return null;
            }
        }
        Way next = way.copy();
        next.course = course;
        double[][] place = {way.place[0].clone(), way.place[1].clone()};
        System.arraycopy(other.yaw, first, next.yaw, first, last - first);
        System.arraycopy(other.set, first, next.set, first, last - first);
        for (int i = 0; i < 2; i++) {
            System.arraycopy(other.place[i], first + 1, place[i], first + 1, last - first);
        }
        course.model.freeze(place);
        course.step.window(Math.max(0, first - EDGE), Math.min(n, last + EDGE));
        course.refine(next, 20);
        course.step.window(0, n);
        return next;
    }

    private Way sweep(Way from, double low) {
        Way way = from;
        for (int first = -random.nextInt(WINDOW / 2); first < n && !over(); first += WINDOW / 2) {
            double hold = Math.pow(10.0, low + random.nextDouble());
            pushes = random.nextDouble() < PUSHED;
            Way next = way.course.split(way, hold, SPLIT_TURNS, Math.max(0, first), Math.min(n, first + WINDOW));
            pushes = false;
            say(String.format("window %d hold %.0f from %.1f/%.0e to %s", first, hold, way.style, way.missed, next == null ? "none" : String.format("%.1f/%.0e", next.style, next.missed)));
            way = next != null && next.worth(LAST_PRICE) < way.worth(LAST_PRICE) && next.missed < Math.max(CLOSE, way.missed) ? next : way;
        }
        return way;
    }

    private void around(Way way, Way now) {
        int first = 0;
        int last = n;
        while (first < n && way.set[first] == now.set[first] && way.yaw[first] == now.yaw[first]) {
            first++;
        }
        while (last > first && way.set[last - 1] == now.set[last - 1] && way.yaw[last - 1] == now.yaw[last - 1]) {
            last--;
        }
        int edge = random.nextDouble() < WHOLE ? n : NEAR_BY + random.nextInt(2 * NEAR_BY);
        way.course.step.window(Math.max(0, first - edge), Math.min(n, last + edge));
    }

    private void comb(Way from, long nanos) {
        long began = task.spentNanos();
        Way way = from;
        while (!over() && task.spentNanos() - began < nanos) {
            int wide = PIECE + random.nextInt(Math.max(1, random.nextInt(n) + 1));
            int first = random.nextInt(n) - wide / 2;
            Way next = way.course.split(way, Math.pow(10.0, HOLD_LOW + HOLD_MORE * random.nextDouble()), COMBED, Math.max(0, first), Math.min(n, first + wide));
            way = next != null && next.worth(LAST_PRICE) < way.worth(LAST_PRICE) ? next : way;
        }
        boolean lands = way != from && way.course.land(way);
        say(String.format("comb from %.2f to %.2f missed %.1e lands %b best %.2f", from.style, way.style, way.missed, lands, best));
    }

    private Way plain(Way from) {
        Way out = from.copy();
        int set = 0;
        for (int t = 0; t < n; t++) {
            boolean leaps = from.course.model.jumps[t];
            if (t == 0 || from.course.model.jumps[t - 1] || random.nextInt(PIECES) == 0) {
                set = Math.max(0, random.nextInt(4) - 1);
            }
            if (out.set[t] != STILL) {
                press(out, t, leaps ? 0 : set);
            }
        }
        return from.course.ease(out, from.place);
    }

    private Way caught(Way from, CalmLadder ladder) {
        Course other = new Course(ladder.trace, ladder.keys, from.course.yaws, true);
        if (!other.model.gap.isEmpty()) {
            return null;
        }
        Way way = from.copy();
        way.course = other;
        way.place = from.place;
        if (other.strain(way, STRAINS) > STRAINED) {
            return null;
        }
        Way least = other.ease(way, way.place);
        for (double hold : HOLDS) {
            if (least.missed > CLOSE && !over()) {
                Way next = other.split(least, hold, 2);
                least = next != null && next.worth(HALF_PRICE) < least.worth(HALF_PRICE) ? next : least;
            }
        }
        return least;
    }

    private void survey(List<Way> starts) {
        Way start = starts.get(0);
        List<Way> ways = new ArrayList<Way>(starts);
        Set<String> known = new HashSet<String>();
        long began = task.spentNanos();
        for (int k = 0; k < Math.max(1.0, CHAINS * n) && !over(); k++) {
            ways.add(chain(start));
        }
        ways.sort((c, d) -> Double.compare(c.worth(HALF_PRICE), d.worth(HALF_PRICE)));
        if (ways.size() > 2) {
            ways.add(0, breed(ways.get(0), ways, run));
        }
        settle(ways);
        note("swept", ways);
        if (ladders) {
            began = task.spentNanos();
            for (Way base : new Way[]{start, ways.get(0)}) {
                List<CalmLadder> all = CalmLadder.all(task, base.course.trace, base.course.keys, base.course.yaws, base.place);
                Collections.shuffle(all, random);
                for (int k = 0; k < all.size() && !over() && task.spentNanos() - began < CATCHES * run; k++) {
                    Way way = known.add(all.get(k).way()) ? caught(base, all.get(k)) : null;
                    if (way != null) {
                        ways.add(way);
                    }
                }
            }
            ways.sort((c, d) -> Double.compare(c.worth(RANK_PRICE), d.worth(RANK_PRICE)));
        }
        note("all", ways);
        began = task.spentNanos();
        int dry = 0;
        while (task.spentNanos() - began < GROW * run && dry < LOOKS && !over()) {
            Way from = ways.get((int) (random.nextDouble() * random.nextDouble() * ways.size()));
            Way way;
            double dice = random.nextDouble();
            if (dice < SWEPT) {
                way = sweep(from, 1.0 + 2.0 * random.nextDouble());
                way = way == from ? null : way;
            } else if (dice < SPLITS) {
                way = from.course.split(from, Math.pow(10.0, HOLD_LOW + HOLD_MORE * random.nextDouble()), SPLIT_TURNS);
            } else if (!ladders || dice < 1.0 - 0.5 * (1.0 - SPLITS) || from.missed > LANDED && from != start) {
                way = plain(from);
            } else {
                CalmLadder ladder = CalmLadder.next(task, from.course.trace, from.course.keys, from.course.yaws, from.place, random);
                way = ladder == null || !known.add(ladder.way()) ? null : caught(from, ladder);
            }
            for (Way other : ways) {
                way = way != null && Math.abs(way.worth(RANK_PRICE) - other.worth(RANK_PRICE)) < SAME ? null : way;
            }
            dry = way == null ? dry + 1 : 0;
            if (way != null) {
                ways.add(way);
                ways.sort((c, d) -> Double.compare(c.worth(RANK_PRICE), d.worth(RANK_PRICE)));
            }
        }
        say(String.format("cameras %d good %d best %d seconds %.2f", cameras, cameraGood, cameraBest, cameraNanos / 1.0e9));
        note("grown", ways);
        settle(ways);
        for (int kept = GROWN; kept > FULL && !over(); kept = (kept + 2) / 3) {
            ways = spread(ways, kept);
            for (int k = 0; k < ways.size(); k++) {
                ways.set(k, anneal(ways.get(k), HEAT, (long) (SURVEY * run), false));
            }
            ways.sort((c, d) -> Double.compare(c.worth(HALF_PRICE), d.worth(HALF_PRICE)));
            note("survey", ways);
        }
        ways.sort((c, d) -> Double.compare(c.worth(LAST_PRICE), d.worth(LAST_PRICE)));
        pool.addAll(ways);
        ways = spread(ways, FULL);
        for (Way way : ways) {
            comb(anneal(way, HEAT, run, true), run);
        }
        if (!landed.isEmpty()) {
            Way way = breed(landed.get(0), pool, run / 2);
            if (way != landed.get(0)) {
                way.course.land(way);
            }
        }
    }

    private void note(String name, List<Way> ways) {
        StringBuilder line = new StringBuilder(name + " " + ways.size());
        for (Way way : ways) {
            line.append(String.format(" %.1f/%.0e", way.style, way.missed));
        }
        say(line.toString());
    }

    private void offer(int[] keys, float[] yaws, Way at) {
        double now = task.worth(keys, yaws);
        at.style = now;
        lastLanded = now;
        landed.removeIf(way -> Math.abs(way.style - now) < SAME);
        int spot = 0;
        while (spot < landed.size() && landed.get(spot).style <= now) {
            spot++;
        }
        landed.add(spot, at);
        if (landed.size() > KEPT) {
            landed.remove(KEPT);
        }
        if (now < best && task.lands(keys, yaws) && better.take(keys, yaws)) {
            if (now < GAINS * held - SEEN * n) {
                held = now;
                gained = task.spentNanos();
            }
            best = now;
        }
    }

    private List<Way> spread(List<Way> ways, int most) {
        List<Way> out = new ArrayList<Way>();
        List<Way> rest = new ArrayList<Way>();
        for (Way way : ways) {
            boolean fresh = true;
            for (Way other : out) {
                fresh &= apart(way, other) > APART;
            }
            (fresh ? out : rest).add(way);
        }
        out.addAll(rest);
        return new ArrayList<Way>(out.subList(0, Math.min(out.size(), most)));
    }

    private double apart(Way way, Way other) {
        double most = 0.0;
        for (int t = 0; t <= n; t++) {
            most = Math.max(most, Math.hypot(way.place[0][t] - other.place[0][t], way.place[1][t] - other.place[1][t]));
        }
        return most;
    }

    private boolean over() {
        return task.over() || !landed.isEmpty() && task.spentNanos() > Math.max(Math.max(LEAST_RUNS, ROUGH_RUNS * best / n) * run, PATIENCE * gained);
    }

    private double before(Way way, int t) {
        return t == 0 ? origin.yaw : way.yaw[t - 1];
    }

    private int turnAt(Way way) {
        double sum = 0.0;
        int out = 0;
        double was = 0.0;
        for (int t = 0; t < n; t++) {
            double d = RouteStyle.wrap(way.yaw[t] - before(way, t));
            double weight = 0.05 + Math.min(2.0, 0.05 * Math.abs(d) + 0.1 * Math.abs(d - was)) + (t > 0 && way.set[t] != way.set[t - 1] ? 0.3 : 0.0);
            was = d;
            sum += weight;
            if (random.nextDouble() * sum < weight) {
                out = t;
            }
        }
        return out;
    }

    private int edge(Way way) {
        int count = 0;
        int out = random.nextInt(n);
        for (int t = 1; t < n; t++) {
            if (way.set[t] != way.set[t - 1] && random.nextInt(++count) == 0) {
                out = t;
            }
        }
        return out;
    }

    private int size(int most) {
        return 1 + (int) (random.nextDouble() * random.nextDouble() * most);
    }

    private void change(Way way) {
        if (random.nextDouble() < FLICKS && flick(way)) {
            return;
        }
        double dice = random.nextDouble();
        if (dice < 0.1 && mix(way)) {
            return;
        }
        if (dice < 0.4) {
            int size = 1 + size(n);
            int first = Math.max(0, turnAt(way) - random.nextInt(size));
            straighten(way, first, Math.min(n, first + size));
        } else if (dice < 0.4 + STEADIES) {
            steady(way);
        } else if (dice < 0.48 + STEADIES) {
            int at = turnAt(way);
            for (int t = Math.max(0, at - random.nextInt(5)); t < Math.min(n, at + 1 + random.nextInt(5)); t++) {
                press(way, t, MIRRORED[way.set[t]]);
            }
        } else {
            for (int moves = 1 + random.nextInt(2); moves > 0; moves--) {
                keys(way);
            }
        }
    }

    private void aim(Way way) {
        for (int t = 0; t < n && task.looks != null; t++) {
            if (task.astray(t, way.yaw[t]) == 0.0) {
                continue;
            }
            double push = way.yaw[t] + PlanCalmModel.SIDE[way.set[t]];
            double off = Double.MAX_VALUE;
            for (int set = 0; set <= STILL; set++) {
                double yaw = set == STILL ? way.yaw[t] : push - PlanCalmModel.SIDE[set];
                double lost = task.astray(t, yaw);
                if (way.set[t] == STILL == (set == STILL) && Math.abs(lost) + LIKED[set] < off) {
                    off = Math.abs(lost) + LIKED[set];
                    way.yaw[t] = yaw - lost;
                    way.set[t] = set;
                }
            }
        }
    }

    private boolean flick(Way way) {
        int found = 0;
        int at = -1;
        for (int t = 0; t < n; t++) {
            if (way.course.model.jumps[t] && random.nextInt(++found) == 0) {
                at = t;
            }
        }
        if (at < 0) {
            return false;
        }
        press(way, at, (Math.min(2, way.set[at]) + 1 + random.nextInt(2)) % 3);
        return true;
    }

    private void press(Way way, int t, int set) {
        way.yaw[t] += PlanCalmModel.SIDE[way.set[t]] - PlanCalmModel.SIDE[set];
        way.set[t] = set;
    }

    private void keys(Way way) {
        double dice = random.nextDouble();
        int first;
        int until;
        int set = random.nextInt(4) > 0 ? random.nextInt(3) : random.nextInt(PlanCalmModel.SETS.length);
        double push = 0.0;
        if (dice < 0.15) {
            first = random.nextInt(n);
            until = first + 1;
            int held = way.set[first];
            while (first > 0 && way.set[first - 1] == held) {
                first--;
            }
            while (until < n && way.set[until] == held) {
                until++;
            }
        } else if (dice < 0.45) {
            int at = edge(way);
            int size = size(5);
            boolean back = random.nextBoolean();
            first = back ? Math.max(0, at - size) : at;
            until = back ? at : Math.min(n, at + size);
            set = way.set[back ? at : Math.max(0, at - 1)];
        } else if (dice < 0.8) {
            int at = turnAt(way);
            int size = size(10);
            first = random.nextBoolean() ? at : Math.max(0, at - size);
            until = first == at ? Math.min(n, at + size) : at;
        } else {
            first = random.nextInt(n);
            until = Math.min(n, first + size(n));
            push = random.nextInt(3) == 0 ? random.nextGaussian() * 30.0 : 0.0;
        }
        for (int t = first; t < until; t++) {
            press(way, t, set);
            way.yaw[t] += push;
        }
    }

    private void steady(Way way) {
        int size = 1 + size(24);
        int first = random.nextInt(3) == 0 ? random.nextInt(n) : Math.max(0, turnAt(way) - random.nextInt(size));
        int until = Math.min(n, first + size);
        int set = random.nextInt(4) - 1;
        double from = before(way, first);
        double to = until < n ? way.yaw[until] : from;
        int split = random.nextInt(3) > 0 ? until : first + random.nextInt(until - first + 1);
        double over = random.nextDouble() < RAMPS ? RouteStyle.wrap(to - from) / (until - first + 1) : 0.0;
        for (int t = first; t < until; t++) {
            if (way.set[t] != STILL) {
                way.set[t] = set < 0 ? way.set[t] : set;
                way.yaw[t] = over != 0.0 ? from + over * (t - first + 1) : t < split ? from : to;
            }
        }
    }

    private void straighten(Way way, int first, int until) {
        double from = before(way, first);
        boolean exact = random.nextDouble() < EXACT;
        double over = until < n && random.nextDouble() > FLAT ? RouteStyle.wrap(way.yaw[until] - from) / (until - first + 1) : 0.0;
        for (int t = first; t < until; t++) {
            if (way.set[t] == STILL) {
                continue;
            }
            double push = way.yaw[t] + PlanCalmModel.SIDE[way.set[t]];
            double yaw = from + over * (t - first + 1);
            int least = 0;
            double off = Double.MAX_VALUE;
            for (int set = 0; set < STILL; set++) {
                double now = Math.abs(RouteStyle.wrap(push - PlanCalmModel.SIDE[set] - yaw)) + LIKED[set];
                if (now < off) {
                    off = now;
                    least = set;
                }
            }
            way.yaw[t] = exact ? push - PlanCalmModel.SIDE[least] - RouteStyle.wrap(push - PlanCalmModel.SIDE[least] - yaw) : push - PlanCalmModel.SIDE[least];
            way.set[t] = least;
        }
    }

    private boolean mix(Way way) {
        if (landed.size() < 2) {
            return false;
        }
        Way other = landed.get(random.nextInt(landed.size()));
        int first = random.nextInt(n);
        int until = Math.min(n, first + 2 + random.nextInt(Math.max(1, n / 2)));
        boolean differs = false;
        for (int t = first; t < until; t++) {
            differs |= way.set[t] != other.set[t] || Math.abs(RouteStyle.wrap(way.yaw[t] - other.yaw[t])) > 1.0;
            way.set[t] = other.set[t];
            way.yaw[t] = other.yaw[t];
        }
        return differs;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;

final class PlanSolver {

    private static final double UNSURE = 0.01;
    private static final double HOPELESS = 0.4;
    private static final int PATIENT_PASSES = 2;
    private static final double SLIDES_ABOVE = 5.0e-3;
    private static final double SLIDES_BELOW = 0.4;
    private static final double SLIDES_GAIN = 0.8;
    static final double SCREEN = 0.15;
    private static final double AGAIN = 0.25;
    private static final boolean OLD = Boolean.getBoolean("pkc.plan.oldRelax");
    private static final double DEAD_END = 0.3;
    private static final double MARGIN = 2.0e-5;
    private static final int RELAX_ROUNDS = 25;
    private static final int SOLVE_ROUNDS = 40;
    private static final int CHASE_ROUNDS = 15;
    private static final int CHASE_TRIES = 6;
    private static final double CHASE_TURN = 0.7;
    private static final double CHASE_GAIN = 0.999;
    private static final double STANDSTILL = 0.05;
    private static final int FOLLOW_TURNS = 24;
    private static final int STEER_AHEAD = 4;
    private static final double EDGE = 0.02;
    private static final double MOST_ASIDE = 0.85;
    private static final int FAST_WIDTH = 16;
    private static final int FAST_TURNS = 6;
    private static final int FOLLOW_WIDTH = 12;
    private static final int LOOK_AHEAD = 3;
    private static final double START_NOISE = 25.0;
    private static final int PLAIN_STARTS = 10;
    private static final double[] NEAR_NOISE = {0.3, 1.0, 3.0, 10.0};
    private static final double FIRST_PUSH = 0.1;
    private static final double LEAST_PUSH = 3.0e-4;
    private static final double[] BACKS = {2.0, 6.0, 20.0};
    private static final int MOST_PUSHES = 40;
    private static final double LEAN = 1.0e-3;
    private static final double FAILED = Double.MAX_VALUE;

    private final double goalX;
    private final double goalZ;
    private final WindowRollout rollout;
    private final WindowRows rows;
    private final WindowDescent descent;
    private final WindowDescent.Replay replay;
    private final WindowThrift catches = new WindowThrift();
    private final WindowThrift landings = new WindowThrift();
    private final PlanOdds pressed = new PlanOdds(SCREEN, 0.2, 0.3, HOPELESS, FAILED);
    private final PlanOdds beamed = new PlanOdds(SCREEN, 0.2, 0.3, HOPELESS, FAILED);

    PlanSolver(WindowScene scene, FastPlayer origin, WindowRows.Target target, WindowDescent.Replay replay, BooleanSupplier spent) {
        this.rollout = new WindowRollout(origin, scene);
        this.rows = new WindowRows(scene, rollout, target);
        this.rows.margin = MARGIN;
        this.rows.stepsFromEdge = true;
        this.replay = replay;
        double[] goal = target.rects.get(0);
        this.goalX = 0.5 * (goal[0] + goal[1]);
        this.goalZ = 0.5 * (goal[2] + goal[3]);
        this.descent = new WindowDescent(rollout, rows, replay, spent);
        this.descent.quick = OLD ? null : new PlanRelax(WindowRollout.MAX_TICKS);
    }

    long sims() {
        return rollout.ticks;
    }

    long work() {
        return rollout.ticks + descent.math.work();
    }

    void startAt(FastPlayer start, int tick) {
        rollout.startAt(start);
        rows.offset = tick;
    }



    private void prepare(PlanCandidate c) {
        rows.anyMotion = c.grab != null;
        rollout.slides = c.slides;
        descent.hurried = false;
        Arrays.fill(rollout.eased, (byte) 0);
        descent.repeats = c::repeats;
        descent.thrift = c.grab == null ? landings : catches;
        descent.climbing = c.held != null;
        descent.longest = c.held != null ? c.ticks : WindowRollout.MAX_TICKS;
    }

    boolean screen(PlanCandidate c) {
        prepare(c);
        if (c.held == null && (!descent.play(c.plan, WindowSearch.CIRCLE) || rollout.length != c.ticks)) {
            return false;
        }
        if (!OLD && c.held == null) {
            c.start = descent.relaxQuickly(c.plan, WindowSearch.CIRCLE, c.trail);
            c.miss = c.start == null ? FAILED : descent.relaxedMiss;
            if (c.miss > UNSURE && c.miss < AGAIN) {
                chaseAgain(c);
            }
            if (c.miss > SLIDES_ABOVE && c.miss < SLIDES_BELOW && c.grab != null && !c.ladder.wet() && c.grab.presses != 0) {
                slide(c);
            }
            return c.miss < SCREEN;
        }
        if (!OLD) {
            c.miss = FAILED;
            climb(c, steered(c));
            if (c.miss > UNSURE && pressed.worth(c.miss)) {
                double before = c.miss;
                climb(c, pressing(c));
                pressed.tell(before, saved(before, c.miss));
            }
            if (c.miss > UNSURE && (c.miss < HOPELESS || c.miss == FAILED) && beamed.worth(c.miss)) {
                double before = c.miss;
                climb(c, follow(c, pressing(c), FAST_WIDTH, FAST_TURNS));
                beamed.tell(before, saved(before, c.miss));
            }
            return c.miss < SCREEN;
        }
        double[] headings = c.held == null ? chase(c, along(c)) : follow(c, pressing(c), FOLLOW_WIDTH, FOLLOW_TURNS);
        if (headings == null) {
            return false;
        }
        c.start = descent.relax(c.plan, headings, RELAX_ROUNDS);
        c.miss = c.start == null ? FAILED : descent.relaxedMiss;
        c.start = c.held == null ? c.start : headings;
        return c.miss < SCREEN;
    }

    private void slide(PlanCandidate c) {
        int most = c.grab.touch - c.grab.enter - 1;
        double hanging = c.miss;
        slide(c, most);
        for (int slides = 1; slides < most && c.miss < SLIDES_GAIN * hanging && !(c.slides < most && c.miss < SLIDES_ABOVE); slides++) {
            slide(c, slides);
        }
        rollout.slides = c.slides;
    }

    private void slide(PlanCandidate c, int slides) {
        rollout.slides = slides;
        if (slides < 1 || !descent.play(c.plan, WindowSearch.CIRCLE) || rollout.length != c.ticks) {
            return;
        }
        double[] start = descent.relaxQuickly(c.plan, WindowSearch.CIRCLE, c.trail);
        if (start != null && (descent.relaxedMiss < c.miss || descent.relaxedMiss < SLIDES_ABOVE && slides < c.slides)) {
            c.start = start;
            c.miss = descent.relaxedMiss;
            c.slides = slides;
        }
    }

    private static boolean saved(double before, double after) {
        return after < before && (after < UNSURE || before >= SCREEN && after < SCREEN);
    }

    private void climb(PlanCandidate c, double[] headings) {
        if (headings != null && descent.play(c.plan, headings) && rollout.length == c.ticks
                && descent.relax(c.plan, headings, RELAX_ROUNDS) != null && descent.relaxedMiss < c.miss) {
            c.start = headings;
            c.miss = descent.relaxedMiss;
        }
    }

    private double[] patient(PlanCandidate c) {
        descent.play(c.plan, WindowSearch.CIRCLE);
        double[] headings = chase(c, along(c));
        PlanRelax quick = descent.quick;
        descent.quick = null;
        for (int pass = 0; pass < PATIENT_PASSES && headings != null; pass++) {
            headings = descent.relax(c.plan, headings, RELAX_ROUNDS);
        }
        descent.quick = quick;
        return headings;
    }

    private double[] chased(PlanCandidate c) {
        descent.play(c.plan, WindowSearch.CIRCLE);
        double[] headings = chase(c, along(c));
        return headings == null ? null : descent.relaxQuickly(c.plan, headings, null);
    }

    private void chaseAgain(PlanCandidate c) {
        double[] start = chased(c);
        if (start != null && descent.relaxedMiss < c.miss) {
            c.start = start;
            c.miss = descent.relaxedMiss;
        }
    }

    private double[] steered(PlanCandidate c) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        boolean alongZ = c.ladder.normalX != 0;
        double[] side = c.ladder.tangent();
        rollout.begin(c.plan);
        for (int t = 0; t < c.ticks; t++) {
            FastPlayer p = rollout.player();
            boolean holds = t < c.held.release;
            int ahead = Math.min(STEER_AHEAD, (holds ? c.held.release : c.ticks) - t);
            double coast = 0.0;
            double gain = 0.0;
            for (int k = 0; k < ahead; k++) {
                coast = 1.0 + PlanReach.DRAG * coast;
                gain += PlanReach.AIR_PUSH * coast;
            }
            double[] at = c.trail[t + ahead];
            double x = at[0];
            double z = at[1];
            if (holds) {
                x = alongZ ? x : Math.max(side[0] + EDGE, Math.min(side[1] - EDGE, x));
                z = alongZ ? Math.max(side[0] + EDGE, Math.min(side[1] - EDGE, z)) : z;
            }
            double dx = x - p.posX - coast * p.motionX;
            double dz = z - p.posZ - coast * p.motionZ;
            if (holds) {
                double part = Math.max(-MOST_ASIDE, Math.min(MOST_ASIDE, (alongZ ? dz : dx) / gain));
                double press = Math.sqrt(1.0 - part * part);
                dx = alongZ ? c.ladder.normalX * press : part;
                dz = alongZ ? part : c.ladder.normalZ * press;
            }
            out[t] = Math.toDegrees(Math.atan2(-dx, dz));
            if (!rollout.step(c.plan, out[t])) {
                return null;
            }
        }
        Arrays.fill(out, c.ticks, out.length, out[c.ticks - 1]);
        return out;
    }

    private double[] pressing(PlanCandidate c) {
        double[] headings = along(c);
        Arrays.fill(headings, 0, Math.min(c.ticks, c.held.release), Math.toDegrees(Math.atan2(-c.ladder.normalX, c.ladder.normalZ)));
        return headings;
    }

    private static final class Trail {
        final Trail before;
        final WindowRollout.Mark mark;
        final double heading;
        final double off;

        Trail(Trail before, WindowRollout.Mark mark, double heading, double off) {
            this.before = before;
            this.mark = mark;
            this.heading = heading;
            this.off = off;
        }

        double[] headings(int ticks) {
            double[] out = new double[WindowRollout.MAX_TICKS];
            Trail at = this;
            for (int t = ticks - 1; t >= 0; t--) {
                out[t] = at.heading;
                at = at.before;
            }
            Arrays.fill(out, ticks, out.length, heading);
            return out;
        }
    }

    private double[] follow(PlanCandidate c, double[] first, int width, int turns) {
        rollout.begin(c.plan);
        List<Trail> trails = new ArrayList<Trail>();
        trails.add(new Trail(null, rollout.mark(), 0.0, 0.0));
        for (int t = 0; t < c.ticks && !trails.isEmpty(); t++) {
            Map<List<Long>, Trail> next = new LinkedHashMap<List<Long>, Trail>();
            for (Trail trail : trails) {
                for (int k = 0; k < turns; k++) {
                    double heading = first[t] + k * 360.0 / turns;
                    rollout.resume(trail.mark);
                    if (!rollout.step(c.plan, heading)) {
                        continue;
                    }
                    FastPlayer p = rollout.player();
                    double off = trail.off + off(c, p, t + 1);
                    List<Long> place = Arrays.asList(Math.round(p.posX * 20.0), Math.round(p.posZ * 20.0), Math.round(p.motionX * 20.0),
                            Math.round(p.motionZ * 20.0), Math.round(p.posY * 100.0));
                    Trail known = next.get(place);
                    if (known == null || known.off > off) {
                        next.put(place, new Trail(trail, rollout.mark(), heading, off));
                    }
                }
            }
            trails = new ArrayList<Trail>(next.values());
            trails.sort(Comparator.comparingDouble(o -> o.off));
            trails = trails.subList(0, Math.min(width, trails.size()));
        }
        double[] best = null;
        double least = FAILED;
        for (Trail trail : trails) {
            double[] headings = trail.headings(c.ticks);
            if (descent.play(c.plan, headings) && rollout.length == c.ticks) {
                rows.collect(c.plan);
                if (rows.cost() < least) {
                    least = rows.cost();
                    best = headings;
                }
            }
        }
        return best;
    }

    private static double off(PlanCandidate c, FastPlayer p, int t) {
        double[] at = c.trail[t];
        double off = 20.0 * Math.abs(p.posY - at[2]) + 0.3 * Math.hypot(p.posX - at[0], p.posZ - at[1]);
        if (t < c.ticks && !p.onGround) {
            off += 20.0 * Math.abs(p.posY + p.motionY - c.trail[t + 1][2]);
        }
        return off;
    }

    int deadEnd(PlanCandidate c) {
        return c.start == null || c.held != null ? WindowRollout.NONE : descent.deadEnd(c.plan, c.start, 2 * RELAX_ROUNDS, DEAD_END, c.enters);
    }

    boolean attempt(PlanCandidate c, int start) {
        prepare(c);
        double[] headings = headings(c, start);
        descent.hurried = start > 0 && c.held == null;
        c.failed();
        if (headings == null) {
            return false;
        }
        if (descent.solve(c.plan, headings, SOLVE_ROUNDS) && replay.gained()) {
            return true;
        }
        if (!descent.impossible) {
            c.missed(descent.worst, headings, rollout.eased);
        }
        return false;
    }

    void push(PlanCandidate c, Pushed pushed) {
        double[] best = played(c.ticks);
        try {
            double step = FIRST_PUSH;
            for (int i = 0; i < MOST_PUSHES && step > LEAST_PUSH; i++) {
                boolean further = gains(c, best, pushed, step);
                best = further ? played(c.ticks) : best;
                step *= further ? 2.0 : 0.3;
            }
        } finally {
            rows.ahead = null;
        }
    }

    private boolean gains(PlanCandidate c, double[] from, Pushed pushed, double step) {
        double[] headings = from.clone();
        double[] ahead = pushed.beyond(step);
        double least = ahead[2] - step;
        rows.ahead = ahead;
        if (descent.descend(c.plan, headings, SOLVE_ROUNDS) && pushed.gained()) {
            return true;
        }
        for (double back : BACKS) {
            double nearer = rows.reached - back * descent.worst;
            if (descent.worst > step || nearer <= least) {
                return false;
            }
            rows.ahead = pushed.beyond(nearer - least);
            boolean solved = descent.descend(c.plan, headings, SOLVE_ROUNDS);
            if (solved && pushed.gained()) {
                return true;
            }
        }
        return false;
    }

    interface Pushed {
        double[] beyond(double step);

        boolean gained();
    }

    private double[] played(int ticks) {
        double[] out = new double[WindowRollout.MAX_TICKS];
        for (int t = 0; t < rollout.length; t++) {
            out[t] = rollout.yaws[t] - WindowRollout.turn(rollout.keys[t]);
        }
        Arrays.fill(out, rollout.length, out.length, out[Math.max(0, rollout.length - 1)]);
        return out;
    }

    private double[] headings(PlanCandidate c, int start) {
        if (start == 0) {
            return c.start.clone();
        }
        if (!OLD && c.grab != null && start <= 2) {
            boolean alongX = c.plan.contact(c.plan.size() - 1).ladder.normalX == 0;
            double toGoal = alongX ? goalX - c.trail[c.ticks][0] : goalZ - c.trail[c.ticks][1];
            double wish = LEAN * (start == 1 ? 1.0 : -1.0) * (toGoal < 0.0 ? -1.0 : 1.0);
            return descent.lean(c.plan, c.start, alongX ? wish : 0.0, alongX ? 0.0 : wish);
        }
        if (!OLD && c.held != null && start == (c.grab == null ? 1 : 3)) {
            double[] other = follow(c, pressing(c), FOLLOW_WIDTH, FOLLOW_TURNS);
            if (other != null) {
                return other;
            }
        }
        if (!OLD && c.held == null && c.grab == null && c.closeAtLast()) {
            double[] other = patient(c);
            if (other != null) {
                return other;
            }
        }
        double[] near = start >= PLAIN_STARTS && start % 2 != 0 ? c.nearestHeadings(rollout.eased) : null;
        Random random = new Random(start * (near == null ? 31L : 77L));
        if (near != null) {
            double size = NEAR_NOISE[random.nextInt(NEAR_NOISE.length)];
            int from = random.nextInt(c.ticks);
            int to = Math.min(c.ticks, from + 1 + random.nextInt(c.ticks));
            WindowSearch.disturb(near, from, to, 0.6, size, random);
            return near;
        }
        double[] headings = c.start.clone();
        if (start > 1) {
            WindowSearch.disturb(headings, 0, c.ticks, 0.8, START_NOISE, random);
        }
        headings = descent.relax(c.plan, headings, RELAX_ROUNDS);
        if (headings != null && descent.relaxedMiss <= SCREEN && (start % 2 != 0 || start == 4) && ease(random)) {
            headings = descent.relax(c.plan, headings, RELAX_ROUNDS);
        }
        return headings == null || descent.relaxedMiss > SCREEN ? null : headings;
    }

    private boolean ease(Random random) {
        double least = 0.25 + 0.5 * random.nextDouble();
        boolean any = false;
        for (int t = 0; t < rollout.length; t++) {
            boolean leaps = (rollout.keys[t] & FastMovement.JUMP) != 0;
            double share = descent.shares[t];
            rollout.eased[t] = share < (leaps ? 0.4 * least : least) ? WindowRollout.RELEASED
                    : leaps && share < 0.4 + 0.5 * least ? WindowRollout.SIDEWAYS : 0;
            any |= rollout.eased[t] != 0;
        }
        return any;
    }

    private double[] along(PlanCandidate c) {
        int n = c.ticks;
        double[] headings = new double[WindowRollout.MAX_TICKS];
        for (int t = 0; t < n; t++) {
            double[] a = c.trail[Math.max(0, t - 1)];
            double[] b = c.trail[Math.min(n, t + LOOK_AHEAD)];
            boolean still = Math.hypot(b[0] - a[0], b[1] - a[1]) < STANDSTILL;
            headings[t] = still && t > 0 ? headings[t - 1] : Math.toDegrees(Math.atan2(a[0] - b[0], b[1] - a[1]));
        }
        Arrays.fill(headings, n, headings.length, headings[n - 1]);
        return headings;
    }

    private double[] chase(PlanCandidate c, double[] first) {
        int n = c.ticks;
        double[] headings = first;
        double off = distance(c, headings);
        if (off == FAILED) {
            return null;
        }
        double damping = 1.0e-2;
        for (int round = 0; round < CHASE_ROUNDS; round++) {
            rollout.linearise(rows.gates);
            double[][] hessian = new double[n][n];
            double[] right = new double[n];
            for (int t = 1; t <= n; t++) {
                double ex = c.trail[t][0] - rollout.states[t].posX;
                double ez = c.trail[t][1] - rollout.states[t].posZ;
                for (int j = 0; j < t; j++) {
                    double ax = -rollout.gainX[t][j] * rollout.thrustZ[j];
                    double az = rollout.gainZ[t][j] * rollout.thrustX[j];
                    right[j] += ax * ex + az * ez;
                    for (int i = 0; i <= j; i++) {
                        hessian[j][i] -= ax * rollout.gainX[t][i] * rollout.thrustZ[i];
                        hessian[j][i] += az * rollout.gainZ[t][i] * rollout.thrustX[i];
                    }
                }
            }
            boolean gained = false;
            for (int attempt = 0; attempt < CHASE_TRIES && !gained; attempt++) {
                double[] step = descent.math.cholesky(hessian, right, damping);
                double[] next = headings.clone();
                for (int j = 0; j < n; j++) {
                    next[j] += Math.toDegrees(Math.max(-CHASE_TURN, Math.min(CHASE_TURN, step[j])));
                }
                double now = distance(c, next);
                if (now < off * CHASE_GAIN) {
                    off = now;
                    headings = next;
                    damping = Math.max(1.0e-5, damping * 0.3);
                    gained = true;
                } else {
                    damping *= 6.0;
                }
            }
            if (!gained) {
                break;
            }
        }
        return headings;
    }

    private double distance(PlanCandidate c, double[] headings) {
        if (!descent.play(c.plan, headings) || rollout.length != c.ticks) {
            return FAILED;
        }
        double sum = 0.0;
        for (int t = 1; t <= c.ticks; t++) {
            double dx = c.trail[t][0] - rollout.states[t].posX;
            double dz = c.trail[t][1] - rollout.states[t].posZ;
            sum += dx * dx + dz * dz;
        }
        return sum;
    }
}

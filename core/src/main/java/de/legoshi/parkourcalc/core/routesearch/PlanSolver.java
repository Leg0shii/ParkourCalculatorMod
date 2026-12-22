package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Random;
import java.util.function.BooleanSupplier;

final class PlanSolver {

    static final double SCREEN = 0.15;
    private static final double MARGIN = 2.0e-5;
    private static final int RELAX_ROUNDS = 25;
    private static final int SOLVE_ROUNDS = 40;
    private static final int CHASE_ROUNDS = 15;
    private static final int CHASE_TRIES = 6;
    private static final double CHASE_TURN = 0.7;
    private static final double CHASE_GAIN = 0.999;
    private static final double STANDSTILL = 0.05;
    private static final int LOOK_AHEAD = 3;
    private static final double START_NOISE = 25.0;
    private static final int PLAIN_STARTS = 10;
    private static final double[] NEAR_NOISE = {0.3, 1.0, 3.0, 10.0};
    private static final double FAILED = Double.MAX_VALUE;

    private final WindowRollout rollout;
    private final WindowRows rows;
    private final WindowDescent descent;
    private final WindowDescent.Replay replay;

    PlanSolver(WindowScene scene, FastPlayer origin, WindowRows.Target target, WindowDescent.Replay replay, BooleanSupplier spent) {
        this.rollout = new WindowRollout(origin, scene);
        this.rows = new WindowRows(scene, rollout, target);
        this.rows.margin = MARGIN;
        this.rows.stepsFromEdge = true;
        this.replay = replay;
        this.descent = new WindowDescent(rollout, rows, replay, spent);
    }

    long sims() {
        return rollout.ticks;
    }

    long work() {
        return rollout.ticks + descent.math.work();
    }

    boolean screen(PlanCandidate c) {
        if (!descent.play(c.plan, WindowSearch.CIRCLE) || rollout.length != c.ticks) {
            return false;
        }
        double[] headings = chase(c);
        if (headings == null) {
            return false;
        }
        c.start = descent.relax(c.plan, headings, RELAX_ROUNDS);
        c.miss = c.start == null ? FAILED : descent.relaxedMiss;
        return c.miss < SCREEN;
    }

    int deadEnd(PlanCandidate c) {
        return c.start == null ? WindowRollout.NONE : descent.deadEnd(c.plan, c.start, RELAX_ROUNDS, SCREEN);
    }

    boolean attempt(PlanCandidate c, int start) {
        double[] headings = headings(c, start);
        if (headings == null) {
            return false;
        }
        if (descent.solve(c.plan, headings, SOLVE_ROUNDS) && replay.gained()) {
            return true;
        }
        if (!descent.impossible) {
            c.missed(descent.worst, headings);
        }
        return false;
    }

    private double[] headings(PlanCandidate c, int start) {
        if (start == 0) {
            return c.start.clone();
        }
        double[] near = start >= PLAIN_STARTS && start % 2 != 0 ? c.nearestHeadings() : null;
        if (near != null) {
            Random random = new Random(start * 77L);
            double size = NEAR_NOISE[random.nextInt(NEAR_NOISE.length)];
            int from = random.nextInt(c.ticks);
            int to = Math.min(c.ticks, from + 1 + random.nextInt(c.ticks));
            WindowSearch.disturb(near, from, to, 0.6, size, random);
            return near;
        }
        double[] headings = c.start.clone();
        WindowSearch.disturb(headings, 0, c.ticks, 0.8, START_NOISE, new Random(start * 31L));
        headings = descent.relax(c.plan, headings, RELAX_ROUNDS);
        return headings == null || descent.relaxedMiss > SCREEN ? null : headings;
    }

    private double[] chase(PlanCandidate c) {
        int n = c.ticks;
        double[] headings = new double[WindowRollout.MAX_TICKS];
        for (int t = 0; t < n; t++) {
            double[] a = c.trail[Math.max(0, t - 1)];
            double[] b = c.trail[Math.min(n, t + LOOK_AHEAD)];
            boolean still = Math.hypot(b[0] - a[0], b[1] - a[1]) < STANDSTILL;
            headings[t] = still && t > 0 ? headings[t - 1] : Math.toDegrees(Math.atan2(a[0] - b[0], b[1] - a[1]));
        }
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

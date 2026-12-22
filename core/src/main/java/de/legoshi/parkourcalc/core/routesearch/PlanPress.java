package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

final class PlanPress {

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int LATEST = 3;
    private static final int LONGEST = 3;
    private static final int MOST = 3;

    static final class Start {
        final double[] headings;
        final double miss;
        final WindowSides.Side side;

        Start(double[] headings, double miss, WindowSides.Side side) {
            this.side = side;
            this.headings = headings;
            this.miss = miss;
        }
    }

    private final WindowDescent descent;
    private final WindowRollout rollout;

    PlanPress(WindowDescent descent) {
        this.descent = descent;
        rollout = descent.rollout;
    }

    List<Start> starts(PlanCandidate c, double[] free, double below) {
        List<Start> out = new ArrayList<Start>();
        if (!descent.play(c.plan, free) || rollout.length != c.ticks) {
            return out;
        }
        boolean[] ground = new boolean[c.ticks + 1];
        for (int t = 0; t <= c.ticks; t++) {
            ground[t] = rollout.states[t].onGround;
        }
        try {
            for (int t = 0; t < c.ticks; t++) {
                if (!ground[t + 1] && (t == 0 || ground[t])) {
                    int end = t + 1;
                    while (end < c.ticks && !ground[end]) {
                        end++;
                    }
                    for (int[] side : SIDES) {
                        press(c, free, side, t, end, below, out);
                    }
                }
            }
        } finally {
            rollout.stop = null;
            descent.rows.sides.passed = null;
        }
        out.sort(Comparator.comparingDouble(s -> s.miss));
        return out.size() > MOST ? out.subList(0, MOST) : out;
    }

    private void press(PlanCandidate c, double[] free, int[] side, int leave, int end, double below, List<Start> out) {
        double into = Math.toDegrees(Math.atan2(-side[0], side[1]));
        int before = -1;
        for (int from = leave; from < Math.min(end, leave + LATEST); from++) {
            double[] headings = free.clone();
            Arrays.fill(headings, from, end, into);
            rollout.stop = null;
            descent.rows.sides.passed = null;
            rollout.realWalls = true;
            descent.play(c.plan, headings);
            rollout.realWalls = false;
            int hit = from + 1;
            while (hit < end && hit <= rollout.length && stopped(rollout.states[hit - 1], rollout.states[hit], side) == null) {
                hit++;
            }
            if (hit >= end || hit > rollout.length) {
                return;
            }
            if (hit == before) {
                continue;
            }
            before = hit;
            WindowSides.Side wall = stopped(rollout.states[hit - 1], rollout.states[hit], side).on(hit);
            rollout.stop = wall;
            descent.rows.sides.passed = wall;
            for (int until = hit; until < Math.min(end, hit + LONGEST); until++) {
                System.arraycopy(free, until, headings, until, end - until);
                if (descent.play(c.plan, headings) && rollout.length == c.ticks) {
                    double[] start = descent.relaxQuickly(c.plan, headings, null);
                    if (start != null && descent.relaxedMiss < below) {
                        out.add(new Start(start, descent.relaxedMiss, wall));
                    }
                }
                Arrays.fill(headings, from, end, into);
            }
        }
    }

    boolean solve(PlanCandidate c, Start start, int rounds) {
        descent.rows.sides.passed = start.side;
        try {
            return descent.stopped(c.plan, start.headings, rounds, start.side);
        } finally {
            descent.rows.sides.passed = null;
        }
    }

    private static WindowSides.Side stopped(FastPlayer before, FastPlayer p, int[] side) {
        if (!p.collidedHorizontally) {
            return null;
        }
        boolean x = p.motionX == 0.0 && way(p.posX - before.posX, before.motionX, side[0]) != 0.0;
        boolean z = p.motionZ == 0.0 && way(p.posZ - before.posZ, before.motionZ, side[1]) != 0.0;
        if (x && (side[0] != 0 || !z)) {
            return new WindowSides.Side(way(p.posX - before.posX, before.motionX, side[0]) > 0.0 ? 0 : 1, p.posX);
        }
        return z ? new WindowSides.Side(way(p.posZ - before.posZ, before.motionZ, side[1]) > 0.0 ? 2 : 3, p.posZ) : null;
    }

    private static double way(double moved, double motion, int side) {
        return moved != 0.0 ? moved : side != 0 ? side : motion;
    }
}

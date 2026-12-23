package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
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
    private static final boolean PRESSES_LATE = !"false".equals(System.getProperty("pkc.plan.pressesLate"));
    private static final boolean AT_LANDING = !"false".equals(System.getProperty("pkc.plan.landingWalls"));

    static final class Start {
        final double[] headings;
        final double miss;
        final WindowSides.Side side;
        private boolean late;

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
        return starts(c, free, below, null);
    }

    List<Start> starts(PlanCandidate c, double[] free, double below, WindowSides.Side also) {
        List<Start> out = new ArrayList<Start>();
        descent.against(also);
        if (!descent.play(c.plan, free) || rollout.length != c.ticks) {
            descent.against(null);
            return out;
        }
        boolean[] ground = new boolean[c.ticks + 1];
        for (int t = 0; t <= c.ticks; t++) {
            ground[t] = rollout.states[t].onGround;
        }
        try {
            int first = c.held == null ? 0 : c.held.release;
            for (int t = first; t < c.ticks; t++) {
                if (!ground[t + 1] && (t == first || ground[t]) || AT_LANDING && t == first && !ground[t]) {
                    int end = t + 1;
                    while (end < c.ticks && !ground[end]) {
                        end++;
                    }
                    for (int[] side : SIDES) {
                        press(c, free, side, t, end, below, also, out);
                    }
                }
            }
        } finally {
            descent.against(null);
        }
        out.sort(Comparator.comparingDouble(s -> s.miss));
        List<Start> kept = new ArrayList<Start>(most(out, false, MOST));
        kept.addAll(most(out, true, 1));
        return kept;
    }

    private static List<Start> most(List<Start> starts, boolean late, int most) {
        List<Start> out = new ArrayList<Start>();
        for (Start start : starts) {
            if (start.late == late && out.size() < most) {
                out.add(start);
            }
        }
        return out;
    }

    private void press(PlanCandidate c, double[] free, int[] side, int leave, int end, double below, WindowSides.Side also, List<Start> out) {
        double into = Math.toDegrees(Math.atan2(-side[0], side[1]));
        int before = -1;
        int last = AT_LANDING ? end : end - 1;
        int tried = 0;
        boolean late = false;
        for (int from = leave; from < (PRESSES_LATE ? end : Math.min(end, leave + LATEST)) && tried < LATEST; from++) {
            double[] headings = free.clone();
            Arrays.fill(headings, from, end, into);
            descent.against(null);
            rollout.realWalls = true;
            descent.play(c.plan, headings);
            rollout.realWalls = false;
            int hit = from + 1;
            while (hit <= last && hit <= rollout.length && !stops(rollout.states[hit], side)) {
                hit++;
            }
            if (hit > last || hit > rollout.length) {
                if (PRESSES_LATE && (hit <= last || passesOver(from, last))) {
                    late = true;
                    continue;
                }
                return;
            }
            if (hit == before) {
                continue;
            }
            before = hit;
            tried++;
            FastPlayer p = rollout.states[hit];
            WindowSides.Side wall = side[0] != 0 ? WindowSides.joined(side[0] > 0 ? 0 : 1, p.posX, also) : WindowSides.joined(side[1] > 0 ? 2 : 3, p.posZ, also);
            if (wall == also) {
                return;
            }
            descent.against(wall);
            for (int until = hit; until == hit || until < Math.min(end, hit + LONGEST); until++) {
                System.arraycopy(free, until, headings, until, end - until);
                if (descent.play(c.plan, headings) && rollout.length == c.ticks) {
                    double[] start = descent.relaxQuickly(c.plan, headings, null);
                    if (start != null && descent.relaxedMiss < below) {
                        Start press = new Start(start, descent.relaxedMiss, wall);
                        press.late = late || from >= leave + LATEST;
                        out.add(press);
                    }
                }
                Arrays.fill(headings, from, end, into);
            }
        }
    }

    private boolean passesOver(int from, int last) {
        double floor = rollout.states[last].posY + PlanReach.SAME;
        for (int t = from + 1; t <= last; t++) {
            FastPlayer p = rollout.states[t];
            for (int x = WindowScene.floor(p.posX - WindowScene.HALF_WIDTH); x <= WindowScene.floor(p.posX + WindowScene.HALF_WIDTH); x++) {
                for (int z = WindowScene.floor(p.posZ - WindowScene.HALF_WIDTH); z <= WindowScene.floor(p.posZ + WindowScene.HALF_WIDTH); z++) {
                    if (standsUnder(p, x, z, floor)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean standsUnder(FastPlayer p, int x, int z, double floor) {
        for (int y = WindowScene.floor(floor) - 1; y <= WindowScene.floor(p.posY); y++) {
            BlockKind kind = rollout.scene.real.at(x, y, z);
            for (int i = 0; i < kind.boxCount; i++) {
                double top = y + kind.boxes[6 * i + 4];
                boolean under = kind.boxes[6 * i] + x < p.posX + WindowScene.HALF_WIDTH && kind.boxes[6 * i + 3] + x > p.posX - WindowScene.HALF_WIDTH
                        && kind.boxes[6 * i + 2] + z < p.posZ + WindowScene.HALF_WIDTH && kind.boxes[6 * i + 5] + z > p.posZ - WindowScene.HALF_WIDTH;
                if (under && top > floor && top <= p.posY + PlanReach.SAME) {
                    return true;
                }
            }
        }
        return false;
    }

    boolean solve(PlanCandidate c, Start start, int rounds) {
        descent.against(start.side);
        try {
            return descent.descend(c.plan, start.headings, rounds);
        } finally {
            descent.against(null);
        }
    }

    private static boolean stops(FastPlayer p, int[] side) {
        return p.collidedHorizontally && (side[0] != 0 ? p.motionX : p.motionZ) == 0.0;
    }
}

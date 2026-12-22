package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class PlanMovesFloorWalls {

    static final boolean ON = !"false".equals(System.getProperty("pkc.plan.floorWalls"));
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int LONGEST = 3;
    private static final int PLACES = 3;
    private static final double[] SLANTS = {30.0, -30.0};
    private static final int MOST = 4;
    private static final double CLOSE = PlanEdgeTry.NEAR;

    private final WindowDescent descent;
    private final WindowRollout rollout;
    private final PlanOdds odds;

    PlanMovesFloorWalls(WindowDescent descent, PlanOdds odds) {
        this.descent = descent;
        this.rollout = descent.rollout;
        this.odds = odds;
    }

    boolean worth(PlanCandidate c) {
        return ON && !c.walls && c.side == null && c.start != null && c.held == null && odds.worth(c.miss);
    }

    void tell(double miss, boolean landed) {
        odds.tell(miss, landed);
    }

    List<PlanPress.Start> starts(PlanCandidate c, double below) {
        double[] free = c.start;
        if (!descent.play(c.plan, free) || rollout.length != c.ticks) {
            return Collections.emptyList();
        }
        boolean[] ground = new boolean[c.ticks + 1];
        for (int t = 0; t <= c.ticks; t++) {
            ground[t] = rollout.states[t].onGround;
        }
        List<PlanPress.Start> out = new ArrayList<PlanPress.Start>();
        try {
            for (int first = 0; first < c.ticks; first++) {
                if (!ground[first] || first > 0 && ground[first - 1]) {
                    continue;
                }
                int leave = first;
                while (leave < c.ticks && ground[leave + 1]) {
                    leave++;
                }
                for (int[] side : SIDES) {
                    for (double slant : SLANTS) {
                        press(c, free, side, slant, first, leave, below, out);
                    }
                }
            }
        } finally {
            descent.against(null);
        }
        out.sort(Comparator.comparingDouble(s -> s.miss));
        return out.size() > MOST ? out.subList(0, MOST) : out;
    }

    private void press(PlanCandidate c, double[] free, int[] side, double slant, int first, int leave, double below, List<PlanPress.Start> out) {
        double into = Math.toDegrees(Math.atan2(-side[0], side[1])) + slant;
        int places = 0;
        for (int from = first; from < leave && places < PLACES; from++) {
            double[] headings = free.clone();
            int last = Math.min(leave, from + LONGEST);
            for (int t = from; t < last; t++) {
                headings[t] = into;
            }
            int hit = hit(c, headings, side, from, last);
            if (hit < 0) {
                continue;
            }
            places++;
            FastPlayer p = rollout.states[hit];
            descent.against(side[0] != 0 ? new WindowSides.Side(side[0] > 0 ? 0 : 1, p.posX) : new WindowSides.Side(side[1] > 0 ? 2 : 3, p.posZ));
            for (int until = hit; until <= last; until++) {
                System.arraycopy(free, until, headings, until, free.length - until);
                if (descent.play(c.plan, headings) && rollout.length == c.ticks) {
                    double[] start = descent.relaxQuickly(c.plan, headings, null);
                    if (start != null && descent.relaxedMiss < Math.max(below, CLOSE)) {
                        out.add(new PlanPress.Start(start, descent.relaxedMiss, rollout.stop));
                    }
                }
                if (until < last) {
                    headings[until] = into;
                }
            }
        }
    }

    private int hit(PlanCandidate c, double[] headings, int[] side, int from, int last) {
        descent.against(null);
        rollout.realWalls = true;
        descent.play(c.plan, headings);
        rollout.realWalls = false;
        for (int t = from + 1; t <= Math.min(last, rollout.length); t++) {
            FastPlayer p = rollout.states[t];
            if (p.collidedHorizontally && (side[0] != 0 ? p.motionX : p.motionZ) == 0.0) {
                return t;
            }
        }
        return -1;
    }
}

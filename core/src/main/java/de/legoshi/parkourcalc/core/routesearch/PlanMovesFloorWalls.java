package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class PlanMovesFloorWalls {

    static final boolean ON = !"false".equals(System.getProperty("pkc.plan.floorWalls"));
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int LONGEST = 3;
    private static final int PLACES = 3;
    private static final double[] SLANTS = {30.0, -30.0};

    static final class Start {
        final double[] headings;
        final WindowSides.Side side;
        final double[] x;
        final double[] z;

        private Start(double[] headings, WindowSides.Side side, double[] x, double[] z) {
            this.headings = headings;
            this.side = side;
            this.x = x;
            this.z = z;
        }
    }

    private final WindowDescent descent;
    private final WindowRollout rollout;
    private final PlanOdds odds;

    PlanMovesFloorWalls(WindowDescent descent, PlanOdds odds) {
        this.descent = descent;
        this.rollout = descent.rollout;
        this.odds = odds;
    }

    boolean worth(PlanCandidate c) {
        return ON && !c.alongWalls && !c.walls && c.side == null && c.start != null && c.held == null && c.grab == null && odds.worth(c.miss);
    }

    void tell(double miss, boolean landed, double price) {
        odds.pay(miss, landed, price);
    }

    List<Start> starts(PlanCandidate c) {
        double[] free = c.start;
        descent.against(null);
        if (!descent.play(c.plan, free) || rollout.length != c.ticks) {
            return Collections.emptyList();
        }
        boolean[] ground = new boolean[c.ticks + 1];
        double[] x = new double[c.ticks + 1];
        double[] z = new double[c.ticks + 1];
        for (int t = 0; t <= c.ticks; t++) {
            ground[t] = rollout.states[t].onGround;
            x[t] = rollout.states[t].posX;
            z[t] = rollout.states[t].posZ;
        }
        List<Start> out = new ArrayList<Start>();
        for (int first = 0; first < c.ticks; first++) {
            if (!ground[first] || first > 0 && ground[first - 1]) {
                continue;
            }
            int leave = first;
            while (leave < c.ticks && ground[leave + 1]) {
                leave++;
            }
            for (int[] side : SIDES) {
                touch(c, free, side, first, leave, x, z, out);
            }
        }
        return out;
    }

    private void touch(PlanCandidate c, double[] free, int[] side, int first, int leave, double[] x, double[] z, List<Start> out) {
        int before = -1;
        int places = 0;
        for (int from = first; from < leave && places < PLACES; from++) {
            double[] headings = null;
            int hit = -1;
            for (int s = 0; s < SLANTS.length && hit < 0; s++) {
                double into = Angles.deg(Math.atan2(-side[0], side[1])) + SLANTS[s];
                headings = free.clone();
                int last = Math.min(leave, from + LONGEST);
                for (int t = from; t < last; t++) {
                    headings[t] = into;
                }
                hit = hit(c, headings, side, from, last);
            }
            if (hit < 0 || hit == before) {
                continue;
            }
            before = hit;
            places++;
            boolean alongX = side[0] != 0;
            double wall = alongX ? rollout.states[hit].posX : rollout.states[hit].posZ;
            System.arraycopy(free, hit, headings, hit, free.length - hit);
            double[] alongWallX = x.clone();
            double[] alongWallZ = z.clone();
            (alongX ? alongWallX : alongWallZ)[hit] = wall;
            out.add(new Start(headings, new WindowSides.Side(alongX ? side[0] > 0 ? 0 : 1 : side[1] > 0 ? 2 : 3, wall, null, PlanPress.ONE_FLIGHT ? first + 1 : 0, PlanPress.ONE_FLIGHT ? leave : Integer.MAX_VALUE), alongWallX, alongWallZ));
        }
    }

    private int hit(PlanCandidate c, double[] headings, int[] side, int from, int last) {
        rollout.realWalls = true;
        descent.play(c.plan, headings);
        rollout.realWalls = false;
        for (int t = from + 1; t <= Math.min(last, rollout.reached()); t++) {
            FastPlayer p = rollout.states[t];
            if (p.collidedHorizontally && (side[0] != 0 ? p.motionX : p.motionZ) == 0.0) {
                return t;
            }
        }
        return -1;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class PlanMovesOver {

    static final boolean ON = !"false".equals(System.getProperty("pkc.plan.over"));
    private static final double NEAR = 0.01;
    private static final double SOLVED = 0.001;
    private static final double HOPELESS = 0.4;
    private static final double GAIN = 0.7;
    private static final int MOST = 3;
    private static final int ROUNDS = 3;

    private final WindowDescent descent;
    private final PlanOdds odds;

    PlanMovesOver(WindowDescent descent, PlanOdds odds) {
        this.descent = descent;
        this.odds = odds;
    }

    static boolean at(WindowPlan plan, int tick) {
        return tick >= 0 && tick < Long.SIZE && (plan.over >> tick & 1L) != 0L;
    }

    static List<double[]> back(WindowPlan plan, WindowRollout rollout, int tick) {
        int from = tick > 0 && at(plan, tick - 1) ? rollout.standsOn[tick - 1] : WindowRollout.NONE;
        return from < 0 ? null : plan.contact(from).rects;
    }

    void widen(PlanCandidate c) {
        double before = c.miss;
        if (!ON || c.start == null || before <= SOLVED || before >= HOPELESS || !odds.worth(before)) {
            return;
        }
        long best = 0L;
        long tried = 0L;
        long turned = descent.quick.turned;
        for (int round = 0; round < ROUNDS; round++) {
            c.plan.over = best;
            double kept = c.miss;
            List<Integer> ticks = ticks(c);
            if (ticks.isEmpty() && round == 0) {
                c.plan.over = 0L;
                return;
            }
            for (int tick : ticks) {
                double[] start = (tried >> tick & 1L) != 0L ? null : over(c, tick);
                tried |= 1L << tick;
                if (start != null && descent.relaxedMiss < c.miss && descent.relaxedMiss < GAIN * before) {
                    best = c.plan.over;
                    c.start = start;
                    c.miss = descent.relaxedMiss;
                }
            }
            if (c.miss >= kept || c.miss < SOLVED) {
                break;
            }
        }
        c.plan.over = best;
        odds.pay(before, best != 0L && (c.miss < SOLVED || before >= PlanSolver.SCREEN && c.miss < PlanSolver.SCREEN), PlanSolver.screenPrice(descent.quick, turned));
    }

    private double[] over(PlanCandidate c, int tick) {
        c.plan.over = 1L << tick;
        return descent.relaxQuickly(c.plan, c.start, null);
    }

    private List<Integer> ticks(PlanCandidate c) {
        WindowRollout rollout = descent.rollout;
        if (!descent.play(c.plan, c.start) || rollout.length != c.ticks) {
            return Collections.emptyList();
        }
        List<Integer> out = new ArrayList<Integer>();
        double[] past = new double[c.ticks];
        for (int t = 1; t < Math.min(c.ticks, Long.SIZE); t++) {
            FastPlayer p = rollout.states[t];
            if (rollout.standsOn[t] < 0 || !p.onGround || rollout.stepsTo[t] >= 0) {
                continue;
            }
            past[t] = past(c.plan.contact(rollout.standsOn[t]).rects, p.posX, p.posZ);
            if (past[t] > -NEAR) {
                out.add(t);
            }
        }
        out.sort(Comparator.comparingDouble(t -> -past[t]));
        return out.size() > MOST ? out.subList(0, MOST) : out;
    }

    static double past(List<double[]> rects, double x, double z) {
        double least = Double.MAX_VALUE;
        for (double[] r : rects) {
            least = Math.min(least, Math.max(Math.max(r[0] - x, x - r[1]), Math.max(r[2] - z, z - r[3])));
        }
        return least;
    }
}

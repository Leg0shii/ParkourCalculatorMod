package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

final class PlanWholeGround {

    private static final int TRIES = 12;

    String by = "";
    private final PlanSolver solver;
    private final FastPlayer origin;
    private boolean landed;
    private int ticks;

    PlanWholeGround(WindowScene scene, FastPlayer origin, WindowRows.Target target, final PlanWholeSolver.Judge judge, BooleanSupplier spent) {
        this.origin = origin;
        this.solver = new PlanSolver(scene, origin, target, new WindowDescent.Replay() {
            @Override
            public boolean lands(WindowRollout rollout) {
                landed = rollout.length <= ticks && judge.lands(Arrays.copyOf(rollout.keys, rollout.length), Arrays.copyOf(rollout.yaws, rollout.length));
                return landed;
            }

            @Override
            public boolean gained() {
                return landed;
            }
        }, spent);
    }

    static boolean covers(List<PlanCandidate> way) {
        return way.size() == 1 && way.get(0).held == null && way.get(0).grab == null;
    }

    boolean walk(PlanCandidate c, double[] headings, double[] x, double[] z) {
        solver.startAt(origin, 0);
        landed = false;
        ticks = c.ticks;
        by = "walk";
        double[] whole = Arrays.copyOf(headings, WindowRollout.MAX_TICKS);
        Arrays.fill(whole, c.ticks, whole.length, headings[c.ticks - 1]);
        return solver.alongEdge(c, whole, x, z);
    }

    boolean land(PlanCandidate c, double[] headings, byte[] eased) {
        solver.startAt(origin, 0);
        double[] screened = c.start;
        double[] whole = Arrays.copyOf(headings, WindowRollout.MAX_TICKS);
        Arrays.fill(whole, c.ticks, whole.length, headings[c.ticks - 1]);
        landed = false;
        ticks = c.ticks;
        c.start = whole;
        c.eased = eased;
        for (int i = 0; i < TRIES; i++) {
            if (i == 1) {
                c.eased = null;
                if (screened == null && !solver.screen(c)) {
                    return false;
                }
                c.start = screened == null ? c.start : screened;
            }
            if (solver.attempt(c, i == 0 ? 0 : i - 1)) {
                by = "ground " + i;
                return true;
            }
        }
        return false;
    }
}

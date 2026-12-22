package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Collections;

final class PlanEdgeTry {

    enum Verdict { UNKNOWN, CLOSED, OPEN }

    private static final boolean SURE = Boolean.getBoolean("pkc.route.sureEdges");
    private static final double NEAR = 0.01;
    static final int TURNS = 6;
    private static final int NODES = 40;
    private static final double ENOUGH = 1.0e-3;
    private static final double NO_ROOM = -3.0e-4;
    private static final double FAR = -0.03;
    private static final double FARTHER = -0.3;

    private final WindowScene scene;
    private final WindowRollout rollout;
    private final WindowRows rows;
    private PlanEdgeStart start;
    private long solved;

    PlanEdgeTry(WindowScene scene, FastPlayer origin, WindowRows.Target target) {
        this.scene = scene;
        rollout = new WindowRollout(origin, scene);
        rows = new WindowRows(scene, rollout, target);
        rows.stepsFromEdge = true;
    }

    void startAt(FastPlayer from, int tick) {
        rollout.startAt(from);
        rows.offset = tick;
    }

    static boolean asks(PlanCandidate c) {
        return c.miss < (plain(c) ? PlanSolver.SCREEN : NEAR);
    }

    private static boolean plain(PlanCandidate c) {
        return SURE && c.held == null && c.grab == null;
    }

    Verdict ask(PlanCandidate c, double[] played, byte[] eased) {
        rows.anyMotion = c.grab != null;
        System.arraycopy(eased, 0, rollout.eased, 0, eased.length);
        if (played == null || !rollout.play(c.plan, played) || rollout.length != c.ticks) {
            return Verdict.UNKNOWN;
        }
        PlanEdge edge = new PlanEdge(Collections.singletonList(new PlanEdge.Part(scene, rollout, rows, c.plan)));
        PlanEdgeSearch search = new PlanEdgeSearch(edge);
        search.run(NODES, ENOUGH, plain(c) ? FARTHER : FAR);
        boolean open = search.best != null && search.best.room > 0.0;
        if (open) {
            start = new PlanEdgeStart(edge, search.best);
        }
        solved += edge.work();
        if (open) {
            return Verdict.OPEN;
        }
        boolean fits = search.best != null && (!plain(c) || search.best.room > NO_ROOM);
        return search.far || fits || search.nodes >= NODES ? Verdict.UNKNOWN : Verdict.CLOSED;
    }

    long work() {
        return rollout.ticks + solved;
    }

    double[] headings(int turn, byte[] eased) {
        return start.headings(turn, eased);
    }
}

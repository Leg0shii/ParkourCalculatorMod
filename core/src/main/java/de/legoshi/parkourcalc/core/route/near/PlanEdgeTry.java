package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Arrays;
import java.util.Collections;

final class PlanEdgeTry {

    enum Verdict { UNKNOWN, CLOSED, OPEN }

    static final double NEAR = 0.01;
    static final int TURNS = 6;
    private static final int NODES = 40;
    private static final double ENOUGH = 1.0e-3;
    private static final double FAR = -0.03;

    private final WindowScene scene;
    private final WindowRollout rollout;
    private final WindowRows rows;
    private PlanEdgeStart start;
    private PlanEdge.Found widest;
    private PlanEdgeWalks walked;
    private long solved;
    boolean tight;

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

    void against(WindowSides.Side side) {
        rollout.stop = side;
        rows.sides.passed = side;
    }

    Verdict ask(PlanCandidate c) {
        return ask(c, c.start, null, null);
    }

    Verdict ask(PlanCandidate c, double[] headings, double[] alongX, double[] alongZ) {
        tight = false;
        rows.anyMotion = c.grab != null;
        Arrays.fill(rollout.eased, (byte) 0);
        if (headings == null || !rollout.play(c.plan, headings) || rollout.length != c.ticks) {
            return Verdict.UNKNOWN;
        }
        PlanEdge edge = new PlanEdge(Collections.singletonList(new PlanEdge.Part(scene, rollout, rows, c.plan)));
        if (alongX != null) {
            edge.along(alongX, alongZ);
        }
        PlanEdgeSearch search = new PlanEdgeSearch(edge);
        search.run(NODES, ENOUGH, FAR);
        boolean open = search.best != null && search.best.room > 0.0;
        if (open) {
            start = new PlanEdgeStart(edge, search.best);
            widest = search.best;
        }
        solved += edge.work();
        tight = !open && !search.far && search.best != null && search.best.room > -PlanCandidate.NO_ROOM;
        if (open) {
            return Verdict.OPEN;
        }
        return search.far || search.best != null || search.nodes >= NODES || edge.onLadder() ? Verdict.UNKNOWN : Verdict.CLOSED;
    }

    PlanEdgeWalks walks(PlanCandidate c) {
        return walks(c, start.headings(0, new byte[rollout.eased.length]), widest.x, widest.z);
    }

    PlanEdgeWalks walks(PlanCandidate c, double[] along, double[] x, double[] z) {
        rows.anyMotion = c.grab != null;
        solved += walked == null ? 0L : walked.work;
        PlanEdgeWalks out = new PlanEdgeWalks(scene, rollout, rows, c.plan, c.ticks);
        walked = out;
        out.run(along, x, z);
        return out;
    }

    long work() {
        return rollout.ticks + solved + (walked == null ? 0L : walked.work);
    }

    double[] headings(int turn, byte[] eased) {
        return start.headings(turn, eased);
    }
}

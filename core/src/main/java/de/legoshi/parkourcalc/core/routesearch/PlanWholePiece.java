package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;

final class PlanWholePiece {

    private static final int MOST_TURNS = 24;

    final int ticks;
    final int ladder;
    final double height;
    boolean chains;
    boolean alone;
    private boolean dead;
    private PlanDraft draft;
    private PlanMap from;
    private PlanCandidate candidate;
    private final List<PlanCandidate> others = new ArrayList<PlanCandidate>(0);

    PlanWholePiece(PlanDraft draft, PlanMap from, double height) {
        this.draft = draft;
        this.from = from;
        ticks = draft.ticks;
        ladder = draft.grab == null ? PlanMap.NONE : draft.grab.ladder;
        this.height = height;
    }

    PlanCandidate candidate(WindowScene scene) {
        if (candidate == null && !dead) {
            WindowPlan plan = PlanCandidate.plan(draft, from, scene);
            if (plan == null) {
                bury();
            } else {
                candidate = new PlanCandidate(plan, draft, from);
                others(scene);
                draft = null;
            }
        }
        return candidate;
    }

    List<PlanCandidate> candidates(WindowScene scene) {
        PlanCandidate first = candidate(scene);
        List<PlanCandidate> out = new ArrayList<PlanCandidate>();
        if (first != null) {
            out.add(first);
            out.addAll(others);
        }
        return out;
    }

    private void others(WindowScene scene) {
        PlanReach.Climb held = candidate.held;
        if (held == null || held.beside < 0 || held.slips()) {
            return;
        }
        for (int turn = 1; turn < Math.min(held.release, MOST_TURNS); turn++) {
            if (turn != held.turn) {
                draft.climbs[0] = held.turning(held.beside, turn);
                WindowPlan plan = PlanCandidate.plan(draft, from, scene);
                if (plan != null) {
                    others.add(new PlanCandidate(plan, draft, from));
                }
            }
        }
        draft.climbs[0] = held;
    }

    void bury() {
        dead = true;
        draft = null;
        from = null;
        candidate = null;
        others.clear();
    }
}

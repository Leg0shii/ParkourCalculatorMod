package de.legoshi.parkourcalc.core.routesearch;

final class PlanWholePiece {

    final int ticks;
    final int ladder;
    final double height;
    boolean chains;
    boolean alone;
    private boolean dead;
    private PlanDraft draft;
    private PlanMap from;
    private PlanCandidate candidate;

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
                draft = null;
            }
        }
        return candidate;
    }

    void bury() {
        dead = true;
        draft = null;
        from = null;
        candidate = null;
    }
}

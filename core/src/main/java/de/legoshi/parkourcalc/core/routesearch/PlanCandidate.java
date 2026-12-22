package de.legoshi.parkourcalc.core.routesearch;

import java.util.List;

final class PlanCandidate {

    final WindowPlan plan;
    final int ticks;
    final double[][] trail;
    final List<PlanTree.Landing> path;
    final PlanReach.Climb grab;
    final PlanReach.Climb held;
    final PlanLadder ladder;
    final int enters;
    double miss = Double.MAX_VALUE;
    double[] start;
    private static final int PATIENCE = 5;
    private static final int LATE_SHARE = 32;
    private static final double CLOSE = 3.0e-3;
    private static final double TOUCHING = 1.0e-6;
    private static final int CLOSE_PATIENCE = 30;
    private static final double CLOSER = 0.9;

    private int idle;
    private double nearest = Double.MAX_VALUE;
    private double[] nearestHeadings;

    PlanCandidate(WindowPlan plan, PlanDraft draft, PlanMap map) {
        this.plan = plan;
        this.ticks = draft.ticks;
        this.trail = draft.trail;
        this.path = draft.path;
        int last = draft.climbs.length - 1;
        grab = draft.surfaces[last] < 0 ? draft.climbs[last] : null;
        held = map.held == null ? null : draft.climbs[0];
        ladder = grab == null && held == null ? null : map.ladders[(grab == null ? held : grab).ladder];
        enters = grab == null ? Integer.MAX_VALUE : grab.enter;
        plan.maxTicks = grab == null ? plan.maxTicks : ticks;
    }

    static WindowPlan plan(PlanDraft draft, PlanMap map, WindowScene scene) {
        WindowPlan out = new WindowPlan(map.origin.onGround);
        for (int i = 0; i < draft.surfaces.length; i++) {
            double[] at = draft.anchors[i];
            boolean grabs = draft.surfaces[i] < 0;
            double height = grabs ? draft.trail[draft.ticks][2] : map.surfaces[draft.surfaces[i]].height;
            WindowContact c = grabs ? new WindowContact(at[0], height, at[1]) : scene.contactAt(at[0], height, at[1]);
            if (c.kind == null && !grabs) {
                return null;
            }
            c.ground = draft.ground[i];
            c.exit = draft.exits[i];
            c.climbedTo = i == 0 && map.held != null;
            if (!Double.isNaN(draft.roofs[i]) && !c.climbedTo) {
                double[] from = i == 0 ? new double[]{map.origin.posX, map.origin.posZ} : draft.anchors[i - 1];
                c.ceiling = scene.ceilingAt(draft.roofs[i], from[0], from[1]);
            }
            if (grabs) {
                PlanReach.Climb climb = draft.climbs[i];
                int leave = draft.path.get(draft.path.size() - 1).leg.leave;
                c.endsAtGrab = true;
                c.ladder = scene.bareLadder(map.ladders[climb.ladder], climb.enter - leave - (i > 0 ? 1 : 0), climb.sneaks);
            }
            out.contacts.add(c);
        }
        return out;
    }

    synchronized boolean hopeless(int start) {
        return nearest > TOUCHING && start % LATE_SHARE != 0 && idle >= (nearest < CLOSE ? CLOSE_PATIENCE : PATIENCE);
    }

    synchronized void failed() {
        idle++;
    }

    synchronized void missed(double worst, double[] headings) {
        if (worst < nearest * CLOSER) {
            idle = 0;
        }
        if (worst < nearest) {
            nearest = worst;
            nearestHeadings = headings.clone();
        }
    }

    synchronized double nearest() {
        return nearest;
    }

    synchronized double[] nearestHeadings() {
        return nearestHeadings == null ? null : nearestHeadings.clone();
    }
}

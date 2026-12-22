package de.legoshi.parkourcalc.core.routesearch;

final class PlanCandidate {

    final WindowPlan plan;
    final int ticks;
    final double[][] trail;
    double miss = Double.MAX_VALUE;
    double[] start;
    private double nearest = Double.MAX_VALUE;
    private double[] nearestHeadings;

    PlanCandidate(WindowPlan plan, PlanDraft draft) {
        this.plan = plan;
        this.ticks = draft.ticks;
        this.trail = draft.trail;
    }

    static WindowPlan plan(PlanDraft draft, PlanMap map, WindowScene scene) {
        WindowPlan out = new WindowPlan(map.origin.onGround);
        for (int i = 0; i < draft.surfaces.length; i++) {
            double[] at = draft.anchors[i];
            WindowContact c = scene.contactAt(at[0], map.surfaces[draft.surfaces[i]].height, at[1]);
            if (c.kind == null) {
                return null;
            }
            c.ground = draft.ground[i];
            c.exit = draft.exits[i];
            if (!Double.isNaN(draft.roofs[i])) {
                double[] from = i == 0 ? new double[]{map.origin.posX, map.origin.posZ} : draft.anchors[i - 1];
                c.ceiling = scene.ceilingAt(draft.roofs[i], from[0], from[1]);
            }
            out.contacts.add(c);
        }
        return out;
    }

    synchronized void missed(double worst, double[] headings) {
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

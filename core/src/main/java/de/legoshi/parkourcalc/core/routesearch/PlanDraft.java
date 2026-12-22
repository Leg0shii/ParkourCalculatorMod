package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;

final class PlanDraft {

    final int ticks;
    final int[] surfaces;
    final int[] ground;
    final WindowContact.Exit[] exits;
    final double[] roofs;
    final double[][] anchors;
    final double[][] trail;
    final List<PlanTree.Landing> path = new ArrayList<PlanTree.Landing>();

    PlanDraft(PlanMap map, List<PlanTree.Landing> path, int ticks, PlanCells end) {
        this.ticks = ticks;
        for (PlanTree.Landing landing : path) {
            this.path.add(landing.bare());
        }
        int before = map.origin.onGround ? 1 : 0;
        int n = path.size() + before;
        surfaces = new int[n];
        ground = new int[n];
        exits = new WindowContact.Exit[n];
        roofs = new double[n];
        anchors = new double[n][];
        trail = new double[ticks + 1][];
        for (int i = 0; i < n; i++) {
            PlanTree.Landing in = i < before ? null : path.get(i - before);
            PlanTree.Landing out = i + 1 < n ? path.get(i + 1 - before) : null;
            int landed = in == null ? 0 : in.tick;
            surfaces[i] = in == null ? map.start : in.surface;
            roofs[i] = in == null ? Double.NaN : in.leg.roof;
            ground[i] = out == null ? ticks - landed : out.leg.leave - landed + 1;
            exits[i] = out == null ? WindowContact.Exit.END : out.leg.exit;
        }
        double x = map.goalX;
        double z = map.goalZ;
        for (int i = n - 1; i >= 0; i--) {
            PlanCells cells = i < before ? map.origin() : path.get(i - before).cells;
            double[] at = map.nearest(cells, map.support[surfaces[i]], x, z);
            if (at == null) {
                at = map.nearest(cells, null, x, z);
            }
            anchors[i] = at;
            x = at[0];
            z = at[1];
        }
        double[] at = {map.goalX, map.goalZ};
        PlanCells cells = end;
        for (int t = ticks; t >= 0; t--) {
            at = map.nearest(cells, null, at[0], at[1]);
            trail[t] = at;
            cells = cells.before;
        }
    }
}

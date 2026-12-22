package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;

final class PlanDraft {

    final int ticks;
    final PlanReach.Climb grab;
    final List<PlanTree.Landing> path;
    int[] surfaces;
    int[] ground;
    WindowContact.Exit[] exits;
    double[] roofs;
    boolean[] bounces;
    int[] floors;
    PlanReach.Climb[] climbs;
    double[][] anchors;
    double[][] trail;
    boolean climbsAgain;
    int room;
    private PlanCells end;

    PlanDraft(List<PlanTree.Landing> path, int ticks, PlanCells end) {
        this.ticks = ticks;
        this.path = new ArrayList<PlanTree.Landing>(path);
        this.end = end;
        grab = path.isEmpty() ? null : path.get(path.size() - 1).leg.grab;
    }

    synchronized void place(PlanMap map) {
        if (trail != null) {
            return;
        }
        int before = map.origin.onGround ? 1 : 0;
        int n = path.size() + before;
        surfaces = new int[n];
        ground = new int[n];
        exits = new WindowContact.Exit[n];
        roofs = new double[n];
        bounces = new boolean[n];
        floors = new int[n];
        climbs = new PlanReach.Climb[n];
        anchors = new double[n][];
        double[][] placed = new double[ticks + 1][];
        for (int i = 0; i < n; i++) {
            PlanTree.Landing in = i < before ? null : path.get(i - before);
            PlanTree.Landing out = i + 1 < n ? path.get(i + 1 - before) : null;
            int landed = in == null ? 0 : in.tick;
            surfaces[i] = in == null ? map.start : in.surface;
            roofs[i] = in == null ? Double.NaN : in.leg.roof;
            bounces[i] = in != null && in.bounce > PlanReach.BOUNCE;
            floors[i] = in == null ? PlanMap.NONE : in.leg.floor;
            climbs[i] = in == null ? null : in.leg.climb;
            ground[i] = out == null ? ticks - landed : out.leg.leave - landed + 1;
            exits[i] = out == null ? WindowContact.Exit.END : out.leg.exit;
        }
        double x = map.goalX;
        double z = map.goalZ;
        for (int i = n - 1; i >= 0; i--) {
            PlanCells cells = i < before ? map.origin() : path.get(i - before).cells;
            double[] at = surfaces[i] < 0 ? null : map.nearest(cells, map.support[surfaces[i]], x, z);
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
            placed[t] = new double[]{at[0], at[1], cells.height};
            cells = cells.before;
        }
        if (surfaces[n - 1] < 0) {
            placed[ticks] = map.ladders[grab.ladder].pressed(placed[ticks]);
        }
        trail = placed;
        end = null;
        path.replaceAll(PlanTree.Landing::bare);
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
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
    PlanReach.Leg[] legs;
    double[][] anchors;
    double[][] trail;
    final List<double[][]> others = new ArrayList<double[][]>();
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
        legs = new PlanReach.Leg[n];
        anchors = new double[n][];
        for (int i = 0; i < n; i++) {
            PlanTree.Landing in = i < before ? null : path.get(i - before);
            PlanTree.Landing out = i + 1 < n ? path.get(i + 1 - before) : null;
            int landed = in == null ? 0 : in.tick;
            surfaces[i] = in == null ? map.start : in.surface;
            roofs[i] = in == null ? Double.NaN : in.leg.roof;
            bounces[i] = in != null && in.bounce > PlanReach.BOUNCE;
            floors[i] = in == null ? PlanMap.NONE : in.leg.floor;
            legs[i] = in == null ? null : in.leg;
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
        for (int part = 0; part < parts(map); part++) {
            others.add(trail(map, part));
        }
        trail = trail(map, PlanMap.NONE);
        others.removeIf(other -> Arrays.deepEquals(other, trail));
        end = null;
        path.replaceAll(PlanTree.Landing::bare);
    }

    private int parts(PlanMap map) {
        int out = 0;
        for (int i = 0; i + 1 < surfaces.length; i++) {
            out = Math.max(out, map.parts[surfaces[i]].length);
        }
        return out;
    }

    private double[][] trail(PlanMap map, int part) {
        double[][] out = new double[ticks + 1][];
        double[] at = {map.goalX, map.goalZ};
        PlanCells cells = end;
        int contact = surfaces.length - 1;
        int landed = ticks - ground[contact];
        for (int t = ticks; t >= 0; t--) {
            while (contact > 0 && t < landed) {
                contact--;
                landed = contact == 0 ? 0 : path.get(contact - surfaces.length + path.size()).tick;
            }
            long[][] parts = part < 0 || contact == surfaces.length - 1 ? null : map.parts[surfaces[contact]];
            boolean within = parts != null && part < parts.length && t < landed + ground[contact];
            double[] inside = within ? map.nearest(cells, parts[part], at[0], at[1]) : null;
            at = inside == null ? map.nearest(cells, null, at[0], at[1]) : inside;
            out[t] = new double[]{at[0], at[1], cells.height};
            cells = cells.before;
        }
        if (surfaces[surfaces.length - 1] < 0) {
            out[ticks] = map.ladders[grab.ladder].pressed(out[ticks]);
        }
        return out;
    }
}

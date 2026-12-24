package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class PlanDraft {

    private static final boolean JOINED = !"false".equals(System.getProperty("pkc.route.joinedTrail"));
    private static final double LEAP = 0.75;
    private static final double STRIDE = 0.55;
    private static final boolean EVEN = !"false".equals(System.getProperty("pkc.route.evenTrail"));

    final int ticks;
    final PlanReach.Climb grab;
    final List<PlanTree.Landing> path;
    int[] surfaces;
    int[] ground;
    WindowContact.Exit[] exits;
    double[] roofs;
    boolean[] bounces;
    boolean[] quiet;
    int[] floors;
    PlanReach.Climb[] climbs;
    PlanReach.Leg[] legs;
    double[][] anchors;
    double[][] trail;
    final List<double[][]> others = new ArrayList<double[][]>();
    boolean climbsAgain;
    boolean latest;
    int room;
    private PlanCells end;

    PlanDraft(List<PlanTree.Landing> path, int ticks, PlanCells end) {
        this.ticks = ticks;
        this.path = new ArrayList<PlanTree.Landing>(path);
        this.end = end;
        grab = path.isEmpty() ? null : path.get(path.size() - 1).leg.grab;
    }

    boolean lingers(int most, int runUp) {
        for (int i = 1; i < path.size(); i++) {
            PlanTree.Landing in = path.get(i - 1);
            PlanTree.Landing out = path.get(i);
            if (in.leg.climb == null && in.leg.grab == null && in.surface >= 0 && in.surface != runUp && out.leg.leave - in.tick + 1 > most) {
                return true;
            }
        }
        return false;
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
        quiet = new boolean[n];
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
            quiet[i] = in != null && in.bounce < 0.0;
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
            others.add(joined(map, trail(map, part)));
        }
        trail = joined(map, trail(map, PlanMap.NONE));
        if (EVEN && grab == null) {
            others.add(joined(map, even(map)));
        }
        others.removeIf(other -> Arrays.deepEquals(other, trail));
        end = null;
        path.replaceAll(PlanTree.Landing::bare);
    }

    private double[][] joined(PlanMap map, double[][] line) {
        if (!JOINED || grab != null || line[ticks].length < 3) {
            return line;
        }
        PlanCells[] layers = null;
        PlanReach reach = null;
        for (int t = 0; t < ticks; t++) {
            if (Far.of(line[t + 1][0] - line[t][0], line[t + 1][1] - line[t][1]) <= LEAP) {
                continue;
            }
            if (layers == null) {
                reach = new PlanReach(map, null, false);
                layers = new PlanCells[ticks + 1];
                PlanCells cells = end;
                for (int k = ticks; k >= 0; k--) {
                    layers[k] = cells;
                    cells = cells.before;
                }
            }
            int to = landingAfter(t);
            PlanCells[] near = new PlanCells[to + 1];
            near[t] = map.only(line[t][0], line[t][1]);
            for (int k = t + 1; k <= to && near[k - 1] != null; k++) {
                near[k] = reach.within(reach.moved(near[k - 1], STRIDE, 0.0, 0.0), layers[k]);
            }
            if (near[to] == null) {
                continue;
            }
            double[] at = line[to];
            for (int k = to; k > t; k--) {
                at = map.nearest(near[k], null, at[0], at[1]);
                line[k] = new double[]{at[0], at[1], line[k][2]};
            }
            t = to - 1;
        }
        if (reach != null) {
            reach.idle();
        }
        return line;
    }

    private int landingAfter(int t) {
        for (PlanTree.Landing landing : path) {
            if (landing.tick > t) {
                return Math.min(ticks, landing.tick);
            }
        }
        return ticks;
    }

    private double[][] even(PlanMap map) {
        double[][] out = new double[ticks + 1][];
        double[] at = trail[ticks];
        PlanCells cells = end;
        int contact = surfaces.length - 1;
        int landed = ticks - ground[contact];
        for (int t = ticks; t >= 0; t--) {
            if (t < ticks) {
                while (contact > 0 && t < landed) {
                    contact--;
                    landed = contact == 0 ? 0 : path.get(contact - surfaces.length + path.size()).tick;
                }
                int from = t >= landed + ground[contact] ? landed + ground[contact] - 1 : landed;
                double part = 1.0 / Math.max(1, t + 1 - from);
                double[] to = anchors[contact];
                at = map.nearest(cells, null, at[0] + part * (to[0] - at[0]), at[1] + part * (to[1] - at[1]));
            }
            out[t] = t < ticks ? at : new double[]{at[0], at[1], cells.height};
            cells = cells.before;
        }
        return out;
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
            PlanCells[] parts = part < 0 || contact == surfaces.length - 1 ? null : map.parts[surfaces[contact]];
            boolean within = parts != null && part < parts.length && t < landed + ground[contact];
            double[] inside = within ? map.nearest(cells, parts[part], at[0], at[1]) : null;
            at = inside == null ? map.nearest(cells, null, at[0], at[1]) : inside;
            out[t] = at;
            cells = cells.before;
        }
        if (surfaces[surfaces.length - 1] < 0) {
            out[ticks] = map.ladders[grab.ladder].pressed(out[ticks]);
        }
        return out;
    }
}

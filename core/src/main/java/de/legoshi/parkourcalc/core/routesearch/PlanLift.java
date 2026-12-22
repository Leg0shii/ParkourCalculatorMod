package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;

final class PlanLift {

    static final double HAIR = 1.0e-9;
    private static final double SAME = 1.0e-6;
    private static final double NEAR = 0.35;
    private static final double LEAST_GAIN = 0.1;
    private static final int ROUNDS = 2;
    private static final int MOST_PERCHES = 80;

    final int floor;
    final int onto;
    private final boolean held;

    private PlanLift(int floor, int onto, boolean held) {
        this.floor = floor;
        this.onto = onto;
        this.held = held;
    }

    boolean fits(PlanSurface[] surfaces, double y, double nextY) {
        double low = surfaces[floor].height;
        double high = surfaces[onto].height;
        return low <= y - SAME && low >= nextY - HAIR && (held ? Math.abs(high - y) < SAME : high > y + SAME && high <= y + PlanReach.STEP);
    }

    static PlanCells forward(PlanReach reach, PlanLift lift, PlanCells cells, double y, double distance, double speed) {
        PlanMap map = reach.map;
        double low = map.surfaces[lift.floor].height;
        double high = map.surfaces[lift.onto].height;
        PlanCells on = reach.within(reach.within(cells, map.support[lift.floor]), map.free(low, Math.max(y, high) + WindowScene.BODY));
        return on == null ? null : reach.within(reach.within(reach.moved(on, distance, speed, high), map.support[lift.onto]), map.free(high, high + WindowScene.BODY));
    }

    static PlanCells backward(PlanReach reach, PlanLift lift, PlanCells later, double y, double distance) {
        PlanMap map = reach.map;
        double low = map.surfaces[lift.floor].height;
        double high = map.surfaces[lift.onto].height;
        PlanCells on = reach.within(reach.within(later, map.support[lift.onto]), map.free(high, high + WindowScene.BODY));
        return on == null ? null : reach.within(reach.within(reach.moved(on, distance, 0.0, 0.0), map.support[lift.floor]), map.free(low, Math.max(y, high) + WindowScene.BODY));
    }

    static PlanLift[] collect(PlanSurface[] surfaces, PlanStop stop) {
        List<PlanLift> out = new ArrayList<PlanLift>();
        for (int i = 0; i < surfaces.length; i++) {
            stop.check();
            for (int k = 0; k < surfaces.length; k++) {
                double up = surfaces[k].height - surfaces[i].height;
                if (surfaces[i].perch || surfaces[i].bouncy || up <= SAME) {
                    continue;
                }
                if (surfaces[k].perch ? surfaces[k].floor == i : up <= 2.0 * PlanReach.STEP && near(surfaces[i].rects, surfaces[k].rects)) {
                    out.add(new PlanLift(i, k, surfaces[k].perch));
                }
            }
        }
        return out.toArray(new PlanLift[0]);
    }

    static WindowContact contact(WindowScene scene, PlanSurface perch, double[] at) {
        WindowContact out = new WindowContact(at[0], perch.height, at[1]);
        out.rects.addAll(perch.rects);
        out.kind = BlockKind.EMPTY;
        out.cell = WindowScene.floor(perch.height);
        out.open = scene.empty;
        out.plane = scene.empty;
        out.planeInReal = scene.real;
        out.planeOverReal = scene.real;
        return out;
    }

    static List<PlanSurface> perches(List<PlanSurface> surfaces, double[][] blocks, double jump) {
        double lowest = Double.MAX_VALUE;
        TreeMap<Double, Boolean> open = new TreeMap<Double, Boolean>();
        for (PlanSurface s : surfaces) {
            lowest = Math.min(lowest, s.height);
            open.put(s.height, true);
        }
        List<PlanSurface> out = new ArrayList<PlanSurface>();
        TreeMap<Double, Boolean> seen = new TreeMap<Double, Boolean>(open);
        List<List<double[]>> beside = new ArrayList<List<double[]>>(Collections.nCopies(surfaces.size(), (List<double[]>) null));
        for (int round = 0; round < ROUNDS && !open.isEmpty(); round++) {
            TreeMap<Double, Boolean> next = new TreeMap<Double, Boolean>();
            for (double height : open.keySet()) {
                for (double motion : new double[]{jump, PlanReach.RESTING}) {
                    double y = height;
                    for (double vy = motion; vy > 0.0 || y >= lowest; vy = PlanReach.falling(vy)) {
                        vy = PlanReach.settled(vy);
                        double nextY = y + vy;
                        if (vy < 0.0 && y != height) {
                            rest(surfaces, blocks, beside, y, nextY, out);
                        }
                        y = nextY;
                    }
                }
            }
            for (PlanSurface s : out) {
                if (!seen.containsKey(s.height)) {
                    seen.put(s.height, true);
                    next.put(s.height, true);
                }
            }
            open = next;
        }
        return out;
    }

    private static void rest(List<PlanSurface> surfaces, double[][] blocks, List<List<double[]>> beside, double y, double nextY, List<PlanSurface> out) {
        for (int i = 0; i < surfaces.size() && out.size() < MOST_PERCHES; i++) {
            PlanSurface floor = surfaces.get(i);
            if (floor.bouncy || floor.height > y - SAME || floor.height < nextY) {
                continue;
            }
            if (beside.get(i) == null) {
                beside.set(i, beside(floor, blocks));
            }
            List<double[]> sides = new ArrayList<double[]>();
            for (double[] b : beside.get(i)) {
                if (b[5] <= y - LEAST_GAIN) {
                    sides.add(new double[]{b[0], b[1], b[2], b[3]});
                }
            }
            boolean known = sides.isEmpty();
            for (PlanSurface s : out) {
                known |= s.floor == i && Math.abs(s.height - y) < SAME;
            }
            if (!known) {
                out.add(PlanSurface.perch(y, i, sides));
            }
        }
    }

    private static List<double[]> beside(PlanSurface floor, double[][] blocks) {
        List<double[]> out = new ArrayList<double[]>();
        for (double[] b : blocks) {
            if (b[5] > floor.height + SAME && b[4] < floor.height + WindowScene.BODY && near(floor.rects, b)) {
                out.add(b);
            }
        }
        return out;
    }

    private static boolean near(List<double[]> a, List<double[]> b) {
        for (double[] rect : b) {
            if (near(a, rect)) {
                return true;
            }
        }
        return false;
    }

    private static boolean near(List<double[]> rects, double[] o) {
        for (double[] r : rects) {
            if (r[0] < o[1] + NEAR && r[1] > o[0] - NEAR && r[2] < o[3] + NEAR && r[3] > o[2] - NEAR) {
                return true;
            }
        }
        return false;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;

final class PlanHop {

    static final int ROOF = -3;
    static final int LEG = -4;
    static final int TICKS = 2;
    private static final boolean ON = "true".equals(System.getProperty("pkc.route.cornerHops"));
    private static final double REACH = 0.7;
    private static final double SAME = 1.0e-6;
    private static final int MOST = 200;

    final int surface;
    final int sideX;
    final int sideZ;
    final double face;
    final double edge;
    final double low;
    final double high;
    final List<double[]> roof;
    private final double top;
    private final long[] before;
    private final long[] after;

    private PlanHop(PlanMap map, int surface, double[] block, int sideX, int sideZ) {
        this.surface = surface;
        this.sideX = sideX;
        this.sideZ = sideZ;
        face = sideX > 0 ? block[0] : block[1];
        edge = sideZ > 0 ? block[3] : block[2];
        low = block[2];
        high = block[3];
        top = block[5];
        roof = null;
        before = map.area(new double[]{Math.min(face, face - sideX * REACH), Math.max(face, face - sideX * REACH), low, high});
        after = map.area(new double[]{Math.min(face, face + sideX * REACH), Math.max(face, face + sideX * REACH),
                Math.min(edge, edge + sideZ * REACH), Math.max(edge, edge + sideZ * REACH)});
    }

    private PlanHop(List<double[]> roof) {
        this.roof = roof;
        surface = PlanMap.NONE;
        sideX = 0;
        sideZ = 0;
        face = 0.0;
        edge = 0.0;
        low = 0.0;
        high = 0.0;
        top = 0.0;
        before = null;
        after = null;
    }

    static PlanHop under(WindowContact.Ceiling ceiling) {
        return new PlanHop(ceiling.rects);
    }

    static PlanHop[] collect(PlanMap map) {
        List<PlanHop> out = new ArrayList<PlanHop>();
        for (int s = 0; ON && s < map.surfaces.length; s++) {
            PlanSurface from = map.surfaces[s];
            for (double[] block : from.perch || from.bouncy ? new double[0][] : map.blocks) {
                double up = block[5] - from.height;
                if (up <= PlanReach.JUMP || up > PlanReach.STEP || block[4] > from.height + SAME) {
                    continue;
                }
                for (int k = 0; k < 4 && out.size() < MOST; k++) {
                    PlanHop hop = new PlanHop(map, s, block, k % 2 == 0 ? 1 : -1, k < 2 ? 1 : -1);
                    if (hop.open(map)) {
                        out.add(hop);
                    }
                }
            }
        }
        return out.toArray(new PlanHop[0]);
    }

    private boolean open(PlanMap map) {
        double floor = map.surfaces[surface].height;
        return meets(before, map.support[surface], map.free(floor, top + WindowScene.BODY)) && meets(after, map.support[surface], map.free(floor, floor + WindowScene.BODY));
    }

    private static boolean meets(long[] a, long[] b, long[] c) {
        for (int i = 0; i < a.length; i++) {
            if ((a[i] & b[i] & c[i]) != 0L) {
                return true;
            }
        }
        return false;
    }

    PlanCells forward(PlanReach reach, PlanCells cells) {
        PlanMap map = reach.map;
        double floor = map.surfaces[surface].height;
        PlanCells from = reach.within(reach.within(cells, before), map.free(floor, top + WindowScene.BODY));
        if (from == null) {
            return null;
        }
        double first = cells.speed + push(map);
        double kept = first * PlanReach.DRAG * map.surfaces[surface].slipperiness;
        PlanCells past = past(reach, reach.moved(from, first, kept, floor));
        double second = kept + PlanReach.AIR_PUSH;
        return past == null ? null : reach.within(reach.moved(past, second, second * PlanReach.DRAG, floor), map.free(floor, floor + WindowScene.BODY));
    }

    private PlanCells past(PlanReach reach, PlanCells cells) {
        double floor = reach.map.surfaces[surface].height;
        return cells == null ? null : reach.within(reach.within(reach.within(cells, after), reach.map.support[surface]), reach.map.free(floor, floor + WindowScene.BODY));
    }

    PlanCells backward(PlanReach reach, PlanCells later, double speed) {
        if (later == null) {
            return null;
        }
        PlanMap map = reach.map;
        double first = speed + push(map);
        double second = first * PlanReach.DRAG * map.surfaces[surface].slipperiness + PlanReach.AIR_PUSH;
        PlanCells past = past(reach, reach.moved(later, second, 0.0, 0.0));
        return past == null ? null : reach.within(reach.moved(past, first, 0.0, 0.0), before);
    }

    private double push(PlanMap map) {
        return PlanReach.push(map.surfaces[surface].slipperiness) + PlanReach.SPRINT_JUMP;
    }

    void apply(WindowContact from) {
        from.bumpHeight = from.height;
        from.bumpMotion = PlanReach.RESTING;
        from.hop = this;
    }
}

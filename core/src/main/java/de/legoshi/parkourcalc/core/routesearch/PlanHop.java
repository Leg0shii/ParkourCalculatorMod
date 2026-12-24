package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

final class PlanHop {

    static final int ROOF = -3;
    static final int LEG = -4;
    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.cornerHops"));
    private static final boolean SPACE = !"false".equals(System.getProperty("pkc.plan.hopSpace"));
    private static final double REACH = 0.7;
    private static final double AROUND = REACH + 0.5;
    private static final double SAME = 1.0e-6;
    private static final int MOST = 200;
    private static final int AT_ONCE = 8;

    final int surface;
    final int sideX;
    final int sideZ;
    final double face;
    final double edge;
    final double low;
    final double high;
    final List<double[]> roof;
    private final double top;
    private final PlanCells before;
    private final PlanCells after;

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
        before = map.spot(Collections.singletonList(new double[]{Math.min(face, face - sideX * REACH), Math.max(face, face - sideX * REACH), low, high}), true);
        after = map.spot(Collections.singletonList(new double[]{Math.min(face, face + sideX * REACH), Math.max(face, face + sideX * REACH),
                Math.min(edge, edge + sideZ * REACH), Math.max(edge, edge + sideZ * REACH)}), true);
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

    static PlanHop[] collect(PlanMap map, PlanStop stop) {
        double[] tops = Arrays.stream(map.blocks).mapToDouble(b -> b[5]).toArray();
        List<PlanHop> out = new ArrayList<PlanHop>();
        for (int from = 0; ON && from < map.surfaces.length && out.size() < MOST; from += AT_ONCE) {
            int first = from;
            PlanLift.each(Math.min(AT_ONCE, map.surfaces.length - from)).mapToObj(s -> collect(map, first + s, tops, stop)).collect(Collectors.toList()).forEach(out::addAll);
        }
        return out.stream().limit(MOST).toArray(PlanHop[]::new);
    }

    private static List<PlanHop> collect(PlanMap map, int surface, double[] tops, PlanStop stop) {
        stop.check();
        List<PlanHop> out = new ArrayList<PlanHop>();
        PlanSurface from = map.surfaces[surface];
        for (int i = from.perch || from.bouncy ? tops.length : 0; i < tops.length; i++) {
            double up = tops[i] - from.height;
            if (up <= map.effects.jump || up > PlanReach.STEP) {
                continue;
            }
            double[] block = map.blocks[i];
            if (block[4] > from.height + SAME || !beside(from.rects, block)) {
                continue;
            }
            for (int k = 0; k < 4 && out.size() < MOST; k++) {
                PlanHop hop = new PlanHop(map, surface, block, k % 2 == 0 ? 1 : -1, k < 2 ? 1 : -1);
                if ((!SPACE || map.timed != null || !hop.covered(map.blocks, from.height)) && hop.open(map)) {
                    out.add(hop);
                }
            }
        }
        return out;
    }

    private static boolean beside(List<double[]> rects, double[] block) {
        for (double[] r : rects) {
            if (r[0] < block[1] + AROUND && r[1] > block[0] - AROUND && r[2] < block[3] + AROUND && r[3] > block[2] - AROUND) {
                return true;
            }
        }
        return false;
    }

    private boolean open(PlanMap map) {
        double floor = map.surfaces[surface].height;
        return meets(before, map.support[surface], map.free(floor, top + WindowScene.BODY), map.words) && meets(after, after, map.free(floor, floor + WindowScene.BODY), map.words);
    }

    private boolean covered(double[][] blocks, double floor) {
        RunGroup.check();
        for (double[] b : blocks) {
            boolean above = b[4] < top + WindowScene.BODY - SAME && b[5] > floor + PlanReach.STEP + SAME;
            boolean behindFace = sideX > 0 ? b[0] <= face + SAME && b[1] > face + SAME : b[1] >= face - SAME && b[0] < face - SAME;
            if (above && behindFace && b[2] <= low + SAME && b[3] >= high - SAME) {
                return true;
            }
        }
        return false;
    }

    private static boolean meets(PlanCells a, PlanCells b, long[] c, int words) {
        for (int z = Math.max(a.low, b.low); z <= Math.min(a.high, b.high); z++) {
            for (int w = Math.max(a.west, b.west); w <= Math.min(a.east, b.east); w++) {
                if ((a.at(z, w) & b.at(z, w) & c[z * words + w]) != 0L) {
                    return true;
                }
            }
        }
        return false;
    }

    PlanCells forward(PlanReach reach, PlanCells cells, double distance, double speed) {
        double floor = reach.map.surfaces[surface].height;
        PlanCells from = reach.kept(reach.on(cells, before), reach.map.free(floor, top + WindowScene.BODY));
        PlanCells wide = from == null ? null : reach.movedOn(from, distance, speed, floor);
        PlanCells past = wide == null ? null : reach.on(wide, after);
        reach.back(wide);
        return past == null ? null : reach.kept(past, reach.map.free(floor, floor + WindowScene.BODY));
    }

    void apply(WindowContact from) {
        from.bumpHeight = from.height;
        from.bumpMotion = PlanReach.RESTING;
        from.hop = this;
    }
}

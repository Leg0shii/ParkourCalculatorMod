package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class PlanWholeTails {

    private static final int FREE = 2;
    private static final int AHEAD = 3;
    private static final int FORCINGS = 6;
    private static final double DRAG = 0.91F;
    private static final double ANYWHERE = 3.0;
    private static final double FASTEST = 0.16;
    private static final double BESIDE = 2.0e-3;
    private static final double SLACK = 1.0e-3;
    private static final double ROOM = 1.0e-7;
    private static final double SHIFT = 2.0e-3;

    private final PlanWholeSolver.Piece piece;
    private final PlanWholeChain chain = new PlanWholeChain(WindowRollout.MAX_TICKS + FREE);
    private final PlanWholeReach reach = new PlanWholeReach(WindowRollout.MAX_TICKS + FREE);
    private final double[] span = new double[4];
    private final double[] stood = new double[4];
    private final double[] around = new double[4 * 64];
    private final double[] link = new double[6];
    private final double[] rect = new double[4];
    private final double[] before = new double[4];
    private int ticks;

    PlanWholeTails(WindowScene scene, WindowRows.Target target, FastPlayer origin) {
        piece = new PlanWholeSolver.Piece(scene, target, origin, new PlanWholeWorlds(scene));
        piece.sides.open = true;
    }

    boolean fits(PlanCandidate way, FastPlayer start, int until) {
        if (way.held == null || way.held.release < 1 || way.beside != null || way.ladder.wet()) {
            return true;
        }
        ticks = until;
        piece.rows.until = until;
        return !played(way, start) || passes(way);
    }

    private boolean played(PlanCandidate way, FastPlayer start) {
        piece.plan = way;
        piece.sides.made.clear();
        piece.rows.anyMotion = way.grab != null;
        piece.rollout.startAt(start);
        for (int t = 0; t < way.ticks; t++) {
            double[] from = way.trail[t];
            double[] to = way.trail[Math.min(way.ticks, t + AHEAD)];
            boolean holds = t < way.held.release;
            piece.headings[t] = Angles.deg(Math.atan2(-(holds ? way.ladder.normalX : to[0] - from[0]), holds ? way.ladder.normalZ : to[1] - from[1]));
        }
        return piece.rollout.play(way.plan, piece.headings) && piece.rollout.length == way.ticks;
    }

    private boolean passes(PlanCandidate way) {
        load(way);
        chain.afresh();
        chain.follow();
        for (int t = 0; t <= ticks; t++) {
            piece.rollout.states[t].posX = chain.placeX[t + FREE];
            piece.rollout.states[t].posZ = chain.placeZ[t + FREE];
        }
        piece.sides.forget();
        piece.rows.collect(way.plan);
        limits(way);
        windows();
        return forces();
    }

    private void load(PlanCandidate way) {
        WindowRollout r = piece.rollout;
        double alongX = way.ladder.normalX != 0 ? 0.0 : 1.0;
        double alongZ = way.ladder.normalZ != 0 ? 0.0 : 1.0;
        chain.n = ticks + FREE;
        chain.aimless();
        for (int t = 0; t <= FREE; t++) {
            put(t, alongX, alongZ, 0.0, 0.0, alongX, alongZ);
            chain.nearX[t] = 0.0;
            chain.nearZ[t] = 0.0;
            chain.radius[t] = t == 0 ? ANYWHERE : FASTEST;
            chain.slides[t] = false;
            chain.freeX[t] = r.states[0].posX;
            chain.freeZ[t] = r.states[0].posZ;
        }
        for (int j = 0; j < ticks; j++) {
            int t = j + FREE;
            r.ignoreInertia = true;
            r.capped = PlanWholeSolver.LADDER_LIMIT;
            r.link(j, link);
            r.ignoreInertia = false;
            r.capped = false;
            put(t, j == 0 ? alongX : 1.0, j == 0 ? alongZ : 1.0, j == 0 ? DRAG * alongX : link[0], j == 0 ? DRAG * alongZ : link[1], link[2], link[3]);
            chain.nearX[t] = link[4];
            chain.nearZ[t] = link[5];
            chain.slides[t] = (r.states[j + 1].medium & Movement189.MEDIUM_LADDER) != 0;
            chain.radius[t] = Math.sqrt(link[4] * link[4] + link[5] * link[5]);
            if (j < way.held.release) {
                climb(way, j, t);
            }
            chain.freeX[t + 1] = chain.keepX[t] == 0.0 ? r.states[j + 1].posX : chain.freeX[t];
            chain.freeZ[t + 1] = chain.keepZ[t] == 0.0 ? r.states[j + 1].posZ : chain.freeZ[t];
        }
    }

    private void put(int t, double keepX, double keepZ, double carryX, double carryZ, double pushX, double pushZ) {
        chain.keepX[t] = keepX;
        chain.keepZ[t] = keepZ;
        chain.carryX[t] = carryX;
        chain.carryZ[t] = carryZ;
        chain.pushX[t] = pushX;
        chain.pushZ[t] = pushZ;
    }

    private void climb(PlanCandidate way, int j, int t) {
        boolean turned = way.beside != null && j >= way.held.turn;
        boolean fixedX = (turned ? way.beside : way.ladder).normalX != 0;
        chain.pushX[t] = fixedX ? 0.0 : 1.0;
        chain.pushZ[t] = fixedX ? 1.0 : 0.0;
        chain.carryX[t] = fixedX ? 0.0 : link[0] == 0.0 ? DRAG : link[0];
        chain.carryZ[t] = !fixedX ? 0.0 : link[1] == 0.0 ? DRAG : link[1];
        if (turned && fixedX) {
            chain.keepX[t] = 0.0;
        } else if (turned) {
            chain.keepZ[t] = 0.0;
        }
    }

    private void limits(PlanCandidate way) {
        chain.open();
        double[] along = way.ladder.whole();
        boolean alongX = way.ladder.normalX == 0;
        chain.limit(FREE, alongX, false, BESIDE - along[0]);
        chain.limit(FREE, alongX, true, BESIDE + along[1]);
        WindowRows rows = piece.rows;
        for (int k = 0; k < rows.count; k++) {
            if (rows.lead[k] == 0.0 && !rows.drifts[k]) {
                FastPlayer p = piece.rollout.states[rows.tick[k]];
                boolean x = rows.normalX[k] != 0.0;
                double normal = x ? rows.normalX[k] : rows.normalZ[k];
                chain.limit(rows.tick[k] + FREE, x, normal > 0.0, normal * (x ? p.posX : p.posZ) - rows.value[k]);
            }
        }
    }

    private void windows() {
        piece.sides.stands.keep();
        for (int t = 0; t <= chain.n; t++) {
            for (int axis = 0; axis < 2; axis++) {
                reach.low[axis][t] = -chain.bound(t, 2 * axis);
                reach.high[axis][t] = chain.bound(t, 2 * axis + 1);
            }
        }
        for (int t = 1; t <= ticks && t < piece.plan.ticks; t++) {
            hull(t + FREE, piece.rollout.standsOn[t]);
            hull(t + FREE, piece.rollout.stepsTo[t - 1]);
        }
    }

    private void hull(int at, int contact) {
        List<double[]> rects = contact < 0 ? Collections.<double[]>emptyList() : piece.plan.plan.contact(contact).rects;
        for (int k = 0; rects.size() > 1 && k < rects.size(); k++) {
            double[] r = rects.get(k);
            for (int axis = 0; axis < 2; axis++) {
                double low = reach.low[axis][at];
                double high = reach.high[axis][at];
                reach.low[axis][at] = low == -Double.MAX_VALUE ? low : Math.min(low, r[2 * axis]);
                reach.high[axis][at] = high == Double.MAX_VALUE ? high : Math.max(high, r[2 * axis + 1]);
            }
        }
    }

    private boolean forces() {
        boolean[] stale = {true, true};
        for (int round = 0; round < FORCINGS && (stale[0] || stale[1]); round++) {
            for (int axis = 0; axis < 2; axis++) {
                if (stale[axis] && (reach.shut(axis, chain.n, PlanWholeSolver.PRESSING) || !reach.run(chain, axis, SLACK))) {
                    return false;
                }
                stale[axis] = false;
            }
            for (int t = 1; t <= ticks; t++) {
                if (piece.sides.asked[t] && !forces(t, stale)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean forces(int t, boolean[] stale) {
        int at = t + FREE;
        for (int axis = 0; axis < 2; axis++) {
            span[2 * axis] = reach.least[axis][at];
            span[2 * axis + 1] = reach.most[axis][at];
        }
        if (!stands(t, at, stale)) {
            return false;
        }
        int found = piece.rows.within(piece.plan.plan, t, span, around);
        for (int k = 0; k < found; k++) {
            System.arraycopy(around, 4 * k, rect, 0, 4);
            int ways = 0;
            int only = 0;
            for (int side = 0; side < 4; side++) {
                if (PlanWholeSides.fits(side, rect, span[0], span[1], span[2], span[3])) {
                    ways++;
                    only = side;
                }
            }
            if (ways == 0) {
                return false;
            }
            int axis = only / 2;
            boolean upper = only % 2 == 0;
            if (ways == 1 && !made(t, rect)) {
                piece.sides.made.add(new PlanWholeSides.Choice(t, rect.clone(), only));
            }
            if (ways == 1 && (upper ? rect[only] < reach.high[axis][at] : rect[only] > reach.low[axis][at])) {
                (upper ? reach.high : reach.low)[axis][at] = rect[only];
                stale[axis] = true;
            }
        }
        return true;
    }

    private boolean made(int t, double[] rect) {
        for (PlanWholeSides.Choice c : piece.sides.made) {
            if (c.tick == t && Arrays.equals(c.rect, rect)) {
                return true;
            }
        }
        return false;
    }

    private boolean stands(int t, int at, boolean[] stale) {
        for (int axis = 0; axis < 2; axis++) {
            stood[2 * axis] = Math.max(span[2 * axis], reach.low[axis][at] + ROOM);
            stood[2 * axis + 1] = Math.min(span[2 * axis + 1], reach.high[axis][at] - ROOM);
        }
        System.arraycopy(stood, 0, before, 0, 4);
        if (!piece.sides.stands.within(t, stood)) {
            return false;
        }
        for (int axis = 0; axis < 2; axis++) {
            if (stood[2 * axis] > before[2 * axis] + SHIFT) {
                reach.low[axis][at] = Math.max(reach.low[axis][at], stood[2 * axis]);
                stale[axis] = true;
            }
            if (stood[2 * axis + 1] < before[2 * axis + 1] - SHIFT) {
                reach.high[axis][at] = Math.min(reach.high[axis][at], stood[2 * axis + 1]);
                stale[axis] = true;
            }
        }
        return true;
    }
}

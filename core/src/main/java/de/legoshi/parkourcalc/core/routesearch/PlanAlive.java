package de.legoshi.parkourcalc.core.routesearch;

import java.util.BitSet;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

final class PlanAlive {

    private static final int WAITS_APART = Integer.getInteger("pkc.route.waitsApart", 24);

    enum Aim {
        ALL, TO_GOAL, TO_LADDER;

        boolean goals() {
            return this != TO_LADDER;
        }

        boolean ladders() {
            return this != TO_GOAL;
        }
    }

    final Aim aim;
    Predicate<PlanReach.Climb> refused = climb -> false;
    int until = Integer.MAX_VALUE;
    PlanCells[][] beyond;
    private PlanWants wantsBeyond;
    private volatile PlanClimbs.Ends endsBeyond;
    private final PlanMap map;
    final PlanCells[][] remaining;
    final PlanEarlier.Late late;
    private final int target;
    private final boolean fine;
    private final PlanClimbs climbs;
    private final BooleanSupplier stopped;
    private BitSet leaves;
    private PlanCells[][] mask;
    private PlanWants wants;
    private volatile PlanClimbs.Ends ends;
    private long work;
    private boolean settled;

    PlanAlive(Aim aim, PlanMap map, PlanCells[][] remaining, int target, PlanClimbs climbs, PlanEarlier.Late late, boolean fine, BooleanSupplier stopped) {
        this.fine = fine;
        this.late = late;
        this.aim = aim;
        this.map = map;
        this.remaining = remaining;
        this.target = target;
        this.climbs = climbs;
        this.stopped = stopped;
    }

    synchronized long work() {
        return work;
    }

    synchronized boolean settled() {
        return settled;
    }

    boolean current() {
        PlanClimbs.Ends had = ends;
        return had == null || climbs.fresh(had, remaining, until) == had;
    }

    synchronized PlanCells[][] mask() {
        if (mask == null) {
            mask = remaining;
            wants = wanted();
            PlanSift rough = sifted(null, 1);
            if (fine && WAITS_APART > 1 && !rough.stopped && !rough.standing.isEmpty()) {
                sifted(rough, Math.min(WAITS_APART, target + 1));
            }
        }
        return mask;
    }

    private PlanWants wanted() {
        return new PlanWants(map, remaining, mask, target, aim.ladders() ? climbs : null, until);
    }

    private PlanSift sifted(PlanSift before, int ages) {
        PlanSift out = new PlanSift(map, this, mask, wants, before, target, ages).sift(stopped);
        work += out.work();
        settled = !out.stopped;
        if (out.stopped) {
            return out;
        }
        leaves = out.leaves;
        PlanCells[][] left = new PlanCells[target + 1][map.surfaces.length];
        for (int at = out.standing.nextSetBit(0); at >= 0; at = out.standing.nextSetBit(at + 1)) {
            int back = target - at / map.surfaces.length;
            int surface = at % map.surfaces.length;
            left[back][surface] = remaining[back][surface];
        }
        mask = left;
        wants = wanted();
        return out;
    }

    synchronized PlanWants wants() {
        mask();
        return wants;
    }

    boolean leaves(int surface, int at) {
        return leaves == null || leaves.get(at * map.surfaces.length + surface);
    }

    PlanClimbs.Ends ends() {
        PlanClimbs.Ends now = climbs.fresh(ends, remaining, until);
        ends = now;
        return now;
    }

    synchronized PlanWants wantsBeyond() {
        if (wantsBeyond == null) {
            wantsBeyond = new PlanWants(map, beyond, beyond, target, climbs, until);
        }
        return wantsBeyond;
    }

    boolean expects(PlanReach.Climb climb) {
        return expects(climb, ends());
    }

    boolean expectsBeyond(PlanReach.Climb climb) {
        return expects(climb, laterEnds());
    }

    private PlanClimbs.Ends laterEnds() {
        PlanClimbs.Ends now = climbs.fresh(endsBeyond, beyond, until);
        endsBeyond = now;
        return now;
    }

    boolean mayExpect(int ladder, int touch, int height, boolean plunging) {
        return aim.ladders() && climbs.arrives(plunging ? laterEnds() : ends(), ladder, touch, height, target);
    }

    private boolean expects(PlanReach.Climb climb, PlanClimbs.Ends by) {
        return aim.ladders() && climbs.arrives(by, climb, target) && !refused.test(climb) && (late == null || !late.test(climb));
    }
}

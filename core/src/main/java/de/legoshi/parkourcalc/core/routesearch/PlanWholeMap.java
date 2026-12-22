package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

final class PlanWholeMap {

    final PlanMap map;
    final PlanForward forward;
    PlanWholeTrunks trunks;
    Function<PlanDraft, PlanCandidate> whole;
    private final BooleanSupplier stopped;

    PlanWholeMap(PlanMap map, PlanForward forward, BooleanSupplier stopped) {
        this.map = map;
        this.forward = forward;
        this.stopped = stopped;
    }

    PlanMap along(int ladder, double height) {
        PlanLadder wall = map.ladders[ladder];
        double[] along = wall.tangent();
        double middle = 0.5 * (along[0] + along[1]);
        FastPlayer p = map.origin.copy();
        new Movement189(null).setPosition(p, wall.normalX != 0 ? wall.wall : middle, height, wall.normalZ != 0 ? wall.wall : middle);
        p.motionX = 0.0;
        p.motionY = PlanReach.CLIMB;
        p.motionZ = 0.0;
        p.onGround = false;
        p.medium = Movement189.MEDIUM_LADDER;
        p.jumpTicks = 0;
        p.collidedHorizontally = true;
        PlanMap out = map.holding(p, ladder);
        out.wide = map.strip(ladder, height);
        return out;
    }

    static boolean again(PlanMap from, PlanReach.Climb grab) {
        return from.held != null && !from.ladders[from.held.ladder].wet() && (from.held.ladder == grab.ladder || from.ladders[from.held.ladder].sameColumn(from.ladders[grab.ladder]));
    }

    PlanTree tree(PlanMap from, int ticks, PlanOrders.Guide guide, Set<List<Object>> known, int mostPlans, long mostWork) {
        PlanTree out = new PlanTree(from, forward.remaining(ticks), forward.remainingWithoutLadders(ticks), ticks, forward.climbs, new PlanDeadEnds(),
                known, grab -> from.ladders[grab.ladder].wet() || again(from, grab), mostPlans, mostWork, stopped);
        out.guide = guide;
        out.trunks = from.held == null ? trunks : null;
        out.whole = whole;
        out.grow();
        return out;
    }
}

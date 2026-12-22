package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;

final class PlanWholeMap {

    final PlanMap map;
    final PlanForward forward;
    PlanWholeTrunks trunks;
    Function<PlanDraft, PlanCandidate> whole;
    private final BooleanSupplier stopped;
    private final Map<PlanCells[][], PlanCells[][]> joined = new WeakHashMap<PlanCells[][], PlanCells[][]>();

    PlanWholeMap(PlanMap map, PlanForward forward, BooleanSupplier stopped) {
        this.map = map;
        this.forward = forward;
        this.stopped = stopped;
    }

    PlanWholeSpread spread(PlanMap from, int ticks) {
        PlanCells[][] remaining = forward.remaining(ticks);
        PlanCells[][] useful = joined.computeIfAbsent(remaining, PlanWholeSpread::joined);
        return new PlanWholeSpread(from, remaining, useful, forward.climbs, grab -> refuses(from, grab), stopped);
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
        out.anywhere = map.strip(ladder, height);
        return out;
    }

    boolean refuses(PlanMap from, PlanReach.Climb grab) {
        PlanLadder to = from.ladders[grab.ladder];
        return to.wet() || from.held != null && !from.ladders[from.held.ladder].wet() && (from.held.ladder == grab.ladder || from.ladders[from.held.ladder].sameColumn(to));
    }

    PlanTree tree(PlanMap from, int ticks, PlanOrders.Guide guide, Set<List<Object>> known, int mostPlans, long mostWork) {
        PlanTree out = new PlanTree(from, forward.remaining(ticks), forward.remainingWithoutLadders(ticks), ticks, forward.climbs, new PlanDeadEnds(),
                known, grab -> refuses(from, grab), mostPlans, mostWork, stopped);
        out.guide = guide;
        out.trunks = from.held == null ? trunks : null;
        out.whole = whole;
        out.grow();
        return out;
    }

    PlanTree toGoal(PlanMap from, int ticks, int mostPlans, long mostWork) {
        PlanAlive alive = new PlanAlive(PlanAlive.Aim.TO_GOAL, from, forward.remainingWithoutLadders(ticks), ticks, forward.climbs, null, false, stopped);
        PlanTree out = new PlanTree(from, alive.mask(), forward.remainingWithoutLadders(ticks), ticks, forward.climbs, new PlanDeadEnds(), new HashSet<List<Object>>(), grab -> true, mostPlans, mostWork, stopped);
        out.alive = alive;
        out.grow();
        return out;
    }

    PlanTree toLadder(PlanMap from, int ticks, Set<List<Object>> known, Predicate<PlanReach.Climb> refused, int mostPlans, long mostWork) {
        PlanAlive alive = new PlanAlive(PlanAlive.Aim.TO_LADDER, from, forward.remaining(ticks), ticks, forward.climbs, null, false, stopped);
        alive.refused = refused;
        PlanTree out = new PlanTree(from, alive.mask(), forward.remainingWithoutLadders(ticks), ticks, forward.climbs, new PlanDeadEnds(), known, refused, mostPlans, mostWork, stopped);
        out.alive = alive;
        out.trunks = from.held == null ? trunks : null;
        out.whole = whole;
        out.grow();
        return out;
    }
}

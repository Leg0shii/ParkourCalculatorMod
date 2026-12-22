package de.legoshi.parkourcalc.core.routesearch;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

final class PlanCatches {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.catches"));
    private static final long MOST_WORK = Long.getLong("pkc.route.catchesWork", 8_000L);
    private static final int AHEAD = Integer.getInteger("pkc.route.catchesAhead", 4);

    private static final class Known extends ReentrantLock {
        volatile int never = -1;
        volatile int ever = Integer.MAX_VALUE;
    }

    private final PlanForward forward;
    private final BooleanSupplier stopped;
    private final Map<Long, Known> known = new ConcurrentHashMap<Long, Known>();
    private final Map<Integer, Map<Long, List<PlanCells>>> barren = new ConcurrentHashMap<Integer, Map<Long, List<PlanCells>>>();
    private final AtomicLong work = new AtomicLong();

    PlanCatches(PlanForward forward, BooleanSupplier stopped) {
        this.forward = forward;
        this.stopped = stopped;
    }

    boolean arrives(PlanReach.Climb climb, int left) {
        if (!ON || forward.map.ladders[climb.ladder].wet()) {
            return true;
        }
        Known at = known.computeIfAbsent(PlanClimbs.key(climb), k -> new Known());
        if (left > at.never && left < at.ever && at.tryLock()) {
            try {
                settle(at, climb, left);
            } finally {
                at.unlock();
            }
        }
        return left > at.never;
    }

    private void settle(Known at, PlanReach.Climb climb, int left) {
        for (int more = AHEAD; more >= 0 && left > at.never && left < at.ever; more -= AHEAD) {
            int ticks = Math.min(left + more, forward.last());
            boolean out = grown(climb, ticks);
            if (stopped.getAsBoolean()) {
                return;
            }
            at.never = out ? at.never : ticks;
            at.ever = out ? ticks : at.ever;
        }
    }

    private boolean grown(PlanReach.Climb climb, int left) {
        double height = forward.climbs.exact(climb);
        if (Double.isNaN(height)) {
            return true;
        }
        PlanMap map = forward.map.along(climb, height);
        PlanLadder held = map.ladders[climb.ladder];
        PlanTree tree = new PlanTree(map, forward.remaining(left), forward.remainingWithoutLadders(left), left, forward.climbs, new PlanDeadEnds(), new HashSet<List<Object>>(),
                grab -> grab.ladder == climb.ladder || held.sameColumn(map.ladders[grab.ladder]), 1, MOST_WORK, stopped);
        tree.barren = barren.computeIfAbsent(climb.ladder, k -> new ConcurrentHashMap<Long, List<PlanCells>>());
        tree.grow();
        work.addAndGet(tree.work());
        return tree.cut || !tree.plans.isEmpty() || !tree.grabs.isEmpty();
    }

    long work() {
        return work.get();
    }
}

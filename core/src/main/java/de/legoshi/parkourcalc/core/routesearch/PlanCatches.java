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

    private static final boolean FIRST = !"false".equals(System.getProperty("pkc.route.catchesFirst"));

    private static final class Known extends ReentrantLock {
        volatile int never = -1;
        volatile int ever = Integer.MAX_VALUE;
    }

    private static final class Barren {
        final int size;
        final Map<Integer, Map<Long, List<PlanCells>>> byLadder = new ConcurrentHashMap<Integer, Map<Long, List<PlanCells>>>();

        Barren(int size) {
            this.size = size;
        }
    }

    private final PlanForward forward;
    private final BooleanSupplier stopped;
    private final Map<Long, Known> known = new ConcurrentHashMap<Long, Known>();
    private volatile Barren barren = new Barren(-1);
    private final AtomicLong work = new AtomicLong();

    PlanCatches(PlanForward forward, BooleanSupplier stopped) {
        this.forward = forward;
        this.stopped = stopped;
    }

    boolean arrives(PlanReach.Climb climb, int left) {
        if (!ON || forward.map.ladders[climb.ladder].wet() || stopped.getAsBoolean()) {
            return true;
        }
        Known at = known.computeIfAbsent(PlanClimbs.key(climb), k -> new Known());
        if (left > at.never && left < at.ever && !stopped.getAsBoolean() && at.tryLock()) {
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
            int ticks = Math.max(left, Math.min(left + more, forward.last() - climb.touch));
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
        Map<Long, List<PlanCells>> never = barren().byLadder.computeIfAbsent(climb.ladder, k -> new ConcurrentHashMap<Long, List<PlanCells>>());
        PlanMap map = forward.map.along(climb, height);
        PlanLadder held = map.ladders[climb.ladder];
        PlanTree tree = new PlanTree(map, forward.remaining(left), forward.remainingWithoutLadders(left), left, forward.climbs, new PlanDeadEnds(), new HashSet<List<Object>>(),
                grab -> grab.ladder == climb.ladder || held.sameColumn(map.ladders[grab.ladder]), 1, MOST_WORK, stopped);
        tree.barren = never;
        tree.first = FIRST;
        tree.left = FIRST ? held : null;
        tree.grow();
        work.addAndGet(tree.work());
        return tree.cut || !tree.plans.isEmpty() || !tree.grabs.isEmpty();
    }

    private Barren barren() {
        Barren out = barren;
        int size = forward.climbs.size();
        if (out.size != size) {
            out = new Barren(size);
            barren = out;
        }
        return out;
    }

    long work() {
        return work.get();
    }
}

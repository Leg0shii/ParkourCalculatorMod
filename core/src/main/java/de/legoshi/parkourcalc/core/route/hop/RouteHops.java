package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

public final class RouteHops implements RouteEngine {

    private static final double WIDEST = 16.0;
    private static final double LEVEL = 1.0e-3;
    private static final long MOST_NANOS = 40_000_000_000L;
    private static final long MOST_GROWN = 400_000L;
    private static final double QUIET_SHARE = 1.2;
    private static final long QUIET_NANOS = 300_000_000L;
    private static final long QUIET_MOST_NANOS = 9_000_000_000L;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private volatile HopSearch search;
    private long began;
    private long gainedAt;
    private int ticks;

    @Override
    public boolean search(Task task, Found found) {
        began = THREADS.getCurrentThreadCpuTime();
        FastPlayer origin = task.origin();
        AABB pad = task.goal.region();
        boolean level = pad.max.y - pad.min.y < LEVEL;
        if (!level && !(origin.onGround && origin.posY >= pad.min.y && origin.posY <= pad.max.y)) return false;
        HopSearch hops = new HopSearch(task.worlds == null ? new FastWorld[]{task.world} : task.worlds, origin,
                HopGoal.stand(low(pad.min.x, origin.posX), high(pad.max.x, origin.posX), low(pad.min.z, origin.posZ), high(pad.max.z, origin.posZ), level ? pad.min.y : origin.posY));
        search = hops;
        hops.run(() -> over(task, hops), (keys, yaws) -> {
            if (!found.take(keys, yaws)) {
                return false;
            }
            ticks = keys.length;
            gainedAt = spent();
            return true;
        });
        return ticks > 0 && !task.over();
    }

    @Override
    public int firstPossibleTick() {
        HopSearch hops = search;
        return hops == null ? 0 : hops.firstPossibleTick();
    }

    private static double low(double side, double here) {
        return Double.isInfinite(side) ? here - WIDEST : side;
    }

    private static double high(double side, double here) {
        return Double.isInfinite(side) ? here + WIDEST : side;
    }

    private long spent() {
        return THREADS.getCurrentThreadCpuTime() - began;
    }

    private boolean over(Task task, HopSearch hops) {
        int known = task.bestTicks();
        if (known > 0) {
            hops.shorterThan(known);
        }
        long most = ticks == 0 ? MOST_NANOS : gainedAt + Math.min(QUIET_MOST_NANOS, QUIET_NANOS + (long) (QUIET_SHARE * gainedAt));
        return task.over() || hops.grown > MOST_GROWN || spent() > most;
    }
}

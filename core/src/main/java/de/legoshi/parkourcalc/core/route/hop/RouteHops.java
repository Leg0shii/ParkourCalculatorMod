package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.function.IntSupplier;

public final class RouteHops implements RouteEngine {

    private static final double WIDEST = 16.0;
    private static final double LEVEL = 1.0e-3;
    private static final int TIES = 5;
    private static final int SHORT_TWINS = 12;
    private static final long MOST_NANOS = 40_000_000_000L;
    private static final long MOST_GROWN = Math.min(400_000L, Runtime.getRuntime().maxMemory() / 6_000L);
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private final IntSupplier hands;
    private final int ties;
    private volatile HopSearch search;
    private long began;
    private volatile boolean landed;

    public RouteHops() {
        this(() -> 1, 0);
    }

    public RouteHops(IntSupplier hands) {
        this(hands, TIES);
    }

    private RouteHops(IntSupplier hands, int ties) {
        this.hands = hands;
        this.ties = ties;
    }

    @Override
    public boolean search(Task task, Found found) {
        began = THREADS.getCurrentThreadCpuTime();
        FastPlayer origin = task.origin();
        AABB pad = task.goal.region();
        boolean level = pad.max.y - pad.min.y < LEVEL;
        if (!level && !(origin.onGround && origin.posY >= pad.min.y && origin.posY <= pad.max.y)) return false;
        HopSearch hops = new HopSearch(task.worlds == null ? new FastWorld[]{task.world} : task.worlds, origin,
                HopGoal.stand(low(pad.min.x, origin.posX), high(pad.max.x, origin.posX), low(pad.min.z, origin.posZ), high(pad.max.z, origin.posZ), level ? pad.min.y : origin.posY));
        hops.takesTies(ties);
        if (ties == 0) {
            hops.takesTwins(SHORT_TWINS);
        }
        search = hops;
        hops.run(() -> over(task, hops), hands, task.threads, task::beside, (keys, yaws) -> {
            if (!found.take(keys, yaws)) {
                return false;
            }
            landed = true;
            return true;
        });
        return landed && !task.over();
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

    private boolean over(Task task, HopSearch hops) {
        int known = task.bestTicks();
        if (known > 0) {
            hops.shorterThan(known);
        }
        return task.over() || hops.grown > MOST_GROWN || THREADS.getCurrentThreadCpuTime() - began > MOST_NANOS;
    }
}

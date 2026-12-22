package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class RouteJointRows {

    private static final double OWN_FITS = 1.0e-9;
    private static final int MOST_LANDINGS = 24;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer start;
    private final RouteGoal goal;
    private final BooleanSupplier stopped;
    private final long mostNanos;
    private final int leastTicks;
    private final StringBuilder note = new StringBuilder();
    private int[] keys;
    private float[] yaws;
    private int seen = Integer.MAX_VALUE;
    private boolean busy;

    public RouteJointRows(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, int leastTicks, long mostNanos, BooleanSupplier stopped) {
        this.world = world;
        this.worlds = worlds;
        this.start = start.copy();
        this.goal = goal;
        this.leastTicks = leastTicks;
        this.mostNanos = mostNanos;
        this.stopped = stopped;
    }

    public static PlanSearch.Given shorter(FastWorld world, FastWorld[] worlds, FastPlayer start, RouteGoal goal, int[] keys, float[] yaws, long mostNanos, BooleanSupplier stopped) {
        RouteJointLand better = new RouteJointRows(world, worlds, start, goal, 0, mostNanos, stopped).shorten(keys, yaws);
        return better == null ? null : new PlanSearch.Given(better.keys, better.yaws);
    }

    public synchronized void add(int[] newKeys, float[] newYaws) {
        if (newKeys.length >= leastTicks && newKeys.length < seen) {
            seen = newKeys.length;
            keys = newKeys.clone();
            yaws = newYaws.clone();
        }
    }

    public boolean slice(BiConsumer<int[], float[]> found) {
        int[] nowKeys;
        float[] nowYaws;
        synchronized (this) {
            if (busy || keys == null) {
                return false;
            }
            busy = true;
            nowKeys = keys;
            nowYaws = yaws;
            keys = null;
            yaws = null;
        }
        try {
            RouteJointLand better = shorten(nowKeys, nowYaws);
            if (better != null) {
                found.accept(better.keys, better.yaws);
            }
        } finally {
            synchronized (this) {
                busy = false;
            }
        }
        return true;
    }

    private RouteJointLand shorten(int[] nowKeys, float[] nowYaws) {
        long began = System.nanoTime();
        BooleanSupplier over = () -> stopped.getAsBoolean() || System.nanoTime() - began > mostNanos;
        RouteJointScript script = new RouteJointScript(world, worlds, start, nowKeys, nowYaws);
        if (!script.whole || script.stays.isEmpty()) {
            note(nowKeys.length, "wet or without ground", began);
            return null;
        }
        AABB region = goal.region();
        RouteJointSearch search = new RouteJointSearch(script, new double[]{region.min.x, region.max.x, region.min.z, region.max.z});
        search.over = over;
        int[] own = RouteJointPlan.ownCounts(script);
        RouteJointPlan base = search.plan();
        base.begin(own, null);
        double fits = base.settle(RouteJointSearch.ENOUGH);
        if (fits > OWN_FITS) {
            note(nowKeys.length, String.format(Locale.ROOT, "own rows miss by %.1e", Math.sqrt(fits)), began);
            return null;
        }
        RouteJointPlan[] likes = {base};
        int landings = 0;
        int sum = 0;
        for (int c : own) {
            sum += c;
        }
        while (!over.getAsBoolean() && landings < MOST_LANDINGS) {
            int[] counts = search.next(sum);
            if (counts == null) {
                note(nowKeys.length, "nothing shorter in this order, " + landings + " landings", began);
                return null;
            }
            RouteJointPlan plan = search.whole(counts, likes);
            if (plan.cost >= RouteJointSearch.CLEAN) {
                search.learn(counts, plan, likes);
                continue;
            }
            landings++;
            plan.spread(RouteJointSearch.SPREADS);
            RouteJointLand land = new RouteJointLand(plan);
            if (land.walk(goal) || land.land(goal)) {
                note(nowKeys.length, "to " + land.keys.length + " " + Arrays.toString(counts), began);
                return land;
            }
            search.closed(counts);
        }
        note(nowKeys.length, "time is up", began);
        return null;
    }

    private synchronized void note(int ticks, String what, long began) {
        note.append(String.format(Locale.ROOT, "%s%d: %s (%.1f s)", note.length() == 0 ? "" : "; ", ticks, what, (System.nanoTime() - began) / 1.0e9));
    }

    public synchronized String note() {
        return note.length() == 0 ? "whole route: nothing tried" : "whole route: " + note;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class PlanLoose {

    public static final class Config {
        public long maxWork = 200_000_000L;
        public long firstWork = 3_000_000L;
        public int workGrowth = 3;
        public long listWork = 100_000L;
        public int threads = 1;
        public boolean squeeze = true;
        public int[] spares = {24, 18, 34, 12};
        public double[] descents = {0.8, 0.55, 0.3};
        public boolean byOrder = false;
        public double dive = 0.1;
        public double spread = 1.0;
        public double tried = 0.15;
        public int repeats = 0;
        public int alike = 6;
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute;
    }

    public static final class Result {
        public volatile int[] keys;
        public volatile float[] yaws;
        public long work;
        public long sims;
        public String note = "";

        public boolean found() {
            return keys != null;
        }
    }

    private static final int MOST_TICKS = 100;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Config config;
    private final Result result = new Result();
    private final StringBuilder note = new StringBuilder();
    private volatile int limit = Integer.MAX_VALUE;
    private volatile boolean routed;
    private volatile PlanSearch running;
    private int least;
    private boolean hungry;

    public PlanLoose(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = origin.copy();
        this.goal = goal;
        this.config = config;
    }

    public synchronized void shorterThan(int ticks) {
        if (ticks < limit) {
            limit = ticks;
            routed = true;
            if (running != null) {
                running.shorterThan(limit);
            }
        }
    }

    public Result run() {
        land();
        if (routed && config.squeeze) {
            squeeze();
        }
        result.note = note.toString().trim();
        return result;
    }

    private boolean spent() {
        return result.work >= config.maxWork || config.cancelled.getAsBoolean();
    }

    private void land() {
        hungry = true;
        for (long budget = config.firstWork; hungry && !routed && !spent(); budget *= config.workGrowth) {
            int before = 0;
            hungry = false;
            for (int i = 0; i < config.spares.length && !routed && !spent(); i++) {
                int target = Math.min(MOST_TICKS, least + config.spares[i]);
                if (least > 0 && target == before) {
                    continue;
                }
                before = target;
                if (!search(least == 0 ? MOST_TICKS : target, config.spares[i], budget)) {
                    return;
                }
            }
        }
    }

    private boolean search(int target, int spare, long budget) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = Math.min(budget, config.maxWork - result.work);
        c.threads = config.threads;
        c.maxTicks = target;
        c.leastTicks = target;
        c.spare = spare;
        c.extraTicks = MOST_TICKS;
        c.listWork = config.listWork;
        c.eager = true;
        c.eagerMiss = config.tried;
        c.byOrder = config.byOrder;
        c.dive = config.dive;
        c.spread = config.spread;
        c.mostRepeats = config.repeats;
        c.coarse = true;
        c.mostAlike = config.alike;
        final int before = limit;
        c.cancelled = () -> config.cancelled.getAsBoolean() || limit < before;
        c.onRoute = this::found;
        PlanSearch search = new PlanSearch(world, timeline, origin, goal, c);
        synchronized (this) {
            running = search;
            search.shorterThan(Math.min(limit, MOST_TICKS + 1));
        }
        PlanSearch.Result hit = search.run();
        result.work += hit.work;
        result.sims += hit.sims;
        hungry |= hit.work >= c.maxWork;
        note.append(String.format(Locale.ROOT, " [%s: %s, %.1fM]", spare >= 0 ? "spare " + spare : "to " + target, hit.found ? hit.ticks + " ticks" : "none", hit.work / 1.0e6));
        least = Math.max(least, hit.firstPossibleTick);
        if (!hit.covered) {
            note.append(' ').append(hit.note);
        }
        return hit.covered || limit < before;
    }

    private void squeeze() {
        int swapped = 0;
        long budget = config.firstWork;
        hungry = false;
        for (int i = 0; !spent() && limit > least; ) {
            int before = limit;
            if (i == 0 && result.found() && result.keys.length == before && swapped != before) {
                swap(budget);
                swapped = limit;
            } else if (i > 0) {
                int target = least + (int) Math.round(config.descents[i - 1] * (before - least));
                if (target < before && !search(target, -1, budget)) {
                    return;
                }
            }
            if (limit < before && i > 0) {
                i = 0;
            } else if (++i > config.descents.length) {
                if (!hungry) {
                    return;
                }
                hungry = false;
                i = 0;
                swapped = 0;
                budget *= config.workGrowth;
            }
        }
    }

    private void swap(long budget) {
        ContactSwap.Config c = new ContactSwap.Config();
        c.maxWork = Math.min(budget, config.maxWork - result.work);
        c.threads = config.threads;
        final int before = limit;
        c.cancelled = () -> config.cancelled.getAsBoolean() || limit < before && limit < result.keys.length;
        c.onRoute = this::found;
        ContactSwap.Result shorter = new ContactSwap(world, timeline, origin, goal, c).improve(result.keys, result.yaws);
        result.work += shorter.work;
        result.sims += shorter.sims;
        hungry |= shorter.work >= c.maxWork;
        note.append(String.format(Locale.ROOT, " [swap: %d, %.1fM]", result.keys.length, shorter.work / 1.0e6));
    }

    private synchronized void found(int[] keys, float[] yaws) {
        if (keys.length >= limit) {
            return;
        }
        result.keys = keys;
        result.yaws = yaws;
        limit = keys.length;
        routed = true;
        if (config.onRoute != null) {
            config.onRoute.accept(keys.clone(), yaws.clone());
        }
    }
}

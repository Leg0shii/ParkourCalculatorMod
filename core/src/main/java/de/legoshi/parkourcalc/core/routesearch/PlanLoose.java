package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class PlanLoose {

    public static final class Config {
        public long maxWork = 200_000_000L;
        public long firstWork = 5_000_000L;
        public int workGrowth = 3;
        public long listWork = 100_000L;
        public int threads = 1;
        public boolean squeeze = true;
        public double[] rooms = {1.65, 1.4, 1.9, 1.2};
        public double[] descents = {0.8, 0.55, 0.3};
        public double dive = 0.1;
        public double spread = 1.0;
        public double tried = 0.15;
        public int repeats = 0;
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

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Config config;
    private final Result result = new Result();
    private final StringBuilder note = new StringBuilder();
    private volatile int limit = WindowRollout.MAX_TICKS + 1;
    private volatile PlanSearch running;
    private int least;

    public PlanLoose(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = origin.copy();
        this.goal = goal;
        this.config = config;
    }

    public synchronized void shorterThan(int ticks) {
        limit = Math.min(limit, ticks);
        if (running != null) {
            running.shorterThan(limit);
        }
    }

    public Result run() {
        land();
        if (result.found() && config.squeeze) {
            squeeze();
        }
        result.note = note.toString().trim();
        return result;
    }

    private boolean spent() {
        return result.work >= config.maxWork || config.cancelled.getAsBoolean();
    }

    private void land() {
        for (long budget = config.firstWork; !result.found() && !spent(); budget *= config.workGrowth) {
            int before = 0;
            for (int i = 0; i < config.rooms.length && !result.found() && !spent(); i++) {
                int target = Math.min(limit - 1, least == 0 ? WindowRollout.MAX_TICKS : (int) Math.round(config.rooms[i] * least));
                if (target < least || target == before) {
                    continue;
                }
                before = target;
                PlanSearch.Result hit = search(target, config.rooms[i], budget);
                if (!hit.covered) {
                    note.append(' ').append(hit.note);
                    return;
                }
                least = hit.firstPossibleTick;
            }
        }
    }

    private PlanSearch.Result search(int target, double room, long budget) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = Math.min(budget, config.maxWork - result.work);
        c.threads = config.threads;
        c.maxTicks = target;
        c.leastTicks = target;
        c.room = room;
        c.extraTicks = WindowRollout.MAX_TICKS;
        c.listWork = config.listWork;
        c.eager = true;
        c.eagerMiss = config.tried;
        c.dive = config.dive;
        c.spread = config.spread;
        c.mostRepeats = config.repeats;
        final int[] before = result.keys;
        c.cancelled = () -> result.keys != before || config.cancelled.getAsBoolean();
        c.onRoute = this::found;
        PlanSearch search = new PlanSearch(world, timeline, origin, goal, c);
        synchronized (this) {
            running = search;
            search.shorterThan(limit);
        }
        PlanSearch.Result hit = search.run();
        result.work += hit.work;
        result.sims += hit.sims;
        note.append(String.format(Locale.ROOT, " [%s: %s, %.1fM]", room > 0.0 ? "room " + room : "to " + target, hit.found ? hit.ticks + " ticks" : "none", hit.work / 1.0e6));
        return hit;
    }

    private void squeeze() {
        int swapped = 0;
        long budget = config.firstWork;
        for (int i = 0; !spent() && limit > least; ) {
            int before = result.keys.length;
            if (i == 0 && swapped != before) {
                swap(budget);
                swapped = result.keys.length;
            } else if (i > 0) {
                int target = least + (int) Math.round(config.descents[i - 1] * (limit - least));
                if (target >= least && target < limit) {
                    search(target, 0.0, budget);
                }
            }
            if (result.keys.length < before && i > 0) {
                i = 0;
            } else if (++i > config.descents.length) {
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
        c.cancelled = config.cancelled;
        c.onRoute = this::found;
        ContactSwap.Result shorter = new ContactSwap(world, timeline, origin, goal, c).improve(result.keys, result.yaws);
        result.work += shorter.work;
        result.sims += shorter.sims;
        note.append(String.format(Locale.ROOT, " [swap: %d, %.1fM]", result.keys.length, shorter.work / 1.0e6));
    }

    private synchronized void found(int[] keys, float[] yaws) {
        if (result.found() && keys.length >= result.keys.length) {
            return;
        }
        result.keys = keys;
        result.yaws = yaws;
        if (keys.length < limit) {
            limit = keys.length;
            if (config.onRoute != null) {
                config.onRoute.accept(keys.clone(), yaws.clone());
            }
        }
    }
}

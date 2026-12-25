package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.WayOut;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;

final class PlanMedium {

    private static final int MOST_WAYS = 8;
    private static final int NEARER = 4;

    private final WindowScene.Timeline world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final PlanSearch.Config config;
    private final PlanSearch.Result result;
    private final IntSupplier shorterThan;
    private int limit;

    PlanMedium(WindowScene.Timeline world, FastWorld[] timeline, FastPlayer origin, RouteGoal goal, PlanSearch.Config config, PlanSearch.Result result, IntSupplier shorterThan) {
        this.world = world;
        this.timeline = timeline;
        this.origin = origin;
        this.goal = goal;
        this.config = config;
        this.result = result;
        this.shorterThan = shorterThan;
        this.limit = config.maxTicks;
    }

    void run() {
        List<WayOut> ways = WayOut.all(world::at, origin, goal, limit);
        result.covered = !ways.isEmpty();
        result.note = ways.isEmpty() ? "not covered: no way out of the web or lava" : "";
        WayOut best = tried(ways, null);
        if (best != null) {
            List<WayOut> near = new ArrayList<WayOut>();
            for (int i = -NEARER; i <= NEARER; i++) {
                if (i != 0) near.add(WayOut.along(world::at, origin, goal, limit, best.pressed, best.heading + i * WayOut.TURN / (NEARER + 1)));
            }
            near.removeIf(way -> way == null);
            tried(near, best);
        }
    }

    private WayOut tried(List<WayOut> ways, WayOut best) {
        ways.sort(Comparator.comparingDouble(w -> w.rank));
        WayOut out = best;
        for (int i = 0; i < Math.min(MOST_WAYS, ways.size()) && !config.cancelled.getAsBoolean(); i++) {
            out = search(ways.get(i)) ? ways.get(i) : out;
        }
        return out;
    }

    private boolean search(WayOut way) {
        limit = Math.min(limit, shorterThan.getAsInt() - 1);
        if (way.ticks >= limit) {
            return false;
        }
        AtomicBoolean gained = new AtomicBoolean();
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxWork = config.maxWork / MOST_WAYS;
        c.threads = config.threads;
        c.cancelled = config.cancelled;
        c.maxTicks = limit - way.ticks;
        c.onRoute = (keys, yaws) -> {
            gained.set(true);
            take(way, keys, yaws);
        };
        FastWorld[] later = timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(way.ticks, timeline.length - 1), timeline.length);
        PlanSearch.Result r = new PlanSearch(world.at(way.ticks), later, way.player, goal, c).run();
        result.work += r.work;
        result.sims += r.sims;
        result.note += way.ticks + " out: " + r.note + " / ";
        return gained.get();
    }

    private synchronized void take(WayOut way, int[] keys, float[] yaws) {
        int n = way.ticks + keys.length;
        if (n > limit || result.found && n >= result.ticks) {
            return;
        }
        int[] allKeys = way.keys(keys);
        float[] allYaws = way.yaws(yaws);
        result.found = true;
        result.ticks = n;
        result.keys = allKeys;
        result.yaws = allYaws;
        limit = n - 1;
        if (config.onRoute != null) {
            config.onRoute.accept(allKeys, allYaws);
        }
    }
}

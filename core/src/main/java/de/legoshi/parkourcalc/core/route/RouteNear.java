package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;

import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class RouteNear {

    private static final long SHORTER_NANOS = 200_000_000L;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final ConstraintGoal goal;
    private final RouteAheadRepair repair;
    private String note = "";
    private boolean refused;

    public RouteNear(FastWorld world, FastWorld[] timeline, FastPlayer start, ConstraintGoal goal) {
        this.world = world;
        this.timeline = timeline;
        this.start = start;
        this.goal = goal;
        repair = new RouteAheadRepair(new RouteMemory.Request(world, timeline, start, goal));
    }

    public void add(FastPlayer from, int[] keys, float[] yaws, boolean trusted) {
        repair.add(new RouteMemory.Request(world, timeline, from, goal), new RouteMemory.Route(keys, yaws), trusted);
    }

    public int expected() {
        return repair.expected();
    }

    public RouteMemory.Route bent() {
        long began = System.nanoTime();
        RouteMemory.Route out = repair.best();
        note = String.format(Locale.ROOT, "%s ticks bent in %.2fs, %d expected", out == null ? "no" : String.valueOf(out.keys.length),
                (System.nanoTime() - began) / 1.0e9, expected());
        return out;
    }

    public RouteMemory.Route bentShorter(int ticks) {
        long began = System.nanoTime();
        RouteMemory.Route out = repair.shorter(ticks, SHORTER_NANOS);
        note += String.format(Locale.ROOT, ", one run tick less %s in %.2fs", out == null ? "does not bend" : "bends to " + out.keys.length,
                (System.nanoTime() - began) / 1.0e9);
        return out;
    }

    public boolean beside() {
        return repair.apart() <= RouteAheadRepair.BESIDE;
    }

    public void shorter(int ticks, int threads, long work, BiConsumer<int[], float[]> onRoute, BooleanSupplier cancelled) {
        if (ticks < 2 || work <= 0L) {
            return;
        }
        long began = System.nanoTime();
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxTicks = ticks - 1;
        c.maxWork = work;
        c.threads = threads;
        c.rareMoves = true;
        c.cancelled = cancelled;
        c.onRoute = onRoute;
        PlanSearch.Result r = new PlanSearch(world, timeline, start, goal, c).run();
        refused = r.covered && !r.found && r.work < work;
        note += String.format(Locale.ROOT, ", %d ticks %s after %.1fM in %.2fs", ticks - 1, r.found ? "found as " + r.ticks : refused ? "refused" : "open",
                r.work / 1.0e6, (System.nanoTime() - began) / 1.0e9);
    }

    public String note() {
        return note;
    }
}

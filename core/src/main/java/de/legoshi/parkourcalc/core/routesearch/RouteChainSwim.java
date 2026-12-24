package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class RouteChainSwim {

    static final int MOST_TICKS = 72;
    static final int KICK_TICKS = 96;
    static final long SLICE = 100_000L;
    static final long JOINS = 100_000L;
    static final long SHORTENS = 1_500_000L;
    static final boolean KICKS = !"false".equals(System.getProperty("pkc.route.chainKicks"));
    static final int KEPT = 400;
    static final boolean NARROW = !"false".equals(System.getProperty("pkc.route.chainNarrowDives"));
    static final int FULL = 1;
    static final int WIDE = 2;
    static final long[] KICK_WORK = {2_500_000L, 4_000_000L, 5_000_000L};
    static final long DIVE_WORK = 5_000_000L;
    static final long[] AFTER = {0L, 200_000L, 2_000_000L};
    static final long[] KICK_SLICE = {2_500_000L, 1_000_000L, 1_000_000L};
    static final double KICK_SHARE = 2.0;
    static final int TURNS = 24;
    static final double SECOND = 25.0;
    static final double ELSEWHERE = 150.0;
    static final int RUN_UP = 8;
    static final int ALONE = 2;
    static final int PATIENCE = 6;
    static final double PULL = 60.0;

    private RouteChainSwim() {
    }

    static PlanSearch search(FastWorld world, FastWorld[] timeline, FastPlayer from, RouteGoal aim, PlanForward mapped, BooleanSupplier stopped, RouteChainGrab.Caught landed) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.maxTicks = MOST_TICKS;
        c.slices = true;
        c.mapped = mapped;
        c.cancelled = stopped;
        c.onRoute = (keys, yaws) -> landed.at(after(world, timeline, from, keys, yaws), keys.clone(), yaws.clone());
        return new PlanSearch(world, timeline, from, aim, c);
    }

    static RouteChainKick kick(FastWorld world, FastWorld[] timeline, FastPlayer from, RouteGoal aim, int tier, Map<List<Object>, RouteChainKick> known) {
        if (!KICKS) {
            return null;
        }
        FastWorld[] worlds = timeline == null ? new FastWorld[]{world} : timeline;
        RouteChainKick kick = tier == WIDE ? new RouteChainKick(worlds, from, aim, KEPT + KEPT / 2, 2 * TURNS, known) : new RouteChainKick(worlds, from, aim, KEPT, TURNS, known);
        if (kick.dives() && tier < FULL) {
            kick = new RouteChainKick(worlds, from, aim, KEPT / 2, TURNS, known);
            if (NARROW) {
                kick.narrow();
            }
        }
        kick.quick = tier < FULL;
        return kick.possible() ? kick : null;
    }

    static boolean slice(RouteChainKick kick, int tier, BooleanSupplier stopped, RouteChainGrab.Caught landed) {
        long most = kick.dives() ? DIVE_WORK : KICK_WORK[tier];
        long until = kick.dives() ? most : Math.min(most, kick.work() + KICK_SLICE[tier]);
        kick.search(KICK_TICKS, () -> stopped.getAsBoolean() || kick.work() > until, landed);
        return !kick.over() && kick.work() <= most;
    }

    private static FastPlayer after(FastWorld world, FastWorld[] timeline, FastPlayer from, int[] keys, float[] yaws) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(world);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(timeline == null ? world : timeline[Math.min(i, timeline.length - 1)]);
            movement.tick(p, keys[i]);
        }
        return p;
    }
}

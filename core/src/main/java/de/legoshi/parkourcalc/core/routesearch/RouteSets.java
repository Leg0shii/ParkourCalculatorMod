package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Collections;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

public final class RouteSets implements RouteEngine {

    private static final long QUIET_NANOS = Long.getLong("pkc.route.setsQuietMs", 15000L) * 1_000_000L;
    private static final long MOST_NANOS = Long.getLong("pkc.route.setsMostMs", 90000L) * 1_000_000L;
    private static final int LONGEST = Integer.getInteger("pkc.route.setsLongest", 700);
    private static final int RUNS = 12;
    private static final int[][] PASSES = {{80, 150}, {160, 300}};
    private static final boolean SHORTENS = !"false".equals(System.getProperty("pkc.route.setsShortens"));

    static Consumer<String> note;

    private final Object lock = new Object();
    private volatile PlanSearch.Given shortest;
    private volatile long gainedAt;

    @Override
    public boolean search(Task task, Found found) {
        long began = System.nanoTime();
        FastPlayer origin = task.origin();
        origin.follows = true;
        origin.facing = origin.yaw;
        BooleanSupplier over = () -> {
            long now = System.nanoTime();
            return task.over() || now - began > MOST_NANOS || gainedAt != 0L && now - gainedAt > QUIET_NANOS;
        };
        RouteChainMap map = RouteChainMap.withPerches(task.world, task.worlds, origin, Collections.singletonList(task.goal.region()), task.threads, over);
        map.aim(task.goal.region());
        if (over.getAsBoolean() || map.start.left == Double.POSITIVE_INFINITY) {
            return false;
        }
        IntFunction<FastWorld> worlds = t -> task.worlds == null ? task.world : task.worlds[Math.min(t, task.worlds.length - 1)];
        Consumer<PlanSearch.Given> lands = way -> {
            synchronized (lock) {
                if ((shortest == null || way.keys.length < shortest.keys.length) && found.take(way.keys, FacingTurn.followed(origin.yaw, way.yaws))) {
                    shortest = way;
                    gainedAt = System.nanoTime();
                }
            }
        };
        int most = (int) Math.min(LONGEST, 2.5 * map.start.left + 40.0);
        for (int i = 0; i < PASSES.length && shortest == null && !over.getAsBoolean(); i++) {
            RouteOrderLane lane = new RouteOrderLane(worlds, task.goal, new RouteChainMap(map), task.threads, over);
            lane.config.sets = true;
            lane.config.beam = Integer.getInteger("pkc.route.setsBeam", PASSES[i][0]);
            lane.config.most = Integer.getInteger("pkc.route.setsMost", PASSES[i][1]);
            lane.config.runs = RUNS;
            lane.config.shortest = task::bestTicks;
            lane.found = lands;
            lane.note = note;
            lane.config.note = note;
            lane.within(origin, most);
        }
        PlanSearch.Given asked = null;
        while (SHORTENS && shortest != null && shortest != asked && !over.getAsBoolean() && (task.bestTicks() <= 0 || task.bestTicks() >= shortest.keys.length)) {
            asked = shortest;
            FastPlayer[] states = RouteOrderLane.states(worlds, origin, asked);
            double[][] places = new double[states.length][];
            for (int t = 0; t < states.length; t++) {
                places[t] = new double[]{states[t].posX, states[t].posY, states[t].posZ, states[t].onGround ? 1.0 : 0.0};
            }
            RouteOrderLane lane = new RouteOrderLane(worlds, task.goal, new RouteChainMap(map), task.threads, over);
            lane.wide = true;
            lane.states = states;
            lane.found = lands;
            lane.better(origin.copy(), places);
        }
        return shortest != null && !task.over();
    }
}

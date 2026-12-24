package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteTailOrders implements RouteTailMend.Shortens {

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final RouteChainMap map;
    private final RouteGoal goal;
    private final BooleanSupplier stopped;
    private final BiConsumer<int[], float[]> found;
    private PlanSearch.Given best;
    private boolean working;

    RouteTailOrders(IntFunction<FastWorld> worlds, FastPlayer origin, RouteChainMap map, RouteGoal goal, BooleanSupplier stopped, BiConsumer<int[], float[]> found) {
        this.worlds = worlds;
        this.origin = origin;
        this.map = new RouteChainMap(map);
        this.goal = goal;
        this.stopped = stopped;
        this.found = found;
    }

    @Override
    public synchronized boolean add(int[] keys, float[] yaws) {
        best = best == null || keys.length < best.keys.length ? new PlanSearch.Given(keys, yaws) : best;
        return true;
    }

    @Override
    public boolean slice() {
        PlanSearch.Given asked;
        synchronized (this) {
            if (working) {
                return false;
            }
            working = true;
            asked = best;
        }
        map.aim(goal.region());
        FastPlayer[] states = RouteOrderLane.states(worlds, origin, asked);
        double[][] places = new double[states.length][];
        for (int t = 0; t < states.length; t++) {
            places[t] = new double[]{states[t].posX, states[t].posY, states[t].posZ, states[t].onGround ? 1.0 : 0.0};
        }
        RouteOrderLane lane = new RouteOrderLane(worlds, goal, map, 1, stopped);
        lane.wide = true;
        lane.states = states;
        lane.found = way -> lands(way);
        lane.better(origin.copy(), places);
        synchronized (this) {
            working = false;
            return best != asked;
        }
    }

    private void lands(PlanSearch.Given way) {
        synchronized (this) {
            if (way.keys.length >= best.keys.length) {
                return;
            }
            best = way;
        }
        found.accept(way.keys, way.yaws);
    }

    @Override
    public synchronized boolean working() {
        return working;
    }

    @Override
    public void reached(FastPlayer player, int[] keys, float[] yaws, double left) {
    }
}

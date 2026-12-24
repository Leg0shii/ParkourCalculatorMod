package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;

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
    private final RouteTailMend.Shortens other;
    private PlanSearch.Given best;
    private boolean lost;
    private boolean working;

    RouteTailOrders(IntFunction<FastWorld> worlds, FastPlayer origin, RouteChainMap map, RouteGoal goal, BooleanSupplier stopped, BiConsumer<int[], float[]> found, RouteTailMend.Shortens other) {
        this.worlds = worlds;
        this.origin = origin;
        this.map = new RouteChainMap(map);
        this.goal = goal;
        this.stopped = stopped;
        this.found = found;
        this.other = other;
    }

    @Override
    public synchronized boolean add(int[] keys, float[] yaws) {
        other.add(keys, yaws);
        best = best == null || keys.length < best.keys.length ? new PlanSearch.Given(keys, yaws) : best;
        return true;
    }

    @Override
    public boolean slice() {
        PlanSearch.Given asked;
        synchronized (this) {
            if (lost) {
                asked = null;
            } else {
                asked = best;
            }
        }
        if (asked == null) {
            return other.slice();
        }
        synchronized (this) {
            if (working) {
                return false;
            }
            working = true;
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
        PlanSearch.Given sooner = lane.better(origin.copy(), places);
        synchronized (this) {
            working = false;
            lost = sooner == null && !stopped.getAsBoolean();
            return lost || best != asked;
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
        return working || lost && other.working();
    }

    @Override
    public void reached(FastPlayer player, int[] keys, float[] yaws, double left) {
        other.reached(player, keys, yaws, left);
    }
}

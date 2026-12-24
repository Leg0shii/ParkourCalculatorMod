package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanReach;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainWalk {

    interface Places {
        boolean same(FastPlayer a, FastPlayer b);

        default double left(FastPlayer p) {
            return 0.0;
        }
    }

    interface Joins {
    }

    private static final int LEAST_HOP = 5;

    private final List<Integer> marks = new ArrayList<Integer>();
    private final Map<Integer, Integer> hopsBefore = new HashMap<Integer, Integer>();

    RouteChainWalk(IntFunction<FastWorld> worlds, IntFunction<FastWorld[]> later, RouteGoal goal, IntFunction<RouteGoal> landing, Places places, int threads, BooleanSupplier stopped, Joins joins, int wide, double patience,
                   FastPlayer[] states, int[] keys, float[] yaws) {
        for (int t = LEAST_HOP; t < keys.length; t++) {
            FastPlayer p = states[t];
            if (p.onGround && !states[t - 1].onGround && p.motionY < PlanReach.BOUNCE && !p.inWater && (p.medium & ~Movement189.MEDIUM_LADDER) == 0) {
                if (!marks.isEmpty() && places.same(states[marks.get(marks.size() - 1)], p)) {
                    hopsBefore.put(t, marks.get(marks.size() - 1));
                    marks.remove(marks.size() - 1);
                }
                marks.add(t);
            }
        }
        if (!marks.isEmpty() && keys.length - marks.get(marks.size() - 1) < LEAST_HOP) {
            marks.remove(marks.size() - 1);
        }
        marks.add(keys.length);
    }

}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class PlanForward implements PlanReach.Landings {

    private static final double BOUNCES = 1000.0;

    final PlanMap map;
    volatile int firstGoalTick = PlanMap.NONE;
    private final PlanReach reach;
    private final int limit;
    private final PlanCells[][] nodes;
    private final PlanBackward backward;
    private final PlanBackward direct;
    final PlanClimbs climbs;
    private final PlanClimbs none;
    private final Map<List<Integer>, Drops> drops = new HashMap<List<Integer>, Drops>();
    private final Set<List<Integer>> dropped = new HashSet<List<Integer>>();
    private final Map<Integer, Map<List<Number>, PlanCells>> bounces = new HashMap<Integer, Map<List<Number>, PlanCells>>();
    private final BooleanSupplier stopped;
    private long extraWork;
    private double speed;
    private int next;

    PlanForward(PlanMap map, int limit, BooleanSupplier stopped) {
        this.map = map;
        this.stopped = stopped;
        this.limit = limit;
        this.climbs = new PlanClimbs(map.surfaces.length);
        this.reach = new PlanReach(map, this, false);
        this.backward = new PlanBackward(map);
        this.direct = new PlanBackward(map);
        this.none = new PlanClimbs(map.surfaces.length);
        this.nodes = new PlanCells[limit + 1][map.surfaces.length];
        if (map.start >= 0) {
            nodes[0][map.start] = map.origin();
        } else if (!map.origin.onGround) {
            reach.start(limit);
        }
    }

    synchronized long work() {
        return extraWork + reach.work() + backward.work() + direct.work();
    }

    int seekGoal() {
        while (firstGoalTick < 0 && next <= limit && !stopped.getAsBoolean()) {
            advance(next);
        }
        return firstGoalTick;
    }

    synchronized PlanCells[][] remaining(int target) {
        advance(target + PlanBackward.SPARE_TICKS);
        return backward.upTo(target, speed, nodes, climbs);
    }

    synchronized PlanCells[][] remainingWithoutLadders(int target) {
        if (map.ladders.length == 0) {
            return remaining(target);
        }
        advance(target + PlanBackward.SPARE_TICKS);
        return direct.upTo(target, speed, nodes, none);
    }

    private synchronized void advance(int target) {
        for (; next <= Math.min(target, limit); next++) {
            for (Map.Entry<List<Number>, PlanCells> e : bounces.getOrDefault(next, Collections.<List<Number>, PlanCells>emptyMap()).entrySet()) {
                reach.bounce(e.getKey().get(0).intValue(), next, e.getValue(), e.getKey().get(1).doubleValue(), limit);
            }
            bounces.remove(next);
            for (int s = 0; s < map.surfaces.length; s++) {
                PlanCells cells = nodes[next][s];
                if (cells == null) {
                    continue;
                }
                speed = Math.max(speed, cells.speed);
                if (map.goals[s] && firstGoalTick < 0 && reach.within(cells, map.goalCells) != null) {
                    firstGoalTick = next;
                }
                if (next == limit) {
                    continue;
                }
                if (next == 0 && s == map.start && map.origin.motionY > PlanReach.BOUNCE) {
                    reach.bounce(s, 0, cells, map.origin.motionY, limit);
                    continue;
                }
                merge(s, next + 1, reach.stay(s, cells));
                reach.leave(s, next, cells, limit);
            }
        }
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        climbs.grabbed(leg, climb);
        if (dropped.add(Arrays.asList(climb.ladder, climb.height, climb.touch))) {
            List<Integer> from = Arrays.asList(climb.ladder, climb.height);
            for (Drop drop : drops.computeIfAbsent(from, k -> new Drops(climb, cells.height)).all) {
                if (climb.touch + drop.ticks <= limit) {
                    settle(drop.surface, climb.touch + drop.ticks, drop.cells.copy(), drop.bounce);
                }
            }
        }
        return false;
    }

    private static final class Drop {
        final int surface;
        final int ticks;
        final PlanCells cells;
        final double bounce;

        Drop(int surface, int ticks, PlanCells cells, double bounce) {
            this.surface = surface;
            this.ticks = ticks;
            this.cells = cells;
            this.bounce = bounce;
        }
    }

    private final class Drops implements PlanReach.Landings {
        final List<Drop> all = new ArrayList<Drop>();

        Drops(PlanReach.Climb climb, double height) {
            PlanReach fall = new PlanReach(map, this, false);
            fall.climb(climb, height, limit);
            extraWork += fall.work();
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            return true;
        }

        @Override
        public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            climbs.landed(leg.climb, surface, tick);
            for (Drop o : all) {
                if (o.surface == surface && o.ticks == tick && o.bounce == bounce) {
                    o.cells.add(cells);
                    return;
                }
            }
            all.add(new Drop(surface, tick, cells, bounce));
        }
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        settle(surface, tick, cells, bounce);
    }

    private void settle(int surface, int tick, PlanCells cells, double bounce) {
        if (tick > limit || stopped.getAsBoolean()) {
            return;
        }
        if (bounce > 0.0 && tick < limit) {
            Map<List<Number>, PlanCells> later = bounces.computeIfAbsent(tick, k -> new LinkedHashMap<List<Number>, PlanCells>());
            PlanCells known = later.putIfAbsent(Arrays.<Number>asList(surface, Math.round(bounce * BOUNCES) / BOUNCES), cells.copy());
            if (known != null) {
                known.add(cells);
            }
        }
        merge(surface, tick, cells);
    }

    private void merge(int surface, int tick, PlanCells cells) {
        if (cells == null || tick > limit) {
            return;
        }
        if (nodes[tick][surface] == null) {
            nodes[tick][surface] = cells;
        } else {
            nodes[tick][surface].add(cells);
        }
    }
}

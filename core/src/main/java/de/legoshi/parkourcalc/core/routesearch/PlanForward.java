package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class PlanForward implements PlanReach.Landings {

    private static final double BOUNCES = 1000.0;
    private static final double FASTEST = 0.5;
    private static final double CLIMBING = 0.12;

    final PlanMap map;
    volatile int firstGoalTick = PlanMap.NONE;
    private final PlanReach reach;
    private final int limit;
    private final PlanCells[][] nodes;
    private final PlanBackward backward;
    private final PlanBackward direct;
    final PlanClimbs climbs;
    private final PlanClimbs none;
    private final Map<PlanClimbs.Node, Drops> drops = new HashMap<PlanClimbs.Node, Drops>();
    private final Map<PlanClimbs.Node, long[]> arrived = new HashMap<PlanClimbs.Node, long[]>();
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
        dropsOf(climb, cells.height);
        PlanClimbs.spread(arrived, climbs.node(climb), PlanTicks.of(climb.touch), this::arrive);
        return false;
    }

    private Drops dropsOf(PlanReach.Climb climb, double height) {
        PlanClimbs.Node node = climbs.node(climb);
        Drops known = drops.get(node);
        if (known != null) {
            return known;
        }
        Deque<Drops> open = new ArrayDeque<Drops>();
        known = new Drops(climb, height);
        drops.put(node, known);
        open.add(known);
        while (!open.isEmpty()) {
            for (Map.Entry<PlanReach.Climb, Double> next : open.poll().next.entrySet()) {
                PlanClimbs.Node to = climbs.node(next.getKey());
                if (!drops.containsKey(to) && !stopped.getAsBoolean()) {
                    Drops made = new Drops(next.getKey(), next.getValue());
                    drops.put(to, made);
                    open.add(made);
                }
            }
        }
        return known;
    }

    synchronized int leastByLadder(double[] goal, double lowest) {
        int least = Integer.MAX_VALUE;
        for (Map.Entry<PlanClimbs.Node, long[]> e : arrived.entrySet()) {
            int tick = PlanTicks.next(e.getValue(), 0);
            if (tick >= 0) {
                double[] from = map.ladders[e.getKey().ladder].column();
                double x = Math.max(0.0, Math.max(goal[0] - from[1], from[0] - goal[1]));
                double z = Math.max(0.0, Math.max(goal[2] - from[3], from[2] - goal[3]));
                double rise = lowest - PlanPool.level(e.getKey().height);
                least = Math.min(least, tick + (int) Math.max(Math.hypot(x, z) / FASTEST, rise / CLIMBING));
            }
        }
        return least;
    }

    private void arrive(PlanClimbs.Node node, long[] ticks) {
        Drops from = drops.get(node);
        if (from == null) {
            return;
        }
        for (int tick = PlanTicks.next(ticks, 0); tick >= 0 && tick <= limit; tick = PlanTicks.next(ticks, tick + 1)) {
            for (Drop drop : from.all) {
                if (tick + drop.ticks <= limit) {
                    settle(drop.surface, tick + drop.ticks, drop.cells.copy(), drop.bounce);
                }
            }
        }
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
        final Map<PlanReach.Climb, Double> next = new LinkedHashMap<PlanReach.Climb, Double>();
        private final Set<PlanClimbs.Node> reached = new HashSet<PlanClimbs.Node>();

        Drops(PlanReach.Climb climb, double height) {
            PlanReach fall = new PlanReach(map, this, false);
            fall.climb(climb, height, limit);
            extraWork += fall.work();
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            if (leg.climb == null) {
                return true;
            }
            climbs.chained(leg.climb, climb);
            if (reached.add(climbs.node(climb))) {
                next.put(climb, cells.height);
            }
            return false;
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

package de.legoshi.parkourcalc.core.routesearch;

import java.util.function.BooleanSupplier;

final class PlanForward implements PlanReach.Landings {

    final PlanMap map;
    volatile int firstGoalTick = PlanMap.NONE;
    private final PlanReach reach;
    private final int limit;
    private final PlanCells[][] nodes;
    private final PlanBackward backward;
    private final BooleanSupplier stopped;
    private double speed;
    private int next;

    PlanForward(PlanMap map, int limit, BooleanSupplier stopped) {
        this.map = map;
        this.stopped = stopped;
        this.limit = limit;
        this.reach = new PlanReach(map, this, false);
        this.backward = new PlanBackward(map);
        this.nodes = new PlanCells[limit + 1][map.surfaces.length];
        if (map.start >= 0) {
            nodes[0][map.start] = map.origin();
        } else if (!map.origin.onGround) {
            reach.start(limit);
        }
    }

    synchronized long work() {
        return reach.work() + backward.work();
    }

    int seekGoal() {
        while (firstGoalTick < 0 && next <= limit && !stopped.getAsBoolean()) {
            advance(next);
        }
        return firstGoalTick;
    }

    synchronized PlanCells[][] remaining(int target) {
        advance(target + PlanBackward.SPARE_TICKS);
        return backward.upTo(target, speed, nodes);
    }

    private synchronized void advance(int target) {
        for (; next <= Math.min(target, limit); next++) {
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
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        if (tick > limit || stopped.getAsBoolean()) {
            return;
        }
        if (bounce > 0.0 && tick < limit) {
            reach.bounce(surface, tick, cells.copy(), bounce, limit);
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

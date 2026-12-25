package de.legoshi.parkourcalc.core.route.near;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class PlanOpening implements PlanReach.Landings {

    private static final class Event {
        final int surface;
        final int tick;
        final PlanCells cells;

        Event(int surface, int tick, PlanCells cells) {
            this.surface = surface;
            this.tick = tick;
            this.cells = cells;
        }
    }

    private final PlanReach reach;
    private final BooleanSupplier stopped;
    private final List<Event> landings = new ArrayList<Event>();
    private Map<Long, PlanReach.Climb> touched = new LinkedHashMap<Long, PlanReach.Climb>();
    private final PlanReach.Climb[] touches;

    PlanOpening(PlanMap map, int limit, BooleanSupplier stopped) {
        this.stopped = stopped;
        reach = new PlanReach(map, this, false);
        reach.start(limit);
        reach.rest();
        touches = touched.values().toArray(new PlanReach.Climb[0]);
        touched = null;
    }

    @Override
    public boolean over() {
        return stopped.getAsBoolean();
    }

    long work() {
        return reach.work();
    }

    boolean possible(PlanCells[][] remaining, PlanClimbs climbs, int ticks, int until) {
        try {
            return meets(remaining, climbs, ticks, until);
        } finally {
            reach.idle();
        }
    }

    private boolean meets(PlanCells[][] remaining, PlanClimbs climbs, int ticks, int until) {
        for (Event e : landings) {
            if (e.tick <= ticks && reach.within(e.cells, remaining[ticks - e.tick][e.surface]) != null) {
                return true;
            }
        }
        PlanClimbs.Ends ends = touches.length == 0 ? null : climbs.fresh(null, remaining, until);
        for (PlanReach.Climb climb : touches) {
            if (climbs.arrives(ends, climb, ticks)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        if (leg.climb == null) {
            return true;
        }
        touched.putIfAbsent(((long) climb.ladder << 42) + ((long) climb.height << 20) + climb.touch, climb);
        return false;
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        for (Event e : landings) {
            if (e.surface == surface && e.tick == tick) {
                e.cells.add(cells);
                return;
            }
        }
        landings.add(new Event(surface, tick, cells.copy()));
    }
}

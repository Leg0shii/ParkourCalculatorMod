package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

final class PlanWholeSpread implements PlanReach.Landings {

    static final class Touched {
        final int ladder;
        final double height;
        final long[] ticks = PlanTicks.none();
        PlanWholePlace place;

        Touched(int ladder, double height) {
            this.ladder = ladder;
            this.height = height;
        }
    }

    private static final double BOUNCE_SCALE = PlanReach.BOUNCES;

    final int limit;
    final long[] goals = PlanTicks.none();
    final Map<Long, Touched> touched = new LinkedHashMap<Long, Touched>();
    private final PlanMap map;
    private final PlanCells[][] useful;
    private final PlanClimbs climbs;
    private PlanClimbs.Ends ends;
    private final PlanCells[][] remaining;
    private final Predicate<PlanReach.Climb> refused;
    private final PlanReach reach;
    private final PlanWants wants;
    private final PlanCells[][] reached;
    private final List<Map<List<Integer>, PlanCells>> bounces = new ArrayList<Map<List<Integer>, PlanCells>>();
    private final Map<Long, long[]> later = new HashMap<Long, long[]>();
    private boolean starting = true;

    PlanWholeSpread(PlanMap map, PlanCells[][] remaining, PlanCells[][] useful, PlanClimbs climbs, Predicate<PlanReach.Climb> refused, BooleanSupplier stopped) {
        this.map = map;
        this.useful = useful;
        this.remaining = remaining;
        this.climbs = climbs;
        this.refused = refused;
        limit = useful.length - 1;
        reach = new PlanReach(map, this, false);
        reached = new PlanCells[limit + 1][map.surfaces.length];
        for (int t = 0; t <= limit; t++) {
            bounces.add(new HashMap<List<Integer>, PlanCells>());
        }
        wants = new PlanWants(map, remaining, useful, limit, climbs, Integer.MAX_VALUE);
        reach.start(limit);
        starting = false;
        for (int t = 0; t <= limit && !stopped.getAsBoolean(); t++) {
            pass(t);
        }
        reach.rest();
    }

    static PlanCells[][] joined(PlanCells[][] remaining) {
        PlanCells[][] out = new PlanCells[remaining.length][];
        for (int left = 0; left < out.length; left++) {
            out[left] = remaining[left].clone();
            for (int s = 0; left > 0 && s < out[left].length; s++) {
                PlanCells before = out[left - 1][s];
                if (out[left][s] != null && before != null) {
                    out[left][s] = out[left][s].copy();
                    out[left][s].add(before);
                } else if (before != null) {
                    out[left][s] = before;
                }
            }
        }
        return out;
    }

    private void pass(int tick) {
        for (Map.Entry<List<Integer>, PlanCells> e : bounces.get(tick).entrySet()) {
            reach.bounce(e.getKey().get(0), tick, e.getValue(), e.getKey().get(1) / BOUNCE_SCALE, limit);
        }
        bounces.set(tick, null);
        for (int s = 0; s < map.surfaces.length; s++) {
            PlanCells cells = reached[tick][s];
            if (cells == null) {
                continue;
            }
            if (map.goals[s] && reach.within(cells, map.goalCells) != null) {
                PlanTicks.set(goals, tick);
            }
            if (tick < limit) {
                reach.leave(s, tick, cells, limit);
                land(null, s, tick + 1, reach.stay(s, cells), 0.0);
            }
            reached[tick][s] = null;
        }
    }

    @Override
    public boolean wants(int contact, int tick) {
        return wants.contact(contact, tick);
    }

    @Override
    public double lowest(int tick) {
        return wants.lowest(tick);
    }

    private PlanClimbs.Ends ends() {
        ends = climbs.fresh(ends, remaining, Integer.MAX_VALUE);
        return ends;
    }

    @Override
    public long[] later(int ladder, int height) {
        return later.computeIfAbsent(PlanClimbs.key(ladder, height), k -> {
            long[] ticks = climbs.arrivals(ends(), ladder, height);
            return ticks == null ? PlanTicks.none() : PlanTicks.since(PlanTicks.first(ticks));
        });
    }

    @Override
    public boolean sharesTouch() {
        return true;
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        if (starting && leg.climb == null) {
            return true;
        }
        if (!refused.test(climb)) {
            Touched at = touched.computeIfAbsent(PlanClimbs.key(climb), k -> new Touched(climb.ladder, cells.height));
            PlanTicks.set(at.ticks, climb.touch);
        }
        return false;
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        PlanCells kept = tick > limit ? null : reach.within(cells, useful[limit - tick][surface]);
        if (kept == null) {
            return;
        }
        if (bounce > PlanReach.BOUNCE && tick < limit) {
            PlanCells known = bounces.get(tick).putIfAbsent(Arrays.asList(surface, (int) Math.round(bounce * BOUNCE_SCALE)), kept.copy());
            if (known != null) {
                known.add(kept);
            }
        } else if (reached[tick][surface] == null) {
            reached[tick][surface] = kept.copy();
        } else {
            reached[tick][surface].add(kept);
        }
    }
}

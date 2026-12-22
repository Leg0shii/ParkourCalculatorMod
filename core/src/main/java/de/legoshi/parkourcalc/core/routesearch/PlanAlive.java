package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

final class PlanAlive implements PlanReach.Landings {

    private static final double BOUNCE_SCALE = 1000.0;

    enum Aim {
        ALL, TO_GOAL, TO_LADDER;

        boolean goals() {
            return this != TO_LADDER;
        }

        boolean ladders() {
            return this != TO_GOAL;
        }
    }

    final Aim aim;
    Predicate<PlanReach.Climb> refused = climb -> false;
    private final PlanMap map;
    final PlanCells[][] remaining;
    final PlanEarlier.Late late;
    private final int target;
    private final PlanClimbs climbs;
    private final BooleanSupplier stopped;
    private final PlanReach reach;
    private final PlanCells[][] reached;
    private final List<Map<List<Integer>, PlanCells>> bounces = new ArrayList<Map<List<Integer>, PlanCells>>();
    private final BitSet[] sources;
    private final BitSet stays = new BitSet();
    private final BitSet leaves = new BitSet();
    private PlanCells[][] mask;
    private final BitSet alive = new BitSet();
    private final Deque<Integer> open = new ArrayDeque<Integer>();
    private int from;
    private int tick;
    private PlanWants wants;

    PlanAlive(Aim aim, PlanMap map, PlanCells[][] remaining, int target, PlanClimbs climbs, PlanEarlier.Late late, BooleanSupplier stopped) {
        this.late = late;
        this.aim = aim;
        this.map = map;
        this.remaining = remaining;
        this.target = target;
        this.climbs = climbs;
        this.stopped = stopped;
        this.reach = new PlanReach(map, this, false);
        this.reached = new PlanCells[target + 1][map.surfaces.length];
        this.sources = new BitSet[(target + 1) * map.surfaces.length];
        for (int t = 0; t <= target; t++) {
            bounces.add(new HashMap<List<Integer>, PlanCells>());
        }
    }

    long work() {
        return reach.work();
    }

    synchronized PlanCells[][] mask() {
        if (mask == null) {
            wants = new PlanWants(map, remaining, remaining, target, aim.ladders() ? climbs : null);
            mask = made();
            wants = new PlanWants(map, remaining, mask, target, aim.ladders() ? climbs : null);
        }
        return mask;
    }

    synchronized PlanWants wants() {
        mask();
        return wants;
    }

    boolean leaves(int surface, int at) {
        return leaves.get(place(surface, at));
    }

    private PlanCells[][] made() {
        from = PlanMap.NONE;
        if (map.origin.onGround) {
            arrive(map.start, 0, map.origin(), Math.max(0.0, map.origin.motionY));
        } else {
            reach.start(target);
        }
        for (tick = 0; tick < target; tick++) {
            if (stopped.getAsBoolean()) {
                leaves.set(0, sources.length);
                return remaining;
            }
            for (Map.Entry<List<Integer>, PlanCells> e : bounces.get(tick).entrySet()) {
                from = e.getKey().get(0);
                reach.bounce(from, tick, e.getValue(), e.getKey().get(1) / BOUNCE_SCALE, target);
            }
            for (int s = 0; s < map.surfaces.length; s++) {
                PlanCells cells = reached[tick][s];
                if (cells != null) {
                    from = s;
                    reach.leave(s, tick, cells, target);
                    from = PlanMap.NONE;
                    stays.set(place(s, tick + 1));
                    land(null, s, tick + 1, reach.stay(s, cells), 0.0);
                }
            }
        }
        for (int s = 0; s < map.surfaces.length; s++) {
            if (aim.goals() && map.goals[s] && reach.within(reached[target][s], map.goalCells) != null) {
                keep(place(s, target));
            }
        }
        while (!open.isEmpty()) {
            int place = open.poll();
            BitSet before = sources[place];
            for (int at = before == null ? -1 : before.nextSetBit(0); at >= 0; at = before.nextSetBit(at + 1)) {
                leaves.set(at);
                keep(at);
            }
            if (stays.get(place)) {
                keep(place - map.surfaces.length);
            }
        }
        PlanCells[][] out = new PlanCells[target + 1][map.surfaces.length];
        for (int t = 0; t <= target; t++) {
            for (int s = 0; s < map.surfaces.length; s++) {
                out[target - t][s] = alive.get(place(s, t)) ? remaining[target - t][s] : null;
            }
        }
        return out;
    }

    private int place(int surface, int at) {
        return at * map.surfaces.length + surface;
    }

    private void keep(int place) {
        if (!alive.get(place)) {
            alive.set(place);
            open.add(place);
        }
    }

    private void arrive(int surface, int at, PlanCells cells, double bounce) {
        int place = place(surface, at);
        if (from >= 0) {
            sources[place] = sources[place] == null ? new BitSet() : sources[place];
            sources[place].set(place(from, tick));
        }
        if (bounce > PlanReach.BOUNCE && at < target) {
            join(bounces.get(at), Arrays.asList(surface, (int) Math.round(bounce * BOUNCE_SCALE)), cells);
            return;
        }
        if (reached[at][surface] == null) {
            reached[at][surface] = cells.copy();
        } else {
            reached[at][surface].add(cells);
        }
    }

    private static void join(Map<List<Integer>, PlanCells> all, List<Integer> key, PlanCells cells) {
        PlanCells known = all.putIfAbsent(key, cells.copy());
        if (known != null) {
            known.add(cells);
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

    @Override
    public boolean expects(PlanReach.Climb climb) {
        return aim.ladders() && climbs.arrives(climb, remaining, target) && !refused.test(climb) && (late == null || !late.test(climb));
    }

    @Override
    public boolean bindsTouchToLeave() {
        return true;
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        if (map.held != null && from < 0 && leg.climb == null) {
            return true;
        }
        if (from >= 0 && expects(climb)) {
            leaves.set(place(from, tick));
            keep(place(from, tick));
        }
        return false;
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int at, PlanCells cells, double bounce) {
        PlanCells kept = at > target ? null : reach.within(cells, remaining[target - at][surface]);
        if (kept != null) {
            arrive(surface, at, kept, bounce);
        }
    }
}

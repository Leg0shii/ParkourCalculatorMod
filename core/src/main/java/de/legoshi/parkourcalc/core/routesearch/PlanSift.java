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

final class PlanSift implements PlanReach.Landings {

    private static final double BOUNCE_SCALE = PlanReach.BOUNCES;

    final BitSet leaves = new BitSet();
    final BitSet standing = new BitSet();
    boolean stopped;
    private final PlanMap map;
    private final PlanAlive alive;
    private final PlanCells[][] mask;
    private final PlanSift before;
    private final int target;
    private final int ages;
    private final int wide;
    private final PlanReach reach;
    private final PlanCells[][] reached;
    private final List<Map<List<Integer>, PlanCells>> bounces = new ArrayList<Map<List<Integer>, PlanCells>>();
    private final BitSet[] sources;
    private final BitSet stays = new BitSet();
    private final BitSet kept = new BitSet();
    private final Deque<Integer> open = new ArrayDeque<Integer>();
    private final PlanWants wants;
    private boolean plunging;
    private int from = PlanMap.NONE;
    private int tick;

    PlanSift(PlanMap map, PlanAlive alive, PlanCells[][] mask, PlanWants wants, PlanSift before, int target, int ages) {
        this.map = map;
        this.alive = alive;
        this.mask = mask;
        this.wants = wants;
        this.before = before;
        this.target = target;
        this.ages = ages;
        this.wide = map.surfaces.length * ages;
        this.reach = new PlanReach(map, this, false);
        this.reached = new PlanCells[target + 1][wide];
        this.sources = new BitSet[(target + 1) * wide];
        for (int t = 0; t <= target; t++) {
            bounces.add(new HashMap<List<Integer>, PlanCells>());
        }
    }

    long work() {
        return reach.work();
    }

    PlanSift sift(BooleanSupplier stop) {
        try {
            return sifted(stop);
        } finally {
            reach.rest();
        }
    }

    private PlanSift sifted(BooleanSupplier stop) {
        if (map.origin.onGround) {
            arrive(map.start, 0, map.origin(), Math.max(0.0, map.origin.motionY));
        } else {
            reach.start(target);
        }
        for (tick = 0; tick < target; tick++) {
            if (stop.getAsBoolean()) {
                stopped = true;
                return this;
            }
            for (Map.Entry<List<Integer>, PlanCells> e : bounces.get(tick).entrySet()) {
                from = e.getKey().get(0) * ages;
                reach.bounce(e.getKey().get(0), tick, e.getValue(), e.getKey().get(1) / BOUNCE_SCALE, target);
            }
            for (int s = 0; s < wide; s++) {
                if (reached[tick][s] != null) {
                    leave(s);
                }
            }
        }
        for (int s = 0; s < wide; s++) {
            if (alive.aim.goals() && map.goals[s / ages] && reach.within(reached[target][s], map.goalCells) != null) {
                keep(place(s, target));
            }
        }
        while (!open.isEmpty()) {
            trace(open.poll());
        }
        for (int at = kept.nextSetBit(0); at >= 0; at = kept.nextSetBit(at + 1)) {
            standing.set(at / ages);
        }
        return this;
    }

    private void leave(int state) {
        int surface = state / ages;
        PlanCells cells = reached[tick][state];
        from = state;
        if (before == null || before.leaves.get(tick * map.surfaces.length + surface)) {
            reach.leave(surface, tick, cells, target);
        }
        from = PlanMap.NONE;
        PlanCells stays = reach.stay(surface, cells);
        PlanCells later = reach.within(stays, mask[target - tick - 1][surface]);
        reach.back(stays);
        if (later != null) {
            int older = state % ages == ages - 1 ? state : state + 1;
            this.stays.set(place(older, tick + 1));
            join(older, tick + 1, later);
            reach.back(later);
        }
    }

    private void trace(int place) {
        BitSet known = sources[place];
        for (int at = known == null ? -1 : known.nextSetBit(0); at >= 0; at = known.nextSetBit(at + 1)) {
            leaves.set(at / ages);
            keep(at);
        }
        if (!stays.get(place)) {
            return;
        }
        int same = place - wide;
        if (place % ages > 0 && reached[same / wide][same % wide - 1] != null) {
            keep(same - 1);
        }
        if (place % ages == ages - 1 && reached[same / wide][same % wide] != null) {
            keep(same);
        }
    }

    private int place(int state, int at) {
        return at * wide + state;
    }

    private void keep(int place) {
        if (!kept.get(place)) {
            kept.set(place);
            open.add(place);
        }
    }

    private void arrive(int surface, int at, PlanCells cells, double bounce) {
        int place = place(surface * ages, at);
        if (from >= 0) {
            sources[place] = sources[place] == null ? new BitSet() : sources[place];
            sources[place].set(place(from, tick));
        }
        if (bounce > PlanReach.BOUNCE && at < target) {
            PlanCells known = bounces.get(at).putIfAbsent(Arrays.asList(surface, (int) Math.round(bounce * BOUNCE_SCALE)), cells.copy());
            if (known != null) {
                known.add(cells);
            }
            return;
        }
        join(surface * ages, at, cells);
    }

    private void join(int state, int at, PlanCells cells) {
        if (reached[at][state] == null) {
            reached[at][state] = cells.copy();
        } else {
            reached[at][state].add(cells);
        }
    }

    @Override
    public boolean wants(int contact, int tick) {
        return (plunging ? alive.wantsBeyond() : wants).contact(contact, tick);
    }

    @Override
    public double lowest(int tick) {
        return plunging ? alive.wantsBeyond().lowest(tick) : alive.beyond == null ? wants.lowest(tick) : Math.min(wants.lowest(tick), PlanMovesPlunges.lowest(map, alive.wantsBeyond(), tick));
    }

    @Override
    public boolean expects(PlanReach.Climb climb) {
        return plunging ? alive.expectsBeyond(climb) : alive.expects(climb);
    }

    @Override
    public boolean keepsLanded() {
        return false;
    }

    @Override
    public boolean sharesTouch() {
        return true;
    }

    @Override
    public boolean tells(PlanReach.Leg leg, int ladder, int touch, int height) {
        if (from < 0) {
            return map.held == null || leg.climb != null;
        }
        int place = place(from, tick);
        return kept.get(place) && leaves.get(place / ages) || !alive.mayExpect(ladder, touch, height, plunging);
    }

    @Override
    public void plunging(boolean on) {
        plunging = on && alive.beyond != null && alive.aim.ladders();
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
            leaves.set(place(from, tick) / ages);
            keep(place(from, tick));
        }
        return false;
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int at, PlanCells cells, double bounce) {
        PlanCells useful = at > target ? null : reach.within(cells, mask[target - at][surface]);
        if (useful != null) {
            arrive(surface, at, useful, bounce);
            reach.back(useful);
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainWalk {

    interface Places {
        boolean same(FastPlayer a, FastPlayer b);
    }

    interface Joins {
        boolean back(FastPlayer at, int[] keys, float[] yaws, int onto);
    }

    private static final int LOOK = 2;
    private static final int SPARE = 6;
    private static final int LEAST_HOP = 5;
    private static final int LONGEST = 90;
    private static final int AHEAD = 24;
    private static final double SECOND = 1.0e9;
    private static final double MOST = 6.0;
    private static final double MOST_WITH_REST = 4.5;
    private static final double QUIET = 0.4;
    private static final int OWN_ORDERS = 50;
    private static final double QUIET_SHARE = 0.35;

    private final IntFunction<FastWorld> worlds;
    private final IntFunction<FastWorld[]> later;
    private final RouteGoal goal;
    private final IntFunction<RouteGoal> landing;
    private final Places places;
    private final int threads;
    private final BooleanSupplier stopped;
    private final Joins joins;
    private final FastPlayer[] states;
    private final int[] keys;
    private final float[] yaws;
    private final List<Integer> marks = new ArrayList<Integer>();
    private int[] walkedKeys = new int[0];
    private float[] walkedYaws = new float[0];
    private PlanSearch.Given rest;
    private long work;
    private int gained;
    private final StringBuilder note = new StringBuilder();

    RouteChainWalk(IntFunction<FastWorld> worlds, IntFunction<FastWorld[]> later, RouteGoal goal, IntFunction<RouteGoal> landing, Places places, int threads, BooleanSupplier stopped, Joins joins,
                   FastPlayer[] states, int[] keys, float[] yaws) {
        this.worlds = worlds;
        this.later = later;
        this.goal = goal;
        this.landing = landing;
        this.places = places;
        this.threads = threads;
        this.stopped = stopped;
        this.joins = joins;
        this.states = states;
        this.keys = keys;
        this.yaws = yaws;
        for (int t = LEAST_HOP; t < keys.length; t++) {
            FastPlayer p = states[t];
            if (p.onGround && !states[t - 1].onGround && p.motionY < PlanReach.BOUNCE && !p.inWater && (p.medium & ~Movement189.MEDIUM_LADDER) == 0) {
                if (!marks.isEmpty() && places.same(states[marks.get(marks.size() - 1)], p)) {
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

    PlanSearch.Given run() {
        FastPlayer at = states[0].copy();
        rest = part(0, marks.get(0), null);
        int passed = 0;
        for (int i = 0; i < marks.size(); ) {
            int j = Math.min(i + LOOK, marks.size()) - 1;
            while (j > i && marks.get(j) - walkedKeys.length > LONGEST) {
                j--;
            }
            PlanSearch.Given way = j == i && rest != null ? null : search(at, passed, j);
            if (way == null && rest != null) {
                way = rest;
                j = i;
            } else if (way == null && j > i) {
                j = i;
                way = search(at, passed, j);
            }
            if (way == null) {
                note.append(" stuck");
                return null;
            }
            int begins = walkedKeys.length;
            FastPlayer p = at.copy();
            Movement189 movement = Movement189.on(worlds.apply(begins));
            int used = 0;
            boolean there = false;
            while (used < way.keys.length && !there) {
                boolean grounded = p.onGround;
                movement.world(worlds.apply(begins + used));
                p.yaw = way.yaws[used];
                movement.tick(p, way.keys[used]);
                used++;
                there = j > i && p.onGround && !grounded && p.motionY < PlanReach.BOUNCE && places.same(p, states[marks.get(i)]);
            }
            boolean whole = used == way.keys.length;
            rest = whole ? null : new PlanSearch.Given(Arrays.copyOfRange(way.keys, used, way.keys.length), Arrays.copyOfRange(way.yaws, used, way.keys.length));
            walkedKeys = Arrays.copyOf(walkedKeys, begins + used);
            walkedYaws = Arrays.copyOf(walkedYaws, begins + used);
            System.arraycopy(way.keys, 0, walkedKeys, begins, used);
            System.arraycopy(way.yaws, 0, walkedYaws, begins, used);
            at = p;
            passed = marks.get(whole ? j : i);
            i = whole ? j + 1 : i + 1;
            note.append(' ').append(walkedKeys.length).append('/').append(passed);
            if (walkedKeys.length < passed - gained && passed < keys.length && joins.back(at, walkedKeys, walkedYaws, passed)) {
                gained = passed - walkedKeys.length;
                note.append(" joins");
            }
        }
        return new PlanSearch.Given(walkedKeys, walkedYaws);
    }

    private PlanSearch.Given part(int from, int to, FastPlayer start) {
        return new PlanSearch.Given(Arrays.copyOfRange(keys, from, to), Arrays.copyOfRange(yaws, from, to), start);
    }

    private PlanSearch.Given search(FastPlayer at, int passed, int j) {
        int to = marks.get(j);
        int begins = walkedKeys.length;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = threads;
        c.maxWork = Long.MAX_VALUE;
        c.maxTicks = to - begins + SPARE;
        if (c.maxTicks <= 0 || stopped.getAsBoolean()) {
            return null;
        }
        c.mapTicks = Math.min(c.maxTicks + AHEAD, WindowRollout.MAX_TICKS);
        if (rest != null) {
            c.given.add(rest);
        }
        c.given.add(part(passed, to, states[passed]));
        c.ownOrders = to - begins <= OWN_ORDERS;
        c.whole = c.ownOrders;
        c.waterBeside = c.ownOrders;
        long began = System.nanoTime();
        double most = rest == null ? MOST : MOST_WITH_REST;
        double[] last = {Double.NaN};
        c.cancelled = () -> {
            double since = (System.nanoTime() - began) / SECOND;
            return stopped.getAsBoolean() || (Double.isNaN(last[0]) ? since > most : since > last[0] * (1.0 + QUIET_SHARE) + QUIET);
        };
        c.onRoute = (k, y) -> last[0] = (System.nanoTime() - began) / SECOND;
        PlanSearch.Result hit = new PlanSearch(worlds.apply(begins), later.apply(begins), at.copy(), to == keys.length ? goal : landing.apply(to), c).run();
        work += hit.work;
        note.append(String.format(Locale.ROOT, " (%d to %d%s in %.1f s of %.1f)", hit.keys == null ? 0 : hit.keys.length, to - begins, rest == null ? "" : " rest " + rest.keys.length, last[0], (System.nanoTime() - began) / SECOND));
        return hit.keys == null ? null : new PlanSearch.Given(hit.keys, hit.yaws);
    }

    long work() {
        return work;
    }

    String note() {
        return note.toString();
    }
}

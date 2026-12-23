package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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
        boolean back(FastPlayer at, int[] keys, float[] yaws, int onto);
    }

    private static final boolean BACK = !"false".equals(System.getProperty("pkc.route.chainWalkBack"));
    private static final boolean CHAINS = !"false".equals(System.getProperty("pkc.route.chainWalkChains"));
    private static final boolean JOINS_MORE = !"false".equals(System.getProperty("pkc.route.chainJoins"));
    private static final int LOOK = 2;
    private static final int SPARE = 6;
    private static final int LEAST_HOP = 5;
    private static final int LONGEST = 90;
    private static final int FAR = 75;
    private static final int AHEAD = 24;
    private static final double SECOND = 1.0e9;
    private static final double MOST = 6.0;
    private static final double MOST_WITH_REST = 4.5;
    private static final double MOST_FURTHER = 1.5;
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
    private final int wide;
    private final double patience;
    private final FastPlayer[] states;
    private final int[] keys;
    private final float[] yaws;
    private final List<Integer> marks = new ArrayList<Integer>();
    private final Map<Integer, Integer> hopsBefore = new HashMap<Integer, Integer>();
    private int[] walkedKeys = new int[0];
    private float[] walkedYaws = new float[0];
    private PlanSearch.Given rest;
    private long work;
    private final List<Step> steps = new ArrayList<Step>();
    private int gained;
    private int reached;
    private int stuck;
    private final StringBuilder note = new StringBuilder();

    RouteChainWalk(IntFunction<FastWorld> worlds, IntFunction<FastWorld[]> later, RouteGoal goal, IntFunction<RouteGoal> landing, Places places, int threads, BooleanSupplier stopped, Joins joins, int wide, double patience,
                   FastPlayer[] states, int[] keys, float[] yaws) {
        this.worlds = worlds;
        this.later = later;
        this.goal = goal;
        this.landing = landing;
        this.places = places;
        this.threads = threads;
        this.stopped = stopped;
        this.joins = joins;
        this.wide = wide;
        this.patience = patience;
        this.states = states;
        this.keys = keys;
        this.yaws = yaws;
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

    PlanSearch.Given run(int from) {
        int i = 0;
        while (i + 1 < marks.size() && marks.get(i) < from) {
            i++;
        }
        int passed = i == 0 ? 0 : marks.get(i - 1);
        FastPlayer at = states[passed].copy();
        walkedKeys = Arrays.copyOf(keys, passed);
        walkedYaws = Arrays.copyOf(yaws, passed);
        rest = part(passed, marks.get(i), null);
        reached = i;
        while (i < marks.size()) {
            int j = Math.min(i + LOOK, marks.size()) - 1;
            while (j + 1 < marks.size() && span(passed, j + 1) <= wide) {
                j++;
            }
            while (j > i && span(passed, j) > LONGEST) {
                j--;
            }
            j = rest == null ? j : Math.max(j, reached);
            PlanSearch.Given way = rest != null && (CHAINS ? j == reached : j == i) ? null : search(at, passed, j);
            boolean nearby = way != null || j == reached;
            if (way == null && rest != null) {
                way = rest;
                j = reached;
            } else if (way == null && j > i) {
                j = i;
                way = search(at, passed, j);
            }
            if (way == null) {
                int target = i;
                for (int back = steps.size() - 1; BACK && way == null && back >= 0 && marks.get(target) - (CHAINS ? steps.get(back).passed : steps.get(back).ticks) <= LONGEST; back--) {
                    Step step = steps.get(back);
                    at = step.at;
                    passed = step.passed;
                    i = step.next;
                    walkedKeys = Arrays.copyOf(walkedKeys, step.ticks);
                    walkedYaws = Arrays.copyOf(walkedYaws, step.ticks);
                    note.append(" back");
                    j = target;
                    way = i == target ? null : search(at, passed, j);
                    steps.subList(back, steps.size()).clear();
                }
                i = way == null ? target : i;
            }
            if (way == null) {
                note.append(" stuck");
                stuck = marks.get(i) + 1;
                return null;
            }
            int far = CHAINS && nearby ? furthest(way.keys.length, j) : j;
            if (far > j) {
                rest = way;
                reached = j;
                PlanSearch.Given further = search(at, passed, far, false, MOST_FURTHER);
                j = further == null ? j : far;
                way = further == null ? way : further;
            }
            int begins = walkedKeys.length;
            steps.add(new Step(at, passed, i, begins));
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
            reached = j;
            rest = whole ? null : new PlanSearch.Given(Arrays.copyOfRange(way.keys, used, way.keys.length), Arrays.copyOfRange(way.yaws, used, way.keys.length));
            walkedKeys = Arrays.copyOf(walkedKeys, begins + used);
            walkedYaws = Arrays.copyOf(walkedYaws, begins + used);
            System.arraycopy(way.keys, 0, walkedKeys, begins, used);
            System.arraycopy(way.yaws, 0, walkedYaws, begins, used);
            at = p;
            passed = marks.get(whole ? j : i);
            i = whole ? j + 1 : i + 1;
            if (rest == null && i < marks.size() && exact(at, states[passed])) {
                rest = part(passed, marks.get(i), null);
                reached = i;
            }
            note.append(' ').append(walkedKeys.length).append('/').append(passed);
            if (walkedKeys.length < passed - (JOINS_MORE ? 0 : gained) && passed < keys.length && joins.back(at, walkedKeys, walkedYaws, passed)) {
                gained = passed - walkedKeys.length;
                note.append(" joins");
            }
        }
        return new PlanSearch.Given(walkedKeys, walkedYaws);
    }

    private int furthest(int ticks, int j) {
        int far = j;
        while (far + 1 < marks.size() && ticks + marks.get(far + 1) - marks.get(j) <= FAR) {
            far++;
        }
        return far;
    }

    private int span(int passed, int j) {
        return CHAINS ? rest == null || j <= reached ? marks.get(j) - passed : rest.keys.length + marks.get(j) - marks.get(reached) : marks.get(j) - walkedKeys.length;
    }

    private static boolean exact(FastPlayer a, FastPlayer b) {
        return a.posX == b.posX && a.posY == b.posY && a.posZ == b.posZ && a.motionX == b.motionX && a.motionY == b.motionY && a.motionZ == b.motionZ && a.onGround == b.onGround;
    }

    private PlanSearch.Given part(int from, int to, FastPlayer start) {
        return new PlanSearch.Given(Arrays.copyOfRange(keys, from, to), Arrays.copyOfRange(yaws, from, to), start);
    }

    private PlanSearch.Given search(FastPlayer at, int passed, int j) {
        boolean open = span(passed, j) <= OWN_ORDERS;
        PlanSearch.Given way = search(at, passed, j, open, rest == null ? MOST : MOST_WITH_REST);
        return way == null && open ? search(at, passed, j, false, rest == null ? MOST : MOST_WITH_REST) : way;
    }

    private PlanSearch.Given search(FastPlayer at, int passed, int j, boolean open, double longest) {
        int to = marks.get(j);
        int begins = walkedKeys.length;
        PlanSearch.Config c = new PlanSearch.Config();
        c.farWaits = true;
        c.threads = threads;
        c.maxWork = Long.MAX_VALUE;
        c.maxTicks = to - begins + SPARE;
        if (c.maxTicks <= 0 || stopped.getAsBoolean()) {
            return null;
        }
        c.mapTicks = Math.min(c.maxTicks + AHEAD, WindowRollout.MAX_TICKS);
        if (rest != null) {
            c.given.add(CHAINS && j > reached ? rest.then(part(marks.get(reached), to, states[marks.get(reached)])) : rest);
        }
        for (Integer from = passed; from != null; from = CHAINS && passed < to ? hopsBefore.get(from) : null) {
            c.given.add(part(from, to, states[from]));
        }
        c.expected = CHAINS ? span(passed, j) : 0;
        c.ownOrders = open;
        c.whole = c.ownOrders;
        c.waterBeside = c.ownOrders;
        long began = System.nanoTime();
        double most = patience * longest;
        double[] last = {Double.NaN};
        c.cancelled = () -> {
            double since = (System.nanoTime() - began) / SECOND;
            return stopped.getAsBoolean() || (Double.isNaN(last[0]) ? since > most : since > last[0] + patience * (QUIET_SHARE * last[0] + QUIET));
        };
        c.onRoute = (k, y) -> last[0] = (System.nanoTime() - began) / SECOND;
        PlanSearch.Result hit = new PlanSearch(worlds.apply(begins), later.apply(begins), at.copy(), to == keys.length ? goal : landing.apply(to), c).run();
        work += hit.work;
        note.append(String.format(Locale.ROOT, " (%d to %d%s%s in %.1f s of %.1f)", hit.keys == null ? 0 : hit.keys.length, to - begins, open ? "" : " led", rest == null ? "" : " rest " + rest.keys.length, last[0], (System.nanoTime() - began) / SECOND));
        return hit.keys == null ? null : new PlanSearch.Given(hit.keys, hit.yaws);
    }

    private static final class Step {
        final FastPlayer at;
        final int passed;
        final int next;
        final int ticks;

        Step(FastPlayer at, int passed, int next, int ticks) {
            this.at = at;
            this.passed = passed;
            this.next = next;
            this.ticks = ticks;
        }
    }

    int stuck() {
        return stuck;
    }

    long work() {
        return work;
    }

    String note() {
        return note.toString();
    }
}

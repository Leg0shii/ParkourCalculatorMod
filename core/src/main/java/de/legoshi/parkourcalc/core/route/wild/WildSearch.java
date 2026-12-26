package de.legoshi.parkourcalc.core.route.wild;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalArea;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

public final class WildSearch {

    public interface Route {
        double left(FastPlayer p);

        void takes(WildArrival next, boolean ends);
    }

    private static final double SIDE = 5.0;
    private static final double BELOW = 12.0;
    private static final double ABOVE = 6.0;
    private static final double PACE = 0.36;
    private static final double FIRST = 1.0;
    private static final double TRIED = 2.0;
    private static final double CROWD = 0.5;
    private static final double UNSEEN = 1.5;
    private static final double OFF = 20.0;
    private static final double VISITED = 0.3;
    private static final int LANES = 2;
    private static final int MOST_OPEN = 60000;

    private static final class Turn {
        private final WildArrival at;
        private final double worth;

        private Turn(WildArrival at, double worth) {
            this.at = at;
            this.worth = worth;
        }
    }

    static final class Pick {
        final WildTops.Top top;
        final WildTops.Miss miss;
        final int[] keys;
        final float[] yaws;
        final double off;

        private Pick(WildTops.Top top, WildTops.Miss miss) {
            this.top = top;
            this.miss = miss;
            this.keys = miss.keys;
            this.yaws = miss.yaws;
            this.off = miss.off;
        }
    }

    private final Map<Long, WildPlace> places = new ConcurrentHashMap<Long, WildPlace>();
    private final List<PriorityQueue<Turn>> open = new ArrayList<PriorityQueue<Turn>>();
    private final FastWorld[] worlds;
    private final Route route;
    private final IntSupplier best;
    private final BooleanSupplier over;
    private final GoalReach ends;
    private final double[] low;
    private final double[] high;
    final AABB goal;
    final WildTops tops;
    private volatile Map<WildPlace, Integer> passed = Collections.emptyMap();
    private WildWay whole = new WildWay();
    private int picks;

    public WildSearch(FastWorld[] worlds, FastPlayer origin, RouteGoal goal, Route route, IntSupplier best, BooleanSupplier over) {
        this.worlds = worlds;
        this.route = route;
        this.best = best;
        this.over = over;
        this.ends = GoalReach.of(goal);
        this.goal = GoalArea.closed(goal.region(), origin);
        this.low = new double[]{Math.min(origin.posX, this.goal.min.x) - SIDE, Math.min(origin.posY, this.goal.min.y) - BELOW, Math.min(origin.posZ, this.goal.min.z) - SIDE};
        this.high = new double[]{Math.max(origin.posX, this.goal.max.x) + SIDE, Math.max(origin.posY, this.goal.max.y) + ABOVE, Math.max(origin.posZ, this.goal.max.z) + SIDE};
        FastWorld[] seen = worlds.length == 1 ? worlds : new FastWorld[]{worlds[0], worlds[worlds.length - 1]};
        this.tops = new WildTops(seen, this.goal, floor(low), floor(high));
        for (int i = 0; i < LANES; i++) {
            open.add(new PriorityQueue<Turn>(Comparator.comparingDouble((Turn turn) -> turn.worth)));
        }
    }

    private static int[] floor(double[] at) {
        return new int[]{(int) Math.floor(at[0]), (int) Math.floor(at[1]), (int) Math.floor(at[2])};
    }

    FastWorld world(int tick) {
        return worlds[Math.min(tick, worlds.length - 1)];
    }

    boolean still() {
        return worlds.length == 1;
    }

    boolean over() {
        return over.getAsBoolean();
    }

    boolean ends(FastPlayer p) {
        return ends.reached(p);
    }

    boolean leaves(FastPlayer p, int tick) {
        return tick + left(p) >= best.getAsInt() || p.posX < low[0] || p.posX > high[0] || p.posY < low[1] || p.posY > high[1] || p.posZ < low[2] || p.posZ > high[2];
    }

    private double left(FastPlayer p) {
        return left(p.posX, p.posX, p.posZ, p.posZ);
    }

    private double left(double x0, double x1, double z0, double z1) {
        return Math.max(0.0, Far.of(Math.max(0.0, Math.max(goal.min.x - x1, x0 - goal.max.x)), Math.max(0.0, Math.max(goal.min.z - z1, z0 - goal.max.z))) / PACE - FIRST);
    }

    public WildArrival starts(WildArrival before, FastPlayer player, int tick, int[] keys, float[] yaws, Object known, double left) {
        WildArrival next = new WildArrival(before, player, tick, keys, yaws, known, left);
        synchronized (this) {
            puts(next, places.computeIfAbsent(WildPlace.of(player), k -> new WildPlace()));
        }
        return next;
    }

    public WildArrival joins(WildArrival before, FastPlayer player, int[] keys, float[] yaws) {
        return new WildArrival(before, player, before.tick + keys.length, keys, yaws, null, 0.0);
    }

    public synchronized void ends(WildArrival last) {
        Map<WildPlace, Integer> out = new HashMap<WildPlace, Integer>();
        List<WildArrival> all = back(last, last.tick);
        WildWay way = new WildWay();
        for (WildArrival at : last.tick > WildWay.MOST ? Collections.<WildArrival>emptyList() : all) {
            way.adds(at.keys, at.yaws, at.keys.length);
            if (at.place != null && at != last) {
                out.put(at.place, at.tick);
            }
        }
        whole = way;
        passed = out;
    }

    synchronized boolean onward(WildArrival from, WildWay way) {
        Integer at = passed.get(from.place);
        if (at == null || way.size + whole.size - at > WildWay.MOST) {
            return false;
        }
        for (int i = at; i < whole.size; i++) {
            way.put(way.size++, whole.keys[i], whole.yaws[i]);
        }
        return true;
    }

    int most() {
        return best.getAsInt();
    }

    static List<WildArrival> back(WildArrival last, int most) {
        List<WildArrival> out = new ArrayList<WildArrival>();
        int ticks = 0;
        for (WildArrival at = last; at.before != null && ticks + at.keys.length <= most; at = at.before) {
            ticks += at.keys.length;
            out.add(at);
        }
        Collections.reverse(out);
        return out;
    }

    void lands(WildArrival from, FastPlayer p, int tick, WildWay way, int size) {
        boolean ending = ends(p);
        long id = WildPlace.of(p);
        WildPlace place = places.get(id);
        if (tick >= best.getAsInt() || !ending && place != null && !place.wants(p, tick)) {
            return;
        }
        WildArrival next = new WildArrival(from, p.copy(), tick, way.keys(size), way.yaws(size), null, route.left(p));
        if (!ending) {
            synchronized (this) {
                place = places.computeIfAbsent(id, k -> new WildPlace());
                if (!place.wants(p, tick)) {
                    return;
                }
                puts(next, place);
                if (p.onGround) {
                    tops.reached(p);
                }
            }
        } else {
            ends(next);
        }
        route.takes(next, ending);
    }

    private void puts(WildArrival next, WildPlace place) {
        place.put(next);
        for (int lane = 0; lane < LANES; lane++) {
            open.get(lane).add(new Turn(next, worth(next, lane)));
            if (open.get(lane).size() > MOST_OPEN) {
                List<Turn> all = new ArrayList<Turn>(open.get(lane));
                all.removeIf(turn -> turn.at.dropped);
                all.sort(Comparator.comparingDouble((Turn turn) -> turn.worth));
                open.get(lane).clear();
                open.get(lane).addAll(all.subList(0, Math.min(all.size(), MOST_OPEN / 2)));
            }
        }
    }

    private double worth(WildArrival at, int lane) {
        double least = left(at.player);
        double left = lane == 0 ? least : at.left < 0.0 ? UNSEEN * least : Math.max(least, at.left);
        return at.tick + left + TRIED * at.tries + CROWD * at.place.tries;
    }

    synchronized WildArrival next() {
        int lane = picks++ % LANES;
        PriorityQueue<Turn> turns = open.get(lane);
        while (!turns.isEmpty()) {
            Turn turn = turns.poll();
            WildArrival at = turn.at;
            if (at.dropped || at.tick + left(at.player) >= best.getAsInt()) {
                continue;
            }
            double worth = worth(at, lane);
            if (worth > turn.worth) {
                turns.add(new Turn(at, worth));
                continue;
            }
            at.tries++;
            at.place.tries++;
            turns.add(new Turn(at, worth(at, lane)));
            return at;
        }
        return null;
    }

    synchronized void misses(WildTops.Top top, WildArrival from, WildWay way, int size, double off) {
        List<WildArrival> all = back(from, WildWay.LONGEST - Math.min(WildWay.LONGEST, size));
        WildArrival at = all.isEmpty() ? from : all.get(0).before;
        WildWay whole = new WildWay();
        all.forEach(one -> whole.adds(one.keys, one.yaws, one.keys.length));
        whole.adds(way.keys, way.yaws, size);
        tops.misses(top, new WildTops.Miss(at, whole.keys(whole.size), whole.yaws(whole.size), off));
    }

    synchronized Pick miss() {
        Pick out = null;
        double least = Double.POSITIVE_INFINITY;
        for (WildTops.Top top : tops.open) {
            double left = top.misses.isEmpty() ? 0.0 : left(top.rect[0], top.rect[1], top.rect[2], top.rect[3]);
            for (WildTops.Miss miss : top.misses) {
                double ends = miss.from.tick + miss.keys.length + left;
                double worth = ends + OFF * miss.off + miss.tries + VISITED * top.visits;
                if (worth < least && ends < best.getAsInt()) {
                    least = worth;
                    out = new Pick(top, miss);
                }
            }
        }
        if (out != null) {
            out.miss.tries++;
            out.top.visits++;
        }
        return out;
    }

    synchronized void closer(Pick pick, WildWay way, double off, boolean lands) {
        if (lands) {
            pick.top.visits = 0;
        }
        if (off >= pick.miss.off) {
            return;
        }
        pick.miss.keys = way.keys(way.size);
        pick.miss.yaws = way.yaws(way.size);
        pick.miss.off = off;
        pick.miss.tries = Math.max(0, pick.miss.tries - 3);
    }
}

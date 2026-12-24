package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class RouteTailMend {

    interface Mended {
        void sooner(RouteChainMap.Node node, FastPlayer player, int[] keys, float[] yaws);
    }

    interface Shortens {
        boolean add(int[] keys, float[] yaws);

        boolean slice();

        boolean working();

        void reached(FastPlayer player, int[] keys, float[] yaws, double left);
    }

    private static final long SLICE_NANOS = 200_000_000L;
    private static final long LATE_NANOS = Long.getLong("pkc.route.chainMendMs", 7_000L) * 1_000_000L;
    private static final long AHEAD_NANOS = Long.getLong("pkc.route.chainAheadMs", 3_000L) * 1_000_000L;
    static final int TURN = 8;
    private static final int ORDERS_AHEAD = Integer.getInteger("pkc.route.chainOrdersAhead", 15);
    private static final long ORDERS_NANOS = Long.getLong("pkc.route.chainOrdersMs", 300L) * 1_000_000L;
    private static final boolean PASSES = !"false".equals(System.getProperty("pkc.route.chainPasses"));
    private static final double SHARE = Double.parseDouble(System.getProperty("pkc.route.chainMendShare", "0.5"));
    private static final int NEARLY = Integer.getInteger("pkc.route.chainMendNearly", 10);
    private static final double REST = 0.25;
    private static final boolean IN_TIME = !"false".equals(System.getProperty("pkc.route.chainPassesInTime"));
    private static final double MOST_LATE = 0.15;
    private static final boolean AHEAD = !"false".equals(System.getProperty("pkc.route.chainMendsAhead"));
    private static final int LEAST_AHEAD = 30;
    private static final long HOLD_NANOS = Long.getLong("pkc.route.chainMendHoldMs", 2_000L) * 1_000_000L;
    private static final boolean WIDENS = !"false".equals(System.getProperty("pkc.route.chainMendWidens"));
    private static final boolean NARROW = !"false".equals(System.getProperty("pkc.route.chainMendsNarrow"));
    private static final double BESIDE = 1.5;
    private static final boolean PAIRS = !"false".equals(System.getProperty("pkc.route.chainMendPairs"));

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteChainMap map;
    private final int threads;
    private final BooleanSupplier over;
    private final BooleanSupplier full;
    private final Mended mended;
    private final Map<RouteChainMap.Node, Integer> tired = new HashMap<RouteChainMap.Node, Integer>();
    private RouteChainMap.Node node;
    private RouteChainMap.Node lateAt;
    private double lateBy;
    private int[] lateKeys;
    private float[] lateYaws;
    private Shortens seams;
    private boolean orders;
    private int ticks;
    private double latest;
    private int running;
    private long spent;
    private long gained;
    private volatile long until;
    private String rests = "";
    private RouteChainMap.Node missed;
    private double missedBy;
    private RouteTailMend second;
    private final Deque<RouteTailMend> picked = new ArrayDeque<RouteTailMend>();
    private int turn;

    RouteTailMend(FastWorld world, FastWorld[] timeline, FastPlayer origin, RouteChainMap map, int threads, BooleanSupplier over, BooleanSupplier full, Mended mended) {
        this.world = world;
        this.timeline = timeline;
        this.origin = origin;
        this.map = map;
        this.threads = threads;
        this.over = over;
        this.full = full;
        this.mended = mended;
    }

    RouteTailMend paired() {
        second = PAIRS ? new RouteTailMend(world, timeline, origin, map, threads, over, full, mended) : null;
        return this;
    }

    synchronized boolean late(RouteChainMap.Node at, double by, int[] keys, float[] yaws) {
        return late(at, by, keys, yaws, MOST_LATE);
    }

    synchronized boolean late(RouteChainMap.Node at, double by, int[] keys, float[] yaws, double most) {
        boolean beside = second != null && at != node && (second.at(at) || node != null && ticks > latest && at.left < node.left);
        return beside ? second.lateHere(at, by, keys, yaws, most) : lateHere(at, by, keys, yaws, most);
    }

    private synchronized boolean at(RouteChainMap.Node other) {
        return node == other;
    }

    private synchronized boolean lateHere(RouteChainMap.Node at, double by, int[] keys, float[] yaws, double most) {
        boolean further = lateAt == null || at.left < lateAt.left || at == lateAt && keys.length < lateKeys.length;
        if (further && keys.length > by && keys.length - by <= most * keys.length) {
            lateAt = at;
            lateBy = by;
            lateKeys = keys;
            lateYaws = yaws;
        }
        if (keys.length <= by || keys.length - by > most * keys.length || keys.length >= tired.getOrDefault(at, Integer.MAX_VALUE)) {
            return false;
        }
        if (at == node) {
            latest = Math.min(latest, by);
            if (keys.length < ticks) {
                ticks = keys.length;
                seams.add(keys, yaws);
            }
            return false;
        }
        if (node != null && ticks > latest && at.left >= node.left) {
            return false;
        }
        return !holds() && begins(at, by, keys, yaws);
    }

    private boolean holds() {
        return node == null && missed != null || HOLD_NANOS > 0L && node != null && System.nanoTime() - gained < HOLD_NANOS;
    }

    synchronized boolean moves() {
        if (second != null && second.moves()) {
            return true;
        }
        boolean waits = (second == null || !second.at(lateAt)) && HOLD_NANOS > 0L && node != null && lateAt != null && lateAt != node && lateAt.left < node.left && lateKeys.length > lateBy;
        return waits && !holds() && lateKeys.length < tired.getOrDefault(lateAt, Integer.MAX_VALUE) && begins(lateAt, lateBy, lateKeys, lateYaws);
    }

    synchronized RouteChainMap.Node misses() {
        RouteChainMap.Node out = node == null ? missed : null;
        missed = null;
        if (out == null && second != null) {
            out = second.misses();
            missedBy = out == null ? missedBy : second.missedBy();
        }
        return out;
    }

    synchronized double missedBy() {
        return missedBy;
    }

    synchronized boolean ahead(RouteChainMap.Node at, double by, int[] keys, float[] yaws) {
        boolean further = AHEAD && (!orders || keys.length >= by - ORDERS_AHEAD) && keys.length >= LEAST_AHEAD && (node == null || at.left < node.left) && keys.length < tired.getOrDefault(at, Integer.MAX_VALUE);
        return further && !holds() && (second == null || !second.at(at)) && begins(at, by, keys, yaws);
    }

    synchronized boolean freshens() {
        if (node != null || lateAt == null || lateKeys.length <= lateBy || second != null && second.at(lateAt)) {
            return second != null && second.freshens();
        }
        tired.remove(lateAt);
        return begins(lateAt, lateBy, lateKeys, lateYaws);
    }

    private boolean begins(RouteChainMap.Node at, double by, int[] keys, float[] yaws) {
        if (!at.stands()) {
            return false;
        }
        RouteChainSeams.Config config = new RouteChainSeams.Config();
        config.plain = map.plain;
        config.threads = threads;
        config.cancelled = () -> over.getAsBoolean() || node != at || System.nanoTime() > until;
        config.full = full;
        config.onRoute = (k, y) -> sooner(at, k, y);
        RouteChainMap.Node had = node;
        rests += node == null ? "" : ", left " + map.name(node) + " at " + ticks + " for " + Math.round(latest);
        int hadTicks = ticks;
        double hadLatest = latest;
        long hadSpent = spent;
        long hadUntil = until;
        Shortens next = seams(NARROW ? asFar(at) : map.whole(at), config);
        node = at;
        ticks = keys.length;
        latest = by;
        spent = 0L;
        gained = System.nanoTime();
        renew();
        boolean plays = next.add(keys, yaws);
        if (!plays && NARROW && WIDENS) {
            next = seams(map.whole(at), config);
            plays = next.add(keys, yaws);
        }
        if (!plays) {
            tired.put(at, WIDENS ? keys.length : 0);
            node = had;
            ticks = hadTicks;
            latest = hadLatest;
            spent = hadSpent;
            until = hadUntil;
            return false;
        }
        seams = next;
        return true;
    }

    RouteTailMend orders(boolean orders) {
        this.orders = orders;
        if (second != null) {
            second.orders(orders);
        }
        return this;
    }

    private Shortens seams(AABB goal, RouteChainSeams.Config config) {
        RouteChainSeams out = new RouteChainSeams(world, timeline, origin, new RouteChain.Landing(goal), config);
        out.map(map.map, map.fallen, map);
        Shortens steps = new Shortens() {
            @Override
            public boolean add(int[] keys, float[] yaws) {
                return out.add(keys, yaws);
            }

            @Override
            public boolean slice() {
                return out.slice();
            }

            @Override
            public boolean working() {
                return out.working();
            }

            @Override
            public void reached(FastPlayer player, int[] keys, float[] yaws, double left) {
                out.reached(player, keys, yaws, left);
            }
        };
        if (orders) {
            return new RouteTailOrders(tick -> timeline == null ? world : timeline[Math.min(tick, timeline.length - 1)], origin, map, new RouteChain.Landing(goal), config.cancelled, (k, y) -> config.onRoute.accept(k, y), steps);
        }
        return steps;
    }

    private AABB asFar(RouteChainMap.Node at) {
        AABB out = map.place(at);
        for (RouteChainMap.Node other : map.nodes) {
            if (other != at && other.stands() && other.cells != null && other.surface == at.surface && other.left <= at.left && Far.of(other.x - at.x, other.z - at.z) < BESIDE) {
                AABB top = map.place(other);
                out = new AABB(new Vec3dCore(Math.min(out.min.x, top.min.x), out.min.y, Math.min(out.min.z, top.min.z)), new Vec3dCore(Math.max(out.max.x, top.max.x), out.max.y, Math.max(out.max.z, top.max.z)));
            }
        }
        return out;
    }

    synchronized void reached(RouteChain.Stop stop, boolean timely) {
        if (second != null) {
            second.reached(stop, timely);
        }
        if (PASSES && (timely || !IN_TIME) && node != null && ticks > latest && stop.node != node && stop.node.bare < node.bare && through(stop)) {
            tired.put(node, 0);
            rests += ", passed " + map.name(node) + " after " + spent / 1_000_000L + " ms";
            leave();
        }
        if (node != null && stop.tick > 0 && stop.node != node && stop.node.left > node.left) {
            seams.reached(stop.player, RouteChain.keys(stop), RouteChain.yaws(stop), stop.node.left - node.left);
        }
    }

    private boolean through(RouteChain.Stop stop) {
        for (RouteChain.Stop at = stop.before; at != null; at = at.before) {
            if (at.node == node) {
                return true;
            }
        }
        return false;
    }

    synchronized boolean asks() {
        boolean asks = node != null && !full.getAsBoolean() && running() < Math.max(1, (ticks > latest ? SHARE : REST) * threads);
        return asks || second != null && running() < Math.max(1, SHARE * threads) && second.asks();
    }

    private synchronized int running() {
        return running + (second == null ? 0 : second.running());
    }

    private void renew() {
        until = System.nanoTime() + (ticks > latest ? LATE_NANOS : orders ? ORDERS_NANOS : AHEAD_NANOS);
    }

    private void leave() {
        node = null;
        seams = null;
    }

    synchronized void begins() {
        boolean other = second != null && !second.at(null) && (node == null || ticks <= latest || ++turn % 2 == 0);
        if (other) {
            second.begins();
        } else {
            running++;
        }
        picked.add(other ? second : this);
    }

    void slice() {
        RouteTailMend next;
        synchronized (this) {
            next = picked.poll();
        }
        if (next == null || next == this) {
            sliceHere();
        } else {
            next.slice();
        }
    }

    private void sliceHere() {
        Shortens now;
        synchronized (this) {
            now = node == null ? null : seams;
        }
        long began = System.nanoTime();
        boolean more = now != null;
        while (more && !over.getAsBoolean() && System.nanoTime() - began < SLICE_NANOS) {
            more = now.slice();
        }
        synchronized (this) {
            running--;
            spent += System.nanoTime() - began;
            if (now == seams && node != null && (System.nanoTime() > until || !more && running == 0 && !now.working())) {
                tired.put(node, ticks);
                missed = ticks > latest ? node : null;
                missedBy = ticks - latest;
                rests += String.format(java.util.Locale.ROOT, ", rested %s at %d for %.0f after %.1f s", map.name(node), ticks, latest, spent / 1.0e9);
                leave();
            }
        }
    }

    private void sooner(RouteChainMap.Node at, int[] keys, float[] yaws) {
        synchronized (this) {
            if (at != node || keys.length >= ticks) {
                return;
            }
            rests += " " + ticks + ">" + keys.length;
            ticks = keys.length;
            spent = 0L;
            gained = System.nanoTime();
            renew();
            if (at == lateAt && ticks < lateKeys.length) {
                lateKeys = keys;
                lateYaws = yaws;
            }
            if (ticks > latest + NEARLY) {
                return;
            }
        }
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(world);
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.world(timeline == null ? world : timeline[Math.min(t, timeline.length - 1)]);
            movement.tick(p, keys[t]);
        }
        mended.sooner(at, p, keys, yaws);
    }

    synchronized String state() {
        return (second == null || second.at(null) && !over.getAsBoolean() ? "" : "beside " + second.state() + ", ") + (node == null ? "no mending" + rests : "mending " + map.name(node) + " " + ticks + " for " + Math.round(latest) + ", " + spent / 1_000_000L + " ms" + (over.getAsBoolean() ? rests : ""));
    }
}

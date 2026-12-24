package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class RouteChainWater {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.chainWater"));

    private static final int THREADS_PER_KICK = 4;
    private static final double SHARE = 0.125;
    private static final int RUN_UP = 30;
    private static final int FARTHEST = 90;
    private static final int FLIGHTS = 3000;
    private static final int LATER = 10;
    private static final int MOST_ARRIVALS = 120;
    private static final int MOST_FAILURES = 60;
    private static final long KICK_WORK = 2_500_000L;
    private static final double[] SWAYS = {0.5, 1.5, 4.0, 10.0, 20.0};
    private static final int ROUNDS = 5;
    private static final double APART = 3.0;
    private static final double SPEED_APART = 5.0;
    private static final double FARTHEST_APART = 2.0;
    private static final int MORE = 3;
    private static final int MOST_JOINS = 6;
    private static final double EXIT = 10.0;
    private static final int MOST_OWN = 12;
    private static final double SAME = 1.0e-3;
    private static final double PHASE = 2.318;
    private static final double PLACE = 0.12;
    private static final double SPEED = 0.02;

    interface Shorter {
        void at(int[] keys, float[] yaws);
    }

    private final RouteChain chain;
    private final RouteChainMap map;
    private final RouteGoal goal;
    private final FastPlayer origin;
    private final int threads;
    private final BooleanSupplier over;
    private final Shorter shorter;
    private final List<Hop> hops = new ArrayList<Hop>();
    private final StringBuilder note = new StringBuilder();
    private final long began = System.nanoTime();
    private int[] keys;
    private float[] yaws;
    private FastPlayer[] states;
    private int running;
    private long routed;
    private long spent;

    RouteChainWater(RouteChain chain, RouteChainMap map, RouteGoal goal, FastPlayer origin, int threads, BooleanSupplier over, Shorter shorter) {
        this.chain = chain;
        this.map = map;
        this.goal = goal;
        this.origin = origin.copy();
        this.threads = threads;
        this.over = over;
        this.shorter = shorter;
    }

    private static final class Arrival {
        final FastPlayer player;
        final int[] keys;
        final float[] yaws;
        final double hoped;
        Arrival then;

        Arrival(FastPlayer player, int[] keys, float[] yaws, double hoped) {
            this.player = player;
            this.keys = keys;
            this.yaws = yaws;
            this.hoped = hoped;
        }
    }

    private static final class Hop {
        final int surface;
        final int before;
        final int from;
        final int to;
        final RouteGoal there;
        FastPlayer start;
        FastPlayer end;
        final Set<List<Long>> tried = new HashSet<List<Long>>();
        final List<Arrival> waiting = new ArrayList<Arrival>();
        final List<FastPlayer> swum = new ArrayList<FastPlayer>();
        int flown;
        int own;
        int turn;
        boolean arriving;
        int failures;
        boolean closed;

        Hop(int surface, int before, int from, int to, RouteGoal there) {
            this.surface = surface;
            this.before = before;
            this.from = from;
            this.to = to;
            this.there = there;
        }
    }

    synchronized void route(int[] newKeys, float[] newYaws) {
        if (keys != null && newKeys.length >= keys.length) {
            return;
        }
        routed = keys == null ? System.nanoTime() : routed;
        FastPlayer[] all = new FastPlayer[newKeys.length + 1];
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(chain.worldAt(0));
        all[0] = p.copy();
        for (int t = 0; t < newKeys.length; t++) {
            step(movement, p, t, newKeys[t], newYaws[t]);
            all[t + 1] = p.copy();
        }
        keys = newKeys.clone();
        yaws = newYaws.clone();
        states = all;
        List<Hop> known = new ArrayList<Hop>(hops);
        hops.clear();
        for (int t = 1; t < all.length; t++) {
            if (!all[t].inWater) {
                continue;
            }
            int end = t;
            while (end < all.length - 1 && !(all[end].onGround && !all[end].inWater)) {
                end++;
            }
            int last = landing(t);
            add(hop(t, last, end), known);
            add(hop(t, landing(last), end), known);
            t = end;
        }
    }

    private void add(Hop hop, List<Hop> known) {
        for (Hop other : known) {
            if (hop != null && other.surface == hop.surface && other.to - other.from <= hop.to - hop.from && other.there.region().min.equals(hop.there.region().min)) {
                hop.tried.addAll(other.tried);
                hop.swum.addAll(other.swum);
                hop.failures = other.failures;
                hop.own = other.to - other.from == hop.to - hop.from && same(other.start, hop.start) && same(other.end, hop.end) ? other.own : 0;
                hop.closed = other.closed;
            }
        }
        if (hop != null) {
            hops.add(hop);
        }
    }

    private Hop hop(int wet, int from, int end) {
        if (from < 0 || wet - from > RUN_UP || end - from > FARTHEST || !states[end].onGround) {
            return null;
        }
        int surface = map.map.surfaceUnder(states[from]);
        RouteChainMap.Node to = map.on(map.map.surfaceUnder(states[end]), states[end].posX, states[end].posZ);
        if (surface < 0 || end < keys.length && to == null) {
            return null;
        }
        RouteChainMap.Node on = map.on(surface, states[from].posX, states[from].posZ);
        RouteGoal there = end == keys.length ? goal : on == null ? new RouteChain.Landing(map.whole(to)) : chain.springy(on, to);
        Hop hop = new Hop(surface, Math.max(0, landing(from)), from, end, there);
        hop.start = states[from].copy();
        hop.end = states[end].copy();
        return hop;
    }

    private static boolean same(FastPlayer a, FastPlayer b) {
        return Math.abs(a.posX - b.posX) + Math.abs(a.posZ - b.posZ) + Math.abs(a.motionX - b.motionX) + Math.abs(a.motionZ - b.motionZ) < SAME;
    }

    private int landing(int before) {
        for (int t = before - 1; t > 0; t--) {
            if (states[t].onGround && !states[t - 1].onGround && !states[t].inWater) {
                return t;
            }
        }
        return -1;
    }

    private void step(Movement189 movement, FastPlayer p, int tick, int key, float yaw) {
        p.yaw = yaw;
        movement.world(chain.worldAt(tick));
        movement.tick(p, key);
    }

    boolean slice() {
        Hop hop;
        Arrival arrival;
        int[] rows;
        float[] turns;
        FastPlayer[] way;
        synchronized (this) {
            hop = keys == null || running >= Math.max(1, threads / THREADS_PER_KICK) || threads < 2 ? null : next(spent > SHARE * threads * (System.nanoTime() - routed));
            if (hop == null) {
                return false;
            }
            arrival = hop.flown > 0 && hop.own <= MOST_OWN && hop.turn++ % 2 == 0 ? own(hop) : hop.waiting.isEmpty() ? null : first(hop);
            if (arrival != null) {
                hop.waiting.remove(arrival);
                hop.tried.add(key(arrival.player, arrival.keys.length - hop.from));
                hop.swum.add(arrival.player);
            }
            hop.arriving = arrival == null;
            rows = keys;
            turns = yaws;
            way = states;
            running++;
        }
        List<Arrival> found = null;
        long t0 = System.nanoTime();
        try {
            if (arrival == null) {
                found = arrive(hop, rows, turns, way);
            } else {
                swim(hop, arrival, rows, turns, way);
            }
        } finally {
            synchronized (this) {
                running--;
                spent += System.nanoTime() - t0;
                hop.arriving = false;
                if (found != null) {
                    hop.waiting.addAll(found);
                    hop.flown++;
                    hop.closed |= found.isEmpty() && hop.flown > ROUNDS;
                }
            }
        }
        return true;
    }

    private Arrival own(Hop hop) {
        if (!hop.waiting.isEmpty() && hop.waiting.get(0).then != null) {
            return hop.waiting.get(0);
        }
        return new Arrival(states[hop.from].copy(), Arrays.copyOf(keys, hop.from), Arrays.copyOf(yaws, hop.from), 0.0);
    }

    private static Arrival first(Hop hop) {
        Arrival best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Arrival arrival : hop.waiting) {
            double away = FARTHEST_APART;
            for (FastPlayer p : hop.swum) {
                FastPlayer q = arrival.player;
                away = Math.min(away, Far.of(p.posX - q.posX, p.posZ - q.posZ) + SPEED_APART * Far.of(p.motionX - q.motionX, p.motionZ - q.motionZ));
            }
            double value = arrival.hoped - APART * away;
            if (value < least) {
                least = value;
                best = arrival;
            }
        }
        return best;
    }

    private Hop next(boolean fresh) {
        Hop best = null;
        for (Hop hop : hops) {
            if ((!fresh || hop.own == 0) && (!hop.closed || hop.own <= MOST_OWN) && !hop.arriving && hop.tried.size() < MOST_ARRIVALS && hop.failures < MOST_FAILURES && (best == null || hop.tried.size() < best.tried.size())) {
                best = hop;
            }
        }
        return best;
    }

    private static List<Long> key(FastPlayer p, int late) {
        return Arrays.asList((long) late, Math.round(p.posX / PLACE), Math.round(p.posZ / PLACE), Math.round(p.motionX / SPEED), Math.round(p.motionZ / SPEED));
    }

    private List<Arrival> arrive(Hop hop, int[] keys, float[] yaws, FastPlayer[] states) {
        RouteChainKick kick = kick(states[hop.from], hop.from, hop.there);
        List<Arrival> found = new ArrayList<Arrival>();
        if (kick == null) {
            hop.closed = true;
            return found;
        }
        Random random = new Random(hop.flown);
        Set<List<Long>> seen = new HashSet<List<Long>>();
        Movement189 movement = Movement189.on(chain.worldAt(0));
        FastPlayer p = new FastPlayer();
        float[] turned = new float[hop.from + LATER];
        int[] held = Arrays.copyOf(keys, hop.from + LATER);
        for (int i = 0; i < FLIGHTS && !over.getAsBoolean(); i++) {
            p.copyFrom(states[hop.before]);
            double sway = SWAYS[i % SWAYS.length];
            double turn = i == 0 ? 0.0 : sway * random.nextGaussian();
            double bend = i == 0 ? 0.0 : sway * random.nextGaussian() / 4.0;
            int late = i % 4 == 0 && i > 0 ? 1 + random.nextInt(2) : 0;
            double shake = i % 3 == 1 ? sway / 2.0 : 0.0;
            boolean stands = false;
            boolean left = false;
            for (int t = hop.before; t < Math.min(hop.from + LATER, keys.length); t++) {
                int row = Math.min(Math.max(t - late, hop.before), keys.length - 1);
                held[t] = t - late < hop.before ? keys[row] & ~FastMovement.JUMP : keys[row];
                turned[t] = (float) (yaws[row] + turn + bend * (t - hop.before) + shake * random.nextGaussian());
                boolean air = !p.onGround;
                step(movement, p, t, held[t], turned[t]);
                stands = p.onGround && (stands || air && t + 1 >= hop.from - LATER && Math.abs(p.posY - states[hop.from].posY) < 1.0e-6 && map.map.surfaceUnder(p) == hop.surface);
                if (left && !stands) {
                    break;
                }
                left = stands;
                if (stands && seen.add(key(p, t + 1 - hop.from))) {
                    int[] k = Arrays.copyOf(keys, t + 1);
                    float[] y = Arrays.copyOf(yaws, t + 1);
                    System.arraycopy(held, hop.before, k, hop.before, t + 1 - hop.before);
                    System.arraycopy(turned, hop.before, y, hop.before, t + 1 - hop.before);
                    found.add(new Arrival(p.copy(), k, y, t + 1 + kick.hoped(p)));
                }
            }
        }
        int landed = found.size();
        synchronized (this) {
            found.removeIf(arrival -> hop.tried.contains(key(arrival.player, arrival.keys.length - hop.from)));
        }
        found.removeIf(arrival -> arrival.hoped >= RouteChainKick.NEVER);
        found.sort((a, b) -> Double.compare(a.hoped, b.hoped));
        note(String.format(Locale.ROOT, "hop %d to %d, %d of %d arrivals", hop.from, hop.to, found.size(), landed));
        return found;
    }

    private RouteChainKick kick(FastPlayer p, int tick, RouteGoal there) {
        FastWorld[] later = chain.later(tick);
        RouteChainKick kick = new RouteChainKick(later == null ? new FastWorld[]{chain.worldAt(tick)} : later, p, there, RouteChainSwim.KEPT, RouteChainSwim.TURNS, chain.kicksKnown());
        kick.quick = true;
        kick.crew = chain.crew();
        return kick.possible() ? kick : null;
    }

    private void swim(Hop hop, Arrival arrival, int[] rows, float[] turns, FastPlayer[] way) {
        int at = arrival.keys.length;
        RouteChainKick kick = hop.to - at < 1 ? null : kick(arrival.player, at, hop.there);
        if (kick == null) {
            return;
        }
        int most = hop.to - at + 1;
        if (arrival.then != null) {
            most = arrival.then.keys.length - 1;
            kick.quick = false;
            kick.along(replayed(arrival, at), arrival.then.keys, arrival.then.yaws);
        } else if (at == hop.from && Arrays.equals(arrival.keys, Arrays.copyOf(rows, at)) && Arrays.equals(arrival.yaws, Arrays.copyOf(turns, at))) {
            kick.along(Arrays.copyOfRange(way, at, hop.to), Arrays.copyOfRange(rows, at, hop.to), Arrays.copyOfRange(turns, at, hop.to));
            synchronized (this) {
                kick.phase = PHASE * hop.own++;
            }
        } else {
            kick.along(Arrays.copyOfRange(way, at, hop.to), null, null);
            kick.loose = true;
        }
        kick.more = MORE;
        long t0 = System.nanoTime();
        List<Arrival> ends = new ArrayList<Arrival>();
        int ticks = kick.search(most, () -> over.getAsBoolean() || kick.work() > KICK_WORK, (player, k, y) -> ends.add(new Arrival(player.copy(), k, y, 0.0)));
        int best = Integer.MAX_VALUE;
        ends.sort((a, b) -> Double.compare(a.keys.length - EXIT * speed(a), b.keys.length - EXIT * speed(b)));
        int joins = 0;
        for (Arrival end : ends) {
            int[] k = joined(arrival.keys, end.keys);
            float[] y = joined(arrival.yaws, end.yaws);
            if (hop.to == rows.length) {
                best = Math.min(best, k.length);
                shorter.at(k, y);
                continue;
            }
            chain.ashore(end.player, k, y);
            if (joins++ >= MOST_JOINS) {
                continue;
            }
            RowsJoin.Result back = RowsJoin.join(chain::worldAt, way, rows, turns, end.player, k.length, hop.to, rows.length);
            if (back.keys != null) {
                best = Math.min(best, k.length + back.keys.length);
                shorter.at(joined(k, back.keys), joined(y, back.yaws));
            }
        }
        Arrival least = null;
        for (Arrival end : ends) {
            least = end.keys.length == ticks && (least == null || speed(end) > speed(least)) ? end : least;
        }
        Arrival again = least == null || at + ticks >= hop.to ? null : new Arrival(arrival.player, arrival.keys, arrival.yaws, 0.0);
        if (again != null) {
            again.then = least;
        }
        synchronized (this) {
            if (again != null) {
                hop.waiting.add(0, again);
            }
            hop.failures = ticks < 0 ? hop.failures + 1 : 0;
        }
        note(String.format(Locale.ROOT, "from (%.2f %.2f) v %.3f %.3f at %d hoped %.1f: %s, old %d, route %s, %.1fM %.1f s", arrival.player.posX, arrival.player.posZ, arrival.player.motionX, arrival.player.motionZ, at, arrival.hoped,
                ticks < 0 ? "none" : "" + (at + ticks), hop.to, best == Integer.MAX_VALUE ? "none" : "" + best, kick.work() / 1.0e6, (System.nanoTime() - t0) / 1.0e9));
    }

    private static double speed(Arrival end) {
        return Far.of(end.player.motionX, end.player.motionZ);
    }

    private FastPlayer[] replayed(Arrival arrival, int at) {
        FastPlayer[] all = new FastPlayer[arrival.then.keys.length];
        FastPlayer p = arrival.player.copy();
        Movement189 movement = Movement189.on(chain.worldAt(at));
        for (int t = 0; t < all.length; t++) {
            all[t] = p.copy();
            step(movement, p, at + t, arrival.then.keys[t], arrival.then.yaws[t]);
        }
        return all;
    }

    private static int[] joined(int[] a, int[] b) {
        int[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static float[] joined(float[] a, float[] b) {
        float[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private synchronized void note(String text) {
        note.append(String.format(Locale.ROOT, "%n %6.1f s water %s", (System.nanoTime() - began) / 1.0e9, text));
    }

    synchronized String note() {
        return note.toString();
    }
}

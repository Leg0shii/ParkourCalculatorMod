package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Set;

final class RouteChainFirst {

    private static final class Tail {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;
        final int head;

        Tail(int[] keys, float[] yaws, FastPlayer[] states, int head) {
            this.keys = keys;
            this.yaws = yaws;
            this.states = states;
            this.head = head;
        }
    }

    private static final class Landing {
        final RouteChain.Stop stop;
        final int head;

        Landing(RouteChain.Stop stop, int head) {
            this.stop = stop;
            this.head = head;
        }
    }

    private static final class Pair {
        final Landing landing;
        final Tail tail;
        final int onto;
        final double off;

        Pair(Landing landing, Tail tail, int onto, double off) {
            this.landing = landing;
            this.tail = tail;
            this.onto = onto;
            this.off = off;
        }
    }

    private static final class Head {
        final RouteChain chain;
        volatile boolean done;
        int workers;

        Head(RouteChain chain) {
            this.chain = chain;
        }
    }

    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.chainHeads"));
    private static final int HEADS = Integer.getInteger("pkc.route.chainHeadCount", 0);
    private static final boolean NOTES = Boolean.getBoolean("pkc.chain.note");
    private static final int CREW = 3;
    private static final int MOST_HEADS = 6;
    private static final double APART = 40.0;
    private static final double SWAY = 0.3;
    private static final int WIDE = 900;
    private static final int BESIDE_WAY = 12;
    private static final double BESIDE = 0.2;
    private static final double SPEED = 0.2;
    private static final double RESTING = -0.0784000015258789;
    private static final double HEIGHT = 1.0e-6;
    private static final double FAR = 3.0;
    private static final double MOTION = 5.0;
    private static final double SLOWER = 1.5;
    private static final int PLACES = 2;
    private static final int OPEN = 3;

    private final WaveSearch.Goal reach;
    private final List<Head> heads = new ArrayList<Head>();
    private final List<Landing> landings = new ArrayList<Landing>();
    private final List<Tail> tails = new ArrayList<Tail>();
    private final PriorityQueue<Pair> pairs = new PriorityQueue<Pair>(Comparator.comparingDouble((Pair pair) -> pair.off));
    private final int most;
    private final long began = System.nanoTime();
    private final StringBuilder note = new StringBuilder();
    private int joining;
    private int tries;
    private int joined;
    private boolean released;

    static int heads(RouteChain.Config config, double left) {
        if (config.heads >= 0) {
            return ON && left < Double.POSITIVE_INFINITY ? config.heads : 0;
        }
        int crews = HEADS > 0 ? HEADS : Math.min(MOST_HEADS, config.threads / CREW);
        return !ON || left == Double.POSITIVE_INFINITY ? 0 : Math.min(crews, (int) (left / APART)) - 1;
    }

    RouteChainFirst(RouteChain main, RouteChainMap map, FastPlayer origin, RouteGoal goal, RouteChain.Config config, int ahead) {
        FastWorld world = main.worldAt(0);
        this.reach = WaveRoute.reach(goal);
        this.most = Math.max(1, config.threads / 2);
        heads.add(new Head(main));
        List<RouteChainMap.Node> way = map.way(BESIDE_WAY);
        Set<RouteChainMap.Node> used = new HashSet<RouteChainMap.Node>();
        for (int i = 1; i <= ahead; i++) {
            RouteChainMap.Node node = anchor(way, map.start.left, i / (ahead + 1.0), 1.0 / (ahead + 1.0), used);
            if (node != null) {
                used.add(node);
                RouteChain.Config own = new RouteChain.Config();
                own.threads = config.threads;
                own.open = OPEN;
                own.crowded = config.crowded;
                own.firstOnly = true;
                own.cancelled = main::finished;
                int head = heads.size();
                own.onRoute = (keys, yaws) -> found(head, keys, yaws);
                int since = (int) (SLOWER * (map.start.left - node.left));
                FastPlayer player = standing(world, origin, node, map, 0.0);
                RouteChain chain = new RouteChain(main.worldAt(since), main.later(since), player, goal, own);
                chain.startAt(map, node, player, standing(world, origin, node, map, SPEED), this, head);
                heads.add(new Head(chain));
                note.append(String.format(Locale.ROOT, " head %d %s left %.0f", head, map.name(node), node.left));
            }
        }
    }

    private static RouteChainMap.Node anchor(List<RouteChainMap.Node> way, double all, double share, double step, Set<RouteChainMap.Node> used) {
        RouteChainMap.Node best = null;
        double most = 0.0;
        for (RouteChainMap.Node node : way) {
            double off = Math.abs(1.0 - node.left / all - share) / step;
            double size = Math.min(node.cells == null ? 0 : node.cells.count(), WIDE) * (off < SWAY ? 1.0 : (1.0 - off) * BESIDE);
            if (off < 1.0 && node.stands() && node.bounce == 0.0 && node.left > 0.0 && size > most && !used.contains(node)) {
                best = node;
                most = size;
            }
        }
        return best;
    }

    private static FastPlayer standing(FastWorld world, FastPlayer origin, RouteChainMap.Node node, RouteChainMap map, double speed) {
        FastPlayer p = origin.copy();
        Movement189.on(world).setPosition(p, node.x, node.height, node.z);
        double[] way = map.toward(node, p);
        p.motionX = way[0] * speed;
        p.motionY = RESTING;
        p.motionZ = way[1] * speed;
        p.yaw = (float) Math.toDegrees(Math.atan2(-way[0], way[1]));
        p.onGround = true;
        p.collidedHorizontally = false;
        p.collidedVertically = true;
        p.inWater = false;
        p.inWeb = false;
        p.sprinting = speed > 0.0;
        p.sneaking = false;
        p.prevSneak = false;
        p.jumpTicks = 0;
        p.fallDistance = 0.0F;
        return p;
    }

    synchronized void landed(int head, RouteChain.Stop stop) {
        if (!stop.player.onGround || heads.get(0).chain.finished()) {
            return;
        }
        Landing landing = new Landing(stop, head);
        landings.add(landing);
        for (Tail tail : tails) {
            pair(landing, tail);
        }
    }

    private void pair(Landing landing, Tail tail) {
        if (landing.head >= tail.head) {
            return;
        }
        FastPlayer p = landing.stop.player;
        List<Pair> near = new ArrayList<Pair>();
        for (int t = 1; t + 1 < tail.keys.length; t++) {
            FastPlayer o = tail.states[t];
            boolean arrives = o.onGround && (t == 1 || !tail.states[t - 1].onGround);
            if (arrives && Math.abs(o.posY - p.posY) < HEIGHT && Math.abs(o.motionY - p.motionY) < HEIGHT) {
                double away = Math.hypot(o.posX - p.posX, o.posZ - p.posZ);
                if (away < FAR) {
                    near.add(new Pair(landing, tail, t, away + MOTION * Math.hypot(o.motionX - p.motionX, o.motionZ - p.motionZ)));
                }
            }
        }
        near.sort(Comparator.comparingDouble((Pair pair) -> pair.off));
        pairs.addAll(near.subList(0, Math.min(PLACES, near.size())));
    }

    private void found(int head, int[] keys, float[] yaws) {
        Tail tail = played(head, keys, yaws);
        if (tail != null) {
            add(tail);
        }
    }

    private Tail played(int head, int[] keys, float[] yaws) {
        RouteChain chain = heads.get(head).chain;
        FastPlayer p = chain.root(keys, yaws);
        if (p == null) {
            return null;
        }
        FastPlayer[] states = new FastPlayer[keys.length + 1];
        Movement189 movement = Movement189.on(chain.worldAt(0));
        states[0] = p.copy();
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.world(chain.worldAt(t));
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
        }
        return reach.reached(p) ? new Tail(keys, yaws, states, head) : null;
    }

    private synchronized void add(Tail tail) {
        note.append(String.format(Locale.ROOT, " tail %d %d at %.1f", tail.head, tail.keys.length, (System.nanoTime() - began) / 1.0e9));
        tails.add(tail);
        heads.get(tail.head).done = true;
        for (Landing landing : landings) {
            pair(landing, tail);
        }
    }

    private synchronized Pair next() {
        while (joining < most && !pairs.isEmpty()) {
            Pair pair = pairs.poll();
            if (!heads.get(pair.landing.head).done) {
                joining++;
                tries++;
                return pair;
            }
        }
        return null;
    }

    boolean join() {
        Pair pair = next();
        if (pair == null) {
            return false;
        }
        try {
            RowsJoin.Result own = RowsJoin.join(heads.get(pair.landing.head).chain::worldAt, pair.tail.states, pair.tail.keys, pair.tail.yaws, pair.landing.stop.player, pair.landing.stop.tick, pair.onto, Integer.MAX_VALUE);
            if (own.keys != null) {
                joined(pair, own);
            }
        } finally {
            synchronized (this) {
                joining--;
            }
        }
        return true;
    }

    private void joined(Pair pair, RowsJoin.Result rest) {
        RouteChain.Stop stop = pair.landing.stop;
        int[] keys = Arrays.copyOf(RouteChain.keys(stop), stop.tick + rest.keys.length);
        float[] yaws = Arrays.copyOf(RouteChain.yaws(stop), keys.length);
        System.arraycopy(rest.keys, 0, keys, stop.tick, rest.keys.length);
        System.arraycopy(rest.yaws, 0, yaws, stop.tick, rest.yaws.length);
        synchronized (this) {
            joined++;
        }
        if (pair.landing.head > 0) {
            heads.get(pair.landing.head).chain.joined(stop, keys, yaws);
        } else if (heads.get(0).chain.joined(stop, keys, yaws)) {
            synchronized (this) {
                note.append(String.format(Locale.ROOT, " whole %d at %.1f", keys.length, (System.nanoTime() - began) / 1.0e9));
                heads.get(0).done = true;
            }
        }
    }

    private synchronized Head enter() {
        Head best = heads.get(0);
        for (Head head : heads) {
            if (!head.done && head.workers < best.workers) {
                best = head;
            }
        }
        best.workers++;
        return best;
    }

    private synchronized void leave(Head head, boolean dry) {
        head.workers--;
        head.done |= dry;
    }

    void work() {
        while (!heads.get(0).chain.finished()) {
            Head head = enter();
            if (head == heads.get(0)) {
                return;
            }
            boolean dry = false;
            while (!dry && !head.done && !heads.get(0).chain.finished()) {
                dry = !join() && !head.chain.step();
            }
            leave(head, dry);
        }
        release();
    }

    private synchronized void release() {
        if (released) {
            return;
        }
        released = true;
        landings.clear();
        tails.clear();
        pairs.clear();
        for (Head head : heads.subList(1, heads.size())) {
            if (NOTES) {
                note.append("\n--- head ").append(heads.indexOf(head)).append(head.chain.notes()).append("\n---");
            }
            head.chain.drop();
        }
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "heads %d%s, %d landings, %d joins tried, %d joined", heads.size(), note, landings.size(), tries, joined);
    }
}

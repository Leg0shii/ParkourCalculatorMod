package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsJoin;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;

final class RouteChainFirst {

    static final class Tail {
        final int[] keys;
        final float[] yaws;
        final FastPlayer[] states;
        final int head;
        final Map<Integer, Integer> breaks = new HashMap<Integer, Integer>();
        final Set<Integer> through = new TreeSet<Integer>();
        final RouteChain.Stop end;
        private List<int[]> rests;
        private final Map<List<Integer>, Tail> bent = new HashMap<List<Integer>, Tail>();

        Tail(int[] keys, float[] yaws, FastPlayer[] states, int head, RouteChain.Stop end) {
            this.end = end;
            this.keys = keys;
            this.yaws = yaws;
            this.states = states;
            this.head = head;
        }

        List<int[]> rests() {
            if (rests == null) {
                rests = new ArrayList<int[]>();
                int from = 0;
                for (int t = 0; t <= keys.length; t++) {
                    if (t < keys.length && states[t].onGround && goes(states[t], states[t + 1])) {
                        continue;
                    }
                    if (t - from >= LEAST_REST) {
                        rests.add(new int[]{from, t});
                    }
                    from = t + 1;
                }
            }
            return rests;
        }

        Tail bent(int end, int more) {
            List<Integer> key = Arrays.asList(end, more);
            Tail known = bent.get(key);
            if (known != null) {
                return known;
            }
            int length = keys.length + more;
            int[] otherKeys = Arrays.copyOf(keys, length);
            float[] otherYaws = Arrays.copyOf(yaws, length);
            FastPlayer[] otherStates = Arrays.copyOf(states, length + 1);
            for (int t = Math.min(end, end + more); t <= length; t++) {
                int from = t < end + more ? end - 1 : t - more;
                otherStates[t] = states[from];
                if (t < length) {
                    otherKeys[t] = keys[from];
                    otherYaws[t] = yaws[from];
                }
            }
            Tail out = new Tail(otherKeys, otherYaws, otherStates, head, null);
            out.through.addAll(through);
            if (bent.size() < MOST_BENT) {
                bent.put(key, out);
            }
            return out;
        }
    }

    private static final class Wait {
        final Landing landing;
        final int ticks;

        Wait(Landing landing, int ticks) {
            this.landing = landing;
            this.ticks = ticks;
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
        RouteChain chain;
        final RouteChainMap.Node node;
        final FastPlayer root;
        final int since;
        volatile boolean done;
        boolean taken;
        boolean dry;
        boolean dropped;
        final Set<Head> links = new HashSet<Head>();
        volatile Tail behind;
        Tail piece;
        double least;
        int merging;
        int workers;
        long nanos;
        long idle;
        double reached;
        long fresh;
        long held;

        Head(RouteChain chain, RouteChainMap.Node node, FastPlayer root, int since) {
            this.chain = chain;
            this.node = node;
            this.root = root;
            this.since = since;
            this.least = node.left;
            this.reached = node.left;
        }

        double load(long now) {
            return now < idle ? Double.POSITIVE_INFINITY : workers + (own() + held) / SHARE_NANOS + (waits() ? WAITS : 0.0);
        }

        private long own() {
            return Math.max(0L, nanos - (chain == null ? 0L : chain.aside()));
        }

        void worked(long spent, long ahead) {
            long before = own();
            nanos += spent;
            if (least < reached - NEARER) {
                reached = least;
                fresh = own();
                held = Math.max(0L, Math.min(held, ahead - own()));
            } else if (STALE > 1 && since > 0 && own() - fresh > STALE_NANOS) {
                held += (STALE - 1) * Math.max(0L, own() - before);
            }
        }

        private boolean waits() {
            for (Head head : links) {
                if (!head.done && !head.dry) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.chainHeads"));
    private static final int HEADS = Integer.getInteger("pkc.route.chainHeadCount", 0);
    private static final boolean NOTES = Boolean.getBoolean("pkc.chain.note");
    private static final int LEAST_THREADS = 3;
    private static final int MOST_HEADS = 12;
    private static final double PER_THREAD = 0.75;
    private static final double APART = 15.0;
    private static final double FROM = 60.0;
    private static final double SHARE_NANOS = 2.0e9;
    private static final double WAITS = 4.0;
    private static final int STALE = Integer.getInteger("pkc.route.chainStale", 4);
    private static final long STALE_NANOS = Long.getLong("pkc.route.chainStaleMillis", 6_000L) * 1_000_000L;
    private static final double NEARER = 0.5;
    private static final long REST_MILLIS = 5L;
    private static final long IDLE_NANOS = 20_000_000L;
    private static final double SWAY = 0.7;
    private static final int WIDE = 150;
    private static final int BESIDE_WAY = 12;
    private static final double SPEED = 0.2;
    private static final double RUNNING = 0.26;
    private static final double BACK = 3.0;
    private static final boolean ARRIVES = !"false".equals(System.getProperty("pkc.route.chainArrives"));
    private static final int WET_THREADS = Integer.getInteger("pkc.route.chainWetThreads", 8);
    private static final double RESTING = -0.0784000015258789;
    private static final double HEIGHT = 1.0e-6;
    private static final double FAR = 3.0;
    private static final double MOTION = 5.0;
    private static final double SLOWER = 1.5;
    private static final int PLACES = 2;
    private static final int OPEN = Integer.getInteger("pkc.route.chainOpenHeads", 0);
    private static final int OWN_SHARE = 5;
    private static final boolean BENDS = !"false".equals(System.getProperty("pkc.route.chainBends"));
    private static final int LEAST_REST = 3;
    private static final int MOST_BENT = 64;
    private static final boolean TIMED = !"false".equals(System.getProperty("pkc.route.chainTimedJoins"));
    private static final int LONGEST_WAIT = 200;
    private static final int LEAST_WAIT = 4;
    private static final int WAITS_KEPT = 2;
    private static final boolean MERGES = !"false".equals(System.getProperty("pkc.route.chainMerges"));
    private static final double PIECE_STEP = 4.0;
    private static final int MOST_MERGING = Integer.getInteger("pkc.route.chainMostMerging", 24);

    private final WaveSearch.Goal reach;
    private final RouteChain main;
    private final RouteChainMap map;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final RouteChain.Config config;
    private final List<Head> heads = new ArrayList<Head>();
    private final List<Landing> landings = new ArrayList<Landing>();
    private final List<Tail> tails = new ArrayList<Tail>();
    private final PriorityQueue<Pair> pairs = new PriorityQueue<Pair>(Comparator.comparingDouble((Pair pair) -> pair.off));
    private final ArrayDeque<Wait> waits = new ArrayDeque<Wait>();
    private final Map<List<Object>, Integer> waited = new HashMap<List<Object>, Integer>();
    private final boolean timed;
    private final int most;
    private final long began = System.nanoTime();
    private final StringBuilder note = new StringBuilder();
    final RouteChainLessons lessons = new RouteChainLessons();
    private int joining;
    private int tries;
    private int joined;
    private int untimely;
    private int merged;
    private int overtaken;
    private boolean released;

    static int heads(RouteChain.Config config, double left) {
        if (config.heads >= 0) {
            return ON && left < Double.POSITIVE_INFINITY ? config.heads : 0;
        }
        boolean few = !ON || left == Double.POSITIVE_INFINITY || left < FROM || config.threads < LEAST_THREADS;
        return few ? 0 : Math.min(HEADS > 0 ? HEADS : Math.min(MOST_HEADS, (int) (config.threads * PER_THREAD)), (int) (left / APART) - 1);
    }

    RouteChainFirst(RouteChain main, RouteChainMap map, FastPlayer origin, RouteGoal goal, RouteChain.Config config, int ahead) {
        this.main = main;
        this.map = map;
        this.origin = origin;
        this.goal = goal;
        this.config = config;
        this.reach = WaveRoute.reach(goal);
        this.most = Math.max(1, config.threads / 2);
        this.timed = TIMED && main.later(0) != null;
        heads.add(new Head(main, map.start, origin, 0));
        List<RouteChainMap.Node> way = map.way(BESIDE_WAY);
        Set<RouteChainMap.Node> used = new HashSet<RouteChainMap.Node>();
        for (int i = 1; i <= ahead; i++) {
            RouteChainMap.Node node = anchor(way, map.start.left, i / (ahead + 1.0), 1.0 / (ahead + 1.0), used, config.threads >= WET_THREADS);
            if (node != null) {
                used.add(node);
                heads.add(new Head(null, node, standing(main.worldAt(0), origin, node, map, 0.0), (int) (SLOWER * (map.start.left - node.left))));
                note.append(String.format(Locale.ROOT, " head %d %s left %.0f", heads.size() - 1, map.name(node), node.left));
            }
        }
    }

    private RouteChain chain(Head head) {
        synchronized (head) {
            if (head.chain == null) {
                int at = heads.indexOf(head);
                RouteChain.Config own = new RouteChain.Config();
                own.threads = config.threads;
                own.open = OPEN;
                own.crowded = config.crowded;
                own.crew = config.crew;
                own.firstOnly = true;
                own.guessed = true;
                own.plain = config.plain;
                own.cancelled = main::finished;
                own.onRoute = (keys, yaws) -> found(at, keys, yaws);
                RouteChain chain = new RouteChain(main.worldAt(head.since), main.later(head.since), head.root, goal, own);
                chain.startAt(map, head.node, head.root, swims(head.node) ? arriving(main.worldAt(0), origin, head.node, map) : standing(main.worldAt(0), origin, head.node, map, SPEED), this, at, head.since);
                head.chain = chain;
            }
            return head.chain;
        }
    }

    private static FastPlayer arriving(FastWorld world, FastPlayer origin, RouteChainMap.Node node, RouteChainMap map) {
        FastPlayer p = standing(world, origin, node, map, RUNNING);
        if (ARRIVES && node.cells != null) {
            double[] behind = map.map.nearest(node.cells, null, p.posX - BACK * p.motionX / RUNNING, p.posZ - BACK * p.motionZ / RUNNING);
            Movement189.on(world).setPosition(p, behind[0], node.height, behind[1]);
        }
        return p;
    }

    private static RouteChainMap.Node anchor(List<RouteChainMap.Node> way, double all, double share, double step, Set<RouteChainMap.Node> used, boolean wet) {
        RouteChainMap.Node best = null;
        double most = 0.0;
        for (RouteChainMap.Node node : way) {
            double off = Math.abs(1.0 - node.left / all - share) / step;
            double size = Math.min(node.cells == null ? 0 : node.cells.count(), WIDE) * (1.0 - off);
            if (off < SWAY && node.stands() && (wet || !swims(node)) && node.bounce == 0.0 && node.left > 0.0 && size > most && !used.contains(node)) {
                best = node;
                most = size;
            }
        }
        return best;
    }

    private static boolean swims(RouteChainMap.Node node) {
        for (RouteChainMap.Hop hop : node.hops.values()) {
            if (hop.swims) {
                return true;
            }
        }
        return false;
    }

    private static FastPlayer standing(FastWorld world, FastPlayer origin, RouteChainMap.Node node, RouteChainMap map, double speed) {
        FastPlayer p = origin.copy();
        Movement189.on(world).setPosition(p, node.x, node.height, node.z);
        double[] way = map.toward(node, p);
        p.motionX = way[0] * speed;
        p.motionY = RESTING;
        p.motionZ = way[1] * speed;
        p.yaw = (float) Angles.deg(Math.atan2(-way[0], way[1]));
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
        if (!stop.player.onGround || main.finished()) {
            return;
        }
        Landing landing = new Landing(stop, head);
        for (Head ahead : heads.subList(head + 1, heads.size())) {
            if (Math.abs(ahead.root.posY - stop.player.posY) < HEIGHT && Far.of(ahead.root.posX - stop.player.posX, ahead.root.posZ - stop.player.posZ) < FAR) {
                heads.get(head).links.add(ahead);
            }
        }
        landings.add(landing);
        for (Tail tail : tails) {
            pair(landing, tail);
        }
        if (MERGES) {
            pieces(landing);
        }
    }

    private void pieces(Landing landing) {
        Head own = heads.get(landing.head);
        RouteChain.Stop stop = landing.stop;
        for (Head ahead : heads.subList(landing.head + 1, heads.size())) {
            if (!ahead.done && ahead.piece != null) {
                pair(landing, ahead.piece);
            }
        }
        if (stop.poor || own.done) {
            return;
        }
        own.least = Math.min(own.least, stop.node.left);
        for (Head ahead : heads.subList(landing.head + 1, heads.size())) {
            if (!ahead.done && own.least < ahead.least) {
                ahead.done = true;
                overtaken++;
            }
        }
        boolean further = own.piece == null || stop.node.left <= own.piece.end.node.left - PIECE_STEP;
        if (landing.head > 0 && further && stop.before != null && stop.before.before != null) {
            own.piece = piece(landing);
            for (Landing other : landings) {
                if (other.head < landing.head) {
                    pair(other, own.piece);
                }
            }
        }
    }

    private Tail piece(Landing landing) {
        RouteChain.Stop root = landing.stop;
        while (root.before != null) {
            root = root.before;
        }
        int[] keys = RouteChain.keys(landing.stop);
        float[] yaws = RouteChain.yaws(landing.stop);
        return new Tail(keys, yaws, states(heads.get(landing.head).since, root.player.copy(), keys, yaws), landing.head, landing.stop);
    }

    private FastPlayer[] states(int since, FastPlayer p, int[] keys, float[] yaws) {
        FastPlayer[] states = new FastPlayer[keys.length + 1];
        Movement189 movement = Movement189.on(main.worldAt(since));
        states[0] = p.copy();
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.world(main.worldAt(since + t));
            movement.tick(p, keys[t]);
            states[t + 1] = p.copy();
        }
        return states;
    }

    private void pair(Landing landing, Tail tail) {
        if (landing.head == tail.head) {
            return;
        }
        FastPlayer p = landing.stop.player;
        int now = heads.get(landing.head).since + landing.stop.tick;
        int early = Integer.MAX_VALUE;
        List<Pair> near = new ArrayList<Pair>();
        for (int t = 1; t + 1 < tail.keys.length; t++) {
            FastPlayer o = tail.states[t];
            boolean arrives = o.onGround && (t == 1 || !tail.states[t - 1].onGround);
            if (arrives && Math.abs(o.posY - p.posY) < HEIGHT && Math.abs(o.motionY - p.motionY) < HEIGHT) {
                double away = Far.of(o.posX - p.posX, o.posZ - p.posZ);
                boolean late = away < FAR && timed && breaks(tail, now - t) >= t;
                Tail bent = late && BENDS && tail.end == null ? bent(tail, now - t, t) : null;
                if (bent != null) {
                    near.add(new Pair(landing, bent, t, away + MOTION * Far.of(o.motionX - p.motionX, o.motionZ - p.motionZ)));
                } else if (late) {
                    untimely++;
                    early = tail.end != null ? early : Math.min(early, wait(tail, now, t));
                } else if (away < FAR) {
                    near.add(new Pair(landing, tail, t, away + MOTION * Far.of(o.motionX - p.motionX, o.motionZ - p.motionZ)));
                }
            }
        }
        near.sort(Comparator.comparingDouble((Pair pair) -> pair.off));
        pairs.addAll(near.subList(0, Math.min(PLACES, near.size())));
        if (near.isEmpty() && early < Integer.MAX_VALUE && waited.merge(Arrays.<Object>asList(landing.stop.node, tail, now + early), 1, Integer::sum) <= WAITS_KEPT) {
            waits.add(new Wait(landing, early));
        }
    }

    private Tail bent(Tail tail, int later, int onto) {
        int more = heads.get(tail.head).since - later;
        for (int[] rest : tail.rests()) {
            int from = Math.max(rest[0], onto + 1);
            if (more == 0 || rest[1] - from + more < 0 || rest[1] <= from) {
                continue;
            }
            Tail out = tail.bent(rest[1], more);
            if (breaks(out, later) < onto) {
                return out;
            }
        }
        return null;
    }

    private int wait(Tail tail, int now, int onto) {
        for (int ticks = LEAST_WAIT; ticks <= LONGEST_WAIT; ticks++) {
            if (breaks(tail, now + ticks - onto) < onto) {
                return ticks;
            }
        }
        return Integer.MAX_VALUE;
    }

    private int breaks(Tail tail, int later) {
        Integer known = tail.breaks.get(later);
        if (known != null) {
            return known;
        }
        int last = -1;
        FastPlayer p = new FastPlayer();
        Movement189 movement = Movement189.on(main.worldAt(0));
        for (int t = tail.keys.length - 1; t >= Math.max(0, -later) && last < 0; t--) {
            p.copyFrom(tail.states[t]);
            p.yaw = tail.yaws[t];
            movement.world(main.worldAt(later + t));
            movement.tick(p, tail.keys[t]);
            last = goes(p, tail.states[t + 1]) ? last : t;
        }
        tail.breaks.put(later, last);
        return last;
    }

    private static boolean goes(FastPlayer a, FastPlayer b) {
        return a.posX == b.posX && a.posY == b.posY && a.posZ == b.posZ && a.motionX == b.motionX && a.motionY == b.motionY && a.motionZ == b.motionZ && a.onGround == b.onGround;
    }

    private boolean pause() {
        Wait wait;
        synchronized (this) {
            wait = waits.poll();
        }
        if (wait == null) {
            return false;
        }
        RouteChain.Stop stop = heads.get(wait.landing.head).chain.pause(wait.landing.stop, wait.ticks);
        if (stop != null) {
            landed(wait.landing.head, stop);
        }
        return true;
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
        FastPlayer[] states = states(heads.get(head).since, p, keys, yaws);
        if (!reach.reached(states[keys.length])) {
            return null;
        }
        Tail out = new Tail(keys, yaws, states, head, null);
        Tail behind = heads.get(head).behind;
        out.through.add(head);
        out.through.addAll(behind == null ? Collections.<Integer>emptySet() : behind.through);
        return out;
    }

    private synchronized void add(Tail tail) {
        note.append(String.format(Locale.ROOT, " tail %d %d at %.1f from %d", tail.head, tail.keys.length, (System.nanoTime() - began) / 1.0e9, heads.get(tail.head).since));
        for (int[] rest : tail.rests()) {
            note.append(String.format(Locale.ROOT, " rests %d to %d (%.1f %.1f %.1f)", rest[0], rest[1], tail.states[rest[0]].posX, tail.states[rest[0]].posY, tail.states[rest[0]].posZ));
        }
        tails.add(tail);
        heads.get(tail.head).done = true;
        for (Landing landing : landings) {
            pair(landing, tail);
        }
    }

    private synchronized Pair next() {
        while (joining < most && !pairs.isEmpty()) {
            Pair pair = pairs.poll();
            Head ahead = heads.get(pair.tail.head);
            boolean asks = pair.tail.end == null || !ahead.done && ahead.merging++ < MOST_MERGING;
            if (!heads.get(pair.landing.head).done && asks) {
                joining++;
                tries++;
                return pair;
            }
        }
        return null;
    }

    boolean join() {
        if (pause()) {
            return true;
        }
        Pair pair = next();
        if (pair == null) {
            return false;
        }
        try {
            RowsJoin.Result own = RowsJoin.join(heads.get(pair.landing.head).chain::worldAt, pair.tail.states, pair.tail.keys, pair.tail.yaws, pair.landing.stop.player, pair.landing.stop.tick, pair.onto, Integer.MAX_VALUE);
            if (own.keys != null && pair.tail.end != null) {
                merged(pair, own);
            } else if (own.keys != null) {
                joined(pair, own);
            }
        } finally {
            synchronized (this) {
                joining--;
            }
        }
        return true;
    }

    private void merged(Pair pair, RowsJoin.Result rest) {
        synchronized (this) {
            if (heads.get(pair.tail.head).done || heads.get(pair.tail.head).taken || heads.get(pair.landing.head).done) {
                return;
            }
            heads.get(pair.tail.head).taken = true;
        }
        RouteChain chain = heads.get(pair.tail.head).chain;
        int adopted = heads.get(pair.landing.head).chain.adopt(pair.landing.stop, rest.keys, rest.yaws, pair.tail.end, chain.known());
        synchronized (this) {
            heads.get(pair.tail.head).taken = false;
            heads.get(pair.tail.head).done |= adopted > 0;
            merged += adopted > 0 ? 1 : 0;
            note.append(String.format(Locale.ROOT, " head %d takes over %d of head %d at %.1f, left %.0f", pair.landing.head, adopted, pair.tail.head, (System.nanoTime() - began) / 1.0e9, pair.tail.end.node.left));
        }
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
            heads.get(pair.landing.head).behind = pair.tail;
            heads.get(pair.landing.head).chain.joined(stop, keys, yaws);
        } else if (heads.get(0).chain.joined(stop, keys, yaws)) {
            synchronized (this) {
                note.append(String.format(Locale.ROOT, " whole %d at %.1f through %s", keys.length, (System.nanoTime() - began) / 1.0e9, pair.tail.through));
                heads.get(0).done = true;
            }
        }
    }

    private synchronized Head enter() {
        Head best = null;
        long now = System.nanoTime();
        for (Head head : heads) {
            if (!head.done && !head.dry && (best == null || head.load(now) < best.load(now))) {
                best = head;
            }
        }
        Head whole = heads.get(0);
        if (RouteChain.OWN_WALK && !whole.done && !whole.dry && now >= whole.idle && whole.workers < config.threads / OWN_SHARE) {
            best = whole;
        }
        if (best == null || best.load(now) == Double.POSITIVE_INFINITY) {
            return null;
        }
        best.workers++;
        return best;
    }

    private synchronized void leave(Head head, int step, long nanos) {
        head.workers--;
        head.worked(nanos, heads.get(0).own() + heads.get(0).held);
        head.dry |= step == RouteChain.DRY;
        head.idle = step == RouteChain.BUSY ? System.nanoTime() + IDLE_NANOS : 0L;
    }

    void work() {
        while (!main.finished() && !spent()) {
            drop(idle());
            if (join() || config.crew.serve(config.threads, RouteChain.SERVE_MILLIS)) {
                continue;
            }
            Head head = enter();
            if (head == null) {
                rest();
                continue;
            }
            long t0 = System.nanoTime();
            int step = RouteChain.BUSY;
            try {
                step = chain(head).step();
            } finally {
                leave(head, step, System.nanoTime() - t0);
            }
        }
        release();
    }

    private synchronized boolean spent() {
        boolean spent = joining == 0 && pairs.isEmpty() && waits.isEmpty();
        for (Head head : heads) {
            spent &= head.workers == 0 && (head.done || head.dry);
        }
        return spent;
    }

    private void rest() {
        config.crew.help(REST_MILLIS);
    }

    private void release() {
        synchronized (this) {
            if (released) {
                return;
            }
            released = true;
            landings.clear();
            tails.clear();
            pairs.clear();
            waits.clear();
        }
        for (Head head : heads.subList(1, heads.size())) {
            RouteChain chain = head.chain;
            drop(chain == null || head.dropped ? null : head);
        }
    }

    private synchronized Head idle() {
        for (Head head : heads.subList(1, heads.size())) {
            if (head.done && head.workers == 0 && head.chain != null && !head.dropped) {
                head.dropped = true;
                return head;
            }
        }
        return null;
    }

    private void drop(Head head) {
        if (head == null) {
            return;
        }
        if (NOTES) {
            String text = head.chain.notes();
            synchronized (this) {
                note.append("\n--- head ").append(heads.indexOf(head)).append(text).append("\n---");
            }
        }
        head.chain.drop();
    }

    int size() {
        return heads.size();
    }

    synchronized String note() {
        double worked = heads.stream().mapToLong(head -> head.nanos).sum();
        StringBuilder shares = new StringBuilder();
        for (Head head : heads) {
            shares.append(String.format(Locale.ROOT, " %.1f", head.nanos / 1.0e9));
        }
        return String.format(Locale.ROOT, "heads %d%s, seconds%s, %d landings, %d joins tried, %d joined, %d at a wrong time, %d taken over, %d overtaken, %.0f%% of %d threads", heads.size(), note, shares, landings.size(), tries, joined, untimely, merged, overtaken, 100.0 * worked / Math.max(1L, System.nanoTime() - began) / config.threads, config.threads);
    }
}

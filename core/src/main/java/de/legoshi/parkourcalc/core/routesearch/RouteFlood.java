package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteFlood {

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final double SPOT = 0.5;
    private static final double SPEEDS = 0.12;
    private static final double BOUNCES = 0.1;
    private static final int MOST_LIKE = 24;
    private static final int BATCH = 24;
    private static final int ENOUGH = 4;
    private static final int MOST_EXITS = 24;
    private static final int MOST_ELITES = 12;
    private static final int LONGEST = 120;
    private static final int LONGEST_GROUND = 45;
    private static final int LONGEST_APPROACH = 20;
    private static final int LONGEST_CLIMB = 60;
    private static final double GREED = Double.parseDouble(System.getProperty("pkc.flood.greed", "1"));
    private static final double AGAIN = Double.parseDouble(System.getProperty("pkc.flood.again", "0.5"));
    private static final double FAILS = Double.parseDouble(System.getProperty("pkc.flood.fails", "4"));
    private static final double AT = 0.3;
    private static final double BELOW = 1.5;
    private static final double COASTS = 0.02;
    private static final double DRAG = 0.91;
    private static final double SPRINGS = 0.2;
    private static final double RUNG = 0.55;
    private static final double FAR = 4.0;
    private static final int LEVELS = 4;
    private static final double FARTHER = 100.0;
    private static final double BESIDE = 0.12;
    private static final double INSET = 0.06;
    private static final double TICKS = Double.parseDouble(System.getProperty("pkc.flood.ticks", "0.3"));
    private static final double HARD = Double.parseDouble(System.getProperty("pkc.flood.hard", "2"));
    private static final double SPENT = Double.parseDouble(System.getProperty("pkc.flood.spent", "2"));
    private static final double STUCK = 0.05;
    private static final double KNOWN = Double.parseDouble(System.getProperty("pkc.flood.known", "4"));
    private static final double STALE = Double.parseDouble(System.getProperty("pkc.flood.stale", "8"));
    private static final double WIDE = 2.0;
    private static final int LOOKS = 3;
    private static final boolean JOINT = !"false".equals(System.getProperty("pkc.flood.joint"));
    private static final int JOINT_FROM = Integer.getInteger("pkc.flood.jointFrom", 8);
    private static final int TOLD = 3;
    private static final boolean EXACT = !"false".equals(System.getProperty("pkc.flood.exact"));
    private static final int EXACT_FROM = Integer.getInteger("pkc.flood.exactFrom", 4);
    private static final long EXACT_WORK = Long.getLong("pkc.flood.exactWork", 60_000L);
    private static final int MOST_LEAPS = Integer.getInteger("pkc.flood.leaps", 3);
    private static final double BEHIND = 40.0;
    private static final double SAME_COST = 0.01;
    private static final double RUN_MISS = 0.7;
    private static final double LIFTED = 0.3;

    static final class Place {
        final Place before;
        final FastPlayer player;
        final RouteChainMap.Node node;
        final int tick;
        final int[] keys;
        final float[] yaws;
        final Map<Exit, Integer> tried = new HashMap<Exit, Integer>();
        double score;
        volatile Object known;
        Exit via;
        Throw by;
        boolean early;

        Place(Place before, FastPlayer player, RouteChainMap.Node node, int[] keys, float[] yaws) {
            this.before = before;
            this.player = player;
            this.node = node;
            this.keys = keys;
            this.yaws = yaws;
            this.tick = before == null ? 0 : before.tick + keys.length;
        }

        int[] allKeys() {
            int[] out = new int[tick];
            for (Place at = this; at.before != null; at = at.before) {
                System.arraycopy(at.keys, 0, out, at.before.tick, at.keys.length);
            }
            return out;
        }

        float[] allYaws() {
            float[] out = new float[tick];
            for (Place at = this; at.before != null; at = at.before) {
                System.arraycopy(at.yaws, 0, out, at.before.tick, at.yaws.length);
            }
            return out;
        }
    }

    private static final class Exit {
        final RouteChainMap.Node from;
        final RouteChainMap.Node to;
        final double ticks;
        final AABB region;
        final List<Throw> elites = new ArrayList<Throw>();
        final RouteFloodField[] fields = new RouteFloodField[LEVELS];
        int batches;
        int better;
        double left;
        boolean sprung;
        int exactAt = EXACT_FROM;
        int exacts;
        boolean exactly;
        int costAt = -1;
        int costHits;
        double cost;
        int dry;
        int hits;
        int ran;
        double ranMiss = Double.POSITIVE_INFINITY;
        long work;

        Exit(RouteChainMap.Node from, RouteChainMap.Node to, double ticks, AABB region) {
            this.from = from;
            this.to = to;
            this.ticks = ticks;
            this.region = region;
            this.left = to.left;
        }

        private static double log(double count) {
            return Math.log(1.0 + count) / Math.log(2.0);
        }

        double cost() {
            if (costAt != batches || costHits != hits) {
                costAt = batches;
                costHits = hits;
                cost = costs();
            }
            return cost;
        }

        private double costs() {
            double miss = Math.min(ranMiss, elites.isEmpty() ? 1.0 : elites.get(0).miss);
            double tried = hits > 0 ? KNOWN * log(4.0 * dry) + SPENT * log(batches) : FAILS * (1.0 + HARD * Math.min(1.5, miss)) * log(batches) + STALE * log((batches - better) / (8.0 + better));
            return TICKS * ticks + GREED * left + tried;
        }
    }

    private static final class Throw {
        final double[] at;
        final boolean approaches;
        final boolean jumps;
        final int bends;
        final int climbs;
        final int waits;
        final int side;
        final int level;
        Place from;
        double miss = Double.POSITIVE_INFINITY;

        Throw(double[] at, boolean approaches, boolean jumps, int bends, int climbs, int waits, int side, int level) {
            this.level = level;
            this.side = side;
            this.at = at;
            this.approaches = approaches;
            this.jumps = jumps;
            this.bends = bends;
            this.climbs = climbs;
            this.waits = waits;
        }
    }

    interface Found {
        void at(Place place);
    }

    private final RouteChainMap map;
    private final IntFunction<FastWorld> worlds;
    private final int begins;
    private final WaveSearch.Goal goal;
    private final BooleanSupplier stopped;
    private final Found found;
    private final boolean timed;
    private final Map<Long, List<RouteChainMap.Node>> rungs = new HashMap<Long, List<RouteChainMap.Node>>();
    private final Map<RouteChainMap.Node, AABB> regions = new HashMap<RouteChainMap.Node, AABB>();
    private final Map<RouteChainMap.Node, List<Exit>> exits = new HashMap<RouteChainMap.Node, List<Exit>>();
    private final Map<Long, RouteFloodField> fields = new java.util.concurrent.ConcurrentHashMap<Long, RouteFloodField>();
    private final Map<Integer, AABB> rooms = new java.util.concurrent.ConcurrentHashMap<Integer, AABB>();
    private final Map<RouteChainMap.Node, AABB> floors = new java.util.concurrent.ConcurrentHashMap<RouteChainMap.Node, AABB>();
    private final Map<Long, Exit> pairs = new HashMap<Long, Exit>();
    private final Map<List<Integer>, Place> cells = new HashMap<List<Integer>, Place>();
    private final Map<RouteChainMap.Node, List<Place>> places = new HashMap<RouteChainMap.Node, List<Place>>();
    private final Queue<Place> landed = new ConcurrentLinkedQueue<Place>();
    private final Queue<Place> offered = new ConcurrentLinkedQueue<Place>();
    private final AtomicBoolean telling = new AtomicBoolean();
    private Found lands;
    private Place root;
    private final PriorityQueue<Place> open = new PriorityQueue<Place>((a, b) -> Double.compare(a.score, b.score));
    private int most = Integer.MAX_VALUE;
    double nearest = Double.POSITIVE_INFINITY;
    long work;
    volatile int exacts;
    volatile int exactLands;
    volatile long exactWork;
    int stored;

    RouteFlood(RouteChainMap map, IntFunction<FastWorld> worlds, int begins, boolean timed, WaveSearch.Goal goal, BooleanSupplier stopped, Found found) {
        this.map = map;
        this.worlds = worlds;
        this.begins = begins;
        this.timed = timed;
        this.goal = goal;
        this.stopped = stopped;
        this.found = found;
        for (RouteChainMap.Node node : map.nodes) {
            if (!node.stands() && node.ladder >= 0) {
                rungs.computeIfAbsent(column((int) Math.floor(node.x), (int) Math.floor(node.z)), k -> new ArrayList<RouteChainMap.Node>()).add(node);
            }
        }
    }

    void start(FastPlayer origin, RouteChainMap.Node start) {
        RouteChainMap.Node on = origin.onGround ? map.under(origin) : null;
        root = new Place(null, origin.copy(), on == null ? start : on, new int[0], new float[0]);
        store(root);
    }

    RouteFlood tells(Found lands, Object known) {
        this.lands = lands;
        root.known = known;
        return this;
    }

    void offer(FastPlayer p, int node, int[] keys, float[] yaws, Object known) {
        Place place = new Place(root, p.copy(), map.nodes.get(node), keys, yaws);
        place.known = known;
        offered.add(place);
    }

    private void tell() {
        if (lands == null || landed.isEmpty() || !telling.compareAndSet(false, true)) {
            return;
        }
        try {
            for (Place place = landed.poll(); place != null; place = landed.poll()) {
                lands.at(place);
            }
        } finally {
            telling.set(false);
        }
    }

    synchronized void shorterThan(int ticks) {
        most = Math.min(most, ticks);
    }

    void work(long seed) {
        Random random = new Random(seed);
        Hand hand = new Hand(random);
        while (!stopped.getAsBoolean()) {
            RunGroup.check();
            Place place;
            Exit exit;
            tell();
            synchronized (this) {
                for (Place given = offered.poll(); given != null; given = offered.poll()) {
                    store(given);
                }
                place = open.poll();
                if (place == null) {
                    return;
                }
                exit = exit(place);
                if (exit == null) {
                    continue;
                }
                Place next = open.peek();
                if (next != null && place.score > next.score + SAME_COST) {
                    open.add(place);
                    continue;
                }
                place.tried.merge(exit, 1, Integer::sum);
                exit.batches++;
                exit.dry++;
            }
            hand.batch(place, exit);
            synchronized (this) {
                exit.dry = hand.adds > 0 && exit.hits > 0 ? 0 : exit.dry;
                exit.work += hand.ticks;
                work += hand.ticks;
                hand.ticks = 0L;
                if (exit(place) != null) {
                    open.add(place);
                }
            }
        }
    }

    private Exit exit(Place place) {
        Exit best = null;
        double least = Double.POSITIVE_INFINITY;
        double rises = rises(place);
        for (Exit exit : exits(place.node)) {
            double cost = exit.cost() + AGAIN * Math.sqrt(place.tried.getOrDefault(exit, 0));
            boolean possible = place.tick + exit.ticks * 0.5 + exit.to.bare < most && begins + place.tick + 1 < exit.to.latest && exit.to.height <= rises;
            if (possible && cost < least) {
                least = cost;
                best = exit;
            }
        }
        place.score = TICKS * place.tick + least;
        return best;
    }

    private double left(Place place) {
        if (place.node.bounce <= 0.0) {
            return place.node.left;
        }
        double least = Double.POSITIVE_INFINITY;
        double rises = rises(place);
        for (Exit exit : exits(place.node)) {
            least = exit.to.height <= rises && exit.to != place.node ? Math.min(least, exit.ticks + exit.to.left) : least;
        }
        return least;
    }

    private void sprung(Exit exit, Place place) {
        if (exit.to.bounce > 0.0 && place.node.bounce > 0.0) {
            double left = left(place);
            exit.left = exit.sprung ? Math.min(exit.left, left) : left;
            exit.sprung = true;
            exit.costAt = -1;
        }
    }

    private static double rises(Place place) {
        FastPlayer p = place.player;
        if (place.node.ladder >= 0 || p.inWater) {
            return Double.POSITIVE_INFINITY;
        }
        double top = p.posY + LIFTED;
        for (double up = Math.max(p.motionY, p.onGround ? 0.42 + 0.1 * p.jumpBoost : 0.0); up > 0.0; up = (up - MovementRules.GRAVITY) * MovementRules.FALL_DRAG) {
            top += up;
        }
        return top;
    }

    private List<Exit> exits(RouteChainMap.Node node) {
        return exits.computeIfAbsent(node, k -> {
            Map<RouteChainMap.Node, Double> there = new HashMap<RouteChainMap.Node, Double>();
            PriorityQueue<Object[]> queue = new PriorityQueue<Object[]>((a, b) -> Double.compare((Double) a[0], (Double) b[0]));
            queue.add(new Object[]{0.0, node});
            List<Exit> out = new ArrayList<Exit>();
            Map<Object, Integer> known = new HashMap<Object, Integer>();
            while (!queue.isEmpty()) {
                Object[] top = queue.poll();
                RouteChainMap.Node at = (RouteChainMap.Node) top[1];
                double ticks = (Double) top[0];
                if (there.putIfAbsent(at, ticks) != null) {
                    continue;
                }
                for (RouteChainMap.Hop hop : at.hops.values()) {
                    boolean same = node.stands() && hop.to.stands() && at.stands() && hop.to.part == node.part;
                    if (same) {
                        queue.add(new Object[]{ticks + hop.ticks, hop.to});
                    } else if (hop.to.left < Double.POSITIVE_INFINITY && (!hop.to.stands() || hop.to.cells != null) && known.merge(hop.to.stands() ? hop.to : (Object) column((int) Math.floor(hop.to.x), (int) Math.floor(hop.to.z)), 1, Integer::sum) <= 2) {
                        out.add(pair(at, hop.to, ticks + hop.ticks));
                    }
                    if (same && hop.to.bare == 0.0) {
                        out.add(pair(at, hop.to, ticks + hop.ticks));
                    }
                }
            }
            out.sort((a, b) -> Double.compare(TICKS * a.ticks + GREED * a.to.left, TICKS * b.ticks + GREED * b.to.left));
            return new ArrayList<Exit>(out.subList(0, Math.min(MOST_EXITS, out.size())));
        });
    }

    private Exit pair(RouteChainMap.Node from, RouteChainMap.Node to, double ticks) {
        return pairs.computeIfAbsent((long) from.id << 32 | to.id, k -> new Exit(from, to, ticks, region(to)));
    }

    private AABB region(RouteChainMap.Node node) {
        return node.cells == null ? null : regions.computeIfAbsent(node, map::place);
    }

    private AABB floor(RouteChainMap.Node node) {
        return floors.computeIfAbsent(node, k -> RouteTailSpeed.grown(map.place(node), map.together(node)));
    }

    private AABB room(RouteChainMap.Node node) {
        return rooms.computeIfAbsent(node.part, k -> {
            AABB all = null;
            for (AABB box : map.together(node)) {
                all = all == null ? box : new AABB(new Vec3dCore(Math.min(all.min.x, box.min.x), Math.min(all.min.y, box.min.y), Math.min(all.min.z, box.min.z)), new Vec3dCore(Math.max(all.max.x, box.max.x), Math.max(all.max.y, box.max.y), Math.max(all.max.z, box.max.z)));
            }
            return all;
        });
    }

    static double degrees(double y, double x) {
        double ax = Math.abs(x);
        double ay = Math.abs(y);
        double t = ax + ay == 0.0 ? 0.0 : Math.min(ax, ay) / Math.max(ax, ay);
        double at = t * (45.0 + (1.0 - t) * (14.02 + 3.79 * t));
        at = ay > ax ? 90.0 - at : at;
        at = x < 0.0 ? 180.0 - at : at;
        return y < 0.0 ? -at : at;
    }

    private static long column(int x, int z) {
        return (long) x << 32 | z & 0xffffffffL;
    }

    private RouteChainMap.Node rung(FastPlayer p) {
        List<RouteChainMap.Node> column = rungs.get(column((int) Math.floor(p.posX), (int) Math.floor(p.posZ)));
        RouteChainMap.Node best = null;
        for (int i = 0; column != null && i < column.size(); i++) {
            RouteChainMap.Node node = column.get(i);
            double off = Math.abs(node.height - p.posY);
            PlanLadder ladder = map.map.ladders[node.ladder];
            double feet = Math.floor(p.posY);
            best = off <= RUNG && feet >= ladder.low && feet <= ladder.high && (best == null || off < Math.abs(best.height - p.posY)) ? node : best;
        }
        return best;
    }

    private synchronized boolean arrived(Exit exit, Place place) {
        RouteChainMap.Node node = place.node;
        FastPlayer p = place.player;
        int tick = place.tick;
        if (node.left == Double.POSITIVE_INFINITY || tick + node.bare >= most || begins + tick > node.latest) {
            return false;
        }
        sprung(exit, place);
        if (!store(place)) {
            return false;
        }
        if (lands != null && (place.early || goal.reached(p))) {
            landed.add(place);
        }
        if (goal.reached(p)) {
            most = tick;
            found.at(place);
        }
        return true;
    }

    private boolean store(Place place) {
        FastPlayer p = place.player;
        double speed = Far.of(p.motionX, p.motionZ);
        int heading = speed < SPEEDS / 2.0 ? -1 : (int) Math.floor(degrees(p.motionZ, p.motionX) / 45.0 + 4.5) % 8;
        List<Integer> cell = Arrays.asList(place.node.id, (int) Math.floor(p.posX / SPOT), (int) Math.floor(p.posZ / SPOT), heading, (int) (speed / SPEEDS), (int) Math.floor(p.motionY / BOUNCES));
        Place had = cells.get(cell);
        if (had != null && had.tick <= place.tick) {
            return false;
        }
        List<Place> alike = places.computeIfAbsent(place.node, k -> new ArrayList<Place>());
        int sooner = 0;
        for (Place other : alike) {
            sooner += other.tick <= place.tick ? 1 : 0;
        }
        if (sooner >= MOST_LIKE) {
            return false;
        }
        place.early = sooner < TOLD && left(place) < nearest + BEHIND;
        if (had != null) {
            alike.remove(had);
            open.remove(had);
        }
        cells.put(cell, place);
        alike.add(place);
        stored++;
        nearest = Math.min(nearest, left(place));
        if (exit(place) != null) {
            open.add(place);
        }
        return true;
    }

    private final class Hand {
        private final Random random;
        private final Movement189 movement = Movement189.on(worlds.apply(0));
        private final int[] keys = new int[LONGEST + 1];
        private final float[] yaws = new float[LONGEST + 1];
        private final double[] way = new double[2];
        private long ticks;
        private int adds;
        private Place got;
        private boolean traces;
        private int traced;
        private int t;
        private Place from;
        private FastPlayer p;

        private Hand(Random random) {
            this.random = random;
        }

        private void batch(Place place, Exit exit) {
            int hits = 0;
            adds = 0;
            if (EXACT && exact(place, exit)) {
                return;
            }
            if (!EXACT && exit.hits == 0 && (exit.batches == 32 || exit.batches == 512 || exit.batches == 4096) && !exit.elites.isEmpty() && exit.elites.get(0).miss < RUN_MISS && place.player.onGround && place.node.stands() && exit.to.stands() && place.node.bounce == 0.0 && place.node.height - exit.to.height <= 1.0) {
                RouteTailRun run = new RouteTailRun(tick -> worlds.apply(place.tick + tick), place.player, map.together(place.node), map.place(exit.to), exit.batches, stopped).springs(map.least(place.node, exit.to)).until(exit.to.latest - begins - place.tick).quick(Long.getLong("pkc.flood.runWork", 100_000L), true);
                run.landings(4, arrival -> {
                    RouteChainMap.Node on = map.under(arrival.player);
                    if (on != null) {
                        adds += arrived(exit, new Place(place, arrival.player.copy(), on, arrival.keys, arrival.yaws)) ? 1 : 0;
                        synchronized (RouteFlood.this) {
                            exit.hits++;
                        }
                    }
                });
                exit.ran++;
                exit.ranMiss = Math.min(exit.ranMiss, run.miss);
                ticks += run.work;
                return;
            }
            for (int i = 0; i < BATCH && hits < ENOUGH; i++) {
                Throw like = null;
                Throw a = null;
                Throw b = null;
                synchronized (RouteFlood.this) {
                    if (i % 2 == 1 && !exit.elites.isEmpty()) {
                        like = exit.elites.get(random.nextInt(exit.elites.size()));
                        a = i % 4 == 1 || exit.elites.size() < 4 ? null : exit.elites.get(random.nextInt(exit.elites.size()));
                        b = a == null ? null : exit.elites.get(random.nextInt(exit.elites.size()));
                    }
                }
                Place at = like == null ? place : like.from;
                double wide = like == null ? 0.0 : Math.max(0.03, Math.min(0.5, 0.6 * like.miss)) * (random.nextInt(3) == 0 ? 0.2 : 1.0);
                if (like != null && JOINT && exit.hits == 0 && exit.batches >= JOINT_FROM && at.by != null && random.nextInt(3) > 0) {
                    at = again(at, random.nextInt(4) == 0 ? 2 : 1, wide);
                    if (at == null) {
                        continue;
                    }
                }
                Throw next = like == null ? fresh(place, exit) : beside(like, a, b, wide);
                next.from = at;
                boolean lands = play(at, exit, next);
                hits += lands ? 1 : 0;
                synchronized (RouteFlood.this) {
                    exit.hits += lands ? 1 : 0;
                    if (next.miss < Double.POSITIVE_INFINITY && (exit.elites.size() < MOST_ELITES || next.miss < exit.elites.get(exit.elites.size() - 1).miss)) {
                        if (exit.elites.isEmpty() || next.miss < exit.elites.get(0).miss - 0.01) {
                            exit.better = exit.batches;
                        }
                        exit.elites.add(next);
                        exit.elites.sort((c, d) -> Double.compare(c.miss, d.miss));
                        if (exit.elites.size() > MOST_ELITES) {
                            exit.elites.remove(exit.elites.size() - 1);
                        }
                    }
                }
            }
        }

        private boolean exact(Place place, Exit exit) {
            if (exit.hits > 0 && !exit.exactly || exit.batches < exit.exactAt || !exit.to.stands() || !walks(place)) {
                return false;
            }
            exit.exactAt = Math.max(exit.batches + 1, exit.batches * 2);
            int leaps = 1 + exit.exacts++ % MOST_LEAPS;
            Place from = place;
            List<AABB> pads = new ArrayList<AABB>();
            pads.add(region(exit.to));
            for (int i = 1; i < leaps && from.before != null && walks(from.before) && from.node.part != from.before.node.part; i++) {
                pads.add(0, floor(from.node));
                from = from.before;
            }
            pads.add(0, floor(from.node));
            Place at = from;
            RouteTailSpeed speed = new RouteTailSpeed(tick -> worlds.apply(at.tick + tick), at.player, pads, exit.batches, EXACT_WORK, stopped).springs(map.least(place.node, exit.to)).until(exit.to.latest - begins - at.tick);
            speed.landings(3, arrival -> {
                RouteChainMap.Node on = map.under(arrival.player);
                if (on != null) {
                    boolean added = arrived(exit, new Place(at, arrival.player.copy(), on, arrival.keys, arrival.yaws));
                    adds += added ? 1 : 0;
                    exactLands++;
                    synchronized (RouteFlood.this) {
                        exit.hits++;
                        exit.exactly = true;
                    }
                }
            });
            exacts++;
            exit.ran++;
            exit.ranMiss = Math.min(exit.ranMiss, speed.miss);
            ticks += speed.work;
            exactWork += speed.work;
            return true;
        }

        private boolean walks(Place place) {
            return place.player.onGround && place.node.stands() && place.node.cells != null && place.node.bounce == 0.0;
        }

        private boolean lands(Place place, Exit exit, Throw w, RouteChainMap.Node node) {
            got = new Place(place, p.copy(), node, Arrays.copyOf(keys, t), Arrays.copyOf(yaws, t));
            got.via = exit;
            got.by = w;
            return arrived(exit, got);
        }

        private Place again(Place place, int depth, double wide) {
            if (place.by == null || depth == 0) {
                return place;
            }
            Place before = again(place.before, depth - 1, wide);
            if (before == null) {
                return null;
            }
            got = null;
            play(before, place.via, beside(place.by, null, null, wide));
            return got != null && got.node == place.node ? got : null;
        }

        private double[] spot(RouteChainMap.Node node) {
            AABB region = region(node);
            if (region == null) {
                return new double[]{node.x + 0.4 * (random.nextDouble() - 0.5), node.z + 0.4 * (random.nextDouble() - 0.5)};
            }
            return new double[]{region.min.x + random.nextDouble() * (region.max.x - region.min.x), region.min.z + random.nextDouble() * (region.max.z - region.min.z)};
        }

        private Throw fresh(Place place, Exit exit) {
            double[] aim = spot(exit.to);
            FastPlayer q = place.player;
            double[] off = {q.posX, q.posZ};
            int level = random.nextInt(LEVELS);
            RouteFloodField field = field(exit, level);
            if (exit.from.stands() && exit.from.cells != null) {
                off = spot(exit.from);
                for (int i = 0; i < 2 && random.nextInt(3) > 0; i++) {
                    double[] other = spot(exit.from);
                    off = away(field, other, aim) < away(field, off, aim) ? other : off;
                }
            }
            boolean approaches = q.onGround && random.nextInt(3) == 0;
            double[] back = {off[0], off[1]};
            if (q.onGround) {
                AABB room = exit.from.stands() ? room(exit.from) : null;
                double away = Math.max(0.1, Far.of(off[0] - aim[0], off[1] - aim[1]));
                double run = FAR * random.nextDouble();
                back = new double[]{off[0] + run * (off[0] - aim[0]) / away + 0.7 * wide(), off[1] + run * (off[1] - aim[1]) / away + 0.7 * wide()};
                if (room != null) {
                    back[0] = Math.max(room.min.x, Math.min(room.max.x, back[0]));
                    back[1] = Math.max(room.min.z, Math.min(room.max.z, back[1]));
                }
            }
            double[] at = {back[0], back[1], off[0], off[1], aim[0], aim[1], BESIDE * wide(), BESIDE * wide(), 1.0 + 5.0 * random.nextDouble(), 2.0 * random.nextDouble() - 1.0};
            boolean jumps = exit.to.height > q.posY - 0.4 || random.nextInt(3) > 0;
            int rise = (int) Math.max(0.0, Math.ceil((exit.to.height - q.posY) / 0.1176));
            int climbs = place.node.stands() ? 0 : random.nextInt(3) == 0 ? random.nextInt(rise + 10) : Math.max(0, rise + random.nextInt(9) - 6);
            int waits = timed && random.nextInt(8) == 0 ? random.nextInt(20) : 0;
            return new Throw(at, approaches, jumps, 0, Math.min(LONGEST_CLIMB, climbs), waits, random.nextInt(4), level);
        }

        private Throw beside(Throw like, Throw a, Throw b, double wide) {
            double[] at = like.at.clone();
            double share = a == null ? 0.0 : random.nextDouble();
            wide *= a == null ? 1.0 : 0.1;
            for (int i = 0; i < at.length; i++) {
                at[i] += a != null ? share * (a.at[i] - b.at[i]) + wide * wide() : random.nextInt(2) == 0 ? wide * wide() : 0.0;
            }
            return new Throw(at, random.nextInt(12) == 0 ? !like.approaches : like.approaches, random.nextInt(12) == 0 ? !like.jumps : like.jumps, stepped(like.bends), stepped(like.climbs), like.waits == 0 ? 0 : stepped(like.waits), random.nextInt(12) == 0 ? random.nextInt(4) : like.side, random.nextInt(16) == 0 ? random.nextInt(LEVELS) : like.level);
        }

        private double wide() {
            return WIDE * (random.nextDouble() + random.nextDouble() + random.nextDouble() - 1.5);
        }

        private int stepped(int count) {
            return random.nextInt(4) == 0 ? Math.max(0, count + random.nextInt(5) - 2) : count;
        }

        private double away(RouteFloodField field, double[] at, double[] aim) {
            double left = field == null ? Double.POSITIVE_INFINITY : field.left(at[0], at[1]);
            return left < Double.POSITIVE_INFINITY ? left : FARTHER + Far.of(at[0] - aim[0], at[1] - aim[1]);
        }

        private RouteFloodField field(Exit exit, int level) {
            if (exit.fields[level] == null) {
                double own = exit.from.height;
                double there = exit.to.height;
                double height = level == 0 ? there : level == 1 ? Math.max(there, own) : level == 2 ? Math.max(there, own + 0.6) : Math.max(there, own + 1.1);
                AABB to = exit.region;
                double[] region = to == null ? new double[]{exit.to.x - 0.5, exit.to.x + 0.5, exit.to.z - 0.5, exit.to.z + 0.5} : new double[]{to.min.x, to.max.x, to.min.z, to.max.z};
                exit.fields[level] = fields.computeIfAbsent((long) exit.to.id << 32 | Math.round(2.0 * height) & 0xffffffffL, k -> new RouteFloodField(map.map, height, region));
            }
            return exit.fields[level];
        }

        private double[] ahead(RouteFloodField field, double[] at) {
            if (!field.way(p.posX, p.posZ, way)) {
                return null;
            }
            way[0] += at[6];
            way[1] += at[7];
            return way;
        }

        private float toward(double x, double z) {
            return (float) degrees(p.posX - x, z - p.posZ);
        }

        private void tick(int key, float yaw) {
            p.yaw = yaw;
            keys[t] = key;
            yaws[t] = yaw;
            movement.world(worlds.apply(from.tick + t));
            movement.tick(p, key);
            if (traces) {
                System.out.printf(java.util.Locale.ROOT, "TRACE %d key %d yaw %.1f pos %.3f %.3f %.3f v %.3f %.3f %.3f %s%s%n", t, key, yaw, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.onGround ? "G" : "", p.collidedHorizontally ? "H" : "");
            }
            t++;
            ticks++;
        }

        private boolean play(Place place, Exit exit, Throw w) {
            from = place;
            p = place.player.copy();
            t = 0;
            RouteChainMap.Node to = exit.to;
            traces = System.getProperty("pkc.flood.trace") != null && (map.name(exit.from) + ">" + map.name(to)).equals(System.getProperty("pkc.flood.trace")) && traced++ < Integer.getInteger("pkc.flood.traces", 0);
            traces |= traced == 1 && System.getProperty("pkc.flood.trace") != null && (map.name(exit.from) + ">" + map.name(to)).equals(System.getProperty("pkc.flood.trace")) && w.miss < Double.POSITIVE_INFINITY && w.from != null && Thread.holdsLock(RouteFlood.this);
            if (traces) {
                System.out.printf(java.util.Locale.ROOT, "TRACE THROW %s jumps %s bends %d climbs %d side %d region %s from %.3f %.3f %.3f %s%n", Arrays.toString(w.at), w.jumps, w.level, w.climbs, w.side, exit.region == null ? "" : exit.region.min.x + " " + exit.region.max.x + " " + exit.region.min.z + " " + exit.region.max.z, p.posX, p.posY, p.posZ, p.onGround);
            }
            double[] at = w.at;
            for (int i = 0; i < w.waits && p.onGround; i++) {
                tick(0, p.yaw);
            }
            if (!place.node.stands() && place.node.ladder >= 0) {
                PlanLadder[] sides = map.map.sides(place.node.ladder);
                PlanLadder ladder = sides[w.side % sides.length];
                float wall = (float) Angles.deg(Math.atan2(-ladder.normalX, ladder.normalZ));
                for (int i = 0; i < w.climbs && !p.onGround; i++) {
                    tick(FastMovement.W | (at[9] > 0.0 && !p.collidedHorizontally ? FastMovement.SNEAK : 0), wall);
                }
            } else if (p.onGround && p.motionY <= SPRINGS) {
                if (w.approaches) {
                    for (int i = 0; i < LONGEST_APPROACH && p.onGround && Far.of(p.posX - at[0], p.posZ - at[1]) > AT && !(i > 2 && p.collidedHorizontally && Far.of(p.motionX, p.motionZ) < STUCK); i++) {
                        tick(RUN, toward(at[0], at[1]));
                    }
                }
                RouteFloodField field = field(exit, w.level);
                double last = Double.POSITIVE_INFINITY;
                while (p.onGround && t < LONGEST_GROUND) {
                    double left = Far.of(p.posX - at[2], p.posZ - at[3]);
                    boolean here = left <= AT || left > last;
                    last = left;
                    double[] on = here ? ahead(field, at) : null;
                    float yaw = !here ? toward(at[2], at[3]) : on == null ? toward(at[4], at[5]) : toward(on[0], on[1]);
                    if (here && w.jumps) {
                        tick(RUN | FastMovement.JUMP, yaw);
                        break;
                    }
                    FastPlayer had = w.jumps ? p.copy() : null;
                    tick(RUN, yaw);
                    if (!p.onGround && w.jumps && p.motionY < 0.0) {
                        p = had;
                        t--;
                        double[] off = ahead(field, at);
                        tick(RUN | FastMovement.JUMP, off == null ? toward(at[4], at[5]) : toward(off[0], off[1]));
                        break;
                    }
                }
                if (p.onGround && p.motionY <= SPRINGS) {
                    RouteChainMap.Node node = map.under(p);
                    if (node != null && (goal.reached(p) || node.part != place.node.part)) {
                        w.miss = node == to ? 0.0 : w.miss;
                        adds += lands(place, exit, w, node) ? 1 : 0;
                        return node == to;
                    }
                    return false;
                }
            }
            return fly(place, exit, w);
        }

        private boolean fly(Place place, Exit exit, Throw w) {
            RouteChainMap.Node to = exit.to;
            double[] at = w.at;
            RouteFloodField field = field(exit, w.level);
            int left = falls(to.height);
            double[] on = null;
            for (int flown = 0; t < LONGEST; flown++) {
                on = flown % LOOKS == 0 ? ahead(field, at) : on;
                double x = on == null ? at[4] : on[0];
                double z = on == null ? at[5] : on[1];
                double rests = on != null ? Math.max(0.0, at[8]) : (1.0 - Math.pow(DRAG, Math.max(1, left - 1))) / (1.0 - DRAG);
                double needX = x - p.posX - p.motionX * rests;
                double needZ = z - p.posZ - p.motionZ * rests;
                double need = Far.of(needX, needZ);
                boolean back = needX * (x - p.posX) + needZ * (z - p.posZ) < 0.0;
                float yaw = (float) degrees(back ? needX : -needX, back ? -needZ : needZ);
                int key = need < COASTS ? 0 : back ? FastMovement.S : RUN;
                key |= p.inWater && to.height > p.posY - 0.5 ? FastMovement.JUMP : 0;
                double y = p.posY;
                double falling = p.motionY;
                double wasX = p.posX;
                double wasZ = p.posZ;
                tick(key, need < COASTS ? p.yaw : yaw);
                left--;
                if (p.inWater) {
                    left = 20;
                }
                RouteChainMap.Node rung = p.onGround ? null : rung(p);
                if (rung != null && rung.ladder >= 0 && (place.node.ladder < 0 || column((int) Math.floor(rung.x), (int) Math.floor(rung.z)) != column((int) Math.floor(place.node.x), (int) Math.floor(place.node.z)))) {
                    boolean hit = !to.stands() && Math.floor(rung.x) == Math.floor(to.x) && Math.floor(rung.z) == Math.floor(to.z);
                    adds += lands(place, exit, w, rung) ? 1 : 0;
                    if (hit) {
                        w.miss = Math.min(w.miss, Math.max(0.0, Math.abs(p.posY - to.height) - RUNG));
                        return true;
                    }
                }
                if (p.onGround || p.motionY > SPRINGS && falling < 0.0 && !p.inWater) {
                    RouteChainMap.Node node = map.under(p);
                    if (node == null) {
                        w.miss = Math.min(w.miss, miss(exit, wasX, wasZ));
                        return false;
                    }
                    boolean same = node.stands() && place.node.stands() && node.part == place.node.part && node.bounce == 0.0;
                    w.miss = node == to || node.part == to.part && to.stands() ? 0.0 : Math.min(w.miss, miss(exit, wasX, wasZ));
                    if (same && !goal.reached(p)) {
                        return false;
                    }
                    adds += lands(place, exit, w, node) ? 1 : 0;
                    return to.stands() && node.part == to.part || node == to;
                }
                if (p.motionY < 0.0 && p.posY <= to.height && y > to.height || !to.stands() && Math.abs(p.posY - to.height) < 1.0) {
                    w.miss = Math.min(w.miss, miss(exit, wasX, wasZ));
                }
                if (p.motionY < 0.0 && !p.inWater && p.posY < to.height - BELOW) {
                    w.miss = Math.min(w.miss, 1.0 + miss(exit, wasX, wasZ));
                    return false;
                }
            }
            return false;
        }

        private double miss(Exit exit, double atX, double atZ) {
            if (exit.region == null) {
                return Math.max(Math.abs(p.posX - exit.to.x), Math.abs(p.posZ - exit.to.z)) <= 0.5 ? Math.max(0.01, p.posY < exit.to.height ? (exit.to.ladder >= 0 ? Math.max(exit.to.height - RUNG, map.map.ladders[exit.to.ladder].low) : exit.to.height - RUNG) - p.posY : p.posY - exit.to.height - RUNG) : Far.of(p.posX - exit.to.x, p.posZ - exit.to.z);
            }
            double around = Double.POSITIVE_INFINITY;
            for (RouteFloodField field : exit.fields) {
                around = field == null ? around : Math.min(around, field.left(atX, atZ));
            }
            if (around > 0.0 && around < Double.POSITIVE_INFINITY) {
                return around + Math.max(0.0, exit.to.height - p.posY - MovementRules.STEP_HEIGHT);
            }
            double x = Math.max(0.0, Math.max(exit.region.min.x + INSET - atX, atX + INSET - exit.region.max.x));
            double z = Math.max(0.0, Math.max(exit.region.min.z + INSET - atZ, atZ + INSET - exit.region.max.z));
            return Math.max(0.01, Far.of(x, z) + Math.max(0.0, exit.to.height - p.posY - MovementRules.STEP_HEIGHT));
        }

        private int falls(double height) {
            double y = p.posY;
            double up = p.motionY;
            int out = 0;
            while (out < 60 && (up > 0.0 || y > height)) {
                y += up;
                up = (up - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
                out++;
            }
            return out;
        }
    }

    synchronized void traces(String pair) {
        Place best = null;
        for (Place place : cells.values()) {
            best = best == null || left(place) < left(best) ? place : best;
        }
        if (pair.equals("chain") && best != null) {
            FastPlayer p = root.player.copy();
            Movement189 movement = Movement189.on(worlds.apply(0));
            int[] keys = best.allKeys();
            float[] yaws = best.allYaws();
            for (int i = 0; i < keys.length; i++) {
                p.yaw = yaws[i];
                movement.world(worlds.apply(i));
                movement.tick(p, keys[i]);
                System.out.printf(java.util.Locale.ROOT, "TRACE %d key %d yaw %.1f pos %.3f %.3f %.3f v %.3f %.3f %.3f %s%s%n", i, keys[i], yaws[i], p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.onGround ? "G" : "", p.collidedHorizontally ? "H" : "");
            }
        }
        for (Exit exit : pairs.values()) {
            if ((map.name(exit.from) + ">" + map.name(exit.to)).equals(pair) && !exit.elites.isEmpty()) {
                Hand hand = new Hand(new Random(1L));
                for (int i = 0; i < Math.min(2, exit.elites.size()); i++) {
                    System.out.println("TRACE ELITE miss " + exit.elites.get(i).miss + " at tick " + exit.elites.get(i).from.tick);
                    hand.traced = 0;
                    hand.play(exit.elites.get(i).from, exit, exit.elites.get(i));
                }
            }
        }
    }

    synchronized String told() {
        StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "flood nearest %.0f, %d places on %d, %.1fM ticks, exact %d asked %d landed %.2fM", nearest, stored, places.size(), work / 1.0e6, exacts, exactLands, exactWork / 1.0e6));
        List<Exit> worst = new ArrayList<Exit>(pairs.values());
        worst.sort((a, b) -> Long.compare(b.work, a.work));
        for (Exit exit : worst.subList(0, Math.min(8, worst.size()))) {
            out.append(String.format(java.util.Locale.ROOT, "%n      %s to %s: %d batches %d hits %.2fM, miss %.3f, left %.0f to %.0f", map.name(exit.from), map.name(exit.to), exit.batches, exit.hits, exit.work / 1.0e6, exit.elites.isEmpty() ? -1.0 : exit.elites.get(0).miss, exit.from.left, exit.to.left));
        }
        List<RouteChainMap.Node> near = new ArrayList<RouteChainMap.Node>(places.keySet());
        near.sort((a, b) -> Double.compare(a.left, b.left));
        for (RouteChainMap.Node node : near.subList(0, Math.min(3, near.size()))) {
            int soonest = Integer.MAX_VALUE;
            Place first = null;
            for (Place place : places.get(node)) {
                first = place.tick < soonest ? place : first;
                soonest = Math.min(soonest, place.tick);
            }
            StringBuilder way = new StringBuilder();
            for (Place at = first; at != null; at = at.before) {
                way.insert(0, " > " + at.tick + " " + map.name(at.node));
            }
            out.append("\n    CHAIN").append(way);
            out.append(String.format(java.util.Locale.ROOT, "%n    NEAR %s left %.0f, %d places from %d", map.name(node), node.left, places.get(node).size(), soonest));
            for (Exit exit : exits(node)) {
                out.append(String.format(java.util.Locale.ROOT, "%n      %s to %s: %d batches %d hits %.2fM, miss %.3f, %.0f ticks left %.0f, ran %d %.3f", map.name(exit.from), map.name(exit.to), exit.batches, exit.hits, exit.work / 1.0e6, exit.elites.isEmpty() ? -1.0 : exit.elites.get(0).miss, exit.ticks, exit.to.left, exit.ran, exit.ranMiss));
            }
        }
        return out.toString();
    }
}

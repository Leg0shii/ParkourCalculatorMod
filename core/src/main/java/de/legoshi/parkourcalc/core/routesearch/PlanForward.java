package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

final class PlanForward implements PlanReach.Landings {

    private static final double BOUNCES = 1000.0;
    private static final boolean TOGETHER = !"false".equals(System.getProperty("pkc.route.fallsTogether"));
    private static final int FALLS_PER_THREAD = 4;
    private static final double FASTEST = 0.5;
    private static final double CLIMBING = 0.12;

    final PlanMap map;
    volatile int firstGoalTick = PlanMap.NONE;
    private final PlanReach reach;
    final int limit;
    private final int threads;
    private final PlanCells[][] nodes;
    private final PlanBackward backward;
    private final PlanBackward direct;
    private final PlanBackward wading;
    final PlanClimbs climbs;
    private final PlanClimbs none;
    private final Map<PlanClimbs.Node, Drops> drops = new HashMap<PlanClimbs.Node, Drops>();
    private final PlanClimbs.Arrivals arrived = new PlanClimbs.Arrivals();
    private final List<Drops> open = new ArrayList<Drops>();
    private final Map<Integer, Map<List<Number>, PlanCells>> bounces = new HashMap<Integer, Map<List<Number>, PlanCells>>();
    private final BooleanSupplier stopped;
    private final Fallen shared;
    private final boolean[] stands;
    private final boolean[] holds;
    private final PlanMap falling;
    private final int furthest;
    private long extraWork;
    private double speed;
    private int next;

    PlanForward(PlanMap map, int limit, BooleanSupplier stopped) {
        this(map, limit, stopped, 1);
    }

    PlanForward(PlanMap map, int limit, BooleanSupplier stopped, int threads) {
        this(map, limit, stopped, threads, null, null, null);
    }

    PlanForward(PlanMap map, int limit, BooleanSupplier stopped, int threads, Fallen fallen, boolean[] stands, boolean[] holds) {
        this.shared = fallen;
        this.stands = stands;
        this.holds = holds;
        this.falling = fallen == null ? map : fallen.map;
        this.furthest = fallen == null ? limit : fallen.limit;
        this.map = map;
        this.threads = threads;
        this.stopped = stopped;
        this.limit = limit;
        this.climbs = new PlanClimbs(map);
        this.reach = new PlanReach(map, this, false);
        this.backward = new PlanBackward(map);
        this.direct = new PlanBackward(map);
        this.wading = new PlanBackward(map, backward);
        this.none = new PlanClimbs(map);
        this.nodes = new PlanCells[limit + 1][map.surfaces.length];
        if (map.start >= 0) {
            nodes[0][map.start] = map.origin();
        } else if (!map.origin.onGround) {
            reach.start(limit);
        }
    }

    synchronized long work() {
        return extraWork + reach.work() + backward.work() + direct.work() + wading.work();
    }

    int seekGoal() {
        while (firstGoalTick < 0 && next <= limit && !stopped.getAsBoolean()) {
            advance(next);
        }
        return firstGoalTick;
    }

    synchronized PlanCells[] reached(int tick) {
        advance(tick);
        return nodes[tick];
    }

    synchronized PlanCells[][] remaining(int target) {
        advance(target + PlanBackward.SPARE_TICKS);
        return backward.upTo(target, speed, nodes, climbs);
    }

    synchronized PlanCells[][] remainingByWater(int target) {
        PlanCells[][] whole = remaining(target);
        PlanCells[][] out = wading.upTo(target, speed, nodes, climbs);
        climbs.partOf(whole, out);
        return out;
    }

    synchronized PlanCells[][] remainingWithoutLadders(int target) {
        if (map.ladders.length == 0) {
            return remaining(target);
        }
        advance(target + PlanBackward.SPARE_TICKS);
        return direct.upTo(target, speed, nodes, none);
    }

    private synchronized void advance(int target) {
        for (; next <= Math.min(target, limit); next++) {
            arrive(next);
            for (Map.Entry<List<Number>, PlanCells> e : bounces.getOrDefault(next, Collections.<List<Number>, PlanCells>emptyMap()).entrySet()) {
                reach.bounce(e.getKey().get(0).intValue(), next, e.getValue(), e.getKey().get(1).doubleValue(), limit);
            }
            bounces.remove(next);
            for (int s = 0; s < map.surfaces.length; s++) {
                PlanCells cells = nodes[next][s];
                if (cells == null) {
                    continue;
                }
                speed = Math.max(speed, cells.speed);
                if (map.goals[s] && firstGoalTick < 0 && reach.within(cells, map.goalCells) != null) {
                    firstGoalTick = next;
                }
                if (next == limit) {
                    continue;
                }
                if (next == 0 && s == map.start && map.origin.motionY > PlanReach.BOUNCE) {
                    reach.bounce(s, 0, cells, map.origin.motionY, limit);
                    continue;
                }
                merge(s, next + 1, reach.stay(s, cells));
                reach.leave(s, next, cells, limit);
            }
        }
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        climbs.grabbed(leg, climb);
        arrived.add(climbs.node(climb), climb.touch);
        open(climb, cells.height);
        return false;
    }

    private void open(PlanReach.Climb climb, double height) {
        PlanClimbs.Node node = climbs.node(climb);
        if (!drops.containsKey(node)) {
            Drops made = new Drops(node, climb, height);
            drops.put(node, made);
            open.add(made);
        }
    }

    private void arrive(int tick) {
        List<Drops> fresh = new ArrayList<Drops>();
        for (Drops from : open) {
            if (!from.told && arrived.has(from.node, tick)) {
                fresh.add(from);
            }
        }
        for (Drops from : fresh) {
            if (!from.fallen) {
                together();
                break;
            }
        }
        for (Drops from : fresh) {
            from.tell();
        }
        for (int i = 0; i < open.size() && !stopped.getAsBoolean(); i++) {
            Drops from = open.get(i);
            if (!arrived.has(from.node, tick)) {
                continue;
            }
            for (Drop drop : from.all) {
                if (tick + drop.ticks <= limit && (stands == null || stands[drop.surface])) {
                    settle(drop.surface, tick + drop.ticks, drop.cells, drop.bounce, true);
                }
            }
            arrived.pass(from.node, tick);
        }
    }

    synchronized boolean meets(PlanCells a, PlanCells b) {
        return reach.within(a, b) != null;
    }

    synchronized int leastByLadder(double[] goal, double lowest) {
        int least = map.ladders.length == 0 ? Integer.MAX_VALUE : next;
        for (Drops at : open) {
            int tick = arrived.first(at.node);
            if (tick >= 0) {
                double[] from = map.ladders[at.node.ladder].column();
                double x = Math.max(0.0, Math.max(goal[0] - from[1], from[0] - goal[1]));
                double z = Math.max(0.0, Math.max(goal[2] - from[3], from[2] - goal[3]));
                double rise = lowest - PlanPool.level(at.node.height);
                least = Math.min(least, tick + (int) Math.max(Math.hypot(x, z) / FASTEST, rise / CLIMBING));
            }
        }
        return least;
    }

    private void together() {
        List<Drops> fresh = new ArrayList<Drops>();
        for (Drops from : open) {
            if (!from.fallen && !from.known()) {
                fresh.add(from);
            }
        }
        AtomicInteger at = new AtomicInteger();
        beside(() -> {
            for (int i = at.getAndIncrement(); i < fresh.size() && !stopped.getAsBoolean(); i = at.getAndIncrement()) {
                fresh.get(i).fall();
            }
        }, fresh.size() / FALLS_PER_THREAD);
        List<PlanFalls.Fall> falls = new ArrayList<PlanFalls.Fall>();
        for (Drops from : fresh) {
            falls.addAll(from.falls);
            from.falls.clear();
        }
        List<List<PlanFalls.Fall>> alike = PlanFalls.alike(falls);
        AtomicInteger group = new AtomicInteger();
        AtomicLong fallen = new AtomicLong();
        beside(() -> {
            PlanFalls together = new PlanFalls(falling, furthest);
            for (int i = group.getAndIncrement(); i < alike.size() && !stopped.getAsBoolean(); i = group.getAndIncrement()) {
                together.fall(alike.get(i));
            }
            fallen.addAndGet(together.work());
        }, alike.size());
        extraWork += fallen.get();
        for (Drops from : fresh) {
            from.all.sort(Comparator.<Drop>comparingInt(d -> d.ticks).thenComparingInt(d -> d.surface).thenComparingDouble(d -> d.bounce));
            if (shared != null && !stopped.getAsBoolean()) {
                shared.known.put(PlanClimbs.key(from.climb), from);
            }
        }
    }

    private void beside(Runnable falls, int most) {
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 1; i < Math.min(threads, most); i++) {
            Thread helper = new Thread(falls, "pkc-route-map-" + i);
            helper.setDaemon(true);
            helper.start();
            crew.add(helper);
        }
        falls.run();
        boolean interrupted = false;
        for (Thread helper : crew) {
            while (helper.isAlive()) {
                try {
                    helper.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    static final class Fallen {
        final PlanMap map;
        final int limit;
        private final Map<Long, Drops> known = new ConcurrentHashMap<Long, Drops>();

        Fallen(PlanMap map, int limit) {
            this.map = map;
            this.limit = limit;
        }
    }

    private static final class Drop {
        final int surface;
        final int ticks;
        final PlanCells cells;
        final double bounce;

        Drop(int surface, int ticks, PlanCells cells, double bounce) {
            this.surface = surface;
            this.ticks = ticks;
            this.cells = cells;
            this.bounce = bounce;
        }
    }

    private final class Drops implements PlanReach.Landings {
        final PlanClimbs.Node node;
        final List<Drop> all = new ArrayList<Drop>();
        final List<PlanFalls.Fall> falls = new ArrayList<PlanFalls.Fall>();
        private final Map<Long, Link> links = new LinkedHashMap<Long, Link>();
        private final PlanReach.Climb climb;
        private final double height;
        private boolean fallen;
        private boolean told;
        private long work;

        Drops(PlanClimbs.Node node, PlanReach.Climb climb, double height) {
            this.node = node;
            this.climb = climb;
            this.height = height;
        }

        boolean known() {
            Drops other = shared == null ? null : shared.known.get(PlanClimbs.key(climb));
            if (other != null) {
                all.addAll(other.all);
                links.putAll(other.links);
                fallen = true;
            }
            return other != null;
        }

        void fall() {
            fallen = true;
            for (double from : map.ladders[climb.ladder].wet() ? PlanPool.edges(climb.height) : new double[]{height}) {
                PlanReach fall = new PlanReach(falling, this, false);
                fall.climb(climb, from, furthest);
                work += fall.work();
            }
        }

        void tell() {
            told = true;
            extraWork += work;
            for (Drop drop : all) {
                if (stands == null || stands[drop.surface]) {
                    climbs.landed(node, drop.surface, drop.ticks);
                }
            }
            for (Link link : links.values()) {
                if (holds != null && !holds[link.climb.ladder]) {
                    continue;
                }
                climbs.chained(node, climbs.node(link.climb), link.ticks);
                open(link.climb, link.height);
            }
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            if (leg.climb == null) {
                return true;
            }
            Link link = links.computeIfAbsent(PlanClimbs.key(climb), k -> new Link(climb, cells.height));
            PlanTicks.set(link.ticks, climb.touch);
            return false;
        }

        @Override
        public boolean falls(PlanReach.Leg leg, PlanCells cells, int tick, double height) {
            if (!TOGETHER || map.pools.length > 0) {
                return false;
            }
            falls.add(new PlanFalls.Fall(leg, cells, tick, height, this));
            return true;
        }

        @Override
        public synchronized void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            for (Drop o : all) {
                if (o.surface == surface && o.ticks == tick && o.bounce == bounce) {
                    o.cells.add(cells);
                    return;
                }
            }
            all.add(new Drop(surface, tick, cells, bounce));
        }
    }

    private static final class Link {
        final PlanReach.Climb climb;
        final double height;
        final long[] ticks = PlanTicks.none();

        Link(PlanReach.Climb climb, double height) {
            this.climb = climb;
            this.height = height;
        }
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        settle(surface, tick, cells, bounce, false);
    }

    private void settle(int surface, int tick, PlanCells cells, double bounce, boolean shared) {
        if (tick > limit || stopped.getAsBoolean()) {
            return;
        }
        if (bounce > 0.0 && tick < limit) {
            Map<List<Number>, PlanCells> later = bounces.computeIfAbsent(tick, k -> new LinkedHashMap<List<Number>, PlanCells>());
            PlanCells known = later.putIfAbsent(Arrays.<Number>asList(surface, Math.round(bounce * BOUNCES) / BOUNCES), cells.copy());
            if (known != null) {
                known.add(cells);
            }
        }
        merge(surface, tick, shared && nodes[tick][surface] == null ? cells.copy() : cells);
    }

    private void merge(int surface, int tick, PlanCells cells) {
        if (cells == null || tick > limit) {
            return;
        }
        if (nodes[tick][surface] == null) {
            nodes[tick][surface] = cells;
        } else {
            nodes[tick][surface].add(cells);
        }
    }
}

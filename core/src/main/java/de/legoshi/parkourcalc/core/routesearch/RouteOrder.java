package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ForkJoinPool;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.IntStream;

final class RouteOrder {

    static final class Config {
        int target = 150;
        int runs = 8;
        int width = 3;
        int fill = 40;
        int late = 6;
        int most = 600;
        int hops = 5;
        int wishes = 3;
        double detour = 8.0;
        int ends = 200;
        int tuned = 24;
        double miss = 0.0025;
        int threads = 1;
        BooleanSupplier stopped = () -> false;
        Consumer<String> note = text -> { };
    }

    private static final int SHOWN = Integer.getInteger("pkc.order.shown", -1);
    private static final int LONGEST = 64;
    private static final int FALLS = 40;
    private static final double RUNG = 2.0;
    private static final double UNSOLVED = 100.0;
    private static final int TOUCHES = 4;
    private static final double SAME_GRIP = 8.0;
    private static final double SAME_FALL = 32.0;
    private static final double SAME_BOUNCE = 20.0;
    private static final double SAME_WAY = 0.85;
    private static final double SAME_STATE = 0.05;
    private static final double SAME_AHEAD = 0.02;

    private final RouteChainMap chain;
    private final PlanMap map;
    private final AABB goal;
    private final Config config;
    private final List<List<RouteChainMap.Node>> tiles = new ArrayList<List<RouteChainMap.Node>>();
    private final double[] least;
    private final long[] goalCells;
    private final List<List<RouteOrderLabel>> open = new ArrayList<List<RouteOrderLabel>>();
    private final Map<List<Object>, double[]> ahead = new HashMap<List<Object>, double[]>();
    private final Map<RouteChainMap.Node, double[][]> wishes = new ConcurrentHashMap<RouteChainMap.Node, double[][]>();
    private final Map<List<Object>, Integer> grips = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, Integer> drops = new ConcurrentHashMap<List<Object>, Integer>();
    private final Map<List<Object>, List<Fall>> falls = new ConcurrentHashMap<List<Object>, List<Fall>>();
    private final Map<List<Object>, Double> rungs = new HashMap<List<Object>, Double>();
    private final ConcurrentLinkedQueue<RouteOrderFlight> flights = new ConcurrentLinkedQueue<RouteOrderFlight>();
    final RouteOrderFlight.Scene scene;
    final int longest;
    final List<RouteOrderLabel> ends = new ArrayList<RouteOrderLabel>();
    final Map<String, RouteOrderLabel> nearly = new LinkedHashMap<String, RouteOrderLabel>();
    int tuned;
    private final Map<List<Object>, Integer> seen = new HashMap<List<Object>, Integer>();
    final Map<String, Integer> skipped = new LinkedHashMap<String, Integer>();
    double[][] known;
    int made;
    int cut;
    int landed;
    int kept;

    RouteOrder(RouteChainMap chain, AABB goal, Config config) {
        this.chain = chain;
        this.map = chain.map;
        this.goal = goal;
        this.config = config;
        this.goalCells = map.area(new double[]{goal.min.x, goal.max.x, goal.min.z, goal.max.z});
        this.scene = new RouteOrderFlight.Scene(map);
        this.longest = config.target + 1;
        this.least = new double[map.surfaces.length];
        Arrays.fill(least, Double.POSITIVE_INFINITY);
        for (int i = 0; i < map.surfaces.length; i++) {
            tiles.add(new ArrayList<RouteChainMap.Node>());
        }
        for (RouteChainMap.Node node : chain.nodes) {
            if (node.stands()) {
                tiles.get(node.surface).add(node);
                least[node.surface] = Math.min(least[node.surface], node.left);
            } else if (node.ladder >= 0) {
                rungs.put(Arrays.<Object>asList(node.ladder, Math.round(node.height * RUNG)), node.left);
            }
        }
        for (int t = 0; t <= config.target; t++) {
            open.add(new ArrayList<RouteOrderLabel>());
        }
    }

    void search() {
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            RouteOrderLabel start = new RouteOrderLabel(null, map.start, 0, 0, null, map.origin(), 0.0, false);
            start.x = new double[]{map.origin.posX};
            start.z = new double[]{map.origin.posZ};
            start.moveX = map.origin.motionX;
            start.moveZ = map.origin.motionZ;
            start.sprints = map.origin.jumpMovementFactor > 0.021F;
            grow(crew, Collections.singletonList(start));
            for (int t = 1; t <= config.target && ends.size() < config.ends && !config.stopped.getAsBoolean(); t++) {
                step(crew, t);
            }
        } finally {
            crew.shutdown();
        }
    }

    private List<double[]> goalRects() {
        return Collections.singletonList(new double[]{goal.min.x, goal.max.x, goal.min.z, goal.max.z});
    }

    int shortest() {
        int out = Integer.MAX_VALUE;
        for (RouteOrderLabel end : ends) {
            out = Math.min(out, end.tick);
        }
        for (RouteOrderLabel end : nearly.values()) {
            out = Math.min(out, end.tick);
        }
        return out;
    }

    void tune() {
        ForkJoinPool crew = new ForkJoinPool(config.threads);
        try {
            tune(crew);
        } finally {
            crew.shutdown();
        }
    }

    private void tune(ForkJoinPool crew) {
        Map<String, RouteOrderLabel> orders = new LinkedHashMap<String, RouteOrderLabel>(nearly);
        for (RouteOrderLabel end : ends) {
            orders.put(order(end), end);
        }
        List<RouteOrderLabel> sorted = new ArrayList<RouteOrderLabel>(orders.values());
        sorted.sort(Comparator.comparingDouble(l -> l.tick + UNSOLVED * Math.sqrt(l.miss)));
        List<RouteOrderLabel> all = sorted.subList(0, Math.min(config.tuned, sorted.size()));
        RouteOrderLabel[] best = new RouteOrderLabel[all.size()];
        int[] tried = new int[all.size()];
        run(crew, all.size(), i -> {
            best[i] = all.get(i);
            if (config.stopped.getAsBoolean()) {
                return;
            }
            RouteOrderFlight known = flights.poll();
            RouteOrderFlight flight = known == null ? new RouteOrderFlight(scene, longest) : known;
            RouteOrderTune tune = new RouteOrderTune(flight, goalRects(), config.miss * config.miss);
            tune.others = this::others;
            best[i] = tune.shortest(all.get(i), Math.max(0, config.target - all.get(i).tick));
            tried[i] = tune.tried;
            flights.add(flight);
        });
        ends.clear();
        for (int i = 0; i < best.length; i++) {
            tuned += tried[i];
            if (best[i].miss <= config.miss * config.miss) {
                ends.add(best[i]);
            }
        }
        ends.sort(Comparator.comparingInt(l -> l.tick));
    }

    List<RouteOrderLabel> others(RouteOrderLabel to) {
        List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        Leaving leaving = new Leaving(to.before);
        leaving.all = true;
        leaving.run = to.run;
        leaving.fly(to.before.cells);
        for (RouteOrderLabel way : leaving.out) {
            if (way.surface == to.surface && way.ends == to.ends && way.bounce == to.bounce) {
                out.add(way);
            }
        }
        return out;
    }

    private static List<Object> place(RouteOrderLabel label) {
        return Arrays.<Object>asList(label.node.id, Math.round(label.bounce * SAME_BOUNCE));
    }

    private void step(ForkJoinPool crew, int tick) {
        long t0 = System.nanoTime();
        int before = landed;
        List<RouteOrderLabel> all = open.set(tick, null);
        made += all.size();
        if (all.size() > config.most) {
            all.sort(Comparator.comparingDouble(l -> l.ends ? 0.0 : l.left));
            cut += all.size() - config.most;
            all = all.subList(0, config.most);
        }
        List<RouteOrderLabel> now = all;
        List<List<RouteOrderLabel>> lands = new ArrayList<List<RouteOrderLabel>>();
        for (int i = 0; i < now.size(); i++) {
            lands.add(new ArrayList<RouteOrderLabel>());
        }
        run(crew, now.size(), i -> land(now.get(i), lands.get(i)));
        Map<List<Object>, List<RouteOrderLabel>> places = new LinkedHashMap<List<Object>, List<RouteOrderLabel>>();
        for (int i = 0; i < now.size(); i++) {
            if (now.get(i).ends && lands.get(i).isEmpty()) {
                nearly.merge(order(now.get(i)), now.get(i), (a, b) -> b.miss < a.miss ? b : a);
            }
        }
        for (List<RouteOrderLabel> found : lands) {
            landed += found.isEmpty() ? 0 : 1;
            for (RouteOrderLabel label : found) {
                if (label.ends) {
                    ends.add(label);
                } else {
                    places.computeIfAbsent(place(label), k -> new ArrayList<RouteOrderLabel>()).add(label);
                }
            }
        }
        Set<RouteOrderLabel> next = new LinkedHashSet<RouteOrderLabel>();
        for (Map.Entry<List<Object>, List<RouteOrderLabel>> e : places.entrySet()) {
            int ways = wishes(e.getValue().get(0).node).length;
            double[] reached = ahead.computeIfAbsent(e.getKey(), k -> filled(ways));
            for (RouteOrderLabel label : e.getValue()) {
                if (label.follows) {
                    next.add(label);
                }
            }
            for (int way = 0; way < ways; way++) {
                keep(e.getValue(), way, reached, next);
            }
        }
        List<RouteOrderLabel> rest = new ArrayList<RouteOrderLabel>();
        for (Map.Entry<List<Object>, List<RouteOrderLabel>> e : places.entrySet()) {
            int first = seen.computeIfAbsent(e.getKey(), k -> tick);
            int taken = 0;
            for (RouteOrderLabel label : e.getValue()) {
                boolean fresh = tick <= first + config.late && taken < config.width && !next.contains(label);
                for (RouteOrderLabel other : next) {
                    fresh &= other.node != label.node || other.differs(label) > SAME_STATE;
                }
                for (RouteOrderLabel other : rest) {
                    fresh &= other.node != label.node || other.differs(label) > SAME_STATE;
                }
                if (fresh) {
                    rest.add(label);
                    taken++;
                }
            }
        }
        rest.sort(Comparator.comparingDouble(l -> tick - seen.get(place(l)) + l.left));
        for (int i = 0; i < rest.size() && next.size() < config.fill; i++) {
            next.add(rest.get(i));
        }
        kept += next.size();
        long t1 = System.nanoTime();
        grow(crew, new ArrayList<RouteOrderLabel>(next));
        for (RouteOrderLabel label : next) {
            config.note.accept(String.format(Locale.ROOT, "    %s at %.2f %.2f v %.3f %.3f bounce %.2f ahead %.2f left %.0f from %s", chain.name(label.node), label.x[tick], label.z[tick], label.moveX, label.moveZ, label.bounce, label.ahead[0], label.left, ticks(label)));
        }
        RouteOrderLabel near = null;
        for (int i = 0; i < now.size(); i++) {
            near = lands.get(i).isEmpty() && (near == null || now.get(i).miss < near.miss) ? now.get(i) : near;
        }
        if (near != null) {
            config.note.accept(String.format(Locale.ROOT, "    misses by %.3f: %s from%s", Math.sqrt(near.miss), chain.name(near.node), ticks(near)));
            if (tick == SHOWN) {
                RouteOrderFlight flight = flights.peek();
                flight.solve(near, config.hops, wishes(near.node)[0][0], wishes(near.node)[0][1], null, 1.0e9);
                config.note.accept(flight.text());
            }
        }
        if (!all.isEmpty()) {
            config.note.accept(String.format(Locale.ROOT, "%d: %d tried in %.2f s, %d land, %d kept, %d ends, leaving %.2f s", tick, all.size(), (t1 - t0) / 1.0e9, landed - before, next.size(), ends.size(), (System.nanoTime() - t1) / 1.0e9));
        }
    }

    private static List<Object> key(int ladder, double height) {
        return Arrays.<Object>asList(ladder, Math.round(height * SAME_GRIP));
    }

    private double rest(int ladder, double height) {
        long rung = (long) Math.floor(height * RUNG);
        double best = Double.POSITIVE_INFINITY;
        for (long at = rung - 1; at <= rung + 1; at++) {
            best = Math.min(best, rungs.getOrDefault(Arrays.<Object>asList(ladder, at), Double.POSITIVE_INFINITY));
        }
        return best;
    }

    private static final class Fall {
        final PlanReach.Leg leg;
        final int surface;
        final int ticks;
        final PlanCells cells;
        final double bounce;
        final int first;
        final int brushes;

        private Fall(PlanReach.Leg leg, int surface, int ticks, PlanCells cells, double bounce, int first, int brushes) {
            this.first = first;
            this.brushes = brushes;
            this.leg = leg;
            this.surface = surface;
            this.ticks = ticks;
            this.cells = cells;
            this.bounce = bounce;
        }
    }

    private List<Fall> fall(PlanReach.Leg leg, int ladder, double height, double motion) {
        List<Fall> out = new ArrayList<Fall>();
        PlanCells strip = map.strip(ladder, height);
        fall(leg, strip, height, motion, 0, 0, 0, out);
        PlanReach reach = new PlanReach(map, null, false);
        PlanCells inside = strip == null ? null : reach.within(reach.moved(strip, 1.0, PlanReach.SLIDE, height), map.columns[ladder]);
        double y = height;
        double vy = motion;
        int first = 0;
        int brushes = 0;
        for (int t = 0; t < FALLS && inside != null && map.ladders[ladder].spans(y); t++) {
            double move = PlanReach.settled(vy);
            if (move < -PlanReach.SLIDE) {
                first = brushes == 0 ? t : first;
                brushes++;
                move = -PlanReach.SLIDE;
            }
            y += move;
            vy = PlanReach.falling(move);
            if (brushes > 0) {
                fall(leg, inside, y, vy, t + 1, first, brushes, out);
            }
        }
        return out;
    }

    private void fall(PlanReach.Leg leg, PlanCells cells, double height, double motion, int after, int first, int brushes, List<Fall> out) {
        new PlanReach(map, new PlanReach.Landings() {
            @Override
            public boolean wants(int contact, int tick) {
                return contact >= 0 && least[contact] < Double.POSITIVE_INFINITY;
            }

            @Override
            public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
                return false;
            }

            @Override
            public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
                out.add(new Fall(leg, surface, after + tick, cells, bounce, first, brushes));
            }
        }, false).fly(leg, cells, 0, height, motion, 0.0, FALLS);
    }

    interface Piece {
        void at(int i);
    }

    static void run(ForkJoinPool crew, int pieces, Piece piece) {
        crew.submit(() -> IntStream.range(0, pieces).parallel().forEach(piece::at)).join();
    }

    private void grow(ForkJoinPool crew, List<RouteOrderLabel> from) {
        List<Leaving> found = new ArrayList<Leaving>();
        for (RouteOrderLabel label : from) {
            found.add(new Leaving(label));
        }
        run(crew, found.size(), i -> found.get(i).go());
        for (Leaving leaving : found) {
            for (RouteOrderLabel label : leaving.out) {
                open.get(label.tick).add(label);
            }
            leaving.odd.forEach((k, v) -> skipped.merge(k, v, Integer::sum));
        }
    }

    private static double[] filled(int n) {
        double[] out = new double[n];
        Arrays.fill(out, Double.NEGATIVE_INFINITY);
        return out;
    }

    private void keep(List<RouteOrderLabel> found, int way, double[] reached, Set<RouteOrderLabel> next) {
        found.sort(Comparator.comparingDouble(l -> -l.ahead[way]));
        double before = reached[way];
        double last = Double.POSITIVE_INFINITY;
        int taken = 0;
        for (RouteOrderLabel label : found) {
            if (label.ahead[way] <= before + SAME_AHEAD || taken == config.width) {
                break;
            }
            if (last - label.ahead[way] >= SAME_AHEAD) {
                last = label.ahead[way];
                taken++;
                next.add(label);
            }
        }
        reached[way] = Math.max(before, found.get(0).ahead[way]);
    }

    private double[][] wishes(RouteChainMap.Node node) {
        return wishes.computeIfAbsent(node, this::directions);
    }

    private double[][] directions(RouteChainMap.Node node) {
        List<RouteChainMap.Hop> hops = new ArrayList<RouteChainMap.Hop>(node.hops.values());
        hops.removeIf(hop -> hop.to == node || hop.ticks + hop.to.left > node.left + config.detour);
        hops.sort(Comparator.comparingDouble((RouteChainMap.Hop hop) -> hop.ticks + hop.to.left).thenComparingInt(hop -> hop.to.id));
        List<double[]> out = new ArrayList<double[]>();
        for (RouteChainMap.Hop hop : hops) {
            double dx = hop.to.x - node.x;
            double dz = hop.to.z - node.z;
            double away = Math.hypot(dx, dz);
            boolean fresh = away > 1.0e-9 && out.size() < config.wishes;
            for (double[] known : out) {
                fresh &= (known[0] * dx + known[1] * dz) / away < SAME_WAY;
            }
            if (fresh) {
                out.add(new double[]{dx / away, dz / away});
            }
        }
        return out.isEmpty() ? new double[][]{{0.0, 0.0}} : out.toArray(new double[0][]);
    }

    private void land(RouteOrderLabel label, List<RouteOrderLabel> out) {
        RouteOrderFlight known = flights.poll();
        RouteOrderFlight flight = known == null ? new RouteOrderFlight(scene, longest) : known;
        try {
            if (label.ends) {
                if (flight.solve(label, Integer.MAX_VALUE, 0.0, 0.0, goalRects(), config.miss)) {
                    out.add(label);
                }
                follow(label, flight);
                return;
            }
            RouteChainMap.Node first = label.node;
            RouteOrderLabel to = label;
            for (double[] wish : wishes(first)) {
                boolean lands = flight.solve(to, config.hops, wish[0], wish[1], null, config.miss);
                follow(to, flight);
                if (!lands) {
                    return;
                }
                double x = to.x[to.tick];
                double z = to.z[to.tick];
                to.node = tile(to.surface, x, z);
                to.left = to.node.left;
                double[][] ways = wishes(to.node);
                to.ahead = new double[ways.length];
                for (int i = 0; i < ways.length; i++) {
                    to.ahead[i] = ways[i][0] * (x - to.node.x + RouteOrderFlight.AHEAD * to.moveX) + ways[i][1] * (z - to.node.z + RouteOrderFlight.AHEAD * to.moveZ);
                }
                out.add(to);
                to = new RouteOrderLabel(label.before, label.surface, label.tick, label.run, label.leg, label.cells, label.bounce, false).like(label);
            }
        } finally {
            flights.add(flight);
        }
    }

    private void follow(RouteOrderLabel label, RouteOrderFlight flight) {
        if (known != null && label.before.follows) {
            config.note.accept(String.format(Locale.ROOT, "AFTER %d%s miss %.4f %s to %s", label.tick, ticks(label), Math.sqrt(label.miss), flight.broken(), chain.name(label.node)));
        }
        String rows = known == null || label.before.before != null && !label.before.follows ? null : flight.against(known);
        if (rows != null) {
            label.follows = !rows.startsWith("!");
            config.note.accept(String.format(Locale.ROOT, "FOLLOWS %d%s%s miss %.4f%s", label.tick, label.ends ? " end" : "", ticks(label), Math.sqrt(label.miss), rows));
        }
    }

    private RouteChainMap.Node tile(int surface, double x, double z) {
        RouteChainMap.Node out = chain.on(surface, x, z);
        return out;
    }

    private final class Leaving implements PlanReach.Landings {
        final RouteOrderLabel from;
        final List<RouteOrderLabel> out = new ArrayList<RouteOrderLabel>();
        final Map<String, Integer> odd = new HashMap<String, Integer>();
        private int run;
        private boolean all;

        private Leaving(RouteOrderLabel from) {
            this.from = from;
        }

        private int limit() {
            return Math.min(LONGEST, config.target - from.tick - run);
        }

        void go() {
            if (from.surface >= 0 && from.bounce <= 0.0) {
                PlanCells cells = from.cells;
                for (run = 0; run <= config.runs && cells != null && from.tick + run + from.left <= config.target; run++) {
                    fly(cells);
                    cells = map.surfaces[from.surface].bouncy ? null : new PlanReach(map, this, false).stay(from.surface, cells);
                }
                return;
            }
            fly(from.cells);
        }

        private void fly(PlanCells cells) {
            if (from.surface < 0) {
                new PlanReach(map, this, false).start(limit());
                return;
            }
            if (from.bounce > 0.0) {
                new PlanReach(map, this, false).bounce(from.surface, 0, from.cells, from.bounce, limit());
                return;
            }
            new PlanReach(map, this, false).leave(from.surface, 0, cells, limit());
        }

        private boolean odd(String name, boolean yes) {
            if (yes) {
                odd.merge(name, 1, Integer::sum);
            }
            return yes;
        }

        @Override
        public boolean wants(int contact, int tick) {
            return contact < 0 || from.tick + run + tick + least[contact] <= config.target;
        }

        @Override
        public boolean falls(PlanReach reach, PlanReach.Leg leg, PlanCells cells, int tick, double height, double motion) {
            PlanReach.Climb climb = leg.climb;
            if (odd("across", climb.across) || odd("kick", climb.kicks != 0)) {
                return true;
            }
            int ladder = RouteOrderFlight.on(climb, climb.release);
            int at = from.tick + run + tick;
            if (at + rest(ladder, height) > config.target || !all && drops.merge(key(ladder, height), at, Math::min) + TOUCHES <= at) {
                return true;
            }
            for (Fall fall : falls.computeIfAbsent(Arrays.<Object>asList(ladder, Math.round(height * SAME_FALL), Math.round(motion * SAME_FALL)), k -> fall(leg, ladder, height, motion))) {
                PlanReach.Leg to = fall.leg.bumped() ? leg.under(fall.leg.roof) : leg;
                for (int i = 0; i < fall.brushes; i++) {
                    to = to.brushing(ladder, tick + fall.first + i);
                }
                land(fall.leg.floor >= 0 ? to.over(fall.leg.floor) : to, fall.surface, tick + fall.ticks, fall.cells, fall.bounce);
            }
            return true;
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            if (leg.climb != null || map.ladders[climb.ladder].wet()) {
                return false;
            }
            int at = from.tick + run + climb.touch;
            return at + rest(climb.ladder, cells.height) <= config.target && (all || grips.merge(key(climb.ladder, cells.height), at, Math::min) + TOUCHES > at);
        }

        @Override
        public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            if (odd("roof", leg.floor == PlanHop.ROOF) || odd("corner", leg.floor <= PlanHop.LEG) || odd("vault", leg.floor == PlanVault.LEG)) {
                return;
            }
            int at = from.tick + run + tick;
            RouteChainMap.Node best = null;
            for (RouteChainMap.Node node : tiles.get(surface)) {
                if ((best == null || node.left < best.left) && cells.meets(node.cells)) {
                    best = node;
                }
            }
            if (best == null) {
                return;
            }
            if (map.surfaces[surface].height >= goal.min.y - PlanReach.SAME && map.surfaces[surface].height <= goal.max.y + PlanReach.SAME && within(cells)) {
                add(new RouteOrderLabel(from, surface, at, run, leg, cells, bounce, true), best);
            }
            if (at + best.left <= config.target && best.left > 0.0) {
                add(new RouteOrderLabel(from, surface, at, run, leg, cells, bounce, false), best);
            }
        }

        private void add(RouteOrderLabel label, RouteChainMap.Node node) {
            label.node = node;
            label.left = node.left;
            out.add(label);
        }

        private boolean within(PlanCells cells) {
            for (int z = cells.low; z <= cells.high; z++) {
                for (int w = cells.west; w <= cells.east; w++) {
                    if ((cells.bits[cells.row(z) + w] & goalCells[z * map.words + w]) != 0L) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    String order(RouteOrderLabel label) {
        StringBuilder out = new StringBuilder();
        for (RouteOrderLabel at : label.chain()) {
            PlanReach.Climb climb = at.leg.climb;
            if (climb != null) {
                PlanLadder l = map.ladders[climb.ladder];
                out.append(String.format(Locale.ROOT, " L(%d %.1f %d)", l.x, PlanReach.height(climb.height, map), l.z));
            }
            out.append(' ').append(chain.name(at.node));
        }
        return out.toString();
    }

    String ticks(RouteOrderLabel label) {
        StringBuilder out = new StringBuilder();
        for (RouteOrderLabel at : label.chain()) {
            out.append(at.run > 0 ? " r" + at.run : "").append(' ').append(at.leg.exit.name().charAt(0));
            if (at.leg.climb != null) {
                out.append("l").append(at.leaves() + at.leg.climb.touch).append('-').append(at.leaves() + at.leg.climb.release).append(at.leg.brushed == 0L ? "" : "b" + Long.bitCount(at.leg.brushed)).append(' ');
            }
            for (RouteOrderLabel.Bump bump : at.bumps) {
                out.append("w").append(at.leaves() + bump.tick).append(' ');
            }
            out.append(at.tick);
        }
        return out.toString();
    }

    long rounds() {
        long out = 0L;
        for (RouteOrderFlight flight : flights) {
            out += flight.rounds();
        }
        return out;
    }

    long solves() {
        long out = 0L;
        for (RouteOrderFlight flight : flights) {
            out += flight.solved;
        }
        return out;
    }
}

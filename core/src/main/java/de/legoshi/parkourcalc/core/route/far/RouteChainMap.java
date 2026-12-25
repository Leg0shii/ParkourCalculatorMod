package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.near.PlanCells;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.route.near.PlanLift;
import de.legoshi.parkourcalc.core.route.near.PlanMap;
import de.legoshi.parkourcalc.core.route.near.PlanOrders;
import de.legoshi.parkourcalc.core.route.near.PlanPool;
import de.legoshi.parkourcalc.core.route.near.PlanReach;
import de.legoshi.parkourcalc.core.route.near.PlanStop;
import de.legoshi.parkourcalc.core.route.near.PlanSurface;
import de.legoshi.parkourcalc.core.route.near.PlanTimed;
import de.legoshi.parkourcalc.core.route.near.WindowScene;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

final class RouteChainMap {

    static final class Node {
        int id;
        final int surface;
        final int ladder;
        final double height;
        final PlanCells cells;
        final double x;
        final double z;
        final Map<Node, Hop> hops = new HashMap<Node, Hop>();
        final List<Hop> back = new ArrayList<Hop>();
        boolean opened;
        double left = Double.POSITIVE_INFINITY;
        double bounce;
        int part;
        final Map<Integer, Double> wants = new ConcurrentHashMap<Integer, Double>();

        Node(int id, int surface, int ladder, double height, PlanCells cells, double x, double z) {
            this.cells = cells;
            this.x = x;
            this.z = z;
            this.id = id;
            this.surface = surface;
            this.ladder = ladder;
            this.height = height;
        }

        boolean stands() {
            return surface >= 0;
        }
    }

    static final class Hop {
        final Node from;
        final Node to;
        final int ticks;
        double bounce;
        double wet;
        int bathed;
        final boolean swims;

        private Hop(Node from, Node to, int ticks, boolean swims) {
            this.swims = swims;
            this.from = from;
            this.to = to;
            this.ticks = ticks;
            this.bathed = swims ? ticks : 0;
        }
    }

    private static final double SIDE = 14.0;
    private static final double DRIFTS_SIDE = 4.0;
    private static final double DRIFTS = 10.0;
    private static final double BELOW = 12.0;
    private static final double ABOVE = 6.0;
    private static final int LONGEST = 64;
    private static final int PERCH_ROUNDS = 3;
    private static final double RUNNING = 0.36;
    private static final double RUNG = 2.0;
    private static final double HIGHER = 0.05;
    private static final double TILE = 30.0;
    private static final double WALKING = 0.3;
    private static final double INSIDE = 0.05;
    private static final double FASTEST = 0.6;
    private static final double RISING = 0.4;
    private static final double FALLING = 0.08;
    private static final int SPARE = 60;
    private static final int ROUND = 16;
    private static final double JUMP = 0.42;
    private static final int STEPS = 12;
    private static final double POOL_NEAR = 6.0;
    private static final double POOL_ABOVE = 2.65;
    private static final double POOL_BELOW = 24.0;
    private static final int SWIM_GAIN = 12;
    private static final long HIGHEST = 1_000_000L;
    private static final int KICK_STEP = 10;
    private static final double KICKED = 0.25;
    private static final double SAME_KICK = 0.2;
    private static final int LATER_KICK = 8;
    private static final double LEVEL = 0.01;

    private final ForkJoinPool crew;
    final PlanMap map;
    final Node start;
    final List<Node> nodes = new ArrayList<Node>();
    private final List<List<Node>> stands = new ArrayList<List<Node>>();
    private final Map<Long, Node> grips = new HashMap<Long, Node>();
    private final AABB goal;
    List<Node> aims;
    private int parts;
    private PlanMap wet;
    private double shallow;
    private final FastWorld world;
    private final Map<Long, Swum> kicked = new ConcurrentHashMap<Long, Swum>();
    private final Map<Long, Integer> kickNumbers = new HashMap<Long, Integer>();
    private final Map<Long, Integer> landNumbers = new HashMap<Long, Integer>();
    private final List<Long> kickKeys = new ArrayList<Long>();
    private final List<Long> landKeys = new ArrayList<Long>();

    static RouteChainMap withPerches(FastWorld world, FastWorld[] timeline, FastPlayer origin, List<AABB> places, int threads, BooleanSupplier stopped) {
        RouteChainMap out = new RouteChainMap(world, timeline, origin, places, Collections.<PlanSurface>emptyList(), threads, stopped);
        List<PlanSurface> all = new ArrayList<PlanSurface>();
        for (int i = 0; i < PERCH_ROUNDS && !out.lands() && !stopped.getAsBoolean(); i++) {
            BitSet reached = out.reachedTops();
            List<PlanSurface> more = PlanLift.between(out.map.tops(), reached, out.map.blocks, out.map.effects.jump);
            all.addAll(more);
            RouteChainMap next = more.isEmpty() ? out : new RouteChainMap(world, timeline, origin, places, all, threads, stopped);
            if (more.isEmpty() || next.reachedTops().cardinality() <= reached.cardinality()) {
                break;
            }
            out = next;
        }
        return out;
    }

    private BitSet reachedTops() {
        double[] there = distances();
        BitSet out = new BitSet();
        for (Node node : nodes) {
            if (node.stands() && !map.surfaces[node.surface].perch && there[node.id] < Double.POSITIVE_INFINITY) {
                out.set(node.surface);
            }
        }
        return out;
    }

    private boolean lands() {
        double[] there = distances();
        List<Node> on = on(goal);
        return on.isEmpty() || on.stream().anyMatch(node -> there[node.id] < Double.POSITIVE_INFINITY);
    }

    private RouteChainMap(FastWorld world, FastWorld[] timeline, FastPlayer origin, List<AABB> places, List<PlanSurface> perches, int threads, BooleanSupplier stopped) {
        this.world = world;
        this.goal = places.get(places.size() - 1);
        this.crew = new ForkJoinPool(Math.max(1, threads));
        try {
            AABB area = around(origin, places);
            PlanTimed timed = timeline != null ? PlanTimed.of(world, timeline, timeline.length, origin, area) : null;
            this.map = crew.submit(() -> new PlanMap(world, timed, origin, area, false, 0, 0, false, false, perches, goal, PlanStop.NEVER).atAnyTick()).join();
            this.wet = swimming();
            this.shallow = wet == null ? 0.0 : Arrays.stream(wet.pools).mapToDouble(pool -> pool.low - WindowScene.BODY).min().orElse(0.0);
            this.start = add(new Node(0, PlanMap.NONE, PlanMap.NONE, origin.posY, null, origin.posX, origin.posZ));
            for (List<List<Node>> tiled : crew.submit(() -> PlanLift.each(map.surfaces.length).mapToObj(this::tile).collect(Collectors.toList())).join()) {
                stands.add(new ArrayList<Node>());
                for (List<Node> part : tiled) {
                    parts++;
                    for (Node node : part) {
                        node.part = parts;
                        node.id = nodes.size();
                        stands.get(node.surface).add(add(node));
                    }
                }
            }
            List<Node> ends = ends(goal);
            List<Node> open = Collections.singletonList(start);
            if (origin.inWeb) {
                drift(origin);
            }
            while (!open.isEmpty() && !stopped.getAsBoolean()) {
                grow(open, stopped);
                open = nearest(ends);
            }
        } finally {
            crew.shutdown();
        }
        kicked.clear();
        wet = null;
    }

    private PlanMap swimming() {
        PlanMap out = PlanPool.collect(world, map.low, map.high).isEmpty() ? null : map.wet();
        return out == null || out.pools.length == 0 ? null : out;
    }

    private boolean bathes(Node node) {
        boolean flies = node == start && map.start < 0;
        if (wet == null || !node.stands() && !flies && node.ladder < 0) {
            return false;
        }
        for (PlanPool pool : wet.pools) {
            if (node.height > pool.low - POOL_ABOVE && node.height < pool.high + POOL_BELOW) {
                double x = Math.max(pool.west, Math.min(pool.east + 1.0, node.x));
                double z = Math.max(pool.north, Math.min(pool.south + 1.0, node.z));
                double[] at = !node.stands() ? new double[]{node.x, node.z} : map.nearest(node.cells, null, x, z);
                if (Far.of(at[0] - Math.max(pool.west, Math.min(pool.east + 1.0, at[0])), at[1] - Math.max(pool.north, Math.min(pool.south + 1.0, at[1]))) < POOL_NEAR) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<Node> reachable(AABB at) {
        List<Node> out = ends(at);
        double[] there = distances();
        List<Node> near = out.stream().allMatch(node -> there[node.id] == Double.POSITIVE_INFINITY) ? closest(at, there) : out;
        return near.isEmpty() ? out : near;
    }

    private List<Node> closest(AABB at, double[] there) {
        List<Node> out = new ArrayList<Node>();
        double least = Double.POSITIVE_INFINITY;
        for (Node node : nodes) {
            if (node.stands() && there[node.id] < Double.POSITIVE_INFINITY) {
                double off = off(node, at);
                if (off < least - PlanReach.SAME) {
                    out.clear();
                }
                if (off < least + PlanReach.SAME) {
                    out.add(node);
                    least = Math.min(least, off);
                }
            }
        }
        return out;
    }

    private double off(Node node, AABB at) {
        double[] near = map.nearest(node.cells, null, (at.min.x + at.max.x) / 2.0, (at.min.z + at.max.z) / 2.0);
        double x = Math.max(0.0, Math.max(at.min.x - near[0], near[0] - at.max.x));
        double y = Math.max(0.0, Math.max(at.min.y - node.height, node.height - at.max.y));
        double z = Math.max(0.0, Math.max(at.min.z - near[1], near[1] - at.max.z));
        return Far.of(Far.of(x, z), y);
    }

    private List<Node> ends(AABB at) {
        List<Node> out = on(at);
        return out.isEmpty() ? closest(at, new double[nodes.size()]) : out;
    }

    private List<Node> on(AABB at) {
        PlanCells cells = new PlanCells(0, map.rows - 1, 0, map.words - 1);
        cells.bits = map.area(new double[]{at.min.x, at.max.x, at.min.z, at.max.z});
        List<Node> out = new ArrayList<Node>();
        for (Node node : nodes) {
            if (node.stands() && node.height >= at.min.y - PlanReach.SAME && node.height <= at.max.y + PlanReach.SAME && meets(node.cells, cells)) {
                out.add(node);
            }
        }
        return out;
    }

    private List<Node> nearest(List<Node> ends) {
        double[] there = distances();
        double most = Double.POSITIVE_INFINITY;
        for (Node node : ends) {
            most = Math.min(most, there[node.id] + SPARE);
        }
        double least = Double.POSITIVE_INFINITY;
        for (Node node : nodes) {
            there[node.id] = node.opened ? Double.POSITIVE_INFINITY : there[node.id] + rest(node);
            least = Math.min(least, there[node.id]);
        }
        List<Node> out = new ArrayList<Node>();
        for (Node node : nodes) {
            if (there[node.id] < Double.POSITIVE_INFINITY && there[node.id] <= Math.min(most, least + ROUND)) {
                out.add(node);
            }
        }
        return out;
    }

    private double rest(Node node) {
        double x = Math.max(0.0, Math.max(goal.min.x - node.x, node.x - goal.max.x));
        double z = Math.max(0.0, Math.max(goal.min.z - node.z, node.z - goal.max.z));
        double climb = (goal.min.y - node.height) / RISING;
        double fall = Math.sqrt(Math.max(0.0, node.height - goal.max.y) * 2.0 / FALLING);
        return Math.max(Far.of(x, z) / FASTEST, Math.max(climb, fall));
    }

    private static AABB around(FastPlayer origin, List<AABB> places) {
        double[] low = {origin.posX, origin.posY, origin.posZ};
        double[] high = low.clone();
        for (AABB p : places) {
            low = new double[]{Math.min(low[0], p.min.x), Math.min(low[1], p.min.y), Math.min(low[2], p.min.z)};
            high = new double[]{Math.max(high[0], p.max.x), Math.max(high[1], p.max.y), Math.max(high[2], p.max.z)};
        }
        return new AABB(new Vec3dCore(low[0] - SIDE, low[1] - BELOW, low[2] - SIDE), new Vec3dCore(high[0] + SIDE, high[1] + ABOVE, high[2] + SIDE));
    }

    private Node add(Node node) {
        nodes.add(node);
        return node;
    }

    Node on(int surface, double x, double z) {
        Node best = null;
        double least = Double.MAX_VALUE;
        for (Node node : surface < 0 ? new ArrayList<Node>() : stands.get(surface)) {
            double[] at = map.nearest(node.cells, null, x, z);
            double d = Far.of(at[0] - x, at[1] - z);
            if (d < least) {
                least = d;
                best = node;
            }
        }
        return best;
    }

    private List<List<Node>> tile(int surface) {
        List<List<Node>> out = new ArrayList<List<Node>>();
        PlanCells left = whole(surface);
        PlanCells part = left == null ? null : new PlanCells(left.low, left.high, left.west, left.east);
        for (int i = 0; left != null && i < left.size(); i++) {
            while (left.bits[i] != 0L) {
                out.add(part(surface, part, flood(left, part, i)));
            }
        }
        return out;
    }

    private static int[] flood(PlanCells left, PlanCells part, int first) {
        int wide = left.width();
        int[] at = new int[64];
        long[] from = new long[64];
        int[] box = {Integer.MAX_VALUE, -1, Integer.MAX_VALUE, -1};
        int n = 1;
        at[0] = first;
        from[0] = Long.lowestOneBit(left.bits[first]);
        while (n > 0) {
            int i = at[--n];
            long found = run(from[n], left.bits[i]);
            if (found == 0L) {
                continue;
            }
            left.bits[i] &= ~found;
            part.bits[i] |= found;
            int row = i / wide;
            int word = i % wide;
            box = new int[]{Math.min(box[0], row), Math.max(box[1], row),
                    Math.min(box[2], word * 64 + Long.numberOfTrailingZeros(found)), Math.max(box[3], word * 64 + 63 - Long.numberOfLeadingZeros(found))};
            if (n + 4 > at.length) {
                at = Arrays.copyOf(at, 2 * at.length);
                from = Arrays.copyOf(from, at.length);
            }
            for (int k = 0; k < 4; k++) {
                boolean inside = k == 0 ? row > 0 : k == 1 ? i + wide < left.size() : k == 2 ? word > 0 : word + 1 < wide;
                at[n] = i + (k == 0 ? -wide : k == 1 ? wide : k == 2 ? -1 : 1);
                from[n] = !inside ? 0L : left.bits[at[n]] & (k < 2 ? found : k == 2 ? found << 63 : found >>> 63);
                n += from[n] != 0L ? 1 : 0;
            }
        }
        return box;
    }

    private static long run(long from, long open) {
        long out = from & open;
        for (long more = out; more != 0L; out |= more) {
            more = (out << 1 | out >>> 1) & open & ~out;
        }
        return out;
    }

    private List<Node> part(int surface, PlanCells all, int[] box) {
        int deep = box[1] - box[0] + 1;
        int wide = box[3] - box[2] + 1;
        int acrossX = Math.max(1, (int) Math.round(wide / TILE));
        int acrossZ = Math.max(1, (int) Math.round(deep / TILE));
        Map<Integer, Node> made = new HashMap<Integer, Node>();
        for (int i = 0; i < acrossX * acrossZ; i++) {
            int tx = i % acrossX;
            int tz = i / acrossX;
            Node node = tile(surface, all, new int[]{box[0] + first(tz, acrossZ, deep), box[0] + first(tz + 1, acrossZ, deep) - 1,
                    box[2] + first(tx, acrossX, wide), box[2] + first(tx + 1, acrossX, wide) - 1});
            if (node != null) {
                made.put(i, node);
            }
        }
        for (int z = box[0]; z <= box[1]; z++) {
            Arrays.fill(all.bits, z * all.width() + (box[2] >> 6), z * all.width() + (box[3] >> 6) + 1, 0L);
        }
        for (Map.Entry<Integer, Node> e : made.entrySet()) {
            int tx = e.getKey() % acrossX;
            link(e.getValue(), tx + 1 < acrossX ? made.get(e.getKey() + 1) : null);
            link(e.getValue(), made.get(e.getKey() + acrossX));
        }
        return new ArrayList<Node>(made.values());
    }

    private static int first(int tile, int across, int size) {
        return (tile * size + across - 1) / across;
    }

    private Node tile(int surface, PlanCells all, int[] box) {
        RunGroup.check();
        int[] hit = {Integer.MAX_VALUE, -1, Integer.MAX_VALUE, -1};
        long count = 0L;
        long x = 0L;
        long z = 0L;
        long[] bits = new long[(box[1] - box[0] + 1) * all.width()];
        for (int row = box[0]; row <= box[1]; row++) {
            for (int word = box[2] >> 6; word <= box[3] >> 6; word++) {
                long here = all.bits[row * all.width() + word] & -1L << Math.max(0, box[2] - word * 64) & -1L >>> 63 - Math.min(63, box[3] - word * 64);
                bits[(row - box[0]) * all.width() + word] = here;
                if (here != 0L) {
                    hit = new int[]{Math.min(hit[0], row), row, Math.min(hit[2], word), Math.max(hit[3], word)};
                }
                for (long left = here; left != 0L; left &= left - 1L) {
                    x += word * 64 + Long.numberOfTrailingZeros(left);
                    z += all.low + row;
                    count++;
                }
            }
        }
        if (count == 0L) {
            return null;
        }
        PlanCells cells = new PlanCells(all.low + hit[0], all.low + hit[1], hit[2], hit[3]);
        for (int row = hit[0]; row <= hit[1]; row++) {
            System.arraycopy(bits, (row - box[0]) * all.width() + hit[2], cells.bits, (row - hit[0]) * cells.width(), cells.width());
        }
        cells.speed = RUNNING;
        cells.height = map.surfaces[surface].height;
        double[] middle = map.nearest(cells, null, map.x((double) x / count), map.z((double) z / count));
        return new Node(0, surface, PlanMap.NONE, cells.height, cells, middle[0], middle[1]);
    }

    private void link(Node a, Node b) {
        if (b != null) {
            int ticks = (int) Math.ceil(Far.of(a.x - b.x, a.z - b.z) / WALKING);
            hop(a, b, ticks, false);
            hop(b, a, ticks, false);
        }
    }

    private void hop(Node a, Node b, int ticks, boolean swims) {
        Hop known = a.hops.get(b);
        if (swims && known != null) {
            known.bathed = known.bathed == 0 ? ticks : Math.min(known.bathed, ticks);
        }
        if (a != b && (known == null || known.ticks > (swims ? ticks + SWIM_GAIN : ticks))) {
            Hop hop = new Hop(a, b, ticks, swims);
            hop.bathed = swims ? ticks : known == null ? 0 : known.bathed;
            hop.bounce = known == null ? 0.0 : known.bounce;
            hop.wet = known == null ? 0.0 : known.wet;
            a.hops.put(b, hop);
            int place = known == null ? -1 : b.back.indexOf(known);
            if (place < 0) {
                b.back.add(hop);
            } else {
                b.back.set(place, hop);
            }
        }
    }

    private void drift(FastPlayer origin) {
        for (Node node : nodes) {
            double off = Far.of(node.x - origin.posX, node.z - origin.posZ);
            if (node.stands() && off < DRIFTS_SIDE && node.height < origin.posY + PlanReach.STEP && node.height > origin.posY - BELOW) {
                hop(start, node, (int) (DRIFTS + off / WALKING), false);
            }
        }
    }

    private void grow(List<Node> open, BooleanSupplier stopped) {
        List<Seen> seen = new ArrayList<Seen>();
        List<Seen> swum = new ArrayList<Seen>();
        for (Node node : open) {
            node.opened = true;
            seen.add(new Seen());
            swum.add(bathes(node) ? new Seen() : null);
        }
        IntStream.range(0, 2 * open.size()).mapToObj(i -> crew.submit(() -> {
            if (i < open.size() && !stopped.getAsBoolean()) {
                look(open.get(i), seen.get(i));
            } else if (i >= open.size() && swum.get(i - open.size()) != null && !stopped.getAsBoolean()) {
                swim(open.get(i - open.size()), swum.get(i - open.size()));
            }
        })).collect(Collectors.toList()).forEach(ForkJoinTask::join);
        for (int i = 0; i < open.size(); i++) {
            for (Map.Entry<Long, int[]> e : seen.get(i).ticks.entrySet()) {
                hop(open.get(i), node(e.getKey()), e.getValue()[0], false);
            }
            bounced(open.get(i), seen.get(i).bounces, false);
            if (swum.get(i) != null) {
                for (Map.Entry<Long, int[]> e : swum.get(i).ticks.entrySet()) {
                    hop(open.get(i), node(e.getKey()), e.getValue()[0], true);
                }
                bounced(open.get(i), swum.get(i).bounces, true);
            }
        }
    }

    private static void bounced(Node from, Map<Node, Double> bounces, boolean swims) {
        for (Map.Entry<Node, Double> e : bounces.entrySet()) {
            Hop into = from.hops.get(e.getKey());
            if (into != null && swims) {
                into.wet = Math.max(into.wet, e.getValue());
            } else if (into != null) {
                into.bounce = Math.max(into.bounce, e.getValue());
            }
            if (e.getValue() > e.getKey().bounce + HIGHER) {
                e.getKey().bounce = e.getValue();
                e.getKey().opened = false;
            }
        }
    }

    private static long key(int ladder, long rung) {
        return -1 - ((long) ladder << 32 | rung);
    }

    private Node node(long key) {
        if (key >= 0) {
            return nodes.get((int) key);
        }
        int ladder = (int) (-1 - key >> 32);
        double height = (int) (-1 - key) / RUNG;
        return grips.computeIfAbsent(key, k -> add(new Node(nodes.size(), PlanMap.NONE, ladder, height, null, map.ladders[ladder].x + 0.5, map.ladders[ladder].z + 0.5)));
    }

    private void look(Node node, Seen seen) {
        PlanReach reach = new PlanReach(map, seen, false);
        reach.onward = node != start;
        if (node == start) {
            if (map.start >= 0) {
                if (map.origin.motionY > PlanReach.BOUNCE) {
                    reach.bounce(map.start, 0, map.origin(), map.origin.motionY, LONGEST);
                }
                reach.leave(map.start, 0, map.origin(), LONGEST);
                seen.stand(on(map.start, map.origin.posX, map.origin.posZ), 0);
            } else {
                reach.start(LONGEST);
            }
        } else if (node.stands()) {
            reach.leave(node.surface, 0, overEdge(reach, node), LONGEST);
            if (node.bounce > 0.0) {
                reach.bounce(node.surface, 0, node.cells, node.bounce, LONGEST);
            }
        } else {
            climb(reach, node);
        }
        reach.idle();
    }

    private void climb(PlanReach reach, Node node) {
        double height = Math.min(node.height + 0.5 / RUNG, map.ladders[node.ladder].high);
        reach.climb(new PlanReach.Climb(node.ladder, 0, 0, 0, PlanReach.rounded(height, map), PlanReach.NEVER), height, LONGEST);
    }

    private void swim(Node node, Seen seen) {
        Swum first = new Swum(true);
        PlanReach reach = new PlanReach(wet, first, false);
        reach.onward = node != start;
        if (node.stands()) {
            reach.leave(node.surface, 0, overEdge(reach, node), LONGEST);
        } else if (node == start) {
            reach.start(LONGEST);
        } else {
            climb(reach, node);
        }
        reach.idle();
        first.ticks.forEach(seen::at);
        first.bounces.forEach((on, bounce) -> seen.bounces.merge(on, bounce, Math::max));
        Falls falls = new Falls(seen);
        first.kicks.forEach(falls::reach);
        falls.run();
    }

    private Swum fall(long kick) {
        Swum out = new Swum(false);
        int height = (int) (kick % HIGHEST);
        PlanReach reach = new PlanReach(wet, out, false);
        reach.climb(new PlanReach.Climb((int) (kick / HIGHEST), 0, 0, 0, height, PlanReach.NEVER), PlanPool.edges(height)[0], LONGEST);
        reach.idle();
        out.settle();
        return out;
    }

    private static int number(Map<Long, Integer> numbers, List<Long> keys, long key) {
        synchronized (keys) {
            Integer known = numbers.get(key);
            if (known == null) {
                known = keys.size();
                numbers.put(key, known);
                keys.add(key);
            }
            return known;
        }
    }

    private final class Falls {
        private final Seen seen;
        private int[] least = new int[0];
        private int[] landed = new int[0];
        private final int[][] due = new int[LONGEST][16];
        private final int[] count = new int[LONGEST];

        private Falls(Seen seen) {
            this.seen = seen;
        }

        private int[] room(int[] known, int at) {
            if (at < known.length) {
                return known;
            }
            int[] out = Arrays.copyOf(known, Math.max(2 * known.length, at + 256));
            Arrays.fill(out, known.length, out.length, Integer.MAX_VALUE);
            return out;
        }

        private void reach(long key, int tick) {
            reach(number(kickNumbers, kickKeys, key), tick);
        }

        private void reach(int kick, int tick) {
            least = room(least, kick);
            if (tick >= LONGEST || least[kick] <= tick) {
                return;
            }
            least[kick] = tick;
            if (count[tick] == due[tick].length) {
                due[tick] = Arrays.copyOf(due[tick], 2 * count[tick]);
            }
            due[tick][count[tick]++] = kick;
        }

        private void run() {
            for (int tick = 0; tick < LONGEST; tick++) {
                for (int i = 0; i < count[tick]; i++) {
                    int kick = due[tick][i];
                    if (least[kick] < tick) {
                        continue;
                    }
                    long key;
                    synchronized (kickKeys) {
                        key = kickKeys.get(kick);
                    }
                    Swum fall = kicked.computeIfAbsent(key, RouteChainMap.this::fall);
                    for (int k = 0; k < fall.kickAt.length; k++) {
                        reach(fall.kickAt[k], tick + fall.kickTicks[k]);
                    }
                    for (int k = 0; k < fall.landAt.length; k++) {
                        int at = fall.landAt[k];
                        landed = room(landed, at);
                        landed[at] = Math.min(landed[at], tick + fall.landTicks[k]);
                    }
                    fall.bounces.forEach((on, bounce) -> seen.bounces.merge(on, bounce, Math::max));
                }
            }
            for (int at = 0; at < landed.length; at++) {
                if (landed[at] < Integer.MAX_VALUE) {
                    long key;
                    synchronized (landKeys) {
                        key = landKeys.get(at);
                    }
                    seen.at(key, landed[at]);
                }
            }
        }
    }

    private final class Swum implements PlanReach.Landings {
        final Map<Long, Integer> ticks = new HashMap<Long, Integer>();
        final Map<Long, Integer> kicks = new HashMap<Long, Integer>();
        final Map<Integer, Integer> flown = new HashMap<Integer, Integer>();
        final Map<Node, Double> bounces = new HashMap<Node, Double>();
        final int[] stood = new int[nodes.size()];
        final boolean dry;
        private boolean plunging;
        int[] kickAt;
        int[] kickTicks;
        int[] landAt;
        int[] landTicks;

        private void settle() {
            kickAt = kicks.keySet().stream().mapToInt(key -> number(kickNumbers, kickKeys, key)).toArray();
            kickTicks = kicks.values().stream().mapToInt(Integer::intValue).toArray();
            landAt = ticks.keySet().stream().mapToInt(key -> number(landNumbers, landKeys, key)).toArray();
            landTicks = ticks.values().stream().mapToInt(Integer::intValue).toArray();
            kicks.clear();
            ticks.clear();
            flown.clear();
        }

        private Swum(boolean dry) {
            this.dry = dry;
            Arrays.fill(stood, Integer.MAX_VALUE);
        }

        @Override
        public void plunging(boolean on) {
            plunging = on;
        }

        @Override
        public boolean falls(PlanReach reach, PlanReach.Leg leg, PlanCells cells, int tick, double height, double motion) {
            if (plunging) {
                return false;
            }
            if (motion < KICKED && !dry) {
                return true;
            }
            int at = (int) Math.round(height / SAME_KICK);
            Integer known = flown.get(at);
            if (known != null && tick < known + LATER_KICK && tick >= known) {
                return true;
            }
            flown.put(at, tick);
            return false;
        }

        @Override
        public double lowest(int tick) {
            return dry && !plunging ? shallow : Double.NEGATIVE_INFINITY;
        }

        @Override
        public boolean wants(int contact, int tick) {
            if (dry && !plunging) {
                return false;
            }
            if (contact >= 0) {
                for (Node node : stands.get(contact)) {
                    if (stood[node.id] > tick) {
                        return true;
                    }
                }
                return wet.surfaces[contact].bouncy;
            }
            PlanLadder ladder = wet.ladders[PlanOrders.ladderOf(contact)];
            for (int rung = (int) (ladder.low * RUNG); rung < (ladder.high + 1) * RUNG; rung++) {
                if (ticks.getOrDefault(key(PlanOrders.ladderOf(contact), rung), Integer.MAX_VALUE) > tick) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            if (leg.climb == null && climb.touch == 0) {
                return true;
            }
            if (wet.ladders[climb.ladder].wet()) {
                kicks.merge(climb.ladder * HIGHEST + (climb.height + KICK_STEP - 1) / KICK_STEP * KICK_STEP, climb.touch, Math::min);
            } else if (leg.climb != null || leg.plunges()) {
                ticks.merge(key(climb.ladder, (long) Math.floor(cells.height * RUNG)), climb.touch, Math::min);
            }
            return false;
        }

        @Override
        public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            for (Node node : leg.climb == null && !leg.plunges() ? new ArrayList<Node>() : landed(surface, cells)) {
                if (bounce > bounces.getOrDefault(node, 0.0) + HIGHER) {
                    bounces.put(node, bounce);
                }
                if (stood[node.id] > tick) {
                    stood[node.id] = tick;
                    ticks.put((long) node.id, tick);
                }
            }
        }
    }

    private static PlanCells overEdge(PlanReach reach, Node node) {
        PlanCells out = reach.stay(node.surface, node.cells);
        if (out == null) {
            return node.cells;
        }
        out.speed = RUNNING;
        out.spill = 0.0;
        out.add(node.cells);
        return out;
    }

    private PlanCells whole(int surface) {
        RunGroup.check();
        double height = map.surfaces[surface].height;
        long[] free = map.free(height, height + WindowScene.BODY);
        PlanCells spot = map.support[surface];
        int[] at = IntStream.range(spot.low * map.words, (spot.high + 1) * map.words).filter(i -> (spot.at(i / map.words, i % map.words) & free[i]) != 0L).toArray();
        if (at.length == 0) {
            return null;
        }
        PlanCells out = new PlanCells(at[0] / map.words, at[at.length - 1] / map.words, 0, map.words - 1);
        for (int i : at) {
            out.bits[i - out.low * map.words] = spot.at(i / map.words, i % map.words) & free[i];
        }
        return out;
    }

    private final class Seen implements PlanReach.Landings {
        final Map<Long, int[]> ticks = new HashMap<Long, int[]>();
        final Map<Node, Double> bounces = new HashMap<Node, Double>();
        final int[] stood = new int[nodes.size()];

        private Seen() {
            Arrays.fill(stood, Integer.MAX_VALUE);
        }

        private void stand(Node node, int tick) {
            at(node.id, tick);
            stood[node.id] = Math.min(stood[node.id], tick);
        }

        private void at(long key, int tick) {
            int[] known = ticks.computeIfAbsent(key, k -> new int[]{Integer.MAX_VALUE});
            known[0] = Math.min(known[0], tick);
        }

        @Override
        public boolean wants(int contact, int tick) {
            if (contact >= 0) {
                for (Node node : stands.get(contact)) {
                    if (stood[node.id] > tick) {
                        return true;
                    }
                }
                return map.surfaces[contact].bouncy;
            }
            PlanLadder ladder = map.ladders[PlanOrders.ladderOf(contact)];
            for (int rung = (int) (ladder.low * RUNG); rung < (ladder.high + 1) * RUNG; rung++) {
                boolean holds = ladder.spans(rung / RUNG) || ladder.spans((rung + 1) / RUNG - HIGHER);
                if (holds && sooner(key(PlanOrders.ladderOf(contact), rung), tick)) {
                    return true;
                }
            }
            return false;
        }

        private boolean sooner(long key, int tick) {
            int[] known = ticks.get(key);
            return known == null || known[0] > tick;
        }

        @Override
        public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
            if (leg.climb == null && climb.touch == 0) {
                return true;
            }
            at(key(climb.ladder, (long) Math.floor(cells.height * RUNG)), climb.touch);
            return false;
        }

        @Override
        public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
            for (Node node : landed(surface, cells)) {
                if (bounce > bounces.getOrDefault(node, 0.0) + HIGHER) {
                    bounces.put(node, bounce);
                }
                if (stood[node.id] > tick) {
                    stand(node, tick);
                }
            }
        }
    }

    private List<Node> landed(int surface, PlanCells cells) {
        List<Node> out = new ArrayList<Node>();
        Node nearest = null;
        double least = Double.POSITIVE_INFINITY;
        for (Node node : stands.get(surface)) {
            if (meets(cells, node.cells)) {
                out.add(node);
            } else if (out.isEmpty() && apart(cells, node) < least) {
                least = apart(cells, node);
                nearest = node;
            }
        }
        if (out.isEmpty() && nearest != null) {
            out.add(nearest);
        }
        return out;
    }

    private double apart(PlanCells cells, Node node) {
        double least = Double.POSITIVE_INFINITY;
        for (int z = cells.low; z <= cells.high; z++) {
            for (int w = cells.west; w <= cells.east; w++) {
                long bits = cells.bits[cells.row(z) + w];
                if (bits != 0L) {
                    least = Math.min(least, Far.of(map.x(w * 64 + Long.numberOfTrailingZeros(bits)) - node.x, map.z(z) - node.z));
                }
            }
        }
        return least;
    }

    private static boolean meets(PlanCells a, PlanCells b) {
        for (int z = Math.max(a.low, b.low); z <= Math.min(a.high, b.high); z++) {
            int here = a.row(z);
            int there = b.row(z);
            for (int w = Math.max(a.west, b.west); w <= Math.min(a.east, b.east); w++) {
                if ((a.bits[here + w] & b.bits[there + w]) != 0L) {
                    return true;
                }
            }
        }
        return false;
    }

    void aim(AABB at) {
        aims = reachable(at);
        PriorityQueue<double[]> queue = new PriorityQueue<double[]>((a, b) -> Double.compare(a[0], b[0]));
        for (Node node : aims) {
            nearer(queue, node, 0.0);
        }
        while (!queue.isEmpty()) {
            double[] top = queue.poll();
            Node node = nodes.get((int) top[1]);
            if (top[0] > node.left || node.bounce > 0.0 && top[0] > 0.0) {
                continue;
            }
            for (Hop hop : node.back) {
                double ticks = top[0] + hop.ticks;
                nearer(queue, hop.from, ticks);
                for (Hop into : hop.from.bounce > 0.0 ? hop.from.back : Collections.<Hop>emptyList()) {
                    if (!into.swims && carries(into.bounce, hop)) {
                        nearer(queue, into.from, ticks + into.ticks);
                    } else if (into.bathed > 0 && carries(into.wet, hop)) {
                        nearer(queue, into.from, ticks + into.bathed);
                    }
                }
            }
        }
    }

    private static void nearer(PriorityQueue<double[]> queue, Node node, double ticks) {
        if (ticks < node.left) {
            node.left = ticks;
            queue.add(new double[]{ticks, node.id});
        }
    }

    double least(Node from, Node to) {
        return to.bounce <= 0.0 ? Double.NEGATIVE_INFINITY : to.wants.computeIfAbsent(from.id, key -> needed(to, Math.max(to.left, from.left))) - HIGHER;
    }

    private double needed(Node on, double most) {
        double low = JUMP;
        double high = on.bounce;
        boolean known = high > JUMP && springs(on, high, most) && !springs(on, low, most);
        while (known && high - low > HIGHER) {
            double middle = (low + high) / 2;
            boolean enough = springs(on, middle, most);
            high = enough ? middle : high;
            low = enough ? low : middle;
        }
        return known ? high : 0.0;
    }

    private boolean springs(Node on, double bounce, double most) {
        Seen seen = new Seen();
        PlanReach reach = new PlanReach(map, seen, false);
        reach.bounce(on.surface, 0, on.cells, bounce, LONGEST);
        reach.idle();
        return seen.ticks.keySet().stream().map(key -> key >= 0 ? nodes.get((int) (long) key) : grips.get(key))
                .anyMatch(to -> to != null && to.part != on.part && (most == on.left || to.surface != on.surface) && to.left < most);
    }

    static boolean carries(double bounce, Hop hop) {
        double rise = hop.to.height - hop.from.height;
        double y = 0.0;
        int high = 0;
        double vy = Math.max(bounce, JUMP);
        for (int tick = 1; vy > 0.0 || y > rise; tick++) {
            y += vy;
            vy = PlanReach.falling(vy);
            high = y >= rise ? tick : high;
        }
        return high > 0 && high + STEPS >= hop.ticks;
    }

    private double[] distances() {
        double[] out = new double[nodes.size()];
        Arrays.fill(out, Double.POSITIVE_INFINITY);
        PriorityQueue<double[]> queue = new PriorityQueue<double[]>((a, b) -> Double.compare(a[0], b[0]));
        out[start.id] = 0.0;
        queue.add(new double[]{0.0, start.id});
        while (!queue.isEmpty()) {
            double[] top = queue.poll();
            Node node = nodes.get((int) top[1]);
            if (top[0] > out[node.id]) {
                continue;
            }
            for (Hop hop : node.hops.values()) {
                Node next = hop.to;
                if (top[0] + hop.ticks < out[next.id]) {
                    out[next.id] = top[0] + hop.ticks;
                    queue.add(new double[]{out[next.id], next.id});
                }
            }
        }
        return out;
    }

    List<AABB> together(Node node) {
        List<AABB> apart = nodes.stream().filter(other -> other != node && other.stands() && Math.abs(other.height - node.height) < LEVEL).map(this::place).collect(Collectors.toList());
        List<AABB> out = new ArrayList<AABB>();
        out.add(place(node));
        for (int i = 0; i < out.size(); i++) {
            AABB at = out.get(i);
            for (Iterator<AABB> rest = apart.iterator(); rest.hasNext(); ) {
                AABB top = rest.next();
                if (Math.abs(top.min.y - at.min.y) < LEVEL && top.min.x <= at.max.x + LEVEL && top.max.x >= at.min.x - LEVEL && top.min.z <= at.max.z + LEVEL && top.max.z >= at.min.z - LEVEL) {
                    out.add(top);
                    rest.remove();
                }
            }
        }
        return out;
    }

    AABB place(Node node) {
        PlanCells cells = node.cells;
        if (cells == null) {
            return new AABB(new Vec3dCore(node.x - ALONE, node.height, node.z - ALONE), new Vec3dCore(node.x + ALONE, node.height, node.z + ALONE));
        }
        int west = Integer.MAX_VALUE;
        int east = -1;
        for (int w = cells.west; w <= cells.east; w++) {
            long all = 0L;
            for (int z = cells.low; z <= cells.high; z++) {
                all |= cells.bits[cells.row(z) + w];
            }
            if (all != 0L) {
                west = Math.min(west, w * 64 + Long.numberOfTrailingZeros(all));
                east = Math.max(east, w * 64 + 63 - Long.numberOfLeadingZeros(all));
            }
        }
        long[] free = node.bounce > 0.0 ? map.free(node.height, node.height + WindowScene.BODY) : null;
        double half = 0.5 / PlanMap.PER_BLOCK;
        double[] box = {map.x(west) - half + ledge(free, west - 1, west - 1, cells.low, cells.high), map.x(east) + half - ledge(free, east + 1, east + 1, cells.low, cells.high),
                map.z(cells.low) - half + ledge(free, west, east, cells.low - 1, cells.low - 1), map.z(cells.high) + half - ledge(free, west, east, cells.high + 1, cells.high + 1)};
        if (node.surface >= 0) {
            carries(map.surfaces[node.surface].rects, box);
        }
        return new AABB(new Vec3dCore(box[0], node.height, box[2]), new Vec3dCore(box[1], node.height, box[3]));
    }

    private static final double ALONE = 0.3;

    private static void carries(List<double[]> rects, double[] box) {
        double[] most = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (double[] r : rects) {
            if (r[0] < box[1] && r[1] > box[0] && r[2] < box[3] && r[3] > box[2]) {
                most[0] = Math.min(most[0], r[0]);
                most[1] = Math.max(most[1], r[1]);
                most[2] = Math.min(most[2], r[2]);
                most[3] = Math.max(most[3], r[3]);
            }
        }
        if (most[1] > most[0]) {
            box[0] = Math.max(box[0], most[0]);
            box[1] = Math.min(box[1], most[1]);
            box[2] = Math.max(box[2], most[2]);
            box[3] = Math.min(box[3], most[3]);
        }
    }

    private double ledge(long[] free, int west, int east, int low, int high) {
        for (int z = Math.max(low, 0); free != null && z <= Math.min(high, map.rows - 1); z++) {
            for (int x = Math.max(west, 0); x <= Math.min(east, map.words * 64 - 1); x++) {
                if ((free[z * map.words + (x >> 6)] >>> x & 1L) != 0L) {
                    return RouteProbe.HALF_WIDTH + INSIDE;
                }
            }
        }
        return 0.0;
    }
}

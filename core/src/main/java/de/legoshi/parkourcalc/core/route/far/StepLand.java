package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.hop.HopRects;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

final class StepLand {

    enum Kind { START, STAND, HANG, SWIM, DIP }

    static final class Node {
        final int id;
        final Kind kind;
        final double height;
        final double[][] rects;
        final double[] region;
        double[] floor;
        final double x;
        final double z;
        final Map<Node, Hop> hops = new LinkedHashMap<Node, Hop>();
        final List<Hop> back = new ArrayList<Hop>();
        StepPatch cells;
        BitSet when;
        boolean slime;
        int group;
        int part;
        double bounce;
        boolean near;
        boolean aim;
        int[] sides = new int[0];
        boolean kicks;
        int deep;
        Node dip;
        private double there = Double.POSITIVE_INFINITY;

        private Node(int id, Kind kind, double height, double[][] rects, double[] region) {
            this.id = id;
            this.kind = kind;
            this.height = height;
            this.rects = rects;
            this.region = region;
            this.floor = HopRects.hull(rects);
            this.x = (region[0] + region[1]) / 2.0;
            this.z = (region[2] + region[3]) / 2.0;
            this.group = -1 - id;
            this.part = -1 - id;
        }

        boolean stands() {
            return kind == Kind.STAND;
        }

        boolean hangs() {
            return kind == Kind.HANG;
        }

        boolean swims() {
            return kind == Kind.SWIM;
        }

        boolean dips() {
            return kind == Kind.DIP;
        }

        boolean boosts() {
            return sides.length > 0;
        }

    }

    static final class Hop {
        final Node from;
        final Node to;
        int ticks;
        boolean swims;
        boolean carried;
        double bounce;
        private final int needs;

        private Hop(Node from, Node to, int needs) {
            this.from = from;
            this.to = to;
            this.needs = needs;
        }
    }

    private static final double TILE = 3.0;
    private static final double WALKING = 0.3;
    private static final double HIGHER = 0.05;
    private static final double OVER = 0.3;
    private static final double SAME = 1.0e-6;
    private static final int SPARE = 60;
    private static final int SWIM_GAIN = 12;
    private static final int UP = 9;
    private static final int DOWN = 7;
    private static final int STROKE = 10;
    private static final int STEPS_OFF = 3;
    private static final double OUT = 0.3;
    private static final double BOBS = 0.13;
    private static final double BESIDE = 0.15;
    private static final double CARRIED = 0.3;
    private static final double BLIP = 3.0;
    private static final double RISING = 0.4;
    private static final double FASTEST = 0.6;
    private static final double DRIFTS_SIDE = 4.0;
    private static final double DRIFTS_BELOW = 12.0;
    private static final int DRIFTS = 10;
    static final double JUMP = 0.42;
    private static final double IN = 0.001;
    private static final double WEAKER = 0.05;

    final StepBlocks blocks;
    final List<Node> nodes = new ArrayList<Node>();
    final Node start;
    List<Node> aims;
    private final List<Node> ends;
    private final TreeMap<Double, List<Node>> floors = new TreeMap<Double, List<Node>>();
    private final Map<List<Integer>, Node> cells = new HashMap<List<Integer>, Node>();
    private final Map<List<Object>, Node> dips = new HashMap<List<Object>, Node>();
    private final Map<Integer, List<Node>> ladders = new HashMap<Integer, List<Node>>();
    private final PriorityQueue<Object[]> open = new PriorityQueue<Object[]>((a, b) -> Double.compare((Double) a[0], (Double) b[0]));
    private final AABB goal;
    final double jump;
    final double pace;
    final double apex;

    StepLand(FastWorld world, FastWorld[] timeline, FastPlayer origin, AABB goal, BooleanSupplier stopped) {
        this.goal = goal;
        this.jump = Movement189.jumpMotion(origin.jumpBoost);
        this.apex = StepFlight.apex(jump);
        this.pace = (1.0 + 0.2 * Math.max(0, origin.speed)) * (1.0 - 0.15 * Math.max(0, origin.slowness));
        this.blocks = new StepBlocks(world, timeline, origin, goal);
        double[] at = {origin.posX, origin.posX, origin.posZ, origin.posZ};
        this.start = add(Kind.START, origin.posY, new double[][]{at}, at);
        for (int i = 0; i < blocks.surfaces.size(); i++) {
            tiles(i, blocks.surfaces.get(i));
        }
        for (int[] rung : blocks.rungs) {
            double[] cell = {rung[0], rung[0] + 1.0, rung[2], rung[2] + 1.0};
            Node node = add(Kind.HANG, rung[1], new double[][]{cell}, cell);
            Node below = cells.get(Arrays.asList(rung[0], rung[1] - 1, rung[2]));
            node.group = below != null ? below.group : node.group;
            cells.put(Arrays.asList(rung[0], rung[1], rung[2]), node);
            ladders.computeIfAbsent(rung[1], k -> new ArrayList<Node>()).add(node);
        }
        this.ends = on(goal);
        if (ends.isEmpty() && goal.max.y - goal.min.y < HIGHER && Double.isFinite(goal.max.x - goal.min.x + goal.max.z - goal.min.z)) {
            ends.add(air());
        }
        start.there = 0.0;
        begins(origin);
        aims(stopped);
    }

    void joins(Node from, Node to, int ticks, BooleanSupplier stopped) {
        hop(from, to, ticks, false, 0.0);
        reach(from);
        aims(stopped);
    }

    boolean leads() {
        return ends.stream().anyMatch(node -> node.there < Double.POSITIVE_INFINITY);
    }

    private void aims(BooleanSupplier stopped) {
        spreads(stopped);
        nodes.forEach(node -> node.near = node.aim = false);
        this.aims = leads() ? ends : closest();
        Deque<Node> due = new ArrayDeque<Node>(aims);
        aims.forEach(node -> node.near = node.aim = true);
        while (!due.isEmpty()) {
            for (Hop hop : due.poll().back) {
                if (!hop.from.near) {
                    hop.from.near = true;
                    due.add(hop.from);
                }
            }
        }
    }

    private Node add(Kind kind, double height, double[][] rects, double[] region) {
        Node node = new Node(nodes.size(), kind, height, rects, region);
        nodes.add(node);
        return node;
    }

    private Node air() {
        double[] rect = {goal.min.x, goal.max.x, goal.min.z, goal.max.z};
        Node node = add(Kind.STAND, (goal.min.y + goal.max.y) / 2.0, new double[][]{rect}, rect);
        node.cells = new StepPatch(blocks.grid).add(rect, false);
        floors.computeIfAbsent(node.height, k -> new ArrayList<Node>()).add(node);
        return node;
    }

    private void tiles(int surface, List<StepBlocks.Top> tops) {
        double[] hull = HopRects.hull(tops.stream().map(top -> top.block).toArray(double[][]::new));
        int wide = Math.max(1, (int) Math.round((hull[1] - hull[0]) / TILE));
        int deep = Math.max(1, (int) Math.round((hull[3] - hull[2]) / TILE));
        Map<Integer, List<StepBlocks.Top>> parts = new TreeMap<Integer, List<StepBlocks.Top>>();
        for (StepBlocks.Top top : tops) {
            int x = tile(top.block[0], top.block[1], hull[0], hull[1], wide);
            int z = tile(top.block[2], top.block[3], hull[2], hull[3], deep);
            parts.computeIfAbsent(z * wide + x, k -> new ArrayList<StepBlocks.Top>()).add(top);
        }
        List<Node> made = new ArrayList<Node>();
        for (List<StepBlocks.Top> part : parts.values()) {
            StepBlocks.Top first = part.get(0);
            double[] blocks = HopRects.hull(part.stream().map(top -> top.block).toArray(double[][]::new));
            for (double[][] rects : apart(part.stream().flatMap(top -> Arrays.stream(top.open)).collect(Collectors.toList()))) {
                Node node = add(Kind.STAND, first.height, rects, first.slime() ? blocks : wider(HopRects.hull(rects)));
                node.cells = new StepPatch(this.blocks.grid);
                for (double[] rect : rects) {
                    node.cells.add(rect, false);
                }
                node.slime = first.slime();
                node.when = first.when;
                node.group = surface;
                made.add(node);
                floors.computeIfAbsent(first.height, k -> new ArrayList<Node>()).add(node);
            }
        }
        for (Node a : made) {
            a.floor = HopRects.hull(tops.stream().flatMap(top -> Arrays.stream(top.open)).toArray(double[][]::new));
        }
        for (Node a : made) {
            StepPatch beside = a.cells.copy();
            beside.widen(false, null);
            for (Node b : made) {
                if (b.id > a.id && HopRects.touch(HopRects.hull(a.rects), HopRects.hull(b.rects)) && beside.meets(b.cells)) {
                    int ticks = walk(a, b);
                    hop(a, b, ticks, false, 0.0);
                    hop(b, a, ticks, false, 0.0);
                    int old = b.part;
                    made.stream().filter(node -> node.part == old).forEach(node -> node.part = a.part);
                }
            }
        }
    }

    private static List<double[][]> apart(List<double[]> rects) {
        List<double[][]> out = new ArrayList<double[][]>();
        List<double[]> left = new LinkedList<double[]>(rects);
        while (!left.isEmpty()) {
            List<double[]> one = new ArrayList<double[]>(Collections.singletonList(left.remove(0)));
            for (int i = 0; i < one.size(); i++) {
                double[] rect = one.get(i);
                left.removeIf(other -> HopRects.touch(rect, other) && one.add(other));
            }
            out.add(one.toArray(new double[0][]));
        }
        return out;
    }

    private static double[] wider(double[] r) {
        return new double[]{r[0] - OVER, r[1] + OVER, r[2] - OVER, r[3] + OVER};
    }

    private static int tile(double low, double high, double from, double to, int count) {
        return Math.min(count - 1, (int) (((low + high) / 2.0 - from) / (to - from) * count));
    }

    private static int walk(Node a, Node b) {
        return Math.max(1, (int) Math.ceil(Far.of(a.x - b.x, a.z - b.z) / WALKING));
    }

    Iterable<Node> standing(double from, double to) {
        List<Node> out = new ArrayList<Node>();
        floors.subMap(from, true, to, true).values().forEach(out::addAll);
        return out;
    }

    List<Node> hanging(int y) {
        return ladders.getOrDefault(y, Collections.<Node>emptyList());
    }

    boolean within(Node node, double low, double high) {
        for (Node to : standing(low, high)) {
            if (HopRects.gap(node.region, to.region) < BLIP) {
                return true;
            }
        }
        int y = (int) Math.floor(high);
        return y > Math.floor(low) && hanging(y).stream().anyMatch(rung -> HopRects.gap(node.region, rung.region) < BLIP);
    }

    Node pool(int[] at) {
        return cells.computeIfAbsent(Arrays.asList(at[0], at[1], at[2]), k -> {
            double[] cell = {at[0], at[0] + 1.0, at[2], at[2] + 1.0};
            Node node = add(Kind.SWIM, at[1], new double[][]{cell}, cell);
            node.floor = StepBlocks.around(at[0], at[2]);
            node.kicks = blocks.kicks(at[0], at[1], at[2]);
            node.sides = blocks.boosts(at[0], at[1], at[2]);
            node.dip = dip(at);
            return node;
        });
    }

    private Node dip(int[] at) {
        int[] span = blocks.span(at[0], at[1], at[2]);
        if (blocks.shallow(span)) {
            return null;
        }
        List<Object> place = Arrays.<Object>asList(span[0], span[1], span[2], span[3], span[4], span[5]);
        return dips.computeIfAbsent(place, k -> {
            double[] box = {span[0] - MovementRules.HALF_WIDTH + IN, span[1] + 1.0 + MovementRules.HALF_WIDTH - IN, span[2] - MovementRules.HALF_WIDTH + IN, span[3] + 1.0 + MovementRules.HALF_WIDTH - IN};
            Node node = add(Kind.DIP, span[5], new double[][]{box}, box);
            node.deep = span[5] - span[4];
            return node;
        });
    }

    void hop(Node from, Node to, int ticks, boolean swims, double bounce) {
        hop(from, to, ticks, swims, bounce, false);
    }

    void hop(Node from, Node to, int ticks, boolean swims, double bounce, boolean carried) {
        if (to.dip != null && !from.dips() && !(from.swims() && from.dip == to.dip)) {
            hop(from, to.dip, ticks, swims, bounce);
            hop(to.dip, to, 1, true, 0.0);
            if ((from != start || ticks > 1) && !to.boosts()) {
                return;
            }
        }
        Hop hop = from.hops.get(to);
        if (hop == null) {
            hop = new Hop(from, to, from.slime ? StepFlight.needs(HopRects.gap(from.rects, to.rects), pace) : 0);
            hop.ticks = ticks;
            hop.swims = swims;
            hop.carried = carried;
            from.hops.put(to, hop);
            to.back.add(hop);
        } else if (hop.swims == swims ? ticks < hop.ticks : swims ? ticks + SWIM_GAIN < hop.ticks : ticks <= hop.ticks + SWIM_GAIN) {
            hop.ticks = ticks;
            hop.swims = swims;
        }
        hop.carried &= carried;
        if (from.bounce > JUMP && !swims) {
            hop.ticks = Math.min(hop.ticks, soonest(hop));
        }
        hop.bounce = Math.max(hop.bounce, bounce);
        if (bounce > to.bounce + HIGHER) {
            to.bounce = bounce;
            offer(to, Math.min(to.there, from.there + hop.ticks));
        }
    }

    private void offer(Node node, double there) {
        node.there = there;
        double x = Math.max(0.0, Math.max(goal.min.x - node.x, node.x - goal.max.x));
        double z = Math.max(0.0, Math.max(goal.min.z - node.z, node.z - goal.max.z));
        double climb = (goal.min.y - node.height) / RISING;
        double fall = Math.sqrt(Math.max(0.0, node.height - goal.max.y) * 2.0 / MovementRules.GRAVITY);
        open.add(new Object[]{there + Math.max(Far.of(x, z) / FASTEST, Math.max(climb, fall)), node, there});
    }

    private void begins(FastPlayer p) {
        StepPatch cells = new StepPatch(blocks.grid).add(start.rects[0], false);
        int[] at = {(int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ)};
        Node rung = this.cells.get(Arrays.asList(at[0], at[1], at[2]));
        if (p.inWeb) {
            for (Node node : standing(p.posY - DRIFTS_BELOW, p.posY + MovementRules.STEP_HEIGHT)) {
                double off = Far.of(node.x - p.posX, node.z - p.posZ);
                if (off < DRIFTS_SIDE) {
                    hop(start, node, (int) (DRIFTS + off / WALKING), false, 0.0);
                }
            }
        }
        if (rung != null) {
            hop(start, rung, 1, false, 0.0);
        }
        if (p.inWater) {
            for (int y = at[1]; y <= at[1] + 1; y++) {
                for (int[] pool : blocks.pools.getOrDefault(y, Collections.<int[]>emptyList())) {
                    if (cells.meets(StepBlocks.around(pool[0], pool[2]))) {
                        hop(start, pool(pool), 1, true, 0.0);
                    }
                }
            }
        }
        StepFlight flight = new StepFlight(this, start, start.rects);
        cells.widen(true, blocks.walls(p.posY, p.posY + StepBlocks.TALL));
        if (p.onGround) {
            for (Node node : standing(p.posY - SAME, p.posY + SAME)) {
                if (node.cells.meets(cells)) {
                    start.group = node.group;
                    start.part = node.part;
                    start.floor = node.floor;
                    hop(start, node, 1, false, 0.0);
                }
            }
            flight.walks(cells.copy(), p.posY);
            flight.jumps(cells.copy(), p.posY, jump);
        }
        if (!p.onGround || p.motionY > 0.0) {
            flight.leaps(cells, p.posY, p.motionY, Math.max(BESIDE, Far.of(p.motionX, p.motionZ)), false);
        }
        reach(start);
    }

    private void spreads(BooleanSupplier stopped) {
        double most = Double.POSITIVE_INFINITY;
        while (!open.isEmpty() && !stopped.getAsBoolean()) {
            Object[] top = open.poll();
            Node node = (Node) top[1];
            if ((Double) top[0] > most) {
                open.add(top);
                return;
            }
            if ((Double) top[2] > node.there) {
                continue;
            }
            if (ends.contains(node)) {
                most = Math.min(most, node.there + SPARE);
            }
            launch(node);
            reach(node);
        }
    }

    private void reach(Node node) {
        for (Hop hop : new ArrayList<Hop>(node.hops.values())) {
            if (node.there + hop.ticks < hop.to.there) {
                offer(hop.to, node.there + hop.ticks);
            }
        }
    }

    private void launch(Node node) {
        if (node.dips()) {
            return;
        }
        StepFlight flight = new StepFlight(this, node, node.rects);
        if (node.stands()) {
            if (node.bounce > 0.0) {
                flight.leaps(node.cells.copy(), node.height, node.bounce, StepFlight.running(pace), false);
            }
            if (node.bounce == 0.0 || !node.slime) {
                StepPatch beside = node.cells.copy();
                beside.widen(true, null);
                for (Node up : standing(node.height + SAME, node.height + MovementRules.STEP_HEIGHT)) {
                    if (beside.meets(up.cells)) {
                        hop(node, up, walk(node, up), false, 0.0);
                    }
                }
            }
            flight.walks(node.cells.copy(), node.height);
            flight.jumps(node.cells.copy(), node.height, jump);
            return;
        }
        int x = (int) Math.floor(node.x);
        int y = (int) node.height;
        int z = (int) Math.floor(node.z);
        for (Node floor : standing(node.height - (node.swims() ? StepBlocks.WET : 0.0), node.height + (node.swims() ? 1.0 - StepBlocks.WET : 1.0 - SAME))) {
            if (floor.cells.meets(node.rects[0])) {
                hop(node, floor, STEPS_OFF, node.swims(), 0.0);
            }
        }
        if (node.hangs()) {
            climb(node, x, y + 1, z, UP);
            climb(node, x, y - 1, z, DOWN);
            leaves(flight, node, new double[]{y + 1.0, y}, StepFlight.RISE);
            return;
        }
        for (int[] side : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}}) {
            if (blocks.wets(x + side[0], y + side[1], z + side[2])) {
                hop(node, pool(new int[]{x + side[0], y + side[1], z + side[2]}), STROKE, true, 0.0);
            }
        }
        leaves(flight, node, new double[]{y + 1.0 - StepBlocks.WET, y}, node.kicks ? OUT : BOBS);
    }

    private void climb(Node node, int x, int y, int z, int ticks) {
        Node next = cells.get(Arrays.asList(x, y, z));
        if (next != null && next.hangs()) {
            hop(node, next, ticks, false, 0.0);
        }
    }

    private void leaves(StepFlight flight, Node node, double[] heights, double vy) {
        double[] wet = StepBlocks.around((int) Math.floor(node.x), (int) Math.floor(node.z));
        for (double[] from : node.swims() ? new double[][]{node.rects[0], wet} : node.rects) {
            for (double y : heights) {
                StepPatch free = new StepPatch(blocks.grid).add(from, false).drop(blocks.walls(y, y + StepBlocks.TALL));
                if (!free.empty()) {
                    flight.leaps(free, y, vy, node.swims() ? CARRIED : BESIDE, node.swims());
                    return;
                }
            }
        }
    }

    private List<Node> on(AABB at) {
        double[] region = {at.min.x, at.max.x, at.min.z, at.max.z};
        List<Node> out = new ArrayList<Node>();
        for (Node node : standing(at.min.y - SAME, at.max.y + SAME)) {
            if (Arrays.stream(node.rects).anyMatch(rect -> HopRects.touch(rect, region))) {
                out.add(node);
            }
        }
        return out;
    }

    private List<Node> closest() {
        double[] region = {goal.min.x, goal.max.x, goal.min.z, goal.max.z};
        Node out = start;
        double least = Double.POSITIVE_INFINITY;
        for (Node node : nodes) {
            if (node.stands() && node.there < Double.POSITIVE_INFINITY) {
                double off = Far.of(HopRects.gap(HopRects.hull(node.rects), region), Math.max(0.0, Math.max(goal.min.y - node.height, node.height - goal.max.y)));
                if (off < least) {
                    least = off;
                    out = node;
                }
            }
        }
        return Collections.singletonList(out);
    }

    private static int soonest(Hop hop) {
        for (double bounce = JUMP; bounce < hop.from.bounce; bounce += WEAKER) {
            int ticks = flies(bounce, hop);
            if (ticks > 0) {
                return ticks;
            }
        }
        return hop.ticks;
    }

    static boolean carries(double bounce, Hop hop) {
        return flies(bounce, hop) > 0;
    }

    static int flies(double bounce, Hop hop) {
        double rise = hop.to.height - hop.from.height;
        double y = 0.0;
        int high = 0;
        double vy = Math.max(bounce, JUMP);
        for (int tick = 1; vy > 0.0 || y > rise; tick++) {
            y += vy;
            vy = StepFlight.falling(vy);
            high = y >= rise ? tick : high;
        }
        return high > 0 && high >= hop.needs ? high + 1 : 0;
    }
}

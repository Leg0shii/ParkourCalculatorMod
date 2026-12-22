package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class PlanOrderTree implements PlanReach.Landings {

    static final class Order {
        final List<Integer> contacts;
        final int room;
        final int repeats;
        final BitSet[] leaves;

        Order(List<Integer> contacts, int room, int repeats, BitSet[] leaves) {
            this.repeats = repeats;
            this.leaves = leaves;
            this.contacts = contacts;
            this.room = room;
        }
    }

    private static final class Arrival {
        final int tick;
        final double bounce;
        final PlanCells cells;
        final BitSet leaves = new BitSet();

        Arrival(int tick, double bounce, PlanCells cells) {
            this.tick = tick;
            this.bounce = bounce;
            this.cells = cells;
        }
    }

    private static final class Node {
        final int contact;
        final Node before;
        final Map<Long, Arrival> arrivals = new LinkedHashMap<Long, Arrival>();
        final int repeats;
        int room = Integer.MAX_VALUE;
        long number;
        int open = 1;
        boolean leads;

        Node(int contact, Node before) {
            this.contact = contact;
            this.before = before;
            this.repeats = before == null ? 0 : before.repeats + (before.has(contact) ? 1 : 0);
        }

        private boolean has(int contact) {
            for (Node at = this; at != null; at = at.before) {
                if (at.contact == contact) {
                    return true;
                }
            }
            return false;
        }

        void settle(long number, int target) {
            this.number = number;
            Set<Integer> ticks = new HashSet<Integer>();
            for (Arrival a : arrivals.values()) {
                if (a.tick < target) {
                    ticks.add(a.tick);
                }
            }
            room = ticks.isEmpty() ? before.room : Math.min(before.room, ticks.size());
        }

        BitSet[] leaves() {
            int depth = 0;
            for (Node at = this; at.before != null; at = at.before) {
                depth++;
            }
            BitSet[] out = new BitSet[depth];
            int last = Integer.MAX_VALUE;
            for (Node at = this; at.before != null; at = at.before) {
                BitSet from = new BitSet();
                for (Arrival a : at.arrivals.values()) {
                    if (a.tick <= last) {
                        from.or(a.leaves);
                    }
                }
                out[--depth] = from;
                last = from.length() - 1;
            }
            return out;
        }

        List<Integer> contacts() {
            List<Integer> out = new ArrayList<Integer>();
            for (Node at = this; at.before != null; at = at.before) {
                out.add(at.contact);
            }
            Collections.reverse(out);
            return out;
        }
    }

    private static final double BOUNCE_SCALE = 1000.0;
    private static final long TICK_SPAN = 1000L;
    private static final long SURFACE_SPAN = 100_000L;

    final List<Order> orders = new ArrayList<Order>();
    boolean cut;
    int nodes;
    private final PlanMap map;
    private final PlanCells[][] remaining;
    private final PlanAlive alive;
    private final PlanWants wants;
    private final int target;
    private final PlanClimbs climbs;
    private final int mostOrders;
    private final long mostWork;
    private final BooleanSupplier stopped;
    private final PlanReach reach;
    private final PriorityQueue<Node> open = new PriorityQueue<Node>(64, Comparator.<Node>comparingInt(n -> n.repeats).thenComparingInt(n -> -n.room).thenComparingLong(n -> -n.number));
    private final Map<Long, List<PlanCells>> fruitless = new HashMap<Long, List<PlanCells>>();
    private Map<Integer, Node> children;
    private Node parent;
    private long numbers;

    PlanOrderTree(PlanMap map, PlanAlive alive, int target, PlanClimbs climbs, int mostOrders, long mostWork, BooleanSupplier stopped) {
        this.map = map;
        this.alive = alive;
        this.remaining = alive.mask();
        this.wants = alive.wants();
        this.target = target;
        this.climbs = climbs;
        this.mostOrders = mostOrders;
        this.mostWork = mostWork;
        this.stopped = stopped;
        this.reach = new PlanReach(map, this, true);
    }

    long work() {
        return reach.work();
    }

    void grow() {
        try {
            listed();
        } finally {
            reach.done();
        }
    }

    private void listed() {
        parent = new Node(map.start, null);
        children = new LinkedHashMap<Integer, Node>();
        if (map.origin.onGround) {
            double bounce = Math.max(0.0, map.origin.motionY);
            parent.arrivals.put(0L, new Arrival(0, bounce, map.origin()));
            open.add(parent);
        } else {
            reach.start(target);
            settle();
        }
        while (!open.isEmpty()) {
            if (orders.size() >= mostOrders || reach.work() > mostWork || stopped.getAsBoolean()) {
                cut = true;
                return;
            }
            Node node = open.poll();
            if (fruitful(node)) {
                expand(node);
            } else {
                closed(node);
            }
        }
    }

    private void settle() {
        for (Node n : children.values()) {
            n.settle(numbers++, target);
            if (n.contact < 0) {
                order(n);
            } else {
                parent.open++;
                open.add(n);
            }
        }
        closed(parent);
    }

    private void order(Node node) {
        orders.add(new Order(node.contacts(), node.room, node.repeats, node.leaves()));
        for (Node at = node; at != null && !at.leads; at = at.before) {
            at.leads = true;
        }
    }

    private void closed(Node node) {
        for (Node at = node; at != null && --at.open == 0; at = at.before) {
            if (at.leads) {
                continue;
            }
            for (Map.Entry<Long, Arrival> e : at.arrivals.entrySet()) {
                fruitless.computeIfAbsent(place(at.contact, e.getKey()), k -> new ArrayList<PlanCells>()).add(e.getValue().cells);
            }
        }
    }

    private static long place(int surface, long arrival) {
        return surface + SURFACE_SPAN * arrival;
    }

    private boolean known(int surface, long arrival, PlanCells cells) {
        for (PlanCells dead : fruitless.getOrDefault(place(surface, arrival), Collections.<PlanCells>emptyList())) {
            if (cells.inside(dead)) {
                return true;
            }
        }
        return false;
    }

    private boolean fruitful(Node node) {
        node.arrivals.entrySet().removeIf(e -> known(node.contact, e.getKey(), e.getValue().cells));
        return !node.arrivals.isEmpty();
    }

    private void expand(Node node) {
        nodes++;
        parent = node;
        children = new LinkedHashMap<Integer, Node>();
        PlanCells now = null;
        List<List<Arrival>> byTick = new ArrayList<List<Arrival>>();
        for (int t = 0; t <= target; t++) {
            byTick.add(new ArrayList<Arrival>());
        }
        for (Arrival a : node.arrivals.values()) {
            byTick.get(a.tick).add(a);
        }
        for (int t = 0; t <= target; t++) {
            for (Arrival a : byTick.get(t)) {
                if (a.bounce > PlanReach.BOUNCE && t < target) {
                    reach.bounce(node.contact, t, a.cells, a.bounce, target);
                } else if (now == null) {
                    now = a.cells.copy();
                } else {
                    now.add(a.cells);
                }
            }
            if (now == null) {
                continue;
            }
            if (t == target) {
                if (alive.aim.goals() && map.goals[node.contact] && reach.within(now, map.goalCells) != null) {
                    order(node);
                }
                break;
            }
            if (alive.leaves(node.contact, t)) {
                reach.leave(node.contact, t, now, target);
            }
            now = useful(node.contact, t + 1, reach.stay(node.contact, now));
        }
        settle();
    }

    private PlanCells useful(int surface, int tick, PlanCells cells) {
        return cells == null ? null : reach.within(cells, tick > target ? null : remaining[target - tick][surface]);
    }

    private void arrive(int contact, int leave, int tick, double bounce, PlanCells cells) {
        Node child = children.computeIfAbsent(contact, k -> new Node(contact, parent));
        long key = tick + TICK_SPAN * Math.round(bounce * BOUNCE_SCALE);
        Arrival known = child.arrivals.get(key);
        if (known == null) {
            known = new Arrival(tick, bounce, cells);
            child.arrivals.put(key, known);
        } else {
            known.cells.add(cells);
        }
        known.leaves.set(leave);
    }

    @Override
    public boolean wants(int contact, int tick) {
        return wants.contact(contact, tick);
    }

    @Override
    public double lowest(int tick) {
        return wants.lowest(tick);
    }

    @Override
    public boolean expects(PlanReach.Climb climb) {
        return alive.aim.ladders() && climbs.arrives(climb, alive.remaining, target);
    }

    @Override
    public boolean had(PlanReach.Leg leg, PlanReach.Climb climb) {
        if (!PlanTree.HAD || map.held != null && parent.before == null && leg.climb == null) {
            return false;
        }
        if (!expects(climb)) {
            return true;
        }
        Node child = children.get(PlanOrders.ladder(climb.ladder));
        Arrival known = child == null ? null : child.arrivals.get((long) climb.touch);
        return known != null && known.leaves.get(leg.leave);
    }

    @Override
    public boolean touch(PlanReach.Leg leg, PlanReach.Climb climb, PlanCells cells) {
        if (map.held != null && parent.before == null && leg.climb == null) {
            return true;
        }
        if (expects(climb)) {
            arrive(PlanOrders.ladder(climb.ladder), leg.leave, climb.touch, 0.0, cells);
        }
        return false;
    }

    @Override
    public void land(PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        PlanCells kept = useful(surface, tick, cells);
        if (kept != null) {
            arrive(surface, leg.leave, tick, bounce, kept);
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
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
        final PlanLeaves leaves;

        Order(List<Integer> contacts, int room, int repeats, PlanLeaves leaves) {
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
        final Map<Integer, Set<Arrival>> links = new HashMap<Integer, Set<Arrival>>();

        Arrival(int tick, double bounce, PlanCells cells) {
            this.tick = tick;
            this.bounce = bounce;
            this.cells = cells;
        }

        void link(int leave, Set<Arrival> from) {
            links.computeIfAbsent(leave, k -> Collections.newSetFromMap(new IdentityHashMap<Arrival, Boolean>())).addAll(from);
        }

        boolean linked(int leave, Set<Arrival> from) {
            return links.getOrDefault(leave, Collections.<Arrival>emptySet()).containsAll(from);
        }
    }

    private static final class Strand {
        final Set<Arrival> from = Collections.newSetFromMap(new IdentityHashMap<Arrival, Boolean>());
        PlanCells cells;

        Strand(Arrival from, PlanCells cells) {
            this.from.add(from);
            this.cells = cells;
        }
    }

    private static final class Node {
        final int contact;
        final Node before;
        final Map<Long, Arrival> arrivals = new LinkedHashMap<Long, Arrival>();
        final int repeats;
        final int depth;
        int room = Integer.MAX_VALUE;
        long number;
        int open = 1;
        boolean leads;

        Node(int contact, Node before) {
            this.contact = contact;
            this.before = before;
            this.depth = before == null ? 0 : before.depth + 1;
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

        PlanLeaves leaves(Collection<Arrival> ends) {
            int depth = 0;
            for (Node at = this; at.before != null; at = at.before) {
                depth++;
            }
            PlanLeaves out = new PlanLeaves(depth);
            Collection<Arrival> live = ends;
            while (depth > 0) {
                Set<Arrival> earlier = Collections.newSetFromMap(new IdentityHashMap<Arrival, Boolean>());
                for (Arrival a : live) {
                    out.land(depth, a.tick);
                    for (Map.Entry<Integer, Set<Arrival>> link : a.links.entrySet()) {
                        for (Arrival from : link.getValue()) {
                            out.add(depth - 1, from.tick, link.getKey());
                        }
                        if (link.getValue().isEmpty()) {
                            out.add(depth - 1, 0, link.getKey());
                        }
                        earlier.addAll(link.getValue());
                    }
                }
                depth--;
                live = earlier;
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
    List<Integer> only;
    private final PlanMap map;
    private final PlanCells[][] remaining;
    private final PlanAlive alive;
    private final PlanWants wants;
    private final int target;
    private final int mostOrders;
    private final long mostWork;
    private final BooleanSupplier stopped;
    private final PlanReach reach;
    private final PriorityQueue<Node> open = new PriorityQueue<Node>(64, Comparator.<Node>comparingInt(n -> n.repeats).thenComparingInt(n -> -n.room).thenComparingLong(n -> -n.number));
    private final Map<Long, List<PlanCells>> fruitless = new HashMap<Long, List<PlanCells>>();
    private Map<Integer, Node> children;
    private Node parent;
    private Strand leaving;
    private final PlanCatches catches;
    private long numbers;

    PlanOrderTree(PlanMap map, PlanAlive alive, int target, PlanCatches catches, int mostOrders, long mostWork, BooleanSupplier stopped) {
        this.map = map;
        this.alive = alive;
        this.remaining = alive.mask();
        this.wants = alive.wants();
        this.target = target;
        this.catches = catches;
        this.mostOrders = mostOrders;
        this.mostWork = mostWork;
        this.stopped = stopped;
        this.reach = new PlanReach(map, this, true);
    }

    PlanEarlier.Late late() {
        return alive.late;
    }

    long work() {
        return reach.work();
    }

    void grow() {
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
                order(n, n.arrivals.values());
            } else {
                parent.open++;
                open.add(n);
            }
        }
        closed(parent);
    }

    private void order(Node node, Collection<Arrival> ends) {
        orders.add(new Order(node.contacts(), node.room, node.repeats, node.leaves(ends)));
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
        List<List<Arrival>> byTick = new ArrayList<List<Arrival>>();
        for (int t = 0; t <= target; t++) {
            byTick.add(new ArrayList<Arrival>());
        }
        for (Arrival a : node.arrivals.values()) {
            byTick.get(a.tick).add(a);
        }
        List<Strand> strands = new ArrayList<Strand>();
        for (int t = 0; t <= target; t++) {
            for (Arrival a : byTick.get(t)) {
                if (a.bounce > PlanReach.BOUNCE && t < target) {
                    leaving = new Strand(a, a.cells);
                    reach.bounce(node.contact, t, a.cells, a.bounce, target);
                } else {
                    join(strands, new Strand(a, a.cells));
                }
            }
            if (t == target) {
                ends(node, strands);
                break;
            }
            List<Strand> later = new ArrayList<Strand>();
            for (Strand strand : strands) {
                leaving = strand;
                if (alive.leaves(node.contact, t)) {
                    reach.leave(node.contact, t, strand.cells, target);
                }
                strand.cells = useful(node.contact, t + 1, reach.stay(node.contact, strand.cells));
                if (strand.cells != null) {
                    join(later, strand);
                }
            }
            strands = later;
        }
        settle();
    }

    private void ends(Node node, List<Strand> strands) {
        if (only != null && node.depth != only.size()) {
            return;
        }
        Set<Arrival> ends = Collections.newSetFromMap(new IdentityHashMap<Arrival, Boolean>());
        for (Strand strand : strands) {
            if (alive.aim.goals() && map.goals[node.contact] && reach.within(strand.cells, map.goalCells) != null) {
                ends.addAll(strand.from);
            }
        }
        if (!ends.isEmpty()) {
            order(node, ends);
        }
    }

    private static void join(List<Strand> strands, Strand fresh) {
        for (int i = strands.size() - 1; i >= 0; i--) {
            Strand known = strands.get(i);
            if (fresh.cells.inside(known.cells)) {
                known.from.addAll(fresh.from);
                return;
            }
            if (known.cells.inside(fresh.cells)) {
                fresh.from.addAll(known.from);
                strands.remove(i);
            }
        }
        strands.add(fresh);
    }

    private boolean allows(int contact) {
        return only == null || parent.depth < only.size() && only.get(parent.depth) == contact;
    }

    private PlanCells useful(int surface, int tick, PlanCells cells) {
        return cells == null ? null : reach.within(cells, tick > target ? null : remaining[target - tick][surface]);
    }

    private void arrive(int contact, int leave, int tick, double bounce, PlanCells cells) {
        if (!allows(contact)) {
            return;
        }
        Node child = children.computeIfAbsent(contact, k -> new Node(contact, parent));
        long key = tick + TICK_SPAN * Math.round(bounce * BOUNCE_SCALE);
        Arrival known = child.arrivals.get(key);
        if (known == null) {
            known = new Arrival(tick, bounce, cells);
            child.arrivals.put(key, known);
        } else {
            known.cells.add(cells);
        }
        known.link(leave, leaving == null ? Collections.<Arrival>emptySet() : leaving.from);
    }

    @Override
    public boolean wants(int contact, int tick) {
        return allows(contact) && wants.contact(contact, tick);
    }

    @Override
    public double lowest(int tick) {
        return wants.lowest(tick);
    }

    @Override
    public boolean expects(PlanReach.Climb climb) {
        return alive.expects(climb) && catches.arrives(climb, target - climb.touch);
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
        return known != null && leaving != null && known.linked(leg.leave, leaving.from);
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

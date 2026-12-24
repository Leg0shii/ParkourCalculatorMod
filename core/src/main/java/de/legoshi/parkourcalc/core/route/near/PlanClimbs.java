package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.locks.ReentrantReadWriteLock;

final class PlanClimbs {

    private static final int FEW_LINKS = 16;
    private static final int[] NO_LINKS = new int[0];
    private static final Node[] NO_NODES = new Node[0];
    private static final long[] NO_DELAYS = new long[0];
    private static final long[][] NO_TICKS = new long[0][];
    private static final PlanCells[][] NO_CELLS = new PlanCells[0][];

    static final class Node {
        final int id;
        final int ladder;
        final int height;
        final boolean wet;
        final long key;
        double exact = Double.NaN;
        private int[] places = NO_LINKS;
        private final List<Node> before = new ArrayList<Node>(2);
        private int[] beforeLinks = NO_LINKS;
        private Node[] links = NO_NODES;
        private int[] linked = NO_LINKS;
        private long[] delays = NO_DELAYS;
        private int furthest;
        private int count;
        private int[] fallsOn = NO_LINKS;
        private long[][] fallTicks = NO_TICKS;
        private PlanCells[][] fallCells = NO_CELLS;
        private int falls;

        Node(int id, PlanReach.Climb climb, boolean wet) {
            this.wet = wet;
            this.id = id;
            this.ladder = climb.ladder;
            this.height = climb.height;
            this.key = key(climb);
        }

        private int link(Node node) {
            int known = linkTo(node);
            if (known >= 0) {
                return known;
            }
            if (count == links.length) {
                int room = grown(count);
                links = Arrays.copyOf(links, room);
                linked = Arrays.copyOf(linked, room);
                delays = Arrays.copyOf(delays, room * PlanTicks.WORDS);
            }
            links[count] = node;
            linked[count] = node.id;
            furthest = Math.max(furthest, node.id);
            node.follows(this, count);
            count++;
            if (2 * count > places.length && count > FEW_LINKS) {
                places = new int[4 * Integer.highestOneBit(count)];
                for (int i = 0; i < count; i++) {
                    place(i);
                }
            } else if (count > FEW_LINKS) {
                place(count - 1);
            }
            return count - 1;
        }

        private int linkTo(Node node) {
            if (count > FEW_LINKS) {
                for (int i = slot(node.id); places[i] != 0; i = i + 1 & places.length - 1) {
                    if (links[places[i] - 1] == node) {
                        return places[i] - 1;
                    }
                }
                return -1;
            }
            for (int i = 0; i < count; i++) {
                if (links[i] == node) {
                    return i;
                }
            }
            return -1;
        }

        private void place(int link) {
            int i = slot(linked[link]);
            while (places[i] != 0) {
                i = i + 1 & places.length - 1;
            }
            places[i] = link + 1;
        }

        private int slot(int id) {
            return (id * 0x9E3779B9 >>> 16) & places.length - 1;
        }

        private static int grown(int count) {
            return count < 2 ? count + 1 : count + (count >> 1);
        }

        private void follows(Node node, int link) {
            if (before.size() == beforeLinks.length) {
                beforeLinks = Arrays.copyOf(beforeLinks, grown(beforeLinks.length));
            }
            beforeLinks[before.size()] = link;
            before.add(node);
        }

        private int onto(int surface) {
            for (int i = 0; i < falls; i++) {
                if (fallsOn[i] == surface) {
                    return i;
                }
            }
            if (falls == fallsOn.length) {
                fallsOn = Arrays.copyOf(fallsOn, grown(falls));
                fallTicks = Arrays.copyOf(fallTicks, grown(falls));
                fallCells = Arrays.copyOf(fallCells, grown(falls));
            }
            fallsOn[falls] = surface;
            fallTicks[falls] = PlanTicks.none();
            fallCells[falls] = new PlanCells[0];
            return falls++;
        }

        private void lands(int fall, int ticks, PlanCells cells) {
            PlanCells[] at = fallCells[fall];
            if (ticks >= at.length) {
                at = Arrays.copyOf(at, ticks + 8);
                fallCells[fall] = at;
            }
            PlanCells known = at[ticks] == null ? cells : at[ticks].copy();
            if (at[ticks] != null) {
                known.add(cells);
            }
            at[ticks] = known;
        }

        private boolean meets(int fall, int ticks, PlanCells later) {
            PlanCells[] at = fallCells[fall];
            return ticks < at.length && at[ticks] != null && at[ticks].meets(later);
        }
    }

    private static final class Nodes {
        private volatile AtomicReferenceArray<Node> slots = new AtomicReferenceArray<Node>(256);
        private int count;

        private static int slot(long key, int size) {
            return (int) (key * 0x9E3779B97F4A7C15L >>> 32) & size - 1;
        }

        Node get(long key) {
            AtomicReferenceArray<Node> at = slots;
            int size = at.length();
            for (int i = slot(key, size); ; i = i + 1 & size - 1) {
                Node node = at.get(i);
                if (node == null || node.key == key) {
                    return node;
                }
            }
        }

        void put(Node node) {
            AtomicReferenceArray<Node> at = slots;
            if (2 * ++count > at.length()) {
                AtomicReferenceArray<Node> more = new AtomicReferenceArray<Node>(2 * at.length());
                for (int i = 0; i < at.length(); i++) {
                    if (at.get(i) != null) {
                        put(more, at.get(i));
                    }
                }
                put(more, node);
                slots = more;
                return;
            }
            put(at, node);
        }

        private static void put(AtomicReferenceArray<Node> to, Node node) {
            int size = to.length();
            int i = slot(node.key, size);
            while (to.get(i) != null) {
                i = i + 1 & size - 1;
            }
            to.set(i, node);
        }
    }

    static final class Arrivals {
        private long[] ticks = new long[64 * PlanTicks.WORDS];

        private int at(int id) {
            int at = id * PlanTicks.WORDS;
            if (at >= ticks.length) {
                ticks = Arrays.copyOf(ticks, Math.max(2 * ticks.length, at + PlanTicks.WORDS));
            }
            return at;
        }

        void add(Node node, int tick) {
            int at = at(node.id);
            PlanTicks.set(ticks, at, tick);
        }

        void add(Node node, long[] bits, int later) {
            int at = at(node.id);
            PlanTicks.addLater(ticks, at, bits, later);
        }

        boolean has(Node node, int tick) {
            int at = at(node.id);
            return PlanTicks.has(ticks, at, tick);
        }

        void pass(Node node, int tick) {
            int count = node.count;
            at(node.furthest);
            PlanTicks.addLater(ticks, node.linked, node.delays, count, tick);
        }
    }

    final class Ends {
        private final int through = PlanClimbs.this.through;
        private final int size = PlanClimbs.this.size;
        private final Ends whole;
        private final Node[] nodes = all.toArray(new Node[0]);
        private final long[][] before = new long[nodes.length][PlanTicks.WORDS];
        private final long[][] ticks = new long[nodes.length][PlanTicks.WORDS];
        private final long[][] standing = new long[surfaces][PlanTicks.WORDS];
        private final List<PlanCells[]> layers = new ArrayList<PlanCells[]>();
        private final int[] lucky = new int[nodes.length];
        private final boolean[] leads = new boolean[nodes.length];
        private final boolean[] told = new boolean[nodes.length];
        private int links = size;
        private int left;

        private boolean serves(int until) {
            return through >= until || size >= settled;
        }

        private Ends(Ends whole) {
            this.whole = whole;
        }

        private void tell(Node ended) {
            for (Node node : ended.before) {
                if (node.id < leads.length) {
                    leads[node.id] = true;
                }
            }
        }

        private void add(PlanCells[] layer) {
            for (int i = 0; i < told.length && links != PlanClimbs.this.size; i++) {
                if (told[i]) {
                    tell(nodes[i]);
                }
            }
            links = PlanClimbs.this.size;
            for (Node node : nodes) {
                if (ends(node)) {
                    PlanTicks.set(ticks[node.id], left);
                }
            }
            for (int s = 0; s < surfaces; s++) {
                PlanTicks.age(standing[s], layer[s] != null);
            }
            for (int i = 0; i < before.length; i++) {
                boolean now = PlanTicks.has(ticks[i], left);
                PlanTicks.age(before[i], now);
                if (now && !told[i]) {
                    told[i] = true;
                    tell(nodes[i]);
                }
            }
            layers.add(layer);
            left++;
        }

        private void addAll(PlanCells[][] all) {
            int last = Math.min(all.length, PlanTicks.MOST) - 1;
            long[][] on = new long[surfaces][];
            Deque<Node> open = new ArrayDeque<Node>();
            long[][] fresh = new long[nodes.length][];
            for (Node node : nodes) {
                long[] own = ticks[node.id];
                if (whole != null && node.wet) {
                    if (node.id < whole.ticks.length) {
                        System.arraycopy(whole.ticks[node.id], 0, own, 0, PlanTicks.WORDS);
                        PlanTicks.keepUpTo(own, last);
                    }
                } else {
                    for (int i = 0; i < node.falls; i++) {
                        int surface = node.fallsOn[i];
                        on[surface] = on[surface] == null ? standing(all, surface, last) : on[surface];
                        falls(node, i, on[surface], all, last);
                    }
                }
                if (PlanTicks.first(own) >= 0) {
                    fresh[node.id] = own.clone();
                    open.add(node);
                }
            }
            while (!open.isEmpty()) {
                Node node = open.poll();
                long[] more = fresh[node.id];
                fresh[node.id] = null;
                for (int i = 0; i < node.before.size(); i++) {
                    Node to = node.before.get(i);
                    if (to.id < nodes.length && (whole == null || !to.wet)) {
                        reaches(to, node.beforeLinks[i], more, last, fresh, open);
                    }
                }
            }
        }

        private long[] standing(PlanCells[][] all, int surface, int last) {
            long[] out = PlanTicks.none();
            for (int left = 0; left <= last; left++) {
                if (all[left][surface] != null) {
                    PlanTicks.set(out, left);
                }
            }
            return out;
        }

        private void falls(Node node, int fall, long[] standing, PlanCells[][] all, int last) {
            long[] own = ticks[node.id];
            long[] open = PlanTicks.none();
            for (int word = 0; word < PlanTicks.WORDS; word++) {
                for (long left = node.fallTicks[fall][word]; left != 0L; left &= left - 1L) {
                    int after = 64 * word + Long.numberOfTrailingZeros(left);
                    if (after > 0) {
                        Arrays.fill(open, 0L);
                        PlanTicks.addLater(open, standing, after);
                        PlanTicks.keepUpTo(open, last);
                        meets(node, fall, after, open, own, all);
                    }
                }
            }
        }

        private void meets(Node node, int fall, int after, long[] open, long[] own, PlanCells[][] all) {
            for (int word = 0; word < PlanTicks.WORDS; word++) {
                for (long at = open[word] & ~own[word]; at != 0L; at &= at - 1L) {
                    int left = 64 * word + Long.numberOfTrailingZeros(at);
                    if (node.meets(fall, after, all[left - after][node.fallsOn[fall]])) {
                        PlanTicks.set(own, left);
                    }
                }
            }
        }

        private void reaches(Node to, int link, long[] more, int last, long[][] fresh, Deque<Node> open) {
            long[] own = ticks[to.id];
            long[] all = own.clone();
            for (int word = 0; word < PlanTicks.WORDS; word++) {
                for (long left = to.delays[link * PlanTicks.WORDS + word]; left != 0L; left &= left - 1L) {
                    int after = 64 * word + Long.numberOfTrailingZeros(left);
                    if (after > 0) {
                        PlanTicks.addLater(all, more, after);
                    }
                }
            }
            PlanTicks.keepUpTo(all, last);
            boolean grows = false;
            for (int word = 0; word < PlanTicks.WORDS; word++) {
                long added = all[word] & ~own[word];
                if (added != 0L) {
                    if (fresh[to.id] == null) {
                        fresh[to.id] = PlanTicks.none();
                        grows = true;
                    }
                    fresh[to.id][word] |= added;
                    own[word] |= added;
                }
            }
            if (grows) {
                open.add(to);
            }
        }

        private boolean ends(Node node) {
            if (whole != null && node.wet) {
                return node.id < whole.ticks.length && PlanTicks.has(whole.ticks[node.id], left);
            }
            for (int i = 0; i < node.falls; i++) {
                if (lands(node, i, standing[node.fallsOn[i]])) {
                    return true;
                }
            }
            return leads[node.id] && (links(node, lucky[node.id], Math.min(lucky[node.id] + 1, node.count)) || links(node, 0, node.count));
        }

        private boolean links(Node node, int from, int to) {
            for (int i = from; i < to; i++) {
                if (node.linked[i] < before.length && PlanTicks.meet(node.delays, i * PlanTicks.WORDS, before[node.linked[i]])) {
                    lucky[node.id] = i;
                    return true;
                }
            }
            return false;
        }

        private boolean lands(Node node, int fall, long[] standing) {
            for (int i = 0; i < PlanTicks.WORDS; i++) {
                for (long both = node.fallTicks[fall][i] & standing[i]; both != 0L; both &= both - 1L) {
                    int ticks = 64 * i + Long.numberOfTrailingZeros(both);
                    if (node.meets(fall, ticks, layers.get(left - ticks)[node.fallsOn[fall]])) {
                        return true;
                    }
                }
            }
            return false;
        }

        private int[] from(int surface) {
            Map<Node, long[]> at = grabs.get(surface);
            int[] out = null;
            if (at != null) {
                for (Map.Entry<Node, long[]> e : at.entrySet()) {
                    int ticks = e.getKey().id < before.length ? PlanTicks.last(e.getValue(), before[e.getKey().id]) : -1;
                    if (ticks >= 0) {
                        out = out == null ? new int[ladders.length] : out;
                        out[e.getKey().ladder] = Math.max(out[e.getKey().ladder], ticks);
                    }
                }
            }
            return whole == null ? out : byPlunge(surface, out);
        }

        private int[] byPlunge(int surface, int[] dry) {
            Map<Node, long[]> at = plunges.get(surface);
            int[] out = dry;
            if (at != null) {
                for (Map.Entry<Node, long[]> e : at.entrySet()) {
                    Node node = e.getKey();
                    for (int ticks = Math.min(left, PlanTicks.MOST - 1); node.id < whole.ticks.length && ticks > 0; ticks--) {
                        if (PlanTicks.has(e.getValue(), ticks) && PlanTicks.has(whole.ticks[node.id], left - ticks)) {
                            out = out == null ? new int[ladders.length] : out;
                            out[node.ladder] = Math.max(out[node.ladder], ticks);
                            break;
                        }
                    }
                }
            }
            return out;
        }
    }

    Ends ends(Ends whole) {
        lock.readLock().lock();
        try {
            return new Ends(whole);
        } finally {
            lock.readLock().unlock();
        }
    }

    int[][] from(Ends ends, PlanCells[] last) {
        lock.readLock().lock();
        try {
            ends.add(last);
            int[][] out = new int[surfaces][];
            for (int s = 0; s < surfaces; s++) {
                out[s] = ends.from(s);
            }
            return out;
        } finally {
            lock.readLock().unlock();
        }
    }

    private final int surfaces;
    private final PlanLadder[] ladders;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<PlanCells[][], PlanCells[][]> wholes = Collections.synchronizedMap(new WeakHashMap<PlanCells[][], PlanCells[][]>());
    private final Map<PlanCells[][], PlanCells[][]> longer = Collections.synchronizedMap(new WeakHashMap<PlanCells[][], PlanCells[][]>());
    private final Nodes nodes = new Nodes();
    private final List<Node> all = new ArrayList<Node>();
    private final Map<Integer, Map<Node, long[]>> grabs = new HashMap<Integer, Map<Node, long[]>>();
    private final Map<Integer, Map<Node, long[]>> plunges = new HashMap<Integer, Map<Node, long[]>>();
    private final Map<PlanCells[][], Latest> reaches = Collections.synchronizedMap(new WeakHashMap<PlanCells[][], Latest>());
    private volatile int size;
    private volatile int settled;
    private volatile int through = -1;

    PlanClimbs(PlanMap map) {
        this.surfaces = map.surfaces.length;
        this.ladders = map.ladders;
    }

    int size() {
        return settled;
    }

    void settle(int tick) {
        settled = size;
        through = tick;
    }

    Ends fresh(Ends had, PlanCells[][] remaining, int until) {
        return had != null && had.serves(until) ? had : ends(remaining, until);
    }

    boolean arrives(Ends ends, PlanReach.Climb climb, int target) {
        return arrives(ends, climb.ladder, climb.touch, climb.height, target);
    }

    boolean arrives(Ends ends, int ladder, int touch, int height, int target) {
        long[] ticks = arrivals(ends, ladder, height);
        return ticks != null && PlanTicks.has(ticks, target - touch);
    }

    long[] arrivals(Ends ends, int ladder, int height) {
        Node node = nodes.get(key(ladder, height));
        return node == null || node.id >= ends.ticks.length ? null : ends.ticks[node.id];
    }

    Node node(PlanReach.Climb climb) {
        RunGroup.check();
        Node known = nodes.get(key(climb));
        if (known != null) {
            return known;
        }
        lock.writeLock().lock();
        try {
            known = nodes.get(key(climb));
            if (known == null) {
                known = new Node(all.size(), climb, ladders[climb.ladder].wet());
                all.add(known);
                nodes.put(known);
            }
            return known;
        } finally {
            lock.writeLock().unlock();
        }
    }

    double exact(PlanReach.Climb climb) {
        Node node = nodes.get(key(climb));
        return node == null ? Double.NaN : node.exact;
    }

    interface Next {
        boolean goesOn(Node node, int ticks);
    }

    boolean leads(int ladder, int height, int ticks, Next next) {
        Node node = nodes.get(key(ladder, height));
        for (int i = 0; node != null && i < node.count; i++) {
            for (int word = 0; word < PlanTicks.WORDS; word++) {
                for (long left = node.delays[i * PlanTicks.WORDS + word]; left != 0L; left &= left - 1L) {
                    int after = ticks - 64 * word - Long.numberOfTrailingZeros(left);
                    if (after > 0 && next.goesOn(node.links[i], after)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static long key(PlanReach.Climb climb) {
        return key(climb.ladder, climb.height);
    }

    static long key(int ladder, int height) {
        return (long) ladder << 32 | height & 0xFFFFFFFFL;
    }

    void grabbed(PlanReach.Leg leg, PlanReach.Climb climb) {
        lock.writeLock().lock();
        try {
            if (leg.from >= 0) {
                add(grabs.computeIfAbsent(leg.from, k -> new LinkedHashMap<Node, long[]>()), node(climb), climb.touch - leg.leave);
                if (PlanMovesPlunges.plunges(leg)) {
                    add(plunges.computeIfAbsent(leg.from, k -> new LinkedHashMap<Node, long[]>()), node(climb), climb.touch - leg.leave);
                }
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    void grabbed(int surface, Node node, long[] ticks) {
        lock.writeLock().lock();
        try {
            if (surface >= 0) {
                size += PlanTicks.join(grabs.computeIfAbsent(surface, k -> new LinkedHashMap<Node, long[]>()).computeIfAbsent(node, k -> PlanTicks.none()), ticks);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    void plunged(int surface, Node node, long[] ticks) {
        if (surface < 0 || PlanTicks.first(ticks) < 0) {
            return;
        }
        lock.writeLock().lock();
        try {
            size += PlanTicks.join(plunges.computeIfAbsent(surface, k -> new LinkedHashMap<Node, long[]>()).computeIfAbsent(node, k -> PlanTicks.none()), ticks);
        } finally {
            lock.writeLock().unlock();
        }
    }

    void landed(Node node, int surface, int ticks, PlanCells cells) {
        lock.writeLock().lock();
        try {
            int fall = node.onto(surface);
            node.lands(fall, ticks, cells);
            count(node.fallTicks[fall], ticks);
        } finally {
            lock.writeLock().unlock();
        }
    }

    void chained(Node node, Node next, long[] ticks) {
        lock.writeLock().lock();
        try {
            int link = node.link(next);
            size += PlanTicks.join(node.delays, link * PlanTicks.WORDS, ticks);
        } finally {
            lock.writeLock().unlock();
        }
    }

    private <K> void add(Map<K, long[]> to, K key, int ticks) {
        count(to.computeIfAbsent(key, k -> PlanTicks.none()), ticks);
    }

    private void count(long[] bits, int ticks) {
        if (!PlanTicks.has(bits, ticks)) {
            PlanTicks.set(bits, ticks);
            size++;
        }
    }

    PlanCells[][] shorter(PlanCells[][] all, PlanCells[][] first) {
        longer.put(first, all);
        return first;
    }

    private Ends ends(PlanCells[][] table, int until) {
        PlanCells[][] all = longer.get(table);
        PlanCells[][] remaining = all == null ? table : all;
        Latest latest = reaches.computeIfAbsent(remaining, k -> new Latest());
        Ends ends = latest.ends;
        if (ends != null && ends.serves(until)) {
            return ends;
        }
        PlanCells[][] whole = wholes.get(remaining);
        Ends wide = whole == null ? null : ends(whole, until);
        synchronized (latest) {
            ends = latest.ends;
            if (ends == null || !ends.serves(until)) {
                lock.readLock().lock();
                try {
                    ends = over(remaining, wide);
                } finally {
                    lock.readLock().unlock();
                }
                latest.ends = ends;
            }
            return ends;
        }
    }

    private static final class Latest {
        volatile Ends ends;
    }

    int[] latest(PlanCells[][] remaining, int target, int ladders, int until) {
        int[] out = new int[ladders];
        Arrays.fill(out, -1);
        Ends ends = ends(remaining, until);
        for (Node node : ends.nodes) {
            int left = PlanTicks.first(ends.ticks[node.id]);
            out[node.ladder] = left < 0 ? out[node.ladder] : Math.max(out[node.ladder], target - left);
        }
        return out;
    }

    private Ends over(PlanCells[][] remaining, Ends whole) {
        Ends out = new Ends(whole);
        out.addAll(remaining);
        return out;
    }

    void partOf(PlanCells[][] whole, PlanCells[][] part) {
        wholes.put(part, whole);
    }
}

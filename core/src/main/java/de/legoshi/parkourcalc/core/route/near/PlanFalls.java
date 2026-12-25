package de.legoshi.parkourcalc.core.route.near;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

final class PlanFalls {

    private static final double CLOSE = 4.0e-6;

    static final class Fall {
        private final PlanReach.Leg leg;
        private final Group group;
        private final int tick;
        private final double height;
        private final double motion;
        private final PlanReach.Landings to;
        private final int pool;
        private final List<Dive> dives = new ArrayList<Dive>();

        Fall(PlanMap map, PlanReach.Leg leg, Group group, int tick, double height, double motion, PlanReach.Landings to) {
            this.motion = motion;
            this.pool = map.ladders[leg.climb.ladder].pool;
            this.leg = leg;
            this.group = group;
            this.tick = tick;
            this.height = height;
            this.to = to;
        }

        void dive(Shores shores) {
            for (Dive d : dives) {
                shores.reach(d, leg);
            }
        }
    }

    interface Shore {
        void at(int wall, int lowest, long[] ticks);
    }

    static final class Shores {
        private static final int AROUND = 6;
        private final PlanMap map;
        private final PlanReach reach;
        private final int limit;
        private final long[][][] ticks;
        private final int[] lowest;
        private final Map<Integer, boolean[][]> back = new HashMap<Integer, boolean[][]>();

        Shores(PlanMap map, int limit) {
            this.map = map;
            this.limit = limit;
            this.reach = new PlanReach(map, null, false);
            this.ticks = new long[map.pools.length][][];
            this.lowest = new int[map.pools.length];
            for (int i = 0; i < ticks.length; i++) {
                PlanPool pool = map.pools[i];
                lowest[i] = PlanPool.height(pool.low - AROUND);
                ticks[i] = new long[pool.walls.length][];
            }
        }

        private void reach(Dive dive, PlanReach.Leg leg) {
            PlanPool pool = map.pools[dive.pool];
            PlanPool.Swims swims = pool.swims(map.ladders, dive.height, dive.motion);
            int[] kinds = pool.kinds(map.ladders);
            boolean[] turned = back.computeIfAbsent(leg.climb.ladder, k -> new boolean[map.pools.length][])[dive.pool];
            if (turned == null) {
                turned = reach.turnedBack(leg, pool);
                back.get(leg.climb.ladder)[dive.pool] = turned;
            }
            int most = (int) ((2L << Math.min(30, limit - dive.tick)) - 1L);
            int word = dive.tick >> 6;
            int shift = dive.tick & 63;
            for (int i = 0; i < kinds.length; i++) {
                int[] kicks = dive.reached[i] ? swims.ticks[kinds[i]] : null;
                if (kicks == null) {
                    continue;
                }
                int[] heights = swims.heights[kinds[i]];
                int allowed = turned[i] ? most & -1 << PlanReach.TURNING : most;
                long[] at = room(dive.pool, i, heights[heights.length - 1] - lowest[dive.pool] + 1);
                for (int h = 0; h < kicks.length; h++) {
                    long bits = kicks[h] & allowed;
                    if (bits != 0L) {
                        int to = (heights[h] - lowest[dive.pool]) * PlanTicks.WORDS + word;
                        at[to] |= bits << shift;
                        if (shift > 0 && word + 1 < PlanTicks.WORDS) {
                            at[to + 1] |= bits >>> 64 - shift;
                        }
                    }
                }
            }
        }

        private long[] room(int pool, int wall, int heights) {
            long[] known = ticks[pool][wall];
            if (known == null || known.length < heights * PlanTicks.WORDS) {
                known = known == null ? new long[heights * PlanTicks.WORDS] : Arrays.copyOf(known, heights * PlanTicks.WORDS);
                ticks[pool][wall] = known;
            }
            return known;
        }

        void hand(Shore shore) {
            for (int p = 0; p < ticks.length; p++) {
                for (int i = 0; i < ticks[p].length; i++) {
                    long[] at = ticks[p][i];
                    int from = 0;
                    int to = at == null ? 0 : at.length;
                    while (from < to && at[from] == 0L) {
                        from++;
                    }
                    while (to > from && at[to - 1] == 0L) {
                        to--;
                    }
                    if (from < to) {
                        int low = from / PlanTicks.WORDS;
                        int high = (to - 1) / PlanTicks.WORDS + 1;
                        shore.at(map.pools[p].walls[i], lowest[p] + low, Arrays.copyOfRange(at, low * PlanTicks.WORDS, high * PlanTicks.WORDS));
                    }
                    ticks[p][i] = null;
                }
            }
        }
    }

    static final class Outline {
        final PlanCells cells;
        private final int hash;

        Outline(PlanCells cells) {
            this.cells = cells;
            long all = 31L * (31L * (31L * cells.low + cells.high) + cells.west) + cells.east;
            all = 31L * (31L * all + Double.doubleToLongBits(cells.speed)) + Double.doubleToLongBits(cells.spill);
            for (int i = 0, size = cells.size(); i < size; i++) {
                all = 0x9E3779B97F4A7C15L * (all ^ cells.bits[i]);
                all ^= all >>> 32;
            }
            this.hash = (int) all;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Outline && ((Outline) other).hash == hash && cells.same(((Outline) other).cells);
        }
    }

    static final class Group {
        private final PlanCells cells;
        private final boolean own;
        private final List<List<Fall>> falls = new ArrayList<List<Fall>>();

        Group(PlanCells cells) {
            this.cells = cells;
            this.own = !cells.leads;
            cells.leads = true;
        }

        private void add(Fall fall) {
            for (List<Fall> alike : falls) {
                if (alike.get(0).motion == fall.motion && alike.get(0).pool == fall.pool) {
                    alike.add(fall);
                    return;
                }
            }
            falls.add(new ArrayList<Fall>());
            falls.get(falls.size() - 1).add(fall);
        }
    }

    private static final class Spot {
        final PlanCells cells;
        private final PlanCells[] inside;
        private final boolean[][] reached;
        private final Spot[] dry;
        private Next next;
        private int west = -1;
        private int east = -1;
        private boolean spent;

        Spot(PlanCells cells, int pools) {
            this.cells = cells;
            this.inside = new PlanCells[pools];
            this.reached = new boolean[pools][];
            this.dry = new Spot[pools];
        }

        void measure() {
            int width = cells.width();
            for (int w = 0; w < width; w++) {
                long any = 0L;
                for (int i = w, size = cells.size(); i < size; i += width) {
                    any |= cells.bits[i];
                }
                if (any != 0L) {
                    west = west < 0 ? (cells.west + w) * 64 + Long.numberOfTrailingZeros(any) : west;
                    east = (cells.west + w) * 64 + 63 - Long.numberOfLeadingZeros(any);
                }
            }
        }
    }

    private static final class Next {
        final long[] through;
        final long[] at;
        final int onto;
        final Spot spot;
        final Next more;

        Next(long[] through, long[] at, int onto, Spot spot, Next more) {
            this.through = through;
            this.at = at;
            this.onto = onto;
            this.spot = spot;
            this.more = more;
        }
    }

    private static final class Dive {
        final int pool;
        final boolean[] reached;
        final int tick;
        final double height;
        final double motion;

        Dive(int pool, boolean[] reached, int tick, double height, double motion) {
            this.pool = pool;
            this.reached = reached;
            this.tick = tick;
            this.height = height;
            this.motion = motion;
        }
    }

    private final PlanMap map;
    private final PlanReach reach;
    private final PlanAcross across;
    private final int limit;
    private final Ground ground;
    private final int[][] ladders;
    private final int[][] shores;
    private List<Fall> falls;

    static final class Ground {
        private final double[] heights;
        private final int[][][] tops;
        private final double[] edges;

        Ground(PlanMap map) {
            PlanSurface[] flats = Arrays.stream(map.surfaces).filter(s -> !s.perch).sorted(Comparator.comparingDouble(s -> s.height)).toArray(PlanSurface[]::new);
            this.heights = Arrays.stream(flats).mapToDouble(s -> s.height).toArray();
            this.tops = new int[flats.length][][];
            for (int s = 0; s < tops.length; s++) {
                List<double[]> rects = flats[s].rects;
                tops[s] = new int[rects.size() + 1][];
                for (int i = 1; i < tops[s].length; i++) {
                    tops[s][i] = around(map, rects.get(i - 1));
                    tops[s][0] = joined(tops[s][0], tops[s][i]);
                }
            }
            this.edges = edges(map);
        }

        private boolean meets(Spot spot, double low, double high, int radius) {
            int at = Arrays.binarySearch(heights, low);
            at = at < 0 ? -at - 1 : at;
            while (at > 0 && heights[at - 1] >= low) {
                at--;
            }
            for (; at < heights.length && heights[at] <= high; at++) {
                if (near(spot, tops[at], radius)) {
                    return true;
                }
            }
            return false;
        }
    }

    PlanFalls(PlanMap map, int limit) {
        this.map = map;
        this.limit = limit;
        this.reach = new PlanReach(map, null, false);
        this.ground = map.ground();
        this.shores = new int[map.pools.length][];
        for (int i = 0; i < shores.length; i++) {
            shores[i] = around(map, map.pools[i].rect());
        }
        this.ladders = new int[map.ladders.length][];
        for (int i = 0; i < ladders.length; i++) {
            ladders[i] = around(map.columns[i]);
        }
        this.across = new PlanAcross(map);
    }

    private static int[] around(PlanCells places) {
        int[] box = {Integer.MAX_VALUE, -1, Integer.MAX_VALUE, -1};
        for (int z = places.low; z <= places.high; z++) {
            for (int w = places.west; w <= places.east; w++) {
                long here = places.at(z, w);
                box = here == 0L ? box : joined(box, new int[]{w * 64 + Long.numberOfTrailingZeros(here), w * 64 + 63 - Long.numberOfLeadingZeros(here), z, z});
            }
        }
        return box;
    }

    private static int[] around(PlanMap map, double[] rect) {
        return new int[]{map.column(rect[0], -1.0), map.column(rect[1], 1.0), map.row(rect[2], -1.0), map.row(rect[3], 1.0)};
    }

    private static int[] joined(int[] a, int[] b) {
        return a == null ? b : new int[]{Math.min(a[0], b[0]), Math.max(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[3], b[3])};
    }

    private static boolean near(Spot spot, int[] box, int radius) {
        return spot.west - radius <= box[1] && spot.east + radius >= box[0] && spot.cells.low - radius <= box[3] && spot.cells.high + radius >= box[2];
    }

    private static boolean near(Spot spot, int[][] boxes, int radius) {
        if (boxes.length == 0 || !near(spot, boxes[0], radius)) {
            return false;
        }
        for (int i = 1; i < boxes.length; i++) {
            if (near(spot, boxes[i], radius)) {
                return true;
            }
        }
        return false;
    }

    private int meeting(Spot spot, double low, double high, double motion, Fall fall) {
        if (spot.west < 0) {
            spot.measure();
        }
        double grown = spot.cells.spill;
        double speed = spot.cells.speed;
        double under = low;
        double over = high;
        double vy = motion;
        for (int n = 0; over >= map.lowest - PlanReach.DEPTH; n++) {
            vy = PlanReach.settled(vy);
            int radius = n == 0 ? 0 : (int) grown + 1;
            if (ground.meets(spot, under + vy - PlanReach.SAME, over + PlanReach.SAME, radius)) {
                return n;
            }
            for (int i = 0; i < shores.length; i++) {
                if (i != fall.pool && map.pools[i].side(under) <= 0 && map.pools[i].side(over) >= 0 && near(spot, shores[i], radius)) {
                    return n;
                }
            }
            for (int i = 0; i < ladders.length; i++) {
                if (reach.meetsLadder(fall.leg, spot.cells, i, under, over) && near(spot, ladders[i], radius)) {
                    return n;
                }
            }
            double distance = speed + PlanReach.AIR_PUSH;
            speed = distance * PlanReach.DRAG;
            grown += distance * PlanMap.PER_BLOCK;
            under += vy;
            over += vy;
            vy = PlanReach.falling(vy);
        }
        return PlanMap.NONE;
    }

    long work() {
        return reach.work() + across.work();
    }

    void idle() {
        reach.idle();
        across.idle();
    }

    static Group group(Map<Outline, Group> known, PlanCells cells) {
        Outline outline = new Outline(cells);
        Group group = known.get(outline);
        return group == null ? known.computeIfAbsent(outline, k -> new Group(cells)) : group;
    }

    static void gather(List<Fall> falls, List<Group> groups) {
        for (Fall fall : falls) {
            if (fall.group.falls.isEmpty()) {
                groups.add(fall.group);
            }
            fall.group.add(fall);
        }
    }

    void fall(Group group) {
        Spot start = new Spot(group.cells, map.pools.length);
        for (List<Fall> alike : group.falls) {
            falls = alike;
            falls.sort(Comparator.comparingDouble(f -> f.height));
            double[] y = new double[falls.size()];
            for (int i = 0; i < y.length; i++) {
                y[i] = falls.get(i).height;
            }
            fall(0, y.length, y, start, 0, falls.get(0).motion, false, 0);
        }
        group.cells.leads &= !group.own;
        spend(start);
    }

    private void spend(Spot spot) {
        if (spot == null || spot.spent) {
            return;
        }
        spot.spent = true;
        for (int i = 0; i < spot.inside.length; i++) {
            reach.back(spot.inside[i]);
            spend(spot.dry[i]);
        }
        for (Next next = spot.next; next != null; next = next.more) {
            if (next.onto == PlanMap.NONE) {
                spend(next.spot);
            }
        }
        reach.back(spot.cells);
    }

    private void fall(int from, int to, double[] y, Spot start, int ticks, double motion, boolean bumped, int meets) {
        Spot spot = start;
        int meeting = meets;
        double vy = motion;
        int first = from;
        for (int n = ticks; spot != null; n++) {
            while (first < to && (!lasts(falls.get(first), y[first], vy) || falls.get(first).tick + n >= limit && to - first == 1)) {
                first++;
            }
            if (first == to) {
                return;
            }
            vy = PlanReach.settled(vy);
            if (vy <= 0.0 && n >= meeting) {
                int wait = meeting(spot, y[first], y[to - 1], vy, falls.get(first));
                if (wait < 0) {
                    return;
                }
                meeting = n + wait;
            }
            boolean quiet = vy <= 0.0 && n < meeting;
            int alike = alike(y, first, to, vy, quiet);
            if (alike < to) {
                for (int at = first; at < to; at = alike) {
                    alike = alike(y, at, to, vy, quiet);
                    fall(at, alike, y, spot, n, vy, bumped, meeting);
                }
                return;
            }
            if (quiet) {
                double distance = spot.cells.speed + PlanReach.AIR_PUSH;
                spot = travelled(spot, map.free(y[first] + vy, y[first] + WindowScene.BODY), distance, distance * PlanReach.DRAG, y[first] + vy);
            } else {
                for (int i = 0; i < map.ladders.length; i++) {
                    PlanCells inside = reach.meetsLadder(falls.get(first).leg, spot.cells, i, y[first], y[to - 1]) ? reach.on(spot.cells, map.columns[i]) : null;
                    if (inside != null) {
                        hold(i, first, to, y, inside, n, vy);
                        reach.back(inside);
                    }
                }
                spot = dive(first, to, y, spot, n, vy);
                spot = spot == null ? null : step(first, to, y, spot, n, vy, bumped);
            }
            for (int i = first; i < to; i++) {
                y[i] += vy;
            }
            vy = PlanReach.falling(vy);
        }
    }

    private void hold(int ladder, int from, int to, double[] y, PlanCells inside, int ticks, double vy) {
        PlanAcross.Hover hover = across.hover(ladder, inside);
        for (int at = from; at < to; ) {
            int same = PlanReach.roughly(y[at], map);
            int end = at + 1;
            while (end < to && PlanReach.roughly(y[end], map) == same) {
                end++;
            }
            double height = PlanReach.rough(y[at], map);
            if (map.ladders[ladder].spans(height)) {
                PlanAcross.Catches caught = across.catches(hover, height, vy, limit - ticks);
                for (int i = at; i < end; i++) {
                    falls.get(i).to.catches(caught, falls.get(i).tick + ticks, limit);
                }
            }
            at = end;
        }
    }

    private boolean lasts(Fall fall, double y, double vy) {
        return vy > 0.0 || y >= reach.deepest(fall.leg);
    }

    private static double[] edges(PlanMap map) {
        TreeSet<Double> out = new TreeSet<Double>();
        for (double[] b : map.blocks) {
            out.addAll(Arrays.asList(b[4], b[5], b[4] - WindowScene.BODY, b[5] - WindowScene.BODY));
        }
        for (PlanSurface s : map.surfaces) {
            out.addAll(Arrays.asList(s.height, s.height - PlanReach.STEP));
        }
        for (PlanPool pool : map.pools) {
            for (double shore : pool.shores()) {
                out.add(shore);
            }
        }
        double[] all = new double[out.size()];
        int n = 0;
        for (double edge : out) {
            all[n++] = edge;
        }
        return all;
    }

    private boolean clear(double low, double high) {
        int at = Arrays.binarySearch(ground.edges, low - CLOSE);
        at = at < 0 ? -at - 1 : at;
        return at == ground.edges.length || ground.edges[at] > high + CLOSE;
    }

    private boolean same(double y, double other, double vy, boolean quiet) {
        if (clear(y, other) && clear(y + vy, other + vy)) {
            return true;
        }
        if (quiet) {
            return map.opensAlike(y + vy, y + WindowScene.BODY, other + vy, other + WindowScene.BODY)
                    && map.opensAlike(y + vy, y + vy + WindowScene.BODY, other + vy, other + vy + WindowScene.BODY);
        }
        for (PlanPool pool : map.pools) {
            if (pool.side(y) != pool.side(other)) {
                return false;
            }
        }
        return map.sameStep(y, other, vy);
    }

    private Spot dive(int from, int to, double[] y, Spot spot, int ticks, double vy) {
        Spot left = spot;
        for (int i = 0; i < map.pools.length; i++) {
            PlanPool pool = map.pools[i];
            if (i == falls.get(from).pool || !pool.spans(y[from])) {
                continue;
            }
            if (spot.reached[i] == null) {
                spot.inside[i] = reach.within(spot.cells, pool.outer);
                spot.reached[i] = spot.inside[i] == null ? new boolean[0] : reach.reached(i, spot.inside[i]);
            }
            if (spot.inside[i] == null) {
                continue;
            }
            for (int k = from; k < to; k++) {
                Fall fall = falls.get(k);
                if (fall.tick + ticks < limit) {
                    fall.dives.add(new Dive(i, spot.reached[i], fall.tick + ticks, y[k], vy));
                }
            }
            if (left != null) {
                if (left.dry[i] == null) {
                    left.dry[i] = new Spot(reach.without(left.cells, pool.inner), map.pools.length);
                }
                left = left.dry[i].cells == null ? null : left.dry[i];
            }
        }
        return left;
    }

    private Spot travelled(Spot spot, long[] through, double distance, double speed, double height) {
        long[] at = map.free(height, height + WindowScene.BODY);
        for (Next known = spot.next; known != null; known = known.more) {
            if (known.through == through && known.at == at && known.onto == PlanMap.NONE) {
                return known.spot;
            }
        }
        for (Next known = spot.next; known != null; known = known.more) {
            if (known.onto == PlanMap.NONE && alike(spot, known.through, through, 0) && alike(spot, known.at, at, (int) (spot.cells.spill + distance * PlanMap.PER_BLOCK) + 1)) {
                spot.next = new Next(through, at, PlanMap.NONE, known.spot, spot.next);
                return known.spot;
            }
        }
        PlanCells open = reach.within(spot.cells, through);
        PlanCells out = open == null ? null : reach.travelled(open, distance, speed, height, height, height + WindowScene.BODY);
        reach.back(open);
        spot.next = new Next(through, at, PlanMap.NONE, out == null ? null : new Spot(out, map.pools.length), spot.next);
        return spot.next.spot;
    }

    private boolean alike(Spot spot, long[] a, long[] b, int radius) {
        if (a == b) {
            return true;
        }
        if (spot.west < 0) {
            spot.measure();
        }
        int west = Math.max(0, spot.west - radius) >> 6;
        int east = Math.min(map.words - 1, spot.east + radius >> 6);
        int south = Math.min(map.rows - 1, spot.cells.high + radius);
        for (int z = Math.max(0, spot.cells.low - radius); z <= south; z++) {
            for (int w = west; w <= east; w++) {
                if (a[z * map.words + w] != b[z * map.words + w]) {
                    return false;
                }
            }
        }
        return true;
    }

    private PlanCells landing(Spot spot, int surface, double y, double distance, double speed) {
        double top = map.surfaces[surface].height;
        long[] through = map.free(top, y + WindowScene.BODY);
        for (Next known = spot.next; known != null; known = known.more) {
            if (known.through == through && known.onto == surface) {
                return known.spot == null ? null : known.spot.cells;
            }
        }
        PlanCells out = reach.landing(spot.cells, surface, y, distance, speed);
        spot.next = new Next(through, null, surface, out == null ? null : new Spot(out, 0), spot.next);
        return out;
    }

    private int alike(double[] y, int from, int to, double vy, boolean quiet) {
        if (to - from == 1 || same(y[from], y[to - 1], vy, quiet)) {
            return to;
        }
        int same = from;
        int other = to - 1;
        while (other - same > 1) {
            int middle = (same + other) >>> 1;
            if (same(y[from], y[middle], vy, quiet)) {
                same = middle;
            } else {
                other = middle;
            }
        }
        return other;
    }

    private Spot step(int from, int to, double[] y, Spot spot, int ticks, double vy, boolean bumped) {
        PlanCells cells = spot.cells;
        double here = y[from];
        double next = here + vy;
        double distance = cells.speed + PlanReach.AIR_PUSH;
        double speed = distance * PlanReach.DRAG;
        if (vy > 0.0) {
            for (double feet : bumped ? new double[0] : map.ceilingsBetween(here, next)) {
                PlanCells below = reach.under(cells, here, feet);
                if (below != null) {
                    double[] under = new double[y.length];
                    Arrays.fill(under, from, to, feet);
                    PlanCells out = reach.travelled(below, distance, speed, feet, feet, feet + WindowScene.BODY);
                    reach.back(below);
                    Spot bumps = out == null ? null : new Spot(out, map.pools.length);
                    fall(from, to, under, bumps, ticks + 1, PlanReach.RESTING, true, 0);
                    spend(bumps);
                }
            }
            return travelled(spot, map.free(here, next + WindowScene.BODY), distance, speed, next);
        } else {
            for (int s : map.landings(here, next, false)) {
                PlanCells out = landing(spot, s, here, distance, speed);
                if (out != null) {
                    land(from, to, s, ticks + 1, out, reach.bounce(s, here, vy));
                }
            }
            for (PlanLift lift : bumped ? new PlanLift[0] : map.liftsBetween(here, next)) {
                PlanCells out = PlanLift.forward(reach, lift, cells, here, distance, speed);
                if (out != null) {
                    land(from, to, lift.onto, ticks + 1, out, 0.0);
                }
            }
            return travelled(spot, map.free(next, here + WindowScene.BODY), distance, speed, next);
        }
    }

    private void land(int from, int to, int surface, int ticks, PlanCells cells, double bounce) {
        Fall last = null;
        for (int i = from; i < to; i++) {
            Fall fall = falls.get(i);
            if (fall.tick + ticks <= limit && !fall.leg.climb.across) {
                if (last == null || last.to != fall.to || last.tick != fall.tick) {
                    fall.to.land(fall.leg, surface, fall.tick + ticks, cells, bounce);
                }
                last = fall;
            }
        }
    }
}

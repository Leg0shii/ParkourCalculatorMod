package de.legoshi.parkourcalc.core.route.near;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class PlanHangs {

    public static final class Way {
        public final int presses;
        public final double height;
        public final double motion;

        Way(int presses, double height, double motion) {
            this.presses = presses;
            this.height = height;
            this.motion = motion;
        }
    }

    static final int MOST_TICKS = 24;
    private static final int MIXED_TICKS = 12;
    private static final int MOST_SLIDES = 2;
    private static final double SAME = 1.0e3;
    private static final int MOST_WAYS = 2;

    private static final int[] NO_WAYS = new int[0];
    private static final int MOST_ARCS = 4096;
    private static volatile WeakReference<Map<Double, Arc>> lent = new WeakReference<Map<Double, Arc>>(null);

    private static final class Arc {
        private volatile List<List<Way>> ways;
        private volatile double[] lowest;

        Arc(double motion) {
            ways = Collections.singletonList(Collections.singletonList(new Way(0, 0.0, motion)));
            lowest = new double[1];
        }

        List<Way> ways(int ticks) {
            return (ways.size() > ticks ? ways : grown(ticks)).get(ticks);
        }

        double lowest(int ticks) {
            if (lowest.length <= ticks) {
                grown(ticks);
            }
            return lowest[ticks];
        }

        private synchronized List<List<Way>> grown(int ticks) {
            if (ways.size() <= ticks) {
                List<List<Way>> more = new ArrayList<List<Way>>(ways);
                double[] low = Arrays.copyOf(lowest, ticks + 1);
                for (int made = more.size(); made <= ticks; made++) {
                    more.add(next(more.get(made - 1), made - 1));
                    for (Way way : more.get(made)) {
                        low[made] = Math.min(low[made], way.height);
                    }
                }
                lowest = low;
                ways = more;
            }
            return ways;
        }
    }

    final double height;
    final double motion;
    private final Map<Double, Arc> arcs;
    private final Arc arc;
    private final Map<Integer, List<Way>> apart = new ConcurrentHashMap<Integer, List<Way>>();
    private final Map<Integer, PlanAcross.Held> held = new ConcurrentHashMap<Integer, PlanAcross.Held>();

    private volatile AtomicReferenceArray<AtomicReferenceArray<int[]>> spanning;
    private volatile AtomicReferenceArray<AtomicReferenceArray<int[]>> every;

    PlanHangs(double height, double motion) {
        this.height = height;
        this.motion = motion;
        this.arcs = arcs();
        this.arc = arcs.computeIfAbsent(motion, Arc::new);
    }

    private static Map<Double, Arc> arcs() {
        Map<Double, Arc> now = lent.get();
        return now == null || now.size() > MOST_ARCS ? fresh() : now;
    }

    private static synchronized Map<Double, Arc> fresh() {
        Map<Double, Arc> now = lent.get();
        if (now == null || now.size() > MOST_ARCS) {
            now = new ConcurrentHashMap<Double, Arc>();
            lent = new WeakReference<Map<Double, Arc>>(now);
        }
        return now;
    }

    public static double move(double motion, boolean sneaks) {
        return sneaks && motion < 0.0 ? 0.0 : Math.max(PlanReach.settled(motion), -PlanReach.SLIDE);
    }

    int[] spanning(int ladder, int ticks, PlanMap map) {
        AtomicReferenceArray<AtomicReferenceArray<int[]>> all = spanning;
        if (all == null) {
            all = new AtomicReferenceArray<AtomicReferenceArray<int[]>>(map.ladders.length);
            spanning = all;
        }
        return known(all, ladder, ticks, map, true);
    }

    int[] every(int ladder, int ticks, PlanMap map) {
        AtomicReferenceArray<AtomicReferenceArray<int[]>> all = every;
        if (all == null) {
            all = new AtomicReferenceArray<AtomicReferenceArray<int[]>>(map.ladders.length);
            every = all;
        }
        return known(all, ladder, ticks, map, false);
    }

    private int[] known(AtomicReferenceArray<AtomicReferenceArray<int[]>> all, int ladder, int ticks, PlanMap map, boolean once) {
        AtomicReferenceArray<int[]> row = all.get(ladder);
        if (row == null) {
            row = new AtomicReferenceArray<int[]>(MOST_TICKS + 1);
            all.set(ladder, row);
        }
        int[] known = row.get(ticks);
        if (known == null) {
            known = spanning(map.ladders[ladder], ticks, map, once);
            row.set(ticks, known);
        }
        return known;
    }

    Way raised(int ticks, int at) {
        return arc.ways(ticks).get(at);
    }

    private int[] spanning(PlanLadder ladder, int ticks, PlanMap map, boolean once) {
        List<Way> ways = arc.ways(ticks);
        int[] out = NO_WAYS;
        int n = 0;
        int[] heights = new int[once ? ways.size() : 0];
        for (int i = 0; i < ways.size(); i++) {
            double at = height + ways.get(i).height;
            if (once) {
                heights[i] = PlanReach.rounded(at, map);
            }
            if (ladder.spans(at) && !(once && told(heights, i))) {
                out = n == out.length ? Arrays.copyOf(out, 2 * n + 2) : out;
                out[n++] = i;
            }
        }
        return n == out.length ? out : Arrays.copyOf(out, n);
    }

    private static boolean told(int[] heights, int at) {
        for (int i = 0; i < at; i++) {
            if (heights[i] == heights[at]) {
                return true;
            }
        }
        return false;
    }

    public List<Way> ways(int ticks) {
        List<Way> out = new ArrayList<Way>();
        for (Way way : arc.ways(ticks)) {
            out.add(new Way(way.presses, height + way.height, way.motion));
        }
        return out;
    }

    List<Way> apart(int ticks, double lowest) {
        List<Way> known = apart.get(ticks);
        return known == null ? parted(ticks, lowest) : known;
    }

    private synchronized List<Way> parted(int ticks, double lowest) {
        for (int made = apart.size(); made <= ticks; made++) {
            Map<Integer, Way> out = new LinkedHashMap<Integer, Way>();
            for (Way way : arc.ways(made)) {
                int at = PlanReach.coarse(height + way.height, lowest);
                if (!out.containsKey(at)) {
                    out.put(at, new Way(way.presses, height + way.height, way.motion));
                }
            }
            apart.put(made, new ArrayList<Way>(out.values()));
        }
        return apart.get(ticks);
    }

    PlanAcross.Held held(PlanMap map, int ladder) {
        PlanAcross.Held known = held.get(ladder);
        return known == null ? made(map, ladder) : known;
    }

    private synchronized PlanAcross.Held made(PlanMap map, int ladder) {
        PlanAcross.Held known = held.get(ladder);
        if (known == null) {
            known = new PlanAcross.Held(map, ladder, this);
            held.put(ladder, known);
        }
        return known;
    }

    public double lowest(int ticks) {
        return height + arc.lowest(ticks);
    }

    private static List<Way> next(List<Way> before, int tick) {
        Map<List<Long>, List<Way>> out = new LinkedHashMap<List<Long>, List<Way>>();
        boolean mixed = tick < MIXED_TICKS;
        for (Way way : before) {
            if (!mixed && tick - Integer.bitCount(way.presses) > MOST_SLIDES) {
                continue;
            }
            for (int sneaks = mixed ? 0 : 1; sneaks < (way.motion < 0.0 ? 2 : 1); sneaks++) {
                double move = move(way.motion, sneaks > 0);
                Way made = new Way(way.presses | sneaks << tick, way.height + move, PlanReach.falling(move));
                out.computeIfAbsent(Arrays.asList(Math.round(made.height * SAME), Math.round(made.motion * SAME)), k -> new ArrayList<Way>()).add(made);
            }
        }
        List<Way> all = new ArrayList<Way>();
        for (List<Way> same : out.values()) {
            same.sort(Comparator.comparingInt(w -> Integer.bitCount(w.presses)));
            all.addAll(same.subList(0, Math.min(MOST_WAYS, same.size())));
        }
        return all;
    }
}

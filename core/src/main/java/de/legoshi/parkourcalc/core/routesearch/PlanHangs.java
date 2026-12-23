package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class PlanHangs {

    static final class Way {
        final int presses;
        final double height;
        final double motion;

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

    private static final int MOST_ARCS = 4096;
    private static final Map<Double, Arc> ARCS = new ConcurrentHashMap<Double, Arc>();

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
    private final Arc arc;
    private final Map<Integer, List<Way>> ways = new ConcurrentHashMap<Integer, List<Way>>();
    private final Map<Integer, List<Way>> rough = new ConcurrentHashMap<Integer, List<Way>>();
    private final Map<Integer, List<Way>> apart = new ConcurrentHashMap<Integer, List<Way>>();
    private final Map<Integer, PlanAcross.Held> held = new ConcurrentHashMap<Integer, PlanAcross.Held>();

    PlanHangs(double height, double motion) {
        this.height = height;
        this.motion = motion;
        if (ARCS.size() > MOST_ARCS) {
            ARCS.clear();
        }
        this.arc = ARCS.computeIfAbsent(motion, Arc::new);
    }

    static double move(double motion, boolean sneaks) {
        return sneaks && motion < 0.0 ? 0.0 : Math.max(PlanReach.settled(motion), -PlanReach.SLIDE);
    }

    List<Way> ways(int ticks) {
        List<Way> known = ways.get(ticks);
        if (known == null) {
            known = new ArrayList<Way>();
            for (Way way : arc.ways(ticks)) {
                known.add(new Way(way.presses, height + way.height, way.motion));
            }
            ways.put(ticks, known);
        }
        return known;
    }

    List<Way> rough(int ticks, PlanMap map) {
        List<Way> known = rough.get(ticks);
        if (known == null) {
            Map<Integer, Way> out = new LinkedHashMap<Integer, Way>();
            for (Way way : arc.ways(ticks)) {
                int at = PlanReach.rounded(height + way.height, map);
                if (!out.containsKey(at)) {
                    out.put(at, new Way(way.presses, height + way.height, way.motion));
                }
            }
            known = new ArrayList<Way>(out.values());
            rough.put(ticks, known);
        }
        return known;
    }

    List<Way> apart(int ticks, double lowest) {
        List<Way> known = apart.get(ticks);
        return known == null ? parted(ticks, lowest) : known;
    }

    private synchronized List<Way> parted(int ticks, double lowest) {
        for (int made = apart.size(); made <= ticks; made++) {
            Map<Integer, Way> out = new LinkedHashMap<Integer, Way>();
            for (Way way : ways(made)) {
                out.putIfAbsent(PlanReach.coarse(way.height, lowest), way);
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

    double lowest(int ticks) {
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

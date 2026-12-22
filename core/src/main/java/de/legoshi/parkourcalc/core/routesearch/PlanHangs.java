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

    final double height;
    final double motion;
    private final Map<Integer, List<Way>> ways = new ConcurrentHashMap<Integer, List<Way>>();
    private final Map<Integer, List<Way>> apart = new ConcurrentHashMap<Integer, List<Way>>();
    private final Map<Integer, PlanAcross.Held> held = new ConcurrentHashMap<Integer, PlanAcross.Held>();

    PlanHangs(double height, double motion) {
        this.height = height;
        this.motion = motion;
        ways.put(0, Collections.singletonList(new Way(0, height, motion)));
    }

    static double move(double motion, boolean sneaks) {
        return sneaks && motion < 0.0 ? 0.0 : Math.max(PlanReach.settled(motion), -PlanReach.SLIDE);
    }

    List<Way> ways(int ticks) {
        List<Way> known = ways.get(ticks);
        return known == null ? grown(ticks) : known;
    }

    private synchronized List<Way> grown(int ticks) {
        for (int made = ways.size(); made <= ticks; made++) {
            ways.put(made, next(ways.get(made - 1), made - 1));
        }
        return ways.get(ticks);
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
        double low = height;
        for (Way way : ways(ticks)) {
            low = Math.min(low, way.height);
        }
        return low;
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

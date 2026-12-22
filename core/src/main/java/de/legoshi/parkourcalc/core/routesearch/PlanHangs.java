package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    private final List<List<Way>> ways = new ArrayList<List<Way>>();
    private final List<List<Way>> apart = new ArrayList<List<Way>>();
    private PlanAcross.Held[] held;

    PlanHangs(double height, double motion) {
        this.height = height;
        this.motion = motion;
        ways.add(Collections.singletonList(new Way(0, height, motion)));
    }

    static double move(double motion, boolean sneaks) {
        return sneaks && motion < 0.0 ? 0.0 : Math.max(PlanReach.settled(motion), -PlanReach.SLIDE);
    }

    synchronized List<Way> ways(int ticks) {
        while (ways.size() <= ticks) {
            ways.add(next(ways.get(ways.size() - 1), ways.size() - 1));
        }
        return ways.get(ticks);
    }

    synchronized List<Way> apart(int ticks, double lowest) {
        while (apart.size() <= ticks) {
            Map<Integer, Way> out = new LinkedHashMap<Integer, Way>();
            for (Way way : ways(apart.size())) {
                out.putIfAbsent(PlanReach.coarse(way.height, lowest), way);
            }
            apart.add(new ArrayList<Way>(out.values()));
        }
        return apart.get(ticks);
    }

    synchronized PlanAcross.Held held(PlanMap map, int ladder) {
        held = held == null ? new PlanAcross.Held[map.ladders.length] : held;
        if (held[ladder] == null) {
            held[ladder] = new PlanAcross.Held(map, ladder, this);
        }
        return held[ladder];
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

package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class PlanTwins {

    static final class Past {
        final boolean landed;
        final double nearest;
        final double[] headings;
        final byte[] eased;
        final boolean closed;

        Past(boolean landed, double nearest, double[] headings, byte[] eased, boolean closed) {
            this.landed = landed;
            this.nearest = nearest;
            this.headings = headings;
            this.eased = eased;
            this.closed = closed;
        }
    }

    private final Map<List<Object>, Past> known = new ConcurrentHashMap<List<Object>, Past>();

    static List<Object> name(PlanCandidate c, PlanMap map) {
        if (c.grab == null || !map.ladders[c.grab.ladder].wet() || c.start == null) {
            return null;
        }
        List<Object> out = new ArrayList<Object>(PlanDeadEnds.way(c.draft));
        PlanReach.Climb grab = c.grab;
        PlanReach.Climb climb = c.path.get(c.path.size() - 1).leg.climb;
        out.addAll(Arrays.<Object>asList(grab.ladder, grab.touch, grab.kicks, grab.beside, grab.turn, grab.slack, c.miss, c.walls));
        if (climb != null) {
            out.addAll(Arrays.<Object>asList(climb.ladder, climb.presses, climb.kicks, climb.beside, climb.slack, climb.across, climb.then, climb.thenTurn));
        }
        out.add(Arrays.hashCode(Arrays.copyOf(c.start, c.ticks)));
        return out;
    }

    private static List<Object> key(List<Object> name, int start) {
        List<Object> out = new ArrayList<Object>(name);
        out.add(start);
        return out;
    }

    Past of(List<Object> name, int start) {
        return name == null ? null : known.get(key(name, start));
    }

    void tell(List<Object> name, int start, Past past) {
        if (name != null) {
            known.putIfAbsent(key(name, start), past);
        }
    }
}

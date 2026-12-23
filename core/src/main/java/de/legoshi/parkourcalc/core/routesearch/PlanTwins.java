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

    private final Map<PlanKey, Past> known = new ConcurrentHashMap<PlanKey, Past>();

    static PlanKey name(PlanCandidate c, PlanMap map) {
        if (c.grab == null || !map.ladders[c.grab.ladder].wet() || c.start == null) {
            return null;
        }
        PlanKey.Ink out = PlanDeadEnds.way(c.draft).more();
        PlanReach.Climb grab = c.grab;
        PlanReach.Climb climb = c.path.get(c.path.size() - 1).leg.climb;
        out.add(grab.ladder).add(grab.touch).add(grab.kicks).add(grab.beside).add(grab.turn).add(grab.slack).add(c.miss).add(c.walls);
        if (climb != null) {
            out.add(climb.ladder).add(climb.presses).add(climb.kicks).add(climb.beside).add(climb.slack).add(climb.across).add(climb.then).add(climb.thenTurn);
        }
        for (int i = 0; i < c.ticks; i++) {
            out.add(c.start[i]);
        }
        return out.key();
    }

    Past of(PlanKey name, int start) {
        return name == null ? null : known.get(name.with(start));
    }

    void tell(PlanKey name, int start, Past past) {
        if (name != null) {
            known.putIfAbsent(name.with(start), past);
        }
    }
}

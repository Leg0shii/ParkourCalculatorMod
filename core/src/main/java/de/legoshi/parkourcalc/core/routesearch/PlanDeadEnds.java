package de.legoshi.parkourcalc.core.routesearch;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

class PlanDeadEnds {

    private static final int WITNESSES = Integer.getInteger("pkc.route.witnesses", 8);

    private final Map<Integer, Map<PlanKey, Set<PlanKey>>> openings = new ConcurrentHashMap<Integer, Map<PlanKey, Set<PlanKey>>>();

    void add(Collection<PlanTree.Landing> path, int tick) {
        openings.computeIfAbsent(tick, k -> new ConcurrentHashMap<PlanKey, Set<PlanKey>>())
                .computeIfAbsent(opening(path, tick), k -> ConcurrentHashMap.newKeySet()).add(whole(path));
    }

    boolean covers(Collection<PlanTree.Landing> path, int from, int to) {
        for (Map.Entry<Integer, Map<PlanKey, Set<PlanKey>>> e : openings.entrySet()) {
            int tick = e.getKey();
            Set<PlanKey> witnesses = tick >= from && tick < to ? e.getValue().get(opening(path, tick)) : null;
            if (witnesses != null && witnesses.size() >= WITNESSES) {
                return true;
            }
        }
        return false;
    }

    static PlanKey way(PlanDraft draft) {
        int last = draft.path.size() - 1;
        PlanReach.Leg leg = draft.path.get(last).leg;
        PlanKey.Ink out = new PlanKey.Ink();
        opening(out, draft.path.subList(0, last), Integer.MAX_VALUE - 1, null, null);
        out.add(leg.leave).add(leg.exit).add(leg.roof).add(leg.grab.enter);
        out.add(leg.climb == null ? PlanMap.NONE : leg.climb.release).add(leg.climb == null ? PlanMap.NONE : leg.climb.turn);
        return out.key();
    }

    static PlanKey whole(Collection<PlanTree.Landing> path) {
        return whole(path, null, null);
    }

    static PlanKey whole(Collection<PlanTree.Landing> path, int[] like, int[] faces) {
        PlanKey.Ink out = new PlanKey.Ink();
        opening(out, path, Integer.MAX_VALUE - 1, like, faces);
        for (PlanTree.Landing landing : path) {
            add(out, landing.leg.climb, faces);
            add(out, landing.leg.grab, faces);
        }
        return out.key();
    }

    private static void add(PlanKey.Ink out, PlanReach.Climb climb, int[] faces) {
        if (climb != null) {
            out.add(faces == null ? climb.ladder : faces[climb.ladder]).add(climb.enter).add(climb.presses).add(climb.kicks).add(climb.touch);
            out.add(climb.release).add(climb.beside).add(climb.turn).add(climb.slack).add(climb.then).add(climb.thenTurn);
        }
    }

    int size() {
        int n = 0;
        for (Map<PlanKey, Set<PlanKey>> known : openings.values()) {
            n += known.size();
        }
        return n;
    }

    private static PlanKey opening(Collection<PlanTree.Landing> path, int tick) {
        PlanKey.Ink out = new PlanKey.Ink();
        opening(out, path, tick, null, null);
        return out.key();
    }

    private static void opening(PlanKey.Ink out, Collection<PlanTree.Landing> path, int tick, int[] like, int[] faces) {
        for (PlanTree.Landing landing : path) {
            PlanReach.Leg leg = landing.leg;
            if (leg.leave > tick) {
                break;
            }
            leaves(out, leg, faces);
            if (landing.tick > tick + 1) {
                break;
            }
            out.add(like == null || landing.surface < 0 ? landing.surface : like[landing.surface]);
            out.add(leg.floor).add(landing.tick).add(landing.bounce < 0.0);
        }
    }

    private static void leaves(PlanKey.Ink out, PlanReach.Leg leg, int[] faces) {
        PlanReach.Climb climb = leg.climb;
        boolean turns = climb != null && climb.then >= 0;
        boolean plain = leg.sneaked == 0L && !PlanMovesPlunges.plunges(leg);
        out.add(leg.leave).add(leg.exit).add(leg.roof);
        out.add(leg.grab == null ? PlanMap.NONE : faces == null ? leg.grab.ladder : faces[leg.grab.ladder]);
        out.add(climb == null ? PlanMap.NONE : climb.release).add(climb == null ? PlanMap.NONE : climb.turn);
        out.add(turns ? climb.then : PlanMap.NONE).add(turns ? climb.thenTurn : PlanMap.NONE);
        out.add(leg.brushed).add(leg.sneaked).add(plain ? Long.MIN_VALUE : leg.rung);
    }
}

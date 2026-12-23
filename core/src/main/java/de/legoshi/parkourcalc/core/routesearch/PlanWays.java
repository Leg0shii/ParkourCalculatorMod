package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PlanWays {

    private static final int SHARE = 6;
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.plan.waysNear", "3"));
    private static final double CLOSE = 0.01;
    private static final double PER_TICK = Double.parseDouble(System.getProperty("pkc.plan.waysPerTick", "0.04"));
    private static final boolean LATEST = !"false".equals(System.getProperty("pkc.plan.waysLatest"));

    private static final class Way {
        final Deque<PlanDraft> waiting = new ArrayDeque<PlanDraft>();
        double miss = Double.MAX_VALUE;
        PlanDraft best;
        boolean seen;
        boolean late;
    }

    private final Map<List<Object>, Way> ways = new LinkedHashMap<List<Object>, Way>();
    private final Map<PlanDraft, Way> taken = new HashMap<PlanDraft, Way>();

    synchronized void add(PlanDraft draft, PlanLadder ladder) {
        List<Object> key = PlanDeadEnds.way(draft);
        key.add(ladder.x);
        key.add(ladder.z);
        ways.computeIfAbsent(key, k -> new Way()).waiting.add(draft);
    }

    synchronized List<PlanDraft> take(int most) {
        List<PlanDraft> out = new ArrayList<PlanDraft>();
        List<Way> open = new ArrayList<Way>();
        for (Way way : ways.values()) {
            if (!way.waiting.isEmpty()) {
                open.add(way);
            }
        }
        for (Way way : open) {
            if (!way.seen) {
                way.seen = true;
                take(way, EARLY ? 2 : 1, out);
            }
        }
        if (!out.isEmpty()) {
            return out;
        }
        open.sort(Comparator.comparingDouble(w -> w.miss));
        double near = open.isEmpty() ? 0.0 : Math.max(CLOSE, NEAR * open.get(0).miss);
        for (int i = 0; i < open.size() && out.size() < most && (NEAR == 0.0 || i == 0 || open.get(i).miss <= near); i++) {
            take(open.get(i), SHARE, out);
        }
        return out;
    }

    private static final boolean EARLY = !"false".equals(System.getProperty("pkc.route.earlyCatch"));

    private static final int TICK = 1000;

    private static PlanDraft earliest(Way way) {
        PlanDraft out = way.waiting.peek();
        for (PlanDraft draft : way.waiting) {
            out = draft.grab.touch < out.grab.touch ? draft : out;
        }
        return out;
    }

    private static PlanDraft latest(Way way) {
        PlanDraft out = way.waiting.peek();
        for (PlanDraft draft : way.waiting) {
            out = draft.grab.touch > out.grab.touch ? draft : out;
        }
        return out;
    }

    private static PlanDraft nearest(Way way, PlanDraft to) {
        PlanDraft out = way.waiting.peek();
        for (PlanDraft draft : way.waiting) {
            out = apart(draft, to) < apart(out, to) ? draft : out;
        }
        return out;
    }

    private void take(Way way, int most, List<PlanDraft> out) {
        for (int i = 0; i < most && !way.waiting.isEmpty(); i++) {
            give(way, EARLY && i % 2 == 1 ? LATEST && way.best != null && way.miss > CLOSE ? nearest(way, way.best) : earliest(way) : way.waiting.poll(), out);
        }
    }

    private void give(Way way, PlanDraft draft, List<PlanDraft> out) {
        way.waiting.remove(draft);
        taken.put(draft, way);
        out.add(draft);
    }

    synchronized PlanDraft screened(PlanDraft draft, double miss) {
        Way way = taken.remove(draft);
        if (way != null) {
            if (miss < way.miss) {
                way.best = draft;
                way.miss = miss;
            }
            return latest(way, draft.grab.touch);
        }
        return null;
    }

    synchronized PlanDraft passedOver(PlanDraft draft) {
        Way way = taken.get(draft);
        return way == null ? null : latest(way, draft.grab.touch);
    }

    private PlanDraft latest(Way way, int after) {
        if (!LATEST || way.late || way.best == null || way.miss <= CLOSE || way.waiting.isEmpty()) {
            return null;
        }
        PlanDraft last = latest(way);
        if (last.grab.touch <= after || way.miss > PER_TICK * (last.grab.touch - way.best.grab.touch)) {
            return null;
        }
        way.waiting.remove(last);
        taken.put(last, way);
        last.latest = true;
        way.late = true;
        return last;
    }

    synchronized List<PlanDraft> beside(PlanDraft draft, int most) {
        Way way = taken.get(draft);
        List<PlanDraft> out = new ArrayList<PlanDraft>();
        while (way != null && out.size() < most && !way.waiting.isEmpty()) {
            give(way, nearest(way, draft), out);
        }
        return out;
    }

    private static int apart(PlanDraft a, PlanDraft b) {
        return TICK * Math.abs(a.grab.touch - b.grab.touch) + Math.abs(a.grab.height - b.grab.height);
    }
}

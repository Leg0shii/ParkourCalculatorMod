package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

final class PlanWholeList {

    private static final int TOUCHES = 8;
    private static final int TICKS = 1000;
    private static final int SPARE = 3;

    final PlanWholePlace start;
    boolean cut;
    int pieces;
    int atOnce;
    boolean more;
    private final PlanWholeMap whole;
    private final int mostPlans;
    private final long startWork;
    private final long laterWork;
    private final BooleanSupplier stopped;
    private final Map<List<Object>, PlanWholePlace> places = new HashMap<List<Object>, PlanWholePlace>();
    private int horizon;

    PlanWholeList(PlanWholeMap whole, int mostPlans, long startWork, long laterWork, BooleanSupplier stopped) {
        this.whole = whole;
        this.mostPlans = mostPlans;
        this.startWork = startWork;
        this.laterWork = laterWork;
        this.stopped = stopped;
        this.start = new PlanWholePlace(whole.map);
        this.start.trunks = whole.trunks;
    }

    void upTo(int ticks) {
        horizon = Math.max(horizon, ticks);
    }

    List<PlanWholePiece> ends(PlanWholePlace from, int ticks) {
        List<PlanWholePiece> known = from.ends.get(ticks);
        if (known == null) {
            known = Collections.emptyList();
            if (endsAt(from, ticks)) {
                known = pieces(whole.toGoal(from.map, from.trunks, ticks, mostPlans, work(from)), from);
            }
            if (!stopped.getAsBoolean()) {
                from.ends.put(ticks, known);
            }
        }
        return known;
    }

    private boolean endsAt(PlanWholePlace from, int ticks) {
        return from == start || PlanTicks.has(spread(from, ticks).goals, ticks);
    }

    private PlanWholeSpread spread(PlanWholePlace from, int ticks) {
        if (from.spread == null || from.spread.limit < ticks) {
            from.spread = whole.spread(from.map, Math.max(ticks, Math.min(ticks + SPARE, horizon)));
        }
        return from.spread;
    }

    private long work(PlanWholePlace from) {
        return from == start ? startWork : laterWork;
    }

    private List<PlanWholePiece> pieces(PlanTree tree, PlanWholePlace from) {
        cut |= tree.cut;
        List<PlanWholePiece> out = new ArrayList<PlanWholePiece>(tree.plans.size());
        for (PlanDraft draft : tree.plans) {
            out.add(new PlanWholePiece(draft, from.map, Double.NaN));
        }
        pieces += out.size();
        return out;
    }

    boolean goesOn(PlanWholePlace from, int ticks, int touches) {
        if (touches == 0) {
            return endsAt(from, ticks);
        }
        if (ticks <= 0) {
            return false;
        }
        int key = ticks * TOUCHES + touches;
        Boolean known = from.goesOn.get(key);
        if (known == null) {
            known = from == start || anyGoesOn(from, ticks, touches);
            from.goesOn.put(key, known);
        }
        return known;
    }

    private boolean anyGoesOn(PlanWholePlace from, int ticks, int touches) {
        for (PlanWholeSpread.Touched touched : spread(from, ticks).touched.values()) {
            for (int t = PlanTicks.first(touched.ticks); t >= 0 && t < ticks; t++) {
                if (PlanTicks.has(touched.ticks, t)) {
                    touched.place = touched.place == null ? at(touched.ladder, touched.height) : touched.place;
                    if (goesOn(touched.place, ticks - t, touches - 1)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    List<PlanWholePlace.Touch> touches(PlanWholePlace from, int ticks, int touches) {
        more = false;
        if (!goesOn(from, ticks, touches)) {
            return Collections.emptyList();
        }
        search(from, ticks, touches);
        List<PlanWholePlace.Touch> out = new ArrayList<PlanWholePlace.Touch>();
        for (Map.Entry<PlanWholePlace.Touch, List<PlanWholePiece>> e : from.ways.entrySet()) {
            if (!e.getValue().isEmpty() && e.getKey().tick < ticks && goesOn(e.getKey().place, ticks - e.getKey().tick, touches - 1)) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    private void search(PlanWholePlace from, int ticks, int touches) {
        if (stopped.getAsBoolean() || !from.searched.add(ticks * TOUCHES + touches)) {
            return;
        }
        Map<Long, Boolean> wanted = new HashMap<Long, Boolean>();
        Predicate<PlanReach.Climb> refused = grab -> {
            long key = PlanClimbs.key(grab) * TICKS + grab.touch;
            Boolean open = wanted.get(key);
            if (open == null) {
                open = !from.listed.contains(key) && !whole.refuses(from.map, grab) && goesOn(at(grab.ladder, whole.forward.height(grab)), ticks - grab.touch, touches - 1);
                wanted.put(key, open);
            }
            return !open;
        };
        PlanTree tree = whole.toLadder(from.map, from.trunks, ticks, from.known, refused, atOnce > 0 ? atOnce : mostPlans, work(from));
        cut |= tree.cut;
        more = atOnce > 0 && tree.cut && !tree.grabs.isEmpty();
        if (more) {
            from.searched.remove(ticks * TOUCHES + touches);
        }
        for (PlanDraft draft : tree.grabs) {
            PlanWholePiece piece = new PlanWholePiece(draft, from.map, whole.forward.height(draft.grab));
            from.add(piece, at(piece.ladder, piece.height));
            pieces++;
        }
        if (!tree.cut) {
            for (Map.Entry<Long, Boolean> e : wanted.entrySet()) {
                if (e.getValue()) {
                    from.listed.add(e.getKey());
                }
            }
            from.known.clear();
        }
    }

    PlanWholePlace at(int ladder, double height) {
        return places.computeIfAbsent(Arrays.<Object>asList(ladder, height), k -> {
            PlanWholePlace out = new PlanWholePlace(whole.along(ladder, height));
            out.trunks = whole.trunks == null || whole.tails == null ? null : whole.trunks.later(whole.tails, out.map.origin);
            return out;
        });
    }
}

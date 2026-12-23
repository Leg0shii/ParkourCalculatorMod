package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

final class PlanWholeList {

    private static final int TOUCHES = 8;
    private static final int TICKS = 1000;
    private static final int WAITS = 3;
    private static final int AHEAD = 4;
    private static final double SAME_HEIGHTS = 1.0e7;
    private static final boolean SIFTS_ONCE = !"false".equals(System.getProperty("pkc.whole.siftsOnce"));

    final PlanWholePlace start;
    boolean cut;
    int pieces;
    int atOnce;
    int spare = 3;
    boolean more;
    int earliest;
    int least;
    int mostTouches;
    int mostTicks;
    int latest = Integer.MAX_VALUE;
    private final PlanWholeMap whole;
    private final int mostPlans;
    private final long startWork;
    private final long laterWork;
    private final BooleanSupplier stopped;
    private final Map<List<Object>, PlanWholePlace> places = new HashMap<List<Object>, PlanWholePlace>();
    private int horizon;
    long work;
    BiPredicate<PlanWholePlace, Integer> closes = this::endsAt;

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
        horizon = Math.max(horizon, Math.min(ticks, whole.last()));
        whole.upTo(horizon);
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
        return from == start || from.wet >= 0 ? from == start || goesOn(from, ticks, 0) : PlanTicks.has(spread(from, ticks).goals, ticks);
    }

    private PlanWholeSpread spread(PlanWholePlace place, int ticks) {
        PlanWholePlace from = place.shared;
        if (from.spread == null || from.spread.limit < ticks) {
            from.spread = whole.spread(from.map, Math.max(ticks, Math.min(ticks + spare, horizon)));
        }
        return from.spread;
    }

    private long work(PlanWholePlace from) {
        return from == start ? startWork : laterWork;
    }

    private List<PlanWholePiece> pieces(PlanTree tree, PlanWholePlace from) {
        work += tree.work() + tree.alive.work();
        cut |= tree.cut;
        List<PlanWholePiece> out = new ArrayList<PlanWholePiece>(tree.plans.size());
        for (PlanDraft draft : tree.plans) {
            out.add(new PlanWholePiece(draft, from.map, Double.NaN));
        }
        pieces += out.size();
        return out;
    }

    boolean goesOn(PlanWholePlace from, int ticks, int touches) {
        if (from.wet >= 0) {
            return ticks > 0 && whole.goesOn(from.wet, PlanPool.height(from.map.origin.posY), ticks, touches);
        }
        if (touches == 0) {
            return closes.test(from, ticks);
        }
        if (ticks <= 0) {
            return false;
        }
        int key = ticks * TOUCHES + touches;
        Boolean known = from.shared.goesOn.get(key);
        if (known == null) {
            known = from == start || anyGoesOn(from, ticks, touches);
            if (known || !stopped.getAsBoolean()) {
                from.shared.goesOn.put(key, known);
            }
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
        if (from == start && latest != Integer.MAX_VALUE) {
            searchAhead(ticks);
        } else {
            search(from, ticks, ticks, ticks, touches, touches);
        }
        List<PlanWholePlace.Touch> out = new ArrayList<PlanWholePlace.Touch>();
        for (Map.Entry<PlanWholePlace.Touch, List<PlanWholePiece>> e : from.ways.entrySet()) {
            if (!e.getValue().isEmpty() && e.getKey().tick < ticks && (from != start || e.getKey().tick >= earliest && e.getKey().tick <= latest) && goesOn(e.getKey().place, ticks - e.getKey().tick, touches - 1)) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    int firstTouch(int ticks) {
        upTo(ticks);
        least = ticks;
        earliest = 0;
        for (latest = WAITS; latest < ticks && !stopped.getAsBoolean(); latest += WAITS) {
            searchAhead(ticks);
            if (!start.ways.isEmpty()) {
                return start.ways.keySet().stream().mapToInt(touch -> touch.tick).min().getAsInt();
            }
        }
        return ticks;
    }

    private void searchAhead(int ticks) {
        int low = least + (ticks - least) / AHEAD * AHEAD;
        int high = Math.min(low + AHEAD - 1, mostTicks);
        upTo(high);
        search(start, Math.min(low, latest), low, high, 1, mostTouches);
    }

    private boolean goesOn(PlanWholePlace from, int low, int high, int fewest, int most) {
        for (int ticks = high; ticks >= low; ticks--) {
            for (int touches = fewest; touches <= most; touches++) {
                if (goesOn(from, ticks, touches)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean leads(PlanReach.Climb grab, int low, int high, int fewest, int most) {
        if (!whole.map.kicks() || whole.map.ladders[grab.ladder].wet()) {
            return goesOn(at(grab.ladder, whole.forward.height(grab)), low, high, fewest, most);
        }
        for (int ticks = high; ticks >= Math.max(1, low); ticks--) {
            for (int touches = fewest; touches <= most; touches++) {
                if (whole.goesOn(grab.ladder, grab.height, ticks, touches)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void search(PlanWholePlace from, int last, int low, int ticks, int fewest, int touches) {
        int asked = (last * TICKS + ticks) * TOUCHES + touches;
        if (stopped.getAsBoolean() || !from.searched.add(asked)) {
            return;
        }
        Map<Long, Boolean> wanted = new HashMap<Long, Boolean>();
        Predicate<PlanReach.Climb> refused = grab -> {
            long key = PlanClimbs.key(grab) * TICKS + grab.touch;
            Boolean open = wanted.get(key);
            if (open == null) {
                open = grab.touch <= last && !from.listed.contains(key) && !whole.refuses(from.map, grab) && leads(grab, low - grab.touch, ticks - grab.touch, fewest - 1, touches - 1);
                wanted.put(key, open);
            }
            return !open;
        };
        PlanAlive alive = SIFTS_ONCE && from != from.shared ? sifted(from, Arrays.<Object>asList(last, low, ticks, fewest, touches), ticks, refused, wanted) : whole.reaches(from.map, ticks, refused);
        PlanTree tree = whole.toLadder(from.map, from.trunks, alive, ticks, from.known, refused, atOnce > 0 ? atOnce : mostPlans, work(from));
        work += tree.work() + tree.alive.work();
        cut |= tree.cut;
        more = atOnce > 0 && tree.cut && !tree.grabs.isEmpty();
        if (more || tree.cut && stopped.getAsBoolean()) {
            from.searched.remove(asked);
        }
        for (PlanDraft draft : tree.grabs) {
            PlanWholePiece piece = new PlanWholePiece(draft, from.map, whole.map.kicks() ? draft.path.get(draft.path.size() - 1).cells.height : whole.forward.height(draft.grab));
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

    private PlanAlive sifted(PlanWholePlace from, List<Object> asked, int ticks, Predicate<PlanReach.Climb> refused, Map<Long, Boolean> wanted) {
        PlanWholePlace.Sifted known = from.shared.sifted.get(asked);
        if (known != null && known.listed.equals(from.listed) && whole.stillReaches(known.alive, ticks)) {
            wanted.putAll(known.wanted);
            return known.alive;
        }
        PlanAlive alive = whole.reaches(from.map, ticks, refused);
        alive.mask();
        if (alive.settled()) {
            from.shared.sifted.put(asked, new PlanWholePlace.Sifted(alive, from.listed, wanted));
        }
        return alive;
    }

    PlanWholePlace at(int touched, double height) {
        int ladder = whole.face(touched);
        return places.computeIfAbsent(Arrays.<Object>asList(ladder, whole.map.ladders[ladder].wet() ? Math.round(height * SAME_HEIGHTS) : height), k -> {
            PlanWholePlace out = new PlanWholePlace(whole.along(ladder, height));
            out.wet = out.map.ladders[ladder].wet() ? ladder : PlanMap.NONE;
            out.trunks = whole.trunks == null || whole.tails == null ? null : whole.trunks.later(whole.tails, out.map.origin);
            return out;
        });
    }
}

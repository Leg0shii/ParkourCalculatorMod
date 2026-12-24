package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

final class PlanCatchChains {

    private static final double POSSIBLE = 1.0e-3;
    private static final double SHARE = Double.parseDouble(System.getProperty("pkc.route.chainShare", "8"));
    private static final int AT_ONCE = 16;
    private static final int LANDINGS = 40;
    private static final double BESIDE = Double.parseDouble(System.getProperty("pkc.route.chainBeside", "0.1"));
    private static final long UNTIL = 100_000_000L;
    private static final int MOST_FAILS = 8;
    private static final int FAR = 4;
    private static final double SAME = 0.05;
    private static final double NEAR = 5.0e-3;
    private static final int MOST_PLANS = 2000;
    private static final double STEEP = Double.parseDouble(System.getProperty("pkc.route.chainSteep", "4"));
    private static final double FLAT = Double.parseDouble(System.getProperty("pkc.route.chainFlat", "1"));
    private static final double FLAT_ALONE = Double.parseDouble(System.getProperty("pkc.route.chainFlatAlone", "2"));
    private static final boolean BEHIND = !"false".equals(System.getProperty("pkc.route.chainBehind"));
    private static final boolean BY_LENGTH = !"false".equals(System.getProperty("pkc.route.chainByLength"));
    private static final int LIST_AT_ONCE = Integer.getInteger("pkc.route.chainList", 1000);
    private static final int SPARE = 8;
    private static final int GATHERS = 32;
    static final long BUSY = -1L;
    private static final boolean CLOSED = !"false".equals(System.getProperty("pkc.route.chainClosed"));
    private static final long BARE_AT_ONCE = Long.getLong("pkc.route.chainBareMs", 100L) * 1_000_000L;
    private static final int AHEAD = 16;
    private static final int FURTHER = Integer.getInteger("pkc.route.chainFurther", 4);
    private static final long LIST_WORK = 2_000_000L;
    private static final long WORK_PER_TURN = 100L;
    private static final double LATER_SHARE = Double.parseDouble(System.getProperty("pkc.route.chainLater", "0.25"));
    private static final int MOST_LATER = 1024;
    private static final double LOOK = 2.0e-2;

    private static final class Later {
        final List<PlanCandidate> way;
        final int target;
        final double miss;

        Later(List<PlanCandidate> way, int target, double miss) {
            this.way = way;
            this.target = target;
            this.miss = miss;
        }
    }

    private static final class Step {
        final PlanWholePlace.Touch touch;
        final PlanWholePiece piece;

        Step(PlanWholePlace.Touch touch, PlanWholePiece piece) {
            this.touch = touch;
            this.piece = piece;
        }
    }

    private static final class Asked {
        final PlanCandidate way;
        final int target;

        Asked(PlanCandidate way, int target) {
            this.way = way;
            this.target = target;
        }
    }

    private static final class Ways {
        final PlanWholePlace place;
        final int ladder;
        final double height;
        final PriorityQueue<Chain> open = new PriorityQueue<Chain>(16, Comparator.<Chain>comparingDouble(c -> c.weight * c.cost).thenComparingDouble(c -> c.weight));
        final List<Chain> all = new ArrayList<Chain>();
        int soonest = Integer.MAX_VALUE;
        int shortest = Integer.MAX_VALUE;
        double weight;
        long cost;

        Ways(PlanWholePlace place, PlanCandidate way, double height) {
            this.place = place;
            this.height = height;
            ladder = way.grab.ladder;
        }

        void add(PlanCandidate way, int target) {
            shortest = Math.min(shortest, target);
            Chain chain = new Chain(way, place);
            all.add(chain);
            open.add(chain);
            soonest = Math.min(soonest, way.ticks);
        }

        void rank() {
            all.sort(Comparator.<Chain>comparingInt(c -> c.used).thenComparingInt(c -> -c.stem.get(0).grab.enter).thenComparing(c -> c.text));
            Map<String, int[]> alike = new HashMap<String, int[]>();
            for (Chain chain : all) {
                int groups = alike.size() + 1;
                int[] group = alike.computeIfAbsent(chain.text, k -> new int[]{groups, 0});
                chain.weight = Math.pow((double) group[0] * ++group[1], STEEP);
            }
            List<Chain> waiting = new ArrayList<Chain>(open);
            open.clear();
            open.addAll(waiting);
        }
    }

    private static final class Chain {
        final List<PlanCandidate> stem;
        PlanWholePlace place;
        final int used;
        final String text;
        double weight;
        int target;
        long cost;
        boolean fits;
        boolean starts;
        PlanWholeTrunks trunks;
        List<Step> steps;
        boolean more;
        int step;

        Chain(PlanCandidate way, PlanWholePlace place) {
            this.place = place;
            stem = Collections.singletonList(way);
            text = way.plan.text();
            used = way.ticks;
            target = used + 1;
        }
    }

    private final PlanWholeSolver solver;
    private final PlanWholeTrunks trunks;
    private final PlanWholeList list;
    private final PlanWholeMap whole;
    private final WindowScene scene;
    private final boolean alone;
    private final int beside;
    private final IntSupplier limit;
    private final ReentrantLock busy = new ReentrantLock();
    private final Map<PlanWholePlace, Ways> places = new LinkedHashMap<PlanWholePlace, Ways>();
    private final List<Asked> asked = new ArrayList<Asked>();
    private final Map<List<Integer>, Boolean> joins = new HashMap<List<Integer>, Boolean>();
    private final Map<List<Object>, List<PlanCandidate>> ends = new HashMap<List<Object>, List<PlanCandidate>>();
    private PlanCorners.Lander lander;
    private BooleanSupplier spent = () -> false;
    private long nanos;
    private long others;
    private long listing;
    private volatile int most;
    private volatile boolean leads;
    private volatile boolean open;
    private int fails;
    private double worst;
    private int turns;
    private int ways;
    private int joined;
    private int going;
    private int tried;
    private int found;
    private int landed;
    private int furthest;
    private final PriorityQueue<Later> later = new PriorityQueue<Later>(16, Comparator.<Later>comparingInt(l -> l.target).thenComparingDouble(l -> l.miss));
    private long laterNanos;
    private int laterAsked;
    private int laterNear;
    private int laterLanded;
    boolean counts;

    PlanCatchChains(WindowScene scene, WindowRows.Target target, FastPlayer origin, PlanWholeMap from, boolean changes, int beside, IntSupplier limit, BooleanSupplier stopped) {
        this.limit = limit;
        this.beside = beside;
        this.scene = scene;
        alone = !changes;
        solver = new PlanWholeSolver(scene, target, origin, (keys, yaws) -> lander.lands(keys, yaws));
        trunks = new PlanWholeTrunks(solver, POSSIBLE, () -> spent.getAsBoolean());
        trunks.over(from.map, scene);
        whole = new PlanWholeMap(from.map, from.forward, stopped);
        whole.held = from.held;
        whole.trunks = trunks;
        whole.tails = changes ? null : new PlanWholeTails(scene, target, origin);
        list = new PlanWholeList(whole, MOST_PLANS, LIST_WORK, LIST_WORK, () -> spent.getAsBoolean());
        list.atOnce = LIST_AT_ONCE;
        list.spare = SPARE;
        if (CLOSED) {
            list.closes = (place, ticks) -> ticks > 0 && !ends(place, ticks).isEmpty();
        }
    }

    void ask(PlanCandidate way, int target) {
        synchronized (asked) {
            most = Math.max(most, Math.min(target + AHEAD, whole.last()));
            asked.add(new Asked(way, target));
        }
    }

    long run(long single, boolean barren, boolean bare, PlanCorners.Lander lander, BooleanSupplier spent) {
        if (!busy.tryLock()) {
            return BUSY;
        }
        long began = work();
        try {
            this.lander = lander;
            this.spent = spent;
            others += single;
            leads = barren && landed == 0 && onlyByLadder();
            double share = leads ? SHARE : BESIDE;
            double until = Math.max(share * others - UNTIL / beside, bare && landed == 0 ? nanos + BARE_AT_ONCE : 0.0);
            take();
            for (Ways ways = next(); nanos < until && ways != null && !spent.getAsBoolean(); ways = next()) {
                long since = clock();
                long listed = listing;
                Chain chain = ways.open.poll();
                boolean waits = turn(chain);
                long took = clock() - since;
                chain.cost += BEHIND ? took : took - (listing - listed);
                ways.cost += took;
                nanos += took;
                if (waits) {
                    ways.open.add(chain);
                }
            }
            open = barren && next() != null && onlyByLadder();
            lookLater();
        } finally {
            busy.unlock();
        }
        return work() - began;
    }

    private long work() {
        return PlanCatchCorners.work(solver) + PlanCatchCorners.WORK_PER_LISTED * list.work + WORK_PER_TURN * turns;
    }

    private long clock() {
        return counts ? PlanCatchCorners.nanos(work()) : System.nanoTime();
    }

    boolean leads() {
        return leads;
    }

    boolean asked() {
        return most > 0;
    }

    private boolean onlyByLadder() {
        PlanCells[][] left = whole.forward.remainingWithoutLadders(Math.min(most, whole.forward.limit()));
        for (int ticks = 1; whole.map.start >= 0 && ticks <= most && ticks < left.length; ticks++) {
            if (left[ticks] != null && left[ticks][whole.map.start] != null) {
                return false;
            }
        }
        return true;
    }

    private Ways next() {
        Ways out = null;
        int end = Math.min(most + 1, limit.getAsInt());
        for (Ways ways : places.values()) {
            out = !ways.open.isEmpty() && ways.open.peek().target < end && (out == null || ways.weight * ways.cost < out.weight * out.cost) ? ways : out;
        }
        return out;
    }

    private void take() {
        List<Asked> fresh;
        synchronized (asked) {
            if (asked.size() < ways / GATHERS && next() != null) {
                return;
            }
            fresh = new ArrayList<Asked>(asked);
            asked.clear();
        }
        for (Asked ask : fresh) {
            PlanCandidate way = ask.way;
            ways++;
            PlanWholePlace place = list.at(way.grab.ladder, whole.forward.height(way.grab));
            places.computeIfAbsent(place, k -> new Ways(place, way, whole.forward.height(way.grab))).add(way, ask.target);
        }
        if (!fresh.isEmpty()) {
            List<Ways> order = new ArrayList<Ways>(places.values());
            order.sort(Comparator.<Ways>comparingInt(w -> BY_LENGTH ? w.shortest : 0).thenComparingInt(w -> -w.all.size()).thenComparingInt(w -> w.soonest).thenComparingInt(w -> w.ladder).thenComparingDouble(w -> w.height));
            for (int i = 0; i < order.size(); i++) {
                order.get(i).weight = Math.pow(i + 1, counts ? FLAT_ALONE : FLAT);
                order.get(i).rank();
            }
        }
    }

    private boolean turn(Chain chain) {
        turns++;
        chain.starts = chain.starts || !trunks.refuses(chain.stem.get(0));
        if (!chain.starts) {
            return spent.getAsBoolean();
        }
        furthest = Math.max(furthest, chain.target);
        if (chain.steps == null) {
            List<Step> steps = steps(chain);
            if (spent.getAsBoolean()) {
                return true;
            }
            chain.steps = steps;
            chain.step = 0;
        }
        if (!chain.steps.isEmpty() && !chain.fits) {
            chain.fits = trunks.fits(chain.stem.get(0));
            if (!chain.fits) {
                return spent.getAsBoolean();
            }
        }
        for (long until = joined + tried + AT_ONCE; chain.step < chain.steps.size() && joined + tried < until && !spent.getAsBoolean(); chain.step++) {
            Step step = chain.steps.get(chain.step);
            List<PlanCandidate> way = fits(chain.place, step.piece) ? with(chain.stem, step.piece.candidate(scene)) : null;
            if (way != null && joins(chain, way)) {
                going++;
                fails = 0;
                worst = 0.0;
                for (int ticks = chain.target; ticks <= chain.target + FURTHER && ticks < limit.getAsInt() && fails < MOST_FAILS; ticks++) {
                    if (ends(way, step.touch.place, ticks - chain.used - step.touch.tick)) {
                        break;
                    }
                }
                if (fails >= MOST_FAILS) {
                    joins.put(kinds(way), false);
                }
            }
            if (spent.getAsBoolean()) {
                break;
            }
        }
        if (chain.step >= chain.steps.size() && !spent.getAsBoolean()) {
            chain.steps = null;
            chain.target += chain.more ? 0 : 1;
        }
        return true;
    }

    private boolean ends(List<PlanCandidate> way, PlanWholePlace place, int ticks) {
        for (PlanCandidate rest : ends(place, ticks)) {
            if (fails >= MOST_FAILS || spent.getAsBoolean()) {
                return false;
            }
            List<PlanCandidate> all = with(way, rest);
            List<Integer> kinds = kinds(all);
            if (joins.containsKey(kinds)) {
                continue;
            }
            tried++;
            boolean opens = relaxes(all);
            if (!opens && LATER_SHARE > 0.0 && solver.beside() && !spent.getAsBoolean()) {
                wait(all, Double.MAX_VALUE);
            }
            if (opens) {
                found++;
                if (solver.land(LANDINGS)) {
                    landed++;
                    return true;
                }
                joins.put(kinds, false);
                if (LATER_SHARE > 0.0 && !spent.getAsBoolean()) {
                    wait(all, solver.worst);
                }
                boolean again = Math.abs(solver.worst - worst) < SAME * worst;
                worst = solver.worst;
                fails += again || worst > NEAR ? FAR : 1;
            }
        }
        return false;
    }

    private void wait(List<PlanCandidate> all, double miss) {
        if (later.size() < MOST_LATER) {
            int target = 0;
            for (PlanCandidate piece : all) {
                target += piece.ticks;
            }
            later.add(new Later(all, target, miss));
        }
    }

    private void lookLater() {
        while (!later.isEmpty() && laterNanos < LATER_SHARE * nanos && !spent.getAsBoolean()) {
            Later next = later.poll();
            if (next.target >= limit.getAsInt()) {
                later.clear();
                return;
            }
            long since = clock();
            laterAsked++;
            boolean near = next.miss != Double.MAX_VALUE || solver.begin(next.way) && solver.relax(LOOK) < NEAR;
            laterNear += near ? 1 : 0;
            if (near && solver.landLater(next.way, NEAR, LANDINGS)) {
                laterLanded++;
                landed++;
            }
            laterNanos += clock() - since;
        }
    }

    private List<Step> steps(Chain chain) {
        long began = clock();
        if (BEHIND && chain.trunks == null) {
            chain.trunks = trunks.after(chain.stem, chain.place.trunks);
            chain.place = new PlanWholePlace(chain.place, chain.trunks);
        }
        List<Step> out = new ArrayList<Step>();
        int left = chain.target - chain.used;
        list.upTo(left + SPARE);
        List<PlanWholePlace.Touch> touches = list.touches(chain.place, left, 1);
        chain.more = list.more;
        for (PlanWholePlace.Touch touch : touches) {
            if (!ends(touch.place, left - touch.tick).isEmpty()) {
                for (PlanWholePiece piece : chain.place.ways.get(touch)) {
                    out.add(new Step(touch, piece));
                }
            }
        }
        listing += clock() - began;
        return out;
    }

    private List<PlanCandidate> ends(PlanWholePlace place, int ticks) {
        List<Object> key = Arrays.<Object>asList(place, ticks);
        List<PlanCandidate> known = ends.get(key);
        if (known == null) {
            known = new ArrayList<PlanCandidate>();
            for (PlanWholePiece piece : list.ends(place, ticks)) {
                if (fits(place, piece)) {
                    known.add(piece.candidate(scene));
                }
            }
            if (!spent.getAsBoolean()) {
                ends.put(key, known);
            }
        }
        return known;
    }

    private boolean fits(PlanWholePlace from, PlanWholePiece piece) {
        PlanCandidate own = piece.candidate(scene);
        if (own != null && alone && !piece.alone) {
            piece.alone = from.trunks.fits(own);
            if (!piece.alone && !spent.getAsBoolean()) {
                piece.bury();
            }
        }
        return own != null && (piece.alone || !alone);
    }

    private boolean joins(Chain chain, List<PlanCandidate> way) {
        List<Integer> kinds = kinds(way);
        Boolean known = joins.get(kinds);
        if (known == null) {
            joined++;
            chain.trunks = chain.trunks == null ? trunks.after(chain.stem) : chain.trunks;
            PlanCandidate last = way.get(way.size() - 1);
            known = !chain.trunks.refuses(last.path, () -> last) && relaxes(way);
            if (!spent.getAsBoolean()) {
                joins.put(kinds, known);
            }
        }
        return known;
    }

    private boolean relaxes(List<PlanCandidate> way) {
        boolean out = solver.begin(way) && solver.relax(POSSIBLE) < POSSIBLE;
        if (!out && solver.proven && !spent.getAsBoolean()) {
            joins.put(kinds(way), false);
        }
        return out;
    }

    private List<Integer> kinds(List<PlanCandidate> way) {
        List<Integer> out = new ArrayList<Integer>();
        for (PlanCandidate piece : way) {
            out.add(trunks.kind(piece));
        }
        return out;
    }

    private static List<PlanCandidate> with(List<PlanCandidate> stem, PlanCandidate last) {
        List<PlanCandidate> out = new ArrayList<PlanCandidate>(stem);
        out.add(last);
        return out;
    }

    boolean open() {
        return open;
    }

    private String first() {
        StringBuilder out = new StringBuilder();
        List<Ways> order = new ArrayList<Ways>(places.values());
        order.sort(Comparator.comparingDouble(w -> w.weight));
        for (Ways w : order.subList(0, Math.min(3, order.size()))) {
            out.append(String.format(Locale.ROOT, ", ladder %d at %.2f from %d ticks: %d ways %.2f s", w.ladder, w.height, w.shortest, w.all.size(), 1.0e-9 * w.cost));
        }
        return out.toString();
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "chains: %d ways, %d turns up to %d ticks, %d pairs, %d go on, %d tried, %d open, %d landed, %d places, %d pieces, list %.2f of %.2f s", ways, turns, furthest, joined, going, tried, found, landed, places.size(), list.pieces, 1.0e-9 * listing, 1.0e-9 * nanos) + first() + String.format(Locale.ROOT, ", later %d asked, %d near, %d landed, %d waiting, %.2f s", laterAsked, laterNear, laterLanded, later.size(), 1.0e-9 * laterNanos) + (open ? ", still open" : "");
    }
}

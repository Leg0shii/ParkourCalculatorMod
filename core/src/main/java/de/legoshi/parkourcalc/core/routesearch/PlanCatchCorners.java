package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

final class PlanCatchCorners {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.catchCorners"));

    private static final double POSSIBLE = 1.0e-3;
    private static final int LANDINGS = Integer.getInteger("pkc.route.catchRounds", 40);
    private static final double SEARCHING = Double.parseDouble(System.getProperty("pkc.route.catchShare", "0.3"));
    private static final double SHORTENING = Double.parseDouble(System.getProperty("pkc.route.catchLater", "1.5"));
    private static final double PATIENCE = Double.parseDouble(System.getProperty("pkc.route.catchPatience", "100"));
    private static final double LEADING = Double.parseDouble(System.getProperty("pkc.route.catchLeads", "0.3"));
    private static final int MOST_FAILS = Integer.getInteger("pkc.route.catchFails", 4);
    private static final int DRY = Integer.getInteger("pkc.route.catchDry", 300);
    private static final int BARE = Integer.getInteger("pkc.route.catchBare", 100);
    private static final double BARE_SHARE = Double.parseDouble(System.getProperty("pkc.route.catchBareShare", "1"));
    private static final int MOST_CHAINS = Integer.getInteger("pkc.route.chainLanes", 4);
    private static final int MOST_RESTS = 2000;
    private static final long REST_WORK = 2_000_000L;
    private static final long WORK_PER_ROUND = 45L;
    private static final long WORK_PER_REACH = 25L;
    static final long WORK_PER_LISTED = 6L;
    private static final long NANOS_PER_WORK = Long.getLong("pkc.route.catchWorkNanos", 1200L);
    private static final int AT_ONCE = Integer.getInteger("pkc.route.catchAtOnce", 16);

    private static final double FAR_SHARE = Double.parseDouble(System.getProperty("pkc.route.catchFarShare", "3"));
    private static final double FAR_SHORTENING = Double.parseDouble(System.getProperty("pkc.route.catchFarShortening", "30"));

    private static final double STOP_SHARE = Double.parseDouble(System.getProperty("pkc.route.catchStops", "0.5"));
    private static final double STOP_BESIDE = Double.parseDouble(System.getProperty("pkc.route.catchStopsBeside", "0.1"));
    private static final double STOP_LOOK = 2.0e-2;
    private static final int STOPS_AT_ONCE = 4;
    private static final int MOST_STOPS = 4096;
    private static final double STOP_NEAR = 5.0e-3;

    static final class Ask {
        final PlanCandidate way;
        final double height;
        final int target;
        private final boolean far;
        private final long order;
        private int fails;
        private int from;
        private boolean stops;
        private boolean opens;
        private double miss;
        private PlanCandidate rest;

        private Ask(PlanCandidate way, double height, int target, boolean far, long order) {
            this.far = far;
            this.way = way;
            this.height = height;
            this.target = target;
            this.order = order;
        }
    }

    final class Desk {
        private final PlanWholeSolver solver;
        private final PlanWholeTrunks trunks;
        private final PlanWholeTails tails;
        private final BooleanSupplier spent;
        private final PlanCorners.Lander lander;
        private final Set<List<Integer>> shut = new HashSet<List<Integer>>();
        private long chained;
        private long listed;

        Desk(PlanCorners.Lander lander, BooleanSupplier spent) {
            this.spent = spent;
            this.lander = lander;
            solver = new PlanWholeSolver(scene, target, origin, lander::lands);
            trunks = shared.beside(solver, spent);
            tails = changes ? null : new PlanWholeTails(scene, target, origin);
        }

        boolean fits(PlanCandidate way) {
            return !trunks.refuses(way) && trunks.fits(way);
        }

        long work() {
            return PlanCatchCorners.work(solver) + chained + WORK_PER_LISTED * listed;
        }

        private double miss(List<PlanCandidate> way) {
            return solver.begin(way) ? solver.relax(STOP_LOOK) : Double.MAX_VALUE;
        }

        private void answerStops(Ask ask) {
            long began = System.nanoTime();
            long before = work();
            List<PlanCandidate> stem = Collections.singletonList(ask.way);
            boolean fresh = !ask.opens;
            if (fresh && ask.miss == Double.MAX_VALUE) {
                ask.miss = miss(stem);
                if (ask.miss >= STOP_NEAR) {
                    tellStops(ask, false, false, 0, false, false, work() - before, System.nanoTime() - began);
                    return;
                }
            }
            boolean opens = ask.opens || ask.miss < POSSIBLE || solver.begin(stem) && solver.slowed(POSSIBLE) < POSSIBLE || spent.getAsBoolean();
            ask.opens = opens && !spent.getAsBoolean();
            List<PlanCandidate> rests = !opens ? Collections.<PlanCandidate>emptyList() : ask.rest != null ? Collections.singletonList(ask.rest) : rests(ask, this);
            boolean landed = false;
            int tries = 0;
            for (; ask.from < rests.size() && !landed && tries < STOPS_AT_ONCE && !spent.getAsBoolean(); ask.from++) {
                List<PlanCandidate> way = Arrays.asList(ask.way, rests.get(ask.from));
                double miss = miss(way);
                if (miss < STOP_NEAR) {
                    tries++;
                    landed = miss < POSSIBLE && solver.land(LANDINGS) || solver.landLater(way, STOP_NEAR, LANDINGS);
                }
            }
            tellStops(ask, fresh, opens, tries, landed, spent.getAsBoolean() || ask.from < rests.size(), work() - before, System.nanoTime() - began);
        }

        void answer(Ask ask) {
            if (ask.stops) {
                answerStops(ask);
                return;
            }
            long began = System.nanoTime();
            long before = work();
            List<PlanCandidate> rests = rests(ask, this);
            long listed = System.nanoTime();
            boolean fits = rests.isEmpty() || fits(ask.way);
            if (!fits && STOP_SHARE > 0.0 && !spent.getAsBoolean()) {
                askStops(ask, null, Double.MAX_VALUE);
            }
            long fitted = System.nanoTime();
            int open = 0;
            boolean landed = false;
            int tries = 0;
            for (; ask.from < rests.size() && fits && !landed && ask.fails < MOST_FAILS && tries < AT_ONCE && !spent.getAsBoolean(); ask.from++) {
                PlanCandidate rest = rests.get(ask.from);
                List<Integer> kinds = Arrays.asList(trunks.kind(ask.way), trunks.kind(rest));
                if (shut.contains(kinds)) {
                    continue;
                }
                tries++;
                List<PlanCandidate> whole = Arrays.asList(ask.way, rest);
                double miss = solver.begin(whole) ? solver.relax(POSSIBLE) : Double.MAX_VALUE;
                boolean opens = miss < POSSIBLE;
                if (!opens && (miss < STOP_NEAR || solver.beside()) && STOP_SHARE > 0.0 && !spent.getAsBoolean()) {
                    askStops(ask, rest, miss);
                }
                if (!opens && solver.proven && !spent.getAsBoolean()) {
                    shut.add(kinds);
                }
                if (opens) {
                    open++;
                    landed = solver.land(LANDINGS);
                    ask.fails += landed ? 0 : 1;
                }
            }
            tell(ask, rests.size(), fits, tries, open, landed);
            timed(listed - began, fitted - listed, System.nanoTime() - fitted);
            chained += chain(chains[0].counts ? nanos(work() - before) : System.nanoTime() - began, lander, spent);
        }
    }

    static long work(PlanWholeSolver solver) {
        return WORK_PER_ROUND * solver.chain.rounds + WORK_PER_REACH * solver.reaches + solver.sims();
    }

    private final PlanCatchChains[] chains;
    private final Map<List<Object>, PlanCatchChains> chainOf = new HashMap<List<Object>, PlanCatchChains>();
    private final AtomicInteger chainTurn = new AtomicInteger();
    private final WindowScene scene;
    private final WindowRows.Target target;
    private final FastPlayer origin;
    private final PlanWholeMap whole;
    private final boolean changes;
    private final PlanWholeTrunks shared = new PlanWholeTrunks(null, POSSIBLE, () -> false);
    private final PriorityQueue<Ask> asks = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingInt(a -> a.far ? 1 : 0).thenComparingInt(a -> a.target).thenComparingLong(a -> a.order));
    private final PriorityQueue<Ask> stops = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingInt(a -> a.target).thenComparingDouble(a -> a.miss));
    private int stopsAsked;
    private int stopsOpen;
    private int stopsTried;
    private int stopsLanded;
    private long stopSpent;
    private long stopNanos;
    private final Set<List<Object>> seen = new HashSet<List<Object>>();
    private final Map<List<Object>, PlanMap> places = new ConcurrentHashMap<List<Object>, PlanMap>();
    private final Map<List<Object>, List<PlanCandidate>> rests = new ConcurrentHashMap<List<Object>, List<PlanCandidate>>();
    private long orders;
    private long spent;
    private int answered;
    private int restless;
    private int fitting;
    private int tried;
    private int opened;
    private int landed;
    private int barren;
    private final long[] nanos = new long[3];

    PlanCatchCorners(WindowScene scene, WindowRows.Target target, FastPlayer origin, PlanWholeMap whole, boolean changes, int threads, IntSupplier limit, BooleanSupplier stopped) {
        this.scene = scene;
        this.target = target;
        this.origin = origin;
        this.whole = whole;
        this.changes = changes;
        shared.over(whole.map, scene);
        whole.held = (draft, from) -> {
            WindowPlan plan = PlanCandidate.plan(draft, from, scene);
            return plan == null ? null : new PlanCandidate(plan, draft, from);
        };
        chains = new PlanCatchChains[Math.max(1, Math.min(MOST_CHAINS, threads / 2))];
        for (int i = 0; i < chains.length; i++) {
            chains[i] = new PlanCatchChains(scene, target, origin, whole, changes, chains.length, limit, stopped);
            chains[i].counts = threads == 1;
        }
    }

    static long nanos(long work) {
        return NANOS_PER_WORK * work;
    }

    private long chain(long single, PlanCorners.Lander lander, BooleanSupplier spent) {
        int turn = chainTurn.getAndIncrement();
        for (int i = 0; i < chains.length; i++) {
            PlanCatchChains next = chains[Math.floorMod(turn + i, chains.length)];
            long took = next.asked() ? next.run(single, dry(), bare(), lander, spent) : PlanCatchChains.BUSY;
            if (took != PlanCatchChains.BUSY) {
                return took;
            }
        }
        return 0L;
    }

    boolean pairsOpen() {
        for (PlanCatchChains next : chains) {
            if (next.open()) {
                return true;
            }
        }
        return false;
    }

    private boolean chainsLead() {
        for (PlanCatchChains next : chains) {
            if (next.leads()) {
                return true;
            }
        }
        return false;
    }

    private List<PlanCandidate> rests(Ask ask, Desk desk) {
        int left = ask.target - ask.way.grab.touch;
        List<Object> key = Arrays.<Object>asList(ask.way.grab.ladder, ask.height, left);
        List<PlanCandidate> known = rests.get(key);
        if (known == null && !whole.straight(ask.way.grab, left)) {
            return Collections.emptyList();
        }
        if (known == null) {
            PlanMap from = places.computeIfAbsent(key.subList(0, 2), k -> whole.along(ask.way.grab.ladder, ask.height));
            PlanTree tree = whole.toGoal(from, desk.tails == null ? null : desk.trunks.later(desk.tails, from.origin), left, MOST_RESTS, REST_WORK);
            desk.listed += tree.work() + tree.alive.work();
            known = new ArrayList<PlanCandidate>();
            for (PlanDraft draft : tree.plans) {
                WindowPlan plan = PlanCandidate.plan(draft, from, scene);
                PlanCandidate rest = plan == null ? null : new PlanCandidate(plan, draft, from);
                if (rest != null && (desk.tails == null || desk.tails.fits(rest, from.origin, rest.ticks))) {
                    known.add(rest);
                }
            }
            if (!desk.spent.getAsBoolean()) {
                rests.put(key, known);
            }
        }
        return known;
    }

    synchronized void ask(WindowPlan plan, PlanDraft draft, PlanMap map, int target, double miss) {
        if (whole.forward.knows(draft.grab) && seen.add(PlanDeadEnds.whole(draft.path))) {
            PlanCandidate way = new PlanCandidate(plan, draft, map);
            double height = whole.forward.height(way.grab);
            asks.add(new Ask(way, height, target, FAR_SHARE > 1.0 && miss > PlanSolver.CATCHES && miss < PlanNearby.LOST, orders++));
            PlanCatchChains fresh = chains[chainOf.size() % chains.length];
            chainOf.computeIfAbsent(Arrays.<Object>asList(whole.face(way.grab.ladder), height), k -> fresh).ask(way, target);
        }
    }

    synchronized Ask next(long others, boolean idle, int reached, int limit, boolean found) {
        while (!asks.isEmpty() && asks.peek().target >= limit) {
            asks.poll();
        }
        boolean leads = chainsLead();
        double share = (found ? SHORTENING : SEARCHING) * (leads ? LEADING / chains.length : Math.max(1.0, barren / PATIENCE));
        share = bare() ? Math.max(share, BARE_SHARE) : share;
        share *= !asks.isEmpty() && asks.peek().far && !leads ? found ? FAR_SHORTENING : FAR_SHARE : 1.0;
        if (!asks.isEmpty() && (idle || asks.peek().target <= reached && spent * share < others)) {
            return asks.poll();
        }
        while (!stops.isEmpty() && stops.peek().target >= limit) {
            stops.poll();
        }
        return stops.isEmpty() || !idle && (!found || stopSpent > STOP_SHARE * (spent - stopSpent + STOP_BESIDE * others)) ? null : stops.poll();
    }

    private synchronized void askStops(Ask ask, PlanCandidate rest, double miss) {
        if (stops.size() >= MOST_STOPS) {
            return;
        }
        Ask stop = new Ask(ask.way, ask.height, ask.target, false, ask.order);
        stop.stops = true;
        stop.opens = rest != null;
        stop.rest = rest;
        stop.miss = miss;
        stops.add(stop);
        stopsAsked++;
    }

    private synchronized void tellStops(Ask ask, boolean fresh, boolean opens, int tries, boolean lands, boolean more, long cost, long nanos) {
        stopsOpen += fresh && ask.opens ? 1 : 0;
        stopsTried += tries;
        stopsLanded += lands ? 1 : 0;
        stopSpent += cost;
        stopNanos += nanos;
        if (opens && !lands && (ask.rest == null || more)) {
            Ask later = new Ask(ask.way, ask.height, more ? ask.target : ask.target + 1, false, ask.order);
            later.stops = true;
            later.opens = ask.opens;
            later.rest = ask.rest;
            later.miss = ask.miss;
            later.from = more ? ask.from : 0;
            stops.add(later);
        }
    }

    synchronized void took(long cost) {
        spent += cost;
    }

    private synchronized boolean bare() {
        return restless == answered && answered >= BARE;
    }

    private synchronized boolean dry() {
        return barren >= DRY;
    }

    private synchronized void timed(long list, long fit, long solve) {
        nanos[0] += list;
        nanos[1] += fit;
        nanos[2] += solve;
    }

    private synchronized void tell(Ask ask, int listed, boolean fits, int tries, int open, boolean lands) {
        answered++;
        restless += listed == 0 ? 1 : 0;
        fitting += listed > 0 && fits ? 1 : 0;
        tried += tries;
        opened += open;
        landed += lands ? 1 : 0;
        barren = open > 0 ? 0 : barren + tries;
        if (fits && !lands && ask.fails < MOST_FAILS) {
            boolean more = ask.from < listed;
            Ask later = new Ask(ask.way, ask.height, more ? ask.target : ask.target + 1, false, orders++);
            later.fails = ask.fails;
            later.from = more ? ask.from : 0;
            asks.add(later);
        }
    }

    @Override
    public synchronized String toString() {
        return String.format(Locale.ROOT, "catch corners: %d asked, %d without a rest, %d fit, %d tried, %d open, %d landed, %d waiting, list %.2f fit %.2f solve %.2f s", answered, restless, fitting, tried, opened, landed, asks.size(), 1.0e-9 * nanos[0], 1.0e-9 * nanos[1], 1.0e-9 * nanos[2]) + String.format(Locale.ROOT, ", stops %d asked, %d open, %d tried, %d landed, %d waiting, %.2f s, ", stopsAsked, stopsOpen, stopsTried, stopsLanded, stops.size(), 1.0e-9 * stopNanos) + Arrays.toString(chains);
    }
}

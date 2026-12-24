package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

final class PlanCorners {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.corners"));

    private static final int GUESSES_FROM = Integer.getInteger("pkc.route.cornerGuesses", 32);
    private static final double POSSIBLE = 1.0e-3;
    private static final int LANDINGS = Integer.getInteger("pkc.route.cornerRounds", 40);
    private static final double SEARCHING = Double.parseDouble(System.getProperty("pkc.route.cornerShare", "0.3"));
    private static final double SHORTENING = Double.parseDouble(System.getProperty("pkc.route.cornerLater", "4.0"));
    private static final boolean ROUTE_CLOCK = Boolean.getBoolean("pkc.route.cornerRouteClock");
    private static final int FROM = Integer.getInteger("pkc.route.cornerFrom", 0);
    private static final long WORK_PER_ROUND = Long.getLong("pkc.route.cornerRound", 5L);
    private static final long SLOWER = 3L;
    private static final long BEFORE_TRIES = Long.getLong("pkc.route.cornerFirst", 6L);
    private static final double PATIENCE = Double.parseDouble(System.getProperty("pkc.route.cornerPatience", "15"));

    private static final boolean STEMS = !"false".equals(System.getProperty("pkc.route.cornerStems"));
    private static final boolean DIVES = !"false".equals(System.getProperty("pkc.route.cornerDives"));
    private static final int SHORTEST_STEM = 2;
    private static final double LATER = Double.parseDouble(System.getProperty("pkc.route.cornerAgain", "0.5"));
    private static final double STANDING = Double.parseDouble(System.getProperty("pkc.route.cornerStanding", "0.1"));
    private static final double WIDE = 2.0e-2;
    private static final double SLOWLY = Double.parseDouble(System.getProperty("pkc.route.cornerSlowly", "0.5"));
    private static final double RARE_RANK = Double.parseDouble(System.getProperty("pkc.route.rareRank", "2"));
    private static final double HOP_RANK = Double.parseDouble(System.getProperty("pkc.route.ladderHopRank", "8"));
    private static final double HOP_DEEPER = Double.parseDouble(System.getProperty("pkc.route.ladderHopDeeper", "12"));
    private static final double HOPPING = Double.parseDouble(System.getProperty("pkc.route.ladderHopShare", "0.5"));
    private static final int HOPS_WAITING = 5000;
    private static final double HOP_PATIENCE = Double.parseDouble(System.getProperty("pkc.route.ladderHopPatience", "50"));
    private static final boolean SHORTER = !"false".equals(System.getProperty("pkc.route.cornerShorter"));

    interface Lander {
        boolean lands(int[] keys, float[] yaws);
    }

    private static final class Answer {
        final int ticks;
        final boolean refused;

        Answer(int ticks, boolean refused) {
            this.ticks = ticks;
            this.refused = refused;
        }
    }

    static final class Ask {
        final PlanCorners by;
        final PlanRoot root;
        final PlanCandidate plan;
        final int target;
        private final List<PlanTree.Landing> path;
        private final long order;
        private final boolean again;
        private double near;
        private double rank;
        private boolean slowly;

        private Ask(PlanCorners by, PlanRoot root, PlanCandidate plan, List<PlanTree.Landing> path, int target, long order, boolean again) {
            this.again = again;
            this.by = by;
            this.root = root;
            this.plan = plan;
            this.path = path;
            this.target = target;
            this.order = order;
            rank = target;
        }
    }

    final class Desk {
        private final PlanWholeSolver solver;
        private final PlanWholeGround ground;
        private final Lander lander;
        private PlanRoot held;
        private PlanWholeSolver offLadder;
        private long worked;

        Desk(Lander lander, BooleanSupplier spent) {
            this.lander = lander;
            solver = new PlanWholeSolver(scene, target, origin, lander::lands);
            ground = new PlanWholeGround(scene, origin, target, lander::lands, spent);
        }

        long work() {
            return worked + work(solver) + (offLadder == null ? 0L : work(offLadder));
        }

        private long work(PlanWholeSolver of) {
            return WORK_PER_ROUND * of.chain.rounds + of.sims();
        }

        private PlanWholeSolver from(PlanRoot root) {
            if (held != root) {
                worked += offLadder == null ? 0L : work(offLadder);
                offLadder = new PlanWholeSolver(scene, target, root.start, lander::lands);
                held = root;
            }
            return offLadder;
        }

        private void answerOffLadder(Ask ask) {
            long began = System.nanoTime();
            long workBefore = work();
            PlanWholeSolver whole = from(ask.root);
            boolean begun = whole.begin(Collections.singletonList(ask.plan));
            boolean open = begun && whole.relax(POSSIBLE) < POSSIBLE;
            boolean landed = open && whole.land(LANDINGS);
            if (!landed && PlanSlack.mayRun(ask.plan)) {
                whole.runs = true;
                boolean fits = whole.begin(Collections.singletonList(ask.plan)) && whole.relax(POSSIBLE) < POSSIBLE;
                landed = fits && whole.land(LANDINGS);
                open |= fits;
                whole.runs = false;
            }
            ask.by.nanos.addAndGet(System.nanoTime() - began);
            ask.by.works.addAndGet(work() - workBefore);
            ask.by.tell(open, landed);
            if (open && !landed && LATER > 0) {
                ask.by.put(ask.plan, ask.root, ask.target, whole.worst);
            }
            if (begun && !open && SLOWLY > 0 && whole.beside()) {
                ask.by.putSlowly(ask.plan, ask.root, ask.target);
            }
        }

        void answer(Ask ask) {
            if (ask.slowly) {
                answerSlowly(ask);
                return;
            }
            if (ask.again) {
                answerAgain(ask);
                return;
            }
            if (ask.by.hops || ask.plan.held != null) {
                answerOffLadder(ask);
                return;
            }
            PlanKey path = PlanDeadEnds.whole(ask.path);
            if (known(path, ask.plan.ticks) == null) {
                answer(ask.plan, path, ask.root);
            }
        }

        private boolean refusesStem(PlanCandidate plan, int landings) {
            int leave = plan.path.get(landings).leg.leave;
            PlanKey stem = stem(plan.path, landings);
            if (leave < SHORTEST_STEM || !fitting.add(stem.with(leave))) {
                return false;
            }
            solver.guesses = stemsAsked.incrementAndGet() > GUESSES_FROM;
            solver.dives = DIVES;
            boolean out = solver.begin(Collections.singletonList(plan)) && solver.relaxTo(leave, POSSIBLE) >= POSSIBLE && solver.proven;
            solver.dives = false;
            solver.guesses = false;
            if (out) {
                refusedStems.merge(stem, leave, Math::min);
                stemsRefused.incrementAndGet();
            }
            return out;
        }

        private boolean refusedByStem(PlanCandidate plan) {
            int landings = plan.path.size() - 1;
            boolean out = false;
            while (STEMS && landings > 0 && refusesStem(plan, landings)) {
                out = true;
                landings--;
            }
            return out;
        }

        private void answerAgain(Ask ask) {
            long began = System.nanoTime();
            long workBefore = work();
            PlanWholeSolver whole = !ask.by.hops && ask.plan.held == null ? solver : from(ask.root);
            boolean lands = whole.landLater(Collections.singletonList(ask.plan), POSSIBLE, LANDINGS);
            if (!lands && PlanSlack.mayRun(ask.plan)) {
                whole.runs = true;
                lands = whole.landLater(Collections.singletonList(ask.plan), POSSIBLE, LANDINGS);
                whole.runs = false;
            }
            ask.by.nanos.addAndGet(System.nanoTime() - began);
            ask.by.works.addAndGet(work() - workBefore);
            ask.by.tellAgain(lands, cost(work() - workBefore, System.nanoTime() - began));
        }

        private void answerSlowly(Ask ask) {
            long began = System.nanoTime();
            long workBefore = work();
            PlanWholeSolver whole = !ask.by.hops && ask.plan.held == null ? solver : from(ask.root);
            boolean open = whole.begin(Collections.singletonList(ask.plan)) && (ask.plan.held == null && stood(ask.root) ? whole.slowed(POSSIBLE) : whole.relax(WIDE)) < POSSIBLE;
            boolean lands = open && whole.land(LANDINGS);
            if (open && !lands && LATER > 0) {
                ask.by.put(ask.plan, ask.root, ask.target, whole.worst);
            }
            ask.by.nanos.addAndGet(System.nanoTime() - began);
            ask.by.works.addAndGet(work() - workBefore);
            ask.by.tellSlowly(open, lands, cost(work() - workBefore, System.nanoTime() - began));
        }

        private boolean answer(PlanCandidate plan, PlanKey path, PlanRoot root) {
            if (coveredByStem(plan.path, path, plan.ticks)) {
                return true;
            }
            long began = System.nanoTime();
            long workBefore = work();
            if (refusedByStem(plan)) {
                answers.put(path, new Answer(plan.ticks, true));
                nanos.addAndGet(System.nanoTime() - began);
                works.addAndGet(work() - workBefore);
                tell(false, false);
                return true;
            }
            List<PlanCandidate> way = Collections.singletonList(plan);
            boolean begun = solver.begin(way);
            boolean open = begun && solver.relax(POSSIBLE) < POSSIBLE;
            answers.put(path, new Answer(plan.ticks, !open && (!begun || solver.proven)));
            double[] headings = open ? solver.all() : null;
            byte[] eased = open ? solver.eased() : null;
            boolean walked = open && (solver.landAtOnce(LANDINGS) || ground.walk(plan, headings, solver.pathX, solver.pathZ));
            boolean landed = walked || open && !plan.closed && (solver.land(LANDINGS) || ground.land(plan, headings, eased));
            nanos.addAndGet(System.nanoTime() - began);
            works.addAndGet(work() - workBefore);
            tell(open, landed);
            if (open && !landed && LATER > 0) {
                put(plan, root, plan.ticks, Math.min(solver.worst, plan.nearest()));
            }
            boolean refused = !open && (!begun || solver.proven);
            if (begun && SLOWLY > 0 && (refused && stood(root) || !open && solver.beside())) {
                putSlowly(plan, root, root.offset + plan.ticks);
            }
            return refused;
        }
    }

    private static boolean stood(PlanRoot root) {
        return Far.of(root.start.motionX, root.start.motionZ) < STANDING;
    }

    private static PlanKey stem(List<PlanTree.Landing> path, int landings) {
        PlanReach.Leg next = path.get(landings).leg;
        return stem(path, landings, PlanMovesDucks.roof(PlanMovesHopLifts.hop(next.floor)) ? Double.NaN : next.roof);
    }

    private static PlanKey stem(List<PlanTree.Landing> path, int landings, double roof) {
        return PlanDeadEnds.whole(path.subList(0, landings)).more().add(path.get(landings).leg.exit).add(roof).key();
    }

    private boolean refusedFrom(List<PlanTree.Landing> path, int landings) {
        PlanReach.Leg next = path.get(landings).leg;
        Integer under = refusedStems.get(stem(path, landings));
        Integer open = next.bumped() ? refusedStems.get(stem(path, landings, Double.NaN)) : null;
        return under != null && next.leave >= under || open != null && next.leave >= open;
    }

    boolean refusesLastStem(List<PlanTree.Landing> path) {
        return !refusedStems.isEmpty() && refusedFrom(path, path.size() - 1);
    }

    private boolean coveredByStem(List<PlanTree.Landing> path, PlanKey whole, int ticks) {
        for (int i = 1; i < path.size() && !refusedStems.isEmpty(); i++) {
            if (refusedFrom(path, i)) {
                answers.put(whole, new Answer(ticks, true));
                covered.incrementAndGet();
                return true;
            }
        }
        return false;
    }

    private final Map<PlanKey, Integer> refusedStems = new ConcurrentHashMap<PlanKey, Integer>();
    private final Set<PlanKey> fitting = ConcurrentHashMap.newKeySet();
    private final AtomicInteger stemsAsked = new AtomicInteger();
    private final AtomicInteger stemsRefused = new AtomicInteger();
    private final AtomicInteger covered = new AtomicInteger();
    private final WindowScene scene;
    private final WindowRows.Target target;
    private final FastPlayer origin;
    private final boolean timed;
    private final PriorityQueue<Ask> asks = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingDouble(a -> a.rank).thenComparingLong(a -> a.order));
    private final PriorityQueue<Ask> standing = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingInt(a -> a.target).thenComparingLong(a -> a.order));
    private final PriorityQueue<Ask> later = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingDouble(a -> a.near).thenComparingLong(a -> a.order));
    private final Map<PlanKey, Answer> answers = new ConcurrentHashMap<PlanKey, Answer>();
    private final Map<Object, Integer> seen = new HashMap<Object, Integer>();
    boolean hops;
    private long orders;
    private long spent;
    private long spentNanos;
    private long nanosAtRoute = -1L;
    private long othersAtRoute;
    private int answered;
    private int open;
    private int landed;
    private int barren;
    private final AtomicLong nanos = new AtomicLong();
    private final AtomicLong works = new AtomicLong();
    private final AtomicInteger asFirst = new AtomicInteger();
    private final AtomicLong firstCost = new AtomicLong();
    private int firstOpen;
    private int again;
    private int slowly;
    private int openSlowly;
    private int landedSlowly;
    private long spentSlowly;
    private int landedAgain;
    private long spentLater;

    PlanCorners(WindowScene scene, WindowRows.Target target, FastPlayer origin, boolean timed) {
        this.timed = timed;
        this.scene = scene;
        this.target = target;
        this.origin = origin;
    }

    private Boolean known(PlanKey path, int ticks) {
        Answer last = answers.get(path);
        return last == null || SHORTER && last.ticks > ticks ? null : last.refused;
    }

    private boolean fresh(Object path, int ticks) {
        Integer last = seen.get(path);
        if (last != null && (!SHORTER || last <= ticks)) {
            return false;
        }
        seen.put(path, ticks);
        return true;
    }

    synchronized void askOffLadder(WindowPlan plan, PlanDraft draft, PlanRoot root, double miss) {
        if (fresh(Arrays.<Object>asList(root, PlanDeadEnds.whole(draft.path)), draft.ticks)) {
            PlanCandidate asked = new PlanCandidate(plan, draft, root.map);
            asked.miss = miss;
            Ask ask = new Ask(this, root, asked, draft.path, root.offset + draft.ticks, orders++, false);
            ask.rank += root.rare ? RARE_RANK : 0.0;
            asks.add(ask);
        }
    }

    synchronized void askHop(WindowPlan plan, PlanDraft draft, PlanRoot root, int target, double miss) {
        if (barren > HOP_PATIENCE && asks.size() >= HOPS_WAITING) {
            return;
        }
        if (fresh(Arrays.<Object>asList(root, PlanDeadEnds.whole(draft.path)), draft.ticks)) {
            Ask ask = new Ask(this, root, new PlanCandidate(plan, draft, root.map), draft.path, target, orders++, false);
            ask.rank = target + HOP_RANK * miss - HOP_DEEPER * root.hopped;
            asks.add(ask);
        }
    }

    synchronized void ask(WindowPlan plan, PlanDraft draft, PlanRoot root) {
        PlanKey path = PlanDeadEnds.whole(draft.path);
        if (known(path, draft.ticks) == null && fresh(path, draft.ticks)) {
            asks.add(new Ask(this, root, new PlanCandidate(plan, draft, root.map), draft.path, draft.ticks, orders++, false));
        }
    }

    synchronized Ask next(long others, boolean idle, int limit, boolean found) {
        while (!asks.isEmpty() && (asks.peek().target >= limit || !hops && asks.peek().plan.held == null && coveredByStem(asks.peek().path, PlanDeadEnds.whole(asks.peek().path), asks.peek().target))) {
            asks.poll();
        }
        while (!later.isEmpty() && later.peek().target >= limit) {
            later.poll();
        }
        while (!standing.isEmpty() && standing.peek().target >= limit) {
            standing.poll();
        }
        double share = hops ? HOPPING * Math.max(1.0, barren / HOP_PATIENCE) : (found && landed == 0 ? SHORTENING : SEARCHING) * Math.max(1.0, barren / PATIENCE);
        boolean none = asks.isEmpty() && later.isEmpty();
        boolean slow = !standing.isEmpty() && (none ? found || idle : found && spentSlowly <= SLOWLY * spent);
        if (none && !slow || !idle && (others < FROM || (ROUTE_CLOCK && found && !timed ? overdrawn(share, others) : spent * share >= others))) {
            return null;
        }
        if (slow) {
            return standing.poll();
        }
        return asks.isEmpty() || !later.isEmpty() && spentLater <= LATER * spent ? later.poll() : asks.poll();
    }

    boolean first(Desk desk, WindowPlan plan, PlanDraft draft, PlanRoot root, long others) {
        PlanKey path = PlanDeadEnds.whole(draft.path);
        Boolean known = known(path, draft.ticks);
        if (known != null) {
            return known;
        }
        if (coveredByStem(draft.path, path, draft.ticks)) {
            return true;
        }
        if (!affords(others)) {
            return false;
        }
        long workBefore = desk.work();
        long began = System.nanoTime();
        boolean refused = desk.answer(new PlanCandidate(plan, draft, root.map), path, root);
        firstCost.addAndGet(cost(desk.work() - workBefore, System.nanoTime() - began));
        asFirst.incrementAndGet();
        return refused;
    }

    private boolean affords(long others) {
        return firstCost.get() * BEFORE_TRIES < others;
    }

    synchronized boolean idle() {
        return seen.isEmpty() && asFirst.get() == 0;
    }

    synchronized long spent() {
        return spent;
    }

    synchronized void took(long work, long nanos) {
        spent += cost(work, nanos);
    }

    private boolean overdrawn(double share, long others) {
        if (nanosAtRoute < 0L) {
            nanosAtRoute = spentNanos;
            othersAtRoute = others;
        }
        return (spentNanos - nanosAtRoute) * share > others - othersAtRoute;
    }

    private synchronized long cost(long work, long nanos) {
        spentNanos += nanos;
        return timed ? nanos : SLOWER * work;
    }

    private synchronized void put(PlanCandidate plan, PlanRoot root, int target, double near) {
        Ask ask = new Ask(this, root, plan, plan.path, target, orders++, true);
        ask.near = near;
        later.add(ask);
    }

    private synchronized void putSlowly(PlanCandidate plan, PlanRoot root, int target) {
        Ask ask = new Ask(this, root, plan, plan.path, target, orders++, true);
        ask.slowly = true;
        standing.add(ask);
    }

    private synchronized void tellSlowly(boolean isOpen, boolean isLanded, long cost) {
        spentSlowly += cost;
        slowly++;
        openSlowly += isOpen ? 1 : 0;
        landedSlowly += isLanded ? 1 : 0;
    }

    private synchronized void tellAgain(boolean isLanded, long cost) {
        spentLater += cost;
        again++;
        landedAgain += isLanded ? 1 : 0;
    }

    private synchronized void tell(boolean isOpen, boolean isLanded) {
        answered++;
        open += isOpen ? 1 : 0;
        barren = isOpen ? 0 : barren + 1;
        firstOpen = firstOpen == 0 && isOpen ? answered : firstOpen;
        landed += isLanded ? 1 : 0;
    }

    @Override
    public synchronized String toString() {
        return String.format(Locale.ROOT, "corners: %d asked, stems %d refused %d covered %d, %d open (first %d), %d landed, %d of %d later, %d of %d open %d slowly, %d waiting, %.2f s, %.2fM work, %d first", answered, stemsAsked.get(), stemsRefused.get(), covered.get(), open, firstOpen, landed, landedAgain, again, landedSlowly, slowly, openSlowly, asks.size() + later.size() + standing.size(), 1.0e-9 * nanos.get(), 1.0e-6 * works.get(), asFirst.get());
    }
}

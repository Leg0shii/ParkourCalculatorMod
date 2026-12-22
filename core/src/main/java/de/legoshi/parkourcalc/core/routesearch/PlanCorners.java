package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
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

    private static final double POSSIBLE = 1.0e-3;
    private static final int LANDINGS = Integer.getInteger("pkc.route.cornerRounds", 40);
    private static final double SEARCHING = Double.parseDouble(System.getProperty("pkc.route.cornerShare", "1.0"));
    private static final double SHORTENING = Double.parseDouble(System.getProperty("pkc.route.cornerLater", "4.0"));
    private static final int FROM = Integer.getInteger("pkc.route.cornerFrom", 0);
    private static final long WORK_PER_ROUND = 15L;
    private static final long SLOWER = 3L;
    private static final long BEFORE_TRIES = Long.getLong("pkc.route.cornerFirst", 6L);
    private static final double PATIENCE = Double.parseDouble(System.getProperty("pkc.route.cornerPatience", "15"));

    private static final double LATER = Double.parseDouble(System.getProperty("pkc.route.cornerAgain", "0.5"));

    interface Lander {
        boolean lands(int[] keys, float[] yaws);
    }

    static final class Ask {
        final PlanCorners by;
        final PlanSearch.Root root;
        final PlanCandidate plan;
        final int target;
        private final List<PlanTree.Landing> path;
        private final long order;
        private final boolean again;
        private double near;

        private Ask(PlanCorners by, PlanSearch.Root root, PlanCandidate plan, List<PlanTree.Landing> path, int target, long order, boolean again) {
            this.again = again;
            this.by = by;
            this.root = root;
            this.plan = plan;
            this.path = path;
            this.target = target;
            this.order = order;
        }
    }

    final class Desk {
        private final PlanWholeSolver solver;
        private final PlanWholeGround ground;
        private final Lander lander;
        private PlanSearch.Root held;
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

        private PlanWholeSolver from(PlanSearch.Root root) {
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
            boolean open = whole.begin(Collections.singletonList(ask.plan)) && whole.relax(POSSIBLE) < POSSIBLE;
            boolean landed = open && whole.land(LANDINGS);
            ask.by.nanos.addAndGet(System.nanoTime() - began);
            ask.by.works.addAndGet(work() - workBefore);
            ask.by.tell(open, landed);
            if (open && !landed && LATER > 0) {
                ask.by.put(ask.plan, ask.root, ask.target, whole.worst);
            }
        }

        void answer(Ask ask) {
            if (ask.again) {
                answerAgain(ask);
                return;
            }
            if (ask.plan.held != null) {
                answerOffLadder(ask);
                return;
            }
            List<Object> path = PlanDeadEnds.whole(ask.path);
            if (!answers.containsKey(path)) {
                answer(ask.plan, path, ask.root);
            }
        }

        private void answerAgain(Ask ask) {
            long began = System.nanoTime();
            long workBefore = work();
            PlanWholeSolver whole = ask.plan.held == null ? solver : from(ask.root);
            boolean lands = whole.landLater(Collections.singletonList(ask.plan), POSSIBLE, LANDINGS);
            ask.by.nanos.addAndGet(System.nanoTime() - began);
            ask.by.works.addAndGet(work() - workBefore);
            ask.by.tellAgain(lands, cost(work() - workBefore, System.nanoTime() - began));
        }

        private boolean answer(PlanCandidate plan, List<Object> path, PlanSearch.Root root) {
            long began = System.nanoTime();
            long workBefore = work();
            List<PlanCandidate> way = Collections.singletonList(plan);
            boolean begun = solver.begin(way);
            boolean open = begun && solver.relax(POSSIBLE) < POSSIBLE;
            answers.put(path, !open && (!begun || solver.proven));
            double[] headings = open ? solver.all() : null;
            byte[] eased = open ? solver.eased() : null;
            boolean landed = open && (solver.land(LANDINGS) || ground.land(plan, headings, eased));
            nanos.addAndGet(System.nanoTime() - began);
            works.addAndGet(work() - workBefore);
            tell(open, landed);
            if (open && !landed && LATER > 0) {
                put(plan, root, plan.ticks, Math.min(solver.worst, plan.nearest()));
            }
            return !open && (!begun || solver.proven);
        }
    }

    private final WindowScene scene;
    private final WindowRows.Target target;
    private final FastPlayer origin;
    private final boolean timed;
    private final PriorityQueue<Ask> asks = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingInt(a -> a.target).thenComparingLong(a -> a.order));
    private final PriorityQueue<Ask> later = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingDouble(a -> a.near).thenComparingLong(a -> a.order));
    private final Map<List<Object>, Boolean> answers = new ConcurrentHashMap<List<Object>, Boolean>();
    private final Set<List<Object>> seen = new HashSet<List<Object>>();
    private long orders;
    private long spent;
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
    private int landedAgain;
    private long spentLater;

    PlanCorners(WindowScene scene, WindowRows.Target target, FastPlayer origin, boolean timed) {
        this.timed = timed;
        this.scene = scene;
        this.target = target;
        this.origin = origin;
    }

    synchronized void askOffLadder(WindowPlan plan, PlanDraft draft, PlanSearch.Root root) {
        if (seen.add(Arrays.<Object>asList(root, PlanDeadEnds.whole(draft.path)))) {
            asks.add(new Ask(this, root, new PlanCandidate(plan, draft, root.map), draft.path, root.offset + draft.ticks, orders++, false));
        }
    }

    synchronized void ask(WindowPlan plan, PlanDraft draft, PlanSearch.Root root) {
        List<Object> path = PlanDeadEnds.whole(draft.path);
        if (!answers.containsKey(path) && seen.add(path)) {
            asks.add(new Ask(this, root, new PlanCandidate(plan, draft, root.map), draft.path, draft.ticks, orders++, false));
        }
    }

    synchronized Ask next(long others, boolean idle, int limit, boolean found) {
        while (!asks.isEmpty() && asks.peek().target >= limit) {
            asks.poll();
        }
        while (!later.isEmpty() && later.peek().target >= limit) {
            later.poll();
        }
        double share = (found ? SHORTENING : SEARCHING) * Math.max(1.0, barren / PATIENCE);
        if (asks.isEmpty() && later.isEmpty() || !idle && (others < FROM || spent * share >= others)) {
            return null;
        }
        return asks.isEmpty() || !later.isEmpty() && spentLater <= LATER * spent ? later.poll() : asks.poll();
    }

    boolean first(Desk desk, WindowPlan plan, PlanDraft draft, PlanSearch.Root root, long others) {
        List<Object> path = PlanDeadEnds.whole(draft.path);
        Boolean known = answers.get(path);
        if (known != null || !affords(others)) {
            return Boolean.TRUE.equals(known);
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

    synchronized void took(long work, long nanos) {
        spent += cost(work, nanos);
    }

    private long cost(long work, long nanos) {
        return timed ? nanos : SLOWER * work;
    }

    private synchronized void put(PlanCandidate plan, PlanSearch.Root root, int target, double near) {
        Ask ask = new Ask(this, root, plan, plan.path, target, orders++, true);
        ask.near = near;
        later.add(ask);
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
        return String.format(Locale.ROOT, "corners: %d asked, %d open (first %d), %d landed, %d of %d later, %d waiting, %.2f s, %.2fM work, %d first", answered, open, firstOpen, landed, landedAgain, again, asks.size() + later.size(), 1.0e-9 * nanos.get(), 1.0e-6 * works.get(), asFirst.get());
    }
}

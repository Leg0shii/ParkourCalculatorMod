package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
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
        final PlanSearch.Root root;
        final PlanCandidate plan;
        final int target;
        private final List<PlanTree.Landing> path;
        private final long order;

        private Ask(PlanCorners by, PlanSearch.Root root, PlanCandidate plan, List<PlanTree.Landing> path, int target, long order) {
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
        }

        void answer(Ask ask) {
            if (ask.plan.held != null) {
                answerOffLadder(ask);
                return;
            }
            List<Object> path = PlanDeadEnds.whole(ask.path);
            if (known(path, ask.plan.ticks) == null) {
                answer(ask.plan, path);
            }
        }

        private boolean answer(PlanCandidate plan, List<Object> path) {
            long began = System.nanoTime();
            long workBefore = work();
            List<PlanCandidate> way = Collections.singletonList(plan);
            boolean begun = solver.begin(way);
            boolean open = begun && solver.relax(POSSIBLE) < POSSIBLE;
            answers.put(path, new Answer(plan.ticks, !open && (!begun || solver.proven)));
            double[] headings = open ? solver.all() : null;
            boolean landed = open && (solver.land(LANDINGS) || ground.land(plan, headings));
            nanos.addAndGet(System.nanoTime() - began);
            works.addAndGet(work() - workBefore);
            tell(open, landed);
            return !open && (!begun || solver.proven);
        }
    }

    private final WindowScene scene;
    private final WindowRows.Target target;
    private final FastPlayer origin;
    private final boolean timed;
    private final PriorityQueue<Ask> asks = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingInt(a -> a.target).thenComparingLong(a -> a.order));
    private final Map<List<Object>, Answer> answers = new ConcurrentHashMap<List<Object>, Answer>();
    private final Map<List<Object>, Integer> seen = new HashMap<List<Object>, Integer>();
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

    PlanCorners(WindowScene scene, WindowRows.Target target, FastPlayer origin, boolean timed) {
        this.timed = timed;
        this.scene = scene;
        this.target = target;
        this.origin = origin;
    }

    private Boolean known(List<Object> path, int ticks) {
        Answer last = answers.get(path);
        return last == null || SHORTER && last.ticks > ticks ? null : last.refused;
    }

    private boolean fresh(List<Object> path, int ticks) {
        Integer last = seen.get(path);
        if (last != null && (!SHORTER || last <= ticks)) {
            return false;
        }
        seen.put(path, ticks);
        return true;
    }

    synchronized void askOffLadder(WindowPlan plan, PlanDraft draft, PlanSearch.Root root) {
        if (fresh(Arrays.<Object>asList(root, PlanDeadEnds.whole(draft.path)), draft.ticks)) {
            asks.add(new Ask(this, root, new PlanCandidate(plan, draft, root.map), draft.path, root.offset + draft.ticks, orders++));
        }
    }

    synchronized void ask(WindowPlan plan, PlanDraft draft, PlanSearch.Root root) {
        List<Object> path = PlanDeadEnds.whole(draft.path);
        if (known(path, draft.ticks) == null && fresh(path, draft.ticks)) {
            asks.add(new Ask(this, root, new PlanCandidate(plan, draft, root.map), draft.path, draft.ticks, orders++));
        }
    }

    synchronized Ask next(long others, boolean idle, int limit, boolean found) {
        while (!asks.isEmpty() && asks.peek().target >= limit) {
            asks.poll();
        }
        double share = (found ? SHORTENING : SEARCHING) * Math.max(1.0, barren / PATIENCE);
        return asks.isEmpty() || !idle && (others < FROM || spent * share >= others) ? null : asks.poll();
    }

    boolean first(Desk desk, WindowPlan plan, PlanDraft draft, PlanMap map, long others) {
        List<Object> path = PlanDeadEnds.whole(draft.path);
        Boolean known = known(path, draft.ticks);
        if (known != null || !affords(others)) {
            return Boolean.TRUE.equals(known);
        }
        long workBefore = desk.work();
        long began = System.nanoTime();
        boolean refused = desk.answer(new PlanCandidate(plan, draft, map), path);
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

    private synchronized void tell(boolean isOpen, boolean isLanded) {
        answered++;
        open += isOpen ? 1 : 0;
        barren = isOpen ? 0 : barren + 1;
        firstOpen = firstOpen == 0 && isOpen ? answered : firstOpen;
        landed += isLanded ? 1 : 0;
    }

    @Override
    public synchronized String toString() {
        return String.format(Locale.ROOT, "corners: %d asked, %d open (first %d), %d landed, %d waiting, %.2f s, %.2fM work, %d first", answered, open, firstOpen, landed, asks.size(), 1.0e-9 * nanos.get(), 1.0e-6 * works.get(), asFirst.get());
    }
}

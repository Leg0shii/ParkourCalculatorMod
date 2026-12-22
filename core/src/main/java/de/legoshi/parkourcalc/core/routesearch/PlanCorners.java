package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class PlanCorners {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.corners"));

    private static final double POSSIBLE = 1.0e-3;
    private static final int LANDINGS = Integer.getInteger("pkc.route.cornerRounds", 40);
    private static final double SEARCHING = Double.parseDouble(System.getProperty("pkc.route.cornerShare", "1.0"));
    private static final double SHORTENING = Double.parseDouble(System.getProperty("pkc.route.cornerLater", "4.0"));
    private static final int FROM = Integer.getInteger("pkc.route.cornerFrom", 0);
    private static final long WORK_PER_ROUND = 15L;
    private static final double PATIENCE = Double.parseDouble(System.getProperty("pkc.route.cornerPatience", "15"));

    interface Lander {
        boolean lands(int[] keys, float[] yaws);
    }

    static final class Ask {
        final PlanCorners by;
        final PlanCandidate plan;
        final PlanSearch.Root root;
        final int target;
        private final long order;

        private Ask(PlanCorners by, PlanCandidate plan, PlanSearch.Root root, int target, long order) {
            this.by = by;
            this.plan = plan;
            this.root = root;
            this.target = target;
            this.order = order;
        }
    }

    final class Desk {
        private final Lander lander;
        private final PlanWholeSolver solver;
        private final PlanWholeGround ground;
        private PlanSearch.Root held;
        private PlanWholeSolver after;
        private long worked;

        Desk(Lander lander, BooleanSupplier spent) {
            this.lander = lander;
            solver = new PlanWholeSolver(scene, target, origin, lander::lands);
            ground = new PlanWholeGround(scene, origin, target, lander::lands, spent);
        }

        long work() {
            return worked + work(solver) + (after == null ? 0L : work(after));
        }

        private long work(PlanWholeSolver of) {
            return WORK_PER_ROUND * of.chain.rounds + of.sims();
        }

        private PlanWholeSolver from(PlanSearch.Root root) {
            if (held != root) {
                worked += after == null ? 0L : work(after);
                after = new PlanWholeSolver(scene, target, root.start, lander::lands);
                held = root;
            }
            return after;
        }

        void answer(Ask ask) {
            if (ask.plan.held != null) {
                PlanWholeSolver whole = from(ask.root);
                boolean open = whole.begin(Collections.singletonList(ask.plan)) && whole.relax(POSSIBLE) < POSSIBLE;
                ask.by.tell(open, open && whole.land(LANDINGS));
                return;
            }
            List<PlanCandidate> way = Collections.singletonList(ask.plan);
            boolean open = solver.begin(way) && solver.relax(POSSIBLE) < POSSIBLE;
            double[] headings = open ? solver.all() : null;
            boolean landed = open && (solver.land(LANDINGS) || ground.land(ask.plan, headings));
            ask.by.tell(open, landed);
        }
    }

    private final WindowScene scene;
    private final WindowRows.Target target;
    private final FastPlayer origin;
    private final PriorityQueue<Ask> asks = new PriorityQueue<Ask>(64, Comparator.<Ask>comparingInt(a -> a.target).thenComparingLong(a -> a.order));
    private final Set<List<Object>> seen = new HashSet<List<Object>>();
    private long orders;
    private long spent;
    private int answered;
    private int open;
    private int landed;
    private int barren;
    private int firstOpen;

    PlanCorners(WindowScene scene, WindowRows.Target target, FastPlayer origin) {
        this.scene = scene;
        this.target = target;
        this.origin = origin;
    }

    synchronized void ask(WindowPlan plan, PlanDraft draft, PlanSearch.Root root) {
        if (seen.add(Arrays.<Object>asList(root, PlanDeadEnds.whole(draft.path)))) {
            asks.add(new Ask(this, new PlanCandidate(plan, draft, root.map), root, root.offset + draft.ticks, orders++));
        }
    }

    synchronized Ask next(long others, boolean idle, int limit, boolean found) {
        while (!asks.isEmpty() && asks.peek().target >= limit) {
            asks.poll();
        }
        double share = (found ? SHORTENING : SEARCHING) * Math.max(1.0, barren / PATIENCE);
        return asks.isEmpty() || !idle && (others < FROM || spent * share >= others) ? null : asks.poll();
    }

    synchronized void took(long cost) {
        spent += cost;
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
        return String.format(Locale.ROOT, "corners: %d asked, %d open (first %d), %d landed, %d waiting", answered, open, firstOpen, landed, asks.size());
    }
}

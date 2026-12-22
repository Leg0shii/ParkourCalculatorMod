package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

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
        final PlanCandidate plan;
        final int target;
        private final long order;

        private Ask(PlanCandidate plan, int target, long order) {
            this.plan = plan;
            this.target = target;
            this.order = order;
        }
    }

    final class Desk {
        private final PlanWholeSolver solver;
        private final PlanWholeGround ground;

        Desk(Lander lander, BooleanSupplier spent) {
            solver = new PlanWholeSolver(scene, target, origin, lander::lands);
            ground = new PlanWholeGround(scene, origin, target, lander::lands, spent);
        }

        long work() {
            return WORK_PER_ROUND * solver.chain.rounds + solver.sims();
        }

        void answer(Ask ask) {
            List<PlanCandidate> way = Collections.singletonList(ask.plan);
            boolean open = solver.begin(way) && solver.relax(POSSIBLE) < POSSIBLE;
            double[] headings = open ? solver.all() : null;
            boolean landed = open && (solver.land(LANDINGS) || ground.land(ask.plan, headings));
            tell(open, landed);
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

    synchronized void ask(WindowPlan plan, PlanDraft draft, PlanMap map) {
        if (seen.add(PlanDeadEnds.whole(draft.path))) {
            asks.add(new Ask(new PlanCandidate(plan, draft, map), draft.ticks, orders++));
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

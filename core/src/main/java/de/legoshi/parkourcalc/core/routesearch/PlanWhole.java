package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

public final class PlanWhole {

    private static final double SURE = 1.0e-3;
    private static final double NEARLY = 5.0e-3;
    private static final double ALIKE = 1.0e7;

    private static final int LATER_TOUCH = 5;
    private static final int ANY_TICK = Integer.MAX_VALUE;
    private static final int MOST_ALONE = Integer.getInteger("pkc.whole.mostAlone", 6000);
    private static final int FIRST_STEPS = Integer.getInteger("pkc.whole.firstSteps", 12);
    private static final double WIDE = 1.0e6;

    public static final class Config {
        public int maxTicks = 72;
        public int leastTicks = 1;
        public int mostPlans = 20000;
        public long listWork = 40_000_000L;
        public long laterWork = 2_000_000L;
        public int leastTouches = 1;
        public int mostTouches = 3;
        public double possible = 1.0e-3;
        public boolean lands = true;
        public boolean walls = Boolean.getBoolean("pkc.whole.walls");
        public boolean twoWalls = Boolean.getBoolean("pkc.whole.twoWalls");
        public boolean stopsAtFirst = true;
        public boolean slows = Boolean.getBoolean("pkc.whole.slows");
        public boolean onlyWithLadder = true;
        public boolean rootFirst = PlanWholeTrunks.ROOT_FIRST;
        public int mostPieces = 400000;
        PlanForward mapped;
        public BooleanSupplier cancelled = () -> false;
        public BiConsumer<int[], float[]> onRoute = (keys, yaws) -> { };
    }

    public static final class Result {
        public int ticks = -1;
        public int[] keys;
        public float[] yaws;
        public String note = "";
        public long work;
        public final List<String> notes = new ArrayList<String>();
    }

    public static final class Misses {
        public final List<Double> open = new ArrayList<Double>();
        public final List<String> plans = new ArrayList<String>();
        public int unsettled;
        public int ways;
        public boolean cut;
        public boolean finished;
    }

    private static final class Way {
        final List<PlanCandidate> pieces;
        final double miss;

        Way(List<PlanCandidate> pieces, double miss) {
            this.pieces = pieces;
            this.miss = miss;
        }

        String text() {
            StringBuilder out = new StringBuilder();
            for (PlanCandidate piece : pieces) {
                out.append(" ").append(piece.plan.text());
            }
            return out.toString();
        }
    }

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Config config;
    private final Result result = new Result();
    private final Map<List<PlanCandidate>, Double> doubtful = new HashMap<List<PlanCandidate>, Double>();
    private final Map<List<Integer>, Double> misses = new HashMap<List<Integer>, Double>();
    private List<Way> lastOpen = new ArrayList<Way>();
    private final BooleanSupplier stopped;
    private boolean prepared;
    private String uncovered;
    private int first;
    private int unsettled;
    private volatile int limit = Integer.MAX_VALUE;
    private PriorityQueue<int[]> levels;
    private PlanMap map;
    private PlanWholeTrunks trunks;
    private PlanWholeTails tails;
    private PlanWholeList list;
    private final Map<List<Object>, List<PlanCandidate>> alone = new HashMap<List<Object>, List<PlanCandidate>>();
    private int aloneHeld;
    private final Map<List<Integer>, PlanWholeTrunks> stems = new HashMap<List<Integer>, PlanWholeTrunks>();
    private PlanWholeMap whole;
    private String landedBy;
    private String shape;
    private WindowScene scene;
    private PlanWholeSolver solver;
    private PlanWholeGround ground;
    private long listed;
    private long solved;
    private long relaxes;

    public PlanWhole(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = start.copy();
        this.goal = goal;
        this.config = config;
        this.stopped = () -> config.cancelled.getAsBoolean();
    }

    private String prepare() {
        map = config.mapped == null ? new PlanMap(worldAt(0), origin, goal.region(), false) : config.mapped.map;
        if (origin.onGround && map.start < 0 || !map.hasGoal()) {
            return "not covered";
        }
        if (config.onlyWithLadder && map.ladders.length == 0) {
            return "no ladder";
        }
        PlanForward forward = config.mapped == null ? soonest() : config.mapped;
        first = forward.seekGoal();
        if (first < 0) {
            return "no way in the map";
        }
        whole = new PlanWholeMap(map, forward, stopped);
        scene = new WindowScene(this::worldAt, bounds());
        solver = new PlanWholeSolver(scene, new WindowRows.Target(rect(goal, origin)), origin, this::lands);
        solver.stops = config.walls;
        solver.stopsTwice = config.twoWalls;
        trunks = new PlanWholeTrunks(solver, config.slows ? NEARLY : config.possible, stopped);
        trunks.over(map, scene);
        trunks.rootFirst = config.rootFirst;
        whole.trunks = trunks;
        if (map.kicks()) {
            trunks.faces = new int[map.ladders.length];
            for (int i = 0; i < trunks.faces.length; i++) {
                trunks.faces[i] = whole.face(i);
            }
        }
        tails = config.walls || changes() ? null : new PlanWholeTails(scene, new WindowRows.Target(rect(goal, origin)), origin);
        whole.held = (draft, from) -> {
            WindowPlan plan = PlanCandidate.plan(draft, from, scene);
            return plan == null ? null : new PlanCandidate(plan, draft, from);
        };
        whole.whole = draft -> whole.held.apply(draft, map);
        whole.tails = tails;
        list = new PlanWholeList(whole, config.mostPlans, config.listWork, config.laterWork, stopped);
        ground = new PlanWholeGround(scene, origin, new WindowRows.Target(rect(goal, origin)), this::lands, stopped);
        return null;
    }

    private PlanForward soonest() {
        PlanMap pools = new PlanMap(worldAt(0), origin, goal.region(), true);
        if (pools.kicks()) {
            PlanForward kicked = new PlanForward(pools, config.maxTicks, stopped);
            int soon = kicked.seekGoal();
            int dry = soon < 0 ? soon : new PlanForward(map, soon, stopped).seekGoal();
            if (soon >= 0 && dry < 0) {
                map = pools;
                return kicked;
            }
        }
        return new PlanForward(map, config.maxTicks, stopped);
    }

    public Result run() {
        while (step()) {
            continue;
        }
        return result;
    }

    boolean step() {
        if (levels == null && !opens()) {
            return false;
        }
        int least = Math.max(config.leastTicks, first);
        while (!levels.isEmpty() && !config.cancelled.getAsBoolean()) {
            int[] level = levels.poll();
            if (level[0] > config.maxTicks || level[0] >= limit || list.pieces > config.mostPieces) {
                continue;
            }
            boolean waits = level[2] != ANY_TICK;
            list.earliest = waits && level[3] > 0 ? level[2] + level[3] : 0;
            list.latest = waits ? level[2] + level[3] : ANY_TICK;
            target(level[0], level[1]);
            result.note = String.format(Locale.ROOT, "%d ticks with %d touches, %d ways, %d tests", level[0], level[1], list.pieces, solver.reaches);
            result.work = solver.passes;
            levels.add(new int[]{level[0] + 1, level[1], level[2], level[3]});
            if (waits && level[0] == least && level[2] + level[3] < config.maxTicks) {
                levels.add(new int[]{least, level[1], level[2], level[3] + 1});
            }
            return true;
        }
        list.earliest = 0;
        list.latest = ANY_TICK;
        return false;
    }

    private boolean opens() {
        levels = new PriorityQueue<int[]>(Comparator.<int[]>comparingInt(l -> l[0] + (l[2] == ANY_TICK ? LATER_TOUCH * (l[1] - 1) : l[3])).thenComparingInt(l -> l[3]).thenComparingInt(l -> l[1]));
        String why = prepare();
        if (why != null) {
            result.note = why;
            result.notes.add(why);
            return false;
        }
        int least = Math.max(config.leastTicks, first);
        list.mostTouches = config.mostTouches;
        list.mostTicks = config.maxTicks;
        int opening = map.kicks() ? list.firstTouch(least) : ANY_TICK;
        for (int touches = config.leastTouches; touches <= config.mostTouches; touches++) {
            levels.add(new int[]{least, touches, opening, 0});
        }
        return true;
    }

    public void shorterThan(int ticks) {
        limit = Math.min(limit, ticks);
    }

    public Misses misses(int ticks, BooleanSupplier until) {
        return misses(ticks, false, until);
    }

    Misses landing(int ticks, BooleanSupplier until) {
        return misses(ticks, true, until);
    }

    boolean lands(int ticks, BooleanSupplier until) {
        misses(ticks, true, until);
        return result.ticks > 0 && result.ticks <= ticks;
    }

    boolean covers() {
        return uncovered == null;
    }

    String note() {
        return uncovered == null ? result.note : uncovered;
    }

    boolean inOrder(List<Integer> order, int ticks, BooleanSupplier until) {
        config.cancelled = until;
        if (!prepared) {
            uncovered = prepare();
            prepared = true;
        }
        if (uncovered != null) {
            return false;
        }
        list.upTo(ticks);
        List<Way> open = new ArrayList<Way>();
        int[] tried = new int[2];
        inOrder(new PlanOrders.Guide(order, 0), new ArrayList<PlanCandidate>(), list.start, ticks, new HashSet<List<Object>>(), open, tried);
        open.sort(Comparator.comparingDouble(way -> way.miss));
        repeatsLast(open);
        boolean lands = false;
        for (int i = 0; i < 2 * open.size() && !lands && !config.cancelled.getAsBoolean(); i++) {
            Way way = open.get(i % open.size());
            lands = i < open.size() ? landsFirst(way) : lands(way);
        }
        result.note = String.format(Locale.ROOT, "%d ticks: %d ways, %d open%s", ticks, tried[0], open.size(), lands ? ", lands by " + landedBy : "");
        return lands;
    }

    private void inOrder(PlanOrders.Guide guide, List<PlanCandidate> before, PlanWholePlace from, int ticks, Set<List<Object>> seen, List<Way> open, int[] tried) {
        List<Integer> kinds = new ArrayList<Integer>();
        for (PlanCandidate piece : before) {
            kinds.add(trunks.kind(piece));
        }
        if (!seen.add(Arrays.<Object>asList(kinds, guide.depth, ticks))) {
            return;
        }
        PlanWholeTrunks joint = before.isEmpty() ? null : stems.computeIfAbsent(kinds, k -> trunks.after(before, from.trunks));
        for (PlanCandidate next : alone(guide, from, ticks)) {
            if (config.cancelled.getAsBoolean()) {
                return;
            }
            if (joint != null && joint.refuses(next.path, () -> next)) {
                continue;
            }
            List<PlanCandidate> way = new ArrayList<PlanCandidate>(before);
            way.add(next);
            if (next.grab == null) {
                weigh(way, open, tried);
            } else if (joint == null || joint.fits(next)) {
                inOrder(guide.deeper(next.path.size()), way, list.at(next.grab.ladder, whole.forward.height(next.grab)), ticks - next.ticks, seen, open, tried);
            }
        }
    }

    private List<PlanCandidate> alone(PlanOrders.Guide guide, PlanWholePlace from, int ticks) {
        List<Object> key = Arrays.<Object>asList(System.identityHashCode(from), guide.order, guide.depth, ticks);
        List<PlanCandidate> known = alone.get(key);
        if (known != null) {
            return known;
        }
        PlanWholeTrunks own = from == list.start ? trunks : from.trunks;
        PlanTree tree = whole.known(from.map, own, ticks, guide, config.mostPlans, config.laterWork);
        List<PlanDraft> drafts = new ArrayList<PlanDraft>(tree.plans);
        drafts.addAll(tree.grabs);
        List<PlanCandidate> out = new ArrayList<PlanCandidate>();
        for (PlanDraft draft : drafts) {
            WindowPlan plan = PlanCandidate.plan(draft, from.map, scene);
            PlanCandidate next = plan == null ? null : new PlanCandidate(plan, draft, from.map);
            if (next != null && (own == null || own.fits(next))) {
                out.add(next);
            }
        }
        if (!config.cancelled.getAsBoolean()) {
            aloneHeld += out.size();
            if (aloneHeld > MOST_ALONE) {
                alone.clear();
                aloneHeld = out.size();
            }
            alone.put(key, out);
        }
        return out;
    }

    private Misses misses(int ticks, boolean lands, BooleanSupplier until) {
        config.cancelled = until;
        config.lands = lands;
        config.walls = !lands;
        if (!prepared) {
            uncovered = prepare();
            prepared = true;
        }
        Misses out = new Misses();
        unsettled = 0;
        if (uncovered != null) {
            out.finished = first < 0 && uncovered.equals("no way in the map");
            return out;
        }
        for (int touches = 1; touches <= config.mostTouches && ticks >= first; touches++) {
            out.ways += target(ticks, touches);
            for (Way way : lastOpen) {
                double miss = way.miss < SURE ? way.miss : slowed(way);
                if (miss < SURE) {
                    out.open.add(miss);
                    out.plans.add(way.text());
                }
            }
        }
        out.cut = list.cut || map.kicks();
        out.unsettled = unsettled;
        out.finished = !config.cancelled.getAsBoolean();
        return out;
    }

    private static void repeatsLast(List<Way> open) {
        Map<List<Object>, Integer> seen = new HashMap<List<Object>, Integer>();
        Map<Way, Integer> turn = new IdentityHashMap<Way, Integer>();
        for (Way way : open) {
            turn.put(way, seen.merge(Arrays.<Object>asList(way.text(), Math.round(way.miss * ALIKE)), 1, Integer::sum));
        }
        open.sort(Comparator.comparingInt(turn::get));
    }

    private double nearly(List<PlanCandidate> way) {
        solver.begin(way);
        solver.slows = true;
        try {
            return solver.relax(NEARLY);
        } finally {
            solver.slows = false;
        }
    }

    private boolean stroked(Way way) {
        PlanWholeStrokes strokes = PlanWholeStrokes.inWater(way.pieces);
        if (strokes.none() || !solver.begin(way.pieces) || solver.relax(config.possible) >= config.possible) {
            return false;
        }
        boolean lands = strokes.lands(solver::plays, () -> solver.plays() && solver.land(40), config.cancelled);
        solver.forget();
        return lands;
    }

    private double slowed(Way way) {
        if (config.cancelled.getAsBoolean()) {
            return way.miss;
        }
        solver.begin(way.pieces);
        solver.slows = true;
        try {
            return solver.relax();
        } finally {
            solver.slows = false;
        }
    }

    private int target(int ticks, int touches) {
        long began = System.nanoTime();
        listed = 0L;
        solved = 0L;
        relaxes = 0L;
        list.upTo(ticks);
        List<Way> open = new ArrayList<Way>();
        int[] tried = new int[2];
        if (touches == 1) {
            end(new ArrayList<PlanCandidate>(), list.start, ticks, open, tried);
        }
        int without = tried[0];
        int withoutOpen = open.size();
        join(new ArrayList<PlanCandidate>(), list.start, ticks, touches, open, tried);
        open.sort(Comparator.comparingDouble(w -> w.miss));
        repeatsLast(open);
        lastOpen = open;
        int landed = 0;
        long landing = System.nanoTime();
        for (Way way : open) {
            if (!config.lands || config.cancelled.getAsBoolean() || landed > 0 && config.stopsAtFirst) {
                break;
            }
            boolean lands = lands(way);
            if (lands) {
                landed++;
            }
            result.notes.add(String.format(Locale.ROOT, "   ticks: %d miss %.2e%s worst %.2e (%s) |%s", ticks, way.miss, lands ? " LANDS" : "", solver.worst, landedBy + ", " + (System.nanoTime() - landing) / 1000000L + " ms", way.text()));
            if (!shape.isEmpty()) {
                result.notes.add(shape + "after the exact tries:" + solver.trace() + solver.describe(true));
            }
        }
        result.notes.add(String.format(Locale.ROOT, "%d ticks: %d touches%s | %d ways without a ladder, %d open; %d touches listed; %d ways over a ladder, %d open%s; %d landed | %.2f s: list %.2f, relax %.2f (%d, %.0f us), land %.2f",
                ticks, touches, list.latest == ANY_TICK ? "" : " by " + list.latest, without, withoutOpen, list.pieces, tried[0] - without, open.size() - withoutOpen, list.cut ? ", list cut" : "", landed, 1.0e-9 * (System.nanoTime() - began),
                1.0e-9 * listed, 1.0e-9 * solved, relaxes, 1.0e-3 * solved / Math.max(1L, relaxes), 1.0e-9 * (System.nanoTime() - landing)) + String.format(Locale.ROOT, " | unsettled %d stops %d shut %d of %d nodes %d passes %d rounds %d", unsettled, solver.stopped, solver.shut, solver.reaches, solver.allNodes, solver.passes, solver.chain.rounds));
        return tried[0];
    }

    private boolean landsFirst(Way way) {
        return solver.begin(way.pieces) && solver.relax(config.possible) < config.possible && solver.landFirst(FIRST_STEPS);
    }

    private boolean lands(Way way) {
        if (map.kicks()) {
            solver.inside(way.pieces);
        } else {
            solver.begin(way.pieces);
            solver.relax(config.possible);
        }
        shape = Boolean.getBoolean("pkc.whole.describe") ? solver.describe(false) : "";
        double[] headings = solver.all();
        byte[] eased = solver.eased();
        boolean lands = solver.land(40);
        if (!lands && !map.kicks() && slowed(way) < config.possible) {
            headings = solver.all();
            lands = solver.land(40);
        }
        landedBy = lands ? "whole" : "";
        if (PlanWholeGround.covers(way.pieces) && !lands) {
            boolean also = ground.land(way.pieces.get(0), headings, eased);
            landedBy += also ? ground.by : String.format(Locale.ROOT, "nearest %.1e", way.pieces.get(0).nearest());
            lands |= also;
        }
        if (!lands && solver.landLater(way.pieces, config.slows ? NEARLY : config.possible, 40)) {
            lands = true;
            landedBy = "later";
        }
        if (!lands && PlanWholeStrokes.ON && solver.unplayed() && stroked(way)) {
            lands = true;
            landedBy = "strokes";
        }
        return lands;
    }

    private void join(List<PlanCandidate> before, PlanWholePlace from, int ticks, int touches, List<Way> open, int[] tried) {
        long began = System.nanoTime();
        List<PlanWholePlace.Touch> touched = list.touches(from, ticks, touches);
        listed += System.nanoTime() - began;
        for (PlanWholePlace.Touch touch : touched) {
            for (PlanWholePiece piece : new ArrayList<PlanWholePiece>(from.ways.get(touch))) {
                if (config.cancelled.getAsBoolean()) {
                    return;
                }
                for (List<PlanCandidate> way : ways(before, from, piece)) {
                    if (before.isEmpty() ? !opens(piece, way) : !chains(way)) {
                        continue;
                    }
                    if (touches == 1) {
                        end(way, touch.place, ticks - touch.tick, open, tried);
                    } else {
                        join(way, touch.place, ticks - touch.tick, touches - 1, open, tried);
                    }
                }
            }
        }
    }

    private void end(List<PlanCandidate> before, PlanWholePlace from, int ticks, List<Way> open, int[] tried) {
        long began = System.nanoTime();
        List<PlanWholePiece> ends = list.ends(from, ticks);
        listed += System.nanoTime() - began;
        for (PlanWholePiece piece : ends) {
            for (List<PlanCandidate> way : ways(before, from, piece)) {
                if (!config.cancelled.getAsBoolean()) {
                    weigh(way, open, tried);
                }
            }
        }
    }

    private boolean alone(PlanWholePlace from, PlanWholePiece piece) {
        if (tails != null && from != list.start && !piece.alone) {
            PlanCandidate own = piece.candidate(scene);
            piece.alone = own == null || from.trunks.fits(own);
            if (!piece.alone) {
                piece.bury();
                return false;
            }
        }
        return true;
    }

    private List<List<PlanCandidate>> ways(List<PlanCandidate> before, PlanWholePlace from, PlanWholePiece piece) {
        List<List<PlanCandidate>> out = new ArrayList<List<PlanCandidate>>();
        if (alone(from, piece)) {
            for (PlanCandidate last : piece.candidates(scene)) {
                List<PlanCandidate> way = new ArrayList<PlanCandidate>(before);
                way.add(last);
                out.add(way);
            }
        }
        return out;
    }

    private boolean opens(PlanWholePiece piece, List<PlanCandidate> way) {
        if (piece.candidates(scene).size() > 1) {
            return trunks.fits(way.get(0));
        }
        if (!piece.chains) {
            piece.chains = trunks.fits(way.get(0));
            if (!piece.chains) {
                piece.bury();
            }
        }
        return piece.chains;
    }

    private boolean chains(List<PlanCandidate> way) {
        return relaxed(way) < config.possible;
    }

    private void weigh(List<PlanCandidate> way, List<Way> open, int[] tried) {
        tried[0]++;
        double miss = relaxed(way);
        if (miss < config.possible) {
            open.add(new Way(way, miss));
        }
    }

    private double relaxed(List<PlanCandidate> way) {
        List<Integer> kinds = new ArrayList<Integer>();
        for (PlanCandidate piece : way) {
            kinds.add(trunks.kind(piece));
        }
        Double known = misses.get(kinds);
        known = known == null ? doubtful.get(way) : known;
        if (known != null) {
            return known;
        }
        long began = System.nanoTime();
        relaxes++;
        double miss = solver.begin(way) ? solver.relax(config.possible) : Double.MAX_VALUE;
        if (config.slows && miss >= config.possible && !config.cancelled.getAsBoolean()) {
            miss = Math.min(miss, nearly(way));
        }
        solved += System.nanoTime() - began;
        unsettled += miss >= config.possible && !solver.proven ? 1 : 0;
        if (!config.cancelled.getAsBoolean()) {
            if (miss < config.possible || solver.proven) {
                misses.put(kinds, miss);
            } else {
                doubtful.put(way, miss);
            }
        }
        if (Boolean.getBoolean("pkc.whole.each")) {
            System.out.println("EACH " + way.size() + " " + solver.ticks() + " nodes " + solver.nodes + " us " + (System.nanoTime() - began) / 1000L + " miss " + miss + " " + way.get(way.size() - 1).plan.text());
        }
        return miss;
    }

    private boolean lands(int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        WaveSearch.Goal reach = WaveRoute.reach(goal);
        FastPlayer p = origin.copy();
        for (int t = 0; t < keys.length; t++) {
            p.yaw = yaws[t];
            movement.world(worldAt(t));
            movement.tick(p, keys[t]);
            if (reach.reached(p)) {
                if (result.ticks < 0 || t + 1 < result.ticks) {
                    result.ticks = t + 1;
                    result.keys = Arrays.copyOf(keys, t + 1);
                    result.yaws = Arrays.copyOf(yaws, t + 1);
                    shorterThan(result.ticks);
                    config.onRoute.accept(result.keys, result.yaws);
                }
                return true;
            }
        }
        return false;
    }

    private boolean changes() {
        for (int t = 1; timeline != null && t < timeline.length; t++) {
            if (timeline[t] != timeline[0]) {
                return true;
            }
        }
        return false;
    }

    private FastWorld worldAt(int tick) {
        return timeline == null || timeline.length == 0 ? world : timeline[Math.min(tick, timeline.length - 1)];
    }

    private FastPlayer[] bounds() {
        FastPlayer low = origin.copy();
        FastPlayer high = origin.copy();
        AABB r = PlanArea.closed(goal.region(), origin);
        low.posX = Math.min(low.posX, r.min.x);
        low.posY = Math.min(low.posY, r.min.y);
        low.posZ = Math.min(low.posZ, r.min.z);
        high.posX = Math.max(high.posX, r.max.x);
        high.posY = Math.max(high.posY, r.max.y);
        high.posZ = Math.max(high.posZ, r.max.z);
        return new FastPlayer[]{low, high};
    }

    static double[] rect(RouteGoal goal, FastPlayer origin) {
        AABB r = goal.region();
        return new double[]{finite(r.min.x, origin.posX - WIDE), finite(r.max.x, origin.posX + WIDE), finite(r.min.z, origin.posZ - WIDE), finite(r.max.z, origin.posZ + WIDE)};
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }
}

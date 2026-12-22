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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class PlanWhole {

    private static final int LATER_TOUCH = 5;
    private static final double WIDE = 1.0e6;

    public static final class Config {
        public int maxTicks = 72;
        public int leastTicks = 1;
        public int mostPlans = 20000;
        public long listWork = 40_000_000L;
        public long laterWork = 2_000_000L;
        public int mostTouches = 3;
        public double possible = 1.0e-3;
        public boolean lands = true;
        public boolean stopsAtFirst = true;
        public BooleanSupplier cancelled = () -> false;
    }

    public static final class Result {
        public int ticks = -1;
        public int[] keys;
        public float[] yaws;
        public final List<String> notes = new ArrayList<String>();
    }

    private static final class Way {
        final List<PlanCandidate> pieces;
        final double miss;

        Way(List<PlanCandidate> pieces, double miss) {
            this.pieces = pieces;
            this.miss = miss;
        }
    }

    private static final class Grab {
        final PlanCandidate piece;
        final int tick;
        final List<Object> place;

        Grab(PlanCandidate piece, int tick, List<Object> place) {
            this.piece = piece;
            this.tick = tick;
            this.place = place;
        }
    }

    private static final class Later {
        final List<PlanCandidate> plans = new ArrayList<PlanCandidate>();
        final List<Grab> grabs = new ArrayList<Grab>();
    }

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Config config;
    private final Result result = new Result();
    private final Map<List<Object>, Later> later = new HashMap<List<Object>, Later>();
    private final Map<List<Object>, PlanMap> maps = new HashMap<List<Object>, PlanMap>();
    private final List<Grab> waiting = new ArrayList<Grab>();
    private final List<PlanCandidate> direct = new ArrayList<PlanCandidate>();
    private int listedTo;
    private boolean cut;
    private final Set<List<Object>> known = new HashSet<List<Object>>();
    private final Map<List<PlanCandidate>, Boolean> chained = new HashMap<List<PlanCandidate>, Boolean>();
    private final Map<List<Object>, PlanCandidate> drafts = new HashMap<List<Object>, PlanCandidate>();
    private PlanMap map;
    private PlanWholeMap whole;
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
    }

    public Result run() {
        map = new PlanMap(worldAt(0), origin, goal.region(), false);
        if (origin.onGround && map.start < 0 || !map.hasGoal()) {
            result.notes.add("not covered");
            return result;
        }
        PlanForward forward = new PlanForward(map, config.maxTicks, config.cancelled, 1);
        int first = forward.seekGoal();
        if (first < 0) {
            result.notes.add("no way in the map");
            return result;
        }
        whole = new PlanWholeMap(map, forward, config.cancelled);
        scene = new WindowScene(this::worldAt, bounds());
        listedTo = Math.max(config.leastTicks, first) - 1;
        solver = new PlanWholeSolver(scene, new WindowRows.Target(rect(goal, origin)), origin, this::lands);
        whole.trunks = new PlanWholeTrunks(solver, config.possible);
        whole.whole = draft -> candidate(draft, map);
        ground = new PlanWholeGround(scene, origin, new WindowRows.Target(rect(goal, origin)), this::lands, config.cancelled);
        int least = Math.max(config.leastTicks, first);
        PriorityQueue<int[]> levels = new PriorityQueue<int[]>(Comparator.<int[]>comparingInt(l -> l[0] + LATER_TOUCH * (l[1] - 1)).thenComparingInt(l -> l[1]));
        for (int touches = 1; touches <= config.mostTouches; touches++) {
            levels.add(new int[]{least, touches});
        }
        while (!levels.isEmpty() && !config.cancelled.getAsBoolean()) {
            int[] level = levels.poll();
            if (level[0] > config.maxTicks || result.ticks > 0 && level[0] >= result.ticks) {
                continue;
            }
            target(level[0], level[1]);
            levels.add(new int[]{level[0] + 1, level[1]});
        }
        return result;
    }

    private void list(int ticks) {
        for (; listedTo < ticks; listedTo++) {
            long began = System.nanoTime();
            PlanTree tree = whole.tree(map, listedTo + 1, null, known, config.mostPlans, config.listWork);
            cut |= tree.cut;
            listed += System.nanoTime() - began;
            for (PlanDraft draft : tree.plans) {
                PlanCandidate piece = candidate(draft, map);
                if (piece != null) {
                    direct.add(piece);
                }
            }
            for (PlanDraft draft : tree.grabs) {
                PlanCandidate piece = candidate(draft, map);
                if (piece != null) {
                    Grab grab = grab(piece, map);
                    waiting.add(grab);
                }
            }
        }
    }

    private void target(int ticks, int touches) {
        long began = System.nanoTime();
        listed = 0L;
        solved = 0L;
        relaxes = 0L;
        list(ticks);
        List<Way> open = new ArrayList<Way>();
        int[] tried = new int[2];
        for (PlanCandidate piece : direct) {
            if (touches == 1 && piece.ticks == ticks) {
                weigh(new ArrayList<PlanCandidate>(Arrays.asList(piece)), open, tried);
            }
        }
        int without = tried[0];
        int withoutOpen = open.size();
        for (Grab grab : waiting) {
            if (grab.tick < ticks) {
                join(Arrays.asList(grab.piece), grab, ticks, touches, open, tried);
            }
        }
        open.sort(Comparator.comparingDouble(w -> w.miss));
        int landed = 0;
        long landing = System.nanoTime();
        for (Way way : open) {
            if (!config.lands || config.cancelled.getAsBoolean() || landed > 0 && config.stopsAtFirst) {
                break;
            }
            solver.begin(way.pieces);
            solver.relax();
            String shape = Boolean.getBoolean("pkc.whole.describe") ? solver.describe(false) : "";
            double[] headings = solver.all();
            boolean lands = solver.land(40);
            String by = lands ? "whole" : "";
            if (PlanWholeGround.covers(way.pieces) && !lands) {
                boolean also = ground.land(way.pieces.get(0), headings);
                by += also ? ground.by : String.format(Locale.ROOT, "nearest %.1e", way.pieces.get(0).nearest());
                lands |= also;
            }
            if (lands) {
                landed++;
            }
            StringBuilder text = new StringBuilder();
            for (PlanCandidate piece : way.pieces) {
                text.append(" ").append(piece.plan.text());
            }
            result.notes.add(String.format(Locale.ROOT, "   ticks: %d miss %.2e%s worst %.2e (%s) |%s", ticks, way.miss, lands ? " LANDS" : "", solver.worst, by, text));
            if (!shape.isEmpty()) {
                result.notes.add(shape + "after the exact tries:" + solver.trace() + solver.describe(true));
            }
        }
        result.notes.add(String.format(Locale.ROOT, "%d ticks: %d touches | %d ways without a ladder, %d open; %d touches listed; %d ways over a ladder, %d open%s; %d landed | %.2f s: list %.2f, relax %.2f (%d, %.0f us), land %.2f",
                ticks, touches, without, withoutOpen, waiting.size(), tried[0] - without, open.size() - withoutOpen, cut ? ", list cut" : "", landed, 1.0e-9 * (System.nanoTime() - began),
                1.0e-9 * listed, 1.0e-9 * solved, relaxes, 1.0e-3 * solved / Math.max(1L, relaxes), 1.0e-9 * (System.nanoTime() - landing)) + String.format(Locale.ROOT, " | shut %d of %d nodes %d passes %d rounds %d", solver.shut, solver.reaches, solver.allNodes, solver.passes, solver.chain.rounds));
    }

    private void join(List<PlanCandidate> pieces, Grab grab, int ticks, int touches, List<Way> open, int[] tried) {
        int left = ticks - grab.tick;
        if (left <= 0 || config.cancelled.getAsBoolean()) {
            return;
        }
        Later after = later(grab.place, left);
        if (touches == 1) {
            for (PlanCandidate piece : after.plans) {
                if (!chains(pieces)) {
                    return;
                }
                List<PlanCandidate> way = new ArrayList<PlanCandidate>(pieces);
                way.add(piece);
                weigh(way, open, tried);
            }
            return;
        }
        for (Grab next : after.grabs) {
            Later end = later(next.place, left - next.tick);
            if (touches > 2 ? end.grabs.isEmpty() : end.plans.isEmpty()) {
                continue;
            }
            if (!chains(pieces)) {
                return;
            }
            List<PlanCandidate> way = new ArrayList<PlanCandidate>(pieces);
            way.add(next.piece);
            join(way, next, left, touches - 1, open, tried);
        }
    }

    private boolean chains(List<PlanCandidate> way) {
        Boolean known = chained.get(way);
        if (known == null) {
            known = way.size() == 1 ? whole.trunks.fits(way.get(0)) : relaxed(way) < config.possible;
            chained.put(way, known);
        }
        return known;
    }

    private void weigh(List<PlanCandidate> way, List<Way> open, int[] tried) {
        tried[0]++;
        double miss = relaxed(way);
        if (miss < config.possible) {
            open.add(new Way(way, miss));
        }
    }

    private double relaxed(List<PlanCandidate> way) {
        long began = System.nanoTime();
        relaxes++;
        double miss = solver.begin(way) ? solver.relax(config.possible) : Double.MAX_VALUE;
        solved += System.nanoTime() - began;
        if (Boolean.getBoolean("pkc.whole.each")) {
            System.out.println("EACH " + way.size() + " " + solver.ticks() + " nodes " + solver.nodes + " us " + (System.nanoTime() - began) / 1000L + " miss " + miss + " " + way.get(way.size() - 1).plan.text());
        }
        return miss;
    }

    private Later later(List<Object> place, int left) {
        List<Object> key = new ArrayList<Object>(place);
        key.add(left);
        Later known = later.get(key);
        if (known == null) {
            long began = System.nanoTime();
            known = new Later();
            PlanMap at = maps.computeIfAbsent(place, p -> whole.along((Integer) p.get(0), (Double) p.get(1)));
            PlanTree tree = whole.tree(at, left, null, new HashSet<List<Object>>(), config.mostPlans, config.laterWork);
            for (PlanDraft draft : tree.plans) {
                PlanCandidate piece = candidate(draft, at);
                if (piece != null) {
                    known.plans.add(piece);
                }
            }
            for (PlanDraft draft : tree.grabs) {
                List<Object> same = new ArrayList<Object>(place);
                same.add(PlanDeadEnds.whole(draft.path));
                PlanCandidate piece = drafts.computeIfAbsent(same, k -> candidate(draft, at));
                if (piece != null) {
                    known.grabs.add(grab(piece, at));
                }
            }
            later.put(key, known);
            listed += System.nanoTime() - began;
        }
        return known;
    }

    private static Grab grab(PlanCandidate piece, PlanMap from) {
        return new Grab(piece, piece.ticks, Arrays.<Object>asList(piece.grab.ladder, piece.trail[piece.ticks][2]));
    }

    private PlanCandidate candidate(PlanDraft draft, PlanMap from) {
        WindowPlan plan = PlanCandidate.plan(draft, from, scene);
        return plan == null ? null : new PlanCandidate(plan, draft, from);
    }

    private boolean lands(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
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
                }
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
        AABB r = goal.region();
        low.posX = Math.min(low.posX, finite(r.min.x, low.posX));
        low.posY = Math.min(low.posY, finite(r.min.y, low.posY));
        low.posZ = Math.min(low.posZ, finite(r.min.z, low.posZ));
        high.posX = Math.max(high.posX, finite(r.max.x, high.posX));
        high.posY = Math.max(high.posY, finite(r.max.y, high.posY));
        high.posZ = Math.max(high.posZ, finite(r.max.z, high.posZ));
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

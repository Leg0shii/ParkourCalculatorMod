package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.LandRepair;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;

public final class HopSearch {

    public static final class Config {
        public long nanos = 2_000_000_000L;
        public int maxNodes = 20000;
        public long maxSims = Long.MAX_VALUE;
        public boolean capInside;
        public int maxTicks = 200;
        public int maxTargets = 10;
        public int hopCap = 45;
        public int walkCap = 14;
        public double weight = 1.3;
        public double reach = 4.6;
        public int[] runs = {0, 1, 2, 4, 7, 11};
        public int[] releases = {0, 2, 4, 6, 8};
        public int shots = 3;
        public double afterShare = 2.0;
        public int afterNodes = 400;
        public boolean fallback = true;
        public boolean sideRuns = true;
        public double inset = 0.1;
        public double nearMiss = 0.5;
        public int nearKept = 4;
        public boolean airNodes = true;
        public int[] airHolds = {3, 7};
        public int airDepth = 3;
        public boolean airFromMedium = true;
        public boolean airInherit = true;
        public double speedCells = 3.0;
        public double landMiss = 0.12;
        public int landCalls = 8;
        public long landNanos = 80_000_000L;
        public long lateLandNanos = 400_000_000L;
        public int[] backs = {3, 5, 8, 12};
        public boolean twoYaw = true;
        public boolean reachPrune = true;
        public boolean airAim = true;
        public int familyHits = 2;
        public double reachSlack = 0.1;
        public double airSlack = 0.0;
        public double valueSlack = 0.0;
        public float[] climbSlides = {0f, -45f, 45f};
        public int[] slideHolds = {4, 8, 12, 18, 27};
        public RouteListener listener;
        public boolean sneakCatch = true;
        public boolean plateClimb = true;
        public double[] widenSlack = {6.0, 20.0};
        public int widenKeep = 4000;
        public boolean leadLegs = true;
        public boolean entries = true;
        public double entryOffset = 0.8;
        public int[] entryEarly = {1, 3};
        public int leadHeadings = 8;
        public boolean cacheTargets = true;
        public int cacheCells = 3000;
        public boolean patches = true;
        public boolean freeAim = true;
        public boolean goalWatch = true;
        public long landReplays = 800L;
        public long lateLandReplays = 12000L;
        public boolean longFalls = true;
        public int fallDepth = 26;
        public int fallCap = 100;
        public boolean rescue = true;
        public double airCost = 0.0;
        public boolean sneakDrift = true;
        public boolean catchRepair = true;
        public double catchReach = 0.6;
        public long catchReplays = 4000L;
        public boolean catchHold = true;
        public double catchNear = 0.15;
        public int catchHoldTicks = 8;
        public int catchCalls = 60;
        public int catchPerCell = 3;
        public int trace;
        public int traceFrom;
    }

    public interface RouteListener {
        void route(int[] keys, float[] yaws, long sims);
    }

    public static final class Result {
        public boolean found;
        public int ticks = -1;
        public int[] keys;
        public float[] yaws;
        public long sims;
        public long simsAtFirst;
        public int expanded;
        public int expandedAtFirst;
        public int pushed;
        public int macros;
        public int routes;
        public long nanosTotal;
        public long nanosFirst = -1L;
        public long nanosTargets;
        public long nanosShoot;
        public long nanosQueue;
        public long nanosField;
        public long nanosLand;
        public int landCalls;
        public int landed;
        public int aimed;
        public int aimedOnTarget;
        public int aimedOutOfReach;
        public int reachPruned;
        public long aimedSims;
        public int entries;
        public int entriesOnTarget;
        public int widened;
        public int plateClimbs;
        public int sneakCatches;
        public int patchTargets;
        public int watched;
        public int rescues;
        public long landTicks;
        public int catchCalls;
        public int catches;
        public long catchTicks;
        public double closest = Double.NaN;
        public String closestAt = "";
        public final StringBuilder trace = new StringBuilder();
        public final List<int[]> nearKeys = new ArrayList<int[]>();
        public final List<float[]> nearYaws = new ArrayList<float[]>();
        public final List<Double> nearMiss = new ArrayList<Double>();

        public String profile() {
            return String.format(Locale.ROOT,
                    "sims %d (all %d) expanded %d (all %d) pushed %d macros %d routes %d | ms total %.1f first %.1f targets %.1f shoot %.1f field %.1f queue %.1f land %.1f (%d calls, %d landed) | aimed %d (on target %d, out of reach %d, %d ticks) entries %d (on target %d) reach pruned %d widened %d plate climbs %d sneak catches %d patches %d watched %d rescues %d land ticks %d catches %d of %d (%d ticks)",
                    simsAtFirst > 0 ? simsAtFirst : sims, sims, expandedAtFirst > 0 ? expandedAtFirst : expanded, expanded, pushed, macros, routes,
                    nanosTotal / 1e6, nanosFirst / 1e6,
                    nanosTargets / 1e6, nanosShoot / 1e6, nanosField / 1e6, nanosQueue / 1e6, nanosLand / 1e6, landCalls, landed,
                    aimed, aimedOnTarget, aimedOutOfReach, aimedSims, entries, entriesOnTarget, reachPruned, widened, plateClimbs, sneakCatches, patchTargets, watched, rescues, landTicks, catches, catchCalls, catchTicks)
                    + String.format(Locale.ROOT, " closest %.1f at %s", closest, closestAt) + trace;
        }
    }

    private static final class Node {
        FastPlayer state;
        int ticks;
        Node parent;
        int[] keys;
        float[] yaws;
        double h;
        double f;
        int airDepth;
        boolean caught;
    }

    private static final class Target {
        double x;
        double z;
        double y;
        double halfX;
        double halfZ;
        double cx;
        double cz;
        double value;
        boolean goal;
        boolean medium;
        double[] patch;
        boolean free;
    }

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int CONTACT_MEDIUM = Movement189.MEDIUM_LADDER | Movement189.MEDIUM_WATER | Movement189.MEDIUM_LAVA;
    private static final int CLIMB_OR_SWIM = BlockKind.LADDER | BlockKind.WATER;
    private static final double EDGE = 1.0e-6;
    private static final double AIR_PUSH = 0.026 * 0.98;
    private static final double DRAG = 0.91;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final DistanceField field;
    private final Config config;
    private final Movement189 movement;
    private final AABB region;
    private final Result result = new Result();
    private final Map<Long, Double> cellValues = new HashMap<Long, Double>();
    private final Map<Long, Integer> seen = new HashMap<Long, Integer>();
    private final PriorityQueue<Node> open = new PriorityQueue<Node>(256, new Comparator<Node>() {
        @Override
        public int compare(Node a, Node b) {
            return Double.compare(a.f, b.f);
        }
    });
    private final int[] keyBuffer;
    private final float[] yawBuffer;
    private final FastPlayer scratch = new FastPlayer();
    private Node best;
    private final List<Node> closed = new ArrayList<Node>();
    private double slackNow;
    private int[] told;
    private int bestTicks = Integer.MAX_VALUE;
    private int[] bestKeys;
    private float[] bestYaws;
    private int lastLength;
    private boolean lastGoal;
    private int lastEdge;
    private volatile boolean cancelled;
    private boolean landedRoute;
    private boolean stopInAir;
    private int airParent;
    private int prefixLength;
    private double watchY = Double.NaN;
    private double crossX;
    private double crossZ;
    private int crossTick = -1;
    private boolean targetHit;
    private int lastTargets;
    private int legSplit = -1;
    private int legLead;
    private float legYaw0;
    private float legYaw1;
    private float legYaw2;
    private int measureAt = -1;
    private int jumpN = -1;
    private double jumpX;
    private double jumpY;
    private double jumpZ;
    private double jumpVX;
    private double jumpVY;
    private double jumpVZ;
    private final double[] arm = new double[4];
    private double aimTotal;
    private int familyHitCount;
    private double aimFx;
    private double aimFz;
    private final double[] pushes = new double[96];
    private String lastTargetNote = "";
    private final Map<FastWorld, Map<Long, double[]>> patchCache = new java.util.IdentityHashMap<FastWorld, Map<Long, double[]>>();
    private static final double[] NO_PATCH = new double[0];
    private final double goalY;
    private final boolean goalBox;
    private double goalMiss = Double.POSITIVE_INFINITY;
    private int goalTick = -1;
    private boolean deepFall;
    private final Map<FastWorld, Map<Long, List<Spot>[]>> spotCache = new java.util.IdentityHashMap<FastWorld, Map<Long, List<Spot>[]>>();
    private final FastPlayer holdScratch = new FastPlayer();
    private final Movement189 holdMovement;
    private double catchBest = Double.POSITIVE_INFINITY;
    private int[] catchKeys = new int[0];
    private float[] catchYaws = new float[0];
    private final Map<Long, Integer> catchTries = new HashMap<Long, Integer>();
    private final java.util.Set<Long> nearTried = new java.util.HashSet<Long>();

    public HopSearch(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, DistanceField field, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = start.copy();
        this.goal = goal;
        this.field = field;
        this.config = config;
        this.movement = Movement189.on(world);
        this.holdMovement = Movement189.on(world);
        this.region = goal.region();
        this.goalY = region.min.y;
        this.goalBox = finite(region.min.x) && finite(region.max.x) && finite(region.min.z) && finite(region.max.z) && finite(region.min.y);
        this.keyBuffer = new int[3 * config.hopCap + config.walkCap + 96];
        this.yawBuffer = new float[keyBuffer.length];
    }

    public void cancel() {
        cancelled = true;
    }

    private long capEnd = Long.MAX_VALUE;

    private boolean capped() {
        return config.capInside && (cancelled || result.sims >= config.maxSims || System.nanoTime() > capEnd);
    }

    public Result run() {
        long t0 = System.nanoTime();
        long end = t0 + config.nanos;
        capEnd = end;
        Node root = new Node();
        root.state = origin.copy();
        root.keys = new int[0];
        root.yaws = new float[0];
        root.h = heuristic(root.state);
        if (Double.isNaN(root.h) || Double.isInfinite(root.h)) root.h = rescueValue(root.state);
        root.f = config.weight * root.h;
        open.add(root);
        int stopAt = Integer.MAX_VALUE;
        int widened = 0;
        while (!cancelled && result.expanded < config.maxNodes && result.expanded < stopAt && result.sims < config.maxSims) {
            if (System.nanoTime() > end) break;
            if (open.isEmpty()) {
                if (bestKeys != null || widened >= config.widenSlack.length || closed.isEmpty()) break;
                slackNow = config.widenSlack[widened];
                widened++;
                result.widened = widened;
                for (Node c : closed) open.add(c);
                closed.clear();
                continue;
            }
            long q0 = System.nanoTime();
            Node n = open.poll();
            result.nanosQueue += System.nanoTime() - q0;
            if (n.ticks + minRemaining(n.h) >= bestTicks) continue;
            result.expanded++;
            if (bestKeys == null && closed.size() < config.widenKeep) closed.add(n);
            boolean had = bestKeys != null;
            int before = result.pushed;
            long simsBefore = result.sims;
            expand(n);
            if (config.rescue && result.pushed == before && bestKeys == null && (n == root || open.isEmpty())) {
                rescue(n);
            }
            if (result.expanded <= config.trace && result.expanded >= config.traceFrom) {
                result.trace.append(String.format(Locale.ROOT, "%n  #%d t%d h %.1f f %.1f at %.3f %.3f %.3f v %.2f %.2f %.2f g%s m%d targets %d pushed %d sims %d %s",
                        result.expanded, n.ticks, n.h, n.f, n.state.posX, n.state.posY, n.state.posZ, n.state.motionX, n.state.motionY,
                        n.state.motionZ, n.state.onGround ? "1" : "0", n.state.medium, lastTargets, result.pushed - before,
                        result.sims - simsBefore, lastTargetNote));
            }
            if (bestKeys != null && bestKeys != told && config.listener != null) {
                told = bestKeys;
                config.listener.route(bestKeys.clone(), bestYaws.clone(), result.sims);
            }
            if (!had && bestKeys != null) {
                result.nanosFirst = System.nanoTime() - t0;
                result.simsAtFirst = result.sims;
                result.expandedAtFirst = result.expanded;
                stopAt = (int) (result.expanded * (1.0 + config.afterShare)) + config.afterNodes;
            }
        }
        for (int i = 0; i < result.nearMiss.size() && bestKeys == null && !cancelled && !capped(); i++) {
            long before = config.landNanos;
            long beforeReplays = config.landReplays;
            config.landNanos = config.lateLandNanos;
            config.landReplays = config.lateLandReplays;
            land(result.nearKeys.get(i), result.nearYaws.get(i));
            config.landNanos = before;
            config.landReplays = beforeReplays;
            if (bestKeys != null) {
                result.nanosFirst = System.nanoTime() - t0;
                result.simsAtFirst = result.sims;
                result.expandedAtFirst = result.expanded;
            }
        }
        if (bestKeys != null && bestKeys != told && config.listener != null && !cancelled) {
            told = bestKeys;
            config.listener.route(bestKeys.clone(), bestYaws.clone(), result.sims);
        }
        if (bestKeys != null) {
            result.found = true;
            result.keys = bestKeys;
            result.yaws = bestYaws;
            result.ticks = bestKeys.length;
        }
        result.nanosTotal = System.nanoTime() - t0;
        return result;
    }

    private int minRemaining(double h) {
        return (int) Math.floor(h * 0.5);
    }

    private FastWorld worldAt(int tick) {
        if (timeline == null) return world;
        return timeline[Math.min(tick, timeline.length - 1)];
    }

    private boolean contact(FastPlayer p) {
        return p.onGround | special(p);
    }

    private boolean special(FastPlayer p) {
        int kind = movement.world().at(floor(p.posX), floor(p.posY), floor(p.posZ)).flags & CLIMB_OR_SWIM;
        return p.inWater | (p.medium & CONTACT_MEDIUM | kind) != 0;
    }

    private static int floor(double v) {
        int whole = (int) v;
        return whole + (int) (Double.doubleToRawLongBits(v - whole + 0.0) >> 63);
    }

    private boolean reached(FastPlayer p) {
        if (goal.needsGround()) {
            if (!p.onGround || p.posX < region.min.x - EDGE || p.posX > region.max.x + EDGE || p.posZ < region.min.z - EDGE
                    || p.posZ > region.max.z + EDGE) {
                return false;
            }
        }
        return goal.reached(probe(p));
    }

    private static RouteProbe probe(FastPlayer p) {
        return new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ),
                p.onGround, p.sprinting, p.sneaking, p.collidedHorizontally, medium(p.medium), p.yaw);
    }

    private static Medium medium(int flags) {
        if (flags == 0) return Medium.NONE;
        return Medium.fromFlags((flags & Movement189.MEDIUM_WEB) != 0, (flags & Movement189.MEDIUM_WATER) != 0,
                (flags & Movement189.MEDIUM_LAVA) != 0, (flags & Movement189.MEDIUM_LADDER) != 0,
                (flags & Movement189.MEDIUM_SOUL_SAND) != 0);
    }

    private double heuristic(FastPlayer p) {
        long t0 = System.nanoTime();
        double v = field.distance(probe(p));
        result.nanosField += System.nanoTime() - t0;
        return v;
    }

    private double cellValue(int x, int y, int z, double px, double py, double pz, boolean ground) {
        long key = (((long) x & 0x1FFFFFL) << 42) | (((long) y & 0x1FFFFFL) << 21) | ((long) z & 0x1FFFFFL);
        Double cached = cellValues.get(key);
        if (cached != null) return cached;
        long t0 = System.nanoTime();
        double v = field.distance(new RouteProbe(new Vec3dCore(px, py, pz), new Vec3dCore(0, 0, 0), ground, false, false, false,
                Medium.NONE, 0f));
        result.nanosField += System.nanoTime() - t0;
        cellValues.put(key, v);
        return v;
    }

    private double rescueValue(FastPlayer p) {
        FastWorld w = worldAt(0);
        int px = floor(p.posX);
        int py = floor(p.posY + 1.0e-9);
        int pz = floor(p.posZ);
        double best = Double.POSITIVE_INFINITY;
        for (int y = py - 10; y <= py + 1; y++) {
            for (int x = px - 6; x <= px + 6; x++) {
                for (int z = pz - 6; z <= pz + 6; z++) {
                    BlockKind k = w.at(x, y, z);
                    boolean medium = k.has(BlockKind.LADDER) || k.has(BlockKind.WATER);
                    if (k.boxCount == 0 && !medium) continue;
                    double v;
                    if (medium) {
                        v = cellValue(x, y, z, x + 0.5, y + 0.2, z + 0.5, false);
                    } else {
                        double top = 0.0;
                        for (int i = 0; i < k.boxCount; i++) top = Math.max(top, k.boxes[i * 6 + 4]);
                        top += y;
                        if (!headroom(w, x, y, z, top)) continue;
                        v = cellValue(x, y, z, x + 0.5, top, z + 0.5, true);
                    }
                    if (!Double.isNaN(v) && v < best) best = v;
                }
            }
        }
        return Double.isInfinite(best) ? 100.0 : best + 8.0;
    }

    private static final class Spot {
        int x;
        int y;
        int z;
        double top;
        double value;
        boolean medium;
        double[] patch;
    }

    private List<Spot> cachedSpots(FastWorld w, int px, int py, int pz, int topY, int r) {
        Map<Long, List<Spot>[]> cache = spotCache.get(w);
        if (cache == null) {
            cache = new HashMap<Long, List<Spot>[]>();
            spotCache.put(w, cache);
        }
        long key = (((long) px & 0x1FFFFFL) << 42) | (((long) py & 0x1FFFFFL) << 21) | ((long) pz & 0x1FFFFFL);
        List<Spot>[] slots = cache.get(key);
        if (slots == null) {
            if (cache.size() >= config.cacheCells) cache.clear();
            @SuppressWarnings("unchecked")
            List<Spot>[] made = new List[8];
            slots = made;
            cache.put(key, slots);
        }
        int slot = Math.max(0, topY - py);
        if (slots[slot] == null) slots[slot] = spots(w, px, pz, py - 10, topY, r);
        return slots[slot];
    }

    private List<Spot> spots(FastWorld w, int px, int pz, int yLow, int yHigh, int r) {
        List<Spot> out = new ArrayList<Spot>();
        for (int y = yLow; y <= yHigh; y++) {
            for (int x = px - r; x <= px + r; x++) {
                for (int z = pz - r; z <= pz + r; z++) {
                    BlockKind k = w.at(x, y, z);
                    if ((k.boxCount | k.flags & CLIMB_OR_SWIM) != 0) {
                        addSpot(out, w, k, x, y, z);
                    }
                }
            }
        }
        return out;
    }

    private void addSpot(List<Spot> out, FastWorld w, BlockKind k, int x, int y, int z) {
        boolean medium = (k.flags & CLIMB_OR_SWIM) != 0;
        double top;
        double[] patch = null;
        double v;
        if (medium) {
            top = y;
            if (config.freeAim && k.boxCount > 0) {
                patch = patch(w, x, y, z, y + 0.05, false);
                if (patch == NO_PATCH) patch = null;
            }
            v = cellValue(x, y, z, x + 0.5, y + 0.2, z + 0.5, false);
            if (!finite(v)) {
                v = valueAbove(w, x, y, z);
            }
        } else {
            top = 0.0;
            for (int i = 0; i < k.boxCount; i++) top = Math.max(top, k.boxes[i * 6 + 4]);
            top += y;
            double px = x + 0.5;
            double pz = z + 0.5;
            if (!headroom(w, x, y, z, top)) {
                if (!config.patches) {
                    return;
                }
                patch = patch(w, x, y, z, top, true);
                if (patch == NO_PATCH) {
                    return;
                }
                px = patch[0];
                pz = patch[1];
            }
            v = cellValue(x, y, z, px, top, pz, true);
        }
        if (!finite(v)) {
            return;
        }
        Spot spot = new Spot();
        spot.x = x;
        spot.y = y;
        spot.z = z;
        spot.top = top;
        spot.value = v;
        spot.medium = medium;
        spot.patch = patch;
        out.add(spot);
    }

    private double valueAbove(FastWorld w, int x, int y, int z) {
        for (int up = 1; up <= 8; up++) {
            if ((w.at(x, y + up, z).flags & CLIMB_OR_SWIM) == 0) {
                break;
            }
            double v = cellValue(x, y + up, z, x + 0.5, y + up + 0.2, z + 0.5, false);
            if (finite(v)) {
                return v + up;
            }
        }
        return Double.NaN;
    }

    private void pick(List<Target> out, List<Spot> spots, Node n, double riseLimit, double slack) {
        FastPlayer p = n.state;
        double limit = n.h - 0.01 + slack;
        for (int i = 0; i < spots.size(); i++) {
            Spot spot = spots.get(i);
            if (spot.value >= limit) continue;
            double rise = spot.top - p.posY;
            if (rise > riseLimit) continue;
            double dx = gap(p.posX, spot.x, spot.x + 1.0);
            double dz = gap(p.posZ, spot.z, spot.z + 1.0);
            double d = Math.sqrt(dx * dx + dz * dz);
            double allowed = config.reach + (rise < 0 ? Math.min(3.0, -rise * 0.45) : -rise * 0.9);
            if (d > allowed) continue;
            Target t = new Target();
            t.x = spot.x + 0.5;
            t.z = spot.z + 0.5;
            t.y = spot.top;
            t.halfX = 0.5;
            t.halfZ = 0.5;
            if (spot.patch != null && !spot.medium) {
                t.x = spot.patch[0];
                t.z = spot.patch[1];
                t.halfX = spot.patch[2];
                t.halfZ = spot.patch[3];
                result.patchTargets++;
            }
            if (spot.medium) t.patch = spot.patch;
            t.value = spot.value;
            t.medium = spot.medium;
            out.add(t);
        }
    }

    private List<Target> targets(Node n) {
        FastPlayer p = n.state;
        FastWorld w = worldAt(n.ticks);
        List<Target> out = new ArrayList<Target>();
        deepFall = false;
        boolean flying = (!p.onGround || p.motionY > 0.1) && !special(p);
        double riseLimit = 1.26 + 0.6 * p.jumpBoost;
        if (flying) {
            double up = 0.0;
            double vy = p.motionY;
            while (vy > 0.0) {
                up += vy;
                vy = (vy - 0.08) * 0.98;
            }
            riseLimit = up;
        }
        double slack = (flying ? config.airSlack : config.valueSlack) + slackNow;
        int px = floor(p.posX);
        int py = floor(p.posY + 1.0e-9);
        int pz = floor(p.posZ);
        int r = (int) Math.ceil(config.reach + 3.0);
        int topY = py + 1 + (flying ? (int) Math.ceil(Math.max(0.0, riseLimit)) : 0);
        List<Spot> near = config.cacheTargets && topY - py < 8 ? cachedSpots(w, px, py, pz, topY, r) : spots(w, px, pz, py - 10, topY, r);
        pick(out, near, n, riseLimit, slack);
        if (out.isEmpty() && flying && config.longFalls && n.parent == null) {
            deepFall = true;
            pick(out, spots(w, px, pz, py - config.fallDepth, py - 11, r), n, riseLimit, slack);
        }
        out = nearest(out);
        if (finite(region.min.x) && finite(region.max.x) && finite(region.min.z) && finite(region.max.z)) {
            double gx = (region.min.x + region.max.x) * 0.5;
            double gz = (region.min.z + region.max.z) * 0.5;
            double dx = gap(p.posX, region.min.x, region.max.x);
            double dz = gap(p.posZ, region.min.z, region.max.z);
            double gy = finite(region.min.y) ? region.min.y : p.posY;
            double rise = gy - p.posY;
            if (Math.sqrt(dx * dx + dz * dz) <= config.reach + 1.0 + Math.max(0.0, Math.min(3.0, -rise * 0.45)) && rise <= 1.26) {
                Target t = new Target();
                t.x = gx;
                t.z = gz;
                t.y = gy;
                t.halfX = (region.max.x - region.min.x) * 0.5;
                t.halfZ = (region.max.z - region.min.z) * 0.5;
                t.value = -1.0;
                t.goal = true;
                out.add(0, t);
            }
        }
        return out;
    }

    private List<Target> nearest(List<Target> all) {
        List<Target> out = new ArrayList<Target>(config.maxTargets + 2);
        for (int i = 0; i < all.size(); i++) {
            Target t = all.get(i);
            int at = out.size();
            while (at > 0 && Double.compare(out.get(at - 1).value, t.value) > 0) {
                at--;
            }
            if (at >= config.maxTargets) {
                continue;
            }
            out.add(at, t);
            if (out.size() > config.maxTargets) {
                out.remove(out.size() - 1);
            }
        }
        return out;
    }

    private List<Target> aimed(List<Target> list, FastPlayer s) {
        List<Target> out = new ArrayList<Target>(list.size() + 1);
        for (Target t : list) {
            t.cx = t.x;
            t.cz = t.z;
            double insetX = Math.min(config.inset, t.halfX * 0.5);
            double insetZ = Math.min(config.inset, t.halfZ * 0.5);
            double nx = Math.max(t.cx - t.halfX + insetX, Math.min(t.cx + t.halfX - insetX, s.posX));
            double nz = Math.max(t.cz - t.halfZ + insetZ, Math.min(t.cz + t.halfZ - insetZ, s.posZ));
            boolean far = Math.abs(nx - t.cx) + Math.abs(nz - t.cz) > 0.2;
            if (!far) {
                out.add(t);
                continue;
            }
            Target near = new Target();
            near.x = nx;
            near.z = nz;
            near.y = t.y;
            near.halfX = t.halfX;
            near.halfZ = t.halfZ;
            near.cx = t.cx;
            near.cz = t.cz;
            near.value = t.value;
            near.goal = t.goal;
            near.medium = t.medium;
            out.add(near);
            if (t.goal || t.medium) out.add(t);
        }
        for (Target t : list) {
            if (t.patch == null) continue;
            double[] f = t.patch;
            Target free = new Target();
            double insetX = Math.min(config.inset, f[2] * 0.5);
            double insetZ = Math.min(config.inset, f[3] * 0.5);
            free.x = Math.max(f[0] - f[2] + insetX, Math.min(f[0] + f[2] - insetX, s.posX));
            free.z = Math.max(f[1] - f[3] + insetZ, Math.min(f[1] + f[3] - insetZ, s.posZ));
            free.y = t.y;
            free.halfX = f[2];
            free.halfZ = f[3];
            free.cx = f[0];
            free.cz = f[1];
            free.value = t.value;
            free.medium = true;
            free.free = true;
            out.add(free);
        }
        return out;
    }

    private double[] patch(FastWorld w, int bx, int by, int bz, double feetY, boolean support) {
        Map<Long, double[]> cache = patchCache.get(w);
        if (cache == null) {
            cache = new HashMap<Long, double[]>();
            patchCache.put(w, cache);
        }
        long key = (((long) bx & 0x1FFFFFL) << 42) | (((long) by & 0x1FFFFFL) << 21) | ((long) bz & 0x1FFFFFL);
        double[] cached = cache.get(key);
        if (cached != null) return cached;
        BlockKind k = w.at(bx, by, bz);
        if (support && (covers(w.at(bx, by + 1, bz)) || covers(w.at(bx, by + 2, bz)))) {
            cache.put(key, NO_PATCH);
            return NO_PATCH;
        }
        double lo = support ? -0.25 : 0.03125;
        double hi = support ? 1.25 : 0.96875;
        double step = 0.0625;
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        for (double ox = lo; ox <= hi + 1.0e-9; ox += step) {
            for (double oz = lo; oz <= hi + 1.0e-9; oz += step) {
                double px = bx + ox;
                double pz = bz + oz;
                if (support && !supported(k, bx, by, bz, feetY, px, pz)) continue;
                if (!bodyFree(w, px, feetY, pz)) continue;
                if (px < minX) minX = px;
                if (px > maxX) maxX = px;
                if (pz < minZ) minZ = pz;
                if (pz > maxZ) maxZ = pz;
            }
        }
        double[] out = NO_PATCH;
        if (minX <= maxX) {
            out = new double[]{(minX + maxX) * 0.5, (minZ + maxZ) * 0.5, (maxX - minX) * 0.5 + step * 0.25, (maxZ - minZ) * 0.5 + step * 0.25};
        }
        cache.put(key, out);
        return out;
    }

    private static boolean covers(BlockKind k) {
        for (int i = 0; i < k.boxCount; i++) {
            if (k.boxes[i * 6] <= 0.2 && k.boxes[i * 6 + 3] >= 0.8 && k.boxes[i * 6 + 2] <= 0.2 && k.boxes[i * 6 + 5] >= 0.8) return true;
        }
        return false;
    }

    private static boolean supported(BlockKind k, int bx, int by, int bz, double top, double px, double pz) {
        for (int i = 0; i < k.boxCount; i++) {
            if (Math.abs(by + k.boxes[i * 6 + 4] - top) > 1.0e-9) continue;
            if (bx + k.boxes[i * 6] < px + 0.3 - 1.0e-7 && bx + k.boxes[i * 6 + 3] > px - 0.3 + 1.0e-7
                    && bz + k.boxes[i * 6 + 2] < pz + 0.3 - 1.0e-7 && bz + k.boxes[i * 6 + 5] > pz - 0.3 + 1.0e-7) {
                return true;
            }
        }
        return false;
    }

    private static boolean bodyFree(FastWorld w, double px, double feetY, double pz) {
        int x0 = floor(px - 0.3);
        int x1 = floor(px + 0.3);
        int z0 = floor(pz - 0.3);
        int z1 = floor(pz + 0.3);
        int y0 = floor(feetY) - 1;
        int y1 = floor(feetY + 1.8);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockKind k = w.at(x, y, z);
                    for (int i = 0; i < k.boxCount; i++) {
                        if (x + k.boxes[i * 6] < px + 0.3 - 1.0e-7 && x + k.boxes[i * 6 + 3] > px - 0.3 + 1.0e-7
                                && z + k.boxes[i * 6 + 2] < pz + 0.3 - 1.0e-7 && z + k.boxes[i * 6 + 5] > pz - 0.3 + 1.0e-7
                                && y + k.boxes[i * 6 + 1] < feetY + 1.8 - 1.0e-7 && y + k.boxes[i * 6 + 4] > feetY + 1.0e-7) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private static boolean finite(double v) {
        return v - v == 0.0;
    }

    private static boolean headroom(FastWorld w, int x, int y, int z, double top) {
        int from = floor(top + 1.0e-9);
        int to = floor(top + 1.79);
        for (int yy = from; yy <= to; yy++) {
            if (yy == y) continue;
            BlockKind k = w.at(x, yy, z);
            if (k.boxCount > 0 && !k.has(BlockKind.LADDER)) return false;
        }
        return true;
    }

    private static double gap(double v, double lo, double hi) {
        if (v < lo) return lo - v;
        if (v > hi) return v - hi;
        return 0.0;
    }

    private static float yawToward(double dx, double dz) {
        return (float) Angles.deg(Math.atan2(-dx, dz));
    }

    private static double wrap(double deg) {
        double v = deg % 360.0;
        if (v > 180.0) v -= 360.0;
        if (v < -180.0) v += 360.0;
        return v;
    }

    private void simulate(Node n, float yaw, int groundKeys, int runTicks, boolean jump, int airKeys, int airHold, int minTicks,
                          int cap, double floorY) {
        simulate(n.state, n.ticks, yaw, yaw, groundKeys, runTicks, jump, airKeys, airHold, minTicks, cap, floorY);
    }

    private void simulate(FastPlayer source, int startTick, float runYaw, float yaw, int groundKeys, int runTicks, boolean jump, int airKeys,
                          int airHold, int minTicks, int cap, double floorY) {
        long t0 = System.nanoTime();
        FastPlayer p = scratch;
        if (source != null) {
            p.copyFrom(source);
        }
        boolean left = !p.onGround && !special(p);
        int from = prefixLength;
        jumpN = -1;
        if (!jump && left) {
            markJump(p, from);
        }
        prefixLength = 0;
        lastGoal = false;
        lastEdge = -1;
        goalMiss = Double.POSITIVE_INFINITY;
        goalTick = -1;
        result.macros++;
        if (legSplit < 0) {
            legSplit = 0;
            legLead = 0;
            legYaw2 = yaw;
        }
        int touchLeft = jump || minTicks <= 0 ? 0 : minTicks - 1;
        int touch = left ? touchLeft : jump ? Integer.MAX_VALUE : minTicks > 0 ? minTicks - 1 : config.walkCap - 1;
        int last = stopInAir ? Math.min(cap, Math.max(1, minTicks)) : cap;
        crossTick = -1;
        int n = fly(p, startTick, from, runYaw, yaw, groundKeys, jump ? runTicks : Integer.MAX_VALUE, airKeys, airHold, left, touch,
                touchLeft, last, floorY);
        result.sims += n - from;
        if (crossTick < 0) {
            crossX = p.posX;
            crossZ = p.posZ;
        }
        watchY = Double.NaN;
        legSplit = -1;
        legLead = 0;
        measureAt = -1;
        lastLength = n;
        result.nanosShoot += System.nanoTime() - t0;
    }

    private void markJump(FastPlayer p, int n) {
        jumpN = n;
        jumpX = p.posX;
        jumpY = p.posY;
        jumpZ = p.posZ;
        jumpVX = p.motionX;
        jumpVY = p.motionY;
        jumpVZ = p.motionZ;
    }

    private void markCross(double x, double z, int n) {
        crossX = x;
        crossZ = z;
        crossTick = n;
    }

    private int fly(FastPlayer p, int startTick, int from, float runYaw, float yaw, int groundKeys, int jumpFrom, int airKeys,
                    int airHold, boolean left, int touch, int touchLeft, int cap, double floorY) {
        double line = config.goalWatch && goalBox ? goalY : Double.NaN;
        boolean steered = jumpFrom == Integer.MAX_VALUE;
        float groundYaw = runYaw;
        int jumpAt = -1;
        int air = 0;
        int leg = 0;
        int n = from;
        for (int i = 0; i < cap; i++) {
            int k;
            float facing;
            if (p.onGround || special(p)) {
                k = groundKeys;
                if (i >= jumpFrom && p.onGround) {
                    k |= FastMovement.JUMP;
                    jumpFrom = Integer.MAX_VALUE;
                    jumpAt = i;
                    touch = i + 1;
                    groundYaw = yaw;
                    steered = true;
                }
                facing = groundYaw;
            } else {
                k = air++ < airHold ? airKeys : 0;
                facing = groundYaw;
                if (steered) {
                    facing = legYaw(leg++);
                }
            }
            if (n == measureAt) {
                markCross(p.posX, p.posZ, n + 1);
            }
            p.yaw = facing;
            double beforeX = p.posX;
            double beforeZ = p.posZ;
            double beforeY = p.posY;
            movement.world(worldAt(startTick + n));
            movement.tick(p, k);
            keyBuffer[n] = k;
            yawBuffer[n] = facing;
            n++;
            if (p.posY <= line + 1.0e-9 && beforeY >= line - 1.0e-9) {
                watchGoal(p, beforeX, beforeY, beforeZ, n);
            }
            if (i == jumpAt) {
                markJump(p, n);
            }
            if (reached(p)) {
                lastGoal = true;
                break;
            }
            if (p.posY <= watchY + 1.0e-9 && crossTick < 0 && (jumpAt >= 0 || left) && (p.motionY < 0.0 || p.onGround)) {
                markCross(beforeX, beforeZ, n);
            }
            if (!left && !p.onGround) {
                left = true;
                lastEdge = i;
                if (jumpAt < 0) {
                    touch = touchLeft;
                }
            }
            if (p.posY < floorY) break;
            if (i >= touch && contact(p)) {
                break;
            }
        }
        return n;
    }

    private float legYaw(int leg) {
        return leg < legLead ? legYaw0 : leg < legSplit ? legYaw1 : legYaw2;
    }

    private void watchGoal(FastPlayer p, double beforeX, double beforeY, double beforeZ, int n) {
        if (!p.onGround && p.posY >= beforeY) {
            return;
        }
        double gx = gap(beforeX, region.min.x, region.max.x);
        double gz = gap(beforeZ, region.min.z, region.max.z);
        double m = Math.sqrt(gx * gx + gz * gz);
        if (m < goalMiss) {
            goalMiss = m;
            goalTick = n;
        }
    }

    private boolean backUp(Node n, float yaw, int ticks) {
        long t0 = System.nanoTime();
        FastPlayer p = scratch;
        p.copyFrom(n.state);
        int startTick = n.ticks;
        prefixLength = 0;
        boolean ok = true;
        for (int i = 0; i < ticks; i++) {
            p.yaw = yaw;
            movement.world(worldAt(startTick + i));
            movement.tick(p, RUN);
            keyBuffer[i] = RUN;
            yawBuffer[i] = yaw;
            result.sims++;
            if (!p.onGround || reached(p)) {
                ok = false;
                break;
            }
        }
        if (ok) prefixLength = ticks;
        result.nanosShoot += System.nanoTime() - t0;
        return ok;
    }

    private void runUps(Node n, Target t, float aim, double dist, double floorY) {
        float[] headings = runHeadings(aim);
        for (float runYaw : headings) {
            for (int back : config.backs) {
                if (!backUp(n, runYaw + 180.0f, back)) {
                    break;
                }
                simulate(null, n.ticks, runYaw, runYaw, RUN, 0, false, RUN, 99, 0, config.hopCap, floorY);
                int edge = lastEdge;
                if (edge < 2) continue;
                for (int run = edge; run >= edge - 1; run--) {
                    shootFrom(n, t, back, run, runYaw, aim, dist, floorY);
                    if (bestTicks <= n.ticks + 1) return;
                }
            }
        }
    }

    private Node push(Node parent, FastPlayer p) {
        if (lastLength == 0) return null;
        if (goalTick > 0 && !lastGoal && goalMiss <= config.nearMiss) {
            result.watched++;
            int keep = crossTick;
            crossTick = goalTick;
            double miss = goalMiss;
            goalTick = -1;
            nearMiss(parent, miss);
            crossTick = keep;
            if (bestTicks <= parent.ticks + 1) return null;
        }
        int ticks = parent.ticks + lastLength;
        if (lastGoal) {
            if (ticks < bestTicks) {
                Node c = child(parent, p, ticks);
                best = c;
                bestTicks = ticks;
                result.routes++;
                assemble(c);
            }
            return null;
        }
        if (ticks >= bestTicks || ticks > config.maxTicks || (!stopInAir && !contact(p))) return null;
        double h = heuristic(p);
        if (Double.isNaN(h) || Double.isInfinite(h)) {
            if (!stopInAir || contact(p) || !config.airInherit) return null;
            h = parent.h;
        }
        if (ticks + minRemaining(h) >= bestTicks) return null;
        long q0 = System.nanoTime();
        long key = key(p);
        Integer old = seen.get(key);
        if (old != null && old.intValue() <= ticks) {
            result.nanosQueue += System.nanoTime() - q0;
            return null;
        }
        seen.put(key, ticks);
        if (Double.isNaN(result.closest) || h < result.closest) {
            result.closest = h;
            result.closestAt = String.format(Locale.ROOT, "t%d %.3f %.3f %.3f g%s", ticks, p.posX, p.posY, p.posZ, p.onGround ? "1" : "0");
        }
        Node c = child(parent, p, ticks);
        c.h = h;
        c.airDepth = !p.onGround && !special(p) ? airParent + 1 : 0;
        c.f = ticks + config.weight * h + config.airCost * c.airDepth;
        open.add(c);
        result.pushed++;
        result.nanosQueue += System.nanoTime() - q0;
        return c;
    }

    private void nearMiss(Node parent, double miss) {
        if (miss > config.nearMiss) return;
        if (config.goalWatch && !nearTried.add((long) (parent.ticks + crossTick) * 10_000_000L + Math.round(miss * 1.0e6))) return;
        int at = 0;
        while (at < result.nearMiss.size() && result.nearMiss.get(at) <= miss) at++;
        if (at >= config.nearKept) return;
        int length = parent.ticks + crossTick;
        int[] keys = new int[length];
        float[] yaws = new float[length];
        System.arraycopy(keyBuffer, 0, keys, parent.ticks, crossTick);
        System.arraycopy(yawBuffer, 0, yaws, parent.ticks, crossTick);
        int end = parent.ticks;
        for (Node n = parent; n != null; n = n.parent) {
            end -= n.keys.length;
            System.arraycopy(n.keys, 0, keys, end, n.keys.length);
            System.arraycopy(n.yaws, 0, yaws, end, n.yaws.length);
        }
        if (miss <= config.landMiss && result.landCalls < config.landCalls && length < bestTicks) {
            if (land(keys, yaws)) return;
        }
        result.nearMiss.add(at, miss);
        result.nearKeys.add(at, keys);
        result.nearYaws.add(at, yaws);
        if (result.nearMiss.size() > config.nearKept) {
            int lastIndex = result.nearMiss.size() - 1;
            result.nearMiss.remove(lastIndex);
            result.nearKeys.remove(lastIndex);
            result.nearYaws.remove(lastIndex);
        }
    }

    private boolean land(int[] keys, float[] yaws) {
        long t0 = System.nanoTime();
        result.landCalls++;
        LandRepair.Config c = new LandRepair.Config();
        c.x0 = region.min.x - EDGE;
        c.x1 = region.max.x + EDGE;
        c.z0 = region.min.z - EDGE;
        c.z1 = region.max.z + EDGE;
        c.height = region.min.y;
        c.budgetNanos = config.landReplays > 0L ? 5_000_000_000L : config.landNanos;
        if (config.landReplays > 0L) c.maxReplays = config.landReplays;
        c.cancelled = new java.util.function.BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return cancelled;
            }
        };
        LandRepair.Result fixed = LandRepair.repair(world, timeline, origin, keys, yaws, new WaveSearch.Goal() {
            @Override
            public boolean reached(FastPlayer q) {
                return HopSearch.this.reached(q);
            }
        }, c);
        result.sims += fixed.ticksRun > 0L ? fixed.ticksRun : fixed.replays * keys.length;
        result.landTicks += fixed.ticksRun;
        result.nanosLand += System.nanoTime() - t0;
        if (!fixed.landed || fixed.ticks >= bestTicks) return false;
        result.landed++;
        result.routes++;
        bestTicks = fixed.ticks;
        bestKeys = fixed.keys;
        bestYaws = fixed.yaws;
        landedRoute = true;
        return true;
    }

    private Node child(Node parent, FastPlayer p, int ticks) {
        Node c = new Node();
        c.state = p.copy();
        c.ticks = ticks;
        c.parent = parent;
        c.keys = java.util.Arrays.copyOf(keyBuffer, lastLength);
        c.yaws = java.util.Arrays.copyOf(yawBuffer, lastLength);
        return c;
    }

    private void assemble(Node leaf) {
        int[] keys = new int[leaf.ticks];
        float[] yaws = new float[leaf.ticks];
        int at = leaf.ticks;
        for (Node n = leaf; n != null; n = n.parent) {
            at -= n.keys.length;
            System.arraycopy(n.keys, 0, keys, at, n.keys.length);
            System.arraycopy(n.yaws, 0, yaws, at, n.yaws.length);
        }
        bestKeys = keys;
        bestYaws = yaws;
    }

    private long key(FastPlayer p) {
        boolean fine = !p.onGround && (p.medium & CONTACT_MEDIUM) == 0;
        double cell = fine ? 16.0 : 4.0;
        double speed = fine ? 40.0 : config.speedCells;
        long h = Math.round(p.posX * cell);
        h = h * 1000003L + Math.round(p.posY * 4.0);
        h = h * 1000003L + Math.round(p.posZ * cell);
        h = h * 1000003L + Math.round(p.motionX * speed);
        h = h * 1000003L + Math.round(p.motionZ * speed);
        h = h * 1000003L + (p.onGround ? 0L : Math.round(p.motionY * 5.0));
        h = h * 31L + (p.onGround ? 1L : 0L) + ((p.medium & CONTACT_MEDIUM) != 0 ? 2L : 0L);
        return h;
    }

    private void expand(Node n) {
        FastPlayer s = n.state;
        long t0 = System.nanoTime();
        List<Target> list = targets(n);
        result.nanosTargets += System.nanoTime() - t0;
        list = aimed(list, s);
        lastTargets = list.size();
        if (result.expanded <= config.trace) {
            StringBuilder sb = new StringBuilder();
            for (Target t : list) {
                sb.append(String.format(Locale.ROOT, " [%.1f %.2f %.1f %s%.1f]", t.x, t.y, t.z, t.goal ? "G" : t.medium ? "M" : "", t.value));
            }
            lastTargetNote = sb.toString();
        }
        boolean grounded = s.onGround && s.motionY <= 0.1;
        boolean inMedium = !s.onGround && special(s);
        double floorY = s.posY - (deepFall ? config.fallDepth : 12.0);
        for (Target t : list) {
            if (bestTicks <= n.ticks + 1) return;
            if (capped()) return;
            double tx = t.x - s.posX;
            double tz = t.z - s.posZ;
            double dist = Math.sqrt(tx * tx + tz * tz);
            if (dist < 1.0e-4) continue;
            float aim = yawToward(tx, tz);
            if (inMedium) {
                if (!t.free) mediumMoves(n, aim, floorY);
                continue;
            }
            if (toward(n, t, aim, dist, grounded, floorY)) {
                return;
            }
        }
        if (inMedium) {
            climbMoves(n, floorY);
            double[] way = field.waypoint(probe(s));
            if (way != null && (Math.abs(way[0] - s.posX) > 1.0e-3 || Math.abs(way[1] - s.posZ) > 1.0e-3)) {
                mediumMoves(n, yawToward(way[0] - s.posX, way[1] - s.posZ), floorY);
            } else if (list.isEmpty()) {
                mediumMoves(n, s.yaw, floorY);
            }
        }
        if (config.fallback) {
            fallback(n, floorY, grounded, inMedium);
        }
    }

    private boolean toward(Node n, Target t, float aim, double dist, boolean grounded, double floorY) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        catchBest = Double.POSITIVE_INFINITY;
        simulate(n, aim, RUN, 0, false, RUN, 99, 0, config.hopCap, floorY);
        int edge = lastEdge;
        int walked = lastLength;
        push(n, p);
        if (t.goal && grounded && Math.abs(s.posY - t.y) < 1.0e-3 && dist < 3.0) {
            simulate(n, aim, FastMovement.W, 0, false, FastMovement.W, 99, 20, 20, floorY);
            push(n, p);
            simulate(n, aim, FastMovement.W | FastMovement.SNEAK, 0, false, FastMovement.W | FastMovement.SNEAK, 99, 30, 30, floorY);
            push(n, p);
        }
        return grounded ? runToward(n, t, aim, dist, edge, walked, floorY) : flyToward(n, t, aim, floorY);
    }

    private boolean flyToward(Node n, Target t, float aim, double floorY) {
        FastPlayer s = n.state;
        if (config.airAim) {
            markJump(s, 0);
            targetHit = false;
            boolean hit = family(n, t, 0, 0, aim, aim, false, floorY);
            if (bestTicks <= n.ticks + 1) {
                return true;
            }
            if (!hit && t.medium && config.entries && t.x == t.cx && t.z == t.cz) {
                markJump(s, 0);
                entries(n, t, 0, 0, aim, aim, false, floorY);
            }
            if (!hit && t.free && !targetHit) catchRepair(n, t);
            if (bestTicks <= n.ticks + 1) {
                return true;
            }
        }
        for (int hold : config.releases) {
            simulate(n, aim, RUN, 0, false, RUN, hold, 0, config.hopCap, floorY);
            push(n, scratch);
        }
        return false;
    }

    private boolean runToward(Node n, Target t, float aim, double dist, int edge, int walked, double floorY) {
        float[] headings = runHeadings(aim);
        targetHit = false;
        for (int hi = 0; hi < headings.length; hi++) {
            float runYaw = headings[hi];
            if (hi > 0) {
                simulate(n, runYaw, RUN, 0, false, RUN, 99, 0, config.hopCap, floorY);
                edge = lastEdge;
                walked = lastLength;
                push(n, scratch);
            }
            int limit = edge >= 0 ? edge : walked;
            boolean edgeDone = false;
            for (int ri = 0; ri <= config.runs.length; ri++) {
                int run;
                if (ri < config.runs.length) {
                    run = config.runs[ri];
                    if (run > limit) continue;
                    if (run == limit) edgeDone = true;
                } else {
                    if (edgeDone || edge < 0) continue;
                    run = edge;
                }
                if (hi > 0 && run < 2) continue;
                shoot(n, t, run, runYaw, aim, dist, floorY);
                if (bestTicks <= n.ticks + 1) {
                    return true;
                }
            }
        }
        if (!targetHit && config.backs.length > 0) {
            runUps(n, t, aim, dist, floorY);
            if (bestTicks <= n.ticks + 1) {
                return true;
            }
        }
        return false;
    }

    private boolean holds(FastPlayer q, int tick, int cellX, int cellY, int cellZ) {
        if (!config.catchHold) return true;
        FastWorld w = worldAt(tick);
        if (!w.at(cellX, cellY, cellZ).has(BlockKind.LADDER)) return true;
        if (w.at(cellX, cellY - 1, cellZ).has(BlockKind.LADDER) || q.motionY >= -0.05) return true;
        for (int d = 0; d < 8; d++) {
            holdScratch.copyFrom(q);
            boolean stays = true;
            for (int i = 0; i < config.catchHoldTicks && stays; i++) {
                holdScratch.yaw = d * 45.0f;
                holdMovement.world(w);
                holdMovement.tick(holdScratch, FastMovement.W | FastMovement.SNEAK);
                result.sims++;
                stays = floor(holdScratch.posX) == cellX && floor(holdScratch.posZ) == cellZ && floor(holdScratch.posY) == cellY;
            }
            if (stays) return true;
        }
        return false;
    }

    private void catchRepair(final Node n, final Target t) {
        if (!config.catchRepair || catchBest > config.catchReach || result.catchCalls >= config.catchCalls || catchKeys.length == 0) return;
        final int cellX = floor(t.cx);
        final int cellY = floor(t.y + 1.0e-9);
        final int cellZ = floor(t.cz);
        long cell = (((long) cellX & 0x1FFFFFL) << 42) | (((long) cellY & 0x1FFFFFL) << 21) | ((long) cellZ & 0x1FFFFFL);
        Integer tries = catchTries.get(cell);
        if (tries != null && tries.intValue() >= config.catchPerCell) return;
        catchTries.put(cell, tries == null ? 1 : tries.intValue() + 1);
        catchBest = Double.POSITIVE_INFINITY;
        long t0 = System.nanoTime();
        result.catchCalls++;
        LandRepair.Config c = new LandRepair.Config();
        c.x0 = t.cx - t.halfX;
        c.x1 = t.cx + t.halfX;
        c.z0 = t.cz - t.halfZ;
        c.z1 = t.cz + t.halfZ;
        if (config.catchNear > 0.0) {
            double nx = Math.max(c.x0, Math.min(c.x1, n.state.posX));
            double nz = Math.max(c.z0, Math.min(c.z1, n.state.posZ));
            c.x0 = Math.max(c.x0, nx - config.catchNear);
            c.x1 = Math.min(c.x1, nx + config.catchNear);
            c.z0 = Math.max(c.z0, nz - config.catchNear);
            c.z1 = Math.min(c.z1, nz + config.catchNear);
        }
        c.height = t.y + 0.05;
        c.budgetNanos = 5_000_000_000L;
        c.maxReplays = config.catchReplays;
        c.cancelled = new java.util.function.BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return cancelled;
            }
        };
        FastWorld[] shifted = null;
        if (timeline != null) {
            int from = Math.min(n.ticks, timeline.length - 1);
            shifted = java.util.Arrays.copyOfRange(timeline, from, timeline.length);
        }
        LandRepair.Result fixed = LandRepair.repair(worldAt(n.ticks), shifted, n.state, catchKeys, catchYaws, new WaveSearch.Goal() {
            @Override
            public boolean reached(FastPlayer q) {
                if (HopSearch.this.reached(q)) return true;
                return floor(q.posX) == cellX && floor(q.posZ) == cellZ && q.posY >= t.y - 1.0e-9 && q.posY < t.y + 1.0
                        && HopSearch.this.special(q) && holds(q, n.ticks, cellX, cellY, cellZ);
            }
        }, c);
        result.sims += fixed.ticksRun;
        result.catchTicks += fixed.ticksRun;
        result.nanosLand += System.nanoTime() - t0;
        if (result.expanded <= config.trace && result.expanded >= config.traceFrom) {
            result.trace.append(String.format(Locale.ROOT, "%n      catch [%.2f %.2f %.2f] len %d miss %.3f to %.3f landed %s ticks %d replays %d",
                    t.cx, t.y, t.cz, catchKeys.length, fixed.missBefore, fixed.missAfter, fixed.landed, fixed.ticks, fixed.replays));
        }
        if (!fixed.landed || fixed.ticks > keyBuffer.length) return;
        FastPlayer p = scratch;
        p.copyFrom(n.state);
        boolean done = false;
        for (int i = 0; i < fixed.ticks; i++) {
            p.yaw = fixed.yaws[i];
            movement.world(worldAt(n.ticks + i));
            movement.tick(p, fixed.keys[i]);
            keyBuffer[i] = fixed.keys[i];
            yawBuffer[i] = fixed.yaws[i];
            if (reached(p)) {
                done = true;
                lastLength = i + 1;
                break;
            }
        }
        result.sims += fixed.ticks;
        if (!done) lastLength = fixed.ticks;
        lastGoal = done;
        goalTick = -1;
        result.catches++;
        targetHit = true;
        Node made = push(n, p);
        if (made != null) made.caught = true;
    }

    private void rescue(Node n) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        result.rescues++;
        double floorY = Double.NEGATIVE_INFINITY;
        double[] way = field.waypoint(probe(s));
        float toward = s.yaw;
        if (way != null && (Math.abs(way[0] - s.posX) > 1.0e-3 || Math.abs(way[1] - s.posZ) > 1.0e-3)) {
            toward = yawToward(way[0] - s.posX, way[1] - s.posZ);
        } else if (goalBox) {
            double gx = (region.min.x + region.max.x) * 0.5 - s.posX;
            double gz = (region.min.z + region.max.z) * 0.5 - s.posZ;
            if (Math.abs(gx) + Math.abs(gz) > 1.0e-3) toward = yawToward(gx, gz);
        }
        boolean keepStop = stopInAir;
        stopInAir = false;
        int cap = Math.min(config.fallCap, keyBuffer.length - 8);
        for (int d = -1; d < 8; d++) {
            float yaw = d < 0 ? toward : toward + d * 45.0f;
            int keys = d < 0 ? 0 : RUN;
            for (int hold = 0; hold < 3; hold++) {
                if (d < 0 && hold > 0) break;
                simulate(n, yaw, keys, 0, false, keys, hold == 0 ? 99 : hold == 1 ? 4 : 10, 0, cap, floorY);
                pushRescue(n, p);
                if (bestTicks <= n.ticks + 1) break;
            }
        }
        stopInAir = keepStop;
    }

    private void pushRescue(Node parent, FastPlayer p) {
        Node c = push(parent, p);
        if (c != null || lastGoal || lastLength == 0 || !contact(p)) return;
        int ticks = parent.ticks + lastLength;
        if (ticks >= bestTicks || ticks > config.maxTicks) return;
        long key = key(p);
        Integer old = seen.get(key);
        if (old != null && old.intValue() <= ticks) return;
        double h = heuristic(p);
        if (Double.isNaN(h) || Double.isInfinite(h)) h = rescueValue(p);
        seen.put(key, ticks);
        Node c2 = child(parent, p, ticks);
        c2.h = h;
        c2.f = ticks + config.weight * h;
        open.add(c2);
        result.pushed++;
    }

    private float[] runHeadings(float aim) {
        if (!config.sideRuns) return new float[]{aim};
        float lo = (float) (Math.floor(aim / 90.0) * 90.0);
        float hi = lo + 90.0f;
        if (Math.abs(aim - lo) < 1.0f) return new float[]{aim};
        if (Math.abs(aim - hi) < 1.0f) return new float[]{aim};
        return new float[]{aim, lo, hi};
    }

    private void shoot(Node n, Target t, int run, float runAim, float aim, double dist, double floorY) {
        shootFrom(n, t, 0, run, runAim, aim, dist, floorY);
    }

    private void shootFrom(Node n, Target t, int back, int run, float runAim, float aim, double dist, double floorY) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        double tx = t.x - s.posX;
        double tz = t.z - s.posZ;
        float yaw = aim;
        boolean side = runAim != aim || back > 0;
        double along = 0.0;
        boolean onTarget = false;
        int shots = t.goal ? config.shots + 3 : config.shots;
        double tolerance = t.goal ? Math.max(0.005, Math.min(t.halfX, t.halfZ) * 0.3) : 0.08;
        float previousYaw = 0f;
        double previousMiss = 0.0;
        boolean havePrevious = false;
        for (int shot = 0; shot < shots; shot++) {
            if (back > 0 && !backUp(n, runAim + 180.0f, back)) {
                return;
            }
            watchY = t.y;
            simulate(back > 0 ? null : s, n.ticks, side ? runAim : yaw, yaw, RUN, run, true, RUN, 99, 0, config.hopCap + run, floorY);
            if (lastGoal) {
                push(n, p);
                return;
            }
            if (t.goal && result.expanded <= config.trace && result.expanded >= config.traceFrom) {
                result.trace.append(String.format(Locale.ROOT, "%n      shot back %d run %d runYaw %.1f yaw %.1f len %d -> %.3f %.3f %.3f g%s cross %.3f %.3f",
                        back, run, runAim, yaw, lastLength, p.posX, p.posY, p.posZ, p.onGround ? "1" : "0", crossX, crossZ));
            }
            if (t.goal && crossTick > 0) {
                nearMiss(n, Far.of(gap(crossX, region.min.x, region.max.x), gap(crossZ, region.min.z, region.max.z)));
            }
            double lx = crossX - s.posX;
            double lz = crossZ - s.posZ;
            double len = Math.sqrt(lx * lx + lz * lz);
            along = (lx * tx + lz * tz) / dist;
            double miss = (lx * tz - lz * tx) / dist;
            double lateral = Math.abs(miss);
            onTarget = Math.abs(p.posY - t.y) < 1.0e-3 && Math.abs(p.posX - t.cx) <= t.halfX + 0.3 && Math.abs(p.posZ - t.cz) <= t.halfZ + 0.3
                    && (p.onGround || t.medium);
            boolean last = shot + 1 >= shots || lateral < tolerance || len < 0.3;
            if (last || onTarget || shot == 0) push(n, p);
            if (onTarget) targetHit = true;
            if (shot == 0 && !onTarget && config.reachPrune && outOfReach(t)) {
                result.reachPruned++;
                return;
            }
            if (lateral < tolerance || len < 0.3) break;
            float next;
            if (havePrevious && previousMiss * miss < 0.0) {
                next = (float) (previousYaw + (yaw - previousYaw) * previousMiss / (previousMiss - miss));
            } else {
                next = (float) (yaw + wrap(yawToward(tx, tz) - yawToward(lx, lz)));
            }
            previousYaw = yaw;
            previousMiss = miss;
            havePrevious = true;
            yaw = next;
        }
        boolean inside = onTarget && (!t.goal || lastGoal);
        if (!inside && config.twoYaw) {
            int keepN = jumpN;
            double kx = jumpX;
            double ky = jumpY;
            double kz = jumpZ;
            double kvx = jumpVX;
            double kvy = jumpVY;
            double kvz = jumpVZ;
            if (family(n, t, back, run, runAim, yaw, true, floorY)) {
                if (bestTicks <= n.ticks + 1 || !t.goal) return;
            }
            if (t.medium && config.entries && t.x == t.cx && t.z == t.cz) {
                jumpN = keepN;
                jumpX = kx;
                jumpY = ky;
                jumpZ = kz;
                jumpVX = kvx;
                jumpVY = kvy;
                jumpVZ = kvz;
                if (entries(n, t, back, run, runAim, yaw, true, floorY)) return;
            }
            if (t.free && !targetHit) {
                catchRepair(n, t);
                if (targetHit) return;
            }
        }
        if (!inside && along > dist - (t.goal ? Math.max(t.halfX, t.halfZ) : 0.2)) {
            int[] holds = t.goal ? new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11} : config.releases;
            for (int hold : holds) {
                if (back > 0 && !backUp(n, runAim + 180.0f, back)) {
                    return;
                }
                simulate(back > 0 ? null : s, n.ticks, side ? runAim : yaw, yaw, RUN, run, true, RUN, hold, 0, config.hopCap + run, floorY);
                push(n, p);
                if (lastGoal) return;
            }
        }
    }

    private static int airTicks(double y, double vy, Target t, int from) {
        for (int i = 0; i < 80; i++) {
            if (t.medium) {
                if (i >= from && y >= t.y - 1.0e-9 && y < t.y + 1.0) return i;
            } else if (vy < 0.0 && y + vy <= t.y + 1.0e-9) {
                return y >= t.y - 1.0e-9 ? i : -1;
            }
            y += vy;
            vy = (vy - 0.08) * 0.98;
            if (y < t.y - 2.0) return -1;
        }
        return -1;
    }

    private int aimTicks(Target t, double grow, double slack) {
        int k = airTicks(jumpY, jumpVY, t, 1);
        boolean any = false;
        while (k >= 0 && k < pushes.length) {
            any = true;
            aimTotal = fillPushes(k);
            double drift = (1.0 - Math.pow(DRAG, k)) / (1.0 - DRAG);
            aimFx = jumpX + jumpVX * drift;
            aimFz = jumpZ + jumpVZ * drift;
            double dx = gap(aimFx, t.x - grow * (t.halfX + 0.3), t.x + grow * (t.halfX + 0.3));
            double dz = gap(aimFz, t.z - grow * (t.halfZ + 0.3), t.z + grow * (t.halfZ + 0.3));
            if (Math.sqrt(dx * dx + dz * dz) <= aimTotal + slack) return k;
            if (!t.medium) break;
            k = airTicks(jumpY, jumpVY, t, k + 1);
        }
        return any ? -2 : -1;
    }

    private double fillPushes(int k) {
        double total = 0.0;
        for (int i = 0; i < k; i++) {
            pushes[i] = AIR_PUSH * (1.0 - Math.pow(DRAG, k - i)) / (1.0 - DRAG);
            total += pushes[i];
        }
        return total;
    }

    private double pushed(int from, int to) {
        double total = 0.0;
        for (int i = from; i < to; i++) {
            total += pushes[i];
        }
        return total;
    }

    private boolean solveArm(double rx, double rz, double l1, double l2, int side) {
        double d = Math.sqrt(rx * rx + rz * rz);
        if (d > l1 + l2 || d < Math.abs(l1 - l2) || d < 1.0e-9 || l1 < 1.0e-9 || l2 < 1.0e-9) return false;
        double c = (l1 * l1 + d * d - l2 * l2) / (2.0 * l1 * d);
        double al = Math.acos(Math.max(-1.0, Math.min(1.0, c))) * side;
        double t1 = Math.atan2(rz, rx) + al;
        double x1 = l1 * StrictMath.cos(t1);
        double z1 = l1 * StrictMath.sin(t1);
        arm[0] = StrictMath.cos(t1);
        arm[1] = StrictMath.sin(t1);
        arm[2] = (rx - x1) / l2;
        arm[3] = (rz - z1) / l2;
        return true;
    }

    private boolean outOfReach(Target t) {
        if (jumpN < 0) return false;
        double keepX = t.x;
        double keepZ = t.z;
        t.x = t.cx;
        t.z = t.cz;
        int k = aimTicks(t, t.goal ? 0.0 : 1.0, config.reachSlack + (t.goal ? Math.max(t.halfX, t.halfZ) : 0.0));
        t.x = keepX;
        t.z = keepZ;
        return k == -2 || (k == -1 && !t.medium);
    }

    private boolean family(Node n, Target t, int back, int run, float runAim, float jumpYaw, boolean jump, double floorY) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        if (jumpN < 0) return false;
        int k = aimTicks(t, 0.0, 0.0);
        if (k < 0) {
            if (k == -2) result.aimedOutOfReach++;
            return false;
        }
        if (k < 3) return false;
        int at = jumpN + k;
        double total = aimTotal;
        double fx = aimFx;
        double fz = aimFz;
        int balanced = 1;
        double half = 0.0;
        while (balanced < k - 1 && half + pushes[balanced - 1] < total * 0.5) {
            half += pushes[balanced - 1];
            balanced++;
        }
        int[] splits = {balanced, Math.max(1, k / 4), Math.min(k - 1, (3 * k) / 4)};
        if (result.expanded <= config.trace && result.expanded >= config.traceFrom) {
            result.trace.append(String.format(Locale.ROOT, "%n      family %s[%.2f %.2f %.2f] jump %s run %d k %d reach %.2f need %.2f from %.2f %.2f %.2f v %.2f %.2f %.2f",
                    t.goal ? "G" : t.medium ? "M" : "", t.x, t.y, t.z, jump, run, k, total, Far.of(t.x - fx, t.z - fz), jumpX, jumpY, jumpZ,
                    jumpVX, jumpVY, jumpVZ));
        }
        familyHitCount = 0;
        for (int si = 0; si < splits.length; si++) {
            int m = splits[si];
            if (si > 0 && m == balanced) continue;
            if (si == 2 && m == splits[1]) continue;
            for (int sign = -1; sign <= 1; sign += 2) {
                int outcome = aimedRoll(n, t, back, run, runAim, jumpYaw, jump, floorY, k, at, fx, fz, 0, 0f, m, sign);
                if (outcome < 0) return outcome == -2;
                if (familyHitCount >= config.familyHits) return true;
            }
        }
        if (familyHitCount > 0 || !config.leadLegs || k < 6) return familyHitCount > 0;
        int lead = Math.max(2, k / 3);
        double rest = pushed(lead, k);
        int m = lead + 1;
        double part = 0.0;
        while (m < k - 1 && part + pushes[m - 1] < rest * 0.5) {
            part += pushes[m - 1];
            m++;
        }
        double base = Angles.deg(Math.atan2(-(t.x - fx), t.z - fz));
        for (int d = 0; d < config.leadHeadings; d++) {
            float yaw0 = (float) (base + d * 360.0 / config.leadHeadings);
            for (int sign = -1; sign <= 1; sign += 2) {
                int outcome = aimedRoll(n, t, back, run, runAim, jumpYaw, jump, floorY, k, at, fx, fz, lead, yaw0, m, sign);
                if (outcome < 0) return outcome == -2;
                if (familyHitCount >= config.familyHits) return true;
            }
        }
        return familyHitCount > 0;
    }

    private static final int[] SIDE_X = {1, -1, 0, 0};
    private static final int[] SIDE_Z = {0, 0, 1, -1};

    private boolean entries(Node n, Target t, int back, int run, float runAim, float jumpYaw, boolean jump, double floorY) {
        if (jumpN < 0) return false;
        FastWorld w = worldAt(n.ticks);
        int cx = floor(t.cx);
        int cy = floor(t.y + 1.0e-9);
        int cz = floor(t.cz);
        int open = 0;
        boolean[] free = new boolean[4];
        for (int d = 0; d < 4; d++) {
            free[d] = w.at(cx + SIDE_X[d], cy, cz + SIDE_Z[d]).boxCount == 0 && w.at(cx + SIDE_X[d], cy + 1, cz + SIDE_Z[d]).boxCount == 0;
            if (free[d]) open++;
        }
        if (open == 0 || open == 4) return false;
        int first = airTicks(jumpY, jumpVY, t, 1);
        if (first < 0) return false;
        int startN = jumpN;
        double sx = jumpX;
        double sz = jumpZ;
        double svx = jumpVX;
        double svz = jumpVZ;
        familyHitCount = 0;
        for (int d = 0; d < 4; d++) {
            if (!free[d]) continue;
            double vx = t.cx + config.entryOffset * SIDE_X[d];
            double vz = t.cz + config.entryOffset * SIDE_Z[d];
            float into = yawToward(-SIDE_X[d], -SIDE_Z[d]);
            for (int ei = 0; ei < config.entryEarly.length; ei++) {
                int kv = first - config.entryEarly[ei];
                if (kv < 3 || kv >= pushes.length) continue;
                double total = fillPushes(kv);
                double drift = (1.0 - Math.pow(DRAG, kv)) / (1.0 - DRAG);
                double fx = sx + svx * drift;
                double fz = sz + svz * drift;
                int m = 1;
                double half = 0.0;
                while (m < kv - 1 && half + pushes[m - 1] < total * 0.5) {
                    half += pushes[m - 1];
                    m++;
                }
                for (int sign = -1; sign <= 1; sign += 2) {
                    int outcome = aimedRoll(n, t, back, run, runAim, jumpYaw, jump, floorY, kv, startN + kv, fx, fz, 0, 0f, m, sign, vx, vz, into);
                    if (outcome < 0) return outcome == -2;
                    if (familyHitCount >= config.familyHits) return true;
                }
            }
        }
        return familyHitCount > 0;
    }

    private int aimedRoll(Node n, Target t, int back, int run, float runAim, float jumpYaw, boolean jump, double floorY, int k, int at,
                          double fx, double fz, int lead, float yaw0, int m, int sign) {
        return aimedRoll(n, t, back, run, runAim, jumpYaw, jump, floorY, k, at, fx, fz, lead, yaw0, m, sign, t.x, t.z, Float.NaN);
    }

    private int aimedRoll(Node n, Target t, int back, int run, float runAim, float jumpYaw, boolean jump, double floorY, int k, int at,
                          double fx, double fz, int lead, float yaw0, int m, int sign, double ax, double az, float after) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        boolean side = jump && (runAim != jumpYaw || back > 0);
        double l0 = pushed(0, lead);
        double l1 = pushed(lead, m);
        double l2 = pushed(m, k);
        double rad = Angles.rad(yaw0);
        double ox = fx - StrictMath.sin(rad) * l0;
        double oz = fz + StrictMath.cos(rad) * l0;
        double gx = ax;
        double gz = az;
        boolean rolled = false;
        boolean via = !Float.isNaN(after);
        for (int pass = 0; pass < 2; pass++) {
            if (!solveArm(gx - ox, gz - oz, l1, l2, sign)) break;
            float y1 = yawToward(arm[0], arm[1]);
            float y2 = yawToward(arm[2], arm[3]);
            if (back > 0 && !backUp(n, runAim + 180.0f, back)) {
                return -1;
            }
            if (via) {
                legLead = m;
                legYaw0 = y1;
                legSplit = k;
                legYaw1 = y2;
                legYaw2 = after;
                yaw0 = y1;
            } else {
                legSplit = m;
                legLead = lead;
                legYaw0 = yaw0;
                legYaw1 = y1;
                legYaw2 = y2;
            }
            measureAt = at;
            long before = result.sims;
            if (jump) {
                simulate(back > 0 ? null : s, n.ticks, side ? runAim : jumpYaw, jumpYaw, RUN, run, true, RUN, 99, 0, config.hopCap + run, floorY);
            } else {
                float first = lead > 0 || via ? yaw0 : y1;
                simulate(back > 0 ? null : s, n.ticks, first, first, RUN, 0, false, RUN, 99, 0, config.hopCap, floorY);
            }
            result.aimedSims += result.sims - before;
            rolled = true;
            if (result.expanded <= config.trace && result.expanded >= config.traceFrom) {
                result.trace.append(String.format(Locale.ROOT, "%n        lead %d %.0f m %d side %d pass %d yaws %.1f %.1f len %d -> %.3f %.3f %.3f g%s m%d cross %.3f %.3f at %d",
                        lead, yaw0, m, sign, pass, y1, y2, lastLength, p.posX, p.posY, p.posZ, p.onGround ? "1" : "0", p.medium, crossX, crossZ, crossTick));
            }
            if (lastGoal) {
                push(n, p);
                return -2;
            }
            if (crossTick < 0) break;
            double ex = ax - crossX;
            double ez = az - crossZ;
            if (ex * ex + ez * ez < 4.0e-4) break;
            if (ex * ex + ez * ez > 0.25) break;
            gx += ex;
            gz += ez;
        }
        if (!rolled) return 0;
        result.aimed++;
        if (via) result.entries++;
        if (t.goal && crossTick > 0) {
            nearMiss(n, Far.of(gap(crossX, region.min.x, region.max.x), gap(crossZ, region.min.z, region.max.z)));
            if (bestTicks <= n.ticks + 1) return -2;
        }
        boolean onTarget = Math.abs(p.posX - t.cx) <= t.halfX + 0.3 && Math.abs(p.posZ - t.cz) <= t.halfZ + 0.3
                && (t.medium ? special(p) : p.onGround && Math.abs(p.posY - t.y) < 1.0e-3);
        if (config.catchRepair && t.free && !onTarget && crossTick > 0 && crossTick <= lastLength) {
            double away = Far.of(gap(crossX, t.cx - t.halfX, t.cx + t.halfX), gap(crossZ, t.cz - t.halfZ, t.cz + t.halfZ));
            if (away < catchBest) {
                catchBest = away;
                catchKeys = java.util.Arrays.copyOf(keyBuffer, crossTick);
                catchYaws = java.util.Arrays.copyOf(yawBuffer, crossTick);
            }
        }
        push(n, p);
        if (onTarget) {
            result.aimedOnTarget++;
            if (via) result.entriesOnTarget++;
            targetHit = true;
            familyHitCount++;
        }
        return 1;
    }

    private void mediumMoves(Node n, float aim, double floorY) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        int[] keys = {RUN, RUN | FastMovement.JUMP, FastMovement.W | FastMovement.SNEAK};
        int[] holds = {2, 5, 10, 20};
        for (int k : keys) {
            for (int hold : holds) {
                simulate(n, aim, k, 0, false, k & ~FastMovement.JUMP, 99, hold, hold + config.hopCap, floorY);
                push(n, p);
                if (bestTicks <= n.ticks + 1) return;
            }
        }
    }

    private float plateYaw(FastPlayer s, int tick) {
        FastWorld w = worldAt(tick);
        int y = floor(s.posY + 1.0e-9);
        for (int i = 0; i < 9; i++) {
            int x = floor(s.posX + (i % 3 - 1) * 0.3 * (i == 4 ? 0 : 1));
            int z = floor(s.posZ + (i / 3 - 1) * 0.3 * (i == 4 ? 0 : 1));
            if (i == 0) {
                x = floor(s.posX);
                z = floor(s.posZ);
            } else if (i == 4) {
                x = floor(s.posX - 0.3);
                z = floor(s.posZ - 0.3);
            }
            BlockKind k = w.at(x, y, z);
            if (!k.has(BlockKind.LADDER) || k.boxCount == 0) continue;
            double minX = k.boxes[0];
            double minZ = k.boxes[2];
            double maxX = k.boxes[3];
            double maxZ = k.boxes[5];
            if (maxX - minX < 0.5) return yawToward(minX < 0.25 ? -1.0 : 1.0, 0.0);
            if (maxZ - minZ < 0.5) return yawToward(0.0, minZ < 0.25 ? -1.0 : 1.0);
        }
        return Float.NaN;
    }

    private void climbMoves(Node n, double floorY) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        int[] wall = field.climbWall(new Vec3dCore(s.posX, s.posY, s.posZ));
        float plate = config.plateClimb ? plateYaw(s, n.ticks) : Float.NaN;
        float fieldYaw = wall == null ? Float.NaN : yawToward(wall[0], wall[1]);
        if (!Float.isNaN(plate) && !Float.isNaN(fieldYaw) && Math.abs(wrap(plate - fieldYaw)) < 1.0) plate = Float.NaN;
        int[] holds = {2, 4, 6, 8, 10, 12, 15, 18, 22, 27, 33, 40};
        boolean gained = false;
        for (int source = 0; source < 2; source++) {
            float wallYaw = source == 0 ? fieldYaw : plate;
            if (Float.isNaN(wallYaw)) continue;
            if (source == 1) result.plateClimbs++;
            for (float slide : config.climbSlides) {
                float yaw = wallYaw + slide;
                for (int hold : slide == 0f ? holds : config.slideHolds) {
                    simulate(n, yaw, FastMovement.W, 0, false, RUN, 99, hold, hold + config.hopCap, floorY);
                    if (result.expanded <= config.trace && result.expanded >= config.traceFrom) {
                        result.trace.append(String.format(Locale.ROOT, "%n      climb src %d yaw %.0f hold %d len %d -> %.3f %.3f %.3f v %.2f %.2f %.2f g%s m%d col %s",
                                source, yaw, hold, lastLength, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.onGround ? "1" : "0", p.medium,
                                p.collidedHorizontally));
                    }
                    if (p.posY > s.posY + 0.05) gained = true;
                    push(n, p);
                    if (bestTicks <= n.ticks + 1) return;
                }
            }
            if (!gained && s.motionY < -0.05 && config.sneakCatch && (n.parent == null || !special(n.parent.state))
                    && s.posY - Math.floor(s.posY) < 0.16
                    && !worldAt(n.ticks).at(floor(s.posX), floor(s.posY) - 1, floor(s.posZ)).has(BlockKind.LADDER)) {
                for (int hold : config.slideHolds) {
                    simulate(n, wallYaw, FastMovement.W | FastMovement.SNEAK, 0, false, RUN, 99, hold, hold + config.hopCap, floorY);
                    if (p.posY > s.posY + 0.05) result.sneakCatches++;
                    push(n, p);
                    if (bestTicks <= n.ticks + 1) return;
                }
            }
        }
        if (config.sneakDrift && n.caught && !gained && s.motionY < -0.05 && (n.parent == null || !special(n.parent.state))
                && worldAt(n.ticks).at(floor(s.posX), floor(s.posY), floor(s.posZ)).has(BlockKind.LADDER)
                && !worldAt(n.ticks).at(floor(s.posX), floor(s.posY - 0.16), floor(s.posZ)).has(BlockKind.LADDER)) {
            for (int d = 0; d < 8; d++) {
                float yaw = d * 45.0f;
                for (int hold : config.slideHolds) {
                    simulate(n, yaw, FastMovement.W | FastMovement.SNEAK, 0, false, RUN, 99, hold, hold + config.hopCap, floorY);
                    if (p.posY > s.posY + 0.05) result.sneakCatches++;
                    if (result.expanded <= config.trace && result.expanded >= config.traceFrom) {
                        result.trace.append(String.format(Locale.ROOT, "%n      drift yaw %.0f hold %d len %d -> %.3f %.3f %.3f v %.2f %.2f %.2f g%s m%d col %s goal %s",
                                yaw, hold, lastLength, p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ, p.onGround ? "1" : "0", p.medium,
                                p.collidedHorizontally, lastGoal));
                    }
                    push(n, p);
                    if (bestTicks <= n.ticks + 1) return;
                }
            }
        }
    }

    private void fallback(Node n, double floorY, boolean grounded, boolean inMedium) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        float base = Math.round(s.yaw / 45.0f) * 45.0f;
        boolean flying = !grounded && !inMedium;
        if (flying && s.onGround) {
            stopInAir = false;
            for (int d = 0; d < 8; d++) {
                simulate(n, base + d * 45.0f, RUN, 0, false, RUN, 99, 0, config.hopCap + 20, floorY);
                push(n, p);
                if (bestTicks <= n.ticks + 1) return;
            }
        }
        int[] holds = inMedium ? new int[]{2, 6, 14} : flying ? config.airHolds : new int[]{3};
        int[] keys = inMedium ? new int[]{RUN, RUN | FastMovement.JUMP} : new int[]{RUN};
        stopInAir = config.airNodes && (flying || (inMedium && config.airFromMedium)) && n.airDepth < config.airDepth;
        airParent = n.airDepth;
        for (int d = 0; d < 8; d++) {
            float yaw = base + d * 45.0f;
            for (int k : keys) {
                for (int hold : holds) {
                    simulate(n, yaw, k, 0, false, k & ~FastMovement.JUMP, 99, hold, hold + config.hopCap, floorY);
                    push(n, p);
                    if (bestTicks <= n.ticks + 1) {
                        stopInAir = false;
                        return;
                    }
                }
            }
        }
        if (flying && stopInAir) {
            for (int hold : holds) {
                simulate(n, s.yaw, 0, 0, false, 0, 0, hold, hold + config.hopCap, floorY);
                push(n, p);
            }
        }
        stopInAir = false;
        if (grounded) {
            simulate(n, s.yaw, 0, 0, false, 0, 0, 2, 2 + config.hopCap, floorY);
            push(n, p);
            simulate(n, s.yaw, FastMovement.SNEAK, 0, false, 0, 0, 3, 3 + config.hopCap, floorY);
            push(n, p);
        }
    }
}

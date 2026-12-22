package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.LandRepair;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Collections;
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
        public int afterNodes = 30;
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
        public int trace;
        public int traceFrom;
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
        public double closest = Double.NaN;
        public String closestAt = "";
        public final StringBuilder trace = new StringBuilder();
        public final List<int[]> nearKeys = new ArrayList<int[]>();
        public final List<float[]> nearYaws = new ArrayList<float[]>();
        public final List<Double> nearMiss = new ArrayList<Double>();

        public String profile() {
            return String.format(Locale.ROOT,
                    "sims %d (first %d) expanded %d (first %d) pushed %d macros %d routes %d | ms total %.1f first %.1f targets %.1f shoot %.1f field %.1f queue %.1f land %.1f (%d calls, %d landed)",
                    sims, simsAtFirst, expanded, expandedAtFirst, pushed, macros, routes, nanosTotal / 1e6, nanosFirst / 1e6,
                    nanosTargets / 1e6, nanosShoot / 1e6, nanosField / 1e6, nanosQueue / 1e6, nanosLand / 1e6, landCalls, landed)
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
    }

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int CONTACT_MEDIUM = Movement189.MEDIUM_LADDER | Movement189.MEDIUM_WATER | Movement189.MEDIUM_LAVA;
    private static final double EDGE = 1.0e-6;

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
    private String lastTargetNote = "";

    public HopSearch(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, DistanceField field, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.origin = start.copy();
        this.goal = goal;
        this.field = field;
        this.config = config;
        this.movement = new Movement189(world);
        this.region = goal.region();
        this.keyBuffer = new int[3 * config.hopCap + config.walkCap + 96];
        this.yawBuffer = new float[keyBuffer.length];
    }

    public void cancel() {
        cancelled = true;
    }

    public Result run() {
        long t0 = System.nanoTime();
        long end = t0 + config.nanos;
        Node root = new Node();
        root.state = origin.copy();
        root.keys = new int[0];
        root.yaws = new float[0];
        root.h = heuristic(root.state);
        root.f = config.weight * root.h;
        open.add(root);
        int stopAt = Integer.MAX_VALUE;
        while (!open.isEmpty() && !cancelled && result.expanded < config.maxNodes && result.expanded < stopAt && result.sims < config.maxSims) {
            if (System.nanoTime() > end) break;
            long q0 = System.nanoTime();
            Node n = open.poll();
            result.nanosQueue += System.nanoTime() - q0;
            if (n.ticks + minRemaining(n.h) >= bestTicks) continue;
            result.expanded++;
            boolean had = bestKeys != null;
            int before = result.pushed;
            long simsBefore = result.sims;
            expand(n);
            if (result.expanded <= config.trace && result.expanded >= config.traceFrom) {
                result.trace.append(String.format(Locale.ROOT, "%n  #%d t%d h %.1f f %.1f at %.3f %.3f %.3f v %.2f %.2f %.2f g%s m%d targets %d pushed %d sims %d %s",
                        result.expanded, n.ticks, n.h, n.f, n.state.posX, n.state.posY, n.state.posZ, n.state.motionX, n.state.motionY,
                        n.state.motionZ, n.state.onGround ? "1" : "0", n.state.medium, lastTargets, result.pushed - before,
                        result.sims - simsBefore, lastTargetNote));
            }
            if (!had && bestKeys != null) {
                result.nanosFirst = System.nanoTime() - t0;
                result.simsAtFirst = result.sims;
                result.expandedAtFirst = result.expanded;
                stopAt = (int) (result.expanded * (1.0 + config.afterShare)) + config.afterNodes;
            }
        }
        for (int i = 0; i < result.nearMiss.size() && bestKeys == null && !cancelled; i++) {
            long before = config.landNanos;
            config.landNanos = config.lateLandNanos;
            land(result.nearKeys.get(i), result.nearYaws.get(i));
            config.landNanos = before;
            if (bestKeys != null) {
                result.nanosFirst = System.nanoTime() - t0;
                result.simsAtFirst = result.sims;
                result.expandedAtFirst = result.expanded;
            }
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
        if (p.onGround || (p.medium & CONTACT_MEDIUM) != 0 || p.inWater) return true;
        BlockKind k = movement.world().at(floor(p.posX), floor(p.posY), floor(p.posZ));
        return k.has(BlockKind.LADDER) || k.has(BlockKind.WATER);
    }

    private boolean special(FastPlayer p) {
        if ((p.medium & CONTACT_MEDIUM) != 0 || p.inWater) return true;
        BlockKind k = movement.world().at(floor(p.posX), floor(p.posY), floor(p.posZ));
        return k.has(BlockKind.LADDER) || k.has(BlockKind.WATER);
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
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

    private List<Target> targets(Node n) {
        FastPlayer p = n.state;
        FastWorld w = worldAt(n.ticks);
        List<Target> out = new ArrayList<Target>();
        int px = floor(p.posX);
        int py = floor(p.posY + 1.0e-9);
        int pz = floor(p.posZ);
        int r = (int) Math.ceil(config.reach + 3.0);
        for (int y = py - 10; y <= py + 1; y++) {
            for (int x = px - r; x <= px + r; x++) {
                for (int z = pz - r; z <= pz + r; z++) {
                    BlockKind k = w.at(x, y, z);
                    boolean medium = k.has(BlockKind.LADDER) || k.has(BlockKind.WATER);
                    if (k.boxCount == 0 && !medium) continue;
                    double top;
                    if (medium) {
                        top = y;
                    } else {
                        top = 0.0;
                        for (int i = 0; i < k.boxCount; i++) top = Math.max(top, k.boxes[i * 6 + 4]);
                        top += y;
                        if (!headroom(w, x, y, z, top)) continue;
                    }
                    double rise = top - p.posY;
                    if (rise > 1.26 + 0.6 * p.jumpBoost) continue;
                    double dx = gap(p.posX, x, x + 1.0);
                    double dz = gap(p.posZ, z, z + 1.0);
                    double d = Math.sqrt(dx * dx + dz * dz);
                    double allowed = config.reach + (rise < 0 ? Math.min(3.0, -rise * 0.45) : -rise * 0.9);
                    if (d > allowed) continue;
                    double v = medium ? cellValue(x, y, z, x + 0.5, y + 0.2, z + 0.5, false)
                            : cellValue(x, y, z, x + 0.5, top, z + 0.5, true);
                    if (Double.isNaN(v) || Double.isInfinite(v) || v >= n.h - 0.01) continue;
                    Target t = new Target();
                    t.x = x + 0.5;
                    t.z = z + 0.5;
                    t.y = top;
                    t.halfX = 0.5;
                    t.halfZ = 0.5;
                    t.value = v;
                    t.medium = medium;
                    out.add(t);
                }
            }
        }
        Collections.sort(out, new Comparator<Target>() {
            @Override
            public int compare(Target a, Target b) {
                return Double.compare(a.value, b.value);
            }
        });
        while (out.size() > config.maxTargets) out.remove(out.size() - 1);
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
        return out;
    }

    private static boolean finite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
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
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static double wrap(double deg) {
        double v = deg % 360.0;
        if (v > 180.0) v -= 360.0;
        if (v < -180.0) v += 360.0;
        return v;
    }

    private void simulate(FastPlayer p, int startTick, float yaw, int groundKeys, int runTicks, boolean jump, int airKeys,
                          int airHold, int minTicks, int cap, double floorY) {
        simulate(p, startTick, yaw, yaw, groundKeys, runTicks, jump, airKeys, airHold, minTicks, cap, floorY);
    }

    private void simulate(FastPlayer p, int startTick, float runYaw, float yaw, int groundKeys, int runTicks, boolean jump, int airKeys,
                          int airHold, int minTicks, int cap, double floorY) {
        long t0 = System.nanoTime();
        boolean jumped = false;
        boolean left = !p.onGround && !special(p);
        int jumpAt = -1;
        int air = 0;
        int n = prefixLength;
        int counted = prefixLength;
        startTick += prefixLength;
        prefixLength = 0;
        lastGoal = false;
        lastEdge = -1;
        boolean crossed = false;
        result.macros++;
        for (int i = 0; i < cap; i++) {
            int k;
            float facing = yaw;
            if (jump && !jumped && i >= runTicks && p.onGround) {
                k = groundKeys | FastMovement.JUMP;
                jumped = true;
                jumpAt = i;
            } else if (p.onGround || special(p)) {
                k = groundKeys;
                if (!jumped) facing = runYaw;
            } else {
                k = air < airHold ? airKeys : 0;
                air++;
                if (!jumped && jump) facing = runYaw;
            }
            p.yaw = facing;
            double beforeX = p.posX;
            double beforeZ = p.posZ;
            movement.world(worldAt(startTick + i));
            movement.tick(p, k);
            keyBuffer[n] = k;
            yawBuffer[n] = facing;
            n++;
            if (reached(p)) {
                lastGoal = true;
                break;
            }
            if (!crossed && p.posY <= watchY + 1.0e-9 && (jumped || left) && (p.motionY < 0.0 || p.onGround)) {
                crossed = true;
                crossX = beforeX;
                crossZ = beforeZ;
                crossTick = n;
            }
            if (!p.onGround && !left) {
                left = true;
                if (lastEdge < 0) lastEdge = i;
            }
            if (p.posY < floorY) break;
            if (stopInAir && i + 1 >= minTicks) break;
            boolean touching = contact(p);
            if (touching) {
                if (jump) {
                    if ((jumped && i > jumpAt) || (!jumped && left)) break;
                } else if (minTicks > 0) {
                    if (i + 1 >= minTicks) break;
                } else if (left || i + 1 >= config.walkCap) {
                    break;
                }
            }
        }
        result.sims += n - counted;
        if (!crossed) {
            crossX = p.posX;
            crossZ = p.posZ;
            crossTick = -1;
        }
        watchY = Double.NaN;
        lastLength = n;
        result.nanosShoot += System.nanoTime() - t0;
    }

    private boolean backUp(FastPlayer p, int startTick, float yaw, int ticks) {
        long t0 = System.nanoTime();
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
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        float[] headings = runHeadings(aim);
        for (float runYaw : headings) {
            for (int back : config.backs) {
                p.copyFrom(s);
                if (!backUp(p, n.ticks, runYaw + 180.0f, back)) break;
                simulate(p, n.ticks, runYaw, RUN, 0, false, RUN, 99, 0, config.hopCap, floorY);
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
        c.f = ticks + config.weight * h;
        open.add(c);
        result.pushed++;
        result.nanosQueue += System.nanoTime() - q0;
        return c;
    }

    private void nearMiss(Node parent, double miss) {
        if (miss > config.nearMiss) return;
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
        c.budgetNanos = config.landNanos;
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
        result.sims += fixed.replays * keys.length;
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
        double floorY = s.posY - 12.0;
        boolean grounded = s.onGround;
        boolean inMedium = !grounded && special(s);
        FastPlayer p = scratch;
        for (Target t : list) {
            if (bestTicks <= n.ticks + 1) return;
            double tx = t.x - s.posX;
            double tz = t.z - s.posZ;
            double dist = Math.sqrt(tx * tx + tz * tz);
            if (dist < 1.0e-4) continue;
            float aim = yawToward(tx, tz);
            if (inMedium) {
                mediumMoves(n, aim, floorY);
                continue;
            }
            p.copyFrom(s);
            simulate(p, n.ticks, aim, RUN, 0, false, RUN, 99, 0, config.hopCap, floorY);
            int edge = lastEdge;
            int walked = lastLength;
            push(n, p);
            if (t.goal && grounded && Math.abs(s.posY - t.y) < 1.0e-3 && dist < 3.0) {
                p.copyFrom(s);
                simulate(p, n.ticks, aim, FastMovement.W, 0, false, FastMovement.W, 99, 20, 20, floorY);
                push(n, p);
                p.copyFrom(s);
                simulate(p, n.ticks, aim, FastMovement.W | FastMovement.SNEAK, 0, false, FastMovement.W | FastMovement.SNEAK, 99, 30, 30, floorY);
                push(n, p);
            }
            if (!grounded) {
                for (int hold : config.releases) {
                    p.copyFrom(s);
                    simulate(p, n.ticks, aim, RUN, 0, false, RUN, hold, 0, config.hopCap, floorY);
                    push(n, p);
                }
                continue;
            }
            float[] headings = runHeadings(aim);
            targetHit = false;
            for (int hi = 0; hi < headings.length; hi++) {
                float runYaw = headings[hi];
                if (hi > 0) {
                    p.copyFrom(s);
                    simulate(p, n.ticks, runYaw, RUN, 0, false, RUN, 99, 0, config.hopCap, floorY);
                    edge = lastEdge;
                    walked = lastLength;
                    push(n, p);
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
                    if (bestTicks <= n.ticks + 1) return;
                }
            }
            if (!targetHit && config.backs.length > 0) {
                runUps(n, t, aim, dist, floorY);
                if (bestTicks <= n.ticks + 1) return;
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
            p.copyFrom(s);
            if (back > 0 && !backUp(p, n.ticks, runAim + 180.0f, back)) return;
            watchY = t.y;
            simulate(p, n.ticks, side ? runAim : yaw, yaw, RUN, run, true, RUN, 99, 0, config.hopCap + run, floorY);
            if (lastGoal) {
                push(n, p);
                return;
            }
            if (t.goal && result.expanded <= config.trace && result.expanded >= config.traceFrom) {
                result.trace.append(String.format(Locale.ROOT, "%n      shot back %d run %d runYaw %.1f yaw %.1f len %d -> %.3f %.3f %.3f g%s cross %.3f %.3f",
                        back, run, runAim, yaw, lastLength, p.posX, p.posY, p.posZ, p.onGround ? "1" : "0", crossX, crossZ));
            }
            if (t.goal && crossTick > 0) {
                nearMiss(n, Math.hypot(gap(crossX, region.min.x, region.max.x), gap(crossZ, region.min.z, region.max.z)));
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
        if (!inside && along > dist - (t.goal ? Math.max(t.halfX, t.halfZ) : 0.2)) {
            int[] holds = t.goal ? new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11} : config.releases;
            for (int hold : holds) {
                p.copyFrom(s);
                if (back > 0 && !backUp(p, n.ticks, runAim + 180.0f, back)) return;
                simulate(p, n.ticks, side ? runAim : yaw, yaw, RUN, run, true, RUN, hold, 0, config.hopCap + run, floorY);
                push(n, p);
                if (lastGoal) return;
            }
        }
    }

    private void mediumMoves(Node n, float aim, double floorY) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        int[] keys = {RUN, RUN | FastMovement.JUMP, FastMovement.W | FastMovement.SNEAK};
        int[] holds = {2, 5, 10, 20};
        for (int k : keys) {
            for (int hold : holds) {
                p.copyFrom(s);
                simulate(p, n.ticks, aim, k, 0, false, k & ~FastMovement.JUMP, 99, hold, hold + config.hopCap, floorY);
                push(n, p);
                if (bestTicks <= n.ticks + 1) return;
            }
        }
    }

    private void climbMoves(Node n, double floorY) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        int[] wall = field.climbWall(new Vec3dCore(s.posX, s.posY, s.posZ));
        if (wall == null) return;
        float yaw = yawToward(wall[0], wall[1]);
        int[] holds = {2, 4, 6, 8, 10, 12, 15, 18, 22, 27, 33, 40};
        for (int hold : holds) {
            p.copyFrom(s);
            simulate(p, n.ticks, yaw, FastMovement.W, 0, false, RUN, 99, hold, hold + config.hopCap, floorY);
            push(n, p);
            if (bestTicks <= n.ticks + 1) return;
        }
    }

    private void fallback(Node n, double floorY, boolean grounded, boolean inMedium) {
        FastPlayer s = n.state;
        FastPlayer p = scratch;
        float base = Math.round(s.yaw / 45.0f) * 45.0f;
        boolean flying = !grounded && !inMedium;
        int[] holds = inMedium ? new int[]{2, 6, 14} : flying ? config.airHolds : new int[]{3};
        int[] keys = inMedium ? new int[]{RUN, RUN | FastMovement.JUMP} : new int[]{RUN};
        stopInAir = config.airNodes && (flying || (inMedium && config.airFromMedium)) && n.airDepth < config.airDepth;
        airParent = n.airDepth;
        for (int d = 0; d < 8; d++) {
            float yaw = base + d * 45.0f;
            for (int k : keys) {
                for (int hold : holds) {
                    p.copyFrom(s);
                    simulate(p, n.ticks, yaw, k, 0, false, k & ~FastMovement.JUMP, 99, hold, hold + config.hopCap, floorY);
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
                p.copyFrom(s);
                simulate(p, n.ticks, s.yaw, 0, 0, false, 0, 0, hold, hold + config.hopCap, floorY);
                push(n, p);
            }
        }
        stopInAir = false;
        if (grounded) {
            p.copyFrom(s);
            simulate(p, n.ticks, s.yaw, 0, 0, false, 0, 0, 2, 2 + config.hopCap, floorY);
            push(n, p);
            p.copyFrom(s);
            simulate(p, n.ticks, s.yaw, FastMovement.SNEAK, 0, false, 0, 0, 3, 3 + config.hopCap, floorY);
            push(n, p);
        }
    }
}

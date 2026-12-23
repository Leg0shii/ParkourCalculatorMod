package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class ExactRail implements ExactLookAhead {

    static final int NEAREST = 0;
    static final int AHEAD = 1;
    static final int EVEN = 2;
    static final int KINDS = 3;
    private static final double LUCK = 1.0;
    private static final double LEAST_LUCK = 0.02;
    private static final double BESIDE = 1.5;
    private static final double AROUND = 4.0;
    private static final double HEIGHT = 1.0e-5;
    private static final double FALL = 1.0e-3;
    private static final boolean WINDOW = !"false".equals(System.getProperty("pkc.rail.window"));
    private static final double LINE = 1.0e-6;
    private static final int SOON = 12;
    private static final double LAST = 1.0e3;
    private static final String LINES = System.getProperty("pkc.rail.lines", "closed");

    final ExactCase window;
    private final List<FastPlayer> path;
    private final int horizon;
    private final int less;
    private final int from;
    private final int to;
    private final int pad;
    List<FastPlayer> guide;
    private final double[] least = new double[ProofSearch.ANGLES];
    private final double[] dirX = new double[ProofSearch.ANGLES];
    private final double[] dirZ = new double[ProofSearch.ANGLES];

    ExactRail(FastWorld[] timeline, FastWorld world, List<FastPlayer> path, int from, int to, int less, BooleanSupplier stop) {
        this(timeline, world, path, from, to, less, stop, AROUND, null);
    }

    ExactRail(FastWorld[] timeline, FastWorld world, List<FastPlayer> path, int from, int to, int less, BooleanSupplier stop, double room, ExactCase known) {
        this.path = path;
        this.less = less;
        this.from = from;
        this.to = to;
        horizon = path.size() - 1 - less;
        FastWorld[] later = timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(from, timeline.length - 1), timeline.length);
        int down = to;
        while (down < path.size() - 1 && !path.get(down).onGround) down++;
        pad = down;
        FastPlayer end = path.get(pad);
        ProofSearch.Goal there = new ProofSearch.Goal(end.posX - BESIDE, end.posX + BESIDE, end.posZ - BESIDE, end.posZ + BESIDE, end.posY, ExactCase.GOAL_TOLERANCE);
        window = known != null ? known : !WINDOW ? null : new ExactCase(later, later == null ? world : later[0], path.get(from), there, pad - less - from, true, null, stop, () -> 0, frame(path.subList(from, pad + 1), there, room));
        for (int i = 0; i < least.length; i++) {
            double a = 2.0 * Math.PI * i / least.length;
            dirX[i] = StrictMath.cos(a);
            dirZ[i] = StrictMath.sin(a);
            least[i] = there.least(dirX[i], dirZ[i]) - HEIGHT;
        }
    }

    ExactRail(ExactCase whole, List<FastPlayer> path, int less) {
        this.path = path;
        this.less = less;
        from = 0;
        to = path.size() - 1;
        pad = to;
        horizon = whole.horizon;
        window = null;
    }

    static double[] frame(List<FastPlayer> path, ProofSearch.Goal goal, double room) {
        double[] frame = {goal.minX, goal.y, goal.minZ, goal.maxX, goal.y, goal.maxZ};
        for (FastPlayer q : path) {
            frame[0] = Math.min(frame[0], q.posX);
            frame[1] = Math.min(frame[1], q.posY);
            frame[2] = Math.min(frame[2], q.posZ);
            frame[3] = Math.max(frame[3], q.posX);
            frame[4] = Math.max(frame[4], q.posY);
            frame[5] = Math.max(frame[5], q.posZ);
        }
        for (int k = 0; k < 3; k++) {
            frame[k] = Math.floor(frame[k]) - room;
            frame[k + 3] = Math.ceil(frame[k + 3]) + room;
        }
        return frame;
    }

    ExactCase whole(FastWorld[] timeline, FastWorld world, ProofSearch.Goal goal) {
        double[] frame = frame(path, goal, AROUND);
        return new ExactCase(timeline, world, path.get(0), goal, horizon, frame);
    }

    double[][] clip(double wide, double rest, int early) {
        double[][] out = new double[horizon + 1][];
        for (int t = 0; t <= horizon; t++) {
            FastPlayer q = guide != null ? guide.get(t) : t <= from ? path.get(t) : t >= to - less ? path.get(t + less) : null;
            if (q != null) {
                double held = guide != null ? wide : rest;
                out[t] = new double[] {q.posX - held, q.posX + held, q.posZ - held, q.posZ + held};
            } else if (early >= 0) {
                double[] box = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
                for (int i = Math.max(0, t - early); i <= Math.min(path.size() - 1, t + less + early); i++) {
                    FastPlayer p = path.get(i);
                    box[0] = Math.min(box[0], p.posX - wide);
                    box[1] = Math.max(box[1], p.posX + wide);
                    box[2] = Math.min(box[2], p.posZ - wide);
                    box[3] = Math.max(box[3], p.posZ + wide);
                }
                out[t] = box;
            }
        }
        return out;
    }

    @Override
    public boolean always() {
        return true;
    }

    @Override
    public boolean swims() {
        return true;
    }

    @Override
    public boolean dead(ProofNode node, int ticksLeft) {
        int tick = horizon - ticksLeft;
        if (tick <= from) return off(node, path.get(tick));
        if (tick >= to - less) return off(node, path.get(tick + less));
        if (guide != null && off(node, guide.get(tick))) return true;
        if (window == null) return false;
        int left = pad - less - tick;
        if (window.liquids != null && window.liquids.possible(node, node.low, node.high, node.slow, node.fast, left)) return false;
        if (!window.map.alive(node.set, node.low, node.high, node.slow, node.fast, node.ground, left)) return true;
        if (left > SOON || node.fast > node.slow) return false;
        double[] lines = window.reach.ways(left, node.low, node.high, node.vy, node.ground);
        for (int i = 0; i < least.length; i++) {
            if (!ProofReach.possible(node.set, lines, dirX[i], dirZ[i], least[i])) return true;
        }
        return false;
    }

    void lead(ExactLearn walk, int kind, BooleanSupplier stop) {
        Deque<ExactLearn.Spot> open = new ArrayDeque<ExactLearn.Spot>();
        Set<ExactLearn.Spot> seen = Collections.newSetFromMap(new IdentityHashMap<ExactLearn.Spot, Boolean>());
        List<ExactLearn.Spot> spots = new ArrayList<ExactLearn.Spot>();
        open.add(walk.start);
        while (!open.isEmpty() && !stop.getAsBoolean()) {
            ExactLearn.Spot spot = open.poll();
            if (spot.edges == null) walk.expand(spot);
            spots.add(spot);
            for (ExactLearn.Edge edge : spot.edges) if (edge.to != null && seen.add(edge.to)) open.add(edge.to);
        }
        Set<ExactLearn.Edge> thin = LINES.equals("any") ? Collections.<ExactLearn.Edge>emptySet() : thin(spots);
        if (LINES.equals("closed")) for (ExactLearn.Edge edge : thin) edge.closed = true;
        for (ExactLearn.Spot spot : spots) {
            Map<ExactLearn.Edge, Double> away = new IdentityHashMap<ExactLearn.Edge, Double>();
            for (ExactLearn.Edge edge : spot.edges) {
                away.put(edge, edge.to == null ? -1.0 : away(edge, kind) + (thin.contains(edge) ? LAST : 0.0));
            }
            Arrays.sort(spot.edges, Comparator.comparingDouble(away::get));
        }
    }

    private static Set<ExactLearn.Edge> thin(List<ExactLearn.Spot> spots) {
        Set<ExactLearn.Edge> thin = Collections.newSetFromMap(new IdentityHashMap<ExactLearn.Edge, Boolean>());
        for (int i = spots.size() - 1; i >= 0; i--) {
            for (ExactLearn.Edge edge : spots.get(i).edges) {
                if (edge.to == null || edge.to.edges == null || edge.to.edges.length == 0) continue;
                boolean wide = false;
                for (ExactLearn.Edge next : edge.to.edges) wide |= !thin.contains(next) && !line(edge.all, next.all, 0) && !line(edge.all, next.all, 1);
                if (!wide) thin.add(edge);
            }
        }
        return thin;
    }

    private static boolean line(ExactLearn.Bunch now, ExactLearn.Bunch next, int axis) {
        if (!now.step.free(axis)) return false;
        double low = Math.max(Math.max(now.next[2 * axis], now.after[2 * axis]), Math.max(next.place[2 * axis], next.box[2 * axis]));
        double high = Math.min(Math.min(now.next[2 * axis + 1], now.after[2 * axis + 1]), Math.min(next.place[2 * axis + 1], next.box[2 * axis + 1]));
        return high - low < LINE;
    }

    ExactLearn.Order along(int kind, int lap) {
        ExactLearn.Order luck = ExactLandDecide.shuffled(kind + KINDS * lap);
        return (from, edge) -> lap == 0 ? away(edge, kind) : away(edge, kind) * (1.0 + LUCK * luck.cost(from, edge)) + LEAST_LUCK * luck.cost(from, edge);
    }

    ExactLearn.Order beside(double byX, double byZ) {
        return (start, edge) -> {
            int t = Math.min(edge.to.tick, path.size() - 1);
            double part = t <= from || t >= to ? 0.0 : Math.min(1.0, 4.0 * Math.min(t - from, to - t) / (to - from));
            FastPlayer p = path.get(Math.max(0, t - 1));
            FastPlayer q = path.get(t);
            return Math.abs(q.posY - edge.to.y) + Math.abs(q.motionY - edge.to.vy) + (q.onGround == edge.to.ground ? 0.0 : 0.2)
                    + 2.0 * Math.max(0.0, edge.all.off(p.posX + part * byX, p.posZ + part * byZ, q.posX + part * byX, q.posZ + part * byZ));
        };
    }

    private double away(ExactLearn.Edge edge, int kind) {
        int t = edge.to.tick;
        double least = Double.MAX_VALUE;
        if (guide != null) return away(edge, guide.get(t - 1), guide.get(t));
        int first = t >= to - less ? t + less : t;
        int last = t <= from ? t : t + less;
        if (kind == AHEAD) first = last;
        if (kind == EVEN && last > first) first = last = t + (int) Math.round(less * (t - from) / (double) (to - less - from));
        for (int i = Math.max(1, Math.min(first, last)); i <= Math.min(path.size() - 1, Math.max(first, last)); i++) {
            least = Math.min(least, away(edge, path.get(i - 1), path.get(i)));
        }
        return least;
    }

    private static double away(ExactLearn.Edge edge, FastPlayer p, FastPlayer q) {
        return Math.abs(q.posY - edge.to.y) + 3.0 * Math.abs(q.motionY - edge.to.vy) + (q.onGround == edge.to.ground ? 0.0 : 0.5)
                + 2.0 * Math.max(0.0, edge.all.off(p.posX, p.posZ, q.posX, q.posZ));
    }

    private static boolean off(ProofNode node, FastPlayer q) {
        return node.ground != q.onGround || q.posY < node.low - HEIGHT || q.posY > node.high + HEIGHT || q.motionY < node.slow - FALL || q.motionY > node.fast + FALL
                || node.set.support(1, 0, 0) < q.posX - BESIDE || -node.set.support(-1, 0, 0) > q.posX + BESIDE
                || node.set.support(0, 1, 0) < q.posZ - BESIDE || -node.set.support(0, -1, 0) > q.posZ + BESIDE;
    }
}

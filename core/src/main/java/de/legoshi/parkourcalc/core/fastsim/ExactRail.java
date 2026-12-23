package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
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
    private static final double BESIDE = 1.5;
    private static final double AROUND = 4.0;
    private static final double HEIGHT = 1.0e-5;
    private static final double FALL = 1.0e-3;
    private static final boolean WINDOW = !"false".equals(System.getProperty("pkc.rail.window"));

    final ExactCase window;
    private final List<FastPlayer> path;
    private final int horizon;
    private final int less;
    private final int from;
    private final int to;
    private final double[] least = new double[ProofSearch.ANGLES];
    private final double[] dirX = new double[ProofSearch.ANGLES];
    private final double[] dirZ = new double[ProofSearch.ANGLES];

    ExactRail(FastWorld[] timeline, FastWorld world, List<FastPlayer> path, int from, int to, int less, BooleanSupplier stop) {
        this.path = path;
        this.less = less;
        this.from = from;
        this.to = to;
        horizon = path.size() - 1 - less;
        FastWorld[] later = timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(from, timeline.length - 1), timeline.length);
        FastPlayer end = path.get(to);
        ProofSearch.Goal there = new ProofSearch.Goal(end.posX - BESIDE, end.posX + BESIDE, end.posZ - BESIDE, end.posZ + BESIDE, end.posY, ExactCase.GOAL_TOLERANCE);
        window = !WINDOW ? null : new ExactCase(later, later == null ? world : later[0], path.get(from), there, to - less - from, true, null, stop, () -> 0);
        for (int i = 0; i < least.length; i++) {
            double a = 2.0 * Math.PI * i / least.length;
            dirX[i] = StrictMath.cos(a);
            dirZ[i] = StrictMath.sin(a);
            least[i] = there.least(dirX[i], dirZ[i]) - HEIGHT;
        }
    }

    ExactCase whole(FastWorld[] timeline, FastWorld world, ProofSearch.Goal goal) {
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
            frame[k] = Math.floor(frame[k]) - AROUND;
            frame[k + 3] = Math.ceil(frame[k + 3]) + AROUND;
        }
        return new ExactCase(timeline, world, path.get(0), goal, horizon, frame);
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
        if (window == null) return false;
        int left = to - less - tick;
        if (window.liquids != null && window.liquids.possible(node, node.low, node.high, node.slow, node.fast, left)) return false;
        if (!window.map.alive(node.set, node.low, node.high, node.slow, node.fast, node.ground, left)) return true;
        if (node.fast > node.slow) return false;
        double[] lines = window.reach.ways(left, node.low, node.high, node.vy, node.ground);
        for (int i = 0; i < least.length; i++) {
            if (!ProofReach.possible(node.set, lines, dirX[i], dirZ[i], least[i])) return true;
        }
        return false;
    }

    void lead(ExactLearn walk, int kind, BooleanSupplier stop) {
        Deque<ExactLearn.Spot> open = new ArrayDeque<ExactLearn.Spot>();
        Set<ExactLearn.Spot> seen = Collections.newSetFromMap(new IdentityHashMap<ExactLearn.Spot, Boolean>());
        open.add(walk.start);
        while (!open.isEmpty() && !stop.getAsBoolean()) {
            ExactLearn.Spot spot = open.poll();
            if (spot.edges == null) walk.expand(spot);
            Map<ExactLearn.Edge, Double> away = new IdentityHashMap<ExactLearn.Edge, Double>();
            for (ExactLearn.Edge edge : spot.edges) {
                away.put(edge, edge.to == null ? -1.0 : away(edge, kind));
                if (edge.to != null && seen.add(edge.to)) open.add(edge.to);
            }
            Arrays.sort(spot.edges, Comparator.comparingDouble(away::get));
        }
    }

    ExactLearn.Order along(int kind) {
        return (from, edge) -> away(edge, kind);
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
        int first = t >= to - less ? t + less : t;
        int last = t <= from ? t : t + less;
        if (kind == AHEAD) first = last;
        if (kind == EVEN && last > first) first = last = t + (int) Math.round(less * (t - from) / (double) (to - less - from));
        for (int i = first; i <= last; i++) {
            FastPlayer p = path.get(i - 1);
            FastPlayer q = path.get(i);
            least = Math.min(least, Math.abs(q.posY - edge.to.y) + 3.0 * Math.abs(q.motionY - edge.to.vy) + (q.onGround == edge.to.ground ? 0.0 : 0.5)
                    + 2.0 * Math.max(0.0, edge.all.off(p.posX, p.posZ, q.posX, q.posZ)));
        }
        return least;
    }

    private static boolean off(ProofNode node, FastPlayer q) {
        return node.ground != q.onGround || q.posY < node.low - HEIGHT || q.posY > node.high + HEIGHT || q.motionY < node.slow - FALL || q.motionY > node.fast + FALL
                || node.set.support(1, 0, 0) < q.posX - BESIDE || -node.set.support(-1, 0, 0) > q.posX + BESIDE
                || node.set.support(0, 1, 0) < q.posZ - BESIDE || -node.set.support(0, -1, 0) > q.posZ + BESIDE;
    }
}

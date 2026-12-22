package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class RouteOrderFlight {

    static final double AHEAD = 4.9;
    private static final double BODY = WindowScene.BODY;
    private static final double SAME = 1.0e-6;
    private static final double INSIDE = 1.0e-3;
    private static final int ROUNDS = 30;
    private static final double BURIED = 5.0;
    private static final double DEEP = 0.05;
    private static final double STRAIGHT = 0.98;

    static final class Scene {
        final PlanMap map;
        private final Map<Long, List<double[]>> near = new HashMap<Long, List<double[]>>();

        private final Map<Double, List<double[]>> roofs = new ConcurrentHashMap<Double, List<double[]>>();

        Scene(PlanMap map) {
            this.map = map;
            for (double[] b : map.blocks) {
                for (int x = (int) Math.floor(b[0]); x <= Math.floor(b[1]); x++) {
                    for (int z = (int) Math.floor(b[2]); z <= Math.floor(b[3]); z++) {
                        near.computeIfAbsent(key(x, z), k -> new ArrayList<double[]>()).add(b);
                    }
                }
            }
        }

        private static long key(double x, double z) {
            return (long) Math.floor(x) << 32 ^ (int) Math.floor(z) & 0xffffffffL;
        }

        List<double[]> under(double feet) {
            return roofs.computeIfAbsent(feet, k -> {
                List<double[]> out = new ArrayList<double[]>();
                for (double[] b : map.blocks) {
                    if (Math.abs(b[4] - BODY - feet) < SAME) {
                        out.add(b);
                    }
                }
                return out;
            });
        }

        List<double[]> at(double x, double z) {
            return near.getOrDefault(key(x, z), new ArrayList<double[]>());
        }

        boolean solid(double x, double z, double low, double high) {
            for (double[] b : at(x, z)) {
                if (inside(b, x, z) && b[4] < high - SAME && b[5] > low + SAME) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean inside(double[] r, double x, double z) {
        return x > r[0] + SAME && x < r[1] - SAME && z > r[2] + SAME && z < r[3] - SAME;
    }

    private final Scene scene;
    private final PlanMap map;
    private final RouteOrderDual relax;
    private final int most;
    private final double[] y;
    private final double[] low;
    private final double[] high;
    private final List<List<double[]>> stands = new ArrayList<List<double[]>>();
    private final int[] hop;
    private final boolean[] jumps;
    private final Map<List<Object>, Integer> sides = new HashMap<List<Object>, Integer>();
    private int n;
    private double worst;
    long solved;

    RouteOrderFlight(Scene scene, int most) {
        this.scene = scene;
        this.map = scene.map;
        this.most = most;
        this.relax = new RouteOrderDual(most + 1);
        this.y = new double[most + 2];
        this.low = new double[most + 2];
        this.high = new double[most + 2];
        this.hop = new int[most + 2];
        this.jumps = new boolean[most + 2];
        for (int i = 0; i < most + 2; i++) {
            stands.add(null);
        }
    }

    private void tick(int k, double nextY, double push, double slows, int leg) {
        y[k + 1] = nextY;
        low[k] = Math.min(y[k], nextY);
        high[k] = Math.max(y[k], nextY);
        relax.push[k] = push;
        relax.drag[k] = slows;
        hop[k] = leg;
        jumps[k] = false;
    }

    private void legs(List<RouteOrderLabel> chain, int from) {
        int number = 0;
        for (RouteOrderLabel to : chain) {
            number++;
            RouteOrderLabel at = to.before;
            int k = at.tick - from;
            y[k] = at.surface < 0 ? map.origin.posY : map.surfaces[at.surface].height;
            double slip = at.surface < 0 ? 1.0 : map.surfaces[at.surface].slipperiness;
            double push = at.surface < 0 ? PlanReach.AIR_PUSH : map.effects.push(slip);
            for (int i = 0; i < to.run; i++, k++) {
                stands.set(k, map.surfaces[at.surface].rects);
                tick(k, y[k], push, PlanReach.DRAG * slip, number);
            }
            PlanReach.Leg leg = to.leg;
            int end = to.tick - from;
            int left = k;
            PlanReach.Climb climb = leg.climb;
            int touch = climb == null ? Integer.MAX_VALUE : left + climb.touch - leg.leave;
            int enter = climb == null ? Integer.MAX_VALUE : left + climb.enter - leg.leave;
            int release = climb == null ? Integer.MAX_VALUE : left + climb.release - leg.leave;
            double caught = climb == null ? 0.0 : PlanReach.height(climb.height, map);
            double vy = at.surface < 0 ? map.origin.motionY : leg.exit == WindowContact.Exit.JUMP ? map.effects.jump : at.bounce > 0.0 ? at.bounce : PlanReach.RESTING;
            boolean bumped = false;
            for (; k < end; k++) {
                double move = PlanReach.settled(vy);
                move = leg.brushes(k - left + leg.leave) ? -PlanReach.SLIDE : move;
                double next = y[k] + move;
                if (k >= enter && k < touch) {
                    next = y[k] + (caught - y[k]) / (touch - k);
                } else if (k >= touch && k <= release) {
                    next = (k == touch ? caught : y[k]) + PlanReach.CLIMB;
                    move = PlanReach.CLIMB;
                } else if (leg.bumped() && !bumped && next > leg.roof) {
                    stands.set(k, scene.under(leg.roof));
                    next = leg.roof;
                    move = 0.0;
                    bumped = true;
                }
                if (k == touch) {
                    y[k] = caught;
                    stands.set(k, Collections.singletonList(map.ladders[climb.ladder].strip()));
                } else if (k > touch && k <= release) {
                    stands.set(k, Collections.singletonList(map.ladders[climb.ladder].strip()));
                }
                if (k == end - 1) {
                    next = map.surfaces[to.surface].height;
                }
                boolean first = k == left && at.surface >= 0;
                tick(k, next, first ? leg.exit == WindowContact.Exit.JUMP ? STRAIGHT * push + PlanReach.SPRINT_JUMP : push : PlanReach.AIR_PUSH, first ? PlanReach.DRAG * slip : PlanReach.DRAG, number);
                if (k == touch - 1 || k >= touch && k < release) {
                    relax.drag[k] = k == touch - 1 ? 0.0 : PlanReach.DRAG;
                }
                jumps[k] = first && leg.exit == WindowContact.Exit.JUMP;
                if (leg.exit == WindowContact.Exit.STEP && first) {
                    low[k] = Math.max(y[k], next);
                }
                vy = PlanReach.falling(move);
            }
            stands.set(end - 1, leg.floor >= 0 ? map.surfaces[leg.floor].rects : leg.exit == WindowContact.Exit.STEP ? null : map.surfaces[to.surface].rects);
            if (leg.floor >= 0 || leg.exit == WindowContact.Exit.STEP) {
                stands.set(end, map.surfaces[to.surface].rects);
                low[end - 1] = Math.max(y[end - 1], y[end]);
            }
        }
    }

    boolean solve(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        List<RouteOrderLabel> chain = label.chain();
        if (hops < chain.size()) {
            chain = chain.subList(chain.size() - hops, chain.size());
        }
        RouteOrderLabel anchor = chain.get(0).before;
        RouteOrderLabel known = label.before.x == null ? anchor : label.before;
        int from = anchor.tick;
        n = label.tick - from;
        if (n > this.most) {
            return false;
        }
        for (int i = 0; i <= n + 1; i++) {
            stands.set(i, null);
        }
        sides.clear();
        relax.begin(n);
        legs(chain, from);
        if (goal != null) {
            stands.set(n, goal);
        }
        low[n] = y[n];
        high[n] = y[n];
        for (int t = 1; t <= n; t++) {
            if (stands.get(t) != null && stands.get(t).size() == 1) {
                double[] rect = stands.get(t).get(0);
                bound(t, 0, INSIDE - rect[0]);
                bound(t, 1, rect[1] - INSIDE);
                bound(t, 2, INSIDE - rect[2]);
                bound(t, 3, rect[3] - INSIDE);
            }
        }
        double x = known.x[from];
        double z = known.z[from];
        double moveX = anchor.before == null ? anchor.moveX : anchor.moves(known, 0);
        double moveZ = anchor.before == null ? anchor.moveZ : anchor.moves(known, 1);
        relax.freeX[0] = x;
        relax.freeZ[0] = z;
        for (int t = 0; t < n; t++) {
            moveX *= t == 0 ? 1.0 : relax.drag[t - 1];
            moveZ *= t == 0 ? 1.0 : relax.drag[t - 1];
            x += moveX;
            z += moveZ;
            relax.freeX[t + 1] = x;
            relax.freeZ[t + 1] = z;
        }
        label.miss = settle(wishX, wishZ, most);
        if (label.miss > most) {
            return false;
        }
        keep(label, known, from);
        return true;
    }

    private double settle(double wishX, double wishZ, double most) {
        double miss = 0.0;
        boolean open = true;
        for (int round = 0; round < ROUNDS && open; round++) {
            solved++;
            miss = relax.solve(wishX, wishZ, AHEAD);
            if (miss > 9.0 * most) {
                break;
            }
            open = rows();
        }
        return open ? miss + worst * worst : miss;
    }

    double nudge(double[] offX, double[] offZ, int until, double wishX, double wishZ, double most) {
        for (int t = 1; t <= n; t++) {
            relax.freeX[t] += offX[Math.min(t, until)];
            relax.freeZ[t] += offZ[Math.min(t, until)];
        }
        return settle(wishX, wishZ, most);
    }

    int ticks() {
        return n;
    }

    boolean jumps(int k) {
        return jumps[k];
    }

    double height(int k) {
        return y[k];
    }

    double placeX(int k) {
        return relax.placeX[k];
    }

    double placeZ(int k) {
        return relax.placeZ[k];
    }

    double thrustX(int k) {
        return relax.thrustX[k];
    }

    double thrustZ(int k) {
        return relax.thrustZ[k];
    }

    private void keep(RouteOrderLabel label, RouteOrderLabel known, int from) {
        label.x = Arrays.copyOf(known.x, label.tick + 1);
        label.z = Arrays.copyOf(known.z, label.tick + 1);
        System.arraycopy(relax.placeX, 0, label.x, from, n + 1);
        System.arraycopy(relax.placeZ, 0, label.z, from, n + 1);
        label.drag = relax.drag[n - 1];
        label.moveX = relax.drag[n - 1] * (relax.placeX[n] - relax.placeX[n - 1]);
        label.moveZ = relax.drag[n - 1] * (relax.placeZ[n] - relax.placeZ[n - 1]);
    }

    String text() {
        StringBuilder out = new StringBuilder();
        for (int t = 0; t <= n; t++) {
            out.append(String.format(Locale.ROOT, "%n        %3d y %.3f at %.3f %.3f push %.2f", t, y[t], relax.placeX[t], relax.placeZ[t], t < n ? Math.hypot(relax.thrustX[t], relax.thrustZ[t]) : 0.0));
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                double limit = relax.bound(t, side);
                out.append(limit < 1.0e8 ? String.format(Locale.ROOT, " %s %.3f", new String[]{"x>", "x<", "z>", "z<"}[side], (side & 1) == 0 ? -limit : limit) : "");
            }
        }
        return out.toString();
    }

    private boolean rows() {
        boolean more = false;
        worst = 0.0;
        for (int t = 1; t <= n; t++) {
            double x = relax.placeX[t];
            double z = relax.placeZ[t];
            double[] rect = stands.get(t) == null ? null : nearest(stands.get(t), x, z);
            if (rect != null) {
                boolean added = x < rect[0] && bound(t, 0, INSIDE - rect[0]);
                added |= x > rect[1] && bound(t, 1, rect[1] - INSIDE);
                added |= z < rect[2] && bound(t, 2, INSIDE - rect[2]);
                added |= z > rect[3] && bound(t, 3, rect[3] - INSIDE);
                if (added) {
                    worst = Math.max(worst, off(rect, x, z));
                    more = true;
                    continue;
                }
            }
            double from = t < n ? low[t] : y[n];
            double to = (t < n ? high[t] : y[n]) + BODY;
            for (double[] b : scene.at(x, z)) {
                if (inside(b, x, z) && b[4] < to - SAME && b[5] > from + SAME) {
                    more |= out(t, b, x, z);
                    break;
                }
            }
        }
        return more;
    }

    private boolean bound(int tick, int side, double limit) {
        if (relax.bound(tick, side) <= limit + SAME) {
            return false;
        }
        relax.row(tick, side, limit);
        return true;
    }

    private static double off(double[] r, double x, double z) {
        return Math.hypot(Math.max(0.0, Math.max(r[0] - x, x - r[1])), Math.max(0.0, Math.max(r[2] - z, z - r[3])));
    }

    private static double[] nearest(List<double[]> rects, double x, double z) {
        double[] best = null;
        double least = Double.MAX_VALUE;
        for (double[] r : rects) {
            if (x >= r[0] && x <= r[1] && z >= r[2] && z <= r[3]) {
                return null;
            }
            double off = off(r, x, z);
            if (off < least) {
                least = off;
                best = r;
            }
        }
        return best;
    }

    private static double face(double[] b, int side) {
        return side == 0 ? b[1] : side == 1 ? b[0] : side == 2 ? b[3] : b[2];
    }

    private boolean out(int tick, double[] b, double x, double z) {
        List<Object> key = Arrays.<Object>asList(System.identityHashCode(b), hop[Math.min(tick, n - 1)]);
        Integer side = sides.get(key);
        if (side == null) {
            side = side(tick, b);
            sides.put(key, side);
        }
        double face = face(b, side);
        double deep = side < 2 ? Math.abs(face - x) : Math.abs(face - z);
        double limit = (side & 1) == 0 ? -(face + SAME) : face - SAME;
        if (deep < INSIDE || !bound(tick, side, limit)) {
            return false;
        }
        worst = Math.max(worst, deep);
        return true;
    }

    private int side(int tick, double[] b) {
        double[] cost = new double[4];
        int leg = hop[Math.min(tick, n - 1)];
        for (int t = tick; t <= n && hop[Math.min(t, n - 1)] == leg; t++) {
            double from = t < n ? low[t] : y[n];
            double to = (t < n ? high[t] : y[n]) + BODY;
            double x = relax.placeX[t];
            double z = relax.placeZ[t];
            if (!inside(b, x, z) || b[4] >= to - SAME || b[5] <= from + SAME) {
                break;
            }
            for (int side = 0; side < 4; side++) {
                double face = face(b, side) + ((side & 1) == 0 ? DEEP : -DEEP) * 0.1;
                boolean buried = scene.solid(side < 2 ? face : x, side < 2 ? z : face, from, to);
                cost[side] = Math.max(cost[side], Math.abs(face - (side < 2 ? x : z)) + (buried ? BURIED : 0.0));
            }
        }
        int best = 0;
        for (int side = 1; side < 4; side++) {
            best = cost[side] < cost[best] ? side : best;
        }
        return best;
    }
}

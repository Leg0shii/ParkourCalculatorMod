package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class HopPath {

    private static final int WEST = 0;
    private static final int EAST = 1;
    private static final int NORTH = 2;
    private static final int SOUTH = 3;
    private static final double MOST_ROOM = 0.02;
    private static final double ENOUGH = 0.004;
    private static final double LEAST = 2.0e-7;
    private static final double KEPT = 0.3;
    private static final double FINE = 1.0e-8;
    private static final double TINY = 1.0e-9;
    private static final double OUTSIDE = 1.0e-6;
    private static final double DEEP = 0.05;
    private static final int MOST_WAYS = 60;
    private static final int LEANS = 2;
    private static final double SLANT = 45.0;
    private static final int CLAMPS = 4;
    private static final double LADDER = MovementRules.LADDER_SPEED;
    private static final int LANDINGS = 6;

    private static final class Way {
        private final HopSides sides;
        private final double hope;

        private Way(HopSides sides, double hope) {
            this.sides = sides;
            this.hope = hope;
        }
    }

    private static final class Hit {
        private final int tick;
        private final double[] rect;
        private final boolean here;

        private Hit(int tick, double[] rect, boolean here) {
            this.tick = tick;
            this.rect = rect;
            this.here = here;
        }
    }

    interface Landed {
        void at(int[] keys, float[] yaws, FastPlayer end);
    }

    private final IntFunction<HopScene> scenes;
    private final FastPlayer start;
    private final HopGoal goal;
    private final BooleanSupplier stopped;
    private final HopDesk desk = new HopDesk();
    private final int[] keys = new int[HopDesk.MOST];
    private final float[] yaws = new float[HopDesk.MOST];
    private HopNode[] line;
    private int ticks;
    double miss;
    long solves;
    long landings;

    HopPath(IntFunction<HopScene> scenes, FastPlayer start, HopGoal goal, BooleanSupplier stopped) {
        this.scenes = scenes;
        this.start = start;
        this.goal = goal;
        this.stopped = stopped;
    }

    boolean opens(HopNode end, Landed landed) {
        line = end.line();
        ticks = end.tick;
        miss = Double.POSITIVE_INFINITY;
        PriorityQueue<Way> open = new PriorityQueue<Way>(Comparator.comparingDouble((Way way) -> way.hope));
        HopSides known = null;
        for (HopNode at = end.before; at != null && known == null; at = at.before) {
            known = at.sides;
        }
        open.add(new Way(known, 0.0));
        if (known != null) {
            open.add(new Way(null, 1.0));
        }
        boolean out = false;
        for (int ways = 0; !open.isEmpty() && !stopped.getAsBoolean(); ways++) {
            if (ways >= MOST_WAYS) {
                return true;
            }
            Way way = open.poll();
            dress(way.sides);
            if (Boolean.getBoolean("dbg")) System.out.println("way " + end.text() + " " + solve() + " m " + desk.margin + " hits " + hits().size() + " " + (hits().isEmpty() ? "" : hits().get(0).tick + java.util.Arrays.toString(hits().get(0).rect) + desk.at[0][hits().get(0).tick] + " " + desk.at[1][hits().get(0).tick]));
            dress(way.sides);
            if (!solve()) {
                miss = Math.min(miss, -desk.margin);
                continue;
            }
            List<Hit> hits = hits();
            if (!hits.isEmpty()) {
                split(way, hits, open);
                continue;
            }
            if (spread(way, open)) {
                continue;
            }
            miss = 0.0;
            end.sides = way.sides;
            if (landed == null) {
                return true;
            }
            out = true;
            if (lands(way.sides, landed)) {
                return true;
            }
        }
        return out;
    }

    private void dress(HopSides sides) {
        desk.clear(ticks);
        desk.at[0][0] = start.posX;
        desk.at[1][0] = start.posZ;
        desk.speed[0][0] = cut(start.motionX);
        desk.speed[1][0] = cut(start.motionZ);
        for (int i = 0; i < ticks; i++) {
            HopNode next = line[i + 1];
            desk.push[i] = next.push;
            desk.drag[i] = next.drag;
            if (next.over != null) {
                within(i, HopRects.hull(next.over));
            }
            if (next.into != null) {
                within(i + 1, HopRects.hull(next.into));
            }
            if (next.side >= 0) {
                int axis = next.side / 2;
                desk.pin[axis][i] = next.wall;
                desk.toward[axis][i] = next.side % 2 == 0 ? -1.0 : 1.0;
            }
        }
        for (HopSides at = sides; at != null; at = at.before) {
            int axis = at.side / 2;
            if (at.tick > 0 && desk.pin[axis][at.tick - 1] == desk.pin[axis][at.tick - 1]) {
                continue;
            }
            if (at.side % 2 == 0) {
                desk.high[axis][at.tick] = Math.min(desk.high[axis][at.tick], at.limit);
            } else {
                desk.low[axis][at.tick] = Math.max(desk.low[axis][at.tick], at.limit);
            }
        }
    }

    private static double cut(double v) {
        return Math.abs(v) < 0.005 ? 0.0 : v;
    }

    private void within(int i, double[] box) {
        desk.low[0][i] = Math.max(desk.low[0][i], box[0]);
        desk.high[0][i] = Math.min(desk.high[0][i], box[1]);
        desk.low[1][i] = Math.max(desk.low[1][i], box[2]);
        desk.high[1][i] = Math.min(desk.high[1][i], box[3]);
    }

    private boolean solve() {
        for (int round = 0; round < CLAMPS; round++) {
            if (!solveOnce()) {
                return false;
            }
            if (!clamps()) {
                return true;
            }
        }
        return true;
    }

    private boolean clamps() {
        boolean out = false;
        for (int i = 0; i < ticks; i++) {
            for (int axis = 0; axis < 2 && line[i + 1].clamps; axis++) {
                double w = desk.speed[axis][i] + desk.push[i] * desk.input[axis][i];
                double cap = Math.abs(w) > LADDER ? Math.signum(w) * LADDER : Double.NaN;
                out |= Double.compare(cap, desk.cap[axis][i]) != 0;
                desk.cap[axis][i] = cap;
            }
        }
        return out;
    }

    private boolean solveOnce() {
        solves++;
        for (int axis = 0; axis < 2; axis++) {
            if (desk.at[axis][0] < desk.low[axis][0] - TINY || desk.at[axis][0] > desk.high[axis][0] + TINY) {
                desk.margin = -DEEP;
                return false;
            }
            for (int i = 1; i <= ticks; i++) {
                if (desk.low[axis][i] > desk.high[axis][i]) {
                    desk.margin = -DEEP;
                    return false;
                }
            }
        }
        if (!desk.widest(MOST_ROOM, ENOUGH, LEAST)) {
            return false;
        }
        if (desk.margin != desk.margin) throw new IllegalStateException("nan " + line[ticks].text());
        double kept = desk.margin * KEPT;
        for (int i = 0; i < ticks; i++) {
            double x = desk.at[0][ticks] - desk.at[0][0];
            double z = desk.at[1][ticks] - desk.at[1][0];
            double far = Math.max(TINY, Math.hypot(x, z));
            desk.aim[0][i] = x / far;
            desk.aim[1][i] = z / far;
        }
        for (int round = 0; round < LEANS; round++) {
            desk.lean(kept, FINE);
            for (int i = 0; i < ticks; i++) {
                double far = Math.max(TINY, Math.hypot(desk.input[0][i], desk.input[1][i]));
                desk.aim[0][i] = desk.input[0][i] / far;
                desk.aim[1][i] = desk.input[1][i] / far;
            }
        }
        return true;
    }

    private List<Hit> hits() {
        List<Hit> out = new ArrayList<Hit>();
        for (int i = 0; i < ticks; i++) {
            HopNode next = line[i + 1];
            HopScene scene = scenes.apply(i);
            double y0 = line[i].y;
            double y1 = next.y;
            Hit hit = null;
            if (next.kind != HopNode.Kind.STEP && y0 != y1) {
                hit = hit(i, scene.sweep(y0, y1), desk.at[0][i], desk.at[1][i], true);
            }
            double[][] body = scene.body(y1);
            hit = hit == null && next.side < 0 ? hit(i, body, desk.at[0][i + 1], desk.at[1][i], false) : hit;
            hit = hit == null ? hit(i, body, desk.at[0][i + 1], desk.at[1][i + 1], false) : hit;
            if (hit != null) {
                out.add(hit);
            } else if (!out.isEmpty()) {
                break;
            }
        }
        return out;
    }

    private Hit hit(int i, double[][] rects, double x, double z, boolean here) {
        for (double[] r : rects) {
            if (x > r[0] + TINY && x < r[1] - TINY && z > r[2] + TINY && z < r[3] - TINY) {
                return new Hit(i, r, here);
            }
        }
        return null;
    }

    private void split(Way way, List<Hit> hits, PriorityQueue<Way> open) {
        int n = hits.size();
        double[][] deep = new double[4][n + 1];
        for (int side = 0; side < 4; side++) {
            for (int k = 0; k < n; k++) {
                deep[side][k + 1] = deep[side][k] + deep(hits.get(k), side);
            }
            if (deep[side][n] < Double.POSITIVE_INFINITY) {
                open.add(new Way(past(way.sides, hits, 0, n, side), way.hope + deep[side][n]));
            }
        }
        for (int a = 0; a < 4; a++) {
            for (int b = 0; b < 4; b++) {
                for (int k = 1; k < n && a / 2 != b / 2; k++) {
                    double sum = deep[a][k] + deep[b][n] - deep[b][k];
                    if (sum < Double.POSITIVE_INFINITY) {
                        open.add(new Way(past(past(way.sides, hits, 0, k, a), hits, k, n, b), way.hope + sum));
                    }
                }
            }
        }
    }

    private double deep(Hit hit, int side) {
        int axis = side / 2;
        int i = axis == 0 && !hit.here ? hit.tick + 1 : hit.tick;
        double limit = limit(hit.rect, side);
        double sign = side % 2 == 0 ? 1.0 : -1.0;
        double[] box = line[i].shade.box();
        double best = side % 2 == 0 ? box[axis * 2] : box[axis * 2 + 1];
        if (sign * (best - limit) > TINY) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.max(0.0, sign * (desk.at[axis][i] - limit));
    }

    private static double limit(double[] rect, int side) {
        return rect[side];
    }

    private HopSides past(HopSides out, List<Hit> hits, int from, int to, int side) {
        for (int k = from; k < to; k++) {
            Hit hit = hits.get(k);
            double limit = limit(hit.rect, side);
            if (hit.here || side / 2 == 1) {
                out = new HopSides(out, hit.tick, side, limit);
            }
            if (!hit.here) {
                out = new HopSides(out, hit.tick + 1, side, limit);
            }
        }
        return out;
    }

    private boolean spread(Way way, PriorityQueue<Way> open) {
        for (int i = 0; i < ticks; i++) {
            HopNode next = line[i + 1];
            if (spread(way, open, next.over, i) || spread(way, open, next.into, i + 1)) {
                return true;
            }
        }
        return false;
    }

    private boolean spread(Way way, PriorityQueue<Way> open, double[][] rects, int i) {
        if (rects == null || rects.length < 2 || HopRects.holding(rects, desk.at[0][i], desk.at[1][i]) != null) {
            return false;
        }
        double[] at = {desk.at[0][i], desk.at[0][i], desk.at[1][i], desk.at[1][i]};
        double[] seen = line[i].shade.box();
        for (double[] r : rects) {
            if (HopRects.meet(r, seen) != null || i == 0) {
                HopSides sides = way.sides;
                for (int side = 0; side < 4; side++) {
                    sides = new HopSides(sides, i, side ^ 1, r[side]);
                }
                open.add(new Way(sides, way.hope + HopRects.gap(r, at)));
            }
        }
        return true;
    }

    private boolean lands(HopSides sides, Landed landed) {
        double[][] more = new double[2][ticks];
        for (int round = 0; round < LANDINGS && !stopped.getAsBoolean(); round++) {
            if (round > 0) {
                dress(sides);
                for (int axis = 0; axis < 2; axis++) {
                    System.arraycopy(more[axis], 0, desk.more[axis], 0, ticks);
                }
                if (!solve()) {
                    return false;
                }
            }
            landings++;
            write();
            FastPlayer p = start.copy();
            Movement189 movement = Movement189.on(scenes.apply(0).world);
            int right = 0;
            double x = p.posX;
            double z = p.posZ;
            double[] v = {desk.speed[0][0], desk.speed[1][0]};
            for (int i = 0; i < ticks; i++) {
                p.yaw = yaws[i];
                movement.world(scenes.apply(i).world);
                movement.tick(p, keys[i]);
                if (right == i && Math.abs(p.posY - line[i + 1].y) < OUTSIDE && p.onGround == line[i + 1].ground) {
                    right++;
                    double wx = p.posX - x;
                    double wz = p.posZ - z;
                    more[0][i] = wx - v[0] - desk.push[i] * desk.input[0][i];
                    more[1][i] = wz - v[1] - desk.push[i] * desk.input[1][i];
                    v[0] = cut(p.motionX);
                    v[1] = cut(p.motionZ);
                }
                else if (right == i && Boolean.getBoolean("dbg")) { System.out.println("LAND miss round " + round + " tick " + i + " " + line[i + 1].kind + " y " + p.posY + " want " + line[i + 1].y + " g " + p.onGround + " at " + p.posX + " " + p.posZ + " want " + desk.at[0][i + 1] + " " + desk.at[1][i + 1] + " m " + desk.margin); right = -1; }
                if (i == ticks - 1 && Boolean.getBoolean("dbg")) System.out.println("LAND end round " + round + " right " + right + " at " + p.posX + " " + p.posZ + " want " + desk.at[0][i + 1] + " " + desk.at[1][i + 1] + " m " + desk.margin);
                x = p.posX;
                z = p.posZ;
                if (goal.reached(p, scenes.apply(i).world)) {
                    landed.at(java.util.Arrays.copyOf(keys, i + 1), java.util.Arrays.copyOf(yaws, i + 1), p);
                    return true;
                }
            }
        }
        return false;
    }

    private void write() {
        double before = start.yaw;
        for (int i = 0; i < ticks; i++) {
            boolean jumps = line[i + 1].jumps;
            double yaw = Math.toDegrees(StrictMath.atan2(-desk.input[0][i], desk.input[1][i])) + (jumps ? 0.0 : SLANT);
            yaw = before + Math.IEEEremainder(yaw - before, 360.0);
            yaws[i] = (float) yaw;
            before = yaw;
            keys[i] = FastMovement.W | FastMovement.SPRINT | (jumps ? FastMovement.JUMP : FastMovement.A)
                    | (line[i + 1].holds ? FastMovement.SNEAK : 0);
        }
    }
}

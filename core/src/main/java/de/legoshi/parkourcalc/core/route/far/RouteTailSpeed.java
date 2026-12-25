package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.route.near.PlanReach;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteTailSpeed {

    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int LEAP = RUN | FastMovement.JUMP;
    private static final int SLANTED = RUN | FastMovement.A;
    private static final float SLANT = 45.0F;
    private static final double SAME = 0.01;
    private static final double LEAST = 1.0e-6;
    private static final double SIDEWAYS = 1.0 / 0.98;
    private static final double INSIDE = 0.001;
    private static final double DEEP = 1.0;
    private static final double SHORT = 10.0;
    private static final double JUMP = 0.42;
    private static final double BOOST = 0.1;
    private static final double WIDTH = 0.3;
    private static final double TALL = 1.8;
    private static final double CLEAR = 0.001;
    private static final int CAPS = 8;
    private static final double WEAK = 0.2;
    private static final int NONE = -1;
    private static final double HIGHEST_JUMP = 1.26;
    private static final int MOST_ASKED = 700;
    private static final int RUNG_ASKED = 6000;
    private static final int MOST_ROUNDS = 40;
    private static final double DEEPER = 0.02;
    private static final double MISSES = 10.0;
    private static final double STRUCK = 0.05;
    private static final int SLIDES = 8;
    private static final double SPRINTS = 1.3;
    private static final double WIDEST_ROUND = 1.6;
    private static final double COVER = 0.15;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;
    private static final int LONGEST = 160;
    private static final int LONGEST_FLIGHT = 60;
    private static final int LONGEST_RUN = 20;
    private static final int LONGEST_STAY = 2;
    private static final int LONGEST_STRIDE = 6;
    private static final double STOPS = 0.005;
    private static final double SOFTEST = 1.0e-7;
    private static final int LEVEL = 8;
    private static final double SLIVER = 0.02;
    private static final double FITS = 0.004;
    private static final double SLANT_NEAR = 0.25;
    private static final double[] BENT = {6.0, 2.0, 0.7, 0.2};
    private static final int BENDS = 700;
    private static final double BEND_NEAR = 0.01;
    private static final int MOST_FLOWN = 12;
    private static final int[] MORE = {0, 0, 0, 1, 1, 2, 3, 5, 8, 12};
    private static final double DRIFTS = 0.12;
    private static final double[] NARROW = {0.001, 0.004, 0.015, 0.001, 0.015, 0.001, 0.001, 0.001, 0.001, 0.001};
    private static final double[] MARGINS = {0.001, 0.004, 0.015, 0.004, 0.015, 0.015, 0.015, 0.015, 0.015, 0.015};
    private static final int MOST_LONGER = MORE.length - 1;

    private static final int GROUND = 0;
    private static final int JUMPS = 1;
    private static final int WALKS = 2;
    private static final int MOST_CEILINGS = 3;
    private static final int MOST_COLUMNS = 300;
    private static final int LOWERED_SHARE = 4;
    private static final double PAST = 0.05;
    private static final double OVERLAPS = 0.298;
    private static final double DROPS = 1.3;
    private static final double SPRINGS = 0.5;
    private static final double STEPS = 0.6;
    private static final double BESIDE = 0.35;
    private static final int AIR = 2;
    private static final int ASLANT = 3;
    private static final int FIRST = 4;
    private static final int FIRST_JUMP = 5;

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final AABB[] pads;
    private final BooleanSupplier stopped;
    private final Movement189 movement;
    private final Random random;
    private long most;
    private final double[][] push;
    private final double[][] drag;
    private double needed = Double.NEGATIVE_INFINITY;
    private double until = Double.POSITIVE_INFINITY;
    private int ticks;
    private final double[] onward;
    private final boolean aloft;
    private final int[] flownKeys = new int[LONGEST + 1];
    private final float[] flownYaws = new float[LONGEST + 1];
    private final double[] caps;
    private boolean lowered;
    private final List<List<AABB>> ceilings = new ArrayList<List<AABB>>();
    private AABB rung;
    private static final int MOST_PRESSED = 6;
    private static final double DEEPEST_PRESS = 0.45;
    private int press = -1;
    private static final double BESIDE_LOW = 0.9;
    private static final double PANEL = 0.3;
    private double[] beside;
    private int normalX;
    private AABB floor;
    private boolean slimy;
    private final boolean[] bounces;
    private boolean[] leaves;
    private int normalZ;
    double miss = Double.POSITIVE_INFINITY;
    double bound = Double.POSITIVE_INFINITY;
    int asked;
    int flown;
    private PlanLadder ladder;

    private final RouteTailDesk desk = new RouteTailDesk();

    static final class Arrival {
        final int[] keys;
        final float[] yaws;
        final FastPlayer player;

        Arrival(int[] keys, float[] yaws, FastPlayer player) {
            this.keys = keys;
            this.yaws = yaws;
            this.player = player;
        }
    }

    private final class Timing extends RouteTailCourse {
        final int[] kind;
        final boolean[] leaves;
        final boolean slants;
        final double inside;
        final double[] height;
        int[] ground;
        int[] flights;
        int runs;
        int longer;

        Timing(int all, int[] grounds, int[] flights, boolean slants, double inside) {
            super(RouteTailSpeed.this.desk, all, new double[]{origin.posX, origin.posZ}, new double[]{origin.motionX, origin.motionZ}, RouteTailSpeed.this.onward);
            this.inside = inside;
            this.kind = new int[all];
            this.slants = slants;
            this.height = heights(grounds, flights, all);
            this.leaves = new boolean[all + 1];
            int[] pad = new int[grounds.length];
            int t = 0;
            for (int i = 0; i < grounds.length; i++) {
                for (int g = 0; g < grounds[i]; g++, t++) {
                    kind[t] = GROUND;
                    within(t, pads[i]);
                }
                int takeoff = t;
                boolean walks = flights[grounds.length + i] >= WALKS;
                leaves[t] = walks;
                pad[i] = takeoff;
                if (bounces[i]) {
                    within(takeoff, springy(worlds.apply(0), pads[i]));
                }
                kind[t++] = walks || bounces[i] ? GROUND : i > 0 || !aloft ? JUMPS : origin.onGround ? GROUND : AIR;
                while (t < takeoff + flights[i]) {
                    kind[t++] = AIR;
                }
                if (walks) {
                    steps(takeoff, t, i, flights[grounds.length + i] - WALKS);
                    continue;
                }
                if (rung == null || i < grounds.length - 1) {
                    within(t - 1, floor != null && i == grounds.length - 1 ? floor : slimy && i == grounds.length - 1 || bounces[i + 1] ? overlapping(pads[i + 1]) : pads[i + 1]);
                }
                rises(takeoff, i);
            }
            if (rung == null) {
                within(all, pads[pads.length - 1]);
            } else {
                grabs(all);
            }
            int on = 0;
            for (int k = 0; k < all; k++) {
                while (on < pad.length - 1 && k >= pad[on] + flights[on]) {
                    on++;
                }
                pushes[k] = push[on][k == 0 ? kind[k] == JUMPS ? FIRST_JUMP : FIRST : kind[k] == AIR && slants ? ASLANT : kind[k]] * (slants && kind[k] != JUMPS && (k == 0 || kind[k] != AIR) ? SIDEWAYS : 1.0);
                drags[k] = drag[on][kind[k]];
            }
        }

        private void within(int t, AABB pad) {
            low[0][t] = Math.max(low[0][t], pad.min.x + inside);
            high[0][t] = Math.min(high[0][t], pad.max.x - inside);
            low[1][t] = Math.max(low[1][t], pad.min.z + inside);
            high[1][t] = Math.min(high[1][t], pad.max.z - inside);
        }

        private double[] heights(int[] grounds, int[] flights, int all) {
            double[] out = new double[all + 1];
            out[0] = origin.posY;
            int t = 0;
            for (int i = 0; i < grounds.length; i++) {
                for (int g = 0; g < grounds[i]; g++) {
                    out[++t] = pads[i].min.y;
                }
                boolean starts = i == 0 && aloft;
                double y = starts ? origin.posY : pads[i].min.y;
                double vy = rise(i, flights);
                double cap = cap(i, flights[grounds.length + i]);
                for (int f = 0; f < flights[i]; f++) {
                    boolean bumps = y + vy > cap;
                    if (bumps && flights[grounds.length + i] < 0) {
                        within(t, ceilings.get(i).get(-1 - flights[grounds.length + i]));
                    }
                    y = bumps ? cap : y + vy;
                    vy = falls(bumps ? 0.0 : vy);
                    out[++t] = f == flights[i] - 1 ? Math.max(y, pads[i + 1].min.y) : y;
                }
            }
            return out;
        }

        private double inside() {
            double[][] at = new double[2][kind.length + 1];
            double[] turn = new double[kind.length];
            for (int t = 0; t < turn.length; t++) {
                turn[t] = StrictMath.atan2(wz[t], wx[t]);
            }
            walks(turn, at, true);
            double sum = MISSES * Math.max(0.0, off - FITS);
            for (int t = 1; t <= kind.length; t++) {
                double[] box = hit(worlds.apply(t), at[0][t], height[t], at[1][t]);
                sum += box == null ? 0.0 : STRUCK + Math.min(Math.min(at[0][t] + WIDTH - box[0], box[3] - at[0][t] + WIDTH), Math.min(at[1][t] + WIDTH - box[2], box[5] - at[1][t] + WIDTH));
            }
            desk.work += kind.length;
            return sum;
        }

        private int[] strikes(double[][] at, double[][] boxes) {
            double[] turn = new double[kind.length];
            for (int t = 0; t < turn.length; t++) {
                turn[t] = StrictMath.atan2(wz[t], wx[t]);
            }
            walks(turn, at, true);
            int last = kind.length;
            for (int side = 0; beside != null && side < 4; side++) {
                int axis = side / 2;
                double wall = pressed(side);
                double from = axis == 0 ? rung.min.x : rung.min.z;
                double next = axis == 0 ? rung.min.z : rung.min.x;
                for (int t = Math.max(1, last - MOST_PRESSED); t <= last && wall == wall; t++) {
                    double across = at[1 - axis][t];
                    boolean along = at[axis][t - 1] > from && at[axis][t - 1] < from + 1.0 && across > next - WIDTH && across < next + 1.0 + WIDTH && height[t] >= rung.min.y - BESIDE_LOW && (height[t] < rung.max.y || hit(worlds.apply(t), at[0][t], height[t], at[1][t]) != null);
                    at[axis][t] = !along ? at[axis][t] : side % 2 == 0 ? Math.min(at[axis][t], wall) : Math.max(at[axis][t], wall);
                }
            }
            for (int t = 1; t <= last; t++) {
                boxes[t] = hit(worlds.apply(t), at[0][t], height[t], at[1][t]);
                boxes[t] = boxes[t] != null && presses(t, at) ? null : boxes[t];
                if (boxes[t] == null && boxes[t - 1] != null) {
                    return struck(boxes, t - 1);
                }
            }
            if (boxes[last] != null) {
                return struck(boxes, last);
            }
            for (int t = 1; t <= last; t++) {
                boxes[t] = corner(t, at);
                if (boxes[t] != null) {
                    return rung != null && t >= last - 1 ? new int[]{t, t, 1, 1} : new int[]{t, t, 1};
                }
            }
            return null;
        }

        private boolean presses(int t, double[][] at) {
            if (rung == null || t < kind.length - 1) {
                return false;
            }
            double x = normalX != 0 ? at[0][kind.length - 2] : at[0][t];
            double z = normalZ != 0 ? at[1][kind.length - 2] : at[1][t];
            return hit(worlds.apply(t), x, height[t], z) == null;
        }

        private double[] corner(int t, double[][] at) {
            boolean lands = kind[t - 1] == AIR && (t == kind.length || kind[t] != AIR);
            if (height[t] == height[t - 1] || rung == null && lands) {
                return null;
            }
            if (rung != null && t >= kind.length - 1) {
                double[] top = height[t] < height[t - 1] ? hit(worlds.apply(t), at[0][t - 1], height[t], at[1][t - 1]) : null;
                return top != null && top[4] <= height[t - 1] ? top : null;
            }
            if (lands) {
                return null;
            }
            double[] over = hit(worlds.apply(t), at[0][t - 1], height[t], at[1][t - 1]);
            return over != null ? over : hit(worlds.apply(t), at[0][t], height[t], at[1][t - 1]);
        }

        private int[] struck(double[][] boxes, int last) {
            int first = last;
            while (boxes[first - 1] != null) {
                first--;
            }
            int ends = first;
            while (ends < last && joins(boxes[ends], boxes[ends + 1])) {
                ends++;
            }
            return new int[]{first, ends};
        }

        private boolean joins(double[] a, double[] b) {
            boolean beside = a[0] < b[3] + CLEAR && b[0] < a[3] + CLEAR && a[2] < b[5] + CLEAR && b[2] < a[5] + CLEAR;
            return beside && a[1] < b[4] - CLEAR && b[1] < a[4] - CLEAR;
        }

        private List<Way> ways(int[] run, double[][] at, double[][] boxes, int deep) {
            List<Way> out = new ArrayList<Way>();
            Look was = new Look(this);
            boolean turns = run.length > 2;
            boolean falls = run.length > 3;
            boolean[] opens = sides(run[0], falls ? run[0] - 1 : run[0], boxes, at);
            boolean[] ends = falls ? opens : sides(run[1], run[1], boxes, at);
            int stride = rung != null ? 1 : Math.max(1, (run[1] - run[0] + 3) / 4);
            for (int a = 0; a < 4; a++) {
                for (int b = 0; b < 4; b++) {
                    if (!opens[a] || !ends[b] || a != b && a / 2 == b / 2) {
                        continue;
                    }
                    int first = a == b && !turns && rung == null ? -1 : a == b ? 0 : 1;
                    for (int later = first; later <= (a == b ? 0 : run[1] - run[0]) && !stops(); later += later < 0 ? 1 : stride) {
                        boolean slides = later < 0;
                        int k = run[0] + Math.max(0, later);
                        boolean open = !slides || touches(run[0], boxes[run[0]], a, at);
                        for (int t = slides ? run[0] + 1 : run[0]; t <= run[1]; t++) {
                            open &= past(falls || turns && a > 1 ? t - 1 : t, boxes[t], t < k ? a : b);
                        }
                        if (open && !turns) {
                            stays(run, boxes, a, b, at);
                        }
                        asked += open ? 1 : 0;
                        if (open && solve() <= FITS) {
                            Look look = new Look(this);
                            out.add(new Way(deep, look, look.moved(was)));
                        }
                        was.onto(this);
                    }
                }
            }
            out.sort((p, q) -> Double.compare(p.moved, q.moved));
            return out;
        }

        private boolean[] sides(int t, int where, double[][] boxes, double[][] at) {
            double[] box = boxes[t];
            double x = at[0][where];
            double z = at[1][where];
            FastWorld world = worlds.apply(t);
            boolean[] out = new boolean[4];
            boolean any = false;
            for (int k = 0; k < 4; k++) {
                double[] next = box;
                for (int through = 0; next != null && through < 3; through++) {
                    double nx = k == 0 ? next[0] - WIDTH - CLEAR : k == 1 ? next[3] + WIDTH + CLEAR : x;
                    double nz = k == 2 ? next[2] - WIDTH - CLEAR : k == 3 ? next[5] + WIDTH + CLEAR : z;
                    boolean near = Math.abs(nx - x) + Math.abs(nz - z) < WIDEST_ROUND;
                    next = near ? hit(world, nx, height[t], nz) : null;
                    out[k] = near && next == null;
                }
                any |= out[k];
            }
            if (!any) {
                out[side(t, boxes[t], x, z)] = true;
            }
            return out;
        }

        private int side(int t, double[] box, double x, double z) {
            FastWorld world = worlds.apply(t);
            double[] past = {x - (box[0] - WIDTH), box[3] + WIDTH - x, z - (box[2] - WIDTH), box[5] + WIDTH - z};
            int side = -1;
            for (int pass = 0; pass < 2 && side < 0; pass++) {
                for (int k = 0; k < 4; k++) {
                    double nx = k == 0 ? box[0] - WIDTH - CLEAR : k == 1 ? box[3] + WIDTH + CLEAR : x;
                    double nz = k == 2 ? box[2] - WIDTH - CLEAR : k == 3 ? box[5] + WIDTH + CLEAR : z;
                    if ((side < 0 || past[k] < past[side]) && (pass == 1 || hit(world, nx, height[t], nz) == null)) {
                        side = k;
                    }
                }
            }
            return side;
        }

        private void stays(int[] run, double[][] boxes, int a, int b, double[][] at) {
            int before = run[0] - 1;
            while (before > 0 && stays(before, boxes[run[0]], a, at)) {
                before--;
            }
            int after = run[1] + 1;
            while (after < kind.length && stays(after, boxes[run[1]], b, at)) {
                after++;
            }
        }

        private boolean touches(int t, double[] box, int side, double[][] at) {
            int axis = side / 2;
            double edge = side % 2 == 0 ? box[axis * 2] - WIDTH : box[axis * 2 + 3] + WIDTH;
            if (t < 2 || kind[t - 1] != AIR || t < kind.length && kind[t] != AIR || stops[axis][t] == stops[axis][t] || (side % 2 == 0 ? at[axis][t - 1] > edge : at[axis][t - 1] < edge)) {
                return false;
            }
            stops[axis][t] = edge;
            low[axis][t] = side % 2 == 0 ? edge : Double.NEGATIVE_INFINITY;
            high[axis][t] = side % 2 == 0 ? Double.POSITIVE_INFINITY : edge;
            if (t + 1 < kind.length) {
                pushes[t + 1] /= SPRINTS;
            }
            return true;
        }

        private boolean stays(int t, double[] box, int side, double[][] at) {
            double[] there = hit(worlds.apply(t), (box[0] + box[3]) / 2.0, height[t], (box[2] + box[5]) / 2.0);
            if (there == null || Math.abs(there[0] - box[0]) + Math.abs(there[3] - box[3]) + Math.abs(there[2] - box[2]) + Math.abs(there[5] - box[5]) > LEAST) {
                return false;
            }
            int axis = side / 2;
            double clear = held(axis, t) ? LEAST : CLEAR;
            double edge = side % 2 == 0 ? box[axis * 2] - WIDTH - clear : box[axis * 2 + 3] + WIDTH + clear;
            if (stops[axis][t] == stops[axis][t]) {
                return true;
            }
            if (side % 2 == 0 ? at[axis][t] > edge : at[axis][t] < edge) {
                return false;
            }
            if (side % 2 == 0) {
                high[axis][t] = Math.min(high[axis][t], edge);
            } else {
                low[axis][t] = Math.max(low[axis][t], edge);
            }
            return low[axis][t] <= high[axis][t];
        }

        private boolean held(int axis, int t) {
            for (int k = Math.max(0, t - SLIDES); k < t; k++) {
                if (stops[axis][k] == stops[axis][k]) {
                    return true;
                }
            }
            return false;
        }

        private boolean past(int t, double[] box, int side) {
            int axis = side / 2;
            if (side % 2 == 0) {
                double edge = box[axis * 2] - WIDTH - (held(axis, t) ? LEAST : CLEAR);
                if (stops[axis][t] <= edge + CLEAR) {
                    return true;
                }
                high[axis][t] = high[axis][t] > edge ? edge : high[axis][t] - FITS;
            } else {
                double edge = box[axis * 2 + 3] + WIDTH + (held(axis, t) ? LEAST : CLEAR);
                if (stops[axis][t] >= edge - CLEAR) {
                    return true;
                }
                low[axis][t] = low[axis][t] < edge ? edge : low[axis][t] + FITS;
            }
            return low[axis][t] <= high[axis][t];
        }

        private void grabs(int t) {
            if (beside == null) {
                besides(t);
            }
            double[] walls = {pressed(0), pressed(1), pressed(2), pressed(3)};
            AABB off = pads[pads.length - 2];
            low[0][t] = Math.max(low[0][t], walls[1] == walls[1] ? walls[1] - DEEPEST_PRESS : rung.min.x + Math.max(inside, off.min.x > rung.max.x ? DRIFTS : 0.0));
            high[0][t] = Math.min(high[0][t], walls[0] == walls[0] ? walls[0] + DEEPEST_PRESS : rung.max.x - Math.max(inside, off.max.x < rung.min.x ? DRIFTS : 0.0));
            low[1][t] = Math.max(low[1][t], walls[3] == walls[3] ? walls[3] - DEEPEST_PRESS : rung.min.z + Math.max(inside, off.min.z > rung.max.z ? DRIFTS : 0.0));
            high[1][t] = Math.min(high[1][t], walls[2] == walls[2] ? walls[2] + DEEPEST_PRESS : rung.max.z - Math.max(inside, off.max.z < rung.min.z ? DRIFTS : 0.0));
            if (press >= 0) {
                double wall = pressed(press);
                int axis = press / 2;
                low[axis][t] = press % 2 == 0 ? wall + LEAST : wall - DEEPEST_PRESS;
                high[axis][t] = press % 2 == 0 ? wall + DEEPEST_PRESS : wall - LEAST;
            }
        }

        private void steps(int takeoff, int lands, int i, int side) {
            AABB from = pads[i];
            AABB to = pads[i + 1];
            boolean up = to.min.y > from.min.y;
            within(up ? lands : lands - 1, to);
            int axis = side / 2;
            if (!up && side % 2 == 0) {
                low[axis][takeoff] = Math.max(low[axis][takeoff], (axis == 0 ? from.max.x : from.max.z) + LEAST);
            } else if (!up) {
                high[axis][takeoff] = Math.min(high[axis][takeoff], (axis == 0 ? from.min.x : from.min.z) - LEAST);
            }
        }

        private void rises(int takeoff, int i) {
            boolean starts = i == 0 && aloft;
            double up = pads[i + 1].min.y - (starts ? origin.posY : pads[i].min.y);
            if (up <= SAME || rung != null && i == pads.length - 2) {
                return;
            }
            Vec3dCore here = new Vec3dCore(origin.posX, origin.posY, origin.posZ);
            AABB from = starts ? new AABB(here, here) : pads[i];
            double[] gaps = {pads[i + 1].min.x - from.max.x, from.min.x - pads[i + 1].max.x, pads[i + 1].min.z - from.max.z, from.min.z - pads[i + 1].max.z};
            int side = 0;
            for (int k = 1; k < 4; k++) {
                side = gaps[k] > gaps[side] ? k : side;
            }
            for (int t = takeoff; t < kind.length && height[t + 1] < pads[i + 1].min.y && t < takeoff + LONGEST_FLIGHT; t++) {
                int axis = side / 2;
                if (side % 2 == 0) {
                    high[axis][t + 1] = Math.min(high[axis][t + 1], (axis == 0 ? pads[i + 1].min.x : pads[i + 1].min.z) - LEAST);
                } else {
                    low[axis][t + 1] = Math.max(low[axis][t + 1], (axis == 0 ? pads[i + 1].max.x : pads[i + 1].max.z) + LEAST);
                }
            }
        }

    }

    RouteTailSpeed(IntFunction<FastWorld> worlds, FastPlayer origin, List<AABB> places, int seed, long most, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.origin = origin;
        this.pads = new AABB[places.size()];
        for (int i = 0; i < pads.length; i++) {
            pads[i] = tight(worlds.apply(0), places.get(i));
        }
        AABB last = pads[pads.length - 1];
        this.onward = new double[]{(last.min.x + last.max.x) / 2.0 - origin.posX, (last.min.z + last.max.z) / 2.0 - origin.posZ};
        this.push = new double[pads.length][6];
        this.drag = new double[pads.length][3];
        this.caps = new double[pads.length - 1];
        this.bounces = new boolean[pads.length];
        this.most = most;
        this.stopped = stopped;
        this.movement = Movement189.on(worlds.apply(0));
        this.random = new Random(seed);
        this.aloft = !origin.onGround || origin.motionY > PlanReach.BOUNCE;
    }

    long work() {
        return desk.work;
    }

    RouteTailSpeed until(double until) {
        this.until = until;
        return this;
    }

    RouteTailSpeed against(PlanLadder ladder) {
        this.rung = pads[pads.length - 1];
        this.ladder = ladder;
        this.normalX = ladder.normalX;
        this.normalZ = ladder.normalZ;
        return this;
    }

    static AABB tight(FastWorld world, AABB pad) {
        double[] edges = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        if (pad.max.y > pad.min.y) {
            return pad;
        }
        int under = (int) Math.ceil(pad.min.y) - 1;
        for (int by = under - 1; by <= under; by++) {
            for (int bx = (int) Math.floor(pad.min.x - WIDTH); bx <= Math.floor(pad.max.x + WIDTH); bx++) {
                for (int bz = (int) Math.floor(pad.min.z - WIDTH); bz <= Math.floor(pad.max.z + WIDTH); bz++) {
                    carries(world.at(bx, by, bz), bx, by, bz, pad, edges);
                }
            }
        }
        if (edges[2] < edges[0]) {
            return pad;
        }
        return new AABB(new Vec3dCore(Math.max(pad.min.x, edges[0]), pad.min.y, Math.max(pad.min.z, edges[1])), new Vec3dCore(Math.min(pad.max.x, edges[2]), pad.max.y, Math.min(pad.max.z, edges[3])));
    }

    private static void carries(BlockKind kind, int bx, int by, int bz, AABB pad, double[] edges) {
        for (int b = 0; b < kind.boxCount * 6; b += 6) {
            double west = bx + kind.boxes[b] - WIDTH;
            double north = bz + kind.boxes[b + 2] - WIDTH;
            double east = bx + kind.boxes[b + 3] + WIDTH;
            double south = bz + kind.boxes[b + 5] + WIDTH;
            boolean meets = Math.min(east, pad.max.x) - Math.max(west, pad.min.x) > SLIVER && Math.min(south, pad.max.z) - Math.max(north, pad.min.z) > SLIVER;
            if (meets && Math.abs(by + kind.boxes[b + 4] - pad.min.y) < SAME) {
                edges[0] = Math.min(edges[0], west);
                edges[1] = Math.min(edges[1], north);
                edges[2] = Math.max(edges[2], east);
                edges[3] = Math.max(edges[3], south);
            }
        }
    }

    static AABB springy(FastWorld world, AABB pad) {
        int under = (int) Math.floor(pad.min.y - 0.2);
        double[] edges = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int x = (int) Math.floor(pad.min.x); x <= Math.floor(pad.max.x); x++) {
            for (int z = (int) Math.floor(pad.min.z); z <= Math.floor(pad.max.z); z++) {
                if (world.at(x, under, z).has(BlockKind.SLIME)) {
                    edges[0] = Math.min(edges[0], x);
                    edges[1] = Math.min(edges[1], z);
                    edges[2] = Math.max(edges[2], x + 1.0);
                    edges[3] = Math.max(edges[3], z + 1.0);
                }
            }
        }
        if (edges[0] > edges[2]) {
            return pad;
        }
        return new AABB(new Vec3dCore(Math.max(pad.min.x, edges[0]), pad.min.y, Math.max(pad.min.z, edges[1])), new Vec3dCore(Math.min(pad.max.x, edges[2]), pad.max.y, Math.min(pad.max.z, edges[3])));
    }

    private static AABB overlapping(AABB pad) {
        return new AABB(new Vec3dCore(pad.min.x - OVERLAPS, pad.min.y, pad.min.z - OVERLAPS), new Vec3dCore(pad.max.x + OVERLAPS, pad.max.y, pad.max.z + OVERLAPS));
    }

    RouteTailSpeed over(AABB floor) {
        this.floor = floor;
        return this;
    }

    RouteTailSpeed slimy(boolean slimy) {
        this.slimy = slimy;
        return this;
    }

    RouteTailSpeed bounces(int pad) {
        bounces[pad] = true;
        return this;
    }

    RouteTailSpeed springs(double bounce) {
        this.needed = bounce;
        return this;
    }

    private static double falls(double vy) {
        double next = (vy - GRAVITY) * DRAG;
        return Math.abs(next) < STOPS ? 0.0 : next;
    }

    private double rise(int i, int[] flights) {
        int leaps = flights.length / 2;
        if (i == 0 && aloft) {
            return origin.motionY;
        }
        if (!bounces[i]) {
            return flights[leaps + i] >= WALKS ? -GRAVITY * DRAG : jump();
        }
        double y = i == 1 && aloft ? origin.posY : pads[i - 1].min.y;
        double vy = rise(i - 1, flights);
        double cap = cap(i - 1, flights[leaps + i - 1]);
        for (int f = 1; f < flights[i - 1]; f++) {
            boolean bumps = y + vy > cap;
            y = bumps ? cap : y + vy;
            vy = falls(bumps ? 0.0 : vy);
        }
        return falls(-vy);
    }

    private double jump() {
        return JUMP + BOOST * origin.jumpBoost;
    }

    private List<int[]> flights() {
        int leaps = pads.length - 1;
        List<int[]> all = new ArrayList<int[]>();
        all.add(new int[2 * leaps]);
        if (!lowered) {
            ceilings.clear();
        }
        for (int i = 0; i < leaps; i++) {
            List<int[]> more = new ArrayList<int[]>();
            caps[i] = i == 0 && aloft || bounces[i] ? Double.POSITIVE_INFINITY : cap(i);
            if (!lowered) {
                ceilings.add(i == 0 && aloft || bounces[i] ? Collections.<AABB>emptyList() : ceilings(i));
            }
            for (int capped = lowered ? -ceilings.get(i).size() : 0; capped < (caps[i] < Double.POSITIVE_INFINITY ? 2 : 1); capped++) {
                for (int[] had : all) {
                    for (int t : passes(i, cap(i, capped), bounces[i] ? rise(i, had) : jump())) {
                        int[] one = had.clone();
                        one[i] = t;
                        one[leaps + i] = capped;
                        more.add(one);
                    }
                }
            }
            int walk = floor != null && i == leaps - 1 ? 0 : walks(i);
            double[] past = {pads[i + 1].max.x - pads[i].max.x, pads[i].min.x - pads[i + 1].min.x, pads[i + 1].max.z - pads[i].max.z, pads[i].min.z - pads[i + 1].min.z};
            boolean up = pads[i + 1].min.y > pads[i].min.y;
            for (int side = 0; walk > 0 && side < (up ? 1 : 4); side++) {
                for (int[] had : up || past[side] > PAST ? all : Collections.<int[]>emptyList()) {
                    int[] one = had.clone();
                    one[i] = walk;
                    one[leaps + i] = WALKS + side;
                    more.add(one);
                }
            }
            all = more;
        }
        if (lowered) {
            all.removeIf(one -> {
                boolean under = false;
                for (int i = 0; i < leaps; i++) {
                    under |= one[leaps + i] < 0;
                }
                return !under;
            });
        }
        return all;
    }

    private double cap(int i, int code) {
        return code < 0 ? ceilings.get(i).get(-1 - code).min.y - TALL : code == 1 ? caps[i] : Double.POSITIVE_INFINITY;
    }

    private List<AABB> ceilings(int i) {
        AABB from = pads[i];
        AABB to = pads[i + 1];
        double west = Math.min(from.min.x, to.min.x) - WIDTH;
        double east = Math.max(from.max.x, to.max.x) + WIDTH;
        double north = Math.min(from.min.z, to.min.z) - WIDTH;
        double south = Math.max(from.max.z, to.max.z) + WIDTH;
        double lowest = from.min.y + TALL;
        List<AABB> out = new ArrayList<AABB>();
        if ((east - west) * (south - north) > MOST_COLUMNS) {
            return out;
        }
        FastWorld world = worlds.apply(0);
        List<AABB> all = new ArrayList<AABB>();
        for (int x = (int) Math.floor(west); x <= Math.floor(east); x++) {
            for (int z = (int) Math.floor(north); z <= Math.floor(south); z++) {
                for (int y = (int) Math.floor(lowest); y <= Math.floor(lowest + HIGHEST_JUMP); y++) {
                    BlockKind kind = world.at(x, y, z);
                    for (int b = 0; b < kind.boxCount; b++) {
                        double bottom = y + kind.boxes[b * 6 + 1];
                        if (bottom >= lowest - SOFTEST && bottom < lowest + HIGHEST_JUMP) {
                            all.add(new AABB(new Vec3dCore(x + kind.boxes[b * 6], bottom, z + kind.boxes[b * 6 + 2]), new Vec3dCore(x + kind.boxes[b * 6 + 3], bottom, z + kind.boxes[b * 6 + 5])));
                        }
                    }
                }
            }
        }
        all.sort((a, b) -> Double.compare(apart(a, from), apart(b, from)));
        List<AABB> done = new ArrayList<AABB>();
        for (AABB one : all) {
            boolean had = false;
            for (AABB other : done) {
                had |= Math.abs(other.min.y - one.min.y) < LEAST && one.min.x >= other.min.x - LEAST && one.max.x <= other.max.x + LEAST && one.min.z >= other.min.z - LEAST && one.max.z <= other.max.z + LEAST;
            }
            if (had || out.size() == MOST_CEILINGS) {
                continue;
            }
            AABB wide = grown(one, all);
            done.add(wide);
            AABB under = new AABB(new Vec3dCore(wide.min.x - WIDTH + LEAST, wide.min.y, wide.min.z - WIDTH + LEAST), new Vec3dCore(wide.max.x + WIDTH - LEAST, wide.min.y, wide.max.z + WIDTH - LEAST));
            boolean partly = under.min.x > from.min.x || under.max.x < from.max.x || under.min.z > from.min.z || under.max.z < from.max.z;
            if (partly || Math.abs(under.min.y - TALL - caps[i]) > LEAST) {
                out.add(under);
            }
        }
        return out;
    }

    private double cap(int i) {
        double floor = pads[i].min.y;
        double least = Double.POSITIVE_INFINITY;
        FastWorld world = worlds.apply(0);
        for (int k = 0; k <= CAPS; k++) {
            double along = (double) k / CAPS;
            double x = (1.0 - along) * (pads[i].min.x + pads[i].max.x) / 2.0 + along * (pads[i + 1].min.x + pads[i + 1].max.x) / 2.0;
            double z = (1.0 - along) * (pads[i].min.z + pads[i].max.z) / 2.0 + along * (pads[i + 1].min.z + pads[i + 1].max.z) / 2.0;
            for (int by = (int) Math.floor(floor + TALL); by <= Math.floor(floor + TALL + HIGHEST_JUMP); by++) {
                BlockKind kind = world.at((int) Math.floor(x), by, (int) Math.floor(z));
                for (int b = 0; b < kind.boxCount; b++) {
                    double bottom = by + kind.boxes[b * 6 + 1];
                    least = bottom >= floor + TALL - SOFTEST && bottom < floor + TALL + HIGHEST_JUMP ? Math.min(least, bottom - TALL) : least;
                }
            }
        }
        return least;
    }

    private int walks(int i) {
        double up = pads[i + 1].min.y - pads[i].min.y;
        if (i == 0 && aloft || bounces[i] || rung != null && i == pads.length - 2 || Math.abs(up) <= SAME || up > STEPS || up < -DROPS || apart(pads[i], pads[i + 1]) > BESIDE) {
            return 0;
        }
        int ticks = 1;
        for (double y = 0.0, vy = -GRAVITY * DRAG; up < 0.0 && y + vy > up; ticks++) {
            y += vy;
            vy = falls(vy);
        }
        return ticks;
    }

    private static double apart(AABB a, AABB b) {
        double x = Math.max(0.0, Math.max(b.min.x - a.max.x, a.min.x - b.max.x));
        double z = Math.max(0.0, Math.max(b.min.z - a.max.z, a.min.z - b.max.z));
        return Math.sqrt(x * x + z * z);
    }

    private List<Integer> passes(int i, double cap, double rise) {
        boolean starts = i == 0 && aloft;
        boolean grabs = rung != null && i == pads.length - 2;
        double y = starts ? origin.posY : pads[i].min.y;
        double vy = starts ? origin.motionY : rise;
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; t < LONGEST_FLIGHT; t++) {
            boolean held = floor != null && i == pads.length - 2;
            boolean lands = !grabs && vy < 0.0 && y + vy <= pads[i + 1].min.y + (held ? LEAST : 0.0);
            if (lands && held) {
                return Math.abs(y + vy - pads[i + 1].min.y) < LEAST ? Collections.singletonList(t + 1) : Collections.<Integer>emptyList();
            }
            if (lands) {
                return y >= pads[i + 1].min.y ? Collections.singletonList(t) : Collections.<Integer>emptyList();
            }
            boolean bumps = y + vy > cap;
            y = bumps ? cap : y + vy;
            vy = falls(bumps ? 0.0 : vy);
            if (grabs && t > 1 && y >= rung.min.y && y < rung.max.y) {
                out.add(t);
            }
            if (grabs && vy < 0.0 && y < rung.min.y) {
                break;
            }
        }
        return out;
    }

    void landings(int count, Consumer<Arrival> found) {
        measures();
        int[] soonest = {Integer.MAX_VALUE};
        landed(count, arrival -> {
            soonest[0] = Math.min(soonest[0], arrival.keys.length);
            found.accept(arrival);
        });
        lowered = !stops() && lowers();
        if (lowered) {
            double had = until;
            until = Math.min(until, soonest[0] - 1.0);
            landed(count, arrival -> {
                if (arrival.keys.length < soonest[0]) {
                    soonest[0] = arrival.keys.length;
                    found.accept(arrival);
                }
            });
            until = had;
            lowered = false;
        }
    }

    private boolean lowers() {
        boolean any = false;
        for (List<AABB> over : ceilings) {
            any |= !over.isEmpty();
        }
        return any;
    }

    private void landed(int count, Consumer<Arrival> found) {
        List<int[]> all = flights();
        if (rung == null || all.isEmpty()) {
            landings(count, all, found);
            return;
        }
        besides(1);
        long whole = most;
        int landed = 0;
        for (int k = -1; k < 4 && landed < count; k++) {
            press = k;
            if (k < 0 || pressed(k) == pressed(k)) {
                most = desk.work + whole / 3;
                landed += landings(count, all, found);
            }
        }
        press = -1;
    }

    private int landings(int count, List<int[]> all, Consumer<Arrival> found) {
        int landed = 0;
        for (int pass = 0; pass < 2 && landed == 0 && !all.isEmpty(); pass++) {
            if (pass == 1 && bound > SLANT_NEAR) {
                break;
            }
            PriorityQueue<Timing> open = new PriorityQueue<Timing>((a, b) -> Integer.compare(a.kind.length, b.kind.length));
            for (int[] flights : all) {
                for (int[] ground : grounds(flights)) {
                    Timing soonest = stops() ? null : soonest(ground, flights, pass == 1);
                    if (soonest != null) {
                        soonest.flights = flights;
                        open.add(soonest);
                    }
                }
            }
            int enough = asked + (rung != null ? RUNG_ASKED : MOST_ASKED * (pads.length - 1)) / (lowered ? LOWERED_SHARE : 1);
            for (int tries = 0; tries < MOST_FLOWN && asked < enough && landed < count && !open.isEmpty() && (flown == 0 || !stops()); tries++) {
                Timing timing = open.poll();
                int had = flown;
                if (timing.kind.length > until) {
                    break;
                }
                Arrival arrival = lands(timing);
                if (arrival != null) {
                    landed++;
                    miss = 0.0;
                    found.accept(arrival);
                } else {
                    tries -= flown == had ? 1 : 0;
                    Timing next = timing.longer < MOST_LONGER ? longer(timing, timing.flights) : null;
                    if (next != null) {
                        next.flights = timing.flights;
                        open.add(next);
                    }
                }
            }
        }
        miss = Math.min(miss, Math.max(LEAST, bound));
        return landed;
    }

    private Timing longer(Timing timing, int[] flights) {
        int runs = timing.runs != NONE ? timing.runs : aloft ? timing.ground.length - 1 : 0;
        if (aloft && runs == 0 || bounces[runs]) {
            return null;
        }
        for (int longer = timing.longer + 1; longer <= MOST_LONGER; longer++) {
            int more = MORE[longer] - MORE[timing.longer];
            Timing next = timing(longer(timing.ground, runs, timing.ground[runs] + more), runs, flights, timing.slants, rung != null ? NARROW[longer] : MARGINS[longer]);
            next.longer = longer;
            if (next.kind.length > Math.min(until, LONGEST) || stops()) {
                return null;
            }
            if (off(next) <= FITS) {
                return next;
            }
        }
        return null;
    }

    private Timing soonest(int[] group, int[] flights, boolean slants) {
        int runs = group[group.length - 1];
        int[] ground = Arrays.copyOf(group, group.length - 1);
        int least = 0;
        for (int i = 0; i < ground.length; i++) {
            least += ground[i] + flights[i];
        }
        int longest = (int) Math.min(until, LONGEST) - least;
        if (runs == NONE) {
            Timing only = longest < 0 ? null : timing(ground, runs, flights, slants, INSIDE);
            return only != null && off(only) <= FITS ? only : null;
        }
        int low = flights[flights.length / 2] >= WALKS ? 0 : LONGEST_STAY + 1;
        int high = Math.min(LONGEST_RUN, longest);
        if (high < low) {
            return null;
        }
        Timing best = timing(longer(ground, runs, high), runs, flights, slants, INSIDE);
        if (off(best) > FITS) {
            return null;
        }
        while (low < high && !stops()) {
            int middle = (low + high) / 2;
            Timing half = timing(longer(ground, runs, middle), runs, flights, slants, INSIDE);
            if (off(half) <= FITS) {
                best = half;
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return best;
    }

    private Timing timing(int[] ground, int runs, int[] flights, boolean slants, double inside) {
        int all = 0;
        for (int i = 0; i < ground.length; i++) {
            all += ground[i] + flights[i];
        }
        Timing out = new Timing(all, ground, flights, slants, inside);
        out.ground = ground;
        out.runs = runs;
        return out;
    }

    private double off(Timing timing) {
        asked++;
        double off = timing.solve();
        bound = Math.min(bound, off);
        return off;
    }

    private static int[] longer(int[] ground, int runs, int ticks) {
        int[] out = ground.clone();
        out[runs] = ticks;
        return out;
    }

    private boolean stops() {
        return desk.work > most || stopped.getAsBoolean();
    }

    private List<int[]> grounds(int[] flights) {
        int leaps = pads.length - 1;
        int[] stays = new int[leaps];
        for (int i = 0; i < leaps; i++) {
            stays[i] = 1 + (bounces[i] ? 0 : i > 0 && flights[leaps + i - 1] >= WALKS ? LONGEST_STRIDE : LONGEST_STAY);
        }
        List<int[]> out = new ArrayList<int[]>();
        boolean strides = flights[leaps] >= WALKS;
        for (int runs = strides ? 0 : NONE; runs < (strides ? 1 : leaps); runs++) {
            if (runs >= 0 && bounces[runs]) {
                continue;
            }
            int codes = 1;
            for (int i = 0; i < leaps; i++) {
                codes *= i == runs ? 1 : stays[i];
            }
            for (int code = 0; code < codes; code++) {
                int[] one = new int[leaps + 1];
                int rest = code;
                for (int i = 0; i < leaps; i++) {
                    if (i != runs) {
                        one[i] = rest % stays[i];
                        rest /= stays[i];
                    }
                }
                one[leaps] = runs;
                if (!aloft || runs != 0 && one[0] == 0) {
                    out.add(one);
                }
            }
        }
        return out;
    }

    private void measures() {
        for (int pad = 0; pad < pads.length - 1; pad++) {
            boolean floats = pad == 0 && aloft;
            AABB top = pads[pad];
            BlockKind under = worlds.apply(0).at((int) Math.floor((top.min.x + top.max.x) / 2.0), (int) Math.floor(top.min.y - INSIDE), (int) Math.floor((top.min.z + top.max.z) / 2.0));
            movement.world(flat(under.boxCount > 0 ? under.slipperiness : 0.6F));
            FastPlayer stands = origin.copy();
            movement.setPosition(stands, 0.5, floats && !origin.onGround ? DROPS + 1.0 : 1.0, 0.5);
            stands.motionX = 0.0;
            stands.motionY = floats || bounces[pad] ? SPRINGS : -GRAVITY * DRAG;
            stands.motionZ = 0.0;
            stands.onGround = !floats || origin.onGround;
            stands.collidedHorizontally = false;
            stands.jumpTicks = 0;
            if (!floats && !bounces[pad]) {
                measure(stands.copy(), LEAP, pad, FIRST_JUMP, JUMPS);
            }
            measure(stands, RUN, pad, FIRST, stands.onGround ? GROUND : AIR);
            push[pad][GROUND] = push[pad][FIRST];
            if (!floats && !bounces[pad]) {
                measure(stands, RUN, pad, GROUND, GROUND);
                measure(stands, LEAP, pad, JUMPS, JUMPS);
            }
            measure(stands.copy(), RUN, pad, AIR, AIR);
            measure(stands, SLANTED, pad, ASLANT, AIR);
        }
    }

    private FastWorld flat(float slipperiness) {
        FastWorld out = new FastWorld(-LEVEL, 0, -LEVEL, LEVEL, LEVEL, LEVEL).play(worlds.apply(0).rules());
        BlockKind floor = BlockKind.of("stone", 0, slipperiness, new double[]{0.0, 0.0, 0.0, 1.0, 1.0, 1.0});
        for (int i = 0; i < (2 * LEVEL + 1) * (2 * LEVEL + 1); i++) {
            out.set(i % (2 * LEVEL + 1) - LEVEL, 0, i / (2 * LEVEL + 1) - LEVEL, floor);
        }
        return out;
    }

    private void measure(FastPlayer p, int key, int pad, int kind, int slows) {
        double before = p.posZ;
        double vz = Math.abs(p.motionZ) < STOPS ? 0.0 : p.motionZ;
        p.yaw = key == SLANTED ? SLANT : 0.0F;
        movement.tick(p, key);
        desk.work++;
        push[pad][kind] = p.posZ - before - vz;
        drag[pad][slows] = p.motionZ / (p.posZ - before);
    }

    private double pressed(int side) {
        boolean own = side == 0 ? normalX == 1 : side == 1 ? normalX == -1 : side == 2 ? normalZ == 1 : normalZ == -1;
        return own ? ladder.wall : beside == null ? Double.NaN : beside[side];
    }

    private void besides(int tick) {
        beside = new double[]{Double.NaN, Double.NaN, Double.NaN, Double.NaN};
        FastWorld world = worlds.apply(tick);
        int x = (int) Math.floor(rung.min.x + 0.5);
        int y = (int) Math.floor(rung.min.y);
        int z = (int) Math.floor(rung.min.z + 0.5);
        for (int side = 0; side < 4; side++) {
            int axis = side / 2;
            boolean ahead = side % 2 == 0;
            int way = ahead ? 1 : -1;
            double wall = covers(world.at(axis == 0 ? x + way : x, y, axis == 1 ? z + way : z), axis, ahead) ? ahead ? 1.0 : 0.0 : Double.NaN;
            BlockKind cell = world.at(x, y, z);
            for (int b = 0; b < cell.boxCount; b++) {
                double near = cell.boxes[b * 6 + 2 * axis];
                double far = cell.boxes[b * 6 + 2 * axis + 3];
                boolean panel = far - near < PANEL && covers(cell, b, axis);
                wall = panel && ahead && far > 1.0 - SAME ? near : panel && !ahead && near < SAME ? far : wall;
            }
            beside[side] = (axis == 0 ? x : z) + wall - way * (WIDTH + CLEAR);
        }
    }

    private static boolean covers(BlockKind kind, int axis, boolean ahead) {
        for (int b = 0; b < kind.boxCount; b++) {
            if (covers(kind, b, axis) && (ahead ? kind.boxes[b * 6 + 2 * axis] < SAME : kind.boxes[b * 6 + 2 * axis + 3] > 1.0 - SAME)) {
                return true;
            }
        }
        return false;
    }

    private static boolean covers(BlockKind kind, int b, int axis) {
        double[] q = kind.boxes;
        int other = 2 - 2 * axis;
        return q[b * 6 + other] < SAME && q[b * 6 + other + 3] > 1.0 - SAME && q[b * 6 + 1] < SAME && q[b * 6 + 4] > 1.0 - SAME;
    }

    private double[] hit(FastWorld world, double x, double y, double z) {
        double[] deepest = null;
        double most = SOFTEST;
        for (int bx = (int) Math.floor(x - WIDTH); bx <= Math.floor(x + WIDTH); bx++) {
            for (int bz = (int) Math.floor(z - WIDTH); bz <= Math.floor(z + WIDTH); bz++) {
                for (int by = (int) Math.floor(y) - 1; by <= Math.floor(y + TALL); by++) {
                    BlockKind kind = world.at(bx, by, bz);
                    for (int b = 0; b < kind.boxCount; b++) {
                        double[] q = Arrays.copyOfRange(kind.boxes, b * 6, b * 6 + 6);
                        double deep = Math.min(Math.min(x + WIDTH - bx - q[0], bx + q[3] - x + WIDTH), Math.min(z + WIDTH - bz - q[2], bz + q[5] - z + WIDTH));
                        boolean beside = by + q[1] < y + TALL - SOFTEST && by + q[4] > y + SOFTEST;
                        if (beside && deep > most) {
                            most = deep;
                            deepest = new double[]{bx + q[0], by + q[1], bz + q[2], bx + q[3], by + q[4], bz + q[5]};
                        }
                    }
                }
            }
        }
        return deepest;
    }

    private boolean clears(Timing timing) {
        PriorityQueue<Way> open = new PriorityQueue<Way>((p, q) -> Double.compare(p.moved, q.moved));
        double[][] at = new double[2][timing.kind.length + 1];
        timing.turns();
        open.add(new Way(0, new Look(timing), 0.0));
        for (int rounds = 0; !open.isEmpty() && rounds < MOST_ROUNDS && !stops(); rounds++) {
            Way next = open.poll();
            next.look.onto(timing);
            double[][] boxes = new double[timing.kind.length + 1][];
            int[] run = timing.strikes(at, boxes);
            if (run == null) {
                return true;
            }
            for (Way way : timing.ways(run, at, boxes, next.deep + 1)) {
                way.look.onto(timing);
                timing.turns();
                way.look = new Look(timing);
                way.moved = timing.inside() + DEEPER * way.deep;
                open.add(way);
            }
        }
        return false;
    }

    private static final class Look {
        final double[][] all;

        Look(Timing timing) {
            this.all = parts(timing);
            for (int i = 0; i < all.length; i++) {
                all[i] = all[i].clone();
            }
        }

        private static double[][] parts(Timing timing) {
            return new double[][]{timing.wx, timing.wz, timing.low[0], timing.low[1], timing.high[0], timing.high[1], timing.stops[0], timing.stops[1], timing.pushes};
        }

        void onto(Timing timing) {
            double[][] to = parts(timing);
            for (int i = 0; i < all.length; i++) {
                System.arraycopy(all[i], 0, to[i], 0, to[i].length);
            }
        }

        double moved(Look from) {
            double sum = 0.0;
            for (int t = 0; t < all[0].length; t++) {
                double x = all[0][t] - from.all[0][t];
                double z = all[1][t] - from.all[1][t];
                sum += x * x + z * z;
            }
            return sum;
        }
    }

    private static final class Way {
        final int deep;
        Look look;
        double moved;

        Way(int deep, Look look, double moved) {
            this.deep = deep;
            this.look = look;
            this.moved = moved;
        }
    }

    private Arrival lands(Timing timing) {
        if (!clears(timing)) {
            return null;
        }
        flown++;
        int[] keys = new int[timing.kind.length];
        float[] yaws = new float[keys.length];
        for (int t = 0; t < keys.length; t++) {
            boolean slants = timing.slants && timing.kind[t] != JUMPS;
            keys[t] = timing.kind[t] == JUMPS ? LEAP : slants ? SLANTED : RUN;
            yaws[t] = (float) Angles.deg(Math.atan2(-timing.wx[t], timing.wz[t])) + (slants ? SLANT : 0.0F);
        }
        FastPlayer p = origin.copy();
        leaves = timing.leaves;
        double least = again(p, keys, yaws);
        miss = Math.min(miss, Math.max(LEAST, least));
        if (least == 0.0) {
            return new Arrival(Arrays.copyOf(flownKeys, ticks), Arrays.copyOf(flownYaws, ticks), p);
        }
        if (timing.off > timing.inside + BEND_NEAR) {
            return null;
        }
        for (int i = 0; i < BENDS && least < SHORT / 2.0 && !stops(); i++) {
            float[] next = yaws.clone();
            int from = random.nextInt(next.length);
            int to = from + 1 + random.nextInt(next.length - from);
            float by = (float) (BENT[random.nextInt(BENT.length)] * random.nextGaussian());
            for (int t = from; t < to; t++) {
                next[t] += by;
            }
            p = origin.copy();
            double now = again(p, keys, next);
            if (now == 0.0) {
                return new Arrival(Arrays.copyOf(flownKeys, ticks), Arrays.copyOf(flownYaws, ticks), p);
            }
            if (now <= least) {
                least = now;
                yaws = next;
            }
        }
        miss = Math.min(miss, Math.max(LEAST, least));
        return null;
    }

    private double again(FastPlayer p, int[] keys, float[] yaws) {
        ticks = 0;
        int leap = aloft ? 1 : 0;
        boolean air = aloft;
        boolean step = false;
        double nearest = SHORT;
        double before = aloft ? away(p, pads[1]) : 0.0;
        boolean above = aloft && p.posY > pads[1].min.y + SAME;
        int leaps = pads.length - 1;
        for (int t = 0; t < LONGEST; t++) {
            int key = t < keys.length ? keys[t] : keys[keys.length - 1];
            float yaw = t < keys.length ? yaws[t] : yaws[keys.length - 1];
            boolean jumps = (key & FastMovement.JUMP) != 0;
            boolean walks = t < leaves.length && leaves[t];
            if ((jumps || walks) && (air || leap >= leaps || !p.onGround)) {
                return (leaps - leap) * SHORT + SHORT;
            }
            p.yaw = yaw;
            movement.world(worlds.apply(t));
            movement.tick(p, key);
            flownKeys[ticks] = key;
            flownYaws[ticks] = yaw;
            ticks++;
            desk.work++;
            if (jumps) {
                leap++;
                air = true;
                step = false;
                nearest = SHORT;
                above = p.posY > pads[leap].min.y + SAME;
                before = away(p, pads[leap]);
                continue;
            }
            if (walks) {
                leap++;
                air = true;
                step = true;
                nearest = SHORT;
                above = true;
                before = away(p, pads[leap]);
            }
            if (!air) {
                if (!p.onGround) {
                    return (leaps - leap) * SHORT + SHORT;
                }
                continue;
            }
            AABB pad = pads[leap];
            double off = away(p, pad);
            if (rung != null && leap == leaps) {
                if (inside(p) && RouteChainHold.slips(worlds(t + 1), ladder, p, rung) == 0.0) {
                    return 0.0;
                }
                nearest = p.posY >= rung.min.y ? Math.min(nearest, off + Math.max(0.0, p.posY - rung.max.y)) : nearest;
                if (p.onGround || p.posY < rung.min.y && p.motionY < 0.0) {
                    return Math.max(LEAST, nearest);
                }
                continue;
            }
            boolean over = p.posY > pad.min.y + SAME;
            boolean ends = leap == leaps;
            if (p.onGround) {
                boolean on = (off < 0.03 || !ends && before < 0.03) && Math.abs(p.posY - pad.min.y) < SAME;
                if (on && ends) {
                    return p.motionY < needed ? WEAK * (1.0 + needed - p.motionY) : 0.0;
                }
                if (!on && step && Math.abs(p.posY - pads[leap - 1].min.y) < SAME) {
                    before = off;
                    continue;
                }
                if (!on) {
                    return (leaps - leap) * SHORT + Math.max(LEAST, Math.min(nearest, off + Math.abs(p.posY - pad.min.y)));
                }
                if (bounces[leap]) {
                    if (p.motionY <= PlanReach.BOUNCE) {
                        return (leaps - leap) * SHORT + SHORT;
                    }
                    leap++;
                    step = false;
                    nearest = SHORT;
                    above = p.posY > pads[leap].min.y + SAME;
                    before = away(p, pads[leap]);
                    continue;
                }
                air = false;
                step = false;
                continue;
            }
            nearest = over ? SHORT : Math.min(nearest, above ? before : off + pad.min.y - p.posY);
            if (p.posY < pad.min.y - DEEP && p.motionY < 0.0) {
                return (leaps - leap) * SHORT + Math.max(LEAST, nearest);
            }
            above = over;
            before = off;
        }
        return (leaps + 1) * SHORT;
    }

    private boolean inside(FastPlayer p) {
        return p.posY >= rung.min.y && p.posY < rung.max.y && away(p, rung) == 0.0;
    }

    private IntFunction<FastWorld> worlds(int from) {
        return tick -> worlds.apply(from + tick);
    }

    static AABB grown(AABB first, List<AABB> tops) {
        AABB out = first;
        boolean grows = true;
        while (grows) {
            grows = false;
            for (AABB top : tops) {
                AABB both = new AABB(new Vec3dCore(Math.min(out.min.x, top.min.x), out.min.y, Math.min(out.min.z, top.min.z)), new Vec3dCore(Math.max(out.max.x, top.max.x), out.max.y, Math.max(out.max.z, top.max.z)));
                boolean more = size(both) > size(out) + LEAST && Math.abs(top.min.y - out.min.y) < LEAST && covered(both, tops);
                out = more ? both : out;
                grows |= more;
            }
        }
        return out;
    }

    private static double size(AABB box) {
        return (box.max.x - box.min.x) * (box.max.z - box.min.z);
    }

    private static boolean covered(AABB box, List<AABB> tops) {
        int alongX = (int) Math.ceil((box.max.x - box.min.x) / COVER);
        int alongZ = (int) Math.ceil((box.max.z - box.min.z) / COVER);
        for (int i = 0; i <= alongX; i++) {
            double x = box.min.x + (box.max.x - box.min.x) * i / alongX;
            for (int k = 0; k <= alongZ; k++) {
                double z = box.min.z + (box.max.z - box.min.z) * k / alongZ;
                if (tops.stream().noneMatch(top -> x >= top.min.x - LEAST && x <= top.max.x + LEAST && z >= top.min.z - LEAST && z <= top.max.z + LEAST)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double away(FastPlayer p, AABB top) {
        double x = Math.max(0.0, Math.max(top.min.x - p.posX, p.posX - top.max.x));
        double z = Math.max(0.0, Math.max(top.min.z - p.posZ, p.posZ - top.max.z));
        return Math.sqrt(x * x + z * z);
    }
}

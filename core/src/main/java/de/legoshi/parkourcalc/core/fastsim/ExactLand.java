package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ExactLand {

    private static final double SLOW = 0.005;
    private static final double REAL = 0.01;
    private static final double[] SHARES = {0.294, 0.294 * Math.sqrt(2.0), 0.98, 1.0};
    private static final double[] GRIPS = {0.3, 0.1, 0.03, 0.01};
    private static final double SAME = 1.0e-6;
    private static final double RING = 0.3165;
    private static final double MOST_SHORT = 0.02;
    private static final double ENOUGH = 1.0e-3;
    private static final double FIRST_SHIFT = 4.0e-3;
    private static final double LAST_SHIFT = 1.0e-6;
    private static final int SHIFTS = 150;
    private static final double INNER = 4.0e-3;
    private static final double LEAST_IN = 1.0e-5;
    private static final double BESIDE = 50.0;
    private static final int LOOKS = 6;
    private static final double RING_HALF = 0.0108;
    private static final int TURNS = 12;
    private static final int LEAPS = 1;
    private static final int WALKS = 2;
    private static final double WALK = 0.1;
    private static final double WALK_AIR = 0.02F;
    private static final int MOST_CHOICES = 400;
    private static final int AHEAD = Integer.getInteger("pkc.land.ahead", 30);
    private static final int QUICK_TRIES = 4;
    private static final int DIVES = 12;
    private static final double DIVE_SHARE = 0.5;
    private static final int LAST = 10;
    private static final int LAST_WIDER = 8;
    private static final int WIDEST = 128;
    private static final int PLANS = 4;
    private static final int[][] HARDER = {{4, 12}, {16, 12}, {64, 12}};
    private static final double ALIKE = 1.0e-7;
    private static final double APART = 0.02;
    private static final double EVEN = 1.0e-5;
    private static final int AGAIN = 6;
    private static final double NEXT_TO = 1.0e-3;
    private static final double LEVEL = 1.0e-9;
    private static final double TOUCH = 2.0e-5;
    private static final double CLOSE = 1.0e-6;
    private static final int W = FastMovement.W;
    private static final int S = FastMovement.S;
    private static final int A = FastMovement.A;
    private static final int D = FastMovement.D;
    private static final int SPRINT = FastMovement.SPRINT;
    private static final int[] HELD = {0, W | SPRINT, W | A | SPRINT, W | D | SPRINT, W, W | A, A, S | A, S};
    private static final int[] LOOKING = {0, W | SPRINT, W | A | SPRINT, W | D | SPRINT, W, W | A, W | D, A, D, S | A, S | D, S};
    private static final double[] NEAR = {0.0, 0.003, -0.003, 0.006, -0.006, 0.012, -0.012};
    private static final double[] ASIDE = {0.0, 0.1, -0.1, 1.0, -1.0, 4.0, -4.0};
    private static final double[] WIDE = {0.0, 2.0, -2.0, 5.0, -5.0, 10.0, -10.0, 16.0, -16.0, 25.0, -25.0, 50.0, -50.0, 90.0, -90.0, 135.0, -135.0, 180.0};

    static final class Move {
        final FastPlayer at;
        final Move from;
        final int keys;
        final float yaw;
        double room;
        double most;
        ExactLandCone cone;

        Move(FastPlayer at, Move from, int keys, float yaw) {
            this.at = at;
            this.from = from;
            this.keys = keys;
            this.yaw = yaw;
        }
    }

    private final FastPlayer start;
    private final ProofSearch.Goal goal;
    private final ExactLandWay way;
    private final ProofRules rules;
    private final Movement189 model;
    final double[] radius;
    final double[][] places;
    private final double[][][] sights;
    private final double[][] views;
    private final double[][] gaze;
    Choice now;
    int choices;
    private boolean settled;

    static final class Choice {
        final int[][] rests;
        final int[] leaps;
        final double[] aimX;
        final double[] aimZ;
        final double[] rim;
        double room;
        int tick = -1;
        int axis;

        Choice(int[][] rests, int[] leaps, double[] aimX, double[] aimZ) {
            this.rests = new int[][] {rests[0].clone(), rests[1].clone()};
            this.leaps = leaps.clone();
            this.aimX = aimX.clone();
            this.aimZ = aimZ.clone();
            rim = new double[leaps.length];
        }

        Choice copy() {
            Choice out = new Choice(rests, leaps, aimX, aimZ);
            System.arraycopy(rim, 0, out.rim, 0, rim.length);
            return out;
        }
    }
    int beam = Integer.getInteger("pkc.land.beam", 6);
    int solves;
    ExactLandCone last;
    int played;
    int reached;
    double bestRoom;
    String stuck = "";
    int backs;
    int rims;
    private double grip = 0.01;
    BooleanSupplier stop = () -> false;
    Consumer<String> say;
    private double[][] planPlace;
    private double[][] planMove;
    private double planRoom;
    private final ExactLandWork work = new ExactLandWork();
    private FastPlayer spare;
    private double[] pushX = new double[0];
    private double[] pushZ = new double[0];

    ExactLand(ProofRules rules, FastPlayer start, ProofSearch.Goal goal, ExactLandWay way) {
        this.start = start;
        this.goal = goal;
        this.way = way;
        this.rules = rules;
        this.model = Movement189.on(rules.worldAt(0));
        radius = new double[way.ticks()];
        now = new Choice(way.rests, new int[radius.length], new double[radius.length], new double[radius.length]);
        for (int t = 0; t < radius.length; t++) {
            ExactLandStep step = way.steps.get(t);
            radius[t] = step.lost() ? 0.045 : Math.min(way.most[t], step.push / 1.00006);
            if (step.push > 0.2 && radius[t] < 0.2) now.leaps[t] = WALKS;
            if (way.least[t] <= 0.0) continue;
            now.leaps[t] = LEAPS;
            now.aimX[t] = StrictMath.cos(way.angle[t]);
            now.aimZ[t] = StrictMath.sin(way.angle[t]);
        }
        places = new double[radius.length][];
        for (int t = 0; t < radius.length; t++) {
            ProofTiles.Tile tile = rules.tile(way.nodes.get(t));
            double[] rows = way.steps.get(t).place;
            places[t] = new double[] {Math.max(rows[0], tile.x0), Math.min(rows[1], tile.x1), Math.max(rows[2], tile.z0), Math.min(rows[3], tile.z1)};
        }
        sights = new double[radius.length][][];
        views = new double[radius.length][];
        gaze = new double[radius.length][];
        for (int t = 0; way.modes != null && t < radius.length; t++) {
            sights[t] = rules.modes.clicked(way.nodes.get(t), way.modes[t]);
            if (sights[t] == null) continue;
            views[t] = places[t].clone();
            ExactWorldsSight.aim(sights[t], way.spots[t], places[t]);
            gaze(now, t, way.spots[t]);
        }
    }

    double room(FastPlayer p, int from, double giveUpUnder) {
        return room(p, from, way.ticks(), giveUpUnder);
    }

    private double room(FastPlayer p, int from, int until, double giveUpUnder) {
        int n = until - from;
        ExactLandCone cone = new ExactLandCone(n, work);
        cone.start[0] = p.posX;
        cone.start[1] = p.posZ;
        cone.speed[0] = Math.abs(p.motionX) < SLOW ? 0.0 : p.motionX;
        cone.speed[1] = Math.abs(p.motionZ) < SLOW ? 0.0 : p.motionZ;
        cone.begin();
        for (int g = 0; g < n; g++) {
            int t = from + g;
            ExactLandStep step = way.steps.get(t);
            ExactLandStep last = g == 0 ? null : way.steps.get(t - 1);
            boolean leaps = now.leaps[t] == LEAPS || now.rim[t] > 0.0;
            cone.radius[g] = leaps ? thick(t) : now.leaps[t] == WALKS ? Math.min(WALK, radius[t]) : g == 0 ? able(p, t) : radius[t];
            if (g > 0 && now.leaps[t - 1] == WALKS) cone.radius[g] = Math.min(cone.radius[g], WALK_AIR);
            cone.centre[0][g] = leaps ? ring(t) * now.aimX[t] : 0.0;
            cone.centre[1][g] = leaps ? ring(t) * now.aimZ[t] : 0.0;
            for (int axis = 0; axis < 2; axis++) {
                cone.keep[axis][g] = kept(last, axis, t);
                cone.stop[axis][g] = last != null && !last.free(axis);
                if (cone.stop[axis][g]) cone.wall[axis][g] = last.stop[axis];
                cone.back[axis][g] = way.back[axis][t];
                cone.share[axis][g] = way.still[axis][t] ? 0.0 : step.share(axis);
                int slides = way.slides[axis][t];
                double by = slides * way.limit(t);
                cone.slide[axis][g] = last == null || way.slides[axis][t - 1] == 0 ? 0.0 : way.slides[axis][t - 1] * way.limit(t - 1);
                if (slides != 0) {
                    cone.row(g + 1, axis, true, -slides, -way.limit(t));
                    if (g > 0 && !cone.stop[axis][g] && cone.slide[axis][g] == 0.0) {
                        box(cone, g, axis, moved(step.next, by), null);
                        if (step.free(axis)) box(cone, g, axis, moved(step.after, by), t + 1 < way.ticks() ? moved(places[t + 1], by) : null);
                    }
                    continue;
                }
                box(cone, g + 1, axis, step.next, null);
                if (!step.free(axis)) continue;
                if (t + 1 < way.ticks()) box(cone, g + 1, axis, step.after, places[t + 1]);
                if (step.clamp < ExactLandStep.FAR) {
                    cone.row(g + 1, axis, true, 1.0, step.clamp);
                    cone.row(g + 1, axis, true, -1.0, step.clamp);
                }
                double keep = step.keep[axis];
                if (!step.unknown && step.ahead[2 * axis] > -1.0e8) cone.ahead(g + 1, axis, keep, -1.0, -step.ahead[2 * axis]);
                if (!step.unknown && step.ahead[2 * axis + 1] < 1.0e8) cone.ahead(g + 1, axis, keep, 1.0, step.ahead[2 * axis + 1]);
                int rest = now.rests[axis][t + 1];
                if (!step.crept && rest == ExactLandWay.RESTS) {
                    cone.row(g + 1, axis, true, 1.0, SLOW / keep);
                    cone.row(g + 1, axis, true, -1.0, SLOW / keep);
                } else if (rest == ExactLandWay.RISES) {
                    cone.row(g + 1, axis, true, -1.0, -SLOW / keep);
                } else if (rest == ExactLandWay.FALLS) {
                    cone.row(g + 1, axis, true, 1.0, -SLOW / keep);
                }
            }
        }
        ExactLandStep end = way.steps.get(until - 1);
        double[] pad = {goal.minX, goal.maxX, goal.minZ, goal.maxZ};
        for (int axis = 0; axis < 2 && until < way.ticks(); axis++) {
            if (!end.free(axis) || way.slides[axis][until - 1] != 0) continue;
            for (int side = -1; side <= 1; side += 2) {
                cone.row(n, axis, false, side, side * planPlace[axis][until] + planRoom);
                cone.row(n, axis, true, side, side * planMove[axis][until] + planRoom);
            }
        }
        for (int axis = 0; axis < 2 && until == way.ticks(); axis++) if (end.free(axis) && way.slides[axis][way.ticks() - 1] == 0) box(cone, n, axis, pad, end.after);
        double room = cone.solve(giveUpUnder);
        last = cone;
        solves++;
        pushX = cone.thrust[0];
        pushZ = cone.thrust[1];
        return room;
    }

    private double ring(int t) {
        return now.rim[t] > 0.0 ? now.rim[t] : way.least[t] > 0.0 ? 0.5 * (way.least[t] + radius[t]) : RING;
    }

    private double thick(int t) {
        return now.rim[t] > 0.0 ? grip * now.rim[t] : way.least[t] > 0.0 ? 0.5 * Math.max(1.0e-7, radius[t] - way.least[t]) : RING_HALF;
    }

    private boolean turn(int from) {
        boolean turned = false;
        for (int g = 0; g < pushX.length; g++) {
            int t = from + g;
            if (now.leaps[t] != LEAPS && now.rim[t] == 0.0) continue;
            double size = Math.hypot(pushX[g], pushZ[g]);
            if (!(size > 1.0e-9)) continue;
            double x = pushX[g] / size;
            double z = pushZ[g] / size;
            if (gaze[t] != null) {
                double[] to = held(t, x, z);
                x = to[0];
                z = to[1];
            }
            if (Math.abs(x - now.aimX[t]) + Math.abs(z - now.aimZ[t]) < 1.0e-3) continue;
            now.aimX[t] = x;
            now.aimZ[t] = z;
            turned = true;
        }
        return turned;
    }

    void again(Choice had) {
        now = had.copy();
    }

    Choice held() {
        return now.copy();
    }

    private void solve(Choice c, FastPlayer p, int from) {
        now = c;
        c.room = room(p, from, -1.0);
        for (int i = 0; i < TURNS && turn(from); i++) c.room = room(p, from, -1.0);
        c.tick = -1;
        blur(c, from, null);
    }

    private int blur(Choice c, int from, Choice clear) {
        int out = 0;
        for (int g = 0; g < pushX.length; g++) {
            int t = from + g;
            ExactLandStep step = way.steps.get(t);
            double size = Math.hypot(pushX[g], pushZ[g]);
            if (step.push > 0.2 && c.leaps[t] == 0 && size < RING - RING_HALF) {
                if (out++ == 0) {
                    c.tick = t;
                    c.axis = 2;
                }
                if (clear == null) return out;
                clear.leaps[t] = size > RING / 2.0 ? LEAPS : WALKS;
                clear.aimX[t] = pushX[g] / Math.max(1.0e-9, size);
                clear.aimZ[t] = pushZ[g] / Math.max(1.0e-9, size);
            }
            if (t + 1 == way.ticks()) return out;
            for (int axis = 0; axis < 2; axis++) {
                if (!step.free(axis) || step.crept || way.slides[axis][t] != 0 || c.rests[axis][t + 1] != ExactLandWay.OPEN) continue;
                double speed = Math.abs(step.keep[axis] * last.moves()[axis][g + 1]);
                if (speed == 0.0 || speed >= SLOW - 1.0e-6) continue;
                if (out++ == 0) {
                    c.tick = t + 1;
                    c.axis = axis;
                }
                if (clear == null) return out;
                clear.rests[axis][t + 1] = ExactLandWay.RESTS;
            }
        }
        return out;
    }

    private int unreal(Choice c, int from) {
        for (int g = 0; g < pushX.length; g++) {
            int t = from + g;
            ExactLandStep step = way.steps.get(t);
            if (c.rim[t] > 0.0 || c.leaps[t] != 0 || step.push > 0.2 || step.unknown || step.crept || !step.free(0) || !step.free(1) || way.slides[0][t] != 0 || way.slides[1][t] != 0) continue;
            double size = Math.hypot(pushX[g], pushZ[g]);
            double off = Double.POSITIVE_INFINITY;
            for (double own : strengths(t)) off = Math.min(off, Math.abs(own - size));
            if (off > REAL * radius[t]) return t;
        }
        return -1;
    }

    private double[] strengths(int t) {
        double most = radius[t];
        int many = most > 1.2 * WALK_AIR ? 2 : 1;
        double[] out = new double[SHARES.length * many];
        for (int i = 0; i < out.length; i++) out[i] = SHARES[i % SHARES.length] * most / (i < SHARES.length ? 1.0 : 1.3);
        return out;
    }

    private void grips(Choice c, FastPlayer p, int from) {
        for (double each : GRIPS) {
            grip = each;
            solve(c, p, from);
        }
    }

    List<Move> real(double least) {
        Choice c = now;
        FastPlayer p = start;
        c.room = room(p, 0, -1.0);
        while (c.room > least && !stop.getAsBoolean()) {
            now = c;
            room(p, 0, -1.0);
            int t = unreal(c, 0);
            if (t < 0) return land(least);
            double x = pushX[t];
            double z = pushZ[t];
            double size = Math.hypot(x, z);
            Choice best = null;
            for (int side = -1; side <= 1; side += 2) {
                double rim = side < 0 ? 0.0 : Double.POSITIVE_INFINITY;
                for (double own : strengths(t)) if (side < 0 ? own <= size && own > rim : own >= size && own < rim) rim = own;
                if (rim == 0.0 || Double.isInfinite(rim)) continue;
                Choice next = c.copy();
                next.rim[t] = rim;
                next.aimX[t] = x / size;
                next.aimZ[t] = z / size;
                grips(next, p, 0);
                if (best == null || next.room > best.room) best = next;
            }
            if (best == null) return null;
            rims++;
            c = best;
        }
        now = c;
        return null;
    }

    private Choice dive(Choice c, FastPlayer p, int from) {
        double least = c.room * DIVE_SHARE;
        for (int i = 0; i < DIVES && c.room > 0.0 && !stop.getAsBoolean(); i++) {
            Choice clear = c.copy();
            if (blur(c, from, clear) == 0) return c;
            solve(clear, p, from);
            if (clear.room < least) return null;
            c = clear;
            choices++;
        }
        return null;
    }

    private void slide(Choice c, FastPlayer p, int from) {
        boolean better = true;
        while (better && c.room < -CLOSE) {
            better = false;
            for (int t = from; t < radius.length && c.room < -CLOSE; t++) {
                if (way.steps.get(t).clamp >= ExactLandStep.FAR) continue;
                for (int axis = 0; axis < 2; axis++) {
                    if (!way.steps.get(t).free(axis)) continue;
                    int was = way.slides[axis][t];
                    for (int side = -1; side <= 1; side++) {
                        if (side == was) continue;
                        double before = c.room;
                        double[] aimX = c.aimX.clone();
                        double[] aimZ = c.aimZ.clone();
                        way.slides[axis][t] = side;
                        solve(c, p, from);
                        if (c.room > before + 1.0e-7) {
                            was = side;
                            better = true;
                        } else {
                            way.slides[axis][t] = was;
                            c.room = before;
                            System.arraycopy(aimX, 0, c.aimX, 0, aimX.length);
                            System.arraycopy(aimZ, 0, c.aimZ, 0, aimZ.length);
                        }
                    }
                }
            }
        }
        solve(c, p, from);
    }

    private void gaze(Choice c, int t, double[] spot) {
        if (way.least[t] <= 0.0) return;
        ProofNode node = way.nodes.get(t);
        FastPlayer at = start.copy();
        at.sneaking = false;
        at.posY = node.y;
        double[] inner = ExactWorldsSight.inner(sights[t], spot, INNER);
        at.posX = inner[0];
        at.posZ = inner[1];
        double[] seen = rules.modes.facing(node, way.modes[t], at, ExactWorldsSight.along(sights[t], spot));
        if (seen == null) return;
        gaze[t] = seen;
        double[] to = held(t, c.aimX[t], c.aimZ[t]);
        c.aimX[t] = to[0];
        c.aimZ[t] = to[1];
    }

    private double[] held(int t, double x, double z) {
        double wanted = Math.toDegrees(Math.atan2(-x, z));
        double middle = 0.5 * (gaze[t][0] + gaze[t][1]);
        double off = Math.IEEEremainder(wanted - middle, 360.0);
        double key = 45.0 * Math.rint(off / 45.0);
        double half = 0.5 * (gaze[t][1] - gaze[t][0]);
        double yaw = Math.toRadians(middle + key + Math.max(-half, Math.min(half, off - key)));
        return new double[] {-StrictMath.sin(yaw), StrictMath.cos(yaw)};
    }

    private void look(Choice c, FastPlayer p, int from) {
        for (int t = from + 1; t < radius.length; t++) {
            if (views[t] == null || c.room < -MOST_SHORT || c.room > ENOUGH) continue;
            double[] spot = {way.spots[t][0], way.spots[t][1], 0.5};
            if (gaze[t] == null || !look(c, t, spot)) continue;
            solve(c, p, from);
            double[] step = {FIRST_SHIFT, FIRST_SHIFT, 0.25};
            for (int tries = 0; tries < SHIFTS && Math.max(step[0], step[1]) > LAST_SHIFT && !stop.getAsBoolean(); tries++) {
                int way = tries % 3;
                double[] along = ExactWorldsSight.along(sights[t], spot);
                if (along == null) along = new double[] {1.0, 0.0};
                double before = c.room;
                double[] best = null;
                for (int side = -1; side <= 1 && best == null; side += 2) {
                    double by = side * step[way];
                    double[] next = spot.clone();
                    if (way == 2) {
                        next[2] = Math.max(0.0, Math.min(1.0, spot[2] + by));
                        if (next[2] == spot[2]) continue;
                    } else {
                        next[0] += by * (way == 0 ? along[0] : -along[1]);
                        next[1] += by * (way == 0 ? along[1] : along[0]);
                    }
                    if (!look(c, t, next)) continue;
                    solve(c, p, from);
                    if (c.room > before + LAST_SHIFT * 1.0e-2) best = next;
                }
                step[way] *= best == null ? 0.4 : 1.6;
                if (way == 2) step[2] = Math.max(1.0e-3, step[2]);
                if (best == null) c.room = before;
                else spot = best;
            }
            look(c, t, spot);
            solve(c, p, from);
        }
    }

    private boolean look(Choice c, int t, double[] spot) {
        double[] rim = ExactWorldsSight.along(sights[t], spot);
        double[] inner = ExactWorldsSight.inner(sights[t], spot, LEAST_IN);
        FastPlayer at = start.copy();
        at.sneaking = false;
        at.posY = way.nodes.get(t).y;
        at.posX = inner[0];
        at.posZ = inner[1];
        double[] seen = rules.modes.facing(way.nodes.get(t), way.modes[t], at, rim);
        if (seen == null) return false;
        double yaw = seen[0] + spot[2] * (seen[1] - seen[0]);
        double[] room = views[t].clone();
        ExactWorldsSight.aim(sights[t], inner, room);
        rules.modes.strip(way.nodes.get(t), way.modes[t], at, yaw, inner, room);
        if (room[0] >= room[1] || room[2] >= room[3]) return false;
        places[t] = room;
        gaze[t] = new double[] {yaw, yaw};
        double[] to = held(t, c.aimX[t], c.aimZ[t]);
        c.aimX[t] = to[0];
        c.aimZ[t] = to[1];
        return true;
    }

    double settled(FastPlayer p, int from) {
        PriorityQueue<Choice> open = new PriorityQueue<Choice>((a, b) -> Double.compare(b.room, a.room));
        Choice first = now.copy();
        solve(first, p, from);
        look(first, p, from);
        slide(first, p, from);
        Choice clear = dive(first, p, from);
        if (clear != null) {
            now = clear;
            return clear.room;
        }
        now = first;
        open.add(first);
        Choice best = first;
        for (choices = 0; choices < MOST_CHOICES && !open.isEmpty() && !stop.getAsBoolean(); choices++) {
            Choice c = open.poll();
            best = c;
            if (c.tick < 0 || c.room < -1.0e-3) break;
            for (int k = c.axis == 2 ? LEAPS : ExactLandWay.RESTS; k <= (c.axis == 2 ? WALKS : ExactLandWay.FALLS); k++) {
                Choice next = c.copy();
                if (c.axis < 2) {
                    next.rests[c.axis][c.tick] = k;
                } else {
                    next.leaps[c.tick] = k;
                    if (k == LEAPS) {
                        now = c;
                        room(p, from, -1.0);
                        double size = Math.max(1.0e-9, Math.hypot(pushX[c.tick - from], pushZ[c.tick - from]));
                        next.aimX[c.tick] = pushX[c.tick - from] / size;
                        next.aimZ[c.tick] = pushZ[c.tick - from] / size;
                    }
                }
                solve(next, p, from);
                open.add(next);
            }
        }
        look(best, p, from);
        now = best;
        settled = from == 0;
        return room(p, from, -1.0);
    }

    private double able(FastPlayer p, int t) {
        if (p.onGround) return radius[t];
        return Math.min(radius[t], p.jumpMovementFactor);
    }

    private double kept(ExactLandStep last, int axis, int t) {
        if (last == null || !last.free(axis) || now.rests[axis][t] == ExactLandWay.RESTS) return 0.0;
        return last.lost() ? 0.546 : last.keep[axis];
    }

    private static double[] moved(double[] rows, double by) {
        double[] out = rows.clone();
        for (int i = 0; i < 4; i++) out[i] -= by;
        return out;
    }

    private static void box(ExactLandCone cone, int state, int axis, double[] rows, double[] more) {
        double low = rows[2 * axis];
        double high = rows[2 * axis + 1];
        if (more != null) {
            low = Math.max(low, more[2 * axis]);
            high = Math.min(high, more[2 * axis + 1]);
        }
        if (low > -1.0e8) cone.row(state, axis, false, -1.0, -low);
        if (high < 1.0e8) cone.row(state, axis, false, 1.0, high);
    }

    String why() {
        StringBuilder out = new StringBuilder();
        for (int r = 0; r < last.rows; r++) {
            if (last.weight[r] < 0.02) continue;
            int g = last.tick[r];
            int axis = last.axis[r];
            out.append(String.format(Locale.ROOT, " [%d %s %s %s %.4f x%.3f]", g, axis == 0 ? "x" : "z", last.onMove[r] ? "move" : "place", last.sign[r] > 0 ? "<" : ">", last.sign[r] * last.limit[r], last.weight[r]));
        }
        for (int t = 0; t < radius.length; t++) for (int axis = 0; axis < 2; axis++) if (way.slides[axis][t] != 0) out.append(" slide ").append(t).append(axis == 0 ? "x" : "z").append(way.slides[axis][t]);
        return out.toString();
    }

    double[] plan(int g) {
        return new double[] {pushX[g], pushZ[g]};
    }

    private boolean fits(FastPlayer q, int t) {
        if (t == way.ticks()) return true;
        if (sights[t] != null && !ExactWorldsSight.inside(sights[t], q.posX, q.posZ)) return false;
        ProofNode node = way.nodes.get(t);
        ExactLandStep step = way.steps.get(t - 1);
        if (Math.abs(q.posY - node.y) > LEVEL || Math.abs(q.motionY - node.vy) > LEVEL || q.onGround != node.ground || !node.carries(q)) return false;
        for (int axis = 0; axis < 2; axis++) {
            double at = axis == 0 ? q.posX : q.posZ;
            if (!step.free(axis) && (Math.abs(at - step.stop[axis]) > SAME || (axis == 0 ? q.motionX : q.motionZ) != 0.0)) return false;
            if (at < step.after[2 * axis] - SAME || at > step.after[2 * axis + 1] + SAME) return false;
            double then = at + (axis == 0 ? q.motionX : q.motionZ);
            if (!step.unknown && (then < step.ahead[2 * axis] - SAME || then > step.ahead[2 * axis + 1] + SAME)) return false;
            if (at < places[t][2 * axis] - SAME || at > places[t][2 * axis + 1] + SAME) return false;
        }
        if (!step.unknown && (node.gait & ProofNode.CONTACT) != (ProofNode.gait(q) & ProofNode.CONTACT)) return false;
        ProofTiles.Tile tile = rules.tile(node);
        return rules.inTile(node, q) || q.posX >= tile.x0 - SAME && q.posX <= tile.x1 + SAME && q.posZ >= tile.z0 - SAME && q.posZ <= tile.z1 + SAME;
    }

    private List<Move> tries(Move from, int t) {
        List<Move> out = new ArrayList<Move>();
        FastPlayer p = from.at;
        ExactLandStep step = way.steps.get(t);
        double ux = pushX[0];
        double uz = pushZ[0];
        if (!step.free(0) || !step.free(1)) {
            double r = radius[t];
            if (!step.free(0) && step.free(1)) ux = against(needed(step, 0, p.posX, p.motionX), r, uz);
            else if (!step.free(1) && step.free(0)) uz = against(needed(step, 1, p.posZ, p.motionZ), r, ux);
            else {
                ux = Math.copySign(r, needed(step, 0, p.posX, p.motionX));
                uz = Math.copySign(r, needed(step, 1, p.posZ, p.motionZ));
            }
        }
        double size = Math.hypot(ux, uz);
        double wanted = Math.toDegrees(Math.atan2(-ux, uz));
        double[] seen = sights[t] == null ? null : rules.modes.facing(way.nodes.get(t), way.modes[t], p, ExactWorldsSight.along(sights[t], new double[] {p.posX, p.posZ}));
        for (int held : sights[t] == null ? HELD : LOOKING) {
            double[] rise = {Double.NaN, Double.NaN};
            for (int more = 0; more < (p.onGround || rules.water != null ? 4 : 2); more++) {
                int creep = more & 1;
                boolean leaps = more > 1;
                int keys = held | (creep == 1 ? FastMovement.SNEAK : 0) | (leaps ? FastMovement.JUMP : 0);
                if (held == 0 && creep == 1 && !p.onGround) continue;
                FastPlayer q = p.copy();
                model.world(way.world(rules, t));
                model.tick(q, keys);
                double f = q.moveForward * 0.98F;
                double s = q.moveStrafe * 0.98F;
                if (!leaps) {
                    rise[creep] = q.motionY;
                } else if (!p.onGround && q.motionY == rise[creep]) {
                    continue;
                }
                double base = q.inWater ? ExactWater.THRUST : p.onGround ? ground(p, q, t) : p.jumpMovementFactor;
                double length = f * f + s * s;
                double ahead = 0.0;
                double left = 0.0;
                if (length >= 1.0e-4) {
                    double scale = base / Math.max(1.0, Math.sqrt(length));
                    ahead = f * scale;
                    left = s * scale;
                }
                if (leaps && p.onGround && q.sprinting) ahead += 0.2F;
                double ring = Math.hypot(ahead, left);
                if (ring < 1.0e-6) {
                    add(out, q, from, keys, t);
                    continue;
                }
                double lean = Math.toDegrees(Math.atan2(left, ahead));
                double turn = wanted + lean;
                boolean close = Math.abs(ring - size) < 0.02 * ring;
                if (seen != null) {
                    double middle = 0.5 * (seen[0] + seen[1]);
                    if (Math.abs(Math.IEEEremainder(turn - middle, 360.0)) > BESIDE) continue;
                    for (int i = 0; i <= LOOKS; i++) play(out, from, keys, seen[0] + (seen[1] - seen[0]) * i / LOOKS, t);
                    continue;
                }
                for (double off : NEAR) play(out, from, keys, turn + off, t);
                if (close && Math.abs(ring - size) > EVEN) {
                    if (Math.abs(ux) < ring) near(out, from, keys, lean, ux, Math.copySign(Math.sqrt(ring * ring - ux * ux), uz), t);
                    if (Math.abs(uz) < ring) near(out, from, keys, lean, Math.copySign(Math.sqrt(ring * ring - uz * uz), ux), uz, t);
                }
                if (!close) {
                    for (double off : WIDE) if (off != 0.0) play(out, from, keys, turn + off, t);
                    if (Math.abs(ux) < ring) {
                        double rest = Math.sqrt(ring * ring - ux * ux);
                        side(out, from, keys, lean, ux, rest, t);
                        side(out, from, keys, lean, ux, -rest, t);
                    }
                    if (Math.abs(uz) < ring) {
                        double rest = Math.sqrt(ring * ring - uz * uz);
                        side(out, from, keys, lean, rest, uz, t);
                        side(out, from, keys, lean, -rest, uz, t);
                    }
                }
            }
        }
        return out;
    }

    private static double needed(ExactLandStep step, int axis, double place, double speed) {
        double stop = step.stop[axis];
        double off = (stop - place) / (step.web ? ExactBlocks.WEB_WALK : 1.0) - (Math.abs(speed) < SLOW ? 0.0 : speed);
        if (Math.abs(step.next[2 * axis] - stop) < NEXT_TO) return Math.max(off, Double.MIN_VALUE);
        if (Math.abs(step.next[2 * axis + 1] - stop) < NEXT_TO) return Math.min(off, -Double.MIN_VALUE);
        return off;
    }

    private static double against(double needed, double r, double along) {
        return Math.copySign(Math.max(Math.abs(needed) + TOUCH, Math.sqrt(Math.max(0.0, r * r - along * along))), needed);
    }

    private void near(List<Move> out, Move from, int keys, double lean, double x, double z, int t) {
        double turn = Math.toDegrees(Math.atan2(-x, z)) + lean;
        for (double off : NEAR) play(out, from, keys, turn + off, t);
    }

    private void side(List<Move> out, Move from, int keys, double lean, double x, double z, int t) {
        double turn = Math.toDegrees(Math.atan2(-x, z)) + lean;
        for (double off : ASIDE) play(out, from, keys, turn + off, t);
    }

    private double ground(FastPlayer p, FastPlayer q, int t) {
        FastWorld world = way.world(rules, t);
        double keep = world.at(ProofRules.floor(p.posX), ProofRules.floor(p.minY) - 1, ProofRules.floor(p.posZ)).slipperiness * 0.91F;
        return 0.1 * (q.sprinting ? 1.3 : 1.0) * 0.16277136 / (keep * keep * keep);
    }

    private void play(List<Move> out, Move from, int keys, double yaw, int t) {
        FastPlayer q = spare == null ? new FastPlayer() : spare;
        spare = null;
        q.copyFrom(from.at);
        double near = yaw - 360.0 * Math.rint((yaw - from.yaw) / 360.0);
        q.yaw = (float) near;
        model.tick(q, keys);
        if (!add(out, q, from, keys, t)) spare = q;
    }

    private boolean add(List<Move> out, FastPlayer q, Move from, int keys, int t) {
        played++;
        if (sights[t] != null && !rules.modes.aimed(way.nodes.get(t), way.modes[t], from.at, q.yaw)) return false;
        if (!fits(q, t + 1)) return false;
        out.add(new Move(q, from, keys, q.yaw));
        return true;
    }

    private boolean lands(FastPlayer p) {
        ProofSearch.Goal g = goal;
        return p.onGround && Math.abs(p.posY - g.y) < ExactCase.GOAL_TOLERANCE && p.posX >= g.minX && p.posX <= g.maxX && p.posZ >= g.minZ && p.posZ <= g.maxZ;
    }

    private void plan(FastPlayer p, int from) {
        planRoom = room(p, from, -1.0);
        for (int axis = 0; axis < 2; axis++) {
            for (int g = 1; g <= way.ticks() - from; g++) {
                planPlace[axis][from + g] = last.places()[axis][g];
                planMove[axis][from + g] = last.moves()[axis][g];
            }
        }
    }

    private double soon(FastPlayer p, int from, double giveUpUnder) {
        return room(p, from, Math.min(way.ticks(), from + AHEAD), giveUpUnder);
    }

    private void take(Move m) {
        last = m.cone;
        pushX = last.thrust[0];
        pushZ = last.thrust[1];
    }

    List<Move> quick(double least) {
        planPlace = new double[2][way.ticks() + 1];
        planMove = new double[2][way.ticks() + 1];
        plan(start, 0);
        if (planRoom < least) return null;
        int n = way.ticks();
        List<List<Move>> layers = new ArrayList<List<Move>>();
        layers.add(new ArrayList<Move>(Collections.singletonList(new Move(start.copy(), null, 0, start.yaw))));
        int wide = 1;
        Choice settled = now;
        int harder = 0;
        int until = -1;
        boolean fresh = true;
        for (int t = 0; !stop.getAsBoolean(); ) {
            List<Move> layer = layers.get(t);
            if (t > until) wide = 1;
            if (fresh && t > 0 && !layer.isEmpty()) settles(layer.get(0).at, t);
            boolean open = !fresh && t % AGAIN != 0 || plans(layer, t, least);
            fresh = false;
            List<Move> next = open ? next(layer, t, n - t <= LAST ? Math.min(WIDEST, LAST_WIDER * wide) : wide, least) : new ArrayList<Move>();
            if (next == null) return null;
            if (t + 1 == n && !next.isEmpty()) return chain(next.get(0));
            if (!next.isEmpty()) {
                t++;
                while (layers.size() > t) layers.remove(t);
                layers.add(next);
                reached = Math.max(reached, t);
                bestRoom = next.get(0).room;
                continue;
            }
            if (t > until) {
                if (layer.size() > 0 && t == reached) stuck = stuck(layer.get(0), t, 0) + why();
                backs++;
                harder = 0;
            }
            if (harder == HARDER.length) {
                now = settled;
                return null;
            }
            wide = HARDER[harder][0];
            until = Math.max(until, t + 1);
            t = Math.max(0, t - HARDER[harder++][1]);
            fresh = true;
        }
        return null;
    }

    private void settles(FastPlayer p, int from) {
        Choice had = now;
        double room = room(p, from, -1.0);
        Choice open = had.copy();
        for (int axis = 0; axis < 2; axis++) {
            for (int t = from + 1; t <= Math.min(way.ticks() - 1, from + AHEAD); t++) open.rests[axis][t] = way.rests[axis][t];
        }
        solve(open, p, from);
        Choice clear = dive(open, p, from);
        now = clear != null && clear.room > room ? clear : had;
    }

    private boolean plans(List<Move> layer, int t, double least) {
        planRoom = -1.0;
        for (int i = 0; i < layer.size() && i < PLANS && planRoom < least; i++) plan(layer.get(i).at, t);
        if (planRoom < least) return false;
        for (Move m : layer) {
            m.room = soon(m.at, t, -1.0);
            m.cone = last;
        }
        return true;
    }

    private List<Move> next(List<Move> layer, int t, int width, double least) {
        int n = way.ticks();
        List<Move> waiting = new ArrayList<Move>();
        for (Move m : layer) {
            take(m);
            double[][] pull = last.pulls();
            for (Move q : tries(m, t)) {
                if (t + 1 == n && lands(q.at)) return Collections.singletonList(q);
                q.most = most(m, q, t, m.room, pull);
                waiting.add(q);
            }
            m.cone = null;
        }
        List<Move> next = new ArrayList<Move>();
        if (t + 1 == n) return next;
        waiting.sort((a, b) -> Double.compare(b.most, a.most));
        double apart = width > 1 ? Math.max(ALIKE, APART * planRoom) : ALIKE;
        int asked = 0;
        for (Move q : waiting) {
            if (stop.getAsBoolean()) return null;
            double bar = next.size() < width ? least : Math.max(least, next.get(width - 1).room);
            if (q.most < bar + (next.size() < width ? 0.0 : CLOSE) || next.size() >= width && asked >= QUICK_TRIES * width) break;
            if (known(next, q, apart)) continue;
            asked++;
            q.room = soon(q.at, t + 1, bar);
            if (q.room < bar) continue;
            q.cone = last;
            int at = next.size();
            while (at > 0 && next.get(at - 1).room < q.room) at--;
            next.add(at, q);
        }
        return new ArrayList<Move>(next.subList(0, Math.min(width, next.size())));
    }

    private double most(Move m, Move q, int t, double own, double[][] pull) {
        double vx = Math.abs(m.at.motionX) < SLOW ? 0.0 : m.at.motionX;
        double vz = Math.abs(m.at.motionZ) < SLOW ? 0.0 : m.at.motionZ;
        double most = own;
        if (way.steps.get(t).free(0)) most += pull[0][0] * (went(m.at, q.at, 0, t) - vx - pushX[0]);
        if (way.steps.get(t).free(1)) most += pull[1][0] * (went(m.at, q.at, 1, t) - vz - pushZ[0]);
        return most;
    }

    List<Move> land(double least) {
        List<Move> layer = new ArrayList<Move>();
        Move first = new Move(start.copy(), null, 0, start.yaw);
        first.room = settled ? room(first.at, 0, -1.0) : settled(first.at, 0);
        settled = true;
        layer.add(first);
        int n = way.ticks();
        for (int t = 0; t < n; t++) {
            List<Move> next = new ArrayList<Move>();
            int tried = 0;
            List<Move> waiting = new ArrayList<Move>();
            for (Move m : layer) {
                double own = room(m.at, t, -1.0);
                double[][] pull = last.pulls();
                double[] wanted = {pushX[0], pushZ[0]};
                double vx = Math.abs(m.at.motionX) < SLOW ? 0.0 : m.at.motionX;
                double vz = Math.abs(m.at.motionZ) < SLOW ? 0.0 : m.at.motionZ;
                boolean freeX = way.steps.get(t).free(0) && way.slides[0][t] == 0;
                boolean freeZ = way.steps.get(t).free(1) && way.slides[1][t] == 0;
                for (Move q : tries(m, t)) {
                    if (t + 1 == n) {
                        if (lands(q.at)) return chain(q);
                        continue;
                    }
                    q.most = own;
                    if (freeX) q.most += pull[0][0] * (went(m.at, q.at, 0, t) - vx - wanted[0]);
                    if (freeZ) q.most += pull[1][0] * (went(m.at, q.at, 1, t) - vz - wanted[1]);
                    waiting.add(q);
                }
            }
            tried = waiting.size();
            waiting.sort((a, b) -> Double.compare(b.most, a.most));
            for (Move q : waiting) {
                if (stop.getAsBoolean()) return null;
                double bar = next.size() < beam ? least : Math.max(least, next.get(beam - 1).room);
                if (q.most < bar + (next.size() < beam ? 0.0 : CLOSE)) break;
                if (known(next, q, ALIKE)) continue;
                q.room = room(q.at, t + 1, bar);
                if (q.room < bar) continue;
                int at = next.size();
                while (at > 0 && next.get(at - 1).room < q.room) at--;
                next.add(at, q);
            }
            if (next.isEmpty()) stuck = stuck(layer.get(0), t, tried);
            layer = new ArrayList<Move>(next.subList(0, Math.min(beam, next.size())));
            reached = t + 1;
            bestRoom = layer.isEmpty() ? Double.NaN : layer.get(0).room;
            if (say != null) say.accept(String.format(Locale.ROOT, "LAND %d fits %d kept %d room %.6f %s", t + 1, tried, layer.size(), bestRoom,
                    layer.isEmpty() ? "" : layer.get(0).keys + " " + layer.get(0).yaw));
            if (layer.isEmpty()) return null;
        }
        return null;
    }

    private String stuck(Move m, int t, int tried) {
        room(m.at, t, -1.0);
        ProofNode to = way.nodes.get(t + 1);
        ExactLandStep step = way.steps.get(t);
        StringBuilder out = new StringBuilder(String.format(Locale.ROOT, " stuck %d fits %d at %.6f %.6f %.6f by %.6f %.6f %.6f %s wants %.6f %.6f y %.6f %.6f %s stop %.4f %.4f next %s", t, tried, m.at.posX, m.at.posY, m.at.posZ, m.at.motionX, m.at.motionY, m.at.motionZ, m.at.onGround,
                pushX[0], pushZ[0], to.y, to.vy, to.ground, step.stop[0], step.stop[1], java.util.Arrays.toString(step.next)));
        double wanted = Math.toDegrees(Math.atan2(-pushX[0], pushZ[0]));
        int leap = m.at.onGround && to.y > m.at.posY + LEVEL ? FastMovement.JUMP : 0;
        for (int keys : new int[] {W | SPRINT | leap, W | A | SPRINT | leap}) {
            FastPlayer q = m.at.copy();
            q.yaw = (float) ((keys & A) == 0 ? wanted : wanted + 45.0);
            model.world(way.world(rules, t));
            model.tick(q, keys);
            out.append(String.format(Locale.ROOT, " got %.6f %.6f %.6f by %.6f %.6f %.6f %s fits %s", q.posX, q.posY, q.posZ, q.motionX, q.motionY, q.motionZ, q.onGround, fits(q, t + 1)));
            out.append(String.format(Locale.ROOT, " gait %d wants %d", ProofNode.gait(q), to.gait));
        }
        out.append(" place ").append(java.util.Arrays.toString(places[t]));
        return out.toString();
    }

    private double went(FastPlayer p, FastPlayer q, int axis, int t) {
        if (way.back[axis][t] != 0.0 || way.still[axis][t]) return (axis == 0 ? q.motionX : q.motionZ) / way.steps.get(t).keep[axis];
        return (axis == 0 ? q.posX - p.posX : q.posZ - p.posZ) / way.steps.get(t).share(axis);
    }

    private static boolean known(List<Move> list, Move q, double apart) {
        for (Move o : list) {
            if (Math.abs(o.at.posX - q.at.posX) + Math.abs(o.at.posZ - q.at.posZ) + Math.abs(o.at.motionX - q.at.motionX) + Math.abs(o.at.motionZ - q.at.motionZ) < apart
                    && o.at.sprinting == q.at.sprinting) return true;
        }
        return false;
    }

    private static List<Move> chain(Move last) {
        List<Move> out = new ArrayList<Move>();
        for (Move m = last; m.from != null; m = m.from) out.add(0, m);
        return out;
    }
}

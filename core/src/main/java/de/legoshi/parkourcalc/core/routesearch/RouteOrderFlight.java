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
    private static final double BEYOND = 3.0;
    private static final double WALKING = 0.02 / 0.026;
    private static final double ALIKE = 0.03;
    static final double STILL = 0.005;
    private static final double STILL_ROOM = 2.0e-4;
    private static final int BUMPS = 4;
    private static final int EARLIER = 1;
    private static final double FAR = 0.5;
    private static final double LESS = 0.8;
    private static final double PRESSED = 1.0e-6;
    private static final int SWEEPS = 60;
    private static final double CELL = 0.501 / PlanMap.PER_BLOCK;
    private static final double STRIDE = 0.55;
    private static final double CLEAR = 5.0e-4;
    private static final double SAME_SIDE = 0.05;
    private static final double SNEAKING = 0.3 * 0.98 * Math.sqrt(2.0);
    private static final double WISH = 0.05;
    private static final double STRAIGHT = 0.98;

    static final class Scene {
        final PlanMap map;
        private final Map<Long, List<double[]>> near = new HashMap<Long, List<double[]>>();

        private final Map<PlanLadder, double[]> columns = new ConcurrentHashMap<PlanLadder, double[]>();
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

        double[] rung(double x, double z, double feet) {
            for (PlanLadder ladder : map.ladders) {
                if (!ladder.wet() && ladder.x == (int) Math.floor(x) && ladder.z == (int) Math.floor(z) && ladder.spans(feet)) {
                    return column(ladder);
                }
            }
            return null;
        }

        double[] column(PlanLadder ladder) {
            return columns.computeIfAbsent(ladder, l -> new double[]{l.x, l.x + 1.0, l.z, l.z + 1.0, l.low, l.high + 1.0});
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
    private final PlanReach reach;
    private final RouteOrderDual relax;
    private final int most;
    private final double[] y;
    private final double[] low;
    private final double[] high;
    private final List<List<double[]>> stands = new ArrayList<List<double[]>>();
    private final int[] hop;
    private final boolean[] jumps;
    private final int[] grips;
    private final boolean[] slips;
    private final boolean[] holds;
    private List<RouteOrderLabel> chain = new ArrayList<RouteOrderLabel>();
    private double[][][] trails = new double[0][][];
    private int offset;
    private final boolean[] sneaks;
    private final Map<List<Object>, Integer> sides = new HashMap<List<Object>, Integer>();
    private int n;
    private double worst;
    private boolean shortly;
    private double startX;
    private double startZ;
    private double startMoveX;
    private double startMoveZ;
    private final double[][][] walls;
    long solved;

    RouteOrderFlight(Scene scene, int most) {
        this.scene = scene;
        this.map = scene.map;
        this.most = most;
        this.reach = new PlanReach(map, null, false);
        this.relax = new RouteOrderDual(most + 1);
        this.y = new double[most + 2];
        this.low = new double[most + 2];
        this.high = new double[most + 2];
        this.hop = new int[most + 2];
        this.jumps = new boolean[most + 2];
        this.grips = new int[most + 2];
        this.slips = new boolean[most + 2];
        this.holds = new boolean[most + 2];
        this.walls = new double[RouteOrderDual.SIDES][most + 2][];
        this.sneaks = new boolean[most + 2];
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
        grips[k] = PlanMap.NONE;
        slips[k] = false;
        holds[k] = false;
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
                sneaks[k] = false;
                tick(k, y[k], push, PlanReach.DRAG * slip, number);
            }
            PlanReach.Leg leg = to.leg;
            int end = to.tick - from;
            int left = k;
            PlanReach.Climb climb = leg.climb;
            int touch = climb == null ? Integer.MAX_VALUE : left + climb.touch - leg.leave;
            int enter = climb == null ? Integer.MAX_VALUE : left + climb.enter - leg.leave;
            int release = climb == null ? Integer.MAX_VALUE : left + climb.release - leg.leave;
            int loose = climb == null || climb.slack == 0 ? Integer.MIN_VALUE : left + climb.slack - leg.leave;
            double caught = climb == null ? 0.0 : PlanReach.height(climb.height, map);
            double vy = at.surface < 0 ? map.origin.motionY : leg.exit == WindowContact.Exit.JUMP ? map.effects.jump : at.bounce > 0.0 ? at.bounce : PlanReach.RESTING;
            boolean bumped = false;
            for (; k < end; k++) {
                sneaks[k] = false;
                double move = PlanReach.settled(vy);
                double grown = move;
                move = leg.brushes(k - left + leg.leave) ? -PlanReach.SLIDE : move;
                double next = y[k] + move;
                boolean hangs = k >= enter && k < touch;
                if (hangs) {
                    stands.set(k, Collections.singletonList(scene.column(map.ladders[climb.ladder])));
                    sneaks[k] = (climb.presses >> Math.min(k - enter, 31) & 1) != 0;
                    move = Math.max(move, -PlanReach.SLIDE);
                    move = sneaks[k] && move < 0.0 ? 0.0 : move;
                    next = y[k] + move;
                } else if (k >= touch && k <= release) {
                    move = k == loose ? PlanReach.falling(PlanReach.CLIMB) : PlanReach.CLIMB;
                    next = (k == touch ? caught : y[k]) + move;
                } else if (leg.bumped() && !bumped && next > leg.roof) {
                    stands.set(k, scene.under(leg.roof));
                    next = leg.roof;
                    move = 0.0;
                    bumped = true;
                }
                if (leg.brushes(k - left + leg.leave) && k > 0) {
                    stands.set(k, Collections.singletonList(scene.column(map.ladders[leg.rung])));
                }
                if (k >= touch && k <= release) {
                    PlanLadder ladder = map.ladders[on(climb, k - left + leg.leave)];
                    y[k] = k == touch ? caught : y[k];
                    stands.set(k, Collections.singletonList(k == loose ? before(ladder) : beyond(ladder)));
                    if (k != loose) {
                        relax.halt(ladder.normalX != 0, k, ladder.wall);
                    }
                }
                if (k == end - 1) {
                    next = map.surfaces[to.surface].height;
                }
                boolean first = k == left && at.surface >= 0;
                tick(k, next, first ? leg.exit == WindowContact.Exit.JUMP ? STRAIGHT * push + PlanReach.SPRINT_JUMP : push : hangs && sneaks[k] ? SNEAKING * PlanReach.AIR_PUSH : PlanReach.AIR_PUSH, first ? PlanReach.DRAG * slip : PlanReach.DRAG, number);
                jumps[k] = first && leg.exit == WindowContact.Exit.JUMP;
                slips[k] = grown < -PlanReach.SLIDE && !hangs && !(k >= touch && k <= release) && !leg.brushes(k - left + leg.leave);
                holds[k] = k >= enter && !slips[k];
                grips[k] = k >= touch && k <= release ? on(climb, k - left + leg.leave) : PlanMap.NONE;
                if (leg.exit == WindowContact.Exit.STEP && first) {
                    low[k] = Math.max(y[k], next);
                }
                vy = PlanReach.falling(move);
            }
            for (RouteOrderLabel.Bump bump : to.bumps) {
                relax.halt(bump.side < 2, left + bump.tick, bump.wall);
            }
            stands.set(end - 1, leg.floor >= 0 ? map.surfaces[leg.floor].rects : leg.exit == WindowContact.Exit.STEP ? null : map.surfaces[to.surface].rects);
            if (leg.floor >= 0 || leg.exit == WindowContact.Exit.STEP) {
                stands.set(end, map.surfaces[to.surface].rects);
                low[end - 1] = Math.max(y[end - 1], y[end]);
            }
        }
    }

    static int on(PlanReach.Climb climb, int tick) {
        return climb.turn >= 0 && tick >= climb.turn ? climb.beside : climb.ladder;
    }

    private static double[] before(PlanLadder ladder) {
        double[] r = ladder.strip().clone();
        int along = ladder.normalX != 0 ? 0 : 2;
        boolean up = ladder.normalX + ladder.normalZ > 0;
        r[along] = up ? ladder.wall - 1.0 : ladder.wall;
        r[along + 1] = up ? ladder.wall : ladder.wall + 1.0;
        return r;
    }

    private static double[] beyond(PlanLadder ladder) {
        double[] r = ladder.strip().clone();
        int along = ladder.normalX != 0 ? 0 : 2;
        boolean up = ladder.normalX + ladder.normalZ > 0;
        r[along] = up ? ladder.wall : ladder.wall - BEYOND;
        r[along + 1] = up ? ladder.wall + BEYOND : ladder.wall;
        return r;
    }

    boolean solve(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        if (tries(label, hops, wishX, wishZ, goal, most)) {
            return true;
        }
        for (int more = 0; more < BUMPS && label.miss < FAR; more++) {
            List<RouteOrderLabel.Bump> before = label.bumps;
            List<RouteOrderLabel.Bump> best = null;
            double least = LESS * label.miss;
            for (RouteOrderLabel.Bump bump : pressed(label)) {
                label.bumps = new ArrayList<RouteOrderLabel.Bump>(before);
                label.bumps.add(bump);
                if (tries(label, hops, wishX, wishZ, goal, most)) {
                    return true;
                }
                if (label.miss < least) {
                    least = label.miss;
                    best = label.bumps;
                }
            }
            label.bumps = best == null ? before : best;
            tries(label, hops, wishX, wishZ, goal, most);
            if (best == null) {
                return false;
            }
        }
        return false;
    }

    private List<RouteOrderLabel.Bump> pressed(RouteOrderLabel label) {
        int left = label.leaves() - offset;
        double[] most = new double[RouteOrderDual.SIDES];
        int[] first = new int[RouteOrderDual.SIDES];
        for (int t = left + 1; t < n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                if (walls[side][t] != null && !halted(side < 2, t) && relax.price(t, side) > PRESSED) {
                    first[side] = first[side] == 0 ? t : first[side];
                    most[side] = Math.max(most[side], relax.price(t, side));
                }
            }
        }
        List<RouteOrderLabel.Bump> out = new ArrayList<RouteOrderLabel.Bump>();
        for (int side = 0; side < RouteOrderDual.SIDES; side++) {
            for (int t = first[side]; most[side] > 0.0 && t > left && t >= first[side] - EARLIER; t--) {
                double[] b = walls[side][first[side]];
                boolean stands = b[4] < high[t] + BODY - SAME && b[5] > low[t] + SAME;
                if (stands && !halted(side < 2, t)) {
                    out.add(new RouteOrderLabel.Bump(t - left, side, face(b, side)));
                }
            }
        }
        return out;
    }

    private boolean tries(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
        shortly = false;
        if (once(label, hops, wishX, wishZ, goal, most)) {
            return true;
        }
        boolean turned = false;
        for (double[][] trail : trails) {
            turned |= trail != null;
        }
        if (!turned) {
            return false;
        }
        double miss = label.miss;
        shortly = true;
        boolean lands = once(label, hops, wishX, wishZ, goal, most);
        if (!lands && miss < label.miss) {
            shortly = false;
            once(label, hops, wishX, wishZ, goal, most);
        }
        return lands;
    }

    private boolean once(RouteOrderLabel label, int hops, double wishX, double wishZ, List<double[]> goal, double most) {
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
            for (double[][] wall : walls) {
                wall[i] = null;
            }
        }
        sides.clear();
        this.chain = chain;
        this.offset = from;
        this.trails = new double[chain.size()][][];
        relax.begin(n);
        legs(chain, from);
        if (goal != null) {
            stands.set(n, goal);
        }
        low[n] = y[n];
        high[n] = y[n];
        for (int k = 0; k < n; k++) {
            boolean slow = k == 0 ? anchor.before == null && !anchor.sprints : sneaks[k - 1] || grips[k - 1] >= 0 || halted(true, k - 1) || halted(false, k - 1);
            relax.push[k] *= slow && relax.push[k] <= PlanReach.AIR_PUSH ? WALKING : 1.0;
        }
        for (int t = 1; t <= n; t++) {
            if (stands.get(t) != null && stands.get(t).size() == 1) {
                double[] rect = stands.get(t).get(0);
                bound(t, 0, INSIDE - rect[0]);
                bound(t, 1, rect[1] - INSIDE);
                bound(t, 2, INSIDE - rect[2]);
                bound(t, 3, rect[3] - INSIDE);
            }
        }
        for (RouteOrderLabel to : chain) {
            for (RouteOrderLabel.Bump bump : to.bumps) {
                bound(to.leaves() - from + bump.tick, bump.side ^ 1, (bump.side & 1) == 0 ? bump.wall : -bump.wall);
            }
        }
        startX = known.x[from];
        startZ = known.z[from];
        startMoveX = anchor.before == null ? anchor.moveX : anchor.moves(known, 0);
        startMoveZ = anchor.before == null ? anchor.moveZ : anchor.moves(known, 1);
        glide();
        label.miss = settle(wishX, wishZ, most);
        if (label.miss > most) {
            return false;
        }
        keep(label, known, from);
        return true;
    }

    private void glide() {
        double x = startX;
        double z = startZ;
        double moveX = startMoveX;
        double moveZ = startMoveZ;
        relax.freeX[0] = x;
        relax.freeZ[0] = z;
        for (int t = 0; t < n; t++) {
            boolean fromX = halted(true, t);
            boolean fromZ = halted(false, t);
            x = fromX ? relax.halt(true, t) : x;
            z = fromZ ? relax.halt(false, t) : z;
            moveX *= fromX || relax.stillX[t] ? 0.0 : t == 0 ? 1.0 : relax.drag[t - 1];
            moveZ *= fromZ || relax.stillZ[t] ? 0.0 : t == 0 ? 1.0 : relax.drag[t - 1];
            x += moveX;
            z += moveZ;
            relax.freeX[t + 1] = x;
            relax.freeZ[t + 1] = z;
        }
    }

    double carried(boolean alongX, int t) {
        double[] place = alongX ? relax.placeX : relax.placeZ;
        double before = t < 2 || !halted(alongX, t - 1) ? place[Math.max(0, t - 1)] : relax.halt(alongX, t - 1);
        return t == 0 || halted(alongX, t) || (alongX ? relax.stillX : relax.stillZ)[t] ? 0.0 : relax.drag[t - 1] * (place[t] - before);
    }

    void still(boolean alongX, int t) {
        relax.still(alongX, t);
        int side = RouteOrderDual.STEP + (alongX ? 0 : 2);
        double most = (STILL - STILL_ROOM) / relax.drag[t - 1];
        bound(t - 1, side, most);
        bound(t - 1, side + 1, most);
        glide();
    }

    void moving(boolean alongX, int t, boolean up) {
        int side = RouteOrderDual.STEP + (alongX ? 0 : 2) + (up ? 0 : 1);
        bound(t - 1, side, -(STILL + STILL_ROOM) / relax.drag[t - 1]);
        glide();
    }

    private double settle(double wishX, double wishZ, double most) {
        double miss = 0.0;
        boolean open = true;
        for (int round = 0; round < ROUNDS && open; round++) {
            solved++;
            miss = relax.solve(WISH * wishX, WISH * wishZ, AHEAD);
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

    boolean halted(boolean alongX, int t) {
        return !Double.isNaN(relax.halt(alongX, t));
    }

    void lean(int k, double x, double z) {
        relax.leanX[k] = x;
        relax.leanZ[k] = z;
    }

    void pin(int k) {
        relax.pin(k);
    }

    int ticks() {
        return n;
    }

    boolean jumps(int k) {
        return jumps[k];
    }

    boolean sneaks(int k) {
        return sneaks[k];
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

    private static int landing(double[][] known) {
        int t = 1;
        while (t + 1 < known.length && known[t][3] == 0.0) {
            t++;
        }
        return t;
    }

    String against(double[][] known) {
        StringBuilder out = new StringBuilder();
        for (int t = 1; t <= n; t++) {
            if (offset + t >= known.length || Math.abs(known[offset + t][1] - y[t]) > ALIKE) {
                return offset + t >= known.length || offset > 0 || n != landing(known) ? null : String.format(Locale.ROOT, "! height at %d planned %.4f real %.4f", t, y[t], known[t][1]);
            }
        }
        for (int t = 1; t <= n; t++) {
            for (int side = 0; side < RouteOrderDual.SIDES; side++) {
                double at = known[offset + t][side < 2 ? 0 : 2];
                double over = ((side & 1) == 0 ? -at : at) - relax.bound(t, side);
                double place = side < 2 ? relax.placeX[t] : relax.placeZ[t];
                double broken = ((side & 1) == 0 ? -place : place) - relax.bound(t, side);
                if (broken > INSIDE) {
                    out.append(String.format(Locale.ROOT, " | plan breaks tick %d %s %.3f by %.3f real %.3f%s", offset + t, new String[]{"x>", "x<", "z>", "z<"}[side], (side & 1) == 0 ? -relax.bound(t, side) : relax.bound(t, side), broken, at, halted(side < 2, t) ? " wall" : ""));
                }
                if (over > INSIDE + CLEAR && !halted(side < 2, t)) {
                    out.append(String.format(Locale.ROOT, " | tick %d %s %.3f real %.3f planned %.3f", offset + t, new String[]{"x>", "x<", "z>", "z<"}[side], (side & 1) == 0 ? -relax.bound(t, side) : relax.bound(t, side), at, side < 2 ? relax.placeX[t] : relax.placeZ[t]));
                }
            }
        }
        for (int leg = 0; leg < trails.length && out.length() > 0; leg++) {
            out.append(String.format(Locale.ROOT, " | trail %d %s:", leg, trails[leg] == null ? "unused" : ""));
            for (int k = 0; trails[leg] != null && k < trails[leg].length; k++) {
                out.append(String.format(Locale.ROOT, " %.2f,%.2f", trails[leg][k][0], trails[leg][k][1]));
            }
        }
        return out.toString();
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
            double[] rung = t < n && slips[t] ? scene.rung(x, z, y[t]) : null;
            if (rung != null) {
                more |= out(t, rung, x, z);
                continue;
            }
            more |= t < n && holds[t] && scene.rung(x, z, y[t]) != null && slowed(t);
            for (double[] b : halted(true, t) || halted(false, t) ? Collections.<double[]>emptyList() : scene.at(x, z)) {
                if (inside(b, x, z) && b[4] < to - SAME && b[5] > from + SAME) {
                    more |= out(t, b, x, z);
                    break;
                }
            }
        }
        return more;
    }

    private boolean slowed(int t) {
        double moveX = relax.placeX[t + 1] - (halted(true, t) ? relax.halt(true, t) : relax.placeX[t]);
        double moveZ = relax.placeZ[t + 1] - (halted(false, t) ? relax.halt(false, t) : relax.placeZ[t]);
        double most = PlanReach.SLIDE + INSIDE;
        boolean added = moveX < -most && bound(t, RouteOrderDual.STEP, PlanReach.SLIDE);
        added |= moveX > most && bound(t, RouteOrderDual.STEP + 1, PlanReach.SLIDE);
        added |= moveZ < -most && bound(t, RouteOrderDual.STEP + 2, PlanReach.SLIDE);
        added |= moveZ > most && bound(t, RouteOrderDual.STEP + 3, PlanReach.SLIDE);
        return added;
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

    private double[][] trail(int leg) {
        RouteOrderLabel to = chain.get(leg);
        if (trails[leg] == null) {
            trails[leg] = new double[0][];
            int from = to.before.tick - offset;
            int until = to.tick - offset;
            double[] start = {relax.placeX[from], relax.placeZ[from]};
            double[] end = {relax.placeX[until], relax.placeZ[until]};
            double[][] found = trail(to, from, until, start, end);
            trails[leg] = found == null ? trails[leg] : found;
        }
        return trails[leg];
    }

    private double[][] trail(RouteOrderLabel to, int from, int until, double[] start, double[] end) {
        PlanCells[] layers = new PlanCells[until - from + 1];
        PlanCells cells = to.before.cells;
        for (int k = from; k < until && cells != null; k++) {
            if (k < from + to.run) {
                cells = reach.within(cells, map.support[to.before.surface]);
            }
            if (grips[k] >= 0) {
                cells = cells == null ? null : reach.within(cells, map.strips[grips[k]]);
            }
            for (int i = 0; slips[k] && i < map.ladders.length; i++) {
                cells = cells == null || map.ladders[i].wet() || !map.ladders[i].spans(y[k]) ? cells : reach.without(cells, map.columns[i]);
            }
            if (k == until - 1 && to.leg.floor < 0 && to.leg.exit != WindowContact.Exit.STEP) {
                cells = cells == null ? null : reach.within(cells, map.support[to.surface]);
            }
            PlanCells open = cells == null ? null : reach.within(cells, map.free(low[k], high[k] + BODY));
            layers[k - from] = open;
            if (open == null) {
                return null;
            }
            double distance = (grips[k] >= 0 ? 0.0 : cells.speed) + relax.push[k];
            cells = reach.travelled(open, distance, distance * relax.drag[k], y[k + 1], y[k + 1], y[k + 1] + BODY);
        }
        layers[until - from] = cells;
        if (cells == null) {
            return null;
        }
        double[][] out = new double[until - from + 1][];
        end = shortly ? map.nearest(cells, null, start[0], start[1]) : end;
        double[] at = end;
        for (int k = until - from; k >= 0; k--) {
            double part = 1.0 / (k + 1);
            double[] aim = k == until - from ? end : new double[]{at[0] + part * (start[0] - at[0]), at[1] + part * (start[1] - at[1])};
            PlanCells near = k == until - from ? null : reach.within(reach.moved(map.only(at[0], at[1]), STRIDE, 0.0, 0.0), layers[k]);
            at = map.nearest(near == null ? layers[k] : near, null, aim[0], aim[1]);
            if (at == null) {
                return null;
            }
            out[k] = at;
        }
        for (int sweep = 0; sweep < SWEEPS; sweep++) {
            for (int k = 0; k < (shortly ? out.length : out.length - 1); k++) {
                double[] last = k == 0 ? start : out[k - 1];
                double[] next = k + 1 == out.length ? last : out[k + 1];
                double[] middle = {0.5 * (last[0] + next[0]), 0.5 * (last[1] + next[1])};
                middle = k == 0 ? start : middle;
                double[] cell = map.nearest(layers[k], null, middle[0], middle[1]);
                out[k] = Math.abs(cell[0] - middle[0]) < CELL && Math.abs(cell[1] - middle[1]) < CELL ? middle : cell;
            }
        }
        return out;
    }

    private int along(int tick, double[] b) {
        int leg = hop[Math.min(tick, n - 1)] - 1;
        double[][] trail = trail(leg);
        int at = tick - (chain.get(leg).before.tick - offset);
        if (trail.length == 0) {
            return -1;
        }
        double[] q = trail[at];
        int best = -1;
        double most = -SAME_SIDE;
        for (int side = 0; side < 4; side++) {
            double clear = ((side & 1) == 0 ? 1.0 : -1.0) * ((side < 2 ? q[0] : q[1]) - face(b, side));
            if (clear > most) {
                most = clear;
                best = side;
            }
        }
        return best;
    }

    private boolean out(int tick, double[] b, double x, double z) {
        List<Object> key = Arrays.<Object>asList(System.identityHashCode(b), hop[Math.min(tick, n - 1)]);
        Integer side = along(tick, b);
        side = side < 0 ? sides.get(key) : side;
        if (side == null) {
            side = side(tick, b);
            sides.put(key, side);
        }
        double face = face(b, side);
        double deep = side < 2 ? Math.abs(face - x) : Math.abs(face - z);
        double limit = (side & 1) == 0 ? -(face + CLEAR) : face - CLEAR;
        if (!bound(tick, side, limit)) {
            return false;
        }
        walls[side][tick] = b;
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

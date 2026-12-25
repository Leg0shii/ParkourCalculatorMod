package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;

final class HopPath {

    private static final double MOST_ROOM = 0.02;
    private static final double ENOUGH = 0.004;
    private static final double LEAST = 2.0e-7;
    private static final double NEARLY = -2.0e-3;
    private static final double ALMOST = -1.0e-2;
    private static final double[] KEPT = {0.3, 0.8};
    private static final double FINE = 1.0e-7;
    private static final double TINY = 1.0e-9;
    private static final double TOUCH = 1.0e-7;
    private static final double OUTSIDE = 1.0e-6;
    private static final double QUICK = 0.005 + 1.0e-5;
    private static final double SLOW = 0.005 - 1.0e-5;
    private static final int CUTS = 8;
    private static final int FORKS = 12;
    private static final double NEAR = 3.0e-3;
    private static final double DEEP = 0.05;
    private static final int MOST_WAYS = 600;
    private static final int FEW_WAYS = 40;
    private static final int LEANS = 2;
    private static final double SLANT = 45.0;
    private static final int CLAMPS = 8;
    private static final int SETTLED = 2;
    private static final double LADDER = MovementRules.LADDER_SPEED;
    private static final int LANDINGS = 8;
    private static final double[] LEAPS = {0.0, 0.29, -0.29, 0.58, -0.58, 0.87, -0.87, 1.16, -1.16, 1.5, -1.5, 1.9, -1.9, 2.5, -2.5};
    private static final double SLANTED = 0.1;
    private static final int MOST_FIXES = 60;
    private static final double FULL = 0.99;
    private static final double HALF = 0.5;
    private static final double ARC = Math.cos(0.15);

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

    private final FastPlayer start;
    private FastPlayer begin;
    private HopNode.Anchor anchor;
    private static final double SAME = 2.0e-5;
    private boolean fresh;
    private FastPlayer join;
    private int[] heldKeys = new int[0];
    private float[] heldYaws;
    boolean anchors;
    private final HopGoal goal;
    private final BooleanSupplier stopped;
    private final HopDesk desk = new HopDesk();
    private final int[] keys = new int[HopDesk.MOST];
    private final float[] yaws = new float[HopDesk.MOST];
    private final double[][] error = new double[2][HopDesk.MOST];
    private final double[][] fixed = new double[2][HopDesk.MOST];
    private final double[][] aimed = new double[2][HopDesk.MOST];
    private final boolean[] slants = new boolean[HopDesk.MOST];
    private final double[][] flowed = new double[HopDesk.MOST][];
    int first;
    private int most = MOST_WAYS;
    private int tries;
    private int forks;
    private boolean leans;
    private double room = KEPT[0];
    private HopSides kept;
    private HopNode[] line;
    private int ticks;
    double miss;
    long solves;
    long cap = Long.MAX_VALUE;
    long landings;

    HopPath(FastPlayer start, HopGoal goal, BooleanSupplier stopped) {
        this.start = start;
        this.goal = goal;
        this.stopped = stopped;
    }

    boolean opens(HopNode end, Landed landed) {
        return opens(end, landed != null, landed);
    }

    boolean opens(HopNode end, boolean exact, Landed landed) {
        line = end.line();
        ticks = end.tick;
        HopNode root = end.root();
        anchor = root == null ? null : root.anchor;
        begin = anchor == null ? start : anchor.player;
        if (anchor != null) {
            line = Arrays.copyOfRange(line, root.tick, line.length);
            ticks -= root.tick;
        }
        HopSides known = null;
        for (HopNode at = end.before; at != null && known == null && at != root; at = at.before) {
            known = at.sides;
        }
        return opens(end, known, exact, landed);
    }

    private static double side(int keys) {
        int ahead = ((keys & FastMovement.W) != 0 ? 1 : 0) - ((keys & FastMovement.S) != 0 ? 1 : 0);
        int left = ((keys & FastMovement.A) != 0 ? 1 : 0) - ((keys & FastMovement.D) != 0 ? 1 : 0);
        return Math.toDegrees(StrictMath.atan2(left, ahead));
    }

    void joins(HopNode end, int tick, int at, FastPlayer[] old, int[] keys, float[] yaws, Landed landed) {
        heldKeys = keys;
        heldYaws = yaws;
        HopNode[] whole = end.line();
        line = Arrays.copyOfRange(whole, tick, tick + at + 1);
        ticks = at;
        anchor = null;
        begin = start;
        fresh = true;
        HopSides known = null;
        for (HopNode node = end; node != null; node = node.root()) {
            int past = node.root() == null ? -tick : node.root().tick - tick;
            for (HopSides side = node.sides; side != null; side = side.before) {
                known = side.tick + past < 0 || side.tick + past > at ? known : new HopSides(known, side.tick + past, side.side, side.limit);
            }
        }
        for (int i = at - 1; old != null && i <= at; i++) {
            double[] spot = {old[i].posX, old[i].posX, old[i].posZ, old[i].posZ};
            for (int side = 0; side < 4; side++) {
                known = new HopSides(known, i, side, spot[side] + (side % 2 == 0 ? SAME : -SAME));
            }
        }
        anchors = old != null;
        join = old == null ? null : old[at];
        opens(whole[tick + at], known, true, landed);
    }

    private boolean opens(HopNode end, HopSides known, boolean exact, Landed landed) {
        Arrays.fill(flowed, null);
        leans = exact;
        miss = Double.POSITIVE_INFINITY;
        PriorityQueue<Way> open = new PriorityQueue<Way>(Comparator.comparingDouble((Way way) -> way.hope));
        open.add(new Way(known, 0.0));
        if (known != null) {
            open.add(new Way(null, 1.0));
        }
        long from = solves;
        boolean out = false;
        Set<List<Double>> seen = new HashSet<List<Double>>();
        List<double[]> dead = new ArrayList<double[]>();
        for (int ways = 0; !open.isEmpty() && !stopped.getAsBoolean(); ways++) {
            if (ways >= most || solves - from > cap) {
                end.vague = true;
                return true;
            }
            Way way = open.poll();
            dress(way.sides);
            if (!fresh && isProven()) {
                ways--;
                continue;
            }
            double[] room = room();
            if (isShut() || isInside(room, dead) || !seen.add(DoubleStream.of(room).boxed().collect(Collectors.toList()))) {
                ways--;
                continue;
            }
            if (!solve()) {
                miss = Math.min(miss, -desk.margin);
                dead.add(room);
                if (!exact) {
                    prove();
                }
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
            end.sides = fresh ? end.sides : way.sides;
            if (landed == null) {
                return true;
            }
            out = true;
            if (lands(way.sides, landed)) {
                end.sides = fresh ? end.sides : kept;
                return true;
            }
        }
        return out;
    }

    HopSides kept() {
        return kept;
    }

    private boolean isProven() {
        for (int i = 0; i <= ticks; i++) {
            List<double[][]> known = line[i].proofs;
            for (int k = known == null ? -1 : known.size() - 1; k >= 0; k--) {
                double[][] proof = known.get(k);
                int at = 1;
                while (at < proof.length && holds(proof[at])) {
                    at++;
                }
                if (at == proof.length) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean holds(double[] item) {
        int axis = (int) item[0];
        int i = (int) item[1];
        return item[2] > 0.0 ? desk.low[axis][i] >= item[3] : -desk.high[axis][i] >= item[3];
    }

    private void prove() {
        if (!desk.refuted) {
            return;
        }
        for (int i = 0; i < ticks; i++) {
            if (line[i + 1].flow != null || branches(0, i) || branches(1, i)) {
                return;
            }
        }
        double[][] proof = desk.proof(ALMOST);
        if (proof == null) {
            return;
        }
        HopNode home = line[(int) proof[0][0]];
        List<double[][]> more = home.proofs == null ? new ArrayList<double[][]>() : new ArrayList<double[][]>(home.proofs);
        more.add(proof);
        home.proofs = more;
    }

    private boolean branches(int axis, int i) {
        return desk.drag[axis][i] != keeps(i) || desk.edge[axis][i] == desk.edge[axis][i];
    }

    boolean isBlamed(HopNode end, boolean exact) {
        most = exact ? MOST_WAYS : FEW_WAYS;
        boolean opens = opens(end, exact, null);
        most = MOST_WAYS;
        return !opens;
    }

    private double[] room() {
        int n = ticks + 1;
        double[] out = new double[4 * n];
        for (int axis = 0; axis < 2; axis++) {
            for (int i = 0; i < n; i++) {
                out[axis * n + i] = desk.low[axis][i];
                out[(axis + 2) * n + i] = -desk.high[axis][i];
            }
        }
        return out;
    }

    private boolean isShut() {
        for (int axis = 0; axis < 2; axis++) {
            for (int i = 1; i <= ticks; i++) {
                if (!pinned(axis, i - 1) && desk.high[axis][i] - desk.low[axis][i] < 2.0 * LEAST) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isInside(double[] room, List<double[]> others) {
        for (double[] other : others) {
            int i = 0;
            while (i < room.length && room[i] >= other[i]) {
                i++;
            }
            if (i == room.length) {
                return true;
            }
        }
        return false;
    }

    private void dress(HopSides sides) {
        desk.clear(ticks);
        desk.at[0][0] = begin.posX;
        desk.at[1][0] = begin.posZ;
        desk.speed[0][0] = cut(begin.motionX) * (line[0].caught ? HopTree.WEB : 1.0);
        desk.speed[1][0] = cut(begin.motionZ) * (line[0].caught ? HopTree.WEB : 1.0);
        for (int i = 0; i < ticks; i++) {
            HopNode next = line[i + 1];
            desk.push[i] = next.push;
            desk.more[0][i] = flow(0, i);
            desk.more[1][i] = flow(1, i);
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
                if (next.shore != null) {
                    desk.nextLow[1 - axis][i + 1] = next.shore[0];
                    desk.nextHigh[1 - axis][i + 1] = next.shore[1];
                }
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

    private double keeps(int i) {
        return line[i + 1].drag * (line[i + 1].caught ? HopTree.WEB : 1.0);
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
        if (!leans) {
            return solve(false) || desk.margin > ALMOST && cuts();
        }
        return solve(true) && isTrue() || desk.margin > ALMOST && (forks() || cuts() && settle());
    }

    private boolean solve(boolean stills) {
        for (int axis = 0; axis < 2; axis++) {
            for (int i = 0; i < ticks; i++) {
                desk.cap[axis][i] = Double.NaN;
                desk.edge[axis][i] = Double.NaN;
                desk.drag[axis][i] = keeps(i);
            }
        }
        for (int round = 0; round < CLAMPS; round++) {
            boolean solved = solveOnce(ALMOST);
            boolean flows = round < CLAMPS - 1 && flows();
            if (!solved && !flows) {
                return false;
            }
            boolean clamped = clamps();
            boolean stopped = stills && stops(round);
            if (!flows && !clamped && !stopped) {
                break;
            }
        }
        return desk.margin >= (leans ? LEAST : NEARLY);
    }

    private boolean forks() {
        solve(false);
        forks = FORKS;
        return desk.margin >= LEAST && fork();
    }

    private boolean settle() {
        forks = FORKS;
        return fork();
    }

    private boolean isTrue() {
        for (int i = 0; i < ticks - 1; i++) {
            for (int axis = 0; axis < 2; axis++) {
                double v = desk.speed[axis][i + 1];
                if (v != 0.0 && Math.abs(v) < SLOW + TINY && !pinned(axis, i)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean fork() {
        for (int i = 0; i < ticks - 1; i++) {
            for (int axis = 0; axis < 2; axis++) {
                double v = desk.speed[axis][i + 1];
                if (v != 0.0 && Math.abs(v) < SLOW + TINY && !pinned(axis, i)) {
                    return fork(axis, i, Math.signum(v));
                }
            }
        }
        return true;
    }

    private boolean fork(int axis, int i, double way) {
        double drag = desk.drag[axis][i];
        double edge = desk.edge[axis][i];
        double side = desk.side[axis][i];
        double[][] cases = {{0.0, way * SLOW, -way}, {drag, way * QUICK, way}, {drag, -way * QUICK, -way}};
        for (double[] one : cases) {
            if (forks <= 0) {
                return false;
            }
            desk.drag[axis][i] = one[0];
            desk.edge[axis][i] = one[1] / line[i + 1].drag;
            desk.side[axis][i] = one[2];
            if (solveOnce(ALMOST) && desk.margin >= LEAST && fork()) {
                return true;
            }
            forks--;
        }
        desk.drag[axis][i] = drag;
        desk.edge[axis][i] = edge;
        desk.side[axis][i] = side;
        return false;
    }

    private boolean cuts() {
        boolean exact = leans;
        leans = false;
        boolean out = (!exact || solveOnce(ALMOST)) && cuts(exact ? LEAST : NEARLY);
        leans = exact;
        return out && (!exact || solveOnce(ALMOST));
    }

    private boolean cuts(double least) {
        boolean[][] kept = new boolean[2][ticks];
        for (int tries = 0; tries < CUTS; tries++) {
            double was = desk.margin;
            desk.bound();
            double all = 0.0;
            double most = 0.0;
            int axis = 0;
            int at = 0;
            for (int a = 0; a < 2; a++) {
                for (int i = 0; i < ticks - 1; i++) {
                    double v = desk.speed[a][i + 1];
                    if (Math.abs(v) >= 2.0 * SLOW || v == 0.0 || kept[a][i] || pinned(a, i) || desk.edge[a][i] == desk.edge[a][i]) {
                        continue;
                    }
                    double gain = -desk.worth[a][i + 1] * Math.signum(v) * Math.min(SLOW, Math.abs(v));
                    all += Math.abs(desk.worth[a][i + 1]) * SLOW;
                    if (gain > most) {
                        most = gain;
                        axis = a;
                        at = i;
                    }
                }
            }
            if (was + all < least) {
                return false;
            }
            kept[axis][at] = true;
            double side = -Math.signum(desk.speed[axis][at + 1]);
            desk.drag[axis][at] = 0.0;
            desk.side[axis][at] = side;
            desk.edge[axis][at] = -side * SLOW / line[at + 1].drag;
            boolean solved = solveOnce(ALMOST);
            if (solved && desk.margin >= least) {
                return true;
            }
            if (!solved || desk.margin <= was) {
                desk.drag[axis][at] = keeps(at);
                desk.edge[axis][at] = Double.NaN;
                if (!solveOnce(ALMOST)) {
                    return false;
                }
            }
        }
        return false;
    }

    private boolean clamps() {
        boolean out = false;
        for (int axis = 0; axis < 2; axis++) {
            double speed = desk.speed[axis][0];
            for (int i = 0; i < ticks; i++) {
                double from = speed + desk.more[axis][i];
                double w = from + desk.push[i] * desk.input[axis][i];
                boolean most = desk.edge[axis][i] == desk.edge[axis][i];
                boolean capped = desk.cap[axis][i] == desk.cap[axis][i];
                if (line[i + 1].clamps && !pinned(axis, i) && !capped && Math.abs(w) > LADDER - (most && leans ? NEAR : -TINY)) {
                    capped = most || Math.abs(from) - desk.push[i] > LADDER;
                    desk.cap[axis][i] = capped ? Math.signum(w) * LADDER : Double.NaN;
                    desk.edge[axis][i] = Math.signum(w) * LADDER;
                    desk.side[axis][i] = capped ? Math.signum(w) : -Math.signum(w);
                    out = true;
                }
                w = line[i + 1].clamps ? Math.max(-LADDER, Math.min(LADDER, w)) : w;
                speed = pinned(axis, i) ? 0.0 : w * desk.drag[axis][i];
            }
        }
        return out;
    }

    private boolean flows() {
        boolean out = false;
        for (int i = 0; i < ticks; i++) {
            if (line[i + 1].flow != null) {
                double[] next = line[i].scene.water.flow(desk.at[0][i], line[i].y, desk.at[1][i]);
                if (next[0] != flow(0, i) || next[2] != flow(1, i)) {
                    desk.more[0][i] += next[0] - flow(0, i);
                    desk.more[1][i] += next[2] - flow(1, i);
                    flowed[i] = next;
                    out = true;
                }
            }
        }
        return out;
    }

    private boolean stops(int round) {
        boolean out = false;
        for (int i = 0; i < ticks - 1; i++) {
            for (int axis = 0; axis < 2; axis++) {
                double was = desk.drag[axis][i];
                if (pinned(axis, i)) {
                    continue;
                }
                double way = desk.at[axis][i + 1] - desk.at[axis][i];
                boolean slow = cut(way * line[i + 1].drag) == 0.0;
                boolean still = slow && (was == 0.0 || round < SETTLED);
                if (slow && !still && desk.edge[axis][i] != desk.edge[axis][i]) {
                    desk.side[axis][i] = way < 0.0 ? -1.0 : 1.0;
                    desk.edge[axis][i] = desk.side[axis][i] * QUICK / line[i + 1].drag;
                    out = true;
                }
                desk.drag[axis][i] = still ? 0.0 : keeps(i);
                out |= desk.drag[axis][i] != was;
            }
        }
        return out;
    }

    private boolean solveOnce(double least) {
        solves++;
        desk.refuted = false;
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
        if (!desk.widest(MOST_ROOM, ENOUGH, least)) {
            return false;
        }
        if (!leans) {
            return true;
        }
        double kept = desk.margin < 0.0 ? desk.margin - LEAST : desk.margin * room;
        for (int i = 0; i < ticks; i++) {
            double x = desk.at[0][ticks] - desk.at[0][0];
            double z = desk.at[1][ticks] - desk.at[1][0];
            double far = Math.max(TINY, Far.of(x, z));
            desk.aim[0][i] = x / far;
            desk.aim[1][i] = z / far;
        }
        for (int round = 0; round < LEANS; round++) {
            desk.lean(kept, FINE);
            for (int i = 0; i < ticks; i++) {
                double far = Math.max(TINY, Far.of(desk.input[0][i], desk.input[1][i]));
                desk.aim[0][i] = desk.input[0][i] / far;
                desk.aim[1][i] = desk.input[1][i] / far;
            }
        }
        return true;
    }

    private List<Hit> hits() {
        List<Hit> out = new ArrayList<Hit>();
        for (int i = first; i < ticks; i++) {
            HopNode next = line[i + 1];
            HopScene scene = line[i].scene;
            double y0 = line[i].y;
            double y1 = next.y;
            Hit hit = next.flow == null ? hit(i, scene.water.at(y0), desk.at[0][i], desk.at[1][i], true) : null;
            hit = hit == null && next.rung == null && next.flow == null ? hit(i, scene.cells(y0), desk.at[0][i], desk.at[1][i], true) : hit;
            if (hit == null && next.kind != HopNode.Kind.STEP && y0 != y1) {
                hit = hit(i, scene.sweep(y0, y1), desk.at[0][i], desk.at[1][i], true);
            }
            double[][] body = scene.body(y1);
            hit = hit == null && next.side < 0 && next.kind != HopNode.Kind.EDGE ? hit(i, body, desk.at[0][i + 1], desk.at[1][i], false) : hit;
            hit = hit == null ? hit(i, body, desk.at[0][i + 1], desk.at[1][i + 1], false) : hit;
            hit = hit == null && !next.caught ? hit(i + 1, scene.webs(y1), desk.at[0][i + 1], desk.at[1][i + 1], true) : hit;
            if (hit != null && (out.isEmpty() || Arrays.equals(hit.rect, out.get(0).rect))) {
                out.add(hit);
            } else if (!out.isEmpty()) {
                break;
            }
        }
        return out;
    }

    private Hit hit(int i, double[][] rects, double x, double z, boolean here) {
        double least = (i == 0 ? TOUCH : TINY) + Math.max(0.0, -desk.margin);
        for (double[] r : rects) {
            if (x > r[0] + least && x < r[1] - least && z > r[2] + least && z < r[3] - least) {
                return new Hit(i, r, here);
            }
        }
        return null;
    }

    private void split(Way way, List<Hit> hits, PriorityQueue<Way> open) {
        int n = hits.size();
        double[][] first = new double[4][n + 1];
        double[][] rest = new double[4][n + 1];
        for (int side = 0; side < 4; side++) {
            for (int k = 0; k < n; k++) {
                first[side][k + 1] = first[side][k] + deep(hits.get(k), side);
            }
            for (int k = n - 1; k >= 0; k--) {
                rest[side][k] = rest[side][k + 1] + deep(hits.get(k), side);
            }
            if (rest[side][0] < Double.POSITIVE_INFINITY) {
                open.add(new Way(past(way.sides, hits, 0, n, side), way.hope + rest[side][0]));
            }
        }
        for (int a = 0; a < 4; a++) {
            for (int b = 0; b < 4; b++) {
                for (int k = 1; k < n && a / 2 != b / 2; k++) {
                    double sum = first[a][k] + rest[b][k];
                    if (sum < Double.POSITIVE_INFINITY) {
                        open.add(new Way(past(past(way.sides, hits, 0, k, a), hits, k, n, b), way.hope + sum));
                    }
                }
            }
        }
    }

    private HopSides cheapest(HopSides sides, List<Hit> hits) {
        double best = Double.POSITIVE_INFINITY;
        HopSides out = null;
        for (int side = 0; side < 4; side++) {
            double sum = 0.0;
            for (Hit hit : hits) {
                sum += deep(hit, side);
            }
            if (sum < best) {
                best = sum;
                out = past(sides, hits, 0, hits.size(), side);
            }
        }
        return out;
    }

    private double deep(Hit hit, int side) {
        int axis = side / 2;
        int i = axis == 0 && !hit.here ? hit.tick + 1 : hit.tick;
        double limit = limit(hit.rect, side);
        double sign = side % 2 == 0 ? 1.0 : -1.0;
        double[] box = line[i].shade.box();
        double best = side % 2 == 0 ? box[axis * 2] : box[axis * 2 + 1];
        double other = side % 2 == 0 ? desk.low[axis][i] : desk.high[axis][i];
        if (sign * (best - limit) > TINY || sign * (other - limit) > -LEAST) {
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
        if (rects == null || rects.length < 2 || stands(rects, i)) {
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

    private boolean stands(double[][] rects, int i) {
        double out = TINY + Math.max(0.0, -desk.margin);
        double[] at = {desk.at[0][i], desk.at[0][i], desk.at[1][i], desk.at[1][i]};
        for (double[] r : rects) {
            if (HopRects.gap(r, at) <= out) {
                return true;
            }
        }
        return false;
    }

    private boolean lands(HopSides sides, Landed landed) {
        boolean out = false;
        for (int i = 0; i < KEPT.length && !out; i++) {
            room = KEPT[i];
            out = replays(sides, landed);
            }
        room = KEPT[0];
        return out;
    }

    private boolean replays(HopSides sides, Landed landed) {
        kept = sides;
        for (int axis = 0; axis < 2; axis++) {
            Arrays.fill(error[axis], 0, ticks, 0.0);
            Arrays.fill(fixed[axis], 0, ticks, Double.NaN);
            Arrays.fill(aimed[axis], 0, ticks, Double.NaN);
        }
        Arrays.fill(slants, false);
        for (int i = Math.max(0, heldKeys.length - 2); i < heldKeys.length; i++) {
            double way = Math.toRadians(heldYaws[i] - side(heldKeys[i]));
            fixed[0][i] = -Math.sin(way);
            fixed[1][i] = Math.cos(way);
        }
        for (int round = 0; round < LANDINGS && !stopped.getAsBoolean(); round++) {
            if (!settles()) {
                return false;
            }
            landings++;
            write();
            FastPlayer p = begin.copy();
            Movement189 movement = Movement189.on(line[0].scene.world);
            boolean right = true;
            double x = p.posX;
            double z = p.posZ;
            double vx = desk.speed[0][0];
            double vz = desk.speed[1][0];
            for (int i = 0; i < ticks; i++) {
                p.yaw = yaws[i];
                movement.world(line[i].scene.world);
                movement.tick(p, keys[i]);
                right &= Math.abs(p.posY - line[i + 1].y) < OUTSIDE && p.onGround == line[i + 1].ground;
                boolean free = !p.collidedHorizontally || line[i + 1].hits;
                if (right && (free || p.motionX != 0.0)) {
                    vx = learn(0, i, x, p.posX, vx);
                }
                if (right && (free || p.motionZ != 0.0)) {
                    vz = learn(1, i, z, p.posZ, vz);
                }
                right &= free;
                x = p.posX;
                z = p.posZ;
                if (anchors ? right && i == ticks - 1 && (join == null || Math.abs(p.posX - join.posX) + Math.abs(p.posZ - join.posZ) < 4.0 * SAME) : goal.reached(p, line[i].scene.world) && (!goal.climbs || goal.swims || i == ticks - 1)) {
                    int past = anchor == null ? 0 : anchor.keys.length;
                    int[] allKeys = anchor == null ? new int[i + 1] : Arrays.copyOf(anchor.keys, past + i + 1);
                    float[] allYaws = anchor == null ? new float[i + 1] : Arrays.copyOf(anchor.yaws, past + i + 1);
                    System.arraycopy(keys, 0, allKeys, past, i + 1);
                    System.arraycopy(yaws, 0, allYaws, past, i + 1);
                    landed.at(allKeys, allYaws, p);
                    return true;
                }
            }
        }
        return false;
    }

    private double learn(int axis, int i, double from, double to, double speed) {
        double way = to - from;
        if (pinned(axis, i)) {
            boolean far = Math.abs(to - desk.pin[axis][i]) > OUTSIDE;
            error[axis][i] = far ? way - speed - flow(axis, i) - push(i) * input(axis, i) : error[axis][i];
            return 0.0;
        }
        if (!line[i + 1].clamps || Math.abs(way) < LADDER - TINY) {
            error[axis][i] = way - speed - flow(axis, i) - push(i) * input(axis, i);
        }
        return way * desk.drag[axis][i];
    }

    private double[] slanted(int i) {
        double side = (line[i + 1].push - MovementRules.SPRINT_JUMP_PUSH) / HopTree.SCALE * Math.sqrt(0.5);
        return new double[]{MovementRules.SPRINT_JUMP_PUSH + side, side};
    }

    private double push(int i) {
        if (slants[i]) {
            return Far.of(slanted(i)[0], slanted(i)[1]);
        }
        boolean lags = i > 0 && isFixed(i - 1) && Far.of(fixed[0][i - 1], fixed[1][i - 1]) < FULL && !line[i].ground;
        return lags ? Math.min(line[i + 1].push, MovementRules.AIR_PUSH) : line[i + 1].push;
    }

    private double flow(int axis, int i) {
        return line[i + 1].flow == null ? 0.0 : flowed[i] == null ? line[i + 1].flow[2 * axis] : flowed[i][2 * axis];
    }

    private double input(int axis, int i) {
        return isFixed(i) ? fixed[axis][i] : desk.input[axis][i];
    }

    private boolean isAimed(int i) {
        return aimed[0][i] == aimed[0][i];
    }

    private boolean isFixed(int i) {
        return fixed[0][i] == fixed[0][i];
    }

    private boolean pinned(int axis, int i) {
        return desk.pin[axis][i] == desk.pin[axis][i];
    }

    private boolean settles() {
        tries = 0;
        return settles(kept);
    }

    private boolean settles(HopSides sides) {
        boolean settled = false;
        while (tries++ < MOST_FIXES && !stopped.getAsBoolean()) {
            dress(sides);
            for (int i = 0; i < ticks; i++) {
                desk.push[i] = push(i);
                for (int axis = 0; axis < 2; axis++) {
                    desk.more[axis][i] = flow(axis, i) + error[axis][i] + (isFixed(i) ? desk.push[i] * fixed[axis][i] : 0.0);
                }
                desk.push[i] = isFixed(i) ? 0.0 : desk.push[i];
                if (isAimed(i)) {
                    desk.chord[0][i] = aimed[0][i];
                    desk.chord[1][i] = aimed[1][i];
                    desk.far[i] = ARC;
                }
            }
            if (!solve()) {
                return false;
            }
            List<Hit> hits = hits();
            PriorityQueue<Way> parts = new PriorityQueue<Way>(Comparator.comparingDouble((Way way) -> way.hope));
            if (hits.isEmpty() && !spread(new Way(sides, 0.0), parts)) {
                settled = true;
                break;
            }
            sides = hits.isEmpty() ? parts.isEmpty() ? null : parts.poll().sides : cheapest(sides, hits);
            if (sides == null) {
                return false;
            }
        }
        if (!settled) {
            return false;
        }
        int i = loose();
        if (i < 0) {
            kept = sides;
            return true;
        }
        for (double[] way : ways(i)) {
            boolean arc = !pinned(0, i) && !pinned(1, i) && Far.of(way[0], way[1]) > FULL;
            for (int axis = 0; axis < 2; axis++) {
                fixed[axis][i] = arc ? Double.NaN : way[axis];
                aimed[axis][i] = arc ? way[axis] : Double.NaN;
            }
            if (settles(sides)) {
                return true;
            }
            slants[i] = arc && line[i + 1].jumps && line[i + 1].push > line[i + 1].calm && desk.margin > -SLANTED;
            if (slants[i] && settles(sides)) {
                return true;
            }
            slants[i] = false;
        }
        for (int axis = 0; axis < 2; axis++) {
            fixed[axis][i] = Double.NaN;
            aimed[axis][i] = Double.NaN;
        }
        return false;
    }

    private int loose() {
        int first = -1;
        for (int i = 0; i < ticks; i++) {
            if (!isFixed(i) && !isAimed(i) && Far.of(desk.input[0][i], desk.input[1][i]) < FULL) {
                if (line[i + 1].jumps) {
                    return i;
                }
                first = first < 0 ? i : first;
            }
        }
        return first;
    }

    private double[][] ways(int i) {
        double x = desk.input[0][i];
        double z = desk.input[1][i];
        for (int axis = 0; axis < 2; axis++) {
            if (pinned(axis, i)) {
                double along = axis == 0 ? z : x;
                double into = desk.toward[axis][i] * Math.sqrt(Math.max(0.0, 1.0 - along * along));
                return new double[][]{axis == 0 ? new double[]{into, along} : new double[]{along, into}};
            }
        }
        double far = Math.min(1.0, Far.of(x, z));
        double middle = StrictMath.atan2(z, x);
        double side = i == 0 || x * input(1, i - 1) - z * input(0, i - 1) > 0.0 ? 1.0 : -1.0;
        List<double[]> out = new ArrayList<double[]>();
        HopNode next = line[i + 1];
        if (!next.jumps) {
            turned(out, middle, side, far, 1.0);
            out.add(far < HALF ? 0 : out.size(), new double[2]);
        } else {
            double calm = next.calm / next.push;
            if (far < calm) {
                turned(out, middle, side, far / calm, calm);
            }
            out.add(far < calm * HALF ? 0 : out.size(), new double[2]);
            for (double turn : LEAPS) {
                out.add(new double[]{Math.cos(middle + side * turn), Math.sin(middle + side * turn)});
            }
        }
        return out.toArray(new double[0][]);
    }

    private static void turned(List<double[]> out, double middle, double side, double part, double push) {
        for (double turn : new double[]{Math.acos(part), -Math.acos(part)}) {
            out.add(new double[]{push * Math.cos(middle + side * turn), push * Math.sin(middle + side * turn)});
        }
    }

    private void write() {
        double before = begin.yaw;
        for (int i = 0; i < ticks; i++) {
            double far = Far.of(input(0, i), input(1, i));
            boolean jumps = line[i + 1].jumps;
            boolean calm = jumps && isFixed(i) && far < FULL;
            double yaw = far == 0.0 ? before : Math.toDegrees(StrictMath.atan2(-input(0, i), input(1, i))) + (calm ? SLANT - 180.0 : slants[i] ? Math.toDegrees(StrictMath.atan2(slanted(i)[1], slanted(i)[0])) : jumps ? 0.0 : SLANT);
            yaw = before + Math.IEEEremainder(yaw - before, 360.0);
            boolean held = i >= heldKeys.length - 2 && i < heldKeys.length;
            yaw = held ? heldYaws[i] : yaw;
            yaws[i] = (float) yaw;
            before = yaw;
            keys[i] = FastMovement.SPRINT | (jumps ? FastMovement.JUMP : 0)
                    | (far == 0.0 ? 0 : calm ? FastMovement.S | FastMovement.D : jumps && !slants[i] ? FastMovement.W : FastMovement.W | FastMovement.A)
                    | (line[i + 1].holds ? FastMovement.SNEAK : 0) | (line[i + 1].rises ? FastMovement.JUMP : 0);
            keys[i] = held ? heldKeys[i] : keys[i];
        }
    }
}

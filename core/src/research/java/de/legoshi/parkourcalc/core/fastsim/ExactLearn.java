package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class ExactLearn {

    static final int OPEN = 0;
    static final int RESTS = 1;
    static final int KEEPS = 2;

    static final int RIGHT = 1;
    static final int LEFT = -1;
    static final int FITS = 2;

    static final int FREE = 0;
    static final int DEAD = 1;
    static final int OVER = 2;

    interface Lander {
        boolean lands(ExactLandWay way);
    }

    private static final double SLOW = 0.005;
    private static final double SURE = 1.0e-9;
    private static final double HEIGHT = 1.0e-9;
    private static final double SAME = 1.0e-9;
    private static final double TOUCH = 1.0e-3;
    private static final double INSIDE = 1.0e-7;
    private static final double SIDE = Double.parseDouble(System.getProperty("pkc.learn.side", "3"));
    private static final int MOST_TESTS = Integer.getInteger("pkc.learn.tests", 60);
    private static final int MOST_ROWS = Integer.getInteger("pkc.learn.rows", 24);
    private static final double KNIFE = Double.parseDouble(System.getProperty("pkc.learn.knife", "0"));
    private static final int TRIES = 6;
    private static final int[] SLIDES = {FITS, RIGHT, LEFT};
    private static final double FAR = Double.POSITIVE_INFINITY;

    static final class Move {
        final ProofNode from;
        final ProofNode to;
        final ExactLandStep step;
        final double[] box;
        final double[] place;
        final double[] after;
        final double[] speed;

        Move(ProofNode from, double[] box, ProofTiles.Tile tile, ProofNode to, ExactLandStep step, double[] goal, double[] speed) {
            this.from = from;
            this.to = to;
            this.step = step;
            this.box = box;
            this.speed = speed;
            place = new double[] {Math.max(tile.x0 - INSIDE, step.place[0]), Math.min(tile.x1 + INSIDE, step.place[1]), Math.max(tile.z0 - INSIDE, step.place[2]), Math.min(tile.z1 + INSIDE, step.place[3])};
            after = step.after.clone();
            if (goal != null) for (int axis = 0; axis < 2; axis++) ExactLandStep.cut(after, axis, goal[2 * axis], goal[2 * axis + 1]);
        }

        boolean loose() {
            return speed != null;
        }

        String kind() {
            return step.push + " " + step.stop[0] + " " + step.stop[1] + " " + step.keep[0] + " " + step.keep[1] + " " + step.clamp + " " + step.slow + " " + step.crept + " " + (speed != null);
        }

        boolean beside(Move o) {
            return touch(place, o.place, 0) && touch(place, o.place, 1) && (!step.free(0) || touch(after, o.after, 0)) && (!step.free(1) || touch(after, o.after, 1));
        }

        private static boolean touch(double[] a, double[] b, int axis) {
            return a[2 * axis] <= b[2 * axis + 1] + TOUCH && b[2 * axis] <= a[2 * axis + 1] + TOUCH;
        }

        double off(double x, double z, double nextX, double nextZ) {
            double off = Math.max(outside(place, 0, x), outside(place, 1, z));
            if (loose()) return off;
            off = Math.max(off, Math.max(outside(step.next, 0, nextX), outside(step.next, 1, nextZ)));
            if (step.free(0)) off = Math.max(off, outside(after, 0, nextX));
            if (step.free(1)) off = Math.max(off, outside(after, 1, nextZ));
            return off;
        }

        private static double outside(double[] rows, int axis, double v) {
            return Math.max(rows[2 * axis] - v, v - rows[2 * axis + 1]);
        }
    }

    static final class Bunch {
        final Move[] moves;
        final ExactLandStep step;
        final double[] place = {FAR, -FAR, FAR, -FAR};
        final double[] next = {FAR, -FAR, FAR, -FAR};
        final double[] after = {FAR, -FAR, FAR, -FAR};
        final double[] box = {FAR, -FAR, FAR, -FAR, FAR, -FAR, FAR, -FAR};
        final double[] speed;
        final double[][] sides = new double[8][6];
        private Bunch low;
        private Bunch high;

        Bunch(List<Move> all) {
            moves = all.toArray(new Move[0]);
            step = moves[0].step;
            speed = moves[0].loose() ? new double[] {FAR, -FAR, FAR, -FAR} : null;
            for (Move m : moves) {
                hull(place, m.place);
                hull(next, m.step.next);
                hull(after, m.after);
                hull(box, m.box);
                if (speed != null) hull(speed, m.speed);
            }
            for (int i = 0; i < 8; i++) {
                double sign = i % 2 == 0 ? -1.0 : 1.0;
                sides[i][i / 2] = sign;
                sides[i][4] = -sign * box[i] - SAME;
                sides[i][5] = SIDE;
            }
        }

        private static void hull(double[] into, double[] from) {
            for (int i = 0; i < into.length; i += 2) {
                into[i] = Math.min(into[i], from[i]);
                into[i + 1] = Math.max(into[i + 1], from[i + 1]);
            }
        }

        double fastest() {
            return Math.hypot(Math.max(-speed[0], speed[1]), Math.max(-speed[2], speed[3])) + 1.0e-6;
        }

        boolean slow(int axis) {
            return step.slow > 0.0 && speed == null && box[4 + 2 * axis] < SLOW && box[5 + 2 * axis] > -SLOW;
        }

        boolean creeps() {
            return speed == null && step.crept;
        }

        double off(double x, double z, double nextX, double nextZ) {
            double least = FAR;
            for (Move m : moves) least = Math.min(least, m.off(x, z, nextX, nextZ));
            return least;
        }

        Move fitting(double x, double z, double nextX, double nextZ) {
            Move best = moves[0];
            for (Move m : moves) if (m.off(x, z, nextX, nextZ) < best.off(x, z, nextX, nextZ)) best = m;
            return best;
        }

        Bunch half(int side) {
            if (low == null) {
                double most = -1.0;
                double[] at = null;
                for (int kind = 0; kind < 6; kind++) {
                    double[] mid = new double[moves.length];
                    double least = FAR;
                    double greatest = -FAR;
                    for (int i = 0; i < mid.length; i++) {
                        mid[i] = middle(kind < 2 ? moves[i].place : kind < 4 ? moves[i].after : moves[i].step.next, kind % 2);
                        least = Math.min(least, mid[i]);
                        greatest = Math.max(greatest, mid[i]);
                    }
                    if (greatest - least <= most) continue;
                    most = greatest - least;
                    at = mid;
                }
                Integer[] order = new Integer[moves.length];
                for (int i = 0; i < order.length; i++) order[i] = i;
                final double[] by = at;
                Arrays.sort(order, (a, b) -> Double.compare(by[a], by[b]));
                List<Move> first = new ArrayList<Move>();
                List<Move> second = new ArrayList<Move>();
                for (int i = 0; i < order.length; i++) (2 * i < order.length ? first : second).add(moves[order[i]]);
                low = new Bunch(first);
                high = new Bunch(second);
            }
            return side == 0 ? low : high;
        }

        private static double middle(double[] rows, int axis) {
            double a = Math.max(rows[2 * axis], -1.0e6);
            double b = Math.min(rows[2 * axis + 1], 1.0e6);
            return 0.5 * (a + b);
        }
    }

    static final class Spot {
        final int tick;
        final double y;
        final double vy;
        final boolean ground;
        final int gait;
        final List<ProofNode> tiles = new ArrayList<ProofNode>();
        Edge[] edges;
        int visits;

        Spot(int tick, double y, double vy, boolean ground, int gait) {
            this.tick = tick;
            this.y = y;
            this.vy = vy;
            this.ground = ground;
            this.gait = gait;
        }
    }

    static final class Edge {
        final Spot to;
        final Bunch all;
        final List<double[][]> dead = new ArrayList<double[][]>();
        final List<double[]> cuts = new ArrayList<double[]>();
        boolean closed;

        Edge(Spot to, Bunch all) {
            this.to = to;
            this.all = all;
        }

        double least(double[] row) {
            double sum = row[4];
            for (int i = 0; i < 4; i++) sum += Math.min(row[i] * all.box[2 * i], row[i] * all.box[2 * i + 1]);
            return sum;
        }

        boolean implies(double[] a, double[] b) {
            double[] rest = new double[5];
            for (int i = 0; i < 5; i++) rest[i] = b[i] - a[i];
            return least(rest) >= 0.0;
        }

        void cut(double[] row) {
            for (int i = cuts.size() - 1; i >= 0; i--) if (implies(cuts.get(i), row)) cuts.remove(i);
            cuts.add(row);
        }

        double most(double[] aim, double[] row) {
            double value = 0.0;
            double over = row[4];
            double[] loss = new double[4];
            double[] gain = new double[4];
            for (int i = 0; i < 4; i++) {
                double low = all.box[2 * i];
                double high = all.box[2 * i + 1];
                double here = aim[i] > 0.0 || aim[i] == 0.0 && row[i] < 0.0 ? high : low;
                double there = here == high ? low : high;
                value += aim[i] * here;
                over += row[i] * here;
                loss[i] = aim[i] * (here - there);
                gain[i] = row[i] * (here - there);
            }
            while (over > 0.0) {
                int best = -1;
                for (int i = 0; i < 4; i++) if (gain[i] > 0.0 && (best < 0 || loss[i] * gain[best] < loss[best] * gain[i])) best = i;
                if (best < 0) return Double.NEGATIVE_INFINITY;
                double part = Math.min(1.0, over / gain[best]);
                value -= part * loss[best];
                over -= part * gain[best];
                gain[best] = 0.0;
                if (part < 1.0) break;
            }
            return value;
        }
    }

    final ExactCase problem;
    final ProofRules rules;
    final ProofTrail trail;
    final List<List<ProofSearch.Entry>> layers;
    final double[] goal;
    final ExactChainSolver solver;
    private final Edge[] path;
    private final Bunch[] part;
    private final int[] rests;
    private final int[] signs;
    private final int[] slides;
    private final List<List<double[]>> used = new ArrayList<List<double[]>>();
    private final List<double[]> picks = new ArrayList<double[]>();
    private int pickedAt;
    private int budget;
    private final Map<String, Spot> spots = new HashMap<String, Spot>();
    private Spot start;
    long programs;
    long tests;
    long refused;
    long covered;
    long visits;
    long expanded;
    long rounds;
    long merged;
    long single;
    long closed;
    long lost;
    long failed;
    int deepest;
    int widest;
    int broken;
    boolean unsure;
    long deadline;
    boolean say = Boolean.getBoolean("pkc.learn.say");
    Lander lander;
    ExactLandWay found;
    private long told;

    ExactLearn(ExactCase problem, ProofTrail trail, List<List<ProofSearch.Entry>> layers) {
        this.problem = problem;
        this.trail = trail;
        this.layers = layers;
        rules = problem.rules();
        rules.horizon = problem.horizon;
        rules.liquids = problem.liquids;
        ProofSearch.Goal g = problem.goal;
        goal = new double[] {g.minX, g.maxX, g.minZ, g.maxZ};
        solver = new ExactChainSolver(problem.horizon + 2);
        path = new Edge[problem.horizon + 1];
        part = new Bunch[problem.horizon + 1];
        rests = new int[2 * problem.horizon + 2];
        signs = new int[2 * problem.horizon + 2];
        slides = new int[2 * problem.horizon + 2];
        for (int t = 0; t <= problem.horizon + 1; t++) used.add(new ArrayList<double[]>());
        ProofNode first = problem.first(rules, false, false, ExactSetShape.USUAL);
        start = new Spot(0, first.y, first.vy, first.ground, first.gait);
        start.tiles.add(first);
    }

    boolean refused(int end) {
        return end == DEAD && failed == 0 && !unsure;
    }

    private Spot spot(ProofNode n) {
        String key = n.tick + " " + Double.doubleToLongBits(n.y) + " " + Double.doubleToLongBits(n.vy + 0.0) + " " + n.ground + " " + n.gait;
        Spot s = spots.get(key);
        if (s != null || spots.containsKey(key)) return s;
        Map<String, ProofNode> tiles = new LinkedHashMap<String, ProofNode>();
        if (n.tick < layers.size()) {
            for (ProofSearch.Entry e : layers.get(n.tick)) {
                ProofNode m = e.node;
                if (!e.alive || m.vy != n.vy || m.ground != n.ground || (m.gait & ~n.gait) != 0 || n.y < e.low - HEIGHT || n.y > e.high + HEIGHT) continue;
                ProofTiles.Tile o = rules.tile(m);
                String at = o.x0 + " " + o.x1 + " " + o.z0 + " " + o.z1;
                ProofNode same = tiles.get(at);
                if (same == null) tiles.put(at, new ProofNode(n.tick, n.y, n.vy, n.ground, m.cellX, m.cellZ, n.gait, m.set.copy(), o));
                else same.set.join(m.set);
            }
        }
        if (!tiles.isEmpty()) {
            s = new Spot(n.tick, n.y, n.vy, n.ground, n.gait);
            s.tiles.addAll(tiles.values());
        }
        spots.put(key, s);
        return s;
    }

    private static double[] box(ProofSet s) {
        return new double[] {-s.support(-1, 0, 0), s.support(1, 0, 0), -s.support(0, -1, 0), s.support(0, 1, 0),
                -s.supportSpeed(-1, 0), s.supportSpeed(1, 0), -s.supportSpeed(0, -1), s.supportSpeed(0, 1)};
    }

    private void expand(Spot s) {
        expanded++;
        final Map<String, List<Move>> kinds = new LinkedHashMap<String, List<Move>>();
        final Map<String, Spot> targets = new HashMap<String, Spot>();
        for (ProofNode n : s.tiles) {
            ProofNode from = new ProofNode(n.tick, n.y, n.vy, n.ground, n.cellX, n.cellZ, n.gait, ExactLandSet.of(n.set), n.tile);
            final double[] box = box(n.set);
            final ProofTiles.Tile tile = rules.tile(n);
            rules.step(from, next -> {
                if (next.set == null || next.set.empty()) return;
                ProofSet plain = ExactLandSet.inner(next.set);
                ProofNode bare = new ProofNode(next.tick, next.y, next.vy, next.ground, next.cellX, next.cellZ, next.gait, plain, next.tile);
                ExactLandStep step = ExactLandSet.step(next.set);
                double[] speed = null;
                if (step == null || step.unknown) {
                    step = ExactLandWay.step(rules, from, bare);
                    if (step.unknown) {
                        double[] all = box(plain);
                        speed = new double[] {all[4], all[5], all[6], all[7]};
                    }
                }
                if (problem.goal.possible(bare, next.y, next.y)) {
                    Move m = new Move(n, box, tile, bare, step, goal, speed);
                    kinds.computeIfAbsent("goal " + m.kind(), k -> new ArrayList<Move>()).add(m);
                }
                if (next.tick >= problem.horizon || trail.within(next.tick, next.y, next.y, next.vy, next.ground, plain) == null) return;
                Spot to = spot(bare);
                if (to == null) return;
                Move m = new Move(n, box, tile, bare, step, null, speed);
                String key = System.identityHashCode(to) + " " + next.y + " " + next.vy + " " + next.ground + " " + next.gait + " " + m.kind();
                targets.put(key, to);
                kinds.computeIfAbsent(key, k -> new ArrayList<Move>()).add(m);
            });
        }
        List<Edge> out = new ArrayList<Edge>();
        for (Map.Entry<String, List<Move>> e : kinds.entrySet()) for (List<Move> near : together(e.getValue())) out.add(new Edge(targets.get(e.getKey()), new Bunch(near)));
        out.sort((a, b) -> Boolean.compare(a.to != null, b.to != null));
        s.edges = out.toArray(new Edge[0]);
    }

    private static List<List<Move>> together(List<Move> all) {
        List<List<Move>> out = new ArrayList<List<Move>>();
        for (Move m : all) {
            List<Move> mine = new ArrayList<Move>();
            mine.add(m);
            for (int i = out.size() - 1; i >= 0; i--) {
                boolean near = false;
                for (Move o : out.get(i)) near |= o.beside(m);
                if (near) mine.addAll(out.remove(i));
            }
            out.add(mine);
        }
        return out;
    }

    private boolean solve(int length) {
        while (true) {
            programs++;
            FastPlayer s = problem.start;
            solver.begin(length, s.posX, s.posZ, s.motionX, s.motionZ);
            for (int t = 0; t < length; t++) fill(t, part[t], t + 1 == length && path[t].to == null);
            for (int t = 0; t < length; t++) for (double[] cut : used.get(t)) solver.cut(t, cut, 0, -cut[4], cut.length > 5 ? cut[5] : 1.0);
            for (double[] pick : picks) solver.cut(pickedAt, pick, 0, -pick[4]);
            double miss = solver.solve();
            rounds += solver.rounds;
            if (miss > SURE) return true;
            boolean more = false;
            for (int t = 1; t < length; t++) {
                double[] state = state(t);
                List<double[]> have = used.get(t);
                for (double[] side : part[t].sides) {
                    if (at(side, state) <= SURE || have.contains(side)) continue;
                    have.add(side);
                    more = true;
                }
                double most = SURE;
                double[] best = null;
                for (double[] cut : path[t].cuts) {
                    double over = at(cut, state);
                    if (over <= most || have.contains(cut)) continue;
                    most = over;
                    best = cut;
                }
                if (best == null) continue;
                have.add(best);
                more = true;
            }
            if (!more) return false;
        }
    }

    private void fill(int t, Bunch b, boolean last) {
        ExactLandStep step = b.step;
        boolean loose = b.speed != null;
        solver.push[t] = loose ? b.fastest() : step.push;
        for (int axis = 0; axis < 2; axis++) {
            int i = 2 * t + axis;
            int low = 2 * axis;
            int high = low + 1;
            solver.stop[i] = step.stop[axis];
            solver.keep[i] = step.keep[axis];
            solver.between(ExactChainSolver.PLACE, t, axis, b.place[low], b.place[high]);
            if (loose) {
                solver.crept[i] = true;
                solver.carry[i] = 0.0;
                solver.between(ExactChainSolver.MOVE, t, axis, b.speed[low], b.speed[high]);
                solver.creep(t, axis, b.after[low] - b.box[high] - 1.0e-6, b.after[high] - b.box[low] + 1.0e-6);
                solver.between(ExactChainSolver.LAND, t, axis, b.after[low], b.after[high]);
                continue;
            }
            double least = b.box[4 + low];
            double most = b.box[4 + high];
            boolean free = step.free(axis);
            int where = ExactChainSolver.WISH;
            if (b.creeps() && free) {
                where = ExactChainSolver.LAND;
                solver.crept[i] = true;
                double back = Math.min(0.0, least - step.push - 1.0e-6);
                double forth = Math.max(0.0, most + step.push + 1.0e-6);
                int sign = signs[i] != OPEN ? signs[i] : back == 0.0 ? RIGHT : forth == 0.0 ? LEFT : OPEN;
                solver.creep(t, axis, sign == RIGHT ? 0.0 : back, sign == LEFT ? 0.0 : forth);
                if (sign == RIGHT) solver.between(ExactChainSolver.HELD, t, axis, 0.0, FAR);
                if (sign == LEFT) solver.between(ExactChainSolver.HELD, t, axis, -FAR, 0.0);
            }
            double knife = free ? KNIFE : 0.0;
            solver.between(where, t, axis, b.next[low] + knife, b.next[high] - knife);
            if (free) solver.between(where, t, axis, b.after[low] + knife, b.after[high] - knife);
            double down = 0.0;
            double up = 0.0;
            int rest = rests[i];
            if (rest == RESTS) {
                solver.carry[i] = 0.0;
                solver.between(ExactChainSolver.SPEED, t, axis, -SLOW, SLOW);
            } else if (rest == OPEN && b.slow(axis)) {
                down = -Math.max(0.0, Math.min(SLOW, most));
                up = -Math.min(0.0, Math.max(-SLOW, least));
            }
            if (step.clamp < FAR) {
                int slide = slides[i];
                solver.between(ExactChainSolver.MOVE, t, axis, slide == RIGHT ? step.clamp : -step.clamp, slide == LEFT ? -step.clamp : step.clamp);
                if (slide == OPEN || slide == RIGHT) down = Math.min(down, Math.min(0.0, step.clamp - most));
                if (slide == OPEN || slide == LEFT) up = Math.max(up, Math.max(0.0, -step.clamp - least));
            }
            solver.drift(t, axis, down, up);
        }
    }

    private double[] reason(int length) {
        double[] out = new double[5 * length];
        for (int t = 0; t < length; t++) {
            System.arraycopy(solver.weights, 4 * t, out, 5 * t, 4);
            out[5 * t + 4] = solver.rest[t];
        }
        return out;
    }

    private double[] state(int t) {
        return new double[] {solver.value[ExactChainSolver.PLACE][2 * t], solver.value[ExactChainSolver.PLACE][2 * t + 1],
                solver.value[ExactChainSolver.SPEED][2 * t], solver.value[ExactChainSolver.SPEED][2 * t + 1]};
    }

    private static double at(double[] row, double[] s) {
        return row[0] * s[0] + row[1] * s[1] + row[2] * s[2] + row[3] * s[3] + row[4];
    }

    int run(long nanos) {
        deadline = System.nanoTime() + nanos;
        return visit(start, 0, new ArrayList<double[]>());
    }

    private int visit(Spot s, int t, List<double[]> reasons) {
        visits++;
        s.visits++;
        deepest = Math.max(deepest, t);
        if (System.nanoTime() > deadline) return OVER;
        tell();
        if (s.edges == null) expand(s);
        if (rules.unsupported || rules.leftRegion || problem.modes != null) {
            unsure = true;
            return OVER;
        }
        for (Edge e : s.edges) {
            if (e.closed) continue;
            take(t, e);
            if (solve(t + 1)) {
                refused++;
                reasons.add(reason(t + 1));
                for (int k = t; k >= 0 && truth.containsKey(path[k]); k--) judge(path[k], k, Collections.singletonList(reasons.get(reasons.size() - 1)), "way of " + (t + 1));
                continue;
            }
            List<double[]> own = new ArrayList<double[]>();
            long before = failed;
            if (e.to == null) {
                int end = choose(t + 1, own);
                if (end != DEAD) return end;
                take(t, e);
                if (failed == before) learn(e, t, own);
                reasons.addAll(own);
                continue;
            }
            budget = MOST_TESTS;
            pickedAt = t;
            boolean dead = covered(e, t, own);
            picks.clear();
            if (dead) {
                covered++;
                reasons.addAll(own);
                continue;
            }
            own.clear();
            int end = visit(e.to, t + 1, own);
            if (end != DEAD) return end;
            take(t, e);
            if (failed == before) learn(e, t, own);
            reasons.addAll(own);
        }
        return DEAD;
    }

    private void take(int t, Edge e) {
        path[t] = e;
        part[t] = e.all;
        used.get(t).clear();
    }

    private boolean covered(Edge e, int t, List<double[]> own) {
        double[] s = state(t);
        double[][] best = null;
        next:
        for (double[][] rows : e.dead) {
            if (best != null && rows.length >= best.length) continue;
            for (double[] row : rows) if (at(row, s) <= SURE) continue next;
            best = rows;
        }
        if (best == null) return false;
        for (double[] row : best) {
            if (--budget < 0) return false;
            tests++;
            picks.add(row);
            boolean dead = solve(t + 1);
            if (dead) own.add(reason(t + 1));
            else if (!covered(e, t, own)) return false;
            picks.remove(picks.size() - 1);
        }
        return true;
    }

    private void learn(Edge e, int t, List<double[]> reasons) {
        judge(e, t, reasons, "step");
        List<double[]> rows = new ArrayList<double[]>();
        next:
        for (double[] r : reasons) {
            double[] row = Arrays.copyOfRange(r, 5 * t, 5 * t + 5);
            double size = Math.max(Math.max(Math.abs(row[0]), Math.abs(row[1])), Math.max(Math.abs(row[2]), Math.abs(row[3])) / 10.0);
            if (size > 1.0e-12) for (int i = 0; i < 5; i++) row[i] /= size;
            if (e.least(row) > 0.0) continue;
            for (double[] o : rows) if (e.implies(o, row)) continue next;
            for (int i = rows.size() - 1; i >= 0; i--) if (e.implies(row, rows.get(i))) rows.remove(i);
            rows.add(row);
        }
        widest = Math.max(widest, rows.size());
        if (rows.isEmpty()) {
            e.closed = true;
            closed++;
            return;
        }
        if (rows.size() == 1) {
            single++;
            e.cut(rows.get(0));
            return;
        }
        double[] one = joined(e, t, rows);
        if (one != null) {
            merged++;
            e.cut(one);
            return;
        }
        if (rows.size() <= MOST_ROWS) e.dead.add(rows.toArray(new double[0][]));
        else lost++;
    }

    private double[] joined(Edge e, int t, List<double[]> rows) {
        if (solve(t + 1)) return null;
        pickedAt = t;
        double[] s = state(t);
        List<double[]> tries = new ArrayList<double[]>();
        double[] mean = new double[5];
        for (double[] row : rows) for (int i = 0; i < 5; i++) mean[i] += row[i] / rows.size();
        tries.add(mean);
        tries.addAll(rows);
        final Map<double[], Double> worth = new IdentityHashMap<double[], Double>();
        List<double[]> order = new ArrayList<double[]>();
        for (double[] row : tries) {
            double most = Double.NEGATIVE_INFINITY;
            for (double[] o : rows) most = Math.max(most, e.most(row, o));
            row = row.clone();
            row[4] = -most;
            worth.put(row, at(row, s));
            order.add(row);
        }
        order.sort((a, b) -> Double.compare(worth.get(b), worth.get(a)));
        for (int i = 0; i < Math.min(TRIES, order.size()); i++) {
            double[] row = order.get(i);
            if (worth.get(row) <= SURE) break;
            picks.add(row);
            boolean dead = solve(t + 1);
            picks.clear();
            if (dead) return row;
        }
        return null;
    }

    private int choose(int length, List<double[]> own) {
        if (System.nanoTime() > deadline) return OVER;
        int place = -1;
        double far = 1.0e-6;
        for (int t = 0; t < length; t++) {
            if (part[t].moves.length == 1) continue;
            double off = part[t].off(place(t, 0), place(t, 1), aim(t, 0), aim(t, 1));
            if (off <= far) continue;
            far = off;
            place = t;
        }
        if (place >= 0) {
            Bunch whole = part[place];
            for (int side = 0; side < 2; side++) {
                part[place] = whole.half(side);
                int end = solve(length) ? DEAD : FREE;
                if (end == DEAD) own.add(reason(length));
                else end = choose(length, own);
                if (end != DEAD) return end;
                used.get(place).removeAll(Arrays.asList(part[place].sides));
            }
            part[place] = whole;
            return DEAD;
        }
        int turn = -1;
        far = 1.0e-6;
        for (int i = 0; i < 2 * length; i++) {
            if (!part[i / 2].creeps() || signs[i] != OPEN || !part[i / 2].step.free(i % 2)) continue;
            double go = solver.value[ExactChainSolver.CREEP][i];
            double held = solver.value[ExactChainSolver.HELD][i];
            double off = go * held >= 0.0 ? 0.0 : Math.min(Math.abs(go), Math.abs(held));
            if (off <= far) continue;
            far = off;
            turn = i;
        }
        if (turn >= 0) {
            for (int sign = LEFT; sign <= RIGHT; sign += 2) {
                signs[turn] = sign;
                int end = solve(length) ? DEAD : FREE;
                if (end == DEAD) own.add(reason(length));
                else end = choose(length, own);
                if (end != DEAD) return end;
            }
            signs[turn] = OPEN;
            return DEAD;
        }
        int best = -1;
        double most = 1.0e-9;
        for (int i = 0; i < 2 * length; i++) {
            if (rests[i] != OPEN || !part[i / 2].slow(i % 2)) continue;
            double d = Math.abs(solver.value[ExactChainSolver.DRIFT][i]);
            if (d <= most) continue;
            most = d;
            best = i;
        }
        if (best < 0) {
            for (int i = 0; i < 2 * length; i++) {
                double limit = part[i / 2].step.clamp;
                if (slides[i] != OPEN || !(limit < FAR) || part[i / 2].speed != null) continue;
                double drift = solver.value[ExactChainSolver.DRIFT][i];
                double move = solver.value[ExactChainSolver.MOVE][i];
                double off = Math.min(Math.abs(drift), drift < 0.0 ? limit - move : limit + move);
                if (off <= most) continue;
                most = off;
                best = i;
            }
            if (best >= 0) {
                for (int slide : SLIDES) {
                    slides[best] = slide;
                    int end = solve(length) ? DEAD : FREE;
                    if (end == DEAD) own.add(reason(length));
                    else end = choose(length, own);
                    if (end != DEAD) return end;
                }
                slides[best] = OPEN;
                return DEAD;
            }
            ExactLandWay way = hand(length);
            if (lander != null && !lander.lands(way)) {
                failed++;
                return DEAD;
            }
            found = way;
            return FREE;
        }
        for (int how = RESTS; how <= KEEPS; how++) {
            rests[best] = how;
            int end = solve(length) ? DEAD : FREE;
            if (end == DEAD) own.add(reason(length));
            else end = choose(length, own);
            if (end != DEAD) return end;
        }
        rests[best] = OPEN;
        return DEAD;
    }

    private double place(int t, int axis) {
        return solver.value[ExactChainSolver.PLACE][2 * t + axis];
    }

    private double aim(int t, int axis) {
        return solver.value[part[t].creeps() && part[t].step.free(axis) ? ExactChainSolver.LAND : ExactChainSolver.WISH][2 * t + axis];
    }

    private ExactLandWay hand(int length) {
        ExactLandWay way = new ExactLandWay();
        for (int t = 0; t < length; t++) {
            Move m = part[t].fitting(place(t, 0), place(t, 1), aim(t, 0), aim(t, 1));
            way.nodes.add(m.from);
            way.steps.add(m.step);
            if (t + 1 == length) way.nodes.add(m.to);
        }
        way.free();
        for (int t = 0; t < length; t++) for (int axis = 0; axis < 2; axis++) if (rests[2 * t + axis] == RESTS) way.rests[axis][t] = ExactLandWay.RESTS;
        for (int t = 0; t < length; t++) for (int axis = 0; axis < 2; axis++) if (slides[2 * t + axis] == RIGHT || slides[2 * t + axis] == LEFT) way.slides[axis][t] = slides[2 * t + axis];
        return way;
    }

    private final Map<Edge, double[]> truth = new IdentityHashMap<Edge, double[]>();

    int follow(List<FastPlayer> real) {
        Set<Spot> here = new LinkedHashSet<Spot>();
        here.add(start);
        for (int t = 0; t + 1 < real.size(); t++) {
            FastPlayer a = real.get(t);
            FastPlayer b = real.get(t + 1);
            double[] s = {a.posX, a.posZ, a.motionX, a.motionZ};
            Set<Spot> then = new LinkedHashSet<Spot>();
            boolean fits = false;
            for (Spot p : here) {
                if (p.edges == null) expand(p);
                for (Edge e : p.edges) {
                    if (e.to == null ? t + 2 < real.size() : e.to.y != b.posY || e.to.vy != b.motionY || e.to.ground != b.onGround || (e.to.gait & ~ProofNode.gait(b)) != 0) continue;
                    boolean any = false;
                    for (Move m : e.all.moves) any |= real(m, s, b);
                    if (!any) continue;
                    fits = true;
                    truth.put(e, s);
                    if (e.to != null) then.add(e.to);
                }
            }
            if (!fits) return t;
            here = then;
        }
        return real.size() - 1;
    }

    private static boolean real(Move m, double[] s, FastPlayer b) {
        double off = 0.0;
        double size = 0.0;
        for (int i = 0; i < 8; i++) off = Math.max(off, (i % 2 == 0 ? 1.0 : -1.0) * (m.box[i] - s[i / 2]));
        for (int axis = 0; axis < 2; axis++) {
            double from = s[axis];
            double v = Math.abs(s[2 + axis]) < SLOW ? 0.0 : s[2 + axis];
            double to = axis == 0 ? b.posX : b.posZ;
            double after = axis == 0 ? b.motionX : b.motionZ;
            off = Math.max(off, Move.outside(m.place, axis, from));
            if (!m.step.free(axis)) {
                off = Math.max(off, Math.abs(to - m.step.stop[axis]));
                continue;
            }
            off = Math.max(off, Math.max(Move.outside(m.after, axis, to), Move.outside(m.step.next, axis, to)));
            if (m.step.crept && !m.loose()) {
                double wish = after / m.step.keep[axis];
                size = Math.hypot(size, wish - v);
                double go = to - from;
                off = Math.max(off, Math.max(Math.min(0.0, wish) - go, go - Math.max(0.0, wish)));
                continue;
            }
            if (Math.abs(to - from) < m.step.clamp - 1.0e-9) size = Math.hypot(size, to - from - v);
            if (after == 0.0 && to != from) off = Math.max(off, 1.0);
        }
        return (m.loose() ? off : Math.max(off, size - m.step.push)) <= 1.0e-6;
    }

    private void judge(Edge e, int t, List<double[]> reasons, String what) {
        double[] s = truth.get(e);
        if (s == null) return;
        double least = FAR;
        for (double[] r : reasons) least = Math.min(least, at(Arrays.copyOfRange(r, 5 * t, 5 * t + 5), s));
        if (least <= 0.0) return;
        broken++;
        System.out.println("BROKEN " + what + " at tick " + t + " refuses a real state by " + least + ", reasons " + reasons.size());
    }

    private void tell() {
        if (!say || System.nanoTime() - told < 5_000_000_000L) return;
        told = System.nanoTime();
        System.out.println(state());
        int[][] count = new int[problem.horizon + 1][5];
        for (Spot p : spots.values()) {
            if (p == null) continue;
            int[] c = count[p.tick];
            c[0]++;
            c[1] += p.visits;
            if (p.edges == null) continue;
            c[2] += p.edges.length;
            for (Edge e : p.edges) {
                c[3] += e.cuts.size();
                c[4] += e.dead.size();
            }
        }
        StringBuilder line = new StringBuilder();
        for (int t = 1; t < count.length; t++) line.append(' ').append(t).append(':').append(count[t][0]).append('/').append(count[t][1]).append('/').append(count[t][2]).append('/').append(count[t][3]).append('/').append(count[t][4]);
        System.out.println("  spots/visits/edges/cuts/dead" + line);
    }

    String state() {
        return String.format(Locale.ROOT, "LEARN programs %d (tests %d, rounds %.1f) refused %d covered %d visits %d spots %d expanded %d closed %d single %d merged %d lost %d deepest %d widest %d",
                programs, tests, programs == 0 ? 0.0 : (double) rounds / programs, refused, covered, visits, spots.size(), expanded, closed, single, merged, lost, deepest, widest);
    }

    void dump(int from, int to) {
        List<Spot> all = new ArrayList<Spot>();
        for (Spot p : spots.values()) if (p != null && p.tick >= from && p.tick <= to) all.add(p);
        all.sort((a, b) -> Integer.compare(a.tick, b.tick));
        for (Spot p : all) {
            System.out.println(String.format(Locale.ROOT, "SPOT %d y %.5f vy %+.4f %s gait %d tiles %d visits %d", p.tick, p.y, p.vy, p.ground ? "g" : "a", p.gait, p.tiles.size(), p.visits));
            if (p.edges != null) for (Edge e : p.edges) {
                Bunch b = e.all;
                System.out.println(String.format(Locale.ROOT, "   to %s moves %d push %.5f stop %.4f %.4f keep %.3f place %s next %s after %s box %s%s cuts %d dead %d", e.to == null ? "GOAL" : String.format(Locale.ROOT, "y %.5f %s gait %d", e.to.y, e.to.ground ? "g" : "a", e.to.gait),
                        b.moves.length, b.step.push, b.step.stop[0], b.step.stop[1], b.step.keep[0], Arrays.toString(b.place), Arrays.toString(b.next), Arrays.toString(b.after), Arrays.toString(b.box),
                        (b.speed != null ? " LOOSE" : b.step.clamp < 1 ? " clamp" : "") + (e.closed ? " CLOSED" : ""), e.cuts.size(), e.dead.size()));
                for (int i = 0; i < Math.min(3, e.cuts.size()); i++) System.out.println("      cut " + Arrays.toString(e.cuts.get(i)));
                for (int i = 0; i < Math.min(2, e.dead.size()); i++) for (double[] row : e.dead.get(e.dead.size() - 1 - i)) System.out.println("      dead " + i + " " + Arrays.toString(row));
            }
        }
    }

    static final class Layers implements ProofSearch.Watch {
        List<List<ProofSearch.Entry>> layers = new ArrayList<List<ProofSearch.Entry>>();

        @Override
        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
            if (tick == 0) layers = new ArrayList<List<ProofSearch.Entry>>();
            layers.add(new ArrayList<ProofSearch.Entry>(entries));
        }
    }

    static int run(final ExactCase c, final List<FastPlayer> real, double searchSeconds, final double learnSeconds) throws Exception {
        ExactRun run = new ExactRun(c);
        run.say = System.out::println;
        final int[] out = {DEAD};
        run.decide = (trail, open, nanos) -> {
            ExactLearn learn = new ExactLearn(c, trail, open);
            if (real != null) System.out.println("LEARN real way of " + (real.size() - 1) + " ticks followed up to " + learn.follow(real));
            if (Boolean.getBoolean("pkc.learn.all")) learn.lander = way -> false;
            long begin = System.nanoTime();
            out[0] = learn.run((long) (learnSeconds * 1e9));
            learn.report(out[0], (System.nanoTime() - begin) / 1e9);
            if (real != null) System.out.println("LEARN broken refusals " + learn.broken);
            return learn.refused(out[0]) ? ExactRun.Decide.REFUSED : out[0] == FREE ? ExactRun.Decide.FOUND : ExactRun.Decide.UNKNOWN;
        };
        ExactReport report = run.run((long) ((searchSeconds + learnSeconds) * 1e9));
        System.out.println(String.format(Locale.ROOT, "RESULT horizon %d refused %d open %s stopped %s unsupported %s left %s", c.horizon, report.refused, report.open != null, report.stopped, report.unsupported, report.leftRegion));
        return out[0];
    }

    private void report(int end, double seconds) {
        System.out.println(state());
        System.out.println(String.format(Locale.ROOT, "LEARN %s horizon %d seconds %.2f", end == FREE ? "WAY FOUND" : end == DEAD ? "REFUSED" : "TIME OUT", problem.horizon, seconds));
        if (unsure) System.out.println("LEARN met a step the rules do not cover");
        if (failed > 0) System.out.println("LEARN ways that did not land " + failed + ", so this is no refusal");
        if (found != null) describe();
        String dump = System.getProperty("pkc.learn.dump");
        if (dump != null) dump(Integer.parseInt(dump.split("-")[0]), Integer.parseInt(dump.split("-")[1]));
    }

    private void describe() {
        for (int t = 0; t < found.ticks(); t++) {
            ProofNode n = found.nodes.get(t);
            ExactLandStep s = found.steps.get(t);
            System.out.println(String.format(Locale.ROOT, "%3d y %.4f vy %+.4f %s x %.4f z %.4f v %+.4f %+.4f push %+.4f %+.4f of %.4f stop %.3f %.3f%s rests %d %d", t, n.y, n.vy, n.ground ? "g" : "a",
                    place(t, 0), place(t, 1), solver.value[ExactChainSolver.SPEED][2 * t], solver.value[ExactChainSolver.SPEED][2 * t + 1],
                    solver.thrust[2 * t], solver.thrust[2 * t + 1], s.push, s.stop[0], s.stop[1], part[t].speed != null ? " LOOSE" : s.crept ? " crept" : "", rests[2 * t], rests[2 * t + 1]));
        }
    }

    public static void main(String[] args) throws Exception {
        int target = Integer.parseInt(args[0]);
        RouteBenchSuite.Problem p = ProofMain.load();
        ExactCase c = ProofMain.problem(p, target);
        List<FastPlayer> real = !Boolean.getBoolean("pkc.learn.real") ? null : System.getProperty("pkc.proof.route") != null ? ProofMain.route(p, System.getProperty("pkc.proof.route")) : ProofMain.path(p, p.target);
        run(c, real, Double.parseDouble(System.getProperty("pkc.proof.seconds", "60")), Double.parseDouble(System.getProperty("pkc.learn.seconds", "30")));
    }
}

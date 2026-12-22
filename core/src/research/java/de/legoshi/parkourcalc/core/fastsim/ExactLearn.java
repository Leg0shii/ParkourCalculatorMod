package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ExactLearn {

    static final int OPEN = 0;
    static final int RESTS = 1;
    static final int KEEPS = 2;
    private static final double SLOW = 0.005;
    private static final double BORDER = Double.parseDouble(System.getProperty("pkc.learn.border", "20"));
    private static final double SURE = 1.0e-9;
    private static final double HEIGHT = 1.0e-9;
    private static final double SAME = 1.0e-9;

    static final class Place {
        final ProofNode node;
        final double[] box = new double[8];
        Edge[] edges;
        final double[][] sides = new double[8][6];
        int visits;

        Place(ProofNode node) {
            this.node = node;
            ProofSet s = node.set;
            box[0] = -s.support(-1, 0, 0);
            box[1] = s.support(1, 0, 0);
            box[2] = -s.support(0, -1, 0);
            box[3] = s.support(0, 1, 0);
            box[4] = -s.supportSpeed(-1, 0);
            box[5] = s.supportSpeed(1, 0);
            box[6] = -s.supportSpeed(0, -1);
            box[7] = s.supportSpeed(0, 1);
            for (int i = 0; i < 8; i++) {
                double sign = i % 2 == 0 ? -1.0 : 1.0;
                sides[i][i / 2] = sign;
                sides[i][4] = -sign * box[i] - 1.0e-9;
                sides[i][5] = BORDER;
            }
        }

        double least(double[] row) {
            double sum = row[4];
            for (int i = 0; i < 4; i++) sum += Math.min(row[i] * box[2 * i], row[i] * box[2 * i + 1]);
            return sum;
        }

        boolean slow(int axis) {
            return box[4 + 2 * axis] < SLOW && box[5 + 2 * axis] > -SLOW;
        }
    }

    static final class Edge {
        final Place from;
        final Place to;
        final ExactLandStep step;
        final double[] after = new double[4];
        final double[] speed;
        final List<double[][]> dead = new ArrayList<double[][]>();
        final List<double[]> cuts = new ArrayList<double[]>();
        final double[] placeLoose = {1.0, 1.0, 1.0, 1.0};
        final double[] nextLoose = {1.0, 1.0, 1.0, 1.0};
        final double[] afterLoose = {1.0, 1.0, 1.0, 1.0};
        boolean closed;

        Edge(Place from, Place to, ExactLandStep step, double[] more, double[] speed) {
            this.from = from;
            this.to = to;
            this.step = step;
            this.speed = speed;
            for (int axis = 0; axis < 2; axis++) {
                after[2 * axis] = Math.max(step.after[2 * axis], more == null ? Double.NEGATIVE_INFINITY : more[2 * axis]);
                after[2 * axis + 1] = Math.min(step.after[2 * axis + 1], more == null ? Double.POSITIVE_INFINITY : more[2 * axis + 1]);
            }
        }

        double fastest() {
            return Math.hypot(Math.max(-speed[0], speed[1]), Math.max(-speed[2], speed[3])) + 1.0e-6;
        }

        boolean covers(Edge o) {
            if (to != o.to || step.crept || o.step.crept || speed != null || o.speed != null) return false;
            if (step.push < o.step.push || step.slow != o.step.slow || step.clamp != o.step.clamp) return false;
            for (int axis = 0; axis < 2; axis++) {
                if (step.free(axis) != o.step.free(axis) || step.keep[axis] != o.step.keep[axis]) return false;
                if (!step.free(axis) && step.stop[axis] != o.step.stop[axis]) return false;
            }
            return holds(step.place, o.step.place) && holds(step.next, o.step.next) && holds(after, o.after);
        }

        boolean beside(Edge o) {
            if (speed != null || o.speed != null || step.push != o.step.push || step.clamp != o.step.clamp || (to == null) != (o.to == null)) return false;
            if (to != null && (to.node.y != o.to.node.y || to.node.vy != o.to.node.vy || to.node.ground != o.to.node.ground)) return false;
            for (int axis = 0; axis < 2; axis++) {
                if (step.free(axis) != o.step.free(axis) || !step.free(axis) && step.stop[axis] != o.step.stop[axis]) return false;
            }
            return true;
        }

        void loosen(Edge[] all) {
            double[] place = step.place.clone();
            double[] next = step.next.clone();
            double[] later = after.clone();
            for (Edge o : all) {
                if (!beside(o)) continue;
                hull(place, o.step.place);
                hull(next, o.step.next);
                hull(later, o.after);
            }
            for (int i = 0; i < 4; i++) {
                if (Math.abs(place[i] - step.place[i]) > 1.0e-5) placeLoose[i] = BORDER;
                if (Math.abs(next[i] - step.next[i]) > 1.0e-5) nextLoose[i] = BORDER;
                if (Math.abs(later[i] - after[i]) > 1.0e-5) afterLoose[i] = BORDER;
            }
        }

        private static void hull(double[] into, double[] from) {
            for (int axis = 0; axis < 2; axis++) {
                into[2 * axis] = Math.min(into[2 * axis], from[2 * axis]);
                into[2 * axis + 1] = Math.max(into[2 * axis + 1], from[2 * axis + 1]);
            }
        }

        private static boolean holds(double[] wide, double[] small) {
            for (int axis = 0; axis < 2; axis++) if (wide[2 * axis] > small[2 * axis] + SAME || wide[2 * axis + 1] < small[2 * axis + 1] - SAME) return false;
            return true;
        }
    }

    final ExactCase problem;
    final ProofRules rules;
    final ProofTrail trail;
    final List<List<ProofSearch.Entry>> layers;
    final double[] goal;
    final ExactChainSolver solver;
    final Edge[] path;
    final int[] rests;
    private final List<List<double[]>> used = new ArrayList<List<double[]>>();
    private final List<double[]> picks = new ArrayList<double[]>();
    private final Map<String, Place> places = new HashMap<String, Place>();
    private Place start;
    long programs;
    long tests;
    long refused;
    long covered;
    long visits;
    long expanded;
    long rounds;
    int deepest;
    int widest;
    long deadline;
    boolean stopped;
    boolean say = Boolean.getBoolean("pkc.learn.say");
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
        rests = new int[2 * problem.horizon + 2];
        for (int t = 0; t <= problem.horizon + 1; t++) used.add(new ArrayList<double[]>());
    }

    private Place place(ProofNode n) {
        ProofTiles.Tile t = rules.tile(n);
        String key = n.tick + " " + Double.doubleToLongBits(n.y) + " " + Double.doubleToLongBits(n.vy + 0.0) + " " + n.ground + " " + n.gait + " " + t.x0 + " " + t.x1 + " " + t.z0 + " " + t.z1;
        Place p = places.get(key);
        if (p != null || places.containsKey(key)) return p;
        ProofSet all = null;
        if (n.tick < layers.size()) {
            for (ProofSearch.Entry e : layers.get(n.tick)) {
                ProofNode m = e.node;
                if (!e.alive || m.vy != n.vy || m.ground != n.ground || (m.gait & ~n.gait) != 0 || n.y < e.low - HEIGHT || n.y > e.high + HEIGHT) continue;
                ProofTiles.Tile o = rules.tile(m);
                if (o.x0 > t.x1 || o.x1 < t.x0 || o.z0 > t.z1 || o.z1 < t.z0) continue;
                if (o.x0 != t.x0 || o.x1 != t.x1 || o.z0 != t.z0 || o.z1 != t.z1) {
                    if (Math.min(o.x1, t.x1) - Math.max(o.x0, t.x0) <= 0.0 && o.x1 != o.x0 || Math.min(o.z1, t.z1) - Math.max(o.z0, t.z0) <= 0.0 && o.z1 != o.z0) continue;
                }
                if (all == null) all = m.set.copy();
                else all.join(m.set);
            }
        }
        if (all != null) {
            ProofNode at = new ProofNode(n.tick, n.y, n.vy, n.ground, n.cellX, n.cellZ, n.gait, all, n.tile);
            p = new Place(at);
        }
        places.put(key, p);
        return p;
    }

    private void expand(final Place p) {
        expanded++;
        final List<Edge> out = new ArrayList<Edge>();
        ProofNode n = p.node;
        ProofNode from = new ProofNode(n.tick, n.y, n.vy, n.ground, n.cellX, n.cellZ, n.gait, ExactLandSet.of(n.set), n.tile);
        rules.step(from, next -> {
            if (next.set == null || next.set.empty()) return;
            ProofSet plain = ExactLandSet.inner(next.set);
            ProofNode bare = new ProofNode(next.tick, next.y, next.vy, next.ground, next.cellX, next.cellZ, next.gait, plain, next.tile);
            ExactLandStep step = ExactLandSet.step(next.set);
            double[] speed = null;
            if (step == null || step.unknown) {
                step = ExactLandWay.step(bare);
                speed = new double[] {-plain.supportSpeed(-1, 0), plain.supportSpeed(1, 0), -plain.supportSpeed(0, -1), plain.supportSpeed(0, 1)};
            }
            if (problem.goal.possible(bare, next.y, next.y)) add(out, new Edge(p, null, step, goal, speed));
            if (next.tick >= problem.horizon || trail.within(next.tick, next.y, next.y, next.vy, next.ground, plain) == null) return;
            Place to = place(bare);
            if (to != null) add(out, new Edge(p, to, step, null, speed));
        });
        p.edges = out.toArray(new Edge[0]);
        for (Edge e : p.edges) e.loosen(p.edges);
    }

    private static void add(List<Edge> out, Edge e) {
        for (Edge o : out) if (o.covers(e)) return;
        for (int i = out.size() - 1; i >= 0; i--) if (e.covers(out.get(i))) out.remove(i);
        if (e.to == null) out.add(0, e);
        else out.add(e);
    }

    private boolean solve(int length) {
        while (true) {
            programs++;
            FastPlayer s = problem.start;
            solver.begin(length, s.posX, s.posZ, s.motionX, s.motionZ);
            for (int t = 0; t < length; t++) fill(t, path[t]);
            for (int t = 0; t <= length; t++) for (double[] cut : used.get(t)) solver.cut(t, cut, 0, -cut[4], cut.length > 5 ? cut[5] : 1.0);
            for (double[] pick : picks) solver.cut(pickedAt, pick, 0, -pick[4]);
            double miss = solver.solve();
            rounds += solver.rounds;
            if (miss > SURE) return true;
            boolean more = false;
            for (int t = 1; t <= length; t++) {
                double[] state = witness(t);
                Place place = t < length ? path[t].from : path[t - 1].to;
                double[] best = null;
                if (place != null) for (double[] side : place.sides) if (at(side, state) > SURE && !used.get(t).contains(side)) used.get(t).add(best = side);
                more |= best != null;
                if (t == length) break;
                double most = SURE;
                best = null;
                for (double[] cut : path[t].cuts) {
                    double over = at(cut, state);
                    if (over <= most || used.get(t).contains(cut)) continue;
                    most = over;
                    best = cut;
                }
                if (best == null) continue;
                used.get(t).add(best);
                more = true;
            }
            if (!more) return false;
        }
    }

    private void fill(int t, Edge e) {
        ExactLandStep step = e.step;
        boolean loose = e.speed != null;
        solver.push[t] = loose ? e.fastest() : step.push;
        solver.crept[t] = loose;
        for (int axis = 0; axis < 2; axis++) {
            int i = 2 * t + axis;
            solver.stop[i] = step.stop[axis];
            solver.keep[i] = step.keep[axis];
            solver.between(ExactChainSolver.PLACE, t, axis, step.place[2 * axis], step.place[2 * axis + 1], e.placeLoose[2 * axis], e.placeLoose[2 * axis + 1]);
            if (step.free(axis) && (!loose || e.to == null)) solver.between(loose ? ExactChainSolver.PLACE : ExactChainSolver.WISH, loose ? t + 1 : t, axis, e.after[2 * axis], e.after[2 * axis + 1], e.afterLoose[2 * axis], e.afterLoose[2 * axis + 1]);
            if (loose) {
                double low = e.speed[2 * axis];
                double high = e.speed[2 * axis + 1];
                solver.carry[i] = 0.0;
                solver.between(ExactChainSolver.MOVE, t, axis, low, high);
                solver.creep(t, axis, e.after[2 * axis] - e.from.box[2 * axis + 1] - 1.0e-6, e.after[2 * axis + 1] - e.from.box[2 * axis] + 1.0e-6);
                continue;
            }
            solver.between(ExactChainSolver.WISH, t, axis, step.next[2 * axis], step.next[2 * axis + 1], e.nextLoose[2 * axis], e.nextLoose[2 * axis + 1]);
            double least = e.from.box[4 + 2 * axis];
            double most = e.from.box[5 + 2 * axis];
            double down = 0.0;
            double up = 0.0;
            int rest = rests[i];
            if (rest == RESTS) {
                solver.carry[i] = 0.0;
                solver.between(ExactChainSolver.SPEED, t, axis, -SLOW, SLOW);
            } else if (rest == OPEN && step.slow > 0.0 && e.from.slow(axis)) {
                down = -Math.max(0.0, Math.min(SLOW, most));
                up = -Math.min(0.0, Math.max(-SLOW, least));
            }
            if (step.clamp < ExactLandStep.FAR) {
                solver.between(ExactChainSolver.MOVE, t, axis, -step.clamp, step.clamp);
                down = Math.min(down, Math.min(0.0, step.clamp - most));
                up = Math.max(up, Math.max(0.0, -step.clamp - least));
            }
            solver.drift(t, axis, down, up);
        }
    }

    private double[] reason(int length) {
        double[] out = new double[5 * (length + 1)];
        for (int t = 0; t <= length; t++) {
            System.arraycopy(solver.weights, 4 * t, out, 5 * t, 4);
            out[5 * t + 4] = solver.rest[t];
        }
        return out;
    }

    private double[] witness(int length) {
        return new double[] {solver.value[ExactChainSolver.PLACE][2 * length], solver.value[ExactChainSolver.PLACE][2 * length + 1],
                solver.value[ExactChainSolver.SPEED][2 * length], solver.value[ExactChainSolver.SPEED][2 * length + 1]};
    }

    private static double at(double[] row, double[] s) {
        return row[0] * s[0] + row[1] * s[1] + row[2] * s[2] + row[3] * s[3] + row[4];
    }

    static final int FREE = 0;
    static final int DEAD = 1;
    static final int OVER = 2;

    boolean refused(int end) {
        return end == DEAD && failed == 0 && !unsure;
    }

    int run(long nanos) {
        deadline = System.nanoTime() + nanos;
        ProofNode first = problem.first(rules, false, false, ExactSetShape.USUAL);
        if (start == null) start = new Place(first);
        List<double[]> reasons = new ArrayList<double[]>();
        return visit(start, 0, reasons);
    }

    private final Map<Edge, double[]> truth = new java.util.IdentityHashMap<Edge, double[]>();
    int broken;

    int follow(List<FastPlayer> real) {
        if (start == null) start = new Place(problem.first(rules, false, false, ExactSetShape.USUAL));
        java.util.Set<Place> here = new java.util.LinkedHashSet<Place>();
        here.add(start);
        for (int t = 0; t + 1 < real.size(); t++) {
            FastPlayer a = real.get(t);
            FastPlayer b = real.get(t + 1);
            double[] s = {a.posX, a.posZ, a.motionX, a.motionZ};
            java.util.Set<Place> then = new java.util.LinkedHashSet<Place>();
            int fits = 0;
            for (Place p : here) {
                if (p.edges == null) expand(p);
                for (Edge e : p.edges) {
                    if (e.to == null ? t + 2 < real.size() : e.to.node.y != b.posY || e.to.node.vy != b.motionY || e.to.node.ground != b.onGround || !e.to.node.carries(b) || !rules.inTile(e.to.node, b)) continue;
                    if (off(e, s, b) > 1.0e-6) continue;
                    fits++;
                    truth.put(e, s);
                    if (e.to != null) then.add(e.to);
                }
            }
            if (fits == 0) return t;
            here = then;
        }
        return real.size() - 1;
    }

    private static double off(Edge e, double[] s, FastPlayer b) {
        double off = 0.0;
        double size = 0.0;
        for (int axis = 0; axis < 2; axis++) {
            double from = s[axis];
            double v = Math.abs(s[2 + axis]) < SLOW ? 0.0 : s[2 + axis];
            double to = axis == 0 ? b.posX : b.posZ;
            double after = axis == 0 ? b.motionX : b.motionZ;
            off = Math.max(off, Math.max(e.step.place[2 * axis] - from, from - e.step.place[2 * axis + 1]));
            for (int i = 2 * axis; i < 2 * axis + 2; i++) off = Math.max(off, (i % 2 == 0 ? 1.0 : -1.0) * (e.from.box[i] - s[axis]));
            if (!e.step.free(axis)) {
                off = Math.max(off, Math.abs(to - e.step.stop[axis]));
                continue;
            }
            off = Math.max(off, Math.max(e.after[2 * axis] - to, to - e.after[2 * axis + 1]));
            off = Math.max(off, Math.max(e.step.next[2 * axis] - to, to - e.step.next[2 * axis + 1]));
            if (Math.abs(to - from) < e.step.clamp - 1.0e-9) size = Math.hypot(size, to - from - v);
            if (after == 0.0 && to != from) off = Math.max(off, 1.0);
        }
        return e.speed == null ? Math.max(off, size - e.step.push) : off;
    }

    private void judge(Edge e, int t, List<double[]> reasons, String what) {
        double[] s = truth.get(e);
        if (s == null) return;
        double least = Double.POSITIVE_INFINITY;
        for (double[] r : reasons) least = Math.min(least, r[5 * t] * s[0] + r[5 * t + 1] * s[1] + r[5 * t + 2] * s[2] + r[5 * t + 3] * s[3] + r[5 * t + 4]);
        if (least <= 0.0) return;
        broken++;
        System.out.println("BROKEN " + what + " at tick " + t + " refuses a real state by " + least + ", reasons " + reasons.size());
    }

    private int visit(Place p, int t, List<double[]> reasons) {
        visits++;
        p.visits++;
        deepest = Math.max(deepest, t);
        if (System.nanoTime() > deadline) return OVER;
        tell();
        if (p.edges == null) expand(p);
        if (rules.unsupported || rules.leftRegion) {
            unsure = true;
            return OVER;
        }
        for (Edge e : p.edges) {
            if (e.closed) continue;
            path[t] = e;
            used.get(t).clear();
            used.get(t + 1).clear();
            if (solve(t + 1)) {
                refused++;
                reasons.add(reason(t + 1));
                for (int k = t; k >= 0 && truth.containsKey(path[k]); k--) judge(path[k], k, reasons.subList(reasons.size() - 1, reasons.size()), "way of " + (t + 1));
                continue;
            }
            List<double[]> own = new ArrayList<double[]>();
            if (e.to == null) {
                long before = failed;
                int end = choose(t + 1, own);
                if (end != DEAD) return end;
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
            long before = failed;
            int end = visit(e.to, t + 1, own);
            if (end != DEAD) return end;
            path[t] = e;
            if (failed == before) learn(e, t, own);
            reasons.addAll(own);
        }
        return DEAD;
    }

    private static final int MOST_TESTS = Integer.getInteger("pkc.learn.tests", 60);
    private static final int MOST_ROWS = Integer.getInteger("pkc.learn.rows", 24);
    private int budget;
    private int pickedAt;

    private boolean covered(Edge e, int t, List<double[]> own) {
        double[] s = witness(t);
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
        Place p = e.from;
        judge(e, t, reasons, "step");
        List<double[]> rows = new ArrayList<double[]>();
        next:
        for (double[] r : reasons) {
            double[] row = new double[5];
            System.arraycopy(r, 5 * t, row, 0, 5);
            double size = Math.max(Math.max(Math.abs(row[0]), Math.abs(row[1])), Math.max(Math.abs(row[2]), Math.abs(row[3])) / 10.0);
            if (size > 1.0e-12) for (int i = 0; i < 5; i++) row[i] /= size;
            if (p.least(row) > 0.0) continue;
            for (double[] o : rows) if (implies(p, o, row)) continue next;
            for (int i = rows.size() - 1; i >= 0; i--) if (implies(p, row, rows.get(i))) rows.remove(i);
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
            cut(e, rows.get(0));
            return;
        }
        double[] one = joined(e, t, rows);
        if (one != null) {
            merged++;
            cut(e, one);
            return;
        }
        if (rows.size() <= MOST_ROWS) e.dead.add(rows.toArray(new double[0][]));
        else lost++;
    }

    private static void cut(Edge e, double[] row) {
        for (int i = e.cuts.size() - 1; i >= 0; i--) if (implies(e.from, e.cuts.get(i), row)) e.cuts.remove(i);
        e.cuts.add(row);
    }

    private static final int TRIES = 6;
    long merged;
    long single;
    long closed;
    long failed;
    boolean unsure;
    Lander lander;

    interface Lander {
        boolean lands(ExactLandWay way);
    }

    long lost;

    private double[] joined(Edge e, int t, List<double[]> rows) {
        Place p = e.from;
        used.get(t).clear();
        used.get(t + 1).clear();
        if (solve(t + 1)) return null;
        pickedAt = t;
        double[] s = witness(t);
        List<double[]> tries = new ArrayList<double[]>();
        double[] mean = new double[5];
        for (double[] row : rows) for (int i = 0; i < 5; i++) mean[i] += row[i] / rows.size();
        tries.add(mean);
        tries.addAll(rows);
        final Map<double[], Double> worth = new java.util.IdentityHashMap<double[], Double>();
        for (double[] row : tries) {
            double most = Double.NEGATIVE_INFINITY;
            for (double[] o : rows) most = Math.max(most, most(p, row, o));
            row = row.clone();
            row[4] = -most;
            worth.put(row, at(row, s));
        }
        List<double[]> order = new ArrayList<double[]>(worth.keySet());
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

    private static double most(Place p, double[] aim, double[] row) {
        double value = 0.0;
        double over = row[4];
        double[] loss = new double[4];
        double[] gain = new double[4];
        for (int i = 0; i < 4; i++) {
            double low = p.box[2 * i];
            double high = p.box[2 * i + 1];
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

    private static boolean implies(Place p, double[] a, double[] b) {
        double[] rest = new double[5];
        for (int i = 0; i < 5; i++) rest[i] = b[i] - a[i];
        return p.least(rest) >= 0.0;
    }

    private int choose(int length, List<double[]> own) {
        if (System.nanoTime() > deadline) return OVER;
        int best = -1;
        double most = 1.0e-9;
        for (int i = 0; i < 2 * length; i++) {
            Edge e = path[i / 2];
            if (rests[i] != OPEN || e.speed != null || e.step.slow == 0.0 || !e.from.slow(i % 2)) continue;
            double d = Math.abs(solver.value[ExactChainSolver.DRIFT][i]);
            if (d > most) {
                most = d;
                best = i;
            }
        }
        if (best < 0) {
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
            if (solve(length)) {
                own.add(reason(length));
                continue;
            }
            int end = choose(length, own);
            if (end != DEAD) return end;
        }
        rests[best] = OPEN;
        return DEAD;
    }

    private ExactLandWay hand(int length) {
        ExactLandWay found = new ExactLandWay();
        for (int t = 0; t < length; t++) {
            found.nodes.add(path[t].from.node);
            found.steps.add(path[t].step);
        }
        Edge last = path[length - 1];
        found.nodes.add(last.to == null ? last.from.node : last.to.node);
        found.free();
        for (int t = 0; t < length; t++) for (int axis = 0; axis < 2; axis++) if (rests[2 * t + axis] == RESTS) found.rests[axis][t] = ExactLandWay.RESTS;
        return found;
    }

    private void tell() {
        if (!say || System.nanoTime() - told < 5_000_000_000L) return;
        told = System.nanoTime();
        System.out.println(state());
        StringBuilder line = new StringBuilder();
        int[] count = new int[problem.horizon + 1];
        int[] dead = new int[count.length];
        int[] cuts = new int[count.length];
        int[] seen = new int[count.length];
        for (Place p : places.values()) {
            if (p == null) continue;
            count[p.node.tick]++;
            if (p.edges != null) for (Edge e : p.edges) {
                dead[p.node.tick] += e.dead.size();
                cuts[p.node.tick] += e.cuts.size();
            }
            seen[p.node.tick] += p.visits;
        }
        for (int t = 0; t < count.length; t++) line.append(' ').append(t).append(':').append(count[t]).append('/').append(seen[t]).append('/').append(cuts[t]).append('/').append(dead[t]);
        System.out.println("  places/visits/cuts/dead" + line);
    }

    void dump(int from, int to) {
        List<Place> all = new ArrayList<Place>();
        for (Place p : places.values()) if (p != null && p.node.tick >= from && p.node.tick <= to) all.add(p);
        all.sort((a, b) -> Integer.compare(a.node.tick, b.node.tick));
        for (Place p : all) {
            ProofNode n = p.node;
            ProofTiles.Tile o = rules.tile(n);
            System.out.println(String.format(Locale.ROOT, "PLACE %d y %.5f vy %+.4f %s gait %d tile %.4f %.4f %.4f %.4f box %s visits %d", n.tick, n.y, n.vy, n.ground ? "g" : "a", n.gait, o.x0, o.x1, o.z0, o.z1,
                    java.util.Arrays.toString(p.box), p.visits));
            if (p.edges != null) for (Edge e : p.edges) {
                System.out.println(String.format(Locale.ROOT, "   to %s push %.5f stop %.4f %.4f keep %.3f place %s next %s after %s%s", e.to == null ? "GOAL" : String.format(Locale.ROOT, "y %.5f %s gait %d x %.4f %.4f z %.4f %.4f", e.to.node.y, e.to.node.ground ? "g" : "a", e.to.node.gait, rules.tile(e.to.node).x0, rules.tile(e.to.node).x1, rules.tile(e.to.node).z0, rules.tile(e.to.node).z1),
                        e.step.push, e.step.stop[0], e.step.stop[1], e.step.keep[0], java.util.Arrays.toString(e.step.place), java.util.Arrays.toString(e.step.next), java.util.Arrays.toString(e.after), (e.speed != null ? " LOOSE" : e.step.clamp < 1 ? " clamp" : "") + (e.closed ? " CLOSED" : "") + " cuts " + e.cuts.size() + " dead " + e.dead.size()));
                for (int i = 0; i < Math.min(3, e.cuts.size()); i++) System.out.println("      cut " + java.util.Arrays.toString(e.cuts.get(i)));
                for (int i = 0; i < Math.min(2, e.dead.size()); i++) for (double[] row : e.dead.get(e.dead.size() - 1 - i)) System.out.println("      dead " + i + " " + java.util.Arrays.toString(row));
            }
        }
    }

    String state() {
        return String.format(Locale.ROOT, "LEARN programs %d (tests %d, rounds %.1f) refused %d covered %d visits %d places %d expanded %d closed %d single %d merged %d lost %d deepest %d widest %d",
                programs, tests, programs == 0 ? 0.0 : (double) rounds / programs, refused, covered, visits, places.size(), expanded, closed, single, merged, lost, deepest, widest);
    }

    static final class Layers implements ProofSearch.Watch {
        List<List<ProofSearch.Entry>> layers = new ArrayList<List<ProofSearch.Entry>>();

        @Override
        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
            if (tick == 0) layers = new ArrayList<List<ProofSearch.Entry>>();
            layers.add(new ArrayList<ProofSearch.Entry>(entries));
        }
    }

    static int run(ExactCase c, List<FastPlayer> real, double searchSeconds, double learnSeconds) throws Exception {
        ExactRun run = new ExactRun(c);
        Layers seen = new Layers();
        run.watch = seen;
        run.say = System.out::println;
        run.refine = (open, horizon) -> false;
        run.rounds = 1;
        ExactReport report = run.run((long) (searchSeconds * 1e9));
        if (report.open == null || report.stopped) {
            System.out.println("LEARN not needed, refused " + report.refused + " stopped " + report.stopped);
            return report.stopped ? OVER : DEAD;
        }
        ExactLearn learn = new ExactLearn(c, run.trail, seen.layers);
        if (real != null) System.out.println("LEARN real way of " + (real.size() - 1) + " ticks followed up to " + learn.follow(real));
        long begin = System.nanoTime();
        int end = learn.run((long) (learnSeconds * 1e9));
        System.out.println(learn.state());
        System.out.println(String.format(Locale.ROOT, "LEARN %s horizon %d seconds %.2f", end == FREE ? "WAY FOUND" : end == DEAD ? "REFUSED" : "TIME OUT", c.horizon, (System.nanoTime() - begin) / 1e9));
        if (real != null) System.out.println("LEARN broken refusals " + learn.broken);
        if (learn.unsure) System.out.println("LEARN met a step the rules do not cover");
        if (learn.found != null) learn.describe();
        if (learn.failed > 0) System.out.println("LEARN ways that did not land " + learn.failed + ", so this is no refusal");
        String dump = System.getProperty("pkc.learn.dump");
        if (dump != null) learn.dump(Integer.parseInt(dump.split("-")[0]), Integer.parseInt(dump.split("-")[1]));
        return end;
    }

    private void describe() {
        for (int t = 0; t < found.ticks(); t++) {
            ProofNode n = found.nodes.get(t);
            ExactLandStep s = found.steps.get(t);
            System.out.println(String.format(Locale.ROOT, "%3d y %.4f vy %+.4f %s x %.4f z %.4f v %+.4f %+.4f push %+.4f %+.4f of %.4f stop %.3f %.3f%s rests %d %d", t, n.y, n.vy, n.ground ? "g" : "a",
                    solver.value[ExactChainSolver.PLACE][2 * t], solver.value[ExactChainSolver.PLACE][2 * t + 1], solver.value[ExactChainSolver.SPEED][2 * t], solver.value[ExactChainSolver.SPEED][2 * t + 1],
                    solver.thrust[2 * t], solver.thrust[2 * t + 1], s.push, s.stop[0], s.stop[1], s.crept ? " crept" : "", rests[2 * t], rests[2 * t + 1]));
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

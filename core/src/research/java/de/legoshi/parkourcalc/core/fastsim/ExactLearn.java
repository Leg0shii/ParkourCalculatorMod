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
    private static final double SURE = 1.0e-9;
    private static final double HEIGHT = 1.0e-9;
    private static final double SAME = 1.0e-9;

    static final class Place {
        final ProofNode node;
        final double[] box = new double[8];
        Edge[] edges;
        final List<double[][]> dead = new ArrayList<double[][]>();
        boolean closed;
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

        boolean covers(Edge o) {
            if (to != o.to || step.crept || o.step.crept || speed != null || o.speed != null) return false;
            if (step.push < o.step.push || step.slow != o.step.slow || step.clamp < o.step.clamp) return false;
            for (int axis = 0; axis < 2; axis++) {
                if (step.free(axis) != o.step.free(axis) || step.keep[axis] != o.step.keep[axis]) return false;
                if (!step.free(axis) && step.stop[axis] != o.step.stop[axis]) return false;
            }
            return holds(step.place, o.step.place) && holds(step.next, o.step.next) && holds(after, o.after);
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
                if (!e.alive || m.vy != n.vy || m.ground != n.ground || m.gait != n.gait || n.y < e.low - HEIGHT || n.y > e.high + HEIGHT) continue;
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
            ExactLandStep step = ExactLandSet.step(next.set);
            double[] speed = null;
            if (step == null) {
                step = ExactLandWay.step(next);
                speed = new double[] {-plain.supportSpeed(-1, 0), plain.supportSpeed(1, 0), -plain.supportSpeed(0, -1), plain.supportSpeed(0, 1)};
            }
            ProofNode bare = new ProofNode(next.tick, next.y, next.vy, next.ground, next.cellX, next.cellZ, next.gait, plain, next.tile);
            if (problem.goal.possible(bare, next.y, next.y)) add(out, new Edge(p, null, step, goal, speed));
            if (next.tick >= problem.horizon || trail.within(next.tick, next.y, next.y, next.vy, next.ground, plain) == null) return;
            Place to = place(bare);
            if (to != null) add(out, new Edge(p, to, step, null, speed));
        });
        p.edges = out.toArray(new Edge[0]);
    }

    private static void add(List<Edge> out, Edge e) {
        for (Edge o : out) if (o.covers(e)) return;
        for (int i = out.size() - 1; i >= 0; i--) if (e.covers(out.get(i))) out.remove(i);
        if (e.to == null) out.add(0, e);
        else out.add(e);
    }

    private boolean solve(int length, double[] end) {
        programs++;
        FastPlayer s = problem.start;
        solver.begin(length, s.posX, s.posZ, s.motionX, s.motionZ);
        for (int t = 0; t < length; t++) fill(t, path[t]);
        if (end != null) solver.end(end, 0, -end[4]);
        double miss = solver.solve();
        rounds += solver.rounds;
        return miss > SURE;
    }

    private void fill(int t, Edge e) {
        ExactLandStep step = e.step;
        boolean loose = e.speed != null;
        solver.push[t] = loose ? 0.5 : step.push;
        solver.crept[t] = loose;
        for (int axis = 0; axis < 2; axis++) {
            int i = 2 * t + axis;
            solver.stop[i] = step.stop[axis];
            solver.keep[i] = step.keep[axis];
            solver.between(ExactChainSolver.PLACE, t, axis, step.place[2 * axis], step.place[2 * axis + 1]);
            if (step.free(axis)) solver.between(ExactChainSolver.PLACE, t + 1, axis, e.after[2 * axis], e.after[2 * axis + 1]);
            if (loose) {
                double low = e.speed[2 * axis];
                double high = e.speed[2 * axis + 1];
                solver.carry[i] = 0.0;
                solver.between(ExactChainSolver.MOVE, t, axis, low, high);
                solver.creep(t, axis, Math.min(0.0, 2.0 * low) - 1.0e-6, Math.max(0.0, 2.0 * high) + 1.0e-6);
                continue;
            }
            solver.between(ExactChainSolver.WISH, t, axis, step.next[2 * axis], step.next[2 * axis + 1]);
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

    int run(long nanos) {
        deadline = System.nanoTime() + nanos;
        ProofNode first = problem.first(rules, false, false);
        start = new Place(first);
        List<double[]> reasons = new ArrayList<double[]>();
        int out = visit(start, 0, new double[] {problem.start.posX, problem.start.posZ, problem.start.motionX, problem.start.motionZ}, reasons);
        return out;
    }

    private int visit(Place p, int t, double[] witness, List<double[]> reasons) {
        visits++;
        p.visits++;
        deepest = Math.max(deepest, t);
        if (System.nanoTime() > deadline) return OVER;
        tell();
        if (p.edges == null) expand(p);
        List<double[]> own = new ArrayList<double[]>();
        for (Edge e : p.edges) {
            if (e.to != null && e.to.closed) continue;
            path[t] = e;
            if (solve(t + 1, null)) {
                refused++;
                own.add(reason(t + 1));
                continue;
            }
            if (e.to == null) {
                int end = choose(t + 1, own);
                if (end != DEAD) return end;
                continue;
            }
            List<double[]> seen = new ArrayList<double[]>();
            seen.add(witness(t + 1));
            if (known(e.to, t + 1, seen, own)) {
                covered++;
                continue;
            }
            int end = visit(e.to, t + 1, seen.get(0), own);
            if (end != DEAD) return end;
        }
        learn(p, t, own);
        reasons.addAll(own);
        return DEAD;
    }

    private boolean known(Place to, int length, List<double[]> seen, List<double[]> own) {
        next:
        for (int d = to.dead.size() - 1; d >= 0; d--) {
            double[][] rows = to.dead.get(d);
            for (double[] s : seen) for (double[] row : rows) if (at(row, s) <= 0.0) continue next;
            List<double[]> found = new ArrayList<double[]>();
            for (double[] row : rows) {
                tests++;
                if (!solve(length, row)) {
                    seen.add(witness(length));
                    continue next;
                }
                found.add(reason(length));
            }
            own.addAll(found);
            return true;
        }
        return false;
    }

    private void learn(Place p, int t, List<double[]> reasons) {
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
        if (rows.isEmpty()) p.closed = true;
        widest = Math.max(widest, rows.size());
        p.dead.add(rows.toArray(new double[0][]));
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
            hand(length);
            return FREE;
        }
        for (int how = RESTS; how <= KEEPS; how++) {
            rests[best] = how;
            if (solve(length, null)) {
                own.add(reason(length));
                continue;
            }
            int end = choose(length, own);
            if (end != DEAD) return end;
        }
        rests[best] = OPEN;
        return DEAD;
    }

    private void hand(int length) {
        found = new ExactLandWay();
        for (int t = 0; t < length; t++) {
            found.nodes.add(path[t].from.node);
            found.steps.add(path[t].step);
        }
        Edge last = path[length - 1];
        found.nodes.add(last.to == null ? last.from.node : last.to.node);
        found.free();
        for (int t = 0; t < length; t++) for (int axis = 0; axis < 2; axis++) if (rests[2 * t + axis] == RESTS) found.rests[axis][t] = ExactLandWay.RESTS;
    }

    private void tell() {
        if (!say || System.nanoTime() - told < 5_000_000_000L) return;
        told = System.nanoTime();
        System.out.println(state());
        StringBuilder line = new StringBuilder();
        int[] count = new int[problem.horizon + 1];
        int[] dead = new int[count.length];
        int[] seen = new int[count.length];
        for (Place p : places.values()) {
            if (p == null) continue;
            count[p.node.tick]++;
            dead[p.node.tick] += p.dead.size();
            seen[p.node.tick] += p.visits;
        }
        for (int t = 0; t < count.length; t++) line.append(' ').append(t).append(':').append(count[t]).append('/').append(seen[t]).append('/').append(dead[t]);
        System.out.println("  places/visits/dead" + line);
    }

    String state() {
        return String.format(Locale.ROOT, "LEARN programs %d (tests %d, rounds %.1f) refused %d covered %d visits %d places %d expanded %d deepest %d widest %d",
                programs, tests, programs == 0 ? 0.0 : (double) rounds / programs, refused, covered, visits, places.size(), expanded, deepest, widest);
    }

    static final class Layers implements ProofSearch.Watch {
        List<List<ProofSearch.Entry>> layers = new ArrayList<List<ProofSearch.Entry>>();

        @Override
        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
            if (tick == 0) layers = new ArrayList<List<ProofSearch.Entry>>();
            layers.add(new ArrayList<ProofSearch.Entry>(entries));
        }
    }

    static int run(ExactCase c, double searchSeconds, double learnSeconds) throws Exception {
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
        long begin = System.nanoTime();
        int end = learn.run((long) (learnSeconds * 1e9));
        System.out.println(learn.state());
        System.out.println(String.format(Locale.ROOT, "LEARN %s horizon %d seconds %.2f", end == FREE ? "WAY FOUND" : end == DEAD ? "REFUSED" : "TIME OUT", c.horizon, (System.nanoTime() - begin) / 1e9));
        if (learn.found != null) learn.describe();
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
        run(c, Double.parseDouble(System.getProperty("pkc.proof.seconds", "60")), Double.parseDouble(System.getProperty("pkc.learn.seconds", "30")));
    }
}

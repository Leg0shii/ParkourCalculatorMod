package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;

final class ExactLearnRun implements ExactLearn.Judge {

    private static final double SLOW = ExactLearn.SLOW;
    private static final double FAR = Double.POSITIVE_INFINITY;
    private static final double LAST_DIGITS = 1.0e-9;

    private final ExactLearn learn;
    int broken;
    int judged;
    int given;

    ExactLearnRun(ExactLearn learn) {
        this.learn = learn;
    }

    private final Map<ExactLearn.Edge, double[]> truth = new IdentityHashMap<ExactLearn.Edge, double[]>();

    private final Map<ExactLearn.Edge, FastPlayer> after = new IdentityHashMap<ExactLearn.Edge, FastPlayer>();

    private double[] truth(ExactLearn.Edge e) {
        ExactLearn.Edge root = e;
        while (root != null && !truth.containsKey(root)) root = root.parent;
        if (root == null) return null;
        if (e.slowed && ran.contains(root)) return null;
        double[] s = truth.get(root);
        if (!reaches(e.to, after.get(root))) return null;
        for (ExactLearn.Move m : e.all.moves) if (real(m, s, after.get(root)) && fits(e, m, s, after.get(root))) return s;
        return null;
    }

    private static boolean reaches(ExactLearn.Spot to, FastPlayer b) {
        if (to == null) return true;
        return Math.abs(to.y - b.posY) <= LAST_DIGITS && Math.abs(to.vy - b.motionY) <= LAST_DIGITS && to.ground == b.onGround && (to.gait & ProofNode.SHAPE & ~ProofNode.gait(b)) == 0;
    }

    private static boolean fits(ExactLearn.Edge e, ExactLearn.Move m, double[] s, FastPlayer b) {
        if (b.sprinting && e.loses()) return false;
        if (!e.arcs.isEmpty()) {
            if (m.loose() || !m.step.free(0) || !m.step.free(1)) return e.looks();
            double x = b.motionX / m.step.keep[0] - (Math.abs(s[2]) < SLOW ? 0.0 : s[2]);
            double z = b.motionZ / m.step.keep[1] - (Math.abs(s[3]) < SLOW ? 0.0 : s[3]);
            if (!e.allows(x, z)) return false;
        }
        for (int axis = 0; axis < 2; axis++) {
            double to = axis == 0 ? b.posX : b.posZ;
            double go = to - s[axis];
            double held = (axis == 0 ? b.motionX : b.motionZ) / m.step.keep[axis] - go;
            int sign = e.fixed[axis];
            int rest = e.fixed[2 + axis];
            int slide = e.fixed[4 + axis];
            if (sign != ExactLearn.OPEN && Math.min(sign * go, sign * held) < -1.0e-9) return false;
            if (rest != ExactLearn.OPEN && Math.abs(s[2 + axis]) < SLOW != (rest == ExactLearn.RESTS)) return false;
            int moves = e.fixed[6 + axis];
            if (moves == ExactLearn.FITS && Math.abs(s[2 + axis]) >= SLOW) return false;
            if (moves == ExactLearn.LEFT && s[2 + axis] > -SLOW || moves == ExactLearn.RIGHT && s[2 + axis] < SLOW) return false;
            if (slide == ExactLearn.LEFT && go > 1.0e-9 - m.step.clamp || slide == ExactLearn.RIGHT && go < m.step.clamp - 1.0e-9) return false;
            if (slide == ExactLearn.FITS && Math.abs(go) > m.step.clamp - 1.0e-9) return false;
        }
        return true;
    }

    private final Set<ExactLearn.Edge> ran = Collections.newSetFromMap(new IdentityHashMap<ExactLearn.Edge, Boolean>());
    BiPredicate<Integer, Integer> pressed = (tick, mode) -> true;

    int follow(List<FastPlayer> real) {
        Set<ExactLearn.Spot> here = new LinkedHashSet<ExactLearn.Spot>();
        here.add(learn.start);
        List<Map<ExactLearn.Edge, ExactLearn.Spot>> taken = new ArrayList<Map<ExactLearn.Edge, ExactLearn.Spot>>();
        for (int t = 0; t + 1 < real.size(); t++) {
            Map<ExactLearn.Edge, ExactLearn.Spot> now = new IdentityHashMap<ExactLearn.Edge, ExactLearn.Spot>();
            taken.add(now);
            FastPlayer a = real.get(t);
            FastPlayer b = real.get(t + 1);
            double[] s = {a.posX, a.posZ, a.motionX, a.motionZ};
            Set<ExactLearn.Spot> then = new LinkedHashSet<ExactLearn.Spot>();
            boolean fits = false;
            for (ExactLearn.Spot p : here) {
                if (p.edges == null) learn.expand(p);
                for (ExactLearn.Edge e : p.edges) {
                    if (e.to == null ? t + 2 < real.size() : !reaches(e.to, b)) continue;
                    boolean any = false;
                    for (ExactLearn.Move m : e.all.moves) any |= pressed.test(t, m.mode) && real(m, s, b) && fits(e, m, s, b);
                    if (!any) continue;
                    fits = true;
                    truth.put(e, s);
                    now.put(e, p);
                    after.put(e, b);
                    if (a.sprinting) ran.add(e);
                    if (e.to != null) then.add(e.to);
                }
            }
            if (!fits) return t;
            here = then;
        }
        forget(taken);
        for (Map.Entry<ExactLearn.Edge, double[]> e : truth.entrySet()) inherited(e.getKey(), e.getValue());
        return real.size() - 1;
    }

    private void inherited(ExactLearn.Edge e, double[] s) {
        if (e.parent == null) return;
        given++;
        boolean wrong = e.closed;
        for (double[] cut : e.cuts) wrong |= ExactLearn.at(cut, s) > ExactLearn.SURE;
        for (ExactLearn.Edge o = e; o != null; o = o.parent) wrong |= o.later.shut || refuses(o.later.claims, s);
        if (!wrong) return;
        broken++;
        System.out.println("BROKEN inherited line refuses a real state " + Arrays.toString(s) + (e.closed ? " closed" : ""));
    }

    private static boolean refuses(List<double[][]> claims, double[] s) {
        for (double[][] claim : claims) {
            boolean all = true;
            for (double[] row : claim) all &= ExactLearn.at(row, s) > ExactLearn.SURE;
            if (all) return true;
        }
        return false;
    }

    private void forget(List<Map<ExactLearn.Edge, ExactLearn.Spot>> taken) {
        Set<ExactLearn.Spot> goes = null;
        for (int t = taken.size() - 1; t >= 0; t--) {
            Set<ExactLearn.Spot> from = new LinkedHashSet<ExactLearn.Spot>();
            for (Map.Entry<ExactLearn.Edge, ExactLearn.Spot> e : taken.get(t).entrySet()) {
                if (goes == null || goes.contains(e.getKey().to)) from.add(e.getValue());
                else truth.remove(e.getKey());
            }
            goes = from;
        }
    }

    private static boolean real(ExactLearn.Move m, double[] s, FastPlayer b) {
        double off = 0.0;
        double size = 0.0;
        for (int i = 0; i < 8; i++) off = Math.max(off, (i % 2 == 0 ? 1.0 : -1.0) * (m.box[i] - s[i / 2]));
        for (int axis = 0; axis < 2; axis++) {
            double from = s[axis];
            double v = Math.abs(s[2 + axis]) < SLOW ? 0.0 : s[2 + axis];
            double to = axis == 0 ? b.posX : b.posZ;
            double after = axis == 0 ? b.motionX : b.motionZ;
            off = Math.max(off, ExactLearn.Move.outside(m.place, axis, from));
            if (!m.step.free(axis)) {
                off = Math.max(off, Math.abs(to - m.step.stop[axis]));
                size = Math.hypot(size, Math.max(0.0, Math.abs(to - from) - Math.signum(to - from) * v));
                continue;
            }
            off = Math.max(off, Math.max(ExactLearn.Move.outside(m.after, axis, to), ExactLearn.Move.outside(m.step.next, axis, to)));
            if (m.loose()) {
                off = Math.max(off, ExactLearn.Move.outside(m.speed, axis, after));
                continue;
            }
            if (m.step.crept && !m.loose()) {
                double wish = after / m.step.keep[axis];
                size = Math.hypot(size, wish - v);
                double go = to - from;
                off = Math.max(off, Math.max(Math.min(0.0, wish) - go, go - Math.max(0.0, wish)));
                off = Math.max(off, ExactLearn.Move.outside(m.step.past, axis, from + wish));
                continue;
            }
            off = Math.max(off, Math.abs(to - from) - m.step.clamp);
            if (Math.abs(to - from) < m.step.clamp - 1.0e-9) size = Math.hypot(size, to - from - v);
            off = Math.max(off, Math.abs(after - m.step.keep[axis] * (to - from)));
        }
        return (m.loose() ? off : Math.max(off, size - m.step.push)) <= 1.0e-6;
    }

    @Override
    public synchronized void way(ExactLearn.Edge[] path, int tick, double[] reason) {
        for (int k = tick; k >= 0 && truth(path[k]) != null; k--) judge(path[k], k, Collections.singletonList(reason), "way of " + (tick + 1));
    }

    @Override
    public synchronized void step(ExactLearn.Edge edge, int tick, List<double[]> reasons) {
        judge(edge, tick, reasons, "step");
    }

    private void judge(ExactLearn.Edge e, int t, List<double[]> reasons, String what) {
        double[] s = truth(e);
        if (s == null) return;
        judged++;
        double least = FAR;
        for (double[] r : reasons) least = Math.min(least, ExactLearn.at(Arrays.copyOfRange(r, 5 * t, 5 * t + 5), s));
        if (least <= 0.0) return;
        broken++;
        System.out.println("BROKEN " + what + " at tick " + t + " refuses a real state by " + least + ", reasons " + reasons.size());
    }

    @Override
    public synchronized void closed(ExactLearn.Edge edge) {
        double[] s = truth(edge);
        if (s == null) return;
        broken++;
        System.out.println("BROKEN closed a step the real way takes at tick " + edgeTick(s));
    }

    private int edgeTick(double[] s) {
        int tick = -1;
        for (ExactLearn.Spot p : learn.spots.values()) if (p != null && p.edges != null) for (ExactLearn.Edge e : p.edges) if (truth(e) == s) tick = p.tick;
        return tick;
    }

    void dump(int from, int to) {
        List<ExactLearn.Spot> all = new ArrayList<ExactLearn.Spot>();
        for (ExactLearn.Spot p : learn.spots.values()) if (p != null && p.tick >= from && p.tick <= to) all.add(p);
        all.sort((a, b) -> Integer.compare(a.tick, b.tick));
        for (ExactLearn.Spot p : all) {
            System.out.println(String.format(Locale.ROOT, "SPOT %d y %.5f vy %+.4f %s gait %d tiles %d visits %d", p.tick, p.y, p.vy, p.ground ? "g" : "a", p.gait, p.tiles.size(), p.visits));
            if (p.edges != null) for (ExactLearn.Edge e : p.edges) {
                ExactLearn.Bunch b = e.all;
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

    private static double[] state(FastPlayer p) {
        return new double[] {p.posX, p.posY, p.posZ, p.motionX, p.motionY, p.motionZ};
    }

    static int run(final ExactCase c, final List<FastPlayer> real, double searchSeconds, final double learnSeconds) throws Exception {
        ExactRun run = new ExactRun(c);
        run.say = System.out::println;
        final int[] out = {ExactLearn.DEAD};
        final ExactLearn[] last = new ExactLearn[1];
        int passes = Integer.getInteger("pkc.learn.passes", 0);
        if (passes > 0) run.passes = run.passes.subList(0, passes);
        run.decide = (trail, open, nanos) -> {
            ExactLearn learn = new ExactLearn(c, trail, open);
            if (!"false".equals(System.getProperty("pkc.learn.handed"))) learn.older = last[0];
            last[0] = learn;
            ExactLearnRun judge = new ExactLearnRun(learn);
            learn.judge = judge;
            if (Boolean.getBoolean("pkc.learn.say")) learn.say = System.out::println;
            if (real != null) System.out.println("LEARN real way of " + (real.size() - 1) + " ticks followed up to " + judge.follow(real));
            if (Boolean.getBoolean("pkc.learn.all")) learn.lander = way -> false;
            long begin = System.nanoTime();
            Thread[] others = new Thread[Integer.getInteger("pkc.learn.threads", 1) - 1];
            AtomicBoolean over = new AtomicBoolean();
            for (int i = 0; i < others.length; i++) {
                ExactLearn other = new ExactLearn(learn);
                other.judge = judge;
                other.lander = learn.lander;
                other.order = ExactLandDecide.shuffled(i + 1);
                other.stop = over::get;
                others[i] = new Thread(() -> other.run((long) (learnSeconds * 1e9)), "learn " + i);
                others[i].setDaemon(true);
                others[i].start();
            }
            out[0] = learn.run((long) (learnSeconds * 1e9));
            over.set(true);
            for (Thread o : others) o.join();
            judge.report(out[0], (System.nanoTime() - begin) / 1e9);
            if (judge.broken > 0) {
                int stops = new ExactLearnRun(learn).follow(real);
                System.out.println("LEARN after the walk the real way of " + (real.size() - 1) + " ticks is followed up to " + stops);
                if (stops + 1 < real.size()) {
                    System.out.println("REAL gait " + ProofNode.gait(real.get(stops)) + " " + Arrays.toString(state(real.get(stops))) + " then gait " + ProofNode.gait(real.get(stops + 1)) + " " + Arrays.toString(state(real.get(stops + 1))));
                    judge.dump(stops, stops);
                }
            }
            if (real != null) System.out.println("LEARN broken refusals " + judge.broken + " of " + judge.judged + " that met the real way, inherited steps on it " + judge.given);
            return learn.refused(out[0]) ? ExactRun.Decide.REFUSED : out[0] == ExactLearn.FREE ? ExactRun.Decide.FOUND : ExactRun.Decide.UNKNOWN;
        };
        ExactReport report = run.run((long) ((searchSeconds + learnSeconds) * 1e9));
        System.out.println(String.format(Locale.ROOT, "RESULT horizon %d refused %d open %s stopped %s unsupported %s left %s", c.horizon, report.refused, report.open != null, report.stopped, report.unsupported, report.leftRegion));
        return out[0];
    }

    private void report(int end, double seconds) {
        System.out.println(learn.state());
        System.out.println(String.format(Locale.ROOT, "LEARN %s horizon %d seconds %.2f", end == ExactLearn.FREE ? "WAY FOUND" : end == ExactLearn.DEAD ? "REFUSED" : "TIME OUT", learn.problem.horizon, seconds));
        if (learn.unsure) System.out.println("LEARN met a step the rules do not cover");
        if (learn.failed > 0) System.out.println("LEARN ways that did not land " + learn.failed + ", so this is no refusal");
        if (learn.found != null) describe();
        String dump = System.getProperty("pkc.learn.dump");
        if (dump != null) dump(Integer.parseInt(dump.split("-")[0]), Integer.parseInt(dump.split("-")[1]));
    }

    private void describe() {
        for (int t = 0; t < learn.found.ticks(); t++) {
            ProofNode n = learn.found.nodes.get(t);
            ExactLandStep s = learn.found.steps.get(t);
            System.out.println(String.format(Locale.ROOT, "%3d y %.4f vy %+.4f %s x %.4f z %.4f v %+.4f %+.4f push %+.4f %+.4f of %.4f stop %.3f %.3f%s rests %d %d", t, n.y, n.vy, n.ground ? "g" : "a",
                    learn.place(t, 0), learn.place(t, 1), learn.solver.value[ExactChainSolver.SPEED][2 * t], learn.solver.value[ExactChainSolver.SPEED][2 * t + 1],
                    learn.solver.thrust[2 * t], learn.solver.thrust[2 * t + 1], s.push, s.stop[0], s.stop[1], learn.part[t].speed != null ? " LOOSE" : s.crept ? " crept" : "", learn.rests[2 * t], learn.rests[2 * t + 1]));
        }
    }

    public static void main(String[] args) throws Exception {
        int target = Integer.parseInt(args[0]);
        RouteBenchSuite.Problem p = ProofMain.load();
        ExactCase c = ProofMain.problem(p, target);
        List<FastPlayer> real = !Boolean.getBoolean("pkc.learn.real") ? null : System.getProperty("pkc.proof.route") != null ? ProofMain.route(p, System.getProperty("pkc.proof.route")) : ProofMain.path(p, p.target);
        String from = System.getProperty("pkc.learn.from");
        if (from != null) {
            int step = Integer.parseInt(from);
            for (int k = step; k + 5 < real.size(); k += step) {
                FastWorld[] later = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(k, p.timeline.length - 1), p.timeline.length);
                FastPlayer start = real.get(k).copy();
                ExactCase rest = new ExactCase(later, p.world, start, c.goal, real.size() - 1 - k, true);
                System.out.println("LEARN from tick " + k);
                run(rest, real.subList(k, real.size()), Double.parseDouble(System.getProperty("pkc.proof.seconds", "60")), Double.parseDouble(System.getProperty("pkc.learn.seconds", "30")));
            }
            return;
        }
        run(c, real, Double.parseDouble(System.getProperty("pkc.proof.seconds", "60")), Double.parseDouble(System.getProperty("pkc.learn.seconds", "30")));
    }
}

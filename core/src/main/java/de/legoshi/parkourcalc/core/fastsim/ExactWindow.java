package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ExactWindow {

    static final int PASSES = 3;
    private static final boolean JOINS = !"false".equals(System.getProperty("pkc.rail.joins"));
    private static final double LED = Double.parseDouble(System.getProperty("pkc.rail.led", "0.4"));
    private static final int TALL_FROM = Integer.getInteger("pkc.rail.tallFrom", 1);
    private static final double TALL = Double.parseDouble(System.getProperty("pkc.rail.tall", "1.3"));
    private static final double BEHIND = Double.parseDouble(System.getProperty("pkc.rail.behind", "0.5"));
    private static final boolean FRONT = !"false".equals(System.getProperty("pkc.rail.front"));
    private static final int AGAIN = Integer.getInteger("pkc.rail.again", 2);
    private static final int TURN = Integer.getInteger("pkc.rail.turn", 1);
    private static final boolean HOPS = !"false".equals(System.getProperty("pkc.rail.hops"));
    private static final double CLIMB = 0.05;
    private static final double EVEN = 1.0e-6;
    private static final double REST = Double.parseDouble(System.getProperty("pkc.rail.rest", "0.15"));
    private static final boolean CLIP = !"false".equals(System.getProperty("pkc.rail.clip"));
    private static final boolean DIRECT = !"false".equals(System.getProperty("pkc.rail.direct"));
    private static final boolean LAZY_TUBE = !"false".equals(System.getProperty("pkc.rail.lazyTube"));
    private static final boolean LAZY = !"false".equals(System.getProperty("pkc.rail.lazy"));
    static final int ROUNDS = 3;
    private static final boolean UPRIGHT = !"false".equals(System.getProperty("pkc.rail.upright"));
    private static final boolean SEEKS = !"false".equals(System.getProperty("pkc.rail.seeks"));
    private static final int TAIL = Integer.getInteger("pkc.rail.tail", 20);
    private static final int LANDING = 12;
    private static final int AFTER = 12;
    private static final int WORTH = 25;
    private static final double BESIDE = 1.5;
    private static final double JOINT = Double.parseDouble(System.getProperty("pkc.rail.joint", "0.3"));
    private static final int WIDE = Integer.getInteger("pkc.rail.wide", 36);
    private static final int EARLY = 2;
    private static final boolean FIRST = !"false".equals(System.getProperty("pkc.rail.close"));
    static final String CLOSE = "cut close by";
    private static final double TUBE = 0.8;
    private static final double[] TUBES = tubes(System.getProperty("pkc.rail.tubes", "0.05,0.2,0.8").split(","));
    private static final double BESIDE_IT = 2.0;
    private static final double FREELY = 6.0;

    private FastWorld[] timeline;
    private FastWorld world;
    private List<FastPlayer> path;
    final ProofSearch.Goal goal;
    final BooleanSupplier stop;
    String decides = ExactDuel.WALK;
    int round;
    boolean tube;
    boolean near = true;
    double thin;
    int walkers = 1;
    long anew = Long.getLong("pkc.rail.anewMs", 2_500L) * 1_000_000L;
    ProofSearch.Watch watch;
    Consumer<String> say;
    List<ExactLand.Move> moves = Collections.emptyList();
    String said = "cut";
    int reach;
    boolean tight;
    private int turn;
    private ExactCase known;
    private Rest rest;
    int[] keys;
    float[] yaws;

    interface Rest {

        List<FastPlayer> follow(int joint);

        FastWorld[] timeline();

        int[] keys();

        float[] yaws();

        boolean moved();

        boolean passed(int less);
    }

    ExactWindow(FastWorld[] timeline, FastWorld world, List<FastPlayer> path, ProofSearch.Goal goal, BooleanSupplier stop) {
        this.timeline = timeline;
        this.world = world;
        this.path = path;
        this.goal = goal;
        this.stop = stop;
    }

    void renew(Rest rest) {
        this.rest = rest;
    }

    private static double[] tubes(String[] texts) {
        double[] out = new double[texts.length];
        for (int i = 0; i < out.length; i++) out[i] = Double.parseDouble(texts[i]);
        return out;
    }

    static boolean tube(int wide) {
        return wide >= WIDE;
    }

    private boolean lazy() {
        return LAZY && (thin > 0.0 || tube && LAZY_TUBE);
    }

    private boolean close() {
        return FIRST && round == 0 && !tube && thin == 0.0;
    }

    static long nanos(long most, int round) {
        return most >> (ROUNDS - 1 - round);
    }

    static long nanos(long most, int round, boolean climbs) {
        return nanos(most, climbs ? Math.min(ROUNDS - 1, round + 1) : round);
    }

    static int end(List<FastPlayer> path, int at, int wide) {
        int last = path.size() - 1;
        int end = Math.min(last, at + wide);
        for (int t = end; t <= Math.min(last, end + LANDING); t++) if (t == last || path.get(t).onGround) return t;
        return end;
    }

    static boolean climbs(List<FastPlayer> path, int at, int to) {
        for (int t = Math.max(2, at); t <= Math.min(to, path.size() - 1); t++) {
            double rise = path.get(t).posY - path.get(t - 1).posY;
            if (rise > CLIMB && !path.get(t).onGround && Math.abs(rise - path.get(t - 1).posY + path.get(t - 2).posY) < EVEN) return true;
        }
        return false;
    }

    void ask(int from, int to, int less, long nanos) throws Exception {
        ExactSpan span = new ExactSpan(nanos, walkers == 1);
        int joint = near && thin == 0.0 ? joint(to, less) : 0;
        known = null;
        reach = joint > 0 ? joint : path.size() - 1;
        if (rest != null) rest.follow(joint);
        List<FastPlayer> won = null;
        List<ExactLand.Move> part = Collections.emptyList();
        if (joint > 0) {
            FastPlayer q = path.get(joint);
            ProofSearch.Goal there = new ProofSearch.Goal(q.posX - JOINT, q.posX + JOINT, q.posZ - JOINT, q.posZ + JOINT, q.posY, ExactCase.GOAL_TOLERANCE);
            int answer = ask(path.subList(0, joint + 1), there, from, to, less, null, nanos, stop);
            if (answer == ExactRun.Decide.FOUND && moves.size() == joint - less) won = states(moves);
            part = moves;
            moves = Collections.emptyList();
            if (won == null) {
                said = said(answer, !span.over() && !stop.getAsBoolean(), "cut");
                return;
            }
            span = new ExactSpan(nanos, walkers == 1);
        }
        BooleanSupplier over = () -> stop.getAsBoolean() || rest != null && rest.moved();
        FastPlayer wonFrom = path.get(0);
        FastPlayer fullFrom = null;
        List<FastPlayer> full = null;
        List<ExactLand.Move> whole = Collections.emptyList();
        ExactSpan patience = new ExactSpan(AGAIN * nanos, walkers == 1);
        while (true) {
            if (rest != null && !follow(joint)) return;
            boolean ready = full != null && full.size() == path.size() - less;
            boolean behind = won != null || ready;
            int answer = ExactRun.Decide.UNKNOWN;
            if (behind) {
                boolean joined = ready && fullFrom != path.get(0) ? joinsFront(full, whole, less) : won != null && wonFrom == path.get(0) && joins(won, part, less);
                answer = joined ? ExactRun.Decide.FOUND : ask(path, goal, from, to, less, ready ? full : along(won, less), (long) (BEHIND * nanos), over);
            }
            if (answer != ExactRun.Decide.FOUND && !(behind && over.getAsBoolean())) {
                turn = behind ? TURN : 0;
                answer = ask(path, goal, from, to, less, null, behind ? Math.max(nanos / 2, span.left()) : span.left(), behind ? over : stop);
                turn = 0;
            }
            if (answer == ExactRun.Decide.FOUND) {
                said = "found";
                if (rest == null || !rest.passed(less)) return;
                fullFrom = path.get(0);
                full = states(moves);
                whole = moves;
                moves = Collections.emptyList();
                span = new ExactSpan(nanos, walkers == 1);
                patience = new ExactSpan(AGAIN * nanos, walkers == 1);
                continue;
            }
            said = said(answer, !span.over() && !over.getAsBoolean(), behind ? "cut behind it" : "cut");
            if (rest == null || !behind || stop.getAsBoolean() || !rest.moved() || patience.over()) return;
            span = new ExactSpan(nanos, walkers == 1);
        }
    }

    private boolean joinsFront(List<FastPlayer> full, List<ExactLand.Move> whole, int less) {
        if (!JOINS || keys == null || path.size() < 3) return false;
        int[] ownKeys = new int[whole.size()];
        float[] ownYaws = new float[ownKeys.length];
        for (int i = 0; i < ownKeys.length; i++) {
            ownKeys[i] = whole.get(i).keys;
            ownYaws[i] = whole.get(i).yaw;
        }
        ExactLand.Move first = new ExactLand.Move(null, null, keys[0], yaws[0]);
        return join(full, ownKeys, ownYaws, path.get(1), 1, 1, Collections.singletonList(first), less);
    }

    private boolean join(List<FastPlayer> onto, int[] ontoKeys, float[] ontoYaws, FastPlayer at, int tick, int place, List<ExactLand.Move> before, int less) {
        FastWorld[] later = timeline;
        FastWorld only = world;
        RowsJoin.Result back = RowsJoin.join(t -> later == null ? only : later[Math.min(t, later.length - 1)], onto.toArray(new FastPlayer[0]), ontoKeys, ontoYaws, at.copy(), tick, place, path.size() - 1);
        if (say != null) say.accept("JOIN " + (back.keys != null) + " " + back.note);
        if (back.keys == null || tick + back.keys.length > path.size() - 1 - less) return false;
        moves = new ArrayList<ExactLand.Move>(before);
        for (int i = 0; i < back.keys.length; i++) moves.add(new ExactLand.Move(null, null, back.keys[i], back.yaws[i]));
        return true;
    }

    private boolean joins(List<FastPlayer> won, List<ExactLand.Move> part, int less) {
        int at = won.size() - 1;
        if (!JOINS || keys == null || at + less >= path.size() - 1) return false;
        return join(path, keys, yaws, won.get(at), at, at + less, part, less);
    }

    private boolean follow(int joint) {
        List<FastPlayer> now = rest.follow(joint);
        if (now == null) {
            said = "cut";
            return false;
        }
        if (now.get(0) != path.get(0)) known = null;
        path = now;
        timeline = rest.timeline();
        keys = rest.keys();
        yaws = rest.yaws();
        if (timeline != null) world = timeline[0];
        return true;
    }

    private String said(int answer, boolean inTime, String cut) {
        if (answer != ExactRun.Decide.REFUSED && !inTime) return cut;
        if (close() || tube && round + 1 < ROUNDS) return CLOSE;
        return answer == ExactRun.Decide.REFUSED ? "no" : "no way";
    }

    private int joint(int to, int less) {
        int last = path.size() - 1;
        for (int t = to + AFTER; t < last - WORTH; t++) {
            if (path.get(t).onGround && !path.get(t - 1).onGround && !sooner(t, less)) return t;
        }
        return 0;
    }

    private boolean sooner(int t, int less) {
        FastPlayer q = path.get(t);
        for (int i = Math.max(0, t - 4 * AFTER); i < t; i++) {
            FastPlayer p = path.get(i);
            if (p.onGround && Math.abs(p.posY - q.posY) <= ExactCase.GOAL_TOLERANCE && Math.abs(p.posX - q.posX) <= 2.0 * BESIDE && Math.abs(p.posZ - q.posZ) <= 2.0 * BESIDE) return true;
        }
        return false;
    }

    private List<FastPlayer> states(List<ExactLand.Move> found) {
        List<FastPlayer> out = new ArrayList<FastPlayer>();
        FastPlayer q = path.get(0).copy();
        Movement189 model = new Movement189(world);
        out.add(q.copy());
        for (ExactLand.Move m : found) {
            if (timeline != null) model.world(timeline[Math.min(out.size() - 1, timeline.length - 1)]);
            q.yaw = m.yaw;
            model.tick(q, m.keys);
            out.add(q.copy());
        }
        return out;
    }

    private List<FastPlayer> along(List<FastPlayer> won, int less) {
        List<FastPlayer> out = new ArrayList<FastPlayer>(won);
        out.addAll(path.subList(out.size() + less, path.size()));
        return out;
    }

    private int ask(List<FastPlayer> way, ProofSearch.Goal target, int from, int to, int less, List<FastPlayer> guide, long nanos, BooleanSupplier halt) throws Exception {
        ExactSpan span = new ExactSpan(nanos, walkers == 1);
        AtomicBoolean held = new AtomicBoolean();
        BooleanSupplier over = new ExactLane.Halt(() -> halt.getAsBoolean() || span.over() || held.get());
        ExactRail rail = new ExactRail(timeline, world, way, from, to, less, over, tube || thin > 0.0 || close() ? BESIDE_IT : FREELY, known);
        known = rail.window;
        rail.guide = guide;
        long built = System.nanoTime();
        ExactCase problem = rail.whole(timeline, world, target);
        if (say != null) say.accept(String.format(Locale.ROOT, "WINDOW %d to %d ticks %d map %.2f of %.2f whole %.2f", from, to, rail.window.horizon, rail.window.mapSeconds, rail.window.seconds, (System.nanoTime() - built) / 1.0e9));
        ExactDuel end = new ExactDuel(problem, over, span.most(), decides);
        if (end.walk != null) end.walk.before = walk -> {
            walk.seeks = SEEKS;
            walk.upright = UPRIGHT;
            walk.tail = thin > 0.0 ? TAIL : 0;
            walk.loose = walk.tail;
            if (!lazy()) rail.lead(walk, (round + turn) % ExactRail.KINDS, over);
        };
        if (end.walk != null && lazy()) {
            end.walk.orders = lap -> rail.along((round + lap) % ExactRail.KINDS, lap / ExactRail.KINDS);
            end.walk.threads = walkers;
            end.walk.anew = anew;
        }
        if (end.walk != null) end.walk.say = say;
        if (end.walk != null && FRONT) {
            end.walk.front = from;
            end.walk.tight = held;
        }
        if (end.walk != null) end.walk.hard = new ExactLane.Halt(() -> halt.getAsBoolean() || span.over(ExactLandDecide.GRACE));
        ExactRun run = new ExactRun(problem);
        run.threads = 1;
        run.stopped = over;
        run.watch = watch;
        run.say = say;
        run.decide = end;
        boolean led = guide != null && LED > 0.0;
        double beside = led ? LED : thin > 0.0 ? thin : tube ? TUBES[Math.min(round, TUBES.length - 1)] : TUBE;
        boolean close = led || tube || thin > 0.0 || close();
        double tall = !led && thin == 0.0 && (tube ? round >= TALL_FROM || climbs(way, from, to) : HOPS) ? Math.max(beside, TALL) : beside;
        if (close) run.ahead.add(new ExactLandNear(Collections.singletonList(led ? guide : way), problem.horizon, led ? 0 : EARLY, beside, tall));
        run.ahead.add(rail);
        if (CLIP) run.cuts = rail.clip(close ? beside : BESIDE, Math.min(REST, close ? beside : BESIDE), close ? EARLY : -1);
        List<ExactRun.Pass> passes = new ArrayList<ExactRun.Pass>();
        for (ExactRun.Pass pass : run.passes) if (!pass.paired && (!DIRECT || pass.box || !pass.rough()) && (round + 1 == ROUNDS || pass.sets == 1 && passes.size() < (DIRECT ? PASSES - 1 : PASSES))) passes.add(pass);
        run.passes = guide == null ? passes : Arrays.asList(passes.get(0), passes.get(passes.size() - 1));
        ExactReport report = run.run(span.most());
        moves = end.found();
        tight = moves.isEmpty() && held.get();
        if (!moves.isEmpty()) return ExactRun.Decide.FOUND;
        return report.refused >= problem.horizon ? ExactRun.Decide.REFUSED : ExactRun.Decide.UNKNOWN;
    }
}

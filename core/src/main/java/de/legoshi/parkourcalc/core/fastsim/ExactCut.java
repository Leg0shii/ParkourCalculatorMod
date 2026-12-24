package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class ExactCut {

    public static final String FOUND = "found";
    public static final String NO = "no";
    public static final String CUT = "cut";
    public static final String OPEN = "open";
    public static final String FULL = "full";

    private static final double AHEAD = 0.15;
    private static final double BEHIND = 0.003;
    private static final double MOVES = 0.02;
    private static final int EARLY = 2;
    private static final long ANEW = 2_500_000_000L;
    private static final int TAIL = 20;
    private static final double LUCK = 0.05;
    private static final long SET_BYTES = 3_000L;

    public final int less;
    public final double wide;
    public final double tall;
    public long bytes = 200_000_000L;
    public Consumer<String> say;
    public String said = CUT;
    public double seconds;
    public int[] keys;
    public float[] yaws;
    public FastPlayer[] states;

    private final FastWorld[] timeline;
    private final FastWorld world;
    private final List<FastPlayer> path;
    private final BooleanSupplier stop;
    private volatile boolean full;

    public ExactCut(FastWorld[] timeline, FastWorld world, List<FastPlayer> path, int less, double wide, double tall, BooleanSupplier stop) {
        this.timeline = timeline;
        this.world = world;
        this.path = path;
        this.less = less;
        this.wide = wide;
        this.tall = tall;
        this.stop = stop;
    }

    public static double[] landing(FastPlayer before, FastPlayer end) {
        double[] x = side(end.posX, end.posX - before.posX);
        double[] z = side(end.posZ, end.posZ - before.posZ);
        return new double[] {x[0], x[1], z[0], z[1], end.posY};
    }

    private static double[] side(double at, double moved) {
        return new double[] {at - (moved > MOVES ? BEHIND : AHEAD), at + (moved < -MOVES ? BEHIND : AHEAD)};
    }

    public boolean ask(double[] box, long nanos) throws Exception {
        long since = System.nanoTime();
        ExactSpan span = new ExactSpan(nanos, true);
        BooleanSupplier over = new ExactLane.Halt(() -> stop.getAsBoolean() || span.over() || full);
        ProofSearch.Goal goal = new ProofSearch.Goal(box[0], box[1], box[2], box[3], box[4], ExactCase.GOAL_TOLERANCE);
        int horizon = path.size() - 1 - less;
        ExactCase problem = new ExactCase(timeline, world, path.get(0), goal, horizon, true, null, over, () -> 0, ExactRail.frame(path, goal, 2.0 + wide));
        ExactRail rail = new ExactRail(problem, path, less);
        ExactDuel end = new ExactDuel(problem, over, span.most(), ExactDuel.WALK);
        end.walk.anew = ANEW;
        end.walk.orders = lap -> turned(rail.along(lap % ExactRail.KINDS, 0), lap / ExactRail.KINDS);
        end.walk.before = walk -> {
            walk.seeks = true;
            walk.upright = true;
            walk.tail = TAIL;
            walk.loose = TAIL;
        };
        end.walk.say = say;
        ExactRun run = new ExactRun(problem);
        run.passes = Arrays.asList(new ExactRun.Pass(true, false, 1, 0.02, 3.0, 2.0), new ExactRun.Pass(false, false, 1, 0.02, 1.9, 2.0));
        run.threads = 1;
        run.stopped = over;
        run.decide = end;
        run.say = say;
        run.watch = this::layer;
        run.ahead.add(new Tube(horizon));
        run.ahead.add(rail);
        ExactReport report = run.run(span.most());
        List<ExactLand.Move> moves = end.found();
        seconds = (System.nanoTime() - since) / 1.0e9;
        said = !moves.isEmpty() ? FOUND : report.refused >= horizon ? NO : full ? FULL : over.getAsBoolean() ? CUT : OPEN;
        if (moves.isEmpty()) return false;
        keys = new int[moves.size()];
        yaws = new float[keys.length];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = moves.get(i).keys;
            yaws[i] = moves.get(i).yaw;
        }
        states = walked(timeline, world, path.get(0), keys, yaws);
        return true;
    }

    private final class Tube implements ExactLookAhead {

        private final double[][][] boxes;
        private final int horizon;

        private Tube(int horizon) {
            this.horizon = horizon;
            boxes = new double[horizon + 1][][];
            for (int t = 0; t <= horizon; t++) {
                List<double[]> here = new ArrayList<double[]>();
                for (int i = Math.max(0, t + Math.min(0, less) - EARLY); i <= Math.min(path.size() - 1, t + Math.max(0, less) + EARLY); i++) {
                    FastPlayer at = path.get(i);
                    here.add(new double[] {at.posX - wide, at.posX + wide, at.posZ - wide, at.posZ + wide, at.posY - tall, at.posY + tall});
                }
                boxes[t] = here.toArray(new double[0][]);
            }
        }

        @Override
        public boolean always() {
            return true;
        }

        @Override
        public boolean swims() {
            return true;
        }

        @Override
        public boolean dead(ProofNode node, int ticksLeft) {
            double x0 = -node.set.support(-1, 0, 0);
            double x1 = node.set.support(1, 0, 0);
            double z0 = -node.set.support(0, -1, 0);
            double z1 = node.set.support(0, 1, 0);
            for (double[] b : boxes[horizon - ticksLeft]) {
                if (x1 >= b[0] && x0 <= b[1] && z1 >= b[2] && z0 <= b[3] && node.high >= b[4] && node.low <= b[5]) return false;
            }
            return true;
        }
    }

    private long held;

    private void layer(int tick, Collection<ProofSearch.Entry> entries) {
        if (tick == 0) held = 0L;
        held += SET_BYTES * entries.size();
        if (held > bytes) full = true;
    }

    private static ExactLearn.Order turned(ExactLearn.Order along, int luck) {
        if (luck == 0) return along;
        ExactLearn.Order dice = ExactLandDecide.shuffled(luck);
        return (from, edge) -> along.cost(from, edge) + LUCK * luck * dice.cost(from, edge);
    }

    public static FastPlayer[] walked(FastWorld[] timeline, FastWorld world, FastPlayer start, int[] keys, float[] yaws) {
        FastPlayer q = start.copy();
        Movement189 model = new Movement189(world);
        List<FastPlayer> out = new ArrayList<FastPlayer>(keys.length + 1);
        out.add(q.copy());
        for (int t = 0; t < keys.length; t++) {
            if (timeline != null) model.world(timeline[Math.min(t, timeline.length - 1)]);
            q.yaw = yaws[t];
            model.tick(q, keys[t]);
            out.add(q.copy());
        }
        return out.toArray(new FastPlayer[0]);
    }
}

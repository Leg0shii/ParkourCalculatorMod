package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.Arrays;
import java.util.Locale;

public final class ThrustLong implements RouteSmoother {

    static final int WHOLE = Integer.getInteger("pkc.thrust.whole", 60);
    private static final int SIZE = Integer.getInteger("pkc.thrust.longSize", 44);
    private static final int STRIDE = Integer.getInteger("pkc.thrust.longStride", 24);
    private static final double CHAIN = Double.parseDouble(System.getProperty("pkc.thrust.chain", "0.95"));
    private static final double FIRST = Double.parseDouble(System.getProperty("pkc.thrust.longFirst", "0.5"));
    private static final long LEAST_NANOS = 100_000_000L;
    private static final double[] ROOMS = {1.0e-3, 1.0e-4, 1.5e-5};
    private static final double[] MOTIONS = {3.0e-4, 2.0e-5, 3.0e-6};
    private static final int[] MORE = {20, 45};
    private static final double SAME = 1.0e-7;
    private static final double GAIN = 0.02;
    private static final double TIRED = 0.6;
    private static final boolean NOTES = Boolean.getBoolean("pkc.thrust.notes");

    private Task task;
    private Better better;
    private int n;
    private int[] keys;
    private float[] yaws;
    private FastPlayer[] states;
    private double worth;
    private int[] tight;
    private boolean mended;
    private final double[] chances = ThrustCalm.chances();

    @Override
    public void smooth(Task task, Better better) {
        n = task.ticks();
        this.task = task;
        this.better = better;
        keys = task.keys();
        yaws = task.yaws();
        worth = task.worth(keys, yaws);
        first();
        states = play();
        tight = new int[n];
        int count = 1 + (n - SIZE + STRIDE - 1) / STRIDE;
        int[] visits = new int[count];
        long slice = Math.max(LEAST_NANOS, (long) (FIRST * (task.coreNanos - task.spentNanos()) / count));
        for (int k = 0; k < count && !task.over(); k++) {
            window(first(k), slice, k);
            visits[k]++;
        }
        for (int turn = 0; !task.over(); turn++) {
            double[] rough = rough();
            int best = 0;
            double most = -1.0;
            for (int k = 0; k < count; k++) {
                double sum = 0.0;
                for (int t = first(k); t < first(k) + SIZE; t++) {
                    sum += rough[t];
                }
                sum *= Math.pow(TIRED, visits[k]);
                if (sum > most) {
                    most = sum;
                    best = k;
                }
            }
            visits[best]++;
            int shift = turn % 3 * STRIDE / 3 - STRIDE / 3;
            window(Math.max(0, Math.min(n - SIZE, first(best) + shift)), slice, 1000 + turn);
        }
    }

    private void first() {
        if (CHAIN <= 0.0) {
            return;
        }
        long end = (long) (CHAIN * task.coreNanos);
        RouteChainCalm.Config config = new RouteChainCalm.Config();
        config.threads = 1;
        config.nanos = end - task.spentNanos();
        config.cancelled = () -> task.over() || task.spentNanos() >= end;
        PlanCalm.Result out = new RouteChainCalm(task.world, task.worlds, task.origin(), region(task, play()[n]), config).calm(keys, yaws);
        double now = out.found && task.lands(out.keys, out.yaws) ? task.worth(out.keys, out.yaws) : Double.MAX_VALUE;
        if (NOTES) {
            System.out.println(String.format(Locale.ROOT, "THRUST chain from %.1f to %.1f at %.2fs", worth, now < Double.MAX_VALUE ? now : -1.0, task.spentNanos() / 1.0e9));
        }
        if (now < worth) {
            worth = now;
            keys = out.keys;
            yaws = out.yaws;
            better.take(keys.clone(), yaws.clone());
        }
    }

    static RouteGoal region(Task task, FastPlayer end) {
        double[] r = task.rect;
        return new RouteGoal() {
            @Override
            public boolean reached(RouteProbe p) {
                return p.onGround == end.onGround && Math.abs(p.position.y - end.posY) < SAME && p.position.x >= r[0] && p.position.x <= r[1] && p.position.z >= r[2] && p.position.z <= r[3];
            }

            @Override
            public AABB region() {
                return new AABB(new Vec3dCore(r[0], end.posY, r[2]), new Vec3dCore(r[1], end.posY, r[3]));
            }
        };
    }

    private int first(int k) {
        return Math.min(n - SIZE, k * STRIDE);
    }

    private double[] rough() {
        double[] out = new double[n];
        double last = 0.0;
        double before = states[0].yaw;
        for (int t = 0; t < n; t++) {
            double turn = PlanCalm.wrap(yaws[t] - before);
            before = yaws[t];
            double change = Math.abs(turn - last);
            last = turn;
            out[t] = 0.01 + RouteStyle.CHANGE * change + RouteStyle.JERK * change * change + RouteStyle.SQUARE * turn * turn
                    + (t > 0 ? RouteStyle.switches(keys[t - 1], keys[t]) : 0.0);
        }
        return out;
    }

    private void window(int from, long nanos, int seed) {
        RunGroup.check();
        int to = from + SIZE;
        boolean last = to == n;
        FastPlayer start = startOf(from);
        double[][] rooms = last ? null : rooms(states[to]);
        double[] rect = last ? task.rect : Arrays.copyOf(rooms[tight[from]], 4);
        WaveSearch.Goal goal = last ? task.goal : goal(states[to]);
        double[] motion = last ? null : Arrays.copyOfRange(rooms[tight[from]], 4, 8);
        FastWorld world = task.worldAt(from);
        FastWorld[] worlds = later(from);
        boolean via = task.via != null && task.viaTick > from && task.viaTick <= to;
        Task part = new Task(world, worlds, start, goal, rect, via ? task.viaTick - from : 0, via ? task.via : null,
                Arrays.copyOfRange(keys, from, to), Arrays.copyOfRange(yaws, from, to), 1, nanos, () -> mended || task.over());
        ThrustCalm calm = new ThrustCalm();
        calm.random.setSeed(seed);
        calm.chances = chances;
        calm.motion = motion;
        calm.rooms = rooms;
        calm.level = tight[from];
        calm.after = last ? Double.NaN : yaws[to];
        double base = worth;
        mended = false;
        double own = part.worth(part.keys(), part.yaws());
        int[] allKeys = keys.clone();
        float[] allYaws = yaws.clone();
        calm.order = "m100";
        calm.judge = (k, y) -> {
            System.arraycopy(k, 0, allKeys, from, k.length);
            System.arraycopy(y, 0, allYaws, from, y.length);
            if (task.lands(allKeys, allYaws)) {
                return own + task.worth(allKeys, allYaws) - base;
            }
            if (calm.level == 0) {
                mend(allKeys, allYaws, from, to);
            }
            return Double.MAX_VALUE;
        };
        calm.smooth(part, (k, y) -> {
            int[] nowKeys = keys.clone();
            float[] nowYaws = yaws.clone();
            System.arraycopy(k, 0, nowKeys, from, k.length);
            System.arraycopy(y, 0, nowYaws, from, y.length);
            double now = task.worth(nowKeys, nowYaws);
            if (now < worth - GAIN) {
                worth = now;
                keys = nowKeys;
                yaws = nowYaws;
                better.take(keys.clone(), yaws.clone());
            }
        });
        task.spentNanos();
        if (worth < base) {
            states = play();
        }
        if (NOTES) {
            System.out.println(String.format(Locale.ROOT, "THRUST window %d-%d level %d own %.1f whole %.1f to %.1f at %.2fs", from, to, calm.level, own, base, worth, task.spentNanos() / 1.0e9));
        }
        tight[from] = calm.level;
    }

    private FastPlayer startOf(int from) {
        FastPlayer start = states[from].copy();
        if (from > 0) {
            start.yaw = yaws[from - 1];
            start.turnRate = (float) PlanCalm.wrap(yaws[from - 1] - (from > 1 ? yaws[from - 2] : states[0].yaw));
        }
        return start;
    }

    private static double[][] rooms(FastPlayer end) {
        double[][] out = new double[ROOMS.length][];
        for (int k = 0; k < out.length; k++) {
            double r = ROOMS[k];
            double m = MOTIONS[k];
            out[k] = new double[]{end.posX - r, end.posX + r, end.posZ - r, end.posZ + r, end.motionX - m, end.motionX + m, end.motionZ - m, end.motionZ + m};
        }
        return out;
    }

    private static WaveSearch.Goal goal(FastPlayer end) {
        double room = ROOMS[0] + SAME;
        double still = 2.0 * MOTIONS[0];
        return p -> p.onGround == end.onGround && p.sprinting == end.sprinting && Math.abs(p.posY - end.posY) < SAME && Math.abs(p.posX - end.posX) <= room && Math.abs(p.posZ - end.posZ) <= room
                && Math.abs(p.motionX - end.motionX) <= still && Math.abs(p.motionZ - end.motionZ) <= still;
    }

    private void mend(int[] draftKeys, float[] draftYaws, int from, int to) {
        for (int more : MORE) {
            int until = Math.min(n, to + more);
            boolean last = until == n;
            if (mended || task.over()) {
                return;
            }
            PlanCalm.Config config = new PlanCalm.Config();
            config.nanos = 200_000_000L;
            config.cancelled = task::over;
            config.after = last ? Double.NaN : yaws[until];
            boolean via = task.via != null && task.viaTick > from && task.viaTick <= until;
            config.viaTick = via ? task.viaTick - from : 0;
            config.via = via ? task.via : null;
            config.draftKeys = Arrays.copyOfRange(draftKeys, from, until);
            config.draftYaws = Arrays.copyOfRange(draftYaws, from, until);
            double[][] rooms = last ? null : rooms(states[until]);
            for (int level = 0; level < (last ? 1 : ROOMS.length) && !task.over(); level++) {
                config.motion = last ? null : Arrays.copyOfRange(rooms[level], 4, 8);
                PlanCalm.Result out = PlanCalm.solve(task.worldAt(from), later(from), startOf(from), Arrays.copyOfRange(keys, from, until), Arrays.copyOfRange(yaws, from, until),
                        last ? task.goal : goal(states[until]), last ? task.rect : Arrays.copyOf(rooms[level], 4), config);
                boolean took = false;
                if (out.found) {
                    int[] nowKeys = keys.clone();
                    float[] nowYaws = yaws.clone();
                    System.arraycopy(out.keys, 0, nowKeys, from, out.keys.length);
                    System.arraycopy(out.yaws, 0, nowYaws, from, out.yaws.length);
                    double now = task.lands(nowKeys, nowYaws) ? task.worth(nowKeys, nowYaws) : Double.MAX_VALUE;
                    took = now < worth - GAIN;
                    if (NOTES) {
                        System.out.println(String.format(Locale.ROOT, "THRUST mend %d-%d-%d level %d now %.1f of %.1f %s", from, to, until, level, now < 1.0e9 ? now : -1.0, worth, out.note));
                    }
                    if (took) {
                        mended = true;
                        worth = now;
                        keys = nowKeys;
                        yaws = nowYaws;
                        better.take(keys.clone(), yaws.clone());
                        return;
                    }
                    if (now < Double.MAX_VALUE) {
                        return;
                    }
                } else {
                    if (NOTES) {
                        System.out.println(String.format(Locale.ROOT, "THRUST mend %d-%d-%d level %d none %s", from, to, until, level, out.note));
                    }
                    break;
                }
            }
            if (last) {
                return;
            }
        }
    }

    private FastWorld[] later(int from) {
        return task.worlds == null || task.worlds.length == 0 ? null : Arrays.copyOfRange(task.worlds, Math.min(from, task.worlds.length - 1), task.worlds.length);
    }

    private FastPlayer[] play() {
        FastPlayer p = task.origin();
        Movement189 movement = Movement189.on(task.worldAt(0));
        FastPlayer[] out = new FastPlayer[n + 1];
        out[0] = p.copy();
        for (int t = 0; t < n; t++) {
            p.yaw = yaws[t];
            movement.world(task.worldAt(t));
            movement.tick(p, keys[t]);
            out[t + 1] = p.copy();
        }
        return out;
    }
}

package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.ModelReplay;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.StandPatch;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Random;
import java.util.function.BooleanSupplier;

public final class LandRepair {

    private static final double UNSEEN = 1000.0;
    private static final double LEVEL = 1.0e-6;
    private static final double GAIN = 1.0e-9;
    private static final float[] STEPS = {16f, 8f, 4f, 2f, 1f, 0.5f, 0.25f, 0.1f};
    private static final float STRAFE_TURN = 45f;
    private static final int STRAFE_KEYS = FastMovement.A | FastMovement.D | FastMovement.S;
    private static final double SHAKE_REACH = 0.1;
    private static final double SHAKE_SIGMA = 2.0;
    private static final double SHAKE_FLOOR = 1.0e-3;
    private static final int SHAKE_STALL = 40;
    private static final int SHAKE_RESTARTS = 6;
    private static final int RETIME_JUMPS = 2;
    private static final ThreadLocal<Boolean> RETIME = new ThreadLocal<Boolean>();

    public static final class Config {
        public double x0;
        public double x1;
        public double z0;
        public double z1;
        public double height;
        public StandPatch stand;
        public int hold = 12;
        public int passes = 40;
        public long budgetNanos = 2_000_000_000L;
        public long maxReplays = Long.MAX_VALUE;
        public BooleanSupplier cancelled;
    }

    public static final class Result {
        public boolean landed;
        public int ticks = -1;
        public int[] keys = new int[0];
        public float[] yaws = new float[0];
        public double missAfter;
        public long replays;
        public long ticksRun;
        public int passes;
    }

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final GoalReach goal;
    private final Config config;
    private final Movement189 movement;
    private final FastPlayer scratch = new FastPlayer();
    private final int count;
    private final int[] keys;
    private float[] yaws;
    private final FastPlayer[] before;
    private final double[] seen;
    private int landedAt = -1;
    private long replays;
    private long ticksRun;

    private LandRepair(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws, GoalReach goal,
                       Config config) {
        this.world = world;
        this.worlds = worlds;
        this.goal = goal;
        this.config = config;
        this.movement = Movement189.on(world);
        this.count = keys.length;
        this.keys = keys.clone();
        this.yaws = yaws.clone();
        this.before = new FastPlayer[count + 1];
        this.seen = new double[count + 1];
        before[0] = start.copy();
        seen[0] = Double.POSITIVE_INFINITY;
    }

    public static Result repair(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws,
                                GoalReach goal, Config config) {
        Result result = new Result();
        if (keys.length == 0) {
            result.missAfter = Double.POSITIVE_INFINITY;
            return result;
        }
        LandRepair repair = new LandRepair(world, worlds, start, keys, yaws, goal, config);
        if (RETIME.get() != null) {
            repair.retimed(result, start);
            return result;
        }
        repair.run(result);
        return result;
    }

    private void retimed(Result result, FastPlayer start) {
        long end = System.nanoTime() + config.budgetNanos;
        double miss = settle(0);
        result.missAfter = miss;
        result.keys = keys.clone();
        result.yaws = yaws.clone();
        long replaysAll = 0L;
        long ticksAll = ticksRun;
        int jumps = 0;
        for (int i = count - 1; i >= 1 && jumps < RETIME_JUMPS && !stopped(end); i--) {
            if ((keys[i] & FastMovement.JUMP) == 0 || before[i] == null || !before[i].onGround) {
                continue;
            }
            jumps++;
            for (int kind = 0; kind < 2 && !stopped(end); kind++) {
                int[] k;
                float[] y;
                if (kind == 0) {
                    k = new int[count + 1];
                    y = new float[count + 1];
                    System.arraycopy(keys, 0, k, 0, i);
                    System.arraycopy(yaws, 0, y, 0, i);
                    k[i] = keys[i] & ~FastMovement.JUMP;
                    y[i] = yaws[i];
                    System.arraycopy(keys, i, k, i + 1, count - i);
                    System.arraycopy(yaws, i, y, i + 1, count - i);
                } else {
                    if (count < 3 || (keys[i - 1] & FastMovement.JUMP) != 0 || before[i - 1] == null || !before[i - 1].onGround) {
                        continue;
                    }
                    k = new int[count - 1];
                    y = new float[count - 1];
                    System.arraycopy(keys, 0, k, 0, i - 1);
                    System.arraycopy(yaws, 0, y, 0, i - 1);
                    System.arraycopy(keys, i, k, i - 1, count - i);
                    System.arraycopy(yaws, i, y, i - 1, count - i);
                }
                Config c = new Config();
                c.x0 = config.x0;
                c.x1 = config.x1;
                c.z0 = config.z0;
                c.z1 = config.z1;
                c.height = config.height;
                c.stand = config.stand;
                c.hold = config.hold;
                c.passes = config.passes;
                c.maxReplays = config.maxReplays;
                c.cancelled = config.cancelled;
                c.budgetNanos = Math.max(1L, end - System.nanoTime());
                Result r = new Result();
                new LandRepair(world, worlds, start, k, y, goal, c).run(r);
                replaysAll += r.replays;
                ticksAll += r.ticksRun;
                if (r.landed) {
                    result.landed = true;
                    result.ticks = r.ticks;
                    result.keys = r.keys;
                    result.yaws = r.yaws;
                    result.missAfter = 0.0;
                    result.passes = r.passes;
                    result.replays = replaysAll;
                    result.ticksRun = ticksAll;
                    return;
                }
                if (r.missAfter < result.missAfter) {
                    result.missAfter = r.missAfter;
                }
            }
        }
        result.replays = replaysAll;
        result.ticksRun = ticksAll;
    }

    private void run(Result result) {
        long end = System.nanoTime() + config.budgetNanos;
        double miss = settle(0);
        int[] pass = {0};
        miss = descend(miss, end, pass);
        for (int restart = 0; restart < SHAKE_RESTARTS && miss > 0.0 && miss <= SHAKE_REACH && !stopped(end); restart++) {
            double shaken = shake(miss, end, restart);
            if (shaken < miss && shaken > 0.0) {
                shaken = descend(shaken, end, pass);
            }
            miss = shaken;
        }
        result.passes = pass[0];
        result.replays = replays;
        result.ticksRun = ticksRun;
        result.missAfter = miss;
        result.landed = miss == 0.0 && landedAt > 0;
        if (!result.landed) {
            result.keys = keys.clone();
            result.yaws = yaws.clone();
            return;
        }
        result.ticks = landedAt;
        result.keys = new int[landedAt];
        result.yaws = new float[landedAt];
        for (int i = 0; i < landedAt; i++) {
            result.keys[i] = keyAt(keys, i);
            result.yaws[i] = yaws[Math.min(i, count - 1)];
        }
    }

    private double shake(double miss, long end, int restart) {
        int n = count;
        Random random = new Random(7919L * (restart + 1));
        int lambda = (4 + (int) (3.0 * Math.log(n))) << Math.min(restart, 3);
        int mu = lambda / 2;
        double[] weight = new double[mu];
        double sum = 0.0;
        for (int i = 0; i < mu; i++) {
            weight[i] = Math.log(mu + 0.5) - Math.log(i + 1.0);
            sum += weight[i];
        }
        double square = 0.0;
        for (int i = 0; i < mu; i++) {
            weight[i] /= sum;
            square += weight[i] * weight[i];
        }
        double mueff = 1.0 / square;
        double cs = (mueff + 2.0) / (n + mueff + 5.0);
        double ds = 1.0 + 2.0 * Math.max(0.0, Math.sqrt((mueff - 1.0) / (n + 1.0)) - 1.0) + cs;
        double cc = (4.0 + mueff / n) / (n + 4.0 + 2.0 * mueff / n);
        double c1 = 2.0 / ((n + 1.3) * (n + 1.3) + mueff);
        double cmu = Math.min(1.0 - c1, 2.0 * (mueff - 2.0 + 1.0 / mueff) / ((n + 2.0) * (n + 2.0) + mueff));
        double wide = (n + 1.5) / 3.0;
        c1 = Math.min(1.0, c1 * wide);
        cmu = Math.min(1.0 - c1, cmu * wide);
        double chi = Math.sqrt(n) * (1.0 - 1.0 / (4.0 * n) + 1.0 / (21.0 * n * n));
        double[] mean = new double[n];
        for (int i = 0; i < n; i++) {
            mean[i] = yaws[i];
        }
        double[] spread = new double[n];
        double[] pathSigma = new double[n];
        double[] pathSpread = new double[n];
        Arrays.fill(spread, 1.0);
        double sigma = SHAKE_SIGMA;
        double[][] z = new double[lambda][n];
        double[] value = new double[lambda];
        Integer[] order = new Integer[lambda];
        float[] trial = new float[n];
        float[] bestYaws = null;
        double best = miss;
        int stall = 0;
        for (int generation = 0; stall < SHAKE_STALL && sigma > SHAKE_FLOOR && !stopped(end); generation++) {
            boolean gained = false;
            for (int k = 0; k < lambda; k++) {
                for (int i = 0; i < n; i++) {
                    z[k][i] = random.nextGaussian();
                    trial[i] = (float) (mean[i] + sigma * Math.sqrt(spread[i]) * z[k][i]);
                }
                value[k] = judge(0, keys, trial);
                order[k] = k;
                if (value[k] < best - GAIN) {
                    best = value[k];
                    bestYaws = trial.clone();
                    gained = true;
                    if (best == 0.0) {
                        yaws = bestYaws;
                        return settle(0);
                    }
                }
            }
            stall = gained ? 0 : stall + 1;
            final double[] ranked = value;
            Arrays.sort(order, new Comparator<Integer>() {
                @Override
                public int compare(Integer a, Integer b) {
                    int c = Double.compare(ranked[a], ranked[b]);
                    return c != 0 ? c : Integer.compare(a, b);
                }
            });
            double norm = 0.0;
            double[] step = new double[n];
            for (int i = 0; i < n; i++) {
                double zw = 0.0;
                for (int k = 0; k < mu; k++) {
                    zw += weight[k] * z[order[k]][i];
                }
                step[i] = zw;
                pathSigma[i] = (1.0 - cs) * pathSigma[i] + Math.sqrt(cs * (2.0 - cs) * mueff) * zw;
                norm += pathSigma[i] * pathSigma[i];
            }
            norm = Math.sqrt(norm);
            boolean steady = norm / Math.sqrt(1.0 - Math.pow(1.0 - cs, 2.0 * (generation + 1))) / chi < 1.4 + 2.0 / (n + 1.0);
            for (int i = 0; i < n; i++) {
                double root = Math.sqrt(spread[i]);
                double yw = root * step[i];
                mean[i] += sigma * yw;
                pathSpread[i] = (1.0 - cc) * pathSpread[i] + (steady ? Math.sqrt(cc * (2.0 - cc) * mueff) * yw : 0.0);
                double rank = 0.0;
                for (int k = 0; k < mu; k++) {
                    double y = root * z[order[k]][i];
                    rank += weight[k] * y * y;
                }
                spread[i] = (1.0 - c1 - cmu) * spread[i]
                        + c1 * (pathSpread[i] * pathSpread[i] + (steady ? 0.0 : cc * (2.0 - cc) * spread[i])) + cmu * rank;
            }
            sigma *= Math.exp(cs / ds * (norm / chi - 1.0));
        }
        if (bestYaws == null) {
            return miss;
        }
        yaws = bestYaws;
        return settle(0);
    }

    private double descend(double miss, long end, int[] passes) {
        int pass = 0;
        while (miss > 0.0 && pass < config.passes && !stopped(end)) {
            boolean improved = false;
            for (int i = 0; i < count && miss > 0.0 && !stopped(end); i++) {
                double next = strafe(i, miss);
                if (next < miss) {
                    miss = next;
                    improved = true;
                }
                for (int tail = 0; tail < 2 && miss > 0.0; tail++) {
                    for (float step : STEPS) {
                        for (int sign = -1; sign <= 1 && miss > 0.0; sign += 2) {
                            float[] trial = yaws.clone();
                            int to = tail == 0 ? i + 1 : count;
                            for (int j = i; j < to; j++) {
                                trial[j] += sign * step;
                            }
                            double m = judge(i, keys, trial);
                            if (m < miss - GAIN) {
                                yaws = trial;
                                miss = settle(i);
                                improved = true;
                            }
                        }
                    }
                }
            }
            pass++;
            if (!improved) {
                break;
            }
        }
        passes[0] += pass;
        return miss;
    }

    private boolean stopped(long end) {
        return replays >= config.maxReplays || System.nanoTime() > end
                || config.cancelled != null && config.cancelled.getAsBoolean();
    }

    private double strafe(int i, double miss) {
        if ((keys[i] & FastMovement.W) == 0 || (keys[i] & STRAFE_KEYS) != 0) {
            return miss;
        }
        int plain = keys[i];
        for (int k = 0; k < 4; k++) {
            keys[i] = plain | (k < 2 ? FastMovement.A : FastMovement.D);
            float[] trial = yaws.clone();
            trial[i] += k % 2 == 0 ? STRAFE_TURN : -STRAFE_TURN;
            double m = judge(i, keys, trial);
            if (m < miss - GAIN) {
                yaws = trial;
                return settle(i);
            }
        }
        keys[i] = plain;
        return miss;
    }

    private int keyAt(int[] source, int tick) {
        return tick < count ? source[tick] : source[count - 1] & ~FastMovement.JUMP;
    }

    private double settle(int from) {
        FastPlayer p = scratch;
        p.copyFrom(before[from]);
        double best = seen[from];
        landedAt = -1;
        int total = count + config.hold;
        for (int i = from; i < total; i++) {
            double m = step(p, i, keys, yaws);
            if (m == 0.0) {
                landedAt = i + 1;
                return 0.0;
            }
            if (m < best) {
                best = m;
            }
            if (i + 1 <= count) {
                if (before[i + 1] == null) {
                    before[i + 1] = p.copy();
                } else {
                    before[i + 1].copyFrom(p);
                }
                seen[i + 1] = best;
            }
        }
        return best < UNSEEN ? best : UNSEEN + apart(p);
    }

    private double judge(int from, int[] trialKeys, float[] trialYaws) {
        replays++;
        FastPlayer p = scratch;
        p.copyFrom(before[from]);
        double best = seen[from];
        int total = count + config.hold;
        for (int i = from; i < total; i++) {
            double m = step(p, i, trialKeys, trialYaws);
            if (m == 0.0) {
                return 0.0;
            }
            if (m < best) {
                best = m;
            }
        }
        return best < UNSEEN ? best : UNSEEN + apart(p);
    }

    private double step(FastPlayer p, int tick, int[] sourceKeys, float[] sourceYaws) {
        double fromX = p.posX;
        double fromY = p.posY;
        double fromZ = p.posZ;
        double fall = p.motionY;
        ticksRun++;
        p.yaw = sourceYaws[Math.min(tick, count - 1)];
        movement.world(ModelReplay.at(world, worlds, tick));
        movement.tick(p, keyAt(sourceKeys, tick));
        if (goal.reached(p)) {
            return 0.0;
        }
        if (p.onGround && Math.abs(p.posY - config.height) < LEVEL) {
            return Math.max(LEVEL, off(p.posX, config.height, p.posZ));
        }
        if (fromY >= config.height && p.posY < config.height && fall < 0.0) {
            return Math.max(LEVEL, off(fromX, fromY, fromZ));
        }
        return Double.POSITIVE_INFINITY;
    }

    private double off(double x, double feet, double z) {
        return config.stand != null ? config.stand.distance(x, feet, z) : flat(x, z);
    }

    private double flat(double x, double z) {
        double dx = x < config.x0 ? config.x0 - x : (x > config.x1 ? x - config.x1 : 0.0);
        double dz = z < config.z0 ? config.z0 - z : (z > config.z1 ? z - config.z1 : 0.0);
        return Math.sqrt(dx * dx + dz * dz);
    }

    private double apart(FastPlayer p) {
        double flat = flat(p.posX, p.posZ);
        double dy = p.posY - config.height;
        return Math.sqrt(flat * flat + dy * dy);
    }
}

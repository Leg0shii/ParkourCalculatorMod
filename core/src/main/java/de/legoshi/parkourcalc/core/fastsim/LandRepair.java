package de.legoshi.parkourcalc.core.fastsim;

import java.util.function.BooleanSupplier;

public final class LandRepair {

    private static final double UNSEEN = 1000.0;
    private static final double LEVEL = 1.0e-6;
    private static final double GAIN = 1.0e-9;
    private static final float[] STEPS = {16f, 8f, 4f, 2f, 1f, 0.5f, 0.25f, 0.1f};
    private static final float STRAFE_TURN = 45f;
    private static final int STRAFE_KEYS = FastMovement.A | FastMovement.D | FastMovement.S;

    public static final class Config {
        public double x0;
        public double x1;
        public double z0;
        public double z1;
        public double height;
        public int hold = 12;
        public int passes = 40;
        public long budgetNanos = 2_000_000_000L;
        public BooleanSupplier cancelled;
    }

    public static final class Result {
        public boolean landed;
        public int ticks = -1;
        public int[] keys = new int[0];
        public float[] yaws = new float[0];
        public double missBefore;
        public double missAfter;
        public long replays;
        public int passes;
    }

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final WaveSearch.Goal goal;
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

    private LandRepair(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws, WaveSearch.Goal goal,
                       Config config) {
        this.world = world;
        this.worlds = worlds;
        this.goal = goal;
        this.config = config;
        this.movement = new Movement189(world);
        this.count = keys.length;
        this.keys = keys.clone();
        this.yaws = yaws.clone();
        this.before = new FastPlayer[count + 1];
        this.seen = new double[count + 1];
        before[0] = start.copy();
        seen[0] = Double.POSITIVE_INFINITY;
    }

    public static Result repair(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws,
                                WaveSearch.Goal goal, Config config) {
        Result result = new Result();
        if (keys.length == 0) {
            result.missBefore = Double.POSITIVE_INFINITY;
            result.missAfter = Double.POSITIVE_INFINITY;
            return result;
        }
        LandRepair repair = new LandRepair(world, worlds, start, keys, yaws, goal, config);
        repair.run(result);
        return result;
    }

    private void run(Result result) {
        long end = System.nanoTime() + config.budgetNanos;
        double miss = settle(0);
        result.missBefore = miss;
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
        result.passes = pass;
        result.replays = replays;
        result.missAfter = miss;
        result.landed = miss == 0.0 && landedAt > 0;
        if (!result.landed) {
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

    private boolean stopped(long end) {
        return System.nanoTime() > end || config.cancelled != null && config.cancelled.getAsBoolean();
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
        p.yaw = sourceYaws[Math.min(tick, count - 1)];
        movement.world(WaveYaw.at(world, worlds, tick));
        movement.tick(p, keyAt(sourceKeys, tick));
        if (goal.reached(p)) {
            return 0.0;
        }
        if (p.onGround && Math.abs(p.posY - config.height) < LEVEL) {
            return Math.max(LEVEL, flat(p.posX, p.posZ));
        }
        if (fromY >= config.height && p.posY < config.height && fall < 0.0) {
            return Math.max(LEVEL, flat(fromX, fromZ));
        }
        return Double.POSITIVE_INFINITY;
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

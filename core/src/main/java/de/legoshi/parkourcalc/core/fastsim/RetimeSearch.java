package de.legoshi.parkourcalc.core.fastsim;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

public final class RetimeSearch {

    private static final int JUMP = FastMovement.JUMP;
    private static final int SNEAK = FastMovement.SNEAK;
    private static final int GROUND = 0;
    private static final int AIR = 1;
    private static final double LEVEL = 1.0e-6;

    public static final class Config {
        public int maxDrop = 6;
        public int reach = 8;
        public int hold = 12;
        public int tries = 8;
        public long tryReplays = 1500L;
        public long tryNanos = 250_000_000L;
        public double nearMiss = 0.75;
        public int passes = 64;
        public int sneakRun = 24;
        public long budgetNanos = 3_000_000_000L;
        public BooleanSupplier cancelled;
    }

    public static final class Result {
        public boolean improved;
        public int[] keys;
        public float[] yaws;
        public long sims;
        public long landTicks;
        public long nanos;
        public long cpuNanos;
        public int candidates;
        public final List<String> passes = new ArrayList<String>();

        public String trail() {
            StringBuilder sb = new StringBuilder();
            for (String p : passes) {
                sb.append(sb.length() == 0 ? "" : " | ").append(p);
            }
            return sb.toString();
        }
    }

    private static final class Plan {
        int[] keys;
        float[] yaws;
        int ticks;
        boolean landed;
        double miss;
        String how;
    }

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final SpliceSearch.Landing landing;
    private final Config config;
    private final LandRepair.Config box;
    private final Movement189 movement;
    private final HashSet<Long> failed = new HashSet<Long>();
    private long sims;
    private long landTicks;
    private int candidates;
    private long end;

    private RetimeSearch(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal,
                         SpliceSearch.Landing landing, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.landing = landing;
        this.config = config;
        this.box = landing.config(1L);
        this.movement = new Movement189(world);
    }

    public static Result improve(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws,
                                 WaveSearch.Goal goal, SpliceSearch.Landing landing, Config config) {
        RetimeSearch search = new RetimeSearch(world, worlds, origin, goal, landing, config);
        long began = System.nanoTime();
        long cpu = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
        search.end = began + config.budgetNanos;
        Result result = search.run(keys, yaws);
        result.sims = search.sims;
        result.landTicks = search.landTicks;
        result.candidates = search.candidates;
        result.nanos = System.nanoTime() - began;
        result.cpuNanos = ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - cpu;
        return result;
    }

    private boolean stopped() {
        return System.nanoTime() > end || config.cancelled != null && config.cancelled.getAsBoolean();
    }

    private Result run(int[] startKeys, float[] startYaws) {
        Result result = new Result();
        int[] keys = startKeys.clone();
        float[] yaws = startYaws.clone();
        for (int pass = 0; pass < config.passes && !stopped(); pass++) {
            int n = keys.length;
            FastPlayer[] ref = trace(keys, yaws);
            if (ref == null) {
                result.passes.add("incumbent does not land");
                break;
            }
            long simsBefore = sims;
            long landBefore = landTicks;
            int[] phase = new int[n];
            for (int i = 0; i < n; i++) {
                phase[i] = phase(ref[i]);
            }
            Plan best = null;
            List<Plan> near = new ArrayList<Plan>();
            HashSet<Long> seen = new HashSet<Long>();
            for (int d = 0; d < n && !stopped(); d++) {
                boolean jumped = false;
                for (int len = 1; len <= config.maxDrop && d + len <= n; len++) {
                    jumped |= phase[d + len - 1] == GROUND && (keys[d + len - 1] & JUMP) != 0;
                    best = offer(best, near, seen, drop(ref, keys, yaws, phase, d, len, false), n);
                    if (jumped && d > 0 && phase[d - 1] == GROUND && (keys[d - 1] & JUMP) == 0) {
                        best = offer(best, near, seen, drop(ref, keys, yaws, phase, d, len, true), n);
                    }
                }
                if (phase[d] > AIR && (keys[d] & SNEAK) != 0) {
                    for (int len = 1; len <= config.sneakRun && d + len <= n && phase[d + len - 1] > AIR
                            && (keys[d + len - 1] & SNEAK) != 0; len++) {
                        best = offer(best, near, seen, rise(ref, keys, yaws, phase, d, len), n);
                    }
                }
            }
            String how = best == null ? "" : best.how;
            int tried = 0;
            if (best == null) {
                Collections.sort(near, new Comparator<Plan>() {
                    @Override
                    public int compare(Plan x, Plan y) {
                        return Double.compare(x.miss, y.miss);
                    }
                });
                for (Plan plan : near) {
                    if (tried >= config.tries || stopped()) {
                        break;
                    }
                    long sign = sign(plan.keys, plan.yaws);
                    if (!failed.add(sign)) {
                        continue;
                    }
                    tried++;
                    LandRepair.Config c = landing.config(Math.min(config.tryNanos, Math.max(1L, end - System.nanoTime())));
                    c.maxReplays = config.tryReplays;
                    LandRepair.Result fixed = LandRepair.repair(world, worlds, origin, plan.keys, plan.yaws, goal, c);
                    landTicks += fixed.ticksRun;
                    if (fixed.landed && fixed.ticks < n) {
                        best = new Plan();
                        best.keys = fixed.keys;
                        best.yaws = fixed.yaws;
                        best.ticks = fixed.ticks;
                        best.landed = true;
                        how = String.format(Locale.ROOT, "%s, miss %.4f, %d replays", plan.how, fixed.missBefore, fixed.replays);
                        break;
                    }
                }
            }
            result.passes.add(String.format(Locale.ROOT, "retime pass %d: %d to %d%s, sims %d, lander ticks %d, near %d, tried %d",
                    pass + 1, n, best == null ? n : best.ticks, best == null ? "" : " (" + how + ")", sims - simsBefore,
                    landTicks - landBefore, near.size(), tried));
            if (best == null) {
                break;
            }
            keys = best.keys;
            yaws = best.yaws;
            result.improved = true;
        }
        result.keys = keys;
        result.yaws = yaws;
        return result;
    }

    private Plan offer(Plan best, List<Plan> near, HashSet<Long> seen, Plan plan, int n) {
        candidates++;
        if (plan == null || plan.ticks >= n) {
            return best;
        }
        if (plan.landed) {
            return best == null || plan.ticks < best.ticks ? plan : best;
        }
        if (plan.miss < config.nearMiss && seen.add(sign(plan.keys, plan.yaws))) {
            near.add(plan);
        }
        return best;
    }

    private Plan drop(FastPlayer[] ref, int[] keys, float[] yaws, int[] phase, int d, int len, boolean jump) {
        int n = keys.length;
        int m = n - len;
        int[] rk = new int[m];
        float[] ry = new float[m];
        int[] rp = new int[m];
        System.arraycopy(keys, 0, rk, 0, d);
        System.arraycopy(yaws, 0, ry, 0, d);
        System.arraycopy(phase, 0, rp, 0, d);
        System.arraycopy(keys, d + len, rk, d, n - d - len);
        System.arraycopy(yaws, d + len, ry, d, n - d - len);
        System.arraycopy(phase, d + len, rp, d, n - d - len);
        int from = d;
        if (jump) {
            rk[d - 1] |= JUMP;
            from = d - 1;
        }
        Plan plan = replay(ref[from], from, rk, ry, rp);
        plan.how = "drop " + len + " at " + d + (jump ? " with the jump moved" : "");
        return plan;
    }

    private Plan rise(FastPlayer[] ref, int[] keys, float[] yaws, int[] phase, int d, int len) {
        int[] rk = keys.clone();
        for (int i = d; i < d + len; i++) {
            rk[i] &= ~SNEAK;
        }
        Plan plan = replay(ref[d], d, rk, yaws, phase);
        plan.how = "no sneak on " + len + " at " + d;
        return plan;
    }

    private Plan replay(FastPlayer at, int from, int[] rk, float[] ry, int[] rp) {
        int m = rk.length;
        int cap = m + config.hold + config.reach * 4;
        int[] outK = new int[cap];
        float[] outY = new float[cap];
        System.arraycopy(rk, 0, outK, 0, from);
        System.arraycopy(ry, 0, outY, 0, from);
        FastPlayer p = at.copy();
        int j = from;
        int t = from;
        int before = from > 0 ? rp[from - 1] : phase(p);
        int held = 0;
        double miss = Double.POSITIVE_INFINITY;
        int used = -1;
        Plan plan = new Plan();
        while (t < cap) {
            int now = phase(p);
            int key;
            float yaw;
            if (j >= m) {
                if (t >= m + config.hold || t == 0) {
                    break;
                }
                key = outK[t - 1] & ~JUMP;
                yaw = outY[t - 1];
                if (used < 0) {
                    used = t;
                }
            } else {
                boolean hold = false;
                if (rp[j] != now) {
                    if (now != before) {
                        int s = j;
                        while (s < m && s - j <= config.reach && rp[s] != now) {
                            s++;
                        }
                        if (s < m && rp[s] == now) {
                            j = s;
                        }
                    } else if (t > from && held < config.reach) {
                        hold = true;
                    }
                }
                if (hold) {
                    held++;
                    key = outK[t - 1];
                    yaw = outY[t - 1];
                } else {
                    held = 0;
                    key = rk[j];
                    yaw = ry[j];
                    j++;
                }
            }
            before = now;
            double fromX = p.posX;
            double fromY = p.posY;
            double fromZ = p.posZ;
            double fall = p.motionY;
            p.yaw = yaw;
            movement.world(WaveYaw.at(world, worlds, t));
            movement.tick(p, key);
            sims++;
            outK[t] = key;
            outY[t] = yaw;
            t++;
            if (goal.reached(p)) {
                plan.landed = true;
                break;
            }
            if (p.onGround && Math.abs(p.posY - box.height) < LEVEL) {
                miss = Math.min(miss, Math.max(LEVEL, flat(p.posX, p.posZ)));
            } else if (fromY >= box.height && p.posY < box.height && fall < 0.0) {
                miss = Math.min(miss, Math.max(LEVEL, flat(fromX, fromZ)));
            }
        }
        int count = plan.landed ? t : (used < 0 ? t : used);
        plan.ticks = count;
        plan.miss = miss;
        plan.keys = java.util.Arrays.copyOf(outK, count);
        plan.yaws = java.util.Arrays.copyOf(outY, count);
        return plan;
    }

    private double flat(double x, double z) {
        double dx = x < box.x0 ? box.x0 - x : (x > box.x1 ? x - box.x1 : 0.0);
        double dz = z < box.z0 ? box.z0 - z : (z > box.z1 ? z - box.z1 : 0.0);
        return Math.sqrt(dx * dx + dz * dz);
    }

    private FastPlayer[] trace(int[] keys, float[] yaws) {
        int n = keys.length;
        FastPlayer[] out = new FastPlayer[n + 1];
        FastPlayer p = origin.copy();
        out[0] = p.copy();
        boolean landed = false;
        for (int i = 0; i < n; i++) {
            p.yaw = yaws[i];
            movement.world(WaveYaw.at(world, worlds, i));
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
            landed = goal.reached(p);
        }
        sims += n;
        return landed ? out : null;
    }

    private static int phase(FastPlayer p) {
        if (p.onGround) {
            return GROUND;
        }
        if (p.medium != 0) {
            return AIR + 1 + p.medium;
        }
        return p.inWater ? AIR + 1 : AIR;
    }

    private static long sign(int[] keys, float[] yaws) {
        long h = keys.length;
        for (int i = 0; i < keys.length; i++) {
            h = h * 1_000_003L + keys[i];
            h = h * 1_000_003L + Float.floatToIntBits(yaws[i]);
        }
        return h;
    }
}

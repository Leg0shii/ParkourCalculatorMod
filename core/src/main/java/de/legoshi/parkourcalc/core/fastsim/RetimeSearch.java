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
        public boolean aim = true;
        public boolean swap = true;
        public boolean climb = true;
        public int climbKeep = 3;
        public float climbStep = 15f;
        public int aimShift = 3;
        public float aimSpan = 20f;
        public float aimJumpStep = 5f;
        public float aimAirStep = 2.5f;
        public int aimLead = 2;
        public int aimTries = 6;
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
        int missTicks;
        int[] allKeys;
        float[] allYaws;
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
            if (config.swap) {
                int run = FastMovement.W | FastMovement.SPRINT;
                for (int d = 0; d < n && !stopped(); d++) {
                    for (int v = 0; v < 3; v++) {
                        int nk;
                        float ny;
                        if (v == 0) {
                            if (d == 0) {
                                continue;
                            }
                            nk = keys[d - 1];
                            ny = yaws[d - 1];
                        } else if (v == 1) {
                            if (d + 1 >= n) {
                                continue;
                            }
                            nk = keys[d + 1];
                            ny = yaws[d + 1];
                        } else {
                            nk = (keys[d] | run) & ~(FastMovement.S | SNEAK);
                            ny = yaws[d];
                        }
                        nk = (nk & ~JUMP) | (keys[d] & JUMP);
                        if (nk == keys[d] && ny == yaws[d]) {
                            continue;
                        }
                        int[] rk = keys.clone();
                        float[] ry = yaws.clone();
                        rk[d] = nk;
                        ry[d] = ny;
                        Plan plan = replay(ref[d], d, rk, ry, phase);
                        plan.how = "keys " + (v == 0 ? "of the tick before" : v == 1 ? "of the tick after" : "run") + " at " + d;
                        best = offer(best, near, seen, plan, n);
                    }
                }
            }
            List<Plan> aimed = new ArrayList<Plan>();
            if (config.climb && best == null) {
                int run = FastMovement.W | FastMovement.SPRINT;
                int[] modes = {run, run | FastMovement.A, run | FastMovement.D};
                for (int d = 0; d < n && !stopped(); d++) {
                    if (phase[d] <= AIR || d > 0 && phase[d - 1] > AIR) {
                        continue;
                    }
                    int e = d;
                    while (e < n && phase[e] > AIR) {
                        e++;
                    }
                    List<Plan> close = new ArrayList<Plan>();
                    for (int keep = 0; keep <= config.climbKeep && e - keep - d >= 2; keep++) {
                        for (int mode = 0; mode < modes.length; mode++) {
                            for (float yaw = -180f; yaw < 180f; yaw += config.climbStep) {
                                int[] rk = keys.clone();
                                float[] ry = yaws.clone();
                                for (int i = d; i < e - keep; i++) {
                                    rk[i] = modes[mode];
                                    ry[i] = yaw;
                                }
                                Plan plan = replay(ref[d], d, rk, ry, phase);
                                candidates++;
                                plan.how = "climb hold " + d + " to " + (e - keep);
                                if (plan.landed && plan.ticks < n) {
                                    best = best == null || plan.ticks < best.ticks ? plan : best;
                                } else if (plan.miss < config.nearMiss && plan.missTicks > d && plan.missTicks < n) {
                                    Plan cut = new Plan();
                                    cut.keys = java.util.Arrays.copyOf(plan.allKeys, plan.missTicks);
                                    cut.yaws = java.util.Arrays.copyOf(plan.allYaws, plan.missTicks);
                                    cut.ticks = plan.missTicks;
                                    cut.miss = plan.miss;
                                    cut.how = plan.how + " cut";
                                    close.add(cut);
                                }
                            }
                        }
                    }
                    Collections.sort(close, new Comparator<Plan>() {
                        @Override
                        public int compare(Plan x, Plan y) {
                            int c = Integer.compare(x.ticks, y.ticks);
                            return c != 0 ? c : Double.compare(x.miss, y.miss);
                        }
                    });
                    for (int i = 0; i < close.size() && i < 3; i++) {
                        if (seen.add(sign(close.get(i).keys, close.get(i).yaws))) {
                            aimed.add(close.get(i));
                        }
                    }
                }
            }
            if (config.aim && best == null) {
                for (int d = 0; d + 1 < n && !stopped(); d++) {
                    if (phase[d] != GROUND || (keys[d] & JUMP) == 0 || phase[d + 1] != AIR) {
                        continue;
                    }
                    int l = d + 1;
                    while (l < n && phase[l] == AIR) {
                        l++;
                    }
                    for (int shift = 0; shift <= config.aimShift && shift <= d && !stopped(); shift++) {
                        if (shift > 0 && (phase[d - shift] != GROUND || (keys[d - shift] & JUMP) != 0)) {
                            break;
                        }
                        for (int lead = 0; lead <= config.aimLead && lead <= d - shift; lead++) {
                            best = aim(best, aimed, seen, ref, keys, yaws, phase, d, l, shift, lead);
                        }
                    }
                }
            }
            String how = best == null ? "" : best.how;
            int tried = 0;
            if (best == null && !aimed.isEmpty()) {
                Collections.sort(aimed, new Comparator<Plan>() {
                    @Override
                    public int compare(Plan x, Plan y) {
                        int c = Integer.compare(x.ticks, y.ticks);
                        return c != 0 ? c : Double.compare(x.miss, y.miss);
                    }
                });
                int tries = 0;
                for (Plan plan : aimed) {
                    if (tries >= config.aimTries || stopped()) {
                        break;
                    }
                    if (!failed.add(sign(plan.keys, plan.yaws))) {
                        continue;
                    }
                    tries++;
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

    private Plan aim(Plan best, List<Plan> aimed, HashSet<Long> seen, FastPlayer[] ref, int[] keys, float[] yaws, int[] phase,
                     int d, int l, int shift, int lead) {
        int n = keys.length;
        int m = n - shift;
        int at = d - shift;
        int[] rk = new int[m];
        float[] ry = new float[m];
        int[] rp = new int[m];
        System.arraycopy(keys, 0, rk, 0, at);
        System.arraycopy(yaws, 0, ry, 0, at);
        System.arraycopy(phase, 0, rp, 0, at);
        System.arraycopy(keys, d, rk, at, n - d);
        System.arraycopy(yaws, d, ry, at, n - d);
        System.arraycopy(phase, d, rp, at, n - d);
        FastPlayer from = ref[at - lead];
        FastPlayer to = ref[l];
        double dx = to.posX - from.posX;
        double dz = to.posZ - from.posZ;
        float base = dx * dx + dz * dz > 0.25 ? (float) Math.toDegrees(Math.atan2(-dx, dz)) : yaws[d];
        int run = FastMovement.W | FastMovement.SPRINT;
        int[] modes = {run, run | FastMovement.A, run | FastMovement.D};
        float[] offsets = {0f, 45f, -45f};
        Plan local = null;
        List<Plan> near = new ArrayList<Plan>();
        for (float g1 = -config.aimSpan; g1 <= config.aimSpan; g1 += config.aimJumpStep) {
            for (int mode = 0; mode < modes.length; mode++) {
                for (float g2 = -config.aimSpan; g2 <= config.aimSpan; g2 += config.aimAirStep) {
                    int[] k2 = rk.clone();
                    float[] y2 = ry.clone();
                    k2[at] = run | JUMP;
                    y2[at] = base + g1;
                    for (int i = at - lead; i < at; i++) {
                        k2[i] = run;
                        y2[i] = base + g1;
                    }
                    for (int i = at + 1; i < l - shift; i++) {
                        k2[i] = modes[mode];
                        y2[i] = base + g2 + offsets[mode];
                    }
                    Plan plan = replay(from, at - lead, k2, y2, rp);
                    candidates++;
                    if (plan.ticks >= n) {
                        if (plan.miss < config.nearMiss && plan.missTicks > at && plan.missTicks < n) {
                            Plan cut = new Plan();
                            cut.keys = java.util.Arrays.copyOf(plan.allKeys, plan.missTicks);
                            cut.yaws = java.util.Arrays.copyOf(plan.allYaws, plan.missTicks);
                            cut.ticks = plan.missTicks;
                            cut.miss = plan.miss;
                            cut.how = "aim " + shift + " early at " + d + " lead " + lead + " cut";
                            near.add(cut);
                        }
                        continue;
                    }
                    plan.how = "aim " + shift + " early at " + d + " lead " + lead;
                    if (plan.landed) {
                        if (local == null || plan.ticks < local.ticks) {
                            local = plan;
                        }
                    } else if (plan.miss < config.nearMiss) {
                        near.add(plan);
                    }
                }
            }
        }
        if (local != null) {
            return best == null || local.ticks < best.ticks ? local : best;
        }
        Collections.sort(near, new Comparator<Plan>() {
            @Override
            public int compare(Plan x, Plan y) {
                int c = Integer.compare(x.ticks, y.ticks);
                return c != 0 ? c : Double.compare(x.miss, y.miss);
            }
        });
        for (int i = 0; i < near.size() && i < 3; i++) {
            if (seen.add(sign(near.get(i).keys, near.get(i).yaws))) {
                aimed.add(near.get(i));
            }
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
            double seen = Double.POSITIVE_INFINITY;
            if (p.onGround && Math.abs(p.posY - box.height) < LEVEL) {
                seen = Math.max(LEVEL, flat(p.posX, p.posZ));
            } else if (fromY >= box.height && p.posY < box.height && fall < 0.0) {
                seen = Math.max(LEVEL, flat(fromX, fromZ));
            }
            if (seen < miss) {
                miss = seen;
                plan.missTicks = t;
            }
        }
        int count = plan.landed ? t : (used < 0 ? t : used);
        plan.ticks = count;
        plan.miss = miss;
        plan.allKeys = outK;
        plan.allYaws = outY;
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

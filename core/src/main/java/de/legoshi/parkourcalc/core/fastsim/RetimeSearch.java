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
        public boolean subGoal;
        public int subSpan = 16;
        public int subSweeps = 2;
        public long subSims = 400_000L;
        public int subTries = 4;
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
        boolean exact;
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
            if (config.subGoal && best == null) {
                best = subGoals(near, seen, ref, keys, yaws, phase);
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
                    if (tried >= config.tries + (config.subGoal ? config.subTries : 0) || stopped()) {
                        break;
                    }
                    long sign = sign(plan.keys, plan.yaws);
                    if (!failed.add(sign)) {
                        continue;
                    }
                    tried++;
                    LandRepair.Config c = landing.config(Math.min(config.tryNanos, Math.max(1L, end - System.nanoTime())));
                    c.maxReplays = config.tryReplays;
                    if (plan.exact) {
                        c.hold = 0;
                    }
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
            result.passes.add(String.format(Locale.ROOT, "retime pass %d: %d to %d%s, sims %d, lander ticks %d, near %d, tried %d%s",
                    pass + 1, n, best == null ? n : best.ticks, best == null ? "" : " (" + how + ")", sims - simsBefore,
                    landTicks - landBefore, near.size(), tried, subNote));
            subNote.setLength(0);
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

    private static final float[] SUB_STEPS = {30f, -30f, 8f, -8f, 2f, -2f, 0.5f, -0.5f, 0.125f, -0.125f};
    private int subHit;
    private int subTails;
    private int subLate;
    private double subBest;
    private double subDeep;
    private final StringBuilder subNote = new StringBuilder();

    private Plan subGoals(List<Plan> near, HashSet<Long> seen, FastPlayer[] ref, int[] keys, float[] yaws, int[] phase) {
        int n = keys.length;
        int contacts = 0;
        for (int c = 2; c <= n; c++) {
            if (contact(ref, phase, c, n)) {
                contacts++;
            }
        }
        if (contacts == 0) {
            return null;
        }
        long share = Math.max(1L, config.subSims / contacts);
        HashSet<Long> done = new HashSet<Long>();
        Plan best = null;
        for (int c = n; c >= 2 && !stopped(); c--) {
            if (!contact(ref, phase, c, n)) {
                continue;
            }
            long cap = sims + share;
            long before = sims;
            subTails = 0;
            subLate = 0;
            subBest = Double.POSITIVE_INFINITY;
            subDeep = Double.POSITIVE_INFINITY;
            int a = Math.max(0, c - config.subSpan);
            for (int d = c - 1; d >= a && sims < cap && !stopped(); d--) {
                for (int v = 0; v < 2 + 2 * (c - 1 - a) && sims < cap; v++) {
                    if (v == 1 && !(d > a && phase[d] == GROUND && (keys[d] & JUMP) != 0 && phase[d - 1] == GROUND
                            && (keys[d - 1] & JUMP) == 0)) {
                        continue;
                    }
                    int m = n - 1;
                    int[] rk = new int[m];
                    float[] ry = new float[m];
                    int[] rp = new int[m];
                    System.arraycopy(keys, 0, rk, 0, d);
                    System.arraycopy(yaws, 0, ry, 0, d);
                    System.arraycopy(phase, 0, rp, 0, d);
                    System.arraycopy(keys, d + 1, rk, d, n - d - 1);
                    System.arraycopy(yaws, d + 1, ry, d, n - d - 1);
                    System.arraycopy(phase, d + 1, rp, d, n - d - 1);
                    if (v == 1) {
                        rk[d - 1] |= JUMP;
                    }
                    if (v >= 2) {
                        int u = a + (v - 2) / 2;
                        if ((rk[u] & FastMovement.W) != 0 && (rk[u] & (FastMovement.S | SNEAK)) == 0) {
                            continue;
                        }
                        rk[u] = FastMovement.W | FastMovement.SPRINT | (rk[u] & JUMP);
                        if ((v - 2) % 2 == 1) {
                            if (u + 1 >= m || (rk[u + 1] & FastMovement.W) == 0) {
                                continue;
                            }
                            ry[u] = ry[u + 1] + ((rk[u + 1] & FastMovement.D) != 0 ? 45f : 0f)
                                    - ((rk[u + 1] & FastMovement.A) != 0 ? 45f : 0f);
                        }
                    }
                    long h = c;
                    for (int i = a; i < c - 1; i++) {
                        h = h * 1_000_003L + rk[i];
                        h = h * 1_000_003L + Float.floatToIntBits(ry[i]);
                    }
                    if (!done.add(h)) {
                        continue;
                    }
                    Plan plan = descend(near, seen, ref, rk, ry, rp, a, c, n, cap);
                    if (plan != null) {
                        plan.how = "sub goal " + c + " a tick earlier, drop at " + d + (v == 1 ? " with the jump moved" : v >= 2 ? ", run at " + (a + (v - 2) / 2) : "");
                        if (best == null || plan.ticks < best.ticks) {
                            best = plan;
                        }
                    }
                }
            }
            subNote.append(String.format(Locale.ROOT, " [c%d best %.4f deep %.4f tails %d late %d sims %d]", c, subBest, subDeep, subTails, subLate,
                    sims - before));
            if (best != null) {
                break;
            }
        }
        return best;
    }

    private static boolean contact(FastPlayer[] ref, int[] phase, int c, int n) {
        if (c == n) {
            return true;
        }
        return phase[c] != AIR && phase[c] != phase[c - 1];
    }

    private Plan descend(List<Plan> near, HashSet<Long> seen, FastPlayer[] ref, int[] rk, float[] ry, int[] rp, int a, int c,
                         int n, long cap) {
        int w = c - 1 - a;
        FastPlayer want = ref[c];
        int wantPhase = phase(want);
        boolean last = c == n;
        FastPlayer[] cur = new FastPlayer[w + 1];
        FastPlayer[] tmp = new FastPlayer[w + 1];
        cur[0] = ref[a];
        tmp[0] = ref[a];
        double score = roll(cur, 0, rk, ry, a, w, want, last);
        subMissAt = rollMissAt;
        Plan found = hit(rk, ry, n);
        int run = FastMovement.W | FastMovement.SPRINT;
        for (int stage = 0; stage < 2 && found == null; stage++) {
            boolean deep = stage == 1;
            if (deep) {
                if (last || phase(cur[w]) != wantPhase) {
                    break;
                }
                score = deep(near, seen, cur[w], c - 1, rk, ry, rp, n);
                found = subFound;
            }
            for (int sweep = 0; sweep < config.subSweeps && found == null; sweep++) {
                boolean moved = false;
                for (int i = w - 1; i >= 0 && found == null && sims < cap; i--) {
                    int t = a + i;
                    int repeat = 0;
                    int moves = 2 * SUB_STEPS.length + 6;
                    int span = a + w - t;
                    for (int s = deep ? 4 : 0; s < moves && found == null; s++) {
                        int oldKey = rk[t];
                        float oldYaw = ry[t];
                        int[] saveKeys = null;
                        float[] saveYaws = null;
                        if (s < SUB_STEPS.length) {
                            ry[t] = oldYaw + SUB_STEPS[s];
                        } else if (s == SUB_STEPS.length) {
                            rk[t] = run | (oldKey & JUMP);
                            if ((oldKey & FastMovement.W) != 0) {
                                ry[t] = oldYaw + ((oldKey & FastMovement.D) != 0 ? 45f : 0f) - ((oldKey & FastMovement.A) != 0 ? 45f : 0f);
                            }
                        } else if (s == SUB_STEPS.length + 1) {
                            rk[t] = run | FastMovement.A | (oldKey & JUMP);
                            ry[t] = oldYaw + 45f;
                        } else if (s == SUB_STEPS.length + 2) {
                            rk[t] = run | FastMovement.D | (oldKey & JUMP);
                            ry[t] = oldYaw - 45f;
                        } else {
                            if (span < 2 || deep) {
                                break;
                            }
                            saveKeys = java.util.Arrays.copyOfRange(rk, t, t + span);
                            saveYaws = java.util.Arrays.copyOfRange(ry, t, t + span);
                            int kind = s - SUB_STEPS.length - 3;
                            for (int j = t; j < t + span; j++) {
                                if (kind < SUB_STEPS.length) {
                                    ry[j] += SUB_STEPS[kind];
                                } else if (kind == SUB_STEPS.length + 2) {
                                    if ((rk[j] & FastMovement.W) != 0) {
                                        ry[j] += ((rk[j] & FastMovement.D) != 0 ? 45f : 0f) - ((rk[j] & FastMovement.A) != 0 ? 45f : 0f);
                                        rk[j] = run | (rk[j] & JUMP);
                                    }
                                } else if ((rk[j] & ~JUMP) == run) {
                                    rk[j] |= kind == SUB_STEPS.length ? FastMovement.A : FastMovement.D;
                                    ry[j] += kind == SUB_STEPS.length ? 45f : -45f;
                                }
                            }
                        }
                        if (saveKeys == null && rk[t] == oldKey && ry[t] == oldYaw) {
                            continue;
                        }
                        int at = last ? 0 : i;
                        tmp[at] = cur[at];
                        double got = roll(tmp, at, rk, ry, a, w, want, last);
                        candidates++;
                        found = hit(rk, ry, n);
                        if (found != null) {
                            break;
                        }
                        if (deep) {
                            got = phase(tmp[w]) != wantPhase ? Double.POSITIVE_INFINITY : deep(near, seen, tmp[w], c - 1, rk, ry, rp, n);
                            found = subFound;
                            if (found != null) {
                                break;
                            }
                        }
                        if (got < score - 1.0e-9) {
                            score = got;
                            subMissAt = rollMissAt;
                            System.arraycopy(tmp, at + 1, cur, at + 1, w - at);
                            moved = true;
                            boolean step = s < SUB_STEPS.length || s >= SUB_STEPS.length + 3 && s < 2 * SUB_STEPS.length + 3;
                            if (step && repeat < 6) {
                                repeat++;
                                s--;
                            } else {
                                repeat = 0;
                            }
                        } else {
                            if (saveKeys != null) {
                                System.arraycopy(saveKeys, 0, rk, t, span);
                                System.arraycopy(saveYaws, 0, ry, t, span);
                            } else {
                                rk[t] = oldKey;
                                ry[t] = oldYaw;
                            }
                            repeat = 0;
                        }
                    }
                }
                if (!moved) {
                    break;
                }
            }
        }
        if (found == null && last && score < config.nearMiss && subMissAt > a && subMissAt < n) {
            Plan cut = new Plan();
            cut.keys = java.util.Arrays.copyOf(rk, subMissAt);
            cut.yaws = java.util.Arrays.copyOf(ry, subMissAt);
            cut.ticks = subMissAt;
            cut.miss = score;
            cut.how = "sub goal near miss at the goal";
            cut.exact = true;
            if (seen.add(sign(cut.keys, cut.yaws))) {
                near.add(cut);
            }
        }
        return found;
    }

    private int subMissAt;
    private int rollMissAt;
    private Plan subFound;

    private double deep(List<Plan> near, HashSet<Long> seen, FastPlayer at, int from, int[] rk, float[] ry, int[] rp, int n) {
        Plan plan = replay(at, from, rk, ry, rp);
        subTails++;
        subFound = null;
        if (plan.landed && plan.ticks < n) {
            subFound = plan;
            return 0.0;
        }
        if (plan.landed) {
            subLate++;
        }
        if (plan.missTicks <= from || plan.missTicks >= n || plan.miss == Double.POSITIVE_INFINITY) {
            return 1.0e6;
        }
        if (plan.miss < config.nearMiss) {
            Plan cut = new Plan();
            cut.keys = java.util.Arrays.copyOf(plan.allKeys, plan.missTicks);
            cut.yaws = java.util.Arrays.copyOf(plan.allYaws, plan.missTicks);
            cut.ticks = plan.missTicks;
            cut.miss = plan.miss;
            cut.how = "sub goal near miss from " + from;
            cut.exact = true;
            if (seen.add(sign(cut.keys, cut.yaws))) {
                near.add(cut);
            }
        }
        if (plan.miss < subDeep) {
            subDeep = plan.miss;
        }
        return plan.miss;
    }

    private Plan hit(int[] rk, float[] ry, int n) {
        if (subHit <= 0 || subHit >= n) {
            return null;
        }
        Plan plan = new Plan();
        plan.keys = java.util.Arrays.copyOf(rk, subHit);
        plan.yaws = java.util.Arrays.copyOf(ry, subHit);
        plan.ticks = subHit;
        plan.landed = true;
        return plan;
    }

    private double roll(FastPlayer[] states, int i, int[] rk, float[] ry, int a, int w, FastPlayer want, boolean last) {
        FastPlayer p = states[i].copy();
        subHit = 0;
        rollMissAt = 0;
        double miss = Double.POSITIVE_INFINITY;
        for (int k = i; k < w; k++) {
            double fromX = p.posX;
            double fromY = p.posY;
            double fromZ = p.posZ;
            double fall = p.motionY;
            p.yaw = ry[a + k];
            movement.world(WaveYaw.at(world, worlds, a + k));
            movement.tick(p, rk[a + k]);
            sims++;
            states[k + 1] = p.copy();
            if (subHit == 0 && goal.reached(p)) {
                subHit = a + k + 1;
            }
            double here = Double.POSITIVE_INFINITY;
            if (p.onGround && Math.abs(p.posY - box.height) < LEVEL) {
                here = Math.max(LEVEL, flat(p.posX, p.posZ));
            } else if (fromY >= box.height && p.posY < box.height && fall < 0.0) {
                here = Math.max(LEVEL, flat(fromX, fromZ));
            }
            if (here < miss) {
                miss = here;
                rollMissAt = a + k + 1;
            }
        }
        FastPlayer got = states[w];
        double out;
        if (last) {
            out = miss < Double.POSITIVE_INFINITY ? miss : 10.0 + flat(got.posX, got.posZ) + Math.abs(got.posY - box.height);
        } else {
            double dx = got.posX - want.posX;
            double dy = got.posY - want.posY;
            double dz = got.posZ - want.posZ;
            double vx = got.motionX - want.motionX;
            double vz = got.motionZ - want.motionZ;
            double far = Math.sqrt(dx * dx + dz * dz) + 0.5 * Math.abs(dy) + 2.0 * Math.sqrt(vx * vx + vz * vz);
            out = phase(got) == phase(want) ? far : 1.0 + Math.sqrt(dx * dx + dz * dz);
        }
        if (out < subBest) {
            subBest = out;
        }
        return out;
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

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class RouteCompressor {

    private static final InputRow.Key[] KEYS = InputRow.Key.values();
    private static final int MUTABLE_KEYS = 7;
    private static final double[] SIGMAS = {0.1, 0.4, 1.5, 6.0, 20.0, 60.0, 150.0};

    private final List<Simulator> sims;
    private final Checkpoint start;
    private final int startRow;
    private final RouteSearch.Patches patches;
    private final RouteGoal goal;
    private int maxWindow = 24;
    private int iterations = 400;
    private int tailIterations = 300;
    private double checkTolerance = 0.15;
    private long seed;
    private long stallNanos;
    private double dropTwoShare = 0.25;
    private volatile boolean cancelled;
    private volatile Base base;
    private long startedNanos;
    private volatile long lastImprovedNanos;
    private volatile int improvements;
    private final java.util.concurrent.atomic.AtomicLong windows = new java.util.concurrent.atomic.AtomicLong();
    private InputRow template;
    private final List<String> history = Collections.synchronizedList(new ArrayList<String>());

    private static final class Base {
        final int[] keys;
        final float[] yaw;
        final Checkpoint[] states;
        final RouteProbe[] probes;
        final int version;

        Base(int[] keys, float[] yaw, Checkpoint[] states, RouteProbe[] probes, int version) {
            this.keys = keys;
            this.yaw = yaw;
            this.states = states;
            this.probes = probes;
            this.version = version;
        }

        int length() {
            return keys.length;
        }
    }

    public RouteCompressor(List<Simulator> sims, Checkpoint start, int startRow, RouteSearch.Patches patches, RouteGoal goal) {
        this.sims = sims;
        this.start = start;
        this.startRow = startRow;
        this.patches = patches == null ? RouteSearch.Patches.NONE : patches;
        this.goal = goal;
    }

    public RouteCompressor maxWindow(int w) {
        maxWindow = Math.max(2, w);
        return this;
    }

    public RouteCompressor iterations(int n) {
        iterations = Math.max(1, n);
        return this;
    }

    public RouteCompressor seed(long s) {
        seed = s;
        return this;
    }

    public RouteCompressor template(InputRow t) {
        template = t;
        return this;
    }

    public RouteCompressor dropTwoShare(double share) {
        dropTwoShare = share;
        return this;
    }

    public RouteCompressor stall(long nanos) {
        stallNanos = Math.max(0L, nanos);
        return this;
    }

    public void cancel() {
        cancelled = true;
    }

    public int length() {
        Base b = base;
        return b == null ? -1 : b.length();
    }

    public List<String> history() {
        synchronized (history) {
            return new ArrayList<String>(history);
        }
    }

    public int improvements() {
        return improvements;
    }

    public long lastImprovedNanos() {
        return lastImprovedNanos;
    }

    public long windows() {
        return windows.get();
    }

    public List<InputRow> compress(List<InputRow> route, long budgetNanos) throws Exception {
        startedNanos = System.nanoTime();
        final long deadline = startedNanos + budgetNanos;
        int n = route.size();
        int[] keys = new int[n];
        float[] yaw = new float[n];
        for (int i = 0; i < n; i++) {
            InputRow r = route.get(i);
            int mask = 0;
            for (int k = 0; k < KEYS.length; k++) if (r.isKeyActive(KEYS[k])) mask |= 1 << k;
            keys[i] = mask;
            Float y = r.getYaw();
            yaw[i] = y == null ? 0f : y;
        }
        Base b = build(sims.get(0), keys, yaw, 0);
        if (b == null) return route;
        base = b;
        ExecutorService pool = Executors.newFixedThreadPool(sims.size());
        try {
            List<Future<?>> futures = new ArrayList<Future<?>>();
            for (int t = 0; t < sims.size(); t++) {
                final Simulator sim = sims.get(t);
                final Random rnd = new Random(seed * 1_000_003L + t * 7919L + 17L);
                futures.add(pool.submit(() -> {
                    work(sim, rnd, deadline);
                    return null;
                }));
            }
            for (Future<?> f : futures) f.get();
        } finally {
            pool.shutdownNow();
        }
        Base fin = base;
        List<InputRow> out = new ArrayList<InputRow>(fin.length());
        for (int i = 0; i < fin.length(); i++) out.add(row(fin.keys[i], fin.yaw[i], template));
        return out;
    }

    private void work(Simulator sim, Random rnd, long deadline) {
        InputRow scratch = scratch();
        while (!cancelled && !Thread.currentThread().isInterrupted() && System.nanoTime() < deadline) {
            if (stallNanos > 0L && System.nanoTime() - startedNanos - lastImprovedNanos > stallNanos) return;
            Base b = base;
            int n = b.length();
            if (n < 2) return;
            int j = 1 + rnd.nextInt(n);
            int maxW = Math.min(maxWindow, j);
            if (maxW < 2) continue;
            int w = 2 + rnd.nextInt(maxW - 1);
            int a = j - w;
            windows.incrementAndGet();
            attempt(sim, rnd, b, a, j, scratch, deadline);
        }
    }

    private void attempt(Simulator sim, Random rnd, Base b, int a, int j, InputRow scratch, long deadline) {
        int w = j - a;
        int drop = w >= 6 && rnd.nextDouble() < dropTwoShare ? 2 : 1;
        int m = w - drop;
        RouteProbe target = b.probes[j];
        int[] bestKeys = null;
        float[] bestYaw = null;
        double best = Double.POSITIVE_INFINITY;
        for (int d = 0; d + drop <= w; d++) {
            int[] ck = new int[m];
            float[] cy = new float[m];
            int k = 0;
            float carry = 0f;
            for (int i = 0; i < w; i++) {
                if (i >= d && i < d + drop) {
                    carry += b.yaw[a + i];
                    continue;
                }
                ck[k] = b.keys[a + i];
                cy[k] = b.yaw[a + i] + carry;
                carry = 0f;
                k++;
            }
            if (carry != 0f && m > 0) cy[m - 1] += carry;
            double f = window(sim, b.states[a], a, ck, cy, target, scratch);
            if (f < best) {
                best = f;
                bestKeys = ck;
                bestYaw = cy;
            }
        }
        if (bestKeys == null) return;
        int checks = 0;
        for (int it = 0; it < iterations && !cancelled; it++) {
            if ((it & 31) == 0 && System.nanoTime() >= deadline) return;
            if (base.version != b.version) return;
            int[] ck = bestKeys.clone();
            float[] cy = bestYaw.clone();
            mutate(rnd, ck, cy);
            double f = window(sim, b.states[a], a, ck, cy, target, scratch);
            if (f <= best) {
                boolean better = f < best;
                best = f;
                bestKeys = ck;
                bestYaw = cy;
                if (better && best < checkTolerance && checks < 8) {
                    checks++;
                    if (tryInstall(sim, rnd, b, a, j, bestKeys, bestYaw, scratch, deadline, best < 0.01)) return;
                }
            }
        }
        if (best < checkTolerance) tryInstall(sim, rnd, b, a, j, bestKeys, bestYaw, scratch, deadline, true);
    }

    private boolean tryInstall(Simulator sim, Random rnd, Base b, int a, int j, int[] wk, float[] wy, InputRow scratch,
                               long deadline, boolean repair) {
        int n = b.length();
        int len = n - (j - a - wk.length);
        int[] keys = new int[len];
        float[] yaw = new float[len];
        System.arraycopy(b.keys, 0, keys, 0, a);
        System.arraycopy(b.yaw, 0, yaw, 0, a);
        System.arraycopy(wk, 0, keys, a, wk.length);
        System.arraycopy(wy, 0, yaw, a, wy.length);
        System.arraycopy(b.keys, j, keys, a + wk.length, n - j);
        System.arraycopy(b.yaw, j, yaw, a + wk.length, n - j);
        int reach = reachFrom(sim, b.states[a], a, keys, yaw, scratch);
        if (reach < 0 && repair) {
            float[] fixed = repairTail(sim, rnd, b.states[a], a, keys, yaw, a + wk.length, scratch, deadline);
            if (fixed != null) {
                yaw = fixed;
                reach = reachFrom(sim, b.states[a], a, keys, yaw, scratch);
            }
        }
        if (reach < 0) return false;
        int[] k2 = new int[reach];
        float[] y2 = new float[reach];
        System.arraycopy(keys, 0, k2, 0, reach);
        System.arraycopy(yaw, 0, y2, 0, reach);
        synchronized (this) {
            if (base.version != b.version) return false;
            Base nb = build(sim, k2, y2, b.version + 1);
            if (nb == null || nb.length() >= b.length()) return false;
            base = nb;
            improvements++;
            lastImprovedNanos = System.nanoTime() - startedNanos;
            history.add(String.format(Locale.ROOT, "window %d..%d -> %d at %.1f s", a, j, nb.length(), lastImprovedNanos / 1e9));
        }
        return true;
    }

    private float[] repairTail(Simulator sim, Random rnd, Checkpoint from, int fromRow, int[] keys, float[] yaw, int tailStart,
                               InputRow scratch, long deadline) {
        int len = keys.length;
        if (tailStart >= len) return null;
        float[] best = yaw.clone();
        double bestMiss = missFrom(sim, from, fromRow, keys, best, scratch);
        for (int it = 0; it < tailIterations && !cancelled; it++) {
            if (System.nanoTime() >= deadline) return null;
            float[] cy = best.clone();
            int t = tailStart + rnd.nextInt(len - tailStart);
            cy[t] += (float) (rnd.nextGaussian() * SIGMAS[rnd.nextInt(4)]);
            double miss = missFrom(sim, from, fromRow, keys, cy, scratch);
            if (miss <= bestMiss) {
                bestMiss = miss;
                best = cy;
                if (miss == 0.0) return best;
            }
        }
        return null;
    }

    private void mutate(Random rnd, int[] keys, float[] yaw) {
        int m = keys.length;
        int t = rnd.nextInt(m);
        double r = rnd.nextDouble();
        if (r < 0.7) {
            yaw[t] += (float) (rnd.nextGaussian() * SIGMAS[rnd.nextInt(SIGMAS.length)]);
        } else if (r < 0.8 && m > 1) {
            int u = rnd.nextInt(m);
            float s = (float) (rnd.nextGaussian() * SIGMAS[rnd.nextInt(SIGMAS.length)]);
            yaw[t] += s;
            yaw[u] -= s;
        } else if (r < 0.9) {
            keys[t] ^= 1 << rnd.nextInt(MUTABLE_KEYS);
        } else {
            int u = rnd.nextBoolean() ? Math.max(0, t - 1) : Math.min(m - 1, t + 1);
            keys[t] = keys[u];
        }
    }

    private double window(Simulator sim, Checkpoint from, int fromRow, int[] keys, float[] yaw, RouteProbe target, InputRow scratch) {
        sim.restoreCheckpoint(from);
        for (int i = 0; i < keys.length; i++) step(sim, fromRow + i, keys[i], yaw[i], scratch);
        sim.setBlockPatches(Collections.emptyList());
        return mismatch(RouteProbe.read(sim), target);
    }

    private int reachFrom(Simulator sim, Checkpoint from, int fromRow, int[] keys, float[] yaw, InputRow scratch) {
        sim.restoreCheckpoint(from);
        int reach = -1;
        for (int i = fromRow; i < keys.length; i++) {
            step(sim, i, keys[i], yaw[i], scratch);
            if (goal.reached(RouteProbe.read(sim))) {
                reach = i + 1;
                break;
            }
        }
        sim.setBlockPatches(Collections.emptyList());
        return reach;
    }

    private double missFrom(Simulator sim, Checkpoint from, int fromRow, int[] keys, float[] yaw, InputRow scratch) {
        sim.restoreCheckpoint(from);
        double best = Double.POSITIVE_INFINITY;
        for (int i = fromRow; i < keys.length; i++) {
            step(sim, i, keys[i], yaw[i], scratch);
            if (i >= keys.length - 3) {
                RouteProbe p = RouteProbe.read(sim);
                if (goal.reached(p)) {
                    best = 0.0;
                    break;
                }
                best = Math.min(best, goalMiss(p));
            }
        }
        sim.setBlockPatches(Collections.emptyList());
        return best;
    }

    private double goalMiss(RouteProbe p) {
        AABB r = goal.region();
        double d = 0.0;
        d += outside(p.position.x, r.min.x, r.max.x);
        d += outside(p.position.z, r.min.z, r.max.z);
        if (!Double.isInfinite(r.min.y) || !Double.isInfinite(r.max.y)) d += outside(p.position.y, r.min.y, r.max.y);
        if (!p.onGround) d += 0.05;
        return d;
    }

    private static double outside(double v, double lo, double hi) {
        if (v < lo) return lo - v;
        if (v > hi) return v - hi;
        return 0.0;
    }

    private static double mismatch(RouteProbe p, RouteProbe q) {
        double d = Math.abs(p.position.x - q.position.x) + Math.abs(p.position.y - q.position.y) + Math.abs(p.position.z - q.position.z);
        d += 4.0 * (Math.abs(p.velocity.x - q.velocity.x) + Math.abs(p.velocity.y - q.velocity.y) + Math.abs(p.velocity.z - q.velocity.z));
        if (p.onGround != q.onGround) d += 1.0;
        if (p.medium != q.medium) d += 1.0;
        if (p.sprinting != q.sprinting) d += 0.5;
        if (p.sneaking != q.sneaking) d += 0.5;
        return d;
    }

    private void step(Simulator sim, int i, int mask, float yaw, InputRow scratch) {
        for (int k = 0; k < KEYS.length; k++) scratch.setKeyActive(KEYS[k], (mask & (1 << k)) != 0);
        scratch.setYaw(yaw == 0f ? null : Float.valueOf(yaw));
        sim.setBlockPatches(patches.at(startRow + i));
        sim.applyInput(scratch);
        sim.tick();
    }

    private InputRow scratch() {
        InputRow r = new InputRow();
        if (template != null) {
            r.copyEffectsFrom(template);
            r.setHotbarSlot(template.getHotbarSlot());
        }
        return r;
    }

    private Base build(Simulator sim, int[] keys, float[] yaw, int version) {
        int n = keys.length;
        Checkpoint[] states = new Checkpoint[n + 1];
        RouteProbe[] probes = new RouteProbe[n + 1];
        InputRow scratch = scratch();
        sim.restoreCheckpoint(start);
        states[0] = sim.saveCheckpoint();
        probes[0] = RouteProbe.read(sim);
        for (int i = 0; i < n; i++) {
            step(sim, i, keys[i], yaw[i], scratch);
            states[i + 1] = sim.saveCheckpoint();
            probes[i + 1] = RouteProbe.read(sim);
            if (goal.reached(probes[i + 1]) && i + 1 < n) {
                sim.setBlockPatches(Collections.emptyList());
                int[] k2 = new int[i + 1];
                float[] y2 = new float[i + 1];
                System.arraycopy(keys, 0, k2, 0, i + 1);
                System.arraycopy(yaw, 0, y2, 0, i + 1);
                return build(sim, k2, y2, version);
            }
        }
        sim.setBlockPatches(Collections.emptyList());
        if (!goal.reached(probes[n])) return null;
        return new Base(keys, yaw, states, probes, version);
    }

    private static InputRow row(int mask, float yaw, InputRow template) {
        InputRow r = new InputRow();
        if (template != null) {
            r.copyEffectsFrom(template);
            r.setHotbarSlot(template.getHotbarSlot());
        }
        for (int k = 0; k < KEYS.length; k++) if ((mask & (1 << k)) != 0) r.setKeyActive(KEYS[k], true);
        if (yaw != 0f) r.setYaw(yaw);
        return r;
    }
}

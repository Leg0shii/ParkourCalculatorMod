package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

public final class RouteWindows {

    public interface Env {
        Simulator newSim();

        DistanceField field(AABB region, Vec3dCore from);
    }

    private final Env env;
    private final Simulator sim;
    private final Checkpoint start;
    private final int startRow;
    private final InputRow template;
    private final RouteGoal goal;
    private final RouteSearch.Patches patches;
    private final Supplier<RouteSearchConfig> base;
    private final int threads;
    private int[] lengths = {8, 12, 16, 20, 25, 30};
    private int stride = 2;
    private int windowBeam = 600;
    private int slack = 1;
    private int reached;
    private double positionTolerance = 0.05;
    private double velocityTolerance = 0.03;
    private double yawTolerance = 15.0;
    private long windowNanos = 4_000_000_000L;
    private volatile boolean cancelled;
    private int searches;
    private int improvements;
    private long lastImprovedNanos;
    private final List<String> history = new ArrayList<String>();

    public RouteWindows(Env env, Simulator sim, Checkpoint start, int startRow, InputRow template, RouteGoal goal,
                        RouteSearch.Patches patches, Supplier<RouteSearchConfig> base, int threads) {
        this.env = env;
        this.sim = sim;
        this.start = start;
        this.startRow = startRow;
        this.template = template;
        this.goal = goal;
        this.patches = patches == null ? RouteSearch.Patches.NONE : patches;
        this.base = base;
        this.threads = Math.max(1, threads);
    }

    public RouteWindows lengths(int... l) {
        lengths = l.clone();
        return this;
    }

    public RouteWindows stride(int s) {
        stride = Math.max(1, s);
        return this;
    }

    public RouteWindows beam(int b) {
        windowBeam = b;
        return this;
    }

    public RouteWindows tolerance(double position, double velocity, double yaw) {
        positionTolerance = position;
        velocityTolerance = velocity;
        yawTolerance = yaw;
        return this;
    }

    public RouteWindows slack(int s) {
        slack = s;
        return this;
    }

    public int reached() {
        return reached;
    }

    public void cancel() {
        cancelled = true;
    }

    public int searches() {
        return searches;
    }

    public int improvements() {
        return improvements;
    }

    public long lastImprovedNanos() {
        return lastImprovedNanos;
    }

    public List<String> history() {
        return history;
    }

    public List<InputRow> improve(List<InputRow> found, long budgetNanos) {
        long t0 = System.nanoTime();
        long deadline = t0 + budgetNanos;
        List<InputRow> best = found;
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "pkc-route-window");
            t.setDaemon(true);
            return t;
        });
        final List<Simulator> sims = new ArrayList<Simulator>();
        for (int i = 0; i < threads; i++) sims.add(env.newSim());
        try {
            boolean again = true;
            while (again && !done(deadline)) {
                again = false;
                final List<Checkpoint> states = new ArrayList<Checkpoint>();
                final List<RouteProbe> probes = new ArrayList<RouteProbe>();
                trace(best, states, probes);
                List<int[]> windows = new ArrayList<int[]>();
                for (int i = 0; i < best.size(); i += stride) {
                    for (int w : lengths) {
                        int j = i + w;
                        if (j > best.size()) break;
                        windows.add(new int[]{i, j});
                    }
                }
                for (int from = 0; from < windows.size() && !done(deadline); from += threads) {
                    final List<int[]> batch = windows.subList(from, Math.min(windows.size(), from + threads));
                    List<Future<List<InputRow>>> futures = new ArrayList<Future<List<InputRow>>>();
                    for (int k = 0; k < batch.size(); k++) {
                        final int[] win = batch.get(k);
                        final Simulator ws = sims.get(k);
                        final long until = Math.min(deadline, System.nanoTime() + windowNanos);
                        futures.add(pool.submit(new Callable<List<InputRow>>() {
                            @Override
                            public List<InputRow> call() {
                                return window(ws, states.get(win[0]), probes.get(win[0]), probes.get(win[1]), win[0],
                                        win[1] - win[0] - slack, until);
                            }
                        }));
                    }
                    List<Object[]> hits = new ArrayList<Object[]>();
                    for (int k = 0; k < futures.size(); k++) {
                        List<InputRow> r;
                        try {
                            r = futures.get(k).get();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                        searches++;
                        if (r != null) reached++;
                        int[] wk = batch.get(k);
                        if (r != null && r.size() < wk[1] - wk[0]) hits.add(new Object[]{wk, r});
                    }
                    Collections.sort(hits, new Comparator<Object[]>() {
                        @Override
                        public int compare(Object[] a, Object[] b) {
                            int[] wa = (int[]) a[0];
                            int[] wb = (int[]) b[0];
                            @SuppressWarnings("unchecked")
                            int sa = wa[1] - wa[0] - ((List<InputRow>) a[1]).size();
                            @SuppressWarnings("unchecked")
                            int sb = wb[1] - wb[0] - ((List<InputRow>) b[1]).size();
                            if (sa != sb) return sb - sa;
                            return wa[0] - wb[0];
                        }
                    });
                    for (Object[] h : hits) {
                        int[] win = (int[]) h[0];
                        @SuppressWarnings("unchecked")
                        List<InputRow> part = (List<InputRow>) h[1];
                        List<InputRow> spliced = splice(best, win[0], win[1], part, probes.get(win[1]));
                        List<InputRow> valid = validate(spliced);
                        if (valid != null && valid.size() < best.size()) {
                            history.add(String.format(java.util.Locale.ROOT, "window %d..%d -> %d at %.1f s", win[0], win[1],
                                    valid.size(), (System.nanoTime() - t0) / 1e9));
                            best = valid;
                            improvements++;
                            lastImprovedNanos = System.nanoTime() - t0;
                            again = true;
                            break;
                        }
                    }
                    if (again) break;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return best;
    }

    private boolean done(long deadline) {
        return cancelled || System.nanoTime() >= deadline;
    }

    private List<InputRow> window(Simulator ws, Checkpoint from, RouteProbe origin, final RouteProbe target, int offset,
                                  int maxTicks, long until) {
        if (maxTicks <= 0) return null;
        RouteSearchConfig c = base.get();
        c.reference = Collections.emptyList();
        c.archive = false;
        c.maxTicks = maxTicks;
        c.beamWidth = windowBeam;
        final AABB region = new AABB(
                new Vec3dCore(target.position.x - positionTolerance, target.position.y - positionTolerance,
                        target.position.z - positionTolerance),
                new Vec3dCore(target.position.x + positionTolerance, target.position.y + positionTolerance,
                        target.position.z + positionTolerance));
        c.field = env.field(region, origin.position);
        RouteGoal near = new RouteGoal() {
            @Override
            public boolean reached(RouteProbe p) {
                if (p.onGround != target.onGround || p.medium != target.medium || p.sneaking != target.sneaking) return false;
                if (Math.abs(p.position.x - target.position.x) > positionTolerance) return false;
                if (Math.abs(p.position.y - target.position.y) > positionTolerance) return false;
                if (Math.abs(p.position.z - target.position.z) > positionTolerance) return false;
                if (Math.abs(p.velocity.x - target.velocity.x) > velocityTolerance) return false;
                if (Math.abs(p.velocity.y - target.velocity.y) > velocityTolerance) return false;
                if (Math.abs(p.velocity.z - target.velocity.z) > velocityTolerance) return false;
                return Math.abs(wrap(p.yaw - target.yaw)) <= yawTolerance;
            }

            @Override
            public AABB region() {
                return region;
            }
        };
        RouteSearch s = new RouteSearch(ws, from, startRow + offset, template, near, c, patches);
        RouteSearch.Status st = s.run(Math.max(1L, until - System.nanoTime()));
        if (st == RouteSearch.Status.RUNNING) {
            s.cancel();
            s.run(1_000_000L);
            return null;
        }
        return st == RouteSearch.Status.FOUND ? s.rows() : null;
    }

    private List<InputRow> splice(List<InputRow> best, int i, int j, List<InputRow> part, RouteProbe oldAtJ) {
        List<InputRow> out = new ArrayList<InputRow>(best.subList(0, i));
        out.addAll(part);
        sim.restoreCheckpoint(start);
        for (int k = 0; k < out.size(); k++) step(out.get(k), startRow + k);
        float newYaw = sim.getCurrentYaw();
        for (int k = j; k < best.size(); k++) {
            InputRow r = best.get(k);
            if (k == j) {
                float fix = (float) wrap(oldAtJ.yaw - newYaw);
                if (Math.abs(fix) > 1.0e-4f) {
                    r = r.copy();
                    Float y = r.getYaw();
                    float d = (y == null ? 0f : y) + fix;
                    r.setYaw(d == 0f ? null : Float.valueOf(d));
                }
            }
            out.add(r);
        }
        return out;
    }

    private List<InputRow> validate(List<InputRow> rows) {
        sim.restoreCheckpoint(start);
        for (int k = 0; k < rows.size(); k++) {
            step(rows.get(k), startRow + k);
            if (goal.reached(RouteProbe.read(sim))) return new ArrayList<InputRow>(rows.subList(0, k + 1));
        }
        return null;
    }

    private void trace(List<InputRow> rows, List<Checkpoint> states, List<RouteProbe> probes) {
        sim.restoreCheckpoint(start);
        states.add(sim.saveCheckpoint());
        probes.add(RouteProbe.read(sim));
        for (int k = 0; k < rows.size(); k++) {
            step(rows.get(k), startRow + k);
            states.add(sim.saveCheckpoint());
            probes.add(RouteProbe.read(sim));
        }
    }

    private void step(InputRow row, int index) {
        sim.setBlockPatches(patches.at(index));
        sim.applyInput(row);
        sim.tick();
    }

    private static double wrap(double d) {
        d %= 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }
}

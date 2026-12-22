package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class RouteShortener {

    public interface Searches {
        RouteSearch create(Checkpoint start, int startRow, RouteSearchConfig config);
    }

    private final Simulator sim;
    private final Checkpoint start;
    private final int startRow;
    private final RouteSearch.Patches patches;
    private final Supplier<RouteSearchConfig> base;
    private final Searches searches;
    private final List<Consumer<RouteSearchConfig>> variants = new ArrayList<Consumer<RouteSearchConfig>>();
    private int suffixMin = 8;
    private int suffixStep = 4;
    private int suffixWider = 3;
    private volatile boolean cancelled;
    private volatile RouteSearch current;
    private long expanded;
    private long elapsedNanos;
    private int runs;
    private int improvements;
    private long lastImprovedNanos;
    private long stallNanos;
    private long startedNanos;
    private final List<String> history = new ArrayList<String>();
    private final List<Consumer<RouteSearchConfig>> suffixTweaks = new ArrayList<Consumer<RouteSearchConfig>>();

    public RouteShortener(Simulator sim, Checkpoint start, int startRow, RouteSearch.Patches patches,
                          Supplier<RouteSearchConfig> base, Searches searches) {
        this.sim = sim;
        this.start = start;
        this.startRow = startRow;
        this.patches = patches == null ? RouteSearch.Patches.NONE : patches;
        this.base = base;
        this.searches = searches;
    }

    public RouteShortener variant(Consumer<RouteSearchConfig> v) {
        variants.add(v);
        return this;
    }

    public RouteShortener suffix(int min, int step, int wider) {
        suffixMin = min;
        suffixStep = step;
        suffixWider = wider;
        return this;
    }

    public void cancel() {
        cancelled = true;
        RouteSearch s = current;
        if (s != null) s.cancel();
    }

    public RouteSearch current() {
        return current;
    }

    public long expanded() {
        RouteSearch s = current;
        return expanded + (s == null ? 0 : s.expanded());
    }

    public long elapsedNanos() {
        RouteSearch s = current;
        return elapsedNanos + (s == null ? 0 : s.elapsedNanos());
    }

    public int searchCount() {
        return runs;
    }

    public List<String> history() {
        return history;
    }

    public RouteShortener suffixTweak(Consumer<RouteSearchConfig> t) {
        suffixTweaks.add(t);
        return this;
    }

    public RouteShortener stall(long nanos) {
        stallNanos = Math.max(0L, nanos);
        return this;
    }

    private Consumer<List<InputRow>> onBest;
    private long stallSims;
    private long idleSims;
    private volatile long liveSims;
    private static final long STALL_SLICE_NANOS = 200_000_000L;
    private static final long STALL_STRETCH = 3L;

    public RouteShortener stallSims(long sims) {
        stallSims = Math.max(0L, sims);
        return this;
    }

    public RouteShortener onBest(Consumer<List<InputRow>> listener) {
        onBest = listener;
        return this;
    }

    public long lastImprovedNanos() {
        return lastImprovedNanos;
    }

    public int improvements() {
        return improvements;
    }

    public List<InputRow> shorten(List<InputRow> found, long budgetNanos) {
        long deadline = System.nanoTime() + budgetNanos;
        List<InputRow> best = found;
        long t0 = System.nanoTime();
        startedNanos = t0;
        lastImprovedNanos = 0L;
        idleSims = 0L;
        int index = 0;
        for (Consumer<RouteSearchConfig> v : variants) {
            index++;
            if (best.size() <= 1 || done(deadline)) return best;
            RouteSearchConfig c = config(best.size() - 1);
            v.accept(c);
            c.maxTicks = best.size() - 1;
            List<InputRow> r = run(start, startRow, c, deadline);
            if (r != null && r.size() < best.size()) {
                best = r;
                improvements++;
                lastImprovedNanos = System.nanoTime() - t0;
                history.add(String.format(java.util.Locale.ROOT, "variant %d -> %d at %.1f s", index, best.size(), (System.nanoTime() - t0) / 1e9));
                idleSims = 0L;
                if (onBest != null) onBest.accept(best);
            }
        }
        boolean again = true;
        while (again) {
            again = false;
            for (int k = best.size() - suffixMin; k >= suffixStep; k -= suffixStep) {
                if (done(deadline)) return best;
                Checkpoint at = replay(best, k);
                RouteSearchConfig c = config(best.size() - k - 1);
                c.beamWidth *= suffixWider;
                for (Consumer<RouteSearchConfig> t : suffixTweaks) t.accept(c);
                c.maxTicks = best.size() - k - 1;
                List<InputRow> r = run(at, startRow + k, c, deadline);
                if (r != null && k + r.size() < best.size()) {
                    List<InputRow> joined = new ArrayList<InputRow>(best.subList(0, k));
                    joined.addAll(r);
                    best = joined;
                    improvements++;
                    lastImprovedNanos = System.nanoTime() - t0;
                    history.add(String.format(java.util.Locale.ROOT, "suffix from %d -> %d at %.1f s", k, best.size(), (System.nanoTime() - t0) / 1e9));
                    idleSims = 0L;
                    if (onBest != null) onBest.accept(best);
                    again = true;
                    break;
                }
            }
        }
        return best;
    }

    private boolean done(long deadline) {
        return cancelled || System.nanoTime() >= limit(deadline);
    }

    private long limit(long deadline) {
        if (stallNanos <= 0L) return deadline;
        long stretch = stallSims > 0L && idleSims + liveSims < stallSims ? STALL_STRETCH : 1L;
        return Math.min(deadline, startedNanos + lastImprovedNanos + stretch * stallNanos);
    }

    private RouteSearchConfig config(int maxTicks) {
        RouteSearchConfig c = base.get();
        c.reference = Collections.emptyList();
        c.archive = false;
        c.maxTicks = maxTicks;
        return c;
    }

    private List<InputRow> run(Checkpoint from, int row, RouteSearchConfig c, long deadline) {
        if (c.maxTicks <= 0) return null;
        RouteSearch s = searches.create(from, row, c);
        current = s;
        runs++;
        if (cancelled) s.cancel();
        RouteSearch.Status st = s.status();
        while (st == RouteSearch.Status.RUNNING && !cancelled) {
            long left = limit(deadline) - System.nanoTime();
            if (left <= 0L) break;
            st = s.run(stallSims > 0L ? Math.min(left, STALL_SLICE_NANOS) : left);
            liveSims = s.simTicks();
        }
        idleSims += s.simTicks();
        liveSims = 0L;
        if (st == RouteSearch.Status.RUNNING) {
            s.cancel();
            s.run(1_000_000L);
        }
        expanded += s.expanded();
        elapsedNanos += s.elapsedNanos();
        current = null;
        return st == RouteSearch.Status.FOUND ? s.rows() : null;
    }

    private Checkpoint replay(List<InputRow> rows, int count) {
        sim.restoreCheckpoint(start);
        for (int i = 0; i < count; i++) {
            sim.setBlockPatches(patches.at(startRow + i));
            sim.applyInput(rows.get(i));
            sim.tick();
        }
        Checkpoint cp = sim.saveCheckpoint();
        sim.setBlockPatches(Collections.emptyList());
        return cp;
    }
}

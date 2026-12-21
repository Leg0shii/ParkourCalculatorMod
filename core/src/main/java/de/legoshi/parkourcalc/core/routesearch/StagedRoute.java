package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class StagedRoute {

    public interface Setup {

        RouteSearchConfig config(DistanceField field);

        List<Simulator> workers();

        DistanceField field(Vec3dCore from, AABB region);
    }

    private static final long SLICE_NANOS = 200_000_000L;
    private static final double[] MOMENTUM = {0.0, 4.0};

    private final Simulator sim;
    private final FastWorld world;
    private final FastWorld[] timeline;
    private final Checkpoint start;
    private final int startRow;
    private final InputRow template;
    private final RouteGoal goal;
    private final DistanceField field;
    private final RouteSearch.Patches patches;
    private final Setup setup;
    private final int landers;
    private final List<int[]> columns;
    private final StringBuilder note = new StringBuilder();
    private final List<String> trail = new ArrayList<String>();
    private volatile boolean cancelled;
    private volatile RouteSearch search;
    private volatile int stage;

    public StagedRoute(Simulator sim, FastWorld world, FastWorld[] timeline, Checkpoint start, int startRow,
                       InputRow template, RouteGoal goal, DistanceField field, RouteSearch.Patches patches, Setup setup,
                       int landers) {
        this.sim = sim;
        this.world = world;
        this.timeline = timeline;
        this.start = start;
        this.startRow = startRow;
        this.template = template;
        this.goal = goal;
        this.field = field;
        this.patches = patches == null ? RouteSearch.Patches.NONE : patches;
        this.setup = setup;
        this.landers = landers;
        sim.restoreCheckpoint(start);
        this.columns = field == null ? new ArrayList<int[]>() : field.climbColumns(RouteProbe.read(sim));
    }

    public int stages() {
        return columns.size();
    }

    public int stage() {
        return stage;
    }

    public String note() {
        synchronized (note) {
            return note.toString();
        }
    }

    public List<String> trail() {
        synchronized (trail) {
            return new ArrayList<String>(trail);
        }
    }

    public void cancel() {
        cancelled = true;
        RouteSearch s = search;
        if (s != null) {
            s.cancel();
        }
    }

    public List<InputRow> run(long budgetNanos) {
        if (columns.isEmpty()) {
            return null;
        }
        long began = System.nanoTime();
        long end = began + budgetNanos;
        List<InputRow> rows = new ArrayList<InputRow>();
        Checkpoint from = start;
        sim.restoreCheckpoint(start);
        Vec3dCore at = sim.getCurrentPosition();
        for (int i = 0; i <= columns.size() && !cancelled; i++) {
            stage = i;
            boolean last = i == columns.size();
            RouteGoal target = goal;
            DistanceField toward = field;
            if (!last) {
                int[] c = columns.get(i);
                target = new ColumnGoal(c[0], c[1], c[2], c[3]);
                toward = setup.field(at, target.region());
            }
            long now = System.nanoTime();
            long legEnd = last ? end : now + (end - now) / 2L;
            List<InputRow> leg = leg(from, rows.size(), target, toward, legEnd, began);
            if (leg == null) {
                return null;
            }
            sim.restoreCheckpoint(from);
            for (int k = 0; k < leg.size(); k++) {
                sim.setBlockPatches(patches.at(startRow + rows.size() + k));
                sim.applyInput(leg.get(k));
                sim.tick();
            }
            sim.setBlockPatches(Collections.<BlockPatch>emptyList());
            rows.addAll(leg);
            from = sim.saveCheckpoint();
            at = sim.getCurrentPosition();
        }
        return cancelled ? null : rows;
    }

    private List<InputRow> leg(Checkpoint from, int offset, RouteGoal target, DistanceField toward, long end, long began) {
        List<Simulator> workers = setup.workers();
        RouteSearch[] members = new RouteSearch[MOMENTUM.length];
        for (int m = 0; m < members.length; m++) {
            RouteSearchConfig config = setup.config(toward);
            config.momentumWeight = MOMENTUM[m];
            members[m] = new RouteSearch(sim, from, startRow + offset, template, target, config, patches);
            if (workers != null && workers.size() > 1) {
                members[m].setWorkers(workers);
            }
        }
        FastWorld[] worlds = null;
        if (timeline != null) {
            worlds = new FastWorld[timeline.length];
            for (int i = 0; i < worlds.length; i++) {
                worlds[i] = timeline[Math.min(timeline.length - 1, i + offset)];
            }
        }
        WaveRoute wave = new WaveRoute(worlds != null ? worlds[0] : world, from, target, toward, template).timeline(worlds);
        RouteLander lander = new RouteLander(wave, landers);
        List<InputRow> rows = null;
        String how = "";
        int turn = 0;
        int live = members.length;
        try {
            while (!cancelled && live > 0 && rows == null && System.nanoTime() < end) {
                int member = turn++ % members.length;
                RouteSearch s = members[member];
                if (s.status() != RouteSearch.Status.RUNNING) {
                    continue;
                }
                search = s;
                if (cancelled) {
                    break;
                }
                RouteSearch.Status status = s.run(Math.min(SLICE_NANOS, Math.max(1L, end - System.nanoTime())));
                lander.offer(s.nearMisses(), member);
                if (status == RouteSearch.Status.FOUND) {
                    rows = s.rows();
                    how = "beam";
                } else if (status != RouteSearch.Status.RUNNING) {
                    live--;
                }
                List<InputRow> landed = lander.best();
                if (rows == null && landed != null) {
                    rows = landed;
                    how = lander.note();
                }
            }
        } finally {
            int depth = 0;
            int misses = 0;
            for (RouteSearch s : members) {
                if (s.status() == RouteSearch.Status.RUNNING) {
                    s.cancel();
                    s.run(1_000_000L);
                }
                depth = Math.max(depth, s.depth());
                misses += s.nearMisses().size();
            }
            synchronized (note) {
                note.append(String.format(Locale.ROOT, "%sstage %d of %d %s at %.1fs (%s, depth %d, misses %d, tries %d)",
                        note.length() == 0 ? "" : ", ", stage + 1, columns.size() + 1,
                        rows == null ? "nothing" : rows.size() + " ticks", (System.nanoTime() - began) / 1e9,
                        how.isEmpty() ? "no hit" : how, depth, misses, lander.tries()));
            }
            synchronized (trail) {
                trail.add("stage " + (stage + 1) + " " + lander.trail());
            }
            lander.close();
            search = null;
        }
        return rows;
    }
}

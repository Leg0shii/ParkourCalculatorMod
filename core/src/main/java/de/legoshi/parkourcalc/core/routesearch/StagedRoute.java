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
    private static final double[][] MEMBERS = members(System.getProperty("pkc.route.stagedMembers", "0,1;4,1;4,0.34"));

    private static double[][] members(String spec) {
        String[] parts = spec.split(";");
        double[][] out = new double[parts.length][];
        for (int i = 0; i < parts.length; i++) {
            String[] f = parts[i].split(",");
            out[i] = new double[]{Double.parseDouble(f[0].trim()), Double.parseDouble(f[1].trim())};
        }
        return out;
    }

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
    private final List<int[]> anchors;
    private final List<List<int[]>> plans = new ArrayList<List<int[]>>();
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
        this.anchors = field == null ? new ArrayList<int[]>() : field.anchors(RouteProbe.read(sim));
        if (!anchors.isEmpty()) {
            plans.add(anchors);
        }
        if (anchors.size() > 1) {
            plans.add(Collections.singletonList(anchors.get(anchors.size() - 1)));
        }
    }

    public int stages() {
        return anchors.size();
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
        if (plans.isEmpty()) {
            return null;
        }
        long began = System.nanoTime();
        long end = began + budgetNanos;
        Plan[] running = new Plan[plans.size()];
        for (int i = 0; i < running.length; i++) {
            running[i] = new Plan(i, plans.get(i), began, end);
        }
        try {
            int live = running.length;
            int turn = 0;
            while (!cancelled && live > 0 && System.nanoTime() < end) {
                Plan plan = running[turn++ % running.length];
                if (plan.dead) {
                    continue;
                }
                List<InputRow> rows = plan.step();
                if (rows != null) {
                    return cancelled ? null : rows;
                }
                if (plan.dead) {
                    live--;
                }
            }
            return null;
        } finally {
            for (Plan plan : running) {
                plan.close();
            }
            search = null;
        }
    }

    private static RouteGoal target(int[] anchor) {
        if (anchor[0] == DistanceField.ANCHOR_WATER) {
            return new WaterGoal(anchor[1], anchor[2], anchor[3], anchor[4]);
        }
        return new ColumnGoal(anchor[1], anchor[2], anchor[3], anchor[4]);
    }

    private final class Plan {

        private final int id;
        private final List<int[]> targets;
        private final long began;
        private final long end;
        private final List<InputRow> rows = new ArrayList<InputRow>();
        private Checkpoint from = start;
        private Vec3dCore at;
        private int index;
        private Leg leg;
        private boolean dead;

        Plan(int id, List<int[]> targets, long began, long end) {
            this.id = id;
            this.targets = targets;
            this.began = began;
            this.end = end;
            sim.restoreCheckpoint(start);
            this.at = sim.getCurrentPosition();
        }

        List<InputRow> step() {
            if (leg == null) {
                boolean last = index == targets.size();
                RouteGoal target = last ? goal : target(targets.get(index));
                DistanceField toward = last ? field : setup.field(at, target.region());
                leg = new Leg(from, rows.size(), target, toward, end);
                stage = Math.max(stage, index);
            }
            leg.step();
            if (leg.rows != null) {
                List<InputRow> found = leg.rows;
                closeLeg();
                sim.restoreCheckpoint(from);
                for (int k = 0; k < found.size(); k++) {
                    sim.setBlockPatches(patches.at(startRow + rows.size() + k));
                    sim.applyInput(found.get(k));
                    sim.tick();
                }
                sim.setBlockPatches(Collections.<BlockPatch>emptyList());
                rows.addAll(found);
                from = sim.saveCheckpoint();
                at = sim.getCurrentPosition();
                index++;
                if (index > targets.size()) {
                    dead = true;
                    return rows;
                }
            } else if (leg.over) {
                closeLeg();
                dead = true;
            }
            return null;
        }

        void close() {
            if (leg != null) {
                closeLeg();
            }
        }

        private void closeLeg() {
            String label = plans.size() > 1 ? "plan " + (id + 1) + " " : "";
            String tried = leg.lander.trail().toString();
            String line = leg.close();
            synchronized (note) {
                note.append(String.format(Locale.ROOT, "%s%sstage %d of %d %s at %.1fs %s", note.length() == 0 ? "" : ", ",
                        label, index + 1, targets.size() + 1, leg.rows == null ? "nothing" : leg.rows.size() + " ticks",
                        (System.nanoTime() - began) / 1e9, line));
            }
            synchronized (trail) {
                trail.add(label + "stage " + (index + 1) + " " + tried);
            }
            leg = null;
        }
    }

    private final class Leg {

        private final RouteSearch[] members = new RouteSearch[MEMBERS.length];
        private final RouteLander lander;
        private final long end;
        private List<InputRow> rows;
        private String how = "";
        private int turn;
        private int live = MEMBERS.length;
        private boolean over;

        Leg(Checkpoint from, int offset, RouteGoal target, DistanceField toward, long end) {
            this.end = end;
            List<Simulator> workers = setup.workers();
            for (int m = 0; m < members.length; m++) {
                RouteSearchConfig config = setup.config(toward);
                config.momentumWeight = MEMBERS[m][0];
                config.beamWidth = Math.max(1, (int) Math.round(config.beamWidth * MEMBERS[m][1]));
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
            this.lander = new RouteLander(wave, landers);
        }

        void step() {
            for (int tries = 0; tries < members.length && !cancelled && rows == null; tries++) {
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
                break;
            }
            List<InputRow> landed = lander.best();
            if (rows == null && landed != null) {
                rows = landed;
                how = lander.note();
            }
            over = rows != null || live <= 0 || cancelled || System.nanoTime() >= end;
        }

        String close() {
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
            String line = String.format(Locale.ROOT, "(%s, depth %d, misses %d, tries %d)", how.isEmpty() ? "no hit" : how,
                    depth, misses, lander.tries());
            lander.close();
            return line;
        }
    }
}

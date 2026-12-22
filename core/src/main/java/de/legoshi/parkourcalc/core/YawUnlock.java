package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

final class YawUnlock {

    private static final double DRIFT = 1.0e-3;
    private static final int LEAD = 60;
    private static final int TAIL = 60;
    private static final int TRIES = 12000;
    private static final int RESTART = 500;
    private static final int MOVES = 3;
    private static final int PAIR = 3;
    private static final int MOST_CELLS = 300;
    private static final int[] STEPS = {1, 1, 2, 3, 5, 8, 20, 60, 150};
    private static final long SEED = 7L;

    private final InputData inputs;
    private final Simulator simulator;
    private final MinecraftAccess mc;
    private final IntFunction<Checkpoint> checkpointAt;
    private final Runnable ensureSimulated;
    private final IntConsumer onUserChange;
    private final Consumer<String> message;
    private long mostNanos = 2_000_000_000L;

    private int first;
    private int size;
    private List<InputRow> old;
    private boolean[] free;
    private int[] cells;
    private Track wanted;
    private RouteSearch.Patches patches;

    private static final class Track {
        final double[] path;
        final boolean[] ground;
        final float[] yaw;
        float startYaw;

        Track(int ticks) {
            path = new double[3 * ticks];
            ground = new boolean[ticks];
            yaw = new float[ticks];
        }
    }

    private static final class Parting {
        int at = -1;
        int from;
        FastRoute.Start start;
    }

    YawUnlock(InputData inputs, Simulator simulator, MinecraftAccess mc, IntFunction<Checkpoint> checkpointAt,
              Runnable ensureSimulated, IntConsumer onUserChange, Consumer<String> message) {
        this.inputs = inputs;
        this.simulator = simulator;
        this.mc = mc;
        this.checkpointAt = checkpointAt;
        this.ensureSimulated = ensureSimulated;
        this.onUserChange = onUserChange;
        this.message = message;
    }

    void setMostNanos(long nanos) {
        mostNanos = nanos;
    }

    void unlock(Collection<Integer> selected) {
        TreeSet<Integer> locked = new TreeSet<Integer>();
        TreeSet<Integer> empty = new TreeSet<Integer>();
        for (int row : selected) {
            if (row < 0 || row >= inputs.size() || !inputs.get(row).isYawLocked()) continue;
            (inputs.get(row).getYaw() == null ? empty : locked).add(row);
        }
        if (locked.isEmpty() && empty.isEmpty()) return;
        List<InputRow> turned = null;
        if (!locked.isEmpty()) {
            ensureSimulated.run();
            first = locked.first();
            Checkpoint cp = checkpointAt.apply(first);
            if (cp == null) {
                message.accept("The angles stay locked: the simulation does not reach them yet");
                return;
            }
            turned = turned(cp, locked);
        }
        int dirty = Integer.MAX_VALUE;
        for (int row : empty) {
            inputs.get(row).setYawLocked(false);
            dirty = Math.min(dirty, row);
        }
        int open = 0;
        for (int i = 0; turned != null && i < size; i++) {
            InputRow from = turned.get(i);
            InputRow to = inputs.get(first + i);
            if (free[i]) open++;
            if (to.isYawLocked() == from.isYawLocked() && Objects.equals(to.getYaw(), from.getYaw())) continue;
            to.setYaw(from.getYaw());
            to.setYawLocked(from.isYawLocked());
            dirty = Math.min(dirty, first + i);
        }
        if (open < locked.size()) message.accept(keptNote(locked, open));
        if (dirty != Integer.MAX_VALUE) onUserChange.accept(dirty);
    }

    private String keptNote(TreeSet<Integer> locked, int open) {
        int from = -1;
        for (int row : locked) {
            if (from < 0 && !free[row - first]) from = row;
        }
        return (locked.size() - open) + " of " + locked.size() + " angles stay locked from tick " + (from + 1)
                + ": no turns found that keep the path";
    }

    private List<InputRow> turned(final Checkpoint cp, TreeSet<Integer> locked) {
        size = inputs.size() - first;
        old = new ArrayList<InputRow>(size);
        for (int i = 0; i < size; i++) old.add(inputs.get(first + i).copy());
        free = new boolean[size];
        for (int row : locked) free[row - first] = !old.get(row - first).isTeleportEnabled();
        cells = new int[size];
        patches = frozenPatches();
        wanted = mc.runOnServerThread(() -> replay(cp, old, null, 0, new Parting()));
        long end = System.nanoTime() + mostNanos;
        int before = -1;
        List<InputRow> rows = turns(0, size, wanted.startYaw, cells);
        while (true) {
            final List<InputRow> tried = rows;
            final Parting parting = new Parting();
            mc.runOnServerThread(() -> replay(cp, tried, wanted, 0, parting));
            if (parting.at < 0) return rows;
            if (lastFree(parting.at) < 0) {
                Arrays.fill(free, false);
                return old;
            }
            boolean fixed = parting.at > before && System.nanoTime() < end && parting.start != null && follow(parting, end);
            if (fixed) {
                before = parting.at;
            } else {
                keepLocked(parting.at);
                before = -1;
            }
            rows = turns(0, size, wanted.startYaw, cells);
        }
    }

    private void keepLocked(int at) {
        int last = Math.min(at, size - 1);
        while (last > 0 && !free[last]) last--;
        for (int i = last; i >= 0 && free[i]; i--) {
            free[i] = false;
            cells[i] = 0;
        }
    }

    private List<InputRow> turns(int from, int to, float startYaw, int[] cells) {
        List<InputRow> rows = new ArrayList<InputRow>(to - from);
        float facing = startYaw;
        for (int i = from; i < to; i++) {
            InputRow row = old.get(i).copy();
            boolean after = i > 0 && free[i - 1] && !free[i] && !row.isYawLocked() && !row.isTeleportEnabled();
            if (free[i] || after) {
                double target = wanted.yaw[i] + cells[i] * FacingTurn.CELL;
                float turn = free[i] ? FacingTurn.to(facing, (float) target) : (float) (FacingTurn.near(facing, target) - facing);
                row.setYawLocked(false);
                row.setYaw(turn == 0f ? null : Float.valueOf(turn));
            }
            Float yaw = row.isTeleportEnabled() ? null : row.getYaw();
            if (yaw != null) facing = row.isYawLocked() ? yaw : facing + yaw;
            rows.add(row);
        }
        return rows;
    }

    private Track replay(Checkpoint cp, List<InputRow> rows, Track compare, int from, Parting parting) {
        Track track = new Track(rows.size());
        List<Checkpoint> marks = new ArrayList<Checkpoint>();
        simulator.restoreCheckpoint(cp);
        track.startYaw = simulator.getCurrentYaw();
        try {
            for (int i = from; i < rows.size(); i++) {
                if (compare != null && i % LEAD == 0) marks.add(simulator.saveCheckpoint());
                InputRow row = rows.get(i);
                simulator.setBlockPatches(patches.at(first + i));
                if (row.isTeleportEnabled()) {
                    simulator.teleport(new Vec3dCore(row.getTeleportX(), row.getTeleportY(), row.getTeleportZ()),
                            Vec3dCore.GROUND_REST_VELOCITY);
                    simulator.applyInput(new InputRow());
                } else {
                    simulator.applyInput(row);
                }
                simulator.tick();
                simulator.takeServerSimEvents();
                note(track, i, simulator);
                if (compare != null && !together(track, compare, i, i)) {
                    parting.at = i;
                    int known = lastFree(i);
                    if (known < 0) return track;
                    int mark = Math.max(0, Math.min(marks.size() - 1, (known - LEAD / 2) / LEAD));
                    parting.from = mark * LEAD;
                    parting.start = FastRoute.Start.read(simulator, marks.get(mark));
                    return track;
                }
            }
            return track;
        } finally {
            simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            simulator.onPassEnd();
        }
    }

    private int lastFree(int at) {
        int i = at;
        while (i >= 0 && !free[i]) i--;
        return i;
    }

    private static void note(Track track, int i, Simulator sim) {
        Vec3dCore p = sim.getCurrentPosition();
        track.path[3 * i] = p.x;
        track.path[3 * i + 1] = p.y;
        track.path[3 * i + 2] = p.z;
        track.ground[i] = sim.isCurrentOnGround();
        track.yaw[i] = sim.getCurrentYaw();
    }

    private static boolean together(Track a, Track b, int i, int j) {
        return a.ground[i] == b.ground[j] && off(a, b, i, j) < DRIFT;
    }

    private static double off(Track a, Track b, int i, int j) {
        double most = 0.0;
        for (int k = 0; k < 3; k++) most = Math.max(most, Math.abs(a.path[3 * i + k] - b.path[3 * j + k]));
        return most;
    }

    private boolean follow(final Parting parting, long endNanos) {
        final int from = parting.from;
        int until = Math.min(size, parting.at + 1 + TAIL);
        for (int i = from; i < until; i++) {
            if (old.get(i).isTeleportEnabled()) until = i;
        }
        if (until <= parting.at) return false;
        final int to = until;
        final AABB around = around(from, to);
        FastRoute fast = mc.runOnServerThread(() -> FastRoute.build(mc, parting.start, around, patches, first + from, to - from));
        if (fast == null) return false;
        int[] open = open(from, parting.at);
        if (open.length == 0) return false;
        double[] drift = new double[1];
        Random random = new Random(SEED);
        int[] best = cells;
        int depth = -1;
        double least = 0.0;
        for (int n = 0; n < TRIES && System.nanoTime() < endNanos; n++) {
            boolean fresh = n % RESTART == 0;
            int[] tried = fresh ? cells.clone() : nudged(best, open, from + depth, random);
            int shared = sharedTicks(fast, turns(from, to, parting.start.yaw, tried), from, drift);
            if (shared == to - from) {
                cells = tried;
                return true;
            }
            if (n == 0 && shared < parting.at - from) return false;
            if (fresh || shared > depth || shared == depth && drift[0] <= least) {
                depth = shared;
                least = drift[0];
                best = tried;
            }
        }
        return false;
    }

    private int sharedTicks(FastRoute fast, List<InputRow> rows, int from, double[] drift) {
        Track track = new Track(rows.size());
        fast.sim.restoreCheckpoint(fast.start);
        drift[0] = 0.0;
        for (int i = 0; i < rows.size(); i++) {
            fast.sim.setBlockPatches(patches.at(first + from + i));
            fast.sim.applyInput(rows.get(i));
            fast.sim.tick();
            note(track, i, fast.sim);
            if (!together(track, wanted, i, from + i)) return i;
            drift[0] = Math.max(drift[0], off(track, wanted, i, from + i));
        }
        return rows.size();
    }

    private int[] open(int from, int to) {
        int[] out = new int[to - from + 1];
        int n = 0;
        for (int i = from; i <= to; i++) if (free[i]) out[n++] = i;
        return Arrays.copyOf(out, n);
    }

    private static int[] nudged(int[] cells, int[] open, int depth, Random random) {
        int[] out = cells.clone();
        int range = 1;
        while (range < open.length && open[range] <= depth) range++;
        for (int k = random.nextInt(MOVES) + 1; k > 0; k--) {
            int at = random.nextInt(range);
            int step = STEPS[random.nextInt(STEPS.length)] * (random.nextBoolean() ? 1 : -1);
            nudge(out, open[at], step);
            if (random.nextBoolean()) nudge(out, open[Math.max(0, at - 1 - random.nextInt(PAIR))], -step);
        }
        return out;
    }

    private static void nudge(int[] cells, int at, int step) {
        cells[at] = Math.max(-MOST_CELLS, Math.min(MOST_CELLS, cells[at] + step));
    }

    private AABB around(int from, int to) {
        double[] low = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] high = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int i = 3 * from; i < 3 * to; i++) {
            low[i % 3] = Math.min(low[i % 3], wanted.path[i]);
            high[i % 3] = Math.max(high[i % 3], wanted.path[i]);
        }
        return new AABB(new Vec3dCore(low[0], low[1], low[2]), new Vec3dCore(high[0], high[1], high[2]));
    }

    private RouteSearch.Patches frozenPatches() {
        BlockOverrides live = inputs.getBlockOverrides();
        final BlockOverrides overrides = new BlockOverrides();
        if (live != null) overrides.replaceAll(new ArrayList<BlockOverride>(live.all()));
        return row -> overrides.isEmpty() ? Collections.<BlockPatch>emptyList() : overrides.patchesAtRow(row);
    }
}

package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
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
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public final class YawUnlock {

    private static final double DRIFT = 1.0e-3;
    private static final int LEAD = 60;
    private static final int TAIL = 60;
    private static final int TRIES = 12000;
    private static final int RESTART = 500;
    private static final int[] STEPS = {1, 1, 2, 3, 5, 8, 20, 60, 150};
    private static final long MOST_NANOS = 2_000_000_000L;

    private final InputData inputs;
    private final Simulator simulator;
    private final MinecraftAccess mc;
    private final IntFunction<Checkpoint> checkpointAt;
    private final Runnable ensureSimulated;
    private final IntConsumer onUserChange;
    private final Consumer<String> message;
    private int first;
    private List<InputRow> old;
    private boolean[] free;
    private int[] cells;
    private BlockOverrides blocks;
    private float startYaw;
    private List<At> wanted;
    private int marked;
    private RouteAsk.State mark;

    private static final class At {
        final Vec3dCore place;
        final boolean ground;
        final float yaw;

        At(Simulator sim) {
            place = sim.getCurrentPosition();
            ground = sim.isCurrentOnGround();
            yaw = sim.getCurrentYaw();
        }

        double off(At other) {
            if (ground != other.ground) return Double.POSITIVE_INFINITY;
            return Math.max(Math.abs(place.x - other.place.x), Math.max(Math.abs(place.y - other.place.y), Math.abs(place.z - other.place.z)));
        }
    }

    public YawUnlock(InputData inputs, Simulator simulator, MinecraftAccess mc, IntFunction<Checkpoint> checkpointAt,
              Runnable ensureSimulated, IntConsumer onUserChange, Consumer<String> message) {
        this.inputs = inputs;
        this.simulator = simulator;
        this.mc = mc;
        this.checkpointAt = checkpointAt;
        this.ensureSimulated = ensureSimulated;
        this.onUserChange = onUserChange;
        this.message = message;
    }

    public void unlock(Collection<Integer> selected) {
        List<Integer> locked = new ArrayList<Integer>(selected);
        locked.removeIf(row -> row < 0 || row >= inputs.size() || !inputs.get(row).isYawLocked());
        if (locked.isEmpty()) return;
        Collections.sort(locked);
        first = locked.get(0);
        ensureSimulated.run();
        Checkpoint start = checkpointAt.apply(first);
        if (start == null) {
            message.accept("The angles stay locked: the simulation does not reach them yet");
            return;
        }
        List<InputRow> turned = turned(start, locked);
        int dirty = -1;
        for (int i = turned.size() - 1; i >= 0; i--) {
            InputRow from = turned.get(i);
            InputRow to = inputs.get(first + i);
            if (to.isYawLocked() == from.isYawLocked() && Objects.equals(to.getYaw(), from.getYaw())) continue;
            to.setYaw(from.getYaw());
            to.setYawLocked(from.isYawLocked());
            dirty = first + i;
        }
        int all = locked.size();
        locked.removeIf(row -> free[row - first]);
        if (!locked.isEmpty()) {
            message.accept(locked.size() + " of " + all + " angles stay locked from tick " + (locked.get(0) + 1) + ": no turns found that keep the path");
        }
        if (dirty >= 0) onUserChange.accept(dirty);
    }

    private List<InputRow> turned(Checkpoint start, List<Integer> locked) {
        old = RouteRows.copies(inputs.getRows().subList(first, inputs.size()));
        free = new boolean[old.size()];
        cells = new int[old.size()];
        for (int row : locked) free[row - first] = !inputs.get(row).isTeleportEnabled();
        blocks = new BlockOverrides();
        blocks.replaceAll(inputs.getBlockOverrides().all());
        wanted = null;
        wanted = mc.runOnServerThread(() -> replay(start, old));
        long end = System.nanoTime() + MOST_NANOS;
        int before = -1;
        while (true) {
            List<InputRow> rows = turns(0, old.size(), startYaw, cells);
            int at = mc.runOnServerThread(() -> replay(start, rows)).size();
            if (at == old.size()) return rows;
            int last = at;
            while (last >= 0 && !free[last]) last--;
            if (last < 0) {
                Arrays.fill(free, false);
                return old;
            }
            boolean repaired = at > before && System.nanoTime() < end && repair(at, end);
            before = repaired ? at : -1;
            for (int i = last; !repaired && i >= 0 && free[i]; i--) {
                free[i] = false;
                cells[i] = 0;
            }
        }
    }

    private List<InputRow> turns(int from, int to, float yaw, int[] cells) {
        List<InputRow> rows = RouteRows.copies(old.subList(from, to));
        float facing = yaw;
        for (int i = from; i < to; i++) {
            InputRow row = rows.get(i - from);
            if (row.isTeleportEnabled()) continue;
            boolean after = i > 0 && free[i - 1] && !row.isYawLocked();
            if (free[i] || after) {
                double target = wanted.get(i).yaw + cells[i] * FacingTurn.CELL;
                float turn = free[i] ? FacingTurn.to(facing, (float) target) : (float) (FacingTurn.near(facing, target) - facing);
                row.setYawLocked(false);
                row.setYaw(turn == 0f ? null : Float.valueOf(turn));
            }
            if (row.getYaw() != null) facing = row.isYawLocked() ? row.getYaw() : facing + row.getYaw();
        }
        return rows;
    }

    private List<At> replay(Checkpoint start, List<InputRow> rows) {
        List<At> track = new ArrayList<At>();
        simulator.restoreCheckpoint(start);
        if (wanted == null) startYaw = simulator.getCurrentYaw();
        Checkpoint[] marks = new Checkpoint[rows.size() / LEAD + 1];
        try {
            for (int i = 0; i < rows.size(); i++) {
                if (wanted != null && i % LEAD == 0) marks[i / LEAD] = simulator.saveCheckpoint();
                InputRow row = rows.get(i);
                simulator.setBlockPatches(blocks.patchesAtRow(first + i));
                if (row.isTeleportEnabled()) {
                    simulator.teleport(new Vec3dCore(row.getTeleportX(), row.getTeleportY(), row.getTeleportZ()), Vec3dCore.GROUND_REST_VELOCITY);
                    row = new InputRow();
                }
                simulator.applyInput(row);
                simulator.tick();
                simulator.takeServerSimEvents();
                At now = new At(simulator);
                if (wanted != null && !(now.off(wanted.get(i)) < DRIFT)) {
                    marked = Math.max(0, i - LEAD / 2) / LEAD * LEAD;
                    mark = RouteAsk.State.read(simulator, marks[marked / LEAD]);
                    break;
                }
                track.add(now);
            }
            return track;
        } finally {
            simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            simulator.onPassEnd();
        }
    }

    private boolean repair(int at, long endNanos) {
        int from = marked;
        int to = from;
        while (to < Math.min(old.size(), at + 1 + TAIL) && !old.get(to).isTeleportEnabled()) to++;
        List<Integer> open = new ArrayList<Integer>();
        for (int i = from; i <= at; i++) if (free[i]) open.add(i);
        List<Vec3dCore> places = new ArrayList<Vec3dCore>();
        for (At a : wanted.subList(from, to)) places.add(a.place);
        int[] box = to <= at || open.isEmpty() ? null : RouteWorld.box(places, RouteWorld.EVERYWHERE);
        if (box == null) return false;
        FastWorld[] worlds = RouteWorld.read(mc, box, blocks.all(), first + from, to - from).timeline();
        FastPlayer start = mark.player(worlds[0], null);
        Random random = new Random(7L);
        int[] best = cells;
        double most = 0.0;
        for (int n = 0; n < TRIES && System.nanoTime() < endNanos; n++) {
            boolean fresh = n % RESTART == 0;
            int[] tried = fresh ? cells : nudged(best, open, from + (int) most, random);
            double shared = shared(start, worlds, turns(from, to, mark.yaw, tried), from);
            if (shared >= to - from) {
                cells = tried;
                return true;
            }
            if (n == 0 && shared < at - from) return false;
            if (!fresh && shared < most) continue;
            most = shared;
            best = tried;
        }
        return false;
    }

    private double shared(FastPlayer start, FastWorld[] worlds, List<InputRow> rows, int from) {
        int[] ticks = {0};
        double[] off = {0.0};
        RouteRows.play(rows, start, worlds, sim -> {
            double now = new At(sim).off(wanted.get(from + ticks[0]));
            if (!(now < DRIFT)) return false;
            off[0] = Math.max(off[0], now);
            ticks[0]++;
            return true;
        });
        return ticks[0] + (ticks[0] == rows.size() ? 0.0 : 0.5 * (1.0 - off[0] / DRIFT));
    }

    private static int[] nudged(int[] cells, List<Integer> open, int depth, Random random) {
        int[] out = cells.clone();
        int range = 1;
        while (range < open.size() && open.get(range) <= depth) range++;
        for (int k = random.nextInt(3); k >= 0; k--) {
            int at = random.nextInt(range);
            int step = STEPS[random.nextInt(STEPS.length)] * (random.nextBoolean() ? 1 : -1);
            out[open.get(at)] += step;
            if (random.nextBoolean()) out[open.get(Math.max(0, at - 1 - random.nextInt(3)))] -= step;
        }
        return out;
    }
}

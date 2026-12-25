package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.model.FacingTurn;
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
    private static final int REACH = 40;
    private static final int TRIES = 400;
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
        Random random = new Random(7L);
        int[] best = cells;
        int reached = -1;
        int tries = 0;
        while (true) {
            List<InputRow> rows = turns();
            int at = mc.runOnServerThread(() -> replay(start, rows)).size();
            if (at == old.size()) return rows;
            int last = at;
            while (last >= 0 && !free[last]) last--;
            if (last < 0) {
                Arrays.fill(free, false);
                return old;
            }
            if (at > reached) {
                reached = at;
                best = cells;
                tries = 0;
            }
            cells = best.clone();
            if (tries++ < TRIES && System.nanoTime() < end) {
                nudge(last, random);
                continue;
            }
            for (int i = last; i >= 0 && free[i]; i--) {
                free[i] = false;
                cells[i] = 0;
            }
            reached = -1;
        }
    }

    private void nudge(int last, Random random) {
        for (int k = random.nextInt(3); k >= 0; k--) {
            int at = Math.max(0, last - random.nextInt(REACH));
            if (free[at]) cells[at] += STEPS[random.nextInt(STEPS.length)] * (random.nextBoolean() ? 1 : -1);
        }
    }

    private List<InputRow> turns() {
        List<InputRow> rows = RouteRows.copies(old);
        float facing = startYaw;
        for (int i = 0; i < rows.size(); i++) {
            InputRow row = rows.get(i);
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
        try {
            for (int i = 0; i < rows.size(); i++) {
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
                if (wanted != null && !(now.off(wanted.get(i)) < DRIFT)) break;
                track.add(now);
            }
            return track;
        } finally {
            simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            simulator.onPassEnd();
        }
    }
}

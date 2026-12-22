package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

public final class RouteWarmupPress {

    private static final int PRIORITY = 3;
    private static final long POLL_MILLIS = 5L;
    private static final long DRAIN_NANOS = 3_000_000_000L;
    private static final int LEAD_ROWS = 2;

    private final ThreadGroup group;
    private final RouteSearchController controller;
    private double firstSeconds = Double.NaN;
    private int ticks;
    private long drainNanos;

    public RouteWarmupPress(ThreadGroup group, FastWorld world, Vec3dCore start, AABB goal, int threads,
                            final int beam) {
        this.group = group;
        final InputData inputs = new InputData();
        for (int i = 0; i < LEAD_ROWS; i++) inputs.getRows().add(new InputRow());
        AngleSolverState state = new AngleSolverState();
        FastSimulator sim = new FastSimulator(Movement189.on(world.copy()));
        sim.setStartPosition(start);
        sim.setStartVelocity(Vec3dCore.ZERO);
        sim.setStartYaw(0.0F);
        sim.resetToStart();
        final Checkpoint[] checkpoints = new Checkpoint[LEAD_ROWS + 1];
        checkpoints[0] = sim.saveCheckpoint();
        for (int i = 0; i < LEAD_ROWS; i++) {
            sim.applyInput(inputs.get(i));
            sim.tick();
            checkpoints[i + 1] = sim.saveCheckpoint();
        }
        controller = new RouteSearchController(inputs, state, sim, new Blocks(world, sim),
                row -> row >= 0 && row <= LEAD_ROWS ? checkpoints[row] : null, () -> { }, row -> { });
        controller.setFastThreads(threads);
        controller.setQuiet(true);
        if (beam > 0) {
            controller.setTuning(config -> {
                config.beamWidth = beam;
                config.landingValue = true;
                config.goalFunnel = true;
            });
        }
        controller.addEnd();
        state.setFootprint(controller.endIndex(), goal.min.x, goal.max.x, goal.min.z, goal.max.z, goal.max.y);
    }

    public boolean run(long firstEnd, long improveNanos, long hardEnd, AtomicBoolean cancel) {
        long t0 = System.nanoTime();
        long end = firstEnd;
        controller.search();
        try {
            while (controller.isRunning() && !cancel.get() && System.nanoTime() < end) {
                controller.poll();
                tend();
                int live = controller.isRunning() ? controller.improvingTicks() : controller.foundTicks();
                if (live > 0 && ticks == 0) {
                    firstSeconds = (System.nanoTime() - t0) / 1.0e9;
                    end = Math.min(hardEnd, System.nanoTime() + improveNanos);
                }
                if (live > 0) ticks = live;
                Thread.sleep(POLL_MILLIS);
            }
        } catch (InterruptedException e) {
            cancel.set(true);
        } finally {
            controller.onDocumentReplaced();
            drain();
        }
        return ticks > 0;
    }

    private void drain() {
        long from = System.nanoTime();
        while (tend() && System.nanoTime() - from < DRAIN_NANOS) {
            controller.onDocumentReplaced();
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException e) {
                break;
            }
        }
        drainNanos = System.nanoTime() - from;
    }

    private boolean tend() {
        Thread[] threads = new Thread[2 * group.activeCount() + 16];
        int n = group.enumerate(threads, true);
        boolean busy = false;
        for (int i = 0; i < n; i++) {
            Thread t = threads[i];
            boolean shared = t instanceof ForkJoinWorkerThread;
            int priority = shared ? Thread.NORM_PRIORITY : PRIORITY;
            if (t.getPriority() != priority) t.setPriority(priority);
            boolean pooled = shared || t.getName().startsWith("pkc-route-worker-");
            boolean parked = t.getState() == Thread.State.WAITING || t.getState() == Thread.State.TIMED_WAITING;
            busy |= t != Thread.currentThread() && t.isAlive() && !(pooled && parked);
        }
        return busy;
    }

    public String describe() {
        return String.format(Locale.ROOT, "%d ticks by %s at %.2f s, drained in %.3f s | %s", ticks, controller.liveSource(), firstSeconds,
                drainNanos / 1.0e9, controller.runLine());
    }

    private static final class Blocks implements MinecraftAccess {
        private final FastWorld world;
        private final FastSimulator sim;

        Blocks(FastWorld world, FastSimulator sim) {
            this.world = world;
            this.sim = sim;
        }

        @Override
        public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
            FastWorld out = new FastWorld(x0, y0, z0, x1, y1, z1).play(world.rules());
            for (int y = Math.max(y0, world.minY()); y <= Math.min(y1, world.maxY()); y++) {
                for (int z = Math.max(z0, world.minZ()); z <= Math.min(z1, world.maxZ()); z++) {
                    for (int x = Math.max(x0, world.minX()); x <= Math.min(x1, world.maxX()); x++) {
                        BlockKind k = world.at(x, y, z);
                        if (k != BlockKind.EMPTY) out.set(x, y, z, k);
                    }
                }
            }
            return out;
        }

        @Override
        public boolean isClimbable(int x, int y, int z) {
            return world.at(x, y, z).has(BlockKind.LADDER);
        }

        @Override
        public String describeBlockState(int x, int y, int z) {
            BlockKind k = world.at(x, y, z);
            return k == BlockKind.EMPTY ? "minecraft:air" : k.has(BlockKind.WATER) ? "minecraft:water" : k.id;
        }

        @Override
        public List<AABB> getBlockCollisionBoxes(int x, int y, int z) {
            BlockKind k = world.at(x, y, z);
            List<AABB> out = new ArrayList<AABB>();
            for (int i = 0; i < k.boxCount; i++) {
                out.add(new AABB(new Vec3dCore(x + k.boxes[i * 6], y + k.boxes[i * 6 + 1], z + k.boxes[i * 6 + 2]),
                        new Vec3dCore(x + k.boxes[i * 6 + 3], y + k.boxes[i * 6 + 4], z + k.boxes[i * 6 + 5])));
            }
            return out;
        }

        @Override
        public List<AABB> getCollisionBoxes(int x0, int y0, int z0, int x1, int y1, int z1) {
            List<AABB> out = new ArrayList<AABB>();
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) out.addAll(getBlockCollisionBoxes(x, y, z));
                }
            }
            return out;
        }

        @Override
        public Vec3dCore getPlayerPosition() {
            return sim.getCurrentPosition();
        }

        @Override
        public float getPlayerYaw() {
            return 0.0F;
        }

        @Override
        public float getPlayerPitch() {
            return 0.0F;
        }

        @Override
        public Vec3dCore getEyePosition() {
            return Vec3dCore.ZERO;
        }

        @Override
        public Vec3dCore getLookDirection() {
            return Vec3dCore.ZERO;
        }

        @Override
        public double getInsideBlockInset() {
            return 0.001;
        }

        @Override
        public boolean isMousePressedLeft() {
            return false;
        }

        @Override
        public boolean isMousePressedRight() {
            return false;
        }

        @Override
        public double getCursorScreenX() {
            return 0.0;
        }

        @Override
        public double getCursorScreenY() {
            return 0.0;
        }

        @Override
        public boolean isCtrlDown() {
            return false;
        }

        @Override
        public boolean isShiftDown() {
            return false;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public boolean isSinglePlayer() {
            return true;
        }

        @Override
        public <T> T runOnServerThread(Supplier<T> task) {
            return task.get();
        }
    }
}

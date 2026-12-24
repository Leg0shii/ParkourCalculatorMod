package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

final class RouteRig {

    static final String UNREAD = "Route does not work on this Minecraft version yet";

    private static final long STATE_NANOS = 40_000_000L;

    interface WorldReader {
        FastWorld read(int[] box, List<BlockPatch> patches);
    }

    interface Told {
        void route(RouteHelperWire.Route r) throws IOException;

        void state(RouteHelperWire.State s) throws IOException;
    }

    private final RouteHelperWire.Press press;
    private final WorldReader reader;
    private final Told told;
    private final DoubleSupplier spent;
    private final InputData inputs = new InputData();
    private final AngleSolverState state = new AngleSolverState();
    private final TreeMap<Integer, Checkpoint> checkpoints = new TreeMap<Integer, Checkpoint>();
    private final Blocks blocks;
    private final FastSimulator model;
    final RouteSearch controller;
    private long shownRows = Long.MIN_VALUE;
    private int shownTicks;
    private long toldAt;

    RouteRig(RouteHelperWire.Press p, WorldReader reader, Told told, DoubleSupplier spent) {
        press = p;
        this.reader = reader;
        this.told = told;
        this.spent = spent;
        List<InputRow> rows = new ArrayList<InputRow>(p.first + p.rows.size());
        for (int i = 0; i < p.first; i++) rows.add(new InputRow());
        rows.addAll(p.rows);
        inputs.getRows().addAll(rows);
        inputs.getBlockOverrides().replaceAll(p.overrides);
        for (int i = 0; i < p.constraints.size(); i++) state.tickConstraints(p.start + i).getConstraints().addAll(p.constraints.get(i));
        FastWorld world = reader.read(p.box, Collections.<BlockPatch>emptyList());
        if (world == null) throw new IllegalStateException(UNREAD);
        blocks = new Blocks(world);
        model = new FastSimulator(Movement189.on(blocks.model));
        model.setPatchHandler(blocks::patch);
        for (int i = 0; i < p.starts.size(); i++) if (p.starts.get(i) != null) checkpoints.put(p.first + i, checkpoint(p.starts.get(i)));
        if (p.after != null) checkpoints.put(p.end, checkpoint(p.after));
        controller = new RouteSearch(inputs, state, model, blocks, this::reached, () -> { }, row -> checkpoints.tailMap(row, false).clear());
        controller.setPressesButtons(() -> p.presses, row -> row >= p.first && row - p.first < p.pitches.size() ? p.pitches.get(row - p.first) : null);
        if (p.threads > 0) controller.setFastThreads(p.threads);
        controller.setMost(p.most);
        if (p.goalAtEnd) controller.endsAt(p.end);
        controller.hint(p.hint);
        if (p.trims && p.keepsLater) controller.shortenSpan(p.start, p.end - 1);
        else if (p.trims) controller.shorten(p.start, p.end - 1);
        else if (p.fewer) controller.improvePress(p.start, p.end - 1);
        else if (p.span) controller.searchSpan(p.start, p.end - 1);
        else controller.search();
        if (p.lead > 0) controller.joins(p.lead);
    }

    private Checkpoint checkpoint(FastRoute.Start s) {
        model.setStartPosition(s.position);
        model.setStartVelocity(s.velocity);
        model.setStartYaw(s.yaw);
        model.resetToStart();
        if (s.resume != null) FastRoute.resume(model.player(), s.resume);
        Checkpoint at = model.saveCheckpoint();
        model.setStartPosition(Vec3dCore.ZERO);
        model.setStartVelocity(Vec3dCore.ZERO);
        model.setStartYaw(0f);
        return at;
    }

    private Checkpoint reached(int row) {
        synchronized (blocks.lock) {
            Integer near = checkpoints.floorKey(row);
            if (near == null || row > inputs.size()) return null;
            if (near == row) return checkpoints.get(row);
            model.restoreCheckpoint(checkpoints.get(near));
            for (int i = near; i < row; i++) {
                model.setBlockPatches(inputs.getBlockOverrides().patchesAtRow(i));
                model.applyInput(inputs.get(i));
                model.tick();
            }
            Checkpoint at = model.saveCheckpoint();
            checkpoints.put(row, at);
            return at;
        }
    }

    boolean goesOn() throws IOException {
        controller.poll();
        boolean running = controller.isRunning();
        boolean found = controller.phase() == RouteSearchController.Phase.FOUND;
        int live = running ? controller.improvingTicks() : found ? controller.foundTicks() : 0;
        if (live > 0) show(live);
        boolean waits = !running && found && controller.lookingForCalmer();
        long now = System.nanoTime();
        if ((running || waits) && now - toldAt < STATE_NANOS) return true;
        toldAt = now;
        tell(running, found, waits);
        return running || waits;
    }

    private void show(int live) throws IOException {
        long rows = inputs.rowSignatureHash() * 31 + inputs.getBlockOverrides().modCount();
        if (rows == shownRows && live == shownTicks) return;
        shownRows = rows;
        shownTicks = live;
        int at = controller.insertedAt();
        RouteHelperWire.Route r = new RouteHelperWire.Route();
        r.run = press.run;
        r.first = at;
        r.source = controller.liveSource();
        r.lead = controller.turnedBefore();
        r.rows = new ArrayList<InputRow>(inputs.getRows().subList(at - r.lead, at + live));
        if (press.span || press.trims) r.after = controller.rowsAfter(at + live);
        r.back = controller.ticksBack();
        r.clicks = controller.pressedClicks();
        r.blocks = controller.pressedBlocks();
        told.route(r);
    }

    private void tell(boolean running, boolean found, boolean waits) throws IOException {
        RouteHelperWire.State s = new RouteHelperWire.State();
        s.run = press.run;
        s.over = !running;
        s.done = !running && !waits;
        s.calming = controller.calmingAfterStop();
        s.choosing = controller.lookingForCalmer();
        s.nothingToPress = controller.nothingToPress();
        s.failure = running || found ? null : controller.failure();
        s.expanded = controller.expanded();
        s.depth = controller.depth();
        double seconds = spent.getAsDouble();
        s.coreSeconds = seconds > 0.0 ? seconds : controller.coreSeconds();
        if (s.over) controller.tellLonger(s);
        told.state(s);
    }

    private final class Blocks implements MinecraftAccess {
        private final FastWorld shown;
        private final FastWorld model;
        private final Map<Long, FastWorld> beyond = new HashMap<Long, FastWorld>();
        private final Map<List<BlockPatch>, Map<BlockPatch, FastWorld>> kinds = new HashMap<List<BlockPatch>, Map<BlockPatch, FastWorld>>();
        private final Object lock = new Object();
        private List<BlockPatch> applied;

        Blocks(FastWorld world) {
            shown = world;
            model = world.copy();
        }

        private void patch(List<BlockPatch> list) {
            if (list == applied) return;
            List<BlockPatch> before = applied;
            applied = list;
            if (before != null) {
                for (BlockPatch p : before) {
                    for (int y = p.y - 1; y <= p.y + 1; y++) model.set(p.x, y, p.z, shown.at(p.x, y, p.z));
                }
            }
            if (list == null) return;
            for (BlockPatch p : list) {
                FastWorld one = patched(p, list);
                for (int y = p.y - 1; y <= p.y + 1; y++) model.set(p.x, y, p.z, one.at(p.x, y, p.z));
            }
        }

        private FastWorld patched(BlockPatch p, List<BlockPatch> all) {
            Map<BlockPatch, FastWorld> known = kinds.get(all);
            if (known == null) {
                known = new HashMap<BlockPatch, FastWorld>();
                kinds.put(new ArrayList<BlockPatch>(all), known);
            }
            FastWorld w = known.get(p);
            if (w == null) {
                w = reader.read(new int[] {p.x, p.y - 1, p.z, p.x, p.y + 1, p.z}, all);
                if (w == null) throw new IllegalStateException(UNREAD);
                known.put(p, w);
            }
            return w;
        }

        private synchronized BlockKind kind(int x, int y, int z) {
            if (shown.contains(x, y, z)) return shown.at(x, y, z);
            int cx = x >> 4;
            int cy = y >> 4;
            int cz = z >> 4;
            long key = BlockPatch.posKey(cx, cy, cz);
            FastWorld part = beyond.get(key);
            if (part == null) {
                part = reader.read(new int[] {cx << 4, cy << 4, cz << 4, (cx << 4) + 15, (cy << 4) + 15, (cz << 4) + 15}, Collections.<BlockPatch>emptyList());
                if (part == null) throw new IllegalStateException(UNREAD);
                beyond.put(key, part);
            }
            return part.at(x, y, z);
        }

        @Override
        public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
            if (!patches.isEmpty() || !shown.contains(x0, y0, z0) || !shown.contains(x1, y1, z1)) {
                return reader.read(new int[] {x0, y0, z0, x1, y1, z1}, patches);
            }
            if (x0 == shown.minX() && y0 == shown.minY() && z0 == shown.minZ() && x1 == shown.maxX() && y1 == shown.maxY() && z1 == shown.maxZ()) {
                return shown.copy();
            }
            FastWorld w = new FastWorld(x0, y0, z0, x1, y1, z1).play(shown.rules());
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) {
                        BlockKind k = shown.at(x, y, z);
                        if (k != BlockKind.EMPTY) w.set(x, y, z, k);
                    }
                }
            }
            return w;
        }

        @Override
        public boolean isClimbable(int x, int y, int z) {
            return kind(x, y, z).has(BlockKind.LADDER);
        }

        @Override
        public String describeBlockState(int x, int y, int z) {
            BlockKind k = kind(x, y, z);
            return k.has(BlockKind.LAVA) ? "minecraft:lava" : k.has(BlockKind.WATER) ? "minecraft:water" : k.id;
        }

        @Override
        public List<AABB> getBlockCollisionBoxes(int x, int y, int z) {
            BlockKind k = kind(x, y, z);
            List<AABB> boxes = new ArrayList<AABB>(k.boxCount);
            for (int i = 0; i < k.boxCount; i++) {
                boxes.add(new AABB(new Vec3dCore(x + k.boxes[i * 6], y + k.boxes[i * 6 + 1], z + k.boxes[i * 6 + 2]),
                        new Vec3dCore(x + k.boxes[i * 6 + 3], y + k.boxes[i * 6 + 4], z + k.boxes[i * 6 + 5])));
            }
            return boxes;
        }

        @Override
        public List<AABB> getCollisionBoxes(int x0, int y0, int z0, int x1, int y1, int z1) {
            List<AABB> all = new ArrayList<AABB>();
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) all.addAll(getBlockCollisionBoxes(x, y, z));
                }
            }
            return all;
        }

        @Override
        public <T> T runOnServerThread(Supplier<T> task) {
            synchronized (lock) {
                return task.get();
            }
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
        public Vec3dCore getPlayerPosition() {
            return Vec3dCore.ZERO;
        }

        @Override
        public float getPlayerYaw() {
            return 0f;
        }

        @Override
        public float getPlayerPitch() {
            return 0f;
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
    }
}

package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.routesearch.RouteWarmup;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

public final class RouteHelperMain {

    private static final long POLL_MILLIS = 4L;
    private static final long STATE_NANOS = 40_000_000L;
    private static final long REST_MILLIS = 5000L;
    private static final long WORLD_SECONDS = 20L;
    private static final int MOST_SILENT = Integer.getInteger("pkc.route.helperAloneS", 60);

    private final DataOutputStream out;
    private final LinkedBlockingQueue<RouteHelperWire.Message> waiting = new LinkedBlockingQueue<RouteHelperWire.Message>();
    private final Map<Integer, CompletableFuture<FastWorld>> asked = new ConcurrentHashMap<Integer, CompletableFuture<FastWorld>>();
    private final AtomicInteger questions = new AtomicInteger();
    private final AtomicBoolean warmupOver = new AtomicBoolean();
    private final RunGroup warming = new RunGroup("pkc-route-warming");
    private final RunGroup calming = new RunGroup("pkc-route-calming");
    private volatile RouteCalmJob calms;
    private Rig rig;
    private boolean used;
    private volatile int silent;

    private RouteHelperMain(DataOutputStream out) {
        this.out = out;
    }

    public static void main(String[] args) throws Exception {
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 16));
        RouteHelperMain helper = new RouteHelperMain(out);
        PrintStream lines = new PrintStream(helper.new Lines(), true, "UTF-8");
        System.setOut(lines);
        System.setErr(lines);
        Thread reader = new Thread(helper::read, "pkc-route-helper-in");
        reader.setDaemon(true);
        reader.start();
        Thread alone = new Thread(helper::endAlone, "pkc-route-helper-alone");
        alone.setDaemon(true);
        alone.start();
        RouteHelperWire.send(out, RouteHelperWire.READY, RouteHelperWire.pack(b -> b.writeInt(RouteHelperWire.VERSION)));
        helper.run();
    }

    private void read() {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(System.in, 1 << 16));
            while (true) {
                RouteHelperWire.Message m = RouteHelperWire.receive(in);
                silent = 0;
                if (m.type == RouteHelperWire.ALIVE) continue;
                if (m.type == RouteHelperWire.WORLD) {
                    CompletableFuture<FastWorld> f = asked.remove(m.in.readInt());
                    if (f != null) f.complete(RouteHelperWire.world(m.in));
                    continue;
                }
                if (m.type == RouteHelperWire.PRESS) {
                    warmupOver.set(true);
                    if (warming.alive() > 0) warming.halt();
                }
                waiting.add(m);
            }
        } catch (Throwable gone) {
            if (Boolean.getBoolean("pkc.route.helperEnds")) System.exit(0);
            Runtime.getRuntime().halt(0);
        }
    }

    private void endAlone() {
        try {
            while (silent < MOST_SILENT) {
                Thread.sleep(1000L);
                silent++;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Runtime.getRuntime().halt(0);
    }

    private void run() throws Exception {
        while (true) {
            RouteHelperWire.Message m = rig != null ? waiting.poll(POLL_MILLIS, TimeUnit.MILLISECONDS)
                    : used ? waiting.poll(REST_MILLIS, TimeUnit.MILLISECONDS) : waiting.take();
            if (rig == null && used && m == null) {
                used = false;
                System.gc();
            }
            while (m != null) {
                take(m);
                m = waiting.poll();
            }
            if (rig != null && !rig.goesOn()) rig = null;
        }
    }

    private void take(RouteHelperWire.Message m) throws IOException {
        if (m.type == RouteHelperWire.WARM) {
            warm(m.in.readUTF());
        } else if (m.type == RouteHelperWire.PRESS) {
            forget();
            used = true;
            RouteHelperWire.Press p = RouteHelperWire.press(m.in);
            try {
                rig = new Rig(p);
            } catch (Throwable t) {
                refuse(p.run, t);
            }
        } else if (m.type == RouteHelperWire.STOP) {
            if (rig != null) rig.controller.cancel();
        } else if (m.type == RouteHelperWire.FREE) {
            if (rig != null) rig.controller.free(m.in.readInt());
        } else if (m.type == RouteHelperWire.PAUSE) {
            if (rig != null) rig.controller.pause();
        } else if (m.type == RouteHelperWire.CALM) {
            used = true;
            calm(m.in.readInt(), m.in);
        } else if (m.type == RouteHelperWire.CALM_STOP) {
            RouteCalmJob job = calms;
            if (job != null) job.stop();
        } else if (m.type == RouteHelperWire.FORGET) {
            forget();
        }
    }

    private void calm(int id, DataInputStream in) throws IOException {
        RouteCalmJob job;
        try {
            job = RouteCalmJob.read(in);
        } catch (RuntimeException e) {
            System.out.println("[PKC-ROUTE] not calmed in the own process: " + e);
            RouteHelperWire.send(out, RouteHelperWire.CALMED, RouteHelperWire.pack(b -> {
                b.writeInt(id);
                b.writeBoolean(false);
            }));
            return;
        }
        calms = job;
        final double spent = processSeconds();
        calming.thread("calm", "pkc-route-calm-outside", () -> {
            byte[] answer = job.work(id);
            System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] calmed in the own process: %.1f core s", processSeconds() - spent));
            try {
                RouteHelperWire.send(out, RouteHelperWire.CALMED, answer);
            } catch (IOException gone) {
                Runtime.getRuntime().halt(0);
            }
        }).start();
    }

    private void refuse(int run, Throwable t) throws IOException {
        System.out.println("[PKC-ROUTE] own process: " + t);
        RouteHelperWire.State s = new RouteHelperWire.State();
        s.run = run;
        s.over = true;
        s.done = true;
        send(s);
    }

    private void forget() {
        if (rig == null) return;
        rig.controller.onDocumentReplaced();
        rig = null;
    }

    private void warm(String version) {
        final MovementRules rules = MovementRules.forVersion(version);
        if (rules == null || !RouteWarmup.enabled() || System.getProperty("org.graalvm.nativeimage.imagecode") != null) return;
        warming.thread("warmup", "pkc-route-warmup", () -> {
            if (!warmupOver.get()) RouteWarmup.run(rules, RouteWarmup.HELPER_NANOS, RouteWarmup.threads(), warmupOver);
        }).start();
    }

    private void send(RouteHelperWire.State s) throws IOException {
        RouteHelperWire.send(out, RouteHelperWire.STATE, RouteHelperWire.pack(b -> RouteHelperWire.state(b, s)));
    }

    private FastWorld ask(int[] box, List<BlockPatch> patches) {
        int id = questions.incrementAndGet();
        CompletableFuture<FastWorld> answer = new CompletableFuture<FastWorld>();
        asked.put(id, answer);
        try {
            RouteHelperWire.send(out, RouteHelperWire.ASK_WORLD, RouteHelperWire.pack(b -> RouteHelperWire.ask(b, id, box, patches)));
            return answer.get(WORLD_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException("stopped while the blocks were read");
        } catch (Exception e) {
            throw new IllegalStateException("the game did not send its blocks", e);
        } finally {
            asked.remove(id);
        }
    }

    private static double processSeconds() {
        try {
            Object os = ManagementFactory.getOperatingSystemMXBean();
            return (Long) Class.forName("com.sun.management.OperatingSystemMXBean").getMethod("getProcessCpuTime").invoke(os) / 1.0e9;
        } catch (Throwable unknown) {
            return Double.NaN;
        }
    }

    private static String cost() {
        long cleaning = 0L;
        long cleanings = 0L;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            cleaning += gc.getCollectionTime();
            cleanings += gc.getCollectionCount();
        }
        double cpu = processSeconds();
        return String.format(Locale.ROOT, "[PKC-ROUTE] own process since its start: %.1f core s, %d cleanings %.2f s, %d of %d MB in use", cpu, cleanings,
                cleaning / 1000.0, (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20, Runtime.getRuntime().maxMemory() >> 20);
    }

    private final class Lines extends OutputStream {
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();

        @Override
        public synchronized void write(int b) throws IOException {
            if (b != '\n') {
                if (b != '\r') line.write(b);
                return;
            }
            final String text = line.toString("UTF-8");
            line.reset();
            RouteHelperWire.send(out, RouteHelperWire.LINE, RouteHelperWire.pack(o -> RouteHelperWire.text(o, text)));
        }
    }

    private final class Rig {
        final RouteHelperWire.Press press;
        final double before;
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final TreeMap<Integer, Checkpoint> checkpoints = new TreeMap<Integer, Checkpoint>();
        final Blocks blocks;
        final FastSimulator model;
        final RouteSearchController controller;
        private long shownRows = Long.MIN_VALUE;
        private int shownTicks;
        private long told;

        Rig(RouteHelperWire.Press p) {
            press = p;
            before = processSeconds();
            List<InputRow> rows = new ArrayList<InputRow>(p.first + p.rows.size());
            for (int i = 0; i < p.first; i++) rows.add(new InputRow());
            rows.addAll(p.rows);
            inputs.getRows().addAll(rows);
            inputs.getBlockOverrides().replaceAll(p.overrides);
            for (int i = 0; i < p.constraints.size(); i++) state.tickConstraints(p.start + i).getConstraints().addAll(p.constraints.get(i));
            FastWorld world = ask(p.box, Collections.<BlockPatch>emptyList());
            if (world == null) throw new IllegalStateException("no block snapshot");
            blocks = new Blocks(world);
            model = new FastSimulator(Movement189.on(blocks.model));
            model.setPatchHandler(blocks::patch);
            for (int i = 0; i < p.starts.size(); i++) if (p.starts.get(i) != null) checkpoints.put(p.first + i, checkpoint(p.starts.get(i)));
            if (p.after != null) checkpoints.put(p.end, checkpoint(p.after));
            controller = new RouteSearchController(inputs, state, model, blocks, this::reached, () -> { }, row -> checkpoints.tailMap(row, false).clear());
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
                if (near == null || row >= inputs.size()) return null;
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
            boolean waits = !running && found && (controller.checksLength() || controller.lookingForCalmer());
            long now = System.nanoTime();
            if ((running || waits) && now - told < STATE_NANOS) return true;
            told = now;
            tell(running, found, waits);
            if (!running && !waits) System.out.println(cost());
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
            RouteHelperWire.send(out, RouteHelperWire.ROUTE, RouteHelperWire.pack(b -> RouteHelperWire.route(b, r)));
        }

        private void tell(boolean running, boolean found, boolean waits) throws IOException {
            RouteHelperWire.State s = new RouteHelperWire.State();
            s.run = press.run;
            s.over = !running;
            s.done = !running && !waits;
            s.checks = controller.checksLength();
            s.calming = controller.calmingAfterStop();
            s.choosing = controller.lookingForCalmer();
            s.nothingToPress = controller.nothingToPress();
            s.failure = running || found ? null : controller.failure();
            s.expanded = controller.expanded();
            s.depth = controller.depth();
            double spent = processSeconds() - before;
            s.coreSeconds = spent > 0.0 ? spent : controller.coreSeconds();
            s.verdict = controller.exactVerdict();
            if (s.over) controller.tellLonger(s);
            send(s);
        }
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
                w = ask(new int[] {p.x, p.y - 1, p.z, p.x, p.y + 1, p.z}, all);
                if (w == null) throw new IllegalStateException("no block snapshot");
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
                part = ask(new int[] {cx << 4, cy << 4, cz << 4, (cx << 4) + 15, (cy << 4) + 15, (cz << 4) + 15}, Collections.<BlockPatch>emptyList());
                if (part == null) throw new IllegalStateException("no block snapshot");
                beyond.put(key, part);
            }
            return part.at(x, y, z);
        }

        @Override
        public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
            if (!patches.isEmpty() || !shown.contains(x0, y0, z0) || !shown.contains(x1, y1, z1)) {
                return ask(new int[] {x0, y0, z0, x1, y1, z1}, patches);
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

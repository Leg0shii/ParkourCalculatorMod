package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.BlockGrid;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.DistanceField;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.routesearch.RouteShortener;
import de.legoshi.parkourcalc.core.routesearch.RouteCompressor;
import de.legoshi.parkourcalc.core.routesearch.RouteWindows;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;
import org.junit.Assume;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

public class RouteBenchSuite {

    static final class Problem {
        String label;
        FastWorld world;
        FastSimulator sim;
        Checkpoint start;
        int startRow;
        ConstraintGoal goal;
        DistanceField field;
        BlockGrid grid;
        List<InputRow> reference;
        int target;
        int threads;
        RouteSearch.Patches patches;
        FastWorld[] timeline;
        DistanceField.Costs costs;

        FastSimulator newSim() {
            if (patches == null) return new FastSimulator(new Movement189(world));
            final FastWorld own = world.copy();
            FastSimulator s = new FastSimulator(new Movement189(own));
            s.setPatchHandler(new java.util.function.Consumer<List<de.legoshi.parkourcalc.core.sim.BlockPatch>>() {
                private List<de.legoshi.parkourcalc.core.sim.BlockPatch> applied;

                @Override
                public void accept(List<de.legoshi.parkourcalc.core.sim.BlockPatch> list) {
                    if (list == null || list.isEmpty() || list == applied) return;
                    applied = list;
                    for (de.legoshi.parkourcalc.core.sim.BlockPatch bp : list) {
                        BlockKind kind = FastParityRun.kindOf(bp.block);
                        own.set(bp.x, bp.y, bp.z, kind);
                        if (bp.block.contains("door") && !bp.block.contains("trapdoor") && bp.block.contains("half=lower")) {
                            own.set(bp.x, bp.y + 1, bp.z, kind);
                        }
                    }
                }
            });
            return s;
        }

        List<Simulator> workers() {
            List<Simulator> out = new ArrayList<Simulator>();
            for (int i = 0; i < threads; i++) out.add(newSim());
            return out;
        }

        RouteSearch search(Checkpoint from, int row, RouteSearchConfig c) {
            RouteSearch s = new RouteSearch(sim, from, row, new InputRow(), goal, c, patches);
            if (threads > 1) s.setWorkers(workers());
            return s;
        }

        RouteSearch searchOwn(Checkpoint from, int row, RouteSearchConfig c, int n) {
            RouteSearch s = new RouteSearch(newSim(), from, row, new InputRow(), goal, c, patches);
            if (n > 1) {
                List<Simulator> out = new ArrayList<Simulator>();
                for (int i = 0; i < n; i++) out.add(newSim());
                s.setWorkers(out);
            }
            return s;
        }

        boolean replays(List<InputRow> rows) {
            FastSimulator check = newSim();
            check.restoreCheckpoint(start);
            for (int i = 0; i < rows.size(); i++) {
                InputRow r = rows.get(i);
                if (patches != null) check.setBlockPatches(patches.at(startRow + i));
                check.applyInput(r);
                check.tick();
            }
            return goal.reached(RouteProbe.read(check));
        }
    }

    static final class Result {
        boolean found;
        int ticks = -1;
        double first = Double.NaN;
        double best = Double.NaN;
        double total;
        boolean valid;
        String note = "";
        List<InputRow> rows;
    }

    interface Strategy {
        Result run(Problem p, long budgetNanos) throws Exception;
    }

    @Test
    public void bench() throws Exception {
        String tasPath = System.getProperty("pkc.probe.tas");
        Assume.assumeTrue(tasPath != null && System.getProperty("pkc.suite.segments") != null);
        double warm = Double.parseDouble(System.getProperty("pkc.suite.warmup", "0"));
        if (warm > 0) {
            long w0 = System.nanoTime();
            int got = de.legoshi.parkourcalc.core.routesearch.RouteWarmup.run((long) (warm * 1e9),
                    Integer.getInteger("pkc.suite.warmupThreads", de.legoshi.parkourcalc.core.routesearch.RouteWarmup.threads()),
                    new java.util.concurrent.atomic.AtomicBoolean());
            System.out.println(String.format(Locale.ROOT, "WARMUP %d routes in %.1f s", got, (System.nanoTime() - w0) / 1e9));
        }
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(tasPath)), StandardCharsets.UTF_8));
        String worldPath = System.getProperty("pkc.probe.world");
        FastWorld base = worldPath == null || worldPath.isEmpty() ? null : FastParityRun.loadWorld(Paths.get(worldPath));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        List<String> lines = Files.readAllLines(Paths.get(System.getProperty("pkc.suite.segments")), StandardCharsets.UTF_8);
        long budget = (long) (Double.parseDouble(System.getProperty("pkc.suite.seconds", "60")) * 1e9);
        int threads = Integer.getInteger("pkc.probe.threads", Runtime.getRuntime().availableProcessors() - 1);
        String only = System.getProperty("pkc.suite.only", "");
        java.util.Map<String, FastWorld> worlds = new java.util.HashMap<String, FastWorld>();
        for (String variant : System.getProperty("pkc.suite.variants", "baseline").split(",")) {
            String name = variant.trim();
            Strategy strategy = strategy(name);
            System.out.println("VARIANT " + name + " budget " + budget / 1e9 + " s cfg " + System.getProperty("pkc.suite.cfg", "")
                    + " costs " + System.getProperty("pkc.suite.costs", "default"));
            System.out.println(String.format(Locale.ROOT, "%-7s %6s %6s %5s %7s %7s %7s %s", "seg", "target", "ticks", "gap", "first", "best", "total", "note"));
            int found = 0;
            int gapSum = 0;
            int gapCount = 0;
            List<Double> times = new ArrayList<Double>();
            int parallel = Math.max(1, Integer.getInteger("pkc.suite.parallel", 1));
            int perProblem = Math.max(1, threads / parallel);
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(parallel);
            List<Problem> problems = new ArrayList<Problem>();
            List<java.util.concurrent.Future<Result>> futures = new ArrayList<java.util.concurrent.Future<Result>>();
            for (String line : lines) {
                if (line.trim().isEmpty()) continue;
                String[] f = line.trim().split("\\s+");
                if (!only.isEmpty() && !Arrays.asList(only.split(",")).contains(f[0])) continue;
                Problem p;
                if (f.length >= 11) {
                    SaveFile own = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(f[8])), StandardCharsets.UTF_8));
                    FastWorld w = worlds.get(f[9]);
                    if (w == null) {
                        w = FastParityRun.loadWorld(Paths.get(f[9]));
                        worlds.put(f[9], w);
                    }
                    p = problem(own, w, new ArrayList<FastParityRun.OverrideRow>(), f, perProblem);
                    if (p.target < 0) p.target = Integer.parseInt(f[10]);
                } else {
                    p = problem(tas, base, overrides, f, perProblem);
                }
                if (Boolean.getBoolean("pkc.suite.diagStart")) {
                    RouteProbe q = RouteProbe.read(p.sim);
                    System.out.println(p.label + " start " + q.position + " field " + p.field.distance(q) + " maxFinite " + p.field.maxFinite());
                    for (double dx = -1.5; dx <= 1.51; dx += 0.5) {
                        StringBuilder sb = new StringBuilder();
                        for (double dz = -0.5; dz <= 2.51; dz += 0.5) {
                            RouteProbe r2 = new RouteProbe(new Vec3dCore(q.position.x + dx, 7.0, q.position.z + dz), q.velocity, false, false, false, false, q.medium, 0f);
                            sb.append(String.format(Locale.ROOT, " %6.1f", p.field.distance(r2)));
                        }
                        System.out.println(String.format(Locale.ROOT, "dx %+.1f:", dx) + sb);
                    }
                    continue;
                }
                if (Boolean.getBoolean("pkc.suite.diag")) {
                    StringBuilder sb = new StringBuilder(p.label + " field along reference:");
                    p.sim.restoreCheckpoint(p.start);
                    for (int i = 0; i < p.target; i++) {
                        RouteProbe q = RouteProbe.read(p.sim);
                        double v = p.field.distance(q);
                        sb.append(String.format(Locale.ROOT, " %.1f", v));
                        if (Boolean.getBoolean("pkc.suite.diagLand")) sb.append(String.format(Locale.ROOT, "/L%.1f", p.field.landing(q.position.x, q.position.y, q.position.z, q.velocity.x, q.velocity.y, q.velocity.z, 0.026, 40, 1.0, 1.0, 2, null)));
                        if (Boolean.getBoolean("pkc.suite.diagPos")) sb.append(String.format(Locale.ROOT, "@%d(%.3f,%.3f,%.3f,%s)", i, q.position.x, q.position.y, q.position.z, q.onGround ? "g" : "a"));
                        p.sim.applyInput(p.reference.get(i));
                        p.sim.tick();
                    }
                    p.sim.restoreCheckpoint(p.start);
                    System.out.println(sb);
                    continue;
                }
                final Problem fp = p;
                problems.add(p);
                futures.add(pool.submit(() -> {
                    long c0 = cpuNanos();
                    Result done = strategy.run(fp, budget);
                    done.note += String.format(Locale.ROOT, " cpu %.1f s", (cpuNanos() - c0) / 1e9);
                    return done;
                }));
            }
            pool.shutdown();
            for (int i = 0; i < problems.size(); i++) {
                Problem p = problems.get(i);
                Result r = futures.get(i).get();
                if (r.found) {
                    found++;
                    gapSum += r.ticks - p.target;
                    gapCount++;
                }
                times.add(r.total);
                if (r.found && r.rows != null && Boolean.getBoolean("pkc.suite.dump")) dump(p, r.rows);
                if (r.found && r.rows != null && System.getProperty("pkc.suite.rowsOut") != null) saveRows(System.getProperty("pkc.suite.rowsOut").replace("{label}", p.label), r.rows);
                System.out.println(String.format(Locale.ROOT, "%-7s %6d %6s %5s %7.1f %7.1f %7.1f %s%s", p.label, p.target,
                        r.found ? String.valueOf(r.ticks) : "-", r.found ? String.valueOf(r.ticks - p.target) : "-",
                        r.first, r.best, r.total, r.found && !r.valid ? "INVALID " : "", r.note));
            }
            double[] t = new double[times.size()];
            for (int i = 0; i < t.length; i++) t[i] = times.get(i);
            Arrays.sort(t);
            System.out.println(String.format(Locale.ROOT, "SUMMARY %s found %d/%d gap %d median %.1f s", name, found, t.length,
                    gapSum, t.length == 0 ? 0.0 : t[t.length / 2]));
        }
    }

    static long cpuNanos() {
        return ((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
    }

    public static void saveRows(String path, List<InputRow> rows) throws java.io.IOException {
        StringBuilder sb = new StringBuilder("{\"label\":\"out\",\"at\":0,\"rows\":[");
        for (int i = 0; i < rows.size(); i++) {
            InputRow r = rows.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"keys\":[");
            boolean first = true;
            for (InputRow.Key k : InputRow.Key.values()) {
                if (!r.isKeyActive(k)) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(k.name()).append('"');
            }
            sb.append("],\"yaw\":").append(r.getYaw() == null ? 0f : r.getYaw().floatValue()).append(",\"pitch\":0,\"locked\":").append(r.isYawLocked()).append('}');
        }
        sb.append("]}");
        Files.write(Paths.get(path), sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    static void dump(Problem p, List<InputRow> rows) {
        p.sim.restoreCheckpoint(p.start);
        StringBuilder sb = new StringBuilder("ROUTE " + p.label + " " + rows.size() + "\n");
        for (int i = 0; i < rows.size(); i++) {
            InputRow r = rows.get(i);
            RouteProbe q = RouteProbe.read(p.sim);
            StringBuilder k = new StringBuilder();
            for (InputRow.Key key : InputRow.Key.values()) if (r.isKeyActive(key)) k.append(key.name().charAt(0) == 'S' && key.name().length() > 1 ? key.name().substring(0, 2) : key.name().substring(0, 1)).append(' ');
            sb.append(String.format(Locale.ROOT, "%3d %-14s yaw %+8.3f  pos %.3f %.3f %.3f %s %s v %.3f %.3f %.3f\n", i, k.toString().trim(), r.getYaw(),
                    q.position.x, q.position.y, q.position.z, q.onGround ? "g" : "a", q.medium, q.velocity.x, q.velocity.y, q.velocity.z));
            p.sim.applyInput(r);
            p.sim.tick();
        }
        RouteProbe q = RouteProbe.read(p.sim);
        sb.append(String.format(Locale.ROOT, "end pos %.3f %.3f %.3f\n", q.position.x, q.position.y, q.position.z));
        System.out.print(sb);
        p.sim.restoreCheckpoint(p.start);
    }

    static Problem problem(SaveFile tas, FastWorld base, List<FastParityRun.OverrideRow> overrides, String[] f, int threads)
            throws Exception {
        Problem p = new Problem();
        p.label = f[0];
        int tick = Integer.parseInt(f[1]);
        int skip = Integer.parseInt(f[2]);
        double gx0 = Double.parseDouble(f[3]);
        double gx1 = Double.parseDouble(f[4]);
        double gz0 = Double.parseDouble(f[5]);
        double gz1 = Double.parseDouble(f[6]);
        double gy = Double.parseDouble(f[7]);
        final FastWorld world = base.copy();
        FastParityRun.applyOverrides(world, overrides, tick);
        p.world = world;
        p.threads = threads;
        if (!overrides.isEmpty() && !Boolean.getBoolean("pkc.suite.staticWorld")) {
            final de.legoshi.parkourcalc.core.sim.BlockOverrides bo = new de.legoshi.parkourcalc.core.sim.BlockOverrides();
            for (FastParityRun.OverrideRow r : overrides) {
                bo.add(new de.legoshi.parkourcalc.core.sim.BlockOverride(r.startTick, r.endTick, r.x, r.y, r.z, r.block, r.before));
            }
            p.patches = row -> bo.patchesAtRow(row);
        }
        FastSimulator sim = p.newSim();
        SaveFile.DebugTick d = tas.debug.get(tick - 1);
        sim.setStartPosition(new Vec3dCore(d.pos[0], d.pos[1], d.pos[2]));
        sim.setStartVelocity(new Vec3dCore(d.vel[0], d.vel[1], d.vel[2]));
        sim.setStartYaw(d.yaw);
        sim.resetToStart();
        FastPlayer fp = sim.player();
        fp.onGround = d.onGround;
        fp.sprinting = d.sprinting;
        fp.collidedHorizontally = d.wallCollision;
        fp.jumpMovementFactor = d.sprinting ? 0.026F : 0.02F;
        int warm = Math.min(Integer.getInteger("pkc.suite.warm", 0), tick - 1);
        if (warm > 0) {
            FastSimulator ws = new FastSimulator(new Movement189(world));
            SaveFile.DebugTick w0 = tas.debug.get(tick - 1 - warm);
            ws.setStartPosition(new Vec3dCore(w0.pos[0], w0.pos[1], w0.pos[2]));
            ws.setStartVelocity(new Vec3dCore(w0.vel[0], w0.vel[1], w0.vel[2]));
            ws.setStartYaw(w0.yaw);
            ws.resetToStart();
            ws.player().onGround = w0.onGround;
            ws.player().sprinting = w0.sprinting;
            ws.player().jumpMovementFactor = w0.sprinting ? 0.026F : 0.02F;
            for (int i = tick - 1 - warm; i < tick - 1; i++) {
                ws.applyInput(row(tas.rows.get(i)));
                ws.tick();
            }
            FastPlayer h = ws.player();
            fp.jumpTicks = h.jumpTicks;
            fp.prevMoveForward = h.prevMoveForward;
            fp.sprintingTicksLeft = h.sprintingTicksLeft;
            fp.sprintToggleTimer = h.sprintToggleTimer;
            fp.prevSneak = h.prevSneak;
            fp.jumpMovementFactor = h.jumpMovementFactor;
        }
        String startFile = System.getProperty("pkc.suite.start");
        if (startFile != null) {
            for (String line : Files.readAllLines(Paths.get(startFile), StandardCharsets.UTF_8)) {
                if (line.startsWith("START ")) gameStart(fp, line.substring(6).trim().split(" "));
            }
        }
        List<InputRow> reference = new ArrayList<InputRow>();
        for (int i = tick - 1; i < Math.min(tas.rows.size(), tick - 1 + Integer.getInteger("pkc.suite.reference", 160)); i++) reference.add(row(tas.rows.get(i)));
        for (int i = 0; i < skip; i++) {
            sim.applyInput(reference.get(0));
            sim.tick();
            reference.remove(0);
        }
        List<Constraint> cs = new ArrayList<Constraint>();
        cs.add(Constraint.range(Constraint.Field.X, gx0, gx1, true, true));
        cs.add(Constraint.range(Constraint.Field.Z, gz0, gz1, true, true));
        cs.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, gy));
        p.goal = new ConstraintGoal(cs, gy);
        p.sim = sim;
        p.start = sim.saveCheckpoint();
        p.startRow = tick - 1 + skip;
        if (p.patches != null) {
            java.util.Map<List<de.legoshi.parkourcalc.core.sim.BlockPatch>, FastWorld> byList =
                    new java.util.IdentityHashMap<List<de.legoshi.parkourcalc.core.sim.BlockPatch>, FastWorld>();
            p.timeline = new FastWorld[1001];
            for (int i = 0; i < p.timeline.length; i++) {
                List<de.legoshi.parkourcalc.core.sim.BlockPatch> l = p.patches.at(p.startRow + i);
                FastWorld w = byList.get(l);
                if (w == null) {
                    w = base.copy();
                    FastParityRun.applyOverrides(w, overrides, p.startRow + i + 1);
                    byList.put(l, w);
                }
                p.timeline[i] = w;
            }
        }
        p.reference = reference;
        int fieldTick = Integer.getInteger("pkc.suite.fieldTick", -1);
        if (fieldTick >= 0) {
            FastWorld view = base.copy();
            FastParityRun.applyOverrides(view, overrides, fieldTick);
            p.grid = grid(view);
        } else {
            p.grid = grid(world);
        }
        DistanceField.Costs costs = new DistanceField.Costs();
        String cs2 = System.getProperty("pkc.suite.costs", "");
        if (!cs2.isEmpty()) {
            String[] k = cs2.split(",");
            costs.walk = Double.parseDouble(k[0]);
            costs.swim = Double.parseDouble(k[1]);
            costs.climb = Double.parseDouble(k[2]);
            costs.jump = Double.parseDouble(k[3]);
            costs.fall = Double.parseDouble(k[4]);
            if (k.length > 5) costs.drift = Integer.parseInt(k[5]);
        }
        p.costs = costs;
        p.field = DistanceField.build(p.grid, sim.getCurrentPosition(), p.goal.region(), 16, 24, costs);
        if (Boolean.getBoolean("pkc.suite.exactTops")) {
            DistanceField tops = p.field.exactTops();
            if (tops != null) p.field = tops;
        }
        String probeCells = System.getProperty("pkc.suite.fieldCells", "");
        if (!probeCells.isEmpty()) {
            Vec3dCore at = sim.getCurrentPosition();
            System.out.println("FIELD start " + at.x + " " + at.y + " " + at.z + " max " + p.field.maxFinite());
            for (String cell : probeCells.split(";")) {
                String[] c = cell.split(",");
                int cx = Integer.parseInt(c[0].trim());
                int cy = Integer.parseInt(c[1].trim());
                int cz = Integer.parseInt(c[2].trim());
                StringBuilder line = new StringBuilder("FIELD " + cx + " " + cy + " " + cz);
                for (int b = 0; b <= DistanceField.GROUNDED; b++) {
                    line.append(" b").append(b).append('=').append(p.field.cellDistance(cx, cy, cz, b));
                }
                System.out.println(line);
            }
        }
        p.target = -1;
        for (int i = 0; i < reference.size(); i++) {
            sim.applyInput(reference.get(i));
            sim.tick();
            if (p.goal.reached(RouteProbe.read(sim))) {
                p.target = i + 1;
                break;
            }
        }
        sim.restoreCheckpoint(p.start);
        return p;
    }

    static BlockGrid grid(final FastWorld world) {
        return new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                if (k.has(BlockKind.LADDER)) return Kind.CLIMB;
                if (k.has(BlockKind.LAVA)) return Kind.SOLID;
                List<AABB> b = boxes(x, y, z);
                if (!b.isEmpty()) return BlockGrid.classify(b, x, y, z);
                if (k.has(BlockKind.WATER)) return Kind.WATER;
                return Kind.OPEN;
            }

            @Override
            public List<AABB> boxes(int x, int y, int z) {
                BlockKind k = world.at(x, y, z);
                List<AABB> out = new ArrayList<AABB>();
                for (int i = 0; i < k.boxCount; i++) {
                    out.add(new AABB(new Vec3dCore(x + k.boxes[i * 6], y + k.boxes[i * 6 + 1], z + k.boxes[i * 6 + 2]),
                            new Vec3dCore(x + k.boxes[i * 6 + 3], y + k.boxes[i * 6 + 4], z + k.boxes[i * 6 + 5])));
                }
                return out;
            }
        };
    }

    static Result exact(final Problem p, long budget) throws Exception {
        Result res = new Result();
        ExactLayers.Config c = new ExactLayers.Config();
        c.nanos = budget;
        c.threads = p.threads;
        c.posCell = 1.0 / Double.parseDouble(System.getProperty("pkc.exact.pos", "32"));
        c.yCell = 1.0 / Double.parseDouble(System.getProperty("pkc.exact.y", "64"));
        c.velCell = 1.0 / Double.parseDouble(System.getProperty("pkc.exact.vel", "32"));
        c.vyCell = 1.0 / Double.parseDouble(System.getProperty("pkc.exact.vy", "16"));
        c.yaws = Integer.getInteger("pkc.exact.yaws", 16);
        c.maxDepth = Integer.getInteger("pkc.exact.depth", 200);
        c.setBits = Integer.getInteger("pkc.exact.setBits", 27);
        c.dominance = Boolean.getBoolean("pkc.exact.dominance");
        c.sectors = Integer.getInteger("pkc.exact.sectors", 8);
        String ks = System.getProperty("pkc.exact.keys", "");
        if (!ks.isEmpty()) {
            String[] parts = ks.split(",");
            c.keys = new int[parts.length];
            for (int i = 0; i < parts.length; i++) {
                int k = 0;
                for (char ch : parts[i].toCharArray()) {
                    if (ch == 'W') k |= FastMovement.W | FastMovement.SPRINT;
                    if (ch == 'A') k |= FastMovement.A;
                    if (ch == 'S') k |= FastMovement.S;
                    if (ch == 'D') k |= FastMovement.D;
                    if (ch == 'N') k |= FastMovement.SNEAK;
                }
                c.keys[i] = k;
            }
        }
        final de.legoshi.parkourcalc.core.sim.AABB r = p.goal.region();
        final double gy = r.min.y;
        ExactLayers.Goal g = q -> q.onGround && q.posX >= r.min.x && q.posX <= r.max.x && q.posZ >= r.min.z && q.posZ <= r.max.z
                && Math.abs(q.posY - gy) < 1.0e-3;
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        double weight = Double.parseDouble(System.getProperty("pkc.exact.weight", "0"));
        ExactLayers.Result er;
        final DistanceField field0 = p.field;
        ExactLayers.Rank hopRank = q -> {
            double v = field0.distance(new de.legoshi.parkourcalc.core.routesearch.RouteProbe(
                    new de.legoshi.parkourcalc.core.sim.Vec3dCore(q.posX, q.posY, q.posZ),
                    new de.legoshi.parkourcalc.core.sim.Vec3dCore(q.motionX, q.motionY, q.motionZ),
                    q.onGround, q.sprinting, q.sneaking, q.collidedHorizontally, null, q.yaw));
            return Double.isNaN(v) || Double.isInfinite(v) ? 1000.0 : v;
        };
        if (Boolean.getBoolean("pkc.exact.hops")) {
            ExactLayers.HopConfig hc = new ExactLayers.HopConfig();
            hc.runMax = Integer.getInteger("pkc.hop.run", 6);
            hc.yaws = Integer.getInteger("pkc.hop.yaws", 16);
            hc.weight = Double.parseDouble(System.getProperty("pkc.hop.weight", "0"));
            hc.batch = Integer.getInteger("pkc.hop.batch", 64);
            hc.pareto = Boolean.getBoolean("pkc.hop.pareto");
            hc.groundTicks = Boolean.getBoolean("pkc.hop.ground");
            hc.switchTicks = Integer.getInteger("pkc.hop.switch", 0);
            hc.switchYaws = Integer.getInteger("pkc.hop.switchYaws", 8);
            er = ExactLayers.runHops(p.timeline != null ? p.timeline[0] : p.world, start, g, hopRank, hc, c);
        } else if (weight > 0) {
            final DistanceField field = p.field;
            final double speedBonus = Double.parseDouble(System.getProperty("pkc.exact.speedBonus", "0"));
            ExactLayers.Rank rank = q -> {
                double v = field.distance(new de.legoshi.parkourcalc.core.routesearch.RouteProbe(
                        new de.legoshi.parkourcalc.core.sim.Vec3dCore(q.posX, q.posY, q.posZ),
                        new de.legoshi.parkourcalc.core.sim.Vec3dCore(q.motionX, q.motionY, q.motionZ),
                        q.onGround, q.sprinting, q.sneaking, q.collidedHorizontally, null, q.yaw));
                if (Double.isNaN(v) || Double.isInfinite(v)) v = 1000.0;
                return v - speedBonus * Math.sqrt(q.motionX * q.motionX + q.motionZ * q.motionZ);
            };
            er = ExactLayers.runBestFirst(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start, g, rank, weight,
                    Integer.getInteger("pkc.exact.batch", 2048), c);
        } else {
            er = ExactLayers.run(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start, g, c);
        }
        res.total = er.seconds;
        res.note = ExactLayers.describe(er, c);
        if (er.ticks > 0) {
            res.found = true;
            res.ticks = er.ticks;
            res.first = er.seconds;
            res.best = er.seconds;
            StringBuilder sb = new StringBuilder(" route:");
            if (er.actions != null) for (int a : er.actions) sb.append(' ').append(ExactLayers.keysOf(a, c));
            res.note += sb;
        }
        return res;
    }

    static RouteSearchConfig baseConfig(Problem p) {
        RouteSearchConfig c = new RouteSearchConfig();
        c.maxTicks = 200;
        c.beamWidth = Integer.getInteger("pkc.suite.beam", 3000);
        c.holdTicks = new int[]{4, 8};
        c.groupMargin = 15;
        c.field = p.field;
        RouteOfflineProbe.applyCfg(c, System.getProperty("pkc.suite.cfg", ""));
        return c;
    }

    static List<InputRow> compressStep(Problem p, Result r, List<InputRow> best, long t0) throws Exception {
        double cs = Double.parseDouble(System.getProperty("pkc.suite.compress", "0"));
        if (cs <= 0 || best == null) return best;
        long c0 = System.nanoTime();
        RouteCompressor rc = new RouteCompressor(p.workers(), p.start, p.startRow, p.patches, p.goal)
                .seed(Long.getLong("pkc.suite.seed", 1L)).maxWindow(Integer.getInteger("pkc.suite.window", 24))
                .iterations(Integer.getInteger("pkc.suite.iters", 400)).dropTwoShare(Double.parseDouble(System.getProperty("pkc.suite.drop2", "0.25"))).stall((long) (Double.parseDouble(System.getProperty("pkc.suite.cstall", "0")) * 1e9));
        List<InputRow> c = rc.compress(best, (long) (cs * 1e9));
        r.note += String.format(Locale.ROOT, " cmp %d->%d win %d %s", best.size(), c.size(), rc.windows(), rc.history());
        if (c.size() < best.size()) {
            r.best = (c0 - t0 + rc.lastImprovedNanos()) / 1e9;
            return c;
        }
        return best;
    }

    static Result compressReference(Problem p) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        List<InputRow> ref = new ArrayList<InputRow>(p.reference.subList(0, Math.min(p.reference.size(), p.target + 5)));
        List<InputRow> best = compressStep(p, r, ref, t0);
        r.found = best != null;
        r.first = 0;
        r.ticks = best.size();
        r.rows = best;
        r.valid = p.replays(best);
        r.total = (System.nanoTime() - t0) / 1e9;
        return r;
    }

    static Strategy strategy(String name) {
        if (name.equals("tails")) return (p, budget) -> TailBench.run(p, budget);
        if (name.equals("beam")) return (p, budget) -> firstFind(p, budget, false, 0L);
        if (name.equals("field")) return (p, budget) -> fieldBuild(p);
        if (name.equals("engid")) return (p, budget) -> engineIdentity(p, budget);
        if (name.equals("baseline")) return (p, budget) -> firstFind(p, budget, true, (long) 30e9);
        if (name.equals("longshorten")) return (p, budget) -> firstFind(p, budget, true, budget);
        if (name.equals("window")) return (p, budget) -> withWindows(p, budget, 0L);
        if (name.equals("portfolio")) return (p, budget) -> portfolio(p, budget);
        if (name.equals("compressref")) return (p, budget) -> compressReference(p);
        if (name.equals("pportfolio")) return (p, budget) -> parallelPortfolio(p, budget);
        if (name.equals("shortwindow")) return (p, budget) -> withWindows(p, budget, (long) 30e9);
        if (name.equals("calmrows")) return (p, budget) -> calmRows(p);
        if (name.equals("exact")) return (p, budget) -> exact(p, budget);
        if (name.equals("hops")) {
            if (System.getProperty("pkc.exact.hops") == null) System.setProperty("pkc.exact.hops", "true");
            if (System.getProperty("pkc.hop.pareto") == null) System.setProperty("pkc.hop.pareto", "true");
            if (System.getProperty("pkc.exact.pos") == null) System.setProperty("pkc.exact.pos", "8");
            return (p, budget) -> exact(p, budget);
        }
        if (name.equals("guidedrows")) return (p, budget) -> guidedRows(p, budget);
        if (name.equals("pathrows")) return (p, budget) -> pathRows(p);
        if (name.equals("wave")) return (p, budget) -> plainWave(p, budget);
        if (name.equals("repairrows")) return (p, budget) -> repairRows(p, budget, false);
        if (name.equals("unlooprows")) return (p, budget) -> repairRows(p, budget, true);
        if (name.equals("hop")) return (p, budget) -> hop(p, budget);
        if (name.equals("plancalm")) return (p, budget) -> PlanCalmBench.run(p, budget);
        if (name.equals("convex")) return (p, budget) -> ConvexCalmBench.run(p, budget);
        if (name.equals("plankeys")) return (p, budget) -> PlanKeysBench.run(p);
        if (name.equals("flow")) return (p, budget) -> RouteFlowBench.run(p, budget);
        if (name.equals("plan")) return (p, budget) -> plan(p, budget);
        if (name.equals("wholerows")) return (p, budget) -> WholeBench.rows(p);
        if (name.equals("whole")) return (p, budget) -> WholeBench.search(p, budget);
        if (name.equals("hopfolio")) return (p, budget) -> hopfolio(p, budget);
        if (name.equals("beamland")) return (p, budget) -> beamLand(p, budget);
        if (name.equals("firstland")) return (p, budget) -> firstLand(p, budget);
        if (name.equals("beamrace")) return (p, budget) -> beamRace(p, budget);
        if (name.equals("ladder")) return (p, budget) -> widthLadder(p, budget);
        if (name.equals("anchor")) return (p, budget) -> anchorLand(p, budget);
        if (name.equals("staged")) return (p, budget) -> staged(p, budget);
        if (name.equals("trimrows")) return (p, budget) -> trimRows(p, budget);
        if (name.equals("splicerows")) return (p, budget) -> spliceRows(p, budget);
        if (name.equals("squeezerows")) return (p, budget) -> squeezeRows(p, budget);
        if (name.equals("compressrows")) return (p, budget) -> compressRows(p, budget);
        if (name.equals("diffrows")) return (p, budget) -> diffRows(p, budget);
        if (name.equals("retimerows")) return (p, budget) -> retimeRows(p, budget);
        if (name.equals("improverows")) return (p, budget) -> improveRows(p, budget);
        if (name.equals("loose")) return (p, budget) -> loose(p, budget);
        if (name.equals("ahead")) return (p, budget) -> AheadBench.run(p, budget);
        if (name.equals("swap")) return (p, budget) -> SwapBench.run(p, budget);
        if (name.equals("seams")) return (p, budget) -> SeamsBench.run(p, budget);
        if (name.equals("chain")) return (p, budget) -> ChainBench.run(p, budget);
        if (name.equals("swim")) {
            return (p, budget) -> {
                FastPlayer start = ((FastSimulator.State) p.start).player.copy();
                de.legoshi.parkourcalc.core.routesearch.SwimProbe.run(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start, p.goal);
                return new Result();
            };
        }
        if (name.equals("orders")) {
            return (p, budget) -> {
                FastPlayer start = ((FastSimulator.State) p.start).player.copy();
                de.legoshi.parkourcalc.core.routesearch.RouteOrderProbe.run(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start, p.goal);
                return new Result();
            };
        }
        if (name.equals("probe")) return (p, budget) -> WindowBench.run(p);
        if (name.equals("oracle")) return (p, budget) -> oracle(p);
        if (name.equals("windowrows")) return (p, budget) -> windowRows(p);
        if (name.equals("rerouterows")) return (p, budget) -> rerouteRows(p, budget);
        if (name.equals("graftrows")) return (p, budget) -> graftRows(p, budget);
        throw new IllegalArgumentException("unknown strategy " + name);
    }

    static Result fieldBuild(final Problem p) {
        Result r = new Result();
        p.sim.restoreCheckpoint(p.start);
        r.note = de.legoshi.parkourcalc.core.routesearch.FieldBench.run(p.grid, p.sim.getCurrentPosition(), p.goal.region(), 16, 24, p.costs);
        return r;
    }

    static Result loose(final Problem p, final long budget) {
        final Result res = new Result();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        final long t0 = System.nanoTime();
        final StringBuilder steps = new StringBuilder();
        de.legoshi.parkourcalc.core.routesearch.PlanLoose.Config c = new de.legoshi.parkourcalc.core.routesearch.PlanLoose.Config();
        c.threads = Integer.getInteger("pkc.probe.threads", 2);
        c.listWork = Long.getLong("pkc.loose.listWork", c.listWork);
        c.dive = Double.parseDouble(System.getProperty("pkc.loose.dive", "" + c.dive));
        c.spread = Double.parseDouble(System.getProperty("pkc.loose.spread", "" + c.spread));
        c.tried = Double.parseDouble(System.getProperty("pkc.loose.tried", "" + c.tried));
        c.repeats = Integer.getInteger("pkc.loose.repeats", c.repeats);
        c.ways = !"false".equals(System.getProperty("pkc.loose.ways"));
        c.squeeze = !Boolean.getBoolean("pkc.loose.firstOnly");
        if (System.getProperty("pkc.loose.descents") != null) {
            c.descents = java.util.Arrays.stream(System.getProperty("pkc.loose.descents").split(",")).mapToDouble(Double::parseDouble).toArray();
        }
        if (System.getProperty("pkc.loose.spares") != null) {
            c.spares = java.util.Arrays.stream(System.getProperty("pkc.loose.spares").split(",")).mapToInt(Integer::parseInt).toArray();
        }
        c.cancelled = () -> System.nanoTime() - t0 > budget;
        c.onRoute = (keys, yaws) -> {
            double at = (System.nanoTime() - t0) / 1e9;
            if (!res.found) res.first = at;
            res.found = true;
            res.best = at;
            steps.append(String.format(Locale.ROOT, " [%d at %.2f s]", keys.length, at));
        };
        de.legoshi.parkourcalc.core.routesearch.PlanLoose search = new de.legoshi.parkourcalc.core.routesearch.PlanLoose(w0, p.timeline, start, p.goal, c);
        search.shorterThan(Integer.getInteger("pkc.loose.below", Integer.MAX_VALUE));
        de.legoshi.parkourcalc.core.routesearch.PlanLoose.Result hit = search.run();
        res.total = (System.nanoTime() - t0) / 1e9;
        res.note = steps + " " + hit.note;
        if (hit.found()) {
            res.rows = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(hit.keys, hit.yaws);
            res.found = res.rows != null;
            res.ticks = hit.keys.length;
            res.valid = res.found && p.replays(res.rows);
        }
        return res;
    }

    static Result oracle(final Problem p) throws Exception {
        Result res = new Result();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        de.legoshi.parkourcalc.core.routesearch.PathOracleRoutes routes = new de.legoshi.parkourcalc.core.routesearch.PathOracleRoutes(
                p.label, p.timeline != null ? p.timeline : new FastWorld[]{p.world}, start, p.goal);
        boolean trial = Boolean.getBoolean("pkc.oracle.trial");
        if (trial && System.getProperty("pkc.oracle.rows", "").isEmpty()) {
            routes.trial("human", p.reference);
        } else if (!trial) {
            routes.check("human", p.reference);
        }
        for (String path : System.getProperty("pkc.oracle.rows", "").split(",")) {
            if (!path.isEmpty()) {
                String name = path.substring(path.lastIndexOf('/', path.lastIndexOf('/') - 1) + 1);
                if (trial) {
                    routes.trial(name, de.legoshi.parkourcalc.core.routesearch.PathOracleRoutes.read(path));
                } else {
                    routes.check(name, de.legoshi.parkourcalc.core.routesearch.PathOracleRoutes.read(path));
                }
            }
        }
        return res;
    }

    static Result plan(final Problem p, final long budget) {
        final Result res = new Result();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        final long t0 = System.nanoTime();
        final StringBuilder steps = new StringBuilder();
        de.legoshi.parkourcalc.core.routesearch.PlanSearch.Config c = new de.legoshi.parkourcalc.core.routesearch.PlanSearch.Config();
        c.threads = Integer.getInteger("pkc.probe.threads", 2);
        c.maxWork = Long.getLong("pkc.plan.work", c.maxWork);
        c.leastTicks = Integer.getInteger("pkc.plan.least", c.leastTicks);
        c.maxTicks = Integer.getInteger("pkc.plan.most", c.maxTicks);
        c.listWork = Long.getLong("pkc.plan.listWork", c.listWork);
        c.mostPlans = Integer.getInteger("pkc.plan.plans", c.mostPlans);
        c.firstAttempts = Integer.getInteger("pkc.plan.attempts", c.firstAttempts);
        c.proves = Boolean.getBoolean("pkc.plan.proves");
        OrderBench.prepare(p, c);
        final int enough = Integer.getInteger("pkc.plan.enough", 0);
        final int[] shortest = {Integer.MAX_VALUE};
        final de.legoshi.parkourcalc.core.routesearch.PlanSearch[] search = new de.legoshi.parkourcalc.core.routesearch.PlanSearch[1];
        c.cancelled = () -> System.nanoTime() - t0 > budget || shortest[0] <= enough;
        c.onRoute = (keys, yaws) -> {
            double at = (System.nanoTime() - t0) / 1e9;
            if (res.first <= 0.0 || !res.found) res.first = at;
            res.found = true;
            res.best = at;
            shortest[0] = keys.length;
            steps.append(String.format(Locale.ROOT, " [%d at %.2f s, %.2fM]", keys.length, at, de.legoshi.parkourcalc.core.routesearch.PathOracleRoutes.work(search[0]) / 1.0e6));
        };
        search[0] = new de.legoshi.parkourcalc.core.routesearch.PlanSearch(w0, p.timeline, start, p.goal, c);
        OrderBench.offer(search[0]);
        de.legoshi.parkourcalc.core.routesearch.PlanSearch.Result hit = search[0].run();
        OrderBench.report(c);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.note = steps + " BOUND " + (hit.bound.shortest(hit.ticks) ? "yes " : "no ") + hit.ticks + " [" + hit.bound.note(hit.ticks) + "] " + hit.note;
        if (hit.found) {
            res.rows = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(w0, p.start, p.goal, p.field, new InputRow())
                    .timeline(p.timeline).rows(hit.keys, hit.yaws);
            res.found = res.rows != null;
            res.ticks = hit.ticks;
            res.valid = res.found && p.replays(res.rows);
        }
        return res;
    }

    static Result hopfolio(final Problem p, long budget) throws Exception {
        Result res = new Result();
        String[] members = System.getProperty("pkc.hop.members", "3:1.3:10;10:1.3:10;3:2.0:10;3:1.0:14;6:1.6:8").split(";");
        long cap = Long.getLong("pkc.hop.memberSims", 1_000_000L);
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        long t0 = System.nanoTime();
        long sims = 0L;
        int expanded = 0;
        long shoot = 0L;
        long targets = 0L;
        long field = 0L;
        long queue = 0L;
        long land = 0L;
        StringBuilder note = new StringBuilder();
        de.legoshi.parkourcalc.core.routesearch.HopSearch.Result hit = null;
        for (int i = 0; i < members.length && hit == null && System.nanoTime() - t0 < budget; i++) {
            String[] f = members[i].split(":");
            de.legoshi.parkourcalc.core.routesearch.HopSearch.Config c = new de.legoshi.parkourcalc.core.routesearch.HopSearch.Config();
            c.nanos = budget - (System.nanoTime() - t0);
            c.speedCells = Double.parseDouble(f[0]);
            c.weight = Double.parseDouble(f[1]);
            c.maxTargets = Integer.parseInt(f[2]);
            c.maxSims = cap;
            c.lateLandNanos = 150_000_000L;
            de.legoshi.parkourcalc.core.routesearch.HopSearch.Result hr =
                    new de.legoshi.parkourcalc.core.routesearch.HopSearch(w0, p.timeline, start, p.goal, p.field, c).run();
            sims += hr.sims;
            expanded += hr.expanded;
            shoot += hr.nanosShoot;
            targets += hr.nanosTargets;
            field += hr.nanosField;
            queue += hr.nanosQueue;
            land += hr.nanosLand;
            note.append(String.format(Locale.ROOT, " m%d[%s %s %dk sims]", i, members[i], hr.found ? "found " + hr.ticks : "none", hr.sims / 1000));
            if (hr.found) hit = hr;
        }
        long t1 = System.nanoTime();
        res.note = String.format(Locale.ROOT, "sims %d expanded %d | ms search %.1f targets %.1f shoot %.1f field %.1f queue %.1f land %.1f |%s", sims, expanded,
                (t1 - t0) / 1e6, targets / 1e6, shoot / 1e6, field / 1e6, queue / 1e6, land / 1e6, note);
        if (hit != null) {
            de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                    w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
            List<InputRow> rows = w.rows(hit.keys, hit.yaws);
            res.note += String.format(Locale.ROOT, " rows+replay %.1f ms", (System.nanoTime() - t1) / 1e6);
            if (rows != null) {
                res.found = true;
                res.rows = rows;
                res.ticks = rows.size();
                res.valid = p.replays(rows);
                res.first = (System.nanoTime() - t0) / 1e9;
                res.best = res.first;
            }
        }
        res.total = (System.nanoTime() - t0) / 1e9;
        return res;
    }

    static Result hop(final Problem p, long budget) throws Exception {
        Result res = new Result();
        de.legoshi.parkourcalc.core.routesearch.HopSearch.Config c = new de.legoshi.parkourcalc.core.routesearch.HopSearch.Config();
        c.nanos = budget;
        c.weight = Double.parseDouble(System.getProperty("pkc.hop.w", String.valueOf(c.weight)));
        c.maxTargets = Integer.getInteger("pkc.hop.targets", c.maxTargets);
        c.maxNodes = Integer.getInteger("pkc.hop.nodes", c.maxNodes);
        c.reach = Double.parseDouble(System.getProperty("pkc.hop.reach", String.valueOf(c.reach)));
        c.shots = Integer.getInteger("pkc.hop.shots", c.shots);
        c.afterShare = Double.parseDouble(System.getProperty("pkc.hop.after", String.valueOf(c.afterShare)));
        c.fallback = !"false".equals(System.getProperty("pkc.hop.fallback"));
        c.trace = Integer.getInteger("pkc.hop.trace", 0);
        c.airInherit = !"false".equals(System.getProperty("pkc.hop.airInherit"));
        c.airFromMedium = !"false".equals(System.getProperty("pkc.hop.airMedium"));
        c.airDepth = Integer.getInteger("pkc.hop.airDepth", c.airDepth);
        c.maxSims = Long.getLong("pkc.hop.maxSims", c.maxSims);
        c.speedCells = Double.parseDouble(System.getProperty("pkc.hop.speedCells", String.valueOf(c.speedCells)));
        c.airNodes = !"false".equals(System.getProperty("pkc.hop.air"));
        c.traceFrom = Integer.getInteger("pkc.hop.traceFrom", 0);
        c.sideRuns = !"false".equals(System.getProperty("pkc.hop.side"));
        c.twoYaw = !"false".equals(System.getProperty("pkc.hop.twoYaw"));
        c.reachPrune = !"false".equals(System.getProperty("pkc.hop.reachPrune"));
        c.airAim = !"false".equals(System.getProperty("pkc.hop.airAim"));
        c.familyHits = Integer.getInteger("pkc.hop.familyHits", c.familyHits);
        c.airSlack = Double.parseDouble(System.getProperty("pkc.hop.airSlack", String.valueOf(c.airSlack)));
        c.leadLegs = !"false".equals(System.getProperty("pkc.hop.leadLegs"));
        c.entries = !"false".equals(System.getProperty("pkc.hop.entries"));
        c.sneakCatch = !"false".equals(System.getProperty("pkc.hop.sneakCatch"));
        c.plateClimb = !"false".equals(System.getProperty("pkc.hop.plate"));
        if ("false".equals(System.getProperty("pkc.hop.slides"))) c.climbSlides = new float[]{0f};
        c.valueSlack = Double.parseDouble(System.getProperty("pkc.hop.valueSlack", String.valueOf(c.valueSlack)));
        c.entryOffset = Double.parseDouble(System.getProperty("pkc.hop.entryOffset", String.valueOf(c.entryOffset)));
        c.reachSlack = Double.parseDouble(System.getProperty("pkc.hop.reachSlack", String.valueOf(c.reachSlack)));
        c.patches = !"false".equals(System.getProperty("pkc.hop.patches"));
        c.freeAim = !"false".equals(System.getProperty("pkc.hop.freeAim"));
        c.goalWatch = !"false".equals(System.getProperty("pkc.hop.goalWatch"));
        c.landReplays = Long.getLong("pkc.hop.landReplays", c.landReplays);
        c.lateLandReplays = Long.getLong("pkc.hop.lateLandReplays", c.lateLandReplays);
        c.longFalls = !"false".equals(System.getProperty("pkc.hop.longFalls"));
        c.rescue = !"false".equals(System.getProperty("pkc.hop.rescue"));
        c.cacheTargets = !"false".equals(System.getProperty("pkc.hop.cacheTargets"));
        c.catchNear = Double.parseDouble(System.getProperty("pkc.hop.catchNear", String.valueOf(c.catchNear)));
        c.catchHold = !"false".equals(System.getProperty("pkc.hop.catchHold"));
        c.sneakDrift = !"false".equals(System.getProperty("pkc.hop.sneakDrift"));
        c.airCost = Double.parseDouble(System.getProperty("pkc.hop.airCost", String.valueOf(c.airCost)));
        c.catchRepair = !"false".equals(System.getProperty("pkc.hop.catchRepair"));
        c.catchReplays = Long.getLong("pkc.hop.catchReplays", c.catchReplays);
        c.catchCalls = Integer.getInteger("pkc.hop.catchCalls", c.catchCalls);
        c.landCalls = Integer.getInteger("pkc.hop.landCalls", c.landCalls);
        c.afterNodes = Integer.getInteger("pkc.hop.afterNodes", c.afterNodes);
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        if (System.getProperty("pkc.suite.rows") != null) {
            List<InputRow> known = "human".equals(System.getProperty("pkc.suite.rows")) ? p.reference : loadRows(System.getProperty("pkc.suite.rows"));
            FastSimulator check = p.newSim();
            check.restoreCheckpoint(p.start);
            StringBuilder sb = new StringBuilder("KNOWN");
            for (int i = 0; i < known.size(); i++) {
                if (p.patches != null) check.setBlockPatches(p.patches.at(p.startRow + i));
                check.applyInput(known.get(i));
                check.tick();
                FastPlayer q = check.player();
                InputRow kr = known.get(i);
                sb.append(String.format(Locale.ROOT, "%n  %d %.3f %.3f %.3f v %.2f %.2f %.2f yaw %.0f g%s m%d h %.1f keys %s%s%s%s%s%s%s", i + 1, q.posX, q.posY, q.posZ,
                        q.motionX, q.motionY, q.motionZ, q.yaw, q.onGround ? "1" : "0", q.medium, p.field.distance(RouteProbe.read(check)),
                        kr.isKeyActive(InputRow.Key.W) ? "W" : "", kr.isKeyActive(InputRow.Key.A) ? "A" : "", kr.isKeyActive(InputRow.Key.S) ? "S" : "",
                        kr.isKeyActive(InputRow.Key.D) ? "D" : "", kr.isKeyActive(InputRow.Key.JUMP) ? "J" : "",
                        kr.isKeyActive(InputRow.Key.SNEAK) ? "N" : "", kr.isKeyActive(InputRow.Key.SPRINT) ? "R" : ""));
                if (i + 1 >= p.target + 2) break;
            }
            System.out.println(sb);
        }
        String dump = System.getProperty("pkc.hop.dump");
        if (dump != null) {
            String[] d = dump.split(",");
            for (String line : w0.dump(Integer.parseInt(d[0]), Integer.parseInt(d[1]), Integer.parseInt(d[2]), Integer.parseInt(d[3]),
                    Integer.parseInt(d[4]), Integer.parseInt(d[5]))) {
                System.out.println("DUMP " + line);
            }
        }
        int rounds = Integer.getInteger("pkc.hop.rounds", 1);
        de.legoshi.parkourcalc.core.routesearch.HopSearch.Result hr = null;
        long t0 = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            t0 = System.nanoTime();
            hr = new de.legoshi.parkourcalc.core.routesearch.HopSearch(w0, p.timeline, start, p.goal, p.field, c).run();
        }
        long t1 = System.nanoTime();
        res.note = hr.profile();
        if (hr.found) {
            de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                    w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
            List<InputRow> rows = w.rows(hr.keys, hr.yaws);
            long t2 = System.nanoTime();
            res.note += String.format(Locale.ROOT, " rows+replay %.1f ms", (t2 - t1) / 1e6);
            if (rows != null) {
                res.found = true;
                res.rows = rows;
                res.ticks = rows.size();
                res.valid = p.replays(rows);
                res.first = hr.nanosFirst / 1e9;
                res.best = (t2 - t0) / 1e9;
            } else {
                res.note += " ROWS-FAILED " + hr.ticks;
            }
        }
        if (!hr.found && !hr.nearMiss.isEmpty() && !"false".equals(System.getProperty("pkc.hop.land"))) {
            de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                    w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
            long each = (long) (Double.parseDouble(System.getProperty("pkc.hop.landMs", "400")) * 1e6);
            for (int i = 0; i < hr.nearMiss.size() && !res.found; i++) {
                long l0 = System.nanoTime();
                long capReplays = Long.getLong("pkc.hop.benchLandReplays", 12000L);
                List<InputRow> rows = capReplays > 0L ? w.repairPlan(hr.nearKeys.get(i), hr.nearYaws.get(i), 5_000_000_000L, capReplays)
                        : w.repairPlan(hr.nearKeys.get(i), hr.nearYaws.get(i), each);
                res.note += String.format(Locale.ROOT, " | lander %d: near %.3f len %d %s %.1f ms", i, hr.nearMiss.get(i), hr.nearKeys.get(i).length,
                        w.repairNote, (System.nanoTime() - l0) / 1e6);
                if (rows != null) {
                    res.found = true;
                    res.rows = rows;
                    res.ticks = rows.size();
                    res.valid = p.replays(rows);
                    res.first = (System.nanoTime() - t0) / 1e9;
                    res.best = res.first;
                }
            }
        }
        res.total = (System.nanoTime() - t0) / 1e9;
        return res;
    }

    static void gameStart(FastPlayer fp, String[] t) {
        double x = Double.parseDouble(t[0]);
        double y = Double.parseDouble(t[1]);
        double z = Double.parseDouble(t[2]);
        double dx = x - fp.posX;
        double dy = y - fp.posY;
        double dz = z - fp.posZ;
        fp.posX = x;
        fp.posY = y;
        fp.posZ = z;
        fp.minX += dx;
        fp.maxX += dx;
        fp.minY += dy;
        fp.maxY += dy;
        fp.minZ += dz;
        fp.maxZ += dz;
        fp.motionX = Double.parseDouble(t[4]);
        fp.motionY = Double.parseDouble(t[5]);
        fp.motionZ = Double.parseDouble(t[6]);
        fp.yaw = Float.parseFloat(t[8]);
        fp.onGround = Boolean.parseBoolean(t[10]);
        fp.collidedHorizontally = Boolean.parseBoolean(t[12]);
        fp.collidedVertically = Boolean.parseBoolean(t[14]);
        fp.sprinting = Boolean.parseBoolean(t[16]);
        fp.sneaking = Boolean.parseBoolean(t[18]);
        fp.jumpTicks = Integer.parseInt(t[20]);
        fp.jumpMovementFactor = Float.parseFloat(t[22]);
        fp.fallDistance = Float.parseFloat(t[24]);
        fp.prevSneak = Boolean.parseBoolean(t[26]);
        fp.prevMoveForward = Float.parseFloat(t[28]);
        fp.sprintToggleTimer = Integer.parseInt(t[30]);
        fp.sprintingTicksLeft = Integer.parseInt(t[32]);
        String[] amp = t[34].split("/");
        fp.speed = Integer.parseInt(amp[0]);
        fp.slowness = Integer.parseInt(amp[1]);
        fp.jumpBoost = Integer.parseInt(amp[2]);
        String[] mv = t[36].split("/");
        fp.moveForward = Float.parseFloat(mv[0]);
        fp.moveStrafe = Float.parseFloat(mv[1]);
        fp.medium = Integer.parseInt(t[38]);
        String[] wet = t[40].split("/");
        fp.inWater = Boolean.parseBoolean(wet[0]);
        fp.inWeb = Boolean.parseBoolean(wet[1]);
    }

    public static List<InputRow> loadRows(String path) throws java.io.IOException {
        com.google.gson.JsonObject o = new com.google.gson.JsonParser().parse(new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8)).getAsJsonObject();
        List<InputRow> out = new ArrayList<InputRow>();
        for (com.google.gson.JsonElement e : o.getAsJsonArray("rows")) {
            com.google.gson.JsonObject r = e.getAsJsonObject();
            InputRow row = new InputRow();
            for (com.google.gson.JsonElement k : r.getAsJsonArray("keys")) {
                row.setKeyActive(InputRow.Key.valueOf(k.getAsString()), true);
            }
            row.setYaw(r.get("yaw").getAsFloat());
            row.setPitch(r.get("pitch").getAsFloat());
            row.setYawLocked(r.has("locked") && r.get("locked").getAsBoolean());
            out.add(row);
        }
        return out;
    }

    static Result plainWave(Problem p, long budget) throws Exception {
        Result res = new Result();
        long t0 = System.nanoTime();
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        final String cfg = System.getProperty("pkc.suite.wavecfg", "");
        w.tune(c -> {
            for (String part : cfg.split(",")) {
                if (part.isEmpty()) {
                    continue;
                }
                String[] kv = part.split("=");
                try {
                    java.lang.reflect.Field f = WaveSearch.Config.class.getField(kv[0]);
                    if (f.getType() == int.class) {
                        f.setInt(c, Integer.parseInt(kv[1]));
                    } else if (f.getType() == double.class) {
                        f.setDouble(c, Double.parseDouble(kv[1]));
                    } else if (f.getType() == boolean.class) {
                        f.setBoolean(c, Boolean.parseBoolean(kv[1]));
                    } else if (kv[0].equals("rank") && kv[1].equals("none")) {
                        f.set(c, null);
                    }
                } catch (ReflectiveOperationException e) {
                    throw new IllegalArgumentException(part, e);
                }
            }
        });
        List<InputRow> found = w.run(Integer.getInteger("pkc.suite.bound", 200), p.threads, budget);
        WaveSearch.Result last = w.last();
        res.found = found != null;
        res.rows = found != null ? found : new ArrayList<InputRow>();
        res.ticks = res.rows.size();
        res.valid = found != null && p.replays(found);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.note = last == null ? "" : String.format(Locale.ROOT, "end=%s sims=%.0fM closed=%d layers=%s", last.end,
                last.sims / 1e6, last.closed, last.layers);
        return res;
    }

    static Result repairRows(Problem p, long budget, boolean unloop) throws Exception {
        Result res = new Result();
        List<InputRow> rows = loadRows(System.getProperty("pkc.suite.rows"));
        long t0 = System.nanoTime();
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        List<InputRow> fixed = unloop ? w.unloop(rows, p.threads, budget) : w.repair(rows, budget);
        res.found = fixed != null;
        res.rows = fixed != null ? fixed : rows;
        res.ticks = res.rows.size();
        res.valid = fixed != null && p.replays(fixed);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.note = "from " + rows.size() + " " + w.loopNote + " " + w.repairNote;
        return res;
    }

    static Result guidedRows(Problem p, long budget) throws Exception {
        Result res = new Result();
        List<InputRow> rows = loadRows(System.getProperty("pkc.suite.rows"));
        long t0 = System.nanoTime();
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        String steps = System.getProperty("pkc.suite.guides");
        if (steps != null) {
            String[] parts = steps.split(";");
            double[][] g = new double[parts.length][];
            for (int i = 0; i < parts.length; i++) {
                String[] f = parts[i].split(",");
                g[i] = new double[] {Double.parseDouble(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2]), 1.0 / Double.parseDouble(f[3]), 1.0 / Double.parseDouble(f[4])};
            }
            w.guides(g);
        }
        final int chunk = Integer.getInteger("pkc.suite.chunk", 0);
        final int slice = Integer.getInteger("pkc.suite.piece", 0);
        if (chunk > 0 || slice > 0) {
            w.tune(c -> {
                if (chunk > 0) {
                    c.chunk = chunk;
                }
                if (slice > 0) {
                    c.slice = slice;
                }
            });
        }
        List<InputRow> guided = w.guided(rows, p.threads, budget);
        res.found = guided != null;
        res.rows = guided != null ? guided : rows;
        res.ticks = res.rows.size();
        res.valid = p.replays(res.rows);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.note = "from " + rows.size() + " guide=" + w.guideNote + " profile=" + w.guideProfile;
        return res;
    }

    static Result spliceRows(Problem p, long budget) throws Exception {
        Result res = new Result();
        List<InputRow> rows = loadRows(rowsPath(p));
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        boolean replays = p.replays(rows);
        long t0 = System.nanoTime();
        List<InputRow> cut = w.splice(rows, p.threads, budget, c -> {
            c.beam = Integer.getInteger("pkc.splice.beam", c.beam);
            c.depth = Integer.getInteger("pkc.splice.depth", c.depth);
            c.stride = Integer.getInteger("pkc.splice.stride", c.stride);
            c.ahead = Integer.getInteger("pkc.splice.ahead", c.ahead);
            c.tries = Integer.getInteger("pkc.splice.tries", c.tries);
            c.levels = Integer.getInteger("pkc.splice.levels", c.levels);
            c.quickBeam = Integer.getInteger("pkc.splice.quick", c.quickBeam);
            c.tryReplays = Long.getLong("pkc.splice.replays", c.tryReplays);
            c.chains = Integer.getInteger("pkc.splice.chains", c.chains);
            c.lead = Double.parseDouble(System.getProperty("pkc.splice.lead", String.valueOf(c.lead)));
            c.reachPos = Double.parseDouble(System.getProperty("pkc.splice.pos", String.valueOf(c.reachPos)));
            c.reachSpeed = Double.parseDouble(System.getProperty("pkc.splice.speed", String.valueOf(c.reachSpeed)));
            c.tryNanos = (long) (Double.parseDouble(System.getProperty("pkc.splice.trySec", "0.5")) * 1e9);
            c.fieldShare = Double.parseDouble(System.getProperty("pkc.splice.field", String.valueOf(c.fieldShare)));
            c.fieldSpeed = Double.parseDouble(System.getProperty("pkc.splice.fieldSpeed", String.valueOf(c.fieldSpeed)));
            c.leadSpeed = Double.parseDouble(System.getProperty("pkc.splice.leadSpeed", String.valueOf(c.leadSpeed)));
            c.leadAhead = Integer.getInteger("pkc.splice.leadAhead", c.leadAhead);
            c.leadBonus = Double.parseDouble(System.getProperty("pkc.splice.leadBonus", String.valueOf(c.leadBonus)));
            c.deepStride = Integer.getInteger("pkc.splice.deepStride", c.deepStride);
            String order = System.getProperty("pkc.splice.order");
            if (order != null) {
                String[] parts = order.split(",");
                c.order = new int[parts.length];
                for (int i = 0; i < parts.length; i++) c.order[i] = Integer.parseInt(parts[i].trim());
            }
        });
        res.total = (System.nanoTime() - t0) / 1e9;
        res.found = cut != null;
        res.rows = cut != null ? cut : rows;
        res.ticks = res.rows.size();
        res.valid = p.replays(res.rows) && w.lands(res.rows);
        boolean calm = false;
        if (cut != null && Boolean.getBoolean("pkc.splice.calm")) {
            List<InputRow> calmed = w.calm(cut, true);
            calm = calmed != null && w.lands(calmed) && p.replays(calmed);
            res.note = "calm " + (calmed == null ? "none" : calmed.size() + "t lands=" + calm) + " " + w.calmNote + " ";
        }
        res.note += "from " + rows.size() + (replays ? " replays " : " does not replay ") + "valid=" + res.valid + " " + w.spliceNote;
        return res;
    }

    static String rowsPath(Problem p) {
        return System.getProperty("pkc.suite.rows").replace("{label}", p.label);
    }

    static String keyText(InputRow r) {
        StringBuilder sb = new StringBuilder();
        if (r.isKeyActive(InputRow.Key.W)) sb.append('W');
        if (r.isKeyActive(InputRow.Key.A)) sb.append('A');
        if (r.isKeyActive(InputRow.Key.S)) sb.append('S');
        if (r.isKeyActive(InputRow.Key.D)) sb.append('D');
        if (r.isKeyActive(InputRow.Key.JUMP)) sb.append('J');
        if (r.isKeyActive(InputRow.Key.SNEAK)) sb.append('N');
        if (r.isKeyActive(InputRow.Key.SPRINT)) sb.append('R');
        return sb.toString();
    }

    static List<String> traceText(Problem p, List<InputRow> rows, int count) {
        List<String> out = new ArrayList<String>();
        FastSimulator sim = p.newSim();
        sim.restoreCheckpoint(p.start);
        for (int i = 0; i < count && i < rows.size(); i++) {
            FastPlayer q = sim.player();
            InputRow r = rows.get(i);
            if (p.patches != null) sim.setBlockPatches(p.patches.at(p.startRow + i));
            sim.applyInput(r);
            String before = String.format(Locale.ROOT, "%8.3f %7.3f %8.3f %s%s v%.3f", q.posX, q.posY, q.posZ, q.onGround ? "G" : "a",
                    q.medium != 0 ? "m" + q.medium : (q.inWater ? "w" : " "), Math.sqrt(q.motionX * q.motionX + q.motionZ * q.motionZ));
            float yaw = sim.player().yaw;
            sim.tick();
            out.add(String.format(Locale.ROOT, "%s %-5s y%7.1f", before, keyText(r), yaw));
        }
        FastPlayer q = sim.player();
        out.add(String.format(Locale.ROOT, "%8.3f %7.3f %8.3f %s END", q.posX, q.posY, q.posZ, q.onGround ? "G" : "a"));
        return out;
    }

    static Result diffRows(Problem p, long budget) throws Exception {
        Result res = new Result();
        List<InputRow> rows = "human".equals(System.getProperty("pkc.suite.rows")) ? new ArrayList<InputRow>(p.reference.subList(0, Math.max(0, p.target))) : loadRows(rowsPath(p));
        List<String> human = traceText(p, p.reference, p.target);
        List<String> ours = traceText(p, rows, rows.size());
        System.out.println("DIFF " + p.label + " human " + p.target + " ours " + rows.size());
        for (int i = 0; i < Math.max(human.size(), ours.size()); i++) {
            System.out.println(String.format(Locale.ROOT, "%3d H %-48s | O %s", i, i < human.size() ? human.get(i) : "", i < ours.size() ? ours.get(i) : ""));
        }
        res.found = true;
        res.rows = rows;
        res.ticks = rows.size();
        res.valid = p.replays(rows);
        return res;
    }

    static Result retimeRows(Problem p, long budget) throws Exception {
        Result res = new Result();
        List<InputRow> rows = loadRows(rowsPath(p));
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        long t0 = System.nanoTime();
        List<InputRow> cut = w.retime(rows, budget, c -> {
            c.maxDrop = Integer.getInteger("pkc.retime.drop", c.maxDrop);
            c.aim = !"false".equals(System.getProperty("pkc.retime.aim"));
            c.swap = !"false".equals(System.getProperty("pkc.retime.swap"));
            c.climb = !"false".equals(System.getProperty("pkc.retime.climb"));
            c.subGoal = Boolean.getBoolean("pkc.retime.subGoal");
            c.subSpan = Integer.getInteger("pkc.retime.subSpan", c.subSpan);
            c.subSweeps = Integer.getInteger("pkc.retime.subSweeps", c.subSweeps);
            c.subSims = Long.getLong("pkc.retime.subSims", c.subSims);
            c.aimJumpStep = Float.parseFloat(System.getProperty("pkc.retime.aimJump", String.valueOf(c.aimJumpStep)));
            c.aimAirStep = Float.parseFloat(System.getProperty("pkc.retime.aimAir", String.valueOf(c.aimAirStep)));
            c.aimSpan = Float.parseFloat(System.getProperty("pkc.retime.aimSpan", String.valueOf(c.aimSpan)));
            c.aimLead = Integer.getInteger("pkc.retime.aimLead", c.aimLead);
            c.tryNanos = 600_000_000_000L;
            c.reach = Integer.getInteger("pkc.retime.reach", c.reach);
            c.tries = Integer.getInteger("pkc.retime.tries", c.tries);
            c.tryReplays = Long.getLong("pkc.retime.replays", c.tryReplays);
            c.nearMiss = Double.parseDouble(System.getProperty("pkc.retime.near", String.valueOf(c.nearMiss)));
        });
        res.total = (System.nanoTime() - t0) / 1e9;
        res.found = cut != null;
        res.rows = cut != null ? cut : rows;
        res.ticks = res.rows.size();
        res.valid = p.replays(res.rows) && w.lands(res.rows);
        res.note = "from " + rows.size() + " valid=" + res.valid + " " + w.retimeNote;
        return res;
    }

    static Result windowRows(final Problem p) throws Exception {
        Result res = new Result();
        String path = System.getProperty("pkc.suite.rows");
        if (!"human".equals(path) && !Files.exists(Paths.get(rowsPath(p)))) {
            res.note = "no rows file";
            return res;
        }
        List<InputRow> rows = "human".equals(path) ? new ArrayList<InputRow>(p.reference.subList(0, Math.max(0, p.target)))
                : loadRows(rowsPath(p));
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        boolean valid = w.lands(rows);
        long c0 = cpuNanos();
        long t0 = System.nanoTime();
        List<InputRow> cut = w.window(rows);
        List<InputRow> best = cut == null ? rows : cut;
        res.first = (System.nanoTime() - t0) / 1e9;
        res.best = res.first;
        res.total = res.first;
        res.found = p.replays(best);
        res.rows = best;
        res.ticks = best.size();
        res.valid = res.found;
        res.note = String.format(Locale.ROOT, "from %d (lands %b) to %d lands %b | sims %dk work %dk cpu %.2fs | %s", rows.size(), valid,
                best.size(), w.lands(best), w.windowSims / 1000, w.windowWork / 1000, (cpuNanos() - c0) / 1e9, w.windowNote);
        return res;
    }

    static Result improveRows(final Problem p, long budget) throws Exception {
        Result res = new Result();
        final List<InputRow> rows = loadRows(rowsPath(p));
        final de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        final boolean cpuBudget = Boolean.parseBoolean(System.getProperty("pkc.suite.cpuBudget", "true"));
        final long t0 = System.nanoTime();
        final long c0 = cpuNanos();
        final long cpuEnd = c0 + budget * Math.max(1, p.threads);
        final java.util.concurrent.atomic.AtomicReference<RouteCompressor> running = new java.util.concurrent.atomic.AtomicReference<RouteCompressor>();
        final java.util.concurrent.atomic.AtomicBoolean over = new java.util.concurrent.atomic.AtomicBoolean();
        final boolean useSqueeze = !Boolean.getBoolean("pkc.improve.noSqueeze");
        final long squeezeNanos = (long) (Double.parseDouble(System.getProperty("pkc.improve.squeezeSec", "6")) * 1e9);
        w.improveTarget = Boolean.getBoolean("pkc.improve.toHuman") ? p.target : 0;
        w.improveSimCap = (long) (Double.parseDouble(System.getProperty("pkc.improve.simCap", "0")) * 1e6);
        w.rerouteWidth = Integer.getInteger("pkc.improve.reroute", 100);
        w.improveTrail = Boolean.getBoolean("pkc.improve.trail");
        w.improveRouteRank = Boolean.getBoolean("pkc.improve.routeRank");
        w.improveMoves = !"false".equals(System.getProperty("pkc.improve.moves"));
        w.improveCross = !"false".equals(System.getProperty("pkc.improve.cross"));
        Thread watch = new Thread(() -> {
            try {
                while (!over.get()) {
                    if (cpuBudget && cpuNanos() >= cpuEnd) {
                        w.cancel();
                        RouteCompressor rc = running.get();
                        if (rc != null) rc.cancel();
                        return;
                    }
                    Thread.sleep(20L);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        watch.setDaemon(true);
        watch.start();
        final StringBuilder marks = new StringBuilder();
        final int[] seeds = {0};
        de.legoshi.parkourcalc.core.routesearch.WaveRoute.Squeeze squeeze = !useSqueeze ? null : (from, nanos) -> {
            RouteCompressor rc = new RouteCompressor(p.workers(), p.start, p.startRow, p.patches, p.goal)
                    .seed(Long.getLong("pkc.suite.seed", 1L) + seeds[0]++).stall(squeezeNanos / 2);
            running.set(rc);
            if (cpuBudget && cpuNanos() >= cpuEnd) return null;
            List<InputRow> c = rc.compress(from, Math.min(squeezeNanos, nanos));
            running.set(null);
            return c;
        };
        List<InputRow> out = w.improve(rows, p.threads, cpuBudget ? budget * 8 : budget, squeeze, found ->
                marks.append(String.format(Locale.ROOT, " %d@%.1fcpu/%.1fMsims", found.size(), (cpuNanos() - c0) / 1e9, w.improveSims / 1e6)));
        over.set(true);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.found = true;
        res.rows = out != null ? out : rows;
        res.ticks = res.rows.size();
        res.valid = p.replays(res.rows) && w.lands(res.rows);
        if (out != null && Boolean.getBoolean("pkc.splice.calm")) {
            List<InputRow> calmed = w.calm(out, true);
            boolean calm = calmed != null && w.lands(calmed) && p.replays(calmed);
            res.note = "calm " + (calmed == null ? "none" : calmed.size() + "t lands=" + calm) + " ";
        }
        res.note += "BESTS" + marks + String.format(Locale.ROOT, " END %.1fcpu/%.1fMsims", (cpuNanos() - c0) / 1e9, w.improveSims / 1e6)
                + " | " + w.improveNote + " valid=" + res.valid;
        return res;
    }

    static Result graftRows(final Problem p, long budget) throws Exception {
        Result res = new Result();
        List<InputRow> rows = loadRows(rowsPath(p));
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        int probeTick = Integer.getInteger("pkc.graft.probe", -1);
        if (probeTick >= 0) {
            FastSimulator sim = p.newSim();
            sim.restoreCheckpoint(p.start);
            for (int i = 0; i < probeTick; i++) {
                if (p.patches != null) sim.setBlockPatches(p.patches.at(p.startRow + i));
                sim.applyInput(rows.get(i));
                sim.tick();
            }
            FastPlayer from = sim.player().copy();
            Movement189 mv = new Movement189(p.timeline != null ? p.timeline[0] : p.world);
            System.out.println("PROBE from " + from.posX + " " + from.posY + " " + from.posZ + " g " + from.onGround);
            int[] combos = {FastMovement.W | FastMovement.SPRINT, FastMovement.W | FastMovement.SPRINT | FastMovement.A, FastMovement.W | FastMovement.SPRINT | FastMovement.D};
            for (int run = 0; run <= 5; run++) {
                for (int combo : combos) {
                    StringBuilder line = new StringBuilder("run " + run + " keys " + combo + ":");
                    for (int deg = -180; deg < 180; deg += 3) {
                        FastPlayer q = from.copy();
                        q.yaw = deg;
                        for (int i = 0; i < run; i++) mv.tick(q, combo);
                        mv.tick(q, combo | FastMovement.JUMP);
                        int air = 1;
                        while (air < 30 && !q.onGround) {
                            mv.tick(q, combo);
                            air++;
                        }
                        double dx = q.posX - from.posX;
                        double dz = q.posZ - from.posZ;
                        if (q.onGround && Math.sqrt(dx * dx + dz * dz) > 2.5) {
                            line.append(String.format(Locale.ROOT, " [yaw %d t%d %.2f %.2f %.2f]", deg, run + air, q.posX, q.posY, q.posZ));
                        }
                    }
                    System.out.println(line);
                }
            }
        }
        String otherPath = System.getProperty("pkc.graft.other", "");
        List<InputRow> other = otherPath.isEmpty() ? new ArrayList<InputRow>(p.reference.subList(0, p.target))
                : loadRows(otherPath.replace("{label}", p.label));
        List<InputRow> out = w.cross(rows, other, Integer.getInteger("pkc.graft.span", 8));
        res.found = true;
        res.rows = out != null ? out : rows;
        res.ticks = res.rows.size();
        res.valid = p.replays(res.rows) && w.lands(res.rows);
        res.note = w.crossNote + " valid=" + res.valid;
        return res;
    }

    static Result rerouteRows(final Problem p, long budget) throws Exception {
        Result res = new Result();
        List<InputRow> rows = loadRows(rowsPath(p));
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        long t0 = System.nanoTime();
        long c0 = cpuNanos();
        StringBuilder note = new StringBuilder();
        List<InputRow> lead = rows;
        if (Boolean.getBoolean("pkc.reroute.aim")) {
            w.aimKeep = Integer.getInteger("pkc.reroute.aimKeep", 3);
            w.aimMargin = Double.parseDouble(System.getProperty("pkc.reroute.aimMargin", "0.3"));
            for (int round = 0; round < 6; round++) {
                List<InputRow> out = w.aimReroute(lead, p.threads, 100,
                        (long) (Double.parseDouble(System.getProperty("pkc.reroute.cap", "40")) * 1e6), t0 + budget * 8);
                note.append(w.aimNote).append(String.format(Locale.ROOT, " cpu %.1fs | ", (cpuNanos() - c0) / 1e9));
                if (out == null) break;
                lead = out;
            }
        }
        if (Boolean.getBoolean("pkc.reroute.hop")) {
            w.hopAir = Boolean.getBoolean("pkc.reroute.hopAir");
            w.hopSearchSims = (long) (Double.parseDouble(System.getProperty("pkc.reroute.hopSims", "0.3")) * 1e6);
            List<InputRow> out = w.hopReroute(lead, Integer.getInteger("pkc.reroute.stride", 1),
                    (long) (Double.parseDouble(System.getProperty("pkc.reroute.cap", "40")) * 1e6), t0 + budget * 8);
            note.append(w.hopNote).append(String.format(Locale.ROOT, " cpu %.1fs | ", (cpuNanos() - c0) / 1e9));
            if (out != null) lead = out;
        }
        for (String wd : System.getProperty("pkc.reroute.widths", "100").split(",")) {
            if (wd.trim().equals("0")) continue;
            List<InputRow> out = w.reroute(lead, p.threads, Integer.parseInt(wd.trim()), Integer.getInteger("pkc.reroute.stride", 2),
                    (long) (Double.parseDouble(System.getProperty("pkc.reroute.cap", "40")) * 1e6), t0 + budget * 8);
            note.append(w.rerouteNote).append(String.format(Locale.ROOT, " cpu %.1fs | ", (cpuNanos() - c0) / 1e9));
            if (out != null) lead = out;
        }
        res.total = (System.nanoTime() - t0) / 1e9;
        res.found = true;
        res.rows = lead;
        res.ticks = lead.size();
        res.valid = p.replays(lead) && w.lands(lead);
        res.note = note + " valid=" + res.valid;
        return res;
    }

    static Result compressRows(Problem p, long budget) throws Exception {
        Result res = new Result();
        List<InputRow> rows = loadRows(rowsPath(p));
        long t0 = System.nanoTime();
        RouteCompressor rc = new RouteCompressor(p.workers(), p.start, p.startRow, p.patches, p.goal)
                .seed(Long.getLong("pkc.suite.seed", 1L));
        List<InputRow> c = rc.compress(rows, budget);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.found = c.size() < rows.size();
        res.rows = c;
        res.ticks = c.size();
        res.valid = p.replays(c);
        res.note = "from " + rows.size() + " windows " + rc.windows() + " " + rc.history();
        return res;
    }

    static Result squeezeRows(Problem p, long budget) throws Exception {
        Result res = new Result();
        List<InputRow> rows = loadRows(rowsPath(p));
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        long t0 = System.nanoTime();
        long end = t0 + budget;
        long squeeze = (long) (Double.parseDouble(System.getProperty("pkc.squeeze.compressSec", "12")) * 1e9);
        StringBuilder note = new StringBuilder("from " + rows.size());
        List<InputRow> lead = rows;
        long t = System.nanoTime();
        List<InputRow> cut = w.unloop(lead, p.threads, Math.min(3_000_000_000L, end - t));
        note.append(String.format(Locale.ROOT, " | unloop %d to %d %.1fs", lead.size(), cut == null ? lead.size() : cut.size(), (System.nanoTime() - t) / 1e9));
        if (cut != null && cut.size() < lead.size() && p.replays(cut)) lead = cut;
        List<InputRow> best = lead;
        t = System.nanoTime();
        List<InputRow> direct = w.splice(lead, p.threads, Math.max(1L, (end - t) / 2));
        note.append(String.format(Locale.ROOT, " | A splice %s at %.1fs", w.spliceBrief, (System.nanoTime() - t0) / 1e9));
        if (direct != null && direct.size() < best.size() && p.replays(direct)) best = direct;
        List<InputRow> other = lead;
        for (int round = 0; round < 4 && System.nanoTime() < end; round++) {
            int before = other.size();
            t = System.nanoTime();
            RouteCompressor rc = new RouteCompressor(p.workers(), p.start, p.startRow, p.patches, p.goal)
                    .seed(Long.getLong("pkc.suite.seed", 1L) + round).stall(squeeze / 2);
            List<InputRow> c = rc.compress(other, Math.min(squeeze, Math.max(1L, end - t)));
            note.append(String.format(Locale.ROOT, " | B compress %d to %d %.1fs at %.1fs", other.size(), c.size(), (System.nanoTime() - t) / 1e9, (System.nanoTime() - t0) / 1e9));
            if (c.size() < other.size() && p.replays(c)) other = c;
            if (System.nanoTime() >= end) break;
            t = System.nanoTime();
            List<InputRow> spliced = w.splice(other, p.threads, end - t);
            note.append(String.format(Locale.ROOT, " | B splice %s at %.1fs", w.spliceBrief, (System.nanoTime() - t0) / 1e9));
            if (spliced != null && spliced.size() < other.size() && p.replays(spliced)) other = spliced;
            if (other.size() == before) break;
        }
        if (other.size() < best.size()) best = other;
        res.total = (System.nanoTime() - t0) / 1e9;
        res.found = best.size() < rows.size();
        res.rows = best;
        res.ticks = best.size();
        res.valid = p.replays(best) && w.lands(best);
        res.note = note + " valid=" + res.valid;
        return res;
    }

    static Result trimRows(Problem p, long budget) throws Exception {
        Result res = new Result();
        long t0 = System.nanoTime();
        List<InputRow> rows = loadRows(System.getProperty("pkc.suite.rows"));
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        List<InputRow> cut = w.trim(rows, p.threads, budget);
        res.found = cut != null;
        res.rows = cut != null ? cut : rows;
        res.ticks = res.rows.size();
        res.valid = p.replays(res.rows);
        res.total = (System.nanoTime() - t0) / 1e9;
        res.note = "from " + rows.size() + (p.replays(rows) ? " replays " : " does not replay ") + w.trimNote;
        return res;
    }

    static Result beamLand(final Problem p, long budget) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        boolean cpuBudget = Boolean.getBoolean("pkc.suite.cpuBudget");
        long end = t0 + (cpuBudget ? budget * 8 : budget);
        long cpuEnd = cpuBudget ? cpuNanos() + budget * Math.max(1, p.threads) : Long.MAX_VALUE;
        RouteSearchConfig c = baseConfig(p);
        if (c.nearMisses <= 0) c.nearMisses = 200;
        c.nearMissRadius = Double.parseDouble(System.getProperty("pkc.suite.missRadius", "0.5"));
        RouteSearch s = p.search(p.start, p.startRow, c);
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        de.legoshi.parkourcalc.core.routesearch.RouteLander lander = new de.legoshi.parkourcalc.core.routesearch.RouteLander(w,
                Integer.getInteger("pkc.suite.landers", 2));
        long settle = (long) (Double.parseDouble(System.getProperty("pkc.suite.afterFound", "0")) * 1e9);
        long stopAt = end;
        List<InputRow> rows = null;
        String how = "";
        while (System.nanoTime() < stopAt && (cpuEnd == Long.MAX_VALUE || cpuNanos() < cpuEnd)) {
            RouteSearch.Status st = s.run(Math.min(200_000_000L, Math.max(1L, stopAt - System.nanoTime())));
            lander.offer(s.nearMisses());
            List<InputRow> landed = lander.best();
            if (landed != null && (rows == null || landed.size() < rows.size())) {
                if (rows == null) {
                    r.first = (System.nanoTime() - t0) / 1e9;
                    stopAt = Math.min(end, System.nanoTime() + settle);
                }
                rows = landed;
                r.best = (System.nanoTime() - t0) / 1e9;
                how = lander.note();
            }
            if (st == RouteSearch.Status.FOUND) {
                if (rows == null || s.rows().size() < rows.size()) {
                    if (rows == null) r.first = (System.nanoTime() - t0) / 1e9;
                    rows = s.rows();
                    r.best = (System.nanoTime() - t0) / 1e9;
                    how = "beam at depth " + s.depth();
                }
                break;
            }
            if (st != RouteSearch.Status.RUNNING) break;
        }
        s.cancel();
        s.run(1_000_000L);
        r.note = how + " depth " + s.depth() + " tries " + lander.tries() + " misses " + s.nearMisses().size();
        r.note += String.format(Locale.ROOT, " sims %.1fM expanded %dk", s.simTicks() / 1e6, s.expanded() / 1000);
        r.note += " lander " + lander.work();
        r.note += " profile " + s.profile();
        if (Boolean.getBoolean("pkc.suite.trail")) for (String t : lander.trail()) System.out.println("TRAIL " + p.label + " " + t);
        lander.close();
        r.total = (System.nanoTime() - t0) / 1e9;
        if (rows == null) return r;
        r.found = true;
        r.ticks = rows.size();
        r.rows = rows;
        r.valid = p.replays(rows);
        lastRows = rows;
        return r;
    }

    static Result firstLand(final Problem p, long budget) throws Exception {
        Result r = new Result();
        long cap = (long) (Double.parseDouble(System.getProperty("pkc.suite.simCap", "40")) * 1e6);
        int perLayer = Integer.getInteger("pkc.suite.tryPerLayer", 6);
        RouteSearchConfig c = baseConfig(p);
        if (c.nearMisses <= 0) c.nearMisses = 200;
        c.nearMissRadius = Double.parseDouble(System.getProperty("pkc.suite.missRadius", "0.5"));
        RouteSearch s = p.search(p.start, p.startRow, c);
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        java.util.Set<Long> tried = new java.util.HashSet<Long>();
        List<InputRow> rows = null;
        String how = "";
        long t0 = System.nanoTime();
        long cpu0 = cpuNanos();
        long searchCpu = 0L;
        int tries = 0;
        RouteSearch.Status st = RouteSearch.Status.RUNNING;
        while (rows == null && st == RouteSearch.Status.RUNNING && s.simTicks() < cap) {
            int d = s.depth();
            long b0 = cpuNanos();
            while (s.depth() == d && st == RouteSearch.Status.RUNNING) st = s.step(1L);
            searchCpu += cpuNanos() - b0;
            if (st == RouteSearch.Status.FOUND) {
                rows = s.rows();
                how = "beam";
                break;
            }
            int now = 0;
            for (RouteSearch.NearMiss m : s.nearMisses()) {
                if (m.rows == null || m.rows.isEmpty()) continue;
                if (!tried.add(((long) m.ticks << 32) ^ Double.doubleToLongBits(m.distance))) continue;
                if (now++ >= perLayer) {
                    tried.remove(((long) m.ticks << 32) ^ Double.doubleToLongBits(m.distance));
                    break;
                }
                tries++;
                rows = w.repair(m.rows, 3_000_000_000L);
                if (rows != null) {
                    how = String.format(Locale.ROOT, "miss %dt %.3f", m.ticks, m.distance);
                    break;
                }
            }
        }
        r.total = (System.nanoTime() - t0) / 1e9;
        r.first = r.total;
        r.best = r.total;
        String note = String.format(Locale.ROOT, "FL simsM %.2f depth %d ticks %s searchCpu %.2f perNode %.1f tries %d %s", s.simTicks() / 1e6, s.depth(),
                rows == null ? "-" : String.valueOf(rows.size()), searchCpu / 1e9, s.simTicks() / (double) Math.max(1L, s.expanded()), tries, how);
        if (st == RouteSearch.Status.RUNNING) {
            s.cancel();
            s.run(1_000_000L);
        }
        r.note = note + " profile " + s.profile();
        if (rows == null) return r;
        r.found = true;
        r.ticks = rows.size();
        r.rows = rows;
        r.valid = p.replays(rows);
        lastRows = rows;
        return r;
    }

    static Result widthLadder(final Problem p, long budget) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        boolean cpuBudget = Boolean.getBoolean("pkc.suite.cpuBudget");
        long end = t0 + (cpuBudget ? budget * 8 : budget);
        long cpuEnd = cpuBudget ? cpuNanos() + budget * Math.max(1, p.threads) : Long.MAX_VALUE;
        String[] widths = System.getProperty("pkc.ladder.widths", "100,300,1000").split(",");
        String[] caps = System.getProperty("pkc.ladder.caps", "1.5,4,10").split(",");
        String ranked = System.getProperty("pkc.ladder.cfg", "landingValue=true;goalFunnel=true");
        boolean fallback = !Boolean.getBoolean("pkc.ladder.noFallback");
        long simsTotal = 0L;
        long expandedTotal = 0L;
        List<InputRow> rows = null;
        StringBuilder note = new StringBuilder();
        String stage = "none";
        for (int i = 0; i <= widths.length && rows == null; i++) {
            boolean last = i == widths.length;
            if (last && !fallback) break;
            RouteSearchConfig c = baseConfig(p);
            long cap = Long.MAX_VALUE;
            String label = "w" + c.beamWidth + "default";
            if (!last) {
                RouteOfflineProbe.applyCfg(c, ranked);
                c.maxTicks = Integer.getInteger("pkc.ladder.maxTicks", 80);
                c.beamWidth = Integer.parseInt(widths[i].trim());
                cap = (long) (Double.parseDouble(caps[Math.min(i, caps.length - 1)].trim()) * 1e6);
                label = "w" + c.beamWidth;
            }
            if (c.nearMisses <= 0) c.nearMisses = 200;
            c.nearMissRadius = Double.parseDouble(System.getProperty("pkc.suite.missRadius", "0.5"));
            RouteSearch s = p.search(p.start, p.startRow, c);
            de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                    p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
            de.legoshi.parkourcalc.core.routesearch.RouteLander lander = new de.legoshi.parkourcalc.core.routesearch.RouteLander(w,
                    Integer.getInteger("pkc.suite.landers", 2));
            String how = "";
            RouteSearch.Status st = RouteSearch.Status.RUNNING;
            while (System.nanoTime() < end && (cpuEnd == Long.MAX_VALUE || cpuNanos() < cpuEnd) && s.simTicks() < cap) {
                st = s.run(Math.min(last ? 200_000_000L : 30_000_000L, Math.max(1L, end - System.nanoTime())));
                lander.offer(s.nearMisses());
                List<InputRow> landed = lander.best();
                if (landed != null && (rows == null || landed.size() < rows.size())) {
                    rows = landed;
                    how = "lander";
                }
                if (st == RouteSearch.Status.FOUND) {
                    if (rows == null || s.rows().size() < rows.size()) {
                        rows = s.rows();
                        how = "beam";
                    }
                    break;
                }
                if (st != RouteSearch.Status.RUNNING || rows != null) break;
            }
            if (rows == null && st == RouteSearch.Status.RUNNING && !last) {
                long wait = System.nanoTime() + (long) (Double.parseDouble(System.getProperty("pkc.ladder.landWait", "0.3")) * 1e9);
                while (System.nanoTime() < wait && lander.best() == null) Thread.sleep(10L);
                if (lander.best() != null) {
                    rows = lander.best();
                    how = "lander late";
                }
            }
            s.cancel();
            s.run(1_000_000L);
            simsTotal += s.simTicks();
            expandedTotal += s.expanded();
            note.append(String.format(Locale.ROOT, " [%s %s depth %d sims %.2fM expanded %.1fk tries %d misses %d %s%s]", label,
                    rows != null ? "FOUND " + rows.size() + " by " + how : st == RouteSearch.Status.RUNNING ? "capped" : "ended " + st,
                    s.depth(), s.simTicks() / 1e6, s.expanded() / 1e3, lander.tries(), s.nearMisses().size(),
                    last || Boolean.getBoolean("pkc.ladder.profile") ? "profile " + s.profile() : "", ""));
            if (rows != null) {
                stage = label;
                r.first = (System.nanoTime() - t0) / 1e9;
                r.best = r.first;
            }
            lander.close();
        }
        r.note = "stage " + stage + String.format(Locale.ROOT, " total %.2fM sims", simsTotal / 1e6) + note;
        r.total = (System.nanoTime() - t0) / 1e9;
        if (rows == null) return r;
        r.found = true;
        r.ticks = rows.size();
        r.rows = rows;
        r.valid = p.replays(rows);
        lastRows = rows;
        return r;
    }

    static long digestRows(long h, List<InputRow> rows) {
        for (InputRow row : rows) {
            int m = 0;
            for (InputRow.Key k : InputRow.Key.ALL) m = m * 2 + (row.isKeyActive(k) ? 1 : 0);
            Float yaw = row.getYaw();
            h = h * 1000003L + m;
            h = h * 1000003L + (yaw == null ? 77 : Float.floatToIntBits(yaw));
        }
        return h;
    }

    static Result engineIdentity(final Problem p, long budget) throws Exception {
        Result r = new Result();
        RouteSearchConfig c = baseConfig(p);
        if (c.nearMisses <= 0) c.nearMisses = 200;
        c.nearMissRadius = Double.parseDouble(System.getProperty("pkc.suite.missRadius", "0.5"));
        RouteSearch s = p.search(p.start, p.startRow, c);
        int stopDepth = Integer.getInteger("pkc.suite.legDepth", 24);
        boolean perLayer = Boolean.getBoolean("pkc.suite.layerTrail");
        com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        long cpu0 = os.getProcessCpuTime();
        long own0 = java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();
        long gc0 = 0L;
        for (java.lang.management.GarbageCollectorMXBean g : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) gc0 += g.getCollectionTime();
        com.sun.management.ThreadMXBean tm = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long bytes0 = tm.getThreadAllocatedBytes(Thread.currentThread().getId());
        long t0 = System.nanoTime();
        long end = t0 + budget;
        int seen = -1;
        long all = 7L;
        RouteSearch.Status st = RouteSearch.Status.RUNNING;
        while (st == RouteSearch.Status.RUNNING && System.nanoTime() < end) {
            st = s.step(1L);
            if (s.depth() != seen) {
                seen = s.depth();
                long h = 17L;
                List<RouteProbe> probes = s.layerProbes();
                for (RouteProbe q : probes) {
                    h = h * 1000003L + Double.doubleToLongBits(q.position.x);
                    h = h * 1000003L + Double.doubleToLongBits(q.position.y);
                    h = h * 1000003L + Double.doubleToLongBits(q.position.z);
                    h = h * 1000003L + Double.doubleToLongBits(q.velocity.x);
                    h = h * 1000003L + Double.doubleToLongBits(q.velocity.y);
                    h = h * 1000003L + Double.doubleToLongBits(q.velocity.z);
                    h = h * 1000003L + Float.floatToIntBits(q.yaw);
                    h = h * 1000003L + (q.onGround ? 1 : 0) + (q.sprinting ? 2 : 0) + (q.sneaking ? 4 : 0) + (q.wallCollision ? 8 : 0) + q.medium.ordinal() * 16;
                }
                all = all * 1000003L + h + probes.size();
                if (perLayer) System.out.println("IDLAYER " + seen + " size " + probes.size() + " hash " + Long.toHexString(h) + " score " + s.layerBestScore());
                if (seen >= stopDepth) break;
            }
        }
        double wall = (System.nanoTime() - t0) / 1e9;
        double cpu = (os.getProcessCpuTime() - cpu0) / 1e9;
        double own = (java.lang.management.ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - own0) / 1e9;
        long gc1 = 0L;
        for (java.lang.management.GarbageCollectorMXBean g : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) gc1 += g.getCollectionTime();
        s.cancel();
        s.run(1_000_000L);
        long mh = 5L;
        List<RouteSearch.NearMiss> misses = new ArrayList<RouteSearch.NearMiss>(s.nearMisses());
        for (RouteSearch.NearMiss m : misses) {
            mh = mh * 1000003L + m.ticks;
            mh = mh * 1000003L + Double.doubleToLongBits(m.distance);
            mh = digestRows(mh, m.rows);
        }
        long rh = 0L;
        if (st == RouteSearch.Status.FOUND) {
            r.rows = s.rows();
            r.found = true;
            r.ticks = r.rows.size();
            r.valid = p.replays(r.rows);
            rh = digestRows(3L, r.rows);
        }
        r.total = wall;
        r.first = wall;
        r.best = wall;
        r.note = String.format(Locale.ROOT, "ID status %s depth %d layers %s misses %d/%s rows %s expanded %d sims %d perNode %.1f cpu %.2f wall %.2f profile %s",
                st, s.depth(), Long.toHexString(all), misses.size(), Long.toHexString(mh), Long.toHexString(rh), s.expanded(), s.simTicks(),
                s.simTicks() / (double) Math.max(1L, s.expanded()), cpu, wall, s.profile());
        r.note += String.format(Locale.ROOT, " ownCpu %.2f gcMs %d allocMB %d", own, gc1 - gc0,
                (tm.getThreadAllocatedBytes(Thread.currentThread().getId()) - bytes0) >> 20);
        if (RouteSearch.TWIN_CHECKS.get() > 0) r.note += " twinChecks " + RouteSearch.TWIN_CHECKS.get() + " twinMismatches " + RouteSearch.TWIN_MISMATCHES.get();
        return r;
    }

    static final class Leg {
        List<InputRow> rows;
        String note = "";
        double seconds;
    }

    static Leg leg(final Problem p, Checkpoint from, int offset, de.legoshi.parkourcalc.core.routesearch.RouteGoal goal,
                   DistanceField field, long end) throws Exception {
        Leg out = new Leg();
        long t0 = System.nanoTime();
        RouteSearchConfig c = baseConfig(p);
        c.field = field;
        if (c.nearMisses <= 0) c.nearMisses = 200;
        c.nearMissRadius = Double.parseDouble(System.getProperty("pkc.suite.missRadius", "0.5"));
        boolean traced = offset == 0 && Boolean.getBoolean("pkc.suite.ref");
        if (traced) c.reference = loadRows(System.getProperty("pkc.suite.rows"));
        RouteSearch s = new RouteSearch(p.sim, from, p.startRow + offset, new InputRow(), goal, c, p.patches);
        if (p.threads > 1) s.setWorkers(p.workers());
        FastWorld[] worlds = null;
        if (p.timeline != null) {
            worlds = new FastWorld[p.timeline.length];
            for (int i = 0; i < worlds.length; i++) worlds[i] = p.timeline[Math.min(p.timeline.length - 1, i + offset)];
        }
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                worlds != null ? worlds[0] : p.world, from, goal, field, new InputRow()).timeline(worlds);
        de.legoshi.parkourcalc.core.routesearch.RouteLander lander = new de.legoshi.parkourcalc.core.routesearch.RouteLander(w,
                Integer.getInteger("pkc.suite.landers", 2));
        String how = "";
        int stopDepth = Integer.getInteger("pkc.suite.legDepth", 0);
        if (stopDepth > 0) {
            int seen = -1;
            boolean layerTrail = Boolean.getBoolean("pkc.suite.layerTrail");
            while (s.depth() < stopDepth && s.run(layerTrail ? 2_000_000L : 50_000_000L) == RouteSearch.Status.RUNNING) {
                if (layerTrail && s.depth() != seen) {
                    seen = s.depth();
                    RouteProbe lb = s.layerBest();
                    if (lb != null) System.out.println(String.format(Locale.ROOT, "LAYER %d best %.4f %.4f %.4f g%s med %s score %.4f", seen, lb.position.x, lb.position.y, lb.position.z, lb.onGround, lb.medium, s.layerBestScore()));
                }
            }
            StringBuilder sb = new StringBuilder("LEGMISSES depth " + s.depth() + ":");
            List<RouteSearch.NearMiss> all = new ArrayList<RouteSearch.NearMiss>(s.nearMisses());
            java.util.Collections.sort(all, (x, y) -> x.ticks != y.ticks ? Integer.compare(x.ticks, y.ticks) : Double.compare(x.distance, y.distance));
            for (RouteSearch.NearMiss m : all) sb.append(String.format(Locale.ROOT, " %dt/%.6f", m.ticks, m.distance));
            RouteProbe best = s.layerBest();
            sb.append(String.format(Locale.ROOT, " best %.6f %.6f %.6f score %.6f", best.position.x, best.position.y, best.position.z, s.layerBestScore()));
            System.out.println(sb);
            end = 0L;
        }
        while (System.nanoTime() < end && out.rows == null) {
            RouteSearch.Status st = s.run(Math.min(200_000_000L, Math.max(1L, end - System.nanoTime())));
            lander.offer(s.nearMisses());
            if (st == RouteSearch.Status.FOUND) {
                out.rows = s.rows();
                how = "beam at depth " + s.depth();
                break;
            }
            List<InputRow> landed = lander.best();
            if (landed != null) {
                out.rows = landed;
                how = lander.note();
                break;
            }
            if (st != RouteSearch.Status.RUNNING) break;
        }
        s.cancel();
        s.run(1_000_000L);
        if (traced) {
            for (RouteSearch.ReferenceSample q : s.referenceSamples()) {
                System.out.println(String.format(Locale.ROOT, "ref depth=%d pos=%.3f %.3f %.3f %s %s score=%.2f cutoff=%.2f rank=%d/%d kept=%d nearest=%.3f", q.depth,
                        q.reference.position.x, q.reference.position.y, q.reference.position.z, q.reference.onGround ? "g" : "a",
                        q.reference.medium, q.score, q.greedyCutoff, q.rank, q.candidates, q.kept, q.nearestKept));
            }
        }
        out.seconds = (System.nanoTime() - t0) / 1e9;
        out.note = String.format(Locale.ROOT, "%s %.1fs %s depth %d tries %d misses %d sims %.1fM",
                out.rows == null ? "none" : out.rows.size() + "t", out.seconds, how, s.depth(), lander.tries(),
                s.nearMisses().size(), s.simTicks() / 1e6);
        if (Boolean.getBoolean("pkc.suite.trail")) out.note += " trail " + lander.trail();
        lander.close();
        return out;
    }

    static Result anchorLand(final Problem p, long budget) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        long end = t0 + budget;
        FastSimulator at = p.newSim();
        at.restoreCheckpoint(p.start);
        List<int[]> columns = new ArrayList<int[]>();
        String given = System.getProperty("pkc.suite.anchor", "");
        List<double[]> grounds = new ArrayList<double[]>();
        if (given.isEmpty()) {
            columns = p.field.climbColumns(RouteProbe.read(at));
            for (int i = 0; i < columns.size(); i++) grounds.add(null);
        } else {
            for (String one : given.split(";")) {
                String[] a = one.split(",");
                if (a[0].equals("t")) {
                    double[] t = new double[8];
                    for (int k = 0; k < 6; k++) t[k] = Double.parseDouble(a[k + 1]);
                    grounds.add(t);
                    columns.add(new int[4]);
                    continue;
                }
                if (a[0].equals("w")) {
                    grounds.add(new double[]{Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]),
                            Double.parseDouble(a[4]), Double.parseDouble(a[5]), Double.parseDouble(a[6]), 0.0});
                    columns.add(new int[4]);
                    continue;
                }
                if (a[0].equals("g")) {
                    grounds.add(new double[]{Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]),
                            Double.parseDouble(a[4]), Double.parseDouble(a[5])});
                    columns.add(new int[4]);
                    continue;
                }
                grounds.add(null);
                columns.add(new int[]{Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3])});
            }
        }
        if (Boolean.getBoolean("pkc.suite.chain")) {
            StringBuilder sb = new StringBuilder("CHAIN");
            for (int[] c : p.field.chain(RouteProbe.read(at))) {
                sb.append(String.format(Locale.ROOT, " (%d %d %d s%d %s%s)", c[0], c[1], c[2], c[3], BlockGrid.Kind.values()[c[4]], c[5] == 1 ? " sup" : ""));
            }
            System.out.println(sb);
        }
        List<InputRow> rows = new ArrayList<InputRow>();
        Checkpoint from = p.start;
        StringBuilder note = new StringBuilder();
        for (int i = 0; i <= columns.size(); i++) {
            de.legoshi.parkourcalc.core.routesearch.RouteGoal goal = p.goal;
            DistanceField field = p.field;
            if (i < columns.size() && grounds.get(i) != null && grounds.get(i).length >= 7) {
                final double[] g = grounds.get(i);
                final de.legoshi.parkourcalc.core.sim.AABB box = new de.legoshi.parkourcalc.core.sim.AABB(
                        new Vec3dCore(g[0], g[4], g[2]), new Vec3dCore(g[1], g[5], g[3]));
                goal = new de.legoshi.parkourcalc.core.routesearch.RouteGoal() {
                    @Override
                    public boolean reached(RouteProbe probe) {
                        Vec3dCore q = probe.position;
                        return probe.onGround == needsGround() && q.x >= g[0] && q.x <= g[1] && q.z >= g[2] && q.z <= g[3] && q.y >= g[4] && q.y <= g[5];
                    }

                    @Override
                    public boolean needsGround() {
                        return g.length == 8;
                    }

                    @Override
                    public de.legoshi.parkourcalc.core.sim.AABB region() {
                        return box;
                    }
                };
                field = DistanceField.build(p.grid, at.getCurrentPosition(), goal.region(), 16, 24, p.costs);
                note.append("box ");
            } else if (i < columns.size() && grounds.get(i) != null) {
                double[] g = grounds.get(i);
                List<Constraint> cs = new ArrayList<Constraint>();
                cs.add(Constraint.range(Constraint.Field.X, g[0], g[1], true, true));
                cs.add(Constraint.range(Constraint.Field.Z, g[2], g[3], true, true));
                cs.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, g[4]));
                goal = new ConstraintGoal(cs, g[4]);
                field = DistanceField.build(p.grid, at.getCurrentPosition(), goal.region(), 16, 24, p.costs);
                note.append("ground ");
            } else if (i < columns.size()) {
                int[] c = columns.get(i);
                goal = new de.legoshi.parkourcalc.core.routesearch.ColumnGoal(c[0], c[1], c[2], c[3]);
                field = DistanceField.build(p.grid, at.getCurrentPosition(), goal.region(), 16, 24, p.costs);
                note.append(String.format(Locale.ROOT, "column %d %d %d..%d ", c[0], c[1], c[2], c[3]));
            }
            long share = i < columns.size() ? System.nanoTime() + (end - System.nanoTime()) / 2 : end;
            Leg leg = leg(p, from, rows.size(), goal, field, share);
            note.append("leg").append(i + 1).append(' ').append(leg.note).append(' ');
            if (leg.rows == null) {
                r.note = note.toString();
                r.total = (System.nanoTime() - t0) / 1e9;
                return r;
            }
            for (int k = 0; k < leg.rows.size(); k++) {
                if (p.patches != null) at.setBlockPatches(p.patches.at(p.startRow + rows.size() + k));
                at.applyInput(leg.rows.get(k));
                at.tick();
            }
            rows.addAll(leg.rows);
            from = at.saveCheckpoint();
            Vec3dCore q = at.getCurrentPosition();
            note.append(String.format(Locale.ROOT, "at %.4f %.4f %.4f ", q.x, q.y, q.z));
        }
        r.note = note.toString();
        r.total = (System.nanoTime() - t0) / 1e9;
        r.found = true;
        r.first = r.total;
        r.best = r.total;
        r.ticks = rows.size();
        r.rows = rows;
        r.valid = p.replays(rows);
        lastRows = rows;
        return r;
    }

    static Result staged(final Problem p, long budget) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        if (System.getProperty("pkc.suite.cells") != null) {
            String[] w = System.getProperty("pkc.suite.cells").split(",");
            int[] v = new int[6];
            for (int k = 0; k < 6; k++) v[k] = Integer.parseInt(w[k]);
            for (int y = v[2]; y <= v[3]; y++) for (int x = v[0]; x <= v[1]; x++) for (int z = v[4]; z <= v[5]; z++) {
                StringBuilder sb = new StringBuilder("CELL " + x + " " + y + " " + z + " " + p.grid.kind(x, y, z));
                for (int b = 0; b < 5; b++) sb.append(String.format(Locale.ROOT, " %.1f", p.field.cellDistance(x, y, z, b)));
                for (de.legoshi.parkourcalc.core.sim.AABB b : p.grid.boxes(x, y, z)) sb.append(String.format(Locale.ROOT, " [%.3f %.3f %.3f %.3f %.3f %.3f]", b.min.x - x, b.min.y - y, b.min.z - z, b.max.x - x, b.max.y - y, b.max.z - z));
                System.out.println(sb);
            }
        }
        if (Boolean.getBoolean("pkc.suite.chain")) {
            FastSimulator at = p.newSim();
            at.restoreCheckpoint(p.start);
            StringBuilder sb = new StringBuilder("CHAIN");
            for (int[] c : p.field.chain(RouteProbe.read(at))) {
                sb.append(String.format(Locale.ROOT, " (%d %d %d s%d %s%s)", c[0], c[1], c[2], c[3], BlockGrid.Kind.values()[c[4]], c[5] == 1 ? " sup" : ""));
            }
            System.out.println(sb);
        }
        de.legoshi.parkourcalc.core.routesearch.StagedRoute.Setup setup = new de.legoshi.parkourcalc.core.routesearch.StagedRoute.Setup() {
            @Override
            public RouteSearchConfig config(DistanceField field) {
                RouteSearchConfig c = baseConfig(p);
                c.field = field;
                c.nearMisses = 200;
                c.nearMissRadius = 0.5;
                return c;
            }

            @Override
            public List<Simulator> workers() {
                return p.workers();
            }

            @Override
            public DistanceField field(Vec3dCore from, de.legoshi.parkourcalc.core.sim.AABB region) {
                return DistanceField.build(p.grid, from, region, 16, 24, p.costs);
            }
        };
        de.legoshi.parkourcalc.core.routesearch.StagedRoute route = new de.legoshi.parkourcalc.core.routesearch.StagedRoute(
                p.newSim(), p.timeline != null ? p.timeline[0] : p.world, p.timeline, p.start, p.startRow, new InputRow(), p.goal,
                p.field, p.patches, setup, Integer.getInteger("pkc.suite.landers", 2));
        boolean cpuBudget = Boolean.getBoolean("pkc.suite.cpuBudget");
        Thread guard = null;
        if (cpuBudget) {
            final long cpuEnd = cpuNanos() + budget * Math.max(1, p.threads);
            guard = new Thread(() -> {
                try {
                    while (cpuNanos() < cpuEnd) Thread.sleep(50L);
                    route.cancel();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            guard.setDaemon(true);
            guard.start();
        }
        List<InputRow> rows = route.run(cpuBudget ? budget * 8 : budget);
        if (guard != null) guard.interrupt();
        r.total = (System.nanoTime() - t0) / 1e9;
        r.note = route.stages() + " columns, " + route.note();
        if (Boolean.getBoolean("pkc.suite.trail")) r.note += " trail " + route.trail();
        if (rows == null) return r;
        r.found = true;
        r.first = r.total;
        r.best = r.total;
        r.ticks = rows.size();
        r.rows = rows;
        r.valid = p.replays(rows);
        lastRows = rows;
        return r;
    }

    static Result beamRace(final Problem p, long budget) throws Exception {
        final Result r = new Result();
        final long t0 = System.nanoTime();
        final long end = t0 + budget;
        final String[] configs = System.getProperty("pkc.suite.race", "beamWidth=1000|beamWidth=3000").split("\\|", -1);
        final long settle = (long) (Double.parseDouble(System.getProperty("pkc.suite.afterFound", "0")) * 1e9);
        int n = Math.max(1, p.threads / configs.length);
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        final de.legoshi.parkourcalc.core.routesearch.RouteLander lander = new de.legoshi.parkourcalc.core.routesearch.RouteLander(w,
                Integer.getInteger("pkc.suite.landers", 2));
        final java.util.concurrent.atomic.AtomicLong stopAt = new java.util.concurrent.atomic.AtomicLong(end);
        final Object lock = new Object();
        final List<InputRow>[] best = new List[1];
        final String[] how = {""};
        final String[] firstHow = {""};
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(configs.length);
        List<java.util.concurrent.Future<String>> fs = new ArrayList<java.util.concurrent.Future<String>>();
        for (int k = 0; k < configs.length; k++) {
            RouteSearchConfig c = baseConfig(p);
            RouteOfflineProbe.applyCfg(c, configs[k]);
            if (c.nearMisses <= 0) c.nearMisses = 200;
            c.nearMissRadius = Double.parseDouble(System.getProperty("pkc.suite.missRadius", "0.5"));
            final RouteSearch s = p.searchOwn(p.start, p.startRow, c, n);
            final String name = configs[k];
            fs.add(pool.submit(() -> {
                RouteSearch.Status st = RouteSearch.Status.RUNNING;
                while (System.nanoTime() < stopAt.get() && st == RouteSearch.Status.RUNNING) {
                    st = s.run(Math.min(200_000_000L, Math.max(1L, stopAt.get() - System.nanoTime())));
                    lander.offer(s.nearMisses());
                    List<InputRow> got = st == RouteSearch.Status.FOUND ? s.rows() : lander.best();
                    String by = st == RouteSearch.Status.FOUND ? "beam " + name : lander.note();
                    if (got == null) continue;
                    synchronized (lock) {
                        if (best[0] == null || got.size() < best[0].size()) {
                            if (best[0] == null) {
                                r.first = (System.nanoTime() - t0) / 1e9;
                                firstHow[0] = got.size() + " by " + by;
                                stopAt.set(Math.min(end, System.nanoTime() + settle));
                            }
                            best[0] = got;
                            r.best = (System.nanoTime() - t0) / 1e9;
                            how[0] = by;
                        }
                    }
                }
                int depth = s.depth();
                s.cancel();
                s.run(1_000_000L);
                return name + " depth " + depth + (st == RouteSearch.Status.FOUND ? " found " + s.rows().size() : "");
            }));
        }
        pool.shutdown();
        StringBuilder note = new StringBuilder();
        for (java.util.concurrent.Future<String> f : fs) note.append(f.get()).append("; ");
        List<InputRow> late = lander.best();
        if (late != null && (best[0] == null || late.size() < best[0].size())) {
            best[0] = late;
            how[0] = lander.note();
        }
        r.note = "first " + firstHow[0] + " | best by " + how[0] + " | " + note + "tries " + lander.tries();
        lander.close();
        r.total = (System.nanoTime() - t0) / 1e9;
        if (best[0] == null) return r;
        r.found = true;
        r.ticks = best[0].size();
        r.rows = best[0];
        r.valid = p.replays(best[0]);
        lastRows = best[0];
        return r;
    }

    static Result calmRows(Problem p) throws java.io.IOException {
        Result res = new Result();
        List<InputRow> rows = loadRows(System.getProperty("pkc.suite.rows"));
        res.rows = rows;
        res.ticks = rows.size();
        res.found = true;
        res.valid = p.replays(rows);
        de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
        w.quickCap = Integer.getInteger("pkc.suite.quickCap", w.quickCap);
        w.quickNanos = Long.getLong("pkc.suite.quickMs", w.quickNanos / 1000000L) * 1000000L;
        long calmBegan = System.nanoTime();
        List<InputRow> calm = w.calm(rows, Boolean.getBoolean("pkc.suite.quick"));
        System.out.println("CALM " + (System.nanoTime() - calmBegan) / 1000000L + " ms cap " + w.quickCap);
        System.out.println("START " + ((FastSimulator.State) p.start).player.describe());
        String wd = System.getProperty("pkc.suite.worldDump");
        if (wd != null) {
            FastWorld[] tl = p.timeline != null ? p.timeline : new FastWorld[] {p.world};
            for (int i : new int[] {0, 30}) {
                Files.write(Paths.get(wd + ".world" + i), tl[Math.min(i, tl.length - 1)].dump(4785, 65, 8440, 4815, 90, 8470), StandardCharsets.UTF_8);
            }
        }
        if (calm != null && p.replays(calm) && System.getProperty("pkc.suite.calmOut") != null) saveRows(System.getProperty("pkc.suite.calmOut"), calm);
        StringBuilder sb = new StringBuilder("calm=" + w.calmNote + (calm == null ? "" : " sum=" + summed(calm)) + " sum0=" + summed(rows) + " movable:");
        for (int i = 0; i < rows.size(); i++) {
            int ok = 0;
            for (float d : new float[] {-1f, 1f}) {
                List<InputRow> t = new ArrayList<InputRow>();
                for (InputRow r : rows) t.add(r.copy());
                t.get(i).setYaw(t.get(i).getYaw() + d);
                if (i + 1 < t.size()) t.get(i + 1).setYaw(t.get(i + 1).getYaw() - d);
                if (p.replays(t)) ok++;
            }
            sb.append(' ').append(i).append(':').append(ok);
        }
        res.note = sb.toString();
        return res;
    }

    static Result pathRows(Problem p) throws java.io.IOException {
        Result res = new Result();
        List<InputRow> rows = loadRows(System.getProperty("pkc.suite.rows"));
        res.rows = rows;
        res.ticks = rows.size();
        res.found = true;
        res.valid = p.replays(rows);
        FastSimulator sim = p.newSim();
        sim.restoreCheckpoint(p.start);
        for (int i = 0; i < rows.size(); i++) {
            InputRow r = rows.get(i);
            if (p.patches != null) sim.setBlockPatches(p.patches.at(p.startRow + i));
            sim.applyInput(r);
            FastPlayer before = sim.player().copy();
            sim.tick();
            FastPlayer a = sim.player();
            int f = (r.isKeyActive(InputRow.Key.W) ? 1 : 0) - (r.isKeyActive(InputRow.Key.S) ? 1 : 0);
            int st = (r.isKeyActive(InputRow.Key.A) ? 1 : 0) - (r.isKeyActive(InputRow.Key.D) ? 1 : 0);
            double input = f == 0 && st == 0 ? Double.NaN : wrapDeg(before.yaw - Math.toDegrees(Math.atan2(st, f)));
            double vx = a.posX - before.posX;
            double vz = a.posZ - before.posZ;
            double heading = Math.hypot(vx, vz) < 1e-6 ? Double.NaN : wrapDeg(Math.toDegrees(Math.atan2(-vx, vz)));
            StringBuilder k = new StringBuilder();
            for (InputRow.Key key : InputRow.Key.ALL) if (r.isKeyActive(key)) k.append(key == InputRow.Key.SPRINT ? 'R' : key == InputRow.Key.SNEAK ? 'N' : key.name().charAt(0));
            System.out.println(String.format(java.util.Locale.ROOT,
                    "PATH %2d %-6s facing=%8.2f wrapped=%7.2f input=%7.2f move=%7.2f speed=%.4f pos=(%.4f %.4f %.4f) g=%b ch=%b med=%d sp=%b",
                    i, k, before.yaw, wrapDeg(before.yaw), input, heading, Math.hypot(vx, vz), a.posX, a.posY, a.posZ, a.onGround,
                    a.collidedHorizontally, a.medium, a.sprinting));
        }
        return res;
    }

    static double wrapDeg(double v) {
        v %= 360.0;
        if (v >= 180.0) v -= 360.0;
        if (v < -180.0) v += 360.0;
        return v;
    }

    static double summed(List<InputRow> rows) {
        double s = 0.0;
        for (InputRow r : rows) s += Math.abs(r.getYaw() == null ? 0.0 : r.getYaw());
        return s;
    }

    static Result firstFind(final Problem p, long budget, boolean archive, long shortenCap) {
        Result r = new Result();
        long t0 = System.nanoTime();
        long end = t0 + budget;
        RouteSearchConfig c = baseConfig(p);
        if (Boolean.getBoolean("pkc.suite.ref")) {
            try {
                c.reference = "human".equals(System.getProperty("pkc.suite.rows")) ? p.reference : loadRows(System.getProperty("pkc.suite.rows"));
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        }
        RouteSearch s = p.search(p.start, p.startRow, c);
        RouteSearch.Status st = run(s, end);
        for (RouteSearch.ReferenceSample q : s.referenceSamples()) {
            System.out.println(String.format(Locale.ROOT, "ref depth=%d pos=%.3f %.3f %.3f %s %s score=%.2f cutoff=%.2f rank=%d/%d kept=%d nearest=%.3f", q.depth,
                    q.reference.position.x, q.reference.position.y, q.reference.position.z, q.reference.onGround ? "g" : "a",
                    q.reference.medium, q.score, q.greedyCutoff, q.rank, q.candidates, q.kept, q.nearestKept));
        }
        if (c.nearMisses > 0) {
            StringBuilder sb = new StringBuilder("misses:");
            for (RouteSearch.NearMiss m : s.nearMisses()) {
                sb.append(String.format(Locale.ROOT, " %dt/%.4f", m.ticks, m.distance));
                if (Boolean.getBoolean("pkc.suite.repair") && m.rows != null) {
                    de.legoshi.parkourcalc.core.routesearch.WaveRoute w = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(
                            p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
                    long t1 = System.nanoTime();
                    List<InputRow> fixed = null;
                    try {
                        fixed = w.repair(m.rows, (long) (Double.parseDouble(System.getProperty("pkc.suite.repairSec", "4")) * 1e9));
                    } catch (Throwable e) {
                        sb.append("(err ").append(e).append(')');
                    }
                    sb.append(String.format(Locale.ROOT, "->%s%s(%.1fs)", fixed == null ? "none" : String.valueOf(fixed.size()),
                            fixed != null && p.replays(fixed) ? "ok" : "", (System.nanoTime() - t1) / 1e9));
                }
                String dir = System.getProperty("pkc.suite.missOut");
                if (dir != null) {
                    try {
                        saveRows(dir + "/m" + m.ticks + ".json", m.rows);
                    } catch (java.io.IOException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
            r.note = sb + " ";
        }
        if (st == RouteSearch.Status.EXHAUSTED && archive) {
            RouteSearchConfig a = baseConfig(p);
            a.archive = true;
            a.archiveMaxEntries = 4_000_000;
            s = p.search(p.start, p.startRow, a);
            st = run(s, end);
            r.note = "archive ";
        }
        if (st != RouteSearch.Status.FOUND) {
            r.total = (System.nanoTime() - t0) / 1e9;
            r.note += st.name();
            return r;
        }
        List<InputRow> rows = s.rows();
        r.found = true;
        r.first = (System.nanoTime() - t0) / 1e9;
        r.best = r.first;
        int firstTicks = rows.size();
        long left = end - System.nanoTime();
        if (shortenCap > 0 && left > 0) {
            RouteShortener sh = shortener(p);
            long s0 = System.nanoTime();
            rows = sh.shorten(rows, Math.min(left, shortenCap));
            if (sh.improvements() > 0) r.best = (s0 - t0 + sh.lastImprovedNanos()) / 1e9;
            r.note += "from " + firstTicks;
        }
        r.ticks = rows.size();
        r.rows = rows;
        r.valid = p.replays(rows);
        r.total = (System.nanoTime() - t0) / 1e9;
        lastRows = rows;
        return r;
    }

    static Result withWindows(final Problem p, long budget, long shortenCap) {
        long t0 = System.nanoTime();
        Result r = firstFind(p, Math.max(1L, budget / 2), true, shortenCap);
        if (!r.found) return r;
        List<InputRow> rows = lastRows;
        long left = t0 + budget - System.nanoTime();
        if (left > 0) {
            final boolean useField = Boolean.parseBoolean(System.getProperty("pkc.suite.windowField", "false"));
            RouteWindows w = new RouteWindows(new RouteWindows.Env() {
                @Override
                public Simulator newSim() {
                    return p.newSim();
                }

                @Override
                public DistanceField field(AABB region, Vec3dCore from) {
                    return useField ? DistanceField.build(p.grid, from, region, 16, 24, new DistanceField.Costs()) : null;
                }
            }, p.sim, p.start, p.startRow, new InputRow(), p.goal, p.patches, () -> baseConfig(p), p.threads);
            String l = System.getProperty("pkc.suite.windowLengths", "");
            if (!l.isEmpty()) {
                String[] k = l.split(":");
                int[] v = new int[k.length];
                for (int i = 0; i < k.length; i++) v[i] = Integer.parseInt(k[i]);
                w.lengths(v);
            }
            w.beam(Integer.getInteger("pkc.suite.windowBeam", 600));
            w.stride(Integer.getInteger("pkc.suite.windowStride", 2));
            w.slack(Integer.getInteger("pkc.suite.windowSlack", 1));
            String tol = System.getProperty("pkc.suite.windowTol", "");
            if (!tol.isEmpty()) {
                String[] k = tol.split(":");
                w.tolerance(Double.parseDouble(k[0]), Double.parseDouble(k[1]), Double.parseDouble(k[2]));
            }
            long w0 = System.nanoTime();
            int before = rows.size();
            rows = w.improve(rows, left);
            if (w.improvements() > 0) r.best = (w0 - t0 + w.lastImprovedNanos()) / 1e9;
            r.note += " win " + before + "->" + rows.size() + " (" + w.reached() + "/" + w.searches() + ")";
            if (Boolean.getBoolean("pkc.suite.history")) for (String h : w.history()) System.out.println("  " + h);
        }
        r.ticks = rows.size();
        r.rows = rows;
        r.valid = p.replays(rows);
        r.total = (System.nanoTime() - t0) / 1e9;
        return r;
    }

    static List<InputRow> lastRows;

    static Result portfolio(final Problem p, long budget) throws Exception {
        Result r = new Result();
        long t0 = System.nanoTime();
        long end = t0 + budget;
        String[] configs = System.getProperty("pkc.suite.portfolio", "").split("\\|", -1);
        long slice = (long) (Double.parseDouble(System.getProperty("pkc.suite.slice", "20")) * 1e9);
        long afterFound = (long) (Double.parseDouble(System.getProperty("pkc.suite.afterFound", "0")) * 1e9);
        long stall = (long) (Double.parseDouble(System.getProperty("pkc.suite.stall", "0")) * 1e9);
        List<InputRow> best = null;
        String bestCfg = null;
        StringBuilder note = new StringBuilder();
        TickMap map = null;
        boolean winnerMap = false;
        for (String cfg : configs) {
            if (System.nanoTime() >= end) break;
            RouteSearchConfig c = baseConfig(p);
            final boolean useMap = cfg.contains("tickmap");
            cfg = cfg.replace("tickmap", "").replaceAll(";;+", ";").replaceAll("^;|;$", "");
            RouteOfflineProbe.applyCfg(c, cfg);
            if (useMap) {
                long m0 = System.nanoTime();
                if (map == null) map = tickMap(p);
                c.cost = map;
                note.append(String.format(Locale.ROOT, "map%.0fs ", (System.nanoTime() - m0) / 1e9));
                if (c.cost == null) continue;
            }
            if (best != null) c.maxTicks = best.size() - 1;
            RouteSearch s = p.search(p.start, p.startRow, c);
            long mySlice = best != null && afterFound > 0 ? afterFound : slice;
            RouteSearch.Status st = run(s, Math.min(end, System.nanoTime() + mySlice));
            note.append(st == RouteSearch.Status.FOUND ? String.format(Locale.ROOT, "%d@%.1f", s.rows().size(), (System.nanoTime() - t0) / 1e9) : "-").append(' ');
            if (st == RouteSearch.Status.FOUND && (best == null || s.rows().size() < best.size())) {
                best = s.rows();
                bestCfg = cfg;
                winnerMap = useMap;
                if (Double.isNaN(r.first)) r.first = (System.nanoTime() - t0) / 1e9;
                r.best = (System.nanoTime() - t0) / 1e9;
            }
        }
        r.note = note.toString();
        if (best == null) {
            r.total = (System.nanoTime() - t0) / 1e9;
            return r;
        }
        r.found = true;
        long left = end - System.nanoTime();
        long cap = (long) (Double.parseDouble(System.getProperty("pkc.suite.shorten", "30")) * 1e9);
        if (left > 0 && cap > 0) {
            final String winner = bestCfg;
            final TickMap wmap = winnerMap ? map : null;
            final Supplier<RouteSearchConfig> base = () -> {
                RouteSearchConfig c = baseConfig(p);
                RouteOfflineProbe.applyCfg(c, winner);
                c.cost = wmap;
                c.spreadCell = 0.25;
                return c;
            };
            RouteShortener sh = new RouteShortener(p.sim, p.start, p.startRow, p.patches, base, p::search).variant(c -> {
            }).stall(stall);
            long s0 = System.nanoTime();
            int before = best.size();
            best = sh.shorten(best, Math.min(left, cap));
            if (sh.improvements() > 0) r.best = (s0 - t0 + sh.lastImprovedNanos()) / 1e9;
            r.note += String.format(Locale.ROOT, "sh@%.1f %d->%d %s", (s0 - t0) / 1e9, before, best.size(), sh.history());
        }
        double ws = Double.parseDouble(System.getProperty("pkc.suite.wave", "0"));
        if (ws > 0 && best != null) {
            long w0 = System.nanoTime();
            List<InputRow> waved = new de.legoshi.parkourcalc.core.routesearch.WaveRoute(p.timeline != null ? p.timeline[0] : p.world, p.start, p.goal, p.field, new InputRow())
                    .timeline(p.timeline)
                    .guided(best, p.threads, (long) (ws * 1e9));
            r.note += String.format(Locale.ROOT, " wave %d->%s %.1fs", best.size(), waved == null ? "-" : String.valueOf(waved.size()), (System.nanoTime() - w0) / 1e9);
            if (waved != null && waved.size() < best.size() && p.replays(waved)) best = waved;
        }
        best = compressStep(p, r, best, t0);
        r.ticks = best.size();
        r.rows = best;
        r.valid = p.replays(best);
        r.total = (System.nanoTime() - t0) / 1e9;
        return r;
    }

    static Result parallelPortfolio(final Problem p, long budget) throws Exception {
        Result r = new Result();
        final long t0 = System.nanoTime();
        long end = t0 + budget;
        String[] configs = System.getProperty("pkc.suite.portfolio", "").split("\\|", -1);
        long slice = (long) (Double.parseDouble(System.getProperty("pkc.suite.slice", "15")) * 1e9);
        final long sliceEnd = Math.min(end, t0 + slice);
        int n = Math.max(1, p.threads / configs.length);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(configs.length);
        final List<RouteSearch> searches = new ArrayList<RouteSearch>();
        final double[] foundAt = new double[configs.length];
        List<java.util.concurrent.Future<RouteSearch.Status>> fs = new ArrayList<java.util.concurrent.Future<RouteSearch.Status>>();
        for (int k = 0; k < configs.length; k++) {
            RouteSearchConfig c = baseConfig(p);
            RouteOfflineProbe.applyCfg(c, configs[k]);
            final RouteSearch s = p.searchOwn(p.start, p.startRow, c, n);
            searches.add(s);
            final int kk = k;
            fs.add(pool.submit(() -> {
                RouteSearch.Status st = run(s, sliceEnd);
                foundAt[kk] = (System.nanoTime() - t0) / 1e9;
                return st;
            }));
        }
        pool.shutdown();
        List<InputRow> best = null;
        String bestCfg = null;
        StringBuilder note = new StringBuilder();
        for (int k = 0; k < configs.length; k++) {
            RouteSearch.Status st = fs.get(k).get();
            RouteSearch s = searches.get(k);
            note.append(st == RouteSearch.Status.FOUND ? String.valueOf(s.rows().size()) : "-").append(' ');
            if (st == RouteSearch.Status.FOUND) {
                if (Double.isNaN(r.first) || foundAt[k] < r.first) r.first = foundAt[k];
                if (best == null || s.rows().size() < best.size()) {
                    best = s.rows();
                    bestCfg = configs[k];
                    r.best = foundAt[k];
                }
            }
        }
        r.note = note.toString();
        if (best == null) {
            r.total = (System.nanoTime() - t0) / 1e9;
            return r;
        }
        r.found = true;
        long left = end - System.nanoTime();
        long cap = (long) (Double.parseDouble(System.getProperty("pkc.suite.shorten", "30")) * 1e9);
        if (left > 0 && cap > 0) {
            final String winner = bestCfg;
            final Supplier<RouteSearchConfig> base = () -> {
                RouteSearchConfig c = baseConfig(p);
                RouteOfflineProbe.applyCfg(c, winner);
                c.spreadCell = 0.25;
                return c;
            };
            RouteShortener sh = new RouteShortener(p.sim, p.start, p.startRow, p.patches, base, p::search).variant(c -> {
            });
            long s0 = System.nanoTime();
            int before = best.size();
            best = sh.shorten(best, Math.min(left, cap));
            if (sh.improvements() > 0) r.best = (s0 - t0 + sh.lastImprovedNanos()) / 1e9;
            r.note += "sh " + before + "->" + best.size();
        }
        r.ticks = best.size();
        r.rows = best;
        r.valid = p.replays(best);
        r.total = (System.nanoTime() - t0) / 1e9;
        return r;
    }

    static TickMap tickMap(Problem p) {
        try {
            p.sim.restoreCheckpoint(p.start);
            FastPlayer start = ((FastSimulator) p.sim).player().copy();
            final ConstraintGoal goal = p.goal;
            AABB r = goal.region();
            TickMap.Config mc = new TickMap.Config();
            mc.maxNodes = Integer.getInteger("pkc.suite.mapNodes", 300000);
            TickMap map = new TickMap(p.world, fp -> goal.reached(new RouteProbe(new Vec3dCore(fp.posX, fp.posY, fp.posZ),
                    new Vec3dCore(fp.motionX, fp.motionY, fp.motionZ), fp.onGround, fp.sprinting, fp.sneaking,
                    fp.collidedHorizontally, null, fp.yaw)),
                    mc, new double[]{start.posX, start.posY, start.posZ},
                    new double[]{r.min.x, r.max.x, r.min.z, r.max.z, Double.isInfinite(r.min.y) ? start.posY : r.min.y});
            map.build(start);
            return map;
        } catch (Exception e) {
            System.out.println("  tickmap failed: " + e);
            return null;
        }
    }

    static RouteShortener shortener(final Problem p) {
        final Supplier<RouteSearchConfig> base = () -> {
            RouteSearchConfig c = baseConfig(p);
            c.spreadCell = 0.25;
            return c;
        };
        return new RouteShortener(p.sim, p.start, p.startRow, p.patches, base, p::search).variant(c -> {
        });
    }

    static RouteSearch.Status run(RouteSearch s, long end) {
        RouteSearch.Status st = s.run(Math.max(1L, end - System.nanoTime()));
        if (st == RouteSearch.Status.RUNNING) {
            s.cancel();
            s.run(1_000_000L);
            return RouteSearch.Status.RUNNING;
        }
        return st;
    }

    public static InputRow row(SaveFile.Row r) {
        InputRow out = new InputRow();
        if (r.keys != null) {
            for (String k : r.keys) out.setKeyActive(InputRow.Key.valueOf(k), true);
        }
        if (r.yaw != null) {
            out.setYaw(r.yaw);
            out.setYawLocked(r.yawLocked);
        }
        out.setSpeedAmplifier(r.speedAmplifier);
        out.setJumpBoostAmplifier(r.jumpBoostAmplifier);
        out.setSlownessAmplifier(r.slownessAmplifier);
        return out;
    }
}

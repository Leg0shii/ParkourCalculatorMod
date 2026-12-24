package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.TurnSmooth;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.ButtonRay;
import de.legoshi.parkourcalc.core.fastsim.PressedBlocks;
import de.legoshi.parkourcalc.core.fastsim.FastParityRun;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.Movement263;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.fastsim.RouteBenchSuite;
import de.legoshi.parkourcalc.core.fastsim.SimTrace;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.CalmerLength;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.StartResumeState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

public final class ControllerBench {

    private static final int RETRY_SPAN = 32;
    private static final int WARM_ROWS = 12;
    private static final long SAMPLE_MILLIS = 5L;

    private ControllerBench() {
    }

    public static void main(String[] args) throws Exception {
        if (System.getProperty("pkc.route.helper") == null) System.setProperty("pkc.route.helper", "false");
        if (!"wall".equals(System.getProperty("pkc.ctl.clock", "fair"))
                && !(ControllerBench.class.getClassLoader().getClass().getName().equals(RouteClock.Loader.class.getName()))) {
            ClassLoader fair = new RouteClock.Loader(ControllerBench.class.getClassLoader());
            Thread.currentThread().setContextClassLoader(fair);
            fair.loadClass(ControllerBench.class.getName()).getMethod("main", String[].class).invoke(null, (Object) args);
            return;
        }
        String tasPath = System.getProperty("pkc.probe.tas");
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(tasPath)), StandardCharsets.UTF_8));
        FastWorld base = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        MovementRules rules = MovementRules.forVersion(System.getProperty("pkc.ctl.rules", "1.8.9"));
        base.play(rules);
        if (rules.carriedPosition) rekind(base);
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        double seconds = Double.parseDouble(System.getProperty("pkc.suite.seconds", "60"));
        int threads = Integer.getInteger("pkc.probe.threads", 2);
        int presses = Integer.getInteger("pkc.ctl.presses", 2);
        boolean warmup = Boolean.getBoolean("pkc.ctl.warmup");
        String only = System.getProperty("pkc.suite.only", "");
        GameLoad.start();
        for (String line : Files.readAllLines(Paths.get(System.getProperty("pkc.suite.segments")), StandardCharsets.UTF_8)) {
            if (line.trim().isEmpty()) continue;
            String[] f = line.trim().split("\\s+");
            if (!only.isEmpty() && !only.equals(f[0])) continue;
            if (System.getProperty("pkc.ctl.survey") != null) {
                NearSurvey.run(() -> new Rig(tas, base, overrides, f, threads), f[0]);
                continue;
            }
            if (System.getProperty("pkc.ctl.rounds") != null) {
                HelperRounds.run(new Rig(tas, base, overrides, f, threads), f[0]);
                continue;
            }
            if (System.getProperty("pkc.ctl.stops") != null) {
                StopRounds.run(new Rig(tas, base, overrides, f, threads), f[0], threads);
                continue;
            }
            boolean same = Boolean.getBoolean("pkc.ctl.same");
            Rig rig = null;
            for (int i = 0; i < presses; i++) {
                if (rig == null || !same) {
                    rig = new Rig(tas, base, overrides, f, threads);
                    if (Boolean.getBoolean("pkc.ctl.changedFirst")) rig.change();
                } else {
                    rig.follow(Integer.getInteger("pkc.ctl.along", 0));
                    rig.undo();
                    rig.change();
                }
                String how = i == 0 ? "cold" : "warm";
                if (i == 0 && RouteHelper.ON) {
                    how = "own process";
                    rig.controller.windowShown(false);
                    while (!RouteHelper.isReady()) Thread.sleep(20L);
                    Thread.sleep(Long.getLong("pkc.ctl.helperWaitMs", 0L));
                } else if (i == 0 && warmup) {
                    how = "after warm-up";
                    long t = System.nanoTime();
                    rig.controller.windowShown(false);
                    Thread.sleep(200L);
                    while (alive("pkc-route-warmup")) Thread.sleep(20L);
                    System.out.println(String.format(Locale.ROOT, "WARMUP %.1f s", (System.nanoTime() - t) / 1e9));
                }
                if (same) rig.wait(Double.parseDouble(System.getProperty("pkc.ctl.wait", "0")));
                press(rig, f[0], how, seconds, threads);
                if (f.length > 8) joint(rig, f, seconds, threads);
            }
        }
        System.exit(0);
    }

    private static void joint(Rig rig, String[] f, double seconds, int threads) throws Exception {
        int first = rig.controller.insertedAt();
        rig.forget(first);
        System.out.println("  after press 1: " + rig.inputs.size() + " rows, route at row " + first);
        rig.goal = new String[]{f[0], f[1], f[2], f[8], f[9], f[10], f[11], f[12]};
        rig.end();
        if (System.getProperty("pkc.ctl.wait") != null) rig.wait(Double.parseDouble(System.getProperty("pkc.ctl.wait")));
        press(rig, f[0] + "-second", "warm", seconds, threads);
        first = Math.min(first, rig.controller.insertedAt());
        rig.forget(first);
        int last = rig.inputs.size() - 2;
        System.out.println("  after press 2: " + rig.inputs.size() + " rows, route at row " + rig.controller.insertedAt() + ", both " + (last - first + 1) + " ticks");
        StringBuilder empty = new StringBuilder();
        for (int i = first; i <= last; i++) {
            boolean any = false;
            for (InputRow.Key k : InputRow.Key.values()) any |= rig.inputs.get(i).isKeyActive(k);
            if (!any) empty.append(' ').append(i - first);
        }
        System.out.println("  ticks without keys:" + empty);
        System.out.println("  both " + turns(rig.inputs.getRows(), first, last - first + 1) + " | End row turns " + rig.inputs.get(last + 1).getYaw());
        if ("false".equals(System.getProperty("pkc.ctl.across"))) return;
        rig.across = new int[]{first, last};
        press(rig, f[0] + "-across", "warm", seconds, threads);
        rig.across = null;
        double[] middle = new double[5];
        for (int i = 0; i < 5; i++) middle[i] = Double.parseDouble(f[3 + i]);
        System.out.println("  after across: " + (rig.inputs.size() - 1 - first) + " ticks, stands in the middle goal at ticks" + rig.standsIn(first, rig.inputs.size() - 1 - first, middle));
    }

    private static final int TAIL = Integer.getInteger("pkc.ctl.tail", 0);
    private static final int SHORTEN = Integer.getInteger("pkc.ctl.shorten", 0);

    private static boolean alive(String name) {
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals(name)) return true;
        return false;
    }

    private static void press(Rig rig, String name, String how, double seconds, int threads) throws Exception {
        boolean untilFirst = "first".equals(System.getProperty("pkc.ctl.until"));
        int untilTicks = Integer.getInteger("pkc.ctl.untilTicks", 0);
        double realCap = Double.parseDouble(System.getProperty("pkc.ctl.realCap", "90"));
        long frame = Long.getLong("pkc.ctl.frameMs", 16L);
        RouteSearchController c = rig.controller;
        System.gc();
        SimTrace.clear();
        long real0 = System.currentTimeMillis();
        Meter meter = new Meter();
        meter.start();
        long t0 = System.nanoTime();
        if (rig.across != null) {
            c.shorten(rig.across[0], rig.across[1]);
        } else if (SHORTEN > 0) {
            int from = rig.before.size() - SHORTEN - 1;
            if (Boolean.getBoolean("pkc.ctl.anew")) c.recalculate(from, rig.before.size() - 2);
            else if (c.pressesIn(from, rig.before.size() - 2)) c.improvePress(from, rig.before.size() - 2);
            else c.shortenSpan(from, rig.before.size() - 2);
        } else if (Boolean.getBoolean("pkc.ctl.span")) {
            int from = c.endIndex() > 0 && c.isBlankLanding(c.endIndex() - 1) ? c.endIndex() - 1 : c.endIndex();
            c.searchSpan(from, c.endIndex() - 1);
        } else {
            c.search();
        }
        long pressNanos = System.nanoTime() - t0;
        StringBuilder trail = new StringBuilder();
        Map<Integer, List<InputRow>> kept = new TreeMap<Integer, List<InputRow>>();
        int keptAt = 0;
        int last = 0;
        int firstTicks = 0;
        double firstAt = Double.NaN;
        double finalAt = Double.NaN;
        Snapshot first = null;
        boolean stopped = false;
        long pollMax = 0L;
        long stoppedAt = 0L;
        while (c.isRunning()) {
            long p = System.nanoTime();
            c.poll();
            pollMax = Math.max(pollMax, System.nanoTime() - p);
            int live = c.isRunning() ? c.improvingTicks() : c.phase() == RouteSearchController.Phase.FOUND ? c.foundTicks() : last;
            if (live > 0 && live != last) {
                double at = (System.nanoTime() - t0) / 1e9;
                if (last == 0) {
                    firstTicks = live;
                    firstAt = at;
                    first = meter.snapshot(t0);
                    System.out.println("  first turns: " + turns(rig.inputs.getRows(), c.insertedAt(), live));
                }
                trail.append(String.format(Locale.ROOT, "%s%.1fs %d (%s)", last == 0 ? "" : " > ", at, live, c.liveSource()));
                last = live;
                String out = System.getProperty("pkc.ctl.rowsOut");
                if (System.getProperty("pkc.ctl.absOut") != null) {
                    List<InputRow> copy = new ArrayList<InputRow>();
                    for (InputRow row : rig.inputs.getRows().subList(c.insertedAt(), c.insertedAt() + live)) copy.add(row.copy());
                    kept.put(live, copy);
                    keptAt = c.insertedAt();
                }
                if (out != null) RouteBenchSuite.saveRows(out + "." + live, rig.inputs.getRows().subList(c.insertedAt(), c.insertedAt() + live));
                finalAt = at;
                if (untilFirst || live <= untilTicks) {
                    c.cancel();
                    stopped = true;
                }
            }
            boolean capped = System.currentTimeMillis() - real0 > realCap * 1e3;
            if (!stopped && (capped || System.nanoTime() - t0 > seconds * 1e9)) {
                c.cancel();
                stopped = true;
            }
            if (stopped && stoppedAt == 0L) stoppedAt = System.currentTimeMillis();
            if (stopped && System.currentTimeMillis() - stoppedAt > 12_000L) {
                System.out.println("  STUCK: the controller still runs 12 s after Stop");
                stacks();
                break;
            }
            Thread.sleep(frame);
        }
        c.poll();
        double total = (System.nanoTime() - t0) / 1e9;
        Snapshot end = meter.snapshot(t0);
        meter.close();
        for (int i = 0; i < 200 && CalmerLength.ON && c.pathChoice() == null; i++) {
            Thread.sleep(10L);
            c.poll();
        }
        if (c.pathChoice() != null) swaps(rig, c);
        System.out.println("  work: " + c.workNote());
        boolean lands = last > 0 && rig.lands(c.insertedAt(), last);
        boolean valid = lands && rig.sameAfterSaving(c.insertedAt(), last);
        System.out.println(String.format(Locale.ROOT, "CTL %s %s threads %d | first %s | final %s | total %.1f s%s, real %.1f s | %s%s", name, how, threads,
                last == 0 ? "none" : String.format(Locale.ROOT, "%.2f s %d ticks", firstAt, firstTicks),
                last == 0 ? "none" : String.format(Locale.ROOT, "%d ticks at %.1f s", last, finalAt), total, stopped ? " (stopped)" : "",
                (System.currentTimeMillis() - real0) / 1e3,
                last == 0 ? "FAILED " + c.failure() : valid ? "replay ok" : (lands ? "REPLAY FAILED after saving " : "REPLAY FAILED ") + rig.doubt(c.insertedAt(), last),
                c.retryTick() > 0 ? " | from retry tick " + c.retryTick() : ""));
        for (Map.Entry<Integer, List<InputRow>> e : kept.entrySet()) {
            Files.write(Paths.get(System.getProperty("pkc.ctl.absOut") + "." + e.getKey()), rig.absolute(keptAt, e.getValue()).getBytes(StandardCharsets.UTF_8));
        }
        if (last > 0 && System.getProperty("pkc.ctl.absOut") != null) {
            int at = c.insertedAt();
            Files.write(Paths.get(System.getProperty("pkc.ctl.absOut") + ".final"), rig.absolute(at, new ArrayList<InputRow>(rig.inputs.getRows().subList(at, at + last))).getBytes(StandardCharsets.UTF_8));
        }
        if (TAIL > 0 && last > 0) System.out.println("  " + rig.afterwards(c.insertedAt(), last));
        if (c.pressedAt() >= 0) System.out.println("  " + rig.click(c.pressedAt()));
        System.out.println("  routes: " + (last == 0 ? "-" : trail.toString()));
        if (last > 0) System.out.println("  turns: " + turns(rig.inputs.getRows(), c.insertedAt(), last));
        System.out.println(String.format(Locale.ROOT, "  press blocks the client %.0f ms, longest poll %.0f ms, found at %.2f s, inserted at %.2f s | world reads %dk state strings, %dk snapshot cells | start %s",
                pressNanos / 1e6, pollMax / 1e6, c.firstFoundSeconds(), c.firstInsertSeconds(),
                rig.access.blockReads.get() / 1000, rig.access.snapshotCells.get() / 1000, rig.parity));
        Snapshot f = first == null ? end : first;
        System.out.println("  path to " + (first == null ? "the end" : "the first route") + ": " + f.path());
        System.out.println(table(f, end));
        if (Boolean.getBoolean("pkc.ctl.log")) System.out.println("  " + c.runLine());
        long settle = System.currentTimeMillis() + 1000L * Integer.getInteger("pkc.ctl.exactWait", 0);
        while (c.checksLength() && System.currentTimeMillis() < settle) Thread.sleep(20L);
        if (!"false".equals(System.getProperty("pkc.route.exact"))) System.out.println("  exact after the run: " + c.exactNote());
    }

    private static void swaps(Rig rig, RouteSearchController c) {
        RouteSearchController.PathChoice choice = c.pathChoice();
        int at = c.insertedAt();
        int rows = rig.inputs.size();
        String before = rig.absolute(at, new ArrayList<InputRow>(rig.inputs.getRows().subList(at, rows)));
        for (int path = 1; path >= 0; path--) {
            c.showPath(path);
            int ticks = choice.ticks(path);
            System.out.println(String.format(Locale.ROOT, "  path %d: %d ticks, largest %.0f sum %.0f, lands %b, rows %d (were %d), turns %s", path, ticks,
                    choice.largest(path), choice.turned(path), rig.lands(at, ticks), rig.inputs.size(), rows, turns(rig.inputs.getRows(), at, ticks)));
            if (TAIL > 0) System.out.println("    " + rig.afterwards(at, ticks) + ", ticks back " + c.ticksBack());
        }
        System.out.println("  back to the same rows: " + before.equals(rig.absolute(at, new ArrayList<InputRow>(rig.inputs.getRows().subList(at, rig.inputs.size())))));
    }

    static String turns(List<InputRow> rows, int from, int count) {
        double sum = 0.0;
        double largest = 0.0;
        int hard = 0;
        int turning = 0;
        StringBuilder each = new StringBuilder();
        float[] yaws = new float[count];
        double at = 0.0;
        Double facing = null;
        for (int i = 0; i < from + count; i++) {
            InputRow row = rows.get(i);
            double turn;
            if (row.getYaw() == null) {
                turn = 0.0;
            } else if (row.isYawLocked()) {
                turn = facing == null ? 0.0 : Math.IEEEremainder(row.getYaw() - facing, 360.0);
                facing = (double) row.getYaw();
            } else {
                turn = row.getYaw();
                if (facing != null) facing += turn;
            }
            if (i < from) continue;
            at += turn;
            each.append(String.format(Locale.ROOT, " %.1f", turn));
            yaws[i - from] = (float) at;
            sum += Math.abs(turn);
            largest = Math.max(largest, Math.abs(turn));
            if (Math.abs(turn) > 20.0) hard++;
            if (Math.abs(turn) > 0.02) turning++;
        }
        return String.format(Locale.ROOT, "largest %.1f sum %.0f over 20: %d, turning %d of %d, watch %.1f", largest, sum, hard, turning, count, TurnSmooth.watch(0f, yaws)) + " | each" + each;
    }

    private static void stacks() {
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            if (e.getValue().length == 0) continue;
            boolean route = false;
            for (StackTraceElement f : e.getValue()) route |= f.getClassName().contains("routesearch") || f.getClassName().contains("RouteSearchController");
            if (!route) continue;
            StringBuilder sb = new StringBuilder("  " + e.getKey().getName() + ":");
            for (StackTraceElement f : e.getValue()) {
                if (f.getClassName().startsWith("de.legoshi")) sb.append(" < ").append(f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1)).append('.').append(f.getMethodName()).append(':').append(f.getLineNumber());
            }
            System.out.println(sb);
        }
    }

    private static String table(Snapshot first, Snapshot end) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "  %-22s | %8s %8s %9s | %8s %8s %9s", "stage", "wall s", "cpu s", "Msims", "wall s", "cpu s", "Msims"));
        sb.append("   (left: up to the first route, right: whole run)");
        for (String stage : end.order) {
            double[] a = first.of(stage);
            double[] b = end.of(stage);
            if (b[0] < 0.005 && b[1] < 0.005 && b[2] < 0.005) continue;
            sb.append(String.format(Locale.ROOT, "%n  %-22s | %8.2f %8.2f %9.2f | %8.2f %8.2f %9.2f", stage, a[0], a[1], a[2], b[0], b[1], b[2]));
        }
        double[] a = first.sum();
        double[] b = end.sum();
        sb.append(String.format(Locale.ROOT, "%n  %-22s | %8.2f %8.2f %9.2f | %8.2f %8.2f %9.2f", "all stages", first.at, a[1], a[2], end.at, b[1], b[2]));
        sb.append(String.format(Locale.ROOT, "%n  %-22s | %8s %8.2f %9s | %8s %8.2f %9s", "whole process", "", first.process, "", "", end.process, ""));
        sb.append(String.format(Locale.ROOT, "%n  %-22s | %8s %8.2f %9s | %8s %8.2f %9s", "JIT threads", "", first.jit, "", "", end.jit, ""));
        sb.append(String.format(Locale.ROOT, "%n  %-22s | %8s %8.2f %9s | %8s %8.2f %9s", "GC threads", "", first.gc, "", "", end.gc, ""));
        sb.append(String.format(Locale.ROOT, "%n  %-22s | %8s %8.2f %9s | %8s %8.2f %9s", "bench's own threads", "", first.own, "", "", end.own, ""));
        return sb.toString();
    }

    private static final class Snapshot {
        final Map<String, double[]> stages = new HashMap<String, double[]>();
        final List<String> order = new ArrayList<String>();
        final Map<String, Double> path = new LinkedHashMap<String, Double>();
        double at;
        double process;
        double jit;
        double gc;
        double own;

        double[] of(String stage) {
            double[] v = stages.get(stage);
            return v == null ? new double[3] : v;
        }

        double[] row(String stage) {
            double[] v = stages.get(stage);
            if (v == null) {
                v = new double[3];
                stages.put(stage, v);
                order.add(stage);
            }
            return v;
        }

        double[] sum() {
            double[] out = new double[3];
            for (double[] v : stages.values()) for (int i = 0; i < 3; i++) out[i] += v[i];
            return out;
        }

        String path() {
            StringBuilder sb = new StringBuilder();
            double sum = 0.0;
            for (Map.Entry<String, Double> e : path.entrySet()) {
                sum += e.getValue();
                if (e.getValue() < 0.001) continue;
                sb.append(sb.length() == 0 ? "" : " + ").append(String.format(Locale.ROOT, "%s %.3f", e.getKey(), e.getValue()));
            }
            return sb.append(String.format(Locale.ROOT, " + untracked and frame wait %.3f = %.2f s", at - sum, at)).toString();
        }
    }

    private static final class Meter extends Thread {
        private final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        private final Map<Thread, SimTrace.Slot> live = new IdentityHashMap<Thread, SimTrace.Slot>();
        private final Map<Thread, Long> seen = new IdentityHashMap<Thread, Long>();
        private final Map<String, Long> cpu = new HashMap<String, Long>();
        private final List<SimTrace.Slot> all = new ArrayList<SimTrace.Slot>();
        private final double process0 = processCpu();
        private final double jit0 = RouteClock.jitCpu();
        private final double gc0 = RouteClock.gcCpu();
        private final double own0 = RouteClock.ownCpu();
        private volatile boolean closed;

        Meter() {
            super("ctl-meter");
            setDaemon(true);
            setPriority(MAX_PRIORITY);
        }

        private static String label(SimTrace.Slot s) {
            return s.stage == null ? "untagged" : s.stage;
        }

        @Override
        public void run() {
            while (!closed) {
                sample();
                try {
                    Thread.sleep(SAMPLE_MILLIS);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }

        private synchronized void sample() {
            for (SimTrace.Slot s : SimTrace.slotsFrom(all.size())) {
                all.add(s);
                live.put(s.thread, s);
            }
            for (java.util.Iterator<Map.Entry<Thread, SimTrace.Slot>> it = live.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Thread, SimTrace.Slot> e = it.next();
                long now = threads.getThreadCpuTime(e.getKey().getId());
                if (now < 0L) {
                    if (!e.getKey().isAlive()) it.remove();
                    continue;
                }
                Long before = seen.put(e.getKey(), now);
                long from = before != null ? before : e.getValue().driver ? now : 0L;
                String k = label(e.getValue());
                Long sum = cpu.get(k);
                cpu.put(k, (sum == null ? 0L : sum) + now - from);
            }
        }

        synchronized Snapshot snapshot(long t0) {
            sample();
            long now = System.nanoTime();
            Snapshot out = new Snapshot();
            out.at = (now - t0) / 1e9;
            Map<String, List<long[]>> spans = new HashMap<String, List<long[]>>();
            for (SimTrace.Slot s : all) {
                String k = label(s);
                out.row(k)[2] += s.ticks / 1e6;
                if (!s.driver || s.stage == null) continue;
                long to = s.to == 0L ? now : s.to;
                List<long[]> l = spans.get(k);
                if (l == null) {
                    l = new ArrayList<long[]>();
                    spans.put(k, l);
                }
                l.add(new long[] {s.from, to});
                String thread = s.thread.getName();
                if (thread.equals("main") || thread.equals("pkc-route-search")) {
                    Double d = out.path.get(k);
                    out.path.put(k, (d == null ? 0.0 : d) + (to - s.from) / 1e9);
                }
            }
            for (Map.Entry<String, List<long[]>> e : spans.entrySet()) {
                List<long[]> l = e.getValue();
                Collections.sort(l, (x, y) -> Long.compare(x[0], y[0]));
                long sum = 0L;
                long end = Long.MIN_VALUE;
                for (long[] s : l) {
                    long from = Math.max(s[0], end);
                    if (s[1] > from) sum += s[1] - from;
                    end = Math.max(end, s[1]);
                }
                out.row(e.getKey())[0] = sum / 1e9;
            }
            for (Map.Entry<String, Long> e : cpu.entrySet()) out.row(e.getKey())[1] = e.getValue() / 1e9;
            out.process = processCpu() - process0;
            out.jit = RouteClock.jitCpu() - jit0;
            out.gc = RouteClock.gcCpu() - gc0;
            out.own = RouteClock.ownCpu() - own0;
            return out;
        }

        void close() {
            closed = true;
        }

        private static double processCpu() {
            java.lang.management.OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
            return os instanceof com.sun.management.OperatingSystemMXBean
                    ? ((com.sun.management.OperatingSystemMXBean) os).getProcessCpuTime() / 1e9 : Double.NaN;
        }
    }

    static final class Rig {
        final InputData inputs = new InputData();
        final AngleSolverState state = new AngleSolverState();
        final Map<Integer, Checkpoint> checkpoints = new TreeMap<Integer, Checkpoint>();
        final Simulator real;
        final FastSimulator model;
        final RouteSearchController controller;
        final WorldAccess access;
        final String parity;
        final List<InputRow> before = new ArrayList<InputRow>();
        String[] goal;
        int[] across;
        double[] tail;

        double[] ground(int from) {
            checkpoint(from - 1);
            model.restoreCheckpoint(checkpoints.get(from - 1));
            double[] out = new double[inputs.size() - from + 1];
            for (int i = from - 1; i < inputs.size(); i++) {
                model.setBlockPatches(inputs.getBlockOverrides().patchesAtRow(i));
                model.applyInput(inputs.get(i));
                model.tick();
                out[i - from + 1] = model.player().posY + (model.player().onGround ? 1000.0 : 0.0);
            }
            return out;
        }

        String afterwards(int at, int ticks) {
            forget(at);
            double[] now = ground(at + ticks + 1);
            int same = 0;
            while (same < now.length && Math.abs(now[same] - tail[same]) < 1.0e-6) same++;
            return same == now.length ? "all " + same + " rows after End hold" : "rows after End hold for " + same + " of " + now.length;
        }

        Rig(SaveFile tas, FastWorld base, List<FastParityRun.OverrideRow> overrides, String[] f, int threads) {
            int end = Integer.parseInt(f[1]) - 1 + Integer.parseInt(f[2]) + (SHORTEN > 0 ? SHORTEN + 1 : 0);
            FastWorld world = base.copy();
            FastParityRun.applyOverrides(world, overrides, end + 1);
            for (FastParityRun.OverrideRow r : overrides) {
                inputs.getBlockOverrides().add(new BlockOverride(r.startTick, r.endTick, r.x, r.y, r.z, r.block, r.before));
            }
            for (int i = 0; i < end; i++) inputs.getRows().add(RouteBenchSuite.row(tas.rows.get(i)));
            model = new FastSimulator(Movement189.on(world));
            model.setPatchHandler(new Patcher(world));
            parity = replay(tas, end);
            real = resuming(model);
            access = new WorldAccess(base, world, model);
            controller = new RouteSearchController(inputs, state, real, access, this::checkpoint, () -> { }, this::forget);
            controller.setFastThreads(threads);
            controller.setPlaceAt(row -> FastRoute.Start.read(real, checkpoint(row)).position);
            String kept = System.getProperty("pkc.ctl.kept");
            if (kept != null) {
                RouteStore store = new RouteStore(Paths.get(kept), "bench");
                store.openNow();
                controller.setKept(store);
            }
            if (Boolean.getBoolean("pkc.ctl.press")) controller.setPressesButtons(() -> true, row -> 10f);
            String opening = System.getProperty("pkc.ctl.from");
            if (opening != null) {
                try {
                    controller.setOpeningRoute(RouteBenchSuite.loadRows(opening));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
            String cfg = System.getProperty("pkc.suite.cfg", "");
            if (!cfg.isEmpty()) controller.setTuning(c -> tune(c, cfg));
            for (InputRow row : inputs.getRows()) before.add(row.copy());
            for (int i = end; i < Math.min(end + TAIL, tas.rows.size()); i++) inputs.getRows().add(RouteBenchSuite.row(tas.rows.get(i)));
            if (TAIL > 0) tail = ground(end);
            goal = f;
            if (SHORTEN == 0) end();
        }

        private void end() {
            if (Boolean.getBoolean("pkc.ctl.span")) controller.addNextEnd();
            else controller.addEnd();
            double[] box = new double[4];
            boolean open = false;
            for (int i = 0; i < 4; i++) {
                box[i] = Double.parseDouble(goal[3 + i]);
                open |= Double.isInfinite(box[i]);
            }
            if (!open) {
                state.setFootprint(controller.endIndex(), box[0], box[1], box[2], box[3], Double.parseDouble(goal[7]));
                return;
            }
            for (int i = 0; i < 4; i++) {
                if (Double.isInfinite(box[i])) continue;
                state.putScalarReplacingDirection(controller.endIndex(), Constraint.scalar(i < 2 ? Constraint.Field.X : Constraint.Field.Z,
                        i % 2 == 0 ? Constraint.Op.GE : Constraint.Op.LE, box[i]));
            }
        }

        void undo() {
            state.clearConstraintsInRange(0, inputs.size());
            inputs.getRows().clear();
            for (InputRow row : before) inputs.getRows().add(row.copy());
            if (SHORTEN == 0) end();
        }

        void follow(int ticks) {
            int first = before.size();
            for (int i = first; i < first + ticks; i++) before.add(inputs.get(i).copy());
            forget(first);
        }

        void change() {
            if (System.getProperty("pkc.ctl.nudge") != null) nudge(System.getProperty("pkc.ctl.nudge"));
            if (System.getProperty("pkc.ctl.block") != null) block(System.getProperty("pkc.ctl.block"));
            String[] move = System.getProperty("pkc.ctl.goalMove", "").split(":");
            if (move.length == 2) {
                goal = goal.clone();
                for (int i = 0; i < 4; i++) goal[3 + i] = String.valueOf(Double.parseDouble(goal[3 + i]) + Double.parseDouble(move[i / 2]));
                state.clearConstraintsInRange(0, inputs.size());
                inputs.getRows().remove(inputs.size() - 1);
                end();
            }
        }

        void block(String how) {
            String[] part = how.split(":", 4);
            inputs.getBlockOverrides().add(new BlockOverride(1, BlockOverride.NO_END, Integer.parseInt(part[0]), Integer.parseInt(part[1]),
                    Integer.parseInt(part[2]), part[3], "minecraft:air"));
        }

        void nudge(String how) {
            String[] part = how.split(":");
            int row = before.size() - Integer.parseInt(part[0]);
            InputRow r = inputs.getRows().get(row);
            r.setYaw((r.getYaw() == null ? 0f : r.getYaw()) + Float.parseFloat(part[1]));
            forget(row);
        }

        void wait(double seconds) throws InterruptedException {
            long until = System.nanoTime() + (long) (seconds * 1e9);
            do {
                controller.poll();
                Thread.sleep(16L);
            } while (System.nanoTime() < until);
        }

        Checkpoint checkpoint(int row) {
            synchronized (model) {
                return reached(row);
            }
        }

        private Checkpoint reached(int row) {
            Integer near = ((TreeMap<Integer, Checkpoint>) checkpoints).floorKey(row);
            if (near == null || near == row) return near == null ? null : checkpoints.get(row);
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

        void forget(int after) {
            ((TreeMap<Integer, Checkpoint>) checkpoints).tailMap(after, false).clear();
        }

        private String replay(SaveFile tas, int end) {
            int keep = Math.max(0, end - RETRY_SPAN - (SHORTEN > 0 ? SHORTEN + 1 : 0));
            int from = Math.max(0, keep - WARM_ROWS);
            place(tas.debug.get(from), new FastPlayer());
            int off = 0;
            for (int i = from; i <= end; i++) {
                SaveFile.DebugTick d = tas.debug.get(i);
                FastPlayer p = model.player();
                double gap = Math.max(Math.abs(p.posX - d.pos[0]), Math.max(Math.abs(p.posY - d.pos[1]), Math.abs(p.posZ - d.pos[2])));
                if (gap > 1.0e-9) {
                    off++;
                    place(d, p.copy());
                }
                if (i >= keep) checkpoints.put(i, model.saveCheckpoint());
                if (i == end) break;
                model.setBlockPatches(inputs.getBlockOverrides().patchesAtRow(i));
                model.applyInput(inputs.get(i));
                model.tick();
            }
            return String.format(Locale.ROOT, "tick %d, %d of %d lead ticks off the game", end + 1, off, end - from);
        }

        private void place(SaveFile.DebugTick d, FastPlayer machine) {
            model.setStartPosition(new Vec3dCore(d.pos[0], d.pos[1], d.pos[2]));
            model.setStartVelocity(new Vec3dCore(d.vel[0], d.vel[1], d.vel[2]));
            model.setStartYaw(d.yaw);
            model.resetToStart();
            FastPlayer p = model.player();
            p.onGround = d.onGround;
            p.sprinting = d.sprinting;
            p.collidedHorizontally = d.wallCollision;
            p.jumpMovementFactor = d.sprinting ? 0.026F : 0.02F;
            p.jumpTicks = machine.jumpTicks;
            p.prevMoveForward = machine.prevMoveForward;
            p.prevSneak = machine.prevSneak;
            p.sprintingTicksLeft = machine.sprintingTicksLeft;
            p.sprintToggleTimer = machine.sprintToggleTimer;
        }

        String absolute(int at, List<InputRow> rows) {
            model.restoreCheckpoint(checkpoint(at));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < rows.size(); i++) {
                model.setBlockPatches(inputs.getBlockOverrides().patchesAtRow(at + i));
                model.applyInput(rows.get(i));
                for (InputRow.Key k : InputRow.Key.values()) {
                    if (rows.get(i).isKeyActive(k)) out.append(k.name()).append('+');
                }
                out.append(' ').append(model.player().yaw).append('\n');
                model.tick();
            }
            return out.toString();
        }

        boolean sameAfterSaving(int at, int ticks) {
            double x = model.player().posX;
            double z = model.player().posZ;
            Vec3dCore none = new Vec3dCore(0.0, 0.0, 0.0);
            SaveFile file = SaveIO.parseSafe(SaveIO.undoSnapshotJson(inputs, none, none, 0.0F, 0.0F, null, state));
            if (file == null || file.rows == null || file.rows.size() != inputs.getRows().size()) return false;
            SaveIO.applyRowsTo(file, inputs);
            return lands(at, ticks) && model.player().posX == x && model.player().posZ == z;
        }

        String click(int row) {
            forget(controller.insertedAt());
            model.restoreCheckpoint(checkpoint(row - 1));
            model.setBlockPatches(inputs.getBlockOverrides().patchesAtRow(row - 1));
            model.applyInput(inputs.get(row - 1));
            float before = model.player().yaw;
            model.tick();
            FastPlayer at = model.player().copy();
            model.applyInput(inputs.get(row));
            float now = model.player().yaw;
            float pitch = inputs.get(row).getPitch();
            StringBuilder out = new StringBuilder("click at tick " + (row + 1) + " pitch " + pitch + " key " + inputs.get(row).isKeyActive(InputRow.Key.RIGHT_CLICK));
            for (PressedBlocks b : PressedBlocks.find(access.shown, new int[]{(int) at.posX - 8, (int) at.posY - 8, (int) at.posZ - 8}, new int[]{(int) at.posX + 8, (int) at.posY + 8, (int) at.posZ + 8})) {
                out.append(" button ").append(java.util.Arrays.toString(b.button)).append(" hit ").append(ButtonRay.hits(access.shown, at, before, pitch, b.button)).append('/').append(ButtonRay.hits(access.shown, at, now, pitch, b.button));
            }
            for (BlockOverride o : inputs.getBlockOverrides().all()) {
                if (o.startTick == row + 1) out.append("\n    override ").append(o.startTick).append("..").append(o.endTick).append(' ').append(o.x).append(' ').append(o.y).append(' ').append(o.z).append(' ').append(o.block);
            }
            return out.toString();
        }

        String doubt(int at, int ticks) {
            StringBuilder out = new StringBuilder("(goal at row " + (at + ticks) + " " + (state.tickConstraintsOrNull(at + ticks) == null ? "missing" : "there") + ", End row " + controller.endIndex());
            FastPlayer p = model.player();
            out.append(String.format(Locale.ROOT, ", ends at %.4f %.4f %.4f %b", p.posX, p.posY, p.posZ, p.onGround));
            out.append(", again ").append(lands(at, ticks));
            forget(Math.max(0, at - RETRY_SPAN));
            out.append(", from older rows ").append(lands(at, ticks)).append(", still running:");
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                if (t.getName().startsWith("pkc")) out.append(' ').append(t.getName());
            }
            return out + ")";
        }

        String standsIn(int at, int ticks, double[] goal) {
            StringBuilder out = new StringBuilder();
            synchronized (model) {
                Checkpoint cp = checkpoint(at);
                if (cp == null) return " unknown";
                model.restoreCheckpoint(cp);
                for (int i = 0; i < ticks; i++) {
                    model.setBlockPatches(inputs.getBlockOverrides().patchesAtRow(at + i));
                    model.applyInput(inputs.get(at + i));
                    model.tick();
                    FastPlayer p = model.player();
                    boolean inside = p.posX >= goal[0] && p.posX <= goal[1] && p.posZ >= goal[2] && p.posZ <= goal[3];
                    if (inside && p.onGround && Math.abs(p.posY - goal[4]) < 1.0e-6) out.append(' ').append(i + 1);
                }
            }
            return out.length() == 0 ? " none" : out.toString();
        }

        boolean lands(int at, int ticks) {
            synchronized (model) {
                return replays(at, ticks);
            }
        }

        private boolean replays(int at, int ticks) {
            Checkpoint cp = checkpoint(at);
            if (cp == null) return false;
            model.restoreCheckpoint(cp);
            for (int i = 0; i < ticks; i++) {
                model.setBlockPatches(inputs.getBlockOverrides().patchesAtRow(at + i));
                model.applyInput(inputs.get(at + i));
                model.tick();
            }
            if (SHORTEN > 0) return model.player().onGround;
            if (state.tickConstraintsOrNull(at + ticks) == null) return false;
            return new ConstraintGoal(state.tickConstraintsOrNull(at + ticks).getConstraints())
                    .reached(RouteProbe.read(model));
        }
    }

    private static final class Patcher implements java.util.function.Consumer<List<BlockPatch>> {
        private final FastWorld world;
        private List<BlockPatch> applied;

        Patcher(FastWorld world) {
            this.world = world;
        }

        @Override
        public void accept(List<BlockPatch> list) {
            if (list == null || list.isEmpty() || list == applied) return;
            applied = list;
            patch(world, list);
        }
    }

    private static void rekind(FastWorld world) {
        for (int x = world.minX(); x <= world.maxX(); x++) {
            for (int z = world.minZ(); z <= world.maxZ(); z++) {
                for (int y = world.minY(); y <= world.maxY(); y++) {
                    BlockKind k = world.at(x, y, z);
                    if (k != BlockKind.EMPTY) world.set(x, y, z, Movement263.kind(k.id, k.meta, k.slipperiness, k.boxes, false));
                }
            }
        }
    }

    private static void patch(FastWorld world, List<BlockPatch> list) {
        for (BlockPatch p : list) {
            BlockKind kind = FastParityRun.kindOf(p.block);
            world.set(p.x, p.y, p.z, kind);
            if (p.block.contains("door") && !p.block.contains("trapdoor") && p.block.contains("half=lower")) {
                world.set(p.x, p.y + 1, p.z, kind);
            }
        }
    }

    private static Simulator resuming(final FastSimulator model) {
        return proxy(Simulator.class, model, (method, args) -> {
            if (!method.getName().equals("describeCheckpoint")) return null;
            FastPlayer p = ((FastSimulator.State) args[0]).player;
            StartResumeState r = new StartResumeState();
            r.onGround = p.onGround;
            r.wallContact = p.collidedHorizontally;
            r.sprinting = p.sprinting;
            r.jumpCooldown = p.jumpTicks;
            r.airSprintFactor = p.jumpMovementFactor;
            if (p.inWeb) r.stuckMultiplier = new Vec3dCore(0.25, 0.05, 0.25);
            r.sprintWindow = p.sprintToggleTimer;
            r.sprintTicksLeft = p.sprintingTicksLeft;
            if (p.prevSneak) r.heldLastTick.add(InputRow.Key.SNEAK);
            if (p.prevMoveForward > 0.0F) r.heldLastTick.add(InputRow.Key.W);
            if (p.prevMoveForward < 0.0F) r.heldLastTick.add(InputRow.Key.S);
            return r;
        });
    }

    private interface Hook {
        Object call(Method method, Object[] args);
    }

    private static <T> T proxy(Class<T> type, final T target, final Hook override) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, new InvocationHandler() {
            @Override
            public Object invoke(Object self, Method method, Object[] args) throws Throwable {
                Object own = override.call(method, args);
                if (own != null) return own;
                try {
                    return method.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }));
    }

    private static void tune(RouteSearchConfig config, String text) {
        for (String kv : text.split(";")) {
            String[] p = kv.split("=");
            try {
                java.lang.reflect.Field f = RouteSearchConfig.class.getField(p[0].trim());
                Class<?> t = f.getType();
                if (t == int.class) f.setInt(config, Integer.parseInt(p[1].trim()));
                else if (t == double.class) f.setDouble(config, Double.parseDouble(p[1].trim()));
                else if (t == boolean.class) f.setBoolean(config, Boolean.parseBoolean(p[1].trim()));
                else throw new IllegalArgumentException("unsupported field " + p[0]);
            } catch (ReflectiveOperationException e) {
                throw new IllegalArgumentException(kv, e);
            }
        }
    }

    private static final class WorldAccess implements MinecraftAccess {
        private final FastWorld base;
        private final FastWorld shown;
        private final FastSimulator model;
        final java.util.concurrent.atomic.AtomicLong blockReads = new java.util.concurrent.atomic.AtomicLong();
        final java.util.concurrent.atomic.AtomicLong snapshotCells = new java.util.concurrent.atomic.AtomicLong();

        WorldAccess(FastWorld base, FastWorld live, FastSimulator model) {
            this.base = base;
            this.shown = live.copy();
            this.model = model;
        }

        @Override
        public FastWorld snapshotFastWorld(int x0, int y0, int z0, int x1, int y1, int z1, List<BlockPatch> patches) {
            if (Boolean.getBoolean("pkc.ctl.noFast")) return null;
            snapshotCells.addAndGet((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1));
            FastWorld out = new FastWorld(x0, y0, z0, x1, y1, z1).play(base.rules());
            for (int y = Math.max(y0, base.minY()); y <= Math.min(y1, base.maxY()); y++) {
                for (int z = Math.max(z0, base.minZ()); z <= Math.min(z1, base.maxZ()); z++) {
                    for (int x = Math.max(x0, base.minX()); x <= Math.min(x1, base.maxX()); x++) {
                        BlockKind k = shown.at(x, y, z);
                        if (k != BlockKind.EMPTY) out.set(x, y, z, k);
                    }
                }
            }
            patch(out, patches);
            return out;
        }

        @Override
        public boolean isClimbable(int x, int y, int z) {
            return shown.at(x, y, z).has(BlockKind.LADDER);
        }

        @Override
        public String describeBlockState(int x, int y, int z) {
            blockReads.incrementAndGet();
            BlockKind k = shown.at(x, y, z);
            return k.has(BlockKind.LAVA) ? "minecraft:lava" : k.has(BlockKind.WATER) ? "minecraft:water" : k.id;
        }

        @Override
        public List<AABB> getBlockCollisionBoxes(int x, int y, int z) {
            BlockKind k = shown.at(x, y, z);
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
            return model.getCurrentPosition();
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
            synchronized (model) {
                return task.get();
            }
        }
    }
}

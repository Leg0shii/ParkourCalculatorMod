package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.PlanCalm;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteWarmup;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ColdBench {

    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    private ColdBench() {
    }

    public static void main(String[] args) throws Exception {
        SaveFile tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(System.getProperty("pkc.probe.tas"))), StandardCharsets.UTF_8));
        FastWorld base = FastParityRun.loadWorld(Paths.get(System.getProperty("pkc.probe.world")));
        List<FastParityRun.OverrideRow> overrides = FastParityRun.loadOverrides(System.getProperty("pkc.probe.overrides"));
        String[] f = Files.readAllLines(Paths.get(System.getProperty("pkc.suite.segments")), StandardCharsets.UTF_8).get(0).trim().split("\\s+");
        double warm = Double.parseDouble(System.getProperty("pkc.suite.warmup", "0"));
        if (warm > 0.0) {
            long t0 = System.nanoTime();
            RouteWarmup.run((long) (warm * 1.0e9), Integer.getInteger("pkc.suite.warmupThreads", 4), new AtomicBoolean());
            System.out.println(String.format(Locale.ROOT, "WARMUP %.1f s", (System.nanoTime() - t0) / 1.0e9));
        }
        int presses = Integer.getInteger("pkc.cold.presses", 4);
        for (int press = 1; press <= presses; press++) {
            press(f[0], press, RouteBenchSuite.problem(tas, base, overrides, f, 1));
        }
        System.exit(0);
    }

    private static void press(String name, int press, RouteBenchSuite.Problem p) throws Exception {
        System.gc();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld world = p.timeline != null ? p.timeline[0] : p.world;
        long me = Thread.currentThread().getId();
        long gc0 = collections(true);
        long gcTime0 = collections(false);
        long bytes0 = THREADS.getThreadAllocatedBytes(me);
        long wall0 = System.nanoTime();
        long cpu0 = THREADS.getThreadCpuTime(me);
        StringBuilder routes = new StringBuilder();
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.maxWork = Long.getLong("pkc.plan.work", 6_000_000L);
        c.onRoute = (keys, yaws) -> routes.append(String.format(Locale.ROOT, " %d@%.2f", keys.length, (THREADS.getThreadCpuTime(me) - cpu0) / 1.0e9));
        PlanSearch.Result hit = new PlanSearch(world, p.timeline, start, p.goal, c).run();
        double cpu = (THREADS.getThreadCpuTime(me) - cpu0) / 1.0e9;
        double wall = (System.nanoTime() - wall0) / 1.0e9;
        long bytes = THREADS.getThreadAllocatedBytes(me) - bytes0;
        String calm = "";
        if (hit.found && Integer.getInteger("pkc.cold.calmMs", 1200) > 0) {
            PlanCalm.Config quick = new PlanCalm.Config();
            quick.nanos = Integer.getInteger("pkc.cold.calmMs", 1200) * 1_000_000L;
            quick.threads = Integer.getInteger("pkc.cold.calmThreads", 1);
            WaveRoute wave = new WaveRoute(world, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline);
            PlanCalm.Result r = wave.planCalm(hit.keys, hit.yaws, quick);
            calm = " | calm " + (r.found ? String.format(Locale.ROOT, "%.0f ", PlanCalm.rate(start.yaw, r.yaws)) : "none ") + r.note;
        }
        System.out.println(String.format(Locale.ROOT, "COLD %s press %d cpu %.2f wall %.2f work %.1fM alloc %.0f MB/s gc %d x %d ms |%s%s", name, press, cpu, wall,
                hit.work / 1.0e6, bytes / 1.0e6 / wall, collections(true) - gc0, collections(false) - gcTime0, routes, calm));
    }

    private static long collections(boolean count) {
        long out = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            out += count ? bean.getCollectionCount() : bean.getCollectionTime();
        }
        return out;
    }
}

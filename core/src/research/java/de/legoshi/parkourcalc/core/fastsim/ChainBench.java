package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteChain;
import de.legoshi.parkourcalc.core.routesearch.RouteChainSeams;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.Locale;

final class ChainBench {

    private ChainBench() {
    }

    static RouteBenchSuite.Result run(final RouteBenchSuite.Problem p, final long budget) {
        final RouteBenchSuite.Result res = new RouteBenchSuite.Result();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        if (Boolean.getBoolean("pkc.chain.hand")) {
            FastSimulator sim = p.newSim();
            sim.restoreCheckpoint(p.start);
            StringBuilder way = new StringBuilder("HAND " + p.label);
            boolean ground = true;
            for (int i = 0; i < Math.min(p.target, p.reference.size()); i++) {
                sim.applyInput(p.reference.get(i));
                sim.tick();
                FastPlayer at = sim.player();
                if (at.onGround && !ground) {
                    way.append(String.format(Locale.ROOT, "  %d:(%.2f %.2f %.2f v %.3f %.3f %.3f)", i + 1, at.posX, at.posY, at.posZ, at.motionX, at.motionY, at.motionZ));
                }
                ground = at.onGround;
            }
            System.out.println(way);
        }
        final long t0 = System.nanoTime();
        final StringBuilder steps = new StringBuilder();
        RouteChain.Config c = new RouteChain.Config();
        c.threads = Integer.getInteger("pkc.probe.threads", 2);
        c.windowWork = Long.getLong("pkc.chain.window", c.windowWork);
        c.greed = Double.parseDouble(System.getProperty("pkc.chain.greed", "" + c.greed));
        c.again = Double.parseDouble(System.getProperty("pkc.chain.again", "" + c.again));
        c.crowd = Double.parseDouble(System.getProperty("pkc.chain.crowd", "" + c.crowd));
        c.firstOnly = Boolean.getBoolean("pkc.chain.first");
        final double cpu = Double.parseDouble(System.getProperty("pkc.chain.cpu", "0"));
        final double cpuBefore = cpu();
        c.cancelled = () -> cpu > 0.0 ? cpu() - cpuBefore > cpu : System.nanoTime() - t0 > budget;
        c.onRoute = (keys, yaws) -> {
            double at = (System.nanoTime() - t0) / 1e9;
            res.first = res.found ? res.first : at;
            res.found = true;
            res.best = at;
            steps.append(String.format(Locale.ROOT, " [%d at %.1f s, cpu %.1f s]", keys.length, at, cpu() - cpuBefore));
            if (System.getProperty("pkc.chain.out") != null) {
                SwapBench.save(java.nio.file.Paths.get(System.getProperty("pkc.chain.out").replace("{label}", p.label) + "." + keys.length), keys, yaws);
            }
        };
        final int[][] shortKeys = new int[1][];
        final float[][] shortYaws = new float[1][];
        final long[] gained = new long[1];
        if (System.getProperty("pkc.chain.seams") != null) {
            final long rest = (long) (Double.parseDouble(System.getProperty("pkc.chain.seams")) * 1e9);
            RouteChainSeams.Config sc = new RouteChainSeams.Config();
            sc.cancelled = c.cancelled;
            sc.onRoute = (keys, yaws) -> {
                shortKeys[0] = keys;
                shortYaws[0] = yaws;
                gained[0] = System.nanoTime();
                steps.append(String.format(Locale.ROOT, " %d at %.1f s", keys.length, (System.nanoTime() - t0) / 1e9));
            };
            final RouteChainSeams seams = new RouteChainSeams(w0, p.timeline, start, p.goal, sc);
            final java.util.function.BiConsumer<int[], float[]> told = c.onRoute;
            c.onRoute = (keys, yaws) -> {
                told.accept(keys, yaws);
                if (seams.add(keys, yaws)) {
                    shortKeys[0] = keys;
                    shortYaws[0] = yaws;
                }
                gained[0] = System.nanoTime();
                while (System.nanoTime() - gained[0] < rest && seams.slice()) {
                    Thread.yield();
                }
            };
        }
        RouteChain.Result hit = new RouteChain(w0, p.timeline, start, p.goal, c).run();
        if (shortKeys[0] != null) {
            hit.keys = shortKeys[0];
            hit.yaws = shortYaws[0];
        }
        res.total = (System.nanoTime() - t0) / 1e9;
        res.note = steps + String.format(Locale.ROOT, " %d windows, %.1fM work", hit.windows, hit.work / 1e6) + (Boolean.getBoolean("pkc.chain.note") ? hit.note : "");
        if (hit.found()) {
            res.rows = new WaveRoute(w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(hit.keys, hit.yaws);
            res.found = res.rows != null;
            res.ticks = hit.keys.length;
            res.valid = res.found && p.replays(res.rows);
        }
        return res;
    }

    private static double cpu() {
        return ((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime() / 1.0e9;
    }
}

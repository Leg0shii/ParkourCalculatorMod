package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteAhead;
import de.legoshi.parkourcalc.core.routesearch.RouteMemory;

import java.util.Locale;

final class AheadBench {

    private AheadBench() {
    }

    private static final class Press {
        final StringBuilder steps = new StringBuilder();
        double best = Double.NaN;
        int ticks = -1;
        int[] keys;
        float[] yaws;
        double cpu;

        void report(String name) {
            System.out.println(String.format(Locale.ROOT, "AHEAD %-34s %3d ticks at %8.4f s, thread %.2f s |%s", name, ticks, best, cpu, steps));
        }
    }

    private static double cpu() {
        return ((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime() / 1e9;
    }

    private static Press press(RouteAhead ahead, RouteMemory.Request r, int threads, double seconds, int enough) throws InterruptedException {
        final Press out = new Press();
        final long t0 = System.nanoTime();
        double cpu = cpu();
        ahead.press(r, threads, () -> System.nanoTime() - t0 > seconds * 1e9 || out.ticks > 0 && out.ticks <= enough, () -> out.ticks, (keys, yaws) -> {
            if (out.ticks > 0 && keys.length >= out.ticks) return false;
            double at = (System.nanoTime() - t0) / 1e9;
            out.ticks = keys.length;
            out.keys = keys;
            out.yaws = yaws;
            out.best = at;
            out.steps.append(String.format(Locale.ROOT, " %d@%.3f", keys.length, at));
            return true;
        });
        out.cpu = cpu() - cpu;
        return out;
    }

    private static double kept() {
        for (int i = 0; i < 3; i++) System.gc();
        Runtime r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory()) / 1e6;
    }

    private static RouteBenchSuite.Result memory(RouteBenchSuite.Problem p, FastPlayer start, double seconds) throws Exception {
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        RouteAhead ahead = new RouteAhead(new RouteMemory());
        double empty = kept();
        double cpu = cpu();
        ahead.prepare(new RouteMemory.Request(w0, p.timeline, start, p.goal));
        for (int i = 1; i <= 4; i++) {
            Thread.sleep((long) (seconds * 250));
            System.out.println(String.format(Locale.ROOT, "AHEAD %s after %.0f s ahead: %.0f MB kept, thread %.1f s", p.label, seconds * i / 4, kept() - empty, cpu() - cpu));
        }
        ahead.close();
        Thread.sleep(500L);
        System.out.println(String.format(Locale.ROOT, "AHEAD %s closed: %.0f MB", p.label, kept() - empty));
        return new RouteBenchSuite.Result();
    }

    static RouteBenchSuite.Result run(RouteBenchSuite.Problem p, long budget) throws Exception {
        RouteBenchSuite.Result res = new RouteBenchSuite.Result();
        int threads = Integer.getInteger("pkc.probe.threads", 2);
        double seconds = budget / 1e9;
        double before = Double.parseDouble(System.getProperty("pkc.ahead.before", "3"));
        String parts = System.getProperty("pkc.ahead.parts", "first,second,ahead,later,earlier");
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        if (parts.equals("memory")) return memory(p, start, seconds);
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        RouteMemory.Request request = new RouteMemory.Request(w0, p.timeline, start, p.goal);
        RouteAhead memory = new RouteAhead(new RouteMemory());
        Press first = press(memory, request, threads, seconds, Integer.getInteger("pkc.ahead.enough", -1));
        first.report(p.label + " first press");
        int best = Integer.getInteger("pkc.ahead.best", first.ticks);
        if (parts.contains("second")) {
            press(memory, new RouteMemory.Request(w0, p.timeline, start, p.goal), threads, 1.0, first.ticks).report(p.label + " second press");
        }
        if (parts.contains("again")) {
            press(new RouteAhead(new RouteMemory()), request, threads, seconds, best).report(p.label + " fresh press, warm code");
        }
        if (parts.contains("ahead")) {
            RouteAhead fresh = new RouteAhead(new RouteMemory());
            fresh.prepare(new RouteMemory.Request(w0, p.timeline, start, p.goal));
            Thread.sleep((long) (before * 1000));
            press(fresh, request, threads, seconds, best).report(p.label + String.format(Locale.ROOT, " press after %.0f s ahead", before));
            fresh.close();
        }
        if (parts.contains("later") && first.keys != null) {
            for (int skip = 1; skip <= 4; skip += 3) {
                FastPlayer moved = start.copy();
                Movement189 movement = new Movement189(w0);
                java.util.Random random = new java.util.Random(skip);
                for (int i = 0; i < skip; i++) {
                    moved.yaw = first.yaws[i] + (float) (random.nextGaussian() * 0.5);
                    movement.world(p.timeline == null ? w0 : p.timeline[Math.min(i, p.timeline.length - 1)]);
                    movement.tick(moved, first.keys[i]);
                }
                FastWorld[] rest = p.timeline == null ? null : java.util.Arrays.copyOfRange(p.timeline, Math.min(skip, p.timeline.length - 1), p.timeline.length);
                RouteMemory.Request r = new RouteMemory.Request(rest == null ? w0 : rest[0], rest, moved, p.goal);
                press(new RouteAhead(new RouteMemory()), r, threads, seconds, first.ticks - skip).report(p.label + " start +" + skip + ", nothing known");
                press(memory, r, threads, seconds, first.ticks - skip).report(p.label + " start +" + skip + ", route known");
            }
        }
        if (parts.contains("goal") && first.keys != null) {
            de.legoshi.parkourcalc.core.sim.AABB g = p.goal.region();
            java.util.List<de.legoshi.parkourcalc.core.anglesolver.Constraint> box = new java.util.ArrayList<de.legoshi.parkourcalc.core.anglesolver.Constraint>();
            for (de.legoshi.parkourcalc.core.anglesolver.Constraint c : p.goal.constraints()) {
                double by = c.getField() == de.legoshi.parkourcalc.core.anglesolver.Constraint.Field.Y ? 0.0 : 0.25;
                double wide = c.isRange() ? c.getHi() - c.getLo() : 0.0;
                box.add(c.isRange() ? de.legoshi.parkourcalc.core.anglesolver.Constraint.range(c.getField(), c.getLo() + by * wide, c.getHi() - by * wide, true, true) : c.copy());
            }
            RouteMemory.Request r = new RouteMemory.Request(w0, p.timeline, start, new de.legoshi.parkourcalc.core.routesearch.ConstraintGoal(box, g.min.y));
            press(new RouteAhead(new RouteMemory()), r, threads, seconds, first.ticks).report(p.label + " half the goal, nothing known");
            press(memory, r, threads, seconds, first.ticks).report(p.label + " half the goal, route known");
        }
        res.found = first.ticks > 0;
        res.ticks = first.ticks;
        res.first = res.best = first.best;
        res.note = first.steps.toString();
        res.valid = first.keys != null;
        memory.close();
        return res;
    }
}

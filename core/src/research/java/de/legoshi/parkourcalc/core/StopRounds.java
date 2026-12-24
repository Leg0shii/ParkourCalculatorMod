package de.legoshi.parkourcalc.core;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class StopRounds {

    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    private StopRounds() {
    }

    static void run(ControllerBench.Rig rig, String name, int threads) throws Exception {
        String[] seconds = System.getProperty("pkc.ctl.stops").split(",");
        double window = Double.parseDouble(System.getProperty("pkc.ctl.after", "1.0"));
        long twice = Long.getLong("pkc.ctl.twiceMs", 0L);
        long again = Long.getLong("pkc.ctl.againMs", 0L);
        double anew = Double.parseDouble(System.getProperty("pkc.ctl.againFor", "4"));
        RouteSearchController c = rig.controller;
        Frames frames = new Frames();
        frames.start();
        Thread.sleep(1500L);
        System.out.println("IDLE " + frames.take());
        System.out.println(String.format(Locale.ROOT, "ROUND 0 heap %d MB", live()));
        for (int i = 0; i < seconds.length; i++) {
            if (i > 0) rig.undo();
            frames.take();
            long cpu0 = processCpu();
            long gc0 = gcMillis();
            Map<Long, long[]> before = usage();
            long t0 = System.nanoTime();
            c.search();
            long press = System.nanoTime() - t0;
            long end = t0 + (long) (Double.parseDouble(seconds[i]) * 1e9);
            Meter meter = new Meter(before);
            long pollMax = 0L;
            int most = 0;
            while (System.nanoTime() < end && c.isRunning()) {
                long p = System.nanoTime();
                c.poll();
                pollMax = Math.max(pollMax, System.nanoTime() - p);
                Thread.sleep(16L);
                most = Math.max(most, meter.sample());
            }
            double ran = (System.nanoTime() - t0) / 1e9;
            boolean own = !c.isRunning();
            String while_ = frames.take();
            double busy = (processCpu() - cpu0) / 1e9 / ran;
            long gc = gcMillis() - gc0;
            int ticks = c.improvingTicks();
            String mem = meter.text(ran);
            long s0 = System.nanoTime();
            c.cancel();
            long cancel = System.nanoTime() - s0;
            if (twice > 0L) {
                polls(c, twice, false);
                c.cancel();
            }
            if (again > 0L) {
                polls(c, again, false);
                String second = searchedAgain(rig, s0, anew);
                s0 = System.nanoTime();
                c.cancel();
                System.out.println(second);
            }
            double off = Double.NaN;
            double quiet = Double.NaN;
            Map<Long, Long> was = cpu();
            long at = System.nanoTime();
            List<String> late = new ArrayList<String>();
            String stack = "";
            Map<String, Integer> hot = new java.util.TreeMap<String, Integer>();
            while (System.nanoTime() - s0 < 15e9) {
                long p = System.nanoTime();
                c.poll();
                pollMax = Math.max(pollMax, System.nanoTime() - p);
                if (Double.isNaN(off) && !c.isRunning()) off = (System.nanoTime() - s0) / 1e9;
                Thread.sleep(16L);
                if (System.nanoTime() - at < 200_000_000L) continue;
                Map<Long, Long> now = cpu();
                if ((System.nanoTime() - s0) / 1e9 > 0.25) hot(hot);
                long used = 0L;
                StringBuilder who = new StringBuilder();
                for (Map.Entry<Long, Long> e : now.entrySet()) {
                    Long w = was.get(e.getKey());
                    long d = e.getValue() - (w == null ? 0L : w);
                    if (d < 5_000_000L) continue;
                    used += d;
                    who.append(' ').append(where(e.getKey()));
                }
                was = now;
                at = System.nanoTime();
                if (used < 10_000_000L && !Double.isNaN(off)) {
                    if (Double.isNaN(quiet)) quiet = (System.nanoTime() - s0) / 1e9;
                    if ((System.nanoTime() - s0) / 1e9 - quiet >= window) break;
                } else {
                    if (used >= 10_000_000L) {
                        late.add(String.format(Locale.ROOT, "%.1fs:%.2f", (System.nanoTime() - s0) / 1e9, used / 2e8));
                        if ((System.nanoTime() - s0) / 1e9 > 0.5) stack = who.toString();
                    }
                    quiet = Double.NaN;
                }
            }
            String after = frames.take();
            long heap = live();
            System.out.println(String.format(Locale.ROOT, "ROUND %d %s ran %.1f s%s ticks %d | press %.0f ms, poll max %.0f ms, cores %.2f, threads %d, gc %d ms | %s | frames %s", i + 1, name, ran,
                    own ? " (ended itself)" : "", ticks, press / 1e6, pollMax / 1e6, busy, most, gc, mem, while_));
            System.out.println(String.format(Locale.ROOT, "   STOP call %.0f ms, controller off %.2f s, threads quiet %.2f s, live %d %s, heap %d MB | frames %s", cancel / 1e6, off, quiet, alive().size(), names(), heap, after));
            if (ticks > 0) System.out.println("   TURNS " + ControllerBench.turns(rig.inputs.getRows(), c.insertedAt(), ticks).replaceAll("each .*\\| SCORE", "| SCORE"));
            if (!late.isEmpty()) System.out.println("   busy after stop " + late);
            for (Map.Entry<String, Integer> e : hot.entrySet()) System.out.println("   HOT " + e.getValue() + " " + e.getKey());
        }
        if (System.getProperty("pkc.ctl.dump") != null) dump(System.getProperty("pkc.ctl.dump"));
    }

    private static int polls(RouteSearchController c, long millis, boolean untilOver) throws Exception {
        long end = System.nanoTime() + millis * 1_000_000L;
        int most = 0;
        while (System.nanoTime() < end && !(untilOver && !c.isRunning())) {
            c.poll();
            most = Math.max(most, alive().size());
            Thread.sleep(16L);
        }
        return most;
    }

    private static String searchedAgain(ControllerBench.Rig rig, long stopped, double seconds) throws Exception {
        RouteSearchController c = rig.controller;
        polls(c, 5000L, true);
        rig.undo();
        double free = (System.nanoTime() - stopped) / 1e9;
        long t0 = System.nanoTime();
        c.search();
        double press = (System.nanoTime() - t0) / 1e6;
        boolean runs = c.isRunning();
        int most = polls(c, (long) (1000.0 * seconds), true);
        return String.format(Locale.ROOT, "   AGAIN free %.2f s after the stop, press %.0f ms, started %s, ran %.1f s, ticks %d, at most %d threads", free, press, runs, (System.nanoTime() - t0) / 1e9, c.improvingTicks(), most);
    }

    private static void dump(String path) throws Exception {
        ManagementFactory.newPlatformMXBeanProxy(ManagementFactory.getPlatformMBeanServer(), "com.sun.management:type=HotSpotDiagnostic",
                com.sun.management.HotSpotDiagnosticMXBean.class).dumpHeap(path, true);
    }

    private static List<Thread> alive() {
        List<Thread> out = new ArrayList<Thread>();
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            String n = t.getName();
            if (t.getThreadGroup() == null || t.getThreadGroup().getName().equals("system") || n.equals("main") || n.equals("frames") || n.startsWith("ctl-")) continue;
            out.add(t);
        }
        return out;
    }

    private static String names() {
        Map<String, Integer> count = new java.util.TreeMap<String, Integer>();
        for (Thread t : alive()) count.merge(t.getName().replaceAll("[0-9]+", "#"), 1, Integer::sum);
        return count.toString();
    }

    private static void hot(Map<String, Integer> hot) {
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            Thread t = e.getKey();
            if (t.getState() != Thread.State.RUNNABLE || t == Thread.currentThread() || t.getName().equals("frames")) continue;
            StringBuilder sb = new StringBuilder(t.getName().replaceAll("[0-9]+", "#"));
            int n = 0;
            for (StackTraceElement f : e.getValue()) {
                if (!f.getClassName().startsWith("de.legoshi") || n++ > 5) continue;
                sb.append(" < ").append(f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1)).append('.').append(f.getMethodName()).append(':').append(f.getLineNumber());
            }
            if (n > 0) hot.merge(sb.toString(), 1, Integer::sum);
        }
    }

    private static String where(long id) {
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            if (e.getKey().getId() != id) continue;
            StringBuilder sb = new StringBuilder("\n      " + e.getKey().getName());
            int n = 0;
            for (StackTraceElement f : e.getValue()) {
                if (!f.getClassName().startsWith("de.legoshi") || n++ > 9) continue;
                sb.append(" < ").append(f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1)).append('.').append(f.getMethodName()).append(':').append(f.getLineNumber());
            }
            return sb.toString();
        }
        return "gone";
    }

    private static Map<Long, Long> cpu() {
        Map<Long, Long> out = new HashMap<Long, Long>();
        for (Thread t : alive()) {
            long c = THREADS.getThreadCpuTime(t.getId());
            if (c >= 0L) out.put(t.getId(), c);
        }
        return out;
    }

    private static Map<Long, long[]> usage() {
        Map<Long, long[]> out = new HashMap<Long, long[]>();
        for (Thread t : alive()) out.put(t.getId(), new long[] {THREADS.getThreadCpuTime(t.getId()), THREADS.getThreadAllocatedBytes(t.getId())});
        return out;
    }

    private static final class Meter {
        private final Map<Long, long[]> before;
        private final Map<Long, long[]> now = new HashMap<Long, long[]>();
        private final Map<Long, String> names = new HashMap<Long, String>();

        Meter(Map<Long, long[]> before) {
            this.before = before;
        }

        int sample() {
            List<Thread> all = alive();
            for (Thread t : all) {
                long c = THREADS.getThreadCpuTime(t.getId());
                long a = THREADS.getThreadAllocatedBytes(t.getId());
                if (c < 0L || a < 0L) continue;
                now.put(t.getId(), new long[] {c, a});
                names.put(t.getId(), t.getName().replaceAll("[0-9]+", "#").replaceAll("-$", ""));
            }
            return all.size();
        }

        String text(double seconds) {
            Map<String, double[]> sums = new HashMap<String, double[]>();
            double bytes = 0.0;
            for (Map.Entry<Long, long[]> e : now.entrySet()) {
                long[] b = before.get(e.getKey());
                double[] s = sums.computeIfAbsent(names.get(e.getKey()), k -> new double[2]);
                s[0] += (e.getValue()[0] - (b == null ? 0L : b[0])) / 1e9;
                s[1] += (e.getValue()[1] - (b == null ? 0L : b[1])) / 1e6;
                bytes += (e.getValue()[1] - (b == null ? 0L : b[1])) / 1e6;
            }
            List<Map.Entry<String, double[]>> order = new ArrayList<Map.Entry<String, double[]>>(sums.entrySet());
            order.sort((x, y) -> Double.compare(y.getValue()[0], x.getValue()[0]));
            StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "alloc %.0f MB/s [", bytes / seconds));
            for (Map.Entry<String, double[]> e : order.subList(0, Math.min(12, order.size()))) {
                sb.append(String.format(Locale.ROOT, "%s %.1fs %.0fMB, ", e.getKey(), e.getValue()[0], e.getValue()[1]));
            }
            return sb.append(']').toString();
        }
    }

    private static long processCpu() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
    }

    private static long gcMillis() {
        long sum = 0L;
        for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) sum += Math.max(0L, b.getCollectionTime());
        return sum;
    }

    private static long live() {
        System.gc();
        System.gc();
        return (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20;
    }

    static final class Frames extends Thread {
        private final List<Double> times = Collections.synchronizedList(new ArrayList<Double>());
        volatile double sink;

        Frames() {
            super("frames");
            setDaemon(true);
        }

        @Override
        public void run() {
            double x = 1.0;
            while (true) {
                long t = System.nanoTime();
                for (int i = 0; i < 400_000; i++) x = Math.sqrt(x + i);
                sink = x;
                byte[][] some = new byte[64][];
                for (int i = 0; i < some.length; i++) some[i] = new byte[4096];
                sink += some[3][5];
                try {
                    Thread.sleep(4L);
                } catch (InterruptedException e) {
                    return;
                }
                times.add((System.nanoTime() - t) / 1e6);
            }
        }

        String take() {
            Double[] all;
            synchronized (times) {
                all = times.toArray(new Double[0]);
                times.clear();
            }
            if (all.length == 0) return "none";
            Arrays.sort(all);
            return String.format(Locale.ROOT, "median %.1f, 99%% %.0f, worst %.0f ms", all[all.length / 2], all[(int) (all.length * 0.99)], all[all.length - 1]);
        }
    }
}

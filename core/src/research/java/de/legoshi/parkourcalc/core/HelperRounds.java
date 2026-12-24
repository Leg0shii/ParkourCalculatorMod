package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.ui.InputRow;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.util.Locale;

final class HelperRounds {

    private HelperRounds() {
    }

    static void run(ControllerBench.Rig rig, String name) throws Exception {
        String[] rounds = System.getProperty("pkc.ctl.rounds").split(",");
        double seconds = Double.parseDouble(System.getProperty("pkc.ctl.at", "2.0"));
        RouteSearchController c = rig.controller;
        c.windowShown(false);
        if (RouteHelper.ON) {
            long t = System.nanoTime();
            while (!RouteHelper.isReady() && System.nanoTime() - t < 5e9) Thread.sleep(10L);
            Thread.sleep(Long.getLong("pkc.ctl.helperWaitMs", 0L));
        }
        for (int i = 0; i < rounds.length; i++) {
            if (i > 0) rig.undo();
            if (i > 0) Thread.sleep(Long.getLong("pkc.ctl.restMs", 0L));
            round(rig, name, i + 1, rounds[i], seconds);
        }
    }

    private static void round(ControllerBench.Rig rig, String name, int number, String what, double seconds) throws Exception {
        RouteSearchController c = rig.controller;
        StopRounds.Frames frames = new StopRounds.Frames();
        frames.start();
        long gc = cleaning();
        long cpu = cpu();
        long t0 = System.nanoTime();
        if (Boolean.getBoolean("pkc.ctl.span")) c.searchSpan(c.endIndex(), c.endIndex() - 1);
        else c.search();
        double press = (System.nanoTime() - t0) / 1e6;
        double longest = 0.0;
        double over = Double.NaN;
        double acted = Double.NaN;
        boolean remote = remote(c) != null;
        int first = 0;
        double firstAt = Double.NaN;
        int last = 0;
        double lastAt = Double.NaN;
        while (true) {
            long p = System.nanoTime();
            c.poll();
            longest = Math.max(longest, (System.nanoTime() - p) / 1e6);
            double at = (System.nanoTime() - t0) / 1e9;
            int live = c.isRunning() ? c.improvingTicks() : c.phase() == RouteSearchController.Phase.FOUND ? c.foundTicks() : 0;
            if (live > 0 && live != last) {
                if (first == 0) {
                    first = live;
                    firstAt = at;
                }
                last = live;
                lastAt = at;
            }
            if (Double.isNaN(acted) && at > seconds && c.isRunning()) {
                acted = at;
                if (what.equals("stop")) c.cancel();
                if (what.equals("kill") && RouteHelper.ON) kill();
                if (what.equals("change")) rig.inputs.get(0).setKeyActive(InputRow.Key.values()[0], !rig.inputs.get(0).isKeyActive(InputRow.Key.values()[0]));
            }
            if (!c.isRunning() && Double.isNaN(over)) over = at;
            if (!c.isRunning() && !c.checksLength() && !c.lookingForCalmer() || at > 60.0) break;
            Thread.sleep(8L);
        }
        frames.interrupt();
        boolean found = c.phase() == RouteSearchController.Phase.FOUND;
        System.out.println(String.format(Locale.ROOT, "ROUND %d %s %s | %s | first %d at %.2f s, best %d at %.2f s | acted %.2f, over %.2f, quiet %.2f s | press %.0f ms, longest poll %.0f ms, frames %s, cleaning %d ms, game %.1f core s | %s | choice %s, verdict %s",
                number, name, what, remote ? "own process" : "inside", first, firstAt, last, lastAt, acted, over, (System.nanoTime() - t0) / 1e9, press, longest,
                frames.take(), cleaning() - gc, (cpu() - cpu) / 1e9,
                found ? c.foundTicks() + " ticks, " + (rig.lands(c.insertedAt(), c.foundTicks()) ? "replay ok" : "REPLAY FAILED") : "not found: " + c.failure(),
                c.pathChoice() == null ? "-" : String.valueOf(c.pathChoice().count()), c.exactVerdict()));
        if (what.equals("change")) rig.inputs.get(0).setKeyActive(InputRow.Key.values()[0], !rig.inputs.get(0).isKeyActive(InputRow.Key.values()[0]));
    }

    private static Object remote(RouteSearchController c) throws Exception {
        Field f = RouteSearchController.class.getDeclaredField("remote");
        f.setAccessible(true);
        return f.get(c);
    }

    private static void kill() throws Exception {
        Field f = RouteHelper.class.getDeclaredField("current");
        f.setAccessible(true);
        Object helper = f.get(null);
        if (helper == null) return;
        Field p = RouteHelper.class.getDeclaredField("process");
        p.setAccessible(true);
        ((Process) p.get(helper)).destroy();
    }

    private static long cleaning() {
        long all = 0L;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) all += gc.getCollectionTime();
        return all;
    }

    private static long cpu() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
    }
}

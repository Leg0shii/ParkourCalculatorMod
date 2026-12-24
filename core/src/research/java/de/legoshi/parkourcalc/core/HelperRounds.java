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
        String[] places = System.getProperty("pkc.ctl.behind", "20").split(",");
        int behind = Integer.parseInt(places[(number - 1) % places.length]);
        int trims = Integer.getInteger("pkc.ctl.trims", Integer.getInteger("pkc.ctl.shorten", 0));
        while (trims > 0 && behind + trims < rig.inputs.size() && !stands(rig, rig.inputs.size() - behind)) behind++;
        int from = rig.inputs.size() - behind - trims;
        double[] was = trims > 0 ? place(rig, from) : null;
        if (trims > 0 && Boolean.getBoolean("pkc.ctl.anew")) c.recalculate(from, from + trims - 1);
        else if (trims > 0) c.shortenSpan(from, from + trims - 1);
        else if (Boolean.getBoolean("pkc.ctl.span")) c.searchSpan(c.endIndex(), c.endIndex() - 1);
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
        if (trims > 0) {
            double[] now = place(rig, from);
            System.out.println(String.format(Locale.ROOT, "  from %d with %d rows, rows %d, %d of them turn differently behind End, the last row is off by %.6f", from + 1, trims, rig.inputs.size(), c.ticksBack(),
                    Math.sqrt(Math.pow(now[0] - was[0], 2) + Math.pow(now[1] - was[1], 2) + Math.pow(now[2] - was[2], 2))));
            if (c.pathChoice() != null) {
                c.showPath(1);
                double[] longer = place(rig, from);
                System.out.println(String.format(Locale.ROOT, "  the longer one has %d ticks, the last row is off by %.6f", c.foundTicks(),
                        Math.sqrt(Math.pow(longer[0] - was[0], 2) + Math.pow(longer[1] - was[1], 2) + Math.pow(longer[2] - was[2], 2))));
            }
        }
        if (what.equals("change")) rig.inputs.get(0).setKeyActive(InputRow.Key.values()[0], !rig.inputs.get(0).isKeyActive(InputRow.Key.values()[0]));
    }

    private static boolean stands(ControllerBench.Rig rig, int row) {
        rig.model.restoreCheckpoint(rig.checkpoint(row));
        return de.legoshi.parkourcalc.core.routesearch.RouteProbe.read(rig.model).onGround;
    }

    private static double[] place(ControllerBench.Rig rig, int from) {
        rig.model.restoreCheckpoint(rig.checkpoint(from));
        for (int i = from; i < rig.inputs.size(); i++) {
            rig.model.setBlockPatches(rig.inputs.getBlockOverrides().patchesAtRow(i));
            rig.model.applyInput(rig.inputs.get(i));
            rig.model.tick();
        }
        de.legoshi.parkourcalc.core.sim.Vec3dCore at = rig.model.getCurrentPosition();
        return new double[] {at.x, at.y, at.z};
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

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
        start.follows = !"false".equals(System.getProperty("pkc.chain.follows"));
        start.facing = start.yaw;
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        FastWorld w0 = p.timeline != null ? p.timeline[0] : p.world;
        if (Boolean.getBoolean("pkc.chain.hand")) {
            System.out.println("HAND " + p.label + way(p, p.reference, p.target > 0 ? p.target : p.reference.size()));
        }
        for (String state : System.getProperty("pkc.run.states", "").split(";")) {
            if (!state.isEmpty()) {
                String[] q = state.split(",");
                FastPlayer at = start.copy();
                at.posX = Double.parseDouble(q[0]);
                at.posY = Double.parseDouble(q[1]);
                at.posZ = Double.parseDouble(q[2]);
                at.minX = at.posX - 0.30000001192092896;
                at.maxX = at.posX + 0.30000001192092896;
                at.minZ = at.posZ - 0.30000001192092896;
                at.maxZ = at.posZ + 0.30000001192092896;
                at.minY = at.posY;
                at.maxY = at.posY + 1.7999999523162842;
                at.motionX = Double.parseDouble(q[3]);
                at.motionY = -0.0784000015258789;
                at.motionZ = Double.parseDouble(q[4]);
                at.onGround = q.length < 7;
                de.legoshi.parkourcalc.core.routesearch.RunProbe.run(p.world, p.timeline, at, Integer.parseInt(q[5]), p.goal, System.getProperty("pkc.chain.runTo", ""));
            }
        }
        if (Boolean.getBoolean("pkc.chain.grabs")) {
            de.legoshi.parkourcalc.core.routesearch.GrabProbe.run(p.world, start, p.goal);
        }
        for (String file : System.getProperty("pkc.chain.list", "").split(",")) {
            if (!file.isEmpty()) {
                System.out.println("LIST " + file + listed(p, start, file));
            }
        }
        final long t0 = System.nanoTime();
        final StringBuilder steps = new StringBuilder();
        RouteChain.Config c = new RouteChain.Config();
        c.crowded = () -> Boolean.getBoolean("pkc.chain.crowded");
        c.threads = Integer.getInteger("pkc.probe.threads", 2);
        c.windowWork = Long.getLong("pkc.chain.window", c.windowWork);
        c.greed = Double.parseDouble(System.getProperty("pkc.chain.greed", "" + c.greed));
        c.again = Double.parseDouble(System.getProperty("pkc.chain.again", "" + c.again));
        c.crowd = Double.parseDouble(System.getProperty("pkc.chain.crowd", "" + c.crowd));
        c.firstOnly = Boolean.getBoolean("pkc.chain.first");
        final double cpu = Double.parseDouble(System.getProperty("pkc.chain.cpu", "0"));
        final double cpuBefore = cpu();
        c.cancelled = () -> cpu > 0.0 ? cpu() - cpuBefore > cpu : System.nanoTime() - t0 > budget;
        final int[] told = {Integer.MAX_VALUE};
        c.onRoute = (keys, yaws) -> {
            if (keys.length >= told[0]) {
                return;
            }
            told[0] = keys.length;
            double at = (System.nanoTime() - t0) / 1e9;
            res.first = res.found ? res.first : at;
            res.found = true;
            res.best = at;
            long t1 = System.nanoTime();
            boolean turns = new WaveRoute(w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(keys, start.follows ? FacingTurn.followed(start.yaw, yaws) : yaws) != null;
            steps.append(String.format(Locale.ROOT, " turns %b in %.2f s", turns, (System.nanoTime() - t1) / 1e9));
            steps.append(String.format(Locale.ROOT, " [%d at %.1f s, cpu %.1f s]", keys.length, at, cpu() - cpuBefore));
            if (System.getProperty("pkc.chain.out") != null) {
                SwapBench.save(java.nio.file.Paths.get(System.getProperty("pkc.chain.out").replace("{label}", p.label) + "." + keys.length), keys, start.follows ? FacingTurn.followed(start.yaw, yaws) : yaws);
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
            final java.util.function.BiConsumer<int[], float[]> before = c.onRoute;
            c.onRoute = (keys, yaws) -> {
                before.accept(keys, yaws);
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
        if (System.getProperty("pkc.chain.cross") != null) {
            final double[] box = {p.goal.region().min.x, p.goal.region().max.x, p.goal.region().min.z, p.goal.region().max.z, p.goal.region().min.y};
            de.legoshi.parkourcalc.core.routesearch.RouteCross cross = new de.legoshi.parkourcalc.core.routesearch.RouteCross(
                    t -> p.timeline == null ? p.world : p.timeline[Math.min(t, p.timeline.length - 1)], start,
                    way -> way.ends(box), () -> System.nanoTime() - t0 > budget);
            try {
                for (String file : System.getProperty("pkc.chain.cross").split(",")) {
                    java.util.List<String> text = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(file), java.nio.charset.StandardCharsets.UTF_8);
                    int[] keys = new int[text.size()];
                    float[] yaws = new float[text.size()];
                    for (int i = 0; i < keys.length; i++) {
                        String[] q = text.get(i).trim().split(" ");
                        keys[i] = Character.isDigit(q[0].charAt(0)) ? Integer.parseInt(q[0]) : SwapBench.keys(text.get(i).substring(0, text.get(i).indexOf(' ')));
                        yaws[i] = Float.parseFloat(q[q.length - 1]);
                    }
                    if (file.contains(".head")) {
                        cross.head(keys, yaws);
                    }
                    boolean shorter = !file.contains(".head") && cross.add(keys, yaws);
                    System.out.println("CROSS " + file + " " + keys.length + " " + shorter);
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            int before = Integer.MAX_VALUE;
            do {
                if (cross.best() != null && cross.best().ticks() < before) {
                    before = cross.best().ticks();
                    System.out.println(String.format(Locale.ROOT, "CROSS best %d at %.1f s, %s", before, (System.nanoTime() - t0) / 1e9, cross.note()));
                    if (System.getProperty("pkc.chain.out") != null) {
                        SwapBench.save(java.nio.file.Paths.get(System.getProperty("pkc.chain.out") + "." + before), cross.best().keys, cross.best().yaws);
                    }
                }
            } while (cross.step());
            System.out.println("CROSS end " + cross.note());
            return res;
        }
        if (System.getProperty("pkc.chain.turns") != null) {
            for (String file : System.getProperty("pkc.chain.turns").split(",")) {
                try {
                    java.util.List<String> text = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(file), java.nio.charset.StandardCharsets.UTF_8);
                    int[] keys = new int[text.size()];
                    float[] yaws = new float[text.size()];
                    for (int i = 0; i < keys.length; i++) {
                        int gap = text.get(i).indexOf(' ');
                        keys[i] = SwapBench.keys(text.get(i).substring(0, gap));
                        yaws[i] = Float.parseFloat(text.get(i).substring(gap + 1));
                    }
                    long t1 = System.nanoTime();
                    boolean turns = new WaveRoute(w0, p.start, p.goal, p.field, new InputRow()).timeline(p.timeline).rows(keys, yaws) != null;
                    System.out.println("TURNS " + file + " " + turns + String.format(Locale.ROOT, " %.2f s", (System.nanoTime() - t1) / 1e9));
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
            return res;
        }
        RouteChain chain = new RouteChain(w0, p.timeline, start, p.goal, c);
        if (System.getProperty("pkc.chain.given") != null) {
            try {
                java.util.List<String> text = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(System.getProperty("pkc.chain.given")), java.nio.charset.StandardCharsets.UTF_8);
                int[] keys = new int[text.size()];
                float[] yaws = new float[text.size()];
                for (int i = 0; i < keys.length; i++) {
                    int gap = text.get(i).indexOf(' ');
                    keys[i] = SwapBench.keys(text.get(i).substring(0, gap));
                    yaws[i] = Float.parseFloat(text.get(i).substring(gap + 1));
                }
                chain.shorten(keys, yaws);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
        RouteChain.Result hit = chain.run();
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
            if (res.found && Boolean.getBoolean("pkc.chain.hand")) {
                System.out.println("FOUND " + p.label + way(p, res.rows, hit.keys.length));
            }
        }
        return res;
    }

    private static String way(RouteBenchSuite.Problem p, java.util.List<InputRow> rows, int ticks) {
        FastSimulator sim = p.newSim();
        sim.restoreCheckpoint(p.start);
        StringBuilder way = new StringBuilder();
        boolean ground = true;
        for (int i = 0; i < Math.min(ticks, rows.size()); i++) {
            sim.applyInput(rows.get(i));
            sim.tick();
            FastPlayer at = sim.player();
            if (at.onGround != ground) {
                way.append(String.format(Locale.ROOT, "%n  %d %s (%.2f %.2f %.2f) v %.3f %.3f = %.3f", i + 1, at.onGround ? "land" : "off ", at.posX, at.posY, at.posZ, at.motionX, at.motionZ, Math.hypot(at.motionX, at.motionZ)));
            }
            ground = at.onGround;
        }
        return way.toString();
    }

    private static String listed(RouteBenchSuite.Problem p, FastPlayer start, String file) {
        java.util.List<String> text;
        try {
            text = java.nio.file.Files.readAllLines(java.nio.file.Paths.get(file), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        FastPlayer at = start.copy();
        FastWorld first = p.timeline == null ? p.world : p.timeline[0];
        Movement189 movement = Movement189.on(first);
        StringBuilder way = new StringBuilder();
        boolean ground = at.onGround;
        for (int t = 0; t < text.size(); t++) {
            String[] q = text.get(t).trim().split(" ");
            at.yaw = Float.parseFloat(q[q.length - 1]);
            movement.world(p.timeline == null ? p.world : p.timeline[Math.min(t, p.timeline.length - 1)]);
            movement.tick(at, Character.isDigit(q[0].charAt(0)) ? Integer.parseInt(q[0]) : SwapBench.keys(text.get(t).substring(0, text.get(t).indexOf(' '))));
            if (t + 1 == Integer.getInteger("pkc.chain.runFrom", 0)) {
                de.legoshi.parkourcalc.core.routesearch.RunProbe.run(p.world, p.timeline, at, t + 1, p.goal, System.getProperty("pkc.chain.runTo", ""));
            }
            if (t + 1 >= Integer.getInteger("pkc.chain.listFrom", Integer.MAX_VALUE) && t < Integer.getInteger("pkc.chain.listTo", 0)) {
                way.append(String.format(Locale.ROOT, "%n    %d %s (%.3f %.3f %.3f) v %.3f %.3f %.3f%s%s", t + 1, text.get(t), at.posX, at.posY, at.posZ, at.motionX, at.motionY, at.motionZ, at.collidedHorizontally ? " wall" : "", at.onGround ? " ground" : ""));
            }
            if (at.onGround != ground) {
                way.append(String.format(Locale.ROOT, "%n  %d %s (%.2f %.2f %.2f) v %.3f %.3f = %.3f", t + 1, at.onGround ? "land" : "off ", at.posX, at.posY, at.posZ, at.motionX, at.motionZ, Math.hypot(at.motionX, at.motionZ)));
            }
            ground = at.onGround;
        }
        return way.append(String.format(Locale.ROOT, "%n  %d ends (%.2f %.2f %.2f)", text.size(), at.posX, at.posY, at.posZ)).toString();
    }

    private static double cpu() {
        return ((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime() / 1.0e9;
    }
}

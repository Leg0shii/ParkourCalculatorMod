package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteJointProbe;
import de.legoshi.parkourcalc.core.routesearch.RouteJointRows;
import de.legoshi.parkourcalc.core.save.SaveFile;
import de.legoshi.parkourcalc.core.save.SaveIO;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

public final class RouteJointSweep {

    private static final boolean STUCK = Boolean.getBoolean("pkc.joint.stuck");
    private static final boolean LANDING = Boolean.getBoolean("pkc.joint.landing");
    private static final boolean ONE = Boolean.getBoolean("pkc.joint.one");

    private static final int INNER = Integer.getInteger("pkc.joint.inner", 0);
    private static final int ORDER = Integer.getInteger("pkc.joint.order", 0);
    private static final String ASK = System.getProperty("pkc.joint.ask");
    private static final String DUMP = System.getProperty("pkc.joint.dump");
    private static final String FEED = System.getProperty("pkc.joint.feed");
    private static final int DRIP = Integer.getInteger("pkc.joint.drip", 0);

    private RouteJointSweep() {
    }

    public static void main(String[] args) throws Exception {
        Path rows = Paths.get(args[1]);
        long most = (long) (Double.parseDouble(args[2]) * 1.0e9);
        String only = args.length > 3 ? args[3] : ".*";
        ExecutorService threads = Executors.newFixedThreadPool(Integer.getInteger("pkc.joint.threads", 3));
        String loaded = "";
        SaveFile tas = null;
        FastWorld base = null;
        List<FastParityRun.OverrideRow> overrides = null;
        List<String> lines = new ArrayList<String>(Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8));
        lines.removeIf(l -> l.startsWith("#") || l.split("\t").length < 5 || !l.split("\t")[0].matches(only));
        lines.sort((a, b) -> group(a).compareTo(group(b)));
        for (String line : lines) {
            String[] c = line.split("\t");
            List<Path> files = new ArrayList<Path>();
            try (DirectoryStream<Path> all = Files.newDirectoryStream(rows, c[0] + "-*")) {
                for (Path p : all) {
                    files.add(p);
                }
            }
            if (files.isEmpty()) {
                continue;
            }
            files.sort((a, b) -> a.compareTo(b));
            if (!group(line).equals(loaded)) {
                loaded = group(line);
                tas = SaveIO.parseSafe(new String(Files.readAllBytes(Paths.get(c[2])), StandardCharsets.UTF_8));
                base = FastParityRun.loadWorld(Paths.get(c[3]));
                overrides = FastParityRun.loadOverrides(c[4]);
            }
            String[] f = (c[0] + " " + c[1]).trim().split("\\s+");
            RouteBenchSuite.Problem p = RouteBenchSuite.problem(tas, base, overrides, f, 1);
            threads.execute(() -> {
                try {
                    one(p, c[0], files, most);
                } catch (Throwable e) {
                    System.out.println(c[0] + " FAILED " + e);
                }
            });
        }
        threads.shutdown();
        threads.awaitTermination(10, TimeUnit.MINUTES);
    }

    private static String group(String line) {
        String[] c = line.split("\t");
        return c[2] + c[3] + c[4];
    }

    private static void one(RouteBenchSuite.Problem p, String name, List<Path> files, long most) throws Exception {
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        start.speed = 0;
        start.slowness = 0;
        start.jumpBoost = 0;
        ThreadMXBean clock = ManagementFactory.getThreadMXBean();
        long began = INNER > 0 ? System.nanoTime() : clock.getCurrentThreadCpuTime();
        RouteJointRows pool = new RouteJointRows(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start, p.goal, () -> (INNER > 0 ? System.nanoTime() : clock.getCurrentThreadCpuTime()) - began > most);
        int[] best = {Integer.MAX_VALUE};
        List<int[]> known = new ArrayList<int[]>();
        List<float[]> turns = new ArrayList<float[]>();
        List<int[]> parts = new ArrayList<int[]>();
        List<float[]> partTurns = new ArrayList<float[]>();
        for (Path file : files) {
            List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
            int[] keys = new int[rows.size()];
            float[] yaws = new float[keys.length];
            for (int t = 0; t < keys.length; t++) {
                int gap = rows.get(t).indexOf(' ');
                String pressed = rows.get(t).substring(0, gap);
                keys[t] = !pressed.isEmpty() && Character.isDigit(pressed.charAt(0)) ? Integer.parseInt(pressed) : SwapBench.keys(pressed);
                yaws[t] = Float.parseFloat(rows.get(t).substring(gap + 1));
            }
            boolean part = file.getFileName().toString().matches(".*(head|part).*");
            int there = part ? -1 : RouteJointFeed.arrives(p.world, p.timeline, start, keys, yaws, p.goal);
            if (there > 0 && there < keys.length) {
                System.out.println("CUT " + file.getFileName() + " " + keys.length + " to " + there);
                keys = java.util.Arrays.copyOf(keys, there);
                yaws = java.util.Arrays.copyOf(yaws, there);
            }
            (part ? parts : known).add(keys);
            (part ? partTurns : turns).add(yaws);
        }
        if (DUMP != null) {
            for (int i = 0; i < known.size(); i++) {
                RouteJointFeed.write(Paths.get(DUMP), start, known.get(i), turns.get(i));
            }
            for (int i = 0; i < parts.size(); i++) {
                RouteJointFeed.write(Paths.get(DUMP), start, parts.get(i), partTurns.get(i));
            }
            return;
        }
        if (LANDING) {
            for (int i = 0; i < known.size(); i++) {
                long until = System.nanoTime() + 2000000000L;
                RouteJointRows one = new RouteJointRows(p.timeline != null ? p.timeline[0] : p.world, p.timeline, start, p.goal, () -> System.nanoTime() > until);
                String said = RouteJointProbe.lands(one, p.goal, known.get(i), turns.get(i));
                System.out.println("HOLD " + name + " " + known.get(i).length + " " + i + " " + said);
                if (!said.startsWith("LANDS")) {
                    System.out.println("REAL " + name + " " + known.get(i).length + " " + i + RouteJointProbe.real(one, known.get(i), turns.get(i)));
                }
            }
            return;
        }
        int shortest = Integer.MAX_VALUE;
        for (int[] keys : known) {
            shortest = Math.min(shortest, keys.length);
        }
        int alone = -1;
        for (int i = 0; ONE && i < known.size(); i++) {
            int n = known.get(i).length;
            if (n > shortest && n <= 1.2 * shortest && (alone < 0 || n > known.get(alone).length)) {
                alone = i;
            }
        }
        if (ONE && alone < 0) {
            return;
        }
        BiConsumer<int[], float[]> found = (k, y) -> {
            synchronized (best) {
                best[0] = Math.min(best[0], k.length);
            }
            SwapBench.save(Paths.get(System.getProperty("pkc.joint.out", "/tmp/joint/sweep") + "/" + name + "-" + k.length), k, y);
            pool.add(k, y, true);
        };
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < parts.size() + known.size(); i++) {
            if (!ONE || i - parts.size() == alone) {
                order.add(i);
            }
        }
        if (ORDER != 0) {
            Collections.shuffle(order, new Random(ORDER));
        }
        for (int i : order) {
            boolean part = i < parts.size();
            int at = part ? i : i - parts.size();
            pool.add((part ? parts : known).get(at), (part ? partTurns : turns).get(at), !part);
            best[0] = part ? best[0] : Math.min(best[0], known.get(at).length);
            long until = System.nanoTime() + 1000000L * DRIP;
            while (System.nanoTime() < until && pool.slice(found)) {
                continue;
            }
        }
        if (FEED != null) {
            List<double[]> spots = new ArrayList<double[]>();
            for (int i : order) {
                if (i >= parts.size()) {
                    spots.addAll(RouteJointFeed.spots(p.timeline != null ? p.timeline[0] : p.world, start, known.get(i - parts.size()), turns.get(i - parts.size())));
                }
            }
            RouteJointFeed.feed(Paths.get(FEED), p.timeline != null ? p.timeline[0] : p.world, start, spots, p.goal, pool);
        }
        int first = ONE ? known.get(alone).length : shortest;
        List<Thread> helpers = new ArrayList<Thread>();
        for (int i = 0; i < INNER; i++) {
            Thread helper = new Thread(() -> {
                while (pool.slice(found) || pool.busy() && System.nanoTime() - began < most) {
                    Thread.yield();
                }
            });
            helpers.add(helper);
            helper.start();
        }
        for (Thread helper : helpers) {
            helper.join();
        }
        while (pool.slice(found)) {
            continue;
        }
        String note = pool.note();
        for (int i = 0; i < known.size() && STUCK; i++) {
            System.out.println(RouteJointProbe.stuck(pool, name, known.get(i), turns.get(i)));
        }
        if (ONE && best[0] > shortest) {
            for (int[] keys : known) {
                if (keys.length == shortest) {
                    System.out.println(RouteJointProbe.lacks(pool, name + " " + best[0] + " over " + shortest, keys, turns.get(known.indexOf(keys))));
                    break;
                }
            }
        }
        System.out.println(RouteJointProbe.wrongs(pool, known, turns) + " " + name);
        if (ASK != null) {
            List<String> rows = Files.readAllLines(Paths.get(ASK), StandardCharsets.UTF_8);
            int[] keys = new int[rows.size()];
            float[] yaws = new float[keys.length];
            for (int t = 0; t < keys.length; t++) {
                String row = rows.get(t);
                keys[t] = Character.isDigit(row.charAt(0)) ? Integer.parseInt(row.substring(0, row.indexOf(' '))) : SwapBench.keys(row.substring(0, row.indexOf(' ')));
                yaws[t] = Float.parseFloat(row.substring(row.indexOf(' ') + 1));
            }
            if (Boolean.getBoolean("pkc.joint.askStuck")) {
                System.out.println(RouteJointProbe.stuck(pool, name + " asked", keys, yaws));
            }
            System.out.println(RouteJointProbe.lacks(pool, name + " asked", keys, yaws));
        }
        System.out.println(String.format(Locale.ROOT, "%s %s %d %d of %d %s", best[0] < first ? "SHORTER" : "same", name, first, best[0], shortest, note));
    }
}

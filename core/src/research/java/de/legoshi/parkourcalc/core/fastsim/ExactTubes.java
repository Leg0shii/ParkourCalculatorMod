package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ExactTubes {

    private static final int LEAST = 6;
    private static final int BEHIND = 30;

    private static final class Job {
        final String name;
        final String[] world;
        final List<String> rows;
        final String base;

        Job(String name, String[] world, List<String> rows, String base) {
            this.name = name;
            this.world = world;
            this.rows = rows;
            this.base = base;
        }
    }

    private final Deque<Job> open = new ArrayDeque<Job>();
    private final Map<String, Integer> best = new HashMap<String, Integer>();
    private final Set<String> done = new HashSet<String>();
    private final Path answers;
    private final Path out;
    private final double[] tubes;
    private final int[] wides;
    private final boolean[] pairs;
    private final double each;
    private final long end;
    private int busy;

    private ExactTubes(Path out, int[] wides, boolean[] pairs, double[] tubes, double each, double total) throws Exception {
        this.out = out;
        this.tubes = tubes;
        this.wides = wides;
        this.pairs = pairs;
        this.each = each;
        end = System.nanoTime() + (long) (total * 1e9);
        Files.createDirectories(out);
        answers = out.resolve("tubes.answers");
        if (Files.exists(answers)) for (String line : Files.readAllLines(answers, StandardCharsets.UTF_8)) done.add(plain(line.split("\t")[0]));
    }

    private static RouteBenchSuite.Problem load(String[] world) throws Exception {
        synchronized (ExactTubes.class) {
            Path segment = Files.createTempFile("tubes", ".seg");
            Files.write(segment, (world[0] + " " + world[1]).getBytes(StandardCharsets.UTF_8));
            System.setProperty("pkc.suite.segments", segment.toString());
            System.setProperty("pkc.probe.tas", world[2]);
            System.setProperty("pkc.probe.world", world[3]);
            System.setProperty("pkc.probe.overrides", world.length > 4 ? world[4] : "");
            RouteBenchSuite.Problem p = ProofMain.load();
            Files.delete(segment);
            return p;
        }
    }

    private String key(Job job, int k, int at) {
        int to = Math.min(job.rows.size(), at + wides[k] + BEHIND);
        return String.format(Locale.ROOT, "%s %dx%.2f %d of %d %08x", job.name, wides[k], tubes[k], at, job.rows.size(), job.rows.subList(0, to).hashCode());
    }

    private synchronized void tell(String key, String said, String base) throws Exception {
        String line = key + "\t" + said + "\t" + base;
        System.out.println("TUBE " + line.replace('\t', ' '));
        done.add(plain(key));
        Files.write(answers, (line + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private synchronized Job next() throws InterruptedException {
        while (open.isEmpty() && busy > 0 && System.nanoTime() < end) wait(500);
        if (open.isEmpty() || System.nanoTime() > end - 5e9) return null;
        busy++;
        return open.poll();
    }

    private synchronized void ready(Job more, Job later) {
        busy--;
        if (more != null) open.addFirst(more);
        if (later != null) open.addLast(later);
        notifyAll();
    }

    private static String plain(String key) {
        return key.replaceAll(" of [0-9]+ ", " ");
    }

    private synchronized boolean known(String key) {
        return done.contains(plain(key));
    }

    private synchronized void shorter(Job job, int ticks) throws Exception {
        Path file = out.resolve(job.name + "-" + ticks + "-" + String.format("%08x", job.rows.hashCode()) + ".route");
        Files.write(file, job.rows, StandardCharsets.UTF_8);
        Integer had = best.get(job.name);
        if (had != null && had <= ticks) return;
        best.put(job.name, ticks);
        System.out.println("BEST " + job.name + " " + ticks + " from " + job.base + " " + file);
    }

    private void work() {
        try {
            while (true) {
                Job job = next();
                if (job == null) return;
                Job more = null;
                try {
                    more = ask(job);
                } catch (Exception e) {
                    System.out.println("TUBE " + job.name + " FAILED " + e);
                    e.printStackTrace(System.out);
                }
                ready(more, null);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Job ask(Job job) throws Exception {
        RouteBenchSuite.Problem p = null;
        List<FastPlayer> path = null;
        for (int k = 0; k < tubes.length; k++) {
            int step = Math.max(1, wides[k] / 2);
            if (pairs[k]) {
                for (int at = 0; at < job.rows.size() - wides[k]; at += step) {
                    for (int other = at + wides[k] + step; other < job.rows.size() - LEAST; other += step) {
                        String key = String.format(Locale.ROOT, "%s 2x%dx%.2f %d+%d of %d %08x", job.name, wides[k], tubes[k], at, other, job.rows.size(), job.rows.hashCode());
                        if (known(key)) continue;
                        double left = (end - System.nanoTime()) / 1e9;
                        if (left < Math.min(10.0, each)) return null;
                        if (p == null) {
                            p = load(job.world);
                            path = way(p, job.rows);
                        }
                        String[] said = new String[1];
                        long since = System.nanoTime();
                        List<String> rows = ExactLandPieces.pair(p, path, job.rows, new int[] {at, other}, wides[k], tubes[k], Math.min(each, left), said);
                        Job next = heard(job, p, key, rows, said[0], since, left);
                        if (next != null) return next;
                    }
                }
                continue;
            }
            for (int at = 0; at == 0 || at < job.rows.size() - LEAST && wides[k] < job.rows.size(); at += step) {
                String key = key(job, k, at);
                if (known(key)) continue;
                double left = (end - System.nanoTime()) / 1e9;
                if (left < Math.min(10.0, each)) return null;
                if (p == null) {
                    p = load(job.world);
                    path = way(p, job.rows);
                }
                long since = System.nanoTime();
                String[] said = new String[1];
                List<String> rows = ExactLandPieces.ask(p, path, job.rows, at, wides[k], tubes[k], Math.min(each, left), said);
                Job next = heard(job, p, key, rows, said[0], since, left);
                if (next != null) return next;
            }
        }
        return null;
    }

    private Job heard(Job job, RouteBenchSuite.Problem p, String key, List<String> rows, String said, long since, double left) throws Exception {
        String took = String.format(Locale.ROOT, " %.0fs", (System.nanoTime() - since) / 1e9);
        if (rows == null) {
            if (!"cut".equals(said) || left >= each) tell(key, said + took, job.base);
            return null;
        }
        List<FastPlayer> found = way(p, rows);
        FastPlayer last = found.get(found.size() - 1);
        ProofSearch.Goal goal = ProofMain.problem(p, 1).goal;
        boolean lands = goal.possible(new ProofNode(0, last.posY, 0.0, last.onGround, 0, 0, ProofSet.point(last.posX, last.posZ, 0.0, 0.0)), last.posY, last.posY);
        tell(key, (lands ? "SHORTER " + rows.size() : "replay failed") + took, job.base);
        if (!lands) return null;
        Job next = new Job(job.name, job.world, rows, job.base);
        shorter(next, rows.size());
        return next;
    }

    private static List<FastPlayer> way(RouteBenchSuite.Problem p, List<String> rows) throws Exception {
        Path file = Files.createTempFile("tubes", ".route");
        Files.write(file, rows, StandardCharsets.UTF_8);
        List<FastPlayer> path = ProofMain.route(p, file.toString());
        Files.delete(file);
        return path;
    }

    private void earlier(Map<String, String[]> worlds) throws Exception {
        List<Path> files = new ArrayList<Path>();
        try (DirectoryStream<Path> found = Files.newDirectoryStream(out, "*.route")) {
            for (Path file : found) files.add(file);
        }
        Collections.sort(files);
        for (Path file : files) {
            String name = file.getFileName().toString();
            String[] world = null;
            String of = null;
            for (Map.Entry<String, String[]> w : worlds.entrySet()) if (name.startsWith(w.getKey() + "-")) {
                world = w.getValue();
                of = w.getKey();
            }
            if (world == null) continue;
            List<String> rows = Files.readAllLines(file, StandardCharsets.UTF_8);
            best.merge(of, rows.size(), Math::min);
            open.addFirst(new Job(of, world, rows, name));
        }
    }

    public static void main(String[] args) throws Exception {
        String[] sizes = args[1].split(",");
        double[] tubes = new double[sizes.length];
        int[] wides = new int[sizes.length];
        boolean[] pairs = new boolean[sizes.length];
        for (int i = 0; i < tubes.length; i++) {
            pairs[i] = sizes[i].startsWith("2x");
            if (pairs[i]) sizes[i] = sizes[i].substring(2);
            wides[i] = Integer.parseInt(sizes[i].split("x")[0]);
            tubes[i] = Double.parseDouble(sizes[i].split("x")[1]);
        }
        ExactTubes all = new ExactTubes(Paths.get(args[5]), wides, pairs, tubes, Double.parseDouble(args[2]), Double.parseDouble(args[3]));
        Path list = Paths.get(args[0]).toAbsolutePath();
        Map<String, String[]> worlds = new HashMap<String, String[]>();
        for (String line : Files.readAllLines(list, StandardCharsets.UTF_8)) {
            if (line.trim().isEmpty()) continue;
            String[] f = line.split("\t");
            String[] world = new String[f.length - 1];
            world[0] = f[0];
            System.arraycopy(f, 2, world, 1, f.length - 2);
            for (int i = 2; i < world.length; i++) if (!world[i].isEmpty()) world[i] = list.getParent().resolve(world[i]).toString();
            List<String> rows = new ArrayList<String>();
            for (String row : Files.readAllLines(list.getParent().resolve(f[1]), StandardCharsets.UTF_8)) if (!row.trim().isEmpty()) rows.add(row.trim());
            all.best.merge(f[0], rows.size(), Math::min);
            all.open.add(new Job(f[0], world, rows, Paths.get(f[1]).getFileName().toString()));
            worlds.put(f[0], world);
        }
        all.earlier(worlds);
        List<Thread> threads = new ArrayList<Thread>();
        for (int i = 0; i < Integer.parseInt(args[4]); i++) {
            Thread t = new Thread(all::work, "route tube " + i);
            t.start();
            threads.add(t);
        }
        for (Thread t : threads) t.join();
        System.out.println("TUBES open " + all.open.size() + " answered " + all.done.size() + " best " + all.best);
    }
}

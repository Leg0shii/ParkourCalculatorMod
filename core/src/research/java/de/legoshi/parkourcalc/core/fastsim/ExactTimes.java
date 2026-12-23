package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ExactTimes {

    private static final double ALIKE = 1.0e-3;
    private static final int NEAR = Integer.getInteger("pkc.times.near", 3);
    private static final int EARLY = Integer.getInteger("pkc.times.early", 0);

    private static final class Timing {
        final List<FastPlayer> path;
        final String name;

        Timing(List<FastPlayer> path, String name) {
            this.path = path;
            this.name = name;
        }
    }

    private final RouteBenchSuite.Problem problem;
    private final double tube;
    private final double tall;
    private final double each;
    private final long end;
    private final String out;
    private final Deque<Timing> open = new ArrayDeque<Timing>();
    private final Set<String> asked = new HashSet<String>();
    private boolean found;

    private ExactTimes(RouteBenchSuite.Problem problem, double tube, double tall, double each, long end, String out) {
        this.problem = problem;
        this.tube = tube;
        this.tall = tall;
        this.each = each;
        this.end = end;
        this.out = out;
    }

    private static boolean steady(FastPlayer a, FastPlayer b) {
        return a.onGround == b.onGround && Math.abs(a.posY - b.posY) < ALIKE;
    }

    private static List<Integer> pads(List<FastPlayer> path) {
        List<Integer> pads = new ArrayList<Integer>();
        for (int t = 1; t < path.size(); t++) if (!steady(path.get(t - 1), path.get(t)) && (path.get(t).onGround || loose(path, t))) pads.add(t);
        return pads;
    }

    private static boolean loose(List<FastPlayer> path, int t) {
        return t + 1 < path.size() && steady(path.get(t), path.get(t + 1));
    }

    private static List<FastPlayer> less(List<FastPlayer> path, int t) {
        List<FastPlayer> made = new ArrayList<FastPlayer>(path);
        made.remove(t + 1);
        return made;
    }

    private static List<FastPlayer> more(List<FastPlayer> path, int t) {
        List<FastPlayer> made = new ArrayList<FastPlayer>(path);
        made.add(t, path.get(t));
        return made;
    }

    private void offer(List<FastPlayer> path, String name) {
        StringBuilder profile = new StringBuilder();
        for (FastPlayer q : path) profile.append(Math.round(q.posY * 100.0)).append(q.onGround ? 'g' : 'a');
        if (asked.add(profile.toString())) open.add(new Timing(path, name));
    }

    private void list(List<FastPlayer> path, int changes) {
        List<Integer> pads = pads(path);
        if (changes == 0) offer(path, "same");
        if (changes == 0) return;
        if (loose(path, 0)) offer(less(path, 0), "-0");
        for (int t : pads) if (loose(path, t)) offer(less(path, t), "-" + t);
        if (changes < 2) return;
        for (int apart = 0; apart <= NEAR; apart++) for (int k = 0; k < pads.size(); k++) for (int i = Math.max(0, k - NEAR); i <= Math.min(pads.size() - 1, k + NEAR); i++) {
            for (int j = i; j <= Math.min(pads.size() - 1, k + NEAR); j++) {
                if (i == k || j == k || Math.max(Math.abs(i - k), Math.abs(j - k)) != apart) continue;
                List<FastPlayer> made = more(path, pads.get(k));
                int a = pads.get(i) + (i > k ? 1 : 0);
                if (!loose(made, a)) continue;
                made = less(made, a);
                int b = pads.get(j) + (j > k ? 1 : 0) - (j > i ? 1 : 0);
                if (!loose(made, b)) continue;
                offer(less(made, b), "+" + pads.get(k) + "-" + pads.get(i) + "-" + pads.get(j));
            }
        }
    }

    private synchronized Timing next() {
        return found || System.nanoTime() > end - 1_000_000_000L ? null : open.poll();
    }

    private void work() {
        for (Timing t = next(); t != null; t = next()) {
            long since = System.nanoTime();
            String[] said = {""};
            try {
                List<String> rows = ExactLandPieces.timed(problem, t.path, tube, tall, EARLY, Math.min(each, (end - since) / 1.0e9), said);
                if (rows != null) keep(rows);
            } catch (Exception e) {
                said[0] = "FAILED " + e;
            }
            System.out.println(String.format(Locale.ROOT, "TIME %s %s %.1fs left %d", t.name, said[0], (System.nanoTime() - since) / 1.0e9, open.size()));
        }
    }

    private synchronized void keep(List<String> rows) throws Exception {
        if (found) return;
        String file = out + "-" + rows.size() + ".route";
        Files.write(Paths.get(file), rows, StandardCharsets.UTF_8);
        List<FastPlayer> way = ProofMain.route(problem, file);
        FastPlayer last = way.get(way.size() - 1);
        boolean lands = ProofMain.problem(problem, 1).goal.possible(new ProofNode(0, last.posY, 0.0, last.onGround, 0, 0, ProofSet.point(last.posX, last.posZ, 0.0, 0.0)), last.posY, last.posY);
        System.out.println("SHORTER " + rows.size() + (lands ? " lands " : " FAILS ") + file);
        found = lands;
    }

    public static void main(String[] args) throws Exception {
        String[] wide = args[1].split("x");
        long end = System.nanoTime() + (long) (1.0e9 * Double.parseDouble(args[3]));
        int workers = Integer.parseInt(args[4]);
        RouteBenchSuite.Problem p = ProofMain.load();
        String file = args[0];
        while (true) {
            List<FastPlayer> path = ProofMain.route(p, file);
            ExactTimes times = new ExactTimes(p, Double.parseDouble(wide[0]), Double.parseDouble(wide[1]), Double.parseDouble(args[2]), end, args[5]);
            times.list(path, Integer.getInteger("pkc.times.changes", 1));
            if (args.length > 6) {
                List<FastPlayer> other = ProofMain.route(p, args[6]);
                StringBuilder a = new StringBuilder("WAY");
                StringBuilder b = new StringBuilder("WAY");
                for (int t = 0; t < path.size(); t++) a.append(String.format(Locale.ROOT, " %.4f/%.3f/%.3f%s", path.get(t).posY, path.get(t).posX, path.get(t).posZ, path.get(t).onGround ? "g" : ""));
                for (int t = 0; t < other.size(); t++) b.append(String.format(Locale.ROOT, " %.4f/%.3f/%.3f%s", other.get(t).posY, other.get(t).posX, other.get(t).posZ, other.get(t).onGround ? "g" : ""));
                System.out.println(a);
                System.out.println(b);
                return;
            }
            System.out.println("TIMES " + times.open.size() + " for " + (path.size() - 2) + " pads " + pads(path));
            List<Thread> threads = new ArrayList<Thread>();
            for (int i = 0; i < workers; i++) {
                Thread t = new Thread(null, times::work, "times-" + i, 1L << 28);
                t.start();
                threads.add(t);
            }
            for (Thread t : threads) t.join();
            if (!times.found) return;
            file = args[5] + "-" + (path.size() - 2) + ".route";
        }
    }
}

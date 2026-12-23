package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExactLandRoam {

    private static final double[] TUBES = {0.05, 0.15, 0.4, 1.0, 2.0, 3.5};
    private static final double WIDER = 2.0;
    private static final double LONGER = 2.0;
    private static final double SHORTEST = Double.parseDouble(System.getProperty("pkc.roam.first", "6"));
    private static final int EDGE = 24;

    private static final class Arm {
        final int wide;
        int at;
        int tube;
        double seconds = SHORTEST;
        int cuts;
        boolean busy;

        Arm(int at, int wide) {
            this.at = at;
            this.wide = wide;
        }

        void again() {
            tube = 0;
            seconds = SHORTEST;
        }
    }

    private final RouteBenchSuite.Problem problem;
    private final String out;
    private final double each;
    private final double total;
    private final long begin = System.nanoTime();
    private final List<Arm> arms = new ArrayList<Arm>();
    private List<String> rows;
    private List<FastPlayer> path;
    private int version;

    private ExactLandRoam(RouteBenchSuite.Problem problem, String route, String out, double each, double total) throws Exception {
        this.problem = problem;
        this.out = out;
        this.each = each;
        this.total = total;
        rows = Files.readAllLines(Paths.get(route), StandardCharsets.UTF_8);
        path = ProofMain.route(problem, route);
    }

    private double left() {
        return total - (System.nanoTime() - begin) / 1.0e9;
    }

    private synchronized Arm next() throws InterruptedException {
        while (left() > 0.5) {
            Arm best = null;
            boolean busy = false;
            for (Arm a : arms) {
                busy |= a.busy;
                if (a.busy || a.tube >= TUBES.length || a.seconds > each || a.at >= path.size() - 7) continue;
                if (best == null || a.seconds < best.seconds || a.seconds == best.seconds && a.tube < best.tube) best = a;
            }
            if (best != null) {
                best.busy = true;
                return best;
            }
            if (!busy) return null;
            wait(200L);
        }
        return null;
    }

    private void work(int worker) {
        try {
            for (Arm arm = next(); arm != null; arm = next()) {
                List<FastPlayer> from;
                List<String> keys;
                int asked;
                int at;
                synchronized (this) {
                    from = path;
                    keys = rows;
                    asked = version;
                    at = arm.at;
                }
                double seconds = Math.min(arm.seconds, left());
                double tube = TUBES[arm.tube];
                long since = System.nanoTime();
                String[] answer = {"failed"};
                List<String> all = null;
                try {
                    all = ExactLandPieces.ask(problem, from, keys, at, arm.wide, tube, seconds, answer, arm.cuts % ExactRail.KINDS);
                } catch (Exception e) {
                    answer[0] = "failed " + e;
                }
                told(arm, at, asked, from.size() - 1, tube, answer[0], (System.nanoTime() - since) / 1.0e9, all, worker);
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void told(Arm arm, int at, int asked, int ticks, double tube, String answer, double took, List<String> all, int worker) throws Exception {
        List<FastPlayer> way = null;
        if (all != null) {
            String trial = out + "." + worker + ".try";
            Files.write(Paths.get(trial), all, StandardCharsets.UTF_8);
            way = ProofMain.route(problem, trial);
            FastPlayer end = way.get(way.size() - 1);
            boolean lands = ProofMain.problem(problem, 1).goal.possible(new ProofNode(0, end.posY, 0.0, end.onGround, 0, 0, ProofSet.point(end.posX, end.posZ, 0.0, 0.0)), end.posY, end.posY);
            if (!lands) {
                way = null;
                answer = "FAILED REPLAY";
            }
        }
        synchronized (this) {
            arm.busy = false;
            System.out.println(String.format(Locale.ROOT, "ROAM %d ticks from %d wide %d tube %.2f: %s %.1fs", ticks, at, arm.wide, tube, answer, took));
            if (way != null && way.size() < path.size()) {
                if (asked == version || way.size() < path.size() - 1) {
                    rows = all;
                    path = way;
                    version++;
                    Files.write(Paths.get(out), all, StandardCharsets.UTF_8);
                    System.out.println(String.format(Locale.ROOT, "ROAM lands in %d after %.1f s", path.size() - 1, total - left()));
                    for (Arm a : arms) {
                        if (a.at > at + arm.wide) a.at--;
                        if (a.at <= at + arm.wide + EDGE && a.at + a.wide >= at - EDGE) a.again();
                    }
                }
            } else if (way != null && asked != version) {
                arm.again();
            } else if (answer.equals("cut") || answer.startsWith("f") || answer.startsWith("F")) {
                arm.cuts++;
                arm.seconds = Math.max(arm.seconds, took) * LONGER;
            } else {
                arm.tube++;
                arm.cuts = 0;
                arm.seconds = Math.max(SHORTEST, took * WIDER);
            }
            notifyAll();
        }
    }

    public static void main(String[] args) throws Exception {
        final ExactLandRoam roam = new ExactLandRoam(ProofMain.load(), args[0], args[4], Double.parseDouble(args[2]), Double.parseDouble(args[3]));
        int first = Integer.getInteger("pkc.pieces.at", 0);
        int last = Math.min(Integer.getInteger("pkc.pieces.to", Integer.MAX_VALUE), roam.path.size() - 7);
        for (String size : args[1].split(",")) {
            int wide = Integer.parseInt(size);
            for (int at = first; at < last; at += Math.max(1, wide / 3)) roam.arms.add(new Arm(at, wide));
        }
        List<Thread> threads = new ArrayList<Thread>();
        for (int i = 0; i < Integer.getInteger("pkc.roam.threads", 1); i++) {
            final int worker = i;
            Thread t = new Thread(() -> roam.work(worker), "roam " + i);
            t.start();
            threads.add(t);
        }
        for (Thread t : threads) t.join();
        int closed = 0;
        StringBuilder open = new StringBuilder();
        for (Arm a : roam.arms) {
            if (a.tube >= TUBES.length) closed++;
            else open.append(String.format(Locale.ROOT, " %d+%d:%.2f/%.0fs", a.at, a.wide, TUBES[a.tube], a.seconds));
        }
        System.out.println(String.format(Locale.ROOT, "ROAM end of %d, %.1f s, %d of %d places closed at every width, still open%s", roam.path.size() - 1, roam.total - roam.left(), closed, roam.arms.size(), open));
    }
}

package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public final class ExactLandRoam {

    private static final double[] TUBES = {0.05, 0.15, 0.4, 1.0, 2.0, 3.5};
    private static final double WIDER = 2.0;
    private static final double LONGER = 2.0;
    private static final double SHORTEST = Double.parseDouble(System.getProperty("pkc.roam.first", "6"));
    private static final int EDGE = 24;
    private static final double DRIFT = Double.parseDouble(System.getProperty("pkc.roam.drift", "0"));
    private static final double MOVED = 0.05;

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
    private int quiet;
    private final Random dice = new Random(Long.getLong("pkc.roam.seed", 1L));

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
                if (DRIFT > 0.0 && drifts()) drift(arm, worker);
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

    private synchronized boolean drifts() {
        if (++quiet < Math.max(4, arms.size() / 4)) return false;
        quiet = 0;
        return true;
    }

    private void drift(Arm arm, int worker) throws Exception {
        List<FastPlayer> from;
        List<String> keys;
        int asked;
        int at;
        double[] aside;
        synchronized (this) {
            from = path;
            keys = rows;
            asked = version;
            Arm place = arms.get(dice.nextInt(arms.size()));
            at = Math.min(place.at, from.size() - 7);
            double turn = 2.0 * Math.PI * dice.nextDouble();
            aside = new double[] {DRIFT * StrictMath.cos(turn), DRIFT * StrictMath.sin(turn)};
        }
        String[] answer = {"failed"};
        List<String> all = null;
        long since = System.nanoTime();
        try {
            all = ExactLandPieces.ask(problem, from, keys, at, arm.wide, 1.5 * DRIFT, Math.min(SHORTEST, left()), answer, ExactRail.NEAREST, 0, aside);
        } catch (Exception e) {
            answer[0] = "failed " + e;
        }
        List<FastPlayer> way = all == null ? null : replay(all, worker);
        synchronized (this) {
            double moved = 0.0;
            int low = Integer.MAX_VALUE;
            int high = 0;
            for (int t = 0; way != null && t < Math.min(way.size(), from.size()); t++) {
                double by = Math.max(Math.abs(way.get(t).posX - from.get(t).posX), Math.abs(way.get(t).posZ - from.get(t).posZ));
                moved = Math.max(moved, by);
                if (by <= MOVED) continue;
                low = Math.min(low, t);
                high = Math.max(high, t);
            }
            System.out.println(String.format(Locale.ROOT, "ROAM drift from %d wide %d: %s %.1fs moved %.2f from %d to %d", at, arm.wide, answer[0], (System.nanoTime() - since) / 1.0e9, moved, low == Integer.MAX_VALUE ? -1 : low, high));
            if (way == null || moved <= MOVED || asked != version || way.size() > path.size()) return;
            rows = all;
            path = way;
            version++;
            if (way.size() < from.size()) keep(all);
            for (Arm a : arms) if (a.at <= high + EDGE / 2 && a.at + a.wide >= low - EDGE / 2) a.again();
        }
    }

    private void keep(List<String> all) throws Exception {
        Files.write(Paths.get(out), all, StandardCharsets.UTF_8);
        System.out.println(String.format(Locale.ROOT, "ROAM lands in %d after %.1f s", path.size() - 1, total - left()));
    }

    private List<FastPlayer> replay(List<String> all, int worker) throws Exception {
        String trial = out + "." + worker + ".try";
        Files.write(Paths.get(trial), all, StandardCharsets.UTF_8);
        List<FastPlayer> way = ProofMain.route(problem, trial);
        FastPlayer end = way.get(way.size() - 1);
        boolean lands = ProofMain.problem(problem, 1).goal.possible(new ProofNode(0, end.posY, 0.0, end.onGround, 0, 0, ProofSet.point(end.posX, end.posZ, 0.0, 0.0)), end.posY, end.posY);
        return lands ? way : null;
    }

    private void told(Arm arm, int at, int asked, int ticks, double tube, String answer, double took, List<String> all, int worker) throws Exception {
        List<FastPlayer> way = null;
        if (all != null) {
            way = replay(all, worker);
            if (way == null) {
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
                    quiet = 0;
                    keep(all);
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

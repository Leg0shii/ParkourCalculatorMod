package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class ExactFree {

    private static final int LEAST = 5;
    private static final int BEFORE = Integer.getInteger("pkc.free.before", 15);
    private static final int AGAIN_BEFORE = Integer.getInteger("pkc.free.againBefore", 45);
    private static final boolean NEAR = !"false".equals(System.getProperty("pkc.free.near"));
    private static final int THREADS = Integer.getInteger("pkc.free.threads", 1);
    private static final int ROUND = Integer.getInteger("pkc.free.round", 0);
    private static final int ROOM = Integer.getInteger("pkc.free.room", 6);
    private static final int LESS = Integer.getInteger("pkc.free.less", 1);
    private static final double THIN = Double.parseDouble(System.getProperty("pkc.free.thin", "0"));
    private static final boolean ALL = Boolean.getBoolean("pkc.free.all");
    private static final boolean LOUD = Boolean.getBoolean("pkc.free.say");

    private static List<String> rows;

    private ExactFree() {
    }

    private static final class Ask implements Runnable {
        final RouteBenchSuite.Problem p;
        final List<FastPlayer> path;
        final int at;
        final int to;
        int from;
        final int round;
        final int wide;
        final int less;
        final double seconds;
        final AtomicBoolean done;
        List<ExactLand.Move> moves = new ArrayList<ExactLand.Move>();
        String said = "cut";
        double took;
        int level;
        int turn;

        Ask(RouteBenchSuite.Problem p, List<FastPlayer> path, int at, int wide, int round, int less, double seconds, AtomicBoolean done) {
            this.p = p;
            this.path = path;
            this.at = at;
            this.round = round;
            this.wide = wide;
            this.seconds = seconds;
            this.done = done;
            to = ExactWindow.end(path, at, wide);
            from = Math.max(0, at - (round > 0 ? AGAIN_BEFORE : BEFORE));
            this.less = less <= 1 ? less : Math.max(1, Math.min(less, (to - at) / ROOM));
        }

        @Override
        public void run() {
            long since = System.nanoTime();
            try {
                if (ask(since) && from < at) {
                    from = at;
                    ask(System.nanoTime());
                }
            } catch (CancellationException e) {
                said = "cut in the setup";
            } catch (Throwable e) {
                said = "FAILED " + e;
            }
            took = (System.nanoTime() - since) / 1e9;
        }

        private boolean ask(long since) throws Exception {
            BooleanSupplier stop = new ExactLane.Halt(done::get);
            FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(from, p.timeline.length - 1), p.timeline.length);
            FastWorld world = times == null ? p.world : times[0];
            ExactWindow window = new ExactWindow(times, world, path.subList(from, path.size()), ProofMain.problem(p, 1).goal, stop);
            window.round = round;
            window.tube = ExactWindow.tube(wide);
            window.near = NEAR;
            window.thin = THIN;
            window.walkers = Integer.getInteger("pkc.free.walkers", 1);
            window.decides = System.getProperty("pkc.proof.decide", ExactDuel.WALK);
            if (LOUD) window.say = System.out::println;
            window.keys = new int[path.size() - 1 - from];
            window.yaws = new float[window.keys.length];
            for (int i = 0; i < window.keys.length; i++) {
                String[] f = rows.get(from + i).trim().split("\\s+");
                window.keys[i] = Integer.parseInt(f[0]);
                window.yaws[i] = Float.parseFloat(f[1]);
            }
            window.ask(at - from, to - from, less, (long) (seconds * 1e9) - (System.nanoTime() - since));
            moves = window.moves;
            said = moves.isEmpty() ? window.said : "FOUND";
            if (!moves.isEmpty()) done.set(true);
            return window.tight && moves.isEmpty();
        }
    }

    private static void lap(Queue<int[]> first, String[] widths, int size, int from, boolean round) {
        int span = Math.max(1, size - 1 - LEAST);
        for (int level = 0; level < widths.length; level++) {
            int turn = 0;
            for (int k = 0; round ? k < span : from + k < span; k += Math.max(1, Integer.parseInt(widths[level]) * 2 / 3)) first.add(new int[] {(from + k) % span, ROUND, level, turn++});
        }
    }

    public static void main(String[] args) throws Exception {
        String file = args[0];
        double each = Double.parseDouble(args[3]);
        double total = Double.parseDouble(args[4]);
        String out = args[5];
        RouteBenchSuite.Problem p = ProofMain.load();
        rows = Files.readAllLines(Paths.get(file), StandardCharsets.UTF_8);
        List<FastPlayer> path = ProofMain.route(p, file);
        ProofSearch.Goal goal = ProofMain.problem(p, 1).goal;
        int ticks = path.size() - 1;
        long begin = System.nanoTime();
        int no = 0;
        int cut = 0;
        String[] widths = args[1].split(",");
        Queue<int[]> first = new PriorityQueue<int[]>(Comparator.<int[]>comparingInt(ask -> ask[1]).thenComparingInt(ask -> ask[2]).thenComparingInt(ask -> ask[3]));
        lap(first, widths, path.size(), Integer.getInteger("pkc.free.at", 0), false);
        int hit = -1;
        int hitWide = 0;
        int bold = LESS;
        while (!first.isEmpty() && System.nanoTime() - begin < total * 1e9) {
            AtomicBoolean done = new AtomicBoolean();
            List<Ask> asks = new ArrayList<Ask>();
            List<Thread> crew = new ArrayList<Thread>();
            if (bold > 1 && hit >= 0 && hit < path.size() - 1 - LEAST) {
                Ask ask = new Ask(p, path, hit, hitWide, 0, bold, each / 2.0, done);
                asks.add(ask);
                crew.add(new Thread(ask, "free bold " + hit));
            }
            bold = LESS;
            while (asks.size() < THREADS && !first.isEmpty()) {
                int[] next = first.poll();
                int at = next[0];
                if (at >= path.size() - 1 - LEAST) continue;
                Ask ask = new Ask(p, path, at, Integer.parseInt(widths[next[2]]), next[1], LESS, ExactWindow.nanos((long) (2.0e9 * each), next[1]) / 1.0e9, done);
                ask.level = next[2];
                ask.turn = next[3];
                asks.add(ask);
                crew.add(new Thread(ask, "free " + at));
            }
            for (Thread t : crew) t.start();
            for (Thread t : crew) t.join();
            Ask found = null;
            for (Ask ask : asks) {
                System.out.println(String.format(Locale.ROOT, "FREE %d: %d to %d of %d%s: %s %.2fs", ask.wide, ask.at, ask.to, path.size() - 1, ask.less > 1 ? " " + ask.less + " less" : ask.round > 0 ? " again" : "", ask.said, ask.took));
                if (ask.said.startsWith("no") && ask.less <= 1) no++;
                if (ask.said.startsWith("cut") && ask.round + 1 == ExactWindow.ROUNDS) cut++;
                if (ask.said.equals("FOUND") && found == null) found = ask;
            }
            boolean lands = false;
            if (found != null) {
                List<String> all = new ArrayList<String>(rows.subList(0, found.from));
                for (ExactLand.Move m : found.moves) all.add(m.keys + " " + m.yaw);
                Files.write(Paths.get(out + ".try"), all, StandardCharsets.UTF_8);
                List<FastPlayer> way = ProofMain.route(p, out + ".try");
                FastPlayer end = way.get(way.size() - 1);
                lands = goal.possible(new ProofNode(0, end.posY, 0.0, end.onGround, 0, 0, ProofSet.point(end.posX, end.posZ, 0.0, 0.0)), end.posY, end.posY);
                System.out.println(String.format(Locale.ROOT, "FREE replay %s at %.1f s", lands ? "lands in " + (way.size() - 1) : "FAILED", (System.nanoTime() - begin) / 1e9));
                if (lands && !ALL) {
                    Files.write(Paths.get(out), all, StandardCharsets.UTF_8);
                    rows = all;
                    path = way;
                }
            }
            if (lands && LESS > 0 && !ALL) {
                hit = found.at;
                hitWide = found.wide;
                bold = Math.min(4, 2 * found.less);
                first.clear();
                lap(first, widths, path.size(), Math.max(0, found.at - found.wide), true);
                continue;
            }
            for (Ask ask : asks) if (ask.round + 1 < ExactWindow.ROUNDS && ask.less <= 1 && !ALL && !ask.said.startsWith("no")) first.add(new int[] {ask.at, ask.round + 1, ask.level, ask.turn});
        }
        System.out.println(String.format(Locale.ROOT, "FREE from %d to %d in %.1f s, %d no, %d never answered", ticks, path.size() - 1, (System.nanoTime() - begin) / 1e9, no, cut));
    }
}

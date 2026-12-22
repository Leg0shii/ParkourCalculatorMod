package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class ExactFree {

    private static final int LEAST = 5;
    private static final int BEFORE = Integer.getInteger("pkc.free.before", 15);
    private static final int AGAIN_BEFORE = Integer.getInteger("pkc.free.againBefore", 45);
    private static final int KIND = Integer.getInteger("pkc.free.kind", ExactRail.NEAREST);
    private static final int AGAIN_KIND = Integer.getInteger("pkc.free.againKind", ExactRail.AHEAD);
    private static final boolean ORDER = Boolean.getBoolean("pkc.free.order");
    private static final int THIN = 3;
    private static final int THREADS = Integer.getInteger("pkc.free.threads", 1);
    private static final int LESS = Integer.getInteger("pkc.free.less", 1);
    private static final boolean LOUD = Boolean.getBoolean("pkc.free.say");

    private ExactFree() {
    }

    private static final class Ask implements Runnable {
        final RouteBenchSuite.Problem p;
        final List<FastPlayer> path;
        final int at;
        final int to;
        final int from;
        final boolean again;
        final int less;
        final double seconds;
        final AtomicBoolean done;
        List<ExactLand.Move> moves = new ArrayList<ExactLand.Move>();
        String said = "cut";
        double took;

        Ask(RouteBenchSuite.Problem p, List<FastPlayer> path, int at, int wide, boolean again, int less, double seconds, AtomicBoolean done) {
            this.p = p;
            this.path = path;
            this.at = at;
            this.again = again;
            this.seconds = seconds;
            this.done = done;
            int end = Math.min(path.size() - 1, at + wide);
            while (end < path.size() - 1 && !path.get(end).onGround) end++;
            to = end;
            from = Math.max(0, at - (again ? AGAIN_BEFORE : BEFORE));
            this.less = less <= 1 ? less : Math.max(1, Math.min(less, (to - at) / 6));
        }

        @Override
        public void run() {
            long since = System.nanoTime();
            try {
                ask(since);
            } catch (CancellationException e) {
                said = "cut in the setup";
            } catch (Throwable e) {
                said = "FAILED " + e;
            }
            took = (System.nanoTime() - since) / 1e9;
        }

        private void ask(long since) throws Exception {
            BooleanSupplier stop = new ExactLane.Halt(() -> done.get() || System.nanoTime() - since > seconds * 1e9);
            FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(from, p.timeline.length - 1), p.timeline.length);
            FastWorld world = times == null ? p.world : times[0];
            ExactRail rail = new ExactRail(times, world, path.subList(from, path.size()), at - from, to - from, less, stop);
            ExactCase c = rail.whole(times, world, ProofMain.problem(p, 1).goal);
            ExactDuel decide = new ExactDuel(c, stop, (long) (seconds * 1e9), System.getProperty("pkc.proof.decide", ExactDuel.WALK));
            if (decide.walk != null && ORDER) decide.walk.orders = worker -> rail.along(((again ? AGAIN_KIND : KIND) + worker) % ExactRail.KINDS);
            else if (decide.walk != null) decide.walk.before = walk -> rail.lead(walk, again ? AGAIN_KIND : KIND, stop);
            if (LOUD && decide.walk != null) decide.walk.say = System.out::println;
            ExactRun run = new ExactRun(c);
            run.threads = 1;
            run.stopped = stop;
            run.decide = decide;
            run.ahead.add(rail);
            if (LOUD) run.say = System.out::println;
            List<ExactRun.Pass> passes = new ArrayList<ExactRun.Pass>();
            for (ExactRun.Pass pass : run.passes) if (!pass.paired && (again || pass.sets == 1 && passes.size() < THIN)) passes.add(pass);
            run.passes = passes;
            ExactReport r = run.run((long) (seconds * 1e9));
            if (!decide.found().isEmpty()) {
                moves = decide.found();
                said = "FOUND";
                done.set(true);
            } else if (r.refused >= c.horizon) {
                said = "no";
            } else if (!stop.getAsBoolean()) {
                said = "open";
            }
        }
    }

    public static void main(String[] args) throws Exception {
        String file = args[0];
        double each = Double.parseDouble(args[3]);
        double total = Double.parseDouble(args[4]);
        String out = args[5];
        RouteBenchSuite.Problem p = ProofMain.load();
        List<String> rows = Files.readAllLines(Paths.get(file), StandardCharsets.UTF_8);
        List<FastPlayer> path = ProofMain.route(p, file);
        ProofSearch.Goal goal = ProofMain.problem(p, 1).goal;
        int ticks = path.size() - 1;
        long begin = System.nanoTime();
        int no = 0;
        int cut = 0;
        for (String width : args[1].split(",")) {
            int wide = Integer.parseInt(width);
            Deque<Integer> first = new ArrayDeque<Integer>();
            Deque<Integer> second = new ArrayDeque<Integer>();
            for (int at = Integer.getInteger("pkc.free.at", 0); at < path.size() - 1 - LEAST; at += Math.max(1, wide * 2 / 3)) first.add(at);
            int hit = -1;
            int bold = LESS;
            while (!(first.isEmpty() && second.isEmpty()) && System.nanoTime() - begin < total * 1e9) {
                boolean again = first.isEmpty();
                Deque<Integer> from = again ? second : first;
                AtomicBoolean done = new AtomicBoolean();
                List<Ask> asks = new ArrayList<Ask>();
                List<Thread> crew = new ArrayList<Thread>();
                if (bold > 1 && hit < path.size() - 1 - LEAST) {
                    Ask ask = new Ask(p, path, hit, wide, false, bold, each, done);
                    asks.add(ask);
                    crew.add(new Thread(ask, "free bold " + hit));
                }
                bold = LESS;
                while (asks.size() < THREADS && !from.isEmpty()) {
                    int at = from.poll();
                    if (at >= path.size() - 1 - LEAST) continue;
                    Ask ask = new Ask(p, path, at, wide, again, LESS, again ? 2.0 * each : each, done);
                    asks.add(ask);
                    crew.add(new Thread(ask, "free " + at));
                }
                for (Thread t : crew) t.start();
                for (Thread t : crew) t.join();
                Ask found = null;
                for (Ask ask : asks) {
                    System.out.println(String.format(Locale.ROOT, "FREE %d: %d to %d of %d%s: %s %.2fs", wide, ask.at, ask.to, path.size() - 1, ask.less > 1 ? " " + ask.less + " less" : ask.again ? " again" : "", ask.said, ask.took));
                    if (ask.said.equals("no") && ask.less <= 1) no++;
                    if (ask.said.equals("cut") && ask.again) cut++;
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
                    System.out.println("FREE replay " + (lands ? "lands in " + (way.size() - 1) : "FAILED"));
                    if (lands) {
                        Files.write(Paths.get(out), all, StandardCharsets.UTF_8);
                        rows = all;
                        path = way;
                    }
                }
                if (lands && LESS > 0) {
                    hit = found.at;
                    bold = Math.min(4, 2 * found.less);
                    first.clear();
                    second.clear();
                    for (int k = 0; k < path.size() - 1 - LEAST; k += Math.max(1, wide * 2 / 3)) first.add((Math.max(0, found.at - wide) + k) % (path.size() - 1 - LEAST));
                    continue;
                }
                for (Ask ask : asks) if (!ask.again && ask.less <= 1 && !ask.said.equals("no")) second.add(ask.at);
            }
        }
        System.out.println(String.format(Locale.ROOT, "FREE from %d to %d in %.1f s, %d no, %d never answered", ticks, path.size() - 1, (System.nanoTime() - begin) / 1e9, no, cut));
    }
}

package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.BooleanSupplier;

public final class ExactLandPieces {

    private static final int BEFORE = Integer.getInteger("pkc.pieces.before", 12);
    private static final int EARLY = Integer.getInteger("pkc.pieces.early", 2);
    private static final int KIND = Integer.getInteger("pkc.pieces.kind", ExactRail.NEAREST);
    private static final boolean LOUD = Boolean.getBoolean("pkc.pieces.say");
    private static final boolean LAZY = !"false".equals(System.getProperty("pkc.pieces.lazy"));
    private static final int DICE = Integer.getInteger("pkc.pieces.dice", 0);
    static final long ANEW = (long) (1.0e9 * Double.parseDouble(System.getProperty("pkc.pieces.anew", "2.5")));
    private static final double LUCK = 0.05;
    private static final double TALLEST = 1.3;
    private static final int LEAST = 6;
    private static final int LESS = Integer.getInteger("pkc.pieces.less", 1);

    private ExactLandPieces() {
    }

    static ExactLearn.Order turned(ExactLearn.Order along, int luck) {
        if (luck == 0) return along;
        ExactLearn.Order dice = ExactLandDecide.shuffled(luck);
        return (from, edge) -> along.cost(from, edge) + LUCK * luck * dice.cost(from, edge);
    }

    static List<String> ask(RouteBenchSuite.Problem p, List<FastPlayer> path, List<String> rows, int at, int wide, double tube, double seconds, String[] answer) throws Exception {
        return ask(p, path, rows, at, wide, tube, seconds, answer, KIND);
    }

    static List<String> ask(RouteBenchSuite.Problem p, List<FastPlayer> path, List<String> rows, int at, int wide, double tube, double seconds, String[] answer, int kind) throws Exception {
        return ask(p, path, rows, at, wide, tube, seconds, answer, kind, LESS, null);
    }

    static List<String> ask(RouteBenchSuite.Problem p, List<FastPlayer> path, List<String> rows, int at, int wide, double tube, double seconds, String[] answer, int kind, int less, double[] aside) throws Exception {
        long since = System.nanoTime();
        BooleanSupplier stop = new ExactLane.Halt(() -> System.nanoTime() - since > seconds * 1e9);
        int to = Math.min(path.size() - 1, at + wide);
        while (to < path.size() - 1 && !path.get(to).onGround) to++;
        int from = Math.max(0, at - BEFORE);
        FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(from, p.timeline.length - 1), p.timeline.length);
        FastWorld world = times == null ? p.world : times[0];
        List<FastPlayer> rest = path.subList(from, path.size());
        ExactRail rail = new ExactRail(times, world, rest, at - from, to - from, less, stop);
        ExactCase c = rail.whole(times, world, ProofMain.problem(p, 1).goal);
        ExactDuel decide = new ExactDuel(c, stop, (long) (seconds * 1e9), ExactDuel.WALK);
        decide.walk.anew = LAZY ? ANEW : 0L;
        if (LAZY) decide.walk.orders = lap -> turned(aside == null || lap > 0 ? rail.along((kind + lap) % ExactRail.KINDS, 0) : rail.beside(aside[0], aside[1]), lap / ExactRail.KINDS);
        else decide.walk.before = walk -> rail.lead(walk, kind, stop);
        if (DICE != 0) decide.walk.before = walk -> {
            walk.dice = new Random(DICE);
            walk.guide = rest;
        };
        if (LOUD) decide.walk.say = System.out::println;
        ExactRun run = new ExactRun(c);
        run.threads = 1;
        run.stopped = stop;
        run.decide = decide;
        run.ahead.add(new ExactLandNear(Collections.singletonList(rest), c.horizon, EARLY, tube, Math.min(TALLEST, tube)));
        run.ahead.add(rail);
        if (LOUD) run.say = System.out::println;
        ExactReport r = run.run((long) (seconds * 1e9));
        boolean found = !decide.found().isEmpty();
        String said = found ? "FOUND" : r.refused >= c.horizon ? "no" : stop.getAsBoolean() ? "cut" : "open";
        if (answer != null) answer[0] = said;
        else System.out.println(String.format(Locale.ROOT, "PIECE %dx%.2f %d to %d of %d: %s %.1fs", wide, tube, at, to, path.size() - 1, said, (System.nanoTime() - since) / 1e9));
        if (!found) return null;
        List<String> out = new ArrayList<String>(rows.subList(0, from));
        for (ExactLand.Move m : decide.found()) out.add(m.keys + " " + m.yaw);
        return out;
    }

    static List<String> pair(RouteBenchSuite.Problem p, List<FastPlayer> path, List<String> rows, int[] at, int wide, double tube, double seconds, String[] answer) throws Exception {
        long since = System.nanoTime();
        BooleanSupplier stop = new ExactLane.Halt(() -> System.nanoTime() - since > seconds * 1e9);
        int from = Math.max(0, at[0] - BEFORE);
        int[][] free = new int[at.length][];
        for (int k = 0; k < at.length; k++) {
            int to = Math.min(path.size() - 1, at[k] + wide);
            while (to < path.size() - 1 && !path.get(to).onGround) to++;
            free[k] = new int[] {at[k] - from, to - from};
        }
        FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(from, p.timeline.length - 1), p.timeline.length);
        FastWorld world = times == null ? p.world : times[0];
        List<FastPlayer> rest = path.subList(from, path.size());
        ExactRail rail = new ExactRail(times, world, rest, free[0][0], free[at.length - 1][1], LESS, stop);
        ExactCase c = rail.whole(times, world, ProofMain.problem(p, 1).goal);
        ExactDuel decide = new ExactDuel(c, stop, (long) (seconds * 1e9), ExactDuel.WALK);
        decide.walk.anew = ANEW;
        ExactLearn.Order along = ExactLandNear.along(Collections.singletonList(rest), c.horizon);
        decide.walk.orders = lap -> lap == 0 ? along : turned(rail.along((KIND + lap - 1) % ExactRail.KINDS, 0), (lap - 1) / ExactRail.KINDS);
        if (LOUD) decide.walk.say = System.out::println;
        ExactRun run = new ExactRun(c);
        run.threads = 1;
        run.stopped = stop;
        run.decide = decide;
        run.ahead.add(new ExactLandNear(Collections.singletonList(rest), c.horizon, EARLY, tube, Math.min(TALLEST, tube)));
        run.ahead.add(new ExactHeld(rest, free, LESS, tube));
        if (LOUD) run.say = System.out::println;
        ExactReport r = run.run((long) (seconds * 1e9));
        boolean found = !decide.found().isEmpty();
        answer[0] = found ? "FOUND" : r.refused >= c.horizon ? "no" : stop.getAsBoolean() ? "cut" : "open";
        if (!found) return null;
        List<String> out = new ArrayList<String>(rows.subList(0, from));
        for (ExactLand.Move m : decide.found()) out.add(m.keys + " " + m.yaw);
        return out;
    }

    static List<String> timed(RouteBenchSuite.Problem p, List<FastPlayer> made, double tube, double tall, int early, double seconds, String[] answer) throws Exception {
        long since = System.nanoTime();
        BooleanSupplier stop = new ExactLane.Halt(() -> System.nanoTime() - since > seconds * 1e9);
        FastWorld[] times = p.timeline;
        FastWorld world = times == null ? p.world : times[0];
        ExactRail rail = new ExactRail(times, world, made, 0, made.size() - 1, 0, stop);
        ExactCase c = rail.whole(times, world, ProofMain.problem(p, 1).goal);
        ExactDuel decide = new ExactDuel(c, stop, (long) (seconds * 1e9), ExactDuel.WALK);
        decide.walk.anew = ANEW;
        decide.walk.orders = lap -> turned(rail.along((KIND + lap) % ExactRail.KINDS, 0), lap / ExactRail.KINDS);
        if (LOUD) decide.walk.say = System.out::println;
        ExactRun run = new ExactRun(c);
        run.threads = 1;
        run.stopped = stop;
        run.decide = decide;
        run.ahead.add(new ExactLandNear(Collections.singletonList(made), c.horizon, early, tube, tall));
        run.ahead.add(rail);
        if (LOUD) run.say = System.out::println;
        ExactReport r = run.run((long) (seconds * 1e9));
        boolean found = !decide.found().isEmpty();
        answer[0] = found ? "FOUND" : r.refused >= c.horizon ? "no" : stop.getAsBoolean() ? "cut" : "open";
        if (!found) return null;
        List<String> out = new ArrayList<String>();
        for (ExactLand.Move m : decide.found()) out.add(m.keys + " " + m.yaw);
        return out;
    }

    public static void main(String[] args) throws Exception {
        String[] sizes = args[1].split(",");
        double each = Double.parseDouble(args[2]);
        double total = Double.parseDouble(args[3]);
        String out = args[4];
        RouteBenchSuite.Problem p = ProofMain.load();
        List<String> rows = Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8);
        List<FastPlayer> path = ProofMain.route(p, args[0]);
        ProofSearch.Goal goal = ProofMain.problem(p, 1).goal;
        long begin = System.nanoTime();
        int first = Integer.getInteger("pkc.pieces.at", 0);
        int last = Integer.getInteger("pkc.pieces.to", Integer.MAX_VALUE);
        for (int k = 0; k < sizes.length; k++) {
            int wide = Integer.parseInt(sizes[k].split("x")[0]);
            double tube = Double.parseDouble(sizes[k].split("x")[1]);
            int step = Math.max(1, wide / 2);
            int at = first;
            while (at < Math.min(last, path.size() - 1 - LEAST) && System.nanoTime() - begin < total * 1e9) {
                List<String> all = null;
                try {
                    all = ask(p, path, rows, at, wide, tube, Math.min(each, total - (System.nanoTime() - begin) / 1e9), null);
                } catch (Exception e) {
                    System.out.println("PIECE " + at + " FAILED " + e);
                }
                if (all != null) {
                    Files.write(Paths.get(out + ".try"), all, StandardCharsets.UTF_8);
                    List<FastPlayer> way = ProofMain.route(p, out + ".try");
                    FastPlayer end = way.get(way.size() - 1);
                    boolean lands = goal.possible(new ProofNode(0, end.posY, 0.0, end.onGround, 0, 0, ProofSet.point(end.posX, end.posZ, 0.0, 0.0)), end.posY, end.posY);
                    System.out.println("PIECE replay " + (lands ? "lands in " + (way.size() - 1) : "FAILED"));
                    if (lands) {
                        Files.write(Paths.get(out), all, StandardCharsets.UTF_8);
                        rows = all;
                        path = way;
                        at = Math.max(first, at - step);
                        continue;
                    }
                }
                at += step;
            }
        }
        System.out.println(String.format(Locale.ROOT, "PIECES end of %d, %.1f s", path.size() - 1, (System.nanoTime() - begin) / 1e9));
    }
}

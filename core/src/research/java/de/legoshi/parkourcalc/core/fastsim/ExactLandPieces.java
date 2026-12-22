package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

public final class ExactLandPieces {

    private static final int BEFORE = Integer.getInteger("pkc.pieces.before", 12);
    private static final int EARLY = Integer.getInteger("pkc.pieces.early", 2);
    private static final double WIDE = Double.parseDouble(System.getProperty("pkc.pieces.wide", "0.8"));
    private static final double TALL = Double.parseDouble(System.getProperty("pkc.pieces.tall", "0.8"));
    private static final int KIND = Integer.getInteger("pkc.pieces.kind", ExactRail.NEAREST);
    private static final boolean LOUD = Boolean.getBoolean("pkc.pieces.say");
    private static final int LEAST = 6;

    private ExactLandPieces() {
    }

    private static List<String> ask(RouteBenchSuite.Problem p, List<FastPlayer> path, List<String> rows, int at, int wide, double seconds) throws Exception {
        long since = System.nanoTime();
        BooleanSupplier stop = new ExactLane.Halt(() -> System.nanoTime() - since > seconds * 1e9);
        int to = Math.min(path.size() - 1, at + wide);
        while (to < path.size() - 1 && !path.get(to).onGround) to++;
        int from = Math.max(0, at - BEFORE);
        FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(from, p.timeline.length - 1), p.timeline.length);
        FastWorld world = times == null ? p.world : times[0];
        List<FastPlayer> rest = path.subList(from, path.size());
        ExactRail rail = new ExactRail(times, world, rest, at - from, to - from, 1, stop);
        ExactCase c = rail.whole(times, world, ProofMain.problem(p, 1).goal);
        ExactDuel decide = new ExactDuel(c, stop, (long) (seconds * 1e9), ExactDuel.WALK);
        decide.walk.before = walk -> rail.lead(walk, KIND, stop);
        if (LOUD) decide.walk.say = System.out::println;
        ExactRun run = new ExactRun(c);
        run.threads = 1;
        run.stopped = stop;
        run.decide = decide;
        run.ahead.add(new ExactLandNear(Collections.singletonList(rest), c.horizon, EARLY, WIDE, TALL));
        run.ahead.add(rail);
        if (LOUD) run.say = System.out::println;
        ExactReport r = run.run((long) (seconds * 1e9));
        boolean found = !decide.found().isEmpty();
        String said = found ? "FOUND" : r.refused >= c.horizon ? "no" : stop.getAsBoolean() ? "cut" : "open";
        System.out.println(String.format(Locale.ROOT, "PIECE %d to %d of %d: %s %.1fs", at, to, path.size() - 1, said, (System.nanoTime() - since) / 1e9));
        if (!found) return null;
        List<String> out = new ArrayList<String>(rows.subList(0, from));
        for (ExactLand.Move m : decide.found()) out.add(m.keys + " " + m.yaw);
        return out;
    }

    public static void main(String[] args) throws Exception {
        int wide = Integer.parseInt(args[1]);
        double each = Double.parseDouble(args[2]);
        double total = Double.parseDouble(args[3]);
        String out = args[4];
        RouteBenchSuite.Problem p = ProofMain.load();
        List<String> rows = Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8);
        List<FastPlayer> path = ProofMain.route(p, args[0]);
        ProofSearch.Goal goal = ProofMain.problem(p, 1).goal;
        long begin = System.nanoTime();
        int step = Math.max(1, wide / 2);
        int at = Integer.getInteger("pkc.pieces.at", 0);
        while (at < path.size() - 1 - LEAST && System.nanoTime() - begin < total * 1e9) {
            List<String> all = null;
            try {
                all = ask(p, path, rows, at, wide, each);
            } catch (Exception e) {
                System.out.println("PIECE " + at + " FAILED " + e);
            }
            boolean lands = false;
            if (all != null) {
                Files.write(Paths.get(out + ".try"), all, StandardCharsets.UTF_8);
                List<FastPlayer> way = ProofMain.route(p, out + ".try");
                FastPlayer end = way.get(way.size() - 1);
                lands = goal.possible(new ProofNode(0, end.posY, 0.0, end.onGround, 0, 0, ProofSet.point(end.posX, end.posZ, 0.0, 0.0)), end.posY, end.posY);
                System.out.println("PIECE replay " + (lands ? "lands in " + (way.size() - 1) : "FAILED"));
                if (lands) {
                    Files.write(Paths.get(out), all, StandardCharsets.UTF_8);
                    rows = all;
                    path = way;
                    at = Math.max(0, at - step);
                }
            }
            if (!lands) at += step;
        }
        System.out.println(String.format(Locale.ROOT, "PIECES end at %d of %d, %.1f s", at, path.size() - 1, (System.nanoTime() - begin) / 1e9));
    }
}

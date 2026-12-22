package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

public final class ExactFree {

    private ExactFree() {
    }

    public static void main(String[] args) throws Exception {
        String file = args[0];
        String[] widths = args[1].split(",");
        int step = Integer.parseInt(args[2]);
        double each = Double.parseDouble(args[3]);
        double total = Double.parseDouble(args[4]);
        String out = args[5];
        int before = Integer.getInteger("pkc.free.before", 15);
        int less = Integer.getInteger("pkc.free.less", 1);
        int first = Integer.getInteger("pkc.free.at", 0);
        boolean loud = Boolean.getBoolean("pkc.free.say");
        RouteBenchSuite.Problem p = ProofMain.load();
        List<String> rows = Files.readAllLines(Paths.get(file), StandardCharsets.UTF_8);
        List<FastPlayer> path = ProofMain.route(p, file);
        int ticks = path.size() - 1;
        long begin = System.nanoTime();
        for (String width : widths) {
        int wide = Integer.parseInt(width);
        int at = first;
        while (at < path.size() - 5 && System.nanoTime() - begin < total * 1e9) {
            int to = at + wide;
            while (to < path.size() - 1 && !path.get(to).onGround) to++;
            to = Math.min(to, path.size() - 1);
            int from = Math.max(0, at - before);
            long since = System.nanoTime();
            BooleanSupplier stop = new ExactLane.Halt(() -> System.nanoTime() - since > each * 1e9);
            FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(from, p.timeline.length - 1), p.timeline.length);
            FastWorld world = times == null ? p.world : times[0];
            ProofSearch.Goal goal = ProofMain.problem(p, 1).goal;
            String said;
            boolean found = false;
            try {
                ExactRail rail = new ExactRail(times, world, path.subList(from, path.size()), at - from, to - from, less, stop);
                ExactCase c = rail.whole(times, world, goal);
                double setup = (System.nanoTime() - since) / 1e9;
                ExactRun run = new ExactRun(c);
                run.stopped = stop;
                run.ahead.add(rail);
                List<ExactRun.Pass> plain = new ArrayList<ExactRun.Pass>();
                for (ExactRun.Pass pass : run.passes) if (!pass.paired) plain.add(pass);
                run.passes = plain;
                if (loud) run.say = System.out::println;
                ExactDuel decide = new ExactDuel(c, stop, (long) (each * 1e9), System.getProperty("pkc.proof.decide", ExactDuel.WALK));
                if (loud && decide.walk != null) decide.walk.say = System.out::println;
                run.decide = decide;
                if (decide.walk != null) decide.walk.before = walk -> rail.lead(walk, stop);
                ExactReport r = run.run((long) (each * 1e9));
                found = !decide.found().isEmpty();
                said = String.format(Locale.ROOT, "%s setup %.2f passes %d nodes %d unsupported %s", found ? "FOUND" : r.refused >= c.horizon ? "no" : stop.getAsBoolean() ? "cut" : "open", setup, r.passes, r.nodes, r.unsupported);
                if (found) {
                    List<String> all = new ArrayList<String>(rows.subList(0, from));
                    for (ExactLand.Move m : decide.found()) all.add(m.keys + " " + m.yaw);
                    Files.write(Paths.get(out), all, StandardCharsets.UTF_8);
                    List<FastPlayer> again = ProofMain.route(p, out);
                    boolean lands = goal.possible(new ProofNode(0, again.get(again.size() - 1).posY, 0.0, again.get(again.size() - 1).onGround, 0, 0,
                            ProofSet.point(again.get(again.size() - 1).posX, again.get(again.size() - 1).posZ, 0.0, 0.0)), again.get(again.size() - 1).posY, again.get(again.size() - 1).posY);
                    said += lands ? ", replay lands" : ", REPLAY FAILED";
                    found = lands;
                    if (lands) {
                        rows = all;
                        path = again;
                    }
                }
            } catch (java.util.concurrent.CancellationException e) {
                said = "cut in the setup";
            }
            System.out.println(String.format(Locale.ROOT, "FREE %d: %d to %d of %d: %s %.2fs", wide, at, to, path.size() - 1, said, (System.nanoTime() - since) / 1e9));
            at = found && less > 0 ? Math.max(0, at - wide) : at + Math.max(step, wide * 2 / 3);
        }
        }
        System.out.println("FREE from " + ticks + " to " + (path.size() - 1) + String.format(Locale.ROOT, " in %.1f s", (System.nanoTime() - begin) / 1e9));
    }
}

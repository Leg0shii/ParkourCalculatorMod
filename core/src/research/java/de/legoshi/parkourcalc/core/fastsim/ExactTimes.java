package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExactTimes {

    private ExactTimes() {
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        ProofSearch.Goal goal = ProofMain.problem(p, 1).goal;
        double each = Double.parseDouble(args[1]);
        double total = Double.parseDouble(args[2]);
        boolean all = Boolean.getBoolean("pkc.timed.all");
        boolean loud = Boolean.getBoolean("pkc.timed.say");
        List<FastPlayer> path = ProofMain.route(p, args[0]);
        long begin = System.nanoTime();
        int asked = 0;
        int from = 0;
        while (true) {
            List<Integer> runs = ExactTimed.runs(path);
            List<FastPlayer> shorter = null;
            System.out.println("TIMES " + (path.size() - 1) + " ticks, " + runs.size() + " runs");
            for (int k = 0; k < runs.size() && shorter == null && System.nanoTime() - begin < total * 1.0e9; k++) {
                int at = runs.get((from + k) % runs.size());
                long since = System.nanoTime();
                ExactTimed timed = new ExactTimed(ExactTimed.without(path, at));
                if (loud) timed.say = System.out::println;
                String said = timed.ask(p.timeline, p.timeline == null ? p.world : p.timeline[0], goal, () -> false, (long) (each * 1.0e9));
                asked++;
                System.out.println(String.format(Locale.ROOT, "TIMED %d of %d %s %.2fs at %.1f", at, path.size() - 1, said, (System.nanoTime() - since) / 1.0e9, (System.nanoTime() - begin) / 1.0e9));
                if (timed.moves.isEmpty() || all) continue;
                List<String> rows = new ArrayList<String>();
                for (ExactLand.Move m : timed.moves) rows.add(m.keys + " " + m.yaw);
                Files.write(Paths.get(args[3]), rows, StandardCharsets.UTF_8);
                List<FastPlayer> way = ProofMain.route(p, args[3]);
                FastPlayer end = way.get(way.size() - 1);
                boolean lands = goal.possible(new ProofNode(0, end.posY, 0.0, end.onGround, 0, 0, ProofSet.point(end.posX, end.posZ, 0.0, 0.0)), end.posY, end.posY);
                System.out.println("TIMED replay " + (lands ? "lands in " + (way.size() - 1) : "FAILED"));
                if (lands) shorter = way;
                if (lands) from = (from + k) % runs.size();
            }
            if (shorter == null) break;
            path = shorter;
        }
        System.out.println(String.format(Locale.ROOT, "TIMES end %d ticks, %d asked, %.1f s", path.size() - 1, asked, (System.nanoTime() - begin) / 1.0e9));
    }
}

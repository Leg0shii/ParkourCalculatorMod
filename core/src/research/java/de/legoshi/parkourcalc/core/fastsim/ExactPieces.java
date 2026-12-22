package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public final class ExactPieces {

    private static final double SURE = -1.0e-4;

    static final class Stop {
        final int tick;
        final ProofSearch.Goal goal;

        Stop(int tick, ProofSearch.Goal goal) {
            this.tick = tick;
            this.goal = goal;
        }
    }

    static final class Answer {
        boolean refused;
        boolean unseen;
        int least;
        List<ExactLand.Move> moves;
        String note = "";
    }

    private final RouteBenchSuite.Problem problem;
    private final int threads = Integer.getInteger("pkc.proof.threads", 2);
    Consumer<List<ExactLand.Move>> each;
    double searchSeconds = Double.parseDouble(System.getProperty("pkc.pieces.search", "40"));
    double learnSeconds = Double.parseDouble(System.getProperty("pkc.pieces.learn", "30"));

    ExactPieces(RouteBenchSuite.Problem problem) {
        this.problem = problem;
    }

    private FastWorld world(int tick) {
        return problem.timeline == null ? problem.world : problem.timeline[Math.min(tick, problem.timeline.length - 1)];
    }

    FastPlayer play(List<String> rows, List<FastPlayer> path) {
        FastPlayer q = ((FastSimulator.State) problem.start).player.copy();
        Movement189 model = new Movement189(problem.world);
        path.add(q.copy());
        for (int i = 0; i < rows.size(); i++) {
            String[] f = rows.get(i).trim().split("\\s+");
            model.world(world(i));
            q.yaw = Float.parseFloat(f[1]);
            model.tick(q, Integer.parseInt(f[0]));
            path.add(q.copy());
        }
        return q;
    }

    private ProofSearch.Goal under(FastPlayer q, int tick) {
        double[] best = null;
        double most = 0.0;
        FastWorld w = world(tick);
        int y = (int) Math.floor(q.posY - 1.0e-6);
        for (int by = y; by >= y - 1; by--) {
            for (int x = (int) Math.floor(q.posX - 0.3); x <= Math.floor(q.posX + 0.3); x++) {
                for (int z = (int) Math.floor(q.posZ - 0.3); z <= Math.floor(q.posZ + 0.3); z++) {
                    BlockKind kind = w.at(x, by, z);
                    for (int i = 0; i < kind.boxCount; i++) {
                        double[] b = ProofRuleLines.box(kind, i, x, by, z);
                        if (Math.abs(b[4] - q.posY) > 1.0e-6) continue;
                        double area = Math.max(0.0, Math.min(b[3], q.posX + 0.3) - Math.max(b[0], q.posX - 0.3)) * Math.max(0.0, Math.min(b[5], q.posZ + 0.3) - Math.max(b[2], q.posZ - 0.3));
                        if (area <= most) continue;
                        most = area;
                        best = b;
                    }
                }
            }
        }
        return best == null ? null : new ProofSearch.Goal(best[0] - 0.29, best[3] + 0.29, best[2] - 0.29, best[5] + 0.29, q.posY, ExactCase.GOAL_TOLERANCE);
    }

    List<Stop> stops(List<FastPlayer> path) {
        List<Stop> out = new ArrayList<Stop>();
        for (int t = 1; t < path.size() - 1; t++) {
            if (!path.get(t).onGround || path.get(t - 1).onGround) continue;
            ProofSearch.Goal g = under(path.get(t), t);
            if (g != null) out.add(new Stop(t, g));
        }
        ProofSearch.Goal last = ProofMain.problem(problem, 1).goal;
        out.add(new Stop(path.size() - 1, last));
        return out;
    }

    Answer ask(FastPlayer from, int at, ProofSearch.Goal goal, int horizon, List<FastPlayer> guide) throws Exception {
        Answer answer = new Answer();
        FastWorld[] later = problem.timeline == null ? null : Arrays.copyOfRange(problem.timeline, Math.min(at, problem.timeline.length - 1), problem.timeline.length);
        ExactCase c = new ExactCase(later, world(at), from, goal, horizon, true);
        ExactRun run = new ExactRun(c);
        ExactRace race = new ExactRace(c, threads, (long) (learnSeconds * 1e9), guide);
        race.each = each;
        int[] first = {-1};
        run.threads = threads;
        run.decide = race;
        StringBuilder nodes = new StringBuilder();
        run.say = line -> {
            if (Boolean.getBoolean("pkc.pieces.say")) System.out.println("SAY " + line);
            if (!line.startsWith("PASS")) return;
            String[] f = line.split("\\s+");
            first[0] = Math.max(first[0], Integer.parseInt(f[4]));
            nodes.append(' ').append(f[4]).append('/').append(f[8]);
        };
        ExactReport report = run.run((long) (searchSeconds * 1e9));
        answer.least = first[0];
        answer.refused = report.refused >= horizon;
        answer.unseen = answer.refused && !c.unseen().isEmpty();
        answer.moves = race.found;
        answer.note = "passes" + nodes + race.note + (race.notLanded > 0 ? " not landed " + race.notLanded : "") + (report.unsupported ? " unsupported" : "") + (report.stopped ? " stopped" : "");
        return answer;
    }

    static void write(Path file, List<String> rows) throws Exception {
        StringBuilder text = new StringBuilder();
        for (String r : rows) text.append(r).append('\n');
        Files.write(file, text.toString().getBytes(StandardCharsets.UTF_8));
    }

    static List<String> read(Path file) throws Exception {
        List<String> out = new ArrayList<String>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) if (!line.trim().isEmpty()) out.add(plain(line));
        return out;
    }

    private static String plain(String line) {
        int gap = line.indexOf(' ');
        return gap == 0 || gap > 0 && Character.isDigit(line.charAt(0)) ? (gap == 0 ? "0" : "") + line : SwapBench.keys(line.substring(0, gap)) + line.substring(gap);
    }

    public static void main(String[] args) throws Exception {
        ExactPieces p = new ExactPieces(ProofMain.load());
        List<String> old = read(Paths.get(args[0]));
        Path file = Paths.get(args[1]);
        int horizon = Integer.getInteger("pkc.pieces.window", 36);
        long deadline = System.nanoTime() + (long) (Double.parseDouble(args[2]) * 1e9);
        List<FastPlayer> path = new ArrayList<FastPlayer>();
        p.play(old, path);
        List<Stop> stops = p.stops(path);
        StringBuilder list = new StringBuilder("STOPS");
        for (Stop s : stops) list.append(String.format(Locale.ROOT, " %d:%.2f/%.0f/%.0f", s.tick, s.goal.y, s.goal.minX, s.goal.minZ));
        System.out.println(list);
        List<String> rows = Files.exists(file) ? read(file) : new ArrayList<String>(old.subList(0, Integer.getInteger("pkc.pieces.from", 0)));
        int saved = Files.exists(file) ? Integer.parseInt(new String(Files.readAllBytes(Paths.get(args[1] + ".saved")), StandardCharsets.UTF_8).trim()) : 0;
        while (System.nanoTime() < deadline) {
            FastPlayer now = p.play(rows, new ArrayList<FastPlayer>());
            int at = rows.size() + saved;
            Stop to = null;
            Stop before = null;
            for (Stop s : stops) {
                if (s.tick <= at) continue;
                if (to != null && s.tick - at > horizon) break;
                before = to;
                to = s;
            }
            if (to == null) {
                System.out.println("END " + rows.size() + " saved " + saved);
                return;
            }
            int budget = to.tick - at;
            int low = 1;
            int high = budget + 1;
            List<ExactLand.Move> best = null;
            boolean tried = false;
            while (low < high && System.nanoTime() < deadline) {
                int ask = best == null ? tried ? budget : Math.max(low, budget - 2) : Math.max(low, high - Math.max(1, (high - low + 1) / 3));
                tried = true;
                long begin = System.nanoTime();
                Answer a = p.ask(now, rows.size(), to.goal, ask, at >= to.tick ? null : path.subList(at, to.tick + 1));
                low = Math.max(low, a.least);
                System.out.println(String.format(Locale.ROOT, "ASK from %d to %d y %.2f in %d of %d: %s least %d seconds %.1f %s", at, to.tick, to.goal.y, ask, budget, a.moves != null ? "LANDS " + a.moves.size() : a.refused ? "REFUSED" : "OPEN", a.least, (System.nanoTime() - begin) / 1e9, a.note));
                if (a.moves != null) {
                    best = a.moves;
                    high = a.moves.size();
                } else {
                    low = ask + 1;
                }
            }
            if (best == null) {
                System.out.println("STUCK at " + at + " before " + to.tick);
                return;
            }
            int keep = best.size();
            for (ExactLand.Move m : best) rows.add(m.keys + " " + m.yaw);
            saved += budget - keep;
            write(file, rows);
            write(Paths.get(args[1] + ".saved"), Arrays.asList(Integer.toString(saved)));
            System.out.println("KEPT " + rows.size() + " saved " + saved);
        }
    }
}

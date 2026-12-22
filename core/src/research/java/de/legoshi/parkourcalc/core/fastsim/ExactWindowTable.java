package de.legoshi.parkourcalc.core.fastsim;

import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ExactWindowTable {

    private static final double HALF = 0.3;
    private static final double SLIDE = 0.39;
    private static final double TOP = 1.0e-6;

    private ExactWindowTable() {
    }

    private static final class Window {
        final int from;
        final int to;
        final int landings;

        Window(int from, int to, int landings) {
            this.from = from;
            this.to = to;
            this.landings = landings;
        }

        int ticks() {
            return to - from;
        }

        String key() {
            return from + "\t" + to;
        }
    }

    static final class Kept implements ProofSearch.Watch {
        private final List<FastPlayer> path;
        int lost = -1;
        int seen;

        Kept(List<FastPlayer> path) {
            this.path = path;
        }

        @Override
        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
            if (tick >= path.size() || lost >= 0) return;
            seen++;
            FastPlayer q = path.get(tick);
            for (ProofSearch.Entry e : entries) {
                if (q.posY < e.low - 1.0e-9 || q.posY > e.high + 1.0e-9 || Math.abs(e.node.vy - q.motionY) > 1.0e-9 || e.node.ground != q.onGround || !e.node.carries(q)) continue;
                if (e.node.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-7)) return;
            }
            lost = tick;
        }
    }

    static List<Integer> landings(List<FastPlayer> path) {
        List<Integer> out = new ArrayList<Integer>();
        out.add(0);
        for (int t = 1; t < path.size(); t++) if (path.get(t).onGround && !path.get(t - 1).onGround) out.add(t);
        return out;
    }

    static FastWorld worldAt(RouteBenchSuite.Problem p, int tick) {
        return p.timeline == null ? p.world : p.timeline[Math.min(tick, p.timeline.length - 1)];
    }

    static ProofSearch.Goal top(FastWorld world, FastPlayer before, FastPlayer q) {
        double[] b = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
        double lowX = Math.min(before.posX, q.posX) - HALF;
        double highX = Math.max(before.posX, q.posX) + HALF;
        double lowZ = Math.min(before.posZ, q.posZ) - HALF;
        double highZ = Math.max(before.posZ, q.posZ) + HALF;
        for (int x = (int) Math.floor(lowX); x <= (int) Math.floor(highX); x++) {
            for (int z = (int) Math.floor(lowZ); z <= (int) Math.floor(highZ); z++) {
                for (int y = (int) Math.floor(q.posY) - 2; y <= (int) Math.floor(q.posY); y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind == null) continue;
                    for (int i = 0; i < kind.boxCount; i++) {
                        double[] s = kind.boxes;
                        int k = i * 6;
                        if (Math.abs(y + s[k + 4] - q.posY) > TOP) continue;
                        if (highX <= x + s[k] || lowX >= x + s[k + 3] || highZ <= z + s[k + 2] || lowZ >= z + s[k + 5]) continue;
                        b[0] = Math.min(b[0], x + s[k]);
                        b[1] = Math.max(b[1], x + s[k + 3]);
                        b[2] = Math.min(b[2], z + s[k + 2]);
                        b[3] = Math.max(b[3], z + s[k + 5]);
                    }
                }
            }
        }
        if (b[0] > b[1]) return null;
        return new ProofSearch.Goal(b[0] - HALF - SLIDE, b[1] + HALF + SLIDE, b[2] - HALF - SLIDE, b[3] + HALF + SLIDE, q.posY, ExactCase.GOAL_TOLERANCE);
    }

    static FastWorld[] times(RouteBenchSuite.Problem p, int from) {
        return p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(from, p.timeline.length - 1), p.timeline.length);
    }

    private static ExactCase problem(RouteBenchSuite.Problem p, List<FastPlayer> path, Window w, ProofSearch.Goal goal, int horizon) {
        return new ExactCase(times(p, w.from), worldAt(p, w.from), path.get(w.from), goal, horizon, true);
    }

    private static String one(RouteBenchSuite.Problem p, List<FastPlayer> path, Window w, double seconds) throws Exception {
        ProofSearch.Goal goal = goal(p, path, w.to);
        if (goal == null) return "NO TOP\t0\t0.0\t0\t-";
        ExactCase c = problem(p, path, w, goal, w.ticks() - 1);
        ExactRun run = new ExactRun(c);
        ExactReport r = run.run((long) (seconds * 1e9));
        String what = r.refused >= w.ticks() - 1 ? r.certain() ? "refused" : "refused, unseen " + r.problem.unseen()
                : r.unsupported ? "unsupported" : r.leftRegion ? "left region" : r.stopped ? "time" : "open";
        String own = "-";
        if (r.refused >= w.ticks() - 1) {
            ExactRun back = new ExactRun(problem(p, path, w, goal, w.ticks()));
            Kept kept = new Kept(path.subList(w.from, w.to + 1));
            back.watch = kept;
            back.passes = back.passes.subList(0, Math.min(3, back.passes.size()));
            ExactReport same = back.run((long) (Math.max(4.0, seconds / 3.0) * 1e9));
            own = same.refused >= w.ticks() ? "FAULT own length refused" : kept.lost >= 0 ? "FAULT route lost at " + kept.lost
                    : "route kept " + kept.seen + (same.stopped ? " stopped" : "");
        }
        return String.format(Locale.ROOT, "%s\t%d\t%.2f\t%d\t%s", what, r.nodes, r.seconds + c.seconds, r.passes, own);
    }

    static final class Hunt {
        String what = "time";
        List<String> rows;
        long nodes;
        int passes;
        double seconds;
    }

    static Hunt hunt(RouteBenchSuite.Problem p, FastPlayer from, int tick, ProofSearch.Goal goal, int horizon, double seconds) throws Exception {
        Hunt out = new Hunt();
        long begin = System.nanoTime();
        ExactCase c = new ExactCase(times(p, tick), worldAt(p, tick), from, goal, horizon, true);
        ExactRun run = new ExactRun(c);
        ExactLandDecide decide = new ExactLandDecide(c, () -> false, (long) (seconds * 1e9));
        final ExactLearn[] learnt = {null};
        decide.before = learn -> learnt[0] = learn;
        run.decide = decide;
        ExactReport r = run.run((long) (seconds * 1e9));
        out.nodes = r.nodes;
        out.passes = r.passes;
        if (!decide.found.isEmpty()) {
            out.rows = new ArrayList<String>();
            for (ExactLand.Move m : decide.found) out.rows.add(m.keys + " " + m.yaw);
            out.what = "LANDED";
        } else if (r.refused >= horizon) {
            out.what = learnt[0] == null ? "refused by sets" : "refused by learn";
        } else if (r.unsupported || r.leftRegion) {
            out.what = r.unsupported ? "unsupported" : "left region";
        } else if (learnt[0] != null) {
            out.what = decide.failed > 0 ? "ways that did not land" : "time in learn";
        }
        out.seconds = (System.nanoTime() - begin) / 1e9;
        return out;
    }

    static boolean there(ProofSearch.Goal goal, FastPlayer q) {
        return q.onGround && Math.abs(q.posY - goal.y) <= ExactCase.GOAL_TOLERANCE && q.posX >= goal.minX && q.posX <= goal.maxX && q.posZ >= goal.minZ && q.posZ <= goal.maxZ;
    }

    static ProofSearch.Goal goal(RouteBenchSuite.Problem p, List<FastPlayer> path, int tick) {
        return top(worldAt(p, tick - 1), path.get(tick - 1), path.get(tick));
    }

    private static String hunt(RouteBenchSuite.Problem p, List<FastPlayer> path, List<String> rows, Path file, Window w, double seconds) throws Exception {
        ProofSearch.Goal goal = goal(p, path, w.to);
        if (goal == null) return "NO TOP\t0\t0.0\t0\t-";
        Hunt h = hunt(p, path.get(w.from), w.from, goal, w.ticks() - 1, seconds);
        String own = "-";
        if (h.rows != null) {
            List<String> all = new ArrayList<String>(rows.subList(0, w.from));
            all.addAll(h.rows);
            Path to = file.resolveSibling("rows").resolve(file.getFileName().toString().replace(".hunt", "") + "-" + w.from + "-" + w.to + "-in" + h.rows.size() + ".route");
            Files.createDirectories(to.getParent());
            Files.write(to, all, StandardCharsets.UTF_8);
            List<FastPlayer> again = ProofMain.route(p, to.toString());
            if (!there(goal, again.get(again.size() - 1))) h.what = "FAULT rows do not land";
            own = to.getFileName().toString();
        }
        return String.format(Locale.ROOT, "%s\t%d\t%.2f\t%d\t%s", h.what, h.nodes, h.seconds, h.passes, own);
    }

    private static Map<String, String> answers(Path file) throws Exception {
        Map<String, String> out = new HashMap<String, String>();
        if (!Files.exists(file)) return out;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] f = line.split("\t");
            if (f.length > 4) out.put(f[0] + "\t" + f[1], f[4]);
        }
        return out;
    }

    private static Map<String, Double> done(Path file) throws Exception {
        Map<String, Double> out = new HashMap<String, Double>();
        if (!Files.exists(file)) return out;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] f = line.split("\t");
            if (f.length < 6) continue;
            double budget = f[4].startsWith("time") ? Double.parseDouble(f[5]) : Double.MAX_VALUE;
            out.merge(f[0] + "\t" + f[1], budget, Math::max);
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        double each = Double.parseDouble(args[2]);
        double all = Double.parseDouble(args[3]);
        long begin = System.nanoTime();
        RouteBenchSuite.Problem p = ProofMain.load();
        List<FastPlayer> path = ProofMain.route(p, args[0]);
        Path file = Paths.get(args[1]);
        boolean hunts = Boolean.getBoolean("pkc.windows.hunt");
        Path table = file;
        List<String> rows = Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8);
        if (hunts) file = file.resolveSibling(file.getFileName().toString().replace(".tsv", ".hunt"));
        Map<String, String> known = answers(table);
        List<Integer> at = landings(path);
        System.out.println("ROUTE " + (path.size() - 1) + " ticks, landings " + at + " end " + path.get(path.size() - 1).describe());
        List<Window> windows = new ArrayList<Window>();
        for (int i = 0; i < at.size(); i++) for (int n = 2; n <= 4 && i + n < at.size(); n++) windows.add(new Window(at.get(i), at.get(i + n), n));
        windows.sort((a, b) -> a.ticks() != b.ticks() ? Integer.compare(a.ticks(), b.ticks()) : Integer.compare(a.from, b.from));
        String only = System.getProperty("pkc.windows.only");
        int most = Integer.getInteger("pkc.windows.most", 60);
        Map<String, Double> done = done(file);
        for (Window w : windows) {
            if (w.ticks() > most || only != null && !only.equals(w.from + "-" + w.to)) continue;
            if (only == null && done.getOrDefault(w.key(), 0.0) >= each) continue;
            if (hunts && only == null && !known.getOrDefault(w.key(), "").matches("open|time.*")) continue;
            double left = all - (System.nanoTime() - begin) / 1e9;
            if (left < each * 1.4 + 2.0) break;
            String text;
            try {
                text = hunts ? hunt(p, path, rows, file, w, each) : one(p, path, w, each);
            } catch (Exception e) {
                text = "ERROR " + e + "\t0\t0.0\t0\t-";
            }
            String[] f = text.split("\t");
            String line = String.format(Locale.ROOT, "%s\t%d\t%d\t%s\t%.0f\t%s", w.key(), w.landings, w.ticks(), f[0], each, String.join("\t", Arrays.copyOfRange(f, 1, f.length)));
            System.out.println(line);
            if (only != null) continue;
            try (FileWriter out = new FileWriter(file.toFile(), true)) {
                out.write(line + "\n");
            }
        }
        System.out.println("END windows " + windows.size());
    }
}

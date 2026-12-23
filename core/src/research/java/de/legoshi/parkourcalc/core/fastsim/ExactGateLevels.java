package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public final class ExactGateLevels {

    private static final double GAP = 1.0e-3;
    private static final double SOON = Double.parseDouble(System.getProperty("pkc.gate.soonTree", "2"));
    private static final int SMALL = Integer.getInteger("pkc.gate.smallTree", 400);

    private static final int LATER = Integer.getInteger("pkc.gate.later", 2);

    private static final class Level {
        double low;
        double high;
        int count;
    }

    private static final class Part {
        final TreeMap<Integer, double[]> heights = new TreeMap<Integer, double[]>();
        ProofTrail trail;
        boolean clean = true;
        String name = "";
        int depth;
    }

    private static final class Look implements ExactRun.Decide {
        final ExactDuel tree;
        final long each;
        List<List<Level>> levels;
        int places;
        boolean single;

        Look(ExactCase c, long each) {
            tree = new ExactDuel(c, () -> false, each, ExactDuel.TREE);
            this.each = each;
        }

        @Override
        public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
            levels = new ArrayList<List<Level>>();
            places = 0;
            single = true;
            for (List<ProofSearch.Entry> layer : open) {
                List<Level> out = levels(layer);
                for (Level l : out) places += l.count;
                single &= out.size() < 2;
                levels.add(out);
            }
            if (!single && places > SMALL) return UNKNOWN;
            return tree.decide(trail, open, Math.min(nanos, single ? each : (long) (SOON * 1.0e9)));
        }
    }

    private static List<Level> levels(List<ProofSearch.Entry> layer) {
        TreeMap<Double, Level> by = new TreeMap<Double, Level>();
        for (ProofSearch.Entry e : layer) {
            if (!e.alive) continue;
            Level l = by.get(e.low);
            if (l == null) {
                by.put(e.low, l = new Level());
                l.low = e.low;
                l.high = e.high;
            }
            l.high = Math.max(l.high, e.high);
            l.count++;
        }
        List<Level> out = new ArrayList<Level>();
        for (Level l : by.values()) {
            Level last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last == null || l.low > last.high + GAP) out.add(l);
            else {
                last.high = Math.max(last.high, l.high);
                last.count += l.count;
            }
        }
        return out;
    }

    private static double[] cut(List<List<Level>> levels) {
        double[] best = null;
        for (int t = 1; t < levels.size(); t++) {
            List<Level> at = levels.get(t);
            int all = 0;
            for (Level l : at) all += l.count;
            int under = 0;
            for (int i = 0; i + 1 < at.size(); i++) {
                under += at.get(i).count;
                double share = Math.min(under, all - under) / (double) all;
                if (best == null || share > best[0] + 1.0e-9) best = new double[] {share, t, 0.5 * (at.get(i).high + at.get(i + 1).low)};
            }
        }
        return best;
    }

    private static Part part(Part from, int tick, double low, double high, ProofTrail trail, boolean clean, int depth) {
        Part out = new Part();
        out.heights.putAll(from.heights);
        double[] now = out.heights.get(tick);
        out.heights.put(tick, new double[] {now == null ? low : Math.max(now[0], low), now == null ? high : Math.min(now[1], high)});
        out.trail = trail;
        out.clean = clean;
        out.depth = depth;
        out.name = from.name + " " + tick + (low == Double.NEGATIVE_INFINITY ? "<" + String.format(Locale.ROOT, "%.3f", high) : ">" + String.format(Locale.ROOT, "%.3f", low));
        return out;
    }

    public static void main(String[] args) throws Exception {
        Path folder = Paths.get(args[0]);
        double fromY = Double.parseDouble(args[1]);
        TreeMap<Integer, TreeMap<Double, ProofSet>> starts = ExactGateChain.read(folder, args[2]);
        int from = Integer.parseInt(args[3]);
        ProofSearch.Goal to = ExactGatePins.goal(ExactGatePins.numbers(args[4]));
        int limit = Integer.parseInt(args[5]);
        long each = (long) (Double.parseDouble(args[7]) * 1e9);
        long stop = System.nanoTime() + (long) (Double.parseDouble(args[8]) * 1e9);
        RouteBenchSuite.Problem p = ProofMain.load();
        FastWorld world = p.timeline == null ? p.world : p.timeline[0];
        for (int i = 0; p.timeline != null && i <= Math.min(limit + 1, p.timeline.length - 1); i++) {
            if (p.timeline[i] != world) throw new IllegalArgumentException("a block changes at tick " + i);
        }
        if (starts.get(from).size() != 1) throw new IllegalArgumentException("more than one upward speed in the start");
        double rise = starts.get(from).firstKey();
        FastPlayer start = ((FastSimulator.State) p.start).player.copy();
        ExactStart.top = new ExactStart(fromY, rise, starts.get(from).get(rise));
        if (!ExactStart.top.plain(world)) throw new IllegalArgumentException("this block top can not be a start");
        ExactStart.top.stand(start);
        int horizon = limit - from;
        ExactCase c = new ExactCase(null, world, start, to, horizon, true);
        System.out.println(String.format(Locale.ROOT, "READY %.1f s, unseen %s", (System.nanoTime() - stop) / 1e9 + Double.parseDouble(args[8]), c.unseen()));
        Deque<Part> todo = new ArrayDeque<Part>();
        Path left = folder.resolve("levels-" + args[9] + "-left.txt");
        Path told = folder.resolve("levels-" + args[9] + "-done.txt");
        if (Files.exists(left)) for (String line : Files.readAllLines(left, StandardCharsets.UTF_8)) todo.addLast(read(line));
        else {
            Part first = new Part();
            String known = System.getProperty("pkc.gate.heights");
            if (known != null) for (String one : known.split(";")) {
                String[] v = one.split(":");
                first.heights.put(Integer.parseInt(v[0]), new double[] {Double.parseDouble(v[1]), Double.parseDouble(v[2])});
            }
            todo.push(first);
            Files.write(told, ("QUESTION from " + args[2] + " " + from + " to " + args[4] + " by " + limit + " pins " + args[6] + " heights from tick " + from + ": " + known + "\n").getBytes(StandardCharsets.UTF_8));
        }
        String levels = System.getProperty("pkc.gate.allowed");
        Map<Integer, double[]> allowed = new TreeMap<Integer, double[]>();
        if (levels != null) for (String line : Files.readAllLines(Paths.get(levels), StandardCharsets.UTF_8)) {
            String[] v = line.trim().split(" ");
            double[] pairs = new double[v.length - 1];
            for (int i = 0; i < pairs.length; i++) pairs[i] = Double.parseDouble(v[i + 1]);
            allowed.put(Integer.parseInt(v[0]) - from, pairs);
        }
        if (!"-".equals(args[6])) for (String one : args[6].split(";")) {
            if (Integer.parseInt(one.split(":")[0]) >= limit) throw new IllegalArgumentException("a pin at the last tick lets no way count, use pkc.gate.exact");
        }
        ExactGateLevels all = new ExactGateLevels(c, to, from, horizon, args[6], each, stop, todo, told);
        all.allowed.putAll(allowed);
        all.kept = folder.resolve("levels-" + args[9] + "-kept.txt");
        int workers = Integer.getInteger("pkc.gate.workers", 1);
        Thread[] threads = new Thread[workers];
        for (int i = 0; i < workers; i++) {
            threads[i] = new Thread(all::work, "levels-" + i);
            threads[i].start();
        }
        for (Thread t : threads) t.join();
        if (all.broken != null) throw new IllegalStateException(all.broken);
        StringBuilder rest = new StringBuilder();
        for (Part one : todo) rest.append(write(one)).append('\n');
        Files.write(left, rest.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println("DONE " + (todo.isEmpty() && all.open == 0 ? "NOTHING LEFT" : "NOT CLOSED") + " refused " + all.refused + " open " + all.open + " cut " + all.cuts + " left " + todo.size());
        for (Part one : todo) System.out.println("LEFT" + one.name);
    }

    private final ExactCase problem;
    private final ProofSearch.Goal to;
    private final int from;
    private final int horizon;
    private final String pins;
    private final long each;
    private final long stop;
    private final Deque<Part> todo;
    private final Path told;
    private final List<ExactRun.Pass> passes = ExactRun.passes();
    private final Map<Integer, double[]> allowed = new TreeMap<Integer, double[]>();
    private Path kept;
    private int busy;
    private int refused;
    private int open;
    private int cuts;
    private Throwable broken;

    private ExactGateLevels(ExactCase problem, ProofSearch.Goal to, int from, int horizon, String pins, long each, long stop, Deque<Part> todo, Path told) {
        this.problem = problem;
        this.to = to;
        this.from = from;
        this.horizon = horizon;
        this.pins = pins;
        this.each = each;
        this.stop = stop;
        this.todo = todo;
        this.told = told;
    }

    private static String write(Part one) {
        StringBuilder out = new StringBuilder(one.depth + "|" + one.clean + "|" + one.name + "|");
        for (Map.Entry<Integer, double[]> e : one.heights.entrySet()) out.append(e.getKey()).append(':').append(e.getValue()[0]).append(':').append(e.getValue()[1]).append(';');
        return out.toString();
    }

    private static Part read(String line) {
        String[] f = line.split("\\|", -1);
        Part out = new Part();
        out.depth = Integer.parseInt(f[0]);
        out.clean = Boolean.parseBoolean(f[1]);
        out.name = f[2];
        for (String one : f[3].split(";")) {
            if (one.isEmpty()) continue;
            String[] v = one.split(":");
            out.heights.put(Integer.parseInt(v[0]), new double[] {Double.parseDouble(v[1]), Double.parseDouble(v[2])});
        }
        return out;
    }

    private void work() {
        try {
            while (true) {
                Part now;
                synchronized (todo) {
                    while (todo.isEmpty() && busy > 0 && System.nanoTime() < stop && broken == null) todo.wait(200);
                    if (todo.isEmpty() || System.nanoTime() >= stop || broken != null) return;
                    now = todo.pop();
                    busy++;
                }
                boolean ended = false;
                try {
                    ended = ask(now);
                } finally {
                    synchronized (todo) {
                        if (!ended) todo.addLast(now);
                        busy--;
                        todo.notifyAll();
                    }
                }
            }
        } catch (Throwable e) {
            synchronized (todo) {
                broken = e;
            }
        }
    }

    private void keep(List<List<Level>> levels) throws Exception {
        StringBuilder out = new StringBuilder();
        for (int t = 1; t < levels.size(); t++) {
            if (levels.get(t).isEmpty()) continue;
            out.append(from + t);
            for (Level l : levels.get(t)) out.append(' ').append(l.low - GAP).append(' ').append(l.high + GAP);
            out.append('\n');
        }
        Files.write(kept, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private boolean ask(Part now) throws Exception {
        ExactRun run = new ExactRun(problem);
        run.threads = now.depth == 0 ? Integer.getInteger("pkc.gate.rootThreads", 1) : 1;
        run.gate = new ExactGate(to);
        run.gate.heights.putAll(now.heights);
        run.gate.allowed.putAll(allowed);
        if (Boolean.getBoolean("pkc.gate.exact")) run.gate.only = horizon;
        if (!"-".equals(pins)) for (String one : pins.split(";")) {
            String[] v = one.split(":");
            run.gate.pins.put(Integer.parseInt(v[0]) - from, ExactGatePins.goal(Double.parseDouble(v[1]), Double.parseDouble(v[2]), Double.parseDouble(v[3]), Double.parseDouble(v[4]), Double.parseDouble(v[5])));
        }
        if (now.trail != null) {
            run.trail = now.trail;
            run.passes = new ArrayList<ExactRun.Pass>(passes.subList(Math.max(1, passes.size() - LATER), passes.size()));
        }
        Look look = new Look(problem, each);
        run.decide = look;
        ExactReport report = run.run(stop - System.nanoTime());
        boolean clean = now.clean && !report.unsupported && !report.leftRegion;
        double[] cut = look.levels == null ? null : cut(look.levels);
        boolean sure = report.refused >= horizon && clean;
        if (!sure && !report.found && System.nanoTime() >= stop) return false;
        if (now.depth == 0 && look.levels != null && kept != null) keep(look.levels);
        if (now.depth == 0 && Boolean.getBoolean("pkc.gate.rootOnly") && !sure) {
            System.out.println("KEPT heights " + kept);
            return true;
        }
        synchronized (todo) {
            String verdict;
            if (sure) {
                refused++;
                verdict = "REFUSED";
            } else if (report.found) {
                open++;
                verdict = "FOUND";
            } else if (cut == null) {
                open++;
                verdict = "OPEN";
            } else {
                cuts++;
                verdict = String.format(Locale.ROOT, "CUT at %d %.4f share %.2f", from + (int) cut[1], cut[2], cut[0]);
                todo.push(part(now, (int) cut[1], cut[2], Double.POSITIVE_INFINITY, run.trail, clean, now.depth + 1));
                todo.push(part(now, (int) cut[1], Double.NEGATIVE_INFINITY, cut[2], run.trail, clean, now.depth + 1));
            }
            StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "PART depth %d%s | %s places %d seconds %.1f passes %d clean %s", now.depth, now.name, verdict, look.places, report.seconds, report.passes, clean));
            if ("OPEN".equals(verdict) || "FOUND".equals(verdict)) {
                line.append("\nHEIGHTS");
                for (int t = 0; look.levels != null && t < look.levels.size(); t++) if (!look.levels.get(t).isEmpty()) line.append(String.format(Locale.ROOT, " %d:%.4f", from + t, look.levels.get(t).get(0).low));
                line.append("\nPART ").append(write(now));
            }
            System.out.println(line);
            Files.write(told, (line + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        return true;
    }
}

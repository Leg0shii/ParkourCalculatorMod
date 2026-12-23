package de.legoshi.parkourcalc.core.fastsim;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public final class ExactGateChain {

    private ExactGateChain() {
    }

    private static double[] numbers(String text) {
        String[] parts = text.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < out.length; i++) out[i] = Double.parseDouble(parts[i]);
        return out;
    }

    static TreeMap<Integer, TreeMap<Double, ProofSet>> read(Path folder, String gate) {
        TreeMap<Integer, TreeMap<Double, ProofSet>> out = new TreeMap<Integer, TreeMap<Double, ProofSet>>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, gate + "-from-*.sets")) {
            for (Path file : files) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.startsWith("#") || line.trim().isEmpty()) continue;
                    String[] f = line.trim().split(" ");
                    double[] h = new double[f.length - 1];
                    for (int i = 0; i < h.length; i++) h[i] = Double.parseDouble(f[i + 1]);
                    String[] own = f[0].split("@");
                    add(out, Integer.parseInt(own[0]), own.length > 1 ? Double.parseDouble(own[1]) : ExactGate.REST, new ProofSet(h));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    private static void add(TreeMap<Integer, TreeMap<Double, ProofSet>> all, int tick, double rise, ProofSet set) {
        TreeMap<Double, ProofSet> own = all.get(tick);
        if (own == null) all.put(tick, own = new TreeMap<Double, ProofSet>());
        ProofSet known = own.get(rise);
        if (known == null || set == null) own.put(rise, set);
        else known.join(set);
    }

    static TreeMap<Double, ProofSet> rises(String gate, int first, int last) {
        Path path = Paths.get(gate);
        TreeMap<Integer, TreeMap<Double, ProofSet>> out = new TreeMap<Integer, TreeMap<Double, ProofSet>>();
        for (TreeMap<Double, ProofSet> tick : read(path.getParent(), path.getFileName().toString()).subMap(first, true, last, true).values()) {
            for (Map.Entry<Double, ProofSet> e : tick.entrySet()) add(out, 0, e.getKey(), e.getValue().copy());
        }
        if (out.isEmpty()) throw new IllegalArgumentException("no set of " + gate + " from " + first + " to " + last);
        return out.get(0);
    }

    static ProofSet joined(String gate, int first, int last) {
        TreeMap<Double, ProofSet> all = rises(gate, first, last);
        if (all.size() != 1 || all.firstKey() != ExactGate.REST) throw new IllegalArgumentException("more than one speed upward at " + gate);
        return all.firstEntry().getValue();
    }

    static void write(StringBuilder out, int tick, TreeMap<Double, ProofSet> rises) {
        for (Map.Entry<Double, ProofSet> e : rises.entrySet()) {
            out.append(tick);
            if (e.getKey() != ExactGate.REST) out.append('@').append(e.getKey());
            ProofSet set = e.getValue();
            for (int a = 0; a < ProofSet.ANGLES; a++) {
                for (int k = 0; k < ProofSet.COUNT; k++) out.append(' ').append(set.at(a, ProofSet.LEADS[k]));
                out.append(' ').append(set.supportSpeed(ProofSet.PX[a], ProofSet.PZ[a]));
            }
            out.append('\n');
        }
    }

    static String describe(ProofSet s) {
        return String.format(Locale.ROOT, "x %.3f..%.3f z %.3f..%.3f vx %+.3f..%+.3f vz %+.3f..%+.3f", -s.support(-1, 0, 0), s.support(1, 0, 0), -s.support(0, -1, 0), s.support(0, 1, 0),
                -s.supportSpeed(-1, 0), s.supportSpeed(1, 0), -s.supportSpeed(0, -1), s.supportSpeed(0, 1));
    }

    public static void main(String[] args) throws Exception {
        Path folder = Paths.get(args[0]);
        String from = args[1];
        double[] own = "start".equals(from) ? null : numbers(args[2]);
        String to = args[3];
        double[] g = numbers(args[4]);
        int limit = Integer.parseInt(args[5]);
        double seconds = Double.parseDouble(args[6]);
        int part = args.length > 7 ? Integer.parseInt(args[7]) : 0;
        int parts = args.length > 8 ? Integer.parseInt(args[8]) : 1;
        RouteBenchSuite.Problem p = ProofMain.load();
        FastWorld world = p.timeline == null ? p.world : p.timeline[0];
        for (int i = 0; p.timeline != null && i <= Math.min(limit + 1, p.timeline.length - 1); i++) {
            if (p.timeline[i] != world) throw new IllegalArgumentException("a block changes at tick " + i);
        }
        ProofSearch.Goal goal = new ProofSearch.Goal(g[1], g[2], g[3], g[4], g[0], ExactCase.GOAL_TOLERANCE);
        double[] ban = System.getProperty("pkc.gate.ban") == null ? null : numbers(System.getProperty("pkc.gate.ban"));
        TreeMap<Integer, TreeMap<Double, ProofSet>> starts = new TreeMap<Integer, TreeMap<Double, ProofSet>>();
        if (own == null) add(starts, 0, 0.0, null);
        else starts = read(folder, from);
        List<double[]> all = new ArrayList<double[]>();
        for (Map.Entry<Integer, TreeMap<Double, ProofSet>> e : starts.entrySet()) for (double rise : e.getValue().keySet()) all.add(new double[] {e.getKey(), rise});
        for (int i = 0; i < all.size(); i++) {
            if (i % parts != part) continue;
            int tick = (int) all.get(i)[0];
            double rise = all.get(i)[1];
            Path file = folder.resolve(to + "-from-" + from + "-" + tick + (rise == ExactGate.REST || own == null ? "" : "@" + rise) + ".sets");
            if (tick >= limit || Files.exists(file)) continue;
            FastPlayer start = ((FastSimulator.State) p.start).player.copy();
            ExactStart.top = null;
            if (own != null) {
                ExactStart.top = new ExactStart(own[0], rise, starts.get(tick).get(rise));
                if (!ExactStart.top.plain(world)) throw new IllegalArgumentException("this block top can not be a start");
                ExactStart.top.stand(start);
            }
            ExactRun run = new ExactRun(new ExactCase(null, world, start, goal, limit - tick, true));
            run.gate = new ExactGate(goal);
            if (ban != null) run.gate.banned = new ProofSearch.Goal(ban[1], ban[2], ban[3], ban[4], ban[0], ExactCase.GOAL_TOLERANCE);
            if (Boolean.getBoolean("pkc.gate.told")) run.say = System.out::println;
            ExactReport report = run.run((long) (seconds * 1e9));
            boolean none = report.refused >= limit - tick && report.certain();
            Map<Integer, TreeMap<Double, ProofSet>> found = run.gate.arrivals();
            System.out.println(String.format(Locale.ROOT, "FROM %s at %d rise %+.4f TO %s by %d: %s passes %d nodes %d seconds %.1f%s", from, tick, rise, to, limit, none ? "NONE" : found == null ? "NOTHING KNOWN"
                    : "first " + (tick + (found.isEmpty() ? 0 : ((TreeMap<Integer, TreeMap<Double, ProofSet>>) found).firstKey())), report.passes, report.nodes, report.seconds, report.certain() ? "" : " NOT CERTAIN unsupported " + report.unsupported + " left " + report.leftRegion + " unseen " + report.problem.unseen()));
            if (!none && found == null) continue;
            StringBuilder out = new StringBuilder("# " + from + " " + tick + " rise " + rise + " to " + to + " by " + limit + "\n");
            if (!none) {
                for (Map.Entry<Integer, TreeMap<Double, ProofSet>> at : found.entrySet()) {
                    write(out, tick + at.getKey(), at.getValue());
                    for (Map.Entry<Double, ProofSet> e : at.getValue().entrySet()) {
                        System.out.println(String.format(Locale.ROOT, "   %d rise %+.4f %s", tick + at.getKey(), e.getKey(), describe(e.getValue())));
                    }
                }
            }
            Files.write(file, out.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
}

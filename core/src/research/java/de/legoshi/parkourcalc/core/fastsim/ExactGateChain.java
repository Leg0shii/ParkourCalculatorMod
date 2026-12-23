package de.legoshi.parkourcalc.core.fastsim;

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

    static TreeMap<Integer, ProofSet> read(Path folder, String gate) throws Exception {
        TreeMap<Integer, ProofSet> out = new TreeMap<Integer, ProofSet>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, gate + "-from-*.sets")) {
            for (Path file : files) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.startsWith("#") || line.trim().isEmpty()) continue;
                    String[] f = line.trim().split(" ");
                    double[] h = new double[f.length - 1];
                    for (int i = 0; i < h.length; i++) h[i] = Double.parseDouble(f[i + 1]);
                    int tick = Integer.parseInt(f[0]);
                    ProofSet set = new ProofSet(h);
                    ProofSet known = out.get(tick);
                    if (known == null) out.put(tick, set);
                    else known.join(set);
                }
            }
        }
        return out;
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
        TreeMap<Integer, ProofSet> starts = new TreeMap<Integer, ProofSet>();
        if (own == null) starts.put(0, null);
        else starts = read(folder, from);
        List<Integer> ticks = new ArrayList<Integer>(starts.keySet());
        for (int i = 0; i < ticks.size(); i++) {
            if (i % parts != part) continue;
            int tick = ticks.get(i);
            Path file = folder.resolve(to + "-from-" + from + "-" + tick + ".sets");
            if (tick >= limit || Files.exists(file)) continue;
            FastPlayer start = ((FastSimulator.State) p.start).player.copy();
            ExactStart.top = null;
            if (own != null) {
                ExactStart.top = new ExactStart(own[0], starts.get(tick));
                if (!ExactStart.top.plain(world)) throw new IllegalArgumentException("this block top can not be a start");
                ExactStart.top.stand(start);
            }
            ExactRun run = new ExactRun(new ExactCase(null, world, start, goal, limit - tick, true));
            run.gate = new ExactGate(goal);
            if (Boolean.getBoolean("pkc.gate.told")) run.say = System.out::println;
            ExactReport report = run.run((long) (seconds * 1e9));
            boolean none = report.refused >= limit - tick && report.certain();
            Map<Integer, ProofSet> found = run.gate.arrivals();
            System.out.println(String.format(Locale.ROOT, "FROM %s at %d TO %s by %d: %s passes %d nodes %d seconds %.1f%s", from, tick, to, limit, none ? "NONE" : found == null ? "NOTHING KNOWN"
                    : "first " + (tick + (found.isEmpty() ? 0 : ((TreeMap<Integer, ProofSet>) found).firstKey())), report.passes, report.nodes, report.seconds, report.certain() ? "" : " NOT CERTAIN"));
            if (!none && found == null) continue;
            StringBuilder out = new StringBuilder("# " + from + " " + tick + " to " + to + " by " + limit + "\n");
            if (!none) {
                for (Map.Entry<Integer, ProofSet> e : found.entrySet()) {
                    System.out.println("   " + (tick + e.getKey()) + " " + describe(e.getValue()));
                    out.append(tick + e.getKey());
                    ProofSet set = e.getValue();
                    for (int a = 0; a < ProofSet.ANGLES; a++) {
                        for (int k = 0; k < ProofSet.COUNT; k++) out.append(' ').append(set.at(a, ProofSet.LEADS[k]));
                        out.append(' ').append(set.supportSpeed(ProofSet.PX[a], ProofSet.PZ[a]));
                    }
                    out.append('\n');
                }
            }
            Files.write(file, out.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
}

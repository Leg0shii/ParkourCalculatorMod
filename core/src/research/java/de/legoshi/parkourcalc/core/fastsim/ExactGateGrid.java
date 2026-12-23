package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public final class ExactGateGrid {

    private ExactGateGrid() {
    }

    private static double[] numbers(String text) {
        String[] parts = text.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < out.length; i++) out[i] = Double.parseDouble(parts[i]);
        return out;
    }

    private static ProofSearch.Goal goal(double[] g) {
        return new ProofSearch.Goal(g[1], g[2], g[3], g[4], g[0], ExactCase.GOAL_TOLERANCE);
    }

    private static ExactCase stand(FastWorld world, FastPlayer from, double y, double rise, ProofSet set, ProofSearch.Goal to, int horizon) {
        FastPlayer start = from.copy();
        ExactStart.top = new ExactStart(y, rise, set);
        if (!ExactStart.top.plain(world)) throw new IllegalArgumentException("this block top can not be a start");
        ExactStart.top.stand(start);
        return new ExactCase(null, world, start, to, horizon, true);
    }

    public static void main(String[] args) throws Exception {
        Path folder = Paths.get(args[0]);
        double fromY = Double.parseDouble(args[1]);
        TreeMap<Integer, TreeMap<Double, ProofSet>> starts = ExactGateChain.read(folder, args[2]);
        double[] middle = numbers(args[3]);
        int cellsX = Integer.parseInt(args[4]);
        int cellsZ = Integer.parseInt(args[5]);
        int middleLimit = Integer.parseInt(args[6]);
        double[] to = numbers(args[7]);
        int limit = Integer.parseInt(args[8]);
        double each = Double.parseDouble(args[9]);
        double last = Double.parseDouble(args[10]);
        int part = Integer.parseInt(args[11]);
        int parts = Integer.parseInt(args[12]);
        long stop = System.nanoTime() + (long) (Double.parseDouble(args[13]) * 1e9);
        RouteBenchSuite.Problem p = ProofMain.load();
        FastWorld world = p.timeline == null ? p.world : p.timeline[0];
        for (int i = 0; p.timeline != null && i <= Math.min(limit + 1, p.timeline.length - 1); i++) {
            if (p.timeline[i] != world) throw new IllegalArgumentException("a block changes at tick " + i);
        }
        FastPlayer from = ((FastSimulator.State) p.start).player;
        for (int cell = 0; cell < cellsX * cellsZ; cell++) {
            if (cell % parts != part) continue;
            int i = cell % cellsX;
            int k = cell / cellsX;
            double wideX = (middle[2] - middle[1]) / cellsX;
            double wideZ = (middle[4] - middle[3]) / cellsZ;
            double[] own = {middle[0], middle[1] + i * wideX, middle[1] + (i + 1) * wideX, middle[3] + k * wideZ, middle[3] + (k + 1) * wideZ};
            String label = "cell" + i + "_" + k;
            TreeMap<Integer, TreeMap<Double, ProofSet>> rough = new TreeMap<Integer, TreeMap<Double, ProofSet>>();
            for (Map.Entry<Integer, TreeMap<Double, ProofSet>> at : ExactGateChain.read(folder, args[14]).entrySet()) {
                for (Map.Entry<Double, ProofSet> state : at.getValue().entrySet()) {
                    ProofSet cut = state.getValue().cutPlace(ProofSet.X, own[1], own[2]);
                    if (cut != null) cut = cut.cutPlace(ProofSet.Z, own[3], own[4]);
                    if (cut == null || cut.empty() || at.getKey() >= limit) continue;
                    if (!rough.containsKey(at.getKey())) rough.put(at.getKey(), new TreeMap<Double, ProofSet>());
                    rough.get(at.getKey()).put(state.getKey(), cut.in(ExactSetShape.USUAL).copy());
                }
            }
            TreeMap<Integer, TreeMap<Double, ProofSet>> open = ask(world, from, middle[0], rough, goal(to), limit, last, stop, folder, label, "rough", part);
            if (open == null) return;
            if (open.isEmpty()) continue;
            int until = Math.min(middleLimit, open.lastKey());
            for (Map.Entry<Integer, TreeMap<Double, ProofSet>> begin : starts.entrySet()) {
                int tick = begin.getKey();
                if (tick >= until) continue;
                for (Map.Entry<Double, ProofSet> state : begin.getValue().entrySet()) {
                    String name = label + "-from-" + args[2] + "-" + tick + "@" + state.getKey();
                    Path file = folder.resolve(name + ".sets");
                    if (Files.exists(file)) continue;
                    if (System.nanoTime() + (long) (each * 1e9) > stop) return;
                    ExactCase c = stand(world, from, fromY, state.getKey(), state.getValue(), goal(own), until - tick);
                    ExactRun run = new ExactRun(c);
                    run.gate = new ExactGate(goal(own));
                    ExactReport report = run.run((long) (each * 1e9));
                    boolean none = report.refused >= until - tick && report.certain();
                    Map<Integer, TreeMap<Double, ProofSet>> found = run.gate.arrivals();
                    System.out.println(String.format(Locale.ROOT, "%s by %d: %s passes %d seconds %.1f%s", name, until, none ? "NONE" : found == null ? "UNKNOWN" : "first " + (tick + ((TreeMap<Integer, TreeMap<Double, ProofSet>>) found).firstKey()),
                            report.passes, report.seconds, report.certain() ? "" : " NOT CERTAIN"));
                    if (!none && (found == null || !report.certain())) continue;
                    StringBuilder out = new StringBuilder("# " + name + "\n");
                    if (!none) for (Map.Entry<Integer, TreeMap<Double, ProofSet>> at : found.entrySet()) ExactGateChain.write(out, tick + at.getKey(), at.getValue());
                    Files.write(file, out.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            TreeMap<Integer, TreeMap<Double, ProofSet>> sharp = ExactGateChain.read(folder, label);
            sharp.keySet().retainAll(open.keySet());
            if (ask(world, from, middle[0], sharp, goal(to), limit, last, stop, folder, label, "sharp", part) == null) return;
        }
        System.out.println("ALL CELLS DONE part " + part);
    }

    private static TreeMap<Integer, TreeMap<Double, ProofSet>> ask(FastWorld world, FastPlayer from, double y, TreeMap<Integer, TreeMap<Double, ProofSet>> sets, ProofSearch.Goal to, int limit, double seconds, long stop,
            Path folder, String label, String kind, int part) throws Exception {
        Path told = folder.resolve("ends-" + part + ".txt");
        String known = Files.exists(told) ? new String(Files.readAllBytes(told), StandardCharsets.UTF_8) : "";
        TreeMap<Integer, TreeMap<Double, ProofSet>> open = new TreeMap<Integer, TreeMap<Double, ProofSet>>();
        for (Map.Entry<Integer, TreeMap<Double, ProofSet>> at : sets.entrySet()) {
            for (Map.Entry<Double, ProofSet> state : at.getValue().entrySet()) {
                String name = String.format(Locale.ROOT, "END %s %s tick %d rise %.4f to %d:", kind, label, at.getKey(), state.getKey(), limit);
                int before = known.indexOf(name);
                boolean refused;
                if (before >= 0) {
                    refused = known.startsWith(" REFUSED", before + name.length());
                } else {
                    if (System.nanoTime() + (long) (seconds * 1e9) > stop) return null;
                    int horizon = limit - at.getKey();
                    ExactCase c = stand(world, from, y, state.getKey(), state.getValue(), to, horizon);
                    ExactRun run = new ExactRun(c);
                    long nanos = (long) (seconds * 1e9);
                    run.decide = new ExactDuel(c, () -> false, nanos, "tree");
                    ExactReport report = run.run(nanos);
                    refused = report.refused >= horizon && report.certain();
                    String line = String.format(Locale.ROOT, "%s %s seconds %.1f%s %s", name, refused ? "REFUSED" : report.open == null ? "OPEN" : "OPEN " + (at.getKey() + report.open.ticks()),
                            report.seconds, report.certain() ? "" : " NOT CERTAIN", ExactGateChain.describe(state.getValue()));
                    System.out.println(line);
                    Files.write(told, (line + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                }
                if (refused) continue;
                if (!open.containsKey(at.getKey())) open.put(at.getKey(), new TreeMap<Double, ProofSet>());
                open.get(at.getKey()).put(state.getKey(), state.getValue());
            }
        }
        return open;
    }
}

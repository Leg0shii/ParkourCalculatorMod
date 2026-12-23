package de.legoshi.parkourcalc.core.fastsim;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public final class ExactGatePins {

    private ExactGatePins() {
    }

    private static double[] numbers(String text) {
        String[] parts = text.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < out.length; i++) out[i] = Double.parseDouble(parts[i]);
        return out;
    }

    private static ProofSearch.Goal goal(double... g) {
        return new ProofSearch.Goal(g[1], g[2], g[3], g[4], g[0], ExactCase.GOAL_TOLERANCE);
    }

    private static List<String> names(Path folder) throws IOException {
        List<String> out = new ArrayList<String>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
            for (Path file : files) out.add(file.getFileName().toString());
        }
        Collections.sort(out);
        return out;
    }

    private static void put(Path todo, int depth, int tick, String from, double x0, double x1, double z0, double z1) throws IOException {
        Files.createFile(todo.resolve(String.format(Locale.ROOT, "%d_%d_%s_%s_%s_%s_%s", depth, tick, from, x0, x1, z0, z1)));
    }

    private static void make(Path folder, TreeMap<Integer, TreeMap<Double, ProofSet>> starts, double[] middle, int each, int limit) throws IOException {
        for (String name : new String[] {"todo", "busy", "done"}) Files.createDirectories(folder.resolve(name));
        int count = 0;
        for (Map.Entry<Integer, TreeMap<Double, ProofSet>> at : starts.entrySet()) {
            for (double rise : at.getValue().keySet()) {
                for (int tick = at.getKey() + 1; tick < limit; tick++) {
                    for (int i = 0; i < each; i++) {
                        for (int k = 0; k < each; k++) {
                            put(folder.resolve("todo"), 0, tick, at.getKey() + "@" + rise, middle[1] + (middle[2] - middle[1]) * i / each, middle[1] + (middle[2] - middle[1]) * (i + 1) / each,
                                    middle[3] + (middle[4] - middle[3]) * k / each, middle[3] + (middle[4] - middle[3]) * (k + 1) / each);
                            count++;
                        }
                    }
                }
            }
        }
        System.out.println("MADE " + count + " questions, starts at " + starts.keySet());
    }

    private static String take(Path folder) throws IOException, InterruptedException {
        while (true) {
            for (String name : names(folder.resolve("todo"))) {
                try {
                    Files.move(folder.resolve("todo").resolve(name), folder.resolve("busy").resolve(name), StandardCopyOption.ATOMIC_MOVE);
                    return name;
                } catch (IOException taken) {
                    continue;
                }
            }
            if (names(folder.resolve("busy")).isEmpty() && names(folder.resolve("todo")).isEmpty()) return null;
            Thread.sleep(500);
        }
    }

    public static void main(String[] args) throws Exception {
        Path folder = Paths.get(args[0]);
        double fromY = Double.parseDouble(args[1]);
        TreeMap<Integer, TreeMap<Double, ProofSet>> starts = ExactGateChain.read(folder, args[2]);
        double[] middle = numbers(args[3]);
        ProofSearch.Goal to = goal(numbers(args[4]));
        int limit = Integer.parseInt(args[5]);
        if ("make".equals(args[6])) {
            make(folder, starts, middle, Integer.parseInt(args[7]), limit);
            return;
        }
        double each = Double.parseDouble(args[6]);
        int deepest = Integer.parseInt(args[7]);
        long stop = System.nanoTime() + (long) (Double.parseDouble(args[8]) * 1e9);
        Path todo = folder.resolve("todo");
        RouteBenchSuite.Problem p = ProofMain.load();
        FastWorld world = p.timeline == null ? p.world : p.timeline[0];
        for (int i = 0; p.timeline != null && i <= Math.min(limit + 1, p.timeline.length - 1); i++) {
            if (p.timeline[i] != world) throw new IllegalArgumentException("a block changes at tick " + i);
        }
        FastPlayer real = ((FastSimulator.State) p.start).player;
        while (System.nanoTime() < stop) {
            String name = take(folder);
            if (name == null) {
                System.out.println("ALL PINS DONE");
                return;
            }
            String[] f = name.split("_");
            int depth = Integer.parseInt(f[0]);
            int tick = Integer.parseInt(f[1]);
            int from = Integer.parseInt(f[2].split("@")[0]);
            double rise = Double.parseDouble(f[2].split("@")[1]);
            double[] cell = {Double.parseDouble(f[3]), Double.parseDouble(f[4]), Double.parseDouble(f[5]), Double.parseDouble(f[6])};
            FastPlayer start = real.copy();
            ExactStart.top = new ExactStart(fromY, rise, starts.get(from).get(rise));
            if (!ExactStart.top.plain(world)) throw new IllegalArgumentException("this block top can not be a start");
            ExactStart.top.stand(start);
            int horizon = limit - from;
            ExactCase c = new ExactCase(null, world, start, to, horizon, true);
            ExactRun run = new ExactRun(c);
            run.gate = new ExactGate(to);
            run.gate.pinTick = tick - from;
            run.gate.pinned = goal(middle[0], cell[0], cell[1], cell[2], cell[3]);
            long nanos = Math.min((long) (each * (1 << depth) * 1e9), Math.max(1L, stop - System.nanoTime()));
            boolean whole = nanos == (long) (each * (1 << depth) * 1e9);
            run.decide = new ExactDuel(c, () -> false, nanos, "tree");
            ExactReport report = run.run(nanos);
            boolean refused = report.refused >= horizon && report.certain();
            if (!refused && !whole) {
                Files.move(folder.resolve("busy").resolve(name), todo.resolve(name), StandardCopyOption.ATOMIC_MOVE);
                break;
            }
            String line = String.format(Locale.ROOT, "PIN %s %s seconds %.1f%s", name, refused ? "REFUSED" : report.open == null ? "OPEN" : "OPEN " + (from + report.open.ticks()), report.seconds,
                    report.certain() ? "" : " NOT CERTAIN unsupported " + report.unsupported + " left " + report.leftRegion + " unseen " + report.problem.unseen());
            System.out.println(line);
            Files.write(folder.resolve("pins-" + args[9] + ".txt"), (line + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            if (!refused && depth < deepest) {
                double x = 0.5 * (cell[0] + cell[1]);
                double z = 0.5 * (cell[2] + cell[3]);
                put(todo, depth + 1, tick, f[2], cell[0], x, cell[2], z);
                put(todo, depth + 1, tick, f[2], x, cell[1], cell[2], z);
                put(todo, depth + 1, tick, f[2], cell[0], x, z, cell[3]);
                put(todo, depth + 1, tick, f[2], x, cell[1], z, cell[3]);
            }
            Files.move(folder.resolve("busy").resolve(name), folder.resolve("done").resolve((refused ? "R" : depth < deepest ? "S" : "OPEN") + "_" + name), StandardCopyOption.ATOMIC_MOVE);
        }
        System.out.println("LEFT " + names(todo).size());
    }
}

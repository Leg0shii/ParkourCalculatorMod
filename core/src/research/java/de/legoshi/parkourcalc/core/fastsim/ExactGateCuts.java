package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public final class ExactGateCuts {

    private static final double SPEED_WEIGHT = Double.parseDouble(System.getProperty("pkc.gate.speedweight", "6"));

    private ExactGateCuts() {
    }

    private static double[] extent(ProofSet s) {
        return new double[] {-s.support(-1, 0, 0), s.support(1, 0, 0), -s.support(0, -1, 0), s.support(0, 1, 0), -s.supportSpeed(-1, 0), s.supportSpeed(1, 0), -s.supportSpeed(0, -1), s.supportSpeed(0, 1)};
    }

    private static ProofSet cut(ProofSet set, double[] box) {
        ProofSet part = set.cutPlaces(box[0], box[1], box[2], box[3]);
        if (part != null) part = part.cutSpeed(ProofSet.X, box[4], box[5]);
        if (part != null) part = part.cutSpeed(ProofSet.Z, box[6], box[7]);
        return part == null || part.empty() ? null : part;
    }

    private static String name(int depth, String state, double[] box) {
        StringBuilder out = new StringBuilder(depth + "_" + state);
        for (double v : box) out.append('_').append(v);
        return out.toString();
    }

    public static void main(String[] args) throws Exception {
        Path folder = Paths.get(args[0]);
        double fromY = Double.parseDouble(args[1]);
        TreeMap<Integer, TreeMap<Double, ProofSet>> starts = ExactGateChain.read(folder, args[2]);
        ProofSearch.Goal to = ExactGatePins.goal(ExactGatePins.numbers(args[3]));
        int limit = Integer.parseInt(args[4]);
        Path todo = folder.resolve("todo");
        if ("make".equals(args[5])) {
            for (String own : new String[] {"todo", "busy", "done"}) Files.createDirectories(folder.resolve(own));
            int count = 0;
            for (Map.Entry<Integer, TreeMap<Double, ProofSet>> at : starts.entrySet()) {
                if (at.getKey() >= limit) continue;
                for (Map.Entry<Double, ProofSet> state : at.getValue().entrySet()) {
                    double[] box = extent(state.getValue());
                    for (int i = 0; i < 8; i++) box[i] = i % 2 == 0 ? Math.floor(box[i] * 100 - 1) / 100 : Math.ceil(box[i] * 100 + 1) / 100;
                    Files.createFile(todo.resolve(name(0, at.getKey() + "@" + state.getKey(), box)));
                    count++;
                }
            }
            System.out.println("MADE " + count + " questions, starts at " + starts.keySet());
            return;
        }
        double each = Double.parseDouble(args[5]);
        int deepest = Integer.parseInt(args[6]);
        long stop = System.nanoTime() + (long) (Double.parseDouble(args[7]) * 1e9);
        RouteBenchSuite.Problem p = ProofMain.load();
        FastWorld world = p.timeline == null ? p.world : p.timeline[0];
        for (int i = 0; p.timeline != null && i <= Math.min(limit + 1, p.timeline.length - 1); i++) {
            if (p.timeline[i] != world) throw new IllegalArgumentException("a block changes at tick " + i);
        }
        FastPlayer real = ((FastSimulator.State) p.start).player;
        while (System.nanoTime() < stop) {
            String name = ExactGatePins.take(folder);
            if (name == null) {
                System.out.println("ALL CUTS DONE");
                return;
            }
            String[] f = name.split("_");
            int depth = Integer.parseInt(f[0]);
            int from = Integer.parseInt(f[1].split("@")[0]);
            double rise = Double.parseDouble(f[1].split("@")[1]);
            double[] box = new double[8];
            for (int i = 0; i < 8; i++) box[i] = Double.parseDouble(f[2 + i]);
            ProofSet part = cut(starts.get(from).get(rise), box);
            double time = each * (1 << depth / 4);
            boolean refused = part == null;
            boolean whole = true;
            String line = "CUT " + name + " EMPTY";
            if (part != null) {
                FastPlayer start = real.copy();
                ExactStart.top = new ExactStart(fromY, rise, part);
                if (!ExactStart.top.plain(world)) throw new IllegalArgumentException("this block top can not be a start");
                ExactStart.top.stand(start);
                int horizon = limit - from;
                ExactCase c = new ExactCase(null, world, start, to, horizon, true);
                ExactRun run = new ExactRun(c);
                long nanos = Math.min((long) (time * 1e9), Math.max(1L, stop - System.nanoTime()));
                whole = nanos == (long) (time * 1e9);
                run.decide = new ExactDuel(c, () -> false, nanos, "tree");
                ExactReport report = run.run(nanos);
                refused = report.refused >= horizon && report.certain();
                line = String.format(Locale.ROOT, "CUT %s %s seconds %.1f%s", name, refused ? "REFUSED" : report.open == null ? "OPEN" : "OPEN " + (from + report.open.ticks()), report.seconds,
                        report.certain() ? "" : " NOT CERTAIN unsupported " + report.unsupported + " left " + report.leftRegion + " unseen " + report.problem.unseen());
            }
            if (!refused && !whole) {
                Files.move(folder.resolve("busy").resolve(name), todo.resolve(name), StandardCopyOption.ATOMIC_MOVE);
                break;
            }
            System.out.println(line);
            Files.write(folder.resolve("cuts-" + args[8] + ".txt"), (line + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            if (!refused && depth < deepest) {
                double[] now = extent(part);
                int axis = 0;
                double widest = -1.0;
                for (int i = 0; i < 4; i++) {
                    double wide = (now[2 * i + 1] - now[2 * i]) * (i < 2 ? 1.0 : SPEED_WEIGHT);
                    if (wide > widest) {
                        widest = wide;
                        axis = i;
                    }
                }
                double half = 0.5 * (now[2 * axis] + now[2 * axis + 1]);
                double[] low = box.clone();
                double[] high = box.clone();
                low[2 * axis + 1] = half;
                high[2 * axis] = half;
                Files.createFile(todo.resolve(name(depth + 1, f[1], low)));
                Files.createFile(todo.resolve(name(depth + 1, f[1], high)));
            }
            Files.move(folder.resolve("busy").resolve(name), folder.resolve("done").resolve((refused ? "R" : depth < deepest ? "S" : "OPEN") + "_" + name), StandardCopyOption.ATOMIC_MOVE);
        }
        System.out.println("LEFT " + ExactGatePins.names(todo).size());
    }
}

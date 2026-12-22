package de.legoshi.parkourcalc.core.fastsim;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExactSweep {

    private static final int LEAST = 6;
    private static final int REACH = 45;
    private static final double WORTH = 20.0;
    private static final int AIR = Integer.getInteger("pkc.sweep.air", 6);

    private final ExactPieces pieces;
    private final Path file;
    private final long deadline;
    private final int overlap = Integer.getInteger("pkc.sweep.overlap", 10);
    private final int most = Integer.getInteger("pkc.sweep.most", 110);
    private final int[] windows;
    private List<String> rows;
    private List<FastPlayer> path;

    private ExactSweep(RouteBenchSuite.Problem problem, Path file, long deadline) throws Exception {
        this.pieces = new ExactPieces(problem);
        this.file = file;
        this.deadline = deadline;
        this.rows = ExactPieces.read(file);
        String[] f = System.getProperty("pkc.sweep.windows", "30,45,60,80,100").split(",");
        windows = new int[f.length];
        for (int i = 0; i < f.length; i++) windows[i] = Integer.parseInt(f[i]);
    }

    private static List<String> joined(List<String> rows, int at, List<ExactLand.Move> moves) {
        List<String> out = new ArrayList<String>(rows.subList(0, at));
        for (ExactLand.Move m : moves) out.add(m.keys + " " + m.yaw);
        return out;
    }

    private ExactPieces.Answer ask(List<String> from, int at, ExactPieces.Stop stop, int ticks, String what) throws Exception {
        long begin = System.nanoTime();
        FastPlayer now = pieces.play(from.subList(0, at), new ArrayList<FastPlayer>());
        ExactPieces.Answer a = pieces.ask(now, at, stop.goal, ticks, path.subList(Math.max(0, stop.tick - ticks - 1), stop.tick + 1));
        String word = a.moves != null ? "LANDS " + a.moves.size() : a.refused ? "REFUSED" : "OPEN";
        System.out.println(String.format(Locale.ROOT, "%s from %d to %d y %.2f in %d: %s seconds %.1f %s", what, at, stop.tick, stop.goal.y, ticks, word, (System.nanoTime() - begin) / 1e9, a.note));
        return a;
    }

    private List<String> rest(List<String> start, List<ExactPieces.Stop> stops, int next, int saved) throws Exception {
        List<String> now = start;
        int k = next;
        while (k < stops.size()) {
            int at = Math.max(0, now.size() - overlap);
            int far = k;
            while (far + 1 < stops.size() && stops.get(far + 1).tick - saved - at <= REACH) far++;
            List<ExactLand.Move> found = null;
            for (int s = far; s >= k && found == null && System.nanoTime() < deadline; s--) {
                found = ask(now, at, stops.get(s), stops.get(s).tick - saved - at, "  THEN").moves;
                far = s;
            }
            if (found == null) return null;
            now = joined(now, at, found);
            k = far + 1;
        }
        return now;
    }

    private boolean real(List<ExactPieces.Stop> stops, int i) {
        int tick = stops.get(i).tick;
        int air = 1;
        while (air < tick && !path.get(tick - air).onGround) air++;
        return air >= AIR || i + 1 == stops.size();
    }

    private boolean kept(List<String> whole) throws Exception {
        rows = whole;
        ExactPieces.write(file, rows);
        System.out.println("ROUTE " + rows.size());
        return true;
    }

    private boolean onward(List<ExactPieces.Stop> stops, int i, int at, List<ExactLand.Move> moves) throws Exception {
        List<String> whole = joined(rows, at, moves);
        int last = i;
        for (int k = i + 1; k < stops.size(); k++) {
            if (!real(stops, k)) continue;
            ExactPieces.Stop stop = stops.get(k);
            if (stop.tick - at > most || System.nanoTime() > deadline) break;
            ExactPieces.Answer a = ask(rows, at, stop, stop.tick - at - 1, " FAR");
            if (a.refused) return false;
            if (a.moves == null) break;
            whole = joined(rows, at, a.moves);
            last = k;
        }
        if (last + 1 == stops.size()) return kept(whole);
        ExactPieces.write(Paths.get(file + ".part"), whole);
        whole = rest(whole, stops, last + 1, stops.get(last).tick - whole.size());
        if (whole != null) return kept(whole);
        System.out.println("LOST after " + stops.get(last).tick);
        return false;
    }

    private boolean shorter(List<ExactPieces.Stop> stops, int i) throws Exception {
        ExactPieces.Stop stop = stops.get(i);
        for (int w = 0; w < windows.length; w++) {
            if (w > 0 && windows[w - 1] >= stop.tick) return false;
            int at = Math.max(0, stop.tick - windows[w]);
            long begin = System.nanoTime();
            ExactPieces.Answer a = ask(rows, at, stop, stop.tick - at - 1, "ASK");
            if (a.moves != null) return onward(stops, i, at, a.moves);
            if (!a.refused || System.nanoTime() - begin > (long) (WORTH * 1e9) || System.nanoTime() > deadline) return false;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        long deadline = System.nanoTime() + (long) (Double.parseDouble(args[1]) * 1e9);
        ExactSweep sweep = new ExactSweep(ProofMain.load(), Paths.get(args[0]), deadline);
        int lowest = args.length > 2 ? Integer.parseInt(args[2]) : 0;
        int highest = args.length > 3 ? Integer.parseInt(args[3]) : Integer.MAX_VALUE;
        for (int i = 0; ; i++) {
            sweep.path = new ArrayList<FastPlayer>();
            sweep.pieces.play(sweep.rows, sweep.path);
            List<ExactPieces.Stop> stops = sweep.pieces.stops(sweep.path);
            if (i >= stops.size()) break;
            int tick = stops.get(i).tick;
            if (tick < Math.max(LEAST, lowest) || tick > highest || !sweep.real(stops, i)) continue;
            if (System.nanoTime() > deadline) {
                System.out.println("NEXT " + tick);
                return;
            }
            if (sweep.shorter(stops, i)) i = Math.max(-1, i - 2);
        }
        System.out.println("DONE " + sweep.rows.size());
    }
}

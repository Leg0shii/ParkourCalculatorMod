package de.legoshi.parkourcalc.core.fastsim;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExactSweep {

    private static final int LEAST = 6;
    private static final int REACH = Integer.getInteger("pkc.sweep.reach", 45);
    private static final int AIR = Integer.getInteger("pkc.sweep.air", 6);
    private static final int LATER = Integer.getInteger("pkc.sweep.later", 1);
    private static final double[] OVERLAPS = numbers("pkc.sweep.overlaps", "10,18,26,4");
    private static final int MOST = Integer.getInteger("pkc.sweep.most", 130);
    private static final double END = 3.0;
    private static final int LESS = Integer.getInteger("pkc.sweep.less", 1);

    private final ExactPieces pieces;
    private final Path file;
    private final ExactSweepNotes notes;
    private final long deadline;
    private final double[] windows = numbers("pkc.sweep.windows", "30,45,60,80,100,130");
    private double limit;
    private List<String> rows;
    private List<FastPlayer> path;
    private List<ExactPieces.Stop> stops;

    private ExactSweep(RouteBenchSuite.Problem problem, Path file, long deadline) throws Exception {
        this.pieces = new ExactPieces(problem);
        this.file = file;
        this.deadline = deadline;
        this.rows = ExactPieces.read(file);
        notes = new ExactSweepNotes(Paths.get(file + ".answers"));
    }

    private static double[] numbers(String name, String usual) {
        String[] f = System.getProperty(name, usual).split(",");
        double[] out = new double[f.length];
        for (int i = 0; i < f.length; i++) out[i] = Double.parseDouble(f[i]);
        return out;
    }

    private boolean late() {
        return System.nanoTime() > deadline - (long) (END * 1e9);
    }

    private static List<String> joined(List<String> rows, int at, List<String> more) {
        List<String> out = new ArrayList<String>(rows.subList(0, at));
        out.addAll(more);
        return out;
    }

    private ExactSweepNotes.Note ask(List<String> from, int at, ExactPieces.Stop stop, int ticks, String what) throws Exception {
        FastPlayer now = pieces.play(from.subList(0, at), new ArrayList<FastPlayer>());
        String key = ExactSweepNotes.key(now, at, stop.goal, ticks);
        ExactSweepNotes.Note known = notes.known(key, limit);
        if (known != null) return known;
        long begin = System.nanoTime();
        double left = (deadline - begin) / 1e9;
        pieces.searchSeconds = Math.min(limit, left);
        pieces.learnSeconds = pieces.searchSeconds;
        ExactPieces.Answer a = pieces.ask(now, at, stop.goal, ticks, path.subList(Math.max(0, stop.tick - ticks - LESS), stop.tick + 1));
        double seconds = (System.nanoTime() - begin) / 1e9;
        String verdict = a.moves != null ? "LANDS" : a.refused ? a.unseen ? "REFUSED-EDGE" : ProofRuleStep.EXACT_HITS ? "REFUSED" : "REFUSED-HITS" : "OPEN";
        List<String> found = null;
        if (a.moves != null) {
            found = new ArrayList<String>();
            for (ExactLand.Move m : a.moves) found.add(m.keys + " " + m.yaw);
        }
        boolean cut = verdict.equals("OPEN") && left < limit && seconds > left - 1.0;
        System.out.println(String.format(Locale.ROOT, "%s from %d to %d y %.2f in %d: %s%s seconds %.1f %s", what, at, stop.tick, stop.goal.y, ticks, verdict, cut ? " cut" : "", seconds, a.note));
        if (!cut) notes.add(key, verdict, limit, at, stop.tick, ticks, seconds, found);
        return new ExactSweepNotes.Note(verdict, limit, found);
    }

    private List<String> rest(List<String> start, int next, int saved) throws Exception {
        List<String> now = start;
        int k = next;
        while (k < stops.size()) {
            int at = 0;
            int far = k;
            List<String> found = null;
            for (int o = 0; o < OVERLAPS.length && found == null && !late(); o++) {
                at = Math.max(0, now.size() - (int) OVERLAPS[o]);
                far = k;
                while (far + 1 < stops.size() && stops.get(far + 1).tick - saved - at <= REACH) far++;
                int most = far;
                for (int s = most; s >= k && found == null && !late(); s--) {
                    found = ask(now, at, stops.get(s), stops.get(s).tick - saved - at, "  THEN").rows;
                    far = s;
                }
            }
            if (found == null) return null;
            now = joined(now, at, found);
            part(now, at, far);
            k = far + 1;
        }
        return now;
    }

    private boolean real(int i) {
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

    private boolean onward(int i, int at, List<String> moves) throws Exception {
        List<String> whole = joined(rows, at, moves);
        int last = i;
        part(whole, at, last);
        for (int k = i + 1; k < stops.size(); k++) {
            if (!real(k)) continue;
            ExactPieces.Stop stop = stops.get(k);
            if (stop.tick - at > MOST || late()) break;
            ExactSweepNotes.Note a = ask(rows, at, stop, stop.tick - at - LESS, " FAR");
            if (a.verdict.startsWith("REFUSED")) return false;
            if (a.rows == null) break;
            whole = joined(rows, at, a.rows);
            last = k;
            part(whole, at, last);
        }
        if (last + 1 == stops.size()) return kept(whole);
        if (late()) return false;
        List<String> landed = whole;
        int saved = stops.get(last).tick - landed.size();
        whole = rest(landed, last + 1, saved);
        if (whole != null) return kept(whole);
        if (late()) return false;
        System.out.println("LOST after " + stops.get(last).tick);
        return false;
    }

    private void part(List<String> landed, int at, int stop) throws Exception {
        if (stop + 1 < stops.size()) ExactPieces.write(Paths.get(file + ".other-" + at + "-" + stops.get(stop).tick + "-" + landed.size() + "-part"), landed);
    }

    private void other(List<String> landed, int last, int at) throws Exception {
        List<String> whole = null;
        for (int behind = 0; behind <= LATER && whole == null && !late(); behind++) whole = last + 1 == stops.size() ? landed : rest(landed, last + 1, -behind);
        String name = file + ".other-" + at + "-" + stops.get(last).tick;
        if (whole == null) part(landed, at, last);
        if (whole == null) return;
        ExactPieces.write(Paths.get(name), whole);
        System.out.println("OTHER " + whole.size());
    }

    private boolean shorter(int i) throws Exception {
        ExactPieces.Stop stop = stops.get(i);
        for (int w = 0; w < windows.length && !late(); w++) {
            if (w > 0 && windows[w - 1] >= stop.tick) return false;
            int at = Math.max(0, stop.tick - (int) windows[w]);
            ExactSweepNotes.Note a = ask(rows, at, stop, stop.tick - at - LESS, "ASK");
            if (a.rows != null && LESS <= 0) {
                other(joined(rows, at, a.rows), i, at);
                continue;
            }
            if (a.rows != null) return onward(i, at, a.rows);
            if (a.verdict.equals("OPEN")) return false;
        }
        return false;
    }

    private void see() {
        path = new ArrayList<FastPlayer>();
        pieces.play(rows, path);
        stops = pieces.stops(path);
    }

    private void summary() throws Exception {
        for (int i = 0; i < stops.size(); i++) {
            if (!real(i)) continue;
            ExactPieces.Stop stop = stops.get(i);
            StringBuilder line = new StringBuilder("STOP " + stop.tick);
            for (double w : windows) {
                int at = Math.max(0, stop.tick - (int) w);
                ExactSweepNotes.Note n = notes.known(ExactSweepNotes.key(path.get(at), at, stop.goal, stop.tick - at - LESS), 0.0);
                if (n != null) line.append(' ').append(stop.tick - at).append(' ').append(n.verdict);
                if (at == 0) break;
            }
            System.out.println(line);
        }
    }

    public static void main(String[] args) throws Exception {
        long deadline = System.nanoTime() + (long) (Double.parseDouble(args[1]) * 1e9);
        ExactSweep sweep = new ExactSweep(ProofMain.load(), Paths.get(args[0]), deadline);
        int lowest = args.length > 2 ? Integer.parseInt(args[2]) : 0;
        int highest = args.length > 3 ? Integer.parseInt(args[3]) : Integer.MAX_VALUE;
        sweep.see();
        for (double limit : numbers("pkc.sweep.limits", "20,60,180")) {
            sweep.limit = limit;
            for (int i = 0; i < sweep.stops.size() && !sweep.late(); i++) {
                int tick = sweep.stops.get(i).tick;
                if (tick < Math.max(LEAST, lowest) || tick > highest || !sweep.real(i)) continue;
                if (!sweep.shorter(i)) continue;
                sweep.see();
                i = -1;
            }
            if (sweep.late()) break;
            System.out.println("ROUND done, limit " + limit);
        }
        sweep.summary();
        System.out.println("TICKS " + sweep.rows.size());
    }
}

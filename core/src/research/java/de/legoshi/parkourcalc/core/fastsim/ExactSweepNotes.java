package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ExactSweepNotes {

    static final class Note {
        final String verdict;
        final double limit;
        final List<String> rows;

        Note(String verdict, double limit, List<String> rows) {
            this.verdict = verdict;
            this.limit = limit;
            this.rows = rows;
        }
    }

    private static final String BUILD = System.getProperty("pkc.sweep.build", "9");
    private final Path file;
    private final Map<String, Note> notes = new HashMap<String, Note>();

    ExactSweepNotes(Path file) throws Exception {
        this.file = file;
        if (!Files.exists(file)) return;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] f = line.split("\t");
            if (f.length < 8) continue;
            keep(f[0], new Note(f[1], Double.parseDouble(f[2]), f[7].equals("-") ? null : new ArrayList<String>(Arrays.asList(f[7].split(";")))));
        }
    }

    private void keep(String key, Note note) {
        Note old = notes.get(key);
        if (old == null || old.verdict.equals("OPEN") && (!note.verdict.equals("OPEN") || note.limit > old.limit)) notes.put(key, note);
    }

    static String key(FastPlayer q, int row, ProofSearch.Goal goal, int ticks) {
        long h = 17;
        for (double v : new double[] {q.posX, q.posY, q.posZ, q.motionX, q.motionY, q.motionZ, row, goal.minX, goal.maxX, goal.minZ, goal.maxZ, goal.y}) h = h * 1000003L + Double.doubleToLongBits(v);
        h = h * 31 + ProofNode.gait(q) * 2 + (q.onGround ? 1 : 0);
        return BUILD + "/" + Long.toHexString(h) + "/" + ticks;
    }

    Note known(String key, double limit) {
        Note n = notes.get(key);
        return n == null || n.verdict.equals("OPEN") && n.limit < limit ? null : n;
    }

    void add(String key, String verdict, double limit, int from, int to, int ticks, double seconds, List<String> rows) throws Exception {
        keep(key, new Note(verdict, limit, rows));
        String line = key + "\t" + verdict + "\t" + limit + "\t" + from + "\t" + to + "\t" + ticks + "\t" + String.format(Locale.ROOT, "%.1f", seconds) + "\t" + (rows == null ? "-" : String.join(";", rows)) + "\n";
        Files.write(file, line.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}

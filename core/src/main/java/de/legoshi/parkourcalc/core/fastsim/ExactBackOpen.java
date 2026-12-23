package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

final class ExactBackOpen {

    private static final long ROOM = 12_000_000L;
    private static final int LAST = 63;
    private static final double SLACK = 1.0e-9 + ExactBackField.ROOM;

    static final class Tops {
        final ExactBackField field;
        final boolean trips;
        final int most;
        final int[] at;
        final long[] walk;
        final long[] jump;

        private Tops(ExactBackField field, boolean trips, int most, int[] at, long[] walk, long[] jump) {
            this.field = field;
            this.trips = trips;
            this.most = most;
            this.at = at;
            this.walk = walk;
            this.jump = jump;
        }

        long jumps(int i, ProofNode node) {
            if (field.pads[i].web) return field.leads(i, node, trips)[1];
            int k = Arrays.binarySearch(at, i);
            return k < 0 ? 0L : jump[k];
        }
    }

    private final ExactBackField field;
    private final int[] spots;
    private final double[][] lead;
    private final double[][] push;
    private final Map<ProofMap.Window, Tops> plain = new ConcurrentHashMap<ProofMap.Window, Tops>();
    private final Map<ProofMap.Window, Tops> tripped = new ConcurrentHashMap<ProofMap.Window, Tops>();
    private final AtomicLong stored = new AtomicLong();

    ExactBackOpen(ExactBackField field, int[] spots, double[][] flat, double[][] pushFlat) {
        this.field = field;
        this.spots = spots;
        lead = rising(flat);
        push = rising(pushFlat);
    }

    static int first(long ways) {
        long own = ways & ~1L;
        return own == 0L ? Integer.MAX_VALUE : Long.numberOfTrailingZeros(own);
    }

    static int last(long ways, int n) {
        if (n >= LAST && ways < 0) return n;
        long own = ways & (1L << Math.min(LAST - 1, n) + 1) - 1L & ~1L;
        return own == 0L ? 0 : LAST - Long.numberOfLeadingZeros(own);
    }

    private static double[][] rising(double[][] from) {
        double[][] out = new double[from.length][];
        for (int kind = 0; kind < from.length; kind++) {
            out[kind] = from[kind].clone();
            out[kind][0] = 0.0;
            for (int n = 1; n < out[kind].length; n++) out[kind][n] = Math.max(out[kind][n - 1], out[kind][n]);
        }
        return out;
    }

    boolean within(ExactBackField.Look look, int walk, int jump, int n, double[] rect) {
        double far = Math.max(lead[walk][n], lead[jump][n]);
        double more = Math.max(push[walk][n], push[jump][n]) + SLACK;
        for (int e = 0; e < 4; e++) if (look.place[2 * e] + far * look.speed[e] + more < rect[2 * e]) return false;
        return true;
    }

    Tops tops(ProofNode node, boolean trips, int ticks) {
        ProofMap.Window window = field.map.view(node);
        Map<ProofMap.Window, Tops> all = trips ? tripped : plain;
        Tops out = all.get(window);
        if (out != null && out.most >= ticks) return out;
        out = made(window, trips, ticks);
        if (stored.addAndGet(out.at.length) > ROOM) {
            plain.clear();
            tripped.clear();
            stored.set(out.at.length);
        }
        all.put(window, out);
        return out;
    }

    private Tops made(ProofMap.Window window, boolean trips, int ticks) {
        ProofMap.Pad[] pads = field.pads;
        int[] at = new int[64];
        long[] walk = new long[64];
        long[] jump = new long[64];
        long[] masks = new long[2];
        int count = 0;
        for (int i = 0; i < pads.length; i++) {
            ProofMap.Pad p = pads[i];
            if (p.toGoal > ticks) break;
            masks[0] = 0L;
            masks[1] = 0L;
            if (!p.web) field.map.ways(window, spots[i], window.ground, trips, masks);
            if (!p.web && (masks[0] | masks[1]) == 0 && !beside(p, window)) continue;
            if (count == at.length) {
                at = Arrays.copyOf(at, 2 * count);
                walk = Arrays.copyOf(walk, 2 * count);
                jump = Arrays.copyOf(jump, 2 * count);
            }
            at[count] = i;
            walk[count] = masks[0];
            jump[count++] = masks[1];
        }
        return new Tops(field, trips, ticks, Arrays.copyOf(at, count), Arrays.copyOf(walk, count), Arrays.copyOf(jump, count));
    }

    private static boolean beside(ProofMap.Pad p, ProofMap.Window window) {
        return (p.touch() || p.goal) && p.low <= window.high + ProofMap.EDGE && p.high >= window.low - ProofMap.EDGE;
    }
}

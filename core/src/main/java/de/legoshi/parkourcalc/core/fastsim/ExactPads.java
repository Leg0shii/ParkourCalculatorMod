package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

final class ExactPads {

    interface Hop {

        int ticks(int known, int open, int most);

        int least(double gap);

        double[] reach();

        boolean rises(double knownLow, double knownHigh, double openLow, double openHigh, boolean springs);
    }

    private static final double SIDE = 4.0;
    private static final double TALL = 4.0;
    private static final int ASK = 256;
    private static final boolean TOGETHER = Integer.getInteger("pkc.back.threads", 1) > 1;

    private static final class Bucket {
        final List<Integer> pads = new ArrayList<Integer>();
        final double[] box = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        boolean springs;
        int open;
    }

    private final ProofMap.Pad[] pads;
    private final Bucket[] of;
    private final double[] sides;
    private final List<Bucket> buckets = new ArrayList<Bucket>();
    private final BooleanSupplier stop;
    private int asked;
    private final Map<Bucket, List<Bucket>> beside = new HashMap<Bucket, List<Bucket>>();
    private double wide = -1.0;
    private short[][] far;

    ExactPads(List<ProofMap.Pad> all, BooleanSupplier stop) {
        this.stop = stop;
        pads = all.toArray(new ProofMap.Pad[0]);
        of = new Bucket[pads.length];
        sides = new double[4 * pads.length];
        Map<Long, Bucket> found = new HashMap<Long, Bucket>();
        for (int i = 0; i < pads.length; i++) {
            ProofMap.Pad p = pads[i];
            p.spot = i;
            sides[4 * i] = p.x0;
            sides[4 * i + 1] = p.x1;
            sides[4 * i + 2] = p.z0;
            sides[4 * i + 3] = p.z1;
            long x = (long) Math.floor((p.x0 + p.x1) / 2.0 / SIDE);
            long y = (long) Math.floor(p.low / TALL);
            long z = (long) Math.floor((p.z0 + p.z1) / 2.0 / SIDE);
            long key = (x << 42) ^ ((z & 0x1FFFFF) << 21) ^ (y & 0x1FFFFF);
            Bucket b = found.get(key);
            if (b == null) {
                b = new Bucket();
                found.put(key, b);
                buckets.add(b);
            }
            b.pads.add(i);
            of[i] = b;
        }
        bound();
    }

    void bound() {
        for (Bucket b : buckets) {
            Arrays.fill(b.box, 0, 3, Double.POSITIVE_INFINITY);
            Arrays.fill(b.box, 3, 6, Double.NEGATIVE_INFINITY);
            b.springs = false;
            for (int i : b.pads) {
                ProofMap.Pad p = pads[i];
                b.box[0] = Math.min(b.box[0], p.x0);
                b.box[1] = Math.min(b.box[1], p.low);
                b.box[2] = Math.min(b.box[2], p.z0);
                b.box[3] = Math.max(b.box[3], p.x1);
                b.box[4] = Math.max(b.box[4], p.high);
                b.box[5] = Math.max(b.box[5], p.z1);
                b.springs |= p.slime;
            }
        }
    }

    void check() {
        if ((++asked & ASK - 1) == 0 && stop != null && stop.getAsBoolean()) throw new CancellationException();
    }

    List<ProofMap.Pad> around(ProofMap.Pad p, double away, double low, double high) {
        check();
        List<ProofMap.Pad> out = new ArrayList<ProofMap.Pad>();
        for (Bucket b : beside(p, away)) {
            if (b.box[1] > high || b.box[4] < low || p.x0 - b.box[3] > away || b.box[0] - p.x1 > away || p.z0 - b.box[5] > away || b.box[2] - p.z1 > away) continue;
            for (int i : b.pads) out.add(pads[i]);
        }
        return out;
    }

    private List<Bucket> beside(ProofMap.Pad p, double away) {
        if (p.spot < 0 || p.spot >= pads.length || pads[p.spot] != p) return buckets;
        if (away > wide) {
            beside.clear();
            wide = away;
        }
        Bucket own = of[p.spot];
        List<Bucket> out = beside.get(own);
        if (out != null) return out;
        out = new ArrayList<Bucket>();
        for (Bucket b : buckets) {
            if (own.box[0] - b.box[3] <= wide && b.box[0] - own.box[3] <= wide && own.box[2] - b.box[5] <= wide && b.box[2] - own.box[5] <= wide) out.add(b);
        }
        beside.put(own, out);
        return out;
    }

    int[] spread(int[] first, int[] atLeast, int most, Hop hop) {
        int[] last = new int[first.length];
        Arrays.fill(last, most);
        return spread(first, atLeast, last, most, hop);
    }

    int[] spread(int[] first, int[] atLeast, int[] last, int most, Hop hop) {
        int[] value = first.clone();
        boolean[] done = new boolean[pads.length];
        int count = buckets.size();
        List<List<Integer>> waiting = new ArrayList<List<Integer>>();
        for (int t = 0; t <= most; t++) waiting.add(null);
        for (Bucket b : buckets) b.open = b.pads.size();
        for (int i = 0; i < pads.length; i++) {
            if (value[i] > last[i]) value[i] = ProofMap.NEVER;
            done[i] = atLeast[i] > last[i] || last[i] < 0;
            if (done[i]) {
                value[i] = ProofMap.NEVER;
                of[i].open--;
            } else {
                wait(waiting, i, value[i], 0, most);
            }
        }
        Map<Bucket, Integer> index = new HashMap<Bucket, Integer>();
        for (int k = 0; k < count; k++) index.put(buckets.get(k), k);
        int[][][] rings = new int[count][][];
        double[] reach = hop.reach();
        List<int[]> waves = new ArrayList<int[]>();
        List<List<Integer>> settled = new ArrayList<List<Integer>>();
        for (int t = 0; t <= most; t++) {
            if (TOGETHER) together(t, most, waves, settled, rings, value, atLeast, last, done, waiting, hop, reach);
            else for (int w = 0; w < waves.size(); w++) {
                int k = waves.get(w)[0];
                int since = waves.get(w)[1];
                int[][] ring = rings[k];
                if (t - since >= ring.length || ring[t - since] == null) continue;
                for (int o : ring[t - since]) {
                    Bucket open = buckets.get(o);
                    if (open.open > 0) meet(settled.get(w), since, open, value, atLeast, last, done, waiting, t, most, hop, reach);
                }
            }
            if (waiting.get(t) == null) continue;
            Map<Integer, List<Integer>> now = new HashMap<Integer, List<Integer>>();
            for (int i : waiting.get(t)) {
                if (done[i]) continue;
                done[i] = true;
                of[i].open--;
                now.computeIfAbsent(index.get(of[i]), any -> new ArrayList<Integer>()).add(i);
            }
            for (Map.Entry<Integer, List<Integer>> e : now.entrySet()) {
                if (rings[e.getKey()] == null) rings[e.getKey()] = rings(e.getKey(), most, hop);
                waves.add(new int[] {e.getKey(), t});
                settled.add(e.getValue());
            }
        }
        for (int i = 0; i < value.length; i++) if (!done[i]) value[i] = ProofMap.NEVER;
        return value;
    }

    private void together(int t, final int most, final List<int[]> waves, final List<List<Integer>> settled, int[][][] rings, final int[] value, final int[] atLeast, final int[] last, final boolean[] done, List<List<Integer>> waiting, final Hop hop, final double[] reach) {
        final Map<Integer, List<Integer>> from = new TreeMap<Integer, List<Integer>>();
        for (int w = 0; w < waves.size(); w++) {
            int[][] ring = rings[waves.get(w)[0]];
            int late = t - waves.get(w)[1];
            if (late >= ring.length || ring[late] == null) continue;
            for (int o : ring[late]) if (buckets.get(o).open > 0) from.computeIfAbsent(o, any -> new ArrayList<Integer>()).add(w);
        }
        int[] before = value.clone();
        final Integer[] open = from.keySet().toArray(new Integer[0]);
        IntStream.range(0, open.length).parallel().forEach(k -> {
            for (int w : from.get(open[k])) {
                meet(settled.get(w), waves.get(w)[1], buckets.get(open[k]), value, atLeast, last, done, null, t, most, hop, reach);
            }
        });
        for (int o : open) for (int i : buckets.get(o).pads) if (value[i] != before[i]) wait(waiting, i, value[i], t, most);
    }

    private void meet(List<Integer> settled, int since, Bucket open, int[] value, int[] atLeast, int[] last, boolean[] done, List<List<Integer>> waiting, int t, int most, Hop hop, double[] reach) {
        int[] live = new int[open.pads.size()];
        int count = 0;
        int longest = 0;
        for (int i : open.pads) {
            if (done[i] || atLeast[i] >= value[i]) continue;
            int limit = Math.min(last[i], value[i] - 1) - since;
            if (limit < 1) continue;
            live[count++] = i;
            longest = Math.max(longest, limit);
        }
        if (count == 0) return;
        double wide = longest < reach.length ? reach[longest] : Double.POSITIVE_INFINITY;
        for (int known : settled) {
            check();
            double x0 = sides[4 * known];
            double x1 = sides[4 * known + 1];
            double z0 = sides[4 * known + 2];
            double z1 = sides[4 * known + 3];
            if (beyond(open.box[0] - x1, x0 - open.box[3], open.box[2] - z1, z0 - open.box[5], wide)) continue;
            for (int k = 0; k < count; k++) {
                int i = live[k];
                int limit = Math.min(last[i], value[i] - 1) - since;
                if (limit < 1 || atLeast[i] >= value[i]) continue;
                int at = 4 * i;
                if (limit < reach.length && beyond(sides[at] - x1, x0 - sides[at + 1], sides[at + 2] - z1, z0 - sides[at + 3], reach[limit])) continue;
                int n = hop.ticks(known, i, limit);
                if (n > limit) continue;
                value[i] = Math.max(atLeast[i], since + n);
                if (waiting != null) wait(waiting, i, value[i], t, most);
            }
        }
    }

    private static boolean beyond(double left, double right, double back, double front, double far) {
        double dx = Math.max(left, right);
        double dz = Math.max(back, front);
        return dx > far || dz > far || dx > 0.0 && dz > 0.0 && dx * dx + dz * dz > far * far;
    }

    private static void wait(List<List<Integer>> waiting, int pad, int value, int now, int most) {
        if (value > most) return;
        int at = Math.max(now, value);
        if (waiting.get(at) == null) waiting.set(at, new ArrayList<Integer>());
        waiting.get(at).add(pad);
    }

    private short[] far(int from, Hop hop) {
        if (far == null) far = new short[buckets.size()][];
        if (far[from] != null) return far[from];
        Bucket known = buckets.get(from);
        short[] out = new short[buckets.size()];
        for (int o = 0; o < out.length; o++) {
            Bucket open = buckets.get(o);
            double dx = Math.max(0.0, Math.max(known.box[0] - open.box[3], open.box[0] - known.box[3]));
            double dz = Math.max(0.0, Math.max(known.box[2] - open.box[5], open.box[2] - known.box[5]));
            out[o] = (short) Math.min(Short.MAX_VALUE, Math.max(1, hop.least(Math.sqrt(dx * dx + dz * dz))));
        }
        return far[from] = out;
    }

    private int[][] rings(int from, int most, Hop hop) {
        check();
        Bucket known = buckets.get(from);
        short[] far = far(from, hop);
        List<List<Integer>> out = new ArrayList<List<Integer>>();
        for (int o = 0; o < far.length; o++) {
            int n = far[o];
            if (n > most) continue;
            Bucket open = buckets.get(o);
            if (!hop.rises(known.box[1], known.box[4], open.box[1], open.box[4], known.springs || open.springs)) continue;
            while (out.size() <= n) out.add(null);
            if (out.get(n) == null) out.set(n, new ArrayList<Integer>());
            out.get(n).add(o);
        }
        int[][] rings = new int[out.size()][];
        for (int n = 0; n < rings.length; n++) if (out.get(n) != null) rings[n] = out.get(n).stream().mapToInt(Integer::intValue).toArray();
        return rings;
    }
}

package de.legoshi.parkourcalc.core.fastsim;

import java.nio.DoubleBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ExactRivalJoin {

    static final int LEVELS = 4;
    static final int ROUGH = LEVELS;
    static final int CLOCK = ROUGH + 1;
    private static final int PAIR = 2 * ExactRivalField.ROW;
    private static final int LINK = PAIR + ExactRivalField.LIFT;
    private static final int PUSH = LINK + 1;
    private static final boolean LEAN = !"false".equals(System.getProperty("pkc.rival.lean"));

    private final int[][] kind;
    final double[][] cell;

    ExactRivalJoin(List<ExactRivalPlace> places) {
        int n = places.size();
        kind = new int[ROUGH + 1][n];
        cell = new double[n][];
        for (int l = 0; l <= ROUGH; l++) {
            Map<String, Integer> ids = new HashMap<String, Integer>();
            for (int i = 0; i < n; i++) {
                ExactRivalPlace p = places.get(i);
                if (p.goal) continue;
                cell[i] = new double[] {p.tile[0], p.tile[2]};
                String key = l == 0 ? Integer.toString(i) : p.key(l - 1);
                Integer id = ids.get(key);
                if (id == null) ids.put(key, id = ids.size());
                kind[l][i] = id;
            }
        }
    }

    double kind(ExactRivalField f, int n, int level) {
        return kind[level][f.origin[n]];
    }

    private int[] clock(ExactRivalField f) {
        int[] next = new int[f.nodes];
        Arrays.fill(next, Integer.MAX_VALUE);
        int[] flags = kind[ROUGH];
        for (int e = f.edges - 1; e >= 0; e--) {
            if (!f.edgeOpen[e]) continue;
            int from = f.from[e];
            int to = f.to[e];
            boolean same = !f.end[to] && flags[f.origin[from]] == flags[f.origin[to]];
            next[from] = Math.min(next[from], same ? next[to] : f.tick[to]);
        }
        int[] out = new int[f.nodes];
        for (int n = 0; n < f.nodes; n++) out[n] = flags[f.origin[n]] << 12 | next[n] & 0xFFF;
        return out;
    }

    int width(ExactRivalField f, int level) {
        Map<Integer, Set<Integer>> layers = new HashMap<Integer, Set<Integer>>();
        int most = 0;
        for (int n = 0; n < f.nodes; n++) {
            if (!f.nodeOpen[n] || f.end[n]) continue;
            Set<Integer> own = layers.get(f.tick[n]);
            if (own == null) layers.put(f.tick[n], own = new HashSet<Integer>());
            own.add(kind[level][f.origin[n]]);
            most = Math.max(most, own.size());
        }
        return most;
    }

    ExactRivalField join(ExactRivalField f, int level) {
        return join(f, level, Integer.MIN_VALUE, level, null);
    }

    ExactRivalField join(ExactRivalField f, int level, int alone, int fine, int[] into) {
        return join(f, level, alone, alone, fine, into, true);
    }

    ExactRivalField lean(ExactRivalField f, int level) {
        return join(f, level, Integer.MIN_VALUE, Integer.MIN_VALUE, level, null, LEAN);
    }

    ExactRivalField front(ExactRivalField f, int level, int low, int high, int fine) {
        return join(f, level, low, high, fine, null, false);
    }

    private ExactRivalField join(final ExactRivalField f, int level, int low, int high, int fine, int[] into, boolean slim) {
        Map<Long, Integer> seen = new HashMap<Long, Integer>();
        int[] clock = level == CLOCK ? clock(f) : null;
        int[] to = new int[f.nodes];
        final List<Integer> first = new ArrayList<Integer>();
        List<double[]> hull = new ArrayList<double[]>();
        for (int n = 0; n < f.nodes; n++) {
            to[n] = -1;
            if (!f.nodeOpen[n]) continue;
            long key = (long) f.tick[n] << 32 | (f.end[n] ? 0xFFFFFFFFL : f.tick[n] >= low && f.tick[n] <= high ? kind[fine][f.origin[n]] : clock != null ? clock[n] : kind[level][f.origin[n]]);
            Integer at = seen.get(key);
            if (at == null) {
                at = first.size();
                seen.put(key, at);
                first.add(n);
                hull.add(Arrays.copyOfRange(f.box, 8 * n, 8 * n + 8));
            } else {
                double[] h = hull.get(at);
                for (int i = 0; i < 8; i += 2) {
                    h[i] = Math.min(h[i], f.box[8 * n + i]);
                    h[i + 1] = Math.max(h[i + 1], f.box[8 * n + i + 1]);
                }
            }
            to[n] = at;
        }
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < first.size(); i++) order.add(i);
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Integer.compare(f.tick[first.get(a)], f.tick[first.get(b)]);
            }
        });
        int nodes = first.size();
        int[] place = new int[nodes];
        double[] box = new double[8 * nodes];
        int[] tick = new int[nodes];
        boolean[] end = new boolean[nodes];
        int[] origin = new int[nodes];
        for (int i = 0; i < nodes; i++) {
            int o = order.get(i);
            place[o] = i;
            System.arraycopy(hull.get(o), 0, box, 8 * i, 8);
            tick[i] = f.tick[first.get(o)];
            end[i] = f.end[first.get(o)];
            origin[i] = f.origin[first.get(o)];
        }
        List<int[]> links = new ArrayList<int[]>();
        Map<DoubleBuffer, List<double[]>> alike = new java.util.LinkedHashMap<DoubleBuffer, List<double[]>>();
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e]) continue;
            boolean lifted = level == 0 && f.lift != null;
            int leaves = f.tick[f.from[e]];
            boolean exact = level == 0 || fine == 0 && leaves >= low && leaves <= high;
            boolean lean = LEAN && !f.soft[e] && f.arc[3 * e + 1] == 0 && (slim || fine < level && (leaves < low || leaves > high));
            double[] key = new double[24];
            key[21] = lean ? 0 : f.whole[e];
            key[0] = place[to[f.from[e]]];
            key[1] = place[to[f.to[e]]];
            key[2] = lean ? -1 : f.push[e];
            key[3] = f.clamp[e];
            key[4] = f.soft[e] ? 1 : 0;
            key[5] = lean ? ExactRivalCut.SMALL : f.jump[e];
            for (int i = 0; i < 3; i++) key[6 + i] = f.arc[3 * e + i];
            for (int a = 0; a < 2; a++) key[19 + a] = f.mode[2 * e + a];
            for (int a = 0; a < 2; a++) key[22 + a] = f.fixed[2 * e + a];
            for (int a = 0; a < 2; a++) for (int k = 0; k < 4; k++) key[9 + 4 * a + k] = f.loose(e, a) && k == ExactRivalField.GAIN ? 0 : f.rows[(2 * e + a) * ExactRivalField.ROW + k];
            if (lifted) {
                key[17] = Math.rint(1.0e8 * f.lift[ExactRivalField.LIFT * e + 2]);
                key[18] = f.lift[ExactRivalField.LIFT * e + 3];
            }
            for (int i = 0; i < key.length; i++) key[i] += 0.0;
            DoubleBuffer name = DoubleBuffer.wrap(key);
            List<double[]> list = alike.get(name);
            if (list == null) alike.put(name, list = new ArrayList<double[]>());
            double[] own = Arrays.copyOf(Arrays.copyOfRange(f.rows, PAIR * e, PAIR * (e + 1)), PUSH + 2);
            own[LINK] = links.size();
            own[PUSH] = f.push[e];
            own[PUSH + 1] = f.whole[e];
            links.add(new int[] {e, -1});
            if (lifted) System.arraycopy(f.lift, ExactRivalField.LIFT * e, own, PAIR, ExactRivalField.LIFT);
            for (boolean more = true; more; ) {
                more = false;
                for (int i = 0; i < list.size() && !more; i++) {
                    if (!overlap(list.get(i), own) || exact && !even(list.get(i), own)) continue;
                    double[] o = list.remove(i);
                    for (int a = 0; a < PAIR; a += ExactRivalField.ROW) {
                        for (int k = ExactRivalField.PLACE_LOW; k < ExactRivalField.CREEP; k += 2) {
                            own[a + k] = Math.min(own[a + k], o[a + k]);
                            own[a + k + 1] = Math.max(own[a + k + 1], o[a + k + 1]);
                        }
                        own[a + ExactRivalField.CREEP] = Math.max(own[a + ExactRivalField.CREEP], o[a + ExactRivalField.CREEP]);
                    }
                    int tail = (int) own[LINK];
                    while (links.get(tail)[1] >= 0) tail = links.get(tail)[1];
                    links.get(tail)[1] = (int) o[LINK];
                    own[PAIR] = Math.min(own[PAIR], o[PAIR]);
                    own[PAIR + 1] = Math.max(own[PAIR + 1], o[PAIR + 1]);
                    own[PUSH] = Math.max(own[PUSH], o[PUSH]);
                    own[PUSH + 1] = Math.max(own[PUSH + 1], o[PUSH + 1]);
                    more = true;
                }
            }
            list.add(own);
        }
        List<Map.Entry<DoubleBuffer, List<double[]>>> all = new ArrayList<Map.Entry<DoubleBuffer, List<double[]>>>(alike.entrySet());
        Collections.sort(all, new Comparator<Map.Entry<DoubleBuffer, List<double[]>>>() {
            @Override
            public int compare(Map.Entry<DoubleBuffer, List<double[]>> a, Map.Entry<DoubleBuffer, List<double[]>> b) {
                return Double.compare(a.getKey().get(0), b.getKey().get(0));
            }
        });
        int many = 0;
        for (Map.Entry<DoubleBuffer, List<double[]>> one : all) many += one.getValue().size();
        int[] from = new int[many];
        int[] next = new int[many];
        double[] rows = new double[many * PAIR];
        double[] push = new double[many];
        double[] clamp = new double[many];
        boolean[] soft = new boolean[many];
        ExactRivalField.More more = ExactRivalField.More.of(many);
        more.whole = new double[many];
        double[] lift = level > 0 || f.lift == null ? null : new double[ExactRivalField.LIFT * many];
        int at = 0;
        for (Map.Entry<DoubleBuffer, List<double[]>> one : all) {
            double[] key = one.getKey().array();
            for (double[] own : one.getValue()) {
                System.arraycopy(own, 0, rows, at * PAIR, PAIR);
                for (int i = (int) own[LINK]; into != null && i >= 0; i = links.get(i)[1]) into[links.get(i)[0]] = at;
                from[at] = (int) key[0];
                next[at] = (int) key[1];
                push[at] = own[PUSH];
                clamp[at] = key[3];
                soft[at] = key[4] > 0;
                more.jump[at] = (byte) key[5];
                more.whole[at] = own[PUSH + 1];
                System.arraycopy(key, 6, more.arc, 3 * at, 3);
                for (int a = 0; a < 2; a++) more.mode[2 * at + a] = (byte) key[19 + a];
                for (int a = 0; a < 2; a++) more.fixed[2 * at + a] = (byte) key[22 + a];
                System.arraycopy(f.drive, 4 * links.get((int) own[LINK])[0], more.drive, 4 * at, 4);
                if (lift != null) System.arraycopy(own, PAIR, lift, ExactRivalField.LIFT * at, ExactRivalField.LIFT);
                at++;
            }
        }
        return ExactRivalField.of(box, tick, end, from, next, rows, push, clamp, soft, origin, more, lift);
    }

    static String told(ExactRivalField f) {
        Set<Long> pairs = new HashSet<Long>();
        Set<String> shapes = new HashSet<String>();
        int[] many = new int[4];
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e]) continue;
            pairs.add((long) f.from[e] << 32 | f.to[e]);
            if (f.soft[e]) many[0]++;
            int still = 0;
            StringBuilder shape = new StringBuilder().append(f.from[e]).append(' ').append(f.to[e]).append(' ').append(f.soft[e]);
            for (int a = 0; a < 2; a++) {
                int r = (2 * e + a) * ExactRivalField.ROW;
                if (f.rows[r + ExactRivalField.GAIN] == 0) still++;
                for (int k = 0; k < 4; k++) shape.append(' ').append(f.rows[r + k]);
            }
            many[1 + still]++;
            shapes.add(shape.toString());
        }
        return String.format(java.util.Locale.ROOT, "ways %d pairs %d shapes %d sneaking %d free %d one wall %d corner %d", f.openEdges(), pairs.size(), shapes.size(), many[0], many[1], many[2], many[3]);
    }

    private static boolean even(double[] a, double[] b) {
        int apart = 0;
        boolean inA = true;
        boolean inB = true;
        for (int i = 0; i < 5; i++) {
            int k = i == 4 ? PAIR : i / 2 * ExactRivalField.ROW + ExactRivalField.PLACE_LOW + 2 * (i % 2);
            if (Math.abs(a[k] - b[k]) > 1.0e-9 || Math.abs(a[k + 1] - b[k + 1]) > 1.0e-9) apart++;
            inA &= b[k] >= a[k] - 1.0e-9 && b[k + 1] <= a[k + 1] + 1.0e-9;
            inB &= a[k] >= b[k] - 1.0e-9 && a[k + 1] <= b[k + 1] + 1.0e-9;
        }
        return apart < 2 || inA || inB;
    }

    private static boolean overlap(double[] a, double[] b) {
        if (Math.max(a[PAIR], b[PAIR]) > Math.min(a[PAIR + 1], b[PAIR + 1]) + 1.0e-9) return false;
        for (int axis = 0; axis < PAIR; axis += ExactRivalField.ROW) {
            for (int k = axis + ExactRivalField.PLACE_LOW; k < axis + ExactRivalField.CREEP; k += 2) {
                if (Math.max(a[k], b[k]) > Math.min(a[k + 1], b[k + 1]) + 1.0e-9) return false;
            }
        }
        return true;
    }
}

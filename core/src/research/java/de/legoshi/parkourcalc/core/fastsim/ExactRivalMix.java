package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactRivalMix {

    static final int DIM = ExactRivalField.DIM;
    private static final double SPEED = 5.5;

    static final class Way {
        final int[] edges;
        final double[] gap;
        final double[] leave;
        final double[] arrive;
        double[] image;
        double[] gram;
        double share;
        int idle;

        Way(int[] edges, double[] gap, double[] leave, double[] arrive) {
            this.edges = edges;
            this.gap = gap;
            this.leave = leave;
            this.arrive = arrive;
        }
    }

    final ExactRivalField field;
    final double carry;
    final List<Way> ways = new ArrayList<Way>();
    private final int[] tree;
    private final double[] sum;
    double size;

    ExactRivalMix(ExactRivalField field, double carry) {
        this.field = field;
        this.carry = carry;
        tree = new int[field.nodes];
        sum = new double[2 * field.nodes * DIM];
        field.value();
        for (int n = 0; n < field.nodes; n++) tree[n] = field.next(n);
    }

    private void image(Way way) {
        int n = field.nodes * DIM;
        double[] own = new double[2 * n];
        double[] total = new double[n];
        for (int i = 0; i <= way.edges.length; i++) {
            int at = i < way.edges.length ? field.from[way.edges[i]] : field.to[way.edges[i - 1]];
            for (int d = 0; d < DIM; d++) {
                double g = way.gap[i * DIM + d] * (d < 2 ? 1.0 : SPEED);
                own[at * DIM + d] = g;
                total[at * DIM + d] = way.gap[i * DIM + d];
            }
        }
        for (int at = 0; at < field.nodes; at++) {
            int o = at * DIM;
            if (total[o] == 0 && total[o + 1] == 0 && total[o + 2] == 0 && total[o + 3] == 0) continue;
            for (int d = 0; d < DIM; d++) own[n + o + d] = carry * total[o + d] * (d < 2 ? 1.0 : SPEED);
            int e = tree[at];
            if (e < 0) continue;
            int t = field.to[e] * DIM;
            for (int a = 0; a < 2; a++) {
                int r = (2 * e + a) * ExactRivalField.ROW;
                double hold = field.rows[r + ExactRivalField.HOLD];
                double gain = field.soft[e] ? 1.0 : field.rows[r + ExactRivalField.GAIN];
                double keep = field.rows[r + ExactRivalField.KEEP];
                total[t + a] += hold * total[o + a] + gain * total[o + 2 + a];
                total[t + 2 + a] += keep * total[o + 2 + a];
            }
        }
        way.image = own;
    }

    private void weights() {
        int n = field.nodes * DIM;
        double[] w = field.weight;
        for (int at = field.nodes - 1; at >= 0; at--) {
            int o = at * DIM;
            for (int d = 0; d < DIM; d++) way0[d] = -carry * sum[n + o + d] * (d < 2 ? 1.0 : SPEED);
            int e = tree[at];
            if (e >= 0) {
                int t = field.to[e] * DIM;
                for (int a = 0; a < 2; a++) {
                    int r = (2 * e + a) * ExactRivalField.ROW;
                    double hold = field.rows[r + ExactRivalField.HOLD];
                    double gain = field.soft[e] ? 1.0 : field.rows[r + ExactRivalField.GAIN];
                    double keep = field.rows[r + ExactRivalField.KEEP];
                    way0[a] += hold * back[t + a];
                    way0[2 + a] += gain * back[t + a] + keep * back[t + 2 + a];
                }
            }
            for (int d = 0; d < DIM; d++) {
                back[o + d] = way0[d];
                w[o + d] = way0[d] - sum[o + d] * (d < 2 ? 1.0 : SPEED);
            }
        }
    }

    private final double[] way0 = new double[DIM];
    private double[] back;

    void add(Way way) {
        image(way);
        way.gram = new double[ways.size() + 1];
        for (int i = 0; i < ways.size(); i++) way.gram[i] = dot(ways.get(i).image, way.image);
        way.gram[ways.size()] = dot(way.image, way.image);
        ways.add(way);
        if (ways.size() == 1) way.share = 1.0;
    }

    private static double dot(double[] a, double[] b) {
        double s = 0.0;
        for (int i = 0; i < a.length; i++) s += a[i] * b[i];
        return s;
    }

    private double gram(int i, int j) {
        return i >= j ? ways.get(i).gram[j] : ways.get(j).gram[i];
    }

    void solve(int rounds) {
        int k = ways.size();
        double[] slope = new double[k];
        for (int i = 0; i < k; i++) {
            double s = 0.0;
            for (int j = 0; j < k; j++) s += gram(i, j) * ways.get(j).share;
            slope[i] = s;
        }
        for (int round = 0; round < rounds; round++) {
            int low = -1;
            int high = -1;
            double value = 0.0;
            for (int i = 0; i < k; i++) {
                if (low < 0 || slope[i] < slope[low]) low = i;
                if (ways.get(i).share > 0 && (high < 0 || slope[i] > slope[high])) high = i;
                value += slope[i] * ways.get(i).share;
            }
            if (slope[high] - slope[low] <= 1.0e-7 * Math.max(value, 1.0e-14)) break;
            double bend = gram(low, low) + gram(high, high) - 2 * gram(low, high);
            double move = bend <= 0 ? ways.get(high).share : Math.min(ways.get(high).share, (slope[high] - slope[low]) / bend);
            ways.get(low).share += move;
            ways.get(high).share = move == ways.get(high).share ? 0.0 : ways.get(high).share - move;
            for (int i = 0; i < k; i++) slope[i] += move * (gram(i, low) - gram(i, high));
        }
    }

    void apply() {
        Arrays.fill(sum, 0.0);
        for (Way w : ways) {
            if (w.share <= 0) {
                w.idle++;
                continue;
            }
            w.idle = 0;
            for (int i = 0; i < sum.length; i++) sum[i] += w.share * w.image[i];
        }
        size = dot(sum, sum);
        if (back == null) back = new double[field.nodes * DIM];
        weights();
        double scale = size > 0 ? 1.0 / size : 1.0;
        for (int i = 0; i < field.weight.length; i++) field.weight[i] *= scale;
    }

    ExactRivalMix onto(ExactRivalField later) {
        ExactRivalMix out = new ExactRivalMix(later, carry);
        double whole = 0.0;
        for (Way w : ways) {
            int[] path = new int[w.edges.length];
            int copy = 0;
            boolean whole2 = true;
            for (int i = 0; i < path.length && whole2; i++) {
                int[] at = later.became[2 * w.edges[i] + copy];
                if (at == null) whole2 = false;
                else {
                    path[i] = at[0];
                    copy = at[1];
                }
            }
            if (!whole2) continue;
            Way moved = new Way(path, w.gap, w.leave, w.arrive);
            if (!later.holds(moved)) continue;
            out.add(moved);
            moved.share = w.share;
            whole += w.share;
        }
        for (Way w : out.ways) w.share = whole > 0 ? w.share / whole : 1.0 / out.ways.size();
        return out;
    }

    void clean(int idle) {
        List<Way> kept = new ArrayList<Way>();
        double whole = 0.0;
        for (Way w : ways) {
            if (w.idle > idle || !field.holds(w)) continue;
            kept.add(w);
            whole += w.share;
        }
        if (kept.size() == ways.size()) return;
        ways.clear();
        for (Way w : kept) {
            double share = w.share;
            add(w);
            w.share = whole > 0 ? share / whole : 1.0 / kept.size();
        }
    }

    double worstGap(double[] out) {
        double most = 0.0;
        double[] mean = new double[field.nodes * DIM];
        for (Way w : ways) {
            if (w.share <= 0) continue;
            for (int i = 0; i <= w.edges.length; i++) {
                int at = i < w.edges.length ? field.from[w.edges[i]] : field.to[w.edges[i - 1]];
                for (int d = 0; d < DIM; d++) mean[at * DIM + d] += w.share * w.gap[i * DIM + d];
            }
        }
        for (double g : mean) most = Math.max(most, Math.abs(g));
        if (out != null) System.arraycopy(mean, 0, out, 0, mean.length);
        return most;
    }
}

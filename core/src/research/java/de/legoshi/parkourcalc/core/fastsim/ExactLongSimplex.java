package de.legoshi.parkourcalc.core.fastsim;

final class ExactLongSimplex {

    private static final double TINY = 1.0e-10;
    private static final double PIVOT = 1.0e-7;
    private static final double GIVE = 1.0e-10;
    private static final int PATIENCE = 4000;

    private ExactLongSimplex() {
    }

    static double[] solve(double[][] a, double[] cost, int one) {
        return solve(a, cost, one, null);
    }

    static double[] solve(double[][] a, double[] cost, int one, double[] prices) {
        int m = a.length;
        int n = cost.length;
        double[][] t = new double[m + 1][n + m + 1];
        int[] base = new int[m];
        for (int r = 0; r < m; r++) {
            System.arraycopy(a[r], 0, t[r], 0, n);
            t[r][n + r] = 1.0;
            t[r][n + m] = r == one ? 1.0 : 0.0;
            base[r] = n + r;
        }
        double[] goal = t[m];
        for (int r = 0; r < m; r++) for (int c = 0; c <= n + m; c++) if (c < n || c == n + m) goal[c] -= t[r][c];
        if (!run(t, base, n, n + m)) return null;
        if (goal[n + m] < -1.0e-6) return null;
        for (int r = 0; r < m; r++) {
            if (base[r] < n) continue;
            int best = -1;
            for (int c = 0; c < n; c++) if (Math.abs(t[r][c]) > 1.0e-7 && (best < 0 || Math.abs(t[r][c]) > Math.abs(t[r][best]))) best = c;
            if (best >= 0) turn(t, base, r, best);
        }
        java.util.Arrays.fill(goal, 0.0);
        System.arraycopy(cost, 0, goal, 0, n);
        for (int r = 0; r < m; r++) {
            if (base[r] >= n) continue;
            double share = cost[base[r]];
            if (share != 0.0) for (int c = 0; c <= n + m; c++) goal[c] -= share * t[r][c];
        }
        if (!run(t, base, n, n + m)) return null;
        if (prices != null) for (int r = 0; r < m; r++) prices[r] = -goal[n + r];
        double[] out = new double[n];
        for (int r = 0; r < m; r++) if (base[r] < n) out[base[r]] = t[r][n + m];
        return out;
    }

    private static boolean run(double[][] t, int[] base, int n, int last) {
        int m = base.length;
        double[] goal = t[m];
        boolean[] shut = new boolean[n];
        for (int step = 0; step < PATIENCE; step++) {
            int in = -1;
            boolean careful = step > PATIENCE / 4;
            for (int c = 0; c < n; c++) {
                if (shut[c] || goal[c] >= -TINY || in >= 0 && goal[c] >= goal[in]) continue;
                in = c;
                if (careful) break;
            }
            if (in < 0) return true;
            int out = -1;
            double least = Double.POSITIVE_INFINITY;
            for (int r = 0; r < m; r++) if (t[r][in] > PIVOT) least = Math.min(least, (Math.max(0.0, t[r][last]) + GIVE) / t[r][in]);
            for (int r = 0; r < m; r++) {
                if (t[r][in] <= PIVOT || Math.max(0.0, t[r][last]) / t[r][in] > least) continue;
                if (out < 0 || (careful ? base[r] < base[out] : t[r][in] > t[out][in])) out = r;
            }
            if (out < 0) {
                shut[in] = true;
                continue;
            }
            turn(t, base, out, in);
        }
        return false;
    }

    private static void turn(double[][] t, int[] base, int out, int in) {
        double[] own = t[out];
        double share = 1.0 / own[in];
        for (int c = 0; c < own.length; c++) own[c] *= share;
        own[in] = 1.0;
        for (int r = 0; r < t.length; r++) {
            if (r == out || t[r][in] == 0.0) continue;
            double[] row = t[r];
            double times = row[in];
            for (int c = 0; c < own.length; c++) row[c] -= times * own[c];
            row[in] = 0.0;
        }
        base[out] = in;
    }
}

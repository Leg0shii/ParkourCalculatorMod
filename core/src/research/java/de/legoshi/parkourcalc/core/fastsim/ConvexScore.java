package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;

import java.util.ArrayList;

import java.util.List;

public final class ConvexScore {
    private static final List<double[]> PLAYED = new ArrayList<double[]>();

    public static void begin(double yaw, double x, double z) {
        PLAYED.clear();
        PLAYED.add(new double[]{yaw, x, z});
    }

    public static void tick(double yaw, double x, double z) {
        PLAYED.add(new double[]{yaw, x, z});
    }

    static double[] seen(double[] turns, double unseen) {
        double[] out = turns.clone();
        int from = 0;
        for (int t = 1; t <= out.length; t++) {
            if (t < out.length && Math.signum(out[t]) == Math.signum(out[from])) continue;
            double mass = 0.0;
            for (int i = from; i < t; i++) mass += Math.abs(out[i]);
            if (mass < unseen) java.util.Arrays.fill(out, from, t, 0.0);
            from = t;
        }
        return out;
    }

    static double headed(double drift, double unseen) {
        int n = PLAYED.size() - 1;
        if (n < 1) return Double.NaN;
        double[] yaw = new double[n], x = new double[n + 1], z = new double[n + 1], none = new double[n + 1];
        for (int t = 0; t <= n; t++) {
            double dx = t == 0 ? 0.0 : PLAYED.get(t)[1] - PLAYED.get(t - 1)[1];
            double dz = t == 0 ? 0.0 : PLAYED.get(t)[2] - PLAYED.get(t - 1)[2];
            boolean goes = Math.hypot(dx, dz) >= drift;
            x[t] = t == 0 ? PLAYED.get(0)[1] : x[t - 1] + (goes ? dx : 0.0);
            z[t] = t == 0 ? PLAYED.get(0)[2] : z[t - 1] + (goes ? dz : 0.0);
            if (t < n) yaw[t] = Math.IEEEremainder(PLAYED.get(t + 1)[0], 360.0);
        }
        double[] d = new double[n];
        for (int t = 0; t < n; t++) d[t] = Math.IEEEremainder(yaw[t] - (t == 0 ? PLAYED.get(0)[0] : yaw[t - 1]), 360.0);
        d = seen(d, unseen);
        double at = PLAYED.get(0)[0];
        for (int t = 0; t < n; t++) yaw[t] = at += d[t];
        return WatchScore.of(PLAYED.get(0)[0], yaw, new ForwardPath(x, none, z, none, none, none)).cost;
    }

    public static double smooth(double[] d) {
        return headed(0.1, 0.5) + WatchScore.W_WOBBLE * Math.max(0, stutters(seen(d, 0.5)) - WatchScore.ofDeltas(seen(d, 0.5)).wobbles);
    }

    private static double back(double before, double mass, double rest) {
        return 1.5 * Math.max(0.0, 1.0 - rest / 12.0) * Math.min(1.0, Math.min(before, mass) / 20.0);
    }

    public static double style(double[] given) {
        double[] d = given.clone();
        int n = d.length;
        boolean[] flick = new boolean[n + 1];
        double out = 0.0;
        for (int t = 0; t < n - 1; t++) {
            double a = Math.abs(d[t]), b = Math.abs(d[t + 1]);
            if (d[t] * d[t + 1] < 0 && Math.min(a, b) >= 30 && Math.max(a, b) <= 54 && Math.abs(d[t] + d[t + 1]) <= 12
                    && (t == 0 || Math.abs(d[t - 1]) <= 15) && (t + 2 >= n || Math.abs(d[t + 2]) <= 15)) {
                flick[t] = flick[t + 1] = true;
                out += 0.4 + Math.max(0, 43 - Math.min(a, b)) * 0.12 + Math.abs(d[t] + d[t + 1]) * 0.05;
            }
        }
        for (int t = 0; t < n; t++) {
            d[t] = flick[t] ? 0.0 : d[t];
        }
        double way = 0, mass = 0, before = 0, rest = 0;
        int last = 0;
        for (int t = 0; t < n; t++) {
            double s = Math.abs(d[t]);
            out += 0.0004 * s * s + 0.002 * s + 0.03 * Math.max(0, s - 30) + 0.1 * Math.max(0, s - 60);
            if (t > 0 && !flick[t] && !flick[t - 1]) {
                double c = d[t] - d[t - 1];
                out += 0.0008 * c * c + 0.02 * Math.abs(c);
            }
            if (s <= 0.3) {
                continue;
            }
            if (way == 0 || Math.signum(d[t]) != way || t - last > 6) {
                out += 0.6 + back(before, mass, rest);
                before = way != 0 && Math.signum(d[t]) != way ? mass : 0;
                rest = t - last - 1;
                mass = 0;
            }
            mass += s;
            way = Math.signum(d[t]);
            last = t;
        }
        return out + back(before, mass, rest);
    }

    static int stutters(double[] turns) {
        int out = 0, from = -1, last = -1;
        for (int t = 0; t <= turns.length; t++) {
            boolean turning = t < turns.length && Math.abs(turns[t]) > WatchScore.VISIBLE_DEG;
            boolean ends = t == turns.length || turning && from >= 0 && (turns[t] > 0.0 != turns[last] > 0.0 || t - last > WatchScore.SHORT_HOLD_TICKS);
            if (ends && from >= 0) {
                out += dips(turns, from, last + 1);
                from = -1;
            }
            if (turning) {
                from = from < 0 ? t : from;
                last = t;
            }
        }
        return out;
    }

    static int dips(double[] d, int from, int to) {
        int count = 0, dir = 0;
        double extreme = Math.abs(d[from]);
        for (int t = from + 1; t < to; t++) {
            double v = Math.abs(d[t]);
            double floor = Math.max(WatchScore.PEAK_FLOOR_DEG, WatchScore.PEAK_RELATIVE * Math.max(v, extreme));
            if (dir == 0) {
                if (v - extreme > floor) { dir = 1; extreme = v; }
                else if (extreme - v > floor) { dir = -1; extreme = v; }
            } else if (dir > 0) {
                if (v > extreme) extreme = v;
                else if (extreme - v > floor) { dir = -1; extreme = v; }
            } else {
                if (v < extreme) extreme = v;
                else if (v - extreme > floor) { count++; dir = 1; extreme = v; }
            }
        }
        return count;
    }
}

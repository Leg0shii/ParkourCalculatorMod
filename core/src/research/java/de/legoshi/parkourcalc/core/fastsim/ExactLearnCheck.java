package de.legoshi.parkourcalc.core.fastsim;

import java.util.Locale;
import java.util.Random;

public final class ExactLearnCheck {

    private ExactLearnCheck() {
    }

    private static final class Way {
        int n;
        double[] s;
        double[] push;
        double[][] rows;
        double[] stop;
        double[] keep;
        double[] slow;
        boolean[] crept;
        int[] held;
        double[] end;
        double[][] cuts;
    }

    private static Way way(Random r) {
        Way w = new Way();
        w.n = 5 + r.nextInt(40);
        w.s = new double[] {r.nextDouble() * 0.6, r.nextDouble() * 0.6, r.nextDouble() * 0.4 - 0.2, r.nextDouble() * 0.4 - 0.2};
        w.push = new double[w.n];
        w.rows = new double[w.n + 1][];
        w.stop = new double[2 * w.n];
        w.keep = new double[2 * w.n];
        w.slow = new double[2 * w.n];
        w.crept = new boolean[2 * w.n];
        w.held = new int[2 * w.n];
        w.cuts = new double[w.n][];
        double x = w.s[0];
        double z = w.s[1];
        double vx = w.s[2];
        double vz = w.s[3];
        double angle = r.nextDouble() * 7.0;
        for (int t = 0; t < w.n; t++) {
            boolean ground = r.nextInt(6) == 0;
            w.push[t] = ground ? r.nextBoolean() ? 0.32 : 0.13 : 0.026;
            w.keep[2 * t] = w.keep[2 * t + 1] = ground ? 0.546 : 0.91;
            angle += r.nextGaussian() * 0.4;
            boolean sneaks = r.nextInt(12) == 0;
            for (int a = 0; a < 2; a++) w.crept[2 * t + a] = sneaks && r.nextInt(3) > 0;
            double wx = vx + w.push[t] * Math.cos(angle);
            double wz = vz + w.push[t] * Math.sin(angle);
            w.slow[2 * t] = r.nextInt(8) == 0 ? 0.005 : 0.0;
            double goX = w.crept[2 * t] ? 0.5 * wx : wx;
            double goZ = w.crept[2 * t + 1] ? 0.5 * wz : wz;
            if (r.nextInt(3) > 0) {
                w.held[2 * t] = (int) Math.signum(wx);
                w.held[2 * t + 1] = (int) Math.signum(wz);
            }
            w.stop[2 * t] = w.stop[2 * t + 1] = Double.NaN;
            if (r.nextInt(12) == 0) {
                w.stop[2 * t] = x + 0.5 * wx;
                goX = 0.5 * wx;
            }
            if (r.nextInt(5) == 0) {
                double a = r.nextGaussian();
                double b = r.nextGaussian();
                double c = r.nextGaussian() * 3.0;
                double d = r.nextGaussian() * 3.0;
                w.cuts[t] = new double[] {a, b, c, d, a * x + b * z + c * vx + d * vz + r.nextGaussian() * 0.1 + 0.05};
            }
            x += goX;
            z += goZ;
            vx = Double.isNaN(w.stop[2 * t]) ? w.keep[2 * t] * wx : 0.0;
            vz = w.keep[2 * t] * wz;
            if (r.nextInt(3) == 0) {
                double room = 0.4 * r.nextDouble();
                double shift = r.nextGaussian() * 0.05;
                w.rows[t + 1] = new double[] {x - room * r.nextDouble() + shift, x + room + shift, r.nextBoolean() ? z - room : -1.0e300, z + room};
                if (w.rows[t + 1][2] < -1.0e200) w.rows[t + 1][2] = Double.NEGATIVE_INFINITY;
            }
        }
        double g = r.nextGaussian() * 0.1;
        w.rows[w.n] = new double[] {x + g, x + g + 0.3, z + g, z + g + 0.4};
        if (r.nextInt(3) == 0) {
            double a = r.nextGaussian();
            double b = r.nextGaussian();
            double c = r.nextGaussian() * 3.0;
            double d = r.nextGaussian() * 3.0;
            w.end = new double[] {a, b, c, d, a * x + b * z + c * vx + d * vz + r.nextGaussian() * 0.1};
        }
        return w;
    }

    private static void load(ExactChainSolver c, Way w) {
        c.begin(w.n, w.s[0], w.s[1], w.s[2], w.s[3]);
        for (int t = 0; t < w.n; t++) {
            c.push[t] = w.push[t];
            if (w.cuts[t] != null) c.cut(t, w.cuts[t], 0, w.cuts[t][4]);
            for (int a = 0; a < 2; a++) {
                c.stop[2 * t + a] = w.stop[2 * t + a];
                c.keep[2 * t + a] = w.keep[2 * t + a];
                if (Boolean.getBoolean("pkc.check.tilt") && (t + a) % 3 > 0) {
                    c.carry[2 * t + a] = 0.9;
                    c.drift(t, a, -0.02, 0.02);
                    c.tilt(t, a, 0, true, 1.0, 0.004);
                    c.tilt(t, a, 1, true, 0.87, 0.005);
                    c.tilt(t, a, 0, false, 0.85, -0.005);
                    c.tilt(t, a, 1, false, 0.95, -0.004 * (1 + t % 2));
                } else {
                    c.drift(t, a, -w.slow[2 * t + a], w.slow[2 * t + a]);
                }
                c.crept[2 * t + a] = w.crept[2 * t + a];
                if (w.crept[2 * t + a]) {
                    int held = w.held[2 * t + a];
                    c.creep(t, a, held > 0 ? 0.0 : -0.2, held < 0 ? 0.0 : 0.2);
                    if (held == 0 && Double.isNaN(w.stop[2 * t + a]) && Boolean.getBoolean("pkc.check.mix")) c.mix(t, a, -0.2 + 0.1 * (t % 2), 0.2);
                    if (held != 0 && Double.isNaN(w.stop[2 * t + a])) c.between(ExactChainSolver.HELD, t, a, held > 0 ? 0.0 : Double.NEGATIVE_INFINITY, held < 0 ? 0.0 : Double.POSITIVE_INFINITY);
                }
                if (w.rows[t + 1] != null) c.between(t % 2 == 0 && Double.isNaN(w.stop[2 * t + a]) ? ExactChainSolver.LAND : ExactChainSolver.PLACE, t % 2 == 0 && Double.isNaN(w.stop[2 * t + a]) ? t : t + 1, a, w.rows[t + 1][2 * a], w.rows[t + 1][2 * a + 1], t % 3 == 0 ? 20.0 : 1.0, t % 4 == 0 ? 7.0 : 1.0);
            }
        }
        if (w.end != null) c.end(w.end, 0, w.end[4]);
    }

    private static void rings(ExactChainSolver c, Random r) {
        for (int t = 0; t < c.ticks; t++) {
            if (r.nextInt(3) > 0) continue;
            double half = Math.PI / (2 + r.nextInt(12));
            c.ring(t, r.nextDouble() * 7.0, c.push[t] * (0.7 + 0.29 * r.nextDouble()) * Math.cos(half));
        }
    }

    private static double reached(ExactChainSolver c, int t) {
        double s = c.rest[t];
        for (int k = 0; k < 2; k++) s += c.weights[4 * t + k] * c.value[ExactChainSolver.PLACE][2 * t + k] + c.weights[4 * t + 2 + k] * c.value[ExactChainSolver.SPEED][2 * t + k];
        return s;
    }

    public static void main(String[] args) {
        ExactChainSolver c = new ExactChainSolver(64);
        int refused = 0;
        int open = 0;
        int unclear = 0;
        long rounds = 0;
        double worst = 0.0;
        double turned = 0.0;
        int cases = Integer.parseInt(args[0]);
        long begin = 0;
        for (int i = args.length > 1 ? Integer.parseInt(args[1]) : 0; i < cases; i++) {
            if (i == cases / 2) {
                begin = System.nanoTime();
                rounds = 0;
            }
            load(c, way(new Random(i)));
            if (Boolean.getBoolean("pkc.check.rings")) rings(c, new Random(~i));
            c.solve();
            rounds += c.rounds;
            if (c.upper <= 0.0) open++;
            else if (c.lower > 1.0e-9) refused++;
            else unclear++;
            if (c.lower > c.upper + 1.0e-9) System.out.println("CROSSED " + i + " " + c.lower + " " + c.upper);
            if (c.rounds >= 40 && worst++ < 10) System.out.println("SLOW " + i + " " + c.lower + " " + c.upper + " rounds " + c.rounds);
            for (int t = 1; t <= c.ticks; t++) turned = Math.max(turned, reached(c, t - 1) - reached(c, t));
        }
        System.out.println("rows " + c.rowsSeen + " kept " + c.rowsKept);
        System.out.println(String.format(Locale.ROOT, "open %d refused %d unclear %d rounds %.1f us %.1f weights fall along a way by at most %.3e", open, refused, unclear, rounds / (cases / 2.0),
                (System.nanoTime() - begin) / 1000.0 / (cases / 2.0), turned));
    }
}

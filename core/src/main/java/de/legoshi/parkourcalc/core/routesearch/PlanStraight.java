package de.legoshi.parkourcalc.core.routesearch;

final class PlanStraight {

    static final boolean ON = !"false".equals(System.getProperty("pkc.plan.straight"));

    private PlanStraight() {
    }

    static double[][] trail(PlanCandidate c) {
        double[][] out = new double[c.ticks + 1][];
        int from = 0;
        for (PlanTree.Landing l : c.path) {
            from = line(c.trail, from, l.leg.leave, out);
            from = line(c.trail, from, l.tick, out);
        }
        line(c.trail, from, c.ticks, out);
        return out;
    }

    private static int line(double[][] trail, int from, int to, double[][] out) {
        if (to <= from) {
            out[from] = trail[from];
            return from;
        }
        double[] a = trail[from];
        double[] b = trail[to];
        for (int t = from; t <= to; t++) {
            double part = (t - from) / (double) (to - from);
            out[t] = new double[]{a[0] + part * (b[0] - a[0]), a[1] + part * (b[1] - a[1])};
        }
        return to;
    }
}

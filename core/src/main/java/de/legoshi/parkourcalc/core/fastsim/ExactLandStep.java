package de.legoshi.parkourcalc.core.fastsim;

final class ExactLandStep {

    static final double FAR = Double.POSITIVE_INFINITY;

    private static final double STRAIGHT = 0.98;
    private static final double SNEAK = 0.294;
    private static final double SNEAK_ASIDE = 0.294 * Math.sqrt(2.0);
    private static final double[] PARTS = {0.0, SNEAK / 1.3, SNEAK, SNEAK_ASIDE / 1.3, SNEAK_ASIDE, STRAIGHT / 1.3, 1.0 / 1.3, STRAIGHT, 1.0};
    private static final double[] WALKING = {0.0, SNEAK, SNEAK_ASIDE, STRAIGHT, 1.0};
    private static final double[] RUNNING = {0.0, SNEAK / 1.3, SNEAK_ASIDE / 1.3, STRAIGHT / 1.3, 1.0 / 1.3, STRAIGHT, 1.0};
    private static final double[] SNEAKING = {0.0, Math.sqrt(0.5) / 1.3, Math.sqrt(0.5), 1.0 / 1.3, 1.0};
    static final int ANY = 0;
    static final int WALKS = 1;
    static final int RUNS = 2;
    static final int SNEAKS = 3;
    private static final double[] NONE = new double[0];

    final double[] place = {-FAR, FAR, -FAR, FAR};
    final double[] next = {-FAR, FAR, -FAR, FAR};
    final double[] after = {-FAR, FAR, -FAR, FAR};
    final double[] ahead = {-FAR, FAR, -FAR, FAR};
    final double[] stop = {Double.NaN, Double.NaN};
    final double[] keep = {1.0, 1.0};
    double slow;
    double push;
    double clamp = FAR;
    boolean crept;
    int pace;
    boolean unknown;
    boolean web;
    final double[] past = {-FAR, FAR, -FAR, FAR};
    int backs = 15;

    void lose() {
        unknown = true;
        web = false;
    }

    boolean lost() {
        return unknown && !web;
    }

    double share(int axis) {
        return web && free(axis) ? ExactBlocks.WEB_WALK : 1.0;
    }

    ExactLandStep copy() {
        ExactLandStep out = new ExactLandStep();
        System.arraycopy(place, 0, out.place, 0, 4);
        System.arraycopy(next, 0, out.next, 0, 4);
        System.arraycopy(after, 0, out.after, 0, 4);
        System.arraycopy(ahead, 0, out.ahead, 0, 4);
        System.arraycopy(stop, 0, out.stop, 0, 2);
        System.arraycopy(keep, 0, out.keep, 0, 2);
        out.slow = slow;
        out.push = push;
        out.clamp = clamp;
        out.crept = crept;
        out.pace = pace;
        out.unknown = unknown;
        out.web = web;
        System.arraycopy(past, 0, out.past, 0, 4);
        out.backs = backs;
        return out;
    }

    double[] strengths() {
        if (unknown) return NONE;
        double most = push / 1.00006;
        if (crept) return new double[] {0.0, most * Math.sqrt(0.5), most};
        if (pace != ANY || most <= 0.2) {
            double[] parts = pace == WALKS ? WALKING : pace == RUNS ? RUNNING : pace == SNEAKS ? SNEAKING : PARTS;
            double[] out = new double[parts.length];
            for (int i = 0; i < out.length; i++) out[i] = parts[i] * most;
            return out;
        }
        double run = (most - 0.2) / STRAIGHT;
        double walk = run / 1.3;
        return new double[] {0.0, SNEAK * walk, SNEAK_ASIDE * walk, STRAIGHT * walk, walk, Math.sqrt(0.04 + run * run + 0.4 * run * Math.sqrt(0.5)), most};
    }

    double walks() {
        double most = push / 1.00006;
        return unknown || crept || most <= 0.04 ? 0.0 : (most <= 0.2 ? most : (most - 0.2) / STRAIGHT) / 1.3;
    }

    boolean free(int axis) {
        return Double.isNaN(stop[axis]);
    }

    static void cut(double[] rows, int axis, double low, double high) {
        rows[2 * axis] = Math.max(rows[2 * axis], low);
        rows[2 * axis + 1] = Math.min(rows[2 * axis + 1], high);
    }

    boolean sameMove(ExactLandStep o) {
        return push == o.push && slow == o.slow && clamp == o.clamp && crept == o.crept && pace == o.pace && unknown == o.unknown && same(stop[0], o.stop[0]) && same(stop[1], o.stop[1])
                && keep[0] == o.keep[0] && keep[1] == o.keep[1];
    }

    private static boolean same(double a, double b) {
        return Double.doubleToLongBits(a) == Double.doubleToLongBits(b);
    }
}

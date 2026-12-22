package de.legoshi.parkourcalc.core.fastsim;

final class ExactLandStep {

    static final double FAR = Double.POSITIVE_INFINITY;

    final double[] place = {-FAR, FAR, -FAR, FAR};
    final double[] next = {-FAR, FAR, -FAR, FAR};
    final double[] after = {-FAR, FAR, -FAR, FAR};
    final double[] stop = {Double.NaN, Double.NaN};
    final double[] keep = {1.0, 1.0};
    double slow;
    double push;
    double clamp = FAR;
    boolean crept;
    boolean unknown;
    final boolean[] held = {true, true};

    ExactLandStep copy() {
        ExactLandStep out = new ExactLandStep();
        System.arraycopy(place, 0, out.place, 0, 4);
        System.arraycopy(next, 0, out.next, 0, 4);
        System.arraycopy(after, 0, out.after, 0, 4);
        System.arraycopy(stop, 0, out.stop, 0, 2);
        System.arraycopy(keep, 0, out.keep, 0, 2);
        out.slow = slow;
        out.push = push;
        out.clamp = clamp;
        out.crept = crept;
        out.unknown = unknown;
        System.arraycopy(held, 0, out.held, 0, 2);
        return out;
    }

    boolean free(int axis) {
        return Double.isNaN(stop[axis]);
    }

    static void cut(double[] rows, int axis, double low, double high) {
        rows[2 * axis] = Math.max(rows[2 * axis], low);
        rows[2 * axis + 1] = Math.min(rows[2 * axis + 1], high);
    }

    boolean sameMove(ExactLandStep o) {
        return push == o.push && slow == o.slow && clamp == o.clamp && crept == o.crept && unknown == o.unknown && same(stop[0], o.stop[0]) && same(stop[1], o.stop[1])
                && keep[0] == o.keep[0] && keep[1] == o.keep[1];
    }

    private static boolean same(double a, double b) {
        return Double.doubleToLongBits(a) == Double.doubleToLongBits(b);
    }
}

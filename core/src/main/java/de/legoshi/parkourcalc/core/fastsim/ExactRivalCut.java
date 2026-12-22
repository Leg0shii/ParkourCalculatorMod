package de.legoshi.parkourcalc.core.fastsim;

final class ExactRivalCut {

    static final int LOOSE = 0;
    static final int INSIDE = 1;
    static final int TOP = 2;
    static final int BOTTOM = 3;
    static final int JUMP = 1;
    static final int LEAPT = 2;

    private static final int EDGES = 0;
    private static final int SPEED = 1;
    private static final int LIMIT = 2;
    private static final int RUN = 3;
    private static final int WALK = 4;
    private static final double BOOST = 0.2;
    private static final double SLOW_AIR = 0.02001;

    final String name;
    private final int kind;
    final int tick;
    private boolean[] shut;
    private int axis;
    private double low;
    private double high;

    private ExactRivalCut(int kind, int tick, String name) {
        this.kind = kind;
        this.tick = tick;
        this.name = name;
    }

    static ExactRivalCut edges(int tick, boolean[] shut, String name) {
        ExactRivalCut out = new ExactRivalCut(EDGES, tick, name);
        out.shut = shut;
        return out;
    }

    static ExactRivalCut speed(int tick, int axis, double low, double high, String name) {
        ExactRivalCut out = new ExactRivalCut(SPEED, tick, name);
        out.axis = axis;
        out.low = low;
        out.high = high;
        return out;
    }

    static ExactRivalCut limit(int tick, int axis, int mode, String name) {
        ExactRivalCut out = new ExactRivalCut(LIMIT, tick, name);
        out.axis = axis;
        out.low = mode;
        return out;
    }

    static ExactRivalCut run(int tick, double middle, double half, String name) {
        ExactRivalCut out = new ExactRivalCut(RUN, tick, name);
        out.low = middle;
        out.high = half;
        return out;
    }

    static ExactRivalCut walk(int tick, String name) {
        return new ExactRivalCut(WALK, tick, name);
    }

    boolean aims() {
        return kind == RUN;
    }

    static double speed(double push) {
        return (push - BOOST) / 0.98;
    }

    static double inner(double push) {
        double p = speed(push);
        return 0.998 * Math.sqrt(BOOST * BOOST + p * p + 2 * BOOST * p * Math.sqrt(0.5));
    }

    static boolean leaps(ExactRivalField f, int e) {
        return f.jump != null && f.jump[e] == JUMP && f.push[e] > BOOST;
    }

    void on(ExactRivalField f, double[] box, boolean[] shutNodes, boolean[] openEdges, ExactRivalField.More more, double[] push) {
        if (kind == SPEED) {
            for (int n = 0; n < f.nodes; n++) {
                if (f.tick[n] != tick) continue;
                int i = 2 * (n * ExactRivalField.DIM + 2 + axis);
                box[i] = Math.max(box[i], low);
                box[i + 1] = Math.min(box[i + 1], high);
                if (box[i] <= box[i + 1]) continue;
                shutNodes[n] = true;
                box[i] = box[i + 1];
            }
            return;
        }
        for (int e = 0; e < f.edges; e++) {
            if (!openEdges[e]) continue;
            int t = f.tick[f.from[e]];
            if (kind == WALK && t == tick + 1 && more.jump[e] == LEAPT) push[e] = Math.min(push[e], SLOW_AIR);
            if (t != tick) continue;
            if (kind == EDGES) openEdges[e] = !shut[more.base == null ? e : more.base[e]];
            else if (kind == LIMIT) {
                int mode = (int) low;
                int i = 2 * e + axis;
                if (f.clamp[e] == Double.POSITIVE_INFINITY) openEdges[e] = mode == INSIDE;
                else if (more.mode[i] != LOOSE && more.mode[i] != mode) openEdges[e] = false;
                else more.mode[i] = (byte) mode;
            } else {
                boolean leaps = more.jump[e] == JUMP && push[e] > BOOST;
                if (kind == WALK) {
                    if (leaps) push[e] = speed(push[e]) / 1.3 * 1.0002;
                } else if (!leaps) openEdges[e] = false;
                else {
                    more.arc[3 * e] = low;
                    more.arc[3 * e + 1] = high;
                    more.arc[3 * e + 2] = inner(push[e]);
                }
            }
        }
    }
}

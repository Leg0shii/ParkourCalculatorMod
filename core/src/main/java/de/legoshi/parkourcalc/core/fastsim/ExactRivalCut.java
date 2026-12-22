package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;

final class ExactRivalCut {

    static final int LOOSE = 0;
    static final int INSIDE = 1;
    static final int TOP = 2;
    static final int BOTTOM = 3;
    static final int JUMP = 1;
    static final int LEAPT = 2;
    private static final int LEAPS = 3;
    static final int SMALL = 4;
    static final int MOVES = 1;
    static final int STANDS = 2;
    static final double LESS = 0.42;
    static final double MORE = 0.752;
    static final double PLAIN = 0.7705;
    static final double RUNS = 0.978;
    static final int EASY = 8;
    static final int FAST = 16;

    private static final int EDGES = 0;
    private static final int SPEED = 1;
    private static final int LIMIT = 2;
    private static final int RUN = 3;
    private static final int WALK = 4;
    private static final int CREEP = 5;
    private static final int FULL = 6;
    private static final int EVEN = 7;
    private static final int CLIP = 8;
    static final double STEP = 0.05;
    private static final double BOOST = 0.2;
    private static final double SLOW_AIR = 0.02001;

    final String name;
    private final int kind;
    final int tick;
    int what;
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

    static ExactRivalCut clip(int tick, int axis, int kind, String name) {
        ExactRivalCut out = new ExactRivalCut(CLIP, tick, name);
        out.axis = axis;
        out.low = kind;
        return out;
    }

    private void clip(ExactRivalField f, int e, boolean[] openEdges, ExactRivalField.More more, double[] rows) {
        int kind = (int) low;
        int i = 2 * e + axis;
        if (!f.soft[e]) {
            if (kind != MOVES) openEdges[e] = false;
            return;
        }
        if (rows[i * ExactRivalField.ROW + ExactRivalField.HOLD] == 0) return;
        if (more.fixed[i] != 0) {
            if (more.fixed[i] != kind) openEdges[e] = false;
            return;
        }
        more.fixed[i] = (byte) kind;
        int r = i * ExactRivalField.ROW;
        if (kind == STANDS) rows[r + ExactRivalField.GAIN] = 0;
        if (kind == MOVES || kind == STANDS) return;
        double by = STEP * (kind > 0 ? kind - STANDS : kind);
        rows[r + ExactRivalField.SHIFT] -= by;
        rows[r + ExactRivalField.NEXT_LOW] += by;
        rows[r + ExactRivalField.NEXT_HIGH] += by;
        if (by > 0) more.drive[2 * i] = by - 1.0e-6;
        else more.drive[2 * i + 1] = by + 1.0e-6;
    }

    static ExactRivalCut creep(int tick, String name) {
        return new ExactRivalCut(CREEP, tick, name);
    }

    static ExactRivalCut full(int tick, double middle, double half, String name) {
        ExactRivalCut out = new ExactRivalCut(FULL, tick, name);
        out.low = middle;
        out.high = half;
        return out;
    }

    static ExactRivalCut even(int tick, int fast, String name) {
        ExactRivalCut out = new ExactRivalCut(EVEN, tick, name);
        out.low = fast;
        return out;
    }

    private static double least(int jump) {
        return (jump & FAST) != 0 ? RUNS : MORE;
    }

    static boolean banded(ExactRivalField f, int e) {
        return (f.jump[e] & (EASY | FAST)) != 0;
    }

    static boolean gapped(ExactRivalField f, int e) {
        return !f.soft[e] && f.jump != null && (f.jump[e] & SMALL) == 0 && !leaps(f, e);
    }

    static List<ExactRivalCut> marked(List<ExactRivalCut> cuts, int what) {
        for (ExactRivalCut cut : cuts) cut.what = what;
        return cuts;
    }

    boolean aims() {
        return kind == RUN || kind == FULL;
    }

    boolean sorts(ExactRivalCut other) {
        return kind == other.kind && tick == other.tick;
    }

    ExactRivalCut others() {
        return kind == RUN ? walk(tick, " t" + tick + "walk") : creep(tick, " t" + tick + "creep");
    }

    boolean aimed() {
        return aims() || kind == EVEN;
    }

    static double speed(double push) {
        return (push - BOOST) / 0.98;
    }

    static double inner(double push) {
        double p = speed(push);
        return 0.998 * Math.sqrt(BOOST * BOOST + p * p + 2 * BOOST * p * Math.sqrt(0.5));
    }

    static boolean leaps(ExactRivalField f, int e) {
        return f.jump != null && leaps(f.jump[e]);
    }

    private static boolean leaps(int jump) {
        return (jump & LEAPS) == JUMP;
    }

    void on(ExactRivalField f, double[] box, boolean[] shutNodes, boolean[] openEdges, ExactRivalField.More more, double[] push, double[] rows) {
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
            if (kind == WALK && t == tick + 1 && (more.jump[e] & LEAPS) == LEAPT) push[e] = Math.min(push[e], SLOW_AIR);
            if (t != tick) continue;
            if (kind == EDGES) openEdges[e] = !shut[more.base == null ? e : more.base[e]];
            else if (kind == LIMIT) {
                int mode = (int) low;
                int i = 2 * e + axis;
                if (f.clamp[e] == Double.POSITIVE_INFINITY) openEdges[e] = mode == INSIDE;
                else if (more.mode[i] != LOOSE && more.mode[i] != mode) openEdges[e] = false;
                else more.mode[i] = (byte) mode;
            } else if (kind == CLIP) {
                clip(f, e, openEdges, more, rows);
            } else if (kind == EVEN || kind == CREEP || kind == FULL) {
                if (f.soft[e]) {
                    if (kind != CREEP) openEdges[e] = false;
                    continue;
                }
                if (leaps(more.jump[e])) continue;
                boolean small = (more.jump[e] & SMALL) != 0;
                if (kind == CREEP) {
                    if ((more.jump[e] & (EASY | FAST)) != 0 || more.arc[3 * e + 1] > 0) openEdges[e] = false;
                    push[e] = Math.min(push[e], LESS * more.whole[e]);
                    more.jump[e] |= SMALL;
                    continue;
                }
                if (small) {
                    openEdges[e] = false;
                    continue;
                }
                if (kind == FULL) {
                    more.arc[3 * e] = low;
                    more.arc[3 * e + 1] = high;
                } else {
                    int band = low > 0 ? FAST : EASY;
                    if ((more.jump[e] & (EASY | FAST) & ~band) != 0) openEdges[e] = false;
                    more.jump[e] |= band;
                    if (band == EASY) push[e] = Math.min(push[e], PLAIN * more.whole[e]);
                    if (push[e] < least(band) * more.whole[e]) openEdges[e] = false;
                }
                if (more.arc[3 * e + 1] > 0) more.arc[3 * e + 2] = least(more.jump[e]) * more.whole[e];
            } else {
                boolean leaps = leaps(more.jump[e]);
                if (kind == WALK) {
                    if (leaps && more.arc[3 * e + 1] > 0) openEdges[e] = false;
                    if (leaps) more.whole[e] = push[e] = speed(push[e]) / 1.3 * 1.0002;
                    if (leaps) more.jump[e] &= ~JUMP;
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

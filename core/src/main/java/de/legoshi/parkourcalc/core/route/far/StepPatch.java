package de.legoshi.parkourcalc.core.route.far;

import java.util.Arrays;

final class StepPatch {

    static final double SIZE = 0.2;
    private static final double EDGE = 1.0e-6;

    static final class Grid {
        private final double west;
        private final double north;
        private final int rows;
        private final int words;

        Grid(double west, double east, double north, double south) {
            this.west = west;
            this.north = north;
            this.rows = (int) Math.ceil((south - north) / SIZE);
            this.words = ((int) Math.ceil((east - west) / SIZE) + 63) / 64;
        }
    }

    private final Grid grid;
    private long[] bits;
    private long[] spare;
    private int top;
    private int bottom = -1;

    StepPatch(Grid grid) {
        this.grid = grid;
        this.bits = new long[grid.rows * grid.words];
        this.top = grid.rows;
    }

    StepPatch copy() {
        StepPatch out = new StepPatch(grid);
        System.arraycopy(bits, 0, out.bits, 0, bits.length);
        out.top = top;
        out.bottom = bottom;
        return out;
    }

    private long mask(int word, int from, int to) {
        return -1L << Math.max(0, from - word * 64) & -1L >>> 63 - Math.min(63, to - word * 64);
    }

    StepPatch add(double[] rect, boolean whole) {
        int[] box = box(rect, whole);
        for (int row = box[2]; row <= box[3]; row++) {
            for (int word = box[0] >> 6; word <= box[1] >> 6 && box[0] <= box[1]; word++) {
                bits[row * grid.words + word] |= mask(word, box[0], box[1]);
            }
        }
        if (box[0] <= box[1] && box[2] <= box[3]) {
            top = Math.min(top, box[2]);
            bottom = Math.max(bottom, box[3]);
        }
        return this;
    }

    private int[] box(double[] rect, boolean whole) {
        int west = first(rect[0], grid.west, whole);
        int north = first(rect[2], grid.north, whole);
        return new int[]{Math.max(0, west), Math.min(grid.words * 64 - 1, last(rect[1], grid.west, whole, west)),
                Math.max(0, north), Math.min(grid.rows - 1, last(rect[3], grid.north, whole, north))};
    }

    private static int first(double from, double origin, boolean whole) {
        double at = (from - origin) / SIZE;
        return (int) (whole ? Math.ceil(at - EDGE) : Math.floor(at + EDGE));
    }

    private static int last(double to, double origin, boolean whole, int first) {
        double at = (to - origin) / SIZE;
        return whole ? (int) Math.floor(at + EDGE) - 1 : Math.max(first, (int) Math.ceil(at - EDGE) - 1);
    }

    boolean meets(double[] rect) {
        int[] box = box(rect, false);
        for (int row = Math.max(top, box[2]); row <= Math.min(bottom, box[3]); row++) {
            for (int word = box[0] >> 6; word <= box[1] >> 6 && box[0] <= box[1]; word++) {
                if ((bits[row * grid.words + word] & mask(word, box[0], box[1])) != 0L) {
                    return true;
                }
            }
        }
        return false;
    }

    boolean meets(StepPatch other) {
        for (int i = Math.max(top, other.top) * grid.words; i < (Math.min(bottom, other.bottom) + 1) * grid.words; i++) {
            if ((bits[i] & other.bits[i]) != 0L) {
                return true;
            }
        }
        return false;
    }

    StepPatch add(StepPatch other) {
        for (int i = 0; i < bits.length; i++) {
            bits[i] |= other.bits[i];
        }
        top = Math.min(top, other.top);
        bottom = Math.max(bottom, other.bottom);
        return this;
    }

    StepPatch keep(StepPatch other) {
        for (int i = top * grid.words; i < (bottom + 1) * grid.words; i++) {
            bits[i] &= other.bits[i];
        }
        return this;
    }

    StepPatch drop(StepPatch other) {
        for (int i = Math.max(top, other.top) * grid.words; i < (Math.min(bottom, other.bottom) + 1) * grid.words; i++) {
            bits[i] &= ~other.bits[i];
        }
        return this;
    }

    void drop(double[] rect) {
        int[] box = box(rect, false);
        for (int row = Math.max(top, box[2]); row <= Math.min(bottom, box[3]); row++) {
            for (int word = box[0] >> 6; word <= box[1] >> 6 && box[0] <= box[1]; word++) {
                bits[row * grid.words + word] &= ~mask(word, box[0], box[1]);
            }
        }
    }

    boolean empty() {
        while (top <= bottom && blank(top)) {
            top++;
        }
        while (top <= bottom && blank(bottom)) {
            bottom--;
        }
        return top > bottom;
    }

    private boolean blank(int row) {
        for (int i = row * grid.words; i < (row + 1) * grid.words; i++) {
            if (bits[i] != 0L) {
                return false;
            }
        }
        return true;
    }

    void widen(boolean corners, StepPatch walls) {
        if (spare == null) {
            spare = new long[bits.length];
        }
        int first = Math.max(0, top - 1);
        int last = Math.min(grid.rows - 1, bottom + 1);
        int n = grid.words;
        Arrays.fill(spare, first * n, (last + 1) * n, 0L);
        for (int row = top; row <= bottom; row++) {
            for (int i = 0; i < n; i++) {
                int at = row * n + i;
                long here = bits[at];
                long wide = here | here << 1 | here >>> 1 | (i > 0 ? bits[at - 1] >>> 63 : 0L) | (i + 1 < n ? bits[at + 1] << 63 : 0L);
                spare[at] |= wide;
                long beside = corners ? wide : here;
                if (row > 0) {
                    spare[at - n] |= beside;
                }
                if (row + 1 < grid.rows) {
                    spare[at + n] |= beside;
                }
            }
        }
        long[] old = bits;
        bits = spare;
        spare = old;
        Arrays.fill(old, first * n, (last + 1) * n, 0L);
        top = first;
        bottom = last;
        if (walls != null) {
            drop(walls);
        }
    }
}

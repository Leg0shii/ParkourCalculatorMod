package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class PlanQuickGrow {

    private static final int KEPT = 256;
    private static final AtomicReferenceArray<int[][]> DISKS = new AtomicReferenceArray<int[][]>(2 * KEPT);

    private static final int UNEVEN = 3;
    private static final double SHORT = UNEVEN - Math.sqrt(8.0);
    private static final double SPARE = Math.sqrt(12.5) - UNEVEN;
    private static final double WIDE = 0.61;
    private static final double MOST_LAG = 0.15;

    private final int rows;
    private final int words;
    private long[] wide = new long[64];
    private long[] spare = new long[64];
    private long[] tall = new long[64];
    private long[] next = new long[64];

    PlanQuickGrow(int rows, int words) {
        this.rows = rows;
        this.words = words;
    }

    static boolean wide(int radius, double lag) {
        return radius == UNEVEN && lag >= MOST_LAG;
    }

    static double lag(int radius, double lag) {
        return radius != UNEVEN ? lag : wide(radius, lag) ? lag - SPARE : lag + SHORT;
    }

    private static int[][] disk(int radius, boolean wide) {
        int key = 2 * radius + (wide ? 1 : 0);
        int[][] known = radius < KEPT ? DISKS.get(key) : null;
        if (known == null) {
            known = measured(radius, radius + (wide ? WIDE : PlanReach.ROUNDING));
            if (radius < KEPT) {
                DISKS.set(key, known);
            }
        }
        return known;
    }

    private static int[][] measured(int radius, double reach) {
        int[][] out = new int[radius + 1][];
        int n = 0;
        for (int up = radius; up >= 0; up--) {
            int side = (int) Math.floor(Math.sqrt(reach * reach - up * up));
            if (n == 0 || side > out[n - 1][0]) {
                out[n++] = new int[]{side, up};
            }
        }
        return Arrays.copyOf(out, n);
    }

    PlanCells grown(PlanCells cells, int radius, long[] mask) {
        int from = Integer.MAX_VALUE;
        int to = Integer.MIN_VALUE;
        int width = cells.width();
        for (int w = 0; w < width; w++) {
            long any = 0L;
            for (int i = w; i < cells.bits.length; i += width) {
                any |= cells.bits[i];
            }
            if (any != 0L) {
                from = Math.min(from, (cells.west + w) * 64 + Long.numberOfTrailingZeros(any));
                to = (cells.west + w) * 64 + 63 - Long.numberOfLeadingZeros(any);
            }
        }
        if (to < from) {
            return null;
        }
        int west = Math.max(0, from - radius) >> 6;
        int east = Math.min(words - 1, to + radius >> 6);
        int low = Math.max(0, cells.low - radius);
        int high = Math.min(rows - 1, cells.high + radius);
        int count = east - west + 1;
        int stride = count + (radius >> 6) + 1;
        int sourceSize = (cells.high - cells.low + 1) * stride;
        int size = (high - low + 3) * stride;
        fit(size + 2);
        Arrays.fill(wide, 0, sourceSize + 2, 0L);
        Arrays.fill(tall, 0, size, 0L);
        Arrays.fill(next, 0, size, 0L);
        int first = Math.max(west, cells.west);
        int last = Math.min(east, cells.east);
        for (int z = 0, at = 1; z <= cells.high - cells.low; z++, at += stride) {
            for (int w = first; w <= last; w++) {
                wide[at + w - west] = cells.bits[z * width + w - cells.west];
            }
        }
        int home = (cells.low - low + 1) * stride;
        int top = home;
        int bottom = home + sourceSize;
        int[][] disk = disk(radius, wide(radius, cells.lag));
        int side = 0;
        for (int i = 0; i <= disk.length; i++) {
            for (int up = i == 0 ? 0 : disk[i - 1][1] - (i < disk.length ? disk[i][1] : 0); up > 0; up--) {
                top = Math.max(stride, top - stride);
                bottom = Math.min(size - stride, bottom + stride);
                raise(top, bottom, stride);
            }
            if (i == disk.length) {
                break;
            }
            while (side < disk[i][0]) {
                int step = Math.min(63, Math.min(disk[i][0] - side, side + 1));
                widen(sourceSize, step);
                side += step;
            }
            for (int k = 0; k < sourceSize; k++) {
                tall[home + k] |= wide[k + 1];
            }
        }
        return cut(low, west, high - low + 1, count, stride, mask);
    }

    private void fit(int size) {
        if (tall.length < size) {
            int more = Math.max(size, 2 * tall.length);
            wide = new long[more];
            spare = new long[more];
            tall = new long[more];
            next = new long[more];
        }
    }

    private void raise(int top, int bottom, int stride) {
        long[] a = tall;
        long[] b = next;
        for (int i = top; i < bottom; i++) {
            b[i] = a[i - stride] | a[i] | a[i + stride];
        }
        tall = b;
        next = a;
    }

    private void widen(int size, int step) {
        long[] a = wide;
        long[] b = spare;
        int back = 64 - step;
        b[0] = 0L;
        b[size + 1] = 0L;
        for (int i = 1; i <= size; i++) {
            long v = a[i];
            b[i] = v | v << step | a[i - 1] >>> back | v >>> step | a[i + 1] << back;
        }
        wide = b;
        spare = a;
    }

    private PlanCells cut(int low, int west, int height, int count, int stride, long[] mask) {
        int firstRow = -1;
        int lastRow = -1;
        int firstWord = count;
        int lastWord = -1;
        for (int z = 0; z < height; z++) {
            int at = (z + 1) * stride;
            int from = (low + z) * words + west;
            long any = 0L;
            for (int w = 0; w < count; w++) {
                long v = mask == null ? tall[at + w] : tall[at + w] & mask[from + w];
                tall[at + w] = v;
                any |= v;
                if (v != 0L) {
                    firstWord = w < firstWord ? w : firstWord;
                    lastWord = w > lastWord ? w : lastWord;
                }
            }
            if (any != 0L) {
                firstRow = firstRow < 0 ? z : firstRow;
                lastRow = z;
            }
        }
        if (firstRow < 0) {
            return null;
        }
        PlanCells out = new PlanCells(low + firstRow, low + lastRow, west + firstWord, west + lastWord);
        int n = 0;
        for (int z = firstRow; z <= lastRow; z++) {
            int at = (z + 1) * stride;
            for (int w = firstWord; w <= lastWord; w++) {
                out.bits[n++] = tall[at + w];
            }
        }
        return out;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class PlanQuickGrow {

    private static final int KEPT = 256;
    private static final AtomicReferenceArray<int[][]> DISKS = new AtomicReferenceArray<int[][]>(2 * KEPT);

    private static final int NARROW = 16;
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

    private final PlanRoom room;

    PlanQuickGrow(int rows, int words, PlanRoom room) {
        this.room = room;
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
        int width = cells.width();
        int first = 0;
        long left = column(cells.bits, cells.size(), first, width);
        while (left == 0L) {
            if (++first == width) {
                return null;
            }
            left = column(cells.bits, cells.size(), first, width);
        }
        int last = width - 1;
        long right = last == first ? left : column(cells.bits, cells.size(), last, width);
        while (right == 0L) {
            last--;
            right = column(cells.bits, cells.size(), last, width);
        }
        int from = (cells.west + first) * 64 + Long.numberOfTrailingZeros(left);
        int to = (cells.west + last) * 64 + 63 - Long.numberOfLeadingZeros(right);
        int west = Math.max(0, from - radius) >> 6;
        int east = Math.min(words - 1, to + radius >> 6);
        int low = Math.max(0, cells.low - radius);
        int high = Math.min(rows - 1, cells.high + radius);
        return radius >= 1 && radius <= NARROW ? narrow(cells, radius, mask, from, to, low, high, west, east)
                : broad(cells, radius, mask, low, high, west, east);
    }

    private static long column(long[] bits, int size, int column, int width) {
        long any = 0L;
        if (width == 1) {
            for (int i = 0; i < size; i++) {
                any |= bits[i];
            }
        } else if (width == 2) {
            for (int i = 0, rows = size / 2; i < rows; i++) {
                any |= bits[2 * i + column];
            }
        } else if (width == 3) {
            for (int i = 0, rows = size / 3; i < rows; i++) {
                any |= bits[3 * i + column];
            }
        } else {
            for (int i = column; i < size; i += width) {
                any |= bits[i];
            }
        }
        return any;
    }

    private PlanCells narrow(PlanCells cells, int radius, long[] mask, int from, int to, int low, int high, int west, int east) {
        int height = high - low + 1;
        int count = east - west + 1;
        fit(Math.max(height + 2 * radius, height * count));
        boolean wide = wide(radius, cells.lag);
        if (count == 1) {
            load(cells, west, 0, low - radius, height + 2 * radius);
            spread(radius, wide, height);
            return single(low, west, height, mask);
        }
        int start = Math.max(0, from - radius);
        int end = Math.min(words * 64 - 1, to + radius);
        if (count == 2 && end - start < 64) {
            load(cells, west, start & 63, low - radius, height + 2 * radius);
            spread(radius, wide, height);
            return pair(low, west, start & 63, height, mask);
        }
        Arrays.fill(tall, 0, height * count, 0L);
        for (int at = start; ; at += 64 - 2 * radius) {
            int word = at >> 6;
            int shift = at & 63;
            load(cells, word, shift, low - radius, height + 2 * radius);
            spread(radius, wide, height);
            place(tall, (word - west) * height, shift, height);
            if (shift != 0 && word < east) {
                place(tall, (word - west + 1) * height, shift - 64, height);
            }
            if (at + 63 >= end) {
                break;
            }
        }
        return columns(low, west, height, count, mask);
    }

    private void load(PlanCells cells, int word, int shift, int low, int height) {
        long[] a = this.wide;
        long[] bits = cells.bits;
        int width = cells.width();
        int first = cells.low - low;
        int last = first + cells.high - cells.low + 1;
        int column = word - cells.west;
        for (int i = 0; i < first; i++) {
            a[i] = 0L;
        }
        for (int i = last; i < height; i++) {
            a[i] = 0L;
        }
        boolean here = column >= 0 && column < width;
        boolean there = shift != 0 && column + 1 >= 0 && column + 1 < width;
        if (width == 1) {
            alone(bits, a, first, last - first, here ? shift : shift - 64, here || there);
        } else if (width == 2 && here && there) {
            for (int i = 0; i < last - first; i++) {
                a[first + i] = bits[2 * i] >>> shift | bits[2 * i + 1] << -shift;
            }
        } else if (width == 3 && here && there) {
            for (int i = 0; i < last - first; i++) {
                a[first + i] = bits[3 * i + column] >>> shift | bits[3 * i + column + 1] << -shift;
            }
        } else if (here && there) {
            for (int i = first, k = column; i < last; i++, k += width) {
                a[i] = bits[k] >>> shift | bits[k + 1] << -shift;
            }
        } else if (here) {
            for (int i = first, k = column; i < last; i++, k += width) {
                a[i] = bits[k] >>> shift;
            }
        } else if (there) {
            for (int i = first, k = column + 1; i < last; i++, k += width) {
                a[i] = bits[k] << -shift;
            }
        } else {
            for (int i = first; i < last; i++) {
                a[i] = 0L;
            }
        }
    }

    private static void alone(long[] bits, long[] a, int first, int count, int shift, boolean any) {
        if (!any) {
            Arrays.fill(a, first, first + count, 0L);
        } else if (shift == 0) {
            System.arraycopy(bits, 0, a, first, count);
        } else if (shift > 0) {
            for (int i = 0; i < count; i++) {
                a[first + i] = bits[i] >>> shift;
            }
        } else {
            int up = -shift;
            for (int i = 0; i < count; i++) {
                a[first + i] = bits[i] << up;
            }
        }
    }

    private void spread(int radius, boolean wide, int height) {
        switch (radius) {
            case 1:
                spread1(this.wide, next, height);
                break;
            case 2:
                spread2(this.wide, next, height);
                break;
            case UNEVEN:
                if (wide) {
                    spreadWide(this.wide, next, height);
                } else {
                    spread3(this.wide, next, height);
                }
                break;
            case 4:
                spread4(this.wide, next, height);
                break;
            case 5:
                spread5(this.wide, next, height);
                break;
            case 6:
                spread6(this.wide, next, height);
                break;
            default:
                spreadAny(this.wide, next, height, radius, disk(radius, wide));
                break;
        }
    }

    private static void spread1(long[] a, long[] b, int height) {
        long r0 = a[0];
        long r1 = a[1];
        for (int i = 0; i < height; i++) {
            long r2 = a[i + 2];
            long v = r0 | r1 | r2;
            b[i] = v | v << 1 | v >>> 1;
            r0 = r1;
            r1 = r2;
        }
    }

    private static void spread2(long[] a, long[] b, int height) {
        long r0 = a[0];
        long r1 = a[1];
        long r2 = a[2];
        long r3 = a[3];
        for (int i = 0; i < height; i++) {
            long r4 = a[i + 4];
            long v = r1 | r2 | r3;
            v |= v << 1 | v >>> 1 | r0 | r4;
            b[i] = v | v << 1 | v >>> 1;
            r0 = r1;
            r1 = r2;
            r2 = r3;
            r3 = r4;
        }
    }

    private static void spread3(long[] a, long[] b, int height) {
        long r0 = a[0];
        long r1 = a[1];
        long r2 = a[2];
        long r3 = a[3];
        long r4 = a[4];
        long r5 = a[5];
        for (int i = 0; i < height; i++) {
            long r6 = a[i + 6];
            long v = r2 | r3 | r4;
            v |= v << 1 | v >>> 1 | r1 | r5;
            v |= v << 1 | v >>> 1 | r0 | r6;
            b[i] = v | v << 1 | v >>> 1;
            r0 = r1;
            r1 = r2;
            r2 = r3;
            r3 = r4;
            r4 = r5;
            r5 = r6;
        }
    }

    private static void spreadWide(long[] a, long[] b, int height) {
        long r0 = a[0];
        long r1 = a[1];
        long r2 = a[2];
        long r3 = a[3];
        long r4 = a[4];
        long r5 = a[5];
        for (int i = 0; i < height; i++) {
            long r6 = a[i + 6];
            long v = r1 | r2 | r3 | r4 | r5;
            v |= v << 1 | v >>> 1 | r0 | r6;
            b[i] = v | v << 1 | v >>> 1 | v << 2 | v >>> 2;
            r0 = r1;
            r1 = r2;
            r2 = r3;
            r3 = r4;
            r4 = r5;
            r5 = r6;
        }
    }

    private static void spread4(long[] a, long[] b, int height) {
        long r0 = a[0];
        long r1 = a[1];
        long r2 = a[2];
        long r3 = a[3];
        long r4 = a[4];
        long r5 = a[5];
        long r6 = a[6];
        long r7 = a[7];
        for (int i = 0; i < height; i++) {
            long r8 = a[i + 8];
            long v = r2 | r3 | r4 | r5 | r6;
            v |= v << 1 | v >>> 1 | r1 | r7;
            v |= v << 1 | v >>> 1 | r0 | r8;
            b[i] = v | v << 1 | v >>> 1 | v << 2 | v >>> 2;
            r0 = r1;
            r1 = r2;
            r2 = r3;
            r3 = r4;
            r4 = r5;
            r5 = r6;
            r6 = r7;
            r7 = r8;
        }
    }

    private static void spread5(long[] a, long[] b, int height) {
        long r0 = a[0];
        long r1 = a[1];
        long r2 = a[2];
        long r3 = a[3];
        long r4 = a[4];
        long r5 = a[5];
        long r6 = a[6];
        long r7 = a[7];
        long r8 = a[8];
        long r9 = a[9];
        for (int i = 0; i < height; i++) {
            long r10 = a[i + 10];
            long v = r3 | r4 | r5 | r6 | r7;
            v |= v << 1 | v >>> 1 | r2 | r8;
            v |= v << 1 | v >>> 1 | r1 | r9;
            v |= v << 1 | v >>> 1 | r0 | r10;
            b[i] = v | v << 1 | v >>> 1 | v << 2 | v >>> 2;
            r0 = r1;
            r1 = r2;
            r2 = r3;
            r3 = r4;
            r4 = r5;
            r5 = r6;
            r6 = r7;
            r7 = r8;
            r8 = r9;
            r9 = r10;
        }
    }

    private static void spread6(long[] a, long[] b, int height) {
        long r0 = a[0];
        long r1 = a[1];
        long r2 = a[2];
        long r3 = a[3];
        long r4 = a[4];
        long r5 = a[5];
        long r6 = a[6];
        long r7 = a[7];
        long r8 = a[8];
        long r9 = a[9];
        long r10 = a[10];
        long r11 = a[11];
        for (int i = 0; i < height; i++) {
            long r12 = a[i + 12];
            long v = r4 | r5 | r6 | r7 | r8;
            v |= v << 1 | v >>> 1 | r2 | r3 | r9 | r10;
            v |= v << 1 | v >>> 1 | r1 | r11;
            v |= v << 1 | v >>> 1 | v << 2 | v >>> 2 | r0 | r12;
            b[i] = v | v << 1 | v >>> 1 | v << 2 | v >>> 2;
            r0 = r1;
            r1 = r2;
            r2 = r3;
            r3 = r4;
            r4 = r5;
            r5 = r6;
            r6 = r7;
            r7 = r8;
            r8 = r9;
            r9 = r10;
            r10 = r11;
            r11 = r12;
        }
    }

    private static void spreadAny(long[] a, long[] b, int height, int radius, int[][] disk) {
        System.arraycopy(a, radius, b, 0, height);
        int near = 1;
        for (int k = disk.length - 1; k >= 0; k--) {
            for (; near <= disk[k][1]; near++) {
                gather(a, b, height, radius - near, radius + near);
            }
            int more = disk[k][0] - (k > 0 ? disk[k - 1][0] : 0);
            for (int side = 0; side < more; ) {
                int step = Math.min(more - side, side + 1);
                swell(b, height, step);
                side += step;
            }
        }
    }

    private static void gather(long[] a, long[] b, int height, int up, int down) {
        for (int i = 0; i < height; i++) {
            b[i] |= a[i + up] | a[i + down];
        }
    }

    private static void swell(long[] b, int height, int step) {
        for (int i = 0; i < height; i++) {
            long v = b[i];
            b[i] = v | v << step | v >>> step;
        }
    }

    private PlanCells single(int low, int west, int height, long[] mask) {
        long[] a = next;
        int from = low * words + west;
        int first = 0;
        int last = height - 1;
        if (mask == null) {
            while (first < height && a[first] == 0L) {
                first++;
            }
            if (first == height) {
                return null;
            }
            while (a[last] == 0L) {
                last--;
            }
            PlanCells out = room.cells(low + first, low + last, west, west);
            System.arraycopy(a, first, out.bits, 0, out.size());
            return out;
        }
        while (first < height && (a[first] & mask[from + first * words]) == 0L) {
            first++;
        }
        if (first == height) {
            return null;
        }
        while ((a[last] & mask[from + last * words]) == 0L) {
            last--;
        }
        PlanCells out = room.cells(low + first, low + last, west, west);
        long[] bits = out.bits;
        for (int i = 0, m = from + first * words, size = out.size(); i < size; i++, m += words) {
            bits[i] = a[first + i] & mask[m];
        }
        return out;
    }

    private PlanCells pair(int low, int west, int shift, int height, long[] mask) {
        long[] a = next;
        int back = 64 - shift;
        int from = low * words + west;
        int first = 0;
        while (first < height && (a[first] << shift & open(mask, from + first * words)) == 0L
                && (a[first] >>> back & open(mask, from + first * words + 1)) == 0L) {
            first++;
        }
        if (first == height) {
            return null;
        }
        int last = height - 1;
        while ((a[last] << shift & open(mask, from + last * words)) == 0L
                && (a[last] >>> back & open(mask, from + last * words + 1)) == 0L) {
            last--;
        }
        int left = first;
        while (left <= last && (a[left] << shift & open(mask, from + left * words)) == 0L) {
            left++;
        }
        int right = first;
        while (right <= last && (a[right] >>> back & open(mask, from + right * words + 1)) == 0L) {
            right++;
        }
        PlanCells out = room.cells(low + first, low + last, left > last ? west + 1 : west, right > last ? west : west + 1);
        long[] bits = out.bits;
        int size = last - first + 1;
        int m = from + first * words;
        if (left > last) {
            for (int i = 0; i < size; i++, m += words) {
                bits[i] = a[first + i] >>> back & open(mask, m + 1);
            }
        } else if (right > last) {
            for (int i = 0; i < size; i++, m += words) {
                bits[i] = a[first + i] << shift & open(mask, m);
            }
        } else if (mask == null) {
            for (int i = 0; i < size; i++) {
                long v = a[first + i];
                bits[2 * i] = v << shift;
                bits[2 * i + 1] = v >>> back;
            }
        } else {
            for (int i = 0; i < size; i++, m += words) {
                long v = a[first + i];
                bits[2 * i] = v << shift & mask[m];
                bits[2 * i + 1] = v >>> back & mask[m + 1];
            }
        }
        return out;
    }

    private static long open(long[] mask, int at) {
        return mask == null ? -1L : mask[at];
    }

    private void place(long[] b, int at, int shift, int height) {
        long[] a = next;
        if (shift >= 0) {
            for (int z = 0; z < height; z++) {
                b[at + z] |= a[z] << shift;
            }
        } else {
            int down = -shift;
            for (int z = 0; z < height; z++) {
                b[at + z] |= a[z] >>> down;
            }
        }
    }

    private PlanCells columns(int low, int west, int height, int count, long[] mask) {
        long[] a = tall;
        int from = low * words + west;
        int first = 0;
        while (first < height && blank(a, first, height, count, mask, from + first * words)) {
            first++;
        }
        if (first == height) {
            return null;
        }
        int last = height - 1;
        while (blank(a, last, height, count, mask, from + last * words)) {
            last--;
        }
        int left = 0;
        while (empty(a, left * height, first, last, mask, from + left)) {
            left++;
        }
        int right = count - 1;
        while (empty(a, right * height, first, last, mask, from + right)) {
            right--;
        }
        PlanCells out = room.cells(low + first, low + last, west + left, west + right);
        long[] bits = out.bits;
        int width = right - left + 1;
        int at = left * height + first;
        int start = from + first * words + left;
        if (width == 2) {
            two(bits, a, at, height, mask, start, last - first + 1);
        } else if (width == 3) {
            three(bits, a, at, height, mask, start, last - first + 1);
        } else {
            for (int w = 0; w < width; w++) {
                for (int k = w, i = at + w * height, m = start + w, size = out.size(); k < size; k += width, i++, m += words) {
                    bits[k] = a[i] & open(mask, m);
                }
            }
        }
        return out;
    }

    private void two(long[] bits, long[] a, int at, int height, long[] mask, int from, int size) {
        int b = at + height;
        if (mask == null) {
            for (int i = 0; i < size; i++) {
                bits[2 * i] = a[at + i];
                bits[2 * i + 1] = a[b + i];
            }
        } else {
            for (int i = 0, m = from; i < size; i++, m += words) {
                bits[2 * i] = a[at + i] & mask[m];
                bits[2 * i + 1] = a[b + i] & mask[m + 1];
            }
        }
    }

    private void three(long[] bits, long[] a, int at, int height, long[] mask, int from, int size) {
        int b = at + height;
        int c = b + height;
        if (mask == null) {
            for (int i = 0; i < size; i++) {
                bits[3 * i] = a[at + i];
                bits[3 * i + 1] = a[b + i];
                bits[3 * i + 2] = a[c + i];
            }
        } else {
            for (int i = 0, m = from; i < size; i++, m += words) {
                bits[3 * i] = a[at + i] & mask[m];
                bits[3 * i + 1] = a[b + i] & mask[m + 1];
                bits[3 * i + 2] = a[c + i] & mask[m + 2];
            }
        }
    }

    private static boolean blank(long[] a, int row, int height, int count, long[] mask, int from) {
        for (int w = 0; w < count; w++) {
            if ((a[w * height + row] & open(mask, from + w)) != 0L) {
                return false;
            }
        }
        return true;
    }

    private boolean empty(long[] a, int at, int first, int last, long[] mask, int from) {
        for (int z = first; z <= last; z++) {
            if ((a[at + z] & open(mask, from + z * words)) != 0L) {
                return false;
            }
        }
        return true;
    }

    private PlanCells broad(PlanCells cells, int radius, long[] mask, int low, int high, int west, int east) {
        int width = cells.width();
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
        PlanCells out = room.cells(low + firstRow, low + lastRow, west + firstWord, west + lastWord);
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

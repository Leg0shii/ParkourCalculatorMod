package de.legoshi.parkourcalc.core.routesearch;

final class PlanTicks {

    static final int WORDS = 3;
    static final int MOST = WORDS * 64;

    private PlanTicks() {
    }

    static long[] none() {
        return new long[WORDS];
    }

    static void set(long[] bits, int tick) {
        if (tick >= 0 && tick < MOST) {
            bits[tick >> 6] |= 1L << tick;
        }
    }

    static boolean has(long[] bits, int tick) {
        return tick >= 0 && tick < MOST && (bits[tick >> 6] >> tick & 1L) != 0L;
    }

    static long[] since(int tick) {
        long[] out = none();
        for (int i = 0; tick >= 0 && i < WORDS; i++) {
            int from = tick - 64 * i;
            out[i] = from >= 64 ? 0L : -1L << Math.max(0, from);
        }
        return out;
    }

    static void age(long[] bits, boolean fresh) {
        for (int i = WORDS - 1; i > 0; i--) {
            bits[i] = bits[i] << 1 | bits[i - 1] >>> 63;
        }
        bits[0] = (bits[0] | (fresh ? 1L : 0L)) << 1;
    }

    static void keepUpTo(long[] bits, int last) {
        for (int i = 0; i < WORDS; i++) {
            bits[i] &= upTo(last - 64 * i);
        }
    }

    static boolean meet(long[] a, long[] b) {
        return (a[0] & b[0]) != 0L || (a[1] & b[1]) != 0L || (a[2] & b[2]) != 0L;
    }

    static int last(long[] a, long[] b) {
        for (int i = WORDS - 1; i >= 0; i--) {
            long both = a[i] & b[i];
            if (both != 0L) {
                return 64 * i + 63 - Long.numberOfLeadingZeros(both);
            }
        }
        return -1;
    }

    static int first(long[] bits) {
        for (int i = 0; i < WORDS; i++) {
            if (bits[i] != 0L) {
                return 64 * i + Long.numberOfTrailingZeros(bits[i]);
            }
        }
        return -1;
    }

    static int join(long[] to, long[] from) {
        int fresh = 0;
        for (int i = 0; i < WORDS; i++) {
            fresh += Long.bitCount(from[i] & ~to[i]);
            to[i] |= from[i];
        }
        return fresh;
    }

    static long upTo(int tick) {
        return tick < 0 ? 0L : tick >= 63 ? -1L : (2L << tick) - 1L;
    }

    static void addLater(long[] to, int at, long bits, int ticks) {
        int word = ticks >> 6;
        int shift = ticks & 63;
        if (word < WORDS) {
            to[at + word] |= bits << shift;
        }
        if (shift > 0 && word + 1 < WORDS) {
            to[at + word + 1] |= bits >>> 64 - shift;
        }
    }

    static void addLater(long[] to, long[] bits, int ticks) {
        int words = ticks >> 6;
        int shift = ticks & 63;
        for (int i = WORDS - 1; i >= words; i--) {
            long v = bits[i - words] << shift;
            if (shift > 0 && i > words) {
                v |= bits[i - words - 1] >>> 64 - shift;
            }
            to[i] |= v;
        }
    }
}

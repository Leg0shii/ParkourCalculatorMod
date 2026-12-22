package de.legoshi.parkourcalc.core.routesearch;

final class PlanTicks {

    static final int WORDS = 3;
    static final int MOST = WORDS * 64;

    private PlanTicks() {
    }

    static long[] none() {
        return new long[WORDS];
    }

    static long[] of(int tick) {
        long[] out = none();
        set(out, tick);
        return out;
    }

    static void set(long[] bits, int tick) {
        if (tick >= 0 && tick < MOST) {
            bits[tick >> 6] |= 1L << tick;
        }
    }

    static boolean has(long[] bits, int tick) {
        return tick >= 0 && tick < MOST && (bits[tick >> 6] >> tick & 1L) != 0L;
    }

    static int next(long[] bits, int from) {
        for (int t = from; t < MOST; t++) {
            long word = bits[t >> 6] >>> t;
            if (word != 0L) {
                return t + Long.numberOfTrailingZeros(word);
            }
            t |= 63;
        }
        return -1;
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

    static long[] news(long[] bits, long[] known) {
        long[] out = null;
        for (int i = 0; i < WORDS; i++) {
            long fresh = bits[i] & ~known[i];
            if (fresh != 0L) {
                out = out == null ? none() : out;
                out[i] = fresh;
                known[i] |= fresh;
            }
        }
        return out;
    }
}

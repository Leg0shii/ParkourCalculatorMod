package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.LinkedHashMap;

public final class FacingLattice {

    private static final double DEG_PER_BUCKET = 180.0 / (Math.PI * (double) McSineTable.INDEX_FROM_RAD);

    private FacingLattice() {
    }

    static float radOf(float gfDeg, boolean modern, boolean boostCast) {
        if (!modern && !boostCast) {
            return gfDeg * (float) Math.PI / 180.0F;
        }
        return gfDeg * (float) (Math.PI / 180.0);
    }

    static int rawSinIndex(float gfDeg, boolean modern, boolean boostCast) {
        return (int) (radOf(gfDeg, modern, boostCast) * McSineTable.INDEX_FROM_RAD);
    }

    public static int sinIndex(float gfDeg, boolean modern, boolean boostCast) {
        return rawSinIndex(gfDeg, modern, boostCast) & McSineTable.MASK;
    }

    public static int cosIndex(float gfDeg, boolean modern, boolean boostCast) {
        float rad = radOf(gfDeg, modern, boostCast);
        return (int) (rad * McSineTable.INDEX_FROM_RAD + McSineTable.COS_INDEX_OFFSET) & McSineTable.MASK;
    }

    public static long jointCellId(float gfDeg, boolean modern, boolean jumpBoostTick) {
        long msin = sinIndex(gfDeg, modern, false);
        long mcos = cosIndex(gfDeg, modern, false);
        long id = (msin << 48) | (mcos << 32);
        if (jumpBoostTick && !modern) {
            long bsin = sinIndex(gfDeg, modern, true);
            long bcos = cosIndex(gfDeg, modern, true);
            id |= (bsin << 16) | bcos;
        }
        return id;
    }

    public static int sinIndex262(float gfDeg) {
        float rad = radOf(gfDeg, true, false);
        return (int) ((long) ((double) rad * McSineTable.INDEX_FROM_RAD_262) & 65535L);
    }

    public static int cosIndex262(float gfDeg) {
        float rad = radOf(gfDeg, true, false);
        return (int) ((long) ((double) rad * McSineTable.INDEX_FROM_RAD_262 + McSineTable.COS_INDEX_OFFSET_262) & 65535L);
    }

    public static long jointCellId(float gfDeg, boolean modern, boolean sine262, boolean jumpBoostTick) {
        if (!sine262) return jointCellId(gfDeg, modern, jumpBoostTick);
        long msin = sinIndex262(gfDeg);
        long mcos = cosIndex262(gfDeg);
        return (msin << 48) | (mcos << 32);
    }

    public static float[] jointCellInterval(float gfDeg, boolean modern, boolean sine262, boolean jumpBoostTick) {
        long id = jointCellId(gfDeg, modern, sine262, jumpBoostTick);
        float below = (float) ((double) gfDeg - 1.5 * DEG_PER_BUCKET);
        float above = (float) ((double) gfDeg + 1.5 * DEG_PER_BUCKET);
        float lo = gfDeg;
        if (jointCellId(below, modern, sine262, jumpBoostTick) != id) {
            float a = below;
            float b = gfDeg;
            while (Math.nextUp(a) < b) {
                float m = midFloat(a, b);
                if (jointCellId(m, modern, sine262, jumpBoostTick) == id) b = m;
                else a = m;
            }
            lo = b;
        } else {
            lo = below;
        }
        float hi = gfDeg;
        if (jointCellId(above, modern, sine262, jumpBoostTick) != id) {
            float a = gfDeg;
            float b = above;
            while (Math.nextUp(a) < b) {
                float m = midFloat(a, b);
                if (jointCellId(m, modern, sine262, jumpBoostTick) == id) a = m;
                else b = m;
            }
            hi = a;
        } else {
            hi = above;
        }
        return new float[] {lo, hi};
    }

    public static double maxJointCellWidthDeg() {
        return DEG_PER_BUCKET;
    }

    static int movementSinOf(long id) {
        return (int) ((id >>> 48) & 0xffffL);
    }

    private static int signed16(int diff) {
        return ((diff & 0xffff) << 16) >> 16;
    }

    public static float[] cellRepresentatives(float gfDeg, int sinDeltaLo, int sinDeltaHi,
                                              boolean modern, boolean jumpBoostTick) {
        int curSin = sinIndex(gfDeg, modern, false);
        double loD = (double) gfDeg + ((double) sinDeltaLo - 0.5) * DEG_PER_BUCKET;
        double hiD = (double) gfDeg + ((double) sinDeltaHi + 0.5) * DEG_PER_BUCKET;
        float fLo = (float) loD;
        float fHi = (float) hiD;
        if (fLo > fHi) {
            float t = fLo;
            fLo = fHi;
            fHi = t;
        }
        int est = Math.max(16, (sinDeltaHi - sinDeltaLo + 2) * 2);
        CellSet cells = new CellSet(est);
        record(gfDeg, jointCellId(gfDeg, modern, jumpBoostTick), curSin, sinDeltaLo, sinDeltaHi, cells);
        long idLo = jointCellId(fLo, modern, jumpBoostTick);
        long idHi = jointCellId(fHi, modern, jumpBoostTick);
        record(fLo, idLo, curSin, sinDeltaLo, sinDeltaHi, cells);
        record(fHi, idHi, curSin, sinDeltaLo, sinDeltaHi, cells);
        collectCells(fLo, idLo, fHi, idHi, curSin, sinDeltaLo, sinDeltaHi, modern, jumpBoostTick, cells, 0);
        return cells.toArray();
    }

    private static void collectCells(float a, long idA, float b, long idB, int curSin, int lo, int hi, boolean modern,
                                     boolean jumpBoostTick, CellSet cells, int depth) {
        SolveClock.charge(SolveClock.LATTICE, 1L);
        if (idA == idB) {
            return;
        }
        if (Math.nextUp(a) >= b) {
            return;
        }
        if (depth >= 120) {
            return;
        }
        float m = midFloat(a, b);
        long idM = jointCellId(m, modern, jumpBoostTick);
        record(m, idM, curSin, lo, hi, cells);
        collectCells(a, idA, m, idM, curSin, lo, hi, modern, jumpBoostTick, cells, depth + 1);
        collectCells(m, idM, b, idB, curSin, lo, hi, modern, jumpBoostTick, cells, depth + 1);
    }

    private static void record(float f, long id, int curSin, int lo, int hi, CellSet cells) {
        int sinDelta = signed16(movementSinOf(id) - curSin);
        if (sinDelta < lo || sinDelta > hi) {
            return;
        }
        cells.addIfAbsent(id, f);
    }

    private static float midFloat(float a, float b) {
        float m = (float) (((double) a + (double) b) * 0.5);
        if (m <= a || m >= b) {
            m = Math.nextUp(a);
        }
        return m;
    }

    private static final class CellSet {
        private long[] keys;
        private boolean[] used;
        private int mask;
        private int growAt;
        private float[] vals;
        private int size;

        CellSet(int expected) {
            int cap = 32;
            while (cap < expected * 2) cap <<= 1;
            keys = new long[cap];
            used = new boolean[cap];
            mask = cap - 1;
            growAt = cap >>> 1;
            vals = new float[Math.max(16, expected)];
        }

        void addIfAbsent(long id, float f) {
            if (size >= growAt) rehash();
            int slot = mixSlot(id, mask);
            while (used[slot]) {
                if (keys[slot] == id) return;
                slot = (slot + 1) & mask;
            }
            used[slot] = true;
            keys[slot] = id;
            if (size == vals.length) vals = java.util.Arrays.copyOf(vals, vals.length * 2);
            vals[size++] = f;
        }

        private void rehash() {
            int newCap = keys.length << 1;
            int newMask = newCap - 1;
            long[] nk = new long[newCap];
            boolean[] nu = new boolean[newCap];
            for (int i = 0; i < keys.length; i++) {
                if (!used[i]) continue;
                long k = keys[i];
                int slot = mixSlot(k, newMask);
                while (nu[slot]) slot = (slot + 1) & newMask;
                nu[slot] = true;
                nk[slot] = k;
            }
            keys = nk;
            used = nu;
            mask = newMask;
            growAt = newCap >>> 1;
        }

        private static int mixSlot(long id, int mask) {
            long h = id ^ (id >>> 32);
            h = (h ^ (h >>> 16)) * 0x9E3779B9L;
            return (int) (h ^ (h >>> 16)) & mask;
        }

        float[] toArray() {
            return size == vals.length ? vals : java.util.Arrays.copyOf(vals, size);
        }
    }
}

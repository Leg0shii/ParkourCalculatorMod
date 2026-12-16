package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.HashMap;
import java.util.Map;

public final class SineTableGeometry {

    public static final int SLOP_IDX = 3;
    public static final int FULL_WINDOW = 512;
    private static final int[] WINDOW_LADDER = {16, 24, 32, 64, 128, 256, FULL_WINDOW};
    public static final int SCAN_WIDTH_CAP = 40000;
    public static final double IDX_PER_DEG = Math.PI / 180.0 * 10430.378;

    private static final int SIZE = McSineTable.SIZE;
    private static final int MASK = McSineTable.MASK;
    private static final int COS_OFF = 16384;
    private static final double INDEX_STEP = 2.0 * Math.PI / SIZE;
    private static final int FIRST_INDEX_WITH_NEGATIVE_SLIP = SIZE - COS_OFF + 1;
    private static final double FAST_OFF_SIN = StrictMath.sin(1.8 * INDEX_STEP);

    private final boolean sine262;
    private final boolean foldedRad;
    private final float[] table;
    private final int n;
    private final TickPart[] fly;
    private final TickPart[] boost;

    private static final Map<String, double[]> NORM_CACHE = new HashMap<String, double[]>();

    private static final class TickPart {
        final boolean legacyFloat;
        final float sf;
        final float ff;
        final double sd;
        final double fd;
        final double rMax;
        final double rMin;
        final int window;

        TickPart(boolean legacyFloat, float sf, float ff, double sd, double fd, double rMax, double rMin,
                 int window) {
            this.legacyFloat = legacyFloat;
            this.sf = sf;
            this.ff = ff;
            this.sd = sd;
            this.fd = fd;
            this.rMax = rMax;
            this.rMin = rMin;
            this.window = window;
        }
    }

    public SineTableGeometry(ExactJumpModel exact, JumpPhysicsInputs sc) {
        this.sine262 = exact.sine262();
        this.foldedRad = exact.foldedInputRad();
        this.table = sine262 ? McSineTable.TABLE_262 : McSineTable.TABLE;
        this.n = sc.numTicks;
        this.fly = new TickPart[n];
        this.boost = new TickPart[n];
        for (int t = 0; t < n; t++) {
            buildTick(exact, sc, t);
        }
    }

    public static boolean supported(JumpPhysicsInputs sc) {
        for (int t = 0; t < sc.numTicks; t++) {
            if (sc.surfaceAt(t) != SurfaceKind.NORMAL) return false;
        }
        return true;
    }

    private void buildTick(ExactJumpModel exact, JumpPhysicsInputs sc, int t) {
        boolean modern = exact.modern();
        double slipOv = sc.slipAt(t);
        boolean contact = !Double.isNaN(slipOv);
        boolean isJump = sc.jumpAt(t) && contact;
        boolean sprint = sc.sprintAt(t);
        boolean airSprint = modern || sc.variant.liveAirSprintFactor ? sprint : sc.factorSprintAt(t);
        float slipF = contact ? (float) slipOv : Constants.SLIP_F;
        float accelSpeed;
        if (contact) {
            float f4 = slipF * 0.91F;
            float ground = modern ? 0.21600002F / (slipF * slipF * slipF) : 0.16277136F / (f4 * f4 * f4);
            accelSpeed = Constants.attrValueF(sc.factorAmpAt(t), sc.factorSlownessAt(t), sprint) * ground;
        } else {
            accelSpeed = airSprint ? Constants.AIR_SPEED_F : Constants.AIR_SPEED_NO_SPRINT_F;
        }
        float forward = sc.forwardAt(t);
        float strafe;
        if (sc.strafeAt(t) && !isJump) {
            if (!exact.variant().strafeBoost) {
                float raw = ExactJumpModel.rawDiagonalInput();
                forward = Math.signum(forward) * raw;
                strafe = sc.strafeSignAt(t) * raw;
            } else if (sine262) {
                float sq = ExactJumpModel.squareDiagonalInput();
                forward = Math.signum(forward) * sq;
                strafe = sc.strafeSignAt(t) * sq;
            } else {
                strafe = sc.strafeSignAt(t) * 1.0F * 0.98F;
            }
        } else {
            strafe = sc.strafeInputAt(t);
            if (!exact.variant().strafeBoost && ExactJumpModel.isTypedDiagonal(forward, strafe)) {
                float raw = ExactJumpModel.rawDiagonalInput();
                forward = Math.signum(forward) * raw;
                strafe = Math.signum(strafe) * raw;
            }
        }
        if (modern) {
            double sw = (double) strafe;
            double fw = (double) forward;
            double lenSq = sw * sw + fw * fw;
            if (lenSq >= 1.0E-7) {
                if (lenSq > 1.0) {
                    double len = Math.sqrt(lenSq);
                    sw /= len;
                    fw /= len;
                }
                sw *= (double) accelSpeed;
                fw *= (double) accelSpeed;
                fly[t] = part(false, 0F, 0F, sw, fw);
            }
        } else {
            float fm = strafe * strafe + forward * forward;
            if (fm >= 1.0E-4F) {
                fm = (float) Math.sqrt((double) fm);
                if (fm < 1.0F) fm = 1.0F;
                fm = accelSpeed / fm;
                strafe *= fm;
                forward *= fm;
                if (exact.variant().newTouch && BpkNewTouch.applies(strafe, forward)) {
                    float s = strafe;
                    strafe = BpkNewTouch.strafeAfter(s, forward);
                    forward = BpkNewTouch.forwardAfter(s, forward);
                }
                fly[t] = part(true, strafe, forward, 0.0, 0.0);
            }
        }
        if (isJump && sprint) {
            if (modern) {
                boost[t] = part(false, 0F, 0F, 0.0, 0.2);
            } else {
                boost[t] = part(true, 0F, 0.2F, 0.0, 0.0);
            }
        }
    }

    private TickPart part(boolean legacyFloat, float sf, float ff, double sd, double fd) {
        String key = (sine262 ? "b" : "a") + (legacyFloat ? "f" : "d") + ':'
                + Float.floatToIntBits(sf) + ':' + Float.floatToIntBits(ff) + ':'
                + Double.doubleToLongBits(sd) + ':' + Double.doubleToLongBits(fd);
        double[] mm;
        synchronized (NORM_CACHE) {
            mm = NORM_CACHE.get(key);
        }
        if (mm == null) {
            double rMax = 0.0;
            double rMin = Double.POSITIVE_INFINITY;
            double offNominal = 0.0;
            double base = StrictMath.atan2(legacyFloat ? (double) ff : fd, legacyFloat ? (double) sf : sd);
            double baseCos = StrictMath.cos(base);
            double baseSin = StrictMath.sin(base);
            double[] strongest = new double[SIZE];
            float[] tab = this.table;
            for (int i = 0; i < SIZE; i++) {
                double bestR = 0.0;
                float sinF = tab[i];
                double sinD = (double) sinF;
                double cos0D = (double) tab[(i + COS_OFF) & MASK];
                double nomCos = baseCos * cos0D - baseSin * sinD;
                double nomSin = baseSin * cos0D + baseCos * sinD;
                int dStart = (i == 0 || i >= FIRST_INDEX_WITH_NEGATIVE_SLIP) ? -1 : 0;
                for (int d = dStart; d <= 1; d++) {
                    float cosF = tab[(i + COS_OFF + d) & MASK];
                    double u0;
                    double u1;
                    if (legacyFloat) {
                        u0 = (double) (sf * cosF - ff * sinF);
                        u1 = (double) (ff * cosF + sf * sinF);
                    } else {
                        double cosD = (double) cosF;
                        u0 = sd * cosD - fd * sinD;
                        u1 = fd * cosD + sd * sinD;
                    }
                    double r = StrictMath.hypot(u0, u1);
                    if (r > bestR) bestR = r;
                    if (r > rMax) rMax = r;
                    if (r < rMin) rMin = r;
                    if (r > 0.0) {
                        double dot = u0 * nomCos + u1 * nomSin;
                        double cross = u1 * nomCos - u0 * nomSin;
                        if (!(dot > 0.0 && Math.abs(cross) < r * FAST_OFF_SIN)) {
                            double off = StrictMath.atan2(u1, u0) - base - i * INDEX_STEP;
                            off -= 2.0 * Math.PI * Math.rint(off / (2.0 * Math.PI));
                            if (Math.abs(off) > offNominal) offNominal = Math.abs(off);
                        }
                    }
                }
                strongest[i] = bestR;
            }
            if (rMax > 0.0) {
                double near = rMin * StrictMath.cos((SLOP_IDX + 2) * INDEX_STEP);
                double far = rMax * StrictMath.cos((FULL_WINDOW - SLOP_IDX) * INDEX_STEP);
                if (near <= far) throw new IllegalStateException("support window domination violated");
            }
            mm = new double[]{rMax, rMin, certifiedWindow(strongest, rMax, rMin, offNominal)};
            synchronized (NORM_CACHE) {
                NORM_CACHE.put(key, mm);
            }
        }
        return new TickPart(legacyFloat, sf, ff, sd, fd, mm[0], mm[1], (int) mm[2]);
    }

    public static boolean slipExists(int index, int d) {
        if (d == 0 || d == 1) return true;
        if (d != -1) return false;
        int i = index & MASK;
        return i == 0 || i >= FIRST_INDEX_WITH_NEGATIVE_SLIP;
    }

    private static int firstSlip(int index) {
        return slipExists(index, -1) ? -1 : 0;
    }

    private static int certifiedWindow(double[] strongest, double rMax, double rMin, double offNominal) {
        if (!(rMax > 0.0)) return WINDOW_LADDER[0];
        if (offNominal > SLOP_IDX * INDEX_STEP) return 0;
        if (rMax >= rMin * dominationLimit(FULL_WINDOW + 1)) return 0;
        int window = FULL_WINDOW;
        double[] top = null;
        int[] queue = null;
        double globalRatio = rMin > 0.0 ? rMax / rMin : Double.POSITIVE_INFINITY;
        for (int j = WINDOW_LADDER.length - 2; j >= 0; j--) {
            int inner = WINDOW_LADDER[j];
            double lim = dominationLimit(inner + 1);
            if (globalRatio >= lim * (1.0 - 1.0e-12)) {
                int outer = WINDOW_LADDER[j + 1];
                if (top == null) {
                    top = new double[SIZE];
                    queue = new int[SIZE + FULL_WINDOW];
                }
                if (lagRatio(strongest, inner, outer, top, queue) >= lim) break;
            }
            window = inner;
        }
        return window;
    }

    private static double dominationLimit(int lag) {
        double ahead = StrictMath.cos((SLOP_IDX + 2) * INDEX_STEP)
                / StrictMath.cos((lag - 1 - SLOP_IDX) * INDEX_STEP);
        double behind = 1.0 / StrictMath.cos((lag - 2 * SLOP_IDX - 2) * INDEX_STEP);
        return Math.min(ahead, behind);
    }

    private static double lagRatio(double[] strongest, int inner, int outer, double[] top, int[] queue) {
        windowMax(strongest, outer - inner, top, queue);
        double worst = 0.0;
        for (int i = 0; i < SIZE; i++) {
            double far = Math.max(top[(i + inner + 1) & MASK], top[(i - outer) & MASK]);
            double ratio = far / strongest[i];
            if (Double.isNaN(ratio)) return Double.POSITIVE_INFINITY;
            if (ratio > worst) worst = ratio;
        }
        return worst;
    }

    private static void windowMax(double[] r, int length, double[] out, int[] queue) {
        int head = 0;
        int tail = 0;
        int limit = SIZE + length - 1;
        for (int j = 0; j < limit; j++) {
            double v = r[j & MASK];
            while (tail > head && r[queue[tail - 1] & MASK] <= v) tail--;
            queue[tail++] = j;
            int start = j - length + 1;
            if (start < 0) continue;
            while (queue[head] < start) head++;
            out[start] = r[queue[head] & MASK];
        }
    }

    private void evalRaw(boolean legacyFloat, float sf, float ff, double sd, double fd, int i, int d, double[] out) {
        float sinD = table[i & MASK];
        float cosD = table[(i + COS_OFF + d) & MASK];
        if (legacyFloat) {
            out[0] = (double) (sf * cosD - ff * sinD);
            out[1] = (double) (ff * cosD + sf * sinD);
        } else {
            out[0] = sd * (double) cosD - fd * (double) sinD;
            out[1] = fd * (double) cosD + sd * (double) sinD;
        }
    }

    public double radiusUpper(int t) {
        double r = 0.0;
        if (fly[t] != null) r += fly[t].rMax;
        if (boost[t] != null) r += boost[t].rMax;
        return r;
    }

    public double radiusLower(int t) {
        double r = 0.0;
        if (fly[t] != null) r += fly[t].rMin;
        if (boost[t] != null) r += boost[t].rMin;
        return r;
    }

    public boolean hasInput(int t) {
        return fly[t] != null || boost[t] != null;
    }

    public static int idxOf(double gfDeg) {
        return (int) Math.floor(gfDeg * IDX_PER_DEG);
    }

    public static double degOfIndexCenter(int idx) {
        return (idx + 0.5) / IDX_PER_DEG;
    }

    public double support(int t, double gx, double gz, double loDeg, double hiDeg) {
        double s = 0.0;
        if (fly[t] != null) s += partSupport(fly[t], gx, gz, loDeg, hiDeg);
        if (boost[t] != null) s += partSupport(boost[t], gx, gz, loDeg, hiDeg);
        return s;
    }

    private double partSupport(TickPart p, double gx, double gz, double loDeg, double hiDeg) {
        boolean full = Double.isNaN(loDeg);
        int i0 = 0;
        int i1 = 0;
        if (!full) {
            i0 = idxOf(loDeg) - SLOP_IDX;
            i1 = idxOf(hiDeg) + SLOP_IDX;
            full = i1 - i0 >= SIZE || i1 - i0 > SCAN_WIDTH_CAP;
        }
        boolean certified = p.window > 0;
        int window = certified ? p.window : FULL_WINDOW;
        if (!full && (!certified || i1 - i0 <= 2 * window)) return scanSupport(p, gx, gz, i0, i1, true);
        int center = peakIndex(p, gx, gz);
        if (full) return scanSupport(p, gx, gz, center - window, center + window, true);
        double best = Math.max(scanSupport(p, gx, gz, i0, i0 + window, true),
                scanSupport(p, gx, gz, i1 - window, i1, true));
        int inside = i0 + Math.floorMod(center - i0, SIZE);
        if (inside <= i1) {
            best = Math.max(best, scanSupport(p, gx, gz, Math.max(i0, inside - window),
                    Math.min(i1, inside + window), true));
        }
        return best;
    }

    private static int peakIndex(TickPart p, double gx, double gz) {
        double sD = strafeD(p);
        double fD = forwardD(p);
        double a = gx * sD + gz * fD;
        double b = gz * sD - gx * fD;
        double theta = StrictMath.atan2(b, a);
        return (int) Math.floor(theta / (2.0 * Math.PI) * SIZE);
    }

    private double scanSupport(TickPart p, double gx, double gz, int i0, int i1, boolean charge) {
        if (charge) SolveClock.charge(SolveClock.SUPPORT, i1 - i0 + 1);
        double best = Double.NEGATIVE_INFINITY;
        float[] tab = this.table;
        int span = i1 - i0;
        boolean hasNeg;
        if (span >= SIZE) {
            hasNeg = true;
        } else {
            int m0 = i0 & MASK;
            int m1 = i1 & MASK;
            hasNeg = m0 == 0 || m0 >= FIRST_INDEX_WITH_NEGATIVE_SLIP
                    || m1 == 0 || m1 >= FIRST_INDEX_WITH_NEGATIVE_SLIP
                    || m1 < m0;
        }
        if (p.legacyFloat) {
            float sf = p.sf;
            float ff = p.ff;
            if (!hasNeg) {
                if (sf == 0.0F) {
                    float prevCos = tab[(i0 + COS_OFF) & MASK];
                    double prevGz = gz * (double) (ff * prevCos);
                    for (int i = i0; i <= i1; i++) {
                        int idx = i & MASK;
                        double gxSin = gx * (double) (0.0F - ff * tab[idx]);
                        double d0 = gxSin + prevGz;
                        if (d0 > best) best = d0;
                        float nextCos = tab[(idx + COS_OFF + 1) & MASK];
                        double nextGz = gz * (double) (ff * nextCos);
                        double d1 = gxSin + nextGz;
                        if (d1 > best) best = d1;
                        prevGz = nextGz;
                    }
                    return best;
                }
                float prevCos = tab[(i0 + COS_OFF) & MASK];
                float prevSfCos = sf * prevCos;
                float prevFfCos = ff * prevCos;
                for (int i = i0; i <= i1; i++) {
                    int idx = i & MASK;
                    float sinD = tab[idx];
                    float ffSin = ff * sinD;
                    float sfSin = sf * sinD;
                    double d0 = gx * (double) (prevSfCos - ffSin) + gz * (double) (prevFfCos + sfSin);
                    if (d0 > best) best = d0;
                    float nextCos = tab[(idx + COS_OFF + 1) & MASK];
                    float nextSfCos = sf * nextCos;
                    float nextFfCos = ff * nextCos;
                    double d1 = gx * (double) (nextSfCos - ffSin) + gz * (double) (nextFfCos + sfSin);
                    if (d1 > best) best = d1;
                    prevSfCos = nextSfCos;
                    prevFfCos = nextFfCos;
                }
                return best;
            }
            for (int i = i0; i <= i1; i++) {
                int idx = i & MASK;
                float sinD = tab[idx];
                float ffSin = ff * sinD;
                float sfSin = sf * sinD;
                float cos0 = tab[(idx + COS_OFF) & MASK];
                double d0 = gx * (double) (sf * cos0 - ffSin) + gz * (double) (ff * cos0 + sfSin);
                if (d0 > best) best = d0;
                float cos1 = tab[(idx + COS_OFF + 1) & MASK];
                double d1 = gx * (double) (sf * cos1 - ffSin) + gz * (double) (ff * cos1 + sfSin);
                if (d1 > best) best = d1;
                if (idx == 0 || idx >= FIRST_INDEX_WITH_NEGATIVE_SLIP) {
                    float cosM = tab[(idx + COS_OFF - 1) & MASK];
                    double dM = gx * (double) (sf * cosM - ffSin) + gz * (double) (ff * cosM + sfSin);
                    if (dM > best) best = dM;
                }
            }
        } else {
            double sd = p.sd;
            double fd = p.fd;
            if (!hasNeg) {
                if (sd == 0.0) {
                    double prevCos = (double) tab[(i0 + COS_OFF) & MASK];
                    double prevGz = gz * (fd * prevCos);
                    for (int i = i0; i <= i1; i++) {
                        int idx = i & MASK;
                        double gxSin = gx * (0.0 - fd * (double) tab[idx]);
                        double d0 = gxSin + prevGz;
                        if (d0 > best) best = d0;
                        double nextCos = (double) tab[(idx + COS_OFF + 1) & MASK];
                        double nextGz = gz * (fd * nextCos);
                        double d1 = gxSin + nextGz;
                        if (d1 > best) best = d1;
                        prevGz = nextGz;
                    }
                    return best;
                }
                double prevCos = (double) tab[(i0 + COS_OFF) & MASK];
                double prevSdCos = sd * prevCos;
                double prevFdCos = fd * prevCos;
                for (int i = i0; i <= i1; i++) {
                    int idx = i & MASK;
                    double sinD = (double) tab[idx];
                    double fdSin = fd * sinD;
                    double sdSin = sd * sinD;
                    double d0 = gx * (prevSdCos - fdSin) + gz * (prevFdCos + sdSin);
                    if (d0 > best) best = d0;
                    double nextCos = (double) tab[(idx + COS_OFF + 1) & MASK];
                    double nextSdCos = sd * nextCos;
                    double nextFdCos = fd * nextCos;
                    double d1 = gx * (nextSdCos - fdSin) + gz * (nextFdCos + sdSin);
                    if (d1 > best) best = d1;
                    prevSdCos = nextSdCos;
                    prevFdCos = nextFdCos;
                }
                return best;
            }
            for (int i = i0; i <= i1; i++) {
                int idx = i & MASK;
                double sinD = (double) tab[idx];
                double fdSin = fd * sinD;
                double sdSin = sd * sinD;
                double cos0 = (double) tab[(idx + COS_OFF) & MASK];
                double d0 = gx * (sd * cos0 - fdSin) + gz * (fd * cos0 + sdSin);
                if (d0 > best) best = d0;
                double cos1 = (double) tab[(idx + COS_OFF + 1) & MASK];
                double d1 = gx * (sd * cos1 - fdSin) + gz * (fd * cos1 + sdSin);
                if (d1 > best) best = d1;
                if (idx == 0 || idx >= FIRST_INDEX_WITH_NEGATIVE_SLIP) {
                    double cosM = (double) tab[(idx + COS_OFF - 1) & MASK];
                    double dM = gx * (sd * cosM - fdSin) + gz * (fd * cosM + sdSin);
                    if (dM > best) best = dM;
                }
            }
        }
        return best;
    }

    private static double strafeD(TickPart p) {
        return p.legacyFloat ? (double) p.sf : p.sd;
    }

    private static double forwardD(TickPart p) {
        return p.legacyFloat ? (double) p.ff : p.fd;
    }

    public static final class RangeInfo {
        public final double uxLo;
        public final double uxHi;
        public final double uzLo;
        public final double uzHi;
        public final double chordAx;
        public final double chordAz;
        public final double chordRhs;
        public final boolean hasChord;

        RangeInfo(double uxLo, double uxHi, double uzLo, double uzHi,
                  double chordAx, double chordAz, double chordRhs, boolean hasChord) {
            this.uxLo = uxLo;
            this.uxHi = uxHi;
            this.uzLo = uzLo;
            this.uzHi = uzHi;
            this.chordAx = chordAx;
            this.chordAz = chordAz;
            this.chordRhs = chordRhs;
            this.hasChord = hasChord;
        }
    }

    public RangeInfo rangeInfo(int t, double loDeg, double hiDeg) {
        if (Double.isNaN(loDeg) || !hasInput(t)) {
            double r = radiusUpper(t);
            return new RangeInfo(-r, r, -r, r, 0.0, 0.0, 0.0, false);
        }
        int i0 = idxOf(loDeg) - SLOP_IDX;
        int i1 = idxOf(hiDeg) + SLOP_IDX;
        if (i1 - i0 >= SIZE || i1 - i0 > SCAN_WIDTH_CAP) {
            double r = radiusUpper(t);
            return new RangeInfo(-r, r, -r, r, 0.0, 0.0, 0.0, false);
        }
        SolveClock.charge(SolveClock.SUPPORT, i1 - i0 + 2);
        int midIdx = idxOf(0.5 * (loDeg + hiDeg));
        double mux = 0.0;
        double muz = 0.0;
        double[] u = new double[2];
        if (fly[t] != null) {
            evalRaw(fly[t].legacyFloat, fly[t].sf, fly[t].ff, fly[t].sd, fly[t].fd, midIdx, 0, u);
            mux += u[0];
            muz += u[1];
        }
        if (boost[t] != null) {
            evalRaw(boost[t].legacyFloat, boost[t].sf, boost[t].ff, boost[t].sd, boost[t].fd, midIdx, 0, u);
            mux += u[0];
            muz += u[1];
        }
        double mNorm = StrictMath.hypot(mux, muz);
        boolean chordable = mNorm > 1.0e-12;
        double cax = chordable ? mux / mNorm : 0.0;
        double caz = chordable ? muz / mNorm : 0.0;
        double uxLo = 0.0;
        double uxHi = 0.0;
        double uzLo = 0.0;
        double uzHi = 0.0;
        double minProj = 0.0;
        boolean any = false;
        float[] tab = this.table;
        int span = i1 - i0;
        double[] mm = new double[5];
        for (int part = 0; part < 2; part++) {
            TickPart p = part == 0 ? fly[t] : boost[t];
            if (p == null) continue;
            if (p.window > 0 && span > 4 * p.window) {
                int win = p.window;
                mm[0] = Double.POSITIVE_INFINITY;
                mm[1] = Double.NEGATIVE_INFINITY;
                mm[2] = Double.POSITIVE_INFINITY;
                mm[3] = Double.NEGATIVE_INFINITY;
                mm[4] = Double.POSITIVE_INFINITY;
                scanRangeBlock(p, i0, i0 + win, chordable, cax, caz, mm);
                scanRangeBlock(p, i1 - win, i1, chordable, cax, caz, mm);
                int midLo = i0 + win + 1;
                int midHi = i1 - win - 1;
                if (midLo <= midHi) {
                    int inXp = i0 + Math.floorMod(peakIndex(p, 1.0, 0.0) - i0, SIZE);
                    if (inXp <= i1) {
                        int s0 = Math.max(midLo, inXp - win);
                        int s1 = Math.min(midHi, inXp + win);
                        if (s0 <= s1) {
                            double v = scanSupport(p, 1.0, 0.0, s0, s1, false);
                            if (v > mm[1]) mm[1] = v;
                        }
                    }
                    int inXn = i0 + Math.floorMod(peakIndex(p, -1.0, 0.0) - i0, SIZE);
                    if (inXn <= i1) {
                        int s0 = Math.max(midLo, inXn - win);
                        int s1 = Math.min(midHi, inXn + win);
                        if (s0 <= s1) {
                            double v = -scanSupport(p, -1.0, 0.0, s0, s1, false);
                            if (v < mm[0]) mm[0] = v;
                        }
                    }
                    int inZp = i0 + Math.floorMod(peakIndex(p, 0.0, 1.0) - i0, SIZE);
                    if (inZp <= i1) {
                        int s0 = Math.max(midLo, inZp - win);
                        int s1 = Math.min(midHi, inZp + win);
                        if (s0 <= s1) {
                            double v = scanSupport(p, 0.0, 1.0, s0, s1, false);
                            if (v > mm[3]) mm[3] = v;
                        }
                    }
                    int inZn = i0 + Math.floorMod(peakIndex(p, 0.0, -1.0) - i0, SIZE);
                    if (inZn <= i1) {
                        int s0 = Math.max(midLo, inZn - win);
                        int s1 = Math.min(midHi, inZn + win);
                        if (s0 <= s1) {
                            double v = -scanSupport(p, 0.0, -1.0, s0, s1, false);
                            if (v < mm[2]) mm[2] = v;
                        }
                    }
                    if (chordable) {
                        int inCh = i0 + Math.floorMod(peakIndex(p, -cax, -caz) - i0, SIZE);
                        if (inCh <= i1) {
                            int s0 = Math.max(midLo, inCh - win);
                            int s1 = Math.min(midHi, inCh + win);
                            if (s0 <= s1) {
                                double v = -scanSupport(p, -cax, -caz, s0, s1, false);
                                if (v < mm[4]) mm[4] = v;
                            }
                        }
                    }
                }
                uxLo += mm[0];
                uxHi += mm[1];
                uzLo += mm[2];
                uzHi += mm[3];
                if (chordable) minProj += mm[4];
                any = true;
                continue;
            }
            mm[0] = Double.POSITIVE_INFINITY;
            mm[1] = Double.NEGATIVE_INFINITY;
            mm[2] = Double.POSITIVE_INFINITY;
            mm[3] = Double.NEGATIVE_INFINITY;
            mm[4] = Double.POSITIVE_INFINITY;
            scanRangeBlock(p, i0, i1, chordable, cax, caz, mm);
            uxLo += mm[0];
            uxHi += mm[1];
            uzLo += mm[2];
            uzHi += mm[3];
            if (chordable) minProj += mm[4];
            any = true;
        }
        if (!any) {
            return new RangeInfo(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false);
        }
        return new RangeInfo(uxLo, uxHi, uzLo, uzHi, cax, caz, minProj, chordable && minProj > 0.0);
    }

    private void scanRangeBlock(TickPart p, int a, int b, boolean chordable, double cax, double caz, double[] mm) {
        double pxLo = mm[0];
        double pxHi = mm[1];
        double pzLo = mm[2];
        double pzHi = mm[3];
        double pProj = mm[4];
        float[] tab = this.table;
        if (p.legacyFloat) {
            float sf = p.sf;
            float ff = p.ff;
            for (int i = a; i <= b; i++) {
                int idx = i & MASK;
                float sinD = tab[idx];
                float ffSin = ff * sinD;
                float sfSin = sf * sinD;
                int dStart = (idx == 0 || idx >= FIRST_INDEX_WITH_NEGATIVE_SLIP) ? -1 : 0;
                for (int d = dStart; d <= 1; d++) {
                    float cosD = tab[(idx + COS_OFF + d) & MASK];
                    double u0 = (double) (sf * cosD - ffSin);
                    double u1 = (double) (ff * cosD + sfSin);
                    if (u0 < pxLo) pxLo = u0;
                    if (u0 > pxHi) pxHi = u0;
                    if (u1 < pzLo) pzLo = u1;
                    if (u1 > pzHi) pzHi = u1;
                    if (chordable) {
                        double proj = cax * u0 + caz * u1;
                        if (proj < pProj) pProj = proj;
                    }
                }
            }
        } else {
            double sd = p.sd;
            double fd = p.fd;
            for (int i = a; i <= b; i++) {
                int idx = i & MASK;
                double sinD = (double) tab[idx];
                double fdSin = fd * sinD;
                double sdSin = sd * sinD;
                int dStart = (idx == 0 || idx >= FIRST_INDEX_WITH_NEGATIVE_SLIP) ? -1 : 0;
                for (int d = dStart; d <= 1; d++) {
                    double cosD = (double) tab[(idx + COS_OFF + d) & MASK];
                    double u0 = sd * cosD - fdSin;
                    double u1 = fd * cosD + sdSin;
                    if (u0 < pxLo) pxLo = u0;
                    if (u0 > pxHi) pxHi = u0;
                    if (u1 < pzLo) pzLo = u1;
                    if (u1 > pzHi) pzHi = u1;
                    if (chordable) {
                        double proj = cax * u0 + caz * u1;
                        if (proj < pProj) pProj = proj;
                    }
                }
            }
        }
        mm[0] = pxLo;
        mm[1] = pxHi;
        mm[2] = pzLo;
        mm[3] = pzHi;
        mm[4] = pProj;
    }

    public int bucketSpan(double loDeg, double hiDeg) {
        if (Double.isNaN(loDeg)) return SIZE;
        long w = (long) (idxOf(hiDeg) + SLOP_IDX) - (long) (idxOf(loDeg) - SLOP_IDX) + 1L;
        return w >= SIZE ? SIZE : (int) w;
    }

    public void exactU(int t, float gfDeg, double[] out) {
        out[0] = 0.0;
        out[1] = 0.0;
        double[] u = new double[2];
        if (fly[t] != null) {
            int i = flyIndex(gfDeg);
            evalRaw(fly[t].legacyFloat, fly[t].sf, fly[t].ff, fly[t].sd, fly[t].fd, i, cosSlip(gfDeg, false), u);
            out[0] += u[0];
            out[1] += u[1];
        }
        if (boost[t] != null) {
            int i = boostIndex(gfDeg);
            evalRaw(boost[t].legacyFloat, boost[t].sf, boost[t].ff, boost[t].sd, boost[t].fd, i, cosSlip(gfDeg, true), u);
            out[0] += u[0];
            out[1] += u[1];
        }
    }

    private int flyIndex(float gfDeg) {
        float rad = foldedRad ? gfDeg * (float) (Math.PI / 180.0) : gfDeg * (float) Math.PI / 180.0F;
        if (sine262) return (int) ((long) ((double) rad * McSineTable.INDEX_FROM_RAD_262) & 65535L);
        return (int) (rad * McSineTable.INDEX_FROM_RAD) & MASK;
    }

    private int boostIndex(float gfDeg) {
        float rad = gfDeg * (float) (Math.PI / 180.0);
        if (sine262) {
            return (int) ((long) ((double) rad * McSineTable.INDEX_FROM_RAD_262) & 65535L);
        }
        return (int) (rad * McSineTable.INDEX_FROM_RAD) & MASK;
    }

    private int cosSlip(float gfDeg, boolean boostCast) {
        float rad = boostCast || foldedRad ? gfDeg * (float) (Math.PI / 180.0) : gfDeg * (float) Math.PI / 180.0F;
        int sinIdx;
        int cosIdx;
        if (sine262) {
            sinIdx = (int) ((long) ((double) rad * McSineTable.INDEX_FROM_RAD_262) & 65535L);
            cosIdx = (int) ((long) ((double) rad * McSineTable.INDEX_FROM_RAD_262 + McSineTable.COS_INDEX_OFFSET_262) & 65535L);
        } else {
            sinIdx = (int) (rad * McSineTable.INDEX_FROM_RAD) & MASK;
            cosIdx = (int) (rad * McSineTable.INDEX_FROM_RAD + McSineTable.COS_INDEX_OFFSET) & MASK;
        }
        int d = (cosIdx - ((sinIdx + COS_OFF) & MASK)) & MASK;
        if (d > 32768) d -= 65536;
        return d;
    }
}

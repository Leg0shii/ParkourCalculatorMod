package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.List;

public final class PathTranslation {

    private PathTranslation() {
    }

    static final int AXIS_TERNARY_ITERS = 60;

    public static final class Trans {
        public final double tx;
        public final double tz;
        public final double viol;

        public Trans(double tx, double tz, double viol) {
            this.tx = tx;
            this.tz = tz;
            this.viol = viol;
        }
    }

    static final int PICK_MID = 0;
    static final int PICK_LO = 1;
    static final int PICK_HI = 2;
    static final double OBJ_BACKOFF = 1.0e-9;

    public static Trans bestTranslation(JumpConstraintCompiler.Compiled compiled, double[] gf, ForwardPath path,
                                        double loX, double hiX, double loZ, double hiZ) {
        return translationCore(compiled, gf, path, loX, hiX, loZ, hiZ, PICK_MID, PICK_MID);
    }

    public static Trans bestTranslationObj(JumpConstraintCompiler.Compiled compiled, double[] gf, ForwardPath path,
                                           double loX, double hiX, double loZ, double hiZ, Objective obj) {
        return translationCore(compiled, gf, path, loX, hiX, loZ, hiZ,
                pickFor(obj.translationGradX()), pickFor(obj.translationGradZ()));
    }

    static double[] hardInterval(List<JumpConstraint> constraints, double[] gf, ForwardPath path,
                                 double loX, double hiX, double loZ, double hiZ) {
        for (JumpConstraint c : constraints) {
            if (c.mode != JumpConstraint.Mode.X && c.mode != JumpConstraint.Mode.Z) {
                if (JumpConstraintCompiler.slack(c, gf, path) > 0.0) return null;
                continue;
            }
            int tc = c.t2 == null ? 1 : (c.op == JumpConstraint.Op.PLUS ? 2 : 0);
            if (tc == 0) {
                if (JumpConstraintCompiler.slack(c, gf, path) > 0.0) return null;
                continue;
            }
            double e = JumpConstraintCompiler.evaluate(c, gf, path);
            boolean axisX = c.mode == JumpConstraint.Mode.X;
            if (c.cmp == JumpConstraint.Cmp.GE) {
                double lo = -e / tc;
                if (axisX) loX = Math.max(loX, lo);
                else loZ = Math.max(loZ, lo);
            } else if (c.cmp == JumpConstraint.Cmp.LE) {
                double hi = -e / tc;
                if (axisX) hiX = Math.min(hiX, hi);
                else hiZ = Math.min(hiZ, hi);
            } else {
                if (e != 0.0) return null;
                if (axisX) {
                    loX = Math.max(loX, 0.0);
                    hiX = Math.min(hiX, 0.0);
                } else {
                    loZ = Math.max(loZ, 0.0);
                    hiZ = Math.min(hiZ, 0.0);
                }
            }
        }
        if (loX > hiX || loZ > hiZ) return null;
        return new double[]{loX, hiX, loZ, hiZ};
    }

    private static int pickFor(double grad) {
        if (grad > 0.0) return PICK_HI;
        if (grad < 0.0) return PICK_LO;
        return PICK_MID;
    }

    private static Trans translationCore(JumpConstraintCompiler.Compiled compiled, double[] gf, ForwardPath path,
                                         double loX, double hiX, double loZ, double hiZ,
                                         int pickX, int pickZ) {
        double xM2 = Double.NEGATIVE_INFINITY;
        double xM1 = Double.NEGATIVE_INFINITY;
        double x0 = 0.0;
        double xP1 = Double.NEGATIVE_INFINITY;
        double xP2 = Double.NEGATIVE_INFINITY;
        double zM2 = Double.NEGATIVE_INFINITY;
        double zM1 = Double.NEGATIVE_INFINITY;
        double z0 = 0.0;
        double zP1 = Double.NEGATIVE_INFINITY;
        double zP2 = Double.NEGATIVE_INFINITY;
        double floor = 0.0;
        List<JumpConstraint> ineq = compiled.ineq;
        for (int i = 0, sz = ineq.size(); i < sz; i++) {
            JumpConstraint c = ineq.get(i);
            int axis = c.mode == JumpConstraint.Mode.X ? 0 : c.mode == JumpConstraint.Mode.Z ? 1 : -1;
            if (axis < 0) {
                double s = JumpConstraintCompiler.slack(c, gf, path);
                if (s > floor) floor = s;
                continue;
            }
            double e0 = JumpConstraintCompiler.evaluate(c, gf, path);
            int tc = (c.t2 == null) ? 1 : (c.op == JumpConstraint.Op.PLUS ? 2 : 0);
            boolean ge = c.cmp == JumpConstraint.Cmp.GE;
            double g0 = ge ? -e0 : e0;
            int beta = ge ? -tc : tc;
            if (axis == 0) {
                if (beta == 1) { if (g0 > xP1) xP1 = g0; }
                else if (beta == -1) { if (g0 > xM1) xM1 = g0; }
                else if (beta == 2) { if (g0 > xP2) xP2 = g0; }
                else if (beta == -2) { if (g0 > xM2) xM2 = g0; }
                else { if (g0 > x0) x0 = g0; }
            } else {
                if (beta == 1) { if (g0 > zP1) zP1 = g0; }
                else if (beta == -1) { if (g0 > zM1) zM1 = g0; }
                else if (beta == 2) { if (g0 > zP2) zP2 = g0; }
                else if (beta == -2) { if (g0 > zM2) zM2 = g0; }
                else { if (g0 > z0) z0 = g0; }
            }
        }
        List<JumpConstraint> eq = compiled.eq;
        for (int i = 0, sz = eq.size(); i < sz; i++) {
            JumpConstraint c = eq.get(i);
            int axis = c.mode == JumpConstraint.Mode.X ? 0 : c.mode == JumpConstraint.Mode.Z ? 1 : -1;
            if (axis < 0) {
                double a = Math.abs(JumpConstraintCompiler.evaluate(c, gf, path));
                if (a > floor) floor = a;
                continue;
            }
            double e0 = JumpConstraintCompiler.evaluate(c, gf, path);
            int tc = (c.t2 == null) ? 1 : (c.op == JumpConstraint.Op.PLUS ? 2 : 0);
            if (axis == 0) {
                if (tc == 1) {
                    if (e0 > xP1) xP1 = e0;
                    if (-e0 > xM1) xM1 = -e0;
                } else if (tc == 2) {
                    if (e0 > xP2) xP2 = e0;
                    if (-e0 > xM2) xM2 = -e0;
                } else {
                    double a = Math.abs(e0);
                    if (a > x0) x0 = a;
                }
            } else {
                if (tc == 1) {
                    if (e0 > zP1) zP1 = e0;
                    if (-e0 > zM1) zM1 = -e0;
                } else if (tc == 2) {
                    if (e0 > zP2) zP2 = e0;
                    if (-e0 > zM2) zM2 = -e0;
                } else {
                    double a = Math.abs(e0);
                    if (a > z0) z0 = a;
                }
            }
        }
        double tx = solveEnvelope(xM2, xM1, x0, xP1, xP2, loX, hiX, pickX);
        double vx = evalEnvelope(xM2, xM1, x0, xP1, xP2, tx);
        double tz = solveEnvelope(zM2, zM1, z0, zP1, zP2, loZ, hiZ, pickZ);
        double vz = evalEnvelope(zM2, zM1, z0, zP1, zP2, tz);
        double viol = Math.max(Math.max(vx, vz), floor);
        return new Trans(tx, tz, viol);
    }

    private static double evalEnvelope(double cM2, double cM1, double c0, double cP1, double cP2, double d) {
        double v = c0;
        if (cM2 > Double.NEGATIVE_INFINITY) {
            double u = cM2 - 2.0 * d;
            if (u > v) v = u;
        }
        if (cM1 > Double.NEGATIVE_INFINITY) {
            double u = cM1 - d;
            if (u > v) v = u;
        }
        if (cP1 > Double.NEGATIVE_INFINITY) {
            double u = cP1 + d;
            if (u > v) v = u;
        }
        if (cP2 > Double.NEGATIVE_INFINITY) {
            double u = cP2 + 2.0 * d;
            if (u > v) v = u;
        }
        return v;
    }

    private static double solveEnvelope(double cM2, double cM1, double c0, double cP1, double cP2,
                                        double lo, double hi, int pick) {
        double lower = lo;
        double upper = hi;
        if (cM2 > Double.NEGATIVE_INFINITY) {
            double l = cM2 * 0.5;
            if (l > lower) lower = l;
        }
        if (cM1 > Double.NEGATIVE_INFINITY) {
            if (cM1 > lower) lower = cM1;
        }
        if (cP1 > Double.NEGATIVE_INFINITY) {
            double u = -cP1;
            if (u < upper) upper = u;
        }
        if (cP2 > Double.NEGATIVE_INFINITY) {
            double u = -cP2 * 0.5;
            if (u < upper) upper = u;
        }
        if (lower <= upper) {
            if (pick == PICK_HI) return Math.max(lower, Math.min(upper, upper - OBJ_BACKOFF));
            if (pick == PICK_LO) return Math.min(upper, Math.max(lower, lower + OBJ_BACKOFF));
            return 0.5 * (lower + upper);
        }
        double bestD = lo;
        double bestV = evalEnvelope(cM2, cM1, c0, cP1, cP2, lo);
        double vh = evalEnvelope(cM2, cM1, c0, cP1, cP2, hi);
        if (vh < bestV) {
            bestV = vh;
            bestD = hi;
        }
        if (cM1 > Double.NEGATIVE_INFINITY) {
            if (cP1 > Double.NEGATIVE_INFINITY) {
                double d = clamp((cM1 - cP1) * 0.5, lo, hi);
                double v = evalEnvelope(cM2, cM1, c0, cP1, cP2, d);
                if (v < bestV) { bestV = v; bestD = d; }
            }
            if (cP2 > Double.NEGATIVE_INFINITY) {
                double d = clamp((cM1 - cP2) / 3.0, lo, hi);
                double v = evalEnvelope(cM2, cM1, c0, cP1, cP2, d);
                if (v < bestV) { bestV = v; bestD = d; }
            }
            double d0 = clamp(cM1 - c0, lo, hi);
            double v0 = evalEnvelope(cM2, cM1, c0, cP1, cP2, d0);
            if (v0 < bestV) { bestV = v0; bestD = d0; }
        }
        if (cM2 > Double.NEGATIVE_INFINITY) {
            if (cP1 > Double.NEGATIVE_INFINITY) {
                double d = clamp((cM2 - cP1) / 3.0, lo, hi);
                double v = evalEnvelope(cM2, cM1, c0, cP1, cP2, d);
                if (v < bestV) { bestV = v; bestD = d; }
            }
            if (cP2 > Double.NEGATIVE_INFINITY) {
                double d = clamp((cM2 - cP2) * 0.25, lo, hi);
                double v = evalEnvelope(cM2, cM1, c0, cP1, cP2, d);
                if (v < bestV) { bestV = v; bestD = d; }
            }
            double d0 = clamp((cM2 - c0) * 0.5, lo, hi);
            double v0 = evalEnvelope(cM2, cM1, c0, cP1, cP2, d0);
            if (v0 < bestV) { bestV = v0; bestD = d0; }
        }
        if (cP1 > Double.NEGATIVE_INFINITY) {
            double d0 = clamp(c0 - cP1, lo, hi);
            double v0 = evalEnvelope(cM2, cM1, c0, cP1, cP2, d0);
            if (v0 < bestV) { bestV = v0; bestD = d0; }
        }
        if (cP2 > Double.NEGATIVE_INFINITY) {
            double d0 = clamp((c0 - cP2) * 0.5, lo, hi);
            double v0 = evalEnvelope(cM2, cM1, c0, cP1, cP2, d0);
            if (v0 < bestV) { bestV = v0; bestD = d0; }
        }
        return bestD;
    }

    private static double clamp(double d, double lo, double hi) {
        return d < lo ? lo : (d > hi ? hi : d);
    }

    static void solveAxis(double[] a, double[] b, int cnt, double lo, double hi, int pick, double[] out) {
        double cM2 = Double.NEGATIVE_INFINITY;
        double cM1 = Double.NEGATIVE_INFINITY;
        double c0 = 0.0;
        double cP1 = Double.NEGATIVE_INFINITY;
        double cP2 = Double.NEGATIVE_INFINITY;
        boolean standard = true;
        for (int i = 0; i < cnt; i++) {
            double bi = b[i];
            double ai = a[i];
            if (bi == 1.0) { if (ai > cP1) cP1 = ai; }
            else if (bi == -1.0) { if (ai > cM1) cM1 = ai; }
            else if (bi == 2.0) { if (ai > cP2) cP2 = ai; }
            else if (bi == -2.0) { if (ai > cM2) cM2 = ai; }
            else if (bi == 0.0) { if (ai > c0) c0 = ai; }
            else {
                standard = false;
                break;
            }
        }
        if (standard) {
            double d = solveEnvelope(cM2, cM1, c0, cP1, cP2, lo, hi, pick);
            out[0] = d;
            out[1] = evalEnvelope(cM2, cM1, c0, cP1, cP2, d);
            return;
        }
        double lower = lo;
        double upper = hi;
        for (int i = 0; i < cnt; i++) {
            double bi = b[i];
            double ai = a[i];
            if (bi > 0.0) {
                double u = -ai / bi;
                if (u < upper) upper = u;
            } else if (bi < 0.0) {
                double l = -ai / bi;
                if (l > lower) lower = l;
            }
        }
        if (lower <= upper) {
            double d;
            if (pick == PICK_HI) {
                d = Math.max(lower, Math.min(upper, upper - OBJ_BACKOFF));
            } else if (pick == PICK_LO) {
                d = Math.min(upper, Math.max(lower, lower + OBJ_BACKOFF));
            } else {
                d = 0.5 * (lower + upper);
            }
            out[0] = d;
            out[1] = axisF(a, b, cnt, d);
            return;
        }
        double clo = lo;
        double chi = hi;
        for (int it = 0; it < AXIS_TERNARY_ITERS; it++) {
            double m1 = clo + (chi - clo) / 3.0;
            double m2 = chi - (chi - clo) / 3.0;
            if (axisF(a, b, cnt, m1) < axisF(a, b, cnt, m2)) chi = m2;
            else clo = m1;
        }
        double d = 0.5 * (clo + chi);
        out[0] = d;
        out[1] = axisF(a, b, cnt, d);
    }

    static double axisF(double[] a, double[] b, int cnt, double d) {
        double v = 0.0;
        for (int i = 0; i < cnt; i++) {
            double val = a[i] + b[i] * d;
            if (val > v) v = val;
        }
        return v;
    }

}

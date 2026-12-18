package de.legoshi.parkourcalc.core.anglesolver.solver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Compiles a JumpSpec's constraint list into evaluable inequality and equality lists.
 *
 *  Constraints are normalized so:
 *    ineq: every entry, when satisfied, has evaluate() >= 0 (slack = max(0, -evaluate)).
 *    eq:   every entry, when satisfied, has evaluate() == 0 (slack = |evaluate|). */
public final class JumpConstraintCompiler {

    public static final class Compiled {
        private static final byte K_X1 = 0;
        private static final byte K_Z1 = 1;
        private static final byte K_X_MINUS = 2;
        private static final byte K_Z_MINUS = 3;
        private static final byte K_X_PLUS = 4;
        private static final byte K_Z_PLUS = 5;
        private static final byte K_F1 = 6;
        private static final byte K_F_MINUS = 7;
        private static final byte K_F_PLUS = 8;
        private static final byte K_DXZ = 9;
        private static final byte K_DZX = 10;

        private static final byte C_GE = 0;
        private static final byte C_LE = 1;
        private static final byte C_EQ = 2;

        public final List<JumpConstraint> ineq;
        public final List<JumpConstraint> eq;
        private final int count;
        private final byte[] kind;
        private final byte[] cmp;
        private final int[] t1;
        private final int[] t2;
        private final double[] rhs;
        private final int[] affectedTick;

        public Compiled(List<JumpConstraint> ineq, List<JumpConstraint> eq) {
            this.ineq = Collections.unmodifiableList(ineq);
            this.eq = Collections.unmodifiableList(eq);
            int ni = ineq.size();
            int ne = eq.size();
            this.count = ni + ne;
            this.kind = new byte[count];
            this.cmp = new byte[count];
            this.t1 = new int[count];
            this.t2 = new int[count];
            this.rhs = new double[count];
            this.affectedTick = new int[count];
            for (int i = 0; i < ni; i++) fill(i, ineq.get(i), false);
            for (int i = 0; i < ne; i++) fill(ni + i, eq.get(i), true);
        }

        private void fill(int idx, JumpConstraint c, boolean forceEq) {
            boolean hasT2 = c.t2 != null;
            boolean plus = c.op == JumpConstraint.Op.PLUS;
            byte k;
            switch (c.mode) {
                case X:
                    k = !hasT2 ? K_X1 : (plus ? K_X_PLUS : K_X_MINUS);
                    break;
                case Z:
                    k = !hasT2 ? K_Z1 : (plus ? K_Z_PLUS : K_Z_MINUS);
                    break;
                case F:
                    k = !hasT2 ? K_F1 : (plus ? K_F_PLUS : K_F_MINUS);
                    break;
                case DXZ:
                    k = K_DXZ;
                    break;
                case DZX:
                    k = K_DZX;
                    break;
                default:
                    throw new IllegalStateException("unknown mode: " + c.mode);
            }
            kind[idx] = k;
            if (forceEq || c.cmp == JumpConstraint.Cmp.EQ) cmp[idx] = C_EQ;
            else if (c.cmp == JumpConstraint.Cmp.GE) cmp[idx] = C_GE;
            else cmp[idx] = C_LE;
            int a = c.t1;
            int b = hasT2 ? c.t2.intValue() : 0;
            t1[idx] = a;
            t2[idx] = b;
            rhs[idx] = c.rhs;
            int maxT = hasT2 && b > a ? b : a;
            affectedTick[idx] = c.mode == JumpConstraint.Mode.F ? maxT + 1 : maxT;
        }

        /** Max over ineq slack and |eq residual|; <= 0 (FEAS_TOL) means strictly feasible. Iterates ineq before eq. */
        public double maxViolation(double[] gameFacings, ForwardPath path) {
            int n = count;
            SolveClock.charge(SolveClock.VIOL, n);
            double[] posX = path.posX;
            double[] posZ = path.posZ;
            byte[] kind = this.kind;
            byte[] cmp = this.cmp;
            int[] t1 = this.t1;
            int[] t2 = this.t2;
            double[] rhs = this.rhs;
            double v = 0.0;
            for (int i = 0; i < n; i++) {
                double e;
                switch (kind[i]) {
                    case K_X1:
                        e = posX[t1[i]] - rhs[i];
                        break;
                    case K_Z1:
                        e = posZ[t1[i]] - rhs[i];
                        break;
                    case K_X_MINUS:
                        e = posX[t1[i]] - posX[t2[i]] - rhs[i];
                        break;
                    case K_Z_MINUS:
                        e = posZ[t1[i]] - posZ[t2[i]] - rhs[i];
                        break;
                    case K_X_PLUS:
                        e = posX[t1[i]] + posX[t2[i]] - rhs[i];
                        break;
                    case K_Z_PLUS:
                        e = posZ[t1[i]] + posZ[t2[i]] - rhs[i];
                        break;
                    case K_F1:
                        e = Angles.wrap(gameFacings[t1[i]] - rhs[i]);
                        break;
                    case K_F_MINUS:
                        e = Angles.wrap(gameFacings[t1[i]] - gameFacings[t2[i]] - rhs[i]);
                        break;
                    case K_F_PLUS:
                        e = Angles.wrap(gameFacings[t1[i]] + gameFacings[t2[i]] - rhs[i]);
                        break;
                    case K_DXZ:
                        e = Math.abs(posX[t1[i]] - posX[t2[i]]) - Math.abs(posZ[t1[i]] - posZ[t2[i]]) - rhs[i];
                        break;
                    default:
                        e = Math.abs(posZ[t1[i]] - posZ[t2[i]]) - Math.abs(posX[t1[i]] - posX[t2[i]]) - rhs[i];
                        break;
                }
                double s;
                byte cm = cmp[i];
                if (cm == C_GE) s = e < 0.0 ? -e : 0.0;
                else if (cm == C_LE) s = e > 0.0 ? e : 0.0;
                else s = Math.abs(e);
                if (s > v) v = s;
            }
            return v;
        }

        public boolean isFeasible(double[] gameFacings, ForwardPath path) {
            return isFeasibleFrom(gameFacings, path, -1, 0.0);
        }

        public boolean isFeasibleFrom(double[] gameFacings, ForwardPath path, int from, double tol) {
            int n = count;
            SolveClock.charge(SolveClock.VIOL, n);
            double[] posX = path.posX;
            double[] posZ = path.posZ;
            byte[] kind = this.kind;
            byte[] cmp = this.cmp;
            int[] t1 = this.t1;
            int[] t2 = this.t2;
            double[] rhs = this.rhs;
            int[] affected = this.affectedTick;
            for (int i = 0; i < n; i++) {
                if (affected[i] <= from) continue;
                double e;
                switch (kind[i]) {
                    case K_X1:
                        e = posX[t1[i]] - rhs[i];
                        break;
                    case K_Z1:
                        e = posZ[t1[i]] - rhs[i];
                        break;
                    case K_X_MINUS:
                        e = posX[t1[i]] - posX[t2[i]] - rhs[i];
                        break;
                    case K_Z_MINUS:
                        e = posZ[t1[i]] - posZ[t2[i]] - rhs[i];
                        break;
                    case K_X_PLUS:
                        e = posX[t1[i]] + posX[t2[i]] - rhs[i];
                        break;
                    case K_Z_PLUS:
                        e = posZ[t1[i]] + posZ[t2[i]] - rhs[i];
                        break;
                    case K_F1:
                        e = Angles.wrap(gameFacings[t1[i]] - rhs[i]);
                        break;
                    case K_F_MINUS:
                        e = Angles.wrap(gameFacings[t1[i]] - gameFacings[t2[i]] - rhs[i]);
                        break;
                    case K_F_PLUS:
                        e = Angles.wrap(gameFacings[t1[i]] + gameFacings[t2[i]] - rhs[i]);
                        break;
                    case K_DXZ:
                        e = Math.abs(posX[t1[i]] - posX[t2[i]]) - Math.abs(posZ[t1[i]] - posZ[t2[i]]) - rhs[i];
                        break;
                    default:
                        e = Math.abs(posZ[t1[i]] - posZ[t2[i]]) - Math.abs(posX[t1[i]] - posX[t2[i]]) - rhs[i];
                        break;
                }
                double s;
                byte cm = cmp[i];
                if (cm == C_GE) s = e < 0.0 ? -e : 0.0;
                else if (cm == C_LE) s = e > 0.0 ? e : 0.0;
                else s = Math.abs(e);
                if (s > tol) return false;
            }
            return true;
        }
    }

    public static double translatedEvaluate(JumpConstraint c, double[] F, ForwardPath path, double dx, double dz) {
        double e = evaluate(c, F, path);
        int tc = (c.t2 == null) ? 1 : (c.op == JumpConstraint.Op.PLUS ? 2 : 0);
        if (c.mode == JumpConstraint.Mode.X) return e + tc * dx;
        if (c.mode == JumpConstraint.Mode.Z) return e + tc * dz;
        return e;
    }

    public static double translatedSlack(JumpConstraint c, double[] F, ForwardPath path, double dx, double dz) {
        double e = translatedEvaluate(c, F, path, dx, dz);
        switch (c.cmp) {
            case GE: return e < 0 ? -e : 0.0;
            case LE: return e > 0 ? e : 0.0;
            case EQ: return Math.abs(e);
        }
        throw new IllegalStateException("unknown cmp: " + c.cmp);
    }

    public static Compiled compile(JumpSpec spec) {
        List<JumpConstraint> ineq = new ArrayList<>();
        List<JumpConstraint> eq = new ArrayList<>();
        int n = spec.asScenario().numTicks;
        for (JumpConstraint c : spec.constraints) {
            validateTick(c.t1, n, c.name);
            if (c.t2 != null) validateTick(c.t2, n, c.name);
            if ((c.mode == JumpConstraint.Mode.DXZ || c.mode == JumpConstraint.Mode.DZX) && c.t2 == null) {
                throw new IllegalArgumentException("constraint " + c.name + ": " + c.mode + " requires t2");
            }
            if (c.cmp == JumpConstraint.Cmp.EQ) {
                eq.add(c);
            } else {
                ineq.add(c);
            }
        }
        return new Compiled(ineq, eq);
    }

    /** Signed lhs - rhs, in the units of the constraint's mode (m for X/Z, degrees for F). F residuals
     *  are wrapped to (-180,180]: facings are periodic, so a -182deg result satisfies a +178deg target,
     *  and a wider-than-one-turn search space does not fabricate a violation. */
    public static double evaluate(JumpConstraint c, double[] F, ForwardPath path) {
        switch (c.mode) {
            case X:
                return path.posX[c.t1] + opSign(c.op) * (c.t2 != null ? path.posX[c.t2] : 0.0) - c.rhs;
            case Z:
                return path.posZ[c.t1] + opSign(c.op) * (c.t2 != null ? path.posZ[c.t2] : 0.0) - c.rhs;
            case F:
                return Angles.wrap(F[c.t1] + opSign(c.op) * (c.t2 != null ? F[c.t2] : 0.0) - c.rhs);
            case DXZ:
                return Math.abs(path.posX[c.t1] - path.posX[c.t2])
                        - Math.abs(path.posZ[c.t1] - path.posZ[c.t2]) - c.rhs;
            case DZX:
                return Math.abs(path.posZ[c.t1] - path.posZ[c.t2])
                        - Math.abs(path.posX[c.t1] - path.posX[c.t2]) - c.rhs;
            default:
                throw new IllegalStateException("unknown mode: " + c.mode);
        }
    }

    /** Nonnegative slack: 0 means the constraint is satisfied; positive means violated by that amount. */
    public static double slack(JumpConstraint c, double[] F, ForwardPath path) {
        double e = evaluate(c, F, path);
        switch (c.cmp) {
            case GE: return e < 0 ? -e : 0.0;
            case LE: return e > 0 ? e : 0.0;
            case EQ: return Math.abs(e);
        }
        throw new IllegalStateException("unknown cmp: " + c.cmp);
    }

    private static double opSign(JumpConstraint.Op op) {
        return op == JumpConstraint.Op.PLUS ? 1.0 : -1.0;
    }

    private static void validateTick(int t, int numTicks, String name) {
        if (t < 0 || t > numTicks) {
            throw new IllegalArgumentException("constraint " + name + ": tick " + t + " out of range [0, " + numTicks + "]");
        }
    }

}

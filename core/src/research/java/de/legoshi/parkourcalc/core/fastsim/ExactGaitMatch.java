package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

final class ExactGaitMatch {

    private static final double STOP = 0.005D;
    private static Boolean branchesField;

    private ExactGaitMatch() {
    }

    static boolean branchesOn(ProofRules rules) {
        if (branchesField == null) {
            try {
                java.lang.reflect.Field f = ProofRules.class.getDeclaredField("branches");
                f.setAccessible(true);
                branchesField = f.getBoolean(rules);
            } catch (NoSuchFieldException missing) {
                branchesField = false;
            } catch (IllegalAccessException broken) {
                throw new IllegalStateException(broken);
            }
        }
        return branchesField;
    }

    private static List<Integer> sides(double v) {
        List<Integer> out = new ArrayList<Integer>();
        if (v <= -STOP) out.add(-1);
        if (v >= STOP) out.add(1);
        if (v > -STOP - 1.0e-12 && v < STOP + 1.0e-12) out.add(0);
        return out;
    }

    static boolean matches(ProofRules rules, int nodeGait, FastPlayer p) {
        int base = ProofNode.gait(p);
        if (!branchesOn(rules)) return (nodeGait & ~base) == 0;
        if ((nodeGait & 3 & ~base) != 0) return false;
        int branch = nodeGait >> 2;
        for (int sideX : sides(p.motionX)) {
            for (int sideZ : sides(p.motionZ)) if (branch == (sideX + 1) + 3 * (sideZ + 1)) return true;
        }
        return false;
    }
}

package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;

final class ExactTrim {

    private static final double SPARE = 1.0e-7;
    private static final double WORTH = 1.0e-3;
    private static final boolean ON = !"false".equals(System.getProperty("pkc.proof.trim"));

    private ExactTrim() {
    }

    static int trim(ExactRivalField field, List<ProofSearch.Entry> entries, double originX, double originZ) {
        if (!ON) return 0;
        double[][] spans = new double[entries.size()][];
        for (int n = 0; n < field.nodes; n++) {
            int at = field.origin[n];
            if (!field.nodeOpen[n] || field.end[n] || at >= spans.length) continue;
            double[] own = spans[at];
            boolean first = own == null;
            if (first) spans[at] = own = new double[8];
            for (int i = 0; i < 8; i += 2) {
                double low = field.box[8 * n + i];
                double high = field.box[8 * n + i + 1];
                own[i] = first ? low : Math.min(own[i], low);
                own[i + 1] = first ? high : Math.max(own[i + 1], high);
            }
        }
        int cut = 0;
        for (int at = 0; at < spans.length; at++) {
            ProofSearch.Entry e = entries.get(at);
            if (spans[at] == null || !e.alive || e.node.tick == 0) continue;
            ProofSet now = e.node.set;
            boolean moved = false;
            for (int axis = 0; axis < 2 && now != null; axis++) {
                double origin = axis == 0 ? originX : originZ;
                double dx = 1 - axis;
                double dz = axis;
                double low = spans[at][2 * axis] + origin - SPARE;
                double high = spans[at][2 * axis + 1] + origin + SPARE;
                if (low > -now.support(-dx, -dz, 0) + WORTH || high < now.support(dx, dz, 0) - WORTH) {
                    now = now.cutPlace(axis, low, high);
                    moved = true;
                    if (now == null) break;
                }
                low = spans[at][4 + 2 * axis] - SPARE;
                high = spans[at][5 + 2 * axis] + SPARE;
                if (low > -now.supportSpeed(-dx, -dz) + WORTH || high < now.supportSpeed(dx, dz) - WORTH) {
                    now = now.cutSpeed(axis, low, high);
                    moved = true;
                }
            }
            if (!moved) continue;
            cut++;
            if (now == null) e.alive = false;
            else e.node.set = now;
        }
        return cut;
    }
}

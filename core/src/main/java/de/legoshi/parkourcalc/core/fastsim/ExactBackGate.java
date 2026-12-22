package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactBackGate {

    private static final double SIDE = 5.0;
    private static final double UP = 4.0;
    private static final double THIN = 2.0e-4;
    private static final double SLACK = 1.0e-4;
    static final double FAR = 1.0e6;

    final int axis;
    final int sign;
    final double at;
    private final List<double[]> walls = new ArrayList<double[]>();

    private ExactBackGate(int axis, int sign, double at) {
        this.axis = axis;
        this.sign = sign;
        this.at = at;
    }

    static ExactBackGate[] around(ProofMap.Pad p, List<FastWorld> worlds, double body) {
        List<ExactBackGate> out = new ArrayList<ExactBackGate>();
        for (int axis = 0; axis < 2; axis++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                double edge = axis == 0 ? sign > 0 ? p.x0 : p.x1 : sign > 0 ? p.z0 : p.z1;
                ExactBackGate gate = new ExactBackGate(axis, sign, edge - sign * THIN);
                gate.gather(p, worlds, body);
                if (!gate.walls.isEmpty()) out.add(gate);
            }
        }
        return out.toArray(new ExactBackGate[0]);
    }

    private void gather(ProofMap.Pad p, List<FastWorld> worlds, double body) {
        double from = (axis == 0 ? p.z0 : p.x0) - SIDE;
        double to = (axis == 0 ? p.z1 : p.x1) + SIDE;
        double half = ProofRuleLines.HALF - SLACK;
        for (int a = (int) Math.floor(at - 0.3); a <= (int) Math.floor(at + 0.3); a++) {
            for (int b = (int) Math.floor(from); b <= (int) Math.floor(to); b++) {
                for (int y = (int) Math.floor(p.low - UP); y <= (int) Math.floor(p.high + UP); y++) {
                    int x = axis == 0 ? a : b;
                    int z = axis == 0 ? b : a;
                    List<BlockKind> kinds = ProofRuleLines.kinds(worlds, x, y, z);
                    if (kinds.size() != 1) continue;
                    BlockKind kind = kinds.get(0);
                    for (int q = 0; q < kind.boxCount; q++) {
                        double[] box = ProofRuleLines.box(kind, q, x, y, z);
                        if (box[axis == 0 ? 0 : 2] - half >= at || box[axis == 0 ? 3 : 5] + half <= at) continue;
                        add(box[axis == 0 ? 2 : 0] - half, box[axis == 0 ? 5 : 3] + half, box[1] - body + SLACK, box[4] - SLACK);
                    }
                }
            }
        }
    }

    private void add(double a0, double a1, double y0, double y1) {
        for (double[] w : walls) {
            if (w[0] != a0 || w[1] != a1 || w[2] > y1 || w[3] < y0) continue;
            w[2] = Math.min(w[2], y0);
            w[3] = Math.max(w[3], y1);
            return;
        }
        walls.add(new double[]{a0, a1, y0, y1});
    }

    double[][] open(double low, double high) {
        double[][] shut = new double[walls.size()][];
        int count = 0;
        for (double[] w : walls) if (w[2] <= low && w[3] >= high) shut[count++] = w;
        shut = Arrays.copyOf(shut, count);
        Arrays.sort(shut, (a, b) -> Double.compare(a[0], b[0]));
        List<double[]> out = new ArrayList<double[]>();
        double from = -FAR;
        for (double[] w : shut) {
            if (w[0] >= from) out.add(new double[]{from, w[0]});
            from = Math.max(from, w[1]);
        }
        out.add(new double[]{from, FAR});
        return out.toArray(new double[0][]);
    }
}

package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.List;

final class ExactWorldsEdge {

    static final double FAR = Double.POSITIVE_INFINITY;

    static final double[] CELLS = {0.5, 0.25};

    private static final long LARGEST = 48_000_000L;
    private static final double BODY = 1.5;
    private static final double THINNEST = 0.725;
    private static final double CLOSE = 1.0e-5;
    private static final double RIM = 1.0;
    private static final double RIM_BELOW = 2.0;
    private static final double RIM_ABOVE = 3.0;
    private static final byte UNSEEN = 0;
    private static final byte WALL = 1;
    private static final byte SEEN = 2;

    private final FastWorld any;
    private final double cell;
    private final int[] low = new int[3];
    private final int[] size = new int[3];
    private final byte[] state;
    private int[] wanted;
    private int[] now;
    private int[] next;
    private int many;
    private int after;

    private ExactWorldsEdge(FastWorld any, double cell, double[] room) {
        this.any = any;
        this.cell = cell;
        for (int d = 0; d < 3; d++) {
            low[d] = (int) Math.floor(room[d] / cell) - 1;
            size[d] = (int) Math.floor(room[3 + d] / cell) + 2 - low[d];
        }
        state = count(size) > LARGEST ? null : new byte[(int) count(size)];
    }

    private static long count(int[] size) {
        return (long) size[0] * size[1] * size[2];
    }

    static double nearest(List<FastWorld> worlds, FastPlayer start, double far, double deepest, double highest, double cell) {
        return nearest(worlds, at(start), far, deepest, highest, cell, null);
    }

    static double nearest(List<FastWorld> worlds, ProofSearch.Goal goal, double far, double deepest, double highest, double cell) {
        return nearest(worlds, new double[] {goal.minX, goal.y - goal.tolerance, goal.minZ, goal.maxX, goal.y + goal.tolerance, goal.maxZ}, far, deepest, highest, cell, null);
    }

    private static double[] at(FastPlayer p) {
        return new double[] {p.posX - CLOSE, p.posY, p.posZ - CLOSE, p.posX + CLOSE, p.posY, p.posZ + CLOSE};
    }

    static double between(List<FastWorld> worlds, FastPlayer start, FastPlayer end, double far, double deepest, double highest, double cell) {
        return nearest(worlds, at(start), far, deepest, highest, cell, end);
    }

    private static double nearest(List<FastWorld> worlds, double[] from, double far, double deepest, double highest, double cell, FastPlayer end) {
        FastWorld any = worlds.get(0);
        double[] room = {
                Math.max(any.minX(), from[0] - far), Math.max(any.minY(), Math.min(deepest, from[1])), Math.max(any.minZ(), from[2] - far),
                Math.min(any.maxX() + 1, from[3] + far), Math.min(any.maxY() + 1, Math.max(highest, from[4])), Math.min(any.maxZ() + 1, from[5] + far)};
        ExactWorldsEdge edge = new ExactWorldsEdge(any, cell, room);
        if (edge.state == null) return 0.0;
        edge.walls(worlds);
        if (end != null) edge.wanted = new int[] {edge.place(end.posX, 0), edge.place(end.posY, 1), edge.place(end.posZ, 2)};
        return edge.flood(from, far);
    }

    private int place(double at, int axis) {
        return (int) Math.floor((axis == 1 ? at + CLOSE : at) / cell) - low[axis];
    }

    private int at(int i, int j, int k) {
        return (i * size[1] + j) * size[2] + k;
    }

    private void walls(List<FastWorld> worlds) {
        int x0 = (int) Math.floor(low[0] * cell) - 1;
        int x1 = (int) Math.floor((low[0] + size[0]) * cell) + 1;
        int y0 = (int) Math.floor(low[1] * cell) - 2;
        int y1 = (int) Math.floor((low[1] + size[1]) * cell) + 2;
        int z0 = (int) Math.floor(low[2] * cell) - 1;
        int z1 = (int) Math.floor((low[2] + size[2]) * cell) + 1;
        for (int x = Math.max(x0, any.minX()); x <= Math.min(x1, any.maxX()); x++) {
            for (int z = Math.max(z0, any.minZ()); z <= Math.min(z1, any.maxZ()); z++) {
                next:
                for (int y = Math.max(y0, any.minY()); y <= Math.min(y1, any.maxY()); y++) {
                    BlockKind kind = any.at(x, y, z);
                    if (kind.boxCount == 0) continue;
                    for (FastWorld w : worlds) if (!same(kind, w.at(x, y, z))) continue next;
                    for (int q = 0; q < kind.boxCount; q++) wall(ProofRuleLines.box(kind, q, x, y, z));
                }
            }
        }
    }

    private static boolean same(BlockKind a, BlockKind b) {
        return a == b || a.boxCount == b.boxCount && Arrays.equals(Arrays.copyOf(a.boxes, 6 * a.boxCount), Arrays.copyOf(b.boxes, 6 * b.boxCount));
    }

    private void wall(double[] box) {
        double half = ProofRuleLines.HALF;
        int[] first = new int[3];
        int[] last = new int[3];
        for (int d = 0; d < 3; d++) {
            double before = d == 1 ? BODY - CLOSE : half;
            double after = d == 1 ? 2.0 * CLOSE : half;
            first[d] = Math.max(0, (int) Math.floor((box[d] + CLOSE - before) / cell) + 1 - low[d]);
            last[d] = Math.min(size[d] - 1, (int) Math.ceil((box[3 + d] - CLOSE + after) / cell) - 2 - low[d]);
        }
        for (int i = first[0]; i <= last[0]; i++) {
            for (int j = first[1]; j <= last[1]; j++) {
                for (int k = first[2]; k <= last[2]; k++) state[at(i, j, k)] = WALL;
            }
        }
    }

    private boolean rim(int i, int j, int k) {
        if (wanted != null) return Math.abs(wanted[0] - i) + Math.abs(wanted[1] - j) + Math.abs(wanted[2] - k) <= 1;
        double x = (low[0] + i) * cell;
        double y = (low[1] + j) * cell;
        double z = (low[2] + k) * cell;
        return x < any.minX() + RIM || x + cell > any.maxX() + 1 - RIM || z < any.minZ() + RIM || z + cell > any.maxZ() + 1 - RIM
                || y < ExactWorlds.known(any) + RIM_BELOW || y + cell > any.maxY() + 1 - RIM_ABOVE;
    }

    private double flood(double[] from, double far) {
        int[] a = new int[3];
        int[] b = new int[3];
        for (int d = 0; d < 3; d++) {
            a[d] = Math.max(0, place(from[d], d));
            b[d] = Math.min(size[d] - 1, place(from[3 + d], d));
        }
        now = new int[1 << 16];
        next = new int[1 << 16];
        for (int i = a[0]; i <= b[0]; i++) for (int j = a[1]; j <= b[1]; j++) for (int k = a[2]; k <= b[2]; k++) if (state[at(i, j, k)] == UNSEEN) near(i, j, k);
        if (many == 0) return 0.0;
        double best = FAR;
        for (int steps = 0; many > 0; steps++) {
            double way = Math.max(0.0, (steps - 2) * cell * Math.min(Math.sqrt(0.5), THINNEST / (THINNEST + cell)));
            if (way > far || way >= best) return best;
            while (many > 0) {
                int own = now[--many];
                if (state[own] != UNSEEN) continue;
                state[own] = SEEN;
                int k = own % size[2];
                int j = own / size[2] % size[1];
                int i = own / size[2] / size[1];
                if (rim(i, j, k)) {
                    best = Math.min(best, Math.max(way, straight(i, k, from)));
                    continue;
                }
                if (j > 0) near(i, j - 1, k);
                if (j + 1 < size[1]) near(i, j + 1, k);
                if (i > 0) later(i - 1, j, k);
                if (i + 1 < size[0]) later(i + 1, j, k);
                if (k > 0) later(i, j, k - 1);
                if (k + 1 < size[2]) later(i, j, k + 1);
            }
            int[] swap = now;
            now = next;
            next = swap;
            many = after;
            after = 0;
        }
        return best;
    }

    private void near(int i, int j, int k) {
        int own = at(i, j, k);
        if (state[own] != UNSEEN) return;
        if (many == now.length) now = Arrays.copyOf(now, 2 * many);
        now[many++] = own;
    }

    private void later(int i, int j, int k) {
        int own = at(i, j, k);
        if (state[own] != UNSEEN) return;
        if (after == next.length) next = Arrays.copyOf(next, 2 * after);
        next[after++] = own;
    }

    private double straight(int i, int k, double[] from) {
        double[] apart = new double[3];
        for (int d = 0; d < 3; d += 2) {
            double at = (low[d] + (d == 0 ? i : k)) * cell;
            apart[d] = Math.max(0.0, Math.max(from[d] - at - cell, at - from[3 + d]));
        }
        return Math.hypot(apart[0], apart[2]);
    }
}

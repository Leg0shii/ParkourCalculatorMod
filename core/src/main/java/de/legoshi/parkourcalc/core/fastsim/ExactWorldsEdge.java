package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactWorldsEdge {

    static final double FAR = Double.POSITIVE_INFINITY;

    static final double[] CELLS = {0.5, 0.25};

    private static final long LARGEST = 48_000_000L;
    private static final double BODY = 1.5;
    private static final double CLOSE = 1.0e-5;
    private static final double TOUCH = 1.0e-9;
    private static final double TALL = 1.8;
    private static final double RIM = 1.0;
    private static final double RIM_BELOW = 2.0;
    private static final double RIM_ABOVE = 3.0;
    private static final int ROOM = 32;
    private static final double CORNER = Math.sqrt(0.5);

    private final FastWorld any;
    private final double cell;
    private final int[] low = new int[3];
    private final int[] size = new int[3];
    private final boolean[] wall;
    private int[] wanted;
    private int[] first;
    private int[] bottom;
    private int[] top;
    private int[] column;
    private int[] now = new int[1 << 12];
    private int[] next = new int[1 << 12];
    private int many;
    private boolean[] found;
    private int after;

    private ExactWorldsEdge(FastWorld any, double cell, double[] room) {
        this.any = any;
        this.cell = cell;
        for (int d = 0; d < 3; d++) {
            low[d] = (int) Math.floor(room[d] / cell) - 1;
            size[d] = (int) Math.floor(room[3 + d] / cell) + 2 - low[d];
        }
        wall = count(size) > LARGEST ? null : new boolean[(int) count(size)];
    }

    private static long count(int[] size) {
        return (long) size[0] * size[1] * size[2];
    }

    static double nearest(List<FastWorld> worlds, FastPlayer start, double far, double deepest, double highest, double cell) {
        return inside(worlds, start) ? 0.0 : nearest(worlds, at(start), far, deepest, highest, cell, null);
    }

    static double nearest(List<FastWorld> worlds, ProofSearch.Goal goal, double far, double deepest, double highest, double cell) {
        return nearest(worlds, at(goal), far, deepest, highest, cell, null);
    }

    static List<double[]> rims(List<FastWorld> worlds, FastPlayer start, double deepest, double highest, double cell) {
        return rims(worlds, at(start), deepest, highest, cell);
    }

    static List<double[]> rims(List<FastWorld> worlds, ProofSearch.Goal goal, double deepest, double highest, double cell) {
        return rims(worlds, at(goal), deepest, highest, cell);
    }

    private static List<double[]> rims(List<FastWorld> worlds, double[] from, double deepest, double highest, double cell) {
        FastWorld any = worlds.get(0);
        double[] room = room(any, from, FAR, deepest, highest);
        ExactWorldsEdge edge = new ExactWorldsEdge(any, cell, room);
        List<double[]> out = new ArrayList<double[]>();
        if (edge.wall == null) {
            out.add(new double[] {room[0], room[3], room[2], room[5]});
            return out;
        }
        edge.walls(worlds);
        edge.runs();
        edge.found = new boolean[edge.size[0] * edge.size[2]];
        if (edge.flood(from, FAR) == 0.0) {
            out.add(new double[] {room[0], room[3], room[2], room[5]});
            return out;
        }
        for (int i = 0; i < edge.size[0]; i++) {
            for (int k = 0; k < edge.size[2]; k++) {
                if (edge.found[i * edge.size[2] + k]) out.add(new double[] {(edge.low[0] + i - 1) * cell, (edge.low[0] + i + 2) * cell, (edge.low[2] + k - 1) * cell, (edge.low[2] + k + 2) * cell});
            }
        }
        return out;
    }

    private static double[] at(ProofSearch.Goal goal) {
        return new double[] {goal.minX, goal.y - goal.tolerance, goal.minZ, goal.maxX, goal.y + goal.tolerance, goal.maxZ};
    }

    private static double[] room(FastWorld any, double[] from, double far, double deepest, double highest) {
        return new double[] {
                Math.max(any.minX(), from[0] - far), Math.max(any.minY(), Math.min(deepest, from[1])), Math.max(any.minZ(), from[2] - far),
                Math.min(any.maxX() + 1, from[3] + far), Math.min(any.maxY() + 1, Math.max(highest, from[4])), Math.min(any.maxZ() + 1, from[5] + far)};
    }

    private static double[] at(FastPlayer p) {
        return new double[] {p.posX - CLOSE, p.posY, p.posZ - CLOSE, p.posX + CLOSE, p.posY, p.posZ + CLOSE};
    }

    static double between(List<FastWorld> worlds, FastPlayer start, FastPlayer end, double far, double deepest, double highest, double cell) {
        return inside(worlds, start) ? 0.0 : nearest(worlds, at(start), far, deepest, highest, cell, end);
    }

    private static boolean inside(List<FastWorld> worlds, FastPlayer p) {
        double[] body = {p.posX - ProofRuleLines.HALF + TOUCH, p.posY + TOUCH, p.posZ - ProofRuleLines.HALF + TOUCH, p.posX + ProofRuleLines.HALF - TOUCH, p.posY + TALL - TOUCH, p.posZ + ProofRuleLines.HALF - TOUCH};
        for (FastWorld world : worlds) {
            for (int x = ProofRules.floor(body[0]) - 1; x <= ProofRules.floor(body[3]) + 1; x++) {
                for (int y = ProofRules.floor(body[1]) - 1; y <= ProofRules.floor(body[4]); y++) {
                    for (int z = ProofRules.floor(body[2]) - 1; z <= ProofRules.floor(body[5]) + 1; z++) {
                        if (!world.contains(x, y, z)) continue;
                        BlockKind kind = world.at(x, y, z);
                        for (int q = 0; q < kind.boxCount; q++) {
                            double[] box = ProofRuleLines.box(kind, q, x, y, z);
                            if (box[0] < body[3] && box[3] > body[0] && box[1] < body[4] && box[4] > body[1] && box[2] < body[5] && box[5] > body[2]) return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static double nearest(List<FastWorld> worlds, double[] from, double far, double deepest, double highest, double cell, FastPlayer end) {
        FastWorld any = worlds.get(0);
        double[] room = room(any, from, far, deepest, highest);
        ExactWorldsEdge edge = new ExactWorldsEdge(any, cell, room);
        if (edge.wall == null) return 0.0;
        edge.walls(worlds);
        edge.runs();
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
                for (int k = first[2]; k <= last[2]; k++) wall[at(i, j, k)] = true;
            }
        }
    }

    private void runs() {
        first = new int[size[0] * size[2] + 1];
        bottom = new int[1 << 12];
        top = new int[1 << 12];
        column = new int[1 << 12];
        int runs = 0;
        for (int i = 0; i < size[0]; i++) {
            for (int k = 0; k < size[2]; k++) {
                first[i * size[2] + k] = runs;
                for (int j = 0; j < size[1]; j++) {
                    if (wall[at(i, j, k)]) continue;
                    if (runs == bottom.length) {
                        bottom = Arrays.copyOf(bottom, 2 * runs);
                        top = Arrays.copyOf(top, 2 * runs);
                        column = Arrays.copyOf(column, 2 * runs);
                    }
                    bottom[runs] = j;
                    while (j + 1 < size[1] && !wall[at(i, j + 1, k)]) j++;
                    top[runs] = j;
                    column[runs++] = i * size[2] + k;
                }
            }
        }
        first[size[0] * size[2]] = runs;
    }

    private boolean rim(int run) {
        int i = column[run] / size[2];
        int k = column[run] % size[2];
        if (wanted != null) return Math.abs(wanted[0] - i) + Math.abs(wanted[2] - k) <= 1 && bottom[run] <= wanted[1] + 1 && top[run] >= wanted[1] - 1;
        double x = (low[0] + i) * cell;
        double z = (low[2] + k) * cell;
        return x < any.minX() + RIM || x + cell > any.maxX() + 1 - RIM || z < any.minZ() + RIM || z + cell > any.maxZ() + 1 - RIM
                || (low[1] + bottom[run]) * cell < ExactWorlds.known(any) + RIM_BELOW || (low[1] + top[run] + 1) * cell > any.maxY() + 1 - RIM_ABOVE;
    }

    private double flood(double[] from, double far) {
        int[] a = new int[3];
        int[] b = new int[3];
        for (int d = 0; d < 3; d++) {
            a[d] = Math.max(0, place(from[d], d));
            b[d] = Math.min(size[d] - 1, place(from[3 + d], d));
        }
        boolean[] seen = new boolean[first[size[0] * size[2]]];
        for (int i = a[0]; i <= b[0]; i++) {
            for (int k = a[2]; k <= b[2]; k++) {
                for (int run = first[i * size[2] + k]; run < first[i * size[2] + k + 1]; run++) {
                    if (bottom[run] <= b[1] && top[run] >= a[1]) later(run, seen);
                }
            }
        }
        if (after == 0) return 0.0;
        int[] mark = new int[seen.length];
        double best = FAR;
        for (int steps = 0; after > 0; steps++) {
            int[] swap = now;
            now = next;
            next = swap;
            many = after;
            after = 0;
            double way = Math.max(0.0, (steps - 1) * cell * CORNER);
            if (way > far || way >= best && found == null) return best;
            for (int n = 0; n < many; n++) {
                int own = now[n];
                if (rim(own) && found != null) found[column[own]] = true;
                if (rim(own)) best = Math.min(best, Math.max(way, straight(column[own] / size[2], column[own] % size[2], from)));
                if (!rim(own) || found != null) around(own, seen, mark);
            }
        }
        return best;
    }

    private void around(int own, boolean[] seen, int[] mark) {
        int i = column[own] / size[2];
        int k = column[own] % size[2];
        int[] open = new int[ROOM];
        int left = 0;
        open[left++] = own;
        mark[own] = own + 1;
        while (left > 0) {
            int run = open[--left];
            later(run, seen);
            int x = column[run] / size[2];
            int z = column[run] % size[2];
            for (int side = 0; side < 4; side++) {
                int nx = x + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nz = z + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (Math.abs(nx - i) > 1 || Math.abs(nz - k) > 1 || nx < 0 || nz < 0 || nx >= size[0] || nz >= size[2]) continue;
                for (int other = first[nx * size[2] + nz]; other < first[nx * size[2] + nz + 1]; other++) {
                    if (mark[other] == own + 1 || bottom[other] > top[run] || top[other] < bottom[run]) continue;
                    mark[other] = own + 1;
                    if (left == open.length) open = Arrays.copyOf(open, 2 * left);
                    open[left++] = other;
                }
            }
        }
    }

    private void later(int run, boolean[] seen) {
        if (seen[run]) return;
        seen[run] = true;
        if (after == next.length) next = Arrays.copyOf(next, 2 * after);
        next[after++] = run;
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

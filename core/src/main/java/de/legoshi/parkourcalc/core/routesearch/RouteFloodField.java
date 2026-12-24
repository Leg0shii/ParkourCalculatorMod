package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class RouteFloodField {

    private static final int STRAIGHT = 5;
    private static final int SLANTED = 7;
    private static final int[] ACROSS = {1, -1, 0, 0, 1, 1, -1, -1};
    private static final int[] ALONG = {0, 0, 1, -1, 1, -1, 1, -1};
    private static final int FAR = Integer.MAX_VALUE;
    private static final double SIDE = 8.0;
    private static final int UNKNOWN = -1;
    private static final int CLEAR = 2;
    private static final int TIGHT = 10;
    private static final int LEAVES = 5;
    private static final int STRIDE = 4;

    private final PlanMap map;
    private final long[] free;
    private final int west;
    private final int low;
    private final int wide;
    private final int deep;
    private final int[] left;
    private final int[] ways;
    private final boolean[] tight;

    RouteFloodField(PlanMap map, double height, double[] to) {
        this.map = map;
        this.free = map.free(height, height + WindowScene.BODY);
        this.west = Math.max(0, map.column(to[0] - SIDE, 0.0));
        this.low = Math.max(0, map.row(to[2] - SIDE, 0.0));
        this.wide = Math.max(1, Math.min(map.words * 64 - 1, map.column(to[1] + SIDE, 0.0)) - west + 1);
        this.deep = Math.max(1, Math.min(map.rows - 1, map.row(to[3] + SIDE, 0.0)) - low + 1);
        this.left = new int[wide * deep];
        this.ways = new int[left.length];
        Arrays.fill(left, FAR);
        Arrays.fill(ways, UNKNOWN);
        this.tight = new boolean[left.length];
        shades();
        spread(to);
    }

    private boolean open(int x, int z) {
        int column = west + x;
        return x >= 0 && z >= 0 && x < wide && z < deep && (free[(low + z) * map.words + (column >> 6)] >>> column & 1L) != 0L;
    }

    private void shades() {
        boolean[] across = new boolean[left.length];
        for (int z = 0; z < deep; z++) {
            for (int x = 0; x < wide; x++) {
                if (!open(x, z)) {
                    Arrays.fill(across, z * wide + Math.max(0, x - CLEAR), z * wide + Math.min(wide - 1, x + CLEAR) + 1, true);
                }
            }
        }
        for (int z = 0; z < deep; z++) {
            for (int from = Math.max(0, z - CLEAR); from <= Math.min(deep - 1, z + CLEAR); from++) {
                for (int x = 0; x < wide; x++) {
                    tight[z * wide + x] |= across[from * wide + x];
                }
            }
        }
    }

    private void spread(double[] to) {
        int[][] rings = new int[SLANTED + TIGHT + 1][256];
        int[] sizes = new int[rings.length];
        int waiting = 0;
        for (int z = Math.max(0, map.row(to[2], 0.0) - low); z <= Math.min(deep - 1, map.row(to[3], 0.0) - low); z++) {
            for (int x = Math.max(0, map.column(to[0], 0.0) - west); x <= Math.min(wide - 1, map.column(to[1], 0.0) - west); x++) {
                if (open(x, z)) {
                    left[z * wide + x] = 0;
                    rings[0] = put(rings[0], sizes[0]++, z * wide + x);
                    waiting++;
                }
            }
        }
        for (int at = 0; waiting > 0; at++) {
            int ring = at % rings.length;
            for (int i = 0; i < sizes[ring]; i++) {
                int cell = rings[ring][i];
                waiting--;
                if (left[cell] != at) {
                    continue;
                }
                int x = cell % wide;
                int z = cell / wide;
                for (int side = 0; side < ACROSS.length; side++) {
                    int nx = x + ACROSS[side];
                    int nz = z + ALONG[side];
                    boolean open = open(nx, nz);
                    int cost = at + (side < 4 ? STRAIGHT : SLANTED) + (open && tight[nz * wide + nx] ? TIGHT : 0);
                    if (open && cost < left[nz * wide + nx]) {
                        left[nz * wide + nx] = cost;
                        int next = cost % rings.length;
                        rings[next] = put(rings[next], sizes[next]++, nz * wide + nx);
                        waiting++;
                    }
                }
            }
            sizes[ring] = 0;
        }
    }

    private static int[] put(int[] ring, int size, int cell) {
        int[] out = size < ring.length ? ring : Arrays.copyOf(ring, 2 * size);
        out[size] = cell;
        return out;
    }

    private int cell(double x, double z) {
        int column = map.column(x, 0.0) - west;
        int row = map.row(z, 0.0) - low;
        return column < 0 || row < 0 || column >= wide || row >= deep ? -1 : row * wide + column;
    }

    double left(double x, double z) {
        int cell = cell(x, z);
        return cell < 0 || left[cell] == FAR ? Double.POSITIVE_INFINITY : left[cell] / (double) (STRAIGHT * PlanMap.PER_BLOCK);
    }

    boolean way(double x, double z, double[] out) {
        int cell = cell(x, z);
        if (cell < 0 || left[cell] == FAR) {
            return false;
        }
        int way = ways[cell];
        if (way == UNKNOWN) {
            way = seen(cell);
            ways[cell] = way;
        }
        if (left[way] == 0) {
            return false;
        }
        out[0] = map.x(west + way % wide);
        out[1] = map.z(low + way / wide);
        return true;
    }

    private int seen(int from) {
        int at = from;
        int best = from;
        int steps = 0;
        while (left[at] > 0) {
            int next = at;
            for (int side = 0; side < ACROSS.length; side++) {
                int x = at % wide + ACROSS[side];
                int z = at / wide + ALONG[side];
                next = open(x, z) && left[z * wide + x] < left[next] ? z * wide + x : next;
            }
            boolean ends = next == at || left[next] == 0;
            at = next;
            if (ends || ++steps % STRIDE == 0) {
                if (!sees(from, at)) {
                    break;
                }
                best = at;
            }
            if (ends) {
                break;
            }
        }
        return best;
    }

    private boolean sees(int a, int b) {
        int dx = b % wide - a % wide;
        int dz = b / wide - a / wide;
        int steps = 2 * Math.max(Math.abs(dx), Math.abs(dz));
        for (int i = 1; i <= steps; i++) {
            int x = (int) Math.round(a % wide + dx * (double) i / steps);
            int z = (int) Math.round(a / wide + dz * (double) i / steps);
            if (!open(x, z) || tight[z * wide + x] && i > 2 * LEAVES && steps - i > 2 * LEAVES) {
                return false;
            }
        }
        return true;
    }
}

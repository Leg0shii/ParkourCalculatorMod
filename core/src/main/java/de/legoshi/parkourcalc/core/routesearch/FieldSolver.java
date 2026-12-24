package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.routesearch.BlockGrid.Kind;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Arrays;
import java.util.List;

final class FieldSolver {

    private static final int GROUNDED = DistanceField.GROUNDED;
    private static final int STATES = GROUNDED + 1;
    private static final int WALKED_OFF = DistanceField.WALKED_OFF;
    private static final double EPS = 1.0e-6;

    private static final byte OPEN = (byte) Kind.OPEN.ordinal();
    private static final byte SOLID = (byte) Kind.SOLID.ordinal();
    private static final byte WATER = (byte) Kind.WATER.ordinal();
    private static final byte CLIMB = (byte) Kind.CLIMB.ordinal();
    private static final byte STEP = (byte) Kind.STEP.ordinal();

    private static final int WET = 1;
    private static final int TOP = 2;
    static final int EDGE_WEST = 4;
    static final int EDGE_EAST = 8;
    static final int EDGE_NORTH = 16;
    static final int EDGE_SOUTH = 32;
    static final int TALL = 64;
    static final byte EDGE_ALL = (byte) (EDGE_WEST | EDGE_EAST | EDGE_NORTH | EDGE_SOUTH);
    private static final double JUMP_REACH = 1.2492;
    private static final double EDGE_REACH = 0.3 - 1.0e-4;

    private static final int PASSABLE = 1;
    private static final int HELD = 2;
    private static final int SWIM = 4;
    private static final int LADDER = 8;
    private static final int FOOTING = 16;
    private static final int LEDGE = 32;
    private static final int RAISED = 64;
    private static final int DRAIN = 256;
    private static final int STRAIGHT = 1 << 1 | 1 << 3 | 1 << 4 | 1 << 6;

    private final int sx;
    private final int sy;
    private final int sz;
    private final int x0;
    private final int y0;
    private final int z0;
    private final int layer;
    private final byte[] solidity;
    private final byte[] info;
    private final byte[] steps;
    private final byte[] airborne;
    private final byte[] support;
    private final float[] dist;
    private final int[] via;
    private final int[] offset;
    private final int[] wanted;
    private final int pad;
    private final float[] walkTo = new float[8];
    private final float[] swimTo = new float[8];
    private float[] driftTo;
    private boolean steep;
    private int drift;
    private int leap;
    private float fall;
    private float swim;
    private float climb;
    private float jump;
    private boolean settles;
    private long[] heap = new long[1 << 14];
    private int size;

    static byte edgesOf(List<AABB> boxes, int x, int y, int z) {
        if (boxes == null || boxes.isEmpty()) return EDGE_ALL;
        int e = 0;
        double top = Double.NEGATIVE_INFINITY;
        for (AABB b : boxes) if (b.max.y > top) top = b.max.y;
        if (top > y + JUMP_REACH) e |= TALL;
        for (AABB b : boxes) {
            if (b.max.y < y + 1 - EPS) continue;
            if (b.min.x - x < EDGE_REACH) e |= EDGE_WEST;
            if (x + 1 - b.max.x < EDGE_REACH) e |= EDGE_EAST;
            if (b.min.z - z < EDGE_REACH) e |= EDGE_NORTH;
            if (z + 1 - b.max.z < EDGE_REACH) e |= EDGE_SOUTH;
        }
        return (byte) e;
    }

    FieldSolver(byte[] kinds, byte[] edges, boolean headroom, byte[] support, float[] dist, int[] via, int x0, int y0, int z0, int sx, int sy, int sz) {
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        this.x0 = x0;
        this.y0 = y0;
        this.z0 = z0;
        this.layer = sx * sz;
        this.solidity = kinds;
        this.support = support;
        this.dist = dist;
        this.via = via;
        int cells = layer * sy;
        info = new byte[cells];
        steps = new byte[cells];
        airborne = new byte[cells];
        offset = new int[]{-sx - 1, -sx, -sx + 1, -1, 1, sx - 1, sx, sx + 1};
        pad = sx + 1;
        wanted = new int[cells + 2 * pad];
        classify(kinds, edges, headroom);
        for (int c = 0; c < cells; c++) wanted[c + pad] = (airborne[c] & 0xff) * 0x01010101;
    }

    private void classify(byte[] kinds, byte[] edges, boolean headroom) {
        int px = sx + 2;
        int pl = px * (sz + 2);
        byte[] k = new byte[pl * (sy + 3)];
        Arrays.fill(k, SOLID);
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                System.arraycopy(kinds, (y * sz + z) * sx, k, (y + 1) * pl + (z + 1) * px + 1, sx);
            }
        }
        byte[] reach = new byte[pl * (sy + 1)];
        Arrays.fill(reach, (byte) EDGE_ALL);
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                System.arraycopy(edges, (y * sz + z) * sx, reach, (y + 1) * pl + (z + 1) * px + 1, sx);
            }
        }
        byte[] marks = marks(k, reach, pl);
        byte[] pass = new byte[k.length];
        byte[] air = new byte[k.length];
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                standRow(k, marks, pass, air, headroom, (y * sz + z) * sx, (y + 1) * pl + (z + 1) * px + 1, px, pl);
            }
        }
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                stepRow(pass, (y * sz + z) * sx, (y + 1) * pl + (z + 1) * px + 1, px);
            }
        }
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                airRow(air, (y * sz + z) * sx, (y + 1) * pl + (z + 1) * px + 1, px);
            }
        }
    }

    private static byte[] marks(byte[] k, byte[] reach, int pl) {
        byte[] marks = new byte[reach.length];
        for (int p = 0; p < marks.length; p++) {
            byte own = k[p];
            int m = own == WATER || k[p + pl] == WATER || k[p + 2 * pl] == WATER ? WET : 0;
            if (own != OPEN && own != WATER && own != STEP && (own != CLIMB || k[p + pl] != CLIMB)) {
                m |= TOP | reach[p];
            }
            marks[p] = (byte) m;
        }
        return marks;
    }

    private void standRow(byte[] k, byte[] marks, byte[] pass, byte[] air, boolean headroom, int row, int at, int px, int pl) {
        int p = at;
        for (int c = row, end = row + sx; c < end; c++, p++) {
            byte feet = k[p];
            byte head = k[p + pl];
            int b = p - pl;
            boolean wet = ((marks[p] | marks[p + 1] | marks[p - 1] | marks[p + px] | marks[p - px]) & WET) != 0;
            int below = (marks[b] & TOP) != 0 ? marks[b] : 0;
            int east = edge(k, marks, headroom, p + 1, pl, EDGE_WEST);
            int west = edge(k, marks, headroom, p - 1, pl, EDGE_EAST);
            int south = edge(k, marks, headroom, p + px, pl, EDGE_NORTH);
            int north = edge(k, marks, headroom, p - px, pl, EDGE_SOUTH);
            boolean footing = feet == STEP || (below | east | west | south | north) != 0;
            boolean held = wet || feet == CLIMB || footing;
            support[c] = held ? (byte) 1 : (byte) 2;
            if (feet == SOLID || head == SOLID || head == STEP || feet == STEP && k[p + 2 * pl] == SOLID) {
                continue;
            }
            pass[p] = 1;
            if (!held) {
                air[p] = 1;
                info[c] = (byte) PASSABLE;
                continue;
            }
            int i = PASSABLE | HELD;
            if (wet) {
                i |= SWIM;
            }
            if (feet == CLIMB) {
                i |= LADDER;
            }
            if (footing) {
                byte under = k[b];
                boolean flat = feet == STEP || low(below) || low(east) || low(west) || low(south) || low(north);
                i |= FOOTING;
                if (!flat && !wet && feet != CLIMB) {
                    i |= RAISED;
                }
                if (feet != STEP && (under == OPEN || under == WATER || under == STEP)) {
                    i |= LEDGE;
                }
            }
            info[c] = (byte) i;
        }
    }

    private static int edge(byte[] k, byte[] marks, boolean headroom, int beside, int pl, int side) {
        int mark = marks[beside - pl];
        return (mark & side) != 0 && k[beside] != SOLID && (!headroom || k[beside + pl] != SOLID) ? mark : 0;
    }

    private void stepRow(byte[] pass, int row, int at, int px) {
        int p = at;
        for (int c = row, end = row + sx; c < end; c++, p++) {
            if (pass[p] == 0) {
                continue;
            }
            int n = p - px;
            int s = p + px;
            int north = pass[n];
            int south = pass[s];
            int west = pass[p - 1];
            int east = pass[p + 1];
            steps[c] = (byte) (north & west & pass[n - 1] | north << 1 | (north & east & pass[n + 1]) << 2
                    | west << 3 | east << 4
                    | (south & west & pass[s - 1]) << 5 | south << 6 | (south & east & pass[s + 1]) << 7);
        }
    }

    private void airRow(byte[] air, int row, int at, int px) {
        int p = at;
        for (int c = row, end = row + sx; c < end; c++, p++) {
            int n = p - px;
            int s = p + px;
            airborne[c] = (byte) (air[n - 1] | air[n] << 1 | air[n + 1] << 2 | air[p - 1] << 3 | air[p + 1] << 4
                    | air[s - 1] << 5 | air[s] << 6 | air[s + 1] << 7);
        }
    }

    private static boolean low(int mark) {
        return mark != 0 && (mark & TALL) == 0;
    }

    float solve(AABB goal, DistanceField.Costs costs, boolean steep) {
        seed(goal);
        price(costs, steep);
        float max = 0f;
        while (size > 0) {
            max = drain(max);
        }
        return max;
    }

    private void seed(AABB goal) {
        int cells = info.length;
        for (int c = 0; c < cells; c++) {
            if ((info[c] & PASSABLE) != 0 && inGoal(c, goal)) {
                seedCell(c);
            }
        }
    }

    private void seedCell(int c) {
        for (int b = 0; b < STATES; b++) {
            dist[c * STATES + b] = 0f;
            push(0f, c * STATES + b);
        }
    }

    private void price(DistanceField.Costs costs, boolean steeply) {
        steep = steeply;
        drift = Math.max(0, costs.drift);
        leap = steep ? WALKED_OFF : DistanceField.JUMPED;
        fall = (float) costs.fall;
        swim = (float) costs.swim;
        climb = (float) costs.climb;
        jump = (float) costs.jump;
        driftTo = new float[8 * (drift + 1)];
        for (int i = 0; i < 8; i++) {
            double len = i == 1 || i == 3 || i == 4 || i == 6 ? 1.0 : Math.sqrt(2.0);
            walkTo[i] = (float) (costs.walk * len);
            swimTo[i] = (float) (costs.swim * len);
            for (int k = 1; k <= drift; k++) driftTo[k * 8 + i] = (float) Math.max(costs.walk * len, k * costs.fall);
        }
        settles = drift * costs.fall <= costs.walk;
    }

    private float drain(float max) {
        for (int left = DRAIN; left > 0 && size > 0; left--) {
            long top = pop();
            int s = (int) top;
            float d = dist[s];
            if (Float.intBitsToFloat((int) (top >>> 32)) > d) continue;
            if (d > max) max = d;
            int c = s / STATES;
            int b = s - c * STATES;
            boolean held = (info[c] & HELD) != 0;
            if (held != (b == GROUNDED)) continue;
            if (c >= layer) {
                rise(s, d, c, b, held);
            }
            aside(s, d, c, b, held);
            if (c + layer < info.length) {
                sink(s, d, c, b, held);
            }
        }
        return max;
    }

    private void rise(int s, float d, int c, int b, boolean held) {
        int under = info[c - layer];
        if ((under & HELD) == 0) {
            return;
        }
        if ((info[c] & RAISED) != 0 && (under & RAISED) == 0 && solidity[c - layer] != STEP) {
            return;
        }
        int budget = (under & (SWIM | LADDER)) != 0 ? DistanceField.CLIMBED_OUT : leap;
        if (held || b == budget) {
            relax(s, d + ((under & SWIM) != 0 ? swim : (under & LADDER) != 0 ? climb : jump), (c - layer) * STATES + GROUNDED);
        }
    }

    private void aside(int s, float d, int c, int b, boolean held) {
        boolean raised = (info[c] & RAISED) != 0;
        int fresh = wanted[c + pad];
        int near = held ? (steep ? fresh : 0) | fresh >>> 8 | fresh >>> 16 | fresh >>> 24 : b < WALKED_OFF ? fresh >>> (b + 1) * 8 : 0;
        for (int m = steps[c] & 0xff & (~airborne[c] | near); m != 0; m &= m - 1) {
            int i = Integer.numberOfTrailingZeros(m);
            int from = c + offset[i];
            int kind = info[from];
            if ((kind & HELD) == 0) {
                if (raised) {
                    continue;
                }
                spread(s, d + walkTo[i], from, fresh, i, held ? steep ? 0 : 1 : b + 1, held ? WALKED_OFF : b + 1);
            } else if (held || b == ((kind & LEDGE) != 0 ? WALKED_OFF - 1 : WALKED_OFF)) {
                relax(s, d + ((kind & SWIM) != 0 ? swimTo[i] : walkTo[i]), from * STATES + GROUNDED);
            }
        }
    }

    private void sink(int s, float d, int c, int b, boolean held) {
        int open = steps[c] & 0xff;
        int above = c + layer;
        int lo = held ? 0 : b;
        int hi = held ? WALKED_OFF : b;
        int fresh = wanted[above + pad];
        int reach = drift > 0 && !steep ? open & among(fresh, lo, hi) : 0;
        if ((reach & 0x0f) != 0) {
            glide(s, d, above, fresh, reach & 0x0f, 8, lo, hi);
        }
        plunge(s, d, above, b, held);
        if ((reach & 0xf0) != 0) {
            glide(s, d, above, fresh, reach & 0xf0, 8, lo, hi);
        }
        if (drift >= 2) {
            deepen(s, d, above, open, b, held);
        }
    }

    private void plunge(int s, float d, int above, int b, boolean held) {
        int over = info[above];
        if ((over & HELD) != 0) {
            if ((over & FOOTING) == 0 && (held || b == WALKED_OFF)) {
                relax(s, d + ((over & SWIM) != 0 ? swim : fall), above * STATES + GROUNDED);
            }
        } else if ((over & PASSABLE) != 0) {
            int first = held ? 0 : steep ? b : b - 1;
            int last = held || b == WALKED_OFF ? WALKED_OFF : steep ? b : b - 1;
            for (int a = Math.max(0, first); a <= last; a++) {
                relax(s, d + fall, above * STATES + a);
            }
        }
    }

    private void deepen(int s, float d, int above, int open, int b, boolean held) {
        for (int k = 2; k <= drift; k++) {
            open &= steps[above];
            above += layer;
            if (open == 0) {
                break;
            }
            if (steep && k < drift) {
                continue;
            }
            int lo = held ? 0 : steep ? b : b - k + 1;
            int hi = held || b == WALKED_OFF ? WALKED_OFF : lo;
            if (hi < 0) {
                break;
            }
            if (lo < 0) {
                lo = 0;
            }
            int fresh = wanted[above + pad];
            int m = open & among(fresh, lo, hi);
            if (m != 0) {
                glide(s, d, above, fresh, m, k * 8, lo, hi);
            }
        }
    }

    private void glide(int s, float d, int above, int fresh, int sides, int row, int lo, int hi) {
        for (int m = sides; m != 0; m &= m - 1) {
            int i = Integer.numberOfTrailingZeros(m);
            spread(s, d + driftTo[row + i], above + offset[i], fresh, i, lo, hi);
        }
    }

    private static int among(int fresh, int lo, int hi) {
        int m = 0;
        for (int b = lo; b <= hi; b++) m |= fresh >>> b * 8;
        return m & 0xff;
    }

    private void spread(int to, float nd, int from, int fresh, int side, int lo, int hi) {
        boolean done = settles && (STRAIGHT >>> side & 1) != 0;
        for (int b = lo; b <= hi; b++) {
            if ((fresh >>> b * 8 + side & 1) == 0) continue;
            relax(to, nd, from * STATES + b);
            if (done) settle(from + pad, b * 8);
        }
    }

    private void settle(int at, int shift) {
        int[] w = wanted;
        w[at - sx - 1] &= ~(1 << shift + 7);
        w[at - sx] &= ~(1 << shift + 6);
        w[at - sx + 1] &= ~(1 << shift + 5);
        w[at - 1] &= ~(1 << shift + 4);
        w[at + 1] &= ~(1 << shift + 3);
        w[at + sx - 1] &= ~(1 << shift + 2);
        w[at + sx] &= ~(1 << shift + 1);
        w[at + sx + 1] &= ~(1 << shift);
    }

    private void relax(int to, float nd, int from) {
        if (nd < dist[from]) {
            dist[from] = nd;
            via[from] = to;
            push(nd, from);
        }
    }

    private void push(float key, int state) {
        if (size == heap.length) heap = Arrays.copyOf(heap, size * 2);
        long[] h = heap;
        long entry = (long) Float.floatToRawIntBits(key) << 32 | state;
        long bound = entry & 0xffffffff00000000L;
        int k = size++;
        while (k > 0) {
            int parent = (k - 1) >>> 1;
            long e = h[parent];
            if (bound >= (e & 0xffffffff00000000L)) break;
            h[k] = e;
            k = parent;
        }
        h[k] = entry;
    }

    private long pop() {
        long[] h = heap;
        long result = h[0];
        int n = --size;
        long x = h[n];
        long bound = x & 0xffffffff00000000L;
        int k = 0;
        int half = n >>> 1;
        while (k < half) {
            int child = (k << 1) + 1;
            long e = h[child];
            int right = child + 1;
            if (right < n && (e & 0xffffffff00000000L) > (h[right] & 0xffffffff00000000L)) e = h[child = right];
            if (bound <= (e & 0xffffffff00000000L)) break;
            h[k] = e;
            k = child;
        }
        h[k] = x;
        return result;
    }

    private boolean inGoal(int c, AABB goal) {
        int x = c % sx;
        int z = (c / sx) % sz;
        int y = c / layer;
        int wx = x0 + x;
        int wz = z0 + z;
        if (wx + 1 < goal.min.x + EPS || wx > goal.max.x - EPS) return false;
        if (wz + 1 < goal.min.z + EPS || wz > goal.max.z - EPS) return false;
        if (Double.isInfinite(goal.min.y) && Double.isInfinite(goal.max.y)) return (info[c] & HELD) != 0;
        int lo = Double.isInfinite(goal.min.y) ? 0 : feetCell(x, goal.min.y, z);
        int hi = Double.isInfinite(goal.max.y) ? sy - 1 : feetCell(x, goal.max.y, z);
        return y >= lo && y <= hi;
    }

    private int feetCell(int x, double feetY, int z) {
        int y = (int) Math.floor(feetY + EPS) - y0;
        return y < 0 || y >= sy || solidity[(y * sz + z) * sx + x] == SOLID ? y + 1 : y;
    }
}

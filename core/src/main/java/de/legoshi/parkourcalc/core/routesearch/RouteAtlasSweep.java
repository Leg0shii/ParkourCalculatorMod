package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class RouteAtlasSweep {

    private static final int WIDE = Integer.getInteger("pkc.atlas.sweepWide", 120);
    private static final boolean FIELDS = !"false".equals(System.getProperty("pkc.atlas.sweepFields"));
    private static final int WAYS = Integer.getInteger("pkc.atlas.sweepWays", 12);
    private static final double CELL = 0.1;
    private static final double SPEED_CELL = 0.03;
    private static final double SAME = 1.0e-6;
    private static final double SHIFT = 0.15;
    private static final double FASTER = 0.05;
    private static final double SHIFTS = 0.1;
    private static final double MORE = 2.5;
    private static final double BRUSHES = 0.01;
    private static final double SLIDE = 0.15;
    private static final double AHEAD = 4.9;
    private static final double LIKES = 0.02;
    private static final double CUT = 4.0;
    private static final double GRID = 0.1;
    private static final double AROUND = 2.0;
    private static final int MOST_CELLS = 40000;
    private static final double FASTEST = 0.36;
    private static final double FASTEST_JUMP = 0.62;
    private static final int[] LOOKS = {0, 1, 2, 3, 4, 5, 7, 9, 12, 16};
    private double lowX;
    private double lowZ;
    private int wide;
    private int deep;
    private float[][] ways;
    private float[][][] wider;

    private static final class State {
        double x;
        double z;
        double moveX;
        double moveZ;
        double cost;
        double rank;
        State before;
    }

    private final RouteOrderFlight flight;
    private final int from;
    private final int until;
    private final int[] next;
    private final double[] carry;
    private final double[] reach;

    RouteAtlasSweep(RouteOrderFlight flight, int from, int until) {
        this.flight = flight;
        this.from = from;
        this.until = until;
        this.next = new int[until + 1];
        this.carry = new double[until + 1];
        this.reach = new double[until + 1];
        next[until] = until;
        for (int t = until - 1; t >= from; t--) {
            next[t] = flight.stands(t + 1) != null || t + 1 == until ? t + 1 : next[t + 1];
        }
        for (int t = from; t < until; t++) {
            double drag = 1.0;
            for (int j = t; j < next[t]; j++) {
                carry[t] += drag;
                double pushed = 0.0;
                double part = 1.0;
                for (int i = j; i < next[t]; i++) {
                    pushed += part;
                    part *= flight.drag(i);
                }
                reach[t] += flight.push(j) * pushed;
                drag *= flight.drag(j);
            }
        }
    }

    private void fields(double x, double z) {
        double[] box = {x, x, z, z};
        for (int t = from + 1; t <= until; t++) {
            List<double[]> rects = flight.stands(t);
            double[] near = null;
            for (double[] r : rects == null ? Collections.<double[]>emptyList() : rects) {
                near = near == null || off(r, x, z) < off(near, x, z) ? r : near;
            }
            if (near != null) {
                spans(box, Math.max(near[0], Math.min(near[1], x)), Math.max(near[2], Math.min(near[3], z)));
            }
            if (!Double.isNaN(flight.halt(true, t))) {
                spans(box, flight.halt(true, t), z);
            }
            if (!Double.isNaN(flight.halt(false, t))) {
                spans(box, x, flight.halt(false, t));
            }
        }
        lowX = box[0] - AROUND;
        lowZ = box[2] - AROUND;
        wide = (int) Math.ceil((box[1] + AROUND - lowX) / GRID) + 1;
        deep = (int) Math.ceil((box[3] + AROUND - lowZ) / GRID) + 1;
        if (wide * (long) deep > MOST_CELLS) {
            return;
        }
        ways = new float[until + 1][];
        float[] after = null;
        for (int t = until; t >= from; t--) {
            float[] now = new float[wide * deep];
            if (after != null) {
                double fast = flight.slows(t) ? SLIDE : flight.push(t) > JUMPED ? FASTEST_JUMP : FASTEST;
                spreads(after, now, (int) Math.ceil(fast / GRID));
            }
            if (t > from) {
                misses(t, now);
            }
            ways[t] = now;
            after = now;
        }
        wider = new float[until + 1][LOOKS.length][];
        for (int t = from + 1; t <= until; t++) {
            double pushed = 0.0;
            double speed = 0.0;
            int done = 0;
            for (int i = 0; i < LOOKS.length && t + LOOKS[i] <= next[t]; i++) {
                for (; done < LOOKS[i]; done++) {
                    speed += flight.push(t + done);
                    pushed += speed;
                    speed *= flight.drag(t + done);
                }
                int far = (int) Math.ceil(pushed / GRID);
                wider[t][i] = far == 0 ? ways[t + LOOKS[i]] : new float[wide * deep];
                if (far > 0) {
                    spreads(ways[t + LOOKS[i]], wider[t][i], far);
                }
            }
        }
    }

    private static void spans(double[] box, double x, double z) {
        box[0] = Math.min(box[0], x);
        box[1] = Math.max(box[1], x);
        box[2] = Math.min(box[2], z);
        box[3] = Math.max(box[3], z);
    }

    private void spreads(float[] from, float[] to, int far) {
        float[] half = new float[from.length];
        float[] line = new float[Math.max(wide, deep)];
        int[] queue = new int[line.length];
        for (int k = 0; k < deep; k++) {
            least(from, half, k, deep, wide, far, line, queue);
        }
        for (int i = 0; i < wide; i++) {
            least(half, to, i * deep, 1, deep, far, line, queue);
        }
    }

    private static void least(float[] from, float[] to, int at, int step, int count, int far, float[] line, int[] queue) {
        for (int i = 0; i < count; i++) {
            line[i] = from[at + i * step];
        }
        int first = 0;
        int last = 0;
        int seen = 0;
        for (int i = 0; i < count; i++) {
            for (; seen < count && seen <= i + far; seen++) {
                while (last > first && line[queue[last - 1]] >= line[seen]) {
                    last--;
                }
                queue[last++] = seen;
            }
            while (queue[first] < i - far) {
                first++;
            }
            to[at + i * step] = line[queue[first]];
        }
    }

    private void misses(int t, float[] now) {
        List<double[]> rects = flight.stands(t);
        double wallX = flight.halt(true, t);
        double wallZ = flight.halt(false, t);
        double head = flight.high(t) - SAME;
        double feet = flight.low(t) + SAME;
        for (int i = 0; i < wide; i++) {
            double x = lowX + i * GRID;
            for (int k = 0; k < deep; k++) {
                double z = lowZ + k * GRID;
                double miss = 0.0;
                for (double[] b : blocks(i * deep + k, x, z)) {
                    if (b[4] < head && b[5] > feet) {
                        miss = Math.max(miss, Math.min(Math.min(x - b[0], b[1] - x), Math.min(z - b[2], b[3] - z)) - 0.5 * GRID);
                    }
                }
                miss += rects == null ? 0.0 : Math.max(0.0, off(rects, x, z) - 0.5 * GRID);
                miss += Double.isNaN(wallX) ? 0.0 : Math.max(0.0, Math.abs(x - wallX) - 0.5 * GRID);
                miss += Double.isNaN(wallZ) ? 0.0 : Math.max(0.0, Math.abs(z - wallZ) - 0.5 * GRID);
                now[i * deep + k] += (float) miss;
            }
        }
    }

    private List<double[]>[] near;

    @SuppressWarnings("unchecked")
    private List<double[]> blocks(int cell, double x, double z) {
        if (near == null) {
            near = new List[wide * deep];
        }
        if (near[cell] == null) {
            List<double[]> in = new ArrayList<double[]>();
            for (double[] b : flight.blocks(x, z)) {
                if (x > b[0] && x < b[1] && z > b[2] && z < b[3]) {
                    in.add(b);
                }
            }
            near[cell] = in.isEmpty() ? Collections.<double[]>emptyList() : in;
        }
        return near[cell];
    }

    private double way(float[] field, double x, double z) {
        int i = (int) Math.round((x - lowX) / GRID);
        int k = (int) Math.round((z - lowZ) / GRID);
        return i < 0 || k < 0 || i >= wide || k >= deep ? AROUND : field[i * deep + k];
    }

    private double looks(int t, State at) {
        double worst = 0.0;
        double moved = 0.0;
        double part = 1.0;
        int done = 0;
        for (int i = 0; i < LOOKS.length && wider[t][i] != null; i++) {
            for (; done < LOOKS[i]; done++) {
                moved += part;
                part *= flight.drag(t + done);
            }
            worst = Math.max(worst, way(wider[t][i], at.x + moved * at.moveX, at.z + moved * at.moveZ));
        }
        return worst;
    }

    private static final double JUMPED = 0.2;

    String costs(double[][] real, int offset) {
        StringBuilder out = new StringBuilder();
        fields(real[offset + from][0], real[offset + from][2]);
        double moveX = Double.NaN;
        double moveZ = Double.NaN;
        for (int t = from + 1; t <= until; t++) {
            double x = real[offset + t][0];
            double z = real[offset + t][2];
            double buried = buried(x, z, flight.high(t) - SAME, flight.low(t) + SAME);
            double alongX = flight.halt(true, t);
            double alongZ = flight.halt(false, t);
            double stands = flight.stands(t) == null ? 0.0 : off(flight.stands(t), x, z);
            double nextX = x - real[offset + t - 1][0];
            double nextZ = z - real[offset + t - 1][2];
            double push = Double.isNaN(moveX) ? 0.0 : Far.of(nextX - moveX, nextZ - moveZ) - flight.push(t - 1);
            out.append(String.format(java.util.Locale.ROOT, "%n   %d %.3f %.3f y %.2f for %.2f%s%s%s%s%s", offset + t, x, z, flight.low(t), real[offset + t][1], buried > 0.001 ? " IN " + buried : "", stands > 0.001 ? " OFF " + stands : "", Double.isNaN(alongX) ? "" : " wallx " + (alongX - x), Double.isNaN(alongZ) ? "" : " wallz " + (alongZ - z), push > 0.001 ? " PUSH " + push + " of " + flight.push(t - 1) + (flight.slows(t - 1) ? " slow" : "") : ""));
            moveX = nextX * flight.drag(t - 1);
            moveZ = nextZ * flight.drag(t - 1);
            State state = new State();
            state.x = x;
            state.z = z;
            state.moveX = moveX;
            state.moveZ = moveZ;
            out.append(ways == null ? " no fields" : String.format(java.util.Locale.ROOT, " way %.2f looks %.2f v %.3f %.3f next %d", way(ways[t], x, z), looks(t, state), moveX, moveZ, next[t]));
        }
        return out.toString();
    }

    double[][] run(double x, double z, double moveX, double moveZ, double wishX, double wishZ, int offset, int tick) {
        if (FIELDS) {
            fields(x, z);
        }
        State[] beam = new State[33];
        int count = 0;
        for (int i = 0; i < 33; i++) {
            State state = new State();
            double turn = 0.25 * Math.PI * (i - 1);
            double much = i > 16 ? MORE : 1.0;
            boolean shifts = i > 0 && (i - 1) % 16 < 8;
            double shift = shifts ? much * SHIFT : 0.0;
            double faster = i > 0 && !shifts ? much * FASTER : 0.0;
            state.x = x + shift * StrictMath.cos(turn);
            state.z = z + shift * StrictMath.sin(turn);
            state.moveX = moveX + faster * StrictMath.cos(turn);
            state.moveZ = moveZ + faster * StrictMath.sin(turn);
            state.cost = i == 0 ? 0.0 : much * SHIFTS;
            beam[count++] = state;
        }
        double[] alongX = new double[WAYS + 1];
        double[] alongZ = new double[WAYS + 1];
        for (int i = 0; i < WAYS; i++) {
            alongX[i] = StrictMath.cos(2.0 * Math.PI * i / WAYS);
            alongZ[i] = StrictMath.sin(2.0 * Math.PI * i / WAYS);
        }
        for (int t = from; t < until; t++) {
            State[] all = new State[count * (WAYS + 1)];
            int made = 0;
            for (int i = 0; i < count; i++) {
                for (int way = 0; way <= WAYS; way++) {
                    all[made++] = moved(beam[i], t, alongX[way], alongZ[way], wishX, wishZ);
                }
            }
            Arrays.sort(all, 0, made, (a, b) -> Double.compare(a.rank, b.rank));
            beam = new State[WIDE];
            count = 0;
            Set<Long> seen = new HashSet<Long>();
            for (int i = 0; i < made && count < WIDE && all[i].rank < all[0].rank + CUT; i++) {
                State state = all[i];
                long key = Math.round(state.x / CELL) * 73856093L ^ Math.round(state.z / CELL) * 19349663L << 1 ^ Math.round(state.moveX / SPEED_CELL) * 83492791L << 2 ^ Math.round(state.moveZ / SPEED_CELL) * 49979687L << 3;
                if (seen.add(key)) {
                    beam[count++] = state;
                }
            }
        }
        State best = beam[0];
        flight.swept = best.cost;
        double[][] out = new double[tick + 1][];
        if (Boolean.getBoolean("pkc.atlas.sweepNote")) {
            State a = best;
            StringBuilder text = new StringBuilder("  SWEPT");
            for (int t = until; t >= from; t--, a = a.before) {
                text.append(String.format(java.util.Locale.ROOT, "%n    s%d %.3f %.3f v %.3f %.3f cost %.3f", offset + t, a.x, a.z, a.moveX, a.moveZ, a.cost));
            }
            System.out.println(text);
        }
        for (int t = until; t > from; t--) {
            out[offset + t] = new double[]{best.x, best.z};
            best = best.before;
        }
        return out;
    }

    private State moved(State at, int t, double alongX, double alongZ, double wishX, double wishZ) {
        State out = new State();
        out.before = at;
        out.cost = at.cost;
        double moveX = at.moveX + flight.push(t) * alongX;
        double moveZ = at.moveZ + flight.push(t) * alongZ;
        if (flight.slows(t)) {
            moveX = Math.max(-SLIDE, Math.min(SLIDE, moveX));
            moveZ = Math.max(-SLIDE, Math.min(SLIDE, moveZ));
        }
        double x = at.x + moveX;
        double z = at.z + moveZ;
        int to = t + 1;
        double head = flight.high(to) - SAME;
        double feet = flight.low(to) + SAME;
        double[] block = inside(x, at.z, head, feet);
        if (block != null) {
            x = moveX > 0.0 ? Math.max(at.x, block[0]) : Math.min(at.x, block[1]);
            moveX = 0.0;
            out.cost += BRUSHES + buried(x, at.z, head, feet);
        }
        block = inside(x, z, head, feet);
        if (block != null) {
            z = moveZ > 0.0 ? Math.max(at.z, block[2]) : Math.min(at.z, block[3]);
            moveZ = 0.0;
            out.cost += BRUSHES + buried(x, z, head, feet);
        }
        double wall = to < until || !Double.isNaN(flight.halt(true, to)) ? flight.halt(true, to) : Double.NaN;
        if (!Double.isNaN(wall)) {
            out.cost += Math.abs(x - wall);
            x = wall;
            moveX = 0.0;
        }
        wall = flight.halt(false, to);
        if (!Double.isNaN(wall)) {
            out.cost += Math.abs(z - wall);
            z = wall;
            moveZ = 0.0;
        }
        List<double[]> rects = flight.stands(to);
        out.cost += rects == null ? 0.0 : off(rects, x, z);
        out.x = x;
        out.z = z;
        out.moveX = flight.drag(t) * moveX;
        out.moveZ = flight.drag(t) * moveZ;
        double ahead = 0.0;
        if (to < until && flight.stands(next[to]) != null) {
            ahead = Math.max(0.0, off(flight.stands(next[to]), x + carry[to] * out.moveX, z + carry[to] * out.moveZ) - reach[to]);
        }
        ahead = wider == null ? ahead : Math.max(ahead, looks(to, out));
        out.rank = out.cost + ahead - LIKES * (wishX * (x + AHEAD * out.moveX) + wishZ * (z + AHEAD * out.moveZ));
        return out;
    }

    private double buried(double x, double z, double head, double feet) {
        double[] block = inside(x, z, head, feet);
        return block == null ? 0.0 : Math.min(Math.min(x - block[0], block[1] - x), Math.min(z - block[2], block[3] - z));
    }

    private double[] inside(double x, double z, double head, double feet) {
        for (double[] b : flight.blocks(x, z)) {
            if (b[4] < head && b[5] > feet && x > b[0] + SAME && x < b[1] - SAME && z > b[2] + SAME && z < b[3] - SAME) {
                return b;
            }
        }
        return null;
    }

    private static double off(double[] r, double x, double z) {
        return Far.of(Math.max(0.0, Math.max(r[0] - x, x - r[1])), Math.max(0.0, Math.max(r[2] - z, z - r[3])));
    }

    private static double off(List<double[]> rects, double x, double z) {
        double best = Double.POSITIVE_INFINITY;
        for (double[] r : rects) {
            double alongX = Math.max(0.0, Math.max(r[0] - x, x - r[1]));
            double alongZ = Math.max(0.0, Math.max(r[2] - z, z - r[3]));
            double off = alongX == 0.0 ? alongZ : alongZ == 0.0 ? alongX : Math.sqrt(alongX * alongX + alongZ * alongZ);
            if (off < best) {
                best = off;
                if (off == 0.0) {
                    return 0.0;
                }
            }
        }
        return best;
    }
}

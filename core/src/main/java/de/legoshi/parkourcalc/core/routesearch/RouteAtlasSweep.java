package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class RouteAtlasSweep {

    private static final int WIDE = Integer.getInteger("pkc.atlas.sweepWide", 120);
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

    double[][] run(double x, double z, double moveX, double moveZ, double wishX, double wishZ, int offset, int tick) {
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

package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanCells {

    int low;
    int high;
    int west;
    int east;
    long[] bits;
    double speed;
    double spill;
    double height;
    PlanCells before;
    PlanDrift drift;

    PlanCells(int low, int high, int west, int east) {
        this.low = low;
        this.high = high;
        this.west = west;
        this.east = east;
        this.bits = new long[(high - low + 1) * (east - west + 1)];
    }

    private PlanCells(PlanCells o) {
        this.low = o.low;
        this.high = o.high;
        this.west = o.west;
        this.east = o.east;
        this.bits = o.bits;
    }

    int width() {
        return east - west + 1;
    }

    int row(int z) {
        return (z - low) * width() - west;
    }

    PlanCells copy() {
        PlanCells out = new PlanCells(low, high, west, east);
        System.arraycopy(bits, 0, out.bits, 0, bits.length);
        out.describe(this);
        return out;
    }

    PlanCells linked() {
        PlanCells out = new PlanCells(this);
        out.describe(this);
        return out;
    }

    boolean same(PlanCells o) {
        return low == o.low && high == o.high && west == o.west && east == o.east && speed == o.speed && spill == o.spill && height == o.height
                && PlanDrift.same(drift, o.drift) && Arrays.equals(bits, o.bits);
    }

    void describe(PlanCells o) {
        speed = o.speed;
        spill = o.spill;
        height = o.height;
        before = o.before;
        drift = o.drift;
    }

    int count() {
        int n = 0;
        for (long word : bits) {
            n += Long.bitCount(word);
        }
        return n;
    }

    void add(PlanCells o) {
        if (o.low < low || o.high > high || o.west < west || o.east > east) {
            PlanCells wide = new PlanCells(Math.min(low, o.low), Math.max(high, o.high), Math.min(west, o.west), Math.max(east, o.east));
            wide.join(this);
            low = wide.low;
            high = wide.high;
            west = wide.west;
            east = wide.east;
            bits = wide.bits;
        }
        join(o);
        speed = Math.max(speed, o.speed);
        spill = Math.max(spill, o.spill);
        drift = PlanDrift.joined(drift, o.drift);
    }

    private void join(PlanCells o) {
        for (int z = o.low; z <= o.high; z++) {
            int to = row(z);
            int from = o.row(z);
            for (int w = o.west; w <= o.east; w++) {
                bits[to + w] |= o.bits[from + w];
            }
        }
    }

    boolean inside(PlanCells o) {
        if (speed > o.speed + 1.0e-9 || speed == o.speed && spill > o.spill + 1.0e-9
                || !PlanDrift.covers(o.drift, drift) || low < o.low || high > o.high || west < o.west || east > o.east) {
            return false;
        }
        for (int z = low; z <= high; z++) {
            int here = row(z);
            int there = o.row(z);
            for (int w = west; w <= east; w++) {
                if ((bits[here + w] & ~o.bits[there + w]) != 0L) {
                    return false;
                }
            }
        }
        return true;
    }
}

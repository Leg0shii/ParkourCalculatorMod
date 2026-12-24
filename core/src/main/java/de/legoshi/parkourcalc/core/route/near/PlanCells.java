package de.legoshi.parkourcalc.core.route.near;

import java.util.Arrays;

public final class PlanCells {

    public int low;
    public int high;
    public int west;
    public int east;
    public long[] bits;
    public double speed;
    public double spill;
    double lag;
    public double height;
    PlanCells before;
    boolean leads;
    PlanDrift drift;

    public PlanCells(int low, int high, int west, int east) {
        this.low = low;
        this.high = high;
        this.west = west;
        this.east = east;
        this.bits = new long[size()];
    }

    PlanCells(int low, int high, int west, int east, int room) {
        this.low = low;
        this.high = high;
        this.west = west;
        this.east = east;
        this.bits = new long[room];
    }

    PlanCells(PlanCells of) {
        low = of.low;
        high = of.high;
        west = of.west;
        east = of.east;
        bits = of.bits;
        leads = true;
        describe(of);
    }

    public long at(int z, int w) {
        return z < low || z > high || w < west || w > east ? 0L : bits[row(z) + w];
    }

    public int width() {
        return east - west + 1;
    }

    public int size() {
        return (high - low + 1) * (east - west + 1);
    }

    public int row(int z) {
        return (z - low) * width() - west;
    }

    public PlanCells copy() {
        PlanCells out = new PlanCells(low, high, west, east);
        System.arraycopy(bits, 0, out.bits, 0, size());
        out.describe(this);
        return out;
    }

    void describe(PlanCells o) {
        speed = o.speed;
        spill = o.spill;
        lag = o.lag;
        height = o.height;
        before = o.before;
        drift = o.drift;
    }

    int hash() {
        return Arrays.asList(low, high, west, east, speed, spill, lag, drift, mixed()).hashCode();
    }

    private int mixed() {
        int out = 1;
        for (int i = 0, size = size(); i < size; i++) {
            out = 31 * out + (int) (bits[i] ^ bits[i] >>> 32);
        }
        return out;
    }

    boolean alike(PlanCells o) {
        if (low != o.low || high != o.high || west != o.west || east != o.east) {
            return false;
        }
        for (int i = 0, size = size(); i < size; i++) {
            if (bits[i] != o.bits[i]) {
                return false;
            }
        }
        return true;
    }

    boolean same(PlanCells o) {
        return this == o || speed == o.speed && spill == o.spill && lag == o.lag && drift == o.drift && alike(o);
    }

    public int count() {
        int n = 0;
        for (int i = 0, size = size(); i < size; i++) {
            n += Long.bitCount(bits[i]);
        }
        return n;
    }

    public boolean meets(PlanCells o) {
        for (int z = Math.max(low, o.low); z <= Math.min(high, o.high); z++) {
            int here = row(z);
            int there = o.row(z);
            for (int w = Math.max(west, o.west); w <= Math.min(east, o.east); w++) {
                if ((bits[here + w] & o.bits[there + w]) != 0L) {
                    return true;
                }
            }
        }
        return false;
    }

    public void add(PlanCells o) {
        add(o, null);
    }

    void add(PlanCells o, PlanRoom room) {
        if (o.low < low || o.high > high || o.west < west || o.east > east) {
            widen(Math.min(low, o.low), Math.max(high, o.high), Math.min(west, o.west), Math.max(east, o.east), room);
        }
        join(o);
        speed = Math.max(speed, o.speed);
        spill = Math.max(spill, o.spill);
        lag = Math.max(lag, o.lag);
        drift = PlanDrift.joined(drift, o.drift);
    }

    private void widen(int toLow, int toHigh, int toWest, int toEast, PlanRoom room) {
        PlanCells wide = room == null ? new PlanCells(toLow, toHigh, toWest, toEast) : room.empty(toLow, toHigh, toWest, toEast);
        wide.join(this);
        long[] was = bits;
        low = toLow;
        high = toHigh;
        west = toWest;
        east = toEast;
        bits = wide.bits;
        if (room != null) {
            wide.bits = was;
            room.back(wide);
        }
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

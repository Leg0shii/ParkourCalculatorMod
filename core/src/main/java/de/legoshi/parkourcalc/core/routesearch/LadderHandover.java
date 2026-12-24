package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

final class LadderHandover {

    private static final double LEAVES = 0.002;
    private static final double SAME = 1.0e-7;

    private LadderHandover() {
    }

    static FastPlayer[] moved(FastPlayer[] trace, int shift) {
        for (int t = 1; t + 1 < trace.length; t++) {
            for (int a = 0; a < 2; a++) {
                if (held(trace[t], a) && !held(trace[t], 1 - a) && held(trace[t + 1], 1 - a)) {
                    return moved(trace, t, t + shift, a);
                }
            }
        }
        return null;
    }

    private static FastPlayer[] moved(FastPlayer[] trace, int from, int to, int first) {
        int start = from;
        while (start > 0 && Math.abs(at(trace[start], first) - at(trace[from], first)) < SAME) {
            start--;
        }
        int end = from;
        while (end + 1 < trace.length && RouteTrend.climbs(trace[end + 1])) {
            end++;
        }
        if (to <= start + 1 || to >= end) {
            return null;
        }
        int next = 1 - first;
        double near = at(trace[from], first);
        double far = at(trace[from + 1], next);
        double away = Math.signum(at(trace[start], first) - near);
        FastPlayer[] out = new FastPlayer[trace.length];
        for (int t = 0; t < trace.length; t++) {
            out[t] = trace[t].copy();
        }
        boolean changed = to != from;
        for (int t = from; t < to; t++) {
            double share = (t - from + 1.0) / (to - from + 1.0);
            put(out[t + 1], first, near, 0.0);
            put(out[t + 1], next, at(trace[from], next) + share * (far - at(trace[from], next)), speed(trace[from], next));
        }
        for (int t = to; t < end; t++) {
            if (held(trace[t + 1], first)) {
                put(out[t + 1], first, near + away * LEAVES * (t - to + 1), away * LEAVES);
                changed = true;
            }
            put(out[t + 1], next, far, 0.0);
        }
        return changed ? out : null;
    }

    private static boolean held(FastPlayer p, int axis) {
        return RouteTrend.climbs(p) && speed(p, axis) == 0.0;
    }

    private static double at(FastPlayer p, int axis) {
        return axis == 0 ? p.posX : p.posZ;
    }

    private static double speed(FastPlayer p, int axis) {
        return axis == 0 ? p.motionX : p.motionZ;
    }

    private static void put(FastPlayer p, int axis, double at, double speed) {
        if (axis == 0) {
            p.minX += at - p.posX;
            p.maxX += at - p.posX;
            p.posX = at;
            p.motionX = speed;
        } else {
            p.minZ += at - p.posZ;
            p.maxZ += at - p.posZ;
            p.posZ = at;
            p.motionZ = speed;
        }
    }
}

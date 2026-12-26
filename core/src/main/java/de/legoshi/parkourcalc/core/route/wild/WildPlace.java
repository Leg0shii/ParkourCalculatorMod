package de.legoshi.parkourcalc.core.route.wild;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Arrays;

final class WildPlace {

    private static final int SIDES = 16;
    private static final double STILL = 0.03;
    private static final double FAST = 0.13;
    private static final double COASTS = 7.0;
    private static final double GAINS = 0.002;
    private static final double[] X = new double[SIDES];
    private static final double[] Z = new double[SIDES];

    static {
        for (int i = 0; i < SIDES; i++) {
            X[i] = Math.cos(i * 2.0 * Math.PI / SIDES);
            Z[i] = Math.sin(i * 2.0 * Math.PI / SIDES);
        }
    }

    int tries;
    private final WildArrival[] soonest = new WildArrival[17];
    private final WildArrival[] furthest = new WildArrival[SIDES];

    static long of(FastPlayer p) {
        long height = (long) Math.floor(p.posY * 16.0 + 0.5) + 0x8000L;
        long kind = p.onGround ? 1L : p.inWater ? 2L : 3L;
        return ((long) Math.floor(p.posX) & 0xFFFFFL) << 42 | ((long) Math.floor(p.posZ) & 0xFFFFFL) << 22 | (height & 0xFFFFFL) << 2 | kind;
    }

    boolean wants(FastPlayer p, int tick) {
        WildArrival same = soonest[way(p)];
        if (same == null || same.tick > tick) {
            return true;
        }
        for (int i = 0; p.onGround && i < SIDES; i++) {
            if (reaches(furthest[i], p, i)) {
                return true;
            }
        }
        return false;
    }

    void put(WildArrival next) {
        FastPlayer p = next.player;
        next.place = this;
        int way = way(p);
        WildArrival[] old = new WildArrival[SIDES + 1];
        if (soonest[way] == null || soonest[way].tick > next.tick) {
            old[SIDES] = soonest[way];
            soonest[way] = next;
        }
        for (int i = 0; p.onGround && i < SIDES; i++) {
            if (reaches(furthest[i], p, i)) {
                old[i] = furthest[i];
                furthest[i] = next;
            }
        }
        for (WildArrival one : old) {
            if (one != null && Arrays.stream(soonest).noneMatch(kept -> kept == one) && Arrays.stream(furthest).noneMatch(kept -> kept == one)) {
                one.dropped = true;
            }
        }
    }

    private static boolean reaches(WildArrival known, FastPlayer p, int side) {
        return known == null || reach(known.player, side) < reach(p, side) - GAINS;
    }

    private static double reach(FastPlayer p, int side) {
        return (p.posX + COASTS * p.motionX) * X[side] + (p.posZ + COASTS * p.motionZ) * Z[side];
    }

    private static int way(FastPlayer p) {
        double speed = Math.hypot(p.motionX, p.motionZ);
        if (speed < STILL) {
            return 0;
        }
        int side = (int) Math.floor((Math.atan2(p.motionZ, p.motionX) / Math.PI + 1.0) * 4.0 + 0.5) & 7;
        return 1 + side + (speed > FAST ? 8 : 0);
    }
}

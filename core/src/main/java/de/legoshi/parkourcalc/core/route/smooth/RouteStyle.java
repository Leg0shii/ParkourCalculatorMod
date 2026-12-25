package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;

public final class RouteStyle {

    public static final double SQUARE = 0.0004;
    public static final double JERK = 0.0008;
    public static final double CHANGE = 0.02;
    public static final double TRAVEL = 0.002;
    public static final double HEAVY = 30.0;
    public static final double HEAVY_WORTH = 0.03;
    public static final double MOST = 60.0;
    public static final double MOST_WORTH = 0.1;
    private static final double SEEN = 0.3;
    private static final double START = 0.6;
    private static final double BACK = 1.5;
    private static final double BACK_FULL = 20.0;
    private static final double LEAD_TICKS = 3.0;
    private static final int PAUSE = 6;
    private static final int REST = 12;
    private static final double FLICK_LEAST = 30.0;
    private static final double FLICK_MOST = 54.0;
    private static final double FLICK_OFF = 12.0;
    private static final double FLICK_CALM = 15.0;
    private static final double FLICK_FULL = 43.0;
    private static final double STRAIGHT = 14.0;
    private static final int STRAIGHT_TICKS = 8;
    private static final double BENT = 10.0;
    private static final double BENT_OFF = 0.1;
    private static final double BENT_SIZE = 0.02;
    static final int AHEAD = 9;
    static final double AWAY = 52.0;
    static final double AWAY_WORTH = 0.003;
    private static final double GOES = 0.5;
    private static final double DRIVE = 0.35;
    private static final double SIDE = 0.08;
    private static final double OTHER_SIDE = 0.35;
    private static final double OTHER_SIDE_SOON = 0.9;
    private static final int SIDE_SOON = 4;
    private static final int FORWARD = FastMovement.W | FastMovement.S;
    private static final int SIDES = FastMovement.A | FastMovement.D;

    private RouteStyle() {
    }

    static double wrap(double v) {
        return v - 360.0 * Math.floor((v + 180.0) / 360.0);
    }

    static double whole(FastPlayer origin, float[] yaws, int[] keys, FastPlayer[] played) {
        double[] facing = new double[yaws.length];
        double[][] place = new double[2][yaws.length + 1];
        for (int t = 0; t <= yaws.length; t++) {
            if (t < yaws.length) {
                facing[t] = yaws[t];
            }
            place[0][t] = played[t].posX;
            place[1][t] = played[t].posZ;
        }
        return cost(origin.yaw, origin.turnRate, facing, keys, place, null);
    }

    static double near(double from, double lead, double[] yaw, int[] keys, double[][] place, double[] bent) {
        return cost(from, lead, yaw, keys, place, bent);
    }

    private static double cost(double from, double lead, double[] yaw, int[] keys, double[][] place, double[] bent) {
        int n = yaw.length;
        double[] turn = new double[n];
        double before = from;
        for (int t = 0; t < n; t++) {
            turn[t] = wrap(yaw[t] - before);
            before = yaw[t];
        }
        double out = drive(keys, n) + away(yaw, place);
        boolean[] flick = new boolean[n + 1];
        for (int t = 0; t + 1 < n; t++) {
            if (flicks(lead, turn, keys, t) && bend(place, t) < STRAIGHT + (bent == null ? 0.0 : BENT)) {
                flick[t] = true;
                flick[t + 1] = true;
                double weaker = Math.min(Math.abs(turn[t]), Math.abs(turn[t + 1]));
                out += 0.4 + Math.max(0.0, FLICK_FULL - weaker) * 0.12 + Math.abs(turn[t] + turn[t + 1]) * 0.05;
                if (bent != null) {
                    bent[0] += Math.max(0.0, bent(place, t));
                }
            }
        }
        for (int t = 0; t < n; t++) {
            turn[t] = flick[t] ? 0.0 : turn[t];
        }
        out += RouteWobble.price(turn);
        boolean led = Math.abs(lead) > SEEN;
        double way = led ? Math.signum(lead) : 0.0;
        double mass = led ? LEAD_TICKS * Math.abs(lead) : 0.0;
        double massBefore = 0.0;
        int rest = 0;
        int last = led ? -1 : 0;
        for (int t = 0; t < n; t++) {
            double d = turn[t];
            double size = Math.abs(d);
            out += SQUARE * d * d + TRAVEL * size + HEAVY_WORTH * Math.max(0.0, size - HEAVY) + MOST_WORTH * Math.max(0.0, size - MOST);
            if ((t > 0 || led) && !flick[t] && (t == 0 || !flick[t - 1])) {
                double change = d - (t == 0 ? lead : turn[t - 1]);
                out += JERK * change * change + CHANGE * Math.abs(change);
            }
            if (size <= SEEN) {
                continue;
            }
            double sign = Math.signum(d);
            if (way == 0.0 || sign != way || t - last > PAUSE) {
                out += START + back(massBefore, mass, rest);
                massBefore = way != 0.0 && sign != way ? mass : 0.0;
                rest = t - last - 1;
                mass = 0.0;
            }
            mass += size;
            way = sign;
            last = t;
        }
        out += back(massBefore, mass, rest);
        return out;
    }

    private static double back(double before, double after, int rest) {
        return BACK * Math.max(0.0, 1.0 - rest / (double) REST) * Math.min(1.0, Math.min(before, after) / BACK_FULL);
    }

    private static boolean flicks(double lead, double[] turn, int[] keys, int t) {
        double out = Math.abs(turn[t]);
        double back = Math.abs(turn[t + 1]);
        return (keys[t] & FastMovement.JUMP) != 0 && turn[t] * turn[t + 1] < 0.0 && Math.min(out, back) >= FLICK_LEAST && Math.max(out, back) <= FLICK_MOST
                && Math.abs(turn[t] + turn[t + 1]) <= FLICK_OFF && Math.abs(t == 0 ? lead : turn[t - 1]) <= FLICK_CALM
                && (t + 2 >= turn.length || Math.abs(turn[t + 2]) <= FLICK_CALM);
    }

    static boolean straightens(double[][] place, int t) {
        return bend(place, t) < STRAIGHT + BENT;
    }

    static double bent(double[][] place, int t) {
        return (bend(place, t) - STRAIGHT + BENT_OFF) * BENT_SIZE;
    }

    static int[] bends(int n, int t) {
        int from = Math.max(0, t - STRAIGHT_TICKS);
        int to = Math.min(n, t + STRAIGHT_TICKS + 1);
        return t - from < 4 || to - t < 4 ? null : new int[]{from, t, to};
    }

    static double[][] leans(double[][] place, int[] at) {
        double[][] out = new double[2][3];
        double[] way = new double[2];
        for (int leg = 0; leg < 2; leg++) {
            double x = place[0][at[leg + 1]] - place[0][at[leg]];
            double z = place[1][at[leg + 1]] - place[1][at[leg]];
            double by = (leg == 0 ? -1.0 : 1.0) * Angles.deg(BENT_SIZE) / Math.max(1.0e-6, x * x + z * z);
            way[leg] = Math.atan2(z, x);
            out[0][leg + 1] -= by * z;
            out[0][leg] += by * z;
            out[1][leg + 1] += by * x;
            out[1][leg] -= by * x;
        }
        double sign = Math.signum(wrap(Angles.deg(way[1] - way[0])));
        for (int k = 0; k < 3; k++) {
            out[0][k] *= sign;
            out[1][k] *= sign;
        }
        return out;
    }

    private static double bend(double[][] place, int t) {
        int[] at = bends(place[0].length - 1, t);
        if (at == null) {
            return 0.0;
        }
        int from = at[0];
        int to = at[2];
        double came = Math.atan2(place[1][t] - place[1][from], place[0][t] - place[0][from]);
        double goes = Math.atan2(place[1][to] - place[1][t], place[0][to] - place[0][t]);
        return Math.abs(wrap(Angles.deg(goes - came)));
    }

    static double heading(double[][] place, int t) {
        int to = Math.min(place[0].length - 1, t + AHEAD);
        int from = Math.max(0, t - 1);
        double x = place[0][to] - place[0][from];
        double z = place[1][to] - place[1][from];
        return Far.of(x, z) > GOES ? Angles.deg(Math.atan2(-x, z)) : Double.NaN;
    }

    private static double away(double[] yaw, double[][] place) {
        double out = 0.0;
        for (int t = 0; t < yaw.length; t++) {
            double goes = heading(place, t);
            if (!Double.isNaN(goes)) {
                out += AWAY_WORTH * Math.max(0.0, Math.abs(wrap(yaw[t] - goes)) - AWAY);
            }
        }
        return out;
    }

    public static double switches(int before, int now) {
        double out = (now & FORWARD) != (before & FORWARD) ? DRIVE : 0.0;
        int side = now & SIDES;
        int was = before & SIDES;
        return out + (side == was ? 0.0 : SIDE) + (side != 0 && was != 0 && side != was ? OTHER_SIDE_SOON : 0.0);
    }

    private static double drive(int[] keys, int n) {
        double out = 0.0;
        int side = 0;
        int at = 0;
        for (int t = 1; t < n; t++) {
            out += (keys[t] & FORWARD) != (keys[t - 1] & FORWARD) ? DRIVE : 0.0;
            int now = keys[t] & SIDES;
            out += now != (keys[t - 1] & SIDES) ? SIDE : 0.0;
            if (now != 0) {
                if (side != 0 && now != side) {
                    out += t - at < SIDE_SOON ? OTHER_SIDE_SOON : OTHER_SIDE;
                }
                side = now;
                at = t;
            }
        }
        return out;
    }
}

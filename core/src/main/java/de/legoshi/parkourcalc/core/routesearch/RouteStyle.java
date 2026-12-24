package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

public final class RouteStyle {

    public static final boolean ON = Boolean.parseBoolean(System.getProperty("pkc.route.style", "false"));
    public static final double SQUARE = 0.0004;
    public static final double JERK = 0.0008;
    public static final double CHANGE = 0.02;
    public static final double TRAVEL = 0.002;
    public static final double HEAVY = 30.0;
    public static final double HEAVY_WORTH = 0.03;
    public static final double MOST = 60.0;
    public static final double MOST_WORTH = 0.1;
    private static final double WATCHED = Double.parseDouble(System.getProperty("pkc.route.styleWatch", "0.3"));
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
    static final int AHEAD = 9;
    static final double AWAY = 52.0;
    static final double AWAY_WORTH = 0.003;
    private static final double GOES = 0.5;
    private static final double DRIVE = 0.35;
    private static final double SIDE = 0.08;
    private static final double OTHER_SIDE = 0.35;
    private static final double OTHER_SIDE_SOON = 0.9;
    private static final int SIDE_SOON = 4;
    private static final double SOON = Double.parseDouble(System.getProperty("pkc.route.styleSoon", "0"));
    private static final int SOON_REST = 7;
    private static final double SNAP_LEAST = 15.0;
    private static final double SNAP_FULL = 30.0;
    private static final int FORWARD = FastMovement.W | FastMovement.S;
    private static final int SIDES = FastMovement.A | FastMovement.D;

    private RouteStyle() {
    }

    private static double restless(double[] turns) {
        return RouteStill.price(turns) + (WATCHED > 0.0 ? WATCHED * EvenTurn.watch(turns) : 0.0);
    }

    static double whole(FastPlayer origin, float[] yaws, int[] keys, FastPlayer[] played) {
        return cost(origin, yaws, keys, played, true);
    }

    static double cost(FastPlayer origin, float[] yaws, int[] keys, FastPlayer[] played) {
        return cost(origin, yaws, keys, played, false);
    }

    private static double cost(FastPlayer origin, float[] yaws, int[] keys, FastPlayer[] played, boolean whole) {
        double[] facing = new double[yaws.length];
        double[][] place = new double[2][yaws.length + 1];
        for (int t = 0; t <= yaws.length; t++) {
            if (t < yaws.length) {
                facing[t] = yaws[t];
            }
            place[0][t] = played[t].posX;
            place[1][t] = played[t].posZ;
        }
        return cost(origin.yaw, origin.turnRate, facing, keys, place, whole);
    }

    public static double cost(double from, double lead, double[] yaw, int[] keys, double[][] place) {
        return cost(from, lead, yaw, keys, place, false);
    }

    static double whole(double from, double lead, double[] yaw, int[] keys, double[][] place) {
        return cost(from, lead, yaw, keys, place, true);
    }

    private static double cost(double from, double lead, double[] yaw, int[] keys, double[][] place, boolean whole) {
        int n = yaw.length;
        double[] turn = new double[n];
        double before = from;
        for (int t = 0; t < n; t++) {
            turn[t] = PlanCalm.wrap(yaw[t] - before);
            before = yaw[t];
        }
        double out = drive(keys, n) + away(yaw, place);
        boolean[] flick = new boolean[n + 1];
        for (int t = 0; t + 1 < n; t++) {
            if (flicks(lead, turn, keys, place, t)) {
                flick[t] = true;
                flick[t + 1] = true;
                double weaker = Math.min(Math.abs(turn[t]), Math.abs(turn[t + 1]));
                out += 0.4 + Math.max(0.0, FLICK_FULL - weaker) * 0.12 + Math.abs(turn[t] + turn[t + 1]) * 0.05;
            }
        }
        for (int t = 0; t < n; t++) {
            turn[t] = flick[t] ? 0.0 : turn[t];
        }
        out += SOON > 0.0 ? SOON * soon(lead, turn, flick) : 0.0;
        out += whole ? restless(turn) : 0.0;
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

    static double soon(double lead, double[] turn, boolean[] flick) {
        double out = 0.0;
        double before = snap(lead);
        boolean flicked = false;
        int ended = -1;
        double now = 0.0;
        int began = 0;
        for (int t = 0; t <= turn.length; t++) {
            boolean flicks = t < turn.length && flick[t];
            double size = t == turn.length || flicks ? 0.0 : snap(turn[t]);
            if (size > 0.0) {
                began = now > 0.0 ? began : t;
                now = Math.max(now, size);
                continue;
            }
            if (now > 0.0) {
                out += Math.min(before, now) * near(began - ended - 1);
                before = now;
                ended = t - 1;
                now = 0.0;
                flicked = false;
            }
            if (flicks) {
                out += flicked || t > 0 && flick[t - 1] ? 0.0 : before * near(t - ended - 1);
                before = 1.0;
                ended = t;
                flicked = true;
            }
        }
        return out;
    }

    private static double snap(double turn) {
        return Math.max(0.0, Math.min(1.0, (Math.abs(turn) - SNAP_LEAST) / (SNAP_FULL - SNAP_LEAST)));
    }

    private static double near(int rest) {
        return rest <= 0 ? 0.0 : Math.max(0.0, 1.0 - (rest - 1) / (SOON_REST - 1.0));
    }

    private static double back(double before, double after, int rest) {
        return BACK * Math.max(0.0, 1.0 - rest / (double) REST) * Math.min(1.0, Math.min(before, after) / BACK_FULL);
    }

    static boolean flicks(double lead, double[] turn, int[] keys, double[][] place, int t) {
        double out = Math.abs(turn[t]);
        double back = Math.abs(turn[t + 1]);
        return (keys[t] & FastMovement.JUMP) != 0 && turn[t] * turn[t + 1] < 0.0 && Math.min(out, back) >= FLICK_LEAST && Math.max(out, back) <= FLICK_MOST
                && Math.abs(turn[t] + turn[t + 1]) <= FLICK_OFF && Math.abs(t == 0 ? lead : turn[t - 1]) <= FLICK_CALM
                && (t + 2 >= turn.length || Math.abs(turn[t + 2]) <= FLICK_CALM) && straight(place, t);
    }

    static boolean straight(double[][] place, int t) {
        int n = place[0].length - 1;
        int from = Math.max(0, t - STRAIGHT_TICKS);
        int to = Math.min(n, t + STRAIGHT_TICKS + 1);
        if (t - from < 4 || to - t < 4) {
            return true;
        }
        double came = Math.atan2(place[1][t] - place[1][from], place[0][t] - place[0][from]);
        double goes = Math.atan2(place[1][to] - place[1][t], place[0][to] - place[0][t]);
        return Math.abs(PlanCalm.wrap(Angles.deg(goes - came))) < STRAIGHT;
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
                out += AWAY_WORTH * Math.max(0.0, Math.abs(PlanCalm.wrap(yaw[t] - goes)) - AWAY);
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

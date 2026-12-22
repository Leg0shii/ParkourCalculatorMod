package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;

final class RouteOrderExact {

    private static final int ROUNDS = 60;
    private static final double LET_GO = 0.3;
    private static final double SAME_HEIGHT = 1.0e-3;
    private static final int LOOSE_FROM = 2;
    private static final double PART = 0.02;
    private static final double LEAN = 2.0e-3;
    private static final double MOST_LEAN = 0.02;
    private static final double WALKING = 0.021;
    private static final double LEANS = 1.5;
    private static final double GOAL_ROOM = 1.0e-3;
    private static final double NEAR = 0.01;
    private static final double LOST = 1.0e-5;
    private static final double DRIFTS = 5.0e-4;
    private static final double SLACK = 0.05;
    private static final double[] ROOMS = {5.0e-4, 1.0e-4, 2.0e-5};
    private static final double HOPELESS = 1.0e-4;
    private static final double MISS = 1.0e-7;
    private static final double[] WAYS = {0.0, 0.0, 1.0, -1.0, 0.5, -0.5};
    private static final double HALF = 0.5;
    private static final double WHOLE = 0.999;
    private static final int SLOWS = 6;
    private static final int AHEAD = 14;
    private static final double ENOUGH = 2.5e-11;
    private static final double LOST_WAY = 4.0e-4;
    private static final double SAME_MISS = 1.0e-9;
    private static final double CHANGED = 1.0e-4;

    private final RouteOrderFlight flight;
    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final List<double[]> goalRects;
    private double[] offX = new double[0];
    private double[] offZ = new double[0];
    private double off;
    private String why = "";
    private boolean same;
    private int stopsAt;
    private boolean stopsX;
    private String note = "";
    Function<RouteOrderLabel, List<RouteOrderLabel>> others = label -> Collections.<RouteOrderLabel>emptyList();

    RouteOrderExact(RouteOrderFlight flight, IntFunction<FastWorld> worlds, RouteGoal goal, List<double[]> goalRects) {
        this.flight = flight;
        this.worlds = worlds;
        this.goal = goal;
        this.goalRects = Collections.singletonList(shrunk(goalRects.get(0)));
    }

    PlanSearch.Given land(FastPlayer from, int begins, RouteOrderLabel start, List<RouteOrderLabel> chain, int spare, boolean tuned) {
        RouteOrderLabel at = new RouteOrderLabel(null, start.surface, 0, 0, null, start.cells, 0.0, false);
        at.x = new double[]{from.posX};
        at.z = new double[]{from.posZ};
        at.moveX = from.motionX;
        at.moveZ = from.motionZ;
        at.sprints = from.jumpMovementFactor > WALKING;
        RouteOrderLabel last = at;
        for (RouteOrderLabel to : chain) {
            last = new RouteOrderLabel(last, to.surface, last.tick + to.tick - to.before.tick, to.run, to.leg, to.cells, to.bounce, to.ends).like(to);
        }
        double[] r = goalRects.get(0);
        double wishX = 0.5 * (r[0] + r[1]) - from.posX;
        double wishZ = 0.5 * (r[2] + r[3]) - from.posZ;
        double far = Math.max(1.0e-9, Math.hypot(wishX, wishZ));
        int due = last.tick;
        if (tuned) {
            RouteOrderTune tune = new RouteOrderTune(flight, goalRects, MISS);
            tune.others = others;
            last = tune.shortest(last, spare);
        }
        double room = 0.0;
        double wish = 1.0;
        for (int i = 0; i < 2 * ROOMS.length; i++) {
            room = ROOMS[i / 2];
            wish = (1.0 - i % 2) / far;
            flight.exactly(room);
            if (flight.solve(last, Integer.MAX_VALUE, wish * wishX, wish * wishZ, goalRects, SLACK) && last.miss <= 0.25 * room * room) {
                break;
            }
        }
        int n = last.tick;
        offX = new double[n + 1];
        offZ = new double[n + 1];
        double miss = last.miss;
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "%d for %d, room %.5f wish %b miss %.6f", n, due, room, wish > 0.0, Math.sqrt(miss)));
        if (miss > HOPELESS) {
            note = text + " [" + flight.broken() + "]";
            return null;
        }
        if (miss > 0.25 * room * room) {
            text.append(flight.prices());
        }
        long t0 = System.nanoTime();
        PlanSearch.Given steered = steer(from, begins, n, wish * wishX, wish * wishZ, text);
        text.append(String.format(Locale.ROOT, " in %.2f s", (System.nanoTime() - t0) / 1.0e9));
        if (steered != null) {
            note = text.toString();
            return steered;
        }
        flight.solve(last, Integer.MAX_VALUE, wishX / far, wishZ / far, goalRects, SLACK);
        int before = 0;
        double missed = miss;
        int[] keys = new int[n];
        float[] yaws = new float[n];
        boolean[] pinned = new boolean[n];
        Set<Integer> held = new HashSet<Integer>();
        int calm = 0;
        for (int round = 0; round < ROUNDS; round++) {
            float yaw = from.yaw;
            int loose = -1;
            double least = PART;
            for (int k = 0; k < n; k++) {
                if (pinned[k]) {
                    yaw = yaws[k];
                    continue;
                }
                double x = flight.thrustX(k);
                double z = flight.thrustZ(k);
                double much = Math.hypot(x, z);
                boolean goes = much > LET_GO;
                double part = Math.min(much, 1.0 - much);
                loose = part > least ? k : loose;
                least = Math.max(least, part);
                double lean = much > 0.0 && goes ? Math.min(MOST_LEAN, LEAN * Math.pow(LEANS, calm)) / much : 0.0;
                flight.lean(k, lean * x, lean * z);
                keys[k] = flight.jumps(k) ? FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP : goes ? FastMovement.W | FastMovement.SPRINT | FastMovement.A : 0;
                keys[k] |= flight.sneaks(k) ? FastMovement.SNEAK : 0;
                yaw = goes ? (float) (Math.toDegrees(Math.atan2(-x, z)) + WindowRollout.turn(keys[k])) : yaw;
                yaws[k] = yaw;
            }
            int known = fly(from, begins, keys, yaws);
            if (known != before || known == n && same || Math.abs(miss - missed) > CHANGED) {
                text.append(String.format(Locale.ROOT, " | %s %.4f miss %.4f%s", known < 0 ? "lands" : "off at " + known + " by", off, Math.sqrt(miss), why));
            }
            if (known >= 0 && stopsAt > 0) {
                boolean alongX = stopsX;
                double speed = flight.carried(alongX, stopsAt);
                text.append(String.format(Locale.ROOT, " | %s speed %.4f gone at %d", alongX ? "x" : "z", speed, stopsAt));
                if (held.add(2 * stopsAt + (alongX ? 1 : 0))) {
                    int best = 0;
                    double fewest = Double.MAX_VALUE;
                    for (int way : new int[]{0, speed < 0.0 ? -1 : 1, speed < 0.0 ? 1 : -1}) {
                        flight.speed(alongX, stopsAt, way);
                        double off = flight.nudge(new double[n + 1], new double[n + 1], 0, wishX / far, wishZ / far, SLACK);
                        best = off < fewest - SAME_MISS ? way : best;
                        fewest = Math.min(fewest, off);
                    }
                    flight.speed(alongX, stopsAt, best);
                    miss = flight.nudge(new double[n + 1], new double[n + 1], 0, wishX / far, wishZ / far, SLACK);
                    text.append(String.format(Locale.ROOT, " kept %d miss %.4f", best, Math.sqrt(miss)));
                    if (miss > 0.01) {
                        text.append(" [" + flight.broken() + "]");
                    }
                    before = 0;
                    continue;
                }
            }
            boolean stuck = known == before && Math.abs(miss - missed) <= CHANGED && off < CHANGED && loose < 0;
            before = known;
            missed = miss;
            if (known < 0) {
                note = text.toString();
                return new PlanSearch.Given(Arrays.copyOf(keys, -known), Arrays.copyOf(yaws, -known));
            }
            calm++;
            if (calm > LOOSE_FROM && loose >= 0) {
                pinned[loose] = true;
                flight.pin(loose);
            }
            miss = flight.nudge(offX, offZ, known < n || !same ? known - 1 : known, wishX / far, wishZ / far, SLACK);
            if (miss > 0.01) {
                text.append(" [" + flight.broken() + "]");
            }
            if (stuck) {
                break;
            }
        }
        note = text.toString();
        return null;
    }

    private PlanSearch.Given steer(FastPlayer from, int begins, int n, double wishX, double wishZ, StringBuilder text) {
        Movement189 movement = Movement189.on(worlds.apply(begins));
        WaveSearch.Goal reach = WaveRoute.reach(goal);
        FastPlayer at = from.copy();
        int[] keys = new int[n];
        float[] yaws = new float[n];
        double worst = 0.0;
        int worstAt = 0;
        int asked = 0;
        flight.passed(0, at);
        slowed(0, at, flight.again(wishX, wishZ, SLACK), wishX, wishZ);
        double known = 0.0;
        String was = "";
        String last = "";
        for (int k = 0; k < n; k++) {
            movement.world(worlds.apply(begins + k));
            was = flight.limits(k + 1);
            if (!flight.jumps(k) && Math.hypot(flight.thrustX(k), flight.thrustZ(k)) < WHOLE) {
                known = flight.whole(known, wishX, wishZ, SLACK);
            }
            double x = flight.thrustX(k);
            double z = flight.thrustZ(k);
            double much = Math.hypot(x, z);
            boolean must = flight.jumps(k);
            FastPlayer best = null;
            double least = Double.MAX_VALUE;
            String refused = "";
            for (int way = 0; way < WAYS.length && least > ENOUGH; way++) {
                boolean goes = way == 0 ? must || much > HALF : way != 1 || !must && much <= HALF;
                if (must && way == 1 && much > HALF || goes && much == 0.0 && way > 1) {
                    continue;
                }
                double turn = WAYS[way] * Math.acos(Math.min(1.0, much));
                double toX = x * Math.cos(turn) - z * Math.sin(turn);
                double toZ = x * Math.sin(turn) + z * Math.cos(turn);
                int press = must ? FastMovement.JUMP | (goes ? FastMovement.W | FastMovement.SPRINT : 0) : goes ? FastMovement.W | FastMovement.SPRINT | FastMovement.A : 0;
                press |= flight.sneaks(k) ? FastMovement.SNEAK : 0;
                float yaw = goes ? (float) (Math.toDegrees(Math.atan2(-toX, toZ)) + WindowRollout.turn(press)) : at.yaw;
                FastPlayer p = at.copy();
                p.yaw = yaw;
                movement.tick(p, press);
                if (reach.reached(p)) {
                    keys[k] = press;
                    yaws[k] = yaw;
                    text.append(String.format(Locale.ROOT, " | steered, worst %.5f at %d, asked %d", Math.sqrt(worst), worstAt, asked));
                    return new PlanSearch.Given(Arrays.copyOf(keys, k + 1), Arrays.copyOf(yaws, k + 1));
                }
                boolean halts = flight.halted(true, k + 1) || flight.halted(false, k + 1);
                if (Math.abs(p.posY - flight.height(k + 1)) > SAME_HEIGHT || halts && !p.collidedHorizontally || p.collidedHorizontally && !p.onGround && flight.climbs(k + 1, p.motionY)) {
                    refused += String.format(Locale.ROOT, " way %d y %.4f for %.4f at %.4f %.4f planned %.4f %.4f halts %s hits %s", way, p.posY, flight.height(k + 1), p.posX, p.posZ, flight.placeX(k + 1), flight.placeZ(k + 1), halts, p.collidedHorizontally);
                    continue;
                }
                asked++;
                double drift = Math.hypot(p.posX - flight.placeX(k + 1), p.posZ - flight.placeZ(k + 1));
                if (way == 0 && drift > DRIFTS) {
                    text.append(String.format(Locale.ROOT, " | tick %d much %.3f drifts %.4f hits %s halts %s at %.4f %.4f %.4f planned %.4f %.4f from %.4f %.4f keys %d factor %.3f medium %d", k + 1, much, drift, p.collidedHorizontally, halts, p.posX, p.posY, p.posZ, flight.placeX(k + 1), flight.placeZ(k + 1), at.posX, at.posZ, press, at.jumpMovementFactor, p.medium));
                }
                double over = flight.over(k + 1, p);
                flight.passed(k + 1, p);
                double miss = over + (k + 1 == n ? 0.0 : flight.again(wishX, wishZ, SLACK));
                if (miss < least) {
                    least = miss;
                    best = p;
                    keys[k] = press;
                    yaws[k] = yaw;
                }
            }
            if (best == null || least > LOST_WAY) {
                refused += String.format(Locale.ROOT, " at %.6f %.4f %.6f hits %s%s%s was%s", at.posX, at.posY, at.posZ, at.collidedHorizontally, flight.limits(k), flight.limits(k + 1), last);
                text.append(String.format(Locale.ROOT, " | steering ends at %d of %d, much %.3f, miss %.5f worst %.5f at %d%s [%s]", k + 1, n, much, best == null ? -1.0 : Math.sqrt(least), Math.sqrt(worst), worstAt, refused, flight.broken()));
                return null;
            }
            last = was;
            flight.passed(k + 1, best);
            if (k + 1 < n) {
                known = slowed(k + 1, best, flight.again(wishX, wishZ, SLACK), wishX, wishZ);
            }
            worstAt = least > worst ? k + 1 : worstAt;
            worst = Math.max(worst, least);
            at = best;
        }
        text.append(String.format(Locale.ROOT, " | steered past the goal at %.4f %.4f %.4f", at.posX, at.posY, at.posZ));
        return null;
    }

    private double slowed(int from, FastPlayer p, double miss, double wishX, double wishZ) {
        double now = miss;
        for (int more = 0; more < SLOWS; more++) {
            int key = flight.slows(from + 1, from + AHEAD);
            if (key < 0) {
                return now;
            }
            boolean alongX = (key & 1) != 0;
            int ahead = flight.carried(alongX, key >> 1) < 0.0 ? -1 : 1;
            int best = 0;
            double fewest = Double.MAX_VALUE;
            for (int way : new int[]{0, ahead, -ahead}) {
                if (fewest > ENOUGH) {
                    flight.slow(alongX, key >> 1, way);
                    flight.passed(from, p);
                    double off = flight.again(wishX, wishZ, SLACK);
                    best = off < fewest ? way : best;
                    fewest = Math.min(fewest, off);
                }
            }
            flight.slow(alongX, key >> 1, best);
            flight.passed(from, p);
            now = flight.again(wishX, wishZ, SLACK);
        }
        return now;
    }

    private static double[] shrunk(double[] r) {
        double alongX = Math.min(GOAL_ROOM, 0.4 * (r[1] - r[0]));
        double alongZ = Math.min(GOAL_ROOM, 0.4 * (r[3] - r[2]));
        return new double[]{r[0] + alongX, r[1] - alongX, r[2] + alongZ, r[3] - alongZ};
    }

    private static boolean small(double speed) {
        return Math.abs(speed) > LOST && Math.abs(speed) < NEAR;
    }

    private int fly(FastPlayer from, int begins, int[] keys, float[] yaws) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(worlds.apply(begins));
        WaveSearch.Goal reach = WaveRoute.reach(goal);
        off = 0.0;
        why = "";
        same = true;
        stopsAt = 0;
        int first = 0;
        String drift = "";
        double jumped = 0.0;
        StringBuilder path = new StringBuilder();
        for (int k = 0; k < keys.length; k++) {
            movement.world(worlds.apply(begins + k));
            p.yaw = yaws[k];
            boolean goneX = p.motionX != 0.0 && Math.abs(p.motionX) < RouteOrderFlight.STILL && small(flight.carried(true, k));
            boolean goneZ = p.motionZ != 0.0 && Math.abs(p.motionZ) < RouteOrderFlight.STILL && small(flight.carried(false, k));
            if (stopsAt == 0 && (goneX || goneZ)) {
                stopsAt = k;
                stopsX = goneX;
            }
            movement.tick(p, keys[k]);
            path.append(String.format(Locale.ROOT, "%n   P %d real %.3f %.3f %.3f hits %s plan %.3f %.3f %.3f halts %s %s", k + 1, p.posX, p.posY, p.posZ, p.collidedHorizontally, flight.placeX(k + 1), flight.height(k + 1), flight.placeZ(k + 1), flight.halted(true, k + 1), flight.halted(false, k + 1)));
            offX[k + 1] = p.posX - flight.placeX(k + 1);
            offZ[k + 1] = p.posZ - flight.placeZ(k + 1);
            offX[k + 1] = flight.halted(true, k + 1) && p.collidedHorizontally ? 0.0 : offX[k + 1];
            offZ[k + 1] = flight.halted(false, k + 1) && p.collidedHorizontally ? 0.0 : offZ[k + 1];
            if (Math.hypot(offX[k + 1] - offX[k], offZ[k + 1] - offZ[k]) > Math.max(DRIFTS, jumped)) {
                jumped = Math.hypot(offX[k + 1] - offX[k], offZ[k + 1] - offZ[k]);
                drift = String.format(Locale.ROOT, "tick %d by %.4f %.4f, y %.3f at %.3f %.3f from %.3f %.3f thrust %.3f %.3f keys %d yaw %.1f factor %.3f medium %d hits %s", k + 1, offX[k + 1] - offX[k], offZ[k + 1] - offZ[k], p.posY, p.posX, p.posZ, flight.placeX(k), flight.placeZ(k), flight.thrustX(k), flight.thrustZ(k), keys[k], yaws[k], p.jumpMovementFactor, p.medium, p.collidedHorizontally);
            }
            first = first == 0 && Math.hypot(offX[k + 1] - offX[k], offZ[k + 1] - offZ[k]) > DRIFTS ? k + 1 : first;
            off = Math.max(off, Math.hypot(offX[k + 1], offZ[k + 1]));
            if (reach.reached(p)) {
                return -k - 1;
            }
            if (Math.abs(p.posY - flight.height(k + 1)) > SAME_HEIGHT) {
                same = false;
                why = String.format(Locale.ROOT, " (y %.4f planned %.4f, start %.4f moving %.4f, at %.3f %.3f touching %d %s, planned at %.3f %.3f, before off %.4f %.4f, drifts from %d, %s)", p.posY, flight.height(k + 1), from.posY, from.motionY, p.posX, p.posZ, p.medium, p.collidedHorizontally, flight.placeX(k + 1), flight.placeZ(k + 1), offX[k], offZ[k], first, drift);
                why += off > 1.0 ? path : "";
                return k + 1;
            }
        }
        why = String.format(Locale.ROOT, " (drift %s) (ends at %.4f %.4f %.4f ground %s before %.4f %.4f)", drift, p.posX, p.posY, p.posZ, p.onGround, flight.placeX(keys.length - 1), flight.placeZ(keys.length - 1));
        return keys.length;
    }

    String note() {
        return note;
    }
}

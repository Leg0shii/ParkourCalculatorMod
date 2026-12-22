package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

final class RouteOrderExact {

    private static final int ROUNDS = 25;
    private static final double LET_GO = 0.3;
    private static final double SAME_HEIGHT = 1.0e-3;
    private static final double SLACK = 0.05;
    private static final double MISS = 1.0e-6;
    private static final double CHANGED = 1.0e-4;

    private final RouteOrderFlight flight;
    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final List<double[]> goalRects;
    private double[] offX = new double[0];
    private double[] offZ = new double[0];
    private double off;
    private String why = "";
    private String note = "";

    RouteOrderExact(RouteOrderFlight flight, IntFunction<FastWorld> worlds, RouteGoal goal, List<double[]> goalRects) {
        this.flight = flight;
        this.worlds = worlds;
        this.goal = goal;
        this.goalRects = goalRects;
    }

    PlanSearch.Given land(FastPlayer from, int begins, RouteOrderLabel start, List<RouteOrderLabel> chain, int spare) {
        RouteOrderLabel at = new RouteOrderLabel(null, start.surface, 0, 0, null, start.cells, 0.0, false);
        at.x = new double[]{from.posX};
        at.z = new double[]{from.posZ};
        at.moveX = from.motionX;
        at.moveZ = from.motionZ;
        RouteOrderLabel last = at;
        for (RouteOrderLabel to : chain) {
            last = new RouteOrderLabel(last, to.surface, last.tick + to.tick - to.before.tick, to.run, to.leg, to.cells, to.bounce, to.ends);
        }
        double[] r = goalRects.get(0);
        double wishX = 0.5 * (r[0] + r[1]) - from.posX;
        double wishZ = 0.5 * (r[2] + r[3]) - from.posZ;
        double far = Math.max(1.0e-9, Math.hypot(wishX, wishZ));
        int due = last.tick;
        last = new RouteOrderTune(flight, goalRects, MISS).shortest(last, spare);
        flight.solve(last, Integer.MAX_VALUE, wishX / far, wishZ / far, goalRects, SLACK);
        int n = last.tick;
        offX = new double[n + 1];
        offZ = new double[n + 1];
        double miss = last.miss;
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "%d for %d, miss %.4f", n, due, Math.sqrt(miss)));
        int before = 0;
        double missed = miss;
        for (int round = 0; round < ROUNDS; round++) {
            int[] keys = new int[n];
            float[] yaws = new float[n];
            float yaw = from.yaw;
            for (int k = 0; k < n; k++) {
                double x = flight.thrustX(k);
                double z = flight.thrustZ(k);
                boolean goes = Math.hypot(x, z) > LET_GO;
                keys[k] = flight.jumps(k) ? FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP : goes ? FastMovement.W | FastMovement.SPRINT | FastMovement.A : 0;
                yaw = goes ? (float) (Math.toDegrees(Math.atan2(-x, z)) + WindowRollout.turn(keys[k])) : yaw;
                yaws[k] = yaw;
            }
            int known = fly(from, begins, keys, yaws);
            if (known != before || Math.abs(miss - missed) > CHANGED) {
                text.append(String.format(Locale.ROOT, " | %s %.4f miss %.4f%s", known < 0 ? "lands" : "off at " + known + " by", off, Math.sqrt(miss), why));
            }
            boolean stuck = known == before && Math.abs(miss - missed) <= CHANGED && off < CHANGED;
            before = known;
            missed = miss;
            if (known < 0) {
                note = text.toString();
                return new PlanSearch.Given(Arrays.copyOf(keys, -known), Arrays.copyOf(yaws, -known));
            }
            miss = flight.nudge(offX, offZ, known, wishX / far, wishZ / far, SLACK);
            if (stuck) {
                break;
            }
        }
        note = text.toString();
        return null;
    }

    private int fly(FastPlayer from, int begins, int[] keys, float[] yaws) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(worlds.apply(begins));
        WaveSearch.Goal reach = WaveRoute.reach(goal);
        off = 0.0;
        why = "";
        for (int k = 0; k < keys.length; k++) {
            movement.world(worlds.apply(begins + k));
            p.yaw = yaws[k];
            movement.tick(p, keys[k]);
            offX[k + 1] = p.posX - flight.placeX(k + 1);
            offZ[k + 1] = p.posZ - flight.placeZ(k + 1);
            off = Math.max(off, Math.hypot(offX[k + 1], offZ[k + 1]));
            if (reach.reached(p)) {
                return -k - 1;
            }
            if (Math.abs(p.posY - flight.height(k + 1)) > SAME_HEIGHT) {
                why = String.format(Locale.ROOT, " (y %.4f planned %.4f)", p.posY, flight.height(k + 1));
                return k + 1;
            }
        }
        return keys.length;
    }

    String note() {
        return note;
    }
}

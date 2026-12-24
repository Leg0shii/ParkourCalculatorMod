package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Arrays;
import java.util.function.IntFunction;

final class RouteOrderEnd {

    static final int LONGEST = 40;
    private static final int JUMPS = 14;
    private static final double[] AIMS = {0.5, 0.05, 0.95};
    private static final double DROP = 0.1;

    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private int limit;
    private int[] keys;
    private float[] yaws;

    RouteOrderEnd(IntFunction<FastWorld> worlds, RouteGoal goal) {
        this.worlds = worlds;
        this.goal = goal;
    }

    PlanSearch.Given from(FastPlayer at, int tick, int[] pressed, float[] faced, int below) {
        AABB area = goal.region();
        limit = below - tick - 1;
        keys = null;
        if (!at.onGround || limit <= 0 || limit > LONGEST || !(Math.abs(area.max.x - area.min.x) + Math.abs(area.max.z - area.min.z) < LONGEST)) {
            return null;
        }
        for (double x : AIMS) {
            for (double z : AIMS) {
                double toX = area.min.x + x * (area.max.x - area.min.x);
                double toZ = area.min.z + z * (area.max.z - area.min.z);
                for (int jump = -1; jump < Math.min(JUMPS, limit); jump++) {
                    runs(at, tick, toX, toZ, jump);
                }
            }
        }
        if (keys == null) {
            return null;
        }
        int[] all = new int[tick + keys.length];
        float[] turns = new float[all.length];
        System.arraycopy(pressed, 0, all, 0, tick);
        System.arraycopy(faced, 0, turns, 0, tick);
        System.arraycopy(keys, 0, all, tick, keys.length);
        System.arraycopy(yaws, 0, turns, tick, keys.length);
        return new PlanSearch.Given(all, turns);
    }

    private void runs(FastPlayer at, int tick, double toX, double toZ, int jump) {
        FastPlayer p = at.copy();
        Movement189 movement = Movement189.on(worlds.apply(tick));
        int[] press = new int[limit];
        float[] face = new float[limit];
        float last = at.yaw;
        for (int t = 0; t < limit; t++) {
            double dx = toX - p.posX;
            double dz = toZ - p.posZ;
            if (dx * dx + dz * dz > DROP * DROP) {
                double wished = StrictMath.atan2(-dx, dz) * 180.0 / Math.PI;
                last += (float) Math.IEEEremainder(wished - last, 360.0);
            }
            press[t] = FastMovement.W | FastMovement.SPRINT | (t == jump ? FastMovement.JUMP : 0);
            face[t] = last;
            movement.world(worlds.apply(tick + t));
            p.yaw = last;
            movement.tick(p, press[t]);
            if (GoalReach.of(goal).reached(p)) {
                limit = t;
                keys = Arrays.copyOf(press, t + 1);
                yaws = Arrays.copyOf(face, t + 1);
                return;
            }
        }
    }
}

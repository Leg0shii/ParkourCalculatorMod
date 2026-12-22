package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.MovementRules;

import java.util.ArrayList;
import java.util.List;

final class RouteJointHop {

    private static final int MOST = 90;
    private static final double JUMP = (double) 0.42F;
    private static final double STANDING = -MovementRules.GRAVITY * MovementRules.FALL_DRAG;
    private static final double FASTEST = 0.36;
    private static final double SPARE = 3.0;

    private RouteJointHop() {
    }

    static RouteJointCatch.Way way(RouteJointScript.Step run, double height, boolean jumps, double[] a, double[] b) {
        if (!jumps && height > run.from - 0.05) {
            return null;
        }
        List<RouteJointScript.Step> steps = new ArrayList<RouteJointScript.Step>();
        double y = run.from;
        double vy = jumps ? JUMP : STANDING;
        double speed = FASTEST * run.drag;
        double reach = SPARE;
        for (int t = 0; t < MOST; t++) {
            RouteJointScript.Step s = new RouteJointScript.Step();
            s.tick = run.tick;
            s.grounded = t == 0;
            s.jump = t == 0 && jumps;
            s.from = y;
            s.drag = t == 0 ? run.drag : (double) MovementRules.AIR_DRAG;
            s.carry = s.drag;
            s.radius = t > 0 ? MovementRules.SPRINT_AIR_PUSH : jumps ? MovementRules.INPUT_SCALE * run.radius + MovementRules.SPRINT_JUMP_PUSH : run.radius;
            if (t == 0 && !jumps) {
                s.stroll = run.stroll;
            }
            speed += s.radius;
            reach += speed;
            speed *= s.drag;
            boolean lands = t > 0 && vy < 0.0 && y >= height && y + vy <= height;
            s.to = lands ? height : y + vy;
            s.floor = s.to;
            s.stands = lands;
            steps.add(s);
            if (lands) {
                break;
            }
            y = s.to;
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            if (vy < 0.0 && y < height) {
                return null;
            }
        }
        int n = steps.size();
        if (!steps.get(n - 1).stands || Math.hypot(b[0] - a[0], b[1] - a[1]) > reach) {
            return null;
        }
        double[][] path = new double[n + 1][];
        double[][] thrust = new double[n][];
        double far = Math.max(1.0e-9, Math.hypot(b[0] - a[0], b[1] - a[1]));
        for (int t = 0; t <= n; t++) {
            double part = (double) t / n;
            path[t] = new double[]{a[0] + part * (b[0] - a[0]), a[1] + part * (b[1] - a[1])};
            if (t < n) {
                double push = steps.get(t).radius / far;
                thrust[t] = new double[]{push * (b[0] - a[0]), push * (b[1] - a[1])};
            }
        }
        return new RouteJointCatch.Way(steps.toArray(new RouteJointScript.Step[0]), path, thrust);
    }
}

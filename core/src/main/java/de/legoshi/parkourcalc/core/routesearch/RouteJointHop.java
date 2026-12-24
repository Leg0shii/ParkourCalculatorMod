package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

final class RouteJointHop {

    private static final int MOST = 90;
    private static final double JUMP = (double) 0.42F;
    private static final double STANDING = -MovementRules.GRAVITY * MovementRules.FALL_DRAG;
    private static final double FASTEST = 0.36;
    private static final double SPARE = 3.0;
    private static final double HIGHEST = 1.2522;
    private static final double LEAST = 1.0e-4;
    private static final double NEAR = 2.0;
    private static final int RISES = 6;

    private RouteJointHop() {
    }

    static List<RouteJointCatch.Way> roofed(FastWorld world, RouteJointScript.Step[] like, double[][] path, RouteJointScript.Step run) {
        List<RouteJointCatch.Way> out = new ArrayList<RouteJointCatch.Way>();
        int n = like.length;
        if (n < 2 || !like[0].jump || !like[n - 1].stands || like[n - 1].bounces) {
            return out;
        }
        for (RouteJointScript.Step s : like) {
            if (s.ladder || s.wet || s.climbs) {
                return out;
            }
        }
        ways(out, world, run, like[n - 1].to, path, n);
        return out;
    }

    static void ways(List<RouteJointCatch.Way> out, FastWorld world, RouteJointScript.Step run, double height, double[][] path, int not) {
        double from = run.from;
        int n = path.length - 1;
        TreeSet<Double> roofs = roofs(world, from, path);
        for (double roof : roofs) {
            RouteJointCatch.Way way = way(run, height, true, roof - MovementRules.HEIGHT, path[0], path[n]);
            if (way != null && way.steps.length != not) {
                out.add(way);
            }
        }
        if (not != 2 && !roofs.isEmpty() && roofs.first() < from + MovementRules.HEIGHT + JUMP && Math.abs(height - from) < LEAST) {
            RouteJointCatch.Way way = way(run, from, true, from, path[0], path[n]);
            if (way != null) {
                way.steps[0].bumps = false;
                way.steps[0].slips = true;
                out.add(way);
            }
        }
    }

    static double[][] line(double[] a, double[] b) {
        double[][] out = new double[RISES + 1][];
        for (int t = 0; t <= RISES; t++) {
            double part = Math.min(1.0, t * FASTEST / Math.max(1.0e-9, Far.of(b[0] - a[0], b[1] - a[1])));
            out[t] = new double[]{a[0] + part * (b[0] - a[0]), a[1] + part * (b[1] - a[1])};
        }
        out[RISES] = b.clone();
        return out;
    }

    static TreeSet<Double> roofs(FastWorld world, double from, double[][] path) {
        int n = path.length - 1;
        double head = from + MovementRules.HEIGHT;
        TreeSet<Double> roofs = new TreeSet<Double>();
        for (int t = 0; t <= Math.min(n, RISES); t++) {
            for (double[] b : RouteJointScript.boxes(world, RouteJointScript.floor(path[t][0]), RouteJointScript.floor(path[t][1]), head, head + HIGHEST)) {
                if (b[1] > head + LEAST && b[1] < head + HIGHEST && Math.abs(0.5 * (b[0] + b[3]) - path[t][0]) < NEAR && Math.abs(0.5 * (b[2] + b[5]) - path[t][1]) < NEAR) {
                    roofs.add(b[1]);
                }
            }
        }
        return roofs;
    }

    static RouteJointCatch.Way way(RouteJointScript.Step run, double height, boolean jumps, double[] a, double[] b) {
        return way(run, height, jumps, Double.MAX_VALUE, a, b);
    }

    private static RouteJointCatch.Way way(RouteJointScript.Step run, double height, boolean jumps, double top, double[] a, double[] b) {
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
            s.bumps = vy > 0.0 && y + vy > top;
            s.to = lands ? height : s.bumps ? top : y + vy;
            vy = s.bumps ? 0.0 : vy;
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
        if (!steps.get(n - 1).stands || Far.of(b[0] - a[0], b[1] - a[1]) > reach) {
            return null;
        }
        double[][] path = new double[n + 1][];
        double[][] thrust = new double[n][];
        double far = Math.max(1.0e-9, Far.of(b[0] - a[0], b[1] - a[1]));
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

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

import java.util.ArrayList;
import java.util.List;

final class RouteJointCatch {

    static final class Way {
        final RouteJointScript.Step[] steps;
        final double[][] path;
        final double[][] thrust;

        Way(RouteJointScript.Step[] steps, double[][] path, double[][] thrust) {
            this.steps = steps;
            this.path = path;
            this.thrust = thrust;
        }
    }

    private static final int SOONER = 3;
    private static final int WAITS = 2;
    private static final int MOST = 160;
    private static final double SAME = 1.0e-7;

    private final FastWorld world;
    private final RouteJointScript.Step[] like;
    private final double[][] path;
    private final double[][] thrust;
    private final double height;
    private final List<Way> out = new ArrayList<Way>();
    private int entry = -1;
    private int hit = -1;
    private int wall = -1;

    private RouteJointCatch(FastWorld world, RouteJointScript.Step[] like, double[][] path, double[][] thrust) {
        this.world = world;
        this.like = like;
        this.path = path;
        this.thrust = thrust;
        height = like.length == 0 ? 0.0 : like[like.length - 1].to;
    }

    static List<Way> others(FastWorld world, RouteJointScript.Step[] like, double[][] path, double[][] thrust) {
        RouteJointCatch c = new RouteJointCatch(world, like, path, thrust);
        if (like.length > 2 && like[like.length - 1].stands && c.reads()) {
            c.fill();
        }
        return c.out;
    }

    private boolean reads() {
        for (int t = 0; t < like.length; t++) {
            RouteJointScript.Step s = like[t];
            if (s.ladder) {
                entry = entry < 0 ? t : entry;
                if (s.cell[0] != like[entry].cell[0] || s.cell[2] != like[entry].cell[2]) {
                    return false;
                }
            }
            if (s.climbs && hit < 0) {
                hit = t;
                wall = t;
            }
        }
        return entry > 0 && hit >= entry;
    }

    private double fall(int t) {
        double moved = like[t - 1].to - like[t - 1].from;
        if (like[t - 1].bumps || like[t - 1].stands || like[t - 1].climbs) {
            return Double.NaN;
        }
        return (moved - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
    }

    private boolean ladder(double y) {
        return world.at((int) like[entry].cell[0], RouteJointScript.floor(y), (int) like[entry].cell[2]).has(BlockKind.LADDER);
    }

    private void fill() {
        for (int e = Math.max(1, entry - SOONER); e <= entry; e++) {
            double vy = fall(e);
            if (Double.isNaN(vy) || !ladder(like[e].from) || like[e].grounded) {
                continue;
            }
            for (int wait = 0; wait <= WAITS; wait++) {
                for (int sneaks = vy < 0.0 ? 1 : 0; sneaks >= 0; sneaks--) {
                    int found = 0;
                    for (int hits = 1; hits < MOST && found < 2; hits++) {
                        found += way(e, vy, wait, sneaks == 1, hits) ? 1 : 0;
                    }
                }
            }
        }
    }

    private boolean way(int e, double vy, int wait, boolean sneaks, int hits) {
        List<RouteJointScript.Step> steps = new ArrayList<RouteJointScript.Step>();
        for (int t = 0; t < e; t++) {
            steps.add(like[t]);
        }
        double y = like[e].from;
        double top = y;
        int used = 0;
        boolean left = false;
        boolean collidedBefore = e > 1 && (like[e - 2].stopX || like[e - 2].stopZ);
        boolean collidedLast = like[e - 1].stopX || like[e - 1].stopZ;
        boolean sneakedLast = false;
        for (int t = e; t < like.length; t++) {
            RouteJointScript.Step s = new RouteJointScript.Step();
            s.tick = like[Math.min(t, like.length - 1)].tick;
            s.from = y;
            s.drag = like[wall].drag;
            s.carry = like[wall].drag;
            s.ladder = !left && ladder(y);
            left |= !s.ladder;
            s.radius = collidedBefore || sneakedLast ? MovementRules.AIR_PUSH : MovementRules.SPRINT_AIR_PUSH;
            if (s.ladder) {
                s.cell = like[entry].cell;
                vy = Math.max(vy, -MovementRules.LADDER_FALL);
                if (sneaks && vy < 0.0 && used < hits) {
                    vy = 0.0;
                    s.sneaks = true;
                    s.radius *= RouteJointScript.SNEAK_PART;
                }
            }
            double next = y + vy;
            boolean lands = used == hits && next <= height && y >= height - SAME;
            if (lands) {
                next = height;
            } else if (next < height && y >= height && used == hits) {
                return false;
            }
            s.to = next;
            s.floor = next;
            if (!lands && t >= e + wait && used < hits) {
                if (!s.ladder || !ladder(next)) {
                    return false;
                }
                RouteJointScript.Step w = like[wall];
                s.climbs = true;
                s.cellAfter = w.cellAfter;
                s.stopX = w.stopX;
                s.stopZ = w.stopZ;
                s.signX = w.signX;
                s.signZ = w.signZ;
                s.wallX = w.wallX;
                s.wallZ = w.wallZ;
                used++;
                vy = MovementRules.LADDER_CLIMB;
            }
            vy = (vy - MovementRules.GRAVITY) * MovementRules.FALL_DRAG;
            collidedBefore = collidedLast;
            collidedLast = s.stopX || s.stopZ;
            sneakedLast = s.sneaks;
            steps.add(s);
            y = next;
            top = Math.max(top, y);
            if (lands) {
                s.stands = true;
                s.bounces = false;
                if (like[like.length - 1].bounces) {
                    return false;
                }
                keep(steps, e);
                return true;
            }
        }
        return false;
    }

    private void keep(List<RouteJointScript.Step> steps, int e) {
        int n = steps.size();
        int m = like.length;
        double[][] at = new double[n + 1][];
        double[][] push = new double[n][];
        for (int t = 0; t <= n; t++) {
            double from = t < e ? (double) t * entry / e : entry + (double) (t - e) * (m - entry) / (n - e);
            int low = Math.min(m - 1, (int) from);
            double part = from - low;
            at[t] = new double[]{path[low][0] + part * (path[low + 1][0] - path[low][0]), path[low][1] + part * (path[low + 1][1] - path[low][1])};
            if (t < n) {
                push[t] = thrust[Math.min(m - 1, low)].clone();
            }
        }
        out.add(new Way(steps.toArray(new RouteJointScript.Step[0]), at, push));
    }
}

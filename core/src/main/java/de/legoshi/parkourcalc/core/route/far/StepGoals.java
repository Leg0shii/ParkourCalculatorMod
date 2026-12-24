package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.near.PlanMap;
import de.legoshi.parkourcalc.core.route.near.PlanSurface;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.List;

final class StepGoals {

    static final int HALVES = 4;
    private static final double OVER = 0.3;

    private StepGoals() {
    }

    static RouteGoal on(FastWorld world, PlanMap map, RouteChainMap.Node node) {
        PlanSurface surface = map.surfaces[node.surface];
        if (!surface.bouncy || surface.rects.isEmpty()) {
            return over(map, node);
        }
        double[] box = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
        for (AABB pad : springs(world, map, node)) {
            box[0] = Math.min(box[0], pad.min.x);
            box[1] = Math.max(box[1], pad.max.x);
            box[2] = Math.min(box[2], pad.min.z);
            box[3] = Math.max(box[3], pad.max.z);
        }
        return box(box[0], box[1], box[2], box[3], node.height);
    }

    static List<AABB> springs(FastWorld world, PlanMap map, RouteChainMap.Node node) {
        List<AABB> tops = new ArrayList<AABB>();
        for (double[] top : map.surfaces[node.surface].rects) {
            tops.add(RouteTailSpeed.springy(world, new AABB(new Vec3dCore(top[0], node.height, top[2]), new Vec3dCore(top[1], node.height, top[3]))));
        }
        List<AABB> out = new ArrayList<AABB>();
        for (AABB top : tops) {
            AABB grown = RouteTailSpeed.grown(top, tops);
            if (out.stream().noneMatch(known -> same(known, grown))) {
                out.add(grown);
            }
        }
        return out;
    }

    private static boolean same(AABB a, AABB b) {
        return a.min.x == b.min.x && a.min.z == b.min.z && a.max.x == b.max.x && a.max.z == b.max.z;
    }

    static RouteGoal half(RouteGoal goal, int half) {
        AABB pad = goal.region();
        double x = (pad.min.x + pad.max.x) / 2.0;
        double z = (pad.min.z + pad.max.z) / 2.0;
        return box(half == 0 ? x : pad.min.x, half == 1 ? x : pad.max.x, half == 2 ? z : pad.min.z, half == 3 ? z : pad.max.z, pad.min.y);
    }

    private static RouteGoal over(PlanMap map, RouteChainMap.Node node) {
        double[] box = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int row = node.cells.low; row <= node.cells.high; row++) {
            for (int word = node.cells.west; word <= node.cells.east; word++) {
                for (long left = node.cells.bits[node.cells.row(row) + word]; left != 0L; left &= left - 1L) {
                    double x = map.x(word * 64 + Long.numberOfTrailingZeros(left));
                    double z = map.z(row);
                    box[0] = Math.min(box[0], x);
                    box[1] = Math.max(box[1], x);
                    box[2] = Math.min(box[2], z);
                    box[3] = Math.max(box[3], z);
                }
            }
        }
        return box(box[0] - OVER, box[1] + OVER, box[2] - OVER, box[3] + OVER, node.height);
    }

    private static RouteGoal box(double west, double east, double north, double south, double height) {
        List<Constraint> out = new ArrayList<Constraint>();
        out.add(Constraint.range(Constraint.Field.X, west, east, true, true));
        out.add(Constraint.range(Constraint.Field.Z, north, south, true, true));
        out.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, height));
        return new ConstraintGoal(out, height);
    }
}

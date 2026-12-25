package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.BlockKind;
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
    private static final double LEAST = 1.0e-6;
    private static final double COVER = 0.15;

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
            tops.add(springy(world, new AABB(new Vec3dCore(top[0], node.height, top[2]), new Vec3dCore(top[1], node.height, top[3]))));
        }
        List<AABB> out = new ArrayList<AABB>();
        for (AABB top : tops) {
            AABB grown = grown(top, tops);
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

    private static AABB springy(FastWorld world, AABB pad) {
        int under = (int) Math.floor(pad.min.y - 0.2);
        double[] edges = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int x = (int) Math.floor(pad.min.x); x <= Math.floor(pad.max.x); x++) {
            for (int z = (int) Math.floor(pad.min.z); z <= Math.floor(pad.max.z); z++) {
                if (world.at(x, under, z).has(BlockKind.SLIME)) {
                    edges[0] = Math.min(edges[0], x);
                    edges[1] = Math.min(edges[1], z);
                    edges[2] = Math.max(edges[2], x + 1.0);
                    edges[3] = Math.max(edges[3], z + 1.0);
                }
            }
        }
        if (edges[0] > edges[2]) {
            return pad;
        }
        return new AABB(new Vec3dCore(Math.max(pad.min.x, edges[0]), pad.min.y, Math.max(pad.min.z, edges[1])), new Vec3dCore(Math.min(pad.max.x, edges[2]), pad.max.y, Math.min(pad.max.z, edges[3])));
    }

    private static AABB grown(AABB first, List<AABB> tops) {
        AABB out = first;
        boolean grows = true;
        while (grows) {
            grows = false;
            for (AABB top : tops) {
                AABB both = new AABB(new Vec3dCore(Math.min(out.min.x, top.min.x), out.min.y, Math.min(out.min.z, top.min.z)), new Vec3dCore(Math.max(out.max.x, top.max.x), out.max.y, Math.max(out.max.z, top.max.z)));
                boolean more = size(both) > size(out) + LEAST && Math.abs(top.min.y - out.min.y) < LEAST && covered(both, tops);
                out = more ? both : out;
                grows |= more;
            }
        }
        return out;
    }

    private static double size(AABB box) {
        return (box.max.x - box.min.x) * (box.max.z - box.min.z);
    }

    private static boolean covered(AABB box, List<AABB> tops) {
        int alongX = (int) Math.ceil((box.max.x - box.min.x) / COVER);
        int alongZ = (int) Math.ceil((box.max.z - box.min.z) / COVER);
        for (int i = 0; i <= alongX; i++) {
            double x = box.min.x + (box.max.x - box.min.x) * i / alongX;
            for (int k = 0; k <= alongZ; k++) {
                double z = box.min.z + (box.max.z - box.min.z) * k / alongZ;
                if (tops.stream().noneMatch(top -> x >= top.min.x - LEAST && x <= top.max.x + LEAST && z >= top.min.z - LEAST && z <= top.max.z + LEAST)) {
                    return false;
                }
            }
        }
        return true;
    }
}

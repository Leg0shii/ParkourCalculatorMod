package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;

final class StepGoals {

    static final int HALVES = 4;

    private StepGoals() {
    }

    static RouteGoal on(StepLand.Node node) {
        return box(node.region[0], node.region[1], node.region[2], node.region[3], node.height);
    }

    static RouteGoal half(RouteGoal goal, int half) {
        AABB pad = goal.region();
        double x = (pad.min.x + pad.max.x) / 2.0;
        double z = (pad.min.z + pad.max.z) / 2.0;
        return box(half == 0 ? x : pad.min.x, half == 1 ? x : pad.max.x, half == 2 ? z : pad.min.z, half == 3 ? z : pad.max.z, pad.min.y);
    }

    private static RouteGoal box(double west, double east, double north, double south, double height) {
        List<Constraint> out = new ArrayList<Constraint>();
        out.add(Constraint.range(Constraint.Field.X, west, east, true, true));
        out.add(Constraint.range(Constraint.Field.Z, north, south, true, true));
        out.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, height));
        return new ConstraintGoal(out, height);
    }
}

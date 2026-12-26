package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.HopRects;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.DoubleUnaryOperator;
import java.util.stream.IntStream;

final class StepGoals {

    private static final int[][] PARTS = {{0, 2}, {1, 2}, {0, 4}, {1, 4}, {2, 2}, {3, 2}, {0, Integer.MAX_VALUE}};
    static final int MOST_PARTS = PARTS.length - 1;
    static final int NO_NEARER = MOST_PARTS;
    private static final double RUN_UP = 0.6;
    private static final double LEAST_RUN_UP = 0.1;

    private StepGoals() {
    }

    static RouteGoal on(StepLand.Node node) {
        return box(node.region[0], node.region[1], node.region[2], node.region[3], node.height);
    }

    static RouteGoal further(StepLand.Node node, StepLand.Node next, List<FastPlayer> landed, int part) {
        int most = PARTS[part][1];
        return beyond(node, next, landed, PARTS[part][0], gap -> gap / most);
    }

    static RouteGoal runUp(StepLand.Node node, StepLand.Node next, List<FastPlayer> landed) {
        return beyond(node, next, landed, 3, gap -> Math.abs(gap) < LEAST_RUN_UP ? Double.NaN : Math.max(-RUN_UP, Math.min(RUN_UP, gap / 2.0)));
    }

    private static RouteGoal beyond(StepLand.Node node, StepLand.Node next, List<FastPlayer> landed, int rank, DoubleUnaryOperator share) {
        double[] pad = node.region;
        double x = next == null ? 0.0 : next.x - node.x;
        double z = next == null ? 0.0 : next.z - node.z;
        double[] onward = {-x, x, -z, z};
        int side = IntStream.range(0, 4).boxed().sorted(Comparator.comparingDouble((Integer i) -> -onward[i])).skip(rank).findFirst().get();
        boolean high = side % 2 == 1;
        double[] top = HopRects.hull(node.rects);
        double edge = high ? Math.min(pad[side], top[side]) : Math.max(pad[side], top[side]);
        double there = landed.stream().mapToDouble(p -> side < 2 ? p.posX : p.posZ).reduce((a, b) -> high ? Math.max(a, b) : Math.min(a, b)).orElse(pad[side ^ 1]);
        double more = share.applyAsDouble(edge - there);
        double[] box = pad.clone();
        box[side ^ 1] = there + more;
        return Double.isNaN(more) ? null : box(box[0], box[1], box[2], box[3], node.height);
    }

    private static RouteGoal box(double west, double east, double north, double south, double height) {
        List<Constraint> out = new ArrayList<Constraint>();
        out.add(Constraint.range(Constraint.Field.X, west, east, true, true));
        out.add(Constraint.range(Constraint.Field.Z, north, south, true, true));
        out.add(Constraint.scalar(Constraint.Field.Y, Constraint.Op.EQ, height));
        return new ConstraintGoal(out, height);
    }
}

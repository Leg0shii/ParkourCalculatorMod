package de.legoshi.parkourcalc.core.ui;

import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintDeriver;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Face;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.List;

final class GoalBlock {

    private static final int HIGHEST = 8;
    private static final int SPOTS = 24;
    private static final double BODY = 1.8;
    private static final double EPS = 1.0e-6;

    final int x;
    final int y;
    final int z;
    final AABB support;
    final Vec3dCore spot;

    private GoalBlock(int x, int y, int z, AABB support, Vec3dCore spot) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.support = support;
        this.spot = spot;
    }

    static GoalBlock at(MinecraftAccess mc, int x, int y, int z, Face face, Vec3dCore hit) {
        if (mc.getBlockCollisionBoxes(x, y, z).isEmpty()) {
            if (mc.getPressurePlateFootprint(x, y, z) != null) {
                y--;
            } else if (ConstraintDeriver.isSide(face)) {
                boolean alongX = ConstraintDeriver.axisOf(face) == Constraint.Field.X;
                int behind = ConstraintDeriver.wallIsLowerBound(face, false) ? -1 : 1;
                x += alongX ? behind : 0;
                z += alongX ? 0 : behind;
            }
        }
        for (int up = 0; up <= HIGHEST; up++) {
            List<AABB> boxes = mc.getBlockCollisionBoxes(x, y + up, z);
            if (boxes.isEmpty()) return null;
            AABB support = ConstraintDeriver.mergeCoplanarSupport(highest(boxes), boxes);
            Vec3dCore spot = freeSpot(support, obstacles(mc, x, y + up, z), hit);
            if (spot != null) return new GoalBlock(x, y + up, z, support, spot);
        }
        return null;
    }

    static List<AABB> obstacles(MinecraftAccess mc, int x, int y, int z) {
        return mc.getCollisionBoxes(x - 1, y, z - 1, x + 1, y + 2, z + 1);
    }

    private static AABB highest(List<AABB> boxes) {
        AABB best = boxes.get(0);
        for (AABB b : boxes) {
            if (b.max.y > best.max.y) best = b;
        }
        return best;
    }

    private static Vec3dCore freeSpot(AABB support, List<AABB> obstacles, Vec3dCore near) {
        double top = support.max.y;
        Vec3dCore best = null;
        double bestAway = Double.POSITIVE_INFINITY;
        for (int i = 0; i < SPOTS; i++) {
            double px = spot(support.min.x, support.max.x, i);
            for (int k = 0; k < SPOTS; k++) {
                double pz = spot(support.min.z, support.max.z, k);
                double away = (px - near.x) * (px - near.x) + (pz - near.z) * (pz - near.z);
                if (away >= bestAway || !free(px, top, pz, obstacles)) continue;
                best = new Vec3dCore(px, top, pz);
                bestAway = away;
            }
        }
        return best;
    }

    private static double spot(double lo, double hi, int i) {
        double from = lo - ConstraintDeriver.HALF;
        return from + (hi + ConstraintDeriver.HALF - from) * (i + 0.5) / SPOTS;
    }

    private static boolean free(double x, double y, double z, List<AABB> obstacles) {
        for (AABB o : obstacles) {
            if (o.max.y > y + EPS && o.min.y < y + BODY - EPS
                    && o.max.x > x - ConstraintDeriver.HALF + EPS && o.min.x < x + ConstraintDeriver.HALF - EPS
                    && o.max.z > z - ConstraintDeriver.HALF + EPS && o.min.z < z + ConstraintDeriver.HALF - EPS) return false;
        }
        return true;
    }
}

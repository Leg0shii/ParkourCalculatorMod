package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.List;

final class PlanLadder {

    static final double LIFT = PlanReach.falling(0.2);
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final double SAME = 1.0e-9;
    private static final double STRIP = 0.12;
    private static final double PRESS = 0.03;
    private static final double INSET = 0.03;

    final int x;
    final int z;
    final int low;
    final int high;
    final int normalX;
    final int normalZ;
    final double wall;

    private PlanLadder(int x, int z, int low, int high, int normalX, int normalZ, double wall) {
        this.x = x;
        this.z = z;
        this.low = low;
        this.high = high;
        this.normalX = normalX;
        this.normalZ = normalZ;
        this.wall = wall;
    }

    static List<PlanLadder> collect(FastWorld world, int[] low, int[] high) {
        List<PlanLadder> out = new ArrayList<PlanLadder>();
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                for (int[] side : SIDES) {
                    int from = low[1];
                    double wall = Double.NaN;
                    for (int y = low[1]; y <= high[1] + 1; y++) {
                        double here = y > high[1] ? Double.NaN : wall(world, x, y, z, side[0], side[1]);
                        if (Math.abs(here - wall) < SAME) {
                            continue;
                        }
                        if (!Double.isNaN(wall)) {
                            out.add(new PlanLadder(x, z, from, y - 1, side[0], side[1], wall));
                        }
                        from = y;
                        wall = here;
                    }
                }
            }
        }
        return out;
    }

    private static double wall(FastWorld world, int x, int y, int z, int nx, int nz) {
        BlockKind rung = world.at(x, y, z);
        if (!rung.has(BlockKind.LADDER)) {
            return Double.NaN;
        }
        if (rung.boxCount > 0) {
            double own = face(rung.boxes, x, z, nx, nz);
            double middle = nx != 0 ? x + 0.5 : z + 0.5;
            if ((own + (nx + nz) * WindowScene.HALF_WIDTH - middle) * (nx + nz) > 0.0) {
                return own;
            }
        }
        BlockKind behind = world.at(x + nx, y, z + nz);
        if (behind.boxCount == 0) {
            return Double.NaN;
        }
        double at = face(behind.boxes, x + nx, z + nz, nx, nz);
        double inside = nx != 0 ? at - x : at - z;
        return inside < 0.0 || inside > 1.0 ? Double.NaN : at;
    }

    private static double face(double[] box, int x, int z, int nx, int nz) {
        double half = WindowScene.HALF_WIDTH;
        return nx > 0 ? x + box[0] - half : nx < 0 ? x + box[3] + half : nz > 0 ? z + box[2] - half : z + box[5] + half;
    }

    boolean spans(double feet) {
        int cell = WindowScene.floor(feet + SAME);
        return cell >= low && cell <= high;
    }

    boolean holds(FastPlayer p) {
        return spans(p.posY) && WindowScene.floor(p.posX) == x && WindowScene.floor(p.posZ) == z
                && Math.abs((normalX != 0 ? p.posX : p.posZ) - wall) < SAME;
    }

    double[] column() {
        return new double[]{x, x + 1, z, z + 1};
    }

    double[] strip() {
        double near = normalX + normalZ > 0 ? wall - STRIP : wall;
        double far = near + STRIP;
        return normalX != 0 ? new double[]{near, far, z, z + 1} : new double[]{x, x + 1, near, far};
    }

    double[] pressed(double[] at) {
        double px = normalX != 0 ? wall + PRESS * normalX : Math.max(x + INSET, Math.min(x + 1 - INSET, at[0]));
        double pz = normalZ != 0 ? wall + PRESS * normalZ : Math.max(z + INSET, Math.min(z + 1 - INSET, at[1]));
        return new double[]{px, pz, at[2]};
    }
}

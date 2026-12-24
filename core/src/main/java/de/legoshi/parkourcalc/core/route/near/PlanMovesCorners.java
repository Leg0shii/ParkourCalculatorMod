package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;

import java.util.Arrays;
import java.util.List;
import java.util.function.IntFunction;

final class PlanMovesCorners {

    private static final boolean ON = PlanMovesRare.on("corners");
    private static final boolean BEFORE = PlanMovesRare.on("cornersBefore");
    private static final boolean ROUNDS = PlanMovesRare.on("cornersRound");
    private static final boolean THIN = PlanMovesRare.on("thinSides");
    private static final boolean HANGS = PlanMovesRare.on("cornersHanging");
    private static final int BODY_CELLS = 2;
    private static final double INSET = 1.0e-6;
    private static final double NARROWEST = 0.01;

    private PlanMovesCorners() {
    }

    static void faces(FastWorld world, int x, int z, int from, int to, int nx, int nz, List<PlanLadder> faces) {
        for (int turn = 0; ON && turn < 4; turn++) {
            int side = turn % 2 * 2 - 1;
            int out = turn / 2;
            runs(x, z, from, to, nx, nz, from, faces, y -> corner(world, x, y, z, nx, nz, side, out, from, to));
        }
        for (int box = 0; HANGS && box < most(world, x, to, z); box++) {
            int at = box;
            runs(x, z, from, to, nx, nz, to + 1, faces, y -> hanging(world, x, y, z, nx, nz, at, from, to));
        }
    }

    private static void runs(int x, int z, int from, int to, int nx, int nz, int start, List<PlanLadder> faces, IntFunction<double[]> wallAt) {
        double[] had = null;
        int first = start;
        for (int y = start; y <= to + BODY_CELLS + 1; y++) {
            double[] here = y > to + BODY_CELLS ? null : wallAt.apply(y);
            if (same(had, here)) {
                continue;
            }
            if (had != null) {
                faces.add(PlanLadder.narrow(x, z, from, to, nx, nz, had[0], first, y, new double[]{had[1], had[2]}));
            }
            first = y;
            had = here;
        }
    }

    private static int most(FastWorld world, int x, int to, int z) {
        int most = 0;
        for (int y = to + 1; y <= to + BODY_CELLS; y++) {
            most = Math.max(most, world.at(x, y, z).boxCount);
        }
        return most;
    }

    private static double[] hanging(FastWorld world, int x, int y, int z, int nx, int nz, int box, int from, int to) {
        BlockKind block = world.at(x, y, z);
        if (box >= block.boxCount) {
            return null;
        }
        double[] at = Arrays.copyOfRange(block.boxes, box * 6, box * 6 + 6);
        double wall = PlanLadder.face(at, x, z, nx, nz);
        double inside = nx != 0 ? wall - x : wall - z;
        int cell = nx != 0 ? z : x;
        double low = Math.max(open(world, x, y, z, nx != 0 ? 0 : -1, nx != 0 ? -1 : 0, from, to, cell, false), cell + at[nx != 0 ? 2 : 0] - WindowScene.HALF_WIDTH + INSET);
        double high = Math.min(open(world, x, y, z, nx != 0 ? 0 : 1, nx != 0 ? 1 : 0, from, to, cell + 1.0, false), cell + at[nx != 0 ? 5 : 3] + WindowScene.HALF_WIDTH - INSET);
        return inside < 0.0 || inside > 1.0 || high - low < NARROWEST ? null : new double[]{wall, low, high};
    }

    private static boolean same(double[] a, double[] b) {
        return a == null ? b == null : b != null && a[0] == b[0] && a[1] == b[1] && a[2] == b[2];
    }

    private static double[] corner(FastWorld world, int x, int y, int z, int nx, int nz, int side, int out, int from, int to) {
        int bx = x + (nx != 0 ? nx * out : side);
        int bz = z + (nx != 0 ? side : nz * out);
        BlockKind block = world.at(bx, y, bz);
        if (block.boxCount == 0) {
            return null;
        }
        double wall = PlanLadder.face(block.boxes, bx, bz, nx, nz);
        double inside = nx != 0 ? wall - x : wall - z;
        int cell = nx != 0 ? z : x;
        int other = nx != 0 ? bz : bx;
        double low = Math.max(open(world, x, y, z, nx != 0 ? 0 : -1, nx != 0 ? -1 : 0, from, to, cell, out == 0 && side < 0), other + block.boxes[nx != 0 ? 2 : 0] - WindowScene.HALF_WIDTH + INSET);
        double high = Math.min(open(world, x, y, z, nx != 0 ? 0 : 1, nx != 0 ? 1 : 0, from, to, cell + 1.0, out == 0 && side > 0), other + block.boxes[nx != 0 ? 5 : 3] + WindowScene.HALF_WIDTH - INSET);
        double own = y <= to ? PlanLadder.wall(world, x, y, z, nx, nz) : Double.NaN;
        double[] near = out == 0 ? null : corner(world, x, y, z, nx, nz, side, 0, from, to);
        boolean behind = near != null && (nx + nz) * (near[0] - wall) <= INSET && near[1] <= low && near[2] >= high;
        boolean hidden = behind || !Double.isNaN(own) && (nx + nz) * (own - wall) <= INSET;
        return inside < 0.0 || inside > 1.0 || high - low < NARROWEST || hidden ? null : new double[]{wall, low, high};
    }

    private static double open(FastWorld world, int x, int y, int z, int nx, int nz, int from, int to, double edge, boolean past) {
        double out = Double.NaN;
        for (int feet = Math.max(from, y - BODY_CELLS); feet <= Math.min(to, y); feet++) {
            double wall = past && feet == y ? Double.NaN : PlanLadder.wall(world, x, feet, z, nx, nz);
            double here = Double.isNaN(wall) ? edge : wall;
            out = Double.isNaN(out) || (nx + nz) * (here - out) > 0.0 ? here : out;
        }
        return Double.isNaN(out) ? edge : out;
    }

    static boolean pressesBefore(PlanLadder face) {
        return BEFORE && face.narrow() && face.normalX != 0;
    }

    static double[] reaches(PlanLadder face) {
        double[] along = face.tangent();
        double[] cell = face.cell();
        return new double[]{Math.max(cell[0], along[0] - PlanReach.SLIDE), Math.min(cell[1], along[1] + PlanReach.SLIDE)};
    }

    static boolean bars(PlanLadder side, PlanLadder face, FastPlayer p) {
        return stands(side, p) && !(ROUNDS && face.narrow() && turnsAt(side, face));
    }

    static double into(PlanLadder side, FastPlayer p) {
        return side.normalX != 0 ? side.normalX * (p.posX - side.wall) : side.normalZ * (p.posZ - side.wall);
    }

    static boolean beyond(PlanLadder side, PlanLadder[] sides, FastPlayer p, double height) {
        double into = into(side, p);
        if (!THIN || into <= 0.0) {
            return false;
        }
        for (PlanLadder other : sides) {
            boolean facing = other.normalX == -side.normalX && other.normalZ == -side.normalZ;
            boolean apart = facing && (side.normalX + side.normalZ) * (other.wall - side.wall) > 0.0;
            if (apart && other.touches(height) && stands(other, p) && into(other, p) < into) {
                return true;
            }
        }
        return false;
    }

    private static boolean turnsAt(PlanLadder side, PlanLadder face) {
        double[] along = face.tangent();
        double end = side.normalX + side.normalZ > 0 ? along[0] : along[1];
        return (side.normalX != 0) != (face.normalX != 0) && Math.abs(side.wall - end) <= 2.0 * INSET;
    }

    private static boolean stands(PlanLadder side, FastPlayer p) {
        return !side.narrow() || inside(side, side.normalX != 0 ? p.posZ : p.posX);
    }

    static boolean inside(PlanLadder face, double at) {
        double[] along = face.tangent();
        return at > along[0] && at < along[1];
    }

    static boolean presses(PlanLadder face, FastPlayer p) {
        double[] along = face.tangent();
        double at = face.normalX != 0 ? p.posZ : p.posX;
        return at > along[0] - PlanReach.SLIDE && at < along[1] + PlanReach.SLIDE;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;
import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Arrays;
import java.util.Random;

final class RouteAheadBend {

    private static final double RADIANS = Math.PI / 180.0;
    private static final float TURN = 0.017453292F;
    private static final float QUARTER = 16384.0F;
    private static final double CELL = 360.0 / 65536.0;
    private static final double HALF_CELL = 0.5 * CELL;
    private static final double POLISH_BELOW = 3.0e-4;
    private static final int POLISH_ROUNDS = 6000;
    private static final int POLISH_STALL = 1500;
    private static final int NEWTON_EVERY = 64;
    private static final int NEWTON_FIRST = 6;
    private static final double WIDE = 60.0;
    private static final double STILL = 0.005;
    private static final double LADDER_SPEED = 0.15F;
    private static final double JUMP_PUSH = 0.2F;
    private static final double HALF_WIDTH = 0.3F;
    private static final double HEIGHT = 1.8F;
    private static final double INSIDE = 1.0e-10;
    private static final double PRESS = 0.01;
    private static final double SAME = 1.0e-7;
    private static final double SAME_PATH = 1.0e-5;
    private static final double CLIPPED = 1.0e-9;
    private static final double MARGIN = 1.0e-6;
    private static final double CLEARLY = 0.99;
    private static final double MOST_TURN = 0.7;
    private static final double[] SHIFTS = {0.01, 0.03, 0.08, 0.16, 0.3, 0.5, 0.8, 1.2};
    private static final double[][] WAYS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final float[] PROBE_TURNS = {0, 90, 45, 135, 20, 70, 110, 160};
    private static final int HALVINGS = 20;
    private static final int OUTER = 12;
    private static final int PATIENCE = 3;
    private static final int ROUNDS = 40;
    private static final int KEEPS = 0;
    private static final int AT_START = 1;
    private static final int CLIPS_X = 2;
    private static final int CLIPS_Z = 3;
    private static final int AT_END = 4;

    private final RouteMemory.Request request;
    private final Movement189 movement;
    private final WindowMath math = new WindowMath();
    private final FastPlayer probe = new FastPlayer();
    private final FastPlayer[] known;
    private final FastPlayer[] after;
    private final int[] keys;
    private final float[] yaws;
    private final int n;

    private final double[] forward;
    private final double[] strafe;
    private final double[] push;
    private final double[] flowX;
    private final double[] flowZ;
    private final double[] decay;
    private final boolean[] ladder;
    private final boolean[] wallX;
    private final boolean[] wallZ;
    private final double[] sideX;
    private final double[] sideZ;

    private final double[] x;
    private final double[] z;
    private final double[] vx;
    private final double[] vz;
    private final double[] wantX;
    private final double[] wantZ;
    private final double[] turnX;
    private final double[] turnZ;
    private final double[] passX;
    private final double[] passZ;
    private final double[] goesX;
    private final double[] goesZ;

    private boolean smooth;
    private int rows;
    private int[] rowTick = new int[64];
    private boolean[] rowX = new boolean[64];
    private boolean[] rowWant = new boolean[64];
    private double[] rowSign = new double[64];
    private double[] rowBound = new double[64];
    private double[] value = new double[64];

    RouteAheadBend(RouteMemory.Request request, RouteAheadTrail trail) {
        this.request = request;
        this.movement = new Movement189(request.world);
        this.keys = trail.keys;
        this.yaws = trail.yaws;
        this.known = trail.states.clone();
        n = this.keys.length;
        after = new FastPlayer[n];
        forward = new double[n];
        strafe = new double[n];
        push = new double[n];
        flowX = new double[n];
        flowZ = new double[n];
        decay = new double[n];
        ladder = new boolean[n];
        wallX = new boolean[n];
        wallZ = new boolean[n];
        sideX = new double[n];
        sideZ = new double[n];
        x = new double[n + 1];
        z = new double[n + 1];
        vx = new double[n + 1];
        vz = new double[n + 1];
        wantX = new double[n + 1];
        wantZ = new double[n + 1];
        turnX = new double[n];
        turnZ = new double[n];
        passX = new double[n];
        passZ = new double[n];
        goesX = new double[n];
        goesZ = new double[n];
    }

    float[] bend() {
        if (!pattern()) {
            return null;
        }
        for (int t = 0; t < n; t++) {
            if (!learn(t, yaws[t])) {
                return null;
            }
        }
        double[] turned = new double[n];
        for (int t = 0; t < n; t++) {
            turned[t] = yaws[t];
        }
        double miss = Double.MAX_VALUE;
        int idle = 0;
        for (int outer = 0; outer < OUTER; outer++) {
            roll(turned);
            rows = 0;
            wallRows();
            goalRows();
            for (int t = 0; t < n; t++) {
                boolean old = outer == 0 || !around(t, x[t], z[t], vx[t], vz[t], (float) turned[t]);
                if (old && !around(t, known[t].posX, known[t].posZ, known[t].motionX, known[t].motionZ, yaws[t])) {
                    return null;
                }
            }
            measure();
            if (lostAtOnce()) {
                return null;
            }
            double[] before = turned.clone();
            smooth = true;
            descend(turned);
            smooth = false;
            roll(turned);
            double worst = measure();
            if (worst > 0.0 && worst < POLISH_BELOW) {
                worst = polish(turned);
            }
            idle++;
            if (worst < miss) {
                idle = 0;
                miss = worst;
            }
            float[] out = floats(turned);
            if (request.landing(keys, out, 0) > 0) {
                return out;
            }
            if (idle > PATIENCE || outer > 0 && Arrays.equals(before, turned)) {
                return null;
            }
        }
        return null;
    }

    private float[] floats(double[] turned) {
        float[] out = new float[n];
        for (int t = 0; t < n; t++) {
            out[t] = (float) turned[t];
        }
        return out;
    }

    private boolean pattern() {
        FastPlayer p = request.start.copy();
        for (int t = 0; t < n; t++) {
            FastPlayer old = known[t];
            FastPlayer then = known[t + 1];
            movement.setPosition(p, old.posX, p.posY, old.posZ);
            p.motionX = old.motionX;
            p.motionZ = old.motionZ;
            known[t] = p.copy();
            p.yaw = yaws[t];
            movement.world(request.at(t));
            movement.tick(p, keys[t]);
            if (p.onGround != then.onGround || Math.abs(p.posY - then.posY) > SAME) {
                return false;
            }
            after[t] = p.copy();
        }
        return true;
    }

    private boolean stuck(double px, double py, double pz) {
        double x0 = px - HALF_WIDTH;
        double x1 = px + HALF_WIDTH;
        double z0 = pz - HALF_WIDTH;
        double z1 = pz + HALF_WIDTH;
        double y1 = py + HEIGHT;
        for (int bx = WindowScene.floor(x0); bx <= WindowScene.floor(x1); bx++) {
            for (int bz = WindowScene.floor(z0); bz <= WindowScene.floor(z1); bz++) {
                for (int by = WindowScene.floor(py) - 1; by <= WindowScene.floor(y1); by++) {
                    BlockKind kind = movement.world().at(bx, by, bz);
                    for (int i = 0; i < 6 * kind.boxCount; i += 6) {
                        double[] b = kind.boxes;
                        if (bx + b[i] < x1 - INSIDE && bx + b[i + 3] > x0 + INSIDE && by + b[i + 1] < y1 - INSIDE && by + b[i + 4] > py + INSIDE
                                && bz + b[i + 2] < z1 - INSIDE && bz + b[i + 5] > z0 + INSIDE) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean learn(int t, float yaw) {
        FastPlayer a = known[t];
        FastPlayer b = after[t];
        if (a.inWeb || b.inWeb) {
            return false;
        }
        movement.world(request.at(t));
        push[t] = (keys[t] & FastMovement.JUMP) != 0 && a.onGround && b.jumpTicks == 10 && b.sprinting && !b.inWater ? JUMP_PUSH : 0.0;
        ladder[t] = (b.medium & Movement189.MEDIUM_LADDER) != 0;
        boolean found = false;
        for (float turn : PROBE_TURNS) {
            double[] one = thrust(a, keys[t], yaw + turn);
            double[] two = thrust(a, keys[t], yaw + turn + 180.0F);
            if (one == null && two == null) {
                continue;
            }
            if (one == null || two == null || !b.inWater && !a.inWater) {
                if (found) {
                    continue;
                }
                flowX[t] = 0.0;
                flowZ[t] = 0.0;
                local(t, one == null ? two[0] : one[0], one == null ? two[1] : one[1], one == null ? yaw + turn + 180.0F : yaw + turn);
                found = true;
                continue;
            }
            flowX[t] = 0.5 * (one[0] + two[0]);
            flowZ[t] = 0.5 * (one[1] + two[1]);
            local(t, 0.5 * (one[0] - two[0]), 0.5 * (one[1] - two[1]), yaw + turn);
            found = true;
            break;
        }
        if (!found) {
            return false;
        }
        x[t] = a.posX;
        z[t] = a.posZ;
        vx[t] = a.motionX;
        vz[t] = a.motionZ;
        wallX[t] = false;
        wallZ[t] = false;
        decay[t] = 1.0;
        step(t, yaw);
        wallX[t] = Math.abs(x[t + 1] - b.posX) > SAME_PATH;
        wallZ[t] = Math.abs(z[t + 1] - b.posZ) > SAME_PATH;
        sideX[t] = Math.signum(x[t + 1] - b.posX);
        sideZ[t] = Math.signum(z[t + 1] - b.posZ);
        if ((wallX[t] || wallZ[t]) && !b.collidedHorizontally) {
            return false;
        }
        double mx = wallX[t] ? 0.0 : vx[t + 1];
        double mz = wallZ[t] ? 0.0 : vz[t + 1];
        decay[t] = Math.abs(mx) >= Math.abs(mz) ? mx == 0.0 ? 0.0 : b.motionX / mx : b.motionZ / mz;
        return true;
    }

    private void local(int t, double ux, double uz, float yaw) {
        double s = sin(yaw);
        double c = cos(yaw);
        ux += push[t] * sine(yaw * TURN, 0.0F);
        uz -= push[t] * sine(yaw * TURN, QUARTER);
        double whole = s * s + c * c;
        strafe[t] = (ux * c + uz * s) / whole;
        forward[t] = (uz * c - ux * s) / whole;
    }

    private double[] thrust(FastPlayer from, int key, float yaw) {
        probe.copyFrom(from);
        probe.motionX = 0.0;
        probe.motionZ = 0.0;
        probe.yaw = yaw;
        movement.tick(probe, key);
        return probe.collidedHorizontally ? null : new double[]{probe.posX - from.posX, probe.posZ - from.posZ};
    }

    private static double sine(float radians, float more) {
        return McSineTable.TABLE[(int) (radians * 10430.378F + more) & 65535];
    }

    private double thrustX(int t, float yaw) {
        return strafe[t] * cos(yaw) - forward[t] * sin(yaw) - push[t] * sine(yaw * TURN, 0.0F);
    }

    private double thrustZ(int t, float yaw) {
        return strafe[t] * sin(yaw) + forward[t] * cos(yaw) + push[t] * sine(yaw * TURN, QUARTER);
    }

    private static double sin(float yaw) {
        return sine(yaw * (float) Math.PI / 180.0F, 0.0F);
    }

    private static double cos(float yaw) {
        return sine(yaw * (float) Math.PI / 180.0F, QUARTER);
    }

    private void step(int t, double turned) {
        float yaw = (float) turned;
        double ux;
        double uz;
        if (smooth) {
            double s = Math.sin((turned - HALF_CELL) * RADIANS);
            double c = Math.cos((turned - HALF_CELL) * RADIANS);
            double f = forward[t] + push[t];
            ux = strafe[t] * c - f * s;
            uz = strafe[t] * s + f * c;
        } else {
            ux = thrustX(t, yaw);
            uz = thrustZ(t, yaw);
        }
        turnX[t] = -uz;
        turnZ[t] = ux;
        boolean stopX = Math.abs(vx[t]) < STILL;
        boolean stopZ = Math.abs(vz[t]) < STILL;
        double mx = (stopX ? 0.0 : vx[t]) + ux + flowX[t];
        double mz = (stopZ ? 0.0 : vz[t]) + uz + flowZ[t];
        passX[t] = stopX ? 0.0 : 1.0;
        passZ[t] = stopZ ? 0.0 : 1.0;
        if (ladder[t]) {
            if (Math.abs(mx) > LADDER_SPEED) {
                mx = Math.signum(mx) * LADDER_SPEED;
                passX[t] = 0.0;
                turnX[t] = 0.0;
            }
            if (Math.abs(mz) > LADDER_SPEED) {
                mz = Math.signum(mz) * LADDER_SPEED;
                passZ[t] = 0.0;
                turnZ[t] = 0.0;
            }
        }
        wantX[t + 1] = x[t] + mx;
        wantZ[t + 1] = z[t] + mz;
        goesX[t] = wallX[t] ? 0.0 : decay[t];
        goesZ[t] = wallZ[t] ? 0.0 : decay[t];
        x[t + 1] = wallX[t] ? after[t].posX : wantX[t + 1];
        z[t + 1] = wallZ[t] ? after[t].posZ : wantZ[t + 1];
        vx[t + 1] = mx * goesX[t];
        vz[t + 1] = mz * goesZ[t];
    }

    private void roll(double[] turned) {
        x[0] = request.start.posX;
        z[0] = request.start.posZ;
        vx[0] = request.start.motionX;
        vz[0] = request.start.motionZ;
        for (int t = 0; t < n; t++) {
            step(t, turned[t]);
        }
    }

    private void row(int tick, boolean onX, double sign, double bound, boolean want) {
        if (rows == rowTick.length) {
            int more = rows * 2;
            rowTick = Arrays.copyOf(rowTick, more);
            rowX = Arrays.copyOf(rowX, more);
            rowWant = Arrays.copyOf(rowWant, more);
            rowSign = Arrays.copyOf(rowSign, more);
            rowBound = Arrays.copyOf(rowBound, more);
            value = Arrays.copyOf(value, more);
        }
        rowTick[rows] = tick;
        rowX[rows] = onX;
        rowWant[rows] = want;
        rowSign[rows] = sign;
        rowBound[rows++] = sign * bound;
    }

    private void wallRows() {
        for (int t = 0; t < n; t++) {
            if (wallX[t]) {
                row(t + 1, true, -sideX[t], after[t].posX, true);
            }
            if (wallZ[t]) {
                row(t + 1, false, -sideZ[t], after[t].posZ, true);
            }
        }
    }

    private void goalRows() {
        AABB r = request.goal.region();
        bound(r.min.x, true, -1.0);
        bound(r.max.x, true, 1.0);
        bound(r.min.z, false, -1.0);
        bound(r.max.z, false, 1.0);
    }

    private void bound(double at, boolean onX, double sign) {
        if (!Double.isNaN(at) && !Double.isInfinite(at)) {
            row(n, onX, sign, at, false);
        }
    }

    private boolean around(int t, double px, double pz, double mx, double mz, float yaw) {
        movement.world(request.at(t));
        if (keeps(t, px, pz, mx, mz, yaw, 0.0, 0.0) != KEEPS) {
            double[] to = nearest(t, px, pz, mx, mz, yaw);
            if (to == null) {
                return false;
            }
            px += to[0];
            pz += to[1];
        }
        for (int way = 0; way < 4; way++) {
            double low = 0.0;
            for (double shift : SHIFTS) {
                int code = keeps(t, px, pz, mx, mz, yaw, shift * WAYS[way][0], shift * WAYS[way][1]);
                if (code == KEEPS) {
                    low = shift;
                    continue;
                }
                double high = shift;
                for (int i = 0; i < HALVINGS; i++) {
                    double mid = 0.5 * (low + high);
                    int now = keeps(t, px, pz, mx, mz, yaw, mid * WAYS[way][0], mid * WAYS[way][1]);
                    if (now == KEEPS) {
                        low = mid;
                    } else {
                        high = mid;
                        code = now;
                    }
                }
                keeps(t, px, pz, mx, mz, yaw, low * WAYS[way][0], low * WAYS[way][1]);
                boolean onX = way < 2;
                boolean start = code == AT_START || code == CLIPS_X && !onX;
                double at = start ? (onX ? px : pz) + low * (WAYS[way][0] + WAYS[way][1]) : onX ? probe.posX : probe.posZ;
                row(start ? t : t + 1, onX, WAYS[way][0] + WAYS[way][1], at, false);
                break;
            }
        }
        return true;
    }

    private double[] nearest(int t, double px, double pz, double mx, double mz, float yaw) {
        double before = 0.0;
        for (double shift : SHIFTS) {
            for (double[] way : WAYS) {
                if (keeps(t, px, pz, mx, mz, yaw, shift * way[0], shift * way[1]) == KEEPS) {
                    double low = before;
                    double high = shift;
                    for (int i = 0; i < HALVINGS; i++) {
                        double mid = 0.5 * (low + high);
                        if (keeps(t, px, pz, mx, mz, yaw, mid * way[0], mid * way[1]) == KEEPS) {
                            high = mid;
                        } else {
                            low = mid;
                        }
                    }
                    return new double[]{high * way[0], high * way[1]};
                }
            }
            before = shift;
        }
        return null;
    }

    private int keeps(int t, double px, double pz, double mx, double mz, float yaw, double dx, double dz) {
        FastPlayer a = known[t];
        FastPlayer b = after[t];
        if (stuck(px + dx, a.posY, pz + dz)) {
            return dx != 0.0 ? CLIPS_X : CLIPS_Z;
        }
        probe.copyFrom(a);
        movement.setPosition(probe, px + dx, a.posY, pz + dz);
        double ux = thrustX(t, yaw) + flowX[t];
        double uz = thrustZ(t, yaw) + flowZ[t];
        if (wallX[t]) {
            mx = after[t].posX - px - dx - ux;
            mx = pressed(mx, sideX[t]);
        }
        if (wallZ[t]) {
            mz = after[t].posZ - pz - dz - uz;
            mz = pressed(mz, sideZ[t]);
        }
        probe.motionX = mx;
        probe.motionZ = mz;
        probe.yaw = yaw;
        movement.tick(probe, keys[t]);
        if (probe.onGround != b.onGround || Math.abs(probe.posY - b.posY) > SAME || (probe.medium ^ b.medium) != 0) {
            return AT_START;
        }
        double toX = (Math.abs(mx) < STILL ? 0.0 : mx) + ux;
        double toZ = (Math.abs(mz) < STILL ? 0.0 : mz) + uz;
        if (ladder[t]) {
            toX = Math.max(-LADDER_SPEED, Math.min(LADDER_SPEED, toX));
            toZ = Math.max(-LADDER_SPEED, Math.min(LADDER_SPEED, toZ));
        }
        if (Math.abs(wallX[t] ? probe.posX - b.posX : probe.posX - px - dx - toX) > SAME) {
            return CLIPS_X;
        }
        if (Math.abs(wallZ[t] ? probe.posZ - b.posZ : probe.posZ - pz - dz - toZ) > SAME) {
            return CLIPS_Z;
        }
        if (Math.abs(probe.motionY - b.motionY) > SAME || probe.inWater != b.inWater || probe.inWeb || probe.collidedHorizontally != b.collidedHorizontally) {
            return AT_END;
        }
        if (Math.abs(wallX[t] ? 0.0 : probe.motionX - toX * decay[t]) > SAME || Math.abs(wallZ[t] ? 0.0 : probe.motionZ - toZ * decay[t]) > SAME) {
            return AT_START;
        }
        return KEEPS;
    }

    private static double pressed(double reach, double side) {
        double out = reach + side * PRESS;
        return Math.abs(out) < STILL ? side * 2.0 * STILL : out;
    }

    private double measure() {
        double worst = 0.0;
        for (int k = 0; k < rows; k++) {
            int t = rowTick[k];
            double at = rowX[k] ? rowWant[k] ? wantX[t] : x[t] : rowWant[k] ? wantZ[t] : z[t];
            value[k] = rowSign[k] * at - rowBound[k] + (rowWant[k] ? CLIPPED : 0.0);
            worst = Math.max(worst, value[k]);
            value[k] += MARGIN;
        }
        return worst;
    }

    private boolean lostAtOnce() {
        for (int k = 0; k < rows; k++) {
            if (rowTick[k] == 0 && value[k] > 2.0 * MARGIN) {
                return true;
            }
        }
        return false;
    }

    private double cost() {
        double sum = 0.0;
        for (int k = 0; k < rows; k++) {
            sum += value[k] > 0.0 ? value[k] * value[k] : 0.0;
        }
        return sum;
    }

    private void descend(double[] turned) {
        roll(turned);
        double worst = measure();
        double cost = cost();
        double damping = 1.0e-4;
        for (int round = 0; round < ROUNDS && worst > 0.0; round++) {
            WindowMath.Rows matrix = math.rows(slopes(), rows, n);
            double[] values = Arrays.copyOf(value, rows);
            boolean gained = false;
            for (int attempt = 0; attempt < 8 && !gained; attempt++) {
                double[] step = math.hingeStep(matrix, values, damping);
                double most = 0.0;
                for (double v : step) {
                    most = Math.max(most, Math.abs(v));
                }
                double scale = most > MOST_TURN ? MOST_TURN / most : 1.0;
                double[] next = turned.clone();
                for (int j = 0; j < n; j++) {
                    next[j] += scale * step[j] / RADIANS;
                }
                roll(next);
                double reached = measure();
                double now = cost();
                if (now < cost * (1.0 - 1.0e-4)) {
                    gained = true;
                    cost = now;
                    worst = reached;
                    System.arraycopy(next, 0, turned, 0, n);
                    damping = Math.max(1.0e-9, damping * 0.2);
                } else {
                    damping *= 6.0;
                }
            }
            if (!gained) {
                return;
            }
        }
    }

    private double polish(double[] turned) {
        Random random = new Random(7L);
        double worst = measure();
        double cost = hinge();
        int since = 0;
        double[] next = turned.clone();
        for (int round = 0; round < POLISH_ROUNDS && worst > 0.0 && since < POLISH_STALL; round++) {
            System.arraycopy(turned, 0, next, 0, n);
            int first = 0;
            if (round < NEWTON_FIRST || round % NEWTON_EVERY == 0) {
                roll(turned);
                measure();
                part(next, random);
            } else {
                first = n;
                int moves = 1 + random.nextInt(3);
                for (int i = 0; i < moves; i++) {
                    int t = random.nextInt(n);
                    next[t] += (random.nextInt(9) - 4) * CELL * (random.nextInt(3) == 0 ? WIDE : 1.0);
                    first = Math.min(first, t);
                }
            }
            roll(next);
            double reached = measure();
            double now = hinge();
            since++;
            if (now <= cost) {
                if (now < cost * CLEARLY) {
                    since = 0;
                }
                cost = now;
                worst = reached;
                System.arraycopy(next, 0, turned, 0, n);
            }
        }
        roll(turned);
        return measure();
    }

    private double hinge() {
        double sum = 0.0;
        for (int k = 0; k < rows; k++) {
            double v = value[k] - MARGIN;
            sum += v > 0.0 ? v * v : 0.0;
        }
        return sum;
    }

    private void part(double[] next, Random random) {
        double[][] slopes = slopes();
        double share = random.nextDouble();
        double beyond = random.nextDouble() * 5.0e-6;
        double[] values = new double[rows];
        for (int k = 0; k < rows; k++) {
            values[k] = value[k] - MARGIN + beyond;
        }
        for (int j = 0; j < n; j++) {
            if (random.nextDouble() < share) {
                for (int k = 0; k < rows; k++) {
                    slopes[k][j] = 0.0;
                }
            }
        }
        double[] step = math.hingeStep(math.rows(slopes, rows, n), values, 1.0e-7);
        for (int j = 0; j < n; j++) {
            next[j] += Math.max(-3.0, Math.min(3.0, step[j] / RADIANS));
        }
    }

    private double[][] slopes() {
        double[][] out = new double[rows][n];
        double[][] atX = new double[n + 1][];
        double[][] atZ = new double[n + 1][];
        double[] posX = new double[n];
        double[] posZ = new double[n];
        double[] speedX = new double[n];
        double[] speedZ = new double[n];
        double[][] wantedX = new double[n + 1][];
        double[][] wantedZ = new double[n + 1][];
        atX[0] = posX.clone();
        atZ[0] = posZ.clone();
        for (int t = 0; t < n; t++) {
            for (int j = 0; j <= t; j++) {
                double mx = (j == t ? turnX[t] : 0.0) + passX[t] * speedX[j];
                double mz = (j == t ? turnZ[t] : 0.0) + passZ[t] * speedZ[j];
                posX[j] += mx;
                posZ[j] += mz;
                speedX[j] = goesX[t] * mx;
                speedZ[j] = goesZ[t] * mz;
            }
            wantedX[t + 1] = posX.clone();
            wantedZ[t + 1] = posZ.clone();
            if (wallX[t]) {
                Arrays.fill(posX, 0.0);
            }
            if (wallZ[t]) {
                Arrays.fill(posZ, 0.0);
            }
            atX[t + 1] = posX.clone();
            atZ[t + 1] = posZ.clone();
        }
        for (int k = 0; k < rows; k++) {
            double[] from = rowX[k] ? (rowWant[k] ? wantedX : atX)[rowTick[k]] : (rowWant[k] ? wantedZ : atZ)[rowTick[k]];
            for (int j = 0; j < n; j++) {
                out[k][j] = rowSign[k] * from[j];
            }
        }
        return out;
    }
}

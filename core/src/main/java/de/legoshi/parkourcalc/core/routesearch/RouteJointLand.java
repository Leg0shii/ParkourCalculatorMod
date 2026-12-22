package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

final class RouteJointLand {

    private static final double FULL = 0.995;
    private static final int ROUNDS = 160;
    private static final double SMALL = 1.0e-6;

    private final RouteJointPlan plan;
    private final RouteJointChain c;
    private final int n;
    final float[] yaws;
    final int[] keys;
    private final double[] heading;
    private final double[] was;
    private final double[] change;
    private final double[] dirX;
    private final double[] dirZ;
    private final boolean[] ownCutX;
    private final boolean[] ownCutZ;
    private final double[] feed;
    double miss;
    int rounds;
    String said = "";

    RouteJointLand(RouteJointPlan plan) {
        this.plan = plan;
        c = plan.chain;
        n = plan.n;
        yaws = new float[n];
        keys = new int[n];
        heading = new double[n];
        was = new double[n];
        change = new double[n];
        dirX = new double[n];
        dirZ = new double[n];
        ownCutX = new boolean[n];
        ownCutZ = new boolean[n];
        feed = new double[5 * n];
        int side = 1;
        for (int t = 0; t < n; t++) {
            double ux = c.thrustX[t];
            double uz = c.thrustZ[t];
            double length = Math.sqrt(ux * ux + uz * uz);
            double at = length > 1.0e-9 ? Math.atan2(-ux, uz) : t > 0 ? heading[t - 1] : 0.0;
            double full = plan.steps[t].radius;
            if (length < FULL * full) {
                at += side * Math.acos(Math.max(0.0, length / full));
                side = -side;
            }
            heading[t] = at;
        }
    }

    private void write(int t) {
        RouteJointScript.Step s = plan.steps[t];
        double degrees = Math.toDegrees(heading[t]);
        if (s.jump) {
            keys[t] = FastMovement.W | FastMovement.SPRINT | FastMovement.JUMP;
        } else {
            keys[t] = FastMovement.W | FastMovement.A | FastMovement.SPRINT;
            degrees += 45.0;
        }
        yaws[t] = (float) degrees;
    }

    private double follow() {
        double x = c.startX;
        double z = c.startZ;
        double vx = c.moveX;
        double vz = c.moveZ;
        double sum = 0.0;
        for (int t = 0; t < n; t++) {
            RouteJointScript.Step s = plan.steps[t];
            write(t);
            ownCutX[t] = Math.abs(vx) < MovementRules.SPEED_CUT_1_8;
            ownCutZ[t] = Math.abs(vz) < MovementRules.SPEED_CUT_1_8;
            if (ownCutX[t]) {
                vx = 0.0;
            }
            if (ownCutZ[t]) {
                vz = 0.0;
            }
            float yaw = yaws[t];
            if (s.jump && s.radius > 0.2) {
                float f = yaw * 0.017453292F;
                vx -= (double) (sin(f) * MovementRules.SPRINT_JUMP_PUSH);
                vz += (double) (cos(f) * MovementRules.SPRINT_JUMP_PUSH);
            }
            float forward = MovementRules.INPUT_SCALE;
            float strafe = s.jump ? 0.0F : MovementRules.INPUT_SCALE;
            float push = (float) (s.jump ? (s.radius > 0.2 ? s.radius - MovementRules.SPRINT_JUMP_PUSH : s.radius) / MovementRules.INPUT_SCALE : s.radius);
            float f = (float) Math.sqrt((double) (strafe * strafe + forward * forward));
            f = push / Math.max(1.0F, f);
            strafe *= f;
            forward *= f;
            float rad = yaw * (float) Math.PI / 180.0F;
            float f1 = sin(rad);
            float f2 = cos(rad);
            vx += (double) (strafe * f2 - forward * f1);
            vz += (double) (forward * f2 + strafe * f1);
            c.heldX[t] = s.ladder && Math.abs(vx) > RouteJointChain.CLAMP;
            c.heldZ[t] = s.ladder && Math.abs(vz) > RouteJointChain.CLAMP;
            if (s.ladder) {
                vx = Math.max(-RouteJointChain.CLAMP, Math.min(RouteJointChain.CLAMP, vx));
                vz = Math.max(-RouteJointChain.CLAMP, Math.min(RouteJointChain.CLAMP, vz));
            }
            dirX[t] = -s.radius * Math.cos(heading[t]);
            dirZ[t] = -s.radius * Math.sin(heading[t]);
            x += vx;
            z += vz;
            int k = 2 * (t + 1);
            c.meantX[t + 1] = x;
            c.meantZ[t + 1] = z;
            c.goneX[t + 1] = vx;
            c.goneZ[t + 1] = vz;
            sum += square(over(x, c.low[k], c.high[k])) + square(over(z, c.low[k + 1], c.high[k + 1]))
                    + square(over(vx, c.lowMove[k], c.highMove[k])) + square(over(vz, c.lowMove[k + 1], c.highMove[k + 1]));
            if (s.stopX) {
                x = s.wallX;
                vx = 0.0;
            }
            if (s.stopZ) {
                z = s.wallZ;
                vz = 0.0;
            }
            c.placeX[t + 1] = x;
            c.placeZ[t + 1] = z;
            vx *= s.carry;
            vz *= s.carry;
        }
        return sum;
    }

    private static double square(double v) {
        return v * v;
    }

    private static double over(double at, double low, double high) {
        return at < low ? at - low : at > high ? at - high : 0.0;
    }

    private static float sin(float rad) {
        return McSineTable.TABLE[(int) (rad * 10430.378F) & 65535];
    }

    private static float cos(float rad) {
        return McSineTable.TABLE[(int) (rad * 10430.378F + 16384.0F) & 65535];
    }

    private void turn(double hold) {
        double p00 = 0.0;
        double p01 = 0.0;
        double p02 = 0.0;
        double p03 = 0.0;
        double p11 = 0.0;
        double p12 = 0.0;
        double p13 = 0.0;
        double p22 = 0.0;
        double p23 = 0.0;
        double p33 = 0.0;
        double q0 = 0.0;
        double q1 = 0.0;
        double q2 = 0.0;
        double q3 = 0.0;
        for (int j = n - 1; j >= 0; j--) {
            RouteJointScript.Step s = plan.steps[j];
            if (s.stopX) {
                p00 = p01 = p02 = p03 = p11 = p12 = p13 = 0.0;
                q0 = q1 = 0.0;
            }
            if (s.stopZ) {
                p02 = p03 = p12 = p13 = p22 = p23 = p33 = 0.0;
                q2 = q3 = 0.0;
            }
            int k = 2 * (j + 1);
            double a = over(c.meantX[j + 1], c.low[k], c.high[k]);
            double b = over(c.meantZ[j + 1], c.low[k + 1], c.high[k + 1]);
            double d = over(c.goneX[j + 1], c.lowMove[k], c.highMove[k]);
            double e = over(c.goneZ[j + 1], c.lowMove[k + 1], c.highMove[k + 1]);
            if (a != 0.0) {
                p00 += 1.0;
                q0 += a;
            }
            if (b != 0.0) {
                p22 += 1.0;
                q2 += b;
            }
            if (d != 0.0) {
                p11 += 1.0;
                q1 += d;
            }
            if (e != 0.0) {
                p33 += 1.0;
                q3 += e;
            }
            double bx = c.heldX[j] ? 0.0 : dirX[j];
            double bz = c.heldZ[j] ? 0.0 : dirZ[j];
            double cx = c.heldX[j] || ownCutX[j] ? 0.0 : j == 0 ? 1.0 : plan.steps[j - 1].carry;
            double cz = c.heldZ[j] || ownCutZ[j] ? 0.0 : j == 0 ? 1.0 : plan.steps[j - 1].carry;
            double s0 = bx * (p00 + p01) + bz * (p02 + p03);
            double s1 = bx * (p01 + p11) + bz * (p12 + p13);
            double s2 = bx * (p02 + p12) + bz * (p22 + p23);
            double s3 = bx * (p03 + p13) + bz * (p23 + p33);
            double h = hold + bx * (s0 + s1) + bz * (s2 + s3);
            double g = bx * (q0 + q1) + bz * (q2 + q3);
            double y0 = s0;
            double y1 = cx * (s0 + s1);
            double y2 = s2;
            double y3 = cz * (s2 + s3);
            int f = 5 * j;
            double inverse = 1.0 / h;
            feed[f] = g * inverse;
            feed[f + 1] = y0 * inverse;
            feed[f + 2] = y1 * inverse;
            feed[f + 3] = y2 * inverse;
            feed[f + 4] = y3 * inverse;
            double n01 = cx * (p00 + p01);
            double n11 = cx * cx * (p00 + 2.0 * p01 + p11);
            double n03 = cz * (p02 + p03);
            double n12 = cx * (p02 + p12);
            double n13 = cx * cz * (p02 + p03 + p12 + p13);
            double n23 = cz * (p22 + p23);
            double n33 = cz * cz * (p22 + 2.0 * p23 + p33);
            double m1 = cx * (q0 + q1);
            double m3 = cz * (q2 + q3);
            p00 -= y0 * y0 * inverse;
            p01 = n01 - y0 * y1 * inverse;
            p02 -= y0 * y2 * inverse;
            p03 = n03 - y0 * y3 * inverse;
            p11 = n11 - y1 * y1 * inverse;
            p12 = n12 - y1 * y2 * inverse;
            p13 = n13 - y1 * y3 * inverse;
            p22 -= y2 * y2 * inverse;
            p23 = n23 - y2 * y3 * inverse;
            p33 = n33 - y3 * y3 * inverse;
            q0 -= y0 * feed[f];
            q1 = m1 - y1 * feed[f];
            q2 -= y2 * feed[f];
            q3 = m3 - y3 * feed[f];
        }
        double x = 0.0;
        double mx = 0.0;
        double z = 0.0;
        double mz = 0.0;
        for (int j = 0; j < n; j++) {
            RouteJointScript.Step s = plan.steps[j];
            int f = 5 * j;
            double v = -feed[f] - feed[f + 1] * x - feed[f + 2] * mx - feed[f + 3] * z - feed[f + 4] * mz;
            change[j] = v;
            double carry = j == 0 ? 1.0 : plan.steps[j - 1].carry;
            mx = c.heldX[j] ? 0.0 : (ownCutX[j] ? 0.0 : carry * mx) + dirX[j] * v;
            mz = c.heldZ[j] ? 0.0 : (ownCutZ[j] ? 0.0 : carry * mz) + dirZ[j] * v;
            x += mx;
            z += mz;
            if (s.stopX) {
                x = 0.0;
                mx = 0.0;
            }
            if (s.stopZ) {
                z = 0.0;
                mz = 0.0;
            }
        }
    }

    private void places() {
        System.arraycopy(c.placeX, 1, plan.x, 1, n);
        System.arraycopy(c.placeZ, 1, plan.z, 1, n);
    }

    boolean land(RouteGoal goal) {
        double hold = 1.0e-4;
        double now = follow();
        double kept = plan.margin;
        for (rounds = 0; rounds < ROUNDS; rounds++) {
            if (now < 1.0e-9 && replays(goal)) {
                miss = Math.sqrt(now);
                plan.margin = kept;
                return true;
            }
            if (rounds % 4 == 3) {
                places();
                plan.cutsAsMoved();
                plan.collect();
                now = follow();
            }
            turn(hold);
            System.arraycopy(heading, 0, was, 0, n);
            double size = 1.0;
            boolean better = false;
            for (int line = 0; line < 8; line++) {
                for (int j = 0; j < n; j++) {
                    heading[j] = was[j] + size * Math.max(-0.5, Math.min(0.5, change[j]));
                }
                double next = follow();
                if (next < now) {
                    now = next;
                    better = true;
                    break;
                }
                size *= 0.35;
            }
            if (!better) {
                System.arraycopy(was, 0, heading, 0, n);
                now = follow();
                hold *= 10.0;
                if (hold > 1.0) {
                    hold = 1.0e-7;
                }
            } else {
                hold = Math.max(1.0e-9, hold * 0.4);
            }
        }
        miss = Math.sqrt(now);
        plan.margin = kept;
        return false;
    }

    boolean replays(RouteGoal goal) {
        Movement189 movement = Movement189.on(plan.script.world);
        FastPlayer p = plan.script.start.copy();
        for (int t = 0; t < n; t++) {
            RouteJointScript.Step s = plan.steps[t];
            if (Math.abs(p.posY - s.from) > 1.0e-6) {
                said = "tick " + t + " height " + p.posY + " wants " + s.from + " at " + p.posX + " " + p.posZ + " plan " + c.placeX[t] + " " + c.placeZ[t];
                return false;
            }
            p.yaw = yaws[t];
            movement.world(plan.script.at(t));
            movement.tick(p, keys[t]);
            if (Math.abs(p.posX - c.placeX[t + 1]) > 1.0e-5 || Math.abs(p.posZ - c.placeZ[t + 1]) > 1.0e-5) {
                said = "tick " + t + " stay " + plan.stayAt[t] + " place " + p.posX + " " + p.posY + " " + p.posZ + " plan " + c.placeX[t + 1] + " " + s.to + " " + c.placeZ[t + 1];
                return false;
            }
        }
        said = "end";
        return WaveRoute.reach(goal).reached(p);
    }
}

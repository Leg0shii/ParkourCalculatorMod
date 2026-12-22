package de.legoshi.parkourcalc.core.routesearch;

import java.util.Random;

final class PlanWholePath {

    static final double AIR = 0.91;
    static final double GROUND = 0.546;
    private static final double[] THRUSTS = {0.026, 0.026, 0.026, 0.1, 0.327};

    final PlanWholeChain chain;
    final Random random;
    final double[][] at;
    final double[][] low;
    final double[][] high;
    final double[] thrustX;
    final double[] thrustZ;
    final int n;

    PlanWholePath(Random random, int n, boolean clamps) {
        this.random = random;
        this.n = n;
        chain = new PlanWholeChain(n);
        chain.n = n;
        at = new double[2][n + 1];
        low = new double[2][n + 1];
        high = new double[2][n + 1];
        thrustX = new double[n];
        thrustZ = new double[n];
        double slow = random.nextBoolean() ? 1.0 : 0.2;
        double[] free = {random.nextDouble() * 9.0, random.nextDouble() * 9.0};
        double[] coast = {slow * (random.nextDouble() - 0.5), slow * (random.nextDouble() - 0.5)};
        double[] move = new double[2];
        at[0][0] = chain.freeX[0] = free[0];
        at[1][0] = chain.freeZ[0] = free[1];
        for (int j = 0; j < n; j++) {
            thrust(j, slow);
            chain.slides[j] = random.nextInt(4) == 0;
            for (int axis = 0; axis < 2; axis++) {
                double carry = random.nextInt(4) == 0 ? GROUND : AIR;
                double push = 1.0;
                double keep = 1.0;
                if (random.nextInt(12) == 0) {
                    keep = random.nextInt(2);
                    carry = random.nextBoolean() ? 0.0 : carry;
                    push = random.nextInt(2);
                }
                coast[axis] = j == 0 ? coast[axis] : carry * coast[axis];
                free[axis] = keep == 0.0 ? random.nextDouble() * 9.0 : free[axis] + coast[axis];
                double next = carry * move[axis] + push * (axis == 0 ? thrustX[j] : thrustZ[j]);
                double was = at[axis][j];
                double now = keep == 0.0 ? free[axis] + next : was + coast[axis] + next;
                double past = Math.max(0.0, Math.abs(now - was) - PlanWholeChain.SLIDE);
                if (keep != 0.0 && past > 0.0 && chain.slides[j]) {
                    if (clamps) {
                        next -= Math.copySign(past, now - was);
                        now = was + coast[axis] + next;
                    } else {
                        chain.slides[j] = false;
                    }
                }
                move[axis] = next;
                at[axis][j + 1] = now;
                (axis == 0 ? chain.carryX : chain.carryZ)[j] = carry;
                (axis == 0 ? chain.pushX : chain.pushZ)[j] = push;
                (axis == 0 ? chain.keepX : chain.keepZ)[j] = keep;
                (axis == 0 ? chain.freeX : chain.freeZ)[j + 1] = free[axis];
            }
        }
    }

    private void thrust(int j, double slow) {
        double radius = THRUSTS[random.nextInt(slow < 1.0 ? 3 : THRUSTS.length)];
        double heading = 2.0 * Math.PI * random.nextDouble();
        boolean aims = random.nextInt(6) == 0;
        double length = aims || random.nextBoolean() ? radius : radius * random.nextDouble();
        thrustX[j] = length * Math.cos(heading);
        thrustZ[j] = length * Math.sin(heading);
        chain.radius[j] = radius;
        double other = 2.0 * Math.PI * random.nextDouble();
        chain.nearX[j] = radius * Math.cos(other);
        chain.nearZ[j] = radius * Math.sin(other);
        if (aims) {
            double wide = Math.PI / 5.0 / (1 << random.nextInt(4));
            double middle = heading + wide * 0.99 * (2.0 * random.nextDouble() - 1.0);
            chain.aim(j, Math.cos(middle), Math.sin(middle), radius * Math.cos(wide));
        }
    }

    void windows(double often, double room, double wrong) {
        chain.open();
        for (int axis = 0; axis < 2; axis++) {
            for (int t = 0; t <= n; t++) {
                low[axis][t] = -Double.MAX_VALUE;
                high[axis][t] = Double.MAX_VALUE;
                double by = wrong * (random.nextDouble() - 0.5);
                if (t > 0 && random.nextDouble() < often) {
                    low[axis][t] = at[axis][t] + by - room * random.nextDouble();
                    chain.limit(t, axis == 0, false, -low[axis][t]);
                }
                if (t > 0 && random.nextDouble() < often) {
                    high[axis][t] = at[axis][t] + by + room * random.nextDouble();
                    chain.limit(t, axis == 0, true, high[axis][t]);
                }
            }
        }
    }

    void scatter(double part) {
        for (int j = 0; j < n; j++) {
            chain.thrustX[j] += part * chain.radius[j] * random.nextGaussian();
            chain.thrustZ[j] += part * chain.radius[j] * random.nextGaussian();
        }
    }
}

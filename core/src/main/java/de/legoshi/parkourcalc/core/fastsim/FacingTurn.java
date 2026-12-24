package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;

public final class FacingTurn {

    public static final double CELL = 360.0 / 65536.0;
    private static final int STEPS_PER_CELL = 8;
    private static final int REACH = 3 * STEPS_PER_CELL;
    private static final int NUDGES = 3;

    private FacingTurn() {
    }

    public static float to(float facing, float target) {
        if (pushesAlike(facing, target)) {
            return 0.0F;
        }
        double want = near(facing, target);
        float goal = (float) want;
        float delta = (float) (want - facing);
        float up = delta;
        float down = delta;
        for (int i = 0; i <= NUDGES; i++) {
            if (facing + up == goal && pushesAlike(goal, target)) {
                return up;
            }
            if (facing + down == goal && pushesAlike(goal, target)) {
                return down;
            }
            up = Math.nextUp(up);
            down = Math.nextAfter(down, Double.NEGATIVE_INFINITY);
        }
        float closest = delta;
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i <= REACH; i++) {
            for (int side = -1; side <= 1; side += 2) {
                float tried = (float) (want + side * i * CELL / STEPS_PER_CELL - facing);
                double off = difference(facing + tried, target);
                if (off < least) {
                    least = off;
                    closest = tried;
                }
            }
            if (least == 0.0) {
                break;
            }
        }
        return closest;
    }

    public static float follow(float facing, float target) {
        float turn = target - facing;
        return turn >= -180.0F && turn <= 180.0F ? (float) ((double) facing + turn) : (float) near(facing, target);
    }

    public static float[] followed(float facing, float[] yaws) {
        float[] out = new float[yaws.length];
        float last = facing;
        for (int t = 0; t < yaws.length; t++) {
            last = follow(last, yaws[t]);
            out[t] = last;
        }
        return out;
    }

    public static double near(float facing, double target) {
        return facing + least(target - facing);
    }

    public static double least(double turn) {
        double size = Math.abs(turn);
        if (size <= 180.0) return turn;
        if (size < 540.0) return turn > 0.0 ? turn - 360.0 : -(size - 360.0);
        return Math.IEEEremainder(turn, 360.0);
    }

    public static boolean pushesAlike(float a, float b) {
        return difference(a, b) == 0.0;
    }

    private static double difference(float a, float b) {
        float walkA = a * (float) Math.PI / 180.0F;
        float walkB = b * (float) Math.PI / 180.0F;
        float jumpA = a * 0.017453292F;
        float jumpB = b * 0.017453292F;
        return Math.abs(sin(walkA) - sin(walkB)) + Math.abs(cos(walkA) - cos(walkB))
                + Math.abs(sin(jumpA) - sin(jumpB)) + Math.abs(cos(jumpA) - cos(jumpB));
    }

    private static float sin(float rad) {
        return McSineTable.TABLE[(int) (rad * 10430.378F) & 65535];
    }

    private static float cos(float rad) {
        return McSineTable.TABLE[(int) (rad * 10430.378F + 16384.0F) & 65535];
    }
}

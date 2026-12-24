package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

public final class WaveSearch {

    public interface Goal {
        boolean reached(FastPlayer p);
    }

    public static final class Config {
        public int headings = 16;
        public double margin = 24.0;
        public double maxDrop = 24.0;
        public double recordPositionGain = 1.0 / 32.0;
        public double recordVelocityGain = 1.0 / 64.0;
        public double recordLook = 4.0;
        public double calmGain = 8.0;
    }

    private static final double[] ALIGNED = {0.0, 3.0, -3.0, 7.0, -7.0, 12.0, -12.0};
    private static final double[] ALIGNED_STRAFE = {0.0, 22.5, 45.0};
    private static final int DIRECTIONS = 8;
    private static final int WIDTH = DIRECTIONS * 3 + 6;
    private static final float[] DIRECTION_X = new float[DIRECTIONS];
    private static final float[] DIRECTION_Z = new float[DIRECTIONS];

    static {
        for (int k = 0; k < DIRECTIONS; k++) {
            DIRECTION_X[k] = (float) Math.cos(k * 2.0 * Math.PI / DIRECTIONS);
            DIRECTION_Z[k] = (float) Math.sin(k * 2.0 * Math.PI / DIRECTIONS);
        }
    }

    private final double gx0;
    private final double gx1;
    private final double gz0;
    private final double gz1;
    private final double gy;
    final double floorY;
    final double loX;
    final double hiX;
    final double loZ;
    final double hiZ;
    final int[] alignedAirKeys;
    final double[] alignedAirTurns;
    final int[] alignedGroundKeys;
    final double[] alignedGroundTurns;
    final float[] gains = new float[WIDTH];

    public WaveSearch(FastWorld world, FastPlayer start, Goal goal, double[] goalBox, Config config) {
        start.copy();
        this.gx0 = goalBox[0];
        this.gx1 = goalBox[1];
        this.gz0 = goalBox[2];
        this.gz1 = goalBox[3];
        this.gy = goalBox[4];
        for (int k = 0; k < DIRECTIONS; k++) {
            gains[k] = (float) config.recordPositionGain;
            gains[DIRECTIONS + k] = (float) config.recordVelocityGain;
            gains[2 * DIRECTIONS + k] = (float) (config.recordPositionGain + config.recordLook * config.recordVelocityGain);
        }
        gains[3 * DIRECTIONS] = (float) config.recordPositionGain;
        gains[3 * DIRECTIONS + 1] = (float) config.recordPositionGain;
        gains[3 * DIRECTIONS + 2] = (float) config.recordVelocityGain;
        gains[3 * DIRECTIONS + 3] = (float) config.recordVelocityGain;
        gains[3 * DIRECTIONS + 4] = (float) config.recordVelocityGain;
        gains[3 * DIRECTIONS + 5] = (float) config.calmGain;
        this.loX = Math.min(start.posX, gx0) - config.margin;
        this.hiX = Math.max(start.posX, gx1) + config.margin;
        this.loZ = Math.min(start.posZ, gz0) - config.margin;
        this.hiZ = Math.max(start.posZ, gz1) + config.margin;
        this.floorY = Math.min(start.posY, gy) - config.maxDrop;
        Math.floor(loX);
        Math.floor(floorY);
        Math.floor(loZ);
        List<int[]> common = new ArrayList<int[]>();
        List<int[]> ground = new ArrayList<int[]>();
        List<int[]> water = new ArrayList<int[]>();
        int h = config.headings;
        int w = FastMovement.W;
        int a = FastMovement.A;
        int d = FastMovement.D;
        int s = FastMovement.S;
        int jump = FastMovement.JUMP;
        int sneak = FastMovement.SNEAK;
        int sprint = FastMovement.SPRINT;
        for (int k = 0; k < h; k++) common.add(new int[]{w | a | sprint, k * 360 / h + 45, k});
        common.add(new int[]{0, 0, 0});
        for (int k = 0; k < 8; k++) common.add(new int[]{w | a | sneak, k * 45 + 45, 0});
        common.add(new int[]{sneak, 0, 0});
        for (int k = 0; k < 8; k++) common.add(new int[]{s, k * 45 + 180, 0});
        for (int k = 0; k < h; k++) {
            ground.add(new int[]{w | sprint | jump, k * 360 / h, 0});
            ground.add(new int[]{w | a | sprint | jump, k * 360 / h, 0});
            ground.add(new int[]{w | d | sprint | jump, k * 360 / h, 0});
            water.add(new int[]{w | a | sprint | jump, k * 360 / h + 45, 0});
        }
        ground.add(new int[]{jump, 0, 0});
        water.add(new int[]{jump, 0, 0});
        keysOf(common, null);
        yawsOf(common, null);
        keysOf(common, ground);
        yawsOf(common, ground);
        keysOf(common, water);
        yawsOf(common, water);
        int airCount = ALIGNED.length;
        int groundCount = airCount + ALIGNED.length + 2 * ALIGNED_STRAFE.length;
        alignedAirKeys = new int[airCount];
        alignedAirTurns = new double[airCount];
        alignedGroundKeys = new int[groundCount];
        alignedGroundTurns = new double[groundCount];
        int at = 0;
        for (double turn : ALIGNED) {
            alignedAirKeys[at] = w | a | sprint;
            alignedAirTurns[at] = 45.0 + turn;
            alignedGroundKeys[at] = w | a | sprint;
            alignedGroundTurns[at] = 45.0 + turn;
            at++;
        }
        for (double turn : ALIGNED) {
            alignedGroundKeys[at] = w | sprint | jump;
            alignedGroundTurns[at] = turn;
            at++;
        }
        for (double turn : ALIGNED_STRAFE) {
            alignedGroundKeys[at] = w | a | sprint | jump;
            alignedGroundTurns[at] = turn;
            at++;
            alignedGroundKeys[at] = w | d | sprint | jump;
            alignedGroundTurns[at] = -turn;
            at++;
        }
    }

    private static int[] keysOf(List<int[]> a, List<int[]> b) {
        int n = a.size() + (b == null ? 0 : b.size());
        int[] out = new int[n];
        for (int i = 0; i < a.size(); i++) out[i] = a.get(i)[0];
        for (int i = 0; b != null && i < b.size(); i++) out[a.size() + i] = b.get(i)[0];
        return out;
    }

    private static float[] yawsOf(List<int[]> a, List<int[]> b) {
        int n = a.size() + (b == null ? 0 : b.size());
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            int[] e = i < a.size() ? a.get(i) : b.get(i - a.size());
            out[i] = (float) wrap(e[1]);
        }
        return out;
    }

    static double wrap(double yaw) {
        double v = yaw % 360.0;
        if (v >= 180.0) v -= 360.0;
        if (v < -180.0) v += 360.0;
        return v;
    }

}

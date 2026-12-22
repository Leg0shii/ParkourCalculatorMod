package de.legoshi.parkourcalc.core.routesearch;

final class PlanAcross {

    private static final int MOST = 4;
    private static final int MOST_TICKS = 60;
    private static final double SPARE = 0.25;
    private static final int[][] TICKS = new int[MOST + 1][MOST + 1];
    private static final double[] FALLEN = new double[MOST_TICKS + 1];

    static {
        for (int x = 0; x <= MOST; x++) {
            for (int z = 0; z <= MOST; z++) {
                TICKS[x][z] = over(Math.hypot(Math.max(0, x - 1), Math.max(0, z - 1)) - SPARE);
            }
        }
        double motion = PlanReach.CLIMB;
        for (int n = 1; n <= MOST_TICKS; n++) {
            FALLEN[n] = FALLEN[n - 1] + motion;
            motion = PlanReach.falling(motion);
        }
        for (int n = MOST_TICKS - 1; n >= 0; n--) {
            FALLEN[n] = Math.max(FALLEN[n], FALLEN[n + 1]);
        }
    }

    private PlanAcross() {
    }

    private static int over(double gap) {
        double speed = PlanReach.SLIDE * Math.sqrt(2.0);
        double gone = 0.0;
        for (int n = 1; n <= MOST_TICKS; n++) {
            gone += speed + PlanReach.AIR_PUSH;
            speed = (speed + PlanReach.AIR_PUSH) * PlanReach.DRAG;
            if (gone >= gap) {
                return n;
            }
        }
        return PlanMap.NONE;
    }

    static int ticks(PlanLadder from, PlanLadder to) {
        int x = Math.abs(from.x - to.x);
        int z = Math.abs(from.z - to.z);
        return x > MOST || z > MOST ? PlanMap.NONE : TICKS[x][z];
    }

    static double fallen(int ticks) {
        return FALLEN[ticks];
    }
}

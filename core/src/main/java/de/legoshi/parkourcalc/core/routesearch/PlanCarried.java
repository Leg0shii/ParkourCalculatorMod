package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

final class PlanCarried {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.carried"));
    private static final int TURNS = 32;
    private static final int TICKS = 2;
    private static final int RUN = FastMovement.W | FastMovement.SPRINT;
    private static final int[] KEYS = {0, RUN, RUN | FastMovement.JUMP};

    private PlanCarried() {
    }

    static boolean intoAWall(FastWorld world, FastPlayer from) {
        if (!ON) {
            return false;
        }
        Movement189 movement = Movement189.on(world);
        for (int keys : KEYS) {
            for (int turn = 0; turn < TURNS; turn++) {
                if (!stops(movement, from, keys, 360.0F * turn / TURNS)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean stops(Movement189 movement, FastPlayer from, int keys, float yaw) {
        FastPlayer p = new FastPlayer();
        p.copyFrom(from);
        for (int t = 0; t < TICKS; t++) {
            p.yaw = yaw;
            movement.tick(p, keys);
            if (p.collidedHorizontally) {
                return true;
            }
        }
        return false;
    }
}

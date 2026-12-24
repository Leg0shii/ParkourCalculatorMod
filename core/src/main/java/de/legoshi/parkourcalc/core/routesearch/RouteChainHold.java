package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

final class RouteChainHold {

    static final int MOST = 32;
    private static final double FALLS = 0.151;
    private static final double EDGE = 0.03;
    private static final double DEGREES = 180.0 / Math.PI;
    private static final float STRAFES = 45.0F;

    private RouteChainHold() {
    }

    static FastPlayer[] states(FastWorld[] later, PlanLadder ladder, FastPlayer from, int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(later[0]);
        FastPlayer[] out = new FastPlayer[keys.length];
        FastPlayer p = from.copy();
        for (int i = 0; i < keys.length; i++) {
            boolean alongX = ladder.normalX == 0;
            double speed = alongX ? p.motionX : p.motionZ;
            double place = alongX ? p.posX : p.posZ;
            double across = (alongX ? ladder.x : ladder.z) + 0.5 - place;
            double side = Math.abs(across - speed) > 0.5 - EDGE ? Math.signum(across) : 0.0;
            double x = p.posX + (alongX ? side : ladder.normalX);
            double z = p.posZ + (alongX ? ladder.normalZ : side);
            boolean low = p.posY - FALLS < ladder.low && !p.collidedHorizontally;
            keys[i] = low ? FastMovement.W | FastMovement.A | FastMovement.SNEAK : FastMovement.W | FastMovement.SPRINT;
            yaws[i] = (float) (Math.atan2(p.posX - x, z - p.posZ) * DEGREES) + (low ? STRAFES : 0.0F);
            p.yaw = yaws[i];
            FastWorld now = later[Math.min(i, later.length - 1)];
            movement.world(now);
            movement.tick(p, keys[i]);
            if (p.onGround || i > 0 && !now.at((int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ)).has(BlockKind.LADDER)) {
                return out;
            }
            out[i] = p.copy();
        }
        return out;
    }
}

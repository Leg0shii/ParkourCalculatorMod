package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.function.IntFunction;

final class RouteChainHold {

    static final int MOST = 32;
    private static final boolean EXACT = !"false".equals(System.getProperty("pkc.route.holdsExact"));
    private static final boolean BRAKES = !"false".equals(System.getProperty("pkc.route.holdsBrake"));
    private static final double COASTS = 6.0;
    private static final double SLOW = 0.02;
    private static final double FAR = 3.0;
    private static final double FALLS = 0.151;
    private static final double EDGE = 0.03;
    private static final double DEGREES = 180.0 / Math.PI;
    private static final float STRAFES = 45.0F;
    private static final int COMES = 4;

    private RouteChainHold() {
    }

    static FastPlayer[] states(FastWorld[] later, PlanLadder ladder, FastPlayer from, int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(later[0]);
        FastPlayer[] out = new FastPlayer[keys.length];
        FastPlayer p = from.copy();
        boolean hangs = false;
        for (int i = 0; i < keys.length; i++) {
            boolean low = low(ladder, p);
            keys[i] = low ? FastMovement.W | FastMovement.A | FastMovement.SNEAK : FastMovement.W | FastMovement.SPRINT;
            yaws[i] = yaw(ladder, p, low);
            p.yaw = yaws[i];
            FastWorld now = later[Math.min(i, later.length - 1)];
            movement.world(now);
            movement.tick(p, keys[i]);
            boolean on = now.at((int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ)).has(BlockKind.LADDER);
            if (p.onGround || !on && (hangs || i >= COMES)) {
                return out;
            }
            hangs |= on;
            out[i] = p.copy();
        }
        return out;
    }

    static double slips(IntFunction<FastWorld> worlds, PlanLadder ladder, FastPlayer from, AABB cell) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(worlds.apply(0));
        double most = 0.0;
        for (int i = 0; i < MOST && !p.collidedHorizontally && most < FAR; i++) {
            boolean low = low(ladder, p);
            p.yaw = yaw(ladder, p, low);
            movement.world(worlds.apply(i));
            movement.tick(p, low ? FastMovement.W | FastMovement.A | FastMovement.SNEAK : FastMovement.W | FastMovement.SPRINT);
            double x = Math.max(0.0, Math.max(cell.min.x - p.posX, p.posX - cell.max.x));
            double z = Math.max(0.0, Math.max(cell.min.z - p.posZ, p.posZ - cell.max.z));
            most = Math.max(most, x + z + Math.max(0.0, ladder.low - p.posY));
        }
        return most;
    }

    private static boolean low(PlanLadder ladder, FastPlayer p) {
        return !p.collidedHorizontally && p.posY + (EXACT ? Math.max(-FALLS, p.motionY) : -FALLS) < ladder.low;
    }

    private static float yaw(PlanLadder ladder, FastPlayer p, boolean low) {
        boolean alongX = ladder.normalX == 0;
        double across = (alongX ? ladder.x : ladder.z) + 0.5 - (alongX ? p.posX : p.posZ);
        double speed = alongX ? p.motionX : p.motionZ;
        double inwards = alongX ? p.motionZ * ladder.normalZ : p.motionX * ladder.normalX;
        double side = Math.abs(across - speed) > 0.5 - EDGE ? Math.signum(across) : 0.0;
        double wall = 1.0;
        if (BRAKES && Math.abs(speed) > SLOW && Math.abs(across - speed * COASTS) > 0.5 - EDGE) {
            side = -Math.signum(speed);
            wall = inwards > SLOW ? 0.0 : wall;
        }
        double x = alongX ? side : wall * ladder.normalX;
        double z = alongX ? wall * ladder.normalZ : side;
        return (float) (Math.atan2(-x, z) * DEGREES) + (low ? STRAFES : 0.0F);
    }
}

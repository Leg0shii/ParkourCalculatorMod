package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

final class PlanEffects {

    private static final double PLAIN = 0.13;
    private static final double GRIP = 0.16277136;

    final double jump;
    final boolean any;
    private final double ground;

    PlanEffects(FastPlayer player) {
        any = player.speed != 0 || player.slowness != 0 || player.jumpBoost != 0;
        jump = Movement189.jumpMotion(player.jumpBoost);
        ground = player.speed == 0 && player.slowness == 0 ? PLAIN : Movement189.sprintSpeed(player.speed, player.slowness);
    }

    double push(double slipperiness) {
        double f = slipperiness * PlanReach.DRAG;
        return ground * GRIP / (f * f * f);
    }

    double fastest(double plain) {
        return plain * Math.max(1.0, ground / PLAIN);
    }
}

package de.legoshi.parkourcalc.core.route.near;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;

public final class PlanEffects {

    private static final double PLAIN = 0.13;
    private static final double GRIP = 0.16277136;

    public final double jump;
    private final double ground;

    PlanEffects(FastPlayer player) {
        jump = Movement189.jumpMotion(player.jumpBoost);
        ground = player.speed == 0 && player.slowness == 0 ? PLAIN : Movement189.sprintSpeed(player.speed, player.slowness);
    }

    public double push(double slipperiness) {
        double f = slipperiness * PlanReach.DRAG;
        return ground * GRIP / (f * f * f);
    }

    public double fastest(double plain) {
        return plain * Math.max(1.0, ground / PLAIN);
    }
}

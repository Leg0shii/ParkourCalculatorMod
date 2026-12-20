package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public final class RouteProbe {

    public static final double HALF_WIDTH = 0.3;
    public static final double HEIGHT = 1.8;

    public final Vec3dCore position;
    public final Vec3dCore velocity;
    public final boolean onGround;
    public final boolean sprinting;
    public final boolean sneaking;
    public final boolean wallCollision;
    public final Medium medium;
    public final float yaw;

    public RouteProbe(Vec3dCore position, Vec3dCore velocity, boolean onGround, boolean sprinting,
                      boolean sneaking, boolean wallCollision, Medium medium, float yaw) {
        this.position = position;
        this.velocity = velocity;
        this.onGround = onGround;
        this.sprinting = sprinting;
        this.sneaking = sneaking;
        this.wallCollision = wallCollision;
        this.medium = medium == null ? Medium.NONE : medium;
        this.yaw = yaw;
    }

    public static RouteProbe read(Simulator sim) {
        return new RouteProbe(sim.getCurrentPosition(), sim.getCurrentVelocity(), sim.isCurrentOnGround(),
                sim.isCurrentSprinting(), sim.isCurrentSneaking(), sim.isCurrentWallCollision(),
                sim.getCurrentTickMedium(), sim.getCurrentYaw());
    }
}

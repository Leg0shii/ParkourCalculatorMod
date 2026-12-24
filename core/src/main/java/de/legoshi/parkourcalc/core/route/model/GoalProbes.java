package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

final class GoalProbes {

    private GoalProbes() {
    }

    static RouteProbe of(FastPlayer p) {
        return new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ),
                p.onGround, p.sprinting, p.sneaking, p.collidedHorizontally, medium(p.medium), p.yaw);
    }

    private static Medium medium(int flags) {
        if (flags == 0) {
            return Medium.NONE;
        }
        return Medium.fromFlags((flags & Movement189.MEDIUM_WEB) != 0, (flags & Movement189.MEDIUM_WATER) != 0,
                (flags & Movement189.MEDIUM_LAVA) != 0, (flags & Movement189.MEDIUM_LADDER) != 0,
                (flags & Movement189.MEDIUM_SOUL_SAND) != 0);
    }
}

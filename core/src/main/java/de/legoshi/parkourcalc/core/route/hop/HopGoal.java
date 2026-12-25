package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;

public final class HopGoal {

    private static final double INSIDE = 0.002;
    private static final double LEVEL = 1.0e-3;
    private static final double EDGE = 1.0e-9;

    final double[] box;
    final double height;
    final boolean climbs;
    public final double rises;

    private HopGoal(double[] box, double height, boolean climbs, double rises) {
        this.box = box;
        this.height = height;
        this.climbs = climbs;
        this.rises = rises;
    }

    public static HopGoal stand(double west, double east, double north, double south, double height) {
        return new HopGoal(new double[]{west, east, north, south}, height, false, Double.NEGATIVE_INFINITY);
    }

    public static HopGoal ladder(int x, int y, int z) {
        return new HopGoal(new double[]{x + INSIDE, x + 1.0 - INSIDE, z + INSIDE, z + 1.0 - INSIDE}, y, true, Double.NEGATIVE_INFINITY);
    }

    public HopGoal rising(double speed) {
        return new HopGoal(box, height, climbs, speed);
    }

    boolean level(double y) {
        return climbs ? y >= height && y < height + 1.0 : Math.abs(y - height) < LEVEL;
    }

    boolean reached(FastPlayer p, FastWorld world) {
        boolean inside = p.posX >= box[0] - EDGE && p.posX <= box[1] + EDGE && p.posZ >= box[2] - EDGE && p.posZ <= box[3] + EDGE;
        if (!inside || p.onGround == climbs || p.motionY < rises || !level(p.posY)) {
            return false;
        }
        return !climbs || world.at((int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ)).has(BlockKind.LADDER);
    }
}

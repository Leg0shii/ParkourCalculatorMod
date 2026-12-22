package de.legoshi.parkourcalc.core.fastsim;

final class ExactStart {

    static ExactStart top;

    private static final int CORNERS = 16;
    private static final double SPARE = 0.01;

    private final double[] places;
    private final double[] moves = new double[2 * CORNERS];
    final double middleX;
    final double middleZ;
    final double y;
    private final double quickest;
    private final ProofSet held;

    ExactStart(double y, double minX, double maxX, double minZ, double maxZ, double... speeds) {
        this.y = y;
        middleX = 0.5 * (minX + maxX);
        middleZ = 0.5 * (minZ + maxZ);
        places = new double[] {minX, minZ, maxX, minZ, maxX, maxZ, minX, maxZ};
        double step = 2 * Math.PI / CORNERS;
        double most = 0.0;
        for (int i = 0; i < CORNERS; i++) {
            double here = speeds[i % speeds.length] + 1.0e-9;
            double next = speeds[(i + 1) % speeds.length] + 1.0e-9;
            double along = (next - here * StrictMath.cos(step)) / StrictMath.sin(step);
            moves[2 * i] = here * StrictMath.cos(i * step) - along * StrictMath.sin(i * step);
            moves[2 * i + 1] = here * StrictMath.sin(i * step) + along * StrictMath.cos(i * step);
            most = Math.max(most, Math.hypot(moves[2 * i], moves[2 * i + 1]));
        }
        quickest = most;
        held = null;
    }

    ExactStart(double y, ProofSet set) {
        this.y = y;
        double minX = -set.support(-1, 0, 0);
        double maxX = set.support(1, 0, 0);
        double minZ = -set.support(0, -1, 0);
        double maxZ = set.support(0, 1, 0);
        middleX = 0.5 * (minX + maxX);
        middleZ = 0.5 * (minZ + maxZ);
        places = new double[] {minX, minZ, maxX, minZ, maxX, maxZ, minX, maxZ};
        double speedX = Math.max(set.supportSpeed(1, 0), set.supportSpeed(-1, 0));
        double speedZ = Math.max(set.supportSpeed(0, 1), set.supportSpeed(0, -1));
        double most = Math.hypot(speedX, speedZ);
        double step = 2 * Math.PI / CORNERS;
        double around = 0.0;
        for (int i = 0; i < CORNERS; i++) around = Math.max(around, set.supportSpeed(StrictMath.cos(i * step), StrictMath.sin(i * step)));
        quickest = Math.min(most, around / StrictMath.cos(step / 2)) + 1.0e-9;
        held = set;
    }

    void stand(FastPlayer player) {
        player.posX = middleX;
        player.posZ = middleZ;
        player.posY = y;
        player.motionX = 0.0;
        player.motionZ = 0.0;
        player.motionY = (0.0D - 0.08D) * 0.9800000190734863D;
        player.onGround = true;
        player.collidedHorizontally = false;
        player.inWater = false;
        player.inWeb = false;
        player.jumpTicks = 0;
        player.jumpMovementFactor = 0.026F;
    }

    ProofTiles.Tile tile() {
        return new ProofTiles.Tile(-1, places[0], places[2], places[1], places[5]);
    }

    boolean plain(FastWorld world) {
        int low = (int) Math.floor(y);
        float slip = Float.NaN;
        for (int x = (int) Math.floor(places[0]) - 1; x <= (int) Math.floor(places[2]) + 1; x++) {
            for (int z = (int) Math.floor(places[1]) - 1; z <= (int) Math.floor(places[5]) + 1; z++) {
                for (int k = low - 1; k <= low + 2; k++) {
                    if (world.at(x, k, z).has(BlockKind.WEB | BlockKind.WATER | BlockKind.LAVA)) return false;
                }
                if (x + 1 < places[0] || x > places[2] || z + 1 < places[1] || z > places[5]) continue;
                BlockKind floor = world.at(x, low - 1, z);
                if (floor.has(BlockKind.SLIME)) return false;
                if (!Float.isNaN(slip) && floor.slipperiness != slip) return false;
                slip = floor.slipperiness;
            }
        }
        return true;
    }

    static double speed(FastPlayer start) {
        return top == null ? Math.hypot(start.motionX, start.motionZ) : top.quickest;
    }

    static double half() {
        return top == null ? 0.0 : Math.hypot(top.places[2] - top.middleX, top.places[5] - top.middleZ) + SPARE;
    }

    static ProofSet set(FastPlayer start) {
        return top == null ? ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ) 
                : top.held != null ? top.held.copy() : ProofSet.hull(top.places, top.moves, 1.0);
    }

    static ProofSet set(ExactSetShape shape, boolean box) {
        if (top.held != null) return box ? ProofBox.around(top.held) : top.held.in(shape).copy();
        return box ? ProofBox.hull(top.places, top.moves, 1.0) : ProofSet.hull(shape, top.places, top.moves, 1.0);
    }
}

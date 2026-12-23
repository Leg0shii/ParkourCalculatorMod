package de.legoshi.parkourcalc.core.fastsim;

final class ExactStart {

    private static final double EDGE = 2.0e-7;
    private static final double SHY = 5.0e-8;
    private static final double BODY = 0.30000001192092896;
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
    private final double rise;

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
        rise = ExactGate.REST;
    }

    ExactStart(double y, ProofSet set) {
        this(y, ExactGate.REST, set);
    }

    ExactStart(double y, double rise, ProofSet set) {
        this.y = y;
        this.rise = rise;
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
        player.motionY = rise;
        player.onGround = true;
        player.collidedHorizontally = false;
        player.inWater = false;
        player.inWeb = false;
        player.jumpTicks = 0;
        player.jumpMovementFactor = 0.026F;
    }

    double[] area() {
        return new double[] {places[0], places[2], places[1], places[5]};
    }

    ProofTiles.Tile tile(FastWorld world) {
        return new ProofTiles.Tile(-1, places[0] + (walled(world, 0, places[0], -1) ? SHY : 0.0), places[2] - (walled(world, 0, places[2], 1) ? SHY : 0.0),
                places[1] + (walled(world, 1, places[1], -1) ? SHY : 0.0), places[5] - (walled(world, 1, places[5], 1) ? SHY : 0.0));
    }

    private boolean walled(FastWorld world, int axis, double at, int side) {
        double from = axis == 0 ? places[1] : places[0];
        double to = axis == 0 ? places[5] : places[2];
        double face = at + side * BODY;
        for (double done = from; ; ) {
            double next = done;
            for (int along = (int) Math.floor(done - 1.0); along <= (int) Math.floor(done + 1.0); along++) {
                for (int across = (int) Math.floor(face) - 1; across <= (int) Math.floor(face) + 1; across++) {
                    for (int k = (int) Math.floor(y); k <= (int) Math.floor(y + 1.7); k++) {
                        int x = axis == 0 ? across : along;
                        int z = axis == 0 ? along : across;
                        BlockKind kind = world.at(x, k, z);
                        for (int i = 0; i < kind.boxCount; i++) {
                            double[] b = kind.boxes;
                            double near = across + b[i * 6 + (axis == 0 ? 0 : 2) + (side < 0 ? 3 : 0)];
                            double far = across + b[i * 6 + (axis == 0 ? 0 : 2) + (side < 0 ? 0 : 3)];
                            if (Math.abs(near - face) > EDGE || Math.abs(far - face) < 1.0e-3) continue;
                            if (k + b[i * 6 + 1] > y + 1.7 || k + b[i * 6 + 4] < y + 1.0e-3) continue;
                            double low = along + b[i * 6 + (axis == 0 ? 2 : 0)] - BODY + 1.0e-6;
                            double high = along + b[i * 6 + (axis == 0 ? 5 : 3)] + BODY - 1.0e-6;
                            if (low <= done && high > next) next = high;
                        }
                    }
                }
            }
            if (next >= to) return true;
            if (next <= done) return false;
            done = next;
        }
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
                if (!Float.isNaN(slip) && floor.slipperiness != slip && held == null) return false;
                if (floor.has(BlockKind.SLIME) && held == null) return false;
                slip = floor.slipperiness;
            }
        }
        return true;
    }

    String mark() {
        ProofSet set = held != null ? held : ProofSet.hull(places, moves, 1.0);
        double[] all = new double[ProofSet.ANGLES * (ProofSet.COUNT + 1) + 2];
        int n = 0;
        for (int i = 0; i < ProofSet.ANGLES; i++) {
            for (int k = 0; k < ProofSet.COUNT; k++) all[n++] = set.support(ProofSet.PX[i], ProofSet.PZ[i], ProofSet.LEADS[k]);
            all[n++] = set.supportSpeed(ProofSet.PX[i], ProofSet.PZ[i]);
        }
        all[n++] = y;
        all[n] = rise;
        long sum = 17L;
        for (double v : all) sum = (sum ^ Double.doubleToLongBits(v)) * 0x100000001B3L;
        return "set=" + Long.toHexString(sum);
    }

    double most(double x, double z, double speedX, double speedZ) {
        ProofSet set = held != null ? held : ProofSet.hull(places, moves, 1.0);
        return set.support(x, z, speedX, speedZ);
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

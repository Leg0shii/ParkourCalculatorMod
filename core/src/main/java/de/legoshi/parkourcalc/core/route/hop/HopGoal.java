package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.BlockKind;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

public final class HopGoal {

    private static final double INSIDE = 0.002;
    private static final double LEVEL = 1.0e-3;
    private static final double EDGE = 1.0e-9;
    private static final double FASTEST = 0.3;
    private static final double RIM = 0.75;

    final double[] box;
    final double height;
    final boolean climbs;
    final boolean swims;
    public final double rises;
    private int dips = -1;
    private int deep;
    private double least = Double.NEGATIVE_INFINITY;
    private double pace;

    private HopGoal(double[] box, double height, boolean climbs, boolean swims, double rises) {
        this.box = box;
        this.height = height;
        this.climbs = climbs;
        this.swims = swims;
        this.rises = rises;
    }

    public static HopGoal stand(double west, double east, double north, double south, double height) {
        return new HopGoal(new double[]{west, east, north, south}, height, false, false, Double.NEGATIVE_INFINITY);
    }

    public static HopGoal ladder(int x, int y, int z) {
        return new HopGoal(new double[]{x + INSIDE, x + 1.0 - INSIDE, z + INSIDE, z + 1.0 - INSIDE}, y, true, false, Double.NEGATIVE_INFINITY);
    }

    public static HopGoal boost(int x, int y, int z) {
        return new HopGoal(HopWater.rect(new int[]{x, y, z}, HopWater.AROUND + FASTEST), y, true, true, HopWater.KICK);
    }

    public static HopGoal dip(double west, double east, double north, double south, int low, int high) {
        HopGoal out = new HopGoal(new double[]{west, east, north, south}, high, true, true, Double.NEGATIVE_INFINITY);
        out.deep = high - low;
        return out;
    }

    public HopGoal inside(double margin) {
        HopGoal out = new HopGoal(new double[]{box[0] + margin, box[1] - margin, box[2] + margin, box[3] - margin}, height, climbs, swims, rises);
        out.deep = deep;
        return out;
    }

    public HopGoal above(double least, double pace) {
        HopGoal out = new HopGoal(box, height, climbs, swims, rises);
        out.dips = dips;
        out.least = least;
        out.pace = pace;
        return out;
    }

    public HopGoal leaving(int side) {
        double[] rim = box.clone();
        rim[side ^ 1] = box[side] + (side % 2 == 0 ? RIM : -RIM);
        HopGoal out = new HopGoal(rim, height, climbs, swims, rises);
        out.dips = side;
        return out;
    }

    boolean ends(HopNode node) {
        boolean dips = node.side >= 0 && node.side / 2 != this.dips / 2 && (node.before.flow == null || node.before.before.flow == null);
        return level(node.y) && floats(node.y, node.vy) && node.ground != climbs && rises(node.vy) && (this.dips < 0 || dips) && (!climbs || swims || node.stays());
    }

    HopShade within(HopNode node) {
        HopShade out = node.shade.within(box);
        return out == null || dips < 0 ? out : out.heading(dips / 2, beyond(node)[0], beyond(node)[1]);
    }

    double[] beyond(HopNode node) {
        return dips < 0 ? node.shore : dips % 2 == 0 ? new double[]{Double.NEGATIVE_INFINITY, line()} : new double[]{line(), Double.POSITIVE_INFINITY};
    }

    boolean kicks() {
        return dips >= 0;
    }

    double[] rim() {
        double[] out = {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};
        if (dips >= 0) {
            out[dips ^ 1] = line();
        }
        return out;
    }

    private double line() {
        return box[dips] + (dips % 2 == 0 ? FASTEST - pace : pace - FASTEST);
    }

    private boolean dipsInto(FastPlayer p, FastWorld world) {
        if (!swims || rises >= 0.0) {
            return false;
        }
        FastPlayer next = p.copy();
        Movement189 movement = Movement189.on(world);
        next.yaw = (float) Math.toDegrees(Math.atan2(p.posX - (box[0] + box[1]) / 2.0, (box[2] + box[3]) / 2.0 - p.posZ));
        boolean wet = true;
        do {
            movement.tick(next, FastMovement.W | FastMovement.JUMP);
            wet &= next.inWater;
        } while (wet && next.motionY < 0.0);
        return wet;
    }

    private boolean carries(FastPlayer p) {
        double next = dips < 2 ? p.posX + p.motionX : p.posZ + p.motionZ;
        return dips < 0 || (dips % 2 == 0 ? next <= line() : next >= line());
    }

    public HopGoal rising(double speed) {
        return new HopGoal(box, height, climbs, swims, speed);
    }

    private boolean floats(double y, double vy) {
        double at = y;
        for (double v = vy + HopWater.LIFT; swims && rises < 0.0 && v < 0.0 && at > low(); v = HopWater.sinks(v) + HopWater.LIFT) {
            at += v;
        }
        return at > low() || !swims;
    }

    private boolean rises(double vy) {
        return swims && rises > 0.0 ? Math.abs(vy - rises) < LEVEL : vy >= rises;
    }

    double low() {
        return Math.max(least, height - deep - MovementRules.HEIGHT + HopWater.IN);
    }

    double high() {
        return height + 1.0 - HopWater.IN;
    }

    boolean level(double y) {
        if (swims) {
            return y > low() && y < high();
        }
        return climbs ? y >= height && y < height + 1.0 : Math.abs(y - height) < LEVEL;
    }

    public boolean holds(FastPlayer p) {
        return level(p.posY) && rises(p.motionY) && floats(p.posY, p.motionY) && p.posX >= box[0] && p.posX <= box[1] && p.posZ >= box[2] && p.posZ <= box[3];
    }

    public boolean soaks(FastPlayer p, FastWorld world) {
        return holds(p) && dipsInto(p, world);
    }

    boolean reached(FastPlayer p, FastWorld world) {
        boolean inside = p.posX >= box[0] - EDGE && p.posX <= box[1] + EDGE && p.posZ >= box[2] - EDGE && p.posZ <= box[3] + EDGE;
        if (!inside || p.onGround == climbs || !rises(p.motionY) || !level(p.posY) || !floats(p.posY, p.motionY) || !carries(p)) {
            return false;
        }
        return dipsInto(p, world) || swims && rises > 0.0 || !climbs || !swims && world.at((int) Math.floor(p.posX), (int) Math.floor(p.posY), (int) Math.floor(p.posZ)).has(BlockKind.LADDER);
    }
}

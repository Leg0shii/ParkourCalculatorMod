package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.Constants;
import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.Arrays;

public class Movement263 extends Movement189 {

    public static final int OTHER_RULES = 1 << 14;

    public static final int MEDIUM_SOFT_WALL = 1 << 8;
    public static final int MEDIUM_REFUSED = 1 << 9;
    private static final int LEFT_BEHIND = 1 << 10;
    private static final int LEFT_X = 11;
    private static final int LEFT_Z = 14;
    private static final int LEFT_Y = 17;
    private static final int EYES_WET = 1 << 20;

    public static final int PLAIN_WATER = 1 << 15;
    public static final int STURDY_NORTH = 1 << 16;
    public static final int STURDY_EAST = 1 << 17;
    public static final int STURDY_SOUTH = 1 << 18;
    public static final int STURDY_WEST = 1 << 19;
    public static final int HONEY = 1 << 20;
    private static final int GRAIN = 21;
    private static final int STURDY = STURDY_NORTH | STURDY_EAST | STURDY_SOUTH | STURDY_WEST;
    private static final int[] SIDE_X = {0, 1, 0, -1};
    private static final int[] SIDE_Z = {-1, 0, 1, 0};

    private static final int FLUID = BlockKind.WATER | BlockKind.LAVA;
    private static final float HALF_WIDTH = 0.3F;
    private static final float STAND_HEIGHT = 1.8F;
    private static final float SWIM_HEIGHT = 0.6F;
    static final float STEP = 0.6F;
    static final double EPS = 1.0E-7D;
    static final double SAME = 1.0E-5F;
    private static final double SPEED_CUT_SQ = 9.0E-6D;
    private static final double LADDER_SPEED = 0.15F;
    private static final double BELOW_LEGACY = 0.2F;
    private static final double BELOW_PUSH = 0.500001F;
    private static final double INSIDE_EPS = 1.0E-5F;
    private static final float GROUND_FACTOR = 0.21600002F;
    static final float DEGREES = 0.017453292F;
    private static final double SLOW_BLOCK_FACTOR = 0.4F;
    static final float HONEY_JUMP = 0.5F;
    private static final double HONEY_TOP = 0.9375D;
    private static final double HONEY_REACH = 0.4375D + (double) HALF_WIDTH;
    static final double SLIDE = 0.05D;
    static final double SLIDE_FROM = 0.08D;
    static final double SLIDE_BRAKES = 0.13D;
    private static final double BED_BOUNCE = 0.75F;
    private static final double FALL_DRAG = 0.98F;
    private static final double LIQUID_LIFT = 0.04F;
    private static final double SHALLOW = 0.4D;
    private static final double WATER_FLOW = 0.014D;
    private static final double LEAST_FLOW = 0.0045000000000000005D;
    private static final double WATER_HOP = 0.3F;
    private static final double WATER_HOP_ROOM = 0.6F;
    private static final double WEB_FALL = 0.05F;
    private static final double SOFT_ANGLE = 0.13962634F;
    private static final float[][] INPUT = inputs();

    private float push = 1.0F;
    float spring = 1.0F;
    int gatherNear;
    int crossedNear;
    private double[] list = new double[6 * 64];
    private int listSize;
    private int[] grains = new int[64];
    private float[] heights = new float[32];
    double outX, outY, outZ;
    private int groundX, groundY, groundZ;
    private FastWorld seenWorld;
    private int seenVersion;
    private double seenX, seenY, seenZ;
    private boolean seenStand;
    private boolean seenGround;
    double depth;
    boolean eyesWet;
    boolean slides;
    double flowX, flowY, flowZ;

    public Movement263(FastWorld world) {
        super(world);
    }

    public static BlockKind kind(String id, int meta, float slipperiness, double[] boxes, boolean waterlogged) {
        String name = id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
        int flags = 0;
        if (name.equals("air") || name.equals("cave_air") || name.equals("void_air")) flags |= BlockKind.AIR;
        if (name.equals("ladder") || name.equals("vine") || name.startsWith("weeping_vines")
                || name.startsWith("twisting_vines") || name.startsWith("cave_vines")) {
            flags |= BlockKind.LADDER;
        }
        if (name.equals("cobweb")) flags |= BlockKind.WEB;
        if (name.equals("soul_sand")) flags |= BlockKind.SOUL_SAND;
        if (name.equals("slime_block")) flags |= BlockKind.SLIME;
        if (name.endsWith("_bed") && !name.equals("straw_bed") || name.equals("shelf_mushroom")) flags |= BlockKind.BED;
        if (name.equals("water") || waterlogged) flags |= BlockKind.WATER;
        if (name.equals("lava")) flags |= BlockKind.LAVA;
        if (name.endsWith("_fence") || name.endsWith("_fence_gate") || name.endsWith("_wall")) flags |= BlockKind.FENCE_LIKE;
        if (name.endsWith("trapdoor") && (meta & 4) != 0) flags |= BlockKind.HATCH;
        if (name.equals("water")) flags |= PLAIN_WATER;
        if (name.equals("honey_block")) flags |= HONEY | BlockKind.WEB;
        if (name.equals("powder_snow") || name.equals("sweet_berry_bush")
                || name.equals("scaffolding") || name.equals("bubble_column")) {
            flags |= OTHER_RULES | BlockKind.WEB;
        }
        if (boxes.length > 0) flags |= BlockKind.SOLID;
        if (holdsWater(name, boxes.length > 0)) flags |= BlockKind.BLOCKS_MOVEMENT;
        if (name.equals("soul_sand") || name.equals("mud") || name.equals("snow") && boxes.length > 0 && boxes[4] == 0.875D) {
            flags |= STURDY;
        } else if (!name.endsWith("leaves") && !name.equals("ice") && !name.equals("frosted_ice")
                && !name.equals("chorus_flower")) {
            flags |= sturdy(boxes);
        }
        flags |= (mixed(name) > 0 ? mixed(name) : grain(boxes)) << GRAIN;
        return new BlockKind(id, meta, flags, slipperiness, boxes);
    }

    private static boolean holdsWater(String name, boolean boxed) {
        if (!boxed) {
            return name.endsWith("_sign") || name.endsWith("_banner") || name.endsWith("pressure_plate")
                    || name.endsWith("_fence_gate") || name.endsWith("_wall") || name.equals("sculk_vein")
                    || name.startsWith("dead_") && name.contains("coral");
        }
        return !(name.equals("ladder") || name.endsWith("carpet") || name.endsWith("candle") || name.endsWith("_skull")
                || name.endsWith("_head") && !name.equals("piston_head") || name.startsWith("potted_")
                || name.equals("flower_pot") || name.equals("snow") || name.equals("repeater") || name.equals("comparator")
                || name.equals("lily_pad") || name.equals("end_rod") || name.equals("cocoa") || name.startsWith("chorus_")
                || name.equals("azalea") || name.equals("flowering_azalea") || name.equals("big_dripleaf")
                || name.equals("heavy_core") || name.equals("sea_pickle") || name.equals("scaffolding")
                || name.equals("pitcher_crop") || name.equals("shelf_mushroom") || name.endsWith("copper_golem_statue"));
    }

    private static int mixed(String name) {
        if (name.endsWith("anvil") || name.endsWith("cauldron") || name.equals("hopper") || name.equals("grindstone")
                || name.equals("straw_bed")) return 4;
        return name.endsWith("lantern") && !name.equals("sea_lantern") && !name.equals("jack_o_lantern")
                || name.equals("bell") ? 8 : 0;
    }

    private static int grain(double[] boxes) {
        int bits = 0;
        for (int i = 0; i < boxes.length; i++) {
            double eighths = boxes[i] * 8.0D;
            if (boxes[i] < 0.0D || boxes[i] > 1.0D || eighths != Math.rint(eighths)) return 0;
            if (i % 3 == 1) bits |= (int) eighths;
        }
        if (boxes.length == 0) return 0;
        return (bits & 1) != 0 ? 8 : (bits & 2) != 0 ? 4 : (bits & 4) != 0 ? 2 : 0;
    }

    private static int sturdy(double[] boxes) {
        double north = 0.0D, east = 0.0D, south = 0.0D, west = 0.0D;
        for (int o = 0; o < boxes.length; o += 6) {
            double high = Math.min(1.0D, boxes[o + 4]) - Math.max(0.0D, boxes[o + 1]);
            double alongX = (boxes[o + 3] - boxes[o]) * high;
            double alongZ = (boxes[o + 5] - boxes[o + 2]) * high;
            if (boxes[o + 2] <= 0.0D) north += alongX;
            if (boxes[o + 3] >= 1.0D) east += alongZ;
            if (boxes[o + 5] >= 1.0D) south += alongX;
            if (boxes[o] <= 0.0D) west += alongZ;
        }
        double full = 1.0D - EPS;
        return (north >= full ? STURDY_NORTH : 0) | (east >= full ? STURDY_EAST : 0)
                | (south >= full ? STURDY_SOUTH : 0) | (west >= full ? STURDY_WEST : 0);
    }

    public static boolean refused(FastPlayer p) {
        return (p.medium & MEDIUM_REFUSED) != 0;
    }

    public static boolean softWall(FastPlayer p) {
        return (p.medium & MEDIUM_SOFT_WALL) != 0;
    }

    @Override
    public MovementRules rules() {
        return MovementRules.V26_3;
    }

    @Override
    double speedCut() {
        return MovementRules.SPEED_CUT_1_12;
    }

    @Override
    double sneakProbe() {
        return MovementRules.STEP_HEIGHT;
    }

    @Override
    boolean lowSneak() {
        return true;
    }

    @Override
    boolean foldedYaw() {
        return true;
    }

    @Override
    boolean bouncyBeds() {
        return true;
    }

    @Override
    boolean hatchLadders() {
        return true;
    }

    @Override
    boolean openLiquidEdge() {
        return true;
    }

    @Override
    boolean facedFlow() {
        return true;
    }

    @Override
    int climbNear() {
        return BlockKind.LADDER | FastWorld.NEAR_HATCH;
    }

    @Override
    public Movement189 boost(float value) {
        push = value;
        return super.boost(value);
    }

    @Override
    public Movement189 lift(float value) {
        spring = value;
        return super.lift(value);
    }

    @Override
    public void setPosition(FastPlayer p, double x, double y, double z) {
        place(p, x, y, z);
        p.medium &= MEDIUM_SOFT_WALL | MEDIUM_REFUSED;
    }

    private static void place(FastPlayer p, double x, double y, double z) {
        p.posX = x;
        p.posY = y;
        p.posZ = z;
        p.minX = x - (double) HALF_WIDTH;
        p.minY = y;
        p.minZ = z - (double) HALF_WIDTH;
        p.maxX = x + (double) HALF_WIDTH;
        p.maxY = y + (double) (p.lowBox ? MovementRules.CROUCH_HEIGHT : STAND_HEIGHT);
        p.maxZ = z + (double) HALF_WIDTH;
    }

    @Override
    public void reset(FastPlayer p, double x, double y, double z, double vx, double vy, double vz, float yaw) {
        p.medium = 0;
        p.inWater = false;
        p.inWeb = false;
        p.onGround = false;
        p.sprinting = false;
        p.collidedHorizontally = false;
        p.collidedVertically = false;
        p.jumpTicks = 0;
        p.fallDistance = 0.0F;
        super.reset(p, x, y, z, vx, vy, vz, yaw);
    }

    @Override
    public void tick(FastPlayer p, int keys) {
        RunGroup.check();
        if (SimTrace.ON) SimTrace.tick();
        if (p.follows) {
            p.yaw = FacingTurn.follow(p.facing, p.yaw);
            p.facing = p.yaw;
        }
        int near = near(p);
        if (refused(p) || (near & BlockKind.LAVA) != 0 && touchesFluid(p, BlockKind.LAVA)
                || (near & BlockKind.WEB) != 0 && touchesOtherRules(p)) {
            refuse(p);
            return;
        }
        boolean under = (p.medium & EYES_WET) != 0;
        soak(p, near);
        if (p.sprinting && under && world().at(floor(p.posX), floor(p.posY), floor(p.posZ)).has(BlockKind.WATER)) {
            refuse(p);
            return;
        }
        boolean wasSneaking = p.prevSneak;
        boolean wasForward = pressedForward(p.prevMoveForward);
        if (!seen(p)) {
            look(p);
        }
        boolean stands = seenStand;
        boolean crouching = (wasSneaking || !stands) && (stands || fits(p, MovementRules.CROUCH_HEIGHT));
        int forward = axis((keys & W) != 0, (keys & S) != 0);
        int strafe = axis((keys & A) != 0, (keys & D) != 0);
        sprintMachine(p, keys, forward, wasSneaking, wasForward, crouching, under);
        p.prevSneak = (keys & SNEAK) != 0;
        p.sneaking = p.prevSneak;
        p.prevMoveForward = pressed(forward, crouching);
        float[] input = keyInput()[(crouching ? 9 : 0) + (forward + 1) * 3 + strafe + 1];
        p.moveStrafe = input[0];
        p.moveForward = input[1];

        if (p.inWater && p.sneaking) p.motionY += -LIQUID_LIFT;
        if (p.jumpTicks > 0) p.jumpTicks--;
        rest(p);
        if (Math.abs(p.motionY) < MovementRules.SPEED_CUT_1_12) p.motionY = 0.0D;
        boolean jumping = (keys & JUMP) != 0;
        if (jumping) {
            if (p.inWater && (!p.onGround || depth > SHALLOW)) {
                p.motionY += LIQUID_LIFT;
            } else if (p.onGround && p.jumpTicks == 0) {
                jump(p);
                p.jumpTicks = 10;
            }
        } else {
            p.jumpTicks = 0;
        }
        slides = false;
        double fromX = p.posX, fromY = p.posY, fromZ = p.posZ;
        if (p.inWater) {
            swim(p);
        } else {
            travel(p, jumping, near);
        }
        touch(p, fromX, fromY, fromZ);
        if (eyesWet) p.medium |= EYES_WET;
        pose(p, stands && !p.lowBox);
        p.jumpMovementFactor = p.sprinting ? Constants.AIR_SPEED_F : Constants.AIR_SPEED_NO_SPRINT_F;
        if ((near(p) & BlockKind.LAVA) != 0 && touchesFluid(p, BlockKind.LAVA)) {
            p.medium |= MEDIUM_REFUSED;
        }
    }

    boolean pressedForward(float before) {
        return before > SAME;
    }

    float pressed(int forward, boolean crouching) {
        return forward;
    }

    float[][] keyInput() {
        return INPUT;
    }

    void rest(FastPlayer p) {
        if (p.motionX * p.motionX + p.motionZ * p.motionZ < SPEED_CUT_SQ) {
            p.motionX = 0.0D;
            p.motionZ = 0.0D;
        }
    }

    float sin(float rad) {
        return McSineTable.sinStep262(rad);
    }

    float cos(float rad) {
        return McSineTable.cosStep262(rad);
    }

    void touch(FastPlayer p, double fromX, double fromY, double fromZ) {
        drag(p);
        if (slides && !p.onGround) slide(p);
    }

    final void drag(FastPlayer p) {
        if (p.onGround && !p.sneaking && Math.abs(p.motionY) < 0.1D && below(p).has(BlockKind.SLIME)) {
            double slow = 0.4D + Math.abs(p.motionY) * 0.2D;
            p.motionX *= slow;
            p.motionZ *= slow;
        }
    }

    private int near(FastPlayer p) {
        return world().near(floor(p.minX), floor(p.minY) - 1, floor(p.minZ), floor(p.maxX), floor(p.maxY), floor(p.maxZ));
    }

    private boolean seen(FastPlayer p) {
        return seenWorld == world() && seenVersion == seenWorld.version()
                && seenX == p.posX && seenY == p.posY && seenZ == p.posZ;
    }

    private void look(FastPlayer p) {
        remember(p, fits(p, STAND_HEIGHT));
        seenGround = false;
    }

    private void remember(FastPlayer p, boolean stands) {
        seenWorld = world();
        seenVersion = seenWorld.version();
        seenX = p.posX;
        seenY = p.posY;
        seenZ = p.posZ;
        seenStand = stands;
    }

    private static void refuse(FastPlayer p) {
        p.medium |= MEDIUM_REFUSED;
        p.motionX = 0.0D;
        p.motionY = 0.0D;
        p.motionZ = 0.0D;
        p.sprinting = false;
        p.onGround = false;
    }

    private static int axis(boolean positive, boolean negative) {
        if (positive == negative) return 0;
        return positive ? 1 : -1;
    }

    private static float[][] inputs() {
        float[][] out = new float[18][];
        for (int i = 0; i < 18; i++) {
            int forward = i % 9 / 3 - 1;
            int strafe = i % 3 - 1;
            out[i] = input(strafe, forward, i >= 9);
        }
        return out;
    }

    private static float[] input(float x, float y, boolean crouching) {
        float n = (float) Math.sqrt((double) (x * x + y * y));
        if (n < 1.0E-4F) return new float[] {0.0F, 0.0F};
        x = x / n * 0.98F;
        y = y / n * 0.98F;
        if (crouching) {
            x *= 0.3F;
            y *= 0.3F;
        }
        float length = (float) Math.sqrt((double) (x * x + y * y));
        float unit = 1.0F / length;
        x *= unit;
        y *= unit;
        float ax = Math.abs(x);
        float ay = Math.abs(y);
        float tan = ay > ax ? ax / ay : ay / ax;
        float reach = Math.min(length * (float) Math.sqrt((double) (1.0F + tan * tan)), 1.0F);
        return new float[] {x * reach, y * reach};
    }

    void sprintMachine(FastPlayer p, int keys, int forward, boolean wasSneaking, boolean wasForward,
                                      boolean crouching, boolean under) {
        boolean shallow = p.inWater && !under;
        int window = p.sprintToggleTimer > 0 ? p.sprintToggleTimer - 1 : 0;
        if (wasSneaking || (keys & S) != 0) window = 0;
        if (!p.sprinting && forward > 0 && !shallow && (!crouching || under)) {
            if (!wasForward) {
                if (window > 0) {
                    p.sprinting = true;
                } else {
                    window = 7;
                }
            }
            if ((keys & SPRINT) != 0) p.sprinting = true;
        }
        if (p.sprinting && (forward <= 0 || shallow || p.collidedHorizontally && !softWall(p))) {
            p.sprinting = false;
        }
        p.sprintToggleTimer = window;
        p.sprintingTicksLeft = 0;
    }

    final float power(FastPlayer p) {
        float power = 0.42F * spring;
        if (sticky(p)) power *= HONEY_JUMP;
        if (p.jumpBoost > 0) power += 0.1F * (float) p.jumpBoost;
        return power;
    }

    void jump(FastPlayer p) {
        float power = power(p);
        p.motionY = Math.max((double) power, p.motionY);
        if (p.sprinting) {
            float rad = p.yaw * DEGREES;
            p.motionX += (double) -sin(rad) * 0.2D;
            p.motionZ += (double) cos(rad) * 0.2D;
        }
    }

    private boolean sticky(FastPlayer p) {
        FastWorld w = world();
        if (w.at(floor(p.posX), floor(p.posY), floor(p.posZ)).has(HONEY)) return true;
        if (p.onGround) {
            findGround(p);
            return w.at(groundX, floor(p.posY - BELOW_PUSH), groundZ).has(HONEY);
        }
        return w.at(floor(p.posX), floor(p.posY - BELOW_PUSH), floor(p.posZ)).has(HONEY);
    }

    void slide(FastPlayer p) {
        double fall = p.motionY / FALL_DRAG + SLIDE_FROM;
        if (fall >= -SLIDE_FROM) return;
        if (fall < -SLIDE_BRAKES) {
            double slow = -SLIDE / fall;
            p.motionX *= slow;
            p.motionZ *= slow;
        }
        p.motionY = (-SLIDE - SLIDE_FROM) * FALL_DRAG;
        p.fallDistance = 0.0F;
    }

    void fall(FastPlayer p, double dy) {
        if (dy < 0.0D && !p.inWater) p.fallDistance = (float) ((double) p.fallDistance - dy);
    }

    void splash(FastPlayer p, int near) {
        soak(p, near);
    }

    double leastLength() {
        return SAME;
    }

    void soak(FastPlayer p, int near) {
        p.inWater = false;
        depth = 0.0D;
        eyesWet = false;
        if ((near & BlockKind.WATER) == 0) return;
        FastWorld w = world();
        double minY = p.minY + 0.001D;
        double eyes = p.posY + (double) (p.lowBox ? 1.27F : 1.62F);
        int x0 = floor(p.minX + 0.001D), y0 = floor(minY), z0 = floor(p.minZ + 0.001D);
        int x1 = ceil(p.maxX - 0.001D), y1 = ceil(p.maxY - 0.001D), z1 = ceil(p.maxZ - 0.001D);
        int feetX = floor(p.posX), feetZ = floor(p.posZ);
        double fx = 0.0D, fy = 0.0D, fz = 0.0D;
        int count = 0;
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    BlockKind kind = w.at(x, y, z);
                    if (!kind.has(BlockKind.WATER)) continue;
                    double top = (double) y + fluidHeight(kind, w.at(x, y + 1, z));
                    if (top < minY) continue;
                    if (x == feetX && z == feetZ && eyes >= (double) y && eyes <= top) eyesWet = true;
                    depth = Math.max(top - p.minY, depth);
                    flow(w, kind, x, y, z);
                    if (depth < SHALLOW) {
                        flowX *= depth;
                        flowY *= depth;
                        flowZ *= depth;
                    }
                    fx += flowX;
                    fy += flowY;
                    fz += flowZ;
                    count++;
                }
            }
        }
        if (depth <= 0.0D) return;
        p.inWater = true;
        p.fallDistance = 0.0F;
        if (fx * fx + fy * fy + fz * fz < SAME) return;
        double share = 1.0D / (double) count;
        fx = fx * share * WATER_FLOW;
        fy = fy * share * WATER_FLOW;
        fz = fz * share * WATER_FLOW;
        double length = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (Math.abs(p.motionX) < 0.003D && Math.abs(p.motionZ) < 0.003D && length < LEAST_FLOW) {
            if (length < SAME) {
                fx = fy = fz = 0.0D;
            } else {
                fx = fx / length * LEAST_FLOW;
                fy = fy / length * LEAST_FLOW;
                fz = fz / length * LEAST_FLOW;
            }
        }
        p.motionX += fx;
        p.motionY += fy;
        p.motionZ += fz;
    }

    final void flow(FastWorld w, BlockKind kind, int x, int y, int z) {
        double sumX = 0.0D, sumZ = 0.0D;
        float own = ownHeight(kind);
        for (int i = 0; i < 4; i++) {
            BlockKind beside = w.at(x + SIDE_X[i], y, z + SIDE_Z[i]);
            if (beside.has(BlockKind.LAVA)) continue;
            float drop = 0.0F;
            if (beside.has(BlockKind.WATER)) {
                drop = own - ownHeight(beside);
            } else if (!beside.has(BlockKind.BLOCKS_MOVEMENT)) {
                BlockKind lower = w.at(x + SIDE_X[i], y - 1, z + SIDE_Z[i]);
                if (lower.has(BlockKind.WATER)) drop = own - (ownHeight(lower) - 0.8888889F);
            }
            if (drop != 0.0F) {
                sumX += (double) ((float) SIDE_X[i] * drop);
                sumZ += (double) ((float) SIDE_Z[i] * drop);
            }
        }
        flowX = sumX;
        flowY = 0.0D;
        flowZ = sumZ;
        if (kind.has(PLAIN_WATER) && kind.meta >= 8) {
            for (int i = 0; i < 4; i++) {
                if (wall(w.at(x + SIDE_X[i], y, z + SIDE_Z[i]), i) || wall(w.at(x + SIDE_X[i], y + 1, z + SIDE_Z[i]), i)) {
                    unitFlow();
                    flowY -= 6.0D;
                    break;
                }
            }
        }
        unitFlow();
    }

    private static boolean wall(BlockKind kind, int side) {
        return (kind.flags & STURDY_NORTH << side) != 0 && !kind.has(BlockKind.WATER);
    }

    private void unitFlow() {
        double length = Math.sqrt(flowX * flowX + flowY * flowY + flowZ * flowZ);
        if (length < leastLength()) {
            flowX = 0.0D;
            flowY = 0.0D;
            flowZ = 0.0D;
        } else {
            flowX /= length;
            flowY /= length;
            flowZ /= length;
        }
    }

    private void push(FastPlayer p, float speed) {
        double sx = p.moveStrafe;
        double sz = p.moveForward;
        double length = sx * sx + sz * sz;
        if (length < EPS) return;
        if (length > 1.0D) {
            length = Math.sqrt(length);
            sx /= length;
            sz /= length;
        }
        sx *= (double) speed;
        sz *= (double) speed;
        float rad = p.yaw * DEGREES;
        double sin = sin(rad);
        double cos = cos(rad);
        p.motionX += sx * cos - sz * sin;
        p.motionZ += sz * cos + sx * sin;
    }

    private void swim(FastPlayer p) {
        boolean falling = p.motionY <= 0.0D;
        double oldY = p.posY;
        p.medium = MEDIUM_WATER | (p.inWeb ? MEDIUM_WEB : 0);
        push(p, 0.02F);
        move(p, p.motionX, p.motionY, p.motionZ);
        if (p.collidedHorizontally && climbs(p)) p.motionY = MovementRules.LADDER_CLIMB;
        double drag = p.sprinting ? 0.9F : 0.8F;
        p.motionX *= drag;
        p.motionY *= (double) 0.8F;
        p.motionZ *= drag;
        if (!p.sprinting) {
            double sink = MovementRules.GRAVITY / 16.0D;
            if (falling && Math.abs(p.motionY - 0.005D) >= 0.003D && Math.abs(p.motionY - sink) < 0.003D) {
                p.motionY = -0.003D;
            } else {
                p.motionY -= sink;
            }
        }
        if (p.collidedHorizontally && free(p, p.motionX, p.motionY + WATER_HOP_ROOM - p.posY + oldY, p.motionZ)) {
            p.motionY = WATER_HOP;
        }
    }

    private boolean free(FastPlayer p, double dx, double dy, double dz) {
        double minX = p.minX + dx, minY = p.minY + dy, minZ = p.minZ + dz;
        double maxX = p.maxX + dx, maxY = p.maxY + dy, maxZ = p.maxZ + dz;
        if (!clear(minX, minY, minZ, maxX, maxY, maxZ)) return false;
        FastWorld w = world();
        int x1 = lastCell(maxX), y1 = lastCell(maxY), z1 = lastCell(maxZ);
        for (int x = floor(minX); x <= x1; x++) {
            for (int y = floor(minY); y <= y1; y++) {
                for (int z = floor(minZ); z <= z1; z++) {
                    if (w.at(x, y, z).has(FLUID)) return false;
                }
            }
        }
        return true;
    }

    int lastCell(double max) {
        return floor(max);
    }

    private void travel(FastPlayer p, boolean jumping, int near) {
        FastWorld w = world();
        int medium = p.inWeb ? MEDIUM_WEB : 0;
        float speed;
        float drag;
        if (p.onGround) {
            findGround(p);
            float slip = w.at(groundX, floor(p.posY - BELOW_PUSH), groundZ).slipperiness;
            drag = slip * 0.91F;
            speed = Constants.attrValueF(Math.max(0, p.speed), Math.max(0, p.slowness), p.sprinting)
                    * (GROUND_FACTOR / (slip * slip * slip));
        } else {
            drag = 0.91F;
            speed = p.sprinting ? Constants.AIR_SPEED_F : Constants.AIR_SPEED_NO_SPRINT_F;
        }
        if (push != 1.0F) speed *= push;
        push(p, speed);
        if ((near & climbNear()) != 0 && climbs(p)) {
            medium |= MEDIUM_LADDER;
            p.fallDistance = 0.0F;
            p.motionX = Math.max(-LADDER_SPEED, Math.min(LADDER_SPEED, p.motionX));
            p.motionZ = Math.max(-LADDER_SPEED, Math.min(LADDER_SPEED, p.motionZ));
            p.motionY = Math.max(p.motionY, -LADDER_SPEED);
            if (p.motionY < 0.0D && p.sneaking) p.motionY = 0.0D;
        }
        p.medium = medium;
        move(p, p.motionX, p.motionY, p.motionZ);
        if ((p.collidedHorizontally || jumping) && climbs(p)) {
            p.motionY = MovementRules.LADDER_CLIMB;
        }
        p.motionY = (p.motionY - MovementRules.GRAVITY) * (double) 0.98F;
        p.motionX *= (double) drag;
        p.motionZ *= (double) drag;
    }

    private boolean climbs(FastPlayer p) {
        int x = floor(p.posX), y = floor(p.posY), z = floor(p.posZ);
        BlockKind kind = world().at(x, y, z);
        return kind.has(BlockKind.LADDER) || kind.climbsFrom(world().at(x, y - 1, z));
    }

    void holdEdge(FastPlayer p, double x, double y, double z) {
        outX = x;
        outZ = z;
        if (y > 0.0D || !(p.onGround || p.fallDistance < STEP && !falls(p, 0.0D, 0.0D, STEP - p.fallDistance))) return;
        double stepX = Math.signum(x) * 0.05D;
        double stepZ = Math.signum(z) * 0.05D;
        while (x != 0.0D && falls(p, x, 0.0D, STEP)) {
            x = Math.abs(x) <= 0.05D ? 0.0D : x - stepX;
        }
        while (z != 0.0D && falls(p, 0.0D, z, STEP)) {
            z = Math.abs(z) <= 0.05D ? 0.0D : z - stepZ;
        }
        while (x != 0.0D && z != 0.0D && falls(p, x, z, STEP)) {
            x = Math.abs(x) <= 0.05D ? 0.0D : x - stepX;
            z = Math.abs(z) <= 0.05D ? 0.0D : z - stepZ;
        }
        outX = x;
        outZ = z;
    }

    boolean arrives(double wanted, double moved) {
        return moved > EPS || wanted - moved < EPS;
    }

    private void move(FastPlayer p, double x, double y, double z) {
        if (p.inWeb) {
            p.inWeb = false;
            x *= 0.25D;
            y *= WEB_FALL;
            z *= 0.25D;
            p.motionX = 0.0D;
            p.motionY = 0.0D;
            p.motionZ = 0.0D;
        }
        if (p.sneaking) {
            holdEdge(p, x, y, z);
            x = outX;
            z = outZ;
        }
        collide(p, x, y, z);
        double dx = outX, dy = outY, dz = outZ;
        double minX = p.minX, minY = p.minY, minZ = p.minZ, maxX = p.maxX, maxY = p.maxY, maxZ = p.maxZ;
        double moved = dx * dx + dy * dy + dz * dz;
        if (arrives(x * x + y * y + z * z, moved)) {
            place(p, p.posX + dx, p.posY + dy, p.posZ + dz);
        }
        boolean wallX = !same(x, dx);
        boolean wallZ = !same(z, dz);
        p.collidedHorizontally = wallX || wallZ;
        p.collidedVertically = y != dy;
        p.onGround = p.collidedVertically && y < 0.0D;
        if (p.collidedHorizontally && soft(p, dx, dz)) p.medium |= MEDIUM_SOFT_WALL;
        seenGround = false;
        if (p.onGround) support(p, dx, dz);
        if (!p.inWater && (crossedNear & BlockKind.WATER) != 0) splash(p, crossedNear);
        if ((crossedNear & BlockKind.LAVA) != 0 && touchesFluid(p, BlockKind.LAVA)) p.medium |= MEDIUM_REFUSED;
        fall(p, dy);
        if (p.onGround) p.fallDistance = 0.0F;
        if (wallX) p.motionX = -p.motionX * 0.0D;
        if (wallZ) p.motionZ = -p.motionZ * 0.0D;
        if (p.collidedVertically) land(p, dy);
        settle(p, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ, Math.abs(x) < Math.abs(z));
    }

    void settle(FastPlayer p, double dx, double dy, double dz, double minX, double minY, double minZ,
                double maxX, double maxY, double maxZ, boolean zFirst) {
        slowDown(p);
        inside(p, minX, minY, minZ, maxX, maxY, maxZ, dx, dy, dz, zFirst);
    }

    void land(FastPlayer p, double dy) {
        double bounce = p.onGround && !p.sneaking && -p.motionY > MovementRules.GRAVITY ? bounce(below(p)) : 0.0D;
        if (bounce > 0.0D) {
            double share = dy / p.motionY;
            p.motionY = (share * MovementRules.GRAVITY - p.motionY) * (1.0D + share * (FALL_DRAG - 1.0D)) * bounce;
        } else {
            p.motionY = 0.0D;
        }
    }

    private static boolean same(double a, double b) {
        return Math.abs(b - a) < SAME;
    }

    final void slowDown(FastPlayer p) {
        BlockKind in = world().at(floor(p.posX), floor(p.posY), floor(p.posZ));
        BlockKind slow = in;
        if (!in.has(BlockKind.SOUL_SAND | HONEY | PLAIN_WATER)) {
            if (p.onGround) {
                slow = world().at(groundX, floor(p.posY - BELOW_PUSH), groundZ);
            } else {
                slow = world().at(floor(p.posX), floor(p.posY - BELOW_PUSH), floor(p.posZ));
            }
        }
        if (slow.has(OTHER_RULES)) p.medium |= MEDIUM_REFUSED;
        if (slow.has(BlockKind.SOUL_SAND | HONEY)) {
            p.medium |= MEDIUM_SOUL_SAND;
            p.motionX *= SLOW_BLOCK_FACTOR;
            p.motionZ *= SLOW_BLOCK_FACTOR;
        }
    }

    private boolean soft(FastPlayer p, double dx, double dz) {
        float rad = p.yaw * DEGREES;
        double sin = sin(rad);
        double cos = cos(rad);
        double gx = (double) p.moveStrafe * cos - (double) p.moveForward * sin;
        double gz = (double) p.moveForward * cos + (double) p.moveStrafe * sin;
        double a = gx * gx + gz * gz;
        double b = dx * dx + dz * dz;
        if (a < SAME || b < SAME) return false;
        return Math.acos((gx * dx + gz * dz) / Math.sqrt(a * b)) < SOFT_ANGLE;
    }

    private static double bounce(BlockKind kind) {
        return kind.has(BlockKind.SLIME) ? 1.0D : kind.has(BlockKind.BED) ? BED_BOUNCE : 0.0D;
    }

    final BlockKind below(FastPlayer p) {
        int y = floor(p.posY - BELOW_LEGACY);
        if (!p.onGround) return world().at(floor(p.posX), y, floor(p.posZ));
        BlockKind ground = world().at(groundX, groundY, groundZ);
        return ground.has(BlockKind.FENCE_LIKE) ? ground : world().at(groundX, y, groundZ);
    }

    private void support(FastPlayer p, double dx, double dz) {
        seenGround = supportUnder(p, 0.0D, 0.0D);
        if (seenGround) return;
        int x = floor(p.posX), y = floor(p.posY), z = floor(p.posZ);
        if (supportUnder(p, -dx, -dz)) {
            int ox = groundX - x + 3, oy = groundY - y + 3, oz = groundZ - z + 3;
            if (((ox | oy | oz) & ~7) == 0) {
                p.medium |= LEFT_BEHIND | ox << LEFT_X | oz << LEFT_Z | oy << LEFT_Y;
            }
            return;
        }
        ground(p);
    }

    private void findGround(FastPlayer p) {
        if ((p.medium & LEFT_BEHIND) != 0) {
            groundX = floor(p.posX) + (p.medium >> LEFT_X & 7) - 3;
            groundY = floor(p.posY) + (p.medium >> LEFT_Y & 7) - 3;
            groundZ = floor(p.posZ) + (p.medium >> LEFT_Z & 7) - 3;
            return;
        }
        if (seenGround && seen(p)) return;
        if (!supportUnder(p, 0.0D, 0.0D)) ground(p);
    }

    private void ground(FastPlayer p) {
        groundX = floor(p.posX);
        groundY = floor(p.posY - BELOW_LEGACY);
        groundZ = floor(p.posZ);
    }

    private boolean supportUnder(FastPlayer p, double sx, double sz) {
        double minX = p.minX + sx, minY = p.minY - 1.0E-6D, minZ = p.minZ + sz;
        double maxX = p.maxX + sx, maxY = p.minY, maxZ = p.maxZ + sz;
        FastWorld w = world();
        double best = Double.MAX_VALUE;
        boolean found = false;
        int x0 = floor(minX), y0 = floor(minY) - 1, z0 = floor(minZ);
        int x1 = floor(maxX), y1 = floor(maxY), z1 = floor(maxZ);
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    if (y == y0 && !w.tallAt(x, y, z)) continue;
                    BlockKind kind = w.at(x, y, z);
                    if (kind.boxCount == 0 || !touches(kind, x, y, z, minX, minY, minZ, maxX, maxY, maxZ)) continue;
                    double cx = (double) x + 0.5D - p.posX;
                    double cy = (double) y + 0.5D - p.posY;
                    double cz = (double) z + 0.5D - p.posZ;
                    double d = cx * cx + cy * cy + cz * cz;
                    if (d <= best) {
                        best = d;
                        found = true;
                        groundX = x;
                        groundY = y;
                        groundZ = z;
                    }
                }
            }
        }
        return found;
    }

    private void pose(FastPlayer p, boolean stood) {
        boolean stand = stood || fits(p, STAND_HEIGHT);
        remember(p, stand);
        boolean low;
        if (stand) {
            low = p.sneaking;
        } else if (fits(p, MovementRules.CROUCH_HEIGHT)) {
            low = true;
        } else {
            if (fits(p, SWIM_HEIGHT)) p.medium |= MEDIUM_REFUSED;
            return;
        }
        if (low != p.lowBox) {
            p.lowBox = low;
            place(p, p.posX, p.posY, p.posZ);
        }
    }

    private boolean fits(FastPlayer p, float height) {
        return clear(p.minX + EPS, p.minY + EPS, p.minZ + EPS, p.maxX - EPS, p.posY + (double) height - EPS, p.maxZ - EPS);
    }

    boolean falls(FastPlayer p, double x, double z, float depth) {
        return clear(p.minX + EPS + x, p.minY - (double) depth - EPS, p.minZ + EPS + z,
                p.maxX - EPS + x, p.minY, p.maxZ - EPS + z);
    }

    private boolean touchesFluid(FastPlayer p, int fluid) {
        FastWorld w = world();
        double minX = p.minX + 0.001D, minY = p.minY + 0.001D, minZ = p.minZ + 0.001D;
        double maxX = p.maxX - 0.001D, maxY = p.maxY - 0.001D, maxZ = p.maxZ - 0.001D;
        int x0 = floor(minX), y0 = floor(minY), z0 = floor(minZ);
        int x1 = ceil(maxX), y1 = ceil(maxY), z1 = ceil(maxZ);
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    BlockKind kind = w.at(x, y, z);
                    if (kind.has(fluid) && (double) y + fluidHeight(kind, w.at(x, y + 1, z)) >= p.minY) return true;
                }
            }
        }
        return false;
    }

    static double fluidHeight(BlockKind kind, BlockKind above) {
        int liquid = kind.flags & FLUID;
        if (above.has(liquid)) return 1.0D;
        return ownHeight(kind);
    }

    private static float ownHeight(BlockKind kind) {
        int amount = kind.boxCount > 0 || kind.meta == 0 || kind.meta >= 8 ? 8 : 8 - kind.meta;
        return (float) amount / 9.0F;
    }

    private boolean touchesOtherRules(FastPlayer p) {
        FastWorld w = world();
        int x0 = floor(p.minX), y0 = floor(p.minY), z0 = floor(p.minZ);
        int x1 = floor(p.maxX), y1 = floor(p.maxY), z1 = floor(p.maxZ);
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    if (w.at(x, y, z).has(OTHER_RULES)) return true;
                }
            }
        }
        if (!p.onGround) return false;
        findGround(p);
        return w.at(groundX, groundY, groundZ).has(OTHER_RULES)
                || w.at(groundX, floor(p.posY - BELOW_PUSH), groundZ).has(OTHER_RULES);
    }

    private void inside(FastPlayer p, double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                        double dx, double dy, double dz, boolean zFirst) {
        if ((crossedNear & BlockKind.WEB) == 0) return;
        crosses(p, minX, minY + Math.min(dy, 0.0D), minZ, maxX, maxY + Math.max(dy, 0.0D), maxZ);
        minY += dy;
        maxY += dy;
        double x0 = minX + Math.min(dx, 0.0D), x1 = maxX + Math.max(dx, 0.0D);
        double z0 = minZ + Math.min(dz, 0.0D), z1 = maxZ + Math.max(dz, 0.0D);
        if (zFirst) {
            crosses(p, minX, minY, z0, maxX, maxY, z1);
            crosses(p, x0, minY, minZ + dz, x1, maxY, maxZ + dz);
        } else {
            crosses(p, x0, minY, minZ, x1, maxY, maxZ);
            crosses(p, minX + dx, minY, z0, maxX + dx, maxY, z1);
        }
    }

    final void crosses(FastPlayer p, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        cells(p, floor(minX + INSIDE_EPS), floor(minY + INSIDE_EPS), floor(minZ + INSIDE_EPS),
                floor(maxX - INSIDE_EPS), floor(maxY - INSIDE_EPS), floor(maxZ - INSIDE_EPS));
    }

    final void cells(FastPlayer p, int x0, int y0, int z0, int x1, int y1, int z1) {
        FastWorld w = world();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    BlockKind kind = w.at(x, y, z);
                    if (kind.has(OTHER_RULES)) {
                        p.medium |= MEDIUM_REFUSED;
                    } else if (kind.has(HONEY)) {
                        slides |= p.posY <= (double) y + HONEY_TOP - EPS
                                && (Math.abs((double) x + 0.5D - p.posX) + EPS > HONEY_REACH
                                || Math.abs((double) z + 0.5D - p.posZ) + EPS > HONEY_REACH);
                    } else if (kind.has(BlockKind.WEB)) {
                        p.inWeb = true;
                        p.fallDistance = 0.0F;
                    }
                }
            }
        }
    }

    void collide(FastPlayer p, double x, double y, double z) {
        outX = x;
        outY = y;
        outZ = z;
        crossedNear = -1;
        if (x * x + y * y + z * z == 0.0D) return;
        gather(p.minX + Math.min(x, 0.0D), p.minY + Math.min(y, 0.0D), p.minZ + Math.min(z, 0.0D),
                p.maxX + Math.max(x, 0.0D), p.maxY + Math.max(y, 0.0D), p.maxZ + Math.max(z, 0.0D));
        crossedNear = gatherNear;
        slide(p.minX, p.minY, p.minZ, p.maxX, p.maxY, p.maxZ, x, y, z);
        boolean landed = y != outY && y < 0.0D;
        if (!(landed || p.onGround) || x == outX && z == outZ) return;
        double fx = outX, fy = outY, fz = outZ;
        double minY = p.minY, maxY = p.maxY;
        if (landed) {
            minY += fy;
            maxY += fy;
        }
        gather(p.minX + Math.min(x, 0.0D), landed ? minY : minY + (double) -1.0E-5F, p.minZ + Math.min(z, 0.0D),
                p.maxX + Math.max(x, 0.0D), maxY + (double) STEP, p.maxZ + Math.max(z, 0.0D));
        crossedNear |= gatherNear;
        int n = stepHeights(minY, (float) fy);
        double reach = fx * fx + fz * fz;
        for (int i = 0; i < n; i++) {
            slide(p.minX, minY, p.minZ, p.maxX, maxY, p.maxZ, x, (double) heights[i], z);
            if (outX * outX + outZ * outZ > reach) {
                outY -= p.minY - minY;
                return;
            }
        }
        outX = fx;
        outY = fy;
        outZ = fz;
    }

    private int stepHeights(double minY, float taken) {
        int n = 0;
        if (heights.length < listSize * 11) heights = new float[listSize * 22];
        for (int q = 0; q < listSize; q++) {
            int grain = grains[q];
            double bottom = grain > 0 ? Math.floor(list[q * 6 + 1]) : 0.0D;
            for (int e = -2; e <= (grain > 0 ? grain : -1); e++) {
                double top = e < 0 ? list[q * 6 + (e == -2 ? 1 : 4)] : bottom + (double) e / (double) grain;
                float f = (float) (top - minY);
                if (f < 0.0F || f == taken || f > STEP) continue;
                boolean known = false;
                for (int i = 0; i < n; i++) {
                    if (heights[i] == f) known = true;
                }
                if (!known) heights[n++] = f;
            }
        }
        Arrays.sort(heights, 0, n);
        return n;
    }

    final void slide(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double x, double y, double z) {
        outX = x;
        outY = y;
        outZ = z;
        if (listSize == 0) return;
        if (y != 0.0D) {
            outY = offset(1, minY, maxY, 0, minX, maxX, 2, minZ, maxZ, y);
            minY += outY;
            maxY += outY;
        }
        if (Math.abs(x) < Math.abs(z)) {
            outZ = offset(2, minZ, maxZ, 0, minX, maxX, 1, minY, maxY, z);
            if (x != 0.0D) outX = offset(0, minX, maxX, 1, minY, maxY, 2, minZ + outZ, maxZ + outZ, x);
        } else if (x != 0.0D) {
            outX = offset(0, minX, maxX, 1, minY, maxY, 2, minZ, maxZ, x);
            if (z != 0.0D) outZ = offset(2, minZ, maxZ, 0, minX + outX, maxX + outX, 1, minY, maxY, z);
        }
    }

    private double offset(int axis, double min, double max, int a, double minA, double maxA, int b, double minB, double maxB, double d) {
        double[] l = list;
        for (int o = 0; o < listSize * 6; o += 6) {
            if (Math.abs(d) < EPS && grains[o / 6] >= 0) return 0.0D;
            if (!(minA + EPS < l[o + a + 3] && maxA - EPS >= l[o + a] && minB + EPS < l[o + b + 3] && maxB - EPS >= l[o + b])) continue;
            if (d > 0.0D) {
                if (l[o + axis] > max - EPS) d = Math.min(d, l[o + axis] - max);
            } else if (l[o + axis + 3] <= min + EPS) {
                d = Math.max(d, l[o + axis + 3] - min);
            }
        }
        return d;
    }

    private static boolean touches(BlockKind kind, int x, int y, int z, double minX, double minY, double minZ,
                                   double maxX, double maxY, double maxZ) {
        double[] b = kind.boxes;
        double eps = kind.boxCount == 1 && b[4] == 1.0D && b[1] == 0.0D && b[0] == 0.0D && b[2] == 0.0D
                && b[3] == 1.0D && b[5] == 1.0D ? 0.0D : EPS;
        for (int o = 0; o < kind.boxCount * 6; o += 6) {
            if ((double) x + b[o + 3] - minX > eps && maxX - ((double) x + b[o]) > eps
                    && (double) y + b[o + 4] - minY > eps && maxY - ((double) y + b[o + 1]) > eps
                    && (double) z + b[o + 5] - minZ > eps && maxZ - ((double) z + b[o + 2]) > eps) {
                return true;
            }
        }
        return false;
    }

    final boolean clear(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        gather(minX, minY, minZ, maxX, maxY, maxZ);
        return listSize == 0;
    }

    final void gather(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        listSize = 0;
        int x0 = floor(minX), y0 = floor(minY), z0 = floor(minZ);
        int x1 = floor(maxX), y1 = floor(maxY), z1 = floor(maxZ);
        FastWorld w = world();
        gatherNear = w.near(x0, y0 - 1, z0, x1, y1, z1);
        if ((gatherNear & FastWorld.NEAR_BOXED) == 0) return;
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                if (w.tallAt(x, y0 - 1, z)) {
                    BlockKind kind = w.at(x, y0 - 1, z);
                    if (touches(kind, x, y0 - 1, z, minX, minY, minZ, maxX, maxY, maxZ)) add(kind, x, y0 - 1, z);
                }
                for (int base = y0; base <= y1; base += 62) {
                    long bits = w.boxedBits(x, z, base, Math.min(y1, base + 61));
                    while (bits != 0L) {
                        int y = base + Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        BlockKind kind = w.at(x, y, z);
                        if (touches(kind, x, y, z, minX, minY, minZ, maxX, maxY, maxZ)) add(kind, x, y, z);
                    }
                }
            }
        }
    }

    private void add(BlockKind kind, int x, int y, int z) {
        double[] b = kind.boxes;
        if ((listSize + kind.boxCount) * 6 > list.length) {
            list = Arrays.copyOf(list, (listSize + kind.boxCount) * 12);
            grains = Arrays.copyOf(grains, (listSize + kind.boxCount) * 2);
        }
        for (int q = 0; q < kind.boxCount * 6; q += 6) {
            int o = listSize * 6;
            list[o] = (double) x + b[q];
            list[o + 1] = (double) y + b[q + 1];
            list[o + 2] = (double) z + b[q + 2];
            list[o + 3] = (double) x + b[q + 3];
            list[o + 4] = (double) y + b[q + 4];
            list[o + 5] = (double) z + b[q + 5];
            grains[listSize] = q > 0 ? -1 : kind.flags >> GRAIN & 15;
            listSize++;
        }
    }

    static int floor(double v) {
        int i = (int) v;
        return v < (double) i ? i - 1 : i;
    }

    static int ceil(double v) {
        int i = (int) v;
        return v > (double) i ? i + 1 : i;
    }
}

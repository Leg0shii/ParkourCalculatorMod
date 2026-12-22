package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.Constants;
import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;

import java.util.Arrays;

public final class Movement263 extends Movement189 {

    public static final int OTHER_RULES = 1 << 14;

    public static final int MEDIUM_SOFT_WALL = 1 << 8;
    public static final int MEDIUM_REFUSED = 1 << 9;
    private static final int LEFT_BEHIND = 1 << 10;
    private static final int LEFT_X = 11;
    private static final int LEFT_Z = 14;
    private static final int LEFT_Y = 17;

    private static final int FLUID = BlockKind.WATER | BlockKind.LAVA;
    private static final float HALF_WIDTH = 0.3F;
    private static final float STAND_HEIGHT = 1.8F;
    private static final float SWIM_HEIGHT = 0.6F;
    private static final float STEP = 0.6F;
    private static final double EPS = 1.0E-7D;
    private static final double SAME = 1.0E-5F;
    private static final double SPEED_CUT_SQ = 9.0E-6D;
    private static final double LADDER_SPEED = 0.15F;
    private static final double BELOW_LEGACY = 0.2F;
    private static final double BELOW_PUSH = 0.500001F;
    private static final double INSIDE_EPS = 1.0E-5F;
    private static final float GROUND_FACTOR = 0.21600002F;
    private static final float DEGREES = 0.017453292F;
    private static final double SOUL_SAND_FACTOR = 0.4F;
    private static final double WEB_FALL = 0.05F;
    private static final double SOFT_ANGLE = 0.13962634F;
    private static final float[][] INPUT = inputs();

    private float push = 1.0F;
    private float spring = 1.0F;
    private int gatherNear;
    private int crossedNear;
    private double[] list = new double[6 * 64];
    private int listSize;
    private float[] heights = new float[32];
    private double outX, outY, outZ;
    private int groundX, groundY, groundZ;
    private FastWorld seenWorld;
    private int seenVersion;
    private double seenX, seenY, seenZ;
    private boolean seenStand;
    private boolean seenGround;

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
        if (name.endsWith("_bed")) flags |= BlockKind.BED;
        if (name.equals("water") || waterlogged) flags |= BlockKind.WATER;
        if (name.equals("lava")) flags |= BlockKind.LAVA;
        if (name.endsWith("_fence") || name.endsWith("_fence_gate") || name.endsWith("_wall")) flags |= BlockKind.FENCE_LIKE;
        if (name.endsWith("trapdoor") && (meta & 4) != 0) flags |= BlockKind.HATCH;
        if (name.equals("honey_block") || name.equals("powder_snow") || name.equals("sweet_berry_bush")
                || name.equals("scaffolding") || name.equals("bubble_column")) {
            flags |= OTHER_RULES | BlockKind.WEB;
        }
        if (boxes.length > 0) flags |= BlockKind.SOLID | BlockKind.BLOCKS_MOVEMENT;
        return new BlockKind(id, meta, flags, slipperiness, boxes);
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
        if (SimTrace.ON) SimTrace.tick();
        int near = near(p);
        if (refused(p) || (near & FLUID) != 0 && touchesFluid(p) || (near & BlockKind.WEB) != 0 && touchesOtherRules(p)) {
            refuse(p);
            return;
        }
        boolean wasSneaking = p.prevSneak;
        boolean wasForward = p.prevMoveForward > SAME;
        if (!seen(p)) {
            look(p);
        }
        boolean stands = seenStand;
        boolean crouching = (wasSneaking || !stands) && (stands || fits(p, MovementRules.CROUCH_HEIGHT));
        int forward = axis((keys & W) != 0, (keys & S) != 0);
        int strafe = axis((keys & A) != 0, (keys & D) != 0);
        sprintMachine(p, keys, forward, wasSneaking, wasForward, crouching);
        p.prevSneak = (keys & SNEAK) != 0;
        p.sneaking = p.prevSneak;
        p.prevMoveForward = forward;
        float[] input = INPUT[(crouching ? 9 : 0) + (forward + 1) * 3 + strafe + 1];
        p.moveStrafe = input[0];
        p.moveForward = input[1];

        if (p.jumpTicks > 0) p.jumpTicks--;
        if (p.motionX * p.motionX + p.motionZ * p.motionZ < SPEED_CUT_SQ) {
            p.motionX = 0.0D;
            p.motionZ = 0.0D;
        }
        if (Math.abs(p.motionY) < MovementRules.SPEED_CUT_1_12) p.motionY = 0.0D;
        boolean jumping = (keys & JUMP) != 0;
        if (jumping) {
            if (p.onGround && p.jumpTicks == 0) {
                jump(p);
                p.jumpTicks = 10;
            }
        } else {
            p.jumpTicks = 0;
        }
        travel(p, jumping, near);
        pose(p, stands && !p.lowBox);
        p.jumpMovementFactor = p.sprinting ? Constants.AIR_SPEED_F : Constants.AIR_SPEED_NO_SPRINT_F;
        if ((near(p) & FLUID) != 0 && touchesFluid(p)) {
            p.medium |= MEDIUM_REFUSED;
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

    private static void sprintMachine(FastPlayer p, int keys, int forward, boolean wasSneaking, boolean wasForward,
                                      boolean crouching) {
        int window = p.sprintToggleTimer > 0 ? p.sprintToggleTimer - 1 : 0;
        if (wasSneaking || (keys & S) != 0) window = 0;
        if (!p.sprinting && forward > 0 && !crouching) {
            if (!wasForward) {
                if (window > 0) {
                    p.sprinting = true;
                } else {
                    window = 7;
                }
            }
            if ((keys & SPRINT) != 0) p.sprinting = true;
        }
        if (p.sprinting && (forward <= 0 || p.collidedHorizontally && !softWall(p))) {
            p.sprinting = false;
        }
        p.sprintToggleTimer = window;
        p.sprintingTicksLeft = 0;
    }

    private void jump(FastPlayer p) {
        float power = 0.42F * spring;
        if (p.jumpBoost > 0) power += 0.1F * (float) p.jumpBoost;
        p.motionY = Math.max((double) power, p.motionY);
        if (p.sprinting) {
            float rad = p.yaw * DEGREES;
            p.motionX += (double) -McSineTable.sinStep262(rad) * 0.2D;
            p.motionZ += (double) McSineTable.cosStep262(rad) * 0.2D;
        }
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
        double sx = p.moveStrafe;
        double sz = p.moveForward;
        double length = sx * sx + sz * sz;
        if (length >= EPS) {
            if (length > 1.0D) {
                length = Math.sqrt(length);
                sx /= length;
                sz /= length;
            }
            sx *= (double) speed;
            sz *= (double) speed;
            float rad = p.yaw * DEGREES;
            double sin = McSineTable.sinStep262(rad);
            double cos = McSineTable.cosStep262(rad);
            p.motionX += sx * cos - sz * sin;
            p.motionZ += sz * cos + sx * sin;
        }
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
        if (p.sneaking && !(y > 0.0D) && (p.onGround || p.fallDistance < STEP && !falls(p, 0.0D, 0.0D, STEP - p.fallDistance))) {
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
        }
        collide(p, x, y, z);
        double dx = outX, dy = outY, dz = outZ;
        double minX = p.minX, minY = p.minY, minZ = p.minZ, maxX = p.maxX, maxY = p.maxY, maxZ = p.maxZ;
        double moved = dx * dx + dy * dy + dz * dz;
        if (moved > EPS || x * x + y * y + z * z - moved < EPS) {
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
        if (dy < 0.0D) p.fallDistance = (float) ((double) p.fallDistance - dy);
        if (p.onGround) p.fallDistance = 0.0F;
        if (wallX) p.motionX = -p.motionX * 0.0D;
        if (wallZ) p.motionZ = -p.motionZ * 0.0D;
        if (p.collidedVertically) {
            if (p.motionY < 0.0D && !p.sneaking && bounces(below(p))) p.medium |= MEDIUM_REFUSED;
            p.motionY = 0.0D;
        }
        if ((wallX || wallZ || p.collidedVertically && !p.onGround) && touchesBouncy(p)) {
            p.medium |= MEDIUM_REFUSED;
        }
        slowDown(p);
        inside(p, minX, minY, minZ, maxX, maxY, maxZ, dx, dy, dz, Math.abs(x) < Math.abs(z));
    }

    private static boolean same(double a, double b) {
        return Math.abs(b - a) < SAME;
    }

    private void slowDown(FastPlayer p) {
        BlockKind in = world().at(floor(p.posX), floor(p.posY), floor(p.posZ));
        BlockKind slow = in;
        if (!in.has(BlockKind.SOUL_SAND)) {
            if (p.onGround) {
                slow = world().at(groundX, floor(p.posY - BELOW_PUSH), groundZ);
            } else {
                slow = world().at(floor(p.posX), floor(p.posY - BELOW_PUSH), floor(p.posZ));
            }
        }
        if (slow.has(OTHER_RULES)) p.medium |= MEDIUM_REFUSED;
        if (slow.has(BlockKind.SOUL_SAND)) {
            p.medium |= MEDIUM_SOUL_SAND;
            p.motionX *= SOUL_SAND_FACTOR;
            p.motionZ *= SOUL_SAND_FACTOR;
        }
    }

    private static boolean soft(FastPlayer p, double dx, double dz) {
        float rad = p.yaw * DEGREES;
        double sin = McSineTable.sinStep262(rad);
        double cos = McSineTable.cosStep262(rad);
        double gx = (double) p.moveStrafe * cos - (double) p.moveForward * sin;
        double gz = (double) p.moveForward * cos + (double) p.moveStrafe * sin;
        double a = gx * gx + gz * gz;
        double b = dx * dx + dz * dz;
        if (a < SAME || b < SAME) return false;
        return Math.acos((gx * dx + gz * dz) / Math.sqrt(a * b)) < SOFT_ANGLE;
    }

    private static boolean bounces(BlockKind kind) {
        return kind.has(BlockKind.SLIME | BlockKind.BED);
    }

    private boolean touchesBouncy(FastPlayer p) {
        FastWorld w = world();
        for (int x = floor(p.minX - SAME); x <= floor(p.maxX + SAME); x++) {
            for (int y = floor(p.minY + SAME); y <= floor(p.maxY + SAME); y++) {
                for (int z = floor(p.minZ - SAME); z <= floor(p.maxZ + SAME); z++) {
                    if (bounces(w.at(x, y, z))) return true;
                }
            }
        }
        return false;
    }

    private BlockKind below(FastPlayer p) {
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

    private boolean falls(FastPlayer p, double x, double z, float depth) {
        return clear(p.minX + EPS + x, p.minY - (double) depth - EPS, p.minZ + EPS + z,
                p.maxX - EPS + x, p.minY, p.maxZ - EPS + z);
    }

    private boolean touchesFluid(FastPlayer p) {
        FastWorld w = world();
        double minX = p.minX + 0.001D, minY = p.minY + 0.001D, minZ = p.minZ + 0.001D;
        double maxX = p.maxX - 0.001D, maxY = p.maxY - 0.001D, maxZ = p.maxZ - 0.001D;
        int x0 = floor(minX), y0 = floor(minY), z0 = floor(minZ);
        int x1 = ceil(maxX), y1 = ceil(maxY), z1 = ceil(maxZ);
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    BlockKind kind = w.at(x, y, z);
                    if (kind.has(FLUID) && (double) y + fluidHeight(kind, w.at(x, y + 1, z)) >= p.minY) return true;
                }
            }
        }
        return false;
    }

    private static double fluidHeight(BlockKind kind, BlockKind above) {
        int liquid = kind.flags & FLUID;
        if (above.has(liquid)) return 1.0D;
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

    private void crosses(FastPlayer p, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        FastWorld w = world();
        for (int x = floor(minX + INSIDE_EPS); x <= floor(maxX - INSIDE_EPS); x++) {
            for (int y = floor(minY + INSIDE_EPS); y <= floor(maxY - INSIDE_EPS); y++) {
                for (int z = floor(minZ + INSIDE_EPS); z <= floor(maxZ - INSIDE_EPS); z++) {
                    BlockKind kind = w.at(x, y, z);
                    if (kind.has(OTHER_RULES)) {
                        p.medium |= MEDIUM_REFUSED;
                    } else if (kind.has(BlockKind.WEB)) {
                        p.inWeb = true;
                        p.fallDistance = 0.0F;
                    }
                }
            }
        }
    }

    private void collide(FastPlayer p, double x, double y, double z) {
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
        if (heights.length < listSize * 2) heights = new float[listSize * 4];
        for (int q = 0; q < listSize; q++) {
            for (int e = 1; e <= 4; e += 3) {
                float f = (float) (list[q * 6 + e] - minY);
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

    private void slide(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double x, double y, double z) {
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
            if (Math.abs(d) < EPS) return 0.0D;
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

    private boolean clear(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        gather(minX, minY, minZ, maxX, maxY, maxZ);
        return listSize == 0;
    }

    private void gather(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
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
        if ((listSize + kind.boxCount) * 6 > list.length) list = Arrays.copyOf(list, (listSize + kind.boxCount) * 12);
        for (int q = 0; q < kind.boxCount * 6; q += 6) {
            int o = listSize * 6;
            list[o] = (double) x + b[q];
            list[o + 1] = (double) y + b[q + 1];
            list[o + 2] = (double) z + b[q + 2];
            list[o + 3] = (double) x + b[q + 3];
            list[o + 4] = (double) y + b[q + 4];
            list[o + 5] = (double) z + b[q + 5];
            listSize++;
        }
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < (double) i ? i - 1 : i;
    }

    private static int ceil(double v) {
        int i = (int) v;
        return v > (double) i ? i + 1 : i;
    }
}

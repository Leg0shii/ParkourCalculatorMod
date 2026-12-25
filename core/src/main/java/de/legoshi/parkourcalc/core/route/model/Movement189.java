package de.legoshi.parkourcalc.core.route.model;

import java.util.Arrays;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;


public class Movement189 implements FastMovement {

    private static final double HALF_WIDTH = MovementRules.HALF_WIDTH;
    private static final double HEIGHT = MovementRules.HEIGHT;
    private static final double STEP_HEIGHT = MovementRules.STEP_HEIGHT;
    private static final double BASE_SPEED = 0.10000000149011612D;
    private static final double SPRINT_MODIFIER = 0.30000001192092896D;
    private static final double SPEED_MODIFIER = 0.20000000298023224D;
    private static final double SLOWNESS_MODIFIER = -0.15000000596046448D;
    private FastWorld world;
    private final MovementRules rules;
    private final boolean later;
    final int climbNear;
    double outX, outY, outZ;
    private double[] list = new double[6 * 4];
    private int listSize;


    public Movement189(FastWorld world) {
        this(world, MovementRules.V1_8_9);
    }

    Movement189(FastWorld world, MovementRules rules) {
        this.world = world;
        this.rules = rules;
        later = rules.later;
        climbNear = later ? BlockKind.LADDER | FastWorld.NEAR_HATCH : BlockKind.LADDER;
    }

    public static Movement189 on(FastWorld world) {
        return world.rules().movement(world);
    }

    public final MovementRules rules() {
        return rules;
    }

    public Movement189 world(FastWorld value) {
        this.world = value;
        return this;
    }

    public FastWorld world() {
        return world;
    }

    @Override
    public void setPosition(FastPlayer p, double x, double y, double z) {
        p.posX = x;
        p.posY = y;
        p.posZ = z;
        p.minX = x - HALF_WIDTH;
        p.minY = y;
        p.minZ = z - HALF_WIDTH;
        p.maxX = x + HALF_WIDTH;
        p.maxY = y + (p.lowBox ? MovementRules.LOW_HEIGHT : HEIGHT);
        p.maxZ = z + HALF_WIDTH;
    }

    @Override
    public void reset(FastPlayer p, double x, double y, double z, double vx, double vy, double vz, float yaw) {
        p.motionX = 0.0D;
        p.motionY = 0.0D;
        p.motionZ = 0.0D;
        p.sneaking = false;
        p.lowBox = false;
        setPosition(p, x, y, z);
        p.yaw = yaw;
        p.prevSneak = false;
        p.prevMoveForward = 0.0F;
        p.sprintToggleTimer = 0;
        p.sprintingTicksLeft = 0;
        p.speed = 0;
        p.slowness = 0;
        p.jumpBoost = 0;
        tick(p, 0);
        tick(p, 0);
        setPosition(p, x, y, z);
        p.motionX = vx;
        p.motionY = vy;
        p.motionZ = vz;
    }

    @Override
    public void tick(FastPlayer p, int keys) {
        RunGroup.check();
        if (p.follows) {
            p.yaw = FacingTurn.follow(p.facing, p.yaw);
            p.facing = p.yaw;
        }
        FastWorld w = world;
        int near;
        if (seenWorld == w && seenVersion == w.version() && p.minX == seenMinX && p.minY == seenMinY && p.minZ == seenMinZ
                && p.maxX == seenMaxX && p.maxY == seenMaxY && p.maxZ == seenMaxZ) {
            near = seenNear;
        } else {
            near = w.near(floor(p.minX), floor(p.minY), floor(p.minZ), floor(p.maxX), floor(p.maxY), floor(p.maxZ));
        }
        if ((near & BlockKind.WATER) == 0) {
            p.inWater = false;
        } else {
            handleWaterMovement(p);
        }
        sprintMachine(p, keys);
        if (p.jumpTicks > 0) p.jumpTicks--;
        if (Math.abs(p.motionX) < rules.speedCut) p.motionX = 0.0D;
        if (Math.abs(p.motionY) < rules.speedCut) p.motionY = 0.0D;
        if (Math.abs(p.motionZ) < rules.speedCut) p.motionZ = 0.0D;
        if ((keys & JUMP) != 0) {
            if (p.inWater) {
                p.motionY += 0.03999999910593033D;
            } else if ((near & BlockKind.LAVA) != 0 && isInLava(p)) {
                p.motionY += 0.03999999910593033D;
            } else if (p.onGround && p.jumpTicks == 0) {
                jump(p);
                p.jumpTicks = 10;
            }
        } else {
            p.jumpTicks = 0;
        }
        float strafe = p.moveStrafe * MovementRules.INPUT_SCALE;
        float forward = p.moveForward * MovementRules.INPUT_SCALE;
        moveEntityWithHeading(p, strafe, forward, near);
        p.jumpMovementFactor = p.sprinting ? MovementRules.SPRINT_AIR_PUSH : MovementRules.AIR_PUSH;
        if (later && p.lowBox != p.sneaking) {
            resize(p);
        }
    }

    private void resize(FastPlayer p) {
        double maxX = p.minX + MovementRules.WIDTH;
        double maxY = p.minY + (p.sneaking ? MovementRules.LOW_HEIGHT : HEIGHT);
        double maxZ = p.minZ + MovementRules.WIDTH;
        if (!clear(p.minX, p.minY, p.minZ, maxX, maxY, maxZ)) return;
        p.maxX = maxX;
        p.maxY = maxY;
        p.maxZ = maxZ;
        p.lowBox = p.sneaking;
    }

    private void sprintMachine(FastPlayer p, int keys) {
        int toggle = p.sprintToggleTimer > 0 ? p.sprintToggleTimer - 1 : 0;
        int full = rules.sprintTicks;
        int left = full == 0 ? 0 : p.sprintingTicksLeft;
        boolean sprinting = p.sprinting;
        if (left > 0) {
            left--;
            if (left == 0) {
                sprinting = false;
            }
        }
        boolean sneak = (keys & SNEAK) != 0;
        boolean sprintKey = (keys & SPRINT) != 0;
        float forward = axis((keys & W) != 0, (keys & S) != 0);
        float strafe = axis((keys & A) != 0, (keys & D) != 0);
        if (sneak) {
            forward *= MovementRules.SNEAK_SCALE;
            strafe *= MovementRules.SNEAK_SCALE;
        }
        if (p.onGround && !p.prevSneak && !(p.prevMoveForward >= 0.8F) && forward >= 0.8F && !sprinting) {
            if (toggle <= 0 && !sprintKey) {
                toggle = 7;
            } else {
                sprinting = true;
                left = full;
            }
        }
        if (!sprinting && forward >= 0.8F && sprintKey) {
            sprinting = true;
            left = full;
        }
        if (sprinting && (forward < 0.8F || p.collidedHorizontally)) {
            sprinting = false;
            left = 0;
        }
        p.prevSneak = sneak;
        p.prevMoveForward = forward;
        p.sprintToggleTimer = toggle;
        p.sprintingTicksLeft = left;
        p.sprinting = sprinting;
        p.sneaking = sneak;
        p.moveForward = forward;
        p.moveStrafe = strafe;
    }

    private static float axis(boolean positive, boolean negative) {
        if (positive == negative) return 0.0F;
        return positive ? 1.0F : -1.0F;
    }

    public static double jumpMotion(int jumpBoost) {
        return jumpBoost > 0 ? (double) 0.42F + (double) ((float) jumpBoost * 0.1F) : (double) 0.42F;
    }

    public static double sprintSpeed(int speed, int slowness) {
        return SPEED_CACHE[1][Math.max(0, Math.min(speed, 15))][Math.max(0, Math.min(slowness, 15))];
    }

    private void jump(FastPlayer p) {
        p.motionY = MovementRules.JUMP_SPEED;
        if (p.jumpBoost > 0) {
            p.motionY += (double) ((float) p.jumpBoost * 0.1F);
        }
        if (p.sprinting) {
            float f = p.yaw * 0.017453292F;
            p.motionX -= (double) (sin(f) * MovementRules.SPRINT_JUMP_PUSH);
            p.motionZ += (double) (cos(f) * MovementRules.SPRINT_JUMP_PUSH);
        }
    }

    public static final int MEDIUM_WEB = 1;
    public static final int MEDIUM_WATER = 2;
    public static final int MEDIUM_LAVA = 4;
    public static final int MEDIUM_LADDER = 8;
    public static final int MEDIUM_SOUL_SAND = 16;

    private void moveEntityWithHeading(FastPlayer p, float strafe, float forward, int near) {
        boolean lava = (near & BlockKind.LAVA) != 0 && isInLava(p);
        boolean ladder = (near & climbNear) != 0 && onLadder(p);
        int medium = (p.inWeb ? MEDIUM_WEB : 0) | (p.inWater ? MEDIUM_WATER : 0) | (lava ? MEDIUM_LAVA : 0)
                | (ladder ? MEDIUM_LADDER : 0);
        travel(p, strafe, forward, lava, ladder);
        p.medium = medium | (soulSandContact ? MEDIUM_SOUL_SAND : 0);
    }

    private boolean soulSandContact;
    private int nearAfter;
    private FastWorld seenWorld;
    private int seenVersion;
    private double seenMinX, seenMinY, seenMinZ, seenMaxX, seenMaxY, seenMaxZ;
    private int seenNear;
    private int gatherNear;

    private void travel(FastPlayer p, float strafe, float forward, boolean lava, boolean ladder) {
        if (p.inWater || lava) {
            wade(p, strafe, forward, p.inWater ? MovementRules.WATER_DRAG : 0.5D);
            return;
        }
        float f4 = p.onGround ? slipperinessBelow(p) * MovementRules.AIR_DRAG : MovementRules.AIR_DRAG;
        float f = MovementRules.GROUND_PUSH / (f4 * f4 * f4);
        moveFlying(p, strafe, forward, p.onGround ? aiMoveSpeed(p) * f : p.jumpMovementFactor);
        if (ladder) {
            p.motionX = clamp(p.motionX);
            p.motionZ = clamp(p.motionZ);
            p.fallDistance = 0.0F;
            p.motionY = Math.max(p.motionY, p.sneaking ? 0.0D : -MovementRules.LADDER_FALL);
        }
        moveEntity(p, p.motionX, p.motionY, p.motionZ);
        if (p.collidedHorizontally && (nearAfter & climbNear) != 0 && onLadder(p)) p.motionY = MovementRules.LADDER_CLIMB;
        p.motionY -= MovementRules.GRAVITY;
        p.motionY *= MovementRules.FALL_DRAG;
        p.motionX *= (double) f4;
        p.motionZ *= (double) f4;
    }

    private void wade(FastPlayer p, float strafe, float forward, double drag) {
        double y0 = p.posY;
        moveFlying(p, strafe, forward, 0.02F);
        moveEntity(p, p.motionX, p.motionY, p.motionZ);
        p.motionX *= drag;
        p.motionY *= drag;
        p.motionZ *= drag;
        p.motionY -= MovementRules.WATER_GRAVITY;
        if (p.collidedHorizontally && isOffsetPositionFree(p, p.motionX, p.motionY + 0.6000000238418579D - p.posY + y0, p.motionZ)) {
            p.motionY = 0.30000001192092896D;
        }
    }

    private static double clamp(double v) {
        return Math.max(-MovementRules.LADDER_SPEED, Math.min(MovementRules.LADDER_SPEED, v));
    }

    private void moveFlying(FastPlayer p, float strafe, float forward, float friction) {
        float f = strafe * strafe + forward * forward;
        if (f >= 1.0E-4F) {
            f = (float) Math.sqrt((double) f);
            if (f < 1.0F) {
                f = 1.0F;
            }
            f = friction / f;
            strafe = strafe * f;
            forward = forward * f;
            float rad = later ? p.yaw * 0.017453292F : p.yaw * (float) Math.PI / 180.0F;
            float f1 = sin(rad);
            float f2 = cos(rad);
            p.motionX += (double) (strafe * f2 - forward * f1);
            p.motionZ += (double) (forward * f2 + strafe * f1);
        }
    }

    private static float sin(float rad) {
        return Sines.sin(rad);
    }

    private static float cos(float rad) {
        return Sines.cos(rad);
    }

    private float slipperinessBelow(FastPlayer p) {
        return world.at(floor(p.posX), floor(p.minY) - 1, floor(p.posZ)).slipperiness;
    }

    private boolean onLadder(FastPlayer p) {
        int x = floor(p.posX), y = floor(p.minY), z = floor(p.posZ);
        BlockKind kind = world.at(x, y, z);
        return kind.has(BlockKind.LADDER) || later && kind.climbsFrom(world.at(x, y - 1, z));
    }

    private static final float[][][] SPEED_CACHE = speedCache();

    private static float[][][] speedCache() {
        float[][][] out = new float[2][16][16];
        for (int s = 0; s < 2; s++) {
            for (int a = 0; a < 16; a++) {
                for (int b = 0; b < 16; b++) {
                    out[s][a][b] = attributeSpeed(s == 1, a, b);
                }
            }
        }
        return out;
    }

    private static float aiMoveSpeed(FastPlayer p) {
        int speed = Math.max(0, Math.min(p.speed, 15));
        int slow = Math.max(0, Math.min(p.slowness, 15));
        return SPEED_CACHE[p.sprinting ? 1 : 0][speed][slow];
    }

    private static float attributeSpeed(boolean sprinting, int speed, int slowness) {
        double value = BASE_SPEED;
        if (slowness > 0) value *= 1.0D + SLOWNESS_MODIFIER * (double) slowness;
        if (sprinting) value *= 1.0D + SPRINT_MODIFIER;
        if (speed > 0) value *= 1.0D + SPEED_MODIFIER * (double) speed;
        return (float) Math.max(0.0D, value);
    }

    private void handleWaterMovement(FastPlayer p) {
        double bMinX = p.minX + 0.001D;
        double bMinY = p.minY + 0.4000000059604645D + 0.001D;
        double bMinZ = p.minZ + 0.001D;
        double bMaxX = p.maxX - 0.001D;
        double bMaxY = p.maxY + -0.4000000059604645D - 0.001D;
        double bMaxZ = p.maxZ - 0.001D;
        int i = floor(bMinX);
        int j = liquidEnd(bMaxX);
        int k = floor(bMinY);
        int l = liquidEnd(bMaxY);
        int i1 = floor(bMinZ);
        int j1 = liquidEnd(bMaxZ);
        if (!world.mayHoldWater(i, k, i1, j - 1, l - 1, j1 - 1)) {
            p.inWater = false;
            return;
        }
        boolean found = false;
        double vx = 0.0D, vy = 0.0D, vz = 0.0D;
        for (int x = i; x < j; x++) {
            for (int y = k; y < l; y++) {
                for (int z = i1; z < j1; z++) {
                    BlockKind kind = world.at(x, y, z);
                    if (!kind.has(BlockKind.WATER)) continue;
                    double d0 = (double) ((float) (y + 1) - liquidHeightPercent(kind.meta));
                    if ((double) l >= d0) {
                        found = true;
                        double[] flow = flowVector(x, y, z, BlockKind.WATER);
                        vx += flow[0];
                        vy += flow[1];
                        vz += flow[2];
                    }
                }
            }
        }
        double n = (double) (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (n >= 1.0E-4D) {
            p.motionX += vx / n * 0.014D;
            p.motionY += vy / n * 0.014D;
            p.motionZ += vz / n * 0.014D;
        }
        p.inWater = found;
        if (found) p.fallDistance = 0.0F;
    }

    private int liquidEnd(double max) {
        return later ? ceil(max) : floor(max + 1.0D);
    }

    private int shiftedEnd(double max) {
        return later ? ceil(max) : floor(max) + 1;
    }

    private static float liquidHeightPercent(int meta) {
        if (meta >= 8) meta = 0;
        return (float) (meta + 1) / 9.0F;
    }

    private static final int[][] HORIZONTAL = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};

    double[] flowVector(int x, int y, int z, int material) {
        double vx = 0.0D, vy = 0.0D, vz = 0.0D;
        int decay = effectiveFlowDecay(x, y, z, material);
        for (int[] d : HORIZONTAL) {
            int nx = x + d[0];
            int nz = z + d[1];
            int j = effectiveFlowDecay(nx, y, nz, material);
            if (j < 0) {
                if (!world.at(nx, y, nz).has(BlockKind.BLOCKS_MOVEMENT)) {
                    j = effectiveFlowDecay(nx, y - 1, nz, material);
                    if (j >= 0) {
                        int m = j - (decay - 8);
                        vx += (double) (d[0] * m);
                        vz += (double) (d[1] * m);
                    }
                }
            } else {
                int m = j - decay;
                vx += (double) (d[0] * m);
                vz += (double) (d[1] * m);
            }
        }
        double[] flow = {vx, vy, vz};
        if (world.at(x, y, z).meta >= 8) {
            for (int[] d : HORIZONTAL) {
                if (sideSolid(x + d[0], y, z + d[1], material) || sideSolid(x + d[0], y + 1, z + d[1], material)) {
                    unit(flow);
                    flow[1] += -6.0D;
                    break;
                }
            }
        }
        unit(flow);
        return flow;
    }

    private static void unit(double[] v) {
        double n = (double) (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        for (int i = 0; i < 3; i++) v[i] = n < 1.0E-4D ? 0.0D : v[i] / n;
    }

    private boolean sideSolid(int x, int y, int z, int material) {
        BlockKind kind = world.at(x, y, z);
        if (kind.has(material)) return false;
        if (later) return kind.has(BlockKind.FULL_SIDE);
        if (kind.has(BlockKind.ICE)) return false;
        return kind.has(BlockKind.SOLID);
    }

    private int effectiveFlowDecay(int x, int y, int z, int material) {
        BlockKind kind = world.at(x, y, z);
        if (!kind.has(material)) return -1;
        return kind.meta >= 8 ? 0 : kind.meta;
    }

    private boolean isInLava(FastPlayer p) {
        double bMinX = p.minX - -0.10000000149011612D;
        double bMinY = p.minY - -0.4000000059604645D;
        double bMinZ = p.minZ - -0.10000000149011612D;
        double bMaxX = p.maxX + -0.10000000149011612D;
        double bMaxY = p.maxY + -0.4000000059604645D;
        double bMaxZ = p.maxZ + -0.10000000149011612D;
        int i = floor(bMinX);
        int j = liquidEnd(bMaxX);
        int k = floor(bMinY);
        int l = liquidEnd(bMaxY);
        int i1 = floor(bMinZ);
        int j1 = liquidEnd(bMaxZ);
        if (!world.mayHoldLava(i, k, i1, j - 1, l - 1, j1 - 1)) {
            return false;
        }
        for (int x = i; x < j; x++) {
            for (int y = k; y < l; y++) {
                for (int z = i1; z < j1; z++) {
                    if (world.at(x, y, z).has(BlockKind.LAVA)) return true;
                }
            }
        }
        return false;
    }

    private boolean isOffsetPositionFree(FastPlayer p, double x, double y, double z) {
        double minX = p.minX + x, minY = p.minY + y, minZ = p.minZ + z;
        double maxX = p.maxX + x, maxY = p.maxY + y, maxZ = p.maxZ + z;
        if (!clear(minX, minY, minZ, maxX, maxY, maxZ)) return false;
        int i = floor(minX), j = shiftedEnd(maxX), k = floor(minY), l = shiftedEnd(maxY), i1 = floor(minZ), j1 = shiftedEnd(maxZ);
        for (int bx = i; bx < j; bx++) {
            for (int by = k; by < l; by++) {
                for (int bz = i1; bz < j1; bz++) {
                    BlockKind kind = world.at(bx, by, bz);
                    if (kind.has(BlockKind.WATER) || kind.has(BlockKind.LAVA)) return false;
                }
            }
        }
        return true;
    }

    private void gather(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        listSize = 0;
        int i = floor(minX);
        int j = floor(maxX + 1.0D);
        int k = floor(minY);
        int l = floor(maxY + 1.0D);
        int i1 = floor(minZ);
        int j1 = floor(maxZ + 1.0D);
        FastWorld w = world;
        int near = w.near(i, k - 1, i1, j - 1, l - 1, j1 - 1);
        gatherNear = near;
        if (w.overhanging() && later) {
            gatherWide(minX, minY, minZ, maxX, maxY, maxZ);
            return;
        }
        if ((near & FastWorld.NEAR_BOXED) == 0) {
            return;
        }
        for (int x = i; x < j; x++) {
            for (int z = i1; z < j1; z++) {
                if (w.tallAt(x, k - 1, z)) addTouching(w.at(x, k - 1, z), x, k - 1, z, minX, minY, minZ, maxX, maxY, maxZ);
                for (int base = k; base < l; base += 62) {
                    long bits = w.boxedBits(x, z, base, Math.min(l - 1, base + 61));
                    while (bits != 0L) {
                        int y = base + Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        addTouching(w.at(x, y, z), x, y, z, minX, minY, minZ, maxX, maxY, maxZ);
                    }
                }
            }
        }
    }

    private void gatherWide(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        int x0 = floor(minX) - 1;
        int x1 = ceil(maxX);
        int y0 = floor(minY) - 1;
        int y1 = ceil(maxY);
        int z0 = floor(minZ) - 1;
        int z1 = ceil(maxZ);
        for (int x = x0; x <= x1; x++) {
            boolean sideX = x == x0 || x == x1;
            for (int z = z0; z <= z1; z++) {
                boolean sideZ = z == z0 || z == z1;
                if (sideX && sideZ) continue;
                int top = sideX || sideZ ? y1 - 1 : y1;
                for (int y = y0; y <= top; y++) {
                    addTouching(world.at(x, y, z), x, y, z, minX, minY, minZ, maxX, maxY, maxZ);
                }
            }
        }
    }

    private void addTouching(BlockKind kind, int x, int y, int z, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double[] b = kind.boxes;
        for (int q = 0; q < kind.boxCount * 6; q += 6) {
            if (!(x + b[q + 3] > minX && x + b[q] < maxX && y + b[q + 4] > minY && y + b[q + 1] < maxY && z + b[q + 5] > minZ && z + b[q + 2] < maxZ)) continue;
            int o = listSize++ * 6;
            if (o == list.length) list = Arrays.copyOf(list, o * 2);
            list[o] = x + b[q];
            list[o + 1] = y + b[q + 1];
            list[o + 2] = z + b[q + 2];
            list[o + 3] = x + b[q + 3];
            list[o + 4] = y + b[q + 4];
            list[o + 5] = z + b[q + 5];
        }
    }

    boolean clear(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        gather(minX, minY, minZ, maxX, maxY, maxZ);
        return listSize == 0;
    }

    private double offset(int axis, double min, double max, int a, double minA, double maxA, int b, double minB, double maxB, double d) {
        double[] l = list;
        int end = listSize * 6;
        for (int o = 0; o < end; o += 6) {
            if (!(maxA > l[o + a] && minA < l[o + a + 3] && maxB > l[o + b] && minB < l[o + b + 3])) continue;
            if (d > 0.0D && max <= l[o + axis]) {
                if (l[o + axis] - max < d) d = l[o + axis] - max;
            } else if (d < 0.0D && min >= l[o + axis + 3]) {
                if (l[o + axis + 3] - min > d) d = l[o + axis + 3] - min;
            }
        }
        return d;
    }

    private void slide(FastPlayer p, double rise, double x, double z) {
        double minY = p.minY + rise, maxY = p.maxY + rise;
        outX = offset(0, p.minX, p.maxX, 1, minY, maxY, 2, p.minZ, p.maxZ, x);
        outZ = offset(2, p.minZ, p.maxZ, 0, p.minX + outX, p.maxX + outX, 1, minY, maxY, z);
    }

    private double rise(FastPlayer p, double x, double z, double y) {
        return offset(1, p.minY, p.maxY, 0, p.minX + Math.min(x, 0.0D), p.maxX + Math.max(x, 0.0D),
                2, p.minZ + Math.min(z, 0.0D), p.maxZ + Math.max(z, 0.0D), y);
    }

    private void gather(FastPlayer p, double x, double y, double z) {
        gather(p.minX + Math.min(x, 0.0D), p.minY + Math.min(y, 0.0D), p.minZ + Math.min(z, 0.0D),
                p.maxX + Math.max(x, 0.0D), p.maxY + Math.max(y, 0.0D), p.maxZ + Math.max(z, 0.0D));
    }

    private static double sneakStep(double v) {
        if (v < 0.05D && v >= -0.05D) return 0.0D;
        return v > 0.0D ? v - 0.05D : v + 0.05D;
    }

    final void stayOn(FastPlayer p, double x, double z, double down) {
        while (x != 0.0D && drops(p, x, down, 0.0D)) x = sneakStep(x);
        while (z != 0.0D && drops(p, 0.0D, down, z)) z = sneakStep(z);
        while (x != 0.0D && z != 0.0D && drops(p, x, down, z)) {
            x = sneakStep(x);
            z = sneakStep(z);
        }
        outX = x;
        outZ = z;
    }

    final boolean drops(FastPlayer p, double x, double y, double z) {
        return clear(p.minX + x, p.minY + y, p.minZ + z, p.maxX + x, p.maxY + y, p.maxZ + z);
    }

    private void moveEntity(FastPlayer p, double x, double y, double z) {
        if (p.inWeb) {
            p.inWeb = false;
            x *= 0.25D;
            y *= 0.05000000074505806D;
            z *= 0.25D;
            p.motionX = 0.0D;
            p.motionY = 0.0D;
            p.motionZ = 0.0D;
        }
        boolean edge = p.onGround && p.sneaking;
        if (edge) {
            stayOn(p, x, z, -rules.sneakProbe);
            x = outX;
            z = outZ;
        }
        double d3 = x;
        double d4 = y;
        double d5 = z;
        gather(p, x, y, z);
        int near = gatherNear;
        y = rise(p, 0.0D, 0.0D, y);
        slide(p, y, x, z);
        x = outX;
        z = outZ;
        double up = 0.0D;
        boolean stepped = (p.onGround || d4 != y && d4 < 0.0D) && (d3 != x || d5 != z);
        if (stepped) {
            gather(p, d3, STEP_HEIGHT, d5);
            double wide = rise(p, d3, d5, STEP_HEIGHT);
            slide(p, wide, d3, d5);
            double wideX = outX;
            double wideZ = outZ;
            up = rise(p, 0.0D, 0.0D, STEP_HEIGHT);
            slide(p, up, d3, d5);
            if (wideX * wideX + wideZ * wideZ > outX * outX + outZ * outZ) {
                outX = wideX;
                outZ = wideZ;
                up = wide;
            }
            if (x * x + z * z >= outX * outX + outZ * outZ) {
                up = 0.0D;
            } else {
                x = outX;
                z = outZ;
                y = offset(1, p.minY + up, p.maxY + up, 0, p.minX + x, p.maxX + x, 2, p.minZ + z, p.maxZ + z, -up);
            }
        }
        double minX = p.minX + x, minY = p.minY + up + y, minZ = p.minZ + z;
        double maxX = p.maxX + x, maxY = p.maxY + up + y, maxZ = p.maxZ + z;
        p.minX = minX;
        p.minY = minY;
        p.minZ = minZ;
        p.maxX = maxX;
        p.maxY = maxY;
        p.maxZ = maxZ;
        p.posX = (minX + maxX) / 2.0D;
        p.posY = minY;
        p.posZ = (minZ + maxZ) / 2.0D;
        p.collidedHorizontally = d3 != x || d5 != z;
        p.collidedVertically = d4 != y;
        p.onGround = p.collidedVertically && d4 < 0.0D;
        BlockKind below = BlockKind.EMPTY;
        if (p.collidedVertically) {
            int bx = floor(p.posX);
            int by = floor(p.posY - 0.20000000298023224D);
            int bz = floor(p.posZ);
            below = world.at(bx, by, bz);
            if (below.has(BlockKind.AIR)) {
                BlockKind under = world.at(bx, by - 1, bz);
                if (under.has(BlockKind.FENCE_LIKE)) {
                    below = under;
                }
            }
        }
        FastWorld w = world;
        if (stepped) {
            near = w.near(floor(minX), floor(minY), floor(minZ), floor(maxX), floor(maxY), floor(maxZ));
        }
        nearAfter = near;
        seenWorld = w;
        seenVersion = w.version();
        seenMinX = minX;
        seenMinY = minY;
        seenMinZ = minZ;
        seenMaxX = maxX;
        seenMaxY = maxY;
        seenMaxZ = maxZ;
        seenNear = near;
        if ((near & BlockKind.WATER) != 0 && !p.inWater) {
            handleWaterMovement(p);
        }
        if (p.onGround) {
            p.fallDistance = 0.0F;
        } else if (y < 0.0D) {
            p.fallDistance = (float) ((double) p.fallDistance - y);
        }
        if (d3 != x) p.motionX = 0.0D;
        if (d5 != z) p.motionZ = 0.0D;
        if (d4 != y) {
            if (below.has(BlockKind.SLIME) && !p.sneaking) {
                if (p.motionY < 0.0D) p.motionY = -p.motionY;
            } else if (later && below.has(BlockKind.BED) && !p.sneaking) {
                if (p.motionY < 0.0D) p.motionY = -p.motionY * MovementRules.BED_BOUNCE;
            } else {
                p.motionY = 0.0D;
            }
        }
        if (!edge && p.onGround && below.has(BlockKind.SLIME)) {
            if (Math.abs(p.motionY) < 0.1D && !p.sneaking) {
                double d = 0.4D + Math.abs(p.motionY) * 0.2D;
                p.motionX *= d;
                p.motionZ *= d;
            }
        }
        if ((near & (BlockKind.WEB | BlockKind.SOUL_SAND)) == 0) {
            soulSandContact = false;
        } else {
            doBlockCollisions(p);
        }
    }

    private void doBlockCollisions(FastPlayer p) {
        soulSandContact = false;
        int x0 = floor(p.minX + 0.001D), y0 = floor(p.minY + 0.001D), z0 = floor(p.minZ + 0.001D);
        int x1 = floor(p.maxX - 0.001D), y1 = floor(p.maxY - 0.001D), z1 = floor(p.maxZ - 0.001D);
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(BlockKind.WEB)) {
                        p.inWeb = true;
                        p.fallDistance = 0.0F;
                    } else if (kind.has(BlockKind.SOUL_SAND)) {
                        soulSandContact = true;
                        p.motionX *= 0.4D;
                        p.motionZ *= 0.4D;
                    }
                }
            }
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

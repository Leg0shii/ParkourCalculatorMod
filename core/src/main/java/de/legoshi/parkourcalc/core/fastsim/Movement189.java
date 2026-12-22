package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class Movement189 implements FastMovement {

    private static final double HALF_WIDTH = 0.3F;
    private static final double HEIGHT = 1.8F;
    private static final double STEP_HEIGHT = 0.6F;
    private static final double BASE_SPEED = 0.10000000149011612D;
    private static final double SPRINT_MODIFIER = 0.30000001192092896D;
    private static final double SPEED_MODIFIER = 0.20000000298023224D;
    private static final double SLOWNESS_MODIFIER = -0.15000000596046448D;
    private static final UUID SPRINT_ID = UUID.fromString("662A6B8D-DA3E-4C1C-8813-96EA6097278D");
    private static final UUID SPEED_ID = UUID.fromString("91AEAA56-376B-4498-935B-2F7F68070635");
    private static final UUID SLOWNESS_ID = UUID.fromString("7107DE5E-7CE8-4030-940E-514C1F160890");
    private static final float SPRINT_AIR_FACTOR = (float) ((double) 0.02F + (double) 0.02F * 0.3D);

    private FastWorld world;
    private double[] list = new double[6 * 64];
    private int listSize;

    private float boost = 1.0F;
    private float lift = 1.0F;

    public Movement189(FastWorld world) {
        this.world = world;
    }

    public Movement189 boost(float value) {
        this.boost = value;
        return this;
    }

    public Movement189 lift(float value) {
        this.lift = value;
        return this;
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
        p.maxY = y + HEIGHT;
        p.maxZ = z + HALF_WIDTH;
    }

    @Override
    public void reset(FastPlayer p, double x, double y, double z, double vx, double vy, double vz, float yaw) {
        p.motionX = 0.0D;
        p.motionY = 0.0D;
        p.motionZ = 0.0D;
        p.sneaking = false;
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
        if (SimTrace.ON) SimTrace.tick();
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
        if (Math.abs(p.motionX) < 0.005D) p.motionX = 0.0D;
        if (Math.abs(p.motionY) < 0.005D) p.motionY = 0.0D;
        if (Math.abs(p.motionZ) < 0.005D) p.motionZ = 0.0D;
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
        float strafe = p.moveStrafe * 0.98F;
        float forward = p.moveForward * 0.98F;
        moveEntityWithHeading(p, strafe, forward, near);
        p.jumpMovementFactor = p.sprinting ? SPRINT_AIR_FACTOR : 0.02F;
    }

    private void sprintMachine(FastPlayer p, int keys) {
        int toggle = p.sprintToggleTimer > 0 ? p.sprintToggleTimer - 1 : 0;
        int left = p.sprintingTicksLeft;
        boolean sprinting = p.sprinting;
        if (left > 0) {
            left--;
            if (left == 0) {
                sprinting = false;
            }
        }
        boolean sneak = (keys & SNEAK) != 0;
        boolean sprintKey = (keys & SPRINT) != 0;
        boolean wasSneaking = p.prevSneak;
        boolean wasForward = p.prevMoveForward >= 0.8F;
        float forward = axis((keys & W) != 0, (keys & S) != 0);
        float strafe = axis((keys & A) != 0, (keys & D) != 0);
        if (sneak) {
            forward *= 0.3F;
            strafe *= 0.3F;
        }
        if (p.onGround && !wasSneaking && !wasForward && forward >= 0.8F && !sprinting) {
            if (toggle <= 0 && !sprintKey) {
                toggle = 7;
            } else {
                sprinting = true;
                left = 600;
            }
        }
        if (!sprinting && forward >= 0.8F && sprintKey) {
            sprinting = true;
            left = 600;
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
        p.motionY = (double) 0.42F;
        if (lift != 1.0F) {
            p.motionY *= lift;
        }
        if (p.jumpBoost > 0) {
            p.motionY += (double) ((float) p.jumpBoost * 0.1F);
        }
        if (p.sprinting) {
            float f = p.yaw * 0.017453292F;
            p.motionX -= (double) (sin(f) * 0.2F);
            p.motionZ += (double) (cos(f) * 0.2F);
        }
    }

    public static final int MEDIUM_WEB = 1;
    public static final int MEDIUM_WATER = 2;
    public static final int MEDIUM_LAVA = 4;
    public static final int MEDIUM_LADDER = 8;
    public static final int MEDIUM_SOUL_SAND = 16;

    private void moveEntityWithHeading(FastPlayer p, float strafe, float forward, int near) {
        boolean lava = (near & BlockKind.LAVA) != 0 && isInLava(p);
        boolean ladder = (near & BlockKind.LADDER) != 0 && onLadder(p);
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
        if (!p.inWater) {
            if (!lava) {
                float f4 = 0.91F;
                if (p.onGround) {
                    f4 = slipperinessBelow(p) * 0.91F;
                }
                float f = 0.16277136F / (f4 * f4 * f4);
                float f5 = p.onGround ? aiMoveSpeed(p) * f : p.jumpMovementFactor;
                if (boost != 1.0F) f5 *= boost;
                moveFlying(p, strafe, forward, f5);
                if (ladder) {
                    float f6 = 0.15F;
                    p.motionX = clamp(p.motionX, (double) (-f6), (double) f6);
                    p.motionZ = clamp(p.motionZ, (double) (-f6), (double) f6);
                    p.fallDistance = 0.0F;
                    if (p.motionY < -0.15D) {
                        p.motionY = -0.15D;
                    }
                    if (p.sneaking && p.motionY < 0.0D) {
                        p.motionY = 0.0D;
                    }
                }
                moveEntity(p, p.motionX, p.motionY, p.motionZ);
                if (p.collidedHorizontally && (nearAfter & BlockKind.LADDER) != 0 && onLadder(p)) {
                    p.motionY = 0.2D;
                }
                p.motionY -= 0.08D;
                p.motionY *= 0.9800000190734863D;
                p.motionX *= (double) f4;
                p.motionZ *= (double) f4;
            } else {
                double y0 = p.posY;
                moveFlying(p, strafe, forward, 0.02F);
                moveEntity(p, p.motionX, p.motionY, p.motionZ);
                p.motionX *= 0.5D;
                p.motionY *= 0.5D;
                p.motionZ *= 0.5D;
                p.motionY -= 0.02D;
                if (p.collidedHorizontally && isOffsetPositionFree(p, p.motionX, p.motionY + 0.6000000238418579D - p.posY + y0, p.motionZ)) {
                    p.motionY = 0.30000001192092896D;
                }
            }
        } else {
            double y0 = p.posY;
            moveFlying(p, strafe, forward, 0.02F);
            moveEntity(p, p.motionX, p.motionY, p.motionZ);
            p.motionX *= (double) 0.8F;
            p.motionY *= 0.800000011920929D;
            p.motionZ *= (double) 0.8F;
            p.motionY -= 0.02D;
            if (p.collidedHorizontally && isOffsetPositionFree(p, p.motionX, p.motionY + 0.6000000238418579D - p.posY + y0, p.motionZ)) {
                p.motionY = 0.30000001192092896D;
            }
        }
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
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
            float rad = p.yaw * (float) Math.PI / 180.0F;
            float f1 = sin(rad);
            float f2 = cos(rad);
            p.motionX += (double) (strafe * f2 - forward * f1);
            p.motionZ += (double) (forward * f2 + strafe * f1);
        }
    }

    private static float sin(float rad) {
        return McSineTable.TABLE[(int) (rad * 10430.378F) & 65535];
    }

    private static float cos(float rad) {
        return McSineTable.TABLE[(int) (rad * 10430.378F + 16384.0F) & 65535];
    }

    private float slipperinessBelow(FastPlayer p) {
        return world.at(floor(p.posX), floor(p.minY) - 1, floor(p.posZ)).slipperiness;
    }

    private boolean onLadder(FastPlayer p) {
        return world.at(floor(p.posX), floor(p.minY), floor(p.posZ)).has(BlockKind.LADDER);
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
        Set<UUID> ids = new HashSet<UUID>();
        if (sprinting) ids.add(SPRINT_ID);
        if (speed > 0) ids.add(SPEED_ID);
        if (slowness > 0) ids.add(SLOWNESS_ID);
        double value = BASE_SPEED;
        for (UUID id : ids) {
            double amount;
            if (id.equals(SPRINT_ID)) {
                amount = SPRINT_MODIFIER;
            } else if (id.equals(SPEED_ID)) {
                amount = SPEED_MODIFIER * (double) speed;
            } else {
                amount = SLOWNESS_MODIFIER * (double) slowness;
            }
            value *= 1.0D + amount;
        }
        if (value < 0.0D) value = 0.0D;
        if (value > 1024.0D) value = 1024.0D;
        return (float) value;
    }

    private void handleWaterMovement(FastPlayer p) {
        double bMinX = p.minX + 0.001D;
        double bMinY = p.minY + 0.4000000059604645D + 0.001D;
        double bMinZ = p.minZ + 0.001D;
        double bMaxX = p.maxX - 0.001D;
        double bMaxY = p.maxY + -0.4000000059604645D - 0.001D;
        double bMaxZ = p.maxZ - 0.001D;
        int i = floor(bMinX);
        int j = floor(bMaxX + 1.0D);
        int k = floor(bMinY);
        int l = floor(bMaxY + 1.0D);
        int i1 = floor(bMinZ);
        int j1 = floor(bMaxZ + 1.0D);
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
        double len = (double) (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (len > 0.0D) {
            double n = (double) (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
            if (n >= 1.0E-4D) {
                p.motionX += vx / n * 0.014D;
                p.motionY += vy / n * 0.014D;
                p.motionZ += vz / n * 0.014D;
            }
        }
        if (found) {
            p.fallDistance = 0.0F;
            p.inWater = true;
        } else {
            p.inWater = false;
        }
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
        if (world.at(x, y, z).meta >= 8) {
            for (int[] d : HORIZONTAL) {
                int nx = x + d[0];
                int nz = z + d[1];
                if (sideSolid(nx, y, nz, material) || sideSolid(nx, y + 1, nz, material)) {
                    double n = (double) (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
                    if (n < 1.0E-4D) {
                        vx = 0.0D;
                        vy = 0.0D;
                        vz = 0.0D;
                    } else {
                        vx /= n;
                        vy /= n;
                        vz /= n;
                    }
                    vy += -6.0D;
                    break;
                }
            }
        }
        double n = (double) (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (n < 1.0E-4D) return new double[] {0.0D, 0.0D, 0.0D};
        return new double[] {vx / n, vy / n, vz / n};
    }

    private boolean sideSolid(int x, int y, int z, int material) {
        BlockKind kind = world.at(x, y, z);
        if (kind.has(material)) return false;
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
        int j = floor(bMaxX + 1.0D);
        int k = floor(bMinY);
        int l = floor(bMaxY + 1.0D);
        int i1 = floor(bMinZ);
        int j1 = floor(bMaxZ + 1.0D);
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
        if (!noCollision(minX, minY, minZ, maxX, maxY, maxZ)) return false;
        int i = floor(minX), j = floor(maxX), k = floor(minY), l = floor(maxY), i1 = floor(minZ), j1 = floor(maxZ);
        for (int bx = i; bx <= j; bx++) {
            for (int by = k; by <= l; by++) {
                for (int bz = i1; bz <= j1; bz++) {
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
        if ((near & FastWorld.NEAR_BOXED) == 0) {
            return;
        }
        if (l - k > 62) {
            gatherTall(minX, minY, minZ, maxX, maxY, maxZ, i, j, k, l, i1, j1);
            return;
        }
        for (int x = i; x < j; x++) {
            for (int z = i1; z < j1; z++) {
                long bits = w.boxedBits(x, z, k, l - 1) << 1;
                if (w.tallAt(x, k - 1, z)) bits |= 1L;
                while (bits != 0L) {
                    int y = k - 1 + Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1L;
                    BlockKind kind = w.at(x, y, z);
                    int n = kind.boxCount;
                    double[] b = kind.boxes;
                    for (int q = 0; q < n; q++) {
                        int o = q * 6;
                        double bMinX = (double) x + b[o];
                        double bMinY = (double) y + b[o + 1];
                        double bMinZ = (double) z + b[o + 2];
                        double bMaxX = (double) x + b[o + 3];
                        double bMaxY = (double) y + b[o + 4];
                        double bMaxZ = (double) z + b[o + 5];
                        if (bMaxX > minX && bMinX < maxX && bMaxY > minY && bMinY < maxY && bMaxZ > minZ && bMinZ < maxZ) {
                            add(bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ);
                        }
                    }
                }
            }
        }
    }

    private void gatherTall(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                            int i, int j, int k, int l, int i1, int j1) {
        for (int x = i; x < j; x++) {
            for (int z = i1; z < j1; z++) {
                for (int y = k - 1; y < l; y++) {
                    BlockKind kind = world.at(x, y, z);
                    int n = kind.boxCount;
                    if (n == 0) continue;
                    double[] b = kind.boxes;
                    for (int q = 0; q < n; q++) {
                        int o = q * 6;
                        double bMinX = (double) x + b[o];
                        double bMinY = (double) y + b[o + 1];
                        double bMinZ = (double) z + b[o + 2];
                        double bMaxX = (double) x + b[o + 3];
                        double bMaxY = (double) y + b[o + 4];
                        double bMaxZ = (double) z + b[o + 5];
                        if (bMaxX > minX && bMinX < maxX && bMaxY > minY && bMinY < maxY && bMaxZ > minZ && bMinZ < maxZ) {
                            add(bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ);
                        }
                    }
                }
            }
        }
    }

    private void add(double a, double b, double c, double d, double e, double f) {
        if (listSize * 6 + 6 > list.length) {
            double[] grown = new double[list.length * 2];
            System.arraycopy(list, 0, grown, 0, list.length);
            list = grown;
        }
        int o = listSize * 6;
        list[o] = a;
        list[o + 1] = b;
        list[o + 2] = c;
        list[o + 3] = d;
        list[o + 4] = e;
        list[o + 5] = f;
        listSize++;
    }

    private boolean noCollision(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        gather(minX, minY, minZ, maxX, maxY, maxZ);
        return listSize == 0;
    }

    private double yOffset(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double dy) {
        double[] b = list;
        for (int q = 0; q < listSize; q++) {
            int o = q * 6;
            if (maxX > b[o] && minX < b[o + 3] && maxZ > b[o + 2] && minZ < b[o + 5]) {
                if (dy > 0.0D && maxY <= b[o + 1]) {
                    double d = b[o + 1] - maxY;
                    if (d < dy) dy = d;
                } else if (dy < 0.0D && minY >= b[o + 4]) {
                    double d = b[o + 4] - minY;
                    if (d > dy) dy = d;
                }
            }
        }
        return dy;
    }

    private double xOffset(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double dx) {
        double[] b = list;
        for (int q = 0; q < listSize; q++) {
            int o = q * 6;
            if (maxY > b[o + 1] && minY < b[o + 4] && maxZ > b[o + 2] && minZ < b[o + 5]) {
                if (dx > 0.0D && maxX <= b[o]) {
                    double d = b[o] - maxX;
                    if (d < dx) dx = d;
                } else if (dx < 0.0D && minX >= b[o + 3]) {
                    double d = b[o + 3] - minX;
                    if (d > dx) dx = d;
                }
            }
        }
        return dx;
    }

    private double zOffset(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double dz) {
        double[] b = list;
        for (int q = 0; q < listSize; q++) {
            int o = q * 6;
            if (maxX > b[o] && minX < b[o + 3] && maxY > b[o + 1] && minY < b[o + 4]) {
                if (dz > 0.0D && maxZ <= b[o + 2]) {
                    double d = b[o + 2] - maxZ;
                    if (d < dz) dz = d;
                } else if (dz < 0.0D && minZ >= b[o + 5]) {
                    double d = b[o + 5] - minZ;
                    if (d > dz) dz = d;
                }
            }
        }
        return dz;
    }

    private void gatherExpanded(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                double x, double y, double z) {
        if (x < 0.0D) minX += x; else if (x > 0.0D) maxX += x;
        if (y < 0.0D) minY += y; else if (y > 0.0D) maxY += y;
        if (z < 0.0D) minZ += z; else if (z > 0.0D) maxZ += z;
        gather(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static double sneakStep(double v) {
        if (v < 0.05D && v >= -0.05D) return 0.0D;
        return v > 0.0D ? v - 0.05D : v + 0.05D;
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
        double d3 = x;
        double d4 = y;
        double d5 = z;
        boolean edge = p.onGround && p.sneaking;
        if (edge) {
            while (x != 0.0D && noCollision(p.minX + x, p.minY - 1.0D, p.minZ, p.maxX + x, p.maxY - 1.0D, p.maxZ)) {
                x = sneakStep(x);
                d3 = x;
            }
            while (z != 0.0D && noCollision(p.minX, p.minY - 1.0D, p.minZ + z, p.maxX, p.maxY - 1.0D, p.maxZ + z)) {
                z = sneakStep(z);
                d5 = z;
            }
            while (x != 0.0D && z != 0.0D && noCollision(p.minX + x, p.minY - 1.0D, p.minZ + z, p.maxX + x, p.maxY - 1.0D, p.maxZ + z)) {
                x = sneakStep(x);
                d3 = x;
                z = sneakStep(z);
                d5 = z;
            }
        }
        double oMinX = p.minX, oMinY = p.minY, oMinZ = p.minZ, oMaxX = p.maxX, oMaxY = p.maxY, oMaxZ = p.maxZ;
        gatherExpanded(oMinX, oMinY, oMinZ, oMaxX, oMaxY, oMaxZ, x, y, z);
        int near = gatherNear;
        boolean stepped = false;
        double minX = oMinX, minY = oMinY, minZ = oMinZ, maxX = oMaxX, maxY = oMaxY, maxZ = oMaxZ;
        y = yOffset(minX, minY, minZ, maxX, maxY, maxZ, y);
        minY += y;
        maxY += y;
        boolean canStep = p.onGround || d4 != y && d4 < 0.0D;
        x = xOffset(minX, minY, minZ, maxX, maxY, maxZ, x);
        minX += x;
        maxX += x;
        z = zOffset(minX, minY, minZ, maxX, maxY, maxZ, z);
        minZ += z;
        maxZ += z;
        if (STEP_HEIGHT > 0.0D && canStep && (d3 != x || d5 != z)) {
            stepped = true;
            double d11 = x;
            double d7 = y;
            double d8 = z;
            double sMinX = minX, sMinY = minY, sMinZ = minZ, sMaxX = maxX, sMaxY = maxY, sMaxZ = maxZ;
            y = STEP_HEIGHT;
            gatherExpanded(oMinX, oMinY, oMinZ, oMaxX, oMaxY, oMaxZ, d3, y, d5);
            double aMinX = oMinX, aMinY = oMinY, aMinZ = oMinZ, aMaxX = oMaxX, aMaxY = oMaxY, aMaxZ = oMaxZ;
            double eMinX = aMinX, eMaxX = aMaxX, eMinZ = aMinZ, eMaxZ = aMaxZ;
            if (d3 < 0.0D) eMinX += d3; else if (d3 > 0.0D) eMaxX += d3;
            if (d5 < 0.0D) eMinZ += d5; else if (d5 > 0.0D) eMaxZ += d5;
            double d9 = yOffset(eMinX, aMinY, eMinZ, eMaxX, aMaxY, eMaxZ, y);
            aMinY += d9;
            aMaxY += d9;
            double d15 = xOffset(aMinX, aMinY, aMinZ, aMaxX, aMaxY, aMaxZ, d3);
            aMinX += d15;
            aMaxX += d15;
            double d16 = zOffset(aMinX, aMinY, aMinZ, aMaxX, aMaxY, aMaxZ, d5);
            aMinZ += d16;
            aMaxZ += d16;
            double bMinX = oMinX, bMinY = oMinY, bMinZ = oMinZ, bMaxX = oMaxX, bMaxY = oMaxY, bMaxZ = oMaxZ;
            double d17 = yOffset(bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ, y);
            bMinY += d17;
            bMaxY += d17;
            double d18 = xOffset(bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ, d3);
            bMinX += d18;
            bMaxX += d18;
            double d19 = zOffset(bMinX, bMinY, bMinZ, bMaxX, bMaxY, bMaxZ, d5);
            bMinZ += d19;
            bMaxZ += d19;
            double d20 = d15 * d15 + d16 * d16;
            double d10 = d18 * d18 + d19 * d19;
            if (d20 > d10) {
                x = d15;
                z = d16;
                y = -d9;
                minX = aMinX; minY = aMinY; minZ = aMinZ; maxX = aMaxX; maxY = aMaxY; maxZ = aMaxZ;
            } else {
                x = d18;
                z = d19;
                y = -d17;
                minX = bMinX; minY = bMinY; minZ = bMinZ; maxX = bMaxX; maxY = bMaxY; maxZ = bMaxZ;
            }
            y = yOffset(minX, minY, minZ, maxX, maxY, maxZ, y);
            minY += y;
            maxY += y;
            if (d11 * d11 + d8 * d8 >= x * x + z * z) {
                x = d11;
                y = d7;
                z = d8;
                minX = sMinX; minY = sMinY; minZ = sMinZ; maxX = sMaxX; maxY = sMaxY; maxZ = sMaxZ;
            }
        }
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
}

package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.McSineTable;

public class Movement1213 extends Movement263 {

    private static final float SNEAK = 0.3F;
    private static final double WATER_FLOW = 0.014D;
    private static final double LEAST_FLOW = 0.0045000000000000005D;
    private static final double SHALLOW = 0.4D;
    private static final double NEAR_EDGE = 1.0E-5F;
    private static final double LONG_MOVE = 0.99999F * 0.99999F;
    private static final double BED_BOUNCE = 0.66F;
    private static final float[][] INPUT = inputs();

    private double hitAt;

    public Movement1213(FastWorld world) {
        super(world);
    }

    @Override
    public MovementRules rules() {
        return MovementRules.V1_21_3;
    }

    private static float[][] inputs() {
        float[][] out = new float[18][];
        for (int i = 0; i < 18; i++) {
            float scale = i >= 9 ? SNEAK : 1.0F;
            out[i] = new float[] {(float) (i % 3 - 1) * scale * 0.98F, (float) (i % 9 / 3 - 1) * scale * 0.98F};
        }
        return out;
    }

    @Override
    final float[][] keyInput() {
        return INPUT;
    }

    @Override
    final float pressed(int forward, boolean crouching) {
        return crouching ? (float) forward * SNEAK : (float) forward;
    }

    @Override
    final float sin(float rad) {
        return McSineTable.sinStep(rad);
    }

    @Override
    final float cos(float rad) {
        return McSineTable.cosStep(rad);
    }

    @Override
    final void rest(FastPlayer p) {
        if (Math.abs(p.motionX) < MovementRules.SPEED_CUT_1_12) p.motionX = 0.0D;
        if (Math.abs(p.motionZ) < MovementRules.SPEED_CUT_1_12) p.motionZ = 0.0D;
    }

    @Override
    final void sprintMachine(FastPlayer p, int keys, int forward, boolean wasSneaking, boolean wasForward,
                             boolean crouching, boolean under) {
        boolean held = under ? p.prevMoveForward > SAME : p.prevMoveForward >= 0.8F;
        boolean able = !p.sprinting && (under ? forward > 0 : pressed(forward, crouching) >= 0.8F);
        int window = p.sprintToggleTimer > 0 ? p.sprintToggleTimer - 1 : 0;
        if (wasSneaking) window = 0;
        if (able) {
            if ((p.onGround || under) && !wasSneaking && !held) {
                if (window <= 0 && (keys & SPRINT) == 0) {
                    window = 7;
                } else {
                    p.sprinting = true;
                }
            }
            if ((!p.inWater || under) && (keys & SPRINT) != 0) p.sprinting = true;
        }
        if (p.sprinting && (forward <= 0 || p.inWater && !under || p.collidedHorizontally && !softWall(p))) {
            p.sprinting = false;
        }
        p.sprintToggleTimer = window;
        p.sprintingTicksLeft = 0;
    }

    double eyes(FastPlayer p) {
        return p.posY + (double) (p.lowBox ? 1.27F : 1.62F);
    }

    @Override
    final void soak(FastPlayer p, int near) {
        eyesWet = false;
        splash(p, near);
        if ((near & BlockKind.WATER) == 0) return;
        FastWorld w = world();
        double eye = eyes(p);
        int x = floor(p.posX), y = floor(eye), z = floor(p.posZ);
        BlockKind kind = w.at(x, y, z);
        eyesWet = kind.has(BlockKind.WATER) && top(kind, w.at(x, y + 1, z), y) > eye;
    }

    private static double top(BlockKind kind, BlockKind above, int y) {
        return (double) ((float) y + (float) fluidHeight(kind, above));
    }

    @Override
    final void splash(FastPlayer p, int near) {
        p.inWater = false;
        depth = 0.0D;
        if ((near & BlockKind.WATER) == 0) return;
        FastWorld w = world();
        double minY = p.minY + 0.001D;
        int x0 = floor(p.minX + 0.001D), y0 = floor(minY), z0 = floor(p.minZ + 0.001D);
        int x1 = ceil(p.maxX - 0.001D), y1 = ceil(p.maxY - 0.001D), z1 = ceil(p.maxZ - 0.001D);
        double fx = 0.0D, fy = 0.0D, fz = 0.0D;
        int count = 0;
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    BlockKind kind = w.at(x, y, z);
                    if (!kind.has(BlockKind.WATER)) continue;
                    double top = top(kind, w.at(x, y + 1, z), y);
                    if (top < minY) continue;
                    depth = Math.max(top - minY, depth);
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
        if (count == 0) return;
        p.inWater = true;
        p.fallDistance = 0.0F;
        if (Math.sqrt(fx * fx + fy * fy + fz * fz) > 0.0D) carry(p, fx, fy, fz, 1.0D / (double) count);
    }

    private void carry(FastPlayer p, double fx, double fy, double fz, double share) {
        fx = fx * share * WATER_FLOW;
        fy = fy * share * WATER_FLOW;
        fz = fz * share * WATER_FLOW;
        double length = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (Math.abs(p.motionX) < 0.003D && Math.abs(p.motionZ) < 0.003D && length < LEAST_FLOW) {
            if (length < leastLength()) {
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

    @Override
    final void fall(FastPlayer p, double dy) {
        if (dy < 0.0D) p.fallDistance -= (float) dy;
    }

    @Override
    boolean falls(FastPlayer p, double x, double z, float depth) {
        return clear(p.minX + x, p.minY - (double) depth - NEAR_EDGE, p.minZ + z, p.maxX + x, p.minY, p.maxZ + z);
    }

    @Override
    final void land(FastPlayer p, double dy) {
        BlockKind kind = p.sneaking ? BlockKind.EMPTY : below(p);
        if (!kind.has(BlockKind.SLIME | BlockKind.BED)) {
            p.motionY = 0.0D;
        } else if (p.motionY < 0.0D) {
            p.motionY = kind.has(BlockKind.SLIME) ? -p.motionY : -p.motionY * BED_BOUNCE;
        }
    }

    @Override
    void settle(FastPlayer p, double dx, double dy, double dz, double minX, double minY, double minZ,
                double maxX, double maxY, double maxZ, boolean zFirst) {
        slowDown(p);
    }

    @Override
    int lastCell(double max) {
        return ceil(max) - 1;
    }

    @Override
    void touch(FastPlayer p, double fromX, double fromY, double fromZ) {
        drag(p);
        double dx = p.posX - fromX, dy = p.posY - fromY, dz = p.posZ - fromZ;
        if ((swept(p, dx, dy, dz) & BlockKind.WEB) == 0) return;
        crosses(p, p.minX, p.minY, p.minZ, p.maxX, p.maxY, p.maxZ);
        if (dx * dx + dy * dy + dz * dz >= LONG_MOVE) pass(p, dx, dy, dz);
        if (slides && !p.onGround) slide(p);
    }

    private int swept(FastPlayer p, double dx, double dy, double dz) {
        return world().near(floor(p.minX - Math.max(dx, 0.0D)), floor(p.minY - Math.max(dy, 0.0D)), floor(p.minZ - Math.max(dz, 0.0D)),
                floor(p.maxX - Math.min(dx, 0.0D)), floor(p.maxY - Math.min(dy, 0.0D)), floor(p.maxZ - Math.min(dz, 0.0D)));
    }

    private void pass(FastPlayer p, double dx, double dy, double dz) {
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double ux = dx / length * 1.0E-7D, uy = dy / length * 1.0E-7D, uz = dz / length * 1.0E-7D;
        double lowX = p.minX + NEAR_EDGE, lowY = p.minY + NEAR_EDGE, lowZ = p.minZ + NEAR_EDGE;
        double wide = p.maxX - NEAR_EDGE - lowX, high = p.maxY - NEAR_EDGE - lowY, deep = p.maxZ - NEAR_EDGE - lowZ;
        double ax = lowX - dx - ux, ay = lowY - dy - uy, az = lowZ - dz - uz;
        double wayX = lowX + ux - ax, wayY = lowY + uy - ay, wayZ = lowZ + uz - az;
        int x = floor(ax), y = floor(ay), z = floor(az);
        int sx = sign(wayX), sy = sign(wayY), sz = sign(wayZ);
        double stepX = sx == 0 ? Double.MAX_VALUE : (double) sx / wayX;
        double stepY = sy == 0 ? Double.MAX_VALUE : (double) sy / wayY;
        double stepZ = sz == 0 ? Double.MAX_VALUE : (double) sz / wayZ;
        double atX = stepX * (sx > 0 ? 1.0D - frac(ax) : frac(ax));
        double atY = stepY * (sy > 0 ? 1.0D - frac(ay) : frac(ay));
        double atZ = stepZ * (sz > 0 ? 1.0D - frac(az) : frac(az));
        for (int n = 0; n <= 16 && (atX <= 1.0D || atY <= 1.0D || atZ <= 1.0D); n++) {
            if (atX < atY && atX < atZ) {
                x += sx;
                atX += stepX;
            } else if (atX >= atY && atY < atZ) {
                y += sy;
                atY += stepY;
            } else {
                z += sz;
                atZ += stepZ;
            }
            if (!hits(x, y, z, ax, ay, az, wayX, wayY, wayZ)) continue;
            int farX = floor(inCell(ax + hitAt * wayX, x) + wide);
            int farY = floor(inCell(ay + hitAt * wayY, y) + high);
            int farZ = floor(inCell(az + hitAt * wayZ, z) + deep);
            cells(p, x, y, z, farX, farY, farZ);
        }
    }

    private static double inCell(double v, int cell) {
        double lo = (double) ((float) cell + 1.0E-5F);
        return v < lo ? lo : Math.min(v, (double) cell + 1.0D - NEAR_EDGE);
    }

    private static int sign(double v) {
        return v == 0.0D ? 0 : v > 0.0D ? 1 : -1;
    }

    private static double frac(double v) {
        return v - Math.floor(v);
    }

    private boolean hits(int x, int y, int z, double ax, double ay, double az, double dx, double dy, double dz) {
        hitAt = 1.0D;
        boolean hit = face(dx, x, ax, dy, ay, y, dz, az, z);
        hit |= face(dy, y, ay, dz, az, z, dx, ax, x);
        hit |= face(dz, z, az, dx, ax, x, dy, ay, y);
        return hit;
    }

    private boolean face(double d, int cell, double a, double db, double b, int cellB, double dc, double c, int cellC) {
        if (!(d > EPS || d < -EPS)) return false;
        double t = ((double) (d > 0.0D ? cell : cell + 1) - a) / d;
        double atB = b + t * db;
        double atC = c + t * dc;
        if (!(0.0D < t && t < hitAt && (double) cellB - EPS < atB && atB < (double) (cellB + 1) + EPS
                && (double) cellC - EPS < atC && atC < (double) (cellC + 1) + EPS)) return false;
        hitAt = t;
        return true;
    }
}

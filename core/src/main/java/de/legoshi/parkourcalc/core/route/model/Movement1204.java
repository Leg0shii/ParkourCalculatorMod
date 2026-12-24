package de.legoshi.parkourcalc.core.route.model;

public final class Movement1204 extends Movement1213 {

    private static final float EYE_DROP = 0.11111111F;

    public Movement1204(FastWorld world) {
        super(world);
    }

    @Override
    public MovementRules rules() {
        return MovementRules.V1_20_4;
    }

    @Override
    double leastLength() {
        return 1.0E-4D;
    }

    @Override
    double eyes(FastPlayer p) {
        return super.eyes(p) - (double) EYE_DROP;
    }

    @Override
    void jump(FastPlayer p) {
        p.motionY = (double) power(p);
        if (p.sprinting) {
            float rad = p.yaw * DEGREES;
            p.motionX += (double) (-sin(rad) * 0.2F);
            p.motionZ += (double) (cos(rad) * 0.2F);
        }
    }

    @Override
    boolean arrives(double wanted, double moved) {
        return moved > EPS;
    }

    @Override
    void holdEdge(FastPlayer p, double x, double y, double z) {
        outX = x;
        outZ = z;
        if (y > 0.0D || !(p.onGround || p.fallDistance < STEP && !drops(p, 0.0D, (double) (p.fallDistance - STEP), 0.0D))) return;
        double down = (double) -STEP;
        while (x != 0.0D && drops(p, x, down, 0.0D)) x = closer(x);
        while (z != 0.0D && drops(p, 0.0D, down, z)) z = closer(z);
        while (x != 0.0D && z != 0.0D && drops(p, x, down, z)) {
            x = closer(x);
            z = closer(z);
        }
        outX = x;
        outZ = z;
    }

    private static double closer(double v) {
        if (v < 0.05D && v >= -0.05D) return 0.0D;
        return v > 0.0D ? v - 0.05D : v + 0.05D;
    }

    private boolean drops(FastPlayer p, double x, double y, double z) {
        return clear(p.minX + x, p.minY + y, p.minZ + z, p.maxX + x, p.maxY + y, p.maxZ + z);
    }

    @Override
    void settle(FastPlayer p, double dx, double dy, double dz, double minX, double minY, double minZ,
                double maxX, double maxY, double maxZ, boolean zFirst) {
        drag(p);
        if ((crossedNear & BlockKind.WEB) != 0) {
            cells(p, floor(p.minX + EPS), floor(p.minY + EPS), floor(p.minZ + EPS),
                    floor(p.maxX - EPS), floor(p.maxY - EPS), floor(p.maxZ - EPS));
            if (slides && !p.onGround) slide(p);
        }
        slowDown(p);
    }

    @Override
    void touch(FastPlayer p, double fromX, double fromY, double fromZ) {
    }

    @Override
    void slide(FastPlayer p) {
        if (p.motionY >= -SLIDE_FROM) return;
        if (p.motionY < -SLIDE_BRAKES) {
            double slow = -SLIDE / p.motionY;
            p.motionX *= slow;
            p.motionZ *= slow;
        }
        p.motionY = -SLIDE;
        p.fallDistance = 0.0F;
    }

    @Override
    void collide(FastPlayer p, double x, double y, double z) {
        outX = x;
        outY = y;
        outZ = z;
        crossedNear = -1;
        if (x * x + y * y + z * z == 0.0D) return;
        crossedNear = 0;
        push(p, 0.0D, 0.0D, 0.0D, x, y, z);
        if (x == outX && z == outZ || !(p.onGround || y != outY && y < 0.0D)) return;
        climb(p, x, y, z);
    }

    private void climb(FastPlayer p, double x, double y, double z) {
        double wasX = outX, wasY = outY, wasZ = outZ;
        double step = (double) STEP;
        push(p, 0.0D, 0.0D, 0.0D, x, step, z);
        double bestX = outX, bestY = outY, bestZ = outZ;
        double up = room(p, x, step, z);
        if (up < step) {
            push(p, 0.0D, up, 0.0D, x, 0.0D, z);
            if (outX * outX + outZ * outZ > bestX * bestX + bestZ * bestZ) {
                bestX = outX;
                bestY = outY + up;
                bestZ = outZ;
            }
        }
        if (bestX * bestX + bestZ * bestZ > wasX * wasX + wasZ * wasZ) {
            push(p, bestX, bestY, bestZ, 0.0D, -bestY + y, 0.0D);
            outX += bestX;
            outY += bestY;
            outZ += bestZ;
            return;
        }
        outX = wasX;
        outY = wasY;
        outZ = wasZ;
    }

    private void push(FastPlayer p, double atX, double atY, double atZ, double x, double y, double z) {
        box(p.minX + atX, p.minY + atY, p.minZ + atZ, p.maxX + atX, p.maxY + atY, p.maxZ + atZ, x, y, z);
    }

    private double room(FastPlayer p, double x, double up, double z) {
        box(p.minX + Math.min(x, 0.0D), p.minY, p.minZ + Math.min(z, 0.0D),
                p.maxX + Math.max(x, 0.0D), p.maxY, p.maxZ + Math.max(z, 0.0D), 0.0D, up, 0.0D);
        return outY;
    }

    private void box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double x, double y, double z) {
        gather(minX + Math.min(x, 0.0D), minY + Math.min(y, 0.0D), minZ + Math.min(z, 0.0D),
                maxX + Math.max(x, 0.0D), maxY + Math.max(y, 0.0D), maxZ + Math.max(z, 0.0D));
        crossedNear |= gatherNear;
        slide(minX, minY, minZ, maxX, maxY, maxZ, x, y, z);
    }
}

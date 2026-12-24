package de.legoshi.parkourcalc.core.fastsim;


public final class WaveYaw {


    private WaveYaw(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws, WaveSearch.Goal goal) {
    }

    static FastWorld at(FastWorld world, FastWorld[] worlds, int tick) {
        if (worlds == null || worlds.length == 0) {
            return world;
        }
        return worlds[Math.min(tick, worlds.length - 1)];
    }

    public static double travel(float startYaw, float[] yaws) {
        double sum = 0.0;
        double prev = startYaw;
        for (float yaw : yaws) {
            sum += Math.abs(wrap(yaw - prev));
            prev = yaw;
        }
        return sum;
    }

    public static boolean replay(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws,
                                 WaveSearch.Goal goal) {
        FastPlayer p = start.copy();
        Movement189 movement = Movement189.on(world);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(at(world, worlds, i));
            movement.tick(p, keys[i]);
        }
        return goal.reached(p);
    }

    public static int dropIdleJumps(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws) {
        int n = keys.length;
        double[] path = new double[n * 3];
        FastPlayer p = start.copy();
        Movement189 movement = Movement189.on(world);
        FastPlayer[] before = new FastPlayer[n];
        for (int i = 0; i < n; i++) {
            before[i] = p.copy();
            p.yaw = yaws[i];
            movement.world(at(world, worlds, i));
            movement.tick(p, keys[i]);
            path[i * 3] = p.posX;
            path[i * 3 + 1] = p.posY;
            path[i * 3 + 2] = p.posZ;
        }
        boolean grounded = p.onGround;
        int dropped = 0;
        for (int i = n - 1; i >= 0; i--) {
            if ((keys[i] & FastMovement.JUMP) == 0) {
                continue;
            }
            keys[i] &= ~FastMovement.JUMP;
            p.copyFrom(before[i]);
            boolean same = true;
            for (int t = i; t < n && same; t++) {
                p.yaw = yaws[t];
                movement.world(at(world, worlds, t));
                movement.tick(p, keys[t]);
                same = p.posX == path[t * 3] && p.posY == path[t * 3 + 1] && p.posZ == path[t * 3 + 2];
            }
            if (same && p.onGround == grounded) {
                dropped++;
            } else {
                keys[i] |= FastMovement.JUMP;
            }
        }
        return dropped;
    }

    private static double wrap(double yaw) {
        double v = yaw % 360.0;
        if (v >= 180.0) v -= 360.0;
        if (v < -180.0) v += 360.0;
        return v;
    }
}

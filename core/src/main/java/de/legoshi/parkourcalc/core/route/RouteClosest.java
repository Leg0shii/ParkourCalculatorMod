package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.sim.AABB;

final class RouteClosest implements RouteEngine.Tries {

    private static final double CLOSER = 0.01;

    private final AABB region;
    private final FastPlayer origin;
    private final FastWorld[] worlds;
    private final double[] aim;
    private volatile boolean over;
    private volatile double least;
    private double[] way = new double[0];

    RouteClosest(AABB region, FastPlayer origin, FastWorld[] worlds) {
        this.region = region;
        this.origin = origin;
        this.worlds = worlds;
        aim = new double[]{middle(region.min.x, region.max.x, origin.posX), middle(region.min.z, region.max.z, origin.posZ)};
        least = left(origin.posX, origin.posY, origin.posZ);
    }

    private static double middle(double low, double high, double here) {
        return Double.isInfinite(low) || Double.isInfinite(high) ? Math.max(low, Math.min(high, here)) : (low + high) * 0.5;
    }

    void ends() {
        over = true;
    }

    double distance() {
        return least;
    }

    synchronized double[] way() {
        return way;
    }

    @Override
    public double left(double x, double y, double z) {
        return Math.sqrt(sq(x, region.min.x, region.max.x) + sq(y, region.min.y, region.max.y) + sq(z, region.min.z, region.max.z));
    }

    private static double sq(double at, double low, double high) {
        double out = Math.max(0.0, Math.max(low - at, at - high));
        return out * out;
    }

    @Override
    public double least() {
        return over ? 0.0 : least - CLOSER;
    }

    @Override
    public double[] aim() {
        return aim;
    }

    @Override
    public void take(int[] keys, float[] yaws, double[][] then) {
        int more = then == null ? 0 : then.length - 1;
        double[] all = new double[3 * (keys.length + more + 1)];
        FastPlayer p = origin.copy();
        put(all, 0, p.posX, p.posY, p.posZ);
        Movement189 movement = Movement189.on(worlds[0]);
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            put(all, i + 1, p.posX, p.posY, p.posZ);
        }
        for (int i = 1; i <= more; i++) put(all, keys.length + i, then[i][0], then[i][1], then[i][2]);
        int last = all.length - 3;
        double far = left(all[last], all[last + 1], all[last + 2]);
        synchronized (this) {
            if (far >= least()) return;
            way = all;
            least = far;
        }
    }

    private static void put(double[] all, int tick, double x, double y, double z) {
        all[3 * tick] = x;
        all[3 * tick + 1] = y;
        all[3 * tick + 2] = z;
    }
}

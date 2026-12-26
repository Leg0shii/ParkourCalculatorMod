package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RouteSight;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class RouteViewer implements RouteEngine.Tries {

    private static final double CLOSER = 0.01;
    private static final int MOST_WAYS = 4;
    private static final long HOLD_NANOS = 1_500_000_000L;

    private static final class Offer {
        private final double far;
        private final Supplier<double[][]> way;
        private final Offer before;

        private Offer(double far, Supplier<double[][]> way, Offer before) {
            this.far = far;
            this.way = way;
            this.before = before;
        }
    }

    private final AABB region;
    private final FastWorld world;
    private final double[] aim;
    private volatile boolean over;
    private volatile double least;
    private Offer offer;
    private volatile Consumer<RouteSight> blocks;
    private RouteSight board;
    private final double start;
    private double closest;
    private double[] way = new double[0];
    private PressedBlocks press;
    private long pressedAt;

    RouteViewer(AABB region, FastPlayer origin, FastWorld world) {
        this.region = region;
        this.world = world;
        aim = new double[]{middle(region.min.x, region.max.x, origin.posX), middle(region.min.z, region.max.z, origin.posZ)};
        start = closest = least = left(origin.posX, origin.posY, origin.posZ);
    }

    private static double middle(double low, double high, double here) {
        return Double.isInfinite(low) || Double.isInfinite(high) ? Math.max(low, Math.min(high, here)) : (low + high) * 0.5;
    }

    synchronized void ends() {
        over = true;
        offer = null;
        blocks = null;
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
    public synchronized void near(double far, Supplier<double[][]> way) {
        if (far < least()) {
            offer = new Offer(far, way, offer);
            least = far;
        }
    }

    @Override
    public synchronized void blocks(Consumer<RouteSight> look) {
        blocks = over ? null : look;
    }

    RouteSight looks(PressedBlocks trying) {
        nearest(taken());
        Consumer<RouteSight> look = blocks;
        if (look != null) {
            RouteSight now = new RouteSight();
            look.accept(now);
            board = now;
        }
        RouteSight sight = board == null ? new RouteSight() : board;
        for (double[] hop : sight.hops) ends(hop);
        ends(sight.way);
        begins();
        if (sight.way.length <= 3) sight.way = way;
        sight.closest = closest < start ? closest : Double.NaN;
        presses(sight, trying);
        return sight;
    }

    private synchronized Offer taken() {
        Offer out = offer;
        offer = null;
        return out;
    }

    private synchronized void begins() {
        least = offer == null ? closest : Math.min(closest, offer.far);
    }

    private void nearest(Offer from) {
        for (int i = 0; from != null && i < MOST_WAYS; i++) {
            double[][] places = from.way.get();
            if (places != null) {
                double[] found = RouteSight.flat(Arrays.asList(places));
                if (ends(found)) way = found;
                return;
            }
            from = from.before;
        }
    }

    private boolean ends(double[] places) {
        int last = places.length - 3;
        double far = last < 0 ? closest : left(places[last], places[last + 1], places[last + 2]);
        if (far >= closest) return false;
        closest = far;
        return true;
    }

    private void presses(RouteSight sight, PressedBlocks trying) {
        long now = System.nanoTime();
        if (trying != null && trying != press && (press == null || now - pressedAt > HOLD_NANOS)) {
            press = trying;
            pressedAt = now;
        }
        if (press == null) return;
        sight.stage = RouteSight.Stage.BUTTONS;
        sight.button = press.face(world);
        sight.opened = press.pads(world);
    }
}

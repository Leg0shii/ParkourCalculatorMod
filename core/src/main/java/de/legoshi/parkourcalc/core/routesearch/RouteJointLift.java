package de.legoshi.parkourcalc.core.routesearch;

import java.util.Locale;

final class RouteJointLift {


    private long tried;
    private long nanos;
    private long blocks;
    private long lost;
    private long again;
    private long opened;
    private long nearer;
    static final RouteJointCut OPENED = new RouteJointCut(new int[0][], new double[0][][]);
    private long lifted;
    private double part;

    RouteJointLift(RouteJointPool pool) {
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "%d widened (%d not, %d of %d solved again nearer, %d opened) in %.1f s, %d blocks, mean share %.2f", lifted, lost, nearer, again, opened, nanos / 1.0e9, blocks, Math.exp(part / Math.max(1, tried)));
    }
}

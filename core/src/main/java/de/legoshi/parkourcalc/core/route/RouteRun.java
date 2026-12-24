package de.legoshi.parkourcalc.core.route;

interface RouteRun {

    RouteHelperWire.State state();

    boolean broken();

    RouteHelperWire.Route take();

    void stop();

    void forget();

    default boolean waiting() {
        return false;
    }

    default boolean known() {
        return false;
    }
}

package de.legoshi.parkourcalc.core;

interface RouteRun {

    RouteHelperWire.State state();

    boolean broken();

    RouteHelperWire.Route take();

    void stop();

    void forget();
}

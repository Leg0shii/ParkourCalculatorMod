package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.Sines;

public final class RouteLibrary {

    static final String SWITCHES = "PKC_ROUTE_SWITCHES";
    static final String MEMORY = "PKC_ROUTE_MEMORY_MB";

    private RouteLibrary() {
    }

    public static void main(String[] args) {
        System.load(args[0]);
        run(create(), Sines.mark());
    }

    private static native long create();

    private static native void run(long thread, long sines);
}

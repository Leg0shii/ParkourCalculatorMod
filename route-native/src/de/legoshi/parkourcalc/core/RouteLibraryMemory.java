package de.legoshi.parkourcalc.core;

import org.graalvm.nativeimage.RuntimeOptions;

final class RouteLibraryMemory {

    private static final long FIRST_YOUNG = Long.getLong("pkc.route.helperYoungMb", 96L);
    private static final int YOUNG_SHARE = 3;

    private RouteLibraryMemory() {
    }

    static void most(long all) {
        long young = all / YOUNG_SHARE;
        RuntimeOptions.set("MaxHeapSize", all << 20);
        RuntimeOptions.set("MaxNewSize", young << 20);
        RuntimeOptions.set("MinHeapSize", Math.min(FIRST_YOUNG, young) * YOUNG_SHARE << 20);
        RuntimeOptions.set("PrintGC", Boolean.getBoolean("pkc.route.helperCleanings"));
    }
}

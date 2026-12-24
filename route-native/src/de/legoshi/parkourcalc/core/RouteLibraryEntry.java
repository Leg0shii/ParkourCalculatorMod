package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.Sines;
import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.RuntimeOptions;
import org.graalvm.nativeimage.c.function.CEntryPoint;
import org.graalvm.word.PointerBase;

final class RouteLibraryEntry {

    private RouteLibraryEntry() {
    }

    @CEntryPoint(name = "Java_de_legoshi_parkourcalc_core_RouteLibrary_create", builtin = CEntryPoint.Builtin.CREATE_ISOLATE)
    static native IsolateThread create();

    @CEntryPoint(name = "Java_de_legoshi_parkourcalc_core_RouteLibrary_run")
    static void run(PointerBase env, PointerBase type, @CEntryPoint.IsolateThreadContext long thread, long sines) {
        try {
            if (sines != Sines.mark()) throw new IllegalStateException("other sine values than the game's Java");
            String memory = System.getenv(RouteLibrary.MEMORY);
            if (memory != null) RuntimeOptions.set("MaxHeapSize", Long.parseLong(memory) << 20);
            String switches = System.getenv(RouteLibrary.SWITCHES);
            if (switches != null) {
                for (String line : switches.split("\n")) {
                    int at = line.indexOf('=');
                    if (at > 0) System.setProperty(line.substring(0, at), line.substring(at + 1));
                }
            }
            long young = Long.getLong("pkc.route.helperYoungMb", 0L);
            if (young > 0) RuntimeOptions.set("MaxNewSize", young << 20);
            RouteHelperMain.main(new String[0]);
        } catch (Throwable t) {
            t.printStackTrace();
        }
        Runtime.getRuntime().halt(1);
    }
}

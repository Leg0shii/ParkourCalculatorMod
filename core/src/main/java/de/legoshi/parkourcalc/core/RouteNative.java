package de.legoshi.parkourcalc.core;

import java.io.File;

final class RouteNative {

    private static final String PROGRAM = System.getProperty("pkc.route.helperProgram", "");

    private RouteNative() {
    }

    static File program() {
        File given = PROGRAM.isEmpty() ? null : new File(PROGRAM);
        return given != null && given.canExecute() ? given : null;
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

final class PlanStop {

    static final PlanStop NEVER = new PlanStop(() -> false);

    private final BooleanSupplier stopped;

    PlanStop(BooleanSupplier stopped) {
        this.stopped = stopped;
    }

    void check() {
        if (stopped.getAsBoolean()) {
            throw new CancellationException();
        }
    }
}

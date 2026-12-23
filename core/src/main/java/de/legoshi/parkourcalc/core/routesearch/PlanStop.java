package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;

import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

final class PlanStop {

    static final PlanStop NEVER = new PlanStop(() -> false);

    private final BooleanSupplier stopped;

    PlanStop(BooleanSupplier stopped) {
        this.stopped = stopped;
    }

    void check() {
        RunGroup.check();
        if (stopped.getAsBoolean()) {
            throw new CancellationException();
        }
    }
}

package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

final class PlanWholeGate {

    final AtomicInteger asked = new AtomicInteger();
    final AtomicInteger refused = new AtomicInteger();
    final AtomicLong nanos = new AtomicLong();

    PlanWholeGate(WindowScene scene, WindowRows.Target target, FastPlayer origin) {
        ThreadLocal.withInitial(() -> new PlanWholeSolver(scene, target, origin, (keys, yaws) -> false));
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "whole gate: %d plans, %d refused, %.2f s", asked.get(), refused.get(), 1.0e-9 * nanos.get());
    }
}

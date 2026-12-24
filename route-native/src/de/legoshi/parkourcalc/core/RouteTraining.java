package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.routesearch.RouteWarmup;

import java.util.concurrent.atomic.AtomicBoolean;

final class RouteTraining {

    private RouteTraining() {
    }

    public static void main(String[] args) {
        long start = System.nanoTime();
        int found = RouteWarmup.run(MovementRules.V1_8_9, RouteWarmup.TRAINING_NANOS, RouteWarmup.threads(), new AtomicBoolean());
        System.out.println(found + " routes in " + (System.nanoTime() - start) / 1_000_000L + " ms");
        System.exit(0);
    }
}

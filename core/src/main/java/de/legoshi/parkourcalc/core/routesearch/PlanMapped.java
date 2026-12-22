package de.legoshi.parkourcalc.core.routesearch;

import java.util.function.BooleanSupplier;

final class PlanMapped {

    final PlanMap map;
    final PlanForward forward;
    final boolean beside;
    final PlanCatches catches;

    PlanMapped(PlanMap map, PlanForward forward, boolean beside, BooleanSupplier stopped) {
        catches = new PlanCatches(forward, stopped);
        this.map = map;
        this.forward = forward;
        this.beside = beside;
    }
}

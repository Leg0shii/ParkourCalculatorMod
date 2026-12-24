package de.legoshi.parkourcalc.core.routesearch;


final class PlanRim {


    private PlanRim() {
    }

    static PlanCells standing(PlanReach reach, PlanMap map, PlanCells cells, int surface) {
        PlanCells on = reach.on(cells, map.support[surface]);
        return on;
    }

}

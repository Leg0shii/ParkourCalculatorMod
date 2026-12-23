package de.legoshi.parkourcalc.core.routesearch;

final class PlanStartOdds {

    private static final double SCREEN = PlanSolver.SCREEN;
    private static final double HOPELESS = PlanSolver.HOPELESS;
    private static final double FAILED = PlanSolver.FAILED;

    final PlanOdds[] looked = new PlanOdds[PlanSolver.LOOKS.length];
    final PlanOdds trailed = new PlanOdds(SCREEN, 0.2, 0.3, HOPELESS, FAILED);
    final PlanOdds beamed = new PlanOdds(SCREEN, 0.2, 0.3, HOPELESS, FAILED);
    final PlanOdds aside = new PlanOdds(SCREEN, 0.2, 0.3, HOPELESS, FAILED);
    final PlanOdds repeated = new PlanOdds(SCREEN, 0.2, 0.3, HOPELESS, FAILED);
    final PlanOdds circled = new PlanOdds(SCREEN, 0.2, 0.3, HOPELESS, FAILED);
    final PlanOdds parted = new PlanOdds(0.05, SCREEN, 0.3, HOPELESS, FAILED);
    final PlanOdds walled = new PlanOdds(0.2, 0.3, 0.5, 0.8, 2.0);
    final PlanOdds firm = new PlanOdds(0.05, SCREEN, 0.2, 0.3, HOPELESS, FAILED);
    final PlanOdds behind = new PlanOdds(0.2, 0.3, 0.5, 0.8, 2.0);
    final PlanOdds heldPressed = new PlanOdds(0.001, 0.01, 0.05);
    final PlanOdds pressed = new PlanOdds(0.001, 0.01, 0.05);
    final PlanOdds pressedLate = new PlanOdds();
    final PlanOdds seconds = new PlanOdds(0.3, HOPELESS, 1.0);
    final PlanOdds over = new PlanOdds(0.02, 0.05, SCREEN, 0.25);
    final PlanOdds floorWalls = new PlanOdds(0.001, 0.01, 0.05);
    final PlanOdds floorThenFlight = new PlanOdds(0.02, 0.05, 0.1);
    final PlanOdds cornered = new PlanOdds(0.02, 0.05, 0.1);
    final PlanOdds corneredLate = new PlanOdds(0.02, 0.05, 0.1);
    final PlanOdds bumped = new PlanOdds(0.02, 0.05, 0.1);

    PlanStartOdds() {
        for (int i = 0; i < looked.length; i++) {
            looked[i] = new PlanOdds(SCREEN, 0.2, 0.3, HOPELESS, FAILED);
        }
    }
}

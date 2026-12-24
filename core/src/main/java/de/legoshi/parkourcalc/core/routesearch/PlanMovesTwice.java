package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesTwice {

    private static final boolean ON = PlanMovesRare.on("turnsTwice");

    private static final double PAST = 0.02;

    private PlanMovesTwice() {
    }

    static boolean turns(PlanMap map, PlanReach.Climb held, int face) {
        return ON && map.rare && held.beside == face && held.then < 0 && map.ladders[face].narrow();
    }

    static double[] aim(PlanCandidate c, int tick, int ahead, boolean flies, double[] trail) {
        if (!ON || c.then == null) {
            return trail;
        }
        PlanLadder next = flies ? c.beside : tick >= c.held.turn - WindowRollout.SOONER && tick < c.held.thenTurn && tick + ahead == c.held.thenTurn ? c.then : null;
        if (next == null) {
            return trail;
        }
        double wall = next.wall + (flies ? 0.0 : PAST * (next.normalX + next.normalZ));
        return next.normalX != 0 ? new double[]{wall, trail[1]} : new double[]{trail[0], wall};
    }

    static void turn(PlanReach reach, PlanReach.Leg leg, PlanReach.Climb held, int face, PlanCells left, int tick, double height, int limit) {
        PlanMap map = reach.map;
        for (int i = 0; left != null && i < map.ladders.length; i++) {
            boolean corner = i != face && i != held.ladder && map.ladders[i].besides(map.ladders[face]) && map.ladders[i].spans(height);
            PlanCells onto = corner ? reach.on(left, map.strips[i]) : null;
            if (onto != null && reach.nears(held, i, tick)) {
                reach.rise(leg, held.turningAgain(i, tick), i, onto, tick, height, limit);
            }
            reach.freed(onto);
        }
    }
}

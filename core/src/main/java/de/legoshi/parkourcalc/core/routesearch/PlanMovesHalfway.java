package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesHalfway {

    private static final int EVERY = Integer.getInteger("pkc.plan.halfway", 1);

    private PlanMovesHalfway() {
    }

    static boolean leaves(int climbed) {
        return EVERY > 0 && climbed % EVERY == 0;
    }
}

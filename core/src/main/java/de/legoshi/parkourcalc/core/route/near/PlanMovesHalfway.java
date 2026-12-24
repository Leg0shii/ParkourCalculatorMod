package de.legoshi.parkourcalc.core.route.near;

final class PlanMovesHalfway {

    private static final int EVERY = 1;

    private PlanMovesHalfway() {
    }

    static boolean leaves(int climbed) {
        return climbed % EVERY == 0;
    }
}
